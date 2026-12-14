package com.infiniteroomlabs.yawta.domain.schedule

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.PlanParser
import com.infiniteroomlabs.yawta.domain.plan.Weekday
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The week calendar, day resolution, and next session (spec F-02, F-03), on fixed clocks and zones. */
class ScheduleTest {
    private val sample = PlanFixtures.planOf(PlanParser.parse(PlanFixtures.sampleBytes))

    private fun today(
        instant: String,
        zone: String,
    ): LocalDate = Schedule.today(Clock.fixed(Instant.parse(instant), ZoneId.of(zone)))

    @Test
    fun happy_the_week_runs_monday_to_sunday_around_a_midweek_date() {
        val week = Week.containing(LocalDate.of(2026, 12, 16))

        assertEquals(LocalDate.of(2026, 12, 14), week.monday)
        assertEquals((14..20).map { LocalDate.of(2026, 12, it) }, week.days)
        assertEquals(DayOfWeek.entries.toList(), week.days.map { it.dayOfWeek })
    }

    @Test
    fun edge_monday_midnight_and_sunday_last_second_fall_in_the_right_week() {
        val utc = "UTC"
        val sundayLast = today("2026-12-20T23:59:59Z", utc)
        val mondayFirst = today("2026-12-21T00:00:00Z", utc)

        assertEquals(LocalDate.of(2026, 12, 14), Week.containing(sundayLast).monday)
        assertEquals(LocalDate.of(2026, 12, 21), Week.containing(mondayFirst).monday)
        assertTrue(sundayLast in Week.containing(LocalDate.of(2026, 12, 14)))
        assertFalse(mondayFirst in Week.containing(LocalDate.of(2026, 12, 14)))
    }

    @Test
    fun edge_a_week_spanning_the_year_end_and_a_leap_day() {
        val yearEnd = Week.containing(LocalDate.of(2026, 12, 31))
        val leap = Week.containing(LocalDate.of(2028, 2, 29))

        assertEquals(LocalDate.of(2026, 12, 28), yearEnd.monday)
        assertEquals(LocalDate.of(2027, 1, 3), yearEnd.days.last())
        assertEquals(LocalDate.of(2028, 2, 28), leap.monday)
        assertEquals(LocalDate.of(2028, 3, 5), leap.days.last())
    }

    @Test
    fun edge_the_daylight_saving_changes_keep_the_local_date_and_the_week() {
        val newYork = "America/New_York"
        // 2026-03-08: clocks jump from 02:00 to 03:00; 2026-11-01: 01:00 to 01:59 happen twice.
        val beforeJump = today("2026-03-08T06:59:59Z", newYork)
        val afterJump = today("2026-03-08T07:00:00Z", newYork)
        val lastSecond = today("2026-03-09T03:59:59Z", newYork)
        val nextMonday = today("2026-03-09T04:00:00Z", newYork)
        val firstRepeat = today("2026-11-01T05:30:00Z", newYork)
        val secondRepeat = today("2026-11-01T06:30:00Z", newYork)

        assertEquals(LocalDate.of(2026, 3, 8), beforeJump)
        assertEquals(LocalDate.of(2026, 3, 8), afterJump)
        assertEquals(LocalDate.of(2026, 3, 8), lastSecond)
        assertEquals(LocalDate.of(2026, 3, 9), nextMonday)
        assertEquals(Week.containing(beforeJump), Week.containing(lastSecond))
        assertEquals(LocalDate.of(2026, 3, 9), Week.containing(nextMonday).monday)
        assertEquals(LocalDate.of(2026, 11, 1), firstRepeat)
        assertEquals(firstRepeat, secondRepeat)
    }

    @Test
    fun edge_a_zone_change_moves_today_into_another_week() {
        val instant = "2026-12-14T09:30:00Z"
        val east = today(instant, "Pacific/Kiritimati")
        val west = today(instant, "Pacific/Pago_Pago")

        assertEquals(LocalDate.of(2026, 12, 14), east)
        assertEquals(LocalDate.of(2026, 12, 13), west)
        assertEquals(LocalDate.of(2026, 12, 14), Week.containing(east).monday)
        assertEquals(LocalDate.of(2026, 12, 7), Week.containing(west).monday)
    }

    @Test
    fun happy_a_day_resolves_to_its_day_type_blocks_and_items() {
        val wednesday = Schedule.day(sample, LocalDate.of(2026, 12, 16))
        val saturday = Schedule.day(sample, LocalDate.of(2026, 12, 19))

        assertEquals("strength", wednesday.dayType.key)
        assertEquals(listOf("strength-circuit", "cooldown-walk", "daily-mobility"), wednesday.blocks.map { it.id })
        assertEquals("goblet-squat", wednesday.items.first().id)
        assertEquals(8, wednesday.items.size)
        assertEquals("rest", saturday.dayType.key)
        assertTrue(saturday.items.isEmpty())
    }

    @Test
    fun happy_the_week_lists_the_plan_day_of_each_date() {
        val week = Schedule.week(sample, LocalDate.of(2026, 12, 17))

        assertEquals((14..20).map { LocalDate.of(2026, 12, it) }, week.map { it.date })
        assertEquals(listOf("Lift", "Walk", "Lift", "Walk", "Lift", "Rest", "Rest"), week.map { it.dayType.label })
    }

    @Test
    fun happy_a_day_with_items_names_its_first_item_next() {
        val line = Schedule.todayLine(sample, LocalDate.of(2026, 12, 15))

        assertEquals("walk-30", (line as TodayLine.NextUp).item.id)
    }

    @Test
    fun happy_a_day_without_items_names_the_next_session() {
        val saturday = Schedule.todayLine(sample, LocalDate.of(2026, 12, 19))
        val sunday = Schedule.nextSession(sample, LocalDate.of(2026, 12, 20))

        val monday = NextSession(LocalDate.of(2026, 12, 21), sample.dayTypes.getValue("strength"), LocalTime.of(18, 0))
        assertEquals(TodayLine.Upcoming(monday), saturday)
        assertEquals(LocalDate.of(2026, 12, 21), sunday?.date)
    }

    @Test
    fun edge_the_next_session_skips_today_and_may_be_a_week_ahead() {
        // Only Wednesday has a session: from a Wednesday the next one is the Wednesday after.
        val oneSession =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/dayTypes/strength/session", null)
                        .edit("/dayTypes/walk/session", null)
                        .edit("/dayTypes/rest/session", buildJsonObject { put("start", "07:30") })
                        .edit("/week/wednesday", str("rest"))
                        .edit("/week/saturday", str("walk"))
                        .edit("/week/sunday", str("walk")),
                ),
            )

        val fromWednesday = Schedule.nextSession(oneSession, LocalDate.of(2026, 12, 16))
        val fromSunday = Schedule.nextSession(oneSession, LocalDate.of(2026, 12, 20))

        assertEquals(listOf(Weekday.WEDNESDAY), Weekday.entries.filter { oneSession.dayTypeOn(it).session != null })
        assertEquals(LocalDate.of(2026, 12, 23), fromWednesday?.date)
        assertEquals(LocalTime.of(7, 30), fromWednesday?.start)
        assertEquals(LocalDate.of(2026, 12, 23), fromSunday?.date)
    }

    @Test
    fun edge_with_no_session_anywhere_a_day_without_items_has_no_line() {
        val noSessions =
            PlanFixtures.planOf(
                PlanFixtures.parse(
                    PlanFixtures
                        .sample()
                        .edit("/dayTypes/strength/session", null)
                        .edit("/dayTypes/walk/session", null),
                ),
            )

        assertNull(Schedule.nextSession(noSessions, LocalDate.of(2026, 12, 19)))
        assertEquals(TodayLine.Nothing, Schedule.todayLine(noSessions, LocalDate.of(2026, 12, 19)))
    }

    @Test
    fun corner_a_session_at_midnight_on_the_day_after_a_year_end_week() {
        val atMidnight = buildJsonObject { put("start", "00:00") }
        val edited = PlanFixtures.sample().edit("/dayTypes/strength/session", atMidnight)
        val midnight = PlanFixtures.planOf(PlanFixtures.parse(edited))

        // Sunday 2027-01-03 is a rest day; Monday 2027-01-04 starts at midnight.
        val next = Schedule.nextSession(midnight, LocalDate.of(2027, 1, 3))

        val strength = midnight.dayTypes.getValue("strength")
        assertEquals(NextSession(LocalDate.of(2027, 1, 4), strength, LocalTime.MIDNIGHT), next)
    }

    @Test
    fun sad_a_week_must_start_on_a_monday() {
        val error = runCatching { Week(LocalDate.of(2026, 12, 15)) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }
}
