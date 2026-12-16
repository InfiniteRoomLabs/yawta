package com.infiniteroomlabs.yawta.ui.timer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.timer.ElapsedTime
import com.infiniteroomlabs.yawta.domain.timer.Timer
import com.infiniteroomlabs.yawta.domain.timer.TimerStatus
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.iso
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The timer bar (spec F-10) and the wording of the Start buttons (F-09). The bar's clock is the
 * test's main clock, so a tick and the time on the bar move together.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimerBarTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val now = ElapsedTime { BOOTED_AT + compose.mainClock.currentTime }

    private var stops = 0

    private fun timer(
        label: String = "Plank hold",
        seconds: Int = 20,
    ) = Timer.start(label, seconds, now.nowMs(), bootCount = 1)

    private fun show(
        status: TimerStatus,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { TimerBar(status, now, onStop = { stops++ }) } }
        compose.mainClock.autoAdvance = false
    }

    /** Moves the clock by [ms], then one frame, which composes what the last tick read. */
    private fun advance(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    /** The bar stays a bar: at most a third of the 640 dp screen, whatever the label. */
    private fun assertTheBarLeavesTheScreen() {
        val bar =
            compose
                .onNodeWithTag(TIMER_BAR_TAG)
                .fetchSemanticsNode()
                .size.height
        val third = with(compose.density) { (SCREEN_HEIGHT / 3).roundToPx() }
        assertTrue("$bar px, a third of the screen is $third px", bar <= third)
    }

    @Test
    fun happy_a_running_timer_counts_down_as_m_ss_with_its_label_and_a_stop_button() {
        show(TimerStatus.Running(timer()))

        compose.onNodeWithText("0:20").assertIsDisplayed()
        compose.onNodeWithText(iso("Plank hold")).assertIsDisplayed()
        advance(1_000L)
        compose.onNodeWithText("0:19").assertIsDisplayed()
        advance(18_500L)
        compose.onNodeWithText("0:01").assertIsDisplayed()
        compose.onNode(hasText("Stop") and hasClickAction()).assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(1, stops)
    }

    @Test
    fun happy_a_finished_timer_reads_its_label_finished_at_zero() {
        show(TimerStatus.Finished(timer(label = "Rest", seconds = 60)))

        compose.onNodeWithText("0:00").assertIsDisplayed()
        compose.onNodeWithText("${iso("Rest")} finished").assertIsDisplayed()
    }

    @Test
    fun edge_the_last_second_ends_at_zero_and_reads_finished_before_the_app_says_so() {
        show(TimerStatus.Running(timer(seconds = 1)))

        compose.onNodeWithText("0:01").assertIsDisplayed()
        advance(1_000L)

        compose.onNodeWithText("0:00").assertIsDisplayed()
        compose.onNodeWithText("${iso("Plank hold")} finished").assertIsDisplayed()
    }

    @Test
    fun edge_no_timer_shows_no_bar() {
        show(TimerStatus.Idle)

        compose.onNodeWithTag(TIMER_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun happy_a_new_timer_replaces_the_one_the_bar_counts() {
        var status: TimerStatus by mutableStateOf(TimerStatus.Running(timer()))
        compose.setContent { YawtaTheme(darkTheme = false) { TimerBar(status, now, onStop = {}) } }
        compose.mainClock.autoAdvance = false
        advance(5_000L)
        compose.onNodeWithText("0:15").assertIsDisplayed()

        status = TimerStatus.Running(timer(label = "Rest", seconds = 90))
        advance(0L)

        compose.onNodeWithText("1:30").assertIsDisplayed()
        compose.onNodeWithText(iso("Rest")).assertIsDisplayed()
    }

    @Test
    fun raging_a_label_with_a_right_to_left_override_stays_inside_its_isolate() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE)

        show(TimerStatus.Finished(timer(label = "Rest$override")))

        compose.onNodeWithText("${iso("Rest$override")} finished").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_the_longest_label_and_an_hour_fit_at_font_scale_two_in_the_light_theme() {
        show(TimerStatus.Running(timer(label = "L".repeat(80), seconds = 3600))) { content ->
            FontScale(2f) { YawtaTheme(darkTheme = false, content = content) }
        }

        compose.onNodeWithText("60:00").assertIsDisplayed()
        compose.onNode(hasText("Stop") and hasClickAction()).assertIsDisplayed()
        // The label ends in an ellipsis after two lines; nothing else may be cut.
        compose.assertNoTextOverflows(ellipsized = { it.contains("LLLL") })
        assertTheBarLeavesTheScreen()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_the_finished_longest_label_fits_at_font_scale_two_in_the_dark_theme() {
        show(TimerStatus.Finished(timer(label = "W".repeat(80), seconds = 3600))) { content ->
            FontScale(2f) { YawtaTheme(darkTheme = true, content = content) }
        }

        compose.onNodeWithText("${iso("W".repeat(80))} finished").assertIsDisplayed()
        compose.assertNoTextOverflows(ellipsized = { it.contains("WWWW") })
        assertTheBarLeavesTheScreen()
    }

    @Test
    fun happy_a_start_button_says_its_duration_in_minutes_and_seconds() {
        // seconds -> the duration a Start button shows (spec F-09)
        val table =
            listOf(
                20 to "20 seconds",
                1 to "1 second",
                60 to "1 minute",
                90 to "1 minute 30 seconds",
                61 to "1 minute 1 second",
                120 to "2 minutes",
                3600 to "60 minutes",
            )
        val shown = mutableMapOf<Int, String>()
        compose.setContent { table.forEach { (seconds, _) -> shown[seconds] = durationText(seconds) } }
        compose.waitForIdle()

        for ((seconds, text) in table) assertEquals("$seconds s", text, shown[seconds])
    }

    private companion object {
        const val BOOTED_AT = 5_000_000L
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E

        // The height of the screen the size tests run on (w320dp-h640dp).
        val SCREEN_HEIGHT = 640.dp
    }
}
