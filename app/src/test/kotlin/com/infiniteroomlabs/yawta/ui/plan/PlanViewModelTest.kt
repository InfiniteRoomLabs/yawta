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
import com.infiniteroomlabs.yawta.data.candidateOf
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.progress.DatedValue
import com.infiniteroomlabs.yawta.domain.progress.LoggedProgress
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import com.infiniteroomlabs.yawta.ui.log.LogRow
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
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
 * The Plan and Notes view model over the real stores (the plan store with the bundled asset read
 * through the Android asset manager, and the progress and settings stores on DataStore files, all
 * in a temporary directory) and a fake clock. The state stores answer on their own threads, so a
 * test waits for the state it expects ([await]) while the main looper runs.
 */
@RunWith(AndroidJUnit4::class)
class PlanViewModelTest {
    private val folder = TemporaryFolder()
    private val scopes = StoreScopes()

    // The scopes end before the folder goes, so no store holds a file in it.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(folder).around(scopes)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Wednesday 2026-12-16, 09:30 in UTC.
    private var clock: Clock = Clock.fixed(Instant.parse("2026-12-16T09:30:00Z"), ZoneId.of("UTC"))

    private val resets = StoreResets()

    // Lazy: the temporary folder exists only once its rule has started.
    private val store by lazy {
        PlanStore(folder.root, { clock }) { context.assets.open("sample.plan.json").use { it.readBytes() } }
    }
    private val progressFile: File get() = File(folder.root, "datastore/progress.json")
    private val settingsFile: File get() = File(folder.root, "datastore/settings.json")
    private var progress: DataStoreProgressStore? = null
    private var settings: DataStoreSettingsStore? = null

    /** The state stores of one process; [endProcess] ends them as process death would. */
    private fun stateStores(): Pair<DataStoreProgressStore, DataStoreSettingsStore> {
        val scope = scopes.newScope()
        val made =
            (progress ?: DataStoreProgressStore.create(progressFile, scope, resets)) to
                (settings ?: DataStoreSettingsStore.create(settingsFile, scope, resets))
        progress = made.first
        settings = made.second
        return made
    }

    private fun endProcess() {
        scopes.end()
        progress = null
        settings = null
    }

    private fun viewModel(io: CoroutineDispatcher = Dispatchers.Unconfined): PlanViewModel {
        val (progress, settings) = stateStores()
        return PlanViewModel(store, progress, settings, resets, { clock }, io)
    }

    /** Waits until the state is ready and [condition] holds, running the main looper meanwhile. */
    private fun PlanViewModel.await(
        what: String = "the state",
        condition: (PlanUiState.Ready) -> Boolean = { true },
    ): PlanUiState.Ready {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            val ready = state.value as? PlanUiState.Ready
            if (ready != null && condition(ready)) return ready
            check(System.nanoTime() < deadline) { "timed out waiting for $what; the state is ${state.value}" }
            Thread.sleep(POLL_MS)
        }
    }

    private fun PlanViewModel.ready(): PlanUiState.Ready = await()

    /**
     * Waits until [file] holds text for which [condition] holds. DataStore shows a new value in
     * memory (and so on screen) before it renames the written file into place, so a test that
     * reads the file waits for the file, not for the state.
     */
    private fun awaitFile(
        file: File,
        what: String,
        condition: (String) -> Boolean,
    ): String {
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (true) {
            val text =
                try {
                    file.readText()
                } catch (ignored: IOException) {
                    null
                }
            if (text != null && condition(text)) return text
            check(System.nanoTime() < deadline) { "timed out waiting for $what in $file: $text" }
            Thread.sleep(POLL_MS)
        }
    }

    private fun item(id: String): Item = PlanFixtures.samplePlan.item(id)

    private fun PlanUiState.Ready.countOn(
        date: LocalDate,
        id: String,
    ): Int = progressOf(date).countOf(item(id))

    @Test
    fun happy_the_bundled_sample_is_active_on_today_s_week() {
        val ready = viewModel().ready()

        assertEquals("sample-week", ready.plan.id)
        assertTrue(ready.isSample)
        assertEquals(WEDNESDAY, ready.today)
        assertEquals(WEDNESDAY, ready.selected)
        assertEquals((14..20).map { LocalDate.of(2026, 12, it) }, ready.week.map { it.date })
        assertEquals("strength", ready.todayDay.dayType.key)
        assertEquals("goblet-squat", (ready.todayLine as TodayLine.NextUp).item.id)
        assertEquals("the plan's default", 3, ready.sets)
        assertEquals(0, ready.selectedProgress.done)
        assertFalse(ready.showRecoveredMessage)
    }

    @Test
    fun happy_selecting_a_day_of_the_week_changes_only_the_selection() {
        val model = viewModel()
        model.ready()

        model.selectDay(LocalDate.of(2026, 12, 19))

        val ready = model.await("Saturday selected") { it.selected == LocalDate.of(2026, 12, 19) }
        assertEquals("rest", ready.selectedDay.dayType.key)
        assertEquals(WEDNESDAY, ready.today)
    }

    @Test
    fun sad_a_date_outside_the_week_is_not_selected() {
        val model = viewModel()
        model.ready()

        model.selectDay(LocalDate.of(2026, 12, 21))

        assertEquals(WEDNESDAY, model.ready().selected)
    }

    @Test
    fun happy_tapping_the_first_circle_stores_one_set_on_the_selected_day() {
        val model = viewModel()
        model.ready()

        model.tapSet(item("goblet-squat"), circle = 1)

        val ready = model.await("one set") { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
        assertEquals("one of three sets is not done", 0, ready.selectedProgress.done)
        assertEquals("goblet-squat", (ready.todayLine as TodayLine.NextUp).item.id)
    }

    @Test
    fun happy_doing_every_item_of_today_completes_the_day_and_the_today_line() {
        val model = viewModel()
        val items = model.ready().todayDay.items

        for (item in items) {
            if (item.kind == ItemKind.SETS) {
                model.tapSet(item, circle = 3)
            } else {
                model.toggleCheck(item)
            }
        }

        val ready = model.await("every item done") { it.progressOf(WEDNESDAY).isComplete }
        assertEquals(8, ready.selectedProgress.done)
        assertEquals(TodayLine.AllDone, ready.todayLine)
        assertFalse("other days stay as they were", ready.progressOf(LocalDate.of(2026, 12, 14)).isComplete)
    }

    @Test
    fun happy_next_up_skips_done_items() {
        val model = viewModel()
        model.ready()

        model.tapSet(item("goblet-squat"), circle = 3)

        val ready = model.await("next up moved") { (it.todayLine as? TodayLine.NextUp)?.item?.id == "incline-push-up" }
        assertEquals(1, ready.selectedProgress.done)
    }

    @Test
    fun happy_the_check_toggle_goes_on_and_off() {
        val model = viewModel()
        model.ready()

        model.toggleCheck(item("plank"))
        model.await("plank done") { it.selectedProgress.isDone(item("plank")) }
        model.toggleCheck(item("plank"))

        val ready = model.await("plank not done") { it.countOn(WEDNESDAY, "plank") == 0 }
        assertEquals(0, ready.selectedProgress.done)
    }

    @Test
    fun happy_progress_is_kept_on_the_day_it_was_tapped() {
        val model = viewModel()
        model.ready()
        model.selectDay(LocalDate.of(2026, 12, 14))
        model.await("Monday selected") { it.selected == LocalDate.of(2026, 12, 14) }

        model.tapSet(item("goblet-squat"), circle = 2)

        val ready = model.await("Monday's sets") { it.countOn(LocalDate.of(2026, 12, 14), "goblet-squat") == 2 }
        assertEquals("today has none", 0, ready.countOn(WEDNESDAY, "goblet-squat"))
    }

    @Test
    fun sad_an_item_the_selected_day_does_not_show_or_of_the_other_kind_is_not_changed() {
        val model = viewModel()
        model.ready()

        // walk-30 is a Tuesday item; plank is a check item; goblet-squat is not a check item.
        model.toggleCheck(item("walk-30"))
        model.tapSet(item("plank"), circle = 1)
        model.toggleCheck(item("goblet-squat"))
        model.tapSet(item("goblet-squat"), circle = 1)

        val ready = model.await("the one valid tap") { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
        assertEquals(0, ready.countOn(WEDNESDAY, "plank"))
        assertEquals(0, ready.progressOf(LocalDate.of(2026, 12, 15)).countOf(item("walk-30")))
    }

    @Test
    fun happy_choosing_a_sets_value_is_stored_for_the_plan_and_changes_the_circles() {
        val model = viewModel()
        model.ready()

        model.chooseSets(2)

        assertEquals(2, model.await("two sets") { it.sets == 2 }.sets)
        awaitFile(settingsFile, "the choice") { it.contains("\"sample-week\":2") }
    }

    @Test
    fun sad_a_sets_value_the_plan_does_not_offer_is_not_stored() {
        val model = viewModel()
        model.ready()

        model.chooseSets(5)
        model.chooseSets(2)

        model.await("two sets") { it.sets == 2 }
        val stored = awaitFile(settingsFile, "the choice") { it.contains("\"sample-week\":2") }
        assertFalse(stored, stored.contains(":5"))
    }

    @Test
    fun corner_the_sets_option_dropping_from_three_to_two_makes_items_with_two_done_without_a_rewrite() {
        val model = viewModel()
        model.ready()
        model.tapSet(item("goblet-squat"), circle = 2)
        model.await("two sets") { it.countOn(WEDNESDAY, "goblet-squat") == 2 }
        val stored = awaitFile(progressFile, "two sets") { it.contains("\"goblet-squat\":2") }
        val written = progressFile.lastModified()

        model.chooseSets(2)

        val ready = model.await("done at two") { it.sets == 2 }
        awaitFile(settingsFile, "the choice") { it.contains("\"sample-week\":2") }
        assertTrue(ready.selectedProgress.isDone(item("goblet-squat")))
        assertEquals("the progress file is not rewritten", stored, progressFile.readText())
        assertEquals(written, progressFile.lastModified())
    }

    @Test
    fun raging_stored_counts_of_minus_five_and_int_max_reach_the_state_clamped() {
        progressFile.parentFile?.mkdirs()
        progressFile.writeText(
            """{"version":1,"plans":{"sample-week":{"2026-12-16":{"items":""" +
                """{"goblet-squat":-5,"incline-push-up":2147483647}}}}}""",
        )

        val ready = viewModel().await("progress") { it.selectedProgress.done > 0 }

        assertEquals(0, ready.countOn(WEDNESDAY, "goblet-squat"))
        assertEquals(10, ready.countOn(WEDNESDAY, "incline-push-up"))
        assertEquals(1, ready.selectedProgress.done)
        assertFalse(ready.showRecoveredMessage)
    }

    @Test
    fun raging_a_progress_file_of_random_bytes_shows_the_plan_without_progress_and_the_message_once() {
        progressFile.parentFile?.mkdirs()
        progressFile.writeBytes(Random(SEED).nextBytes(RANDOM_BYTES))
        val model = viewModel()

        val ready = model.await("the message") { it.showRecoveredMessage }
        assertEquals(0, ready.selectedProgress.done)

        model.recoveredMessageShown()

        assertFalse(model.await("no message") { !it.showRecoveredMessage }.showRecoveredMessage)
        model.tapSet(item("goblet-squat"), circle = 1)
        model.await("a set after the reset") { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
    }

    @Test
    fun edge_state_written_before_the_process_ends_is_there_in_the_next_one() {
        val first = viewModel()
        first.ready()
        first.tapSet(item("goblet-squat"), circle = 2)
        first.chooseSets(2)
        first.await("written") { it.countOn(WEDNESDAY, "goblet-squat") == 2 && it.sets == 2 }

        endProcess()
        val ready = viewModel().await("read back") { it.countOn(WEDNESDAY, "goblet-squat") == 2 }

        assertEquals(2, ready.sets)
        assertTrue(ready.selectedProgress.isDone(item("goblet-squat")))
    }

    @Test
    fun edge_on_the_same_date_refreshing_keeps_the_selection() {
        val model = viewModel()
        model.ready()
        model.selectDay(LocalDate.of(2026, 12, 18))
        model.await("Friday") { it.selected == LocalDate.of(2026, 12, 18) }
        clock = Clock.fixed(Instant.parse("2026-12-16T23:59:59Z"), ZoneId.of("UTC"))

        model.refreshToday()

        assertEquals(LocalDate.of(2026, 12, 18), model.ready().selected)
    }

    @Test
    fun edge_midnight_moves_today_and_the_selection_and_keeps_yesterday_s_progress() {
        val model = viewModel()
        model.ready()
        model.toggleCheck(item("plank"))
        model.await("plank") { it.countOn(WEDNESDAY, "plank") == 1 }
        clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneId.of("UTC"))

        model.refreshToday()

        val ready = model.await("Thursday") { it.today == THURSDAY }
        assertEquals(THURSDAY, ready.selected)
        assertEquals("walk", ready.todayDay.dayType.key)
        assertEquals(0, ready.selectedProgress.done)
        assertEquals("Wednesday keeps its check", 1, ready.countOn(WEDNESDAY, "plank"))
    }

    @Test
    fun edge_a_new_date_in_the_same_week_resets_a_selected_day_to_today() {
        val model = viewModel()
        model.ready()
        model.selectDay(LocalDate.of(2026, 12, 18))
        model.await("Friday") { it.selected == LocalDate.of(2026, 12, 18) }
        // Thursday of the same week: Friday is still a day of the shown week.
        clock = Clock.fixed(Instant.parse("2026-12-17T00:00:00Z"), ZoneId.of("UTC"))

        model.refreshToday()

        val ready = model.await("Thursday") { it.today == THURSDAY }
        assertEquals("the selection resets to today (F-02)", THURSDAY, ready.selected)
        assertEquals("walk", ready.selectedDay.dayType.key)
    }

    @Test
    fun sad_a_progress_file_that_cannot_be_read_shows_the_plan_and_a_tap_changes_nothing() {
        // A directory where the file belongs: every read and write is an I/O error, not corruption.
        progressFile.mkdirs()
        val model = viewModel()

        val ready = model.ready()
        assertEquals(0, ready.selectedProgress.done)
        assertFalse(ready.showRecoveredMessage)
        model.toggleCheck(item("plank"))
        Thread.sleep(SETTLE_MS)

        assertEquals(0, model.ready().countOn(WEDNESDAY, "plank"))
        assertTrue(progressFile.isDirectory)
    }

    @Test
    fun sad_after_a_read_error_that_goes_away_the_screen_follows_the_store_again() {
        progressFile.mkdirs()
        val model = viewModel()
        model.ready()
        assertTrue(progressFile.delete())
        // The store reads again after a wait, which the view model's collector spends on the main
        // looper; Robolectric's clock stands still unless it is moved (CLAUDE.md, Gotchas).
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2 * StoreFiles.READ_RETRY_MS))

        model.toggleCheck(item("plank"))

        val ready = model.await("the tap after the failure went away") { it.countOn(WEDNESDAY, "plank") == 1 }
        assertEquals(1, ready.selectedProgress.done)
    }

    @Test
    fun edge_a_new_week_moves_the_week_and_resets_the_selection_to_today() {
        val model = viewModel()
        model.ready()
        model.tapSet(item("goblet-squat"), circle = 1)
        model.await("a set") { it.countOn(WEDNESDAY, "goblet-squat") == 1 }
        model.selectDay(LocalDate.of(2026, 12, 18))
        model.await("Friday") { it.selected == LocalDate.of(2026, 12, 18) }
        // Monday 2026-12-21, the first second of the next week.
        clock = Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneId.of("UTC"))

        model.refreshToday()

        val ready = model.await("the next week") { it.today == LocalDate.of(2026, 12, 21) }
        assertEquals(LocalDate.of(2026, 12, 21), ready.selected)
        assertEquals(LocalDate.of(2026, 12, 21), ready.week.first().date)
        assertEquals(0, ready.progress.sumOf { it.done })
    }

    @Test
    fun edge_a_zone_change_that_changes_the_date_moves_today() {
        val model = viewModel()
        model.ready()
        // The same instant seen in a zone fourteen hours ahead is already Thursday.
        clock =
            Clock.fixed(
                Instant.parse("2026-12-16T09:30:00Z").plusSeconds(60L * 60 * 6),
                ZoneId.of("Pacific/Kiritimati"),
            )

        model.refreshToday()

        val ready = model.await("Thursday") { it.today == THURSDAY }
        assertEquals("walk", ready.todayDay.dayType.key)
    }

    @Test
    fun edge_a_clock_set_back_a_day_moves_today_back() {
        val model = viewModel()
        model.ready()
        clock = Clock.fixed(Instant.parse("2026-12-15T09:30:00Z"), ZoneId.of("UTC"))

        model.refreshToday()

        assertEquals(
            LocalDate.of(2026, 12, 15),
            model.await("Tuesday") { it.today == LocalDate.of(2026, 12, 15) }.today,
        )
    }

    @Test
    fun happy_a_valid_imported_plan_is_the_active_plan() {
        store.activeFile.parentFile?.mkdirs()
        store.activeFile.writeText(PlanFixtures.sample().edit("/name", str("Imported Plan")).toString())

        val ready = viewModel().ready()

        assertEquals("Imported Plan", ready.plan.name)
        assertFalse(ready.isSample)
    }

    @Test
    fun sad_an_unreadable_plan_shows_the_sample_and_the_message_once() {
        store.activeFile.parentFile?.mkdirs()
        store.activeFile.writeText("{ not json")
        val model = viewModel()

        assertTrue(model.ready().isSample)
        assertTrue(model.ready().showRecoveredMessage)

        model.recoveredMessageShown()

        assertFalse(model.await("no message") { !it.showRecoveredMessage }.showRecoveredMessage)
        assertTrue(store.badFile.isFile)
        endProcess()
        assertFalse(viewModel().ready().showRecoveredMessage)
    }

    private fun candidate(name: String): PlanCandidate =
        candidateOf(PlanFixtures.bytesOf(PlanFixtures.renamed("imported-plan", name)))

    @Test
    fun happy_an_import_replaces_the_shown_plan_and_keeps_the_selected_day() {
        val model = viewModel()
        model.ready()
        model.selectDay(LocalDate.of(2026, 12, 18))
        model.await("Friday") { it.selected == LocalDate.of(2026, 12, 18) }

        store.replace(candidate("Imported Plan"))

        val ready = model.await("the import") { it.plan.name == "Imported Plan" }
        assertFalse(ready.isSample)
        assertEquals(LocalDate.of(2026, 12, 18), ready.selected)
    }

    @Test
    fun happy_an_import_and_a_restore_keep_the_progress_of_other_plan_ids() {
        val model = viewModel()
        model.ready()
        model.tapSet(item("goblet-squat"), circle = 3)
        model.await("sample progress") { it.countOn(WEDNESDAY, "goblet-squat") == 3 }
        val stored = awaitFile(progressFile, "the sets and the weight they wrote") { it.contains("\"weight\":20.0") }

        store.replace(candidate("Imported Plan"))
        val imported = model.await("the import") { it.plan.id == "imported-plan" }
        assertEquals("the imported plan has its own progress", 0, imported.selectedProgress.done)
        assertEquals("the import leaves the progress file as it was", stored, progressFile.readText())
        store.restoreSample()

        val restored = model.await("the sample again") { it.isSample }
        assertEquals(3, restored.countOn(WEDNESDAY, "goblet-squat"))
        assertEquals("the restore leaves it too", stored, progressFile.readText())
    }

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

    @Test
    fun sad_a_value_for_a_day_the_screen_does_not_show_is_not_stored() {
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
        ) {
            itemIds += itemId
            values += value
        }

        fun awaitCalls(count: Int) {
            val deadline = System.nanoTime() + TIMEOUT_NS
            while (values.size < count && System.nanoTime() < deadline) Thread.sleep(POLL_MS)
        }
    }

    @Test
    fun happy_restoring_the_sample_shows_the_sample_again() {
        store.replace(candidate("Imported Plan"))
        val model = viewModel()
        assertEquals("Imported Plan", model.ready().plan.name)

        store.restoreSample()

        val ready = model.await("the sample") { it.isSample }
        assertEquals("sample-week", ready.plan.id)
    }

    @Test
    fun corner_an_import_keeps_a_recovered_message_that_has_not_been_shown_yet() {
        store.activeFile.parentFile?.mkdirs()
        store.activeFile.writeText("{ not json")
        val model = viewModel()
        assertTrue(model.ready().showRecoveredMessage)

        store.replace(candidate("Imported Plan"))

        val ready = model.await("the import") { it.plan.name == "Imported Plan" }
        assertTrue("the user is still told once", ready.showRecoveredMessage)
    }

    @Test
    fun corner_a_change_of_the_plan_while_the_first_read_waits_is_not_lost() {
        // The first read waits on a dispatcher the test runs by hand; the plan changes meanwhile.
        val io = HeldDispatcher()
        val model = viewModel(io)
        assertEquals(PlanUiState.Loading, model.state.value)

        store.replace(candidate("Imported Plan"))
        io.runAll()

        assertEquals("Imported Plan", model.await("the newer plan") { it.plan.name == "Imported Plan" }.plan.name)
    }

    @Test
    fun corner_events_before_the_plan_is_read_change_nothing() {
        // A dispatcher that never runs the read leaves the model loading.
        val model = viewModel(HeldDispatcher())

        model.selectDay(WEDNESDAY)
        model.refreshToday()
        model.recoveredMessageShown()
        model.tapSet(item("goblet-squat"), 1)
        model.toggleCheck(item("plank"))
        model.chooseSets(2)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PlanUiState.Loading, model.state.value)
        assertFalse(progressFile.exists())
        assertFalse(settingsFile.exists())
    }

    @Test
    fun happy_the_factory_builds_a_model_from_the_app_container() {
        // The application's own container, so its stores are the only ones over its files; the
        // read runs on the given dispatcher, here on the test's thread.
        val container = (context as YawtaApplication).container
        val factory = PlanViewModel.factory(container, Dispatchers.Unconfined)
        val model = ViewModelProvider.create(ViewModelStore(), factory)[PlanViewModel::class.java]

        assertEquals("sample-week", model.ready().plan.id)
        assertTrue(model.ready().isSample)
    }

    /** Holds every task until [runAll]. */
    private class HeldDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            synchronized(tasks) { tasks.addLast(block) }
        }

        fun runAll() {
            while (true) {
                val next = synchronized(tasks) { tasks.removeFirstOrNull() } ?: return
                next.run()
            }
        }
    }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        val THURSDAY: LocalDate = LocalDate.of(2026, 12, 17)
        const val TIMEOUT_NS = 10_000_000_000L
        const val POLL_MS = 5L
        const val SETTLE_MS = 500L
        const val SEED = 20261217
        const val RANDOM_BYTES = 4096
    }
}
