package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.plan.edit
import com.infiniteroomlabs.yawta.domain.plan.str
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The chain of reminders (spec F-15): one for each session day, whatever comes between a reminder's
 * time and its alarm, and never a second one for a session the user was already told about. Each
 * step runs in a scheduler of its own, as in a process of its own, over the same stores, alarm, and
 * notification; an alarm that goes off is gone, as the alarm manager's is.
 */
class ReminderChainTest {
    private val settings = FakeSettingsStore()
    private val alarm = FakeReminderAlarm()
    private val notices = FakeReminderNotices()
    private var plan: Plan = planOf("18:00")
    private var zone: ZoneId = ZoneOffset.UTC
    private var now: Instant = at("2026-12-16T09:00")

    /** A plan with a session at [start]: every day, or only on Wednesdays with [weekly]. */
    private fun planOf(
        start: String,
        label: String = "Lift",
        weekly: Boolean = false,
    ): Plan {
        var json: JsonElement = PlanFixtures.minimal()
        val session = buildJsonObject { put("start", start) }
        // With [weekly] the other days keep the minimal plan's day type, which has no session.
        val type = if (weekly) "lift" else "day"
        if (weekly) {
            json =
                json.edit(
                    "/dayTypes/lift",
                    PlanFixtures
                        .minimal()
                        .getValue("dayTypes")
                        .jsonObject
                        .getValue("day"),
                )
            json = json.edit("/week/wednesday", str("lift"))
        }
        json = json.edit("/dayTypes/$type/label", str(label)).edit("/dayTypes/$type/session", session)
        return PlanFixtures.planOf(PlanFixtures.parse(json))
    }

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private fun step(work: suspend ReminderScheduler.() -> Unit) =
        runBlocking {
            ReminderScheduler({ plan }, settings, alarm, notices, { Clock.fixed(now, zone) }, this).work()
        }

    /** Any trigger but the alarm, at [local]. */
    private fun syncAt(local: String) {
        now = at(local)
        step { syncNow() }
    }

    /** The alarm goes off at [local]; it is gone from the alarm manager before the app hears of it. */
    private fun alarmAt(local: String) {
        now = at(local)
        alarm.cancel()
        step { onAlarm() }
    }

    private fun turn(on: Boolean) = runBlocking { settings.setReminders(on) }

    private fun lead(minutes: Int) = runBlocking { settings.setReminderLead(minutes) }

    private val dates: List<LocalDate> get() = notices.posted.map { it.date }

    private fun day(of: Int): LocalDate = LocalDate.of(2026, 12, of)

    /** Reminders on since the morning of 2026-12-16 (a Wednesday), with a 30 minute lead. */
    private fun onSinceTheMorning() {
        lead(30)
        turn(true)
        syncAt("2026-12-16T09:00")
    }

    @Test
    fun corner_a_trigger_between_a_reminders_time_and_its_alarm_does_not_lose_it() {
        onSinceTheMorning()

        syncAt("2026-12-16T17:31")

        assertEquals(listOf(day(16)), dates)
        assertEquals(at("2026-12-17T17:30").toEpochMilli(), alarm.at)
        // The alarm that was on its way arrives after all: no second one.
        notices.cancel()
        step { onAlarm() }
        assertEquals(listOf(day(16)), dates)
    }

    @Test
    fun sad_a_phone_off_across_the_reminder_and_on_again_before_the_session_still_reminds() {
        onSinceTheMorning()
        alarm.cancel()

        syncAt("2026-12-16T17:35")

        assertEquals(listOf(day(16)), dates)
    }

    @Test
    fun sad_a_phone_on_again_well_into_the_session_reminds_of_nothing() {
        onSinceTheMorning()
        alarm.cancel()

        syncAt("2026-12-16T18:15")

        assertTrue(dates.isEmpty())
        assertEquals("the step ran", at("2026-12-17T17:30").toEpochMilli(), alarm.at)
    }

    @Test
    fun corner_a_shorter_lead_after_a_dismissed_reminder_brings_no_second_one() {
        onSinceTheMorning()
        alarmAt("2026-12-16T17:30")
        notices.cancel()

        lead(15)
        syncAt("2026-12-16T17:35")
        alarmAt("2026-12-16T17:45")

        assertEquals(listOf(day(16)), dates)
        alarmAt("2026-12-17T17:45")
        assertEquals("the next day's comes", listOf(day(16), day(17)), dates)
    }

    @Test
    fun corner_a_longer_lead_inside_its_own_time_still_reminds_of_todays_session() {
        onSinceTheMorning()
        lead(15)
        syncAt("2026-12-16T10:00")

        lead(60)
        syncAt("2026-12-16T17:20")

        assertEquals(listOf(day(16)), dates)
    }

    @Test
    fun happy_turning_reminders_on_inside_the_lead_posts_nothing_at_once_and_the_next_day_comes() {
        lead(30)
        turn(true)
        syncAt("2026-12-16T17:40")
        syncAt("2026-12-16T17:41")
        assertTrue(dates.isEmpty())

        alarmAt("2026-12-17T17:30")
        assertEquals(listOf(day(17)), dates)
    }

    @Test
    fun corner_reminders_off_and_on_again_do_not_repeat_a_dismissed_reminder() {
        onSinceTheMorning()
        alarmAt("2026-12-16T17:30")
        notices.cancel()

        turn(false)
        syncAt("2026-12-16T17:32")
        assertNull(alarm.at)
        turn(true)
        syncAt("2026-12-16T17:33")
        syncAt("2026-12-16T17:34")

        assertEquals(listOf(day(16)), dates)
        assertEquals(at("2026-12-17T17:30").toEpochMilli(), alarm.at)
    }

    @Test
    fun corner_the_same_plan_imported_again_does_not_repeat_a_dismissed_reminder() {
        onSinceTheMorning()
        alarmAt("2026-12-16T17:30")
        notices.cancel()

        plan = planOf("18:00")
        syncAt("2026-12-16T17:33")

        assertEquals(listOf(day(16)), dates)
    }

    @Test
    fun raging_a_clock_set_a_week_forward_and_back_loses_no_later_reminder() {
        // One session a week: the week ahead is the very next one.
        plan = planOf("18:00", weekly = true)
        onSinceTheMorning()
        alarmAt("2026-12-16T17:30")
        notices.cancel()
        syncAt("2026-12-23T17:35")

        syncAt("2026-12-16T19:00")
        assertNull("a reminder of a session a week ahead does not stay", notices.shown)
        val before = dates.size
        alarmAt("2026-12-23T17:30")

        assertEquals("the week's own reminder", listOf(day(23)), dates.drop(before))
        assertEquals(at("2026-12-30T17:30").toEpochMilli(), alarm.at)
        notices.cancel()
        alarmAt("2026-12-30T17:30")
        assertEquals(day(30), dates.last())
    }

    @Test
    fun raging_a_clock_set_years_forward_and_back_loses_no_later_reminder() {
        onSinceTheMorning()
        syncAt("2031-01-01T17:35")
        notices.cancel()

        syncAt("2026-12-16T12:00")
        alarmAt("2026-12-16T17:30")
        alarmAt("2026-12-17T17:30")

        assertEquals(listOf(day(16), day(17)), dates.takeLast(2))
    }

    @Test
    fun raging_a_time_zone_there_and_back_loses_no_reminder_at_home() {
        plan = planOf("18:00", weekly = true)
        zone = ZoneId.of("America/New_York")
        lead(30)
        turn(true)
        syncAt("2026-12-15T12:00")
        // Kiritimati is 19 hours ahead: late on Tuesday in New York it is Wednesday evening there.
        now = at("2026-12-15T23:35")
        zone = ZoneId.of("Pacific/Kiritimati")
        step { syncNow() }
        assertEquals("it is 18:35 on the 16th there: too late to remind", 0, dates.size)
        now = LocalDateTime.parse("2026-12-15T22:40").atZone(ZoneId.of("America/New_York")).toInstant()
        step { syncNow() }
        assertEquals("17:40 on the 16th there", listOf(day(16)), dates)
        notices.cancel()

        zone = ZoneId.of("America/New_York")
        step { syncNow() }
        alarmAt("2026-12-16T17:30")

        assertEquals("the session at home has its own", listOf(day(16), day(16)), dates)
    }

    @Test
    fun raging_a_stored_last_reminder_at_either_end_of_the_calendar_keeps_no_reminder_away() {
        lead(30)
        turn(true)
        // A restored or hand-made file may hold any date the store reads; the far ends meet the
        // zones that push them furthest past the timeline's own ends.
        val ends =
            listOf(
                Triple(ZoneId.of("Pacific/Pago_Pago"), LocalDate.MAX, LocalTime.MAX),
                Triple(ZoneId.of("Pacific/Kiritimati"), LocalDate.MIN, LocalTime.MIN),
            )
        for ((index, end) in ends.withIndex()) {
            zone = end.first
            runBlocking { settings.setLastReminder(ReminderId(end.second, end.third, "Lift")) }
            alarmAt("2026-12-${16 + index}T17:30")
        }

        assertEquals(listOf(day(16), day(17)), dates)
        assertEquals("the chain goes on", at("2026-12-18T17:30").toEpochMilli(), alarm.at)
    }

    @Test
    fun sad_a_store_that_cannot_be_written_posts_once_in_a_process_and_again_only_in_the_next() {
        onSinceTheMorning()
        settings.failing = true
        now = at("2026-12-16T17:31")

        step {
            syncNow()
            notices.cancel()
            repeat(THOUSAND) { syncNow() }
        }
        assertEquals(listOf(day(16)), dates)
        step { syncNow() }

        assertEquals("known limit: a later process does not know", 2, dates.size)
        assertEquals("the chain goes on", at("2026-12-17T17:30").toEpochMilli(), alarm.at)
    }

    @Test
    fun raging_triggers_by_the_thousand_around_a_reminder_post_it_once() {
        onSinceTheMorning()
        now = at("2026-12-16T17:30")

        step {
            repeat(THOUSAND) {
                sync()
                onAlarm()
            }
        }
        notices.cancel()
        step { repeat(THOUSAND) { sync() } }

        assertEquals(listOf(day(16)), dates)
    }

    @Test
    fun sad_a_post_the_platform_refuses_does_not_end_the_chain() {
        onSinceTheMorning()
        val refusing = RefusingNotices(notices)
        now = at("2026-12-16T17:30")
        alarm.cancel()

        runBlocking {
            ReminderScheduler({ plan }, settings, alarm, refusing, { Clock.fixed(now, zone) }, this).onAlarm()
        }

        assertEquals("the post was tried", 1, refusing.tries)
        assertEquals(at("2026-12-17T17:30").toEpochMilli(), alarm.at)
    }

    @Test
    fun corner_a_stale_reminder_the_system_still_reports_does_not_take_the_new_one_with_it() {
        onSinceTheMorning()
        // Yesterday's, under another label, left by a process that died before it could remove it.
        val old = planOf("18:00", label = "Old")
        val lagging = LaggingNotices(notices)
        notices.shown = Reminders.on(old, 30, day(15), zone)
        now = at("2026-12-16T17:30")
        alarm.cancel()

        runBlocking {
            ReminderScheduler({ plan }, settings, alarm, lagging, { Clock.fixed(now, zone) }, this).onAlarm()
        }

        assertEquals(day(16), notices.shown?.date)
        assertEquals("Lift", notices.shown?.dayType?.label)
    }

    @Test
    fun sad_a_reminder_well_past_its_session_goes_with_the_next_trigger_and_not_before() {
        onSinceTheMorning()
        alarmAt("2026-12-16T17:30")

        syncAt("2026-12-16T18:14")
        assertEquals("the session has just begun", day(16), notices.shown?.date)
        syncAt("2026-12-16T18:16")

        assertNull(notices.shown)
        assertEquals(listOf(day(16)), dates)
    }

    /** A notification manager that refuses every post, as it may one it cannot draw. */
    private class RefusingNotices(
        private val inner: ReminderNotices,
    ) : ReminderNotices by inner {
        var tries = 0

        override fun show(reminder: Reminder) {
            tries++
            throw IllegalArgumentException("refused")
        }
    }

    /** A notification manager whose reads still show what was there before the last post. */
    private class LaggingNotices(
        private val inner: FakeReminderNotices,
    ) : ReminderNotices by inner {
        private var before: Reminder? = inner.shown
        private var posted = false

        private fun read(): Reminder? = if (posted) before else inner.shown

        override fun show(reminder: Reminder) {
            before = inner.shown
            posted = true
            inner.show(reminder)
        }

        override fun shownDate(): LocalDate? = read()?.date

        override fun shows(reminder: Reminder): Boolean =
            read()?.let { it.date == reminder.date && it.dayType == reminder.dayType } == true
    }

    private companion object {
        const val THOUSAND = 1000
    }
}
