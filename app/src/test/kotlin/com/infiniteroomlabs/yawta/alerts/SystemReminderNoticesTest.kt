package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.ui.iso
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneOffset

/** The session reminder's notification (spec F-15, section 7) against Robolectric's notification manager. */
@RunWith(AndroidJUnit4::class)
class SystemReminderNoticesTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val manager = application.getSystemService(NotificationManager::class.java)
    private val shadow get() = shadowOf(manager)
    private val notices = SystemReminderNotices(application)

    @Before
    fun allowNotifications() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadow.setNotificationsEnabled(true)
        Settings.System.putString(application.contentResolver, Settings.System.TIME_12_24, "12")
    }

    private fun reminder(
        label: String = "Lift",
        summary: String = "Strength circuit.",
        start: String = "18:00",
        date: LocalDate = LocalDate.of(2026, 12, 16),
    ): Reminder {
        val json =
            PlanFixtures
                .minimal()
                .edit("/dayTypes/day/label", str(label))
                .edit("/dayTypes/day/summary", str(summary))
                .edit("/dayTypes/day/session", buildJsonObject { put("start", start) })
        return Reminders.on(PlanFixtures.planOf(PlanFixtures.parse(json)), 30, date, ZoneOffset.UTC)!!
    }

    private fun only(): Notification = shadow.allNotifications.single()

    private fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text(): String? = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    @Test
    fun happy_the_reminder_reads_label_at_start_time_with_the_summary_on_its_own_channel() {
        notices.show(reminder())

        val notification = only()
        assertEquals(SystemReminderNotices.CHANNEL, notification.channelId)
        assertEquals("${iso("Lift")} at 6:00 PM", notification.title())
        assertEquals("Strength circuit.", notification.text())
        assertEquals("Strength circuit.", notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        assertEquals(Notification.CATEGORY_REMINDER, notification.category)
        assertTrue("it goes when tapped", notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertFalse(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("2026-12-16", notification.extras.getString(SystemReminderNotices.EXTRA_DATE))
        val tap = shadowOf(notification.contentIntent)
        assertTrue(tap.isActivity && tap.isImmutable)
        assertEquals(ReminderIntents.ACTION_SHOW_TODAY, tap.savedIntent.action)
    }

    @Test
    fun happy_the_start_follows_the_devices_24_hour_setting() {
        Settings.System.putString(application.contentResolver, Settings.System.TIME_12_24, "24")

        notices.show(reminder(start = "07:05"))

        assertEquals("${iso("Lift")} at 07:05", only().title())
    }

    @Test
    fun happy_the_channel_has_default_importance() {
        notices.createChannel()

        val channel = manager.getNotificationChannel(SystemReminderNotices.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertEquals("Session reminders", channel.name.toString())
    }

    @Test
    fun raging_plan_text_cannot_reorder_the_apps_words_or_reach_a_hidden_lock_screen() {
        // A right-to-left override and a stray pop in the label; a link and a number in the summary.
        val override = Char(RLO).toString()
        val pop = Char(PDI).toString()
        notices.show(reminder(label = "Lift${pop}${override}Now", summary = "Call 555 0100 or see example.org"))

        val notification = only()
        assertTrue(
            "the label is isolated inside the app's sentence",
            notification.title()!!.startsWith(Char(FSI).toString()),
        )
        assertTrue(notification.title()!!.endsWith(" at 6:00 PM"))
        assertEquals("the stray pop is dropped", 1, notification.title()!!.count { it == Char(PDI) })
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        val public = notification.publicVersion!!
        assertEquals("Session reminder", public.title())
        assertNull("nothing of the plan on a hidden lock screen", public.text())
        assertFalse(
            "no button made from a link or a number",
            notification.allowSystemGeneratedContextualActions,
        )
    }

    @Test
    fun sad_without_the_permission_or_with_notifications_off_nothing_is_posted() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(notices.permitted())
        notices.show(reminder())
        assertEquals(0, shadow.size())

        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadow.setNotificationsEnabled(false)
        assertFalse(notices.permitted())
        notices.show(reminder())
        assertEquals(0, shadow.size())

        shadow.setNotificationsEnabled(true)
        assertTrue(notices.permitted())
        notices.show(reminder())
        assertEquals("the trigger works once allowed", 1, shadow.size())
    }

    @Test
    fun happy_a_shown_reminder_is_known_by_its_date_and_what_it_says() {
        assertNull(notices.shownDate())
        val lift = reminder()
        notices.show(lift)

        assertEquals(LocalDate.of(2026, 12, 16), notices.shownDate())
        assertTrue(notices.shows(lift))
        assertFalse("another label", notices.shows(reminder(label = "Walk")))
        assertFalse("another summary", notices.shows(reminder(summary = "Other.")))
        assertFalse("another start", notices.shows(reminder(start = "19:00")))
        assertFalse("another date", notices.shows(reminder(date = LocalDate.of(2026, 12, 17))))
        notices.cancel()
        assertNull(notices.shownDate())
        assertFalse(notices.shows(lift))
    }

    @Test
    fun raging_a_thousand_reminders_in_a_row_leave_one_notification_beside_the_timers() {
        SystemTimerNotices(application, { 0L }) { 0L }.showFinished(Timer("Rest", 60, 60_000L, 1), sound = false)

        repeat(THOUSAND) { notices.show(reminder(label = "Day $it")) }

        assertEquals("one reminder and the timer's alert", 2, shadow.size())
        notices.cancel()
        assertEquals(
            "cancelling the reminder leaves the timer's",
            SystemTimerNotices.CHANNEL_FINISHED,
            only().channelId,
        )
    }

    private companion object {
        const val FSI = 0x2068
        const val PDI = 0x2069
        const val RLO = 0x202E
        const val THOUSAND = 1000
    }
}
