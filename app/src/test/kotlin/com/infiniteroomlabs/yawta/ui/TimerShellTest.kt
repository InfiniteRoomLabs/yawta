package com.infiniteroomlabs.yawta.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.item
import com.infiniteroomlabs.yawta.domain.schedule.PlanDay
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerDisplay
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import com.infiniteroomlabs.yawta.ui.plan.PLAN_LIST_TAG
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.plan.trackedInputTag
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import com.infiniteroomlabs.yawta.ui.timer.TIMER_BAR_TAG
import com.infiniteroomlabs.yawta.ui.timer.TimersUi
import kotlinx.coroutines.flow.MutableStateFlow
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
 * The timer bar in the app shell (spec F-01, F-10): above the navigation bar on every destination,
 * in both themes and at font scale 2.0, and a tick that leaves the Plan list alone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimerShellTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan
    private val wednesday = LocalDate.of(2026, 12, 16)
    private val now = ElapsedTime { BOOTED_AT + compose.mainClock.currentTime }
    private val status = MutableStateFlow<TimerStatus>(TimerStatus.Idle)
    private var stops = 0
    private val timers = TimersUi(status = status, now = now, onStop = { stops++ })

    /**
     * The week of a state, counting every walk over it. The Plan screen walks the week whenever
     * it, the today card, or an item row composes (`selectedDay`, `todayDay`, `selectedProgress`),
     * so the count is a count of the Plan list's compositions.
     */
    private class CountingWeek(
        private val days: List<PlanDay>,
    ) : List<PlanDay> by days {
        var walks = 0

        override fun iterator(): Iterator<PlanDay> = days.iterator().also { walks++ }

        override fun listIterator(): ListIterator<PlanDay> = days.listIterator().also { walks++ }
    }

    private fun show(
        state: PlanUiState,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent {
            wrap {
                YawtaApp(
                    state = state,
                    planActions = PlanActions(),
                    log = LogUiState.Ready(sample, sets = 3, records = emptyMap()),
                    timers = timers,
                )
            }
        }
    }

    private fun ready() = PlanUiState.Ready.of(sample, isSample = true, today = wednesday)

    private fun nav(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun running(seconds: Int = 600) = TimerStatus.Running(Timer.start("Rest", seconds, now.nowMs(), 1))

    @Test
    fun happy_the_bar_sits_above_the_navigation_bar_on_every_destination() {
        status.value = running()
        show(ready())

        for (destination in listOf("Plan", "Log", "Notes", "Settings")) {
            nav(destination).performClick()
            compose.waitForIdle()

            val bar =
                compose
                    .onNodeWithTag(TIMER_BAR_TAG)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            val navigation = nav(destination).fetchSemanticsNode().boundsInRoot
            assertTrue("$destination: the bar is above the navigation bar", bar.bottom <= navigation.top)
            compose.onNodeWithText(iso("Rest")).assertIsDisplayed()
        }
        compose.onNode(hasText("Stop") and hasClickAction()).performClick()
        assertEquals(1, stops)
    }

    @Test
    fun happy_the_bar_comes_and_goes_with_the_timer() {
        show(ready())
        compose.onNodeWithTag(TIMER_BAR_TAG).assertDoesNotExist()

        status.value = running()
        compose.waitForIdle()
        compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
        status.value = TimerStatus.Idle
        compose.waitForIdle()

        compose.onNodeWithTag(TIMER_BAR_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_the_bar_fits_on_every_destination_in_both_themes_at_font_scale_two() {
        status.value = TimerStatus.Running(Timer.start("H".repeat(80), 3600, now.nowMs(), 1))
        var dark by mutableStateOf(false)
        show(ready()) { content -> FontScale(2f) { YawtaTheme(darkTheme = dark, content = content) } }

        for (theme in listOf(false, true)) {
            dark = theme
            for (destination in listOf("Plan", "Log", "Notes", "Settings")) {
                nav(destination).performClick()
                compose.waitForIdle()

                compose.onNodeWithTag(TIMER_BAR_TAG).assertIsDisplayed()
                // The bar's texts: the navigation labels break inside a word at this size, which
                // Phase 10 takes up (docs/progress.md); the label ends in an ellipsis on purpose.
                compose.assertNoTextOverflows(within = hasTestTag(TIMER_BAR_TAG), ellipsized = { it.contains("HHHH") })
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h640dp")
    fun corner_a_tick_does_not_recompose_the_plan_list_move_it_or_drop_the_text_being_typed() {
        val base = ready()
        val week = CountingWeek(base.week)
        var state: PlanUiState by mutableStateOf(base.copy(week = week))
        status.value = running()
        compose.setContent {
            YawtaTheme(darkTheme = false) { YawtaApp(state = state, planActions = PlanActions(), timers = timers) }
        }
        val squat = sample.item("goblet-squat")
        val input = compose.onNodeWithTag(trackedInputTag(squat.id, squat.track.single().key))
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText("Goblet squat"))
        input.performClick()
        input.performTextClearance()
        for (key in "31") input.performTextInput(key.toString())
        compose.mainClock.autoAdvance = false
        compose.waitForIdle()
        val top = input.fetchSemanticsNode().boundsInRoot.top
        val walks = week.walks
        val end = (status.value as TimerStatus.Running).timer.endsAtMs

        // Ten seconds of ticks: fifty of them.
        repeat(TICKS) {
            compose.mainClock.advanceTimeBy(TICK)
            compose.waitForIdle()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()

        compose.onNodeWithText(TimerDisplay.clock(end - now.nowMs())).assertIsDisplayed()
        assertEquals("no tick composed the Plan list", walks, week.walks)
        input.assertTextEquals("31").assertIsFocused()
        assertEquals(top, input.fetchSemanticsNode().boundsInRoot.top)
        // The control: a new state does compose the list, so the count counts.
        compose.mainClock.autoAdvance = true
        state = base.copy(week = week, selected = wednesday.minusDays(1))
        compose.waitForIdle()
        assertTrue("a new state composes the list", week.walks > walks)
    }

    @Test
    fun corner_the_bar_reads_no_time_while_the_activity_is_stopped_and_is_right_again_when_it_starts() {
        var reads = 0
        val counted =
            TimersUi(
                status = status,
                now =
                    ElapsedTime {
                        reads++
                        now.nowMs()
                    },
            )
        status.value = running()
        val end = (status.value as TimerStatus.Running).timer.endsAtMs
        compose.setContent {
            YawtaTheme(darkTheme = false) { YawtaApp(ready(), PlanActions(), timers = counted) }
        }
        compose.mainClock.autoAdvance = false
        compose.waitForIdle()
        val shown = reads
        compose.mainClock.advanceTimeBy(TICK * TICKS)
        assertTrue("the control: it ticks on the screen", reads > shown + TICKS / 2)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        // What the last tick read is composed once more, which reads the time once.
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val stopped = reads
        compose.mainClock.advanceTimeBy(TICK * TICKS)
        assertEquals("no tick while stopped", stopped, reads)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.onNodeWithText(TimerDisplay.clock(end - now.nowMs())).assertIsDisplayed()
    }

    private companion object {
        const val BOOTED_AT = 5_000_000L
        const val TICKS = 50
        const val TICK = 200L
    }
}
