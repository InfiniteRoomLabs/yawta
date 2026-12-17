package com.infiniteroomlabs.yawta.alerts

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.text.format.DateFormat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.clockText
import java.time.DateTimeException
import java.time.LocalDate

/** The session reminder's notification (spec F-15, section 7): one at a time, which each post replaces. */
interface ReminderNotices {
    /**
     * Whether a reminder can show: the notification permission (API 33 and later), the app's
     * notifications on, and the reminders' own channel not switched off in the system settings.
     */
    fun permitted(): Boolean

    /** Shows [reminder], replacing a reminder that shows; nothing when the app may not post. */
    fun show(reminder: Reminder)

    /** The date of the session the reminder that shows describes, or null when none shows. */
    fun shownDate(): LocalDate?

    /** Whether the reminder that shows describes [reminder]'s session: the same date, label, start, and summary. */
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
 * The notification keeps what it describes as extras (the session's date, label, start, and summary as
 * the plan has them), so the scheduler can remove it once it is no longer true of the current plan. The
 * title is not compared: it is written another way after a change of the 12 or 24 hour format or of
 * the language, and the reminder is as true as before.
 *
 * @param context the application context.
 */
class SystemReminderNotices(
    private val context: Context,
) : ReminderNotices {
    private val manager = NotificationManagerCompat.from(context)

    override fun permitted(): Boolean = mayPost(context) && channelOn(context)

    override fun show(reminder: Reminder) {
        val summary = reminder.dayType.summary
        val notification =
            planNotice(context, CHANNEL, R.drawable.ic_notification_reminder, ReminderIntents.openToday(context))
                .setContentTitle(titleOf(reminder))
                .setContentText(summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setPublicVersion(publicVersion())
                .setAutoCancel(true)
                .addExtras(described(reminder))
                .build()
        postWhenPermitted(context, NOTIFICATION_ID, notification, ::createChannel)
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
        val shown = shown()?.extras ?: return false
        val wanted = described(reminder)
        return DESCRIBED.all { shown.getString(it) == wanted.getString(it) }
    }

    /** The session [reminder] describes, as the plan writes it. */
    private fun described(reminder: Reminder): Bundle =
        Bundle().apply {
            putString(EXTRA_DATE, reminder.date.toString())
            putString(EXTRA_LABEL, reminder.dayType.label)
            putString(EXTRA_START, reminder.start.toString())
            putString(EXTRA_SUMMARY, reminder.dayType.summary)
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

    /** The channel id and whether it is on, the notification id, and the extras that name the session. */
    companion object {
        /** The session reminders. */
        const val CHANNEL = "session_reminders"

        /** The id of the one reminder notification; the timer's is 8. */
        const val NOTIFICATION_ID = 9

        /** The ISO date of the session the reminder describes. */
        const val EXTRA_DATE = "com.infiniteroomlabs.yawta.extra.REMINDER_DATE"

        private const val EXTRA_LABEL = "com.infiniteroomlabs.yawta.extra.REMINDER_LABEL"
        private const val EXTRA_START = "com.infiniteroomlabs.yawta.extra.REMINDER_START"
        private const val EXTRA_SUMMARY = "com.infiniteroomlabs.yawta.extra.REMINDER_SUMMARY"
        private val DESCRIBED = listOf(EXTRA_DATE, EXTRA_LABEL, EXTRA_START, EXTRA_SUMMARY)

        /**
         * Whether the user left the reminders' channel on: a channel switched off in the system
         * settings shows nothing. True while no reminder has made the channel yet.
         */
        fun channelOn(context: Context): Boolean =
            NotificationManagerCompat.from(context).getNotificationChannelCompat(CHANNEL)?.importance !=
                NotificationManagerCompat.IMPORTANCE_NONE
    }
}
