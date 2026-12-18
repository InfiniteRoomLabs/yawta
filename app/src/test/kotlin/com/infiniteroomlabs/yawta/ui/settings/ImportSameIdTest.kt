package com.infiniteroomlabs.yawta.ui.settings

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.data.PlanStore
import com.infiniteroomlabs.yawta.data.fixedClock
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.isolate
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream

/**
 * What the import confirmation says when the file has the id of the active plan and another name
 * (Phase 10, spec section 6): the stored progress is kept by plan id, so it will be shown for the new
 * plan, and the user is told before the plan is replaced. The flow decides it from the store; the
 * dialog shows it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportSameIdTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private fun store(): PlanStore = PlanStore(folder.root, fixedClock) { PlanFixtures.sampleBytes }

    private fun flow(store: PlanStore) =
        ImportFlow(store, Dispatchers.Unconfined, CoroutineScope(Dispatchers.Main.immediate))

    private fun plan(
        id: String,
        name: String,
    ) = PlanFixtures.bytesOf(PlanFixtures.renamed(id, name))

    /** Imports [bytes] and returns what the flow then shows, once it is not reading. */
    private fun ImportFlow.show(bytes: ByteArray): ImportUiState {
        import({ ByteArrayInputStream(bytes) })
        repeat(PUMPS) {
            shadowOf(Looper.getMainLooper()).idle()
            if (state.value != ImportUiState.Reading) return state.value
            Thread.sleep(PUMP_MS)
        }
        return state.value
    }

    private fun ImportFlow.confirmed() {
        confirm()
        repeat(PUMPS) {
            shadowOf(Looper.getMainLooper()).idle()
            if (state.value is ImportUiState.Imported) return
            Thread.sleep(PUMP_MS)
        }
    }

    private fun sameIdAs(state: ImportUiState) = (state as ImportUiState.Confirm).sameIdAs

    @Test
    fun happy_a_file_with_the_active_plans_id_and_another_name_says_whose_progress_it_will_show() {
        // The sample is the active plan; the file keeps its id and has another name.
        val shown = flow(store()).show(plan("sample-week", "Another Name"))

        assertEquals("Sample Week", sameIdAs(shown))
    }

    @Test
    fun happy_it_is_the_name_of_the_plan_that_was_imported_not_of_the_sample() {
        val store = store()
        val first = flow(store)
        first.show(plan("my-plan", "My Plan"))
        first.confirmed()
        assertEquals("my-plan", store.read().plan.id)

        val shown = flow(store).show(plan("my-plan", "My Plan, Second Version"))

        assertEquals("My Plan", sameIdAs(shown))
    }

    @Test
    fun edge_a_file_with_the_same_id_and_the_same_name_says_nothing_extra() {
        assertNull(sameIdAs(flow(store()).show(plan("sample-week", "Sample Week"))))
    }

    @Test
    fun edge_a_file_with_another_id_says_nothing_extra_even_with_the_same_name() {
        assertNull(sameIdAs(flow(store()).show(plan("another-id", "Sample Week"))))
    }

    @Test
    fun edge_an_active_plan_that_cannot_be_read_says_nothing_extra_and_the_import_goes_on() {
        val store = store()
        // A directory where the plan file is: the store cannot read it, and the import is still offered.
        store.activeFile.mkdirs()

        val shown = flow(store).show(plan("sample-week", "Another Name"))

        assertNull(sameIdAs(shown))
    }

    @Test
    fun happy_the_confirmation_says_it_and_names_the_plan_inside_an_isolate() {
        val name = "Week A"
        val question = ImportUiState.Confirm("Week B", trainingDays = 5, items = 9, sameIdAs = name)
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(question, ImportActions()) } }

        compose
            .onNodeWithText(
                "It has the same id as the current plan, ${isolate(name)}, so the progress saved for that plan " +
                    "will be shown for this one.",
            ).assertIsDisplayed()
    }

    @Test
    fun edge_a_confirmation_without_it_does_not_say_it() {
        val question = ImportUiState.Confirm("Week B", trainingDays = 5, items = 9)
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(question, ImportActions()) } }

        compose.onNodeWithText("It replaces the current plan.").assertIsDisplayed()
        compose.onNodeWithText("It has the same id", substring = true).assertDoesNotExist()
    }

    @Test
    fun raging_a_name_with_a_direction_override_stays_inside_the_apps_own_sentence() {
        // U+202E would reverse what follows it; the isolate keeps the app's words and punctuation in order.
        val hostile = "A${Char(0x202E)}B"
        val question = ImportUiState.Confirm("Week B", trainingDays = 5, items = 9, sameIdAs = hostile)
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(question, ImportActions()) } }

        compose
            .onNodeWithText(
                "It has the same id as the current plan, ${isolate(hostile)}, so the progress",
                substring = true,
            ).assertIsDisplayed()
    }

    private companion object {
        const val PUMPS = 200
        const val PUMP_MS = 10L
    }
}
