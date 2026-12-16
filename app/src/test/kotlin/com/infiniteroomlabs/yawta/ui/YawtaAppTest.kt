package com.infiniteroomlabs.yawta.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.data.UnreadableReason
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.settings.ImportActions
import com.infiniteroomlabs.yawta.ui.settings.ImportUi
import com.infiniteroomlabs.yawta.ui.settings.ImportUiState
import com.infiniteroomlabs.yawta.ui.settings.ReminderSettingsUi
import com.infiniteroomlabs.yawta.ui.settings.RemindersUi
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate

/** The app shell (spec F-01): bottom navigation, back, loading, and the one-shot message. */
@RunWith(AndroidJUnit4::class)
class YawtaAppTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan
    private val today = LocalDate.of(2026, 12, 16)

    private fun ready(recovered: Boolean = false) =
        PlanUiState.Ready.of(sample, isSample = true, today = today).copy(showRecoveredMessage = recovered)

    private var shown = 0
    private var imports: ImportUiState by mutableStateOf(ImportUiState.Idle)
    private val calls = mutableListOf<String>()

    private fun show(initial: PlanUiState) {
        compose.setContent {
            var state by remember { mutableStateOf(initial) }
            YawtaTheme(darkTheme = false) {
                YawtaApp(
                    state = state,
                    planActions =
                        PlanActions(
                            onRecoveredMessageShown = {
                                shown++
                                state = (state as PlanUiState.Ready).copy(showRecoveredMessage = false)
                            },
                        ),
                    log = LogUiState.Ready(sample, sets = 3, records = emptyMap()),
                    import =
                        ImportUi(
                            imports,
                            ImportActions(
                                onPick = { calls += "pick" },
                                onConfirm = { calls += "confirm" },
                                onDismiss = {
                                    calls += "dismiss"
                                    imports = ImportUiState.Idle
                                },
                                onCancel = { calls += "cancel" },
                                onRestoreSample = { calls += "restore" },
                                onMessageShown = {
                                    calls += "shown $it"
                                    imports = ImportUiState.Idle
                                },
                            ),
                        ),
                )
            }
        }
    }

    /** A bottom navigation item; "Plan" and "Settings" are also headings on a screen. */
    private fun nav(label: String) = compose.onNode(hasText(label) and hasClickAction())

    @Test
    fun happy_the_app_starts_on_plan_with_four_destinations() {
        show(ready())

        listOf("Plan", "Log", "Notes", "Settings").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Plan").assertIsSelected()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
    }

    @Test
    fun happy_each_destination_shows_its_screen() {
        show(ready())

        compose.onNodeWithText("Notes").performClick()
        compose.onNodeWithText("Rules").assertIsDisplayed()
        compose.onNodeWithText("Log").performClick()
        compose
            .onNodeWithText(
                "Nothing is logged yet. The sets you mark done and the values you enter appear here, newest first.",
            ).assertIsDisplayed()
        nav("Settings").performClick()
        compose.onNodeWithText("Import plan").assertIsDisplayed()
        nav("Plan").performClick()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
    }

    @Test
    fun happy_back_from_another_destination_returns_to_plan() {
        show(ready())
        compose.onNodeWithText("Notes").performClick()

        compose.onNodeWithText("Rules").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        assertEquals("back must not close the app", false, compose.activity.isFinishing)
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        compose.onNodeWithText("Plan").assertIsSelected()
    }

    @Test
    fun edge_while_the_plan_is_read_a_progress_indicator_shows() {
        show(PlanUiState.Loading)

        compose.onNodeWithContentDescription("Loading the plan").assertIsDisplayed()
    }

    @Test
    fun sad_an_unreadable_plan_is_announced_once() {
        show(ready(recovered = true))

        compose.onNodeWithText("Saved data was unreadable and has been reset").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(SNACKBAR_SHORT_MS)
        compose.waitForIdle()

        assertEquals(1, shown)
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
    }

    @Test
    fun happy_with_reminders_on_an_import_says_that_they_will_follow_the_new_plan() {
        val question = ImportUiState.Confirm("Shared Plan", trainingDays = 4, items = 12)
        compose.setContent {
            YawtaTheme(darkTheme = false) {
                val reminders = RemindersUi(ReminderSettingsUi(enabled = true))
                YawtaApp(ready(), PlanActions(), ImportUi(question, reminders = reminders))
            }
        }

        compose.onNodeWithText("Session reminders are on and will follow this plan.").assertIsDisplayed()
    }

    @Test
    fun sad_reminders_turned_on_on_the_question_that_cannot_show_are_told_once() {
        var told = 0
        var notAllowed by mutableStateOf(true)
        compose.setContent {
            YawtaTheme(darkTheme = false) {
                val reminders =
                    RemindersUi(notAllowed = notAllowed) {
                        told++
                        notAllowed = false
                    }
                YawtaApp(ready(), PlanActions(), ImportUi(reminders = reminders))
            }
        }

        compose.onNodeWithText(NOT_ALLOWED).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(SNACKBAR_SHORT_MS)
        compose.waitForIdle()

        assertEquals(1, told)
        compose.onNodeWithText(NOT_ALLOWED).assertDoesNotExist()
    }

    @Test
    fun happy_the_settings_destination_starts_the_picker() {
        show(ready())
        nav("Settings").performClick()

        compose.onNodeWithText("Import plan").performClick()

        assertEquals(listOf("pick"), calls)
    }

    @Test
    fun happy_a_plan_that_waits_for_confirmation_is_asked_about_on_any_destination() {
        show(ready())
        nav("Notes").performClick()

        imports = ImportUiState.Confirm("Shared Plan", trainingDays = 4, items = 12)
        compose.waitForIdle()

        compose.onNodeWithText("Import this plan?").assertIsDisplayed()
        compose.onNodeWithText("Shared Plan").assertIsDisplayed()
        compose.confirmImport()
        assertEquals(listOf("confirm"), calls)
    }

    @Test
    fun happy_a_finished_import_is_announced_once_and_cleared() {
        show(ready())

        imports = ImportUiState.Imported("Shared Plan")
        compose.waitForIdle()

        compose.onNodeWithText("Imported ${iso("Shared Plan")}").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(SNACKBAR_SHORT_MS)
        compose.waitForIdle()
        assertEquals(listOf("shown ${ImportUiState.Imported("Shared Plan")}"), calls)
        assertEquals(ImportUiState.Idle, imports)
    }

    @Test
    fun happy_restoring_the_sample_is_announced() {
        show(ready())

        imports = ImportUiState.Restored
        compose.waitForIdle()

        compose.onNodeWithText("The sample plan is active again").assertIsDisplayed()
    }

    @Test
    fun sad_a_refused_file_is_shown_over_the_loading_screen_too() {
        show(PlanUiState.Loading)

        imports = ImportUiState.Unreadable(UnreadableReason.NO_ACCESS)
        compose.waitForIdle()

        compose.onNodeWithText("The file could not be read").assertIsDisplayed()
        compose.onNodeWithContentDescription("Loading the plan").assertIsDisplayed()
    }

    private companion object {
        // Longer than a short snackbar shows (4 seconds).
        const val SNACKBAR_SHORT_MS = 10_000L
        const val NOT_ALLOWED =
            "Reminders are on, but notifications are not allowed, so none is shown. You can allow them in Settings."
    }
}
