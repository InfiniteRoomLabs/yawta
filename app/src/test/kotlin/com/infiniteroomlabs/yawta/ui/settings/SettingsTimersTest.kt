package com.infiniteroomlabs.yawta.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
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

/** The Settings screen's timers section (spec F-13): the alert sound and the notification permission. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsTimersTest {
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

    private fun timers(
        sound: Boolean = false,
        permission: NotificationPermission = NotificationPermission.ALLOWED,
    ) = TimerSettings(sound, { calls += "sound $it" }, permission, { calls += "permission" })

    private fun show(
        settings: TimerSettings,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { SettingsScreen(ready, ImportActions(), settings) } }
        compose.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasText("Timers"))
    }

    private val sound get() =
        compose
            .onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasText("Alert sound"),
            ).performScrollTo()

    @Test
    fun happy_the_alert_sound_is_a_switch_that_is_off_by_default() {
        show(timers())

        compose.onNodeWithText("Alert sound").performScrollTo().assertIsDisplayed()
        sound.assertIsOff().assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf("sound true"), calls)
    }

    @Test
    fun happy_a_sound_that_is_on_shows_on_and_turns_off() {
        show(timers(sound = true))

        sound.assertIsOn().performClick()

        assertEquals(listOf("sound false"), calls)
    }

    @Test
    fun happy_an_allowed_permission_says_so_and_offers_nothing() {
        show(timers())

        compose.onNodeWithText("Timer alerts in the background").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allowed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow notifications").assertDoesNotExist()
        compose.onNodeWithText("Open notification settings").assertDoesNotExist()
    }

    @Test
    fun sad_a_permission_that_can_still_be_asked_for_says_what_happens_without_it_and_asks() {
        show(timers(permission = NotificationPermission.ASK))

        compose.onNodeWithText("Not allowed").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText(
                "Without notifications a timer still counts down and ends in the app, and nothing is shown while " +
                    "the app is in the background.",
            ).assertExists()
        compose
            .onNodeWithText("Allow notifications")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(listOf("permission"), calls)
    }

    @Test
    fun sad_a_permission_denied_for_good_opens_the_system_settings() {
        show(timers(permission = NotificationPermission.SETTINGS))

        compose.onNodeWithText("Not allowed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow notifications").assertDoesNotExist()
        compose.onNodeWithText("Open notification settings").performScrollTo().performClick()

        assertEquals(listOf("permission"), calls)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun corner_at_font_scale_two_on_a_narrow_screen_the_timers_section_is_not_clipped_in_either_theme() {
        var dark by mutableStateOf(false)
        show(timers(permission = NotificationPermission.SETTINGS)) { content ->
            FontScale(2f) { YawtaTheme(darkTheme = dark, content = content) }
        }

        for (theme in listOf(false, true)) {
            dark = theme
            compose.waitForIdle()
            compose.onNodeWithText("Open notification settings").performScrollTo().assertIsDisplayed()
            compose.assertNoTextOverflows()
        }
    }
}
