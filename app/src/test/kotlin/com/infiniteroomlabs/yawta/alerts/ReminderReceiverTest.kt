package com.infiniteroomlabs.yawta.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import com.infiniteroomlabs.yawta.ui.iso
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The reminder's two receivers and the whole reminder path (spec F-15, section 7) in the app's own
 * container: the real plan and settings stores in the app's files, Robolectric's alarm and
 * notification managers, and the receivers driven by broadcast intents. The container's clock is the
 * real one, so each plan's session is placed a few minutes from now.
 */
@RunWith(AndroidJUnit4::class)
class ReminderReceiverTest {
    private val app: YawtaApplication = ApplicationProvider.getApplicationContext()
    private val container get() = app.container
    private val alarmManager get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val activePlan: File get() = File(app.filesDir, "plan/active.json")

    @Before
    fun allowNotifications() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.setNotificationsEnabled(true)
    }

    // A step still running after Robolectric has torn the app down fails on it, and that failure
    // surfaces in a later test (CLAUDE.md Gotchas): the receivers' steps end before the test does.
    @After
    fun drain() {
        runBlocking { withTimeout(TIMEOUT_S * MS) { container.reminders.syncNow() } }
    }

    /** Runs the main looper until [done] holds; the reminders' work runs on other threads. */
    private fun settle(done: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(TIMEOUT_S).toNanos()
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done() || System.nanoTime() > deadline) break
            Thread.sleep(POLL_MS)
        }
        assertTrue("timed out", done())
    }

    private fun send(intent: Intent) {
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun alarm(action: String? = ReminderIntents.ACTION_REMINDER): Intent =
        Intent(action).setClass(app, ReminderReceiver::class.java)

    private fun event(action: String?): Intent = Intent(action).setClass(app, SystemEventReceiver::class.java)

    /** The reminder alarm, if one is set: the only wall-clock alarm (the timer's is on the elapsed time). */
    private fun reminderAlarm(): ScheduledAlarm? =
        alarmManager.scheduledAlarms.singleOrNull { it.getType() == AlarmManager.RTC_WAKEUP }

    private fun reminderNotification(): Notification? =
        notifications.allNotifications.singleOrNull { it.channelId == SystemReminderNotices.CHANNEL }

    private fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /** A plan whose every day has a session at [start] with [label]. */
    private fun planJson(
        start: LocalTime,
        label: String = "Lift",
    ): JsonElement = PlanFixtures.everyDay(start.format(HH_MM), label)

    /** The bytes of [planJson], as the active plan holds them. */
    private fun planOf(
        start: LocalTime,
        label: String = "Lift",
    ): ByteArray = PlanFixtures.bytesOf(planJson(start, label))

    private fun install(
        start: LocalTime,
        label: String = "Lift",
    ) {
        activePlan.parentFile?.mkdirs()
        activePlan.writeBytes(planOf(start, label))
    }

    private fun turnOn(lead: Int = 15) {
        runBlocking {
            withTimeout(TIMEOUT_S * MS) {
                container.settingsStore.setReminders(true)
                container.settingsStore.setReminderLead(lead)
                // On since an earlier session: the state the app is in from its first step on.
                container.settingsStore.setLastReminder(ReminderId(LocalDate.of(2020, 1, 1), LocalTime.NOON, "Earlier"))
            }
        }
    }

    /** A session start whose reminder, with a 15 minute lead, was due [ago] minutes ago and is timely. */
    private fun dueStart(
        ago: Long = 5,
        now: LocalTime = minuteNow(),
    ): LocalTime = now.plusMinutes(LEAD - ago)

    /** One reading of the clock's minute; a test that needs more than one start takes it once and passes it on. */
    private fun minuteNow(): LocalTime = LocalTime.now(Clock.systemDefaultZone()).truncatedTo(ChronoUnit.MINUTES)

    /** The epoch milliseconds of the next reminder of the active plan with a 15 minute lead, by the real clock. */
    private fun nextReminderMs(): Long =
        Reminders.next(container.planStore.current()!!, LEAD.toInt(), Clock.systemDefaultZone())!!.at.toEpochMilli()

    @Test
    fun happy_the_alarm_shows_the_reminder_that_is_due_and_sets_the_next_one() {
        install(dueStart(), label = "Lift")
        turnOn()

        send(alarm())
        settle { reminderNotification() != null && reminderAlarm() != null }

        assertTrue(reminderNotification()!!.title()!!.startsWith("${iso("Lift")} at "))
        val next = reminderAlarm()!!
        assertEquals(AlarmManager.RTC_WAKEUP, next.getType())
        assertEquals("tomorrow's, strictly after now", nextReminderMs(), next.triggerAtMs)
        assertTrue(next.triggerAtMs > System.currentTimeMillis())
    }

    @Test
    fun raging_actions_and_extras_the_receivers_do_not_expect_are_ignored() {
        install(dueStart(), label = "Lift")
        turnOn()
        val strangers = listOf(null, "", TimerIntents.ACTION_END, "com.infiniteroomlabs.yawta.action.REMINDER_NOW")
        for (action in strangers) send(alarm(action).putExtra("label", "Spoofed"))
        for (action in strangers + Intent.ACTION_LOCALE_CHANGED + ReminderIntents.ACTION_REMINDER) send(event(action))
        // Had a receiver acted on one of them, it would have set the alarm (a reminder is due and
        // timely, so the alarm receiver would also have posted it) within these seconds.
        val deadline = System.nanoTime() + Duration.ofMillis(ABSENCE_WAIT_MS).toNanos()
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("nothing was scheduled by them", null, reminderAlarm())
            assertEquals("nothing was posted by them", null, reminderNotification())
            Thread.sleep(POLL_MS)
        }

        // The real action with extras of its own: they are not read.
        send(
            alarm()
                .putExtra("label", "Spoofed")
                .putExtra(SystemReminderNotices.EXTRA_DATE, "1999-01-01")
                .putExtra("at", 0L),
        )
        settle { reminderNotification() != null }

        val shown = reminderNotification()!!
        assertTrue(shown.title()!!.startsWith("${iso("Lift")} at "))
        assertFalse(shown.title()!!.contains("Spoofed"))
        assertFalse(shown.extras.getString(SystemReminderNotices.EXTRA_DATE) == "1999-01-01")
    }

    @Test
    fun happy_each_of_the_four_system_events_brings_the_alarm_in_step() {
        install(dueStart(ago = -60), label = "Lift")
        turnOn()
        // The scheduler's own first step (made on first use) is done before the events are sent.
        runBlocking { withTimeout(TIMEOUT_S * MS) { container.reminders.syncNow() } }
        settle { reminderAlarm() != null }
        Thread.sleep(SETTLE_MS)
        for (action in SystemEventReceiver.ACTIONS) {
            app.getSystemService(AlarmManager::class.java).cancel(ReminderIntents.alarm(app))
            assertEquals(null, reminderAlarm())

            send(event(action))
            settle { reminderAlarm() != null }

            assertEquals(action, nextReminderMs(), reminderAlarm()!!.triggerAtMs)
        }
        assertEquals(4, SystemEventReceiver.ACTIONS.size)
    }

    @Test
    fun corner_an_alarm_and_a_reminder_a_dead_process_left_go_when_reminders_are_off() {
        // Left by a process that died: this one has not made its scheduler, which would follow the
        // settings by itself, so only the receiver can bring them in step.
        install(dueStart(), label = "Lift")
        val clock = Clock.systemDefaultZone()
        val left = Reminders.on(container.planStore.current()!!, LEAD.toInt(), LocalDate.now(clock), clock.zone)!!
        SystemReminderNotices(app).show(left)
        app
            .getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + HOUR_MS, ReminderIntents.alarm(app))
        assertTrue(reminderNotification() != null && reminderAlarm() != null)

        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderNotification() == null && reminderAlarm() == null }
    }

    @Test
    fun raging_boot_with_a_corrupt_plan_file_removes_the_alarm_and_the_samples_comes_once_the_screen_told_the_user() {
        activePlan.parentFile?.mkdirs()
        activePlan.writeText("{ not a plan")
        turnOn(lead = 30)
        // The alarm of the plan the file held before.
        app
            .getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + HOUR_MS, ReminderIntents.alarm(app))

        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderAlarm() == null }

        assertTrue("the screen sets it aside and tells the user, not the receiver", activePlan.isFile)
        assertTrue(container.planStore.read().recovered)
        settle { reminderAlarm() != null }
        val sample = Reminders.next(PlanFixtures.samplePlan, 30, Clock.systemDefaultZone())!!
        assertEquals(sample.at.toEpochMilli(), reminderAlarm()!!.triggerAtMs)
    }

    @Test
    fun raging_boot_with_a_corrupt_settings_file_resets_it_and_schedules_nothing() {
        val settings = File(app.filesDir, "datastore/settings.json")
        settings.parentFile?.mkdirs()
        settings.writeText("""{"version":1000e2147483647,"remindersEnabled":true}""")
        install(dueStart(), label = "Lift")
        app
            .getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + HOUR_MS, ReminderIntents.alarm(app))

        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderAlarm() == null }

        assertTrue("reset, with the one-shot message", container.storeResets.pending.value)
        assertTrue(
            "the next process tells it, also when this one ends before the app is opened",
            StoreResets(File(app.filesDir, "datastore/reset")).pending.value,
        )
        assertEquals(0, notifications.size())
    }

    @Test
    fun edge_boot_leaves_a_stored_timer_from_an_earlier_boot_to_the_timer_rules() {
        val timerFile = File(app.filesDir, "datastore/timer.json")
        timerFile.parentFile?.mkdirs()
        val text = """{"version":1,"timer":{"label":"Rest","seconds":60,"endsAtElapsedMs":61000,"bootCount":1}}"""
        timerFile.writeText(text)
        install(dueStart(ago = -60))
        turnOn()

        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderAlarm() != null }

        assertEquals("the receiver does not touch the timer", text, timerFile.readText())
        assertEquals(1, alarmManager.scheduledAlarms.size)
    }

    @Test
    fun happy_a_restore_of_the_sample_brings_the_alarm_to_the_samples_next_reminder() {
        val clock = Clock.systemDefaultZone()
        val sample = Reminders.next(PlanFixtures.samplePlan, LEAD.toInt(), clock)!!.at
        // A plan whose next reminder is not the sample's, so that the alarm's move proves the step.
        // One reading of the minute for both starts: two readings that straddled a minute made the
        // plan that was installed another one than the plan that was checked against the sample.
        val now = minuteNow()
        val ago =
            listOf(-60L, -120L).first { minutes ->
                val plan = PlanFixtures.planOf(PlanFixtures.parse(planJson(dueStart(minutes, now))))
                Reminders.next(plan, LEAD.toInt(), clock)!!.at != sample
            }
        install(dueStart(ago, now), label = "Lift")
        turnOn()
        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderAlarm()?.triggerAtMs == nextReminderMs() }

        container.planStore.restoreSample()

        settle { reminderAlarm()?.triggerAtMs == sample.toEpochMilli() }
    }

    @Test
    fun corner_an_import_while_a_timer_runs_and_a_reminder_is_pending_moves_only_the_reminder() {
        // Both plans start from one reading of the clock: a second reading, a minute later than
        // the first, made the expected time an hour and a minute later and the settle time out.
        val first = dueStart(ago = -60)
        install(first, label = "Lift")
        turnOn()
        send(event(Intent.ACTION_BOOT_COMPLETED))
        settle { reminderAlarm() != null }
        val before = reminderAlarm()!!.triggerAtMs
        container.timers.start("Hold", 60)
        settle { container.timers.status.value is TimerStatus.Running }
        val timer = (container.timers.status.value as TimerStatus.Running).timer

        // An import of a plan whose session is an hour later.
        val later = planOf(first.plusMinutes(HOUR_MINUTES), label = "Walk")
        container.planStore.replace(candidateOf(later))
        settle { reminderAlarm()?.triggerAtMs == before + HOUR_MS }

        assertEquals(TimerStatus.Running(timer), container.timers.status.value)
        val timerAlarm = alarmManager.scheduledAlarms.single { it.getType() == AlarmManager.ELAPSED_REALTIME_WAKEUP }
        assertEquals(timer.endsAtMs, timerAlarm.triggerAtMs)
        assertEquals(2, alarmManager.scheduledAlarms.size)
    }

    private companion object {
        const val TIMEOUT_S = 20L
        const val MS = 1_000L
        const val POLL_MS = 10L
        const val SETTLE_MS = 500L
        const val ABSENCE_WAIT_MS = 5_000L
        const val LEAD = 15L
        const val HOUR_MS = 3_600_000L
        const val HOUR_MINUTES = 60L
        val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
