package com.infiniteroomlabs.yawta.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Tells the timer that the clock was set (`ACTION_TIME_CHANGED`), so the countdown notification is
 * posted again. The system draws that countdown from a wall-clock end, which a clock set back an
 * hour would leave an hour too far away (observed on the managed device, spec section 7); the end
 * alarm and the bar are on the elapsed time and do not move.
 *
 * Registered at run time for the life of the process, not exported and needing no permission, as
 * the day rollover's receiver is (spec section 7, callout of 2026-12-15): it adds nothing to the
 * manifest. A process that is not running misses the broadcast; its notification keeps the old end
 * until the timer ends, and the finished alert is still on time.
 *
 * @param onClockSet posts the countdown again when the app is away.
 */
class ClockSetReceiver(
    private val onClockSet: () -> Unit,
) : BroadcastReceiver() {
    // The filter is the protection: only the clock-set broadcast reaches this receiver.
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == Intent.ACTION_TIME_CHANGED) onClockSet()
    }

    /** How the app container registers it. */
    companion object {
        /** Registers a receiver that calls [onClockSet] whenever the clock is set, for the life of the process. */
        fun register(
            context: Context,
            onClockSet: () -> Unit,
        ) {
            ContextCompat.registerReceiver(
                context,
                ClockSetReceiver(onClockSet),
                IntentFilter(Intent.ACTION_TIME_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }
}
