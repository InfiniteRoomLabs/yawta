package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.schedule.Schedule
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.theme.DarkTokens
import com.infiniteroomlabs.yawta.ui.theme.LightTokens
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.YawtaColors
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The Plan screen (spec F-02 to F-06, F-19) on Robolectric, with the sample plan on fixed dates.
 * Native graphics lay text out with the bundled fonts; the legacy mode measures every character
 * as one pixel, so it cannot tell clipped text from fitting text.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanScreenTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.planOf(PlanParser.parse(PlanFixtures.sampleBytes))

    private fun state(
        today: LocalDate,
        selected: LocalDate = today,
        plan: Plan = sample,
    ) = PlanUiState.Ready(
        plan = plan,
        isSample = true,
        today = today,
        week = Schedule.week(plan, today),
        selected = selected,
        todayLine = Schedule.todayLine(plan, today),
        showRecoveredMessage = false,
    )

    /** The screen with today on [today]; tapping a day selects it. */
    private fun show(
        today: LocalDate,
        plan: Plan = sample,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent {
            var selected by remember { mutableStateOf(today) }
            wrap { PlanScreen(state(today, selected, plan), onSelectDay = { selected = it }) }
        }
    }

    private fun scrollTo(text: String) = compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(text))

    @Test
    fun happy_the_plan_screen_shows_the_header_the_today_card_and_the_day_plan() {
        show(WEDNESDAY)

        compose.onNodeWithText("Synthetic sample plan").assertIsDisplayed()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        compose.onNodeWithText(sample.dayTypes.getValue("strength").summary).assertIsDisplayed()
        compose.onNodeWithText("Next up: Goblet squat.").assertIsDisplayed()
        scrollTo("Today's plan")
        compose.onNodeWithText("0 of 8 done").assertIsDisplayed()
        scrollTo("Strength circuit")
        compose.onNodeWithText("Sets per exercise: 3").assertIsDisplayed()
        scrollTo("Goblet squat")
        compose.onNodeWithText("10-12 reps").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Hold one weight at your chest. Sit down between your heels and stand back up.",
            ).assertExists()
        assertEquals(4, compose.onAllNodesWithText("3 sets").fetchSemanticsNodes().size)
        scrollTo("Daily mobility")
        compose.onNodeWithText("Hip flexor stretch").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_items_are_numbered_from_one_within_each_block() {
        show(WEDNESDAY)

        // A screen tall enough for every block: the circuit numbers 1 to 4, the walk block 1, and
        // the mobility block 1 to 3.
        val counts = (1..4).map { compose.onAllNodesWithText(it.toString()).fetchSemanticsNodes().size }
        assertEquals(listOf(3, 2, 2, 1), counts)
        compose.onNodeWithText("Front plank").assertIsDisplayed()
    }

    @Test
    fun happy_selecting_a_day_shows_its_plan_and_keeps_the_today_card() {
        show(WEDNESDAY)

        compose.onNodeWithContentDescription("Saturday, Rest").performClick()

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        scrollTo("Rest day. Nothing is scheduled.")
        compose.onNodeWithText("Rest day").assertIsDisplayed()
        compose.onNodeWithText("Saturday's plan").assertExists()
        assertEquals(0, compose.onAllNodes(progressText).fetchSemanticsNodes().size)
    }

    /** A day's progress line, "<done> of <total> done". */
    private val progressText =
        SemanticsMatcher("progress text") { node ->
            node.config
                .getOrNull(
                    SemanticsProperties.Text,
                ).orEmpty()
                .any { Regex("\\d+ of \\d+ done").matches(it.text) }
        }

    @Test
    fun happy_the_week_strip_announces_each_day_and_marks_today_and_the_selection() {
        show(WEDNESDAY)

        val days =
            listOf("Monday, Lift", "Tuesday, Walk", "Thursday, Walk", "Friday, Lift", "Saturday, Rest", "Sunday, Rest")
        days.forEach { compose.onNodeWithContentDescription(it).assertExists().assertIsNotSelected() }
        compose.onNodeWithContentDescription("Wednesday, Lift, today").assertIsSelected()

        compose.onNodeWithContentDescription("Friday, Lift").performClick()

        compose.onNodeWithContentDescription("Friday, Lift").assertIsSelected()
        compose.onNodeWithContentDescription("Wednesday, Lift, today").assertIsNotSelected()
        scrollTo("Friday's plan").assertExists()
    }

    @Test
    fun edge_a_day_without_items_names_the_next_session_instead() {
        show(SATURDAY)

        compose.onNodeWithText("Today is Saturday").assertIsDisplayed()
        compose.onNodeWithText("Next session: Monday at 6:00 PM, Lift.").assertIsDisplayed()
        scrollTo("Rest day")
        compose.onNodeWithText("Today's plan").assertIsDisplayed()
    }

    @Test
    fun edge_without_a_tagline_summary_or_any_session_the_card_has_two_lines() {
        val bare =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/tagline", null)
                        .edit("/summary", null)
                        .edit("/dayTypes/strength/session", null)
                        .edit("/dayTypes/walk/session", null),
                ),
            )

        show(SATURDAY, bare)

        compose.onNodeWithText("Today is Saturday").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Next", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Synthetic sample plan").fetchSemanticsNodes().size)
    }

    @Test
    fun happy_the_dark_theme_uses_the_dark_tokens() {
        var tokens: YawtaColors? = null
        var background = LightTokens.surface
        show(WEDNESDAY) { content ->
            YawtaTheme(darkTheme = true) {
                tokens = LocalYawtaColors.current
                background = MaterialTheme.colorScheme.background
                content()
            }
        }

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        assertEquals(DarkTokens, tokens)
        assertEquals(DarkTokens.bg, background)
    }

    @Test
    fun happy_the_light_theme_uses_the_light_tokens() {
        var tokens: YawtaColors? = null
        show(WEDNESDAY) { content ->
            YawtaTheme(darkTheme = false) {
                tokens = LocalYawtaColors.current
                content()
            }
        }

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        assertEquals(LightTokens, tokens)
    }

    @Test
    @Config(qualifiers = "+night")
    fun happy_the_theme_follows_the_system_dark_setting() {
        var tokens: YawtaColors? = null
        show(WEDNESDAY) { content ->
            YawtaTheme {
                tokens = LocalYawtaColors.current
                content()
            }
        }

        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        assertEquals(DarkTokens, tokens)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_no_text_is_clipped() {
        show(WEDNESDAY) { content -> FontScale(2f) { YawtaTheme(darkTheme = false, content = content) } }

        // Header, today card, week strip, day title, and the three blocks of a strength day.
        for (index in 0 until 7) {
            compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(index)
            compose.assertNoTextOverflows()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_the_week_strip_scrolls_instead_of_clipping_its_days() {
        show(WEDNESDAY) { content -> FontScale(2f) { YawtaTheme(darkTheme = true, content = content) } }
        // Below the header and the today card at this size.
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(2)

        compose.onNodeWithContentDescription("Monday, Lift").assertHeightIsAtLeast(48.dp)
        compose
            .onNodeWithContentDescription("Sunday, Rest")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        scrollTo("Sunday's plan").assertExists()
    }

    private companion object {
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        val SATURDAY: LocalDate = LocalDate.of(2026, 12, 19)
    }
}
