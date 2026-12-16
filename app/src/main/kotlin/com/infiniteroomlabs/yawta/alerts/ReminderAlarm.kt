package com.infiniteroomlabs.yawta.alerts

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.content.ContextCompat

/** The alarm of the next session reminder (spec F-15, section 7); there is only ever one. */
interface ReminderAlarm {
    /** Sets the one reminder alarm to [atEpochMs] on the wall clock, replacing any earlier one. */
    fun schedule(atEpochMs: Long)

    /** Removes the reminder alarm, if one is set. */
    fun cancel()
}

/**
 * The reminder alarm on the system's alarm manager (spec section 7, K-06): a wall-clock alarm that
 * wakes the device (`RTC_WAKEUP`), allowed while the device is idle, for the instant the domain
 * computed. Exact when the app may set exact alarms (`USE_EXACT_ALARM` from API 33,
 * `SCHEDULE_EXACT_ALARM` on API 31 and 32, nothing below), else the inexact allow-while-idle alarm;
 * whether the app may is asked before every call. The broadcast is [ReminderIntents.alarm], one
 * fixed request code, so a new reminder's alarm replaces the last one and triggers that arrive
 * together leave one alarm.
 *
 * @param context the application context.
 * @param sdk the platform's API level; a parameter so a test can run the branch for an older one.
 */
class SystemReminderAlarm(
    private val context: Context,
    private val sdk: Int = Build.VERSION.SDK_INT,
) : ReminderAlarm {
    private val alarms: AlarmManager? = ContextCompat.getSystemService(context, AlarmManager::class.java)

    override fun schedule(atEpochMs: Long) {
        val manager = alarms ?: return
        val operation = ReminderIntents.alarm(context)
        if (!exactAlarmsNeedPermission() || manager.canScheduleExactAlarms()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, operation)
        }
    }

    override fun cancel() {
        alarms?.cancel(ReminderIntents.alarm(context))
    }

    // Below API 31 every app may set exact alarms, and `canScheduleExactAlarms` does not exist.
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    private fun exactAlarmsNeedPermission(): Boolean = sdk >= Build.VERSION_CODES.S
}
