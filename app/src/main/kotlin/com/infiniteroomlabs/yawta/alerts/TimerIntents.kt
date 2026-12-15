package com.infiniteroomlabs.yawta.alerts

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * The pending intents of the timer (spec section 7): every one immutable, so whoever holds it (the
 * alarm manager, the notification shade, a notification listener) can send it as it is and change
 * nothing in it, and each with a fixed request code per purpose, so making it again replaces it
 * instead of stacking a second one. The two broadcasts name [TimerReceiver] explicitly; it is not
 * exported, so no other app can reach it except through these.
 */
internal object TimerIntents {
    /** The end alarm of the timer. */
    const val ACTION_END = "com.infiniteroomlabs.yawta.action.TIMER_END"

    /** The Stop action of the countdown notification. */
    const val ACTION_STOP = "com.infiniteroomlabs.yawta.action.TIMER_STOP"

    /** The request code of the end alarm. */
    const val REQUEST_END = 801

    /** The request code of the Stop action. */
    const val REQUEST_STOP = 802

    /** The request code of a tap on a timer notification, which opens the app. */
    const val REQUEST_OPEN = 803

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    /** The end alarm's broadcast to [TimerReceiver]. */
    fun end(context: Context): PendingIntent = broadcast(context, ACTION_END, REQUEST_END)

    /** The Stop action's broadcast to [TimerReceiver]. */
    fun stop(context: Context): PendingIntent = broadcast(context, ACTION_STOP, REQUEST_STOP)

    /** Opens the app as its launcher icon does, or null when the app has no launcher entry. */
    fun open(context: Context): PendingIntent? =
        context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, REQUEST_OPEN, it, FLAGS) }

    private fun broadcast(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(action).setClass(context, TimerReceiver::class.java),
            FLAGS,
        )
}
