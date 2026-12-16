package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay

/** The timer's notifications (spec F-10, section 7): one notification at a time, which each call replaces. */
interface TimerNotices {
    /** Shows the silent ongoing countdown of [timer], with a Stop action. */
    fun showRunning(timer: Timer)

    /** Shows the alert that [timer] finished; with [sound], on the channel that makes a sound. */
    fun showFinished(
        timer: Timer,
        sound: Boolean,
    )

    /** Removes the timer's notification, if one shows. */
    fun cancel()
}

/**
 * The timer's notifications on the system's notification manager (spec F-10, section 7). Nothing is
 * posted without the notification permission (API 33 and later) or with notifications turned off
 * for the app; the timer then still works in the app.
 *
 * Channels: [CHANNEL_RUNNING] (low importance, silent, no vibration: the countdown),
 * [CHANNEL_FINISHED] (high importance, vibration, no sound), and [CHANNEL_FINISHED_SOUND] (the same
 * with the default notification sound). The platform does not let an app change a channel's sound
 * once the channel exists, so the Settings switch (spec F-13) picks one of two channels instead of
 * changing one. Both notifications share one id, so the finished alert replaces the countdown and
 * there is never more than one.
 *
 * A timer's label is plan content: in a notification it is always inside a first-strong isolate, so
 * a direction control in it cannot reorder the app's words, and it is at most 80 characters (the
 * plan format and the timer store allow no more).
 *
 * @param context the application context.
 * @param elapsed the elapsed time since boot, which the timer's end is on.
 * @param wallClock the current wall-clock time in milliseconds, which a notification's countdown
 *   is shown on.
 */
class SystemTimerNotices(
    private val context: Context,
    private val elapsed: ElapsedTime,
    private val wallClock: () -> Long,
) : TimerNotices {
    private val manager = NotificationManagerCompat.from(context)

    override fun showRunning(timer: Timer) {
        val remaining = timer.remainingMs(elapsed.nowMs())
        val notification =
            builder(CHANNEL_RUNNING)
                .setContentTitle(isolate(timer.label))
                .setContentText(context.getString(R.string.timer_notification_running))
                // The countdown is drawn by the system, so nothing in the app ticks for it.
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
                .setWhen(wallClock() + remaining)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, context.getString(R.string.timer_stop), TimerIntents.stop(context))
                .setPublicVersion(publicVersion(CHANNEL_RUNNING, R.string.timer_public_running))
                .build()
        post(notification)
    }

    override fun showFinished(
        timer: Timer,
        sound: Boolean,
    ) {
        val channel = if (sound) CHANNEL_FINISHED_SOUND else CHANNEL_FINISHED
        val notification =
            builder(channel)
                .setContentTitle(context.getString(R.string.timer_finished, isolate(timer.label)))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setPublicVersion(publicVersion(channel, R.string.timer_public_finished))
                .build()
        post(notification)
    }

    override fun cancel() {
        manager.cancel(NOTIFICATION_ID)
    }

    /** What a lock screen that hides content shows instead: the app's own words, no label. */
    private fun publicVersion(
        channel: String,
        text: Int,
    ): Notification = builder(channel).setContentTitle(context.getString(text)).build()

    private fun builder(channel: String): NotificationCompat.Builder =
        NotificationCompat
            .Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_timer)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(TimerIntents.open(context))
            // A label is plan content: the system must not turn a link in it into a button.
            .setAllowSystemGeneratedContextualActions(false)

    /** Posts [notification] when the app may: with the permission and with its notifications on. */
    private fun post(notification: Notification) {
        val permitted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        if (permitted && manager.areNotificationsEnabled()) {
            createChannels()
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    /** Creates the three timer channels; creating one that exists changes nothing the user set. */
    fun createChannels() {
        val running =
            NotificationChannelCompat
                .Builder(CHANNEL_RUNNING, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.channel_timer_running))
                .setDescription(context.getString(R.string.channel_timer_running_description))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build()
        val finished = finishedChannel(CHANNEL_FINISHED, R.string.channel_timer_finished, sound = false)
        val withSound = finishedChannel(CHANNEL_FINISHED_SOUND, R.string.channel_timer_finished_sound, sound = true)
        manager.createNotificationChannelsCompat(listOf(running, finished, withSound))
    }

    private fun finishedChannel(
        id: String,
        name: Int,
        sound: Boolean,
    ): NotificationChannelCompat {
        val builder =
            NotificationChannelCompat
                .Builder(id, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(name))
                .setDescription(context.getString(R.string.channel_timer_finished_description))
                .setVibrationEnabled(true)
                .setVibrationPattern(longArrayOf(0L, TimerDisplay.VIBRATION_MS))
        // A channel's default sound is the default notification sound; the silent one has none.
        if (!sound) builder.setSound(null, null)
        return builder.build()
    }

    /** The channel ids and the one notification id. */
    companion object {
        /** The silent countdown while the app is not in the foreground. */
        const val CHANNEL_RUNNING = "timer_running"

        /** The finished alert: vibration, no sound (the default). */
        const val CHANNEL_FINISHED = "timer_finished"

        /** The finished alert with the default notification sound (Settings, "Alert sound"). */
        const val CHANNEL_FINISHED_SOUND = "timer_finished_sound"

        /** The id both timer notifications share. */
        const val NOTIFICATION_ID = 8
    }
}
