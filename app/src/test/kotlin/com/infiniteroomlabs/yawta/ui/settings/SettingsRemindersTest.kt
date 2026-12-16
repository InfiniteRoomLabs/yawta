package com.infiniteroomlabs.yawta.ui.settings

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.alerts.NotificationPermission
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The Settings screen's reminders group (spec F-13) and the one-time reminder question (spec
 * section 7, K-22), in both themes and at font scale 2.0.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsRemindersTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val ready =
        PlanUiState.Ready.of(
            PlanFixtures.samplePlan,
            isSample = true,
            today = LocalDate.of(2026, 12, 16),
        )

    private val calls = mutableListOf<String>()

    private fun reminders(
        enabled: Boolean = false,
        chosenLead: Int? = null,
        permission: NotificationPermission = NotificationPermission.ALLOWED,
    ) = ReminderSettingsUi(
        enabled,
        chosenLead,
        permission,
        onEnabled = { calls += "enabled $it" },
        onLead = { calls += "lead $it" },
        onPermission = { calls += "permission" },
    )

    private fun show(
        settings: ReminderSettingsUi,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { SettingsScreen(ready, ImportActions(), TimerSettings(), reminders = settings) } }
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Reminders"))
    }

    private val switch get() =
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasText("Session reminders"),
        )

    private fun lead(text: String) =
        compose.onNode(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))

    @Test
    fun happy_reminders_are_a_switch_that_is_off_by_default_and_turns_on() {
        show(reminders())

        compose.onNodeWithText("A notification before each session of the plan starts.").assertIsDisplayed()
        switch.assertIsOff().assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf("enabled true"), calls)
    }

    @Test
    fun happy_the_lead_shows_the_plans_until_the_user_chooses_and_every_choice_is_a_48dp_row() {
        show(reminders())

        lead("30 minutes").performScrollTo().assertIsSelected()
        for (other in listOf("0 minutes", "15 minutes", "45 minutes", "60 minutes")) {
            lead(other).performScrollTo().assertIsNotSelected().assertHeightIsAtLeast(48.dp)
        }
        lead("45 minutes").performClick()

        assertEquals(listOf("lead 45"), calls)
    }

    @Test
    fun edge_a_chosen_lead_is_selected_and_a_stored_lead_outside_the_list_shows_the_plans() {
        show(reminders(chosenLead = 0))
        lead("0 minutes").performScrollTo().assertIsSelected()
        lead("30 minutes").performScrollTo().assertIsNotSelected()
    }

    @Test
    fun sad_without_notifications_the_group_says_no_reminder_is_shown_and_offers_the_button() {
        show(reminders(enabled = true, permission = NotificationPermission.ASK))

        compose
            .onNodeWithText("Notifications are not allowed, so no reminder is shown.")
            .performScrollTo()
            .assertIsDisplayed()
        compose
            .onNodeWithText("Allow notifications")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(listOf("permission"), calls)
    }

    @Test
    fun happy_with_notifications_allowed_the_group_says_so_and_offers_no_button() {
        show(reminders(enabled = true))

        compose
            .onNodeWithText(
                "Notifications are allowed, so reminders can be shown.",
            ).performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Allow notifications").assertDoesNotExist()
        compose.onNodeWithText("Open notification settings").assertDoesNotExist()
        compose
            .onNodeWithTag(
                SETTINGS_LIST_TAG,
            ).performScrollToNode(hasText("About arrives in a later version of the app."))
        compose.onNodeWithText("Reminders and About arrive", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_the_reminders_group_is_not_clipped_in_either_theme() {
        var dark by mutableStateOf(false)
        show(reminders(permission = NotificationPermission.SETTINGS)) { content ->
            FontScale(2f) { YawtaTheme(darkTheme = dark, content = content) }
        }

        for (theme in listOf(false, true)) {
            dark = theme
            compose.waitForIdle()
            compose.onNodeWithText("Notifications are not allowed, so no reminder is shown.").performScrollTo()
            compose.assertNoTextOverflows()
            lead("60 minutes").performScrollTo().assertIsDisplayed()
            compose.assertNoTextOverflows()
        }
    }

    @Test
    fun happy_the_question_says_what_it_does_and_turn_on_answers_only_after_a_moment() {
        compose.setContent { YawtaTheme(darkTheme = false) { ReminderPromptDialog(true) { calls += "answer $it" } } }
        compose.mainClock.autoAdvance = false
        val turnOn = hasText("Turn on") and hasClickAction()

        compose.onNodeWithText("Turn on session reminders?").assertIsDisplayed()
        compose.onNode(turnOn).assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(CONFIRM_ARM_MS + 100)
        compose.onNode(turnOn).assertIsEnabled().performClick()
        compose.onNodeWithText("Not now").performClick()

        assertEquals(listOf("answer true", "answer false"), calls)
    }

    @Test
    fun raging_the_question_does_not_take_a_tap_another_window_covers() {
        compose.setContent { YawtaTheme(darkTheme = false) { ReminderPromptDialog(true) { calls += "answer $it" } } }
        val node = hasText("Turn on") and hasClickAction()
        compose.waitUntil(ARMED_WAIT_MS) { compose.onAllNodes(node and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        val window = (compose.onNode(isDialog()).fetchSemanticsNode().root as View).rootView
        val center =
            compose
                .onNode(node)
                .fetchSemanticsNode()
                .boundsInWindow.center

        tap(window, center.x, center.y, MotionEvent.FLAG_WINDOW_IS_OBSCURED)
        compose.waitForIdle()
        assertEquals("a covered tap answers nothing", emptyList<String>(), calls)

        tap(window, center.x, center.y, flags = 0)
        compose.waitForIdle()
        assertEquals(listOf("answer true"), calls)
    }

    @Test
    fun sad_a_question_that_is_not_asked_shows_nothing() {
        compose.setContent { YawtaTheme(darkTheme = false) { ReminderPromptDialog(false) { calls += "answer $it" } } }

        compose.onNodeWithText("Turn on session reminders?").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_the_question_is_not_clipped_in_either_theme() {
        var dark by mutableStateOf(false)
        compose.setContent {
            FontScale(2f) { YawtaTheme(darkTheme = dark) { ReminderPromptDialog(true) { calls += "answer $it" } } }
        }

        for (theme in listOf(false, true)) {
            dark = theme
            compose.waitForIdle()
            compose.onNodeWithText("Turn on session reminders?").assertIsDisplayed()
            compose.assertNoTextOverflows()
        }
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

    private companion object {
        const val ARMED_WAIT_MS = 5_000L
        const val TAP_MS = 50L
    }
}
