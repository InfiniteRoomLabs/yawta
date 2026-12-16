package com.infiniteroomlabs.yawta.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

/**
 * Sets [operation] for [at] on the clock of [type], also while the device is idle (spec section 7,
 * K-06): exact when the app may set exact alarms (`USE_EXACT_ALARM` from API 33,
 * `SCHEDULE_EXACT_ALARM` on API 31 and 32, nothing below), else the inexact allow-while-idle alarm.
 * Whether the app may is asked before every call, never learned from a `SecurityException`.
 *
 * @param sdk the platform's API level; a parameter so a test can run the branch for an older one.
 */
internal fun AlarmManager.setWhileIdle(
    type: Int,
    at: Long,
    operation: PendingIntent,
    sdk: Int,
) {
    if (!exactAlarmsNeedPermission(sdk) || canScheduleExactAlarms()) {
        setExactAndAllowWhileIdle(type, at, operation)
    } else {
        setAndAllowWhileIdle(type, at, operation)
    }
}

// Below API 31 every app may set exact alarms, and `canScheduleExactAlarms` does not exist.
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
private fun exactAlarmsNeedPermission(sdk: Int): Boolean = sdk >= Build.VERSION_CODES.S
