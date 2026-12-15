package com.infiniteroomlabs.yawta.ui.log

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.progress.DayRecord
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
import java.time.LocalDate

/** The Log screen (spec F-21) on Robolectric: the dates, the lines, the empty log, and long logs. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h900dp")
class LogScreenTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val sample = PlanFixtures.samplePlan

    private fun ready(
        records: Map<LocalDate, DayRecord>,
        plan: Plan = sample,
        sets: Int? = 3,
    ) = LogUiState.Ready(plan, sets, records)

    private fun show(
        state: LogUiState,
        dark: Boolean = false,
        scale: Float = 1f,
    ) {
        compose.setContent { FontScale(scale) { YawtaTheme(darkTheme = dark) { LogScreen(state) } } }
    }

    private val squatDay =
        DayRecord(
            items = mapOf("goblet-squat" to 2, "plank" to 1),
            values =
                mapOf(
                    "goblet-squat" to mapOf("weight" to 25.0),
                    "walk-10" to mapOf("speed" to 3.5, "incline" to 1.0),
                ),
        )

    @Test
    fun happy_the_log_lists_each_date_newest_first_with_one_line_per_item() {
        show(ready(mapOf(MONDAY to squatDay, WEDNESDAY to DayRecord(items = mapOf("walk-10" to 1)))))

        compose.onNodeWithText("Log").assertIsDisplayed()
        compose.onNodeWithText("Wednesday, December 16, 2026").assertIsDisplayed()
        compose.onNodeWithText("Monday, December 14, 2026").assertIsDisplayed()
        compose.onNodeWithText("${iso("Easy walk")}: done").assertIsDisplayed()
        val squat = "${iso("Goblet squat")}: ${iso("Weight")} 25 ${iso("lbs")}; 2 of 3 sets done"
        compose.onNodeWithText(squat).assertIsDisplayed()
        val walk = "${iso(
            "Easy walk",
        )}: ${iso("Speed")} 3.5 ${iso("mph")}, ${iso("Incline")} 1 ${iso("%")}; not marked done"
        compose.onNodeWithText(walk).assertIsDisplayed()
        compose.onNodeWithText("${iso("Front plank")}: done").assertIsDisplayed()
        // Newest first: Wednesday's heading sits above Monday's.
        val wednesdayTop =
            compose
                .onNodeWithText("Wednesday, December 16, 2026")
                .fetchSemanticsNode()
                .positionInRoot.y
        val mondayTop =
            compose
                .onNodeWithText("Monday, December 14, 2026")
                .fetchSemanticsNode()
                .positionInRoot.y
        assertTrue("$wednesdayTop < $mondayTop", wednesdayTop < mondayTop)
    }

    @Test
    fun happy_one_set_reads_as_a_singular_and_a_value_without_a_count_says_not_marked_done() {
        show(
            ready(
                mapOf(
                    WEDNESDAY to
                        DayRecord(
                            items = mapOf("goblet-squat" to 1),
                            values = mapOf("one-arm-row" to mapOf("weight" to 15.0)),
                        ),
                ),
                sets = 1,
            ),
        )

        compose.onNodeWithText("${iso("Goblet squat")}: 1 of 1 set done").assertIsDisplayed()
        compose
            .onNodeWithText(
                "${iso("One-arm row")}: ${iso("Weight")} 15 ${iso("lbs per hand")}; not marked done",
            ).assertIsDisplayed()
    }

    @Test
    fun edge_an_empty_log_says_so() {
        show(ready(emptyMap()))

        compose
            .onNodeWithText(
                "Nothing is logged yet. The sets you mark done and the values you enter appear here, newest first.",
            ).assertIsDisplayed()
    }

    @Test
    fun edge_a_date_whose_record_is_empty_is_not_listed() {
        show(ready(mapOf(WEDNESDAY to DayRecord(), MONDAY to squatDay)))

        compose.onNodeWithText("Monday, December 14, 2026").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("Wednesday, December 16, 2026")).fetchSemanticsNodes().size)
    }

    @Test
    fun edge_while_the_plan_is_read_the_log_shows_that() {
        show(LogUiState.Loading)

        compose.onNodeWithContentDescription("Loading the plan").assertIsDisplayed()
    }

    @Test
    fun edge_an_item_and_a_field_the_plan_no_longer_has_are_named_by_what_is_stored() {
        val record =
            DayRecord(
                items = mapOf("old-lift" to 2),
                values =
                    mapOf(
                        "old-lift" to mapOf("weight" to 40.0),
                        "goblet-squat" to mapOf("tempo" to 3.0, "weight" to 22.5),
                    ),
            )
        show(ready(mapOf(WEDNESDAY to record)))

        compose
            .onNodeWithText(
                "${iso("Goblet squat")}: ${iso("Weight")} 22.5 ${iso("lbs")}, ${iso("tempo")} 3; not marked done",
            ).assertIsDisplayed()
        compose
            .onNodeWithText("${iso("old-lift")} (no longer in the plan): ${iso("weight")} 40; count 2")
            .assertIsDisplayed()
    }

    @Test
    fun edge_the_log_is_read_only() {
        show(ready(mapOf(WEDNESDAY to squatDay)))

        assertEquals(0, compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun raging_a_long_log_composes_only_what_is_near_the_screen_and_every_date_is_reachable() {
        val first = LocalDate.of(2000, 1, 1)
        val records = (0 until DAYS).associate { first.plusDays(it.toLong()) to DayRecord(items = mapOf("plank" to 1)) }
        val state = ready(records)
        show(state)

        val composed = compose.onAllNodes(hasText(", ", substring = true)).fetchSemanticsNodes().size
        assertTrue("$composed dates composed", composed < MOST_COMPOSED)
        // The oldest date is far off the screen until the list is scrolled to its end.
        compose.onNodeWithText("Saturday, January 1, 2000").assertDoesNotExist()
        // The title is the first item, then a date row and an entry row for each date.
        compose.onNodeWithTag(LOG_LIST_TAG).performScrollToIndex(state.rowCount)
        compose.onNodeWithText("Saturday, January 1, 2000").assertIsDisplayed()
    }

    @Test
    fun raging_a_date_with_a_line_for_each_of_two_hundred_items_composes_only_what_is_near_the_screen() {
        // The most a plan can have (V-07): 200 lines under one date; as one item they took
        // seconds to compose on the managed device.
        val record = DayRecord(items = (0 until ITEMS_A_PLAN_MAY_HAVE).associate { "item-$it" to 1 })
        val state = ready(mapOf(WEDNESDAY to record))
        show(state)

        val lines = compose.onAllNodes(hasText("no longer in the plan", substring = true)).fetchSemanticsNodes().size
        assertTrue("$lines lines composed", lines in 1 until MOST_COMPOSED)
        assertEquals(1 + ITEMS_A_PLAN_MAY_HAVE, state.rowCount)
        compose.onNodeWithTag(LOG_LIST_TAG).performScrollToIndex(ITEMS_A_PLAN_MAY_HAVE)
        // Unknown items are sorted by id as text, so item-99 is the last.
        compose.onNodeWithText("${iso("item-99")} (no longer in the plan): count 1").assertIsDisplayed()
    }

    @Test
    fun raging_names_with_a_direction_override_stay_inside_their_isolate() {
        val override = Char(RIGHT_TO_LEFT_OVERRIDE).toString()
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/blocks/strength-circuit/items/0/name", str(override + "taugs"))
                        .edit("/blocks/strength-circuit/items/0/track/0/label", str(override + "thgiew"))
                        .edit("/blocks/strength-circuit/items/0/track/0/unit", str(override + "sbl")),
                ),
            )
        show(ready(mapOf(WEDNESDAY to squatDay), plan))

        compose
            .onNodeWithText(
                "${iso(override + "taugs")}: ${iso(override + "thgiew")} 25 ${iso(override + "sbl")}; 2 of 3 sets done",
            ).assertIsDisplayed()
    }

    private fun assertFitsAtFontScaleTwo(dark: Boolean) {
        val longName = "N".repeat(80)
        val plan =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/blocks/strength-circuit/items/0/name", str(longName))
                        .edit("/blocks/strength-circuit/items/0/track/0/label", str("L".repeat(80)))
                        .edit("/blocks/strength-circuit/items/0/track/0/unit", str("u".repeat(24))),
                ),
            )
        show(ready(mapOf(MONDAY to squatDay, WEDNESDAY to squatDay), plan), dark = dark, scale = 2f)

        compose.onNodeWithTag(LOG_LIST_TAG).performScrollToNode(hasText("Monday", substring = true))
        compose.assertNoTextOverflows()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_nothing_is_clipped_in_the_light_theme() =
        assertFitsAtFontScaleTwo(dark = false)

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun edge_at_font_scale_two_on_a_narrow_screen_nothing_is_clipped_in_the_dark_theme() =
        assertFitsAtFontScaleTwo(dark = true)

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 12, 16)
        const val DAYS = 5_000
        const val MOST_COMPOSED = 40
        const val ITEMS_A_PLAN_MAY_HAVE = 200

        // A code point, so no direction control is written into this source, raw or escaped.
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
    }
}
