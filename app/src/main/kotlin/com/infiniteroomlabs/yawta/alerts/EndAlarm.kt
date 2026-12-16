package com.infiniteroomlabs.yawta.alerts

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.content.ContextCompat

/** The alarm that ends the timer when the app is not running it (spec section 7). */
interface EndAlarm {
    /** Sets the one end alarm to [endsAtElapsedMs] on the elapsed time since boot, replacing any earlier one. */
    fun schedule(endsAtElapsedMs: Long)

    /** Removes the end alarm, if one is set. */
    fun cancel()
}

/**
 * The end alarm on the system's alarm manager (spec section 7, K-06): an elapsed-time alarm that
 * wakes the device (`ELAPSED_REALTIME_WAKEUP`), so a change of the clock or the time zone during a
 * timer does not move it, allowed while the device is idle. Exact when the app may set exact alarms
 * (`USE_EXACT_ALARM` from API 33, `SCHEDULE_EXACT_ALARM` on API 31 and 32, nothing below), else the
 * inexact allow-while-idle alarm. Whether the app may is asked before every call, never learned
 * from a `SecurityException`. The alarm's broadcast is [TimerIntents.end], one fixed request code,
 * so a new timer's alarm replaces the last one.
 *
 * @param context the application context.
 * @param sdk the platform's API level; a parameter so a test can run the branch for an older one.
 */
class SystemEndAlarm(
    private val context: Context,
    private val sdk: Int = Build.VERSION.SDK_INT,
) : EndAlarm {
    private val alarms: AlarmManager? = ContextCompat.getSystemService(context, AlarmManager::class.java)

    override fun schedule(endsAtElapsedMs: Long) {
        val manager = alarms ?: return
        val operation = TimerIntents.end(context)
        if (!exactAlarmsNeedPermission() || manager.canScheduleExactAlarms()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAtElapsedMs, operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAtElapsedMs, operation)
        }
    }

    override fun cancel() {
        alarms?.cancel(TimerIntents.end(context))
    }

    // Below API 31 every app may set exact alarms, and `canScheduleExactAlarms` does not exist.
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    private fun exactAlarmsNeedPermission(): Boolean = sdk >= Build.VERSION_CODES.S
}
