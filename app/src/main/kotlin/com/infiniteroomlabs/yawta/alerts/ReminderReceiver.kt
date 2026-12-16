package com.infiniteroomlabs.yawta.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infiniteroomlabs.yawta.YawtaApplication

/**
 * Receives the session reminder alarm (spec F-15, section 7). It is declared in the manifest, not
 * exported, and with no intent filter: only the app's own explicit intent reaches it, which the
 * alarm manager sends through [ReminderIntents.alarm]'s immutable pending intent. It acts on that one
 * action and reads nothing else from the intent: which reminder is due, and whether it is still
 * true and timely, comes from the current plan and settings ([ReminderScheduler.onAlarm]).
 *
 * The broadcast stays open (`goAsync`) until the reminder is shown and the next alarm set, so a
 * process started for the alarm lives until then.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ReminderIntents.ACTION_REMINDER) return
        val reminders = (context.applicationContext as? YawtaApplication)?.container?.reminders ?: return
        // Null only outside a broadcast (a direct call); the system always gives one.
        val pending: PendingResult? = goAsync()
        reminders.onAlarm { pending?.finish() }
    }
}
