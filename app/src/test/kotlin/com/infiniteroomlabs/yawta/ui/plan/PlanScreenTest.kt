package com.infiniteroomlabs.yawta.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.num
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.ui.ComponentActivityRegistration
import com.infiniteroomlabs.yawta.ui.FontScale
import com.infiniteroomlabs.yawta.ui.assertNoTextOverflows
import com.infiniteroomlabs.yawta.ui.iso
import com.infiniteroomlabs.yawta.ui.theme.DarkTokens
import com.infiniteroomlabs.yawta.ui.theme.LightTokens
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors
import com.infiniteroomlabs.yawta.ui.theme.YawtaColors
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The Plan screen (spec F-02 to F-06, F-19) on Robolectric, with the sample plan on fixed dates.
 * Native graphics lay text out with the bundled fonts; the legacy mode measures every character
 * as one pixel, so it cannot tell clipped text from fitting text. Plan text inside the app's own
 * sentences is wrapped in a first-strong isolate, which the expected texts spell out with [iso].
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanScreenTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan

    private fun state(
        today: LocalDate,
        selected: LocalDate = today,
        plan: Plan = sample,
    ) = PlanUiState.Ready.of(plan, isSample = true, today = today).copy(selected = selected)

    /** The screen with today on [today]; tapping a day selects it. */
    private fun show(
        today: LocalDate,
        plan: Plan = sample,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent {
            var selected by remember { mutableStateOf(today) }
            wrap { PlanScreen(state(today, selected, plan), PlanActions(onSelectDay = { selected = it })) }
        }
    }

    private fun scrollTo(text: String) = compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToNode(hasText(text))

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_the_plan_screen_shows_the_header_the_today_card_and_the_day_plan() {
        show(WEDNESDAY)

        compose.onNodeWithText("Synthetic sample plan").assertIsDisplayed()
        compose.onNodeWithText("Sample Week").assertIsDisplayed()
        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        compose.onNodeWithText(sample.dayTypes.getValue("strength").summary).assertIsDisplayed()
        compose.onNodeWithText("Next up: ${iso("Goblet squat")}.").assertIsDisplayed()
        scrollTo("Today's plan")
        compose.onNodeWithText("0 of 8 done").assertIsDisplayed()
        scrollTo("Strength circuit")
        compose.onNodeWithText("Sets per exercise").assertIsDisplayed()
        compose
            .onNode(hasText("3") and isSelectable())
            .assertIsSelected()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        compose.onNode(hasText("2 (first week)") and isSelectable()).assertIsNotSelected()
        scrollTo("Goblet squat")
        compose.onNodeWithText("10-12 reps").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Hold one weight at your chest. Sit down between your heels and stand back up.",
            ).assertExists()
        // Four sets items with three circles each, none filled (each item is a row of its own, all
        // on this tall screen).
        assertEquals(4, compose.onAllNodesWithContentDescription("Set 3 of 3, not done").fetchSemanticsNodes().size)
        scrollTo("Daily mobility")
        compose.onNodeWithText("Hip flexor stretch").assertExists()
        compose.onAllNodesWithText("Mark done").onFirst().assertExists()
    }

    /** The sample plan on [today] with the stored [counts] of every day and [sets] chosen. */
    private fun progressed(
        today: LocalDate,
        counts: Map<LocalDate, Map<String, Int>>,
        sets: Int? = null,
    ) = PlanUiState.Ready.of(
        sample,
        isSample = true,
        today = today,
        stored = StoredPlan(counts = { counts[it].orEmpty() }, sets = sets),
    )

    private fun showState(
        state: PlanUiState.Ready,
        actions: PlanActions = PlanActions(),
        wrap: @Composable (@Composable () -> Unit) -> Unit = { YawtaTheme(darkTheme = false, content = it) },
    ) {
        compose.setContent { wrap { PlanScreen(state, actions) } }
    }

    /** Every item of the sample's Wednesday done: four sets items at 3, four check items at 1. */
    private val wednesdayDone: Map<String, Int> =
        mapOf("goblet-squat" to 3, "incline-push-up" to 3, "one-arm-row" to 3, "glute-bridge" to 3) +
            listOf("walk-10", "plank", "cat-cow", "hip-flexor-stretch").associateWith { 1 }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_tapping_a_circle_a_check_and_a_sets_choice_asks_for_each() {
        val taps = mutableListOf<String>()
        showState(
            progressed(WEDNESDAY, emptyMap()),
            PlanActions(
                onTapSet = { item, circle -> taps += "${item.id} $circle" },
                onToggleCheck = { taps += "check ${it.id}" },
                onChooseSets = { taps += "sets $it" },
            ),
        )

        scrollTo("Strength circuit")
        compose.onNode(hasText("2 (first week)") and isSelectable()).performClick()
        scrollTo("Goblet squat")
        compose.onAllNodesWithContentDescription("Set 2 of 3, not done")[0].performClick()
        // A screen tall enough for every block: the check items are the easy walk, then the plank.
        compose.onAllNodesWithText("Mark done")[1].performClick()

        assertEquals(listOf("sets 2", "goblet-squat 2", "check plank"), taps)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_set_circles_announce_their_number_and_state_and_fill_up_to_the_count() {
        showState(progressed(WEDNESDAY, mapOf(WEDNESDAY to mapOf("goblet-squat" to 2))))
        scrollTo("Goblet squat")

        // The first item's circles: 1 and 2 done, 3 not; every other sets item has none (a screen
        // tall enough for every item's row).
        compose.onNodeWithContentDescription("Set 1 of 3, done").assertIsDisplayed()
        compose.onNodeWithContentDescription("Set 2 of 3, done").assertIsDisplayed()
        assertEquals(4, compose.onAllNodesWithContentDescription("Set 3 of 3, not done").fetchSemanticsNodes().size)
        compose
            .onNodeWithContentDescription(
                "Set 1 of 3, done",
            ).assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("0 of 8 done").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_a_done_item_is_struck_through_and_announced_as_done_and_the_others_are_not() {
        showState(progressed(WEDNESDAY, mapOf(WEDNESDAY to mapOf("goblet-squat" to 3, "plank" to 1))))
        compose.onNodeWithText("Next up: ${iso("Incline push-up")}.").assertIsDisplayed()
        compose.onNodeWithText("2 of 8 done").assertIsDisplayed()

        val squat = compose.onNodeWithText("Goblet squat").fetchSemanticsNode()
        assertEquals("done", squat.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(TextDecoration.LineThrough, layoutOf(squat).layoutInput.style.textDecoration)
        val pushUp = compose.onNodeWithText("Incline push-up").fetchSemanticsNode()
        assertEquals(null, pushUp.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(null, layoutOf(pushUp).layoutInput.style.textDecoration)
        // A screen tall enough for every block: the plank is done, the other three checks are not.
        compose.onNodeWithText("Done").assertExists().assertHeightIsAtLeast(48.dp)
        assertEquals(3, compose.onAllNodesWithText("Mark done").fetchSemanticsNodes().size)
    }

    @Test
    fun happy_with_every_item_of_today_done_the_card_says_so_and_today_is_complete() {
        showState(progressed(WEDNESDAY, mapOf(WEDNESDAY to wednesdayDone)))

        compose.onNodeWithText("Everything is done for today.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Wednesday, ${iso("Lift")}, today, complete").assertIsSelected()
        compose.onNodeWithContentDescription("Monday, ${iso("Lift")}").assertExists()
        scrollTo("Today's plan")
        compose.onNodeWithText("8 of 8 done").assertIsDisplayed()
    }

    @Test
    fun edge_a_complete_day_that_is_not_today_is_marked_and_a_day_without_items_never_is() {
        val monday = LocalDate.of(2026, 12, 14)
        val mondayDone = wednesdayDone
        // Saturday is a rest day: no items, so stored counts there do not make it complete.
        val saturday = LocalDate.of(2026, 12, 19)
        showState(progressed(WEDNESDAY, mapOf(monday to mondayDone, saturday to mapOf("plank" to 1))))

        compose.onNodeWithContentDescription("Monday, ${iso("Lift")}, complete").assertExists()
        compose.onNodeWithContentDescription("Saturday, ${iso("Rest")}").assertExists()
        compose.onNodeWithContentDescription("Wednesday, ${iso("Lift")}, today").assertIsSelected()
    }

    @Test
    fun corner_the_sets_option_at_two_makes_items_with_two_sets_done_and_shows_two_circles() {
        showState(progressed(WEDNESDAY, mapOf(WEDNESDAY to mapOf("goblet-squat" to 2)), sets = 2))

        scrollTo("Strength circuit")
        compose.onNode(hasText("2 (first week)") and isSelectable()).assertIsSelected()
        scrollTo("Goblet squat")
        compose.onNodeWithContentDescription("Set 2 of 2, done").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithContentDescription("Set 3", substring = true).fetchSemanticsNodes().size)
        assertEquals(
            "done",
            compose
                .onNodeWithText(
                    "Goblet squat",
                ).fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.StateDescription),
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_with_items_done_in_the_dark_theme_no_text_is_clipped() {
        showState(progressed(WEDNESDAY, mapOf(WEDNESDAY to wednesdayDone))) { content ->
            FontScale(2f) { YawtaTheme(darkTheme = true, content = content) }
        }

        for (index in 0 until WEDNESDAY_ROWS) {
            compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(index)
            compose.assertNoTextOverflows()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_the_sets_option_and_ten_circles_wrap_without_clipping() {
        // The most a plan allows: five choices, the largest of 10 sets, chosen.
        val choices =
            JsonArray(
                listOf(1, 2, 4, 8, 10).map { value ->
                    buildJsonObject {
                        put("value", value)
                        put("label", "$value sets, a long label")
                    }
                },
            )
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/setsOption/choices", choices)
                        .edit("/setsOption/default", num(10)),
                ),
            )
        val state =
            PlanUiState.Ready.of(
                plan,
                isSample = true,
                today = WEDNESDAY,
                stored = StoredPlan(counts = { mapOf("goblet-squat" to 10) }),
            )
        showState(state) { content -> FontScale(2f) { YawtaTheme(darkTheme = false, content = content) } }

        // The strength block's head (with the sets option), then its first item, each a row.
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(FIRST_BLOCK_ROW)
        compose.assertNoTextOverflows()
        compose.onNode(hasText("10 sets, a long label") and isSelectable()).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(FIRST_BLOCK_ROW + 1)
        compose.assertNoTextOverflows()
        compose.onNodeWithContentDescription("Set 10 of 10, done").assertExists().assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun happy_items_are_numbered_from_one_within_each_block() {
        show(WEDNESDAY)

        // A screen tall enough for every block: the circuit numbers 1 to 4, the walk block 1, and
        // the mobility block 1 to 3.
        val counts = (1..4).map { compose.onAllNodesWithText(it.toString()).fetchSemanticsNodes().size }
        // The sets option's choice "3" is a text of its own on the strength block.
        assertEquals(listOf(3, 2, 3, 1), counts)
        compose.onNodeWithText("Front plank").assertIsDisplayed()
    }

    @Test
    fun happy_selecting_a_day_shows_its_plan_and_keeps_the_today_card() {
        show(WEDNESDAY)

        compose.onNodeWithContentDescription("Saturday, ${iso("Rest")}").performClick()

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        scrollTo("Rest day. Nothing is scheduled.")
        compose.onNodeWithText("${iso("Rest")} day").assertIsDisplayed()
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
            listOf(
                "Monday" to "Lift",
                "Tuesday" to "Walk",
                "Thursday" to "Walk",
                "Friday" to "Lift",
                "Saturday" to "Rest",
                "Sunday" to "Rest",
            ).map { (day, label) -> "$day, ${iso(label)}" }
        days.forEach { compose.onNodeWithContentDescription(it).assertExists().assertIsNotSelected() }
        val today = "Wednesday, ${iso("Lift")}, today"
        val friday = "Friday, ${iso("Lift")}"
        compose.onNodeWithContentDescription(today).assertIsSelected()

        compose.onNodeWithContentDescription(friday).performClick()

        compose.onNodeWithContentDescription(friday).assertIsSelected()
        compose.onNodeWithContentDescription(today).assertIsNotSelected()
        scrollTo("Friday's plan").assertExists()
    }

    @Test
    fun edge_a_day_without_items_names_the_next_session_instead() {
        ShadowSettings.set24HourTimeFormat(false)
        show(SATURDAY)

        compose.onNodeWithText("Today is Saturday").assertIsDisplayed()
        compose.onNodeWithText("Next session: Monday at 6:00 PM, ${iso("Lift")}.").assertIsDisplayed()
        scrollTo("${iso("Rest")} day")
        compose.onNodeWithText("Today's plan").assertIsDisplayed()
    }

    @Test
    fun edge_with_the_device_on_24_hours_the_next_session_is_in_24_hour_time() {
        ShadowSettings.set24HourTimeFormat(true)
        show(SATURDAY)

        compose.onNodeWithText("Next session: Monday at 18:00, ${iso("Lift")}.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "b+tok")
    fun corner_a_locale_whose_time_pattern_java_time_refuses_still_shows_the_next_session() {
        // Locale tok's ICU patterns ("#HH:mm", "#h:mm B") hold a character java.time refuses; the
        // composition threw before the Phase 4 review gate.
        ShadowSettings.set24HourTimeFormat(true)
        show(SATURDAY)

        compose.onNodeWithText("Next session: ", substring = true).assertIsDisplayed()
        compose.onNodeWithText(" at 18:00, ${iso("Lift")}.", substring = true).assertIsDisplayed()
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
    @Config(qualifiers = "w411dp-h3000dp")
    fun raging_a_direction_override_in_plan_text_cannot_reorder_the_app_s_own_words() {
        // The Phase 4 review gate's input: labels that start with a right-to-left override. Without
        // the isolate, the app's word " day" was drawn inside the label's right-to-left run. The
        // sets option's label and choices are texts of their own since Phase 6, shown as written.
        val override = Char(RIGHT_TO_LEFT_OVERRIDE).toString()
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/setsOption/label", str(override + "tluafed"))
                        .edit("/dayTypes/rest/label", str(override + "yad")),
                ),
            )
        show(WEDNESDAY, plan)

        compose.onNodeWithText(override + "tluafed").assertExists()
        compose.onNodeWithContentDescription("Saturday, ${iso(override + "yad")}").performClick()
        assertDrawnAfter(text = "${iso(override + "yad")} day", label = "yad", app = " day")
    }

    /**
     * In the composed [text], the characters of the app's own [app] (the first occurrence after
     * [label]) run left to right and are drawn to the right of every character of the plan's
     * [label].
     */
    private fun assertDrawnAfter(
        text: String,
        label: String,
        app: String,
    ) {
        val layout = layoutOf(compose.onNodeWithText(text).fetchSemanticsNode())
        val labelAt = text.indexOf(label)
        val appAt = text.indexOf(app, labelAt + label.length)
        val labelRight = (labelAt until labelAt + label.length).maxOf { layout.getBoundingBox(it).right }
        for (index in (appAt until appAt + app.length).filter { !text[it].isWhitespace() }) {
            assertEquals("'${text[index]}' at $index", ResolvedTextDirection.Ltr, layout.getBidiRunDirection(index))
            assertTrue("'${text[index]}' at $index", layout.getBoundingBox(index).left >= labelRight - TOLERANCE_PX)
        }
    }

    @Test
    fun happy_the_dark_theme_uses_the_dark_tokens() {
        var tokens: YawtaColors? = null
        var scheme: ColorScheme? = null
        show(WEDNESDAY) { content ->
            YawtaTheme(darkTheme = true) {
                tokens = LocalYawtaColors.current
                scheme = MaterialTheme.colorScheme
                content()
            }
        }

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        assertEquals(DarkTokens, tokens)
        assertEquals(DarkTokens.bg, scheme?.background)
        // The snackbar's colors.
        assertEquals(DarkTokens.ink, scheme?.inverseSurface)
        assertEquals(DarkTokens.bg, scheme?.inverseOnSurface)
    }

    @Test
    fun happy_the_light_theme_uses_the_light_tokens() {
        var tokens: YawtaColors? = null
        var scheme: ColorScheme? = null
        show(WEDNESDAY) { content ->
            YawtaTheme(darkTheme = false) {
                tokens = LocalYawtaColors.current
                scheme = MaterialTheme.colorScheme
                content()
            }
        }

        compose.onNodeWithText("Today is Wednesday").assertIsDisplayed()
        assertEquals(LightTokens, tokens)
        assertEquals(LightTokens.ink, scheme?.inverseSurface)
        assertEquals(LightTokens.bg, scheme?.inverseOnSurface)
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

        // Every row: the header, the today card, the week strip, the banner, the day title, and the
        // three blocks of a strength day, each a head and a row for each item.
        for (index in 0 until WEDNESDAY_ROWS) {
            compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(index)
            compose.assertNoTextOverflows()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_a_two_digit_item_number_stays_on_one_line() {
        // A block of 50 items, the most a block may hold.
        val items = JsonArray((1..MAX_ITEMS_PER_BLOCK).map { PlanFixtures.item("item-$it") })
        val plan = PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.sample().edit("/blocks/walk-day/items", items)))
        show(TUESDAY, plan) { content -> FontScale(2f) { YawtaTheme(darkTheme = false, content = content) } }

        // The walk block's head is the first block row; each item is a row of its own after it.
        val lines =
            (1..MAX_ITEMS_PER_BLOCK).associateWith { number ->
                compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(FIRST_BLOCK_ROW + number)
                compose.onAllNodesWithText(number.toString()).fetchSemanticsNodes().map { layoutOf(it).lineCount }
            }
        assertEquals(emptyMap<Int, List<Int>>(), lines.filterValues { it.isEmpty() || it.any { count -> count != 1 } })
    }

    /** A block of 50 sets items, each with four tracked fields that have a step: the most one block may hold. */
    private fun denseBlockPlan(): Plan {
        val field = { key: String ->
            buildJsonObject {
                put("key", key)
                put("label", "L".repeat(MAX_LABEL))
                put("unit", "u".repeat(MAX_UNIT))
                put("step", 1)
            }
        }
        val items =
            JsonArray(
                (1..MAX_ITEMS_PER_BLOCK).map { number ->
                    PlanFixtures
                        .item("item-$number", kind = "sets")
                        .edit("/track", JsonArray(listOf("a", "b", "c", "d").map(field)))
                },
            )
        return PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.sample().edit("/blocks/walk-day/items", items)))
    }

    /** The tracked inputs in the screen's tree: composed rows only. */
    private fun composedInputs(): Int =
        compose
            .onAllNodes(
                SemanticsMatcher("a tracked input") {
                    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tracked-input/") == true
                },
            ).fetchSemanticsNodes()
            .size

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun raging_a_block_of_fifty_items_with_four_stepped_fields_composes_only_the_rows_on_screen() {
        // As one row, the block composed its 200 inputs in one frame: over seven seconds on the
        // managed device, and "not responding" with a tap during the start.
        show(TUESDAY, denseBlockPlan())
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(FIRST_BLOCK_ROW + 1)

        val composed = composedInputs()

        assertTrue("$composed inputs composed", composed in 1..MAX_INPUTS_ON_SCREEN)
        // The last item is reached by scrolling, and is a row like any other.
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(FIRST_BLOCK_ROW + MAX_ITEMS_PER_BLOCK)
        compose.onNodeWithTag(trackedInputTag("item-$MAX_ITEMS_PER_BLOCK", "d")).assertExists()
        assertTrue(composedInputs() <= MAX_INPUTS_ON_SCREEN)
    }

    /** The color of the pixel at [x], [y] of the Plan list as drawn. */
    private fun ImageBitmap.colorAt(
        x: Float,
        y: Float,
    ): Color = toPixelMap()[x.roundToInt(), y.roundToInt()]

    private fun assertOneFramePerBlock(dark: Boolean) {
        val tokens = if (dark) DarkTokens else LightTokens
        // The app's Scaffold draws the background behind the list.
        show(WEDNESDAY) { content ->
            YawtaTheme(darkTheme = dark) { Box(Modifier.background(LocalYawtaColors.current.bg)) { content() } }
        }
        val list = compose.onNodeWithTag(PLAN_LIST_TAG).fetchSemanticsNode().boundsInRoot
        val head = compose.onNodeWithText("Strength circuit").fetchSemanticsNode().boundsInRoot
        val last = compose.onNodeWithText("Glute bridge").fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithText("Walk after strength").fetchSemanticsNode().boundsInRoot
        val image = compose.onNodeWithTag(PLAN_LIST_TAG).captureToImage()
        // The card's outline runs down each side, one pixel inside the list's 16 dp padding.
        val left = PADDING_PX
        val right = list.width - PADDING_PX - 1

        // From the head's title to the last item's name, across four row boundaries, the outline is
        // never broken and the card's inside is its surface.
        var y = head.center.y - list.top
        while (y <= last.center.y - list.top) {
            assertEquals("left outline at $y", tokens.line, image.colorAt(left, y))
            assertEquals("right outline at $y", tokens.line, image.colorAt(right, y))
            assertEquals("surface at $y", tokens.surface, image.colorAt(left + INSIDE_PX, y))
            y += 1f
        }
        // Between the strength block and the next block's card: the screen's background.
        val gap = next.top - list.top - CARD_TOP_PX - GAP_PX / 2
        assertEquals(tokens.bg, image.colorAt(left, gap))
        assertEquals(tokens.bg, image.colorAt(left + INSIDE_PX, gap))
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp-mdpi")
    fun happy_a_block_s_card_is_one_frame_across_its_rows_in_the_light_theme() = assertOneFramePerBlock(dark = false)

    @Test
    @Config(qualifiers = "w411dp-h3000dp-mdpi")
    fun happy_a_block_s_card_is_one_frame_across_its_rows_in_the_dark_theme() = assertOneFramePerBlock(dark = true)

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_the_week_strip_scrolls_instead_of_clipping_its_days() {
        show(WEDNESDAY) { content -> FontScale(2f) { YawtaTheme(darkTheme = true, content = content) } }
        // Below the header and the today card at this size.
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(2)

        compose.onNodeWithContentDescription("Monday, ${iso("Lift")}").assertHeightIsAtLeast(48.dp)
        compose
            .onNodeWithContentDescription("Sunday, ${iso("Rest")}")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        scrollTo("Sunday's plan").assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun edge_on_a_360_dp_screen_today_s_button_is_whole_in_the_week_strip_on_a_sunday() {
        // Code-review finding 6: seven buttons of 48 dp and six gaps are 360 dp, wider than the strip
        // on a 360 dp phone, so the last day starts off the screen unless the strip scrolls to it.
        show(SUNDAY)
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(2)
        compose.waitForIdle()

        val sunday = compose.onNodeWithContentDescription("Sunday, ${iso("Rest")}, today").fetchSemanticsNode()
        assertEquals(
            "the part of today's button on the screen",
            sunday.size.width.toFloat(),
            sunday.boundsInRoot.width,
            TOLERANCE_PX,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp-mdpi")
    fun edge_an_unselected_day_button_is_outlined_in_the_control_color_not_the_divider_color() {
        // QA-6: the other controls' outlines are `muted` (3 to 1); `line` is a decoration. At mdpi a dp
        // is a pixel and the outline is 2 of them, so the pixel at the middle of the left edge is it.
        show(WEDNESDAY) { content -> YawtaTheme(darkTheme = false, content = content) }
        compose.onNodeWithTag(PLAN_LIST_TAG).performScrollToIndex(2)
        compose.waitForIdle()

        val image = compose.onNodeWithContentDescription("Monday, ${iso("Lift")}").captureToImage()

        assertEquals(LightTokens.muted, image.colorAt(1f, image.height / 2f))
    }

    /** The text layout of a text [node]. */
    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val laidOut = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
        check(laidOut) { "no text layout for node ${node.id}" }
        return results.single()
    }

    private companion object {
        val TUESDAY: LocalDate = LocalDate.of(2026, 12, 15)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        val SATURDAY: LocalDate = LocalDate.of(2026, 12, 19)
        val SUNDAY: LocalDate = LocalDate.of(2026, 12, 20)
        const val MAX_ITEMS_PER_BLOCK = 50
        const val TOLERANCE_PX = 1f

        // The rows of the sample's Wednesday: header, today card, week strip, sample banner, day
        // title (rows 0 to 4), then three blocks of 4, 1, and 3 items, each a head and its items.
        const val FIRST_BLOCK_ROW = 5
        const val WEDNESDAY_ROWS = FIRST_BLOCK_ROW + 3 + 8

        // The longest label and unit a tracked field may have.
        const val MAX_LABEL = 80
        const val MAX_UNIT = 24

        // Five items of four inputs: far fewer than the 200 of a block composed as one row.
        const val MAX_INPUTS_ON_SCREEN = 20

        // At mdpi a dp is a pixel: the list's side padding, a point inside the card's outline, the
        // card's padding above a block's title, and the space between two cards.
        const val PADDING_PX = 16f
        const val INSIDE_PX = 4f
        const val CARD_TOP_PX = 16f
        const val GAP_PX = 20f

        // A code point, so no direction control is written into this source, raw or escaped.
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
    }
}
