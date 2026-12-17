package com.infiniteroomlabs.yawta.alerts

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Turning reminders on asks for the notification permission under the timer's rules (spec section 7),
 * and says so when the reminders turned on on the one-time question cannot show.
 */
class NotificationAccessRemindersTest {
    private fun notGranted(sdk: Int = Build.VERSION_CODES.TIRAMISU) =
        NotificationAccess(sdk).apply { update(enabled = true, granted = false, rationale = false) }

    @Test
    fun happy_turning_reminders_on_asks_when_the_permission_is_not_held() {
        val access = notGranted()

        access.remindersTurnedOn()

        assertTrue(access.pendingQuestion.value)
    }

    @Test
    fun sad_never_twice_in_one_session_whichever_of_a_timer_and_the_reminders_came_first() {
        val first = notGranted()
        first.timerStarted()
        assertTrue(first.claimQuestion())
        first.remindersTurnedOn()
        assertFalse("asked for the timer already", first.pendingQuestion.value)

        val second = notGranted()
        second.remindersTurnedOn()
        assertTrue(second.claimQuestion())
        second.timerStarted()
        assertFalse("asked for the reminders already", second.pendingQuestion.value)
    }

    @Test
    fun sad_a_denial_held_or_an_older_platform_asks_nothing() {
        val denied =
            NotificationAccess(
                Build.VERSION_CODES.TIRAMISU,
            ).apply { update(true, granted = false, rationale = true) }
        denied.remindersTurnedOn()
        assertFalse("a denial is respected", denied.pendingQuestion.value)

        val held =
            NotificationAccess(
                Build.VERSION_CODES.TIRAMISU,
            ).apply { update(true, granted = true, rationale = false) }
        held.remindersTurnedOn()
        assertFalse(held.pendingQuestion.value)

        val old = notGranted(sdk = Build.VERSION_CODES.S_V2)
        old.remindersTurnedOn()
        assertFalse("no runtime permission below API 33", old.pendingQuestion.value)
    }

    @Test
    fun sad_turn_on_on_the_question_with_no_question_left_to_ask_says_that_no_reminder_will_show() {
        val denied =
            NotificationAccess(
                Build.VERSION_CODES.TIRAMISU,
            ).apply { update(true, granted = false, rationale = true) }
        denied.remindersTurnedOn(onQuestion = false)
        assertFalse("the Settings switch has the line beside it", denied.remindersNotAllowed.value)

        denied.remindersTurnedOn(onQuestion = true)
        assertTrue(denied.remindersNotAllowed.value)
        denied.notAllowedTold()
        assertFalse(denied.remindersNotAllowed.value)

        val held =
            NotificationAccess(
                Build.VERSION_CODES.TIRAMISU,
            ).apply { update(true, granted = true, rationale = false) }
        held.remindersTurnedOn(onQuestion = true)
        assertFalse("allowed: nothing to say", held.remindersNotAllowed.value)
    }

    @Test
    fun sad_a_no_to_the_question_that_turn_on_brought_is_told_after_the_answer_and_a_yes_is_not() {
        val no = notGranted()
        no.remindersTurnedOn(onQuestion = true)
        assertTrue(no.claimQuestion())
        assertFalse("not while the system's question is open", no.remindersNotAllowed.value)
        no.update(enabled = true, granted = false, rationale = true)
        assertFalse("a start of the activity is not the answer", no.remindersNotAllowed.value)

        no.answered()
        assertTrue(no.remindersNotAllowed.value)

        val yes = notGranted()
        yes.remindersTurnedOn(onQuestion = true)
        assertTrue(yes.claimQuestion())
        yes.update(enabled = true, granted = true, rationale = false)
        yes.answered()
        assertFalse(yes.remindersNotAllowed.value)
    }

    @Test
    fun edge_the_reminders_channel_switched_off_is_not_allowed_for_the_reminders_alone() {
        val access = NotificationAccess(Build.VERSION_CODES.TIRAMISU)
        access.update(enabled = true, granted = true, rationale = false, reminderChannel = false)

        assertEquals("the timers' channels are another matter", NotificationPermission.ALLOWED, access.permission.value)
        assertEquals(NotificationPermission.SETTINGS, access.reminderPermission.value)
        access.remindersTurnedOn(onQuestion = true)
        assertTrue(access.remindersNotAllowed.value)

        // Without the permission the system's question still comes first.
        access.update(enabled = true, granted = false, rationale = false, reminderChannel = false)
        assertEquals(NotificationPermission.ASK, access.reminderPermission.value)
    }
}
