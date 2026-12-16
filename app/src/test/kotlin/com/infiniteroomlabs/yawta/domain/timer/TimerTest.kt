package com.infiniteroomlabs.yawta.domain.timer

import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timer (spec F-10, section 6) and its start rules (spec section 7), table-driven, seeded by spec Appendix B. */
class TimerTest {
    private val rest = Timer.start("Rest", seconds = 60, nowMs = 10_000L, bootCount = 7)

    @Test
    fun happy_a_timer_counts_down_from_its_duration_to_zero_on_the_elapsed_time() {
        // elapsed time -> remaining milliseconds, finished
        val table =
            listOf(
                Triple(10_000L, 60_000L, false),
                Triple(10_001L, 59_999L, false),
                Triple(40_000L, 30_000L, false),
                Triple(69_999L, 1L, false),
                Triple(70_000L, 0L, true),
                Triple(1_000_000L, 0L, true),
            )
        for ((now, remaining, finished) in table) {
            assertEquals("at $now", remaining, rest.remainingMs(now))
            assertEquals("at $now", finished, rest.isFinished(now))
        }
        assertEquals(70_000L, rest.endsAtMs)
        assertEquals(10_000L, rest.startedAtMs)
        assertEquals(60_000L, rest.durationMs)
    }

    @Test
    fun happy_the_progress_grows_from_nothing_at_the_start_to_all_at_the_end() {
        val table = listOf(10_000L to 0f, 25_000L to 0.25f, 40_000L to 0.5f, 70_000L to 1f, 99_000L to 1f)
        for ((now, fraction) in table) assertEquals("at $now", fraction, rest.elapsedFraction(now), 0.0001f)
    }

    @Test
    fun edge_a_one_second_timer_ends_one_second_after_it_starts() {
        val short = Timer.start("Hold", seconds = 1, nowMs = 0L, bootCount = null)

        assertEquals(1_000L, short.remainingMs(0L))
        assertFalse(short.isFinished(999L))
        assertTrue(short.isFinished(1_000L))
    }

    @Test
    fun edge_a_time_before_the_start_shows_the_whole_duration_never_more() {
        assertEquals(60_000L, rest.remainingMs(0L))
        assertEquals(0f, rest.elapsedFraction(0L), 0f)
    }

    @Test
    fun sad_a_timer_outside_one_second_to_one_hour_or_without_a_label_cannot_be_made() {
        val attempts =
            listOf<() -> Timer>(
                { Timer.start("Rest", 0, 0L, 1) },
                { Timer.start("Rest", -1, 0L, 1) },
                { Timer.start("Rest", 3601, 0L, 1) },
                { Timer.start("", 60, 0L, 1) },
            )
        attempts.forEachIndexed { index, make ->
            assertTrue("attempt $index", runCatching(make).exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(3_600_000L, Timer.start("Long", 3600, 0L, 1).durationMs)
    }

    @Test
    fun edge_the_longest_timer_is_the_longest_a_plan_may_hold() {
        // Not linked in the code (domain.timer does not depend on domain.plan): a plan's longer timer
        // would make its Start button throw.
        assertEquals(SchemaLimits.MAX_TIMER_SECONDS, Timer.MAX_SECONDS)
    }

    @Test
    fun raging_a_timer_that_would_have_started_before_boot_cannot_be_made() {
        val failure = runCatching { Timer("Rest", seconds = 60, endsAtMs = 59_999L, bootCount = 1) }.exceptionOrNull()

        assertTrue("$failure", failure is IllegalArgumentException)
        assertEquals(0L, Timer("Rest", 60, 60_000L, 1).startedAtMs)
    }

    @Test
    fun happy_on_start_a_running_timer_resumes_an_ended_one_is_cleared_and_none_is_none() {
        assertEquals(StoredTimerFate.None, TimerRules.onStart(null, 50_000L, 7))
        assertEquals(StoredTimerFate.Resume(rest), TimerRules.onStart(rest, 10_000L, 7))
        assertEquals(StoredTimerFate.Resume(rest), TimerRules.onStart(rest, 69_999L, 7))
        assertEquals(StoredTimerFate.Ended, TimerRules.onStart(rest, 70_000L, 7))
        assertEquals(StoredTimerFate.Ended, TimerRules.onStart(rest, Long.MAX_VALUE, 7))
    }

    @Test
    fun sad_a_timer_started_before_a_reboot_is_discarded() {
        // The boot count changed: whatever the elapsed time says, it is from an earlier boot.
        assertEquals(StoredTimerFate.EarlierBoot, TimerRules.onStart(rest, 40_000L, 8))
        // A count that could be read then and not now, or the other way round, is not the same boot.
        assertEquals(StoredTimerFate.EarlierBoot, TimerRules.onStart(rest, 40_000L, null))
        assertEquals(
            StoredTimerFate.EarlierBoot,
            TimerRules.onStart(rest.copy(bootCount = null), 40_000L, 7),
        )
    }

    @Test
    fun corner_a_reboot_the_boot_count_cannot_tell_is_seen_by_the_elapsed_time_starting_again() {
        // No count either time; the elapsed time is lower than when the timer started.
        val unknown = rest.copy(bootCount = null)

        assertEquals(StoredTimerFate.EarlierBoot, TimerRules.onStart(unknown, 9_999L, null))
        assertEquals(StoredTimerFate.Resume(unknown), TimerRules.onStart(unknown, 10_000L, null))
    }

    @Test
    fun raging_a_stored_end_far_in_the_future_never_shows_a_timer_nobody_started() {
        val far = Timer("Rest", seconds = 60, endsAtMs = Long.MAX_VALUE, bootCount = 7)

        assertEquals(StoredTimerFate.EarlierBoot, TimerRules.onStart(far, 40_000L, 7))
        assertEquals(60_000L, far.remainingMs(40_000L))
    }
}
