package com.infiniteroomlabs.yawta.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.schedule.Schedule
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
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

    private val sample = PlanFixtures.planOf(PlanParser.parse(PlanFixtures.sampleBytes))
    private val today = LocalDate.of(2026, 12, 16)

    private fun ready(recovered: Boolean = false) =
        PlanUiState.Ready(
            plan = sample,
            isSample = true,
            today = today,
            week = Schedule.week(sample, today),
            selected = today,
            todayLine = Schedule.todayLine(sample, today),
            showRecoveredMessage = recovered,
        )

    private var shown = 0

    private fun show(initial: PlanUiState) {
        compose.setContent {
            var state by remember { mutableStateOf(initial) }
            YawtaTheme(darkTheme = false) {
                YawtaApp(
                    state = state,
                    onSelectDay = {},
                    onRecoveredMessageShown = {
                        shown++
                        state = (state as PlanUiState.Ready).copy(showRecoveredMessage = false)
                    },
                )
            }
        }
    }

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
        compose.onNodeWithText("The log of past sessions arrives in a later version of the app.").assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Settings arrive in a later version of the app.").assertIsDisplayed()
        compose.onNodeWithText("Plan").performClick()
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

    private companion object {
        // Longer than a short snackbar shows (4 seconds).
        const val SNACKBAR_SHORT_MS = 10_000L
    }
}
