package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.domain.timer.BootCount
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one timer of the process (spec F-07, F-10, section 7) with an end alarm, notifications, and
 * stores in memory, on a virtual clock: the elapsed time is the test scheduler's time, so a wait
 * on it and the timer's end move together.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TimerControllerTest {
    private val scheduler = TestCoroutineScheduler()
    private val scopes = mutableListOf<CoroutineScope>()
    private val alarm = FakeEndAlarm()
    private val notices = FakeNotices()
    private val foreground = MutableStateFlow(true)
    private var vibrations = 0
    private var bootCount: Int? = BOOT

    // Time that passed while the device slept, which no wait in the process counts.
    private var slept = 0L

    private val now: Long get() = BOOTED_AT + scheduler.currentTime + slept

    /** A controller as a new process makes one, over [store] and [settings]. */
    private fun controller(
        store: FakeTimerStore = FakeTimerStore(),
        settings: FakeSettingsStore = FakeSettingsStore(),
    ): TimerController {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler)).also { scopes += it }
        val device =
            TimerDevice(
                alarm = alarm,
                notices = notices,
                vibrate = { vibrations++ },
                elapsed = ElapsedTime { now },
                bootCount = BootCount { bootCount },
            )
        return TimerController(store, settings, device, foreground, scope) { "Rest" }.also { scheduler.runCurrent() }
    }

    @After
    fun endScopes() = scopes.forEach { it.cancel() }

    private fun advance(ms: Long) {
        scheduler.advanceTimeBy(ms)
        scheduler.runCurrent()
    }

    private fun running(timer: Timer) = TimerStatus.Running(timer)

    @Test
    fun happy_a_started_timer_runs_at_once_sets_one_end_alarm_and_is_stored() {
        val store = FakeTimerStore()
        val timers = controller(store)

        timers.start("Plank hold", 20)

        val timer = Timer("Plank hold", 20, now + 20_000L, BOOT)
        assertEquals("shown before the call returns", running(timer), timers.status.value)
        assertEquals(timer.endsAtMs, alarm.at)
        assertEquals(timer, store.stored.value)
        assertNull("no notification while the app is in the foreground", notices.shown)
    }

    @Test
    fun happy_in_the_foreground_the_end_shows_finished_vibrates_once_and_the_bar_hides_four_seconds_later() {
        val store = FakeTimerStore()
        val timers = controller(store)
        timers.start("Plank hold", 20)
        val timer = store.stored.value!!

        advance(19_999L)
        assertEquals(running(timer), timers.status.value)
        advance(1L)

        assertEquals(TimerStatus.Finished(timer), timers.status.value)
        assertEquals(1, vibrations)
        assertNull("the end alarm is no longer needed", alarm.at)
        assertNull("the store holds no ended timer", store.stored.value)
        assertEquals("nothing is posted in the foreground", emptyList<Shown>(), notices.posted)
        advance(3_999L)
        assertEquals(TimerStatus.Finished(timer), timers.status.value)
        advance(1L)
        assertEquals(TimerStatus.Idle, timers.status.value)
        assertEquals("it vibrates once", 1, vibrations)
    }

    @Test
    fun happy_a_new_timer_within_the_four_seconds_keeps_the_bar() {
        val timers = controller()
        timers.start("Plank hold", 1)
        advance(1_000L)
        assertEquals(TimerStatus.Finished::class, timers.status.value::class)

        advance(2_000L)
        timers.restAfterTap()(60)
        advance(5_000L)

        assertEquals(running(Timer("Rest", 60, now + 55_000L, BOOT)), timers.status.value)
    }

    @Test
    fun happy_stop_leaves_nothing_stored_scheduled_or_shown() {
        val store = FakeTimerStore()
        val timers = controller(store)
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 60)
        assertEquals(Shown.Running::class, notices.shown!!::class)

        timers.stop()
        advance(120_000L)

        assertEquals(TimerStatus.Idle, timers.status.value)
        assertNull(alarm.at)
        assertNull(notices.shown)
        assertNull(store.stored.value)
        assertEquals(0, vibrations)
    }

    @Test
    fun happy_away_from_the_app_the_countdown_shows_and_the_end_replaces_it_with_the_finished_alert() {
        val store = FakeTimerStore()
        val timers = controller(store)
        timers.start("Rest", 60)
        val timer = store.stored.value!!
        assertNull(notices.shown)

        foreground.value = false
        scheduler.runCurrent()
        assertEquals(Shown.Running(timer), notices.shown)
        advance(60_000L)

        assertEquals(Shown.Finished(timer, sound = false), notices.shown)
        assertEquals("the notification vibrates, not the app", 0, vibrations)
        assertNull(store.stored.value)
    }

    @Test
    fun happy_the_finished_alert_makes_a_sound_only_when_settings_say_so() {
        val timers = controller(settings = FakeSettingsStore(Settings(timerSound = true)))
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 30)

        advance(30_000L)

        assertEquals(true, (notices.shown as Shown.Finished).sound)
    }

    @Test
    fun happy_coming_back_to_the_app_removes_the_countdown_and_leaving_shows_it_again() {
        val timers = controller()
        timers.start("Rest", 60)
        val timer = (timers.status.value as TimerStatus.Running).timer

        foreground.value = false
        scheduler.runCurrent()
        assertEquals(Shown.Running(timer), notices.shown)
        foreground.value = true
        scheduler.runCurrent()
        assertNull(notices.shown)
        foreground.value = false
        scheduler.runCurrent()

        assertEquals(Shown.Running(timer), notices.shown)
    }

    @Test
    fun happy_a_new_timer_removes_the_finished_alert_of_the_last_one() {
        val timers = controller()
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 1)
        advance(1_000L)
        assertEquals(Shown.Finished::class, notices.shown!!::class)
        timers.start("Plank hold", 20)

        assertEquals("the new countdown, not the alert", "Plank hold", (notices.shown as Shown.Running).timer.label)
    }

    @Test
    fun happy_opening_the_app_removes_the_finished_alert() {
        val timers = controller()
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 1)
        advance(1_000L)
        assertEquals(Shown.Finished::class, notices.shown!!::class)

        foreground.value = true
        scheduler.runCurrent()

        assertNull(notices.shown)
    }

    @Test
    fun raging_a_thousand_starts_in_a_row_leave_one_timer_one_end_alarm_and_one_end() {
        val store = FakeTimerStore()
        val timers = controller(store)

        repeat(THOUSAND) { timers.start("Hold $it", 1 + it % 60) }

        val last = Timer("Hold 999", 1 + 999 % 60, now + (1 + 999 % 60) * 1_000L, BOOT)
        assertEquals(running(last), timers.status.value)
        assertEquals(last, store.stored.value)
        assertEquals(last.endsAtMs, alarm.at)
        advance(60_000L)
        assertEquals("one end, of the last timer only", 1, vibrations)
    }

    @Test
    fun happy_a_running_timer_resumes_after_the_process_died_with_its_end_alarm_set_again() {
        val stored = Timer("Rest", 60, now + 30_000L, BOOT)
        foreground.value = false
        val timers = controller(FakeTimerStore(stored))

        timers.resume()

        assertEquals(running(stored), timers.status.value)
        assertEquals("a force stop removed it; it is set again", stored.endsAtMs, alarm.at)
        assertEquals(Shown.Running(stored), notices.shown)
        advance(30_000L)
        assertEquals(Shown.Finished(stored, sound = false), notices.shown)
    }

    @Test
    fun sad_a_timer_started_before_a_reboot_is_discarded_when_the_app_starts() {
        val store = FakeTimerStore(Timer("Rest", 60, now + 30_000L, BOOT - 1))
        val timers = controller(store)

        timers.resume()
        advance(60_000L)

        assertEquals(TimerStatus.Idle, timers.status.value)
        assertNull(store.stored.value)
        assertNull(alarm.at)
        assertEquals(0, vibrations)
        assertEquals(emptyList<Shown>(), notices.posted)
    }

    @Test
    fun sad_a_timer_whose_end_passed_while_the_app_was_gone_is_cleared_without_a_word() {
        val ended = Timer("Rest", 60, now - 1L, BOOT)
        val store = FakeTimerStore(ended)
        foreground.value = false
        val timers = controller(store)

        timers.resume()
        scheduler.runCurrent()

        assertEquals(TimerStatus.Idle, timers.status.value)
        assertNull(store.stored.value)
        assertEquals(emptyList<Shown>(), notices.posted)
    }

    @Test
    fun corner_the_end_alarm_that_starts_a_killed_process_posts_the_finished_alert() {
        // The process was killed during the timer; the alarm starts a new one, nothing is in the foreground.
        val ended = Timer("Rest", 60, now, BOOT)
        val store = FakeTimerStore(ended)
        foreground.value = false
        val timers = controller(store)
        var handled = false

        timers.onEndAlarm { handled = true }
        scheduler.runCurrent()

        assertEquals(true, handled)
        assertEquals(Shown.Finished(ended, sound = false), notices.shown)
        assertNull(store.stored.value)
        assertEquals(0, vibrations)
    }

    @Test
    fun corner_an_end_alarm_after_a_stop_or_for_a_replaced_timer_changes_nothing() {
        val timers = controller()
        timers.start("Rest", 60)
        timers.stop()
        var calls = 0

        timers.onEndAlarm { calls++ }
        assertEquals(TimerStatus.Idle, timers.status.value)
        timers.start("Plank hold", 20)
        val current = timers.status.value
        timers.onEndAlarm { calls++ }

        assertEquals("an early alarm leaves the timer running", current, timers.status.value)
        assertEquals("and sets the alarm again for its end", (current as TimerStatus.Running).timer.endsAtMs, alarm.at)
        assertEquals(2, calls)
        assertEquals(emptyList<Shown>(), notices.posted)
    }

    @Test
    fun corner_the_stop_action_of_a_killed_process_stops_the_stored_timer() {
        val store = FakeTimerStore(Timer("Rest", 60, now + 30_000L, BOOT))
        foreground.value = false
        val timers = controller(store)
        var handled = false

        timers.onStopAction { handled = true }
        advance(60_000L)

        assertEquals(true, handled)
        assertEquals(TimerStatus.Idle, timers.status.value)
        assertNull(store.stored.value)
        assertNull(alarm.at)
        assertNull(notices.shown)
    }

    @Test
    fun raging_the_clock_set_during_a_timer_posts_the_countdown_again_away_from_the_app_and_moves_nothing() {
        val timers = controller()
        timers.start("Rest", 60)
        val timer = (timers.status.value as TimerStatus.Running).timer
        timers.onClockSet()
        assertEquals("nothing is posted in the foreground", emptyList<Shown>(), notices.posted)
        foreground.value = false
        scheduler.runCurrent()

        timers.onClockSet()

        assertEquals(listOf(Shown.Running(timer), Shown.Running(timer)), notices.posted)
        assertEquals("the end alarm stays on the elapsed time", timer.endsAtMs, alarm.at)
        advance(60_000L)
        assertEquals(Shown.Finished(timer, sound = false), notices.shown)
    }

    @Test
    fun sad_a_store_that_cannot_be_written_still_runs_the_timer_in_the_app() {
        val store = FakeTimerStore().apply { failing = true }
        val timers = controller(store)

        timers.start("Rest", 10)
        advance(10_000L)

        assertEquals(TimerStatus.Finished::class, timers.status.value::class)
        assertEquals(1, vibrations)
    }

    @Test
    fun edge_a_one_second_timer_ends_after_one_second() {
        val timers = controller()

        timers.start("Hold", 1)
        advance(999L)
        assertEquals(TimerStatus.Running::class, timers.status.value::class)
        advance(1L)

        assertEquals(TimerStatus.Finished::class, timers.status.value::class)
    }

    @Test
    fun edge_a_boot_count_that_cannot_be_read_still_runs_and_resumes_the_timer() {
        bootCount = null
        val store = FakeTimerStore()
        controller(store).start("Rest", 60)
        val stored = store.stored.value!!
        scopes.forEach { it.cancel() }

        val second = controller(store)
        second.resume()

        assertNull(stored.bootCount)
        assertEquals(running(stored), second.status.value)
    }

    @Test
    fun happy_each_timer_the_user_starts_is_announced_and_a_resumed_one_is_not() {
        val stored = Timer("Rest", 60, now + 30_000L, BOOT)
        val timers = controller(FakeTimerStore(stored))
        val seen = mutableListOf<Timer>()
        scopes.first().launch { timers.started.collect { seen += it } }
        scheduler.runCurrent()

        timers.resume()
        scheduler.runCurrent()
        assertEquals(emptyList<Timer>(), seen)
        timers.start("Plank hold", 20)
        scheduler.runCurrent()

        assertEquals(listOf("Plank hold"), seen.map { it.label })
    }

    @Test
    fun sad_the_countdown_a_killed_process_left_goes_when_its_timer_ended_before_the_app_was_opened() {
        val ended = Timer("Rest", 60, now - 1L, BOOT)
        notices.shown = Shown.Running(ended)
        foreground.value = false
        val timers = controller(FakeTimerStore(ended))

        timers.resume()
        scheduler.runCurrent()

        assertNull("the countdown of a timer that is gone", notices.shown)
        assertEquals(emptyList<Shown>(), notices.posted)
    }

    @Test
    fun corner_the_countdown_of_a_timer_that_was_never_stored_goes_with_the_end_alarm_or_the_next_start() {
        // The write failed (a full disk) and the process was killed: nothing is stored, the countdown shows.
        for (start in listOf<(TimerController) -> Unit>({ it.onEndAlarm {} }, { it.resume() })) {
            notices.shown = Shown.Running(Timer("Rest", 60, now, BOOT))
            foreground.value = false
            val timers = controller(FakeTimerStore())

            start(timers)
            scheduler.runCurrent()

            assertNull(notices.shown)
            assertEquals(emptyList<Shown>(), notices.posted)
        }
    }

    @Test
    fun corner_the_app_opened_while_the_sound_setting_is_read_at_the_end_gets_the_vibration_and_no_alert() {
        val settings = FakeSettingsStore().apply { gate = CompletableDeferred() }
        val timers = controller(settings = settings)
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 10)
        advance(10_000L)

        foreground.value = true
        scheduler.runCurrent()
        settings.gate!!.complete(Unit)
        scheduler.runCurrent()

        assertEquals(1, vibrations)
        assertNull(notices.shown)
        assertTrue("no alert while the app shows", notices.posted.none { it is Shown.Finished })
    }

    @Test
    fun corner_the_end_alarm_is_removed_only_after_the_alert_is_posted() {
        val timers = controller()
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 10)
        val shownAtCancel = mutableListOf<Shown?>()
        alarm.onCancel = { shownAtCancel += notices.shown }

        advance(10_000L)

        assertEquals(listOf(Shown.Finished::class), shownAtCancel.map { it!!::class })
    }

    @Test
    fun corner_a_finished_bar_does_not_show_when_the_app_opens_long_after_the_end() {
        // The wait of the hide stands still while the device sleeps; the elapsed time does not.
        val timers = controller()
        foreground.value = false
        scheduler.runCurrent()
        timers.start("Rest", 10)
        advance(10_000L)
        assertEquals(TimerStatus.Finished::class, timers.status.value::class)
        slept = 60_000L

        foreground.value = true
        scheduler.runCurrent()

        assertEquals(TimerStatus.Idle, timers.status.value)
    }

    @Test
    fun corner_the_app_coming_to_the_foreground_during_the_first_read_leaves_no_countdown() {
        val stored = Timer("Rest", 60, now + 30_000L, BOOT)
        val store = FakeTimerStore(stored).apply { gate = CompletableDeferred() }
        foreground.value = false
        val timers = controller(store)
        timers.resume()

        foreground.value = true
        scheduler.runCurrent()
        store.gate!!.complete(Unit)
        scheduler.runCurrent()

        assertEquals(running(stored), timers.status.value)
        assertNull(notices.shown)
    }

    @Test
    fun corner_a_stop_during_the_first_read_of_a_running_timer_leaves_nothing() {
        val stored = Timer("Rest", 60, now + 30_000L, BOOT)
        val store = FakeTimerStore(stored).apply { gate = CompletableDeferred() }
        foreground.value = false
        val timers = controller(store)
        var handled = false
        timers.resume()

        timers.onStopAction { handled = true }
        scheduler.runCurrent()
        assertEquals("it waits for the read", false, handled)
        store.gate!!.complete(Unit)
        advance(60_000L)

        assertEquals(true, handled)
        assertEquals(TimerStatus.Idle, timers.status.value)
        assertNull(store.stored.value)
        assertNull(alarm.at)
        assertNull(notices.shown)
    }

    @Test
    fun corner_the_end_of_a_timer_clears_only_that_timer_from_the_store() {
        val store = FakeTimerStore()
        val timers = controller(store)
        timers.start("Rest", 10)
        // The store holds another timer by the time the end's write runs.
        val other = Timer("Plank hold", 20, now + 20_000L, BOOT)
        store.stored.value = other

        advance(10_000L)

        assertEquals(TimerStatus.Finished::class, timers.status.value::class)
        assertEquals("the end clears its own timer, not another", other, store.stored.value)
    }

    @Test
    fun corner_a_rest_whose_tap_came_before_a_timer_the_user_started_does_not_replace_it() {
        val timers = controller()
        val rest = timers.restAfterTap()
        timers.start("Plank hold", 20)

        // The tap's write is stored only now.
        rest(60)
        scheduler.runCurrent()

        assertEquals("Plank hold", (timers.status.value as TimerStatus.Running).timer.label)
    }

    @Test
    fun happy_the_rest_of_a_later_tap_replaces_the_rest_of_an_earlier_one() {
        val timers = controller()
        val first = timers.restAfterTap()
        val second = timers.restAfterTap()

        first(60)
        advance(10_000L)
        second(45)

        assertEquals(running(Timer("Rest", 45, now + 45_000L, BOOT)), timers.status.value)
    }

    private companion object {
        const val BOOT = 41
        const val BOOTED_AT = 5_000_000L
        const val THOUSAND = 1000
    }
}
