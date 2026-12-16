package com.infiniteroomlabs.yawta.domain.timer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the timer is shown (spec F-09, F-10), table-driven. */
class TimerDisplayTest {
    @Test
    fun happy_the_remaining_time_is_minutes_and_two_digit_seconds_rounded_up() {
        // remaining milliseconds -> what the bar shows
        val table =
            listOf(
                60_000L to "1:00",
                59_001L to "1:00",
                59_000L to "0:59",
                90_000L to "1:30",
                20_000L to "0:20",
                10_500L to "0:11",
                1_001L to "0:02",
                1_000L to "0:01",
                999L to "0:01",
                1L to "0:01",
            )
        for ((remaining, shown) in table) assertEquals("$remaining ms", shown, TimerDisplay.clock(remaining))
    }

    @Test
    fun edge_the_end_reads_zero_and_an_hour_reads_sixty_minutes() {
        assertEquals("0:00", TimerDisplay.clock(0L))
        assertEquals("60:00", TimerDisplay.clock(3_600_000L))
        assertEquals("10:00", TimerDisplay.clock(600_000L))
    }

    @Test
    fun raging_a_negative_or_huge_remaining_time_never_overflows() {
        assertEquals("0:00", TimerDisplay.clock(-5L))
        assertEquals("0:00", TimerDisplay.clock(Long.MIN_VALUE))
        val huge = TimerDisplay.clock(Long.MAX_VALUE)
        assertTrue(huge, huge.matches(Regex("[0-9]+:[0-5][0-9]")))
    }

    @Test
    fun happy_a_start_button_duration_is_whole_minutes_and_the_seconds_left_over() {
        // seconds -> minutes, seconds (spec F-09: "Start 20 seconds", "Start 1 minute 30 seconds")
        val table =
            listOf(
                20 to DurationParts(0, 20),
                1 to DurationParts(0, 1),
                60 to DurationParts(1, 0),
                90 to DurationParts(1, 30),
                119 to DurationParts(1, 59),
                600 to DurationParts(10, 0),
                3600 to DurationParts(60, 0),
            )
        for ((seconds, parts) in table) assertEquals("$seconds s", parts, TimerDisplay.parts(seconds))
    }

    @Test
    fun sad_a_negative_duration_has_no_parts() {
        assertTrue(runCatching { TimerDisplay.parts(-1) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(DurationParts(0, 0), TimerDisplay.parts(0))
    }
}
