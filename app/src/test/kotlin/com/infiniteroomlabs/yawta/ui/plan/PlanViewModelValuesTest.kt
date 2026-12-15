package com.infiniteroomlabs.yawta.ui.plan

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.YawtaApplication
import com.infiniteroomlabs.yawta.data.DataStoreProgressStore
import com.infiniteroomlabs.yawta.data.DataStoreSettingsStore
import com.infiniteroomlabs.yawta.data.PlanCandidate
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.ProgressStore
import com.infiniteroomlabs.yawta.data.StoreFiles
import com.infiniteroomlabs.yawta.data.StoreResets
import com.infiniteroomlabs.yawta.data.StoreScopes
import com.infiniteroomlabs.yawta.data.StoredProgress
import com.infiniteroomlabs.yawta.data.ValuesFiles
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.LoggedProgress
import com.infiniteroomlabs.yawta.domain.progress.LoggedValue
import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.log.LogRow
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random

/**
 * The tracked values and the log of the Plan view model (spec F-20, F-21) over the real stores and
 * a fake clock ([PlanViewModelFixture]): what is shown and written, what is refused, what the store
 * did not keep, and the Log's state.
 */
@RunWith(AndroidJUnit4::class)
class PlanViewModelValuesTest : PlanViewModelFixture() {
    private val squat get() = item("goblet-squat")
    private val weight get() = squat.track.single()

    /** The tracked state of [item]'s field [key] on [date]. */
    private fun PlanUiState.Ready.tracked(
        date: LocalDate,
        item: Item,
        key: String,
    ) = progressOf(date).trackedOf(item).single { it.field.key == key }

    @Test
    fun happy_a_weight_typed_on_one_day_shows_as_last_time_on_a_later_day() {
        val model = viewModel()
        model.ready()
        model.selectDay(MONDAY)
        model.await("Monday selected") { it.selected == MONDAY }

        model.setValue(squat, weight, 27.5)

        model.await("the value") { it.tracked(MONDAY, squat, "weight").stored == 27.5 }
        model.selectDay(WEDNESDAY)
        val ready = model.await("Wednesday") { it.selected == WEDNESDAY }
        val state = ready.tracked(WEDNESDAY, squat, "weight")
        assertEquals(DatedValue(MONDAY, 27.5), state.last)
        assertEquals("nothing is stored for Wednesday yet", null, state.stored)
        assertEquals("the input shows the last value", 27.5, state.shown)
        awaitFile(progressFile, "the value") {
            it.contains("\"2026-12-14\":{\"items\":{},\"values\":{\"goblet-squat\":{\"weight\":27.5}}}")
        }
    }

    @Test
    fun happy_completing_a_set_writes_the_shown_weight_into_the_day_and_the_log_lists_both_days() {
        val model = viewModel()
        model.ready()
        model.selectDay(MONDAY)
        model.await("Monday selected") { it.selected == MONDAY }
        model.setValue(squat, weight, 27.5)
        model.await("the value") { it.tracked(MONDAY, squat, "weight").stored == 27.5 }
        model.selectDay(WEDNESDAY)
        model.await("Wednesday") { it.selected == WEDNESDAY }

        model.tapSet(squat, circle = 1)

        val ready = model.await("the weight written") { it.tracked(WEDNESDAY, squat, "weight").stored == 27.5 }
        assertEquals(1, ready.countOn(WEDNESDAY, "goblet-squat"))
        val log = model.awaitLog { it.dates == listOf(WEDNESDAY, MONDAY) }
        assertEquals(listOf(WEDNESDAY, MONDAY), log.dates)
        // Each date is a row, and each of its items is a row under it.
        assertEquals(4, log.rowCount)
        assertEquals(LogRow.Date(WEDNESDAY), log.rowAt(0))
        assertEquals(LoggedProgress.SetsDone(1, 3), (log.rowAt(1) as LogRow.Entry).entry.progress)
        assertEquals(LogRow.Date(MONDAY), log.rowAt(2))
        assertEquals(LoggedProgress.NotMarkedDone, (log.rowAt(3) as LogRow.Entry).entry.progress)
    }

    @Test
    fun edge_a_field_with_carry_false_is_written_only_by_an_edit() {
        val model = viewModel()
        model.ready()
        val walk = item("walk-10")
        val heartRate = walk.track.single { it.key == "heart-rate" }
        model.selectDay(MONDAY)
        model.await("Monday selected") { it.selected == MONDAY }
        model.setValue(walk, heartRate, 118.0)
        model.await("the heart rate") { it.tracked(MONDAY, walk, "heart-rate").stored == 118.0 }
        model.selectDay(WEDNESDAY)
        model.await("Wednesday") { it.selected == WEDNESDAY }

        model.toggleCheck(walk)

        val ready = model.await("walk done") { it.tracked(WEDNESDAY, walk, "speed").stored != null }
        assertEquals("a field that carries is written", 2.5, ready.tracked(WEDNESDAY, walk, "speed").stored)
        val heart = ready.tracked(WEDNESDAY, walk, "heart-rate")
        assertEquals("never written without an edit", null, heart.stored)
        assertEquals("never pre-filled", null, heart.shown)
        assertEquals("the log still knows the last one", 118.0, heart.last?.value)
    }

    @Test
    fun happy_clearing_an_input_removes_the_stored_value_and_the_earlier_value_shows_again() {
        val model = viewModel()
        model.ready()
        model.selectDay(MONDAY)
        model.await("Monday selected") { it.selected == MONDAY }
        model.setValue(squat, weight, 27.5)
        model.selectDay(WEDNESDAY)
        model.await("Wednesday") { it.selected == WEDNESDAY && it.tracked(MONDAY, squat, "weight").stored == 27.5 }
        model.setValue(squat, weight, 30.0)
        model.await("the edit") { it.tracked(WEDNESDAY, squat, "weight").shown == 30.0 }

        model.setValue(squat, weight, null)

        val state =
            model
                .await("cleared") {
                    it.tracked(WEDNESDAY, squat, "weight").stored == null
                }.tracked(WEDNESDAY, squat, "weight")
        assertEquals(27.5, state.shown)
    }

    @Test
    fun raging_a_value_that_is_not_a_number_from_zero_to_the_limit_is_never_sent_to_the_store() {
        val recording = RecordingStore()
        val model = PlanViewModel(store, recording, stateStores().second, resets, { clock }, Dispatchers.Unconfined)
        model.ready()

        for (value in listOf(-5.0, -0.01, 100000.01, 1e9, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE)) {
            model.setValue(squat, weight, value)
        }
        // An item the day does not show, and a field the item does not have.
        model.setValue(item("walk-30"), item("walk-30").track.first(), 3.0)
        model.setValue(squat, item("walk-10").track.first(), 3.0)
        model.setValue(squat, weight, 22.456)
        model.setValue(squat, weight, null)
        shadowOf(Looper.getMainLooper()).idle()
        recording.awaitCalls(2)

        assertEquals(listOf(22.46, null), recording.values)
        assertEquals(listOf("goblet-squat"), recording.itemIds.distinct())
    }

    /** Plants a progress file of [text] before the stores are made. */
    private fun plantProgress(text: String) {
        progressFile.parentFile?.mkdirs()
        progressFile.writeText(text)
    }

    private val squatWeight = UnsavedValue("sample-week", WEDNESDAY, "goblet-squat", "weight")

    /** Sets the squat's weight to 25 on Wednesday, which the planted file does not let the store keep. */
    private fun assertNotSaved(): PlanViewModel {
        val model = viewModel()
        model.ready()

        model.setValue(squat, weight, 25.0)

        val ready = model.await("the value marked not saved") { squatWeight in it.unsaved }
        assertEquals(setOf("weight"), ready.unsavedOf(squat))
        assertEquals("the other fields are not marked", emptySet<String>(), ready.unsavedOf(item("walk-10")))
        assertEquals(null, ready.tracked(WEDNESDAY, squat, "weight").stored)
        return model
    }

    @Test
    fun sad_a_value_for_a_201st_item_of_a_day_is_marked_not_saved_until_a_write_of_the_field_is_kept() {
        // Wednesday already holds values for the 200 items a day keeps.
        val full =
            (0 until TrackedValues.MAX_ITEMS_PER_DAY).joinToString(
                ",",
            ) { "\"${ValuesFiles.idOf(it)}\":{\"w\":1}" }
        plantProgress("""{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{},"values":{$full}}}}}""")
        val model = assertNotSaved()

        // Clearing the input is a write the store keeps: the field is no longer marked.
        model.setValue(squat, weight, null)

        model.await("the mark gone") { it.unsaved.isEmpty() }
    }

    @Test
    fun sad_a_fifth_field_of_an_item_is_marked_not_saved() {
        plantProgress(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":{},""" +
                """"values":{"goblet-squat":{"a":1,"b":2,"c":3,"d":4}}}}}}""",
        )

        assertNotSaved()
    }

    @Test
    fun sad_a_value_write_past_the_file_limits_is_marked_not_saved() {
        // Exactly the most values a file may hold: the write fails with an I/O error.
        plantProgress(ValuesFiles.atTheValueBound())

        assertNotSaved()
    }

    @Test
    fun edge_an_import_of_the_same_plan_with_a_renamed_field_key_shows_the_old_values_only_in_the_log() {
        val model = viewModel()
        model.ready()
        model.selectDay(MONDAY)
        model.await("Monday selected") { it.selected == MONDAY }
        model.setValue(squat, weight, 27.5)
        model.await("the value") { it.tracked(MONDAY, squat, "weight").stored == 27.5 }

        // The same plan id, with the squat's field key renamed from weight to load.
        val renamed = PlanFixtures.sample().edit("/blocks/strength-circuit/items/0/track/0/key", str("load"))
        store.replace(candidateOf(PlanFixtures.bytesOf(renamed)))
        model.await("the renamed key") {
            it.plan
                .item("goblet-squat")
                .track
                .single()
                .key == "load"
        }
        model.selectDay(WEDNESDAY)

        val load = model.await("Wednesday") { it.selected == WEDNESDAY }.tracked(WEDNESDAY, squat, "load")
        assertEquals("the start, not the old key's value", 20.0, load.shown)
        assertEquals("no earlier value under the new key", null, load.last)
        awaitFile(progressFile, "the old value kept") { it.contains("\"goblet-squat\":{\"weight\":27.5}") }
        val entry = (model.awaitLog { it.dates == listOf(MONDAY) }.rowAt(1) as LogRow.Entry).entry
        assertEquals("the Log names it by its old key", listOf(LoggedValue("weight", null, null, 27.5)), entry.values)
    }

    @Test
    fun sad_a_value_for_an_item_the_selected_day_does_not_show_is_not_stored() {
        val model = viewModel()
        model.ready()

        // Only the selected day of the shown week is ever written.
        model.setValue(item("walk-30"), item("walk-30").track.first(), 3.0)
        model.setValue(squat, weight, 20.0)

        val ready = model.await("the one valid value") { it.tracked(WEDNESDAY, squat, "weight").stored == 20.0 }
        assertEquals(
            null,
            ready
                .progressOf(LocalDate.of(2026, 12, 15))
                .trackedOf(item("walk-30"))
                .first()
                .stored,
        )
        val stored = awaitFile(progressFile, "the value") { it.contains("\"goblet-squat\":{\"weight\":20.0}") }
        assertFalse(stored, stored.contains("walk-30"))
    }

    @Test
    fun happy_the_log_follows_the_store_and_is_empty_for_a_plan_without_progress() {
        val model = viewModel()
        model.ready()
        assertEquals(emptyList<LocalDate>(), model.awaitLog { true }.dates)

        model.toggleCheck(item("plank"))

        assertEquals(listOf(WEDNESDAY), model.awaitLog { it.dates.isNotEmpty() }.dates)
    }

    @Test
    fun edge_the_log_of_an_imported_plan_lists_only_its_own_dates() {
        val model = viewModel()
        model.ready()
        model.toggleCheck(item("plank"))
        model.awaitLog { it.dates.isNotEmpty() }

        store.replace(candidate("Imported Plan"))

        model.await("the import") { it.plan.id == "imported-plan" }
        assertEquals(emptyList<LocalDate>(), model.awaitLog { it.plan.id == "imported-plan" }.dates)
    }

    /** Waits until the log is ready and [condition] holds, running the main looper meanwhile. */
    private fun PlanViewModel.awaitLog(condition: (LogUiState.Ready) -> Boolean): LogUiState.Ready {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            val ready = log.value as? LogUiState.Ready
            if (ready != null && condition(ready)) return ready
            check(System.nanoTime() < deadline) { "timed out waiting for the log; it is ${log.value}" }
            Thread.sleep(POLL_MS)
        }
    }

    /** A progress store that records what the view model sends and stores nothing. */
    private class RecordingStore : ProgressStore {
        val values = CopyOnWriteArrayList<Double?>()
        val itemIds = CopyOnWriteArrayList<String>()

        override val progress: Flow<StoredProgress> = flowOf(StoredProgress())

        override suspend fun updateCount(
            planId: String,
            date: LocalDate,
            itemId: String,
            change: (Int) -> Int,
        ): Int = 0

        override suspend fun updateItem(
            planId: String,
            date: LocalDate,
            item: Item,
            change: (Int) -> Int,
        ): Int = 0

        override suspend fun setValue(
            planId: String,
            date: LocalDate,
            itemId: String,
            key: String,
            value: Double?,
        ): Boolean {
            itemIds += itemId
            values += value
            return true
        }

        fun awaitCalls(count: Int) {
            val deadline = System.nanoTime() + TIMEOUT_NS
            while (values.size < count && System.nanoTime() < deadline) Thread.sleep(POLL_MS)
        }
    }
}
