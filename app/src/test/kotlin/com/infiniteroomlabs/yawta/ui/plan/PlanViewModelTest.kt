package com.infiniteroomlabs.yawta.ui.plan

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.AppContainer
import com.infiniteroomlabs.yawta.data.ImportCheck
import com.infiniteroomlabs.yawta.data.PlanCandidate
import com.infiniteroomlabs.yawta.data.PlanImporter
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Plan and Notes view model over the real plan store (the bundled asset read through the
 * Android asset manager, files in a temporary directory) and a fake clock.
 */
@RunWith(AndroidJUnit4::class)
class PlanViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Wednesday 2026-12-16, 09:30 in UTC.
    private var clock: Clock = Clock.fixed(Instant.parse("2026-12-16T09:30:00Z"), ZoneId.of("UTC"))

    // Lazy: the temporary folder exists only once its rule has started.
    private val store by lazy {
        PlanStore(
            folder.root,
        ) { context.assets.open("sample.plan.json").use { it.readBytes() } }
    }

    private fun viewModel() = PlanViewModel(store, { clock }, Dispatchers.Unconfined)

    private fun PlanViewModel.ready() = state.value as PlanUiState.Ready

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
        assertFalse(ready.showRecoveredMessage)
    }

    @Test
    fun happy_selecting_a_day_of_the_week_changes_only_the_selection() {
        val model = viewModel()

        model.selectDay(LocalDate.of(2026, 12, 19))

        assertEquals(LocalDate.of(2026, 12, 19), model.ready().selected)
        assertEquals(
            "rest",
            model
                .ready()
                .selectedDay.dayType.key,
        )
        assertEquals(WEDNESDAY, model.ready().today)
    }

    @Test
    fun sad_a_date_outside_the_week_is_not_selected() {
        val model = viewModel()

        model.selectDay(LocalDate.of(2026, 12, 21))

        assertEquals(WEDNESDAY, model.ready().selected)
    }

    @Test
    fun edge_on_the_same_date_refreshing_keeps_the_selection() {
        val model = viewModel()
        model.selectDay(LocalDate.of(2026, 12, 18))
        clock = Clock.fixed(Instant.parse("2026-12-16T23:59:59Z"), ZoneId.of("UTC"))

        model.refreshToday()

        assertEquals(LocalDate.of(2026, 12, 18), model.ready().selected)
    }

    @Test
    fun edge_a_new_week_moves_the_week_and_resets_the_selection_to_today() {
        val model = viewModel()
        model.selectDay(LocalDate.of(2026, 12, 18))
        // Monday 2026-12-21, the first second of the next week.
        clock = Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneId.of("UTC"))

        model.refreshToday()

        val ready = model.ready()
        assertEquals(LocalDate.of(2026, 12, 21), ready.today)
        assertEquals(LocalDate.of(2026, 12, 21), ready.selected)
        assertEquals(LocalDate.of(2026, 12, 21), ready.week.first().date)
    }

    @Test
    fun edge_a_zone_change_that_changes_the_date_moves_today() {
        val model = viewModel()
        // The same instant seen in a zone fourteen hours ahead is already Thursday.
        clock =
            Clock.fixed(
                Instant.parse("2026-12-16T09:30:00Z").plusSeconds(60L * 60 * 6),
                ZoneId.of("Pacific/Kiritimati"),
            )

        model.refreshToday()

        assertEquals(LocalDate.of(2026, 12, 17), model.ready().today)
        assertEquals(
            "walk",
            model
                .ready()
                .todayDay.dayType.key,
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

        assertFalse(model.ready().showRecoveredMessage)
        assertTrue(store.badFile.isFile)
        assertFalse(viewModel().ready().showRecoveredMessage)
    }

    private fun candidate(name: String): PlanCandidate {
        val bytes =
            PlanFixtures
                .sample()
                .edit("/id", str("imported-plan"))
                .edit("/name", str(name))
                .toString()
        return (
            PlanImporter.check {
                ByteArrayInputStream(
                    bytes.encodeToByteArray(),
                )
            } as ImportCheck.Accepted
        ).candidate
    }

    @Test
    fun happy_an_import_replaces_the_shown_plan_and_keeps_the_selected_day() {
        val model = viewModel()
        model.selectDay(LocalDate.of(2026, 12, 18))

        store.replace(candidate("Imported Plan"))

        val ready = model.ready()
        assertEquals("Imported Plan", ready.plan.name)
        assertFalse(ready.isSample)
        assertEquals(LocalDate.of(2026, 12, 18), ready.selected)
    }

    @Test
    fun happy_restoring_the_sample_shows_the_sample_again() {
        store.replace(candidate("Imported Plan"))
        val model = viewModel()
        assertEquals("Imported Plan", model.ready().plan.name)

        store.restoreSample()

        assertTrue(model.ready().isSample)
        assertEquals("sample-week", model.ready().plan.id)
    }

    @Test
    fun corner_an_import_keeps_a_recovered_message_that_has_not_been_shown_yet() {
        store.activeFile.parentFile?.mkdirs()
        store.activeFile.writeText("{ not json")
        val model = viewModel()
        assertTrue(model.ready().showRecoveredMessage)

        store.replace(candidate("Imported Plan"))

        assertTrue("the user is still told once", model.ready().showRecoveredMessage)
        assertEquals("Imported Plan", model.ready().plan.name)
    }

    @Test
    fun corner_a_change_of_the_plan_before_the_first_read_ends_is_not_lost() {
        // The read and the change both happen before the model looked: it shows the newest plan.
        store.replace(candidate("Imported Plan"))

        assertEquals("Imported Plan", viewModel().ready().plan.name)
    }

    @Test
    fun corner_events_before_the_plan_is_read_change_nothing() {
        // A dispatcher that never runs the read leaves the model loading.
        val model = PlanViewModel(store, { clock }, NeverDispatcher)

        model.selectDay(WEDNESDAY)
        model.refreshToday()
        model.recoveredMessageShown()

        assertEquals(PlanUiState.Loading, model.state.value)
    }

    @Test
    fun happy_the_factory_builds_a_model_from_the_app_container() {
        // The read runs on the given dispatcher, here on the test's thread; the app reads on
        // Dispatchers.IO, which MainActivityTest waits through.
        val factory = PlanViewModel.factory(AppContainer(context), Dispatchers.Unconfined)
        val model = ViewModelProvider.create(ViewModelStore(), factory)[PlanViewModel::class.java]

        assertEquals("sample-week", model.ready().plan.id)
        assertTrue(model.ready().isSample)
    }

    /** Takes every task and runs none. */
    private object NeverDispatcher : kotlinx.coroutines.CoroutineDispatcher() {
        override fun dispatch(
            context: kotlin.coroutines.CoroutineContext,
            block: Runnable,
        ) = Unit
    }

    private companion object {
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
    }
}
