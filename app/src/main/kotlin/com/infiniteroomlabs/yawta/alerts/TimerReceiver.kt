package com.infiniteroomlabs.yawta.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.infiniteroomlabs.yawta.YawtaApplication

/**
 * Receives the timer's end alarm and the Stop action of its countdown notification (spec section 7).
 * It is declared in the manifest, not exported, and with no intent filter: only the app's own
 * explicit intents reach it, which the system sends for the app through [TimerIntents]' immutable
 * pending intents. It acts on exactly those two actions and reads nothing else from an intent; any
 * other action is ignored, and so is every extra.
 *
 * The work is the [TimerController]'s, on the main thread; the broadcast stays open (`goAsync`)
 * until it is done, so a process started for the alarm lives until the alert is posted.
 */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action
        if (action != TimerIntents.ACTION_END && action != TimerIntents.ACTION_STOP) return
        val timers = (context.applicationContext as? YawtaApplication)?.container?.timers ?: return
        // Null only outside a broadcast (a direct call); the system always gives one.
        val pending: PendingResult? = goAsync()
        val done = { pending?.finish() ?: Unit }
        if (action == TimerIntents.ACTION_END) timers.onEndAlarm(done) else timers.onStopAction(done)
    }
}
