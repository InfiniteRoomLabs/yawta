package com.infiniteroomlabs.yawta.domain.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One day's record (spec section 6): counts and tracked values, and when it holds nothing. */
class DayRecordTest {
    @Test
    fun happy_a_value_is_set_changed_and_removed() {
        val set = DayRecord().withValue("squat", "weight", 25.0)
        assertEquals(mapOf("squat" to mapOf("weight" to 25.0)), set.values)

        val changed = set.withValue("squat", "weight", 30.0).withValue("squat", "reps", 8.0)
        assertEquals(mapOf("squat" to mapOf("weight" to 30.0, "reps" to 8.0)), changed.values)

        val cleared = changed.withValue("squat", "weight", null)
        assertEquals(mapOf("squat" to mapOf("reps" to 8.0)), cleared.values)
    }

    @Test
    fun edge_removing_the_last_value_of_an_item_removes_the_item_and_an_empty_record_is_empty() {
        val record = DayRecord().withValue("squat", "weight", 25.0)

        val cleared = record.withValue("squat", "weight", null)

        assertEquals(emptyMap<String, Map<String, Double>>(), cleared.values)
        assertTrue(cleared.isEmpty)
        assertFalse(record.isEmpty)
        assertEquals("removing what is not there changes nothing", cleared, cleared.withValue("squat", "weight", null))
    }

    @Test
    fun happy_a_zero_value_is_a_value() {
        val record = DayRecord().withValue("squat", "weight", 0.0)

        assertFalse(record.isEmpty)
        assertEquals(0.0, record.values.getValue("squat").getValue("weight"), 0.0)
    }

    @Test
    fun happy_counts_are_clamped_and_zero_removes_the_entry_and_values_stay() {
        val record =
            DayRecord(values = mapOf("squat" to mapOf("weight" to 25.0)))
                .withCount("squat", 99)
                .withCount("plank", -3)

        assertEquals(mapOf("squat" to Tracking.MAX_COUNT), record.items)
        assertEquals(DayRecord(mapOf("squat" to 10), record.values), record)
        assertEquals(emptyMap<String, Int>(), record.withCount("squat", 0).items)
        assertFalse("the values keep the record", record.withCount("squat", 0).isEmpty)
    }

    @Test
    fun happy_several_values_of_an_item_are_added_and_removed_together() {
        val record = DayRecord().withValues("walk", mapOf("speed" to 3.0, "incline" to 1.0))

        val next = record.withValues("walk", mapOf("speed" to 3.5), removing = setOf("incline"))

        assertEquals(mapOf("walk" to mapOf("speed" to 3.5)), next.values)
    }
}
