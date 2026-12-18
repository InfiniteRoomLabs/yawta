package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The number inputs of the Plan screen for people who cannot see all of the screen at once (Phase 10;
 * spec F-20, section 8): the refusal message is brought into view when it appears, the input being
 * edited has the focus again after a rotation, and a screen reader is told what is wrong with an
 * input as it happens. The text of the inputs themselves is in [TrackedFieldsTest]; the keyboard and
 * the real window are in the device test `NumberInputTest`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h640dp")
class NumberInputAccessTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan
    private val squat = sample.item("goblet-squat")
    private val pushUp = sample.item("incline-push-up")
    private val refusal = "Enter a number from 0 to 100000."

    private fun ready() = PlanUiState.Ready.of(sample, isSample = true, today = WEDNESDAY, stored = StoredPlan())

    private fun show() {
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) } }
    }

    private fun scrollTo(text: String) = compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(text))

    private fun input(item: Item = squat) = compose.onNodeWithTag(trackedInputTag(item.id, item.track.first().key))

    /** Types [text] one key at a time, as a keyboard sends it. */
    private fun type(
        text: String,
        item: Item = squat,
    ) {
        for (key in text) input(item).performTextInput(key.toString())
    }

    @Test
    @Config(qualifiers = "w411dp-h260dp")
    fun happy_the_refusal_is_brought_into_view_when_it_appears_below_the_fold() {
        show()
        scrollTo("Goblet squat")
        // The input at the bottom edge of the list: whatever sits under it is below the fold.
        input().performScrollTo()
        input().assertIsDisplayed()

        type("-")

        compose.onNodeWithText(refusal).assertIsDisplayed()
    }

    @Test
    fun edge_a_valid_text_brings_nothing_into_view_and_the_input_stays_where_it_was() {
        show()
        scrollTo("Goblet squat")
        input().performScrollTo()

        type("25")

        input().assertIsDisplayed()
        compose.onNodeWithText(refusal).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h260dp")
    fun happy_an_input_that_could_not_be_saved_has_its_message_brought_into_view_too() {
        val unsaved = UnsavedValue(sample.id, WEDNESDAY, "goblet-squat", "weight")
        compose.setContent {
            YawtaTheme(darkTheme = false) { PlanScreen(ready().copy(unsaved = setOf(unsaved)), PlanActions()) }
        }
        scrollTo("Goblet squat")

        compose.onNodeWithText("Could not be saved.").assertIsDisplayed()
    }

    @Test
    fun happy_a_screen_reader_says_the_refusal_as_it_appears_and_with_the_input() {
        show()
        scrollTo("Goblet squat")
        input().performScrollTo()

        type("-")

        compose
            .onNodeWithText(refusal)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        input().assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, refusal))
    }

    @Test
    fun edge_an_input_without_a_problem_says_none() {
        show()
        scrollTo("Goblet squat")

        type("12")

        input().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test
    fun happy_an_input_that_could_not_be_saved_says_so_with_the_input() {
        val unsaved = UnsavedValue(sample.id, WEDNESDAY, "goblet-squat", "weight")
        compose.setContent {
            YawtaTheme(darkTheme = false) { PlanScreen(ready().copy(unsaved = setOf(unsaved)), PlanActions()) }
        }
        scrollTo("Goblet squat")

        input().assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Could not be saved."))
    }

    /**
     * Types [text] into [item]'s input, then rotates as the managed device does: the focus is cleared
     * while the window still has it, then the state is saved and restored.
     */
    private fun typeAndRotate(
        text: String,
        item: Item = squat,
        before: () -> Unit = {},
    ) {
        val tester = StateRestorationTester(compose)
        lateinit var focus: FocusManager
        tester.setContent {
            focus = LocalFocusManager.current
            YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) }
        }
        scrollTo(item.name)
        input(item).performTextClearance()
        type(text, item)
        input(item).assertIsFocused()
        before()

        compose.runOnIdle { focus.clearFocus() }
        tester.emulateSavedInstanceStateRestore()
        scrollTo(item.name)
    }

    @Test
    fun happy_the_input_being_edited_has_the_focus_again_after_a_rotation() {
        typeAndRotate("33")

        input().assertIsFocused()
        // And what was typed is still there (it was saved with the input).
        input().assertTextEquals("33")
    }

    @Test
    fun happy_it_is_the_input_the_user_moved_to_that_gets_the_focus_back() {
        // The squat's input was edited first, the push-up's last: the push-up's gets the focus.
        typeAndRotate("7", pushUp) {
            scrollTo(squat.name)
            input(squat).performTextInput("5")
            scrollTo(pushUp.name)
            input(pushUp).performTextInput("7")
        }

        input(pushUp).assertIsFocused()
        input(squat).assertIsNotFocused()
    }

    @Test
    fun edge_an_input_finished_with_done_has_no_focus_after_a_rotation() {
        typeAndRotate("33") { input().performImeAction() }

        input().assertIsNotFocused()
    }

    @Test
    fun edge_showing_another_day_and_coming_back_does_not_take_the_focus_back() {
        // Only a memory restored from saved state hands its input the focus; a live one never does.
        var current by mutableStateOf(ready())
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(current, PlanActions()) } }
        scrollTo("Goblet squat")
        type("33")
        input().assertIsFocused()

        current = ready().copy(selected = MONDAY)
        compose.waitForIdle()
        current = ready()
        compose.waitForIdle()
        scrollTo("Goblet squat")

        input().assertIsNotFocused()
    }

    @Test
    fun edge_nothing_is_focused_after_a_rotation_when_no_input_was_edited() {
        val tester = StateRestorationTester(compose)
        tester.setContent { YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) } }
        scrollTo("Goblet squat")

        tester.emulateSavedInstanceStateRestore()
        scrollTo("Goblet squat")

        input().assertIsNotFocused()
    }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
    }
}
