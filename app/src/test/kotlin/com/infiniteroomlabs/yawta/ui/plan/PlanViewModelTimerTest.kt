package com.infiniteroomlabs.yawta.ui.plan

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.alerts.FakeEndAlarm
import com.infiniteroomlabs.yawta.alerts.FakeNotices
import com.infiniteroomlabs.yawta.alerts.FakeSettingsStore
import com.infiniteroomlabs.yawta.alerts.FakeTimerStore
import com.infiniteroomlabs.yawta.alerts.TimerController
import com.infiniteroomlabs.yawta.alerts.TimerDevice
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.timer.BootCount
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.LocalDate

/**
 * The rest timer a set tap asks for (spec F-07) and the timer sound setting (F-13), on the view
 * model over the real stores with a fake clock.
 */
@RunWith(AndroidJUnit4::class)
class PlanViewModelTimerTest : PlanViewModelFixture() {
    /** The rests the view model started, in seconds, in order. */
    private val rests = mutableListOf<Int>()

    private var timerScope: CoroutineScope? = null

    @After
    fun endTimer() {
        timerScope?.cancel()
    }

    /** The progress store with every count change held at [gate] until the test opens it. */
    private class Gated(
        private val real: ProgressStore,
    ) : ProgressStore by real {
        val gate = CompletableDeferred<Unit>()

        override suspend fun updateItem(
            planId: String,
            date: LocalDate,
            item: Item,
            change: (Int) -> Int,
        ): Int {
            gate.await()
            return real.updateItem(planId, date, item, change)
        }
    }

    /**
     * The progress store with every count change failing after its transaction ran, as a file at
     * its size limit does: the rule saw the count, the write was refused.
     */
    private class Failing(
        real: ProgressStore,
    ) : ProgressStore by real {
        override suspend fun updateItem(
            planId: String,
            date: LocalDate,
            item: Item,
            change: (Int) -> Int,
        ): Int {
            check(change(0) >= 0)
            throw IOException("the file would pass its limit")
        }
    }

    private fun viewModelOver(progress: (ProgressStore) -> ProgressStore): PlanViewModel {
        val (real, settings) = stateStores()
        return PlanViewModel(store, progress(real), settings, resets, { clock }, Dispatchers.Unconfined)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Runs the main looper until [condition] holds; the stores answer on their own threads. */
    private fun until(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (!condition()) {
            check(System.nanoTime() < deadline) { "timed out waiting for $what" }
            idle()
            Thread.sleep(POLL_MS)
        }
    }

    /** The app's one timer over stores, an alarm, and notifications in memory, on the main thread. */
    private fun timerController(): TimerController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { timerScope = it }
        val device = TimerDevice(FakeEndAlarm(), FakeNotices(), {}, ElapsedTime { BOOTED_AT }, BootCount { BOOT })
        return TimerController(FakeTimerStore(), FakeSettingsStore(), device, MutableStateFlow(true), scope) { "Rest" }
    }

    @Test
    fun corner_a_rest_whose_write_is_stored_after_the_user_started_a_timer_does_not_replace_it() {
        var gated: Gated? = null
        val model = viewModelOver { real -> Gated(real).also { gated = it } }
        model.ready()
        val timers = timerController()
        var asked = false
        // The activity takes the rest's place in the order at the tap.
        val rest = timers.restAfterTap()

        model.tapSet(item("goblet-squat"), 1) { seconds ->
            asked = true
            rest(seconds)
        }
        repeat(IDLE_ROUNDS) { idle() }
        timers.start("Plank hold", 20)
        gated!!.gate.complete(Unit)
        until("the rest asked for") { asked }
        idle()

        assertEquals("Plank hold", (timers.status.value as TimerStatus.Running).timer.label)
    }

    @Test
    fun happy_a_tap_that_raises_the_count_starts_the_item_s_rest_or_the_plan_s() {
        val model = viewModel()
        model.ready()

        model.tapSet(item("goblet-squat"), 1) { rests += it }
        until("the squat's rest") { rests.size == 1 }
        model.tapSet(item("one-arm-row"), 1) { rests += it }
        until("the row's rest") { rests.size == 2 }

        // The squat has no rest of its own: the plan's 60. The row has its own 45.
        assertEquals(listOf(60, 45), rests)
    }

    @Test
    fun corner_the_rest_starts_only_after_the_tap_s_write_is_stored() {
        var gated: Gated? = null
        val model = viewModelOver { real -> Gated(real).also { gated = it } }
        model.ready()

        model.tapSet(item("goblet-squat"), 1) { rests += it }
        repeat(IDLE_ROUNDS) { idle() }
        assertEquals("no rest while the write waits", emptyList<Int>(), rests)
        gated!!.gate.complete(Unit)
        until("the rest") { rests.isNotEmpty() }
        model.await("the set") { it.countOn(WEDNESDAY, "goblet-squat") == 1 }

        assertEquals(listOf(60), rests)
    }

    @Test
    fun sad_a_tap_that_lowers_the_count_starts_no_rest() {
        val model = viewModel()
        model.ready()
        model.tapSet(item("goblet-squat"), 2) { rests += it }
        model.await { it.countOn(WEDNESDAY, "goblet-squat") == 2 }

        model.tapSet(item("goblet-squat"), 2) { rests += it }
        model.await { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
        idle()

        assertEquals("only the tap that raised the count", listOf(60), rests)
    }

    @Test
    fun corner_two_quick_taps_on_one_circle_ask_for_one_rest() {
        val model = viewModel()
        model.ready()

        // The second tap finds the count the first one stored, and takes it back.
        model.tapSet(item("goblet-squat"), 1) { rests += it }
        model.tapSet(item("goblet-squat"), 1) { rests += it }
        // Not by reading the file: on Windows a read while DataStore renames it can fail the write.
        until("the first tap's rest") { rests.isNotEmpty() }
        model.await("the second tap") { it.countOn(WEDNESDAY, "goblet-squat") == 0 }
        repeat(IDLE_ROUNDS) {
            idle()
            Thread.sleep(POLL_MS)
        }

        assertEquals(listOf(60), rests)
    }

    @Test
    fun edge_a_rest_of_zero_starts_no_timer() {
        store.replace(
            candidateOf(PlanFixtures.bytesOf(PlanFixtures.sample().edit("/defaultRestSeconds", JsonPrimitive(0)))),
        )
        val model = viewModel()
        model.await("the plan with no rest") { it.plan.defaultRestSeconds == 0 }

        model.tapSet(item("goblet-squat"), 1) { rests += it }
        model.await { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
        model.tapSet(item("one-arm-row"), 1) { rests += it }
        until("the row's rest") { rests.isNotEmpty() }

        assertEquals("the row keeps its own 45; the squat rests 0, which starts none", listOf(45), rests)
    }

    @Test
    fun sad_a_tap_whose_write_fails_starts_no_rest() {
        val model = viewModelOver { real -> Failing(real) }
        model.ready()

        model.tapSet(item("goblet-squat"), 1) { rests += it }
        repeat(IDLE_ROUNDS) { idle() }

        assertEquals(emptyList<Int>(), rests)
        assertEquals(0, model.ready().countOn(WEDNESDAY, "goblet-squat"))
    }

    @Test
    fun raging_a_tap_on_an_item_the_selected_day_does_not_show_stores_nothing_and_rests_not() {
        val model = viewModel()
        model.ready()
        // Saturday is a rest day: no item at all.
        model.selectDay(WEDNESDAY.plusDays(3))
        model.await { it.selected == WEDNESDAY.plusDays(3) }

        model.tapSet(item("goblet-squat"), 1) { rests += it }
        repeat(IDLE_ROUNDS) { idle() }

        assertEquals(emptyList<Int>(), rests)
        assertFalse(progressFile.exists())
    }

    @Test
    fun happy_the_timer_sound_is_off_by_default_and_follows_the_switch() {
        val model = viewModel()
        model.ready()
        assertFalse(model.timerSound.value)

        model.setTimerSound(true)
        until("the sound on") { model.timerSound.value }
        assertTrue(model.timerSound.value)
        model.setTimerSound(false)
        until("the sound off") { !model.timerSound.value }
        // The file is read once the store's scope has ended, so no read meets a rename.
        endProcess()

        assertFalse(model.timerSound.value)
        assertFalse(settingsFile.readText().contains("timerSound"))
    }

    private companion object {
        const val IDLE_ROUNDS = 20
        const val BOOT = 3
        const val BOOTED_AT = 5_000_000L
    }
}
