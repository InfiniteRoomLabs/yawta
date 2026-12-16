package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.clockText
import java.time.DateTimeException
import java.time.LocalDate

/** The session reminder's notification (spec F-15, section 7): one at a time, which each post replaces. */
interface ReminderNotices {
    /** Whether the app may post: the notification permission (API 33 and later) and its notifications on. */
    fun permitted(): Boolean

    /** Shows [reminder], replacing a reminder that shows; nothing when the app may not post. */
    fun show(reminder: Reminder)

    /** The date of the session the reminder that shows describes, or null when none shows. */
    fun shownDate(): LocalDate?

    /** Whether the reminder that shows says exactly what [reminder] would say, for the same date. */
    fun shows(reminder: Reminder): Boolean

    /** Removes the reminder, if one shows. */
    fun cancel()
}

/**
 * The session reminder on the system's notification manager (spec F-15, section 7), on the channel
 * [CHANNEL] (default importance). Its title is "<day type label> at <start time>" with the start in
 * the device's 12 or 24 hour format, its text the day type's summary. The label is plan content
 * inside the app's sentence, so it is in a first-strong isolate; the summary is shown as written
 * and alone (a free text may hold a line feed, which would end an isolate). A lock screen that hides
 * content shows the app's own words, and the system may not turn a link or a number in the plan's
 * text into a button. A tap opens the app on today ([ReminderIntents.openToday]).
 *
 * The notification keeps the session's date as an extra, so the scheduler can tell what it describes
 * and remove it once it is no longer true of the current plan.
 *
 * @param context the application context.
 */
class SystemReminderNotices(
    private val context: Context,
) : ReminderNotices {
    private val manager = NotificationManagerCompat.from(context)

    override fun permitted(): Boolean {
        val granted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    override fun show(reminder: Reminder) {
        // The same check as [permitted], next to the post, where Lint looks for it.
        val granted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted || !manager.areNotificationsEnabled()) return
        createChannel()
        val summary = reminder.dayType.summary
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_reminder)
                .setContentTitle(titleOf(reminder))
                .setContentText(summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion())
                .setContentIntent(ReminderIntents.openToday(context))
                .setAutoCancel(true)
                // The label and the summary are plan content: no button made from a link or a number.
                .setAllowSystemGeneratedContextualActions(false)
                .addExtras(Bundle().apply { putString(EXTRA_DATE, reminder.date.toString()) })
                .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    override fun shownDate(): LocalDate? =
        shown()?.extras?.getString(EXTRA_DATE)?.let {
            try {
                LocalDate.parse(it)
            } catch (ignored: DateTimeException) {
                null
            }
        }

    override fun shows(reminder: Reminder): Boolean {
        val extras = shown()?.extras ?: return false
        return extras.getString(EXTRA_DATE) == reminder.date.toString() &&
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == titleOf(reminder) &&
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == reminder.dayType.summary
    }

    override fun cancel() {
        manager.cancel(NOTIFICATION_ID)
    }

    /** The reminder the app shows now, or null. */
    private fun shown(): Notification? =
        manager.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID && it.tag == null }?.notification

    /** "<label> at <start time>", the start in the device's 12 or 24 hour format. */
    private fun titleOf(reminder: Reminder): String {
        val locale = context.resources.configuration.locales[0]
        val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
        val start = clockText(reminder.start, DateFormat.getBestDateTimePattern(locale, skeleton), locale)
        return context.getString(R.string.reminder_title, isolate(reminder.dayType.label), start)
    }

    /** What a lock screen that hides content shows instead: the app's own words, nothing of the plan. */
    private fun publicVersion(): Notification =
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(context.getString(R.string.reminder_public))
            .build()

    /** Creates the reminder channel; creating one that exists changes nothing the user set. */
    fun createChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.channel_reminders))
                .setDescription(context.getString(R.string.channel_reminders_description))
                .build(),
        )
    }

    /** The channel id, the notification id, and the extra that names the session's date. */
    companion object {
        /** The session reminders. */
        const val CHANNEL = "session_reminders"

        /** The id of the one reminder notification; the timer's is 8. */
        const val NOTIFICATION_ID = 9

        /** The ISO date of the session the reminder describes. */
        const val EXTRA_DATE = "com.infiniteroomlabs.yawta.extra.REMINDER_DATE"
    }
}
