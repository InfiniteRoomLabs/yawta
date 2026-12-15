package com.infiniteroomlabs.yawta.alerts

import android.app.AlarmManager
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

/** The end alarm (spec section 7) against Robolectric's alarm manager. */
@RunWith(AndroidJUnit4::class)
class SystemEndAlarmTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val alarms get() = shadowOf(manager).scheduledAlarms

    @After
    fun allowExactAlarmsAgain() = ShadowAlarmManager.setCanScheduleExactAlarms(true)

    @Test
    fun happy_the_end_is_an_exact_elapsed_time_alarm_that_wakes_the_device_and_runs_while_idle() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        SystemEndAlarm(context).schedule(END)

        val alarm = alarms.single()
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.getType())
        assertEquals(END, alarm.triggerAtMs)
        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarm.windowLengthMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun sad_when_exact_alarms_are_not_permitted_the_inexact_allow_while_idle_alarm_is_set_instead() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        SystemEndAlarm(context).schedule(END)

        val alarm = alarms.single()
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.getType())
        assertEquals(END, alarm.triggerAtMs)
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

        SystemEndAlarm(context, sdk = Build.VERSION_CODES.R).schedule(END)

        assertEquals(ShadowAlarmManager.WINDOW_EXACT, alarms.single().windowLengthMs)
    }

    @Test
    fun raging_a_thousand_alarms_in_a_row_leave_one_and_cancel_removes_it() {
        val alarm = SystemEndAlarm(context)

        repeat(THOUSAND) { alarm.schedule(END + it) }

        assertEquals(1, alarms.size)
        assertEquals(END + THOUSAND - 1, alarms.single().triggerAtMs)
        alarm.cancel()
        assertEquals(0, alarms.size)
    }

    @Test
    fun happy_the_alarm_is_an_immutable_broadcast_to_the_timer_receiver_with_its_own_request_code() {
        SystemEndAlarm(context).schedule(END)

        // The alarm sends its pending intent; the one the app makes for the purpose is that one.
        shadowOf(manager).fireAlarm(alarms.single())
        val sent = shadowOf(context as android.app.Application).broadcastIntents.single()
        assertEquals(TimerIntents.ACTION_END, sent.action)
        assertEquals(TimerReceiver::class.java.name, sent.component?.className)
        val operation = shadowOf(TimerIntents.end(context))
        assertTrue(operation.isBroadcast)
        assertTrue("immutable", operation.isImmutable)
        assertTrue(operation.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals(TimerIntents.REQUEST_END, operation.requestCode)
        val intent = operation.savedIntent
        assertEquals(TimerIntents.ACTION_END, intent.action)
        assertEquals(TimerReceiver::class.java.name, intent.component?.className)
        assertEquals(context.packageName, intent.component?.packageName)
        assertNull("it carries nothing", intent.extras)
    }

    @Test
    fun happy_the_stop_and_open_intents_are_immutable_with_request_codes_of_their_own() {
        val stop = shadowOf(TimerIntents.stop(context))
        val open = TimerIntents.open(context)?.let { shadowOf(it) }

        assertTrue(stop.isBroadcast && stop.isImmutable)
        assertEquals(TimerIntents.REQUEST_STOP, stop.requestCode)
        assertEquals(TimerIntents.ACTION_STOP, stop.savedIntent.action)
        assertEquals(TimerReceiver::class.java.name, stop.savedIntent.component?.className)
        if (open != null) {
            assertTrue(open.isActivity && open.isImmutable)
            assertEquals(TimerIntents.REQUEST_OPEN, open.requestCode)
        }
    }

    private companion object {
        const val END = 7_654_321L
        const val THOUSAND = 1000
    }
}
