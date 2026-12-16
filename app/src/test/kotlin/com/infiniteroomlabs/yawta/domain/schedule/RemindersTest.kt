package com.infiniteroomlabs.yawta.domain.schedule

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.Weekday
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.num
import com.infiniteroomlabs.yawta.domain.plan.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The next reminder and the lead (spec F-15, F-13), table-driven, on fixed clocks and zones. */
class RemindersTest {
    /**
     * A plan whose week maps every weekday to the day type `day` with a session at [start] (none
     * when null), and the plan's own lead [lead] (none when null).
     */
    private fun everyDay(
        start: String?,
        lead: Int? = null,
    ): Plan = PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.everyDay(start, lead = lead)))

    /** A plan in which only [weekday] has a session, at [start], with the label "Only"; the other days rest. */
    private fun onlyOn(
        weekday: Weekday,
        start: String,
        lead: Int? = null,
    ): Plan {
        var json: JsonElement = PlanFixtures.minimal()
        json = json.edit("/dayTypes/only", dayType("Only", "The one session.", start))
        json = json.edit("/week/${weekday.key}", str("only"))
        if (lead != null) json = json.edit("/reminderLeadMinutes", num(lead))
        return PlanFixtures.planOf(PlanFixtures.parse(json))
    }

    private fun session(start: String): JsonObject = buildJsonObject { put("start", start) }

    private fun dayType(
        label: String,
        summary: String,
        start: String,
    ): JsonObject =
        buildJsonObject {
            put("label", label)
            put("summary", summary)
            put("blocks", buildJsonArray { add(str("main")) })
            put("session", session(start))
        }

    private fun clock(
        local: String,
        zone: String,
    ): Clock {
        val id = ZoneId.of(zone)
        return Clock.fixed(LocalDateTime.parse(local).atZone(id).toInstant(), id)
    }

    private fun utc(instant: String): Clock = Clock.fixed(Instant.parse(instant), ZoneId.of("UTC"))

    /**
     * One row of a table: [plan] with the user's [chosen] lead at [now]; the next reminder is due at
     * the instant [at] (null: none) and describes the session on [date].
     */
    private data class Row(
        val name: String,
        val plan: Plan,
        val chosen: Int?,
        val now: Clock,
        val at: String?,
        val date: String? = null,
    )

    /** Checks every row and fails once, naming every row that did not hold. */
    private fun assertNext(rows: List<Row>) {
        val failures =
            rows.mapNotNull { row ->
                val next = Reminders.next(row.plan, row.chosen, row.now)
                val expected = row.at?.let(Instant::parse)
                val dateOk = row.date == null || next?.date == LocalDate.parse(row.date)
                if (next?.at == expected && dateOk) null else "${row.name}: got ${next?.at} on ${next?.date}"
            }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun happy_the_next_reminder_is_today_before_start_minus_lead_and_tomorrow_after_it() {
        val plan = everyDay("18:00")
        val today = "2026-12-16T17:30:00Z"
        val tomorrow = "2026-12-17T17:30:00Z"
        assertNext(
            listOf(
                Row("before", plan, 30, utc("2026-12-16T12:00:00Z"), today, "2026-12-16"),
                Row("a minute before", plan, 30, utc("2026-12-16T17:29:00Z"), today, "2026-12-16"),
                Row("after it", plan, 30, utc("2026-12-16T17:45:00Z"), tomorrow, "2026-12-17"),
                Row("after the session", plan, 30, utc("2026-12-16T19:00:00Z"), tomorrow, "2026-12-17"),
            ),
        )
    }

    @Test
    fun happy_the_sample_plan_reminds_on_its_five_session_days_with_its_own_lead() {
        val sample = PlanFixtures.samplePlan
        val berlin = ZoneId.of("Europe/Berlin")
        // 2026-12-18 is a Friday (Lift); Saturday and Sunday rest; Monday lifts again.
        val friday = Reminders.next(sample, null, clock("2026-12-18T09:00", "Europe/Berlin"))
        val weekend = Reminders.next(sample, null, clock("2026-12-18T17:31", "Europe/Berlin"))

        assertNotNull(friday)
        assertEquals(LocalDate.of(2026, 12, 18), friday!!.date)
        assertEquals("Lift", friday.dayType.label)
        assertEquals(LocalTime.of(18, 0), friday.start)
        assertEquals(LocalDateTime.of(2026, 12, 18, 17, 30), friday.at.atZone(berlin).toLocalDateTime())
        assertTrue(friday.dayType.summary.startsWith("Strength circuit, then a 10-minute easy walk."))
        assertEquals(LocalDate.of(2026, 12, 21), weekend!!.date)
        assertEquals("Lift", weekend.dayType.label)
    }

    @Test
    fun edge_lead_zero_now_exactly_at_a_reminder_and_one_day_type_on_all_seven_days() {
        val plan = everyDay("07:15")
        val start = "2026-12-16T07:15:00Z"
        assertNext(
            listOf(
                Row("lead 0 is the start", plan, 0, utc("2026-12-16T06:00:00Z"), start),
                Row("exactly at it: the next day's", plan, 0, utc(start), "2026-12-17T07:15:00Z"),
                Row("a nanosecond before it", plan, 0, utc("2026-12-16T07:14:59.999999999Z"), start),
                Row("lead 60, before it", plan, 60, utc("2026-12-16T06:00:00Z"), "2026-12-16T06:15:00Z"),
                Row("lead 60, after it", plan, 60, utc("2026-12-16T06:30:00Z"), "2026-12-17T06:15:00Z", "2026-12-17"),
            ),
        )
        val exactly = Reminders.latest(plan, 0, utc("2026-12-16T07:15:00Z"))
        assertEquals("the reminder due exactly now is the latest", Instant.parse("2026-12-16T07:15:00Z"), exactly?.at)
        // Every one of the next seven days, one after the other.
        var now = utc("2026-12-16T08:00:00Z")
        val dates =
            (1..7).map {
                val next = Reminders.next(plan, 15, now)!!
                now = Clock.fixed(next.at, now.zone)
                next.date
            }
        assertEquals((17..23).map { LocalDate.of(2026, 12, it) }, dates)
    }

    @Test
    fun edge_a_session_at_midnight_with_a_lead_falls_on_the_day_before_and_describes_its_own_day() {
        // 2026-12-16 is a Wednesday.
        val plan = onlyOn(Weekday.WEDNESDAY, "00:00")

        val next = Reminders.next(plan, 30, utc("2026-12-15T12:00:00Z"))!!

        assertEquals(Instant.parse("2026-12-15T23:30:00Z"), next.at)
        assertEquals(LocalDate.of(2026, 12, 16), next.date)
        assertEquals("Only", next.dayType.label)
        assertEquals(LocalTime.MIDNIGHT, next.start)
        assertEquals(Instant.parse("2026-12-16T00:00:00Z"), next.startsAt)
        assertEquals(
            "after it, the next is a week later",
            Instant.parse("2026-12-22T23:30:00Z"),
            Reminders.next(plan, 30, utc("2026-12-15T23:31:00Z"))?.at,
        )
    }

    @Test
    fun edge_the_year_end_and_the_twenty_ninth_of_february() {
        assertNext(
            listOf(
                Row("over the year end", everyDay("00:00"), 15, utc("2026-12-31T23:40:00Z"), Y1, "2027-01-01"),
                Row("into the new year", everyDay("00:10"), 0, utc("2026-12-31T23:59:59Z"), Y2, "2027-01-01"),
                Row("onto the leap day", everyDay("06:00"), 60, utc("2028-02-28T20:00:00Z"), L1, "2028-02-29"),
                Row("off the leap day", everyDay("00:30"), 60, utc("2028-02-29T23:00:00Z"), L2, "2028-03-01"),
                Row(
                    "a leap day session a week ahead",
                    onlyOn(Weekday.TUESDAY, "08:00"),
                    0,
                    utc("2028-02-23T09:00:00Z"),
                    "2028-02-29T08:00:00Z",
                    "2028-02-29",
                ),
            ),
        )
    }

    @Test
    fun edge_a_start_time_a_daylight_saving_change_skips_or_repeats_gives_exactly_one_reminder() {
        val newYork = ZoneId.of("America/New_York")
        // The test checks its own premise: on 2019-03-10 02:30 does not exist, on 2019-11-03 01:30 twice.
        assertTrue(newYork.rules.getValidOffsets(LocalDateTime.of(2019, 3, 10, 2, 30)).isEmpty())
        assertEquals(2, newYork.rules.getValidOffsets(LocalDateTime.of(2019, 11, 3, 1, 30)).size)
        val gap = everyDay("02:30")
        val overlap = everyDay("01:30")

        // The skipped 02:30 moves later by the gap: 03:30 EDT, 07:30Z.
        val springDay = LocalDate.of(2019, 3, 10)
        val skipped = Reminders.on(gap, 0, springDay, newYork)!!
        assertEquals(Instant.parse("2019-03-10T07:30:00Z"), skipped.startsAt)
        val fromTheEveningBefore = Reminders.next(gap, 0, clock("2019-03-09T22:00", "America/New_York"))
        assertEquals(Instant.parse("2019-03-10T07:30:00Z"), fromTheEveningBefore?.at)
        // With a lead: 30 real minutes before 03:30 EDT is 07:00Z (03:00 EDT).
        assertEquals(Instant.parse("2019-03-10T07:00:00Z"), Reminders.on(gap, 30, springDay, newYork)!!.at)
        // A lead across the gap: 30 real minutes before 03:15 EDT (07:15Z) is 06:45Z, 01:45 EST. On
        // the local clock 03:15 minus 30 is 02:45, which does not exist and would move to 03:45, after
        // the start.
        val acrossTheGap = Reminders.on(everyDay("03:15"), 30, springDay, newYork)!!
        assertEquals(Instant.parse("2019-03-10T06:45:00Z"), acrossTheGap.at)
        assertTrue(acrossTheGap.at < acrossTheGap.startsAt)

        // The repeated 01:30 takes the earlier offset (EDT): one reminder, at 05:00Z with a 30 minute lead.
        val repeated = Reminders.on(overlap, 30, LocalDate.of(2019, 11, 3), newYork)!!
        assertEquals(Instant.parse("2019-11-03T05:30:00Z"), repeated.startsAt)
        assertEquals(Instant.parse("2019-11-03T05:00:00Z"), repeated.at)
        // Just after it, while 01:30 EST is still ahead on the clock, the next one is the next day's.
        val after = Reminders.next(overlap, 30, Clock.fixed(Instant.parse("2019-11-03T05:01:00Z"), newYork))!!
        assertEquals(LocalDate.of(2019, 11, 4), after.date)
        assertEquals(Instant.parse("2019-11-04T06:00:00Z"), after.at)
        // Never none: the day of each change has its reminder, the dates around them too.
        val dates = (8..12).map { LocalDate.of(2019, 3, it) } + (1..5).map { LocalDate.of(2019, 11, it) }
        dates.forEach { date ->
            assertNotNull("$date", Reminders.on(gap, 15, date, newYork))
            assertNotNull("$date", Reminders.on(overlap, 15, date, newYork))
        }
    }

    @Test
    fun corner_a_daylight_saving_change_together_with_a_lead_that_crosses_midnight() {
        // Havana changes at midnight: on 2019-03-10 00:00 to 00:59 is skipped, on 2019-11-03 it repeats.
        val havana = ZoneId.of("America/Havana")
        assertTrue(havana.rules.getValidOffsets(LocalDateTime.of(2019, 3, 10, 0, 20)).isEmpty())
        assertEquals(2, havana.rules.getValidOffsets(LocalDateTime.of(2019, 11, 3, 0, 30)).size)

        // 00:20 does not exist on 2019-03-10; it starts at 01:20 CDT (05:20Z), and 60 minutes before
        // that is 23:20 CST of the day before.
        val spring = Reminders.next(everyDay("00:20"), 60, clock("2019-03-09T12:00", "America/Havana"))!!
        assertEquals(LocalDate.of(2019, 3, 10), spring.date)
        assertEquals(Instant.parse("2019-03-10T05:20:00Z"), spring.startsAt)
        assertEquals(Instant.parse("2019-03-10T04:20:00Z"), spring.at)
        assertEquals(LocalDateTime.of(2019, 3, 9, 23, 20), spring.at.atZone(havana).toLocalDateTime())

        // 00:30 occurs twice on 2019-11-03; the first (CDT, 04:30Z) counts, 60 minutes before it is
        // 23:30 CDT of the day before; after it, the next is a day later, not the second 00:30.
        val autumnPlan = everyDay("00:30")
        val autumn = Reminders.next(autumnPlan, 60, clock("2019-11-02T12:00", "America/Havana"))!!
        assertEquals(LocalDate.of(2019, 11, 3), autumn.date)
        assertEquals(Instant.parse("2019-11-03T03:30:00Z"), autumn.at)
        val following = Reminders.next(autumnPlan, 60, Clock.fixed(Instant.parse("2019-11-03T04:00:00Z"), havana))!!
        assertEquals(LocalDate.of(2019, 11, 4), following.date)
    }

    @Test
    fun corner_a_start_that_a_gap_moves_past_midnight_is_still_found_on_the_day_after() {
        // On Saturday 2024-03-30 Nuuk went from 23:00 to 00:00: the last hour of that day is skipped.
        val nuuk = ZoneId.of("America/Nuuk")
        val gap = LocalDateTime.of(2024, 3, 30, 23, 30)
        assertTrue("the premise: 23:30 does not exist that day", nuuk.rules.getValidOffsets(gap).isEmpty())
        val plan = everyDay("23:30")
        // It starts at 00:30 on Sunday the 31st; ten past midnight is before it.
        val now = LocalDateTime.of(2024, 3, 31, 0, 10).atZone(nuuk).toInstant()

        val next = Reminders.next(plan, 0, Clock.fixed(now, nuuk))!!

        assertEquals(LocalDate.of(2024, 3, 30), next.date)
        assertEquals(Duration.ofMinutes(20), Duration.between(now, next.at))
    }

    @Test
    fun sad_a_plan_without_any_session_in_its_week_has_no_reminder() {
        val none = everyDay(null)
        // A day type with a session that no weekday names never happens.
        val unusedDayType = PlanFixtures.minimal().edit("/dayTypes/unused", dayType("Unused", "Never.", "18:00"))
        val unused = PlanFixtures.planOf(PlanFixtures.parse(unusedDayType))

        for (plan in listOf(none, unused)) {
            assertFalse(Reminders.hasSession(plan))
            assertNull(Reminders.next(plan, 30, utc("2026-12-16T12:00:00Z")))
            assertNull(Reminders.latest(plan, 30, utc("2026-12-16T12:00:00Z")))
        }
        assertTrue(Reminders.hasSession(PlanFixtures.samplePlan))
    }

    @Test
    fun happy_the_lead_is_the_users_else_the_plans_else_thirty_minutes() {
        assertEquals(15, Reminders.leadMinutes(15, everyDay("18:00", lead = 45)))
        assertEquals(0, Reminders.leadMinutes(0, everyDay("18:00", lead = 45)))
        assertEquals(45, Reminders.leadMinutes(null, everyDay("18:00", lead = 45)))
        assertEquals(30, Reminders.leadMinutes(null, everyDay("18:00")))
        assertEquals(listOf(0, 15, 30, 45, 60), Reminders.LEADS)
    }

    @Test
    fun raging_a_stored_or_plan_lead_outside_the_list_is_not_used() {
        val planLead45 = everyDay("18:00", lead = 45)
        val hostile = listOf(-15, -1, 1, 14, 20, 59, 61, 90, 1440, Int.MAX_VALUE, Int.MIN_VALUE)
        hostile.forEach { assertEquals("chosen $it", 45, Reminders.leadMinutes(it, planLead45)) }
        // The parser refuses such a plan; a hand-made model with one falls back to 30.
        hostile.forEach {
            assertEquals("plan $it", 30, Reminders.leadMinutes(null, planLead45.copy(reminderLeadMinutes = it)))
        }
        val reminder = Reminders.next(everyDay("18:00"), Int.MIN_VALUE, utc("2026-12-16T12:00:00Z"))
        assertEquals(Instant.parse("2026-12-16T17:30:00Z"), reminder?.at)
    }

    @Test
    fun sad_a_late_reminder_is_timely_until_fifteen_minutes_into_its_session_and_never_on_a_later_day() {
        val plan = everyDay("18:00")
        val due = Reminders.on(plan, 30, LocalDate.of(2026, 12, 16), ZoneId.of("UTC"))!!

        assertTrue("on time", Reminders.isTimely(due, Instant.parse("2026-12-16T17:30:00Z")))
        assertTrue("the session started", Reminders.isTimely(due, Instant.parse("2026-12-16T18:14:59Z")))
        assertFalse("well into the session", Reminders.isTimely(due, Instant.parse("2026-12-16T18:15:00Z")))
        assertFalse("the day is over", Reminders.isTimely(due, Instant.parse("2026-12-17T00:00:00Z")))
        assertEquals(
            "an alarm an hour late is for that reminder",
            due,
            Reminders.latest(plan, 30, utc("2026-12-16T18:30:00Z")),
        )
        assertEquals(
            "an alarm a day late is for the next day's",
            LocalDate.of(2026, 12, 17),
            Reminders.latest(plan, 30, utc("2026-12-17T17:31:00Z"))?.date,
        )
    }

    @Test
    fun raging_over_two_weeks_across_daylight_saving_changes_next_is_after_now_latest_not_and_none_lies_between() {
        // Every 17 minutes from 2019-10-28 to 2019-11-11 in three zones, two of them with a change.
        val plans =
            listOf(everyDay("00:20"), everyDay("01:30"), onlyOn(Weekday.SUNDAY, "02:00"), PlanFixtures.samplePlan)
        val zones = listOf("America/New_York", "America/Havana", "Australia/Lord_Howe").map(ZoneId::of)
        val from = Instant.parse("2019-10-28T00:00:00Z")
        var checked = 0
        for (plan in plans) {
            for (zone in zones) {
                checked += listOf(0, 30, 60).sumOf { lead -> checkEvery17Minutes(plan, lead, zone, from) }
            }
        }
        assertTrue(checked > 10_000)
    }

    /** Checks next and latest every 17 minutes for 14 days from [from]; returns how many moments it checked. */
    private fun checkEvery17Minutes(
        plan: Plan,
        lead: Int,
        zone: ZoneId,
        from: Instant,
    ): Int {
        var checked = 0
        var now = from
        while (now < from.plus(Duration.ofDays(14))) {
            val clock = Clock.fixed(now, zone)
            val next = Reminders.next(plan, lead, clock)!!
            val latest = Reminders.latest(plan, lead, clock)!!
            assertTrue("$zone $now", next.at > now)
            assertTrue("$zone $now", latest.at <= now)
            // Every reminder around now: none lies between now and next, none between latest and now.
            val today = now.atZone(zone).toLocalDate()
            val all = (-9L..9L).mapNotNull { Reminders.on(plan, lead, today.plusDays(it), zone) }
            assertEquals("$zone $now", next.at, all.filter { it.at > now }.minOf { it.at })
            assertEquals("$zone $now", latest.at, all.filter { it.at <= now }.maxOf { it.at })
            now = now.plus(Duration.ofMinutes(17))
            checked++
        }
        return checked
    }

    private companion object {
        // The instants of the year end and leap day rows.
        const val Y1 = "2026-12-31T23:45:00Z"
        const val Y2 = "2027-01-01T00:10:00Z"
        const val L1 = "2028-02-29T05:00:00Z"
        const val L2 = "2028-02-29T23:30:00Z"
    }
}
