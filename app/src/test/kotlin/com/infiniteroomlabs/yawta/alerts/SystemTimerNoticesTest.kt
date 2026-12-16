package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.ui.iso
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The timer's notifications (spec F-10, section 7) against Robolectric's notification manager. */
@RunWith(AndroidJUnit4::class)
class SystemTimerNoticesTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val manager = application.getSystemService(NotificationManager::class.java)
    private val shadow get() = shadowOf(manager)

    private var elapsedNow = 5_000_000L
    private var wallNow = 1_800_000_000_000L
    private val notices = SystemTimerNotices(application, ElapsedTime { elapsedNow }) { wallNow }

    private val rest = Timer("Rest", seconds = 60, endsAtMs = 5_045_000L, bootCount = 3)

    @Before
    fun allowNotifications() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadow.setNotificationsEnabled(true)
    }

    private fun only(): Notification = shadow.allNotifications.single()

    private fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun happy_the_countdown_is_silent_ongoing_counts_down_to_the_end_and_has_a_stop_action() {
        notices.showRunning(rest)

        val notification = only()
        assertEquals(SystemTimerNotices.CHANNEL_RUNNING, notification.channelId)
        assertEquals(iso("Rest"), notification.title())
        assertTrue("ongoing", notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals("the end, 45 seconds from now on the wall clock", wallNow + 45_000L, notification.`when`)
        val stop = notification.actions.single()
        assertEquals("Stop", stop.title.toString())
        val intent = shadowOf(stop.actionIntent)
        assertTrue(intent.isBroadcast && intent.isImmutable)
        assertEquals(TimerIntents.ACTION_STOP, intent.savedIntent.action)
        assertNotNull("a tap opens the app", notification.contentIntent)
        assertTrue(shadowOf(notification.contentIntent).isImmutable)
    }

    @Test
    fun happy_the_finished_alert_replaces_the_countdown_on_the_silent_or_the_sound_channel() {
        notices.showRunning(rest)
        notices.showFinished(rest, sound = false)

        val silent = only()
        assertEquals(SystemTimerNotices.CHANNEL_FINISHED, silent.channelId)
        assertEquals("${iso("Rest")} finished", silent.title())
        assertTrue("it goes when tapped", silent.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertFalse(silent.flags and Notification.FLAG_ONGOING_EVENT != 0)

        notices.showFinished(rest, sound = true)
        assertEquals(SystemTimerNotices.CHANNEL_FINISHED_SOUND, only().channelId)
    }

    @Test
    fun happy_the_channels_are_a_silent_low_countdown_and_two_high_alerts_that_vibrate() {
        notices.createChannels()

        val running = manager.getNotificationChannel(SystemTimerNotices.CHANNEL_RUNNING)
        assertEquals(NotificationManager.IMPORTANCE_LOW, running.importance)
        assertNull(running.sound)
        assertFalse(running.shouldVibrate())
        val finished = manager.getNotificationChannel(SystemTimerNotices.CHANNEL_FINISHED)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, finished.importance)
        assertNull("no sound unless Settings says so", finished.sound)
        assertTrue(finished.shouldVibrate())
        assertArrayEquals(longArrayOf(0L, 200L), finished.vibrationPattern)
        val withSound = manager.getNotificationChannel(SystemTimerNotices.CHANNEL_FINISHED_SOUND)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, withSound.importance)
        assertNotNull(withSound.sound)
        assertTrue(withSound.shouldVibrate())
    }

    @Test
    fun raging_the_clock_set_back_an_hour_during_a_timer_moves_the_shown_end_with_it_and_not_the_time_left() {
        notices.showRunning(rest)
        assertEquals(wallNow + 45_000L, only().`when`)

        // Ten seconds later the clock is set back an hour, and the countdown is posted again.
        elapsedNow += 10_000L
        wallNow += 10_000L - HOUR_MS
        notices.showRunning(rest)

        assertEquals("still 35 seconds left on the new clock", wallNow + 35_000L, only().`when`)
    }

    @Test
    fun sad_without_the_notification_permission_nothing_is_posted() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notices.showRunning(rest)
        notices.showFinished(rest, sound = true)

        assertEquals(0, shadow.size())
    }

    @Test
    fun sad_with_the_app_s_notifications_turned_off_nothing_is_posted() {
        shadow.setNotificationsEnabled(false)

        notices.showRunning(rest)
        notices.showFinished(rest, sound = false)

        assertEquals(0, shadow.size())
    }

    @Test
    fun happy_cancel_removes_the_timer_notification() {
        notices.showRunning(rest)

        notices.cancel()

        assertEquals(0, shadow.size())
    }

    @Test
    fun raging_a_label_with_a_right_to_left_override_cannot_reorder_the_app_s_words() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE)
        val pop = Char(POP_DIRECTIONAL_ISOLATE)
        // A stray pop would end the app's isolate early; it is dropped, and the override stays inside.
        val label = "${pop}Rest$override"

        notices.showFinished(rest.copy(label = label), sound = false)

        assertEquals("${iso("Rest$override")} finished", only().title())
    }

    @Test
    fun edge_the_longest_label_is_shown_whole() {
        val label = "x".repeat(80)

        notices.showRunning(rest.copy(label = label))

        assertEquals(iso(label), only().title())
    }

    @Test
    fun raging_the_system_may_not_make_a_button_from_a_link_in_a_label() {
        val link = rest.copy(label = "https://example.com")

        notices.showRunning(link)
        assertFalse(only().allowSystemGeneratedContextualActions)
        notices.showFinished(link, sound = false)

        assertFalse(only().allowSystemGeneratedContextualActions)
    }

    @Test
    fun happy_a_lock_screen_that_hides_content_gets_the_app_s_words_and_no_label() {
        notices.showRunning(rest)
        assertEquals(Notification.VISIBILITY_PRIVATE, only().visibility)
        assertEquals("Timer running", only().publicVersion.title())
        notices.showFinished(rest, sound = false)

        assertEquals(Notification.VISIBILITY_PRIVATE, only().visibility)
        assertEquals("Timer finished", only().publicVersion.title())
    }

    private companion object {
        const val POP_DIRECTIONAL_ISOLATE = 0x2069
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
        const val HOUR_MS = 3_600_000L
    }
}
