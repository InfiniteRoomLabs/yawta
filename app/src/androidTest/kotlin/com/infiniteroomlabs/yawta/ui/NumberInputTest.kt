package com.infiniteroomlabs.yawta.ui

import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.View
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import com.infiniteroomlabs.yawta.e2e.TrackingFiles
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.plan.trackedInputTag
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * The refusal under a number input with the soft keyboard on the screen (Phase 10, spec F-20,
 * section 8), on a device or an emulator and never on Robolectric, which has no keyboard. The
 * plan is the test APK's synthetic numbers plan, ten items each with a weight field, so the last
 * item's input sits at the bottom of the list, where the keyboard covers the screen. The test makes
 * the keyboard show (an emulator has a hardware keyboard, which keeps the soft one away), taps the
 * last input, types a minus sign (a text no number follows), and asks where the input and its
 * refusal are: both must be above the keyboard, which is read from the window's insets. It is not
 * a numbered case of spec section 11 (the list stays at thirteen); the Robolectric tests of
 * `NumberInputAccessTest` carry the rest. It puts the keyboard setting back and removes the plan.
 */
@RunWith(AndroidJUnit4::class)
class NumberInputTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** Reads the node tree of the activity the test starts; it starts none itself. */
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SystemDialogRule("yawta")).around(compose)

    private var keyboardSetting: String? = null

    @Before
    fun showTheSoftKeyboard() {
        TrackingFiles.installPlan(NUMBERS_PLAN)
        // A value read from the device is checked before it is written back.
        keyboardSetting =
            shell("settings get secure show_ime_with_hard_keyboard").trim().takeIf { it in setOf("0", "1") }
        shell("settings put secure show_ime_with_hard_keyboard 1")
    }

    @After
    fun putTheKeyboardSettingBack() {
        device.setOrientationNatural()
        device.unfreezeRotation()
        shell("settings put secure show_ime_with_hard_keyboard ${keyboardSetting ?: 0}")
        TrackingFiles.clear()
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            it.readBytes().decodeToString()
        }

    private val lastInput get() = compose.onNodeWithTag(trackedInputTag("lift-10", "weight"))

    /** The window's root view: the decor view of the activity that is resumed. */
    private fun rootView(): View {
        var view: View? = null
        instrumentation.runOnMainSync {
            view =
                ActivityLifecycleMonitorRegistry
                    .getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull()
                    ?.window
                    ?.decorView
        }
        return checkNotNull(view) { "no resumed activity" }
    }

    /** The top of the keyboard in the window's own coordinates, or null while it is not shown. */
    private fun keyboardTop(): Int? {
        val view = rootView()
        val insets = ViewCompat.getRootWindowInsets(view)
        return if (insets?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
            view.height - insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        } else {
            null
        }
    }

    private fun boundsInWindow(node: SemanticsNodeInteraction): Rect {
        val bounds = node.fetchSemanticsNode().boundsInWindow
        return Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
    }

    /** What the window's insets say about the keyboard, for the message of a wait that timed out. */
    private fun keyboardState(): String {
        val view = rootView()
        val insets = ViewCompat.getRootWindowInsets(view)
        return "ime visible=${insets?.isVisible(WindowInsetsCompat.Type.ime())} " +
            "bottom=${insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom} window height=${view.height}"
    }

    private val device: UiDevice get() = UiDevice.getInstance(instrumentation)

    /** Starts the app, taps the last input, and waits until the keyboard really is on the screen. */
    private fun showKeyboardOnLastInput() {
        TrackingFiles.launch()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(NUMBERS_PLAN_NAME).fetchSemanticsNodes().isNotEmpty()
        }
        // The last item's input, at the bottom of the list.
        scrollToLastInput()
        lastInput.performClick()
        waitForKeyboard()
    }

    private fun scrollToLastInput() {
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText("Lift 10")) }.isSuccess
        }
    }

    /** The trigger first: the keyboard slides in, and its insets say "visible" a few frames before a height. */
    private fun waitForKeyboard() {
        val deadline = System.nanoTime() + TIMEOUT_MS * NANOS_PER_MS
        while (keyboardTop()?.let { it < rootView().height - MIN_KEYBOARD_PX } != true) {
            check(System.nanoTime() < deadline) { "the keyboard did not show: ${keyboardState()}" }
            Thread.sleep(POLL_MS)
        }
    }

    /** Turns the screen on its side as a person does; the activity is made again, from its saved state. */
    private fun rotate() {
        device.setOrientationLeft()
        compose.waitUntil(TIMEOUT_MS) {
            runCatching { compose.onNodeWithTag(PLAN_LIST_TAG).assertIsDisplayed() }.isSuccess
        }
        scrollToLastInput()
    }

    @Test
    fun happy_with_the_keyboard_shown_the_last_input_and_its_refusal_are_above_it() {
        showKeyboardOnLastInput()

        // A keyboard sends one key at a time; a minus sign is no number.
        lastInput.performTextInput("-")

        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(REFUSAL).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        // Waited for, not asked once: the list scrolls the refusal into view a frame or two later.
        compose.waitUntil(TIMEOUT_MS) {
            boundsInWindow(compose.onNodeWithText(REFUSAL)).bottom <=
                (keyboardTop() ?: Int.MAX_VALUE)
        }
        compose.onNodeWithText(REFUSAL).assertIsDisplayed()
        val keyboardNow = checkNotNull(keyboardTop())
        assertTrue(
            "the input is above the keyboard",
            boundsInWindow(lastInput).bottom <= keyboardNow,
        )
        assertTrue(
            "the refusal is above the keyboard",
            boundsInWindow(compose.onNodeWithText(REFUSAL)).bottom <= keyboardNow,
        )
        assertTrue("the keyboard is still shown", keyboardTop() != null)
    }

    @Test
    fun happy_a_keyboard_that_is_up_at_a_rotation_comes_back_with_the_input() {
        showKeyboardOnLastInput()
        lastInput.performTextInput("3")

        rotate()

        // The activity was made again and the focus given back to the input being edited, so the keyboard returns.
        waitForKeyboard()
    }

    @Test
    fun edge_a_keyboard_put_away_with_back_stays_away_after_a_rotation() {
        // QA-2: Back hides the keyboard and leaves the focus in the input; the rotation then brought it back.
        showKeyboardOnLastInput()
        lastInput.performTextInput("3")
        device.pressBack()
        val deadline = System.nanoTime() + TIMEOUT_MS * NANOS_PER_MS
        while (keyboardTop() != null) {
            check(System.nanoTime() < deadline) { "the keyboard did not go: ${keyboardState()}" }
            Thread.sleep(POLL_MS)
        }

        rotate()
        // Whatever would bring the keyboard back does it within moments of the new screen's first frames.
        Thread.sleep(SETTLE_MS)

        assertTrue("the keyboard stays away: ${keyboardState()}", keyboardTop() == null)
    }

    private companion object {
        const val NUMBERS_PLAN = "e2e/numbers.plan.json"
        const val NUMBERS_PLAN_NAME = "E2E Numbers Plan"
        const val REFUSAL = "Enter a number from 0 to 100000."

        // A keyboard is more than this many pixels tall on every emulator and phone this runs on.
        const val MIN_KEYBOARD_PX = 300

        // A wait returns as soon as its condition holds; this only bounds a slow emulator.
        const val TIMEOUT_MS = 60_000L
        const val NANOS_PER_MS = 1_000_000L
        const val POLL_MS = 100L
        const val SETTLE_MS = 4_000L
    }
}
