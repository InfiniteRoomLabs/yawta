package com.infiniteroomlabs.yawta.alerts

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notification permission's rules (spec section 7, F-13), table-driven. */
class NotificationAccessTest {
    private val access = NotificationAccess(sdk = Build.VERSION_CODES.TIRAMISU)

    private fun never() = access.update(enabled = false, granted = false, rationale = false)

    @Test
    fun happy_the_first_timer_started_asks_in_context_once() {
        never()

        access.timerStarted()
        assertTrue(access.pendingQuestion.value)
        access.asking()

        assertFalse(access.pendingQuestion.value)
        access.timerStarted()
        assertFalse("never twice in one session", access.pendingQuestion.value)
    }

    @Test
    fun sad_a_denial_is_respected_no_timer_asks_again_and_settings_offers_the_question() {
        // The system reports a rationale after the user denied it.
        access.update(enabled = false, granted = false, rationale = true)

        access.timerStarted()

        assertFalse(access.pendingQuestion.value)
        assertEquals(NotificationPermission.ASK, access.permission.value)
    }

    @Test
    fun sad_after_a_second_denial_settings_opens_the_system_settings() {
        never()
        access.timerStarted()
        access.asking()
        // Denied for good: no rationale, and this session asked already.
        never()

        assertEquals(NotificationPermission.SETTINGS, access.permission.value)
        access.timerStarted()
        assertFalse(access.pendingQuestion.value)
    }

    @Test
    fun happy_a_granted_permission_asks_nothing_and_shows_allowed() {
        access.update(enabled = true, granted = true, rationale = false)

        access.timerStarted()

        assertFalse(access.pendingQuestion.value)
        assertEquals(NotificationPermission.ALLOWED, access.permission.value)
    }

    @Test
    fun edge_a_held_permission_with_notifications_turned_off_points_to_the_system_settings() {
        access.update(enabled = false, granted = true, rationale = false)

        access.timerStarted()

        assertFalse(access.pendingQuestion.value)
        assertEquals(NotificationPermission.SETTINGS, access.permission.value)
    }

    @Test
    fun edge_below_api_33_nothing_is_asked_and_turned_off_notifications_point_to_settings() {
        val old = NotificationAccess(sdk = Build.VERSION_CODES.S_V2)

        old.update(enabled = false, granted = true, rationale = false)
        old.timerStarted()

        assertFalse(old.pendingQuestion.value)
        assertEquals(NotificationPermission.SETTINGS, old.permission.value)
        old.update(enabled = true, granted = true, rationale = false)
        assertEquals(NotificationPermission.ALLOWED, old.permission.value)
    }

    @Test
    fun edge_before_the_activity_looked_nothing_is_asked() {
        access.timerStarted()

        assertFalse(access.pendingQuestion.value)
    }

    @Test
    fun corner_a_question_swiped_away_is_not_asked_again_this_session_but_settings_still_can() {
        never()
        access.timerStarted()
        access.asking()
        // Swiped away: nothing changed, the system still has no rationale.
        never()

        access.timerStarted()

        assertFalse(access.pendingQuestion.value)
        assertEquals(NotificationPermission.SETTINGS, access.permission.value)
    }
}
