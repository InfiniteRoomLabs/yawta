package com.infiniteroomlabs.yawta.domain.schedule

import com.infiniteroomlabs.yawta.domain.plan.DayType
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.Weekday
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One session reminder (spec F-15): the notification due at [at] for the session of [dayType] on
 * [date] at [start].
 *
 * @property at when the reminder is due: the lead in real minutes before [startsAt].
 * @property date the session's local date; the reminder may fall on the day before, and still
 *   describes this day.
 * @property dayType the day type that has the session: its label and summary.
 * @property start the session's local start time, as the plan writes it.
 * @property startsAt the session's start on the timeline (see [Reminders]).
 */
data class Reminder(
    val at: Instant,
    val date: LocalDate,
    val dayType: DayType,
    val start: LocalTime,
    val startsAt: Instant,
) {
    /** Which session this reminder is for, whatever the lead. */
    val id: ReminderId get() = ReminderId(date, start, dayType.label)
}

/**
 * Which session a reminder was for: what the app remembers of the last one it handled, so that none
 * comes twice. It is compared for equality only, never as "up to this date": after a clock that was
 * set far forward and back, the sessions in between keep their reminders.
 *
 * @property date the session's local date.
 * @property start its local start time.
 * @property label its day type's label.
 */
data class ReminderId(
    val date: LocalDate,
    val start: LocalTime,
    val label: String,
)

/**
 * The reminder rules (spec F-15, section 9 `domain.schedule`): which reminder is next, which one an
 * alarm that goes off now is for, and the lead. Time enters only through the clock a caller passes
 * (spec K-05); the zone is the clock's.
 *
 * The rules, recorded in spec section 4 (F-15 callout of 2026-12-15):
 *
 * - The lead is the one the user chose when it is one of [LEADS], else the plan's
 *   `reminderLeadMinutes` when that is one of them, else [DEFAULT_LEAD_MINUTES]. A stored or plan
 *   value outside the list is not used (the plan parser refuses one, so only a hand-made model has
 *   it).
 * - A session's start is placed on the timeline by `ZonedDateTime.of`: a local start time that a
 *   daylight saving change skips is moved later by the length of the gap, and one that it repeats
 *   takes the earlier offset (the first time it occurs). Each session therefore has exactly one
 *   start, and so exactly one reminder: never none and never two.
 * - The reminder is the lead in real minutes before that start, so it may fall on the calendar day
 *   before (a session at 00:00 with a 30 minute lead) and across a daylight saving change, and it
 *   still describes the session's day; subtracting on the local clock instead could put it after the
 *   start when the lead crosses a gap.
 * - The next reminder is the earliest strictly after now; a reminder due exactly now is not next.
 * - A reminder whose alarm goes off late is shown only while it is timely: before its session's
 *   start plus [LATE_MINUTES]. Later than that (a session well under way, or a day that is over)
 *   it is not shown at all.
 */
object Reminders {
    private const val LEAD_STEP_MINUTES = 15
    private const val MAX_LEAD_MINUTES = 60

    /** The leads the user can choose, in minutes (spec F-13). */
    val LEADS: List<Int> = (0..MAX_LEAD_MINUTES step LEAD_STEP_MINUTES).toList()

    /** The lead when neither the user nor the plan chose one (spec F-13). */
    const val DEFAULT_LEAD_MINUTES = 30

    /** How long after its session's start a late reminder is still shown. */
    const val LATE_MINUTES = 15L

    // The week repeats after seven days, and a lead or a daylight saving change moves a reminder by
    // less than a day either way: the days up to this many from today hold the next and the latest one.
    private const val DAYS_AROUND = 8L

    /** The lead in minutes for the [chosen] one (null when the user chose none) and [plan]. */
    fun leadMinutes(
        chosen: Int?,
        plan: Plan,
    ): Int = chosen?.takeIf { it in LEADS } ?: plan.reminderLeadMinutes?.takeIf { it in LEADS } ?: DEFAULT_LEAD_MINUTES

    /** Whether some day of [plan]'s week has a session, so that a reminder can ever be due. */
    fun hasSession(plan: Plan): Boolean = Weekday.entries.any { plan.dayTypeOn(it).session != null }

    /**
     * The one next reminder strictly after the clock's now, with the lead for [chosenLead], or null
     * when no day of the week has a session.
     */
    fun next(
        plan: Plan,
        chosenLead: Int?,
        clock: Clock,
    ): Reminder? {
        val now = clock.instant()
        return around(plan, chosenLead, clock).filter { it.at > now }.minByOrNull { it.at }
    }

    /**
     * The latest reminder at or before the clock's now: the one an alarm that goes off now is for.
     * Null when no day of the week has a session.
     */
    fun latest(
        plan: Plan,
        chosenLead: Int?,
        clock: Clock,
    ): Reminder? {
        val now = clock.instant()
        return around(plan, chosenLead, clock).filter { it.at <= now }.maxByOrNull { it.at }
    }

    /** The reminders of the sessions on the days around the clock's today. */
    private fun around(
        plan: Plan,
        chosenLead: Int?,
        clock: Clock,
    ): List<Reminder> {
        val today = clock.instant().atZone(clock.zone).toLocalDate()
        return (-DAYS_AROUND..DAYS_AROUND).mapNotNull { on(plan, chosenLead, today.plusDays(it), clock.zone) }
    }

    /** The reminder of the session on [date], or null when that day's day type has no session. */
    fun on(
        plan: Plan,
        chosenLead: Int?,
        date: LocalDate,
        zone: ZoneId,
    ): Reminder? {
        val dayType = plan.dayTypeOn(date.dayOfWeek.weekday)
        val session = dayType.session ?: return null
        val start = LocalTime.of(session.start.hour, session.start.minute)
        val startsAt = startOf(date, start, zone)
        val lead = leadMinutes(chosenLead, plan)
        return Reminder(startsAt.minus(Duration.ofMinutes(lead.toLong())), date, dayType, start, startsAt)
    }

    /** Whether [reminder] is still worth showing [now]: before its session's start plus [LATE_MINUTES]. */
    fun isTimely(
        reminder: Reminder,
        now: Instant,
    ): Boolean = now < reminder.startsAt.plus(Duration.ofMinutes(LATE_MINUTES))

    /**
     * Whether the session [id] is still further ahead than any lead: no reminder of it can have been
     * due yet, so one that was handled was handled on a clock (or in a zone) that was since set back.
     */
    fun isAhead(
        id: ReminderId,
        clock: Clock,
    ): Boolean =
        startOf(id.date, id.start, clock.zone).minus(Duration.ofMinutes(MAX_LEAD_MINUTES.toLong())) > clock.instant()

    /**
     * The start of a session at [start] on [date] in [zone]: a time in a daylight saving gap moves
     * later by the gap's length, one in an overlap takes the earlier offset (`ZonedDateTime.of`).
     */
    private fun startOf(
        date: LocalDate,
        start: LocalTime,
        zone: ZoneId,
    ): Instant = ZonedDateTime.of(LocalDateTime.of(date, start), zone).toInstant()
}
