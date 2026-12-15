package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.schedule.Schedule
import com.infiniteroomlabs.yawta.domain.schedule.TodayLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** A day's progress, next up, and week completion (spec F-03 to F-05), on the sample plan. */
class DayProgressTest {
    private val sample = PlanFixtures.samplePlan

    // Wednesday 2026-12-16 is a strength day: four sets items, one walk, three mobility checks.
    private val wednesday = Schedule.day(sample, LocalDate.of(2026, 12, 16))
    private val items = wednesday.items

    private fun progress(
        counts: Map<String, Int>,
        sets: Int? = 3,
    ) = DayProgress(items, counts, sets)

    @Test
    fun happy_nothing_stored_means_nothing_done_and_the_first_item_is_next() {
        val day = progress(emptyMap())

        assertEquals(0, day.done)
        assertEquals(8, day.total)
        assertEquals("goblet-squat", day.nextUp?.id)
        assertFalse(day.isComplete)
    }

    @Test
    fun happy_day_progress_counts_done_items() {
        val day = progress(mapOf("goblet-squat" to 3, "incline-push-up" to 2, "walk-10" to 1))

        assertEquals(2, day.done)
        assertTrue(day.isDone(items.single { it.id == "goblet-squat" }))
        assertFalse("two of three sets", day.isDone(items.single { it.id == "incline-push-up" }))
        assertEquals(2, day.countOf(items.single { it.id == "incline-push-up" }))
    }

    @Test
    fun happy_next_up_skips_done_items() {
        val day = progress(mapOf("goblet-squat" to 3, "incline-push-up" to 3))

        assertEquals("one-arm-row", day.nextUp?.id)
    }

    @Test
    fun happy_the_last_circle_makes_the_item_done() {
        val squat = items.single { it.id == "goblet-squat" }
        val two = progress(mapOf("goblet-squat" to 2))
        val three = Tracking.tapSet(sample, squat, two.countOf(squat), circle = 3, sets = 3).count

        assertFalse(two.isDone(squat))
        assertTrue(progress(mapOf("goblet-squat" to three)).isDone(squat))
    }

    @Test
    fun happy_a_day_with_every_item_done_is_complete() {
        val day = progress(items.associate { it.id to 3 })

        assertEquals(8, day.done)
        assertNull(day.nextUp)
        assertTrue(day.isComplete)
    }

    @Test
    fun edge_a_day_without_items_is_never_complete() {
        val saturday = Schedule.day(sample, LocalDate.of(2026, 12, 19))
        val day = DayProgress(saturday.items, mapOf("goblet-squat" to 3), sets = 3)

        assertEquals(0, day.total)
        assertNull(day.nextUp)
        assertFalse(day.isComplete)
    }

    @Test
    fun corner_the_sets_option_dropping_below_stored_counts_makes_them_done_without_a_rewrite() {
        val counts = mapOf("goblet-squat" to 2, "incline-push-up" to 2, "one-arm-row" to 2, "glute-bridge" to 2)

        assertEquals(0, progress(counts, sets = 3).done)
        assertEquals(4, progress(counts, sets = 2).done)
        // The counts themselves are what was stored.
        assertEquals(2, progress(counts, sets = 2).countOf(items.single { it.id == "goblet-squat" }))
    }

    @Test
    fun raging_stored_counts_of_minus_five_and_int_max_are_clamped() {
        val day = progress(mapOf("goblet-squat" to -5, "incline-push-up" to Int.MAX_VALUE, "hip-flexor-stretch" to -5))

        assertEquals(0, day.countOf(items.single { it.id == "goblet-squat" }))
        assertEquals(Tracking.MAX_COUNT, day.countOf(items.single { it.id == "incline-push-up" }))
        assertEquals(1, day.done)
    }

    @Test
    fun edge_counts_of_items_not_on_the_day_are_ignored() {
        val day = progress(mapOf("walk-30" to 1, "someone-else" to 3))

        assertEquals(0, day.done)
    }

    @Test
    fun edge_without_a_sets_choice_no_sets_item_is_done() {
        val day = progress(items.associate { it.id to 10 }, sets = null)

        assertEquals("the four check items only", 4, day.done)
    }

    @Test
    fun happy_the_today_line_follows_the_day_s_progress() {
        val today = LocalDate.of(2026, 12, 16)
        val none = progress(emptyMap())
        val some = progress(mapOf("goblet-squat" to 3))
        val all = progress(items.associate { it.id to 3 })

        assertEquals(TodayLine.NextUp(items.first()), Schedule.todayLine(sample, today, none::isDone))
        assertEquals(TodayLine.NextUp(items[1]), Schedule.todayLine(sample, today, some::isDone))
        assertEquals(TodayLine.AllDone, Schedule.todayLine(sample, today, all::isDone))
    }

    @Test
    fun edge_a_day_without_items_still_names_the_next_session_whatever_is_done() {
        val saturday = LocalDate.of(2026, 12, 19)

        val line = Schedule.todayLine(sample, saturday) { true }

        assertTrue(line is TodayLine.Upcoming)
    }

    @Test
    fun happy_two_days_made_from_equal_inputs_are_equal() {
        // The screen is given a new state on every store emission; equal progress must not differ.
        val counts = mapOf("goblet-squat" to 3, "walk-10" to 1)

        assertEquals(progress(counts), progress(counts.toMap()))
        assertEquals(progress(counts).hashCode(), progress(counts.toMap()).hashCode())
        assertTrue(progress(counts) != progress(counts + ("plank" to 1)))
        assertTrue(progress(counts, sets = 3) != progress(counts, sets = 2))
    }

    private val history =
        object : TrackedHistory {
            override fun storedOn(date: LocalDate): Map<String, Map<String, Double>> =
                if (date == wednesday.date) mapOf("goblet-squat" to mapOf("weight" to 25.0)) else emptyMap()

            override fun lastBefore(
                date: LocalDate,
                itemId: String,
                key: String,
            ): DatedValue? =
                DatedValue(wednesday.date.minusDays(2), 22.5).takeIf { itemId == "goblet-squat" && key == "weight" }
        }

    @Test
    fun happy_the_tracked_fields_of_a_day_hold_the_stored_and_the_last_earlier_value() {
        val day = DayProgress.of(items, wednesday.date, emptyMap(), 3, history)
        val squat = items.single { it.id == "goblet-squat" }

        val state = day.trackedOf(squat).single()

        assertEquals(25.0, state.stored)
        assertEquals(DatedValue(wednesday.date.minusDays(2), 22.5), state.last)
        assertEquals(25.0, state.shown)
        assertEquals(
            "an item without fields",
            emptyList<TrackedState>(),
            day.trackedOf(items.single { it.id == "plank" }),
        )
        assertEquals(
            "the walk's three fields in the plan's order",
            listOf("speed", "incline", "heart-rate"),
            day.trackedOf(items.single { it.id == "walk-10" }).map { it.field.key },
        )
    }

    @Test
    fun happy_a_later_day_shows_the_earlier_value_and_equal_inputs_give_equal_tracked_fields() {
        val later = wednesday.date.plusDays(1)
        val first = DayProgress.of(items, later, emptyMap(), 3, history)
        val second = DayProgress.of(items, later, emptyMap(), 3, history)
        val squat = items.single { it.id == "goblet-squat" }

        assertEquals(first, second)
        assertEquals(22.5, first.trackedOf(squat).single().shown)
        assertEquals(null, first.trackedOf(squat).single().stored)
    }
}
