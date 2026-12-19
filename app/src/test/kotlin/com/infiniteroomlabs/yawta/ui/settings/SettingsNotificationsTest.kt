package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import com.infiniteroomlabs.yawta.ui.timer.TimerSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The Settings screen's notifications group (Phase 10, spec F-13): whether the app's notifications
 * can be shown is told in one place, not in the timers group and the reminders group both, with the
 * one button that asks for the permission or opens the system settings.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsNotificationsTest {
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

    private fun show(
        timers: NotificationPermission,
        reminders: NotificationPermission,
    ) {
        val timerSettings = TimerSettings(permission = timers, onPermission = { calls += "timers button" })
        val reminderSettings =
            ReminderSettingsUi(enabled = true, permission = reminders, onPermission = { calls += "reminders button" })
        compose.setContent {
            YawtaTheme(darkTheme = false) {
                SettingsScreen(ready, ImportActions(), timerSettings, reminders = reminderSettings)
            }
        }
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Timer alerts and session reminders"))
    }

    private fun count(text: String) = compose.onAllNodesWithText(text, substring = true)

    @Test
    fun happy_allowed_is_said_once_for_timers_and_reminders_with_no_button() {
        show(NotificationPermission.ALLOWED, NotificationPermission.ALLOWED)

        count("Timer alerts and session reminders").assertCountEquals(1)
        compose.onNodeWithText("Allowed").performScrollTo().assertIsDisplayed()
        count("Allowed").assertCountEquals(1)
        count("Not allowed").assertCountEquals(0)
        count("Allow notifications").assertCountEquals(0)
        count("Open notification settings").assertCountEquals(0)
    }

    @Test
    fun sad_not_allowed_is_said_once_with_what_it_means_for_both_and_one_button_that_asks() {
        // The state of the app's permission reaches both groups' callbacks; the screen tells it once.
        show(NotificationPermission.ASK, NotificationPermission.ASK)

        count("Not allowed").assertCountEquals(1)
        compose
            .onNodeWithText(
                "Without notifications a timer still counts down and ends in the app, and nothing is shown while " +
                    "the app is in the background. No session reminder is shown either.",
            ).assertIsDisplayed()
        count("Allow notifications").assertCountEquals(1)
        compose
            .onNodeWithText("Allow notifications")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(listOf("timers button"), calls)
    }

    @Test
    fun sad_a_permission_denied_for_good_has_one_button_that_opens_the_system_settings() {
        show(NotificationPermission.SETTINGS, NotificationPermission.SETTINGS)

        count("Not allowed").assertCountEquals(1)
        count("Open notification settings").assertCountEquals(1)
        count("Allow notifications").assertCountEquals(0)
        compose.onNodeWithText("Open notification settings").performScrollTo().performClick()

        assertEquals(listOf("timers button"), calls)
    }

    @Test
    fun sad_only_the_reminders_channel_switched_off_says_so_with_the_reminders_button_and_spares_the_timers() {
        show(NotificationPermission.ALLOWED, NotificationPermission.SETTINGS)

        // Timer alerts can still be shown: the value says what is allowed, never "Not allowed" beside
        // the line that says timer alerts are not affected.
        count("Not allowed").assertCountEquals(0)
        count("Timer alerts only").assertCountEquals(1)
        compose
            .onNodeWithText(
                "Session reminders are switched off in the system settings for this app, so no reminder is shown. " +
                    "Timer alerts are not affected.",
            ).assertIsDisplayed()
        compose.onNodeWithText("Open notification settings").performScrollTo().performClick()

        assertEquals(listOf("reminders button"), calls)
    }

    @Test
    fun edge_the_apps_own_permission_wins_over_the_channel_when_both_are_off() {
        show(NotificationPermission.SETTINGS, NotificationPermission.ASK)

        count("Not allowed").assertCountEquals(1)
        count("switched off in the system settings").assertCountEquals(0)
        compose.onNodeWithText("Open notification settings").performScrollTo().performClick()

        assertEquals(listOf("timers button"), calls)
    }
}
