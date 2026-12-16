package com.infiniteroomlabs.yawta.alerts

import android.os.Build
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Turning reminders on asks for the notification permission under the timer's rules (spec section 7). */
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
}
