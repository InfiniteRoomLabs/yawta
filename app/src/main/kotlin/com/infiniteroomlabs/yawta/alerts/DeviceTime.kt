package com.infiniteroomlabs.yawta.alerts

import android.content.ContentResolver
import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.infiniteroomlabs.yawta.domain.timer.BootCount
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay

/** The system's elapsed time since boot, which deep sleep does not stop (spec K-05). */
val systemElapsedTime: ElapsedTime = ElapsedTime { SystemClock.elapsedRealtime() }

/**
 * The system's boot count (`Settings.Global.BOOT_COUNT`, API 24 and later, readable by any app and
 * written only by the system), or null when the setting is missing or cannot be read.
 */
fun systemBootCount(resolver: ContentResolver): BootCount =
    BootCount {
        try {
            Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT)
        } catch (ignored: Settings.SettingNotFoundException) {
            null
        } catch (ignored: SecurityException) {
            null
        }
    }

/** Vibrates once for [TimerDisplay.VIBRATION_MS] (spec F-10), when the device has a vibrator. */
fun vibrateOnce(context: Context) {
    val vibrator = ContextCompat.getSystemService(context, Vibrator::class.java) ?: return
    if (vibrator.hasVibrator()) {
        vibrator.vibrate(VibrationEffect.createOneShot(TimerDisplay.VIBRATION_MS, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
