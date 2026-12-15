package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.SetsChoice
import com.infiniteroomlabs.yawta.domain.plan.SetsOption
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.num
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tracking rules (spec F-07, F-08, F-11, section 6), table-driven, seeded by spec Appendix B. */
class TrackingTest {
    private val sample = PlanFixtures.samplePlan

    private fun item(id: String): Item =
        sample.blocks.values
            .flatMap { it.items }
            .single { it.id == id }

    // A sets item without a rest of its own (the plan's 60 applies) and one with 45.
    private val squat = item("goblet-squat")
    private val row = item("one-arm-row")
    private val check =
        sample.blocks.values
            .flatMap { it.items }
            .first { it.kind == ItemKind.CHECK }

    @Test
    fun happy_tapping_circle_one_from_zero_gives_one_and_requests_the_rest() {
        assertEquals(TapResult(1, RestRequest(60)), Tracking.tapSet(sample, squat, count = 0, circle = 1, sets = 3))
    }

    @Test
    fun happy_the_tap_rule_sets_n_or_takes_back_the_last_set_done() {
        // count, circle -> new count, with three circles (spec F-07).
        val table =
            listOf(
                Triple(0, 1, 1),
                Triple(1, 1, 0),
                Triple(1, 2, 2),
                Triple(2, 2, 1),
                Triple(2, 3, 3),
                Triple(3, 3, 2),
                Triple(3, 1, 1),
                Triple(0, 3, 3),
            )
        for ((count, circle, expected) in table) {
            assertEquals(
                "count $count, circle $circle",
                expected,
                Tracking.tapSet(sample, squat, count, circle, 3).count,
            )
        }
    }

    @Test
    fun happy_only_a_tap_that_raises_the_count_requests_a_rest() {
        assertEquals(RestRequest(45), Tracking.tapSet(sample, row, count = 1, circle = 2, sets = 3).rest)
        assertNull("taking a set back", Tracking.tapSet(sample, row, count = 2, circle = 2, sets = 3).rest)
        assertNull("lowering to an earlier circle", Tracking.tapSet(sample, row, count = 3, circle = 1, sets = 3).rest)
    }

    @Test
    fun happy_the_rest_is_the_item_s_then_the_plan_s_then_sixty_seconds() {
        val noDefault = planWith { it.edit("/defaultRestSeconds", null) }
        val noDefaultSquat =
            noDefault.blocks.values
                .flatMap { it.items }
                .single { it.id == "goblet-squat" }

        assertEquals(45, Tracking.restSeconds(sample, row))
        assertEquals(60, Tracking.restSeconds(sample, squat))
        assertEquals(Tracking.DEFAULT_REST_SECONDS, Tracking.restSeconds(noDefault, noDefaultSquat))
        val ninety = planWith { it.edit("/defaultRestSeconds", num(90)) }
        assertEquals(
            90,
            Tracking.restSeconds(
                ninety,
                ninety.blocks.values.flatMap { it.items }.single {
                    it.id ==
                        "goblet-squat"
                },
            ),
        )
    }

    @Test
    fun edge_a_rest_of_zero_seconds_requests_none() {
        val plan = planWith { it.edit("/blocks/strength-circuit/items/0/restSeconds", num(0)) }
        val zero =
            plan.blocks.values
                .flatMap { it.items }
                .single { it.id == "goblet-squat" }

        assertEquals(TapResult(1, rest = null), Tracking.tapSet(plan, zero, count = 0, circle = 1, sets = 3))
    }

    @Test
    fun sad_a_circle_outside_the_shown_ones_or_a_check_item_changes_nothing() {
        assertEquals(TapResult(2, null), Tracking.tapSet(sample, squat, count = 2, circle = 0, sets = 3))
        assertEquals(TapResult(2, null), Tracking.tapSet(sample, squat, count = 2, circle = 4, sets = 3))
        assertEquals(TapResult(0, null), Tracking.tapSet(sample, check, count = 0, circle = 1, sets = 3))
    }

    @Test
    fun edge_a_count_above_the_shown_circles_is_lowered_by_a_tap_and_kept_until_then() {
        // The sets option dropped from 3 to 2 while the item held 3.
        assertTrue(Tracking.isDone(ItemKind.SETS, count = 3, sets = 2))
        assertEquals(2, Tracking.tapSet(sample, squat, count = 3, circle = 2, sets = 2).count)
        assertEquals(1, Tracking.tapSet(sample, squat, count = 3, circle = 1, sets = 2).count)
    }

    @Test
    fun edge_a_single_sets_choice_of_one_toggles_between_zero_and_one() {
        assertEquals(1, Tracking.tapSet(sample, squat, count = 0, circle = 1, sets = 1).count)
        assertEquals(0, Tracking.tapSet(sample, squat, count = 1, circle = 1, sets = 1).count)
        assertTrue(Tracking.isDone(ItemKind.SETS, count = 1, sets = 1))
    }

    @Test
    fun raging_counts_far_outside_the_range_are_clamped_before_any_rule() {
        assertEquals(0, Tracking.clamp(-5))
        assertEquals(10, Tracking.clamp(Int.MAX_VALUE.toLong()))
        assertEquals(10, Tracking.clamp(Long.MAX_VALUE))
        assertEquals(0, Tracking.clamp(Long.MIN_VALUE))
        // A stored -5 taps like 0, a stored 2147483647 like 10.
        assertEquals(TapResult(1, RestRequest(60)), Tracking.tapSet(sample, squat, count = -5, circle = 1, sets = 3))
        assertEquals(TapResult(3, null), Tracking.tapSet(sample, squat, count = Int.MAX_VALUE, circle = 3, sets = 3))
        assertFalse(Tracking.isDone(ItemKind.CHECK, count = -5, sets = null))
        assertTrue(Tracking.isDone(ItemKind.CHECK, count = Int.MAX_VALUE, sets = null))
    }

    @Test
    fun happy_the_check_toggle_flips_between_zero_and_one() {
        assertEquals(1, Tracking.toggleCheck(0))
        assertEquals(0, Tracking.toggleCheck(1))
        // A stored count above 1 is done, so the toggle takes it back to 0.
        assertEquals(0, Tracking.toggleCheck(7))
        assertEquals(1, Tracking.toggleCheck(-5))
    }

    @Test
    fun happy_the_done_rule_of_each_kind() {
        val table =
            listOf(
                Triple(ItemKind.SETS, 2, false),
                Triple(ItemKind.SETS, 3, true),
                Triple(ItemKind.SETS, 4, true),
                Triple(ItemKind.CHECK, 0, false),
                Triple(ItemKind.CHECK, 1, true),
            )
        for ((kind, count, done) in table) assertEquals("$kind $count", done, Tracking.isDone(kind, count, sets = 3))
        assertFalse("a sets item without a sets choice", Tracking.isDone(ItemKind.SETS, count = 10, sets = null))
    }

    @Test
    fun happy_the_chosen_sets_value_is_a_stored_choice_or_the_plan_s_default() {
        val option = SetsOption("Sets", listOf(SetsChoice(2, "2"), SetsChoice(3, "3")), default = 3)

        assertEquals(3, Tracking.chosenSets(option, stored = null))
        assertEquals(2, Tracking.chosenSets(option, stored = 2))
        assertEquals(3, Tracking.chosenSets(option, stored = 3))
    }

    @Test
    fun sad_a_stored_choice_the_plan_does_not_offer_falls_back_to_the_default() {
        val option = SetsOption("Sets", listOf(SetsChoice(2, "2"), SetsChoice(3, "3")), default = 3)

        for (stored in listOf(
            1,
            4,
            0,
            -5,
            Int.MAX_VALUE,
        )) {
            assertEquals("stored $stored", 3, Tracking.chosenSets(option, stored))
        }
    }

    @Test
    fun sad_a_rest_of_zero_or_less_is_not_a_rest() {
        for (seconds in listOf(0, -1)) {
            val failure = runCatching { RestRequest(seconds) }.exceptionOrNull()
            assertTrue("$seconds", failure is IllegalArgumentException)
        }
    }

    /** The sample plan with one edit. */
    private fun planWith(
        edit: (kotlinx.serialization.json.JsonObject) -> kotlinx.serialization.json.JsonElement,
    ): Plan = PlanFixtures.planOf(PlanFixtures.parse(edit(PlanFixtures.sample())))
}
