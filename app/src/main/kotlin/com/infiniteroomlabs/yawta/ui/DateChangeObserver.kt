package com.infiniteroomlabs.yawta.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Day rollover (spec F-16): while its lifecycle is started (the screen is visible), calls
 * [onDateMayHaveChanged] whenever the system reports that the local date may have changed, so the
 * screen follows at once; it also calls it when the lifecycle starts, for what happened while the
 * screen was away. The callback reads the injected clock and decides; nothing here reads the time.
 *
 * The receiver is registered at run time and not exported, so no other app can reach it, and it
 * needs no permission: the system delivers these broadcasts to it (spec section 7, callout of
 * 2026-12-15, observed on the managed device). Its intent filter holds exactly [ACTIONS], so no
 * other broadcast reaches it. [Intent.ACTION_TIME_TICK] arrives every minute and covers a change
 * the others miss.
 *
 * @param context where the receiver is registered; the application context, which outlives it.
 * @param onDateMayHaveChanged reads the clock again.
 */
class DateChangeObserver(
    private val context: Context,
    private val onDateMayHaveChanged: () -> Unit,
) : DefaultLifecycleObserver {
    private val receiver =
        object : BroadcastReceiver() {
            // The filter is the protection: only the four actions reach this receiver.
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = onDateMayHaveChanged()
        }

    override fun onStart(owner: LifecycleOwner) {
        val filter = IntentFilter().apply { ACTIONS.forEach(::addAction) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDateMayHaveChanged()
    }

    override fun onStop(owner: LifecycleOwner) {
        context.unregisterReceiver(receiver)
    }

    /** The broadcasts it listens to. */
    companion object {
        /** A minute passed, the clock was set, the time zone changed, the date changed at midnight. */
        val ACTIONS: Set<String> =
            setOf(
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_DATE_CHANGED,
            )
    }
}
