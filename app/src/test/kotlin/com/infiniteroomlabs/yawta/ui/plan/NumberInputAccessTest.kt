package com.infiniteroomlabs.yawta.ui.plan

import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        // The write of what the user is typing failed: the message appears under the focused input.
        var current by mutableStateOf(ready())
        compose.setContent { YawtaTheme(darkTheme = false) { PlanScreen(current, PlanActions()) } }
        scrollTo("Goblet squat")
        input().performScrollTo()
        type("25")
        current = ready().copy(unsaved = setOf(UnsavedValue(sample.id, WEDNESDAY, "goblet-squat", "weight")))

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

    /** Where the squat's name is after the list is scrolled to its top and then down to the name. */
    private fun squatNameAfterScrollingBack(): Float {
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(0)
        scrollTo("Goblet squat")
        compose.waitForIdle()
        return compose
            .onNodeWithText("Goblet squat")
            .fetchSemanticsNode()
            .positionInRoot.y
    }

    @Test
    @Config(qualifiers = "w411dp-h260dp")
    fun edge_a_refusal_the_user_moved_on_from_does_not_pull_the_list_when_its_row_comes_back() {
        // Code-review finding 4: a refused text stays after the focus leaves (only Done resets it), so
        // its line is composed again each time its row comes back into the list; it must not scroll the
        // list each time.
        show()
        val before = squatNameAfterScrollingBack()
        input().performScrollTo()
        type("-")
        compose.onNodeWithText(refusal).assertIsDisplayed()
        scrollTo(pushUp.name)
        input(pushUp).performScrollTo().performClick()
        input(pushUp).assertIsFocused()

        val after = squatNameAfterScrollingBack()

        assertEquals("the list stops where the scroll took it", before, after, 1f)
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
    fun edge_a_rotation_while_another_day_shows_does_not_take_the_focus_when_the_day_comes_back() {
        // Code-review finding 3 (a): the input of a day that is not shown at the rotation is not on the
        // screen to take the focus back, and must not take it when the user returns to that day.
        var current by mutableStateOf(ready())
        val tester = StateRestorationTester(compose)
        lateinit var focus: FocusManager
        tester.setContent {
            focus = LocalFocusManager.current
            YawtaTheme(darkTheme = false) { PlanScreen(current, PlanActions()) }
        }
        scrollTo("Goblet squat")
        type("33")
        input().assertIsFocused()
        current = ready().copy(selected = MONDAY)
        compose.waitForIdle()

        compose.runOnIdle { focus.clearFocus() }
        tester.emulateSavedInstanceStateRestore()
        current = ready()
        compose.waitForIdle()
        scrollTo("Goblet squat")

        input().assertIsNotFocused()
    }

    @Test
    @Config(qualifiers = "w411dp-h260dp")
    fun edge_an_input_scrolled_away_at_the_rotation_does_not_take_the_focus_when_it_comes_back() {
        // Code-review finding 3 (b): the input is not composed right after the rotation (the list
        // shows its top), so the restore must not wait for it and open the keyboard when the user
        // later scrolls to it.
        val tester = StateRestorationTester(compose)
        lateinit var focus: FocusManager
        tester.setContent {
            focus = LocalFocusManager.current
            YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) }
        }
        scrollTo("Goblet squat")
        input().performScrollTo()
        type("33")
        input().assertIsFocused()
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(0)

        compose.runOnIdle { focus.clearFocus() }
        tester.emulateSavedInstanceStateRestore()
        scrollTo("Goblet squat")
        input().performScrollTo()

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

    /** The first Compose view under [view]'s window: what the system's accessibility service reads through. */
    private fun composeViewOf(view: View): View? =
        if (view.javaClass.name.contains("AndroidComposeView")) {
            view
        } else {
            (view as? ViewGroup)?.let { group ->
                (0 until group.childCount).firstNotNullOfOrNull { composeViewOf(group.getChildAt(it)) }
            }
        }

    /** Types into the squat's input, shows then (when [putAway]) hides the keyboard, and rotates as the device does. */
    private fun rotateWithKeyboard(putAway: Boolean) {
        lateinit var host: View
        lateinit var focus: FocusManager
        val tester = StateRestorationTester(compose)
        tester.setContent {
            host = LocalView.current
            focus = LocalFocusManager.current
            YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) }
        }
        scrollTo("Goblet squat")
        type("33")
        input().assertIsFocused()
        keyboard(host, visible = true)
        if (putAway) keyboard(host, visible = false)

        compose.runOnIdle { focus.clearFocus() }
        tester.emulateSavedInstanceStateRestore()
        scrollTo("Goblet squat")
    }

    /** What the window's insets say when the keyboard shows or goes. */
    private fun keyboard(
        host: View,
        visible: Boolean,
    ) {
        val ime = WindowInsetsCompat.Type.ime()
        val insets =
            WindowInsetsCompat
                .Builder()
                .setInsets(
                    ime,
                    androidx.core.graphics.Insets
                        .of(0, 0, 0, if (visible) KEYBOARD_PX else 0),
                ).setVisible(ime, visible)
                .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(composeViewOf(host.rootView)!!, insets) }
        compose.waitForIdle()
    }

    @Test
    fun happy_a_keyboard_that_is_up_at_the_rotation_comes_back_with_the_focus() {
        rotateWithKeyboard(putAway = false)

        input().assertIsFocused()
    }

    @Test
    fun edge_a_keyboard_put_away_with_back_does_not_come_back_after_a_rotation() {
        // QA-2: Back hides the keyboard and leaves the focus in the input; the rotation then gave the
        // focus, and so the keyboard, back to it.
        rotateWithKeyboard(putAway = true)

        input().assertIsNotFocused()
    }

    @Test
    fun happy_the_field_s_own_accessibility_node_has_its_name_its_value_and_its_error() {
        // QA-5: a contentDescription on a field that merges its children never reaches the node a screen
        // reader reads (the delegate sets it only for a node without children), so the field had no name.
        // This reads the node the way an accessibility service does, not the semantics tree.
        lateinit var host: View
        compose.setContent {
            host = LocalView.current
            YawtaTheme(darkTheme = false) { PlanScreen(ready(), PlanActions()) }
        }
        scrollTo("Goblet squat")
        input().performTextClearance()
        type("-")
        compose.waitForIdle()

        val provider = composeViewOf(host.rootView)!!.accessibilityNodeProvider
        val info = provider.createAccessibilityNodeInfo(input().fetchSemanticsNode().id)!!

        assertTrue(
            "the field is one focusable edit box",
            info.isFocusable && info.className == "android.widget.EditText",
        )
        assertEquals("the value", "-", info.text.toString())
        assertEquals("the error", refusal, info.error.toString())
        assertTrue(
            "the name: ${info.hintText}",
            info.hintText.toString().contains("Weight") && info.hintText.toString().contains("lbs"),
        )
    }

    private companion object {
        const val KEYBOARD_PX = 300
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
    }
}
