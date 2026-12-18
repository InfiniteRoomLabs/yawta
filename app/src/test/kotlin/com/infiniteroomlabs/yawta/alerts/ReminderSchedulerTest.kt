package com.infiniteroomlabs.yawta.alerts

import com.infiniteroomlabs.yawta.data.ReminderSettings
import com.infiniteroomlabs.yawta.data.Settings
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.domain.schedule.Reminder
import com.infiniteroomlabs.yawta.domain.schedule.ReminderId
import com.infiniteroomlabs.yawta.domain.schedule.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The one place that keeps the reminder alarm and notification in step (spec F-15, section 7), with
 * fakes for the stores, the alarm, and the notification, on a clock the test sets. Each test that
 * ends with nothing shown or scheduled starts from what a dead process leaves behind (an alarm set,
 * a reminder shown), so the change itself proves that the trigger ran.
 */
class ReminderSchedulerTest {
    private val settings = FakeSettingsStore(Settings(reminders = ReminderSettings(enabled = true, leadMinutes = 30)))
    private val alarm = FakeReminderAlarm()
    private val notices = FakeReminderNotices()
    private var plan: Plan = everyDay("Lift", "18:00")
    private var now: Instant = Instant.parse("2026-12-16T12:00:00Z")
    private var zone: ZoneId = ZoneOffset.UTC

    private fun everyDay(
        label: String,
        start: String?,
        summary: String = "Every day.",
    ): Plan = PlanFixtures.planOf(PlanFixtures.parse(PlanFixtures.everyDay(start, label, summary)))

    private fun CoroutineScope.scheduler() =
        ReminderScheduler({ plan }, settings, alarm, notices, { Clock.fixed(now, zone) }, this)

    /** Runs [block] with a scheduler whose work runs in this test's scope; returns once all of it is done. */
    private fun withScheduler(block: suspend ReminderScheduler.() -> Unit) = runBlocking { scheduler().block() }

    private fun at(instant: String): Long = Instant.parse(instant).toEpochMilli()

    /** The reminder of [date] under the current plan, as a dead process would have left it shown. */
    private fun shownFor(date: String): Reminder =
        Reminders.on(plan, 30, LocalDate.parse(date), zone)!!.also { notices.shown = it }

    private fun reminders(change: (ReminderSettings) -> ReminderSettings) {
        settings.stored.value = settings.stored.value.copy(reminders = change(settings.stored.value.reminders))
    }

    @Test
    fun happy_with_reminders_on_the_one_alarm_is_the_next_reminder_and_triggers_twice_leave_one() {
        withScheduler {
            syncNow()
            sync()
            onAlarm()
        }

        assertEquals(at("2026-12-16T17:30:00Z"), alarm.at)
        assertTrue("nothing was due at noon", notices.posted.isEmpty())
    }

    @Test
    fun happy_the_alarm_shows_the_reminder_it_is_for_and_sets_the_next_one() {
        now = Instant.parse("2026-12-16T17:30:00.200Z")

        withScheduler { onAlarm() }

        val shown = notices.posted.single()
        assertEquals(LocalDate.of(2026, 12, 16), shown.date)
        assertEquals("Lift", shown.dayType.label)
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
        assertEquals(shown, notices.shown)
    }

    @Test
    fun sad_reminders_off_removes_an_alarm_and_a_reminder_a_dead_process_left() {
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        shownFor("2026-12-15")
        reminders { it.copy(enabled = false) }

        withScheduler { syncNow() }

        assertNull(alarm.at)
        assertNull(notices.shown)
    }

    @Test
    fun sad_reminders_off_never_read_the_plan() {
        var reads = 0
        val counting = { plan.also { reads++ } }
        val step: suspend CoroutineScope.() -> Unit = {
            ReminderScheduler(counting, settings, alarm, notices, { Clock.fixed(now, zone) }, this).syncNow()
        }
        reminders { it.copy(enabled = false) }
        runBlocking(block = step)
        assertEquals("the screen's own read waits for the same lock", 0, reads)

        reminders { it.copy(enabled = true) }
        runBlocking(block = step)
        assertEquals(1, reads)
    }

    @Test
    fun sad_without_the_permission_nothing_is_scheduled_or_shown_and_what_was_goes() {
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        shownFor("2026-12-15")
        notices.permittedNow = false
        now = Instant.parse("2026-12-16T17:30:00Z")

        withScheduler { onAlarm() }

        assertNull("the alarm a process left is removed", alarm.at)
        assertNull(notices.shown)
        assertTrue(notices.posted.isEmpty())
    }

    @Test
    fun sad_a_plan_without_a_session_leaves_nothing_next_and_removes_the_old_plans_reminder() {
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        shownFor("2026-12-16")
        plan = everyDay("Rest", start = null)

        withScheduler { syncNow() }

        assertNull(alarm.at)
        assertNull(notices.shown)
    }

    @Test
    fun corner_a_replaced_plan_removes_a_reminder_that_is_no_longer_true_and_keeps_one_that_still_is() {
        now = Instant.parse("2026-12-16T17:31:00Z")
        shownFor("2026-12-16")
        plan = everyDay("Walk", "18:00")

        withScheduler { syncNow() }

        assertNull("the label changed", notices.shown)
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)

        // The same plan imported again: the reminder that shows is still true and stays.
        val same = shownFor("2026-12-16")
        withScheduler { syncNow() }
        assertEquals(same, notices.shown)
        // A start that moved makes it untrue as well.
        plan = everyDay("Walk", "19:00")
        withScheduler { syncNow() }
        assertNull(notices.shown)
        assertEquals(at("2026-12-16T18:30:00Z"), alarm.at)
    }

    @Test
    fun raging_an_alarm_more_than_fifteen_minutes_into_its_session_shows_nothing_and_sets_the_next() {
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        now = Instant.parse("2026-12-16T18:15:00Z")

        withScheduler { onAlarm() }

        assertTrue(notices.posted.isEmpty())
        assertEquals("the alarm moved on, so the trigger ran", at("2026-12-17T17:30:00Z"), alarm.at)

        // A day later still (the phone was off): the next day's has not come, nothing of yesterday's shows.
        now = Instant.parse("2026-12-17T09:00:00Z")
        withScheduler { onAlarm() }
        assertTrue(notices.posted.isEmpty())
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
    }

    @Test
    fun edge_an_alarm_after_the_session_started_but_within_fifteen_minutes_still_shows_it() {
        reminders { it.copy(leadMinutes = 0) }
        now = Instant.parse("2026-12-16T18:14:00Z")

        withScheduler { onAlarm() }

        assertEquals(LocalDate.of(2026, 12, 16), notices.posted.single().date)
        assertEquals(at("2026-12-17T18:00:00Z"), alarm.at)
    }

    @Test
    fun raging_an_alarm_that_goes_off_twice_or_a_thousand_times_shows_the_reminder_once() {
        now = Instant.parse("2026-12-16T17:30:01Z")

        withScheduler { repeat(THOUSAND) { onAlarm() } }

        assertEquals(1, notices.posted.size)
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
    }

    @Test
    fun raging_a_clock_set_back_across_a_reminder_that_shows_brings_no_second_one() {
        now = Instant.parse("2026-12-16T17:31:00Z")
        withScheduler { onAlarm() }
        assertEquals(1, notices.posted.size)

        // The clock is set back half an hour: the time set broadcast, then the alarm again at 17:30.
        now = Instant.parse("2026-12-16T17:01:00Z")
        withScheduler { sync() }
        assertEquals(at("2026-12-16T17:30:00Z"), alarm.at)
        now = Instant.parse("2026-12-16T17:30:00Z")
        withScheduler { onAlarm() }

        assertEquals("the same reminder still shows: no duplicate", 1, notices.posted.size)
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
        // Had the user removed it, it does not come back either.
        notices.cancel()
        now = Instant.parse("2026-12-16T17:01:00Z")
        withScheduler { sync() }
        now = Instant.parse("2026-12-16T17:30:00Z")
        withScheduler { repeat(THOUSAND) { onAlarm() } }
        assertEquals(1, notices.posted.size)
    }

    @Test
    fun edge_an_alarm_that_comes_early_shows_nothing_and_is_set_again_for_its_reminder() {
        now = Instant.parse("2026-12-16T17:29:59Z")

        withScheduler { onAlarm() }

        assertTrue(notices.posted.isEmpty())
        assertEquals(at("2026-12-16T17:30:00Z"), alarm.at)
    }

    @Test
    fun corner_an_alarm_for_a_plan_that_changed_meanwhile_shows_only_what_the_current_plan_says() {
        // The process died between writing the new plan and setting its alarm: the old alarm fires.
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        plan = everyDay("Swim", "17:45", summary = "Laps.")
        now = Instant.parse("2026-12-16T17:30:00Z")

        withScheduler { onAlarm() }

        val shown = notices.posted.single()
        assertEquals("Swim", shown.dayType.label)
        assertEquals("Laps.", shown.dayType.summary)
        assertEquals(at("2026-12-17T17:15:00Z"), alarm.at)

        // A plan whose session today has not reached its reminder shows nothing yet.
        notices.cancel()
        plan = everyDay("Row", "20:00")
        withScheduler { onAlarm() }
        assertEquals(1, notices.posted.size)
        assertEquals(at("2026-12-16T19:30:00Z"), alarm.at)
    }

    @Test
    fun sad_a_settings_file_that_cannot_be_read_changes_nothing_and_stops_the_reminders_until_the_next_trigger() {
        alarm.schedule(at("2026-12-16T17:30:00Z"))
        val left = shownFor("2026-12-15")
        // On since an earlier session, whose reminder was the last one handled.
        settings.stored.value = settings.stored.value.copy(lastReminder = left.id)
        settings.unreadable = true
        now = Instant.parse("2026-12-16T17:29:00Z")

        withScheduler { syncNow() }
        assertEquals("not taken for off: the alarm stays", at("2026-12-16T17:30:00Z"), alarm.at)

        now = Instant.parse("2026-12-16T17:30:00Z")
        alarm.goOff()
        withScheduler { onAlarm() }

        assertNull("the alarm that went off is gone, and no step set the next one", alarm.at)
        assertEquals(left, notices.shown)
        assertTrue(notices.posted.isEmpty())
        // Once it reads again, the next trigger (here the app's start) shows the reminder and sets the next.
        settings.unreadable = false
        withScheduler { sync() }
        assertEquals(1, notices.posted.size)
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
    }

    /**
     * A settings file restored from a backup or a transfer brings the other phone's `lastReminder`
     * (spec section 6, Phase 10: a rule file cannot cut one member out of `settings.json`). The step
     * is the app's start on the new phone, 17:45, 15 minutes after the 17:30 reminder was due.
     */
    private fun restoredWith(lastReminder: ReminderId) {
        settings.stored.value = settings.stored.value.copy(lastReminder = lastReminder)
        now = Instant.parse("2026-12-16T17:45:00Z")
    }

    @Test
    fun corner_a_restored_last_reminder_from_a_clock_ahead_of_this_phone_holds_nothing_back() {
        val tomorrow = Reminders.on(plan, 30, LocalDate.parse("2026-12-17"), zone)!!.id
        restoredWith(tomorrow)

        withScheduler { sync() }

        assertEquals("the reminder due now shows", LocalDate.of(2026, 12, 16), notices.posted.single().date)
        assertEquals(
            "and is stored as the last one, in place of the other phone's",
            LocalDate.of(2026, 12, 16),
            settings.stored.value.lastReminder
                ?.date,
        )
    }

    @Test
    fun corner_a_restored_last_reminder_from_an_earlier_session_holds_nothing_back() {
        restoredWith(Reminders.on(plan, 30, LocalDate.parse("2026-12-10"), zone)!!.id)

        withScheduler { sync() }

        assertEquals(LocalDate.of(2026, 12, 16), notices.posted.single().date)
    }

    @Test
    fun edge_a_restored_last_reminder_of_the_session_due_now_holds_back_that_one_the_other_phone_showed() {
        // The one reminder it can hold back is the one the other phone already handled; the next
        // session's comes at its time, since the step set the alarm.
        restoredWith(Reminders.on(plan, 30, LocalDate.parse("2026-12-16"), zone)!!.id)

        withScheduler { sync() }

        assertTrue(notices.posted.isEmpty())
        assertEquals(at("2026-12-17T17:30:00Z"), alarm.at)
    }

    @Test
    fun happy_a_new_lead_moves_the_alarm_and_no_lead_chosen_takes_the_plans() {
        withScheduler { syncNow() }
        assertEquals(at("2026-12-16T17:30:00Z"), alarm.at)

        reminders { it.copy(leadMinutes = 60) }
        withScheduler { syncNow() }
        assertEquals(at("2026-12-16T17:00:00Z"), alarm.at)

        reminders { it.copy(leadMinutes = null) }
        plan = plan.copy(reminderLeadMinutes = 45)
        withScheduler { syncNow() }
        assertEquals(at("2026-12-16T17:15:00Z"), alarm.at)

        // A stored lead outside the list, which the store never keeps, takes the plan's as well.
        reminders { it.copy(leadMinutes = 20) }
        withScheduler { syncNow() }
        assertEquals(at("2026-12-16T17:15:00Z"), alarm.at)
    }

    @Test
    fun edge_a_time_zone_change_moves_the_alarm_to_the_sessions_local_time_in_the_new_zone() {
        withScheduler { syncNow() }
        assertEquals(at("2026-12-16T17:30:00Z"), alarm.at)

        zone = ZoneId.of("Asia/Tokyo")
        withScheduler { sync() }

        // 12:00Z is 21:00 in Tokyo: today's 17:30 there has passed, tomorrow's is 08:30Z.
        assertEquals(at("2026-12-17T08:30:00Z"), alarm.at)
    }

    private companion object {
        const val THOUSAND = 1000
    }
}
