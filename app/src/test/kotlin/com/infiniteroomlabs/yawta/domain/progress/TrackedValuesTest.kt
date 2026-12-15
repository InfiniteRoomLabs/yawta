package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import com.infiniteroomlabs.yawta.domain.plan.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The rules of tracked values (spec F-20, section 6, Appendix B): what is shown, written, kept, and typed. */
class TrackedValuesTest {
    private val sample = PlanFixtures.samplePlan
    private val squat = sample.item("goblet-squat")
    private val walk = sample.item("walk-10")
    private val heartRate = walk.track.single { it.key == "heart-rate" }

    private fun field(
        start: Double? = null,
        step: Double? = null,
        carry: Boolean = true,
    ) = TrackField("weight", "Weight", "lbs", start, step, carry)

    /** The history of one item's field: the values by date. */
    private class Values(
        private val itemId: String,
        private val key: String,
        private vararg val stored: Pair<LocalDate, Double>,
    ) : TrackedHistory {
        override fun storedOn(date: LocalDate): Map<String, Map<String, Double>> =
            stored.filter { it.first == date }.associate { itemId to mapOf(key to it.second) }

        override fun lastBefore(
            date: LocalDate,
            itemId: String,
            key: String,
        ): DatedValue? =
            stored
                .filter { itemId == this.itemId && key == this.key && it.first < date }
                .maxByOrNull { it.first }
                ?.let { DatedValue(it.first, it.second) }
    }

    @Test
    fun happy_a_field_shows_its_start_on_the_first_day_the_stored_value_on_that_day_and_the_last_earlier_value_later() {
        val field = field(start = 20.0)
        val day = LocalDate.of(2026, 12, 14)
        val later = LocalDate.of(2026, 12, 16)

        assertEquals("the start on the first day", 20.0, TrackedValues.shown(field, null, null)!!, 0.0)
        assertEquals("the stored value on its day", 25.0, TrackedValues.shown(field, 25.0, null)!!, 0.0)
        assertEquals("the last earlier value later", 25.0, TrackedValues.shown(field, null, 25.0)!!, 0.0)
        val history = Values("goblet-squat", "weight", day to 25.0)
        assertEquals(25.0, TrackedState(field, history.storedOn(day)["goblet-squat"]?.get("weight"), null).shown!!, 0.0)
        assertEquals(25.0, TrackedState(field, null, history.lastBefore(later, "goblet-squat", "weight")).shown!!, 0.0)
    }

    @Test
    fun happy_the_stored_value_wins_over_an_earlier_one_and_an_earlier_one_over_the_start() {
        val field = field(start = 20.0)

        assertEquals(30.0, TrackedValues.shown(field, 30.0, 25.0)!!, 0.0)
        assertEquals(25.0, TrackedValues.shown(field, null, 25.0)!!, 0.0)
        assertEquals("zero is a value", 0.0, TrackedValues.shown(field, 0.0, 25.0)!!, 0.0)
    }

    @Test
    fun edge_a_field_with_carry_false_never_shows_an_earlier_value() {
        val field = field(start = 3.0, carry = false)

        assertEquals("the start, not the earlier value", 3.0, TrackedValues.shown(field, null, 25.0)!!, 0.0)
        assertNull(TrackedValues.shown(field(carry = false), null, 25.0))
        assertEquals("a stored value still shows", 7.0, TrackedValues.shown(field, 7.0, 25.0)!!, 0.0)
    }

    @Test
    fun edge_a_field_with_no_start_and_no_history_is_empty() {
        assertNull(TrackedValues.shown(field(), null, null))
        assertNull(TrackedValues.shown(heartRate, null, null))
    }

    @Test
    fun edge_the_start_is_shown_with_two_decimals_and_at_the_edge_of_the_range() {
        assertEquals(0.12, TrackedValues.shown(field(start = 0.123456), null, null)!!, 0.0)
        assertEquals(100000.0, TrackedValues.shown(field(start = 100000.0), null, null)!!, 0.0)
        assertEquals(0.0, TrackedValues.shown(field(start = 0.0), null, null)!!, 0.0)
    }

    @Test
    fun happy_completing_a_set_writes_the_shown_weight_into_the_day() {
        // Nothing stored today, 25 stored earlier: the day gets 25.
        val written =
            TrackedValues.writtenOnProgress(squat, TODAY, Values("goblet-squat", "weight", EARLIER to 25.0))

        assertEquals(mapOf("weight" to 25.0), written)
    }

    @Test
    fun happy_completing_a_set_with_no_history_writes_the_start() {
        assertEquals(mapOf("weight" to 20.0), TrackedValues.writtenOnProgress(squat, TODAY, TrackedHistory.NONE))
    }

    @Test
    fun edge_completing_a_set_keeps_a_value_the_day_already_has() {
        val history = Values("goblet-squat", "weight", TODAY to 30.0, EARLIER to 25.0)

        assertEquals(emptyMap<String, Double>(), TrackedValues.writtenOnProgress(squat, TODAY, history))
    }

    @Test
    fun edge_a_field_with_carry_false_is_never_written_without_an_edit() {
        // The walk's heart rate has carry false; its speed and incline carry and have starts.
        val written = TrackedValues.writtenOnProgress(walk, TODAY, Values("walk-10", "heart-rate", EARLIER to 120.0))

        assertEquals(mapOf("speed" to 2.5, "incline" to 0.0), written)
        assertNull(written["heart-rate"])
        assertEquals(
            emptyMap<String, Double>(),
            TrackedValues.writtenOnProgress(listOf(heartRate), { null }, { 120.0 }),
        )
    }

    @Test
    fun edge_a_field_with_nothing_to_show_writes_nothing() {
        assertEquals(emptyMap<String, Double>(), TrackedValues.writtenOnProgress(listOf(field()), { null }, { null }))
    }

    @Test
    fun happy_normalized_keeps_a_number_from_zero_to_the_limit_with_two_decimals() {
        assertEquals(0.0, TrackedValues.normalized(0.0)!!, 0.0)
        assertEquals(22.5, TrackedValues.normalized(22.5)!!, 0.0)
        assertEquals(2.68, TrackedValues.normalized(2.675)!!, 0.0)
        assertEquals(100000.0, TrackedValues.normalized(100000.0)!!, 0.0)
        assertEquals("rounds onto the limit", 100000.0, TrackedValues.normalized(100000.004)!!, 0.0)
        assertEquals(0.0, TrackedValues.normalized(1e-300)!!, 0.0)
    }

    @Test
    fun raging_normalized_refuses_numbers_that_are_not_finite_or_out_of_range() {
        val refused =
            listOf(
                -0.01,
                -5.0,
                100000.01,
                1e9,
                Double.MAX_VALUE,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                -1e300,
            )
        for (value in refused) assertNull("$value", TrackedValues.normalized(value))
    }

    @Test
    fun happy_typed_numbers_are_read_with_either_separator_and_the_devices() {
        val cases =
            mapOf(
                "12" to 12.0,
                "12.5" to 12.5,
                "12,5" to 12.5,
                ".5" to 0.5,
                "5." to 5.0,
                " 7 " to 7.0,
                "007" to 7.0,
                "0" to 0.0,
                "100000" to 100000.0,
                "2.675" to 2.68,
                "99999.999" to 100000.0,
            )
        for ((text, value) in cases) assertEquals(text, TypedValue.Valid(value), TrackedValues.parse(text))
        // The device's own separator: Arabic decimal separator and digits, full-width digits.
        assertEquals(TypedValue.Valid(3.5), TrackedValues.parse("٣٫٥", '٫'))
        assertEquals(TypedValue.Valid(12.0), TrackedValues.parse("１２"))
    }

    @Test
    fun sad_the_device_s_group_separator_followed_by_three_digits_is_refused_never_read_as_a_decimal() {
        // English: the point is the decimal separator and the comma groups.
        assertEquals(TypedValue.Refused, TrackedValues.parse("1,000", '.', ','))
        assertEquals(TypedValue.Refused, TrackedValues.parse("12,500", '.', ','))
        assertEquals(TypedValue.Valid(12.5), TrackedValues.parse("12,5", '.', ','))
        assertEquals(TypedValue.Valid(12.25), TrackedValues.parse("12,25", '.', ','))
        assertEquals(TypedValue.Valid(1.0), TrackedValues.parse("1.000", '.', ','))
        // German: the comma is the decimal separator and the point groups.
        assertEquals(TypedValue.Refused, TrackedValues.parse("1.000", ',', '.'))
        assertEquals(TypedValue.Valid(12.5), TrackedValues.parse("12.5", ',', '.'))
        assertEquals(TypedValue.Valid(1.0), TrackedValues.parse("1,000", ',', '.'))
    }

    @Test
    fun edge_empty_text_clears_the_value() {
        assertEquals(TypedValue.Cleared, TrackedValues.parse(""))
        assertEquals(TypedValue.Cleared, TrackedValues.parse("   "))
    }

    @Test
    fun sad_a_typed_negative_number_text_or_an_exponent_is_refused() {
        val refused =
            listOf(
                "-5",
                "-0",
                "+5",
                "abc",
                "1e9",
                "1E9",
                "1e-2",
                "12abc",
                "1 2",
                "1.2.3",
                "1,2,3",
                ".",
                ",",
                "100000.01",
                "100001",
                "1_000",
                "0x10",
                "NaN",
                "Infinity",
                "∞",
                "1\u0000",
            )
        for (text in refused) assertEquals(text, TypedValue.Refused, TrackedValues.parse(text))
    }

    @Test
    fun raging_very_long_text_is_refused_before_it_is_read() {
        val atTheLimit = "0".repeat(TrackedValues.MAX_TYPED_CHARS)
        val past = "0".repeat(TrackedValues.MAX_TYPED_CHARS + 1)

        assertEquals(TypedValue.Valid(0.0), TrackedValues.parse(atTheLimit))
        assertEquals(TypedValue.Refused, TrackedValues.parse(past))
        assertEquals(TypedValue.Refused, TrackedValues.parse("9".repeat(100_000)))
        assertEquals(TypedValue.Refused, TrackedValues.parse("1" + "0".repeat(100_000) + "e2147483647"))
        assertEquals(TypedValue.Refused, TrackedValues.parse("1000e2147483647"))
    }

    @Test
    fun happy_a_step_moves_the_shown_value_by_the_field_s_step() {
        val field = field(start = 20.0, step = 5.0)

        assertEquals(25.0, TrackedValues.stepped(20.0, field, 1), 0.0)
        assertEquals(15.0, TrackedValues.stepped(20.0, field, -1), 0.0)
        assertEquals("an empty input starts from the start", 25.0, TrackedValues.stepped(null, field, 1), 0.0)
        assertEquals("no start: from zero", 5.0, TrackedValues.stepped(null, field(step = 5.0), 1), 0.0)
    }

    @Test
    fun edge_a_step_stays_inside_the_range_and_is_never_lost_to_rounding() {
        assertEquals("floor at zero", 0.0, TrackedValues.stepped(3.0, field(step = 5.0), -1), 0.0)
        assertEquals("ceiling", 100000.0, TrackedValues.stepped(99999.0, field(step = 1000.0), 1), 0.0)
        assertEquals("a tiny step still moves", 1.01, TrackedValues.stepped(1.0, field(step = 1e-300), 1), 0.0)
        assertEquals("no step: the smallest", 1.01, TrackedValues.stepped(1.0, field(), 1), 0.0)
        assertEquals("floating point sums are rounded", 2.6, TrackedValues.stepped(2.5, field(step = 0.1), 1), 0.0)
        assertEquals(0.3, TrackedValues.stepped(0.2, field(step = 0.1), 1), 0.0)
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 12, 16)
        val EARLIER: LocalDate = LocalDate.of(2026, 12, 14)
    }
}
