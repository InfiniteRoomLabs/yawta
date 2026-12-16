package com.infiniteroomlabs.yawta.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infiniteroomlabs.yawta.YawtaApplication

/**
 * Brings the session reminder in step after a system event (spec F-15, section 7): boot completed
 * (the system cancels every alarm when it shuts down), the clock set, the time zone changed, and the
 * app replaced by an update. It is declared in the manifest, not exported: the system delivers these
 * broadcasts to it all the same (observed on the managed device, spec section 17, X-5 and X-6), and
 * no other app can send it anything. It acts on exactly those four actions and ignores every other
 * one, and every extra; the work is [ReminderScheduler.sync], which reads the current plan and
 * settings and is the same whatever the action was, so one more delivery than expected (Android
 * 15 sends boot completed again when an app leaves the stopped state) changes nothing.
 *
 * It does not touch the timer: a timer does not survive a reboot, and the app discards one from an
 * earlier boot when it next starts (spec F-10, section 7).
 *
 * The broadcast stays open (`goAsync`) until the alarm is set, so a process started for the event
 * lives until then.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action !in ACTIONS) return
        val reminders = (context.applicationContext as? YawtaApplication)?.container?.reminders ?: return
        // Null only outside a broadcast (a direct call); the system always gives one.
        val pending: PendingResult? = goAsync()
        reminders.sync { pending?.finish() }
    }

    /** The actions it acts on. */
    companion object {
        /** Boot completed, time set, time zone changed, and my package replaced; nothing else. */
        val ACTIONS: Set<String> =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
            )
    }
}
