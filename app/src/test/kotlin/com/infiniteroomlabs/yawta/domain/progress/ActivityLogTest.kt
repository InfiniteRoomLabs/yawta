package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The log of a plan (spec F-21): which dates it lists and what each line says, on the sample plan. */
class ActivityLogTest {
    private val log = ActivityLog(PlanFixtures.samplePlan)

    private fun day(
        record: DayRecord,
        sets: Int? = 3,
    ) = log.day(DAY, record, sets)

    @Test
    fun happy_the_log_lists_days_newest_first() {
        val some = DayRecord(items = mapOf("plank" to 1))
        val records =
            mapOf(
                LocalDate.of(2026, 12, 14) to some,
                LocalDate.of(2026, 12, 16) to some,
                LocalDate.of(2025, 12, 31) to some,
                LocalDate.of(2026, 12, 15) to some,
            )

        val expected =
            listOf(
                LocalDate.of(2026, 12, 16),
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2025, 12, 31),
            )
        assertEquals(expected, log.dates(records))
    }

    @Test
    fun edge_a_date_with_an_empty_record_is_not_listed_and_an_empty_log_lists_nothing() {
        val values = DayRecord(values = mapOf("goblet-squat" to mapOf("weight" to 25.0)))

        assertEquals(listOf(DAY), log.dates(mapOf(DAY to values, DAY.minusDays(1) to DayRecord())))
        assertEquals(emptyList<LocalDate>(), log.dates(emptyMap()))
    }

    @Test
    fun happy_a_line_has_the_name_the_values_with_units_and_the_sets_done() {
        val entry =
            day(
                DayRecord(
                    items = mapOf("goblet-squat" to 2),
                    values = mapOf("goblet-squat" to mapOf("weight" to 25.0)),
                ),
            ).entries.single()

        assertEquals("goblet-squat", entry.itemId)
        assertEquals("Goblet squat", entry.name)
        assertEquals(listOf(LoggedValue("weight", "Weight", "lbs", 25.0)), entry.values)
        assertEquals(LoggedProgress.SetsDone(2, 3), entry.progress)
    }

    @Test
    fun happy_a_value_without_a_count_says_not_marked_done() {
        val entry = day(DayRecord(values = mapOf("walk-10" to mapOf("speed" to 3.0)))).entries.single()

        assertEquals(LoggedProgress.NotMarkedDone, entry.progress)
        assertEquals(listOf(LoggedValue("speed", "Speed", "mph", 3.0)), entry.values)
    }

    @Test
    fun happy_a_check_item_that_is_done_says_done_and_its_values_follow_the_plan_s_field_order() {
        val entry =
            day(
                DayRecord(
                    items = mapOf("walk-10" to 1),
                    values = mapOf("walk-10" to mapOf("heart-rate" to 120.0, "speed" to 3.0)),
                ),
            ).entries.single()

        assertEquals(LoggedProgress.Done, entry.progress)
        assertEquals(listOf("speed", "heart-rate"), entry.values.map { it.key })
        assertEquals(listOf("mph", "bpm"), entry.values.map { it.unit })
    }

    @Test
    fun happy_entries_follow_the_plan_s_order_not_the_stored_order() {
        val entries = day(DayRecord(items = mapOf("plank" to 1, "goblet-squat" to 3, "walk-10" to 1))).entries

        assertEquals(listOf("goblet-squat", "walk-10", "plank"), entries.map { it.itemId })
    }

    @Test
    fun happy_a_date_lists_its_items_in_the_plan_screen_s_order_for_its_day_type_then_the_others() {
        // The strength day lists its blocks in another order than the plan's `blocks` object does.
        val reordered =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit(
                            "/dayTypes/strength/blocks",
                            JsonArray(listOf("daily-mobility", "cooldown-walk", "strength-circuit").map(::str)),
                        ),
                ),
            )
        val record =
            DayRecord(
                items = mapOf("goblet-squat" to 1, "walk-30" to 1, "gone" to 1, "plank" to 1),
                values = mapOf("walk-10" to mapOf("speed" to 3.0)),
            )

        // Wednesday is a strength day; the brisk walk is on the walk days only, and "gone" is no item.
        val entries = ActivityLog(reordered).day(DAY, record, sets = 3).entries

        assertEquals(listOf("plank", "walk-10", "goblet-squat", "walk-30", "gone"), entries.map { it.itemId })
        // A walk day lists the walk day's own block first.
        val tuesday = ActivityLog(reordered).day(DAY.minusDays(1), record, sets = 3).entries
        assertEquals(listOf("walk-30", "plank", "goblet-squat", "walk-10", "gone"), tuesday.map { it.itemId })
    }

    @Test
    fun edge_sets_done_never_exceed_the_sets_the_plan_shows_now() {
        val record = DayRecord(items = mapOf("goblet-squat" to 3))

        assertEquals(LoggedProgress.SetsDone(2, 2), day(record, sets = 2).entries.single().progress)
        assertEquals(LoggedProgress.Recorded(3), day(record, sets = null).entries.single().progress)
    }

    @Test
    fun edge_an_item_the_plan_no_longer_has_is_named_by_its_id_and_not_guessed_at() {
        val entries =
            day(
                DayRecord(
                    items = mapOf("old-lift" to 2, "gone-too" to 1),
                    values = mapOf("old-lift" to mapOf("weight" to 40.0), "only-value" to mapOf("reps" to 5.0)),
                ),
            ).entries

        assertEquals(listOf("gone-too", "old-lift", "only-value"), entries.map { it.itemId })
        assertEquals(listOf(null, null, null), entries.map { it.name })
        assertEquals(LoggedProgress.Recorded(2), entries[1].progress)
        assertEquals(listOf(LoggedValue("weight", null, null, 40.0)), entries[1].values)
        assertEquals(LoggedProgress.NotMarkedDone, entries[2].progress)
    }

    @Test
    fun edge_a_field_the_plan_no_longer_has_is_shown_by_its_key_after_the_plan_s_fields() {
        val entry =
            day(
                DayRecord(
                    values = mapOf("goblet-squat" to mapOf("tempo" to 3.0, "weight" to 25.0, "depth" to 1.0)),
                ),
            ).entries.single()

        assertEquals(
            listOf(
                LoggedValue("weight", "Weight", "lbs", 25.0),
                LoggedValue("depth", null, null, 1.0),
                LoggedValue("tempo", null, null, 3.0),
            ),
            entry.values,
        )
    }

    @Test
    fun edge_a_count_of_zero_in_a_record_says_not_marked_done() {
        val entry =
            day(
                DayRecord(
                    items = mapOf("goblet-squat" to 0),
                    values =
                        mapOf("goblet-squat" to mapOf("weight" to 1.0)),
                ),
            ).entries.single()

        assertEquals(LoggedProgress.NotMarkedDone, entry.progress)
    }

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 12, 16)
    }
}
