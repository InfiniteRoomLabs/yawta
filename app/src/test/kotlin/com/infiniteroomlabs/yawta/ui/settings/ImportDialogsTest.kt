package com.infiniteroomlabs.yawta.ui.settings

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.data.UnreadableReason
import com.infiniteroomlabs.yawta.domain.plan.PlanError
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.confirmImport
import com.infiniteroomlabs.yawta.ui.iso
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The dialogs of the import flow (spec F-14): what each state says, and what it never says. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportDialogsTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val calls = mutableListOf<String>()

    private val actions =
        ImportActions(
            onConfirm = { calls += "confirm" },
            onDismiss = { calls += "dismiss" },
            onCancel = { calls += "cancel" },
            onConfirmRestore = { calls += "restore" },
        )

    private fun show(
        state: ImportUiState,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { ImportDialogs(state, actions) } }
    }

    private fun refused(
        rule: String,
        path: String = "/week/monday",
        count: Int = 1,
        message: String = "message",
    ) = ImportUiState.Refused(PlanError(path, rule, message), count)

    @Test
    fun happy_the_confirmation_names_the_plan_its_training_days_and_items() {
        show(ImportUiState.Confirm("My Plan", trainingDays = 5, items = 18))

        compose.onNodeWithText("Import this plan?").assertIsDisplayed()
        compose.onNodeWithText("My Plan").assertIsDisplayed()
        compose.onNodeWithText("5 training days").assertIsDisplayed()
        compose.onNodeWithText("18 items").assertIsDisplayed()
        compose.onNodeWithText("It replaces the current plan.").assertIsDisplayed()
        compose.confirmImport()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("confirm", "dismiss"), calls)
    }

    @Test
    fun raging_a_question_answers_only_after_a_moment_of_its_own_and_a_replacement_starts_it_again() {
        var state by mutableStateOf<ImportUiState>(ImportUiState.Confirm("First Plan", trainingDays = 1, items = 1))
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(state, actions) } }
        compose.mainClock.autoAdvance = false
        val import = hasText("Import") and hasClickAction()

        compose.mainClock.advanceTimeBy(CONFIRM_ARM_MS - 100)
        compose.onNode(import).assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(200)
        compose.onNode(import).assertIsEnabled()

        // A share replaces the question: the same layout, the button in the same place.
        compose.runOnIdle {
            state = ImportUiState.Confirm("Second Plan", trainingDays = 2, items = 2)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Second Plan").assertExists()
        compose.onNode(import).assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(CONFIRM_ARM_MS + 100)
        compose.onNode(import).assertIsEnabled().performClick()
        assertEquals(listOf("confirm"), calls)
    }

    @Test
    fun happy_a_file_that_came_through_a_share_says_it_came_from_another_app() {
        show(ImportUiState.Confirm("Shared", trainingDays = 1, items = 1, fromShare = true))

        compose.onNodeWithText("This file was shared to this app by another app.").assertIsDisplayed()
    }

    @Test
    fun happy_a_file_the_user_picked_does_not_say_it_came_from_another_app() {
        show(ImportUiState.Confirm("Picked", trainingDays = 1, items = 1))

        assertEquals(
            0,
            compose.onAllNodesWithText("This file was shared to this app by another app.").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun raging_the_confirmation_does_not_take_a_tap_another_window_covers() {
        show(ImportUiState.Confirm("Plan", trainingDays = 1, items = 1))

        coveredThenUncoveredTap(button = "Import")

        assertEquals("only the uncovered tap confirms", listOf("confirm"), calls)
    }

    @Test
    fun raging_the_restore_question_does_not_take_a_tap_another_window_covers() {
        show(ImportUiState.ConfirmRestore)

        coveredThenUncoveredTap(button = "Restore")

        assertEquals("only the uncovered tap restores", listOf("restore"), calls)
    }

    /**
     * Waits until [button] answers, then taps it once with the flag the system sets on a touch
     * that another window covers, asserts that nothing was asked for, and taps it once more
     * without the flag.
     */
    private fun coveredThenUncoveredTap(button: String) {
        val node = hasText(button) and hasClickAction()
        compose.waitUntil(ARMED_WAIT_MS) { compose.onAllNodes(node and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        // The window the dialog's content is drawn in: the system marks a touch that another
        // window covers there, and it enters the dialog at that window's root view.
        val window = (compose.onNode(isDialog()).fetchSemanticsNode().root as View).rootView
        val center =
            compose
                .onNode(node)
                .fetchSemanticsNode()
                .boundsInWindow.center

        tap(window, center.x, center.y, MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        compose.waitForIdle()
        assertEquals("a covered tap asks for nothing", emptyList<String>(), calls)

        tap(window, center.x, center.y, flags = 0)
        compose.waitForIdle()
    }

    @Test
    fun happy_the_restore_question_says_what_happens_and_answers_after_a_moment() {
        show(ImportUiState.ConfirmRestore)
        compose.mainClock.autoAdvance = false
        val restore = hasText("Restore") and hasClickAction()

        compose.onNodeWithText("Restore the sample plan?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "The bundled sample plan becomes the active plan again and the imported plan is removed " +
                    "from this app. Progress you saved is kept.",
            ).assertIsDisplayed()
        compose.onNode(restore).assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(CONFIRM_ARM_MS + 100)
        compose.onNode(restore).assertIsEnabled().performClick()
        compose.onNodeWithText("Cancel").performClick()

        assertEquals(listOf("restore", "dismiss"), calls)
    }

    /** A finger down and up at ([x], [y]) of [window], with the motion event [flags] the system sets. */
    private fun tap(
        window: View,
        x: Float,
        y: Float,
        flags: Int,
    ) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER })
            val coords =
                arrayOf(
                    MotionEvent.PointerCoords().apply {
                        this.x = x
                        this.y = y
                        pressure = 1f
                        size = 1f
                    },
                )
            val event =
                MotionEvent.obtain(
                    down,
                    down + if (action == MotionEvent.ACTION_UP) TAP_MS else 0L,
                    action,
                    1,
                    properties,
                    coords,
                    0,
                    0,
                    1f,
                    1f,
                    0,
                    0,
                    InputDevice.SOURCE_TOUCHSCREEN,
                    flags,
                )
            compose.runOnIdle { window.dispatchTouchEvent(event) }
            event.recycle()
        }
    }

    @Test
    fun edge_one_training_day_and_one_item_are_singular() {
        show(ImportUiState.Confirm("One", trainingDays = 1, items = 1))

        compose.onNodeWithText("1 training day").assertIsDisplayed()
        compose.onNodeWithText("1 item").assertIsDisplayed()
    }

    @Test
    fun sad_a_refusal_shows_the_count_the_first_problem_and_where_and_that_the_plan_is_unchanged() {
        show(refused("V-01", count = 3))

        compose.onNodeWithText("This file was not imported").assertIsDisplayed()
        compose.onNodeWithText("3 problems found.").assertIsDisplayed()
        compose.onNodeWithText("First problem: A weekday names a day type that is not defined.").assertIsDisplayed()
        compose.onNodeWithText("Where: ${iso("/week/monday")}").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("dismiss"), calls)
    }

    @Test
    fun edge_one_problem_is_singular_and_the_whole_file_has_no_path() {
        show(refused(PlanRules.JSON, path = "", count = 1))

        compose.onNodeWithText("1 problem found.").assertIsDisplayed()
        compose.onNodeWithText("First problem: The file is empty or is not valid JSON.").assertIsDisplayed()
        compose.onNodeWithText("Where: ${iso("the whole file")}").assertIsDisplayed()
    }

    @Test
    fun edge_at_the_most_counted_the_text_says_at_least() {
        show(refused("type", count = PlanRules.MAX_ERRORS))

        compose.onNodeWithText("Problems found: at least 20.").assertIsDisplayed()
    }

    @Test
    fun happy_rules_with_a_number_in_their_text_say_the_number() {
        val cases =
            mapOf(
                "V-07" to "The plan has too many items. The most allowed is 200.",
                "V-08" to "The file is too large. The most allowed is 256 KB.",
                "depth" to "The file is nested too deeply (levels allowed: 16).",
                "schemaVersion" to "This app reads one plan file version only: 1.",
                "number" to "A number is too long (characters allowed: 40).",
            )
        var current: ImportUiState by mutableStateOf(refused("type"))
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(current, actions) } }
        for ((rule, text) in cases) {
            current = refused(rule)
            compose.waitForIdle()

            compose.onNodeWithText("First problem: $text").assertIsDisplayed()
        }
    }

    @Test
    fun raging_what_the_file_says_never_reaches_the_screen() {
        val secret = "SECRET-FILE-CONTENT"
        show(refused("type", path = "/name", message = "expected a string, found $secret"))

        compose.onNodeWithText(secret, substring = true).assertDoesNotExist()
        compose.onNode(hasText("expected", substring = true)).assertDoesNotExist()
    }

    @Test
    fun raging_a_path_of_a_hundred_thousand_characters_is_cut_and_control_characters_are_visible() {
        val hostile = "/" + "a".repeat(HOSTILE) + "${Char(0x202E)}\u0007"
        show(refused("additionalProperties", path = hostile))

        compose.onNode(hasText("Where: ", substring = true)).assertIsDisplayed()
        compose.onNode(hasText("${Char(0x202E)}", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("...", substring = true)).assertIsDisplayed()
    }

    @Test
    fun raging_a_path_with_a_direction_override_shows_it_as_text_not_as_direction() {
        show(refused("additionalProperties", path = "/${Char(0x202E)}abc/\u0007x"))

        compose.onNode(hasText("\\u202e", substring = true)).assertIsDisplayed()
        compose.onNode(hasText("\\u0007", substring = true)).assertIsDisplayed()
    }

    @Test
    fun raging_a_rule_this_app_does_not_know_gets_the_general_text() {
        show(refused("somethingNew"))

        compose.onNodeWithText("First problem: The file breaks a rule of the plan format.").assertIsDisplayed()
    }

    @Test
    fun sad_an_unreadable_file_says_so_and_that_the_plan_is_unchanged() {
        show(ImportUiState.Unreadable(UnreadableReason.NO_ACCESS))

        compose.onNodeWithText("The file could not be read").assertIsDisplayed()
        compose.onNodeWithText("It could not be opened or read.").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
    }

    @Test
    fun sad_failures_to_save_and_to_restore_say_the_plan_is_unchanged() {
        show(ImportUiState.SaveFailed)
        compose.onNodeWithText("The plan could not be saved").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
    }

    @Test
    fun sad_a_failed_restore_says_so() {
        show(ImportUiState.RestoreFailed)

        compose.onNodeWithText("The sample plan could not be restored").assertIsDisplayed()
        compose.onNodeWithText("The current plan is unchanged.").assertIsDisplayed()
    }

    @Test
    fun happy_reading_can_be_cancelled_and_saving_cannot() {
        show(ImportUiState.Reading)
        compose.onNodeWithText("Reading the file").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun edge_saving_shows_progress_and_no_button() {
        show(ImportUiState.Saving)

        compose.onNodeWithText("Saving the plan").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun edge_no_dialog_shows_while_idle_or_when_only_a_snackbar_is_due() {
        var current: ImportUiState by mutableStateOf(ImportUiState.Idle)
        compose.setContent { YawtaTheme(darkTheme = false) { ImportDialogs(current, actions) } }
        for (state in listOf(ImportUiState.Idle, ImportUiState.Imported("X"), ImportUiState.Restored)) {
            current = state
            compose.waitForIdle()
            compose.onNode(isDialog()).assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_in_the_dark_theme_the_refusal_is_shown() {
        show(refused("V-04", count = 2)) { FontScale(2.0f) { YawtaTheme(darkTheme = true, content = it) } }

        compose.onNodeWithText("This file was not imported").assertIsDisplayed()
        compose.onNodeWithText("OK").assertIsDisplayed()
    }

    private companion object {
        const val HOSTILE = 100_000

        // A bound on waiting for the Import button to answer, which takes CONFIRM_ARM_MS.
        const val ARMED_WAIT_MS = 5_000L

        // How long the finger stays down: a tap, well under a long press.
        const val TAP_MS = 50L
    }
}
