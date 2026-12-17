package com.infiniteroomlabs.yawta.alerts

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * The pending intents of the session reminder (spec F-15, section 7): immutable, each with a fixed
 * request code of its own, so making one again replaces it instead of stacking a second. The alarm
 * is a broadcast to [ReminderReceiver] by class; it is not exported, so no other app reaches it but
 * through this intent. The intent carries nothing: the receiver reads the current plan and settings.
 */
object ReminderIntents {
    /** The reminder alarm. */
    const val ACTION_REMINDER = "com.infiniteroomlabs.yawta.action.REMINDER"

    /**
     * What a tap on a reminder asks of the app's activity: show the Plan screen on today (spec F-15).
     * The activity is the launcher one, so any app may send it this action; it only selects today.
     */
    const val ACTION_SHOW_TODAY = "com.infiniteroomlabs.yawta.action.SHOW_TODAY"

    /** The request code of the reminder alarm. */
    const val REQUEST_ALARM = 901

    /** The request code of a tap on the reminder, which opens the app on today. */
    const val REQUEST_OPEN = 902

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    /** The reminder alarm's broadcast to [ReminderReceiver]. */
    fun alarm(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_ALARM,
            Intent(ACTION_REMINDER).setClass(context, ReminderReceiver::class.java),
            FLAGS,
        )

    /**
     * Opens the app's launcher activity with [ACTION_SHOW_TODAY], or null when the app has no
     * launcher entry. The activity is named by the launcher intent, so `alerts` needs no `ui` class.
     */
    fun openToday(context: Context): PendingIntent? =
        context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.component
            ?.let { activity ->
                val intent = Intent(ACTION_SHOW_TODAY).setComponent(activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(context, REQUEST_OPEN, intent, FLAGS)
            }
}
