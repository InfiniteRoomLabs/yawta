package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicReference

/**
 * The timer's receiver and the whole alert path (spec section 7) in the app's own container: the
 * real stores in the app's files, Robolectric's alarm manager and notification manager, and the
 * receiver driven by broadcast intents. No activity is started, so the app is not in the foreground.
 */
@RunWith(AndroidJUnit4::class)
class TimerReceiverTest {
    private val app: YawtaApplication = ApplicationProvider.getApplicationContext()
    private val container get() = app.container
    private val timers get() = container.timers
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    // What the timer store holds, as a collector on another thread last saw it. A read that blocks
    // the main thread could wait for ever: the controller's first read of the store runs on the
    // main thread, and the store's first read is one for all its readers (CI, twice).
    private val latest = AtomicReference<Timer?>()

    @Volatile
    private var read = false
    private val watching = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun allowNotifications() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
        watching.launch {
            container.timerStore.timer.collect {
                latest.set(it)
                read = true
            }
        }
    }

    @After
    fun stopWatching() = watching.cancel()

    /** Runs the main looper until [done] holds; the stores write on other threads. */
    private fun settle(
        timeoutS: Long = TIMEOUT_S,
        done: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + Duration.ofSeconds(timeoutS).toNanos()
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done() || System.nanoTime() > deadline) break
            Thread.sleep(POLL_MS)
        }
        assertTrue("timed out", done())
    }

    /** Whether the store has been read and holds a timer for which [holds] is true. */
    private fun stored(holds: (Timer?) -> Boolean): Boolean = read && holds(latest.get())

    private fun send(intent: Intent) {
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun explicit(action: String?): Intent = Intent(action).setClass(app, TimerReceiver::class.java)

    private fun only(): Notification = notifications.allNotifications.single()

    private fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun startRest(seconds: Int): Timer {
        timers.start("Rest", seconds)
        settle { stored { it != null } }
        return (timers.status.value as TimerStatus.Running).timer
    }

    @Test
    fun happy_the_stop_action_stops_the_timer_and_leaves_nothing_scheduled_stored_or_shown() {
        startRest(60)
        assertEquals(SystemTimerNotices.CHANNEL_RUNNING, only().channelId)
        assertEquals(1, alarms.scheduledAlarms.size)

        send(explicit(TimerIntents.ACTION_STOP))
        settle { stored { it == null } }

        assertEquals(TimerStatus.Idle, timers.status.value)
        assertEquals(0, alarms.scheduledAlarms.size)
        assertEquals(0, notifications.size())
    }

    @Test
    fun happy_away_from_the_app_the_end_replaces_the_countdown_with_the_finished_alert_once() {
        val timer = startRest(30)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        settle { stored { it == null } }

        assertEquals(TimerStatus.Finished(timer), timers.status.value)
        assertEquals(SystemTimerNotices.CHANNEL_FINISHED, only().channelId)
        assertEquals("${iso("Rest")} finished", only().title())
        assertEquals("the end alarm is removed with it", 0, alarms.scheduledAlarms.size)
    }

    @Test
    fun corner_the_end_alarm_that_starts_a_new_process_posts_the_finished_alert() {
        // What a killed process left: a timer that has ended by now. Nothing has made the timer yet.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        val ended = Timer("Rest", 1, SystemClock.elapsedRealtime() - 1L, systemBootCount(app.contentResolver).current())
        runBlocking { withTimeout(TIMEOUT_S * MS) { container.timerStore.save(ended) } }

        send(explicit(TimerIntents.ACTION_END))
        settle { stored { it == null } }

        assertEquals(TimerStatus.Finished(ended), timers.status.value)
        assertEquals("${iso("Rest")} finished", only().title())
    }

    @Test
    fun raging_actions_and_extras_the_receiver_does_not_expect_are_ignored() {
        val timer = startRest(60)
        val before = only()

        for (action in listOf(
            null,
            "",
            "com.infiniteroomlabs.yawta.action.TIMER_START",
            Intent.ACTION_BOOT_COMPLETED,
        )) {
            send(explicit(action).putExtra("label", "Spoofed").putExtra("seconds", 1))
        }
        // The end action with extras of its own: they are not read, and the timer is not over.
        send(
            explicit(TimerIntents.ACTION_END)
                .putExtra("label", "Spoofed")
                .putExtra("endsAtElapsedMs", 0L)
                .putExtra("bootCount", 0),
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(TimerStatus.Running(timer), timers.status.value)
        settle { stored { it == timer } }
        assertEquals(
            "the early end alarm is set again for the real end",
            timer.endsAtMs,
            alarms.scheduledAlarms.single().triggerAtMs,
        )
        assertEquals(before.channelId, only().channelId)
        assertEquals(iso("Rest"), only().title())
    }

    @Test
    fun raging_a_thousand_timer_starts_in_a_row_leave_exactly_one_alarm_and_one_notification() {
        repeat(THOUSAND) { timers.start("Hold $it", 1 + it % 60) }
        // The first start waits for the store's first read; the others run after it, in order.
        settle { (timers.status.value as? TimerStatus.Running)?.timer?.label == "Hold ${THOUSAND - 1}" }

        val last = (timers.status.value as TimerStatus.Running).timer
        assertEquals("Hold ${THOUSAND - 1}", last.label)
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(last.endsAtMs, alarms.scheduledAlarms.single().triggerAtMs)
        assertEquals(1, notifications.size())
        assertEquals(iso(last.label), only().title())
        // The thousand writes reach the file in order, each a file written and renamed; the last stays.
        settle(timeoutS = THOUSAND_WRITES_S) { stored { it == last } }
    }

    @Test
    fun edge_a_time_zone_change_and_a_clock_change_broadcast_during_a_timer_move_nothing() {
        val zone = TimeZone.getDefault()
        try {
            val timer = startRest(60)
            val alarm = alarms.scheduledAlarms.single()

            // Robolectric refuses to set its clock back (SystemClock.setCurrentTimeMillis returns
            // false), so the clock itself is changed on the managed device (spec section 17, X-4).
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
            app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(59))

            assertEquals(timer.endsAtMs, alarms.scheduledAlarms.single().triggerAtMs)
            assertEquals(alarm.getType(), alarms.scheduledAlarms.single().getType())
            assertEquals(TimerStatus.Running(timer), timers.status.value)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            settle { stored { it == null } }
            assertEquals(
                "it ends on the elapsed time, 60 seconds after it started",
                TimerStatus.Finished(timer),
                timers.status.value,
            )
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun raging_a_clock_set_during_a_timer_posts_the_countdown_again_from_the_new_clock() {
        val timer = startRest(60)
        // Robolectric's wall clock cannot be set back (nor `System.currentTimeMillis` moved), so the
        // test shows the post itself: the countdown is gone, the clock is set, and it is back. The
        // end it shows on the new clock is `SystemTimerNoticesTest`'s; the device test set the clock
        // back an hour (spec section 7).
        app.getSystemService(NotificationManager::class.java).cancelAll()
        assertEquals(0, notifications.size())

        app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(SystemTimerNotices.CHANNEL_RUNNING, only().channelId)
        assertEquals(TimerStatus.Running(timer), timers.status.value)
        assertEquals(timer.endsAtMs, alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun sad_without_the_permission_the_timer_runs_and_ends_and_nothing_is_posted() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val timer = startRest(5)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        settle { stored { it == null } }

        assertEquals(TimerStatus.Finished(timer), timers.status.value)
        assertEquals(0, notifications.size())
        assertNull(alarms.scheduledAlarms.firstOrNull())
    }

    private fun iso(text: String): String = "${Char(FIRST_STRONG_ISOLATE)}$text${Char(POP_DIRECTIONAL_ISOLATE)}"

    private companion object {
        const val TIMEOUT_S = 10L
        const val MS = 1_000L
        const val POLL_MS = 10L
        const val THOUSAND = 1000
        const val THOUSAND_WRITES_S = 120L
        const val FIRST_STRONG_ISOLATE = 0x2068
        const val POP_DIRECTIONAL_ISOLATE = 0x2069
    }
}
