package com.infiniteroomlabs.yawta.alerts

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

/** The reminder alarm (spec F-15, section 7) against Robolectric's alarm manager. */
@RunWith(AndroidJUnit4::class)
class SystemReminderAlarmTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val alarms get() = shadowOf(manager).scheduledAlarms

    @After
    fun allowExactAlarmsAgain() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @Test
    fun happy_the_reminder_is_an_exact_wall_clock_alarm_that_wakes_the_device_and_runs_while_idle() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        SystemReminderAlarm(context).schedule(AT)

        val alarm = alarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
        assertEquals(AT, alarm.triggerAtMs)
        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarm.windowLengthMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun sad_when_exact_alarms_are_not_permitted_the_inexact_allow_while_idle_alarm_is_set_instead() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        SystemReminderAlarm(context).schedule(AT)

        val alarm = alarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.getType())
        assertEquals(AT, alarm.triggerAtMs)
        assertEquals(
            "never an exact alarm without the permission",
            ShadowAlarmManager.WINDOW_HEURISTIC,
            alarm.windowLengthMs,
        )
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun edge_below_api_31_the_alarm_is_exact_without_asking() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        SystemReminderAlarm(context, sdk = Build.VERSION_CODES.R).schedule(AT)

        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarms.single().windowLengthMs)
    }

    @Test
    fun raging_a_thousand_reminders_in_a_row_leave_one_alarm_and_cancel_removes_it() {
        val alarm = SystemReminderAlarm(context)

        repeat(THOUSAND) { alarm.schedule(AT + it) }

        assertEquals(1, alarms.size)
        assertEquals(AT + THOUSAND - 1, alarms.single().triggerAtMs)
        alarm.cancel()
        assertEquals(0, alarms.size)
    }

    @Test
    fun corner_the_reminder_alarm_and_the_timers_end_alarm_are_two_alarms_that_do_not_replace_each_other() {
        SystemEndAlarm(context).schedule(ELAPSED)
        SystemReminderAlarm(context).schedule(AT)

        assertEquals(2, alarms.size)
        SystemReminderAlarm(context).cancel()
        assertEquals("cancelling the reminder leaves the timer's alarm", ELAPSED, alarms.single().triggerAtMs)
    }

    @Test
    fun happy_the_alarm_is_an_immutable_broadcast_to_the_reminder_receiver_that_carries_nothing() {
        SystemReminderAlarm(context).schedule(AT)

        shadowOf(manager).fireAlarm(alarms.single())
        val sent = shadowOf(context as Application).broadcastIntents.single()
        assertEquals(ReminderIntents.ACTION_REMINDER, sent.action)
        assertEquals(ReminderReceiver::class.java.name, sent.component?.className)
        val operation = shadowOf(ReminderIntents.alarm(context))
        assertTrue(operation.isBroadcast)
        assertTrue("immutable", operation.isImmutable)
        assertTrue(operation.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals(ReminderIntents.REQUEST_ALARM, operation.requestCode)
        val intent = operation.savedIntent
        assertEquals(context.packageName, intent.component?.packageName)
        assertNull("it carries nothing", intent.extras)
        assertNull(intent.data)
    }

    @Test
    fun happy_the_tap_opens_the_launcher_activity_on_today_through_an_immutable_intent_of_its_own() {
        val open = shadowOf(checkNotNull(ReminderIntents.openToday(context)))

        assertTrue(open.isActivity && open.isImmutable)
        assertEquals(ReminderIntents.REQUEST_OPEN, open.requestCode)
        assertEquals(ReminderIntents.ACTION_SHOW_TODAY, open.savedIntent.action)
        assertEquals("com.infiniteroomlabs.yawta.ui.MainActivity", open.savedIntent.component?.className)
        assertNull(open.savedIntent.extras)
    }

    private companion object {
        const val AT = 1_800_000_000_000L
        const val ELAPSED = 7_654_321L
        const val THOUSAND = 1000
    }
}
