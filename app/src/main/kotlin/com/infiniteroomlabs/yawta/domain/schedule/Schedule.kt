package com.infiniteroomlabs.yawta.domain.schedule

import com.infiniteroomlabs.yawta.domain.plan.Block
import com.infiniteroomlabs.yawta.domain.plan.DayType
import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.Weekday
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * The Monday-to-Sunday week (spec F-02).
 *
 * @property monday the week's first day.
 */
data class Week(
    val monday: LocalDate,
) {
    init {
        require(monday.dayOfWeek == DayOfWeek.MONDAY) { "a week starts on a Monday, not on $monday" }
    }

    /** The seven dates, Monday first. */
    val days: List<LocalDate> get() = (0 until DAYS_PER_WEEK).map { monday.plusDays(it.toLong()) }

    /** Whether [date] falls in this week. */
    operator fun contains(date: LocalDate): Boolean = containing(date) == this

    /** The week factory. */
    companion object {
        /** The number of days in a week. */
        const val DAYS_PER_WEEK = 7

        /** The week that contains [date]. */
        fun containing(date: LocalDate): Week = Week(date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
    }
}

/**
 * The plan as it applies to one date: the date's day type and its blocks.
 *
 * @property date the date.
 * @property dayType the day type the plan's `week` gives the date's weekday.
 * @property blocks the day type's blocks, in order.
 */
data class PlanDay(
    val date: LocalDate,
    val dayType: DayType,
    val blocks: List<Block>,
) {
    /** The day's items in plan order. */
    val items: List<Item> get() = blocks.flatMap { it.items }
}

/**
 * The next scheduled session after a given day (spec F-03).
 *
 * @property date the session's date.
 * @property dayType the day type that has the session.
 * @property start the session's local start time.
 */
data class NextSession(
    val date: LocalDate,
    val dayType: DayType,
    val start: LocalTime,
)

/** The third line of the today card (spec F-03). */
sealed interface TodayLine {
    /**
     * Today has items and one is not done: the first such item, in plan order.
     *
     * @property item the item.
     */
    data class NextUp(
        val item: Item,
    ) : TodayLine

    /** Today has items and every one is done. */
    data object AllDone : TodayLine

    /**
     * Today has no items: the first of the next seven days whose day type has a session.
     *
     * @property session the session.
     */
    data class Upcoming(
        val session: NextSession,
    ) : TodayLine

    /** Today has no items and no day type has a session: the line is empty. */
    data object Nothing : TodayLine
}

/** Week calendar, day resolution, and the next session (spec section 9, `domain.schedule`). */
object Schedule {
    /** Today's local date by [clock], whose zone is the device's at the moment it was made. */
    fun today(clock: Clock): LocalDate = LocalDate.now(clock)

    /** The plan's day on [date]. */
    fun day(
        plan: Plan,
        date: LocalDate,
    ): PlanDay {
        val dayType = plan.dayTypeOn(date.dayOfWeek.weekday)
        return PlanDay(date, dayType, plan.blocksOf(dayType))
    }

    /** The plan's seven days of the week that contains [date], Monday first. */
    fun week(
        plan: Plan,
        date: LocalDate,
    ): List<PlanDay> = Week.containing(date).days.map { day(plan, it) }

    /** The first of the seven days after [today] whose day type has a session, or null when none has one. */
    fun nextSession(
        plan: Plan,
        today: LocalDate,
    ): NextSession? =
        (1..Week.DAYS_PER_WEEK)
            .asSequence()
            .map { today.plusDays(it.toLong()) }
            .mapNotNull { date ->
                val dayType = plan.dayTypeOn(date.dayOfWeek.weekday)
                dayType.session?.let { NextSession(date, dayType, LocalTime.of(it.start.hour, it.start.minute)) }
            }.firstOrNull()

    /**
     * The today card's third line for [today]: the first of today's items for which [isDone] is
     * false, everything done, or, when today has no items, the next session. [isDone] comes from
     * the day's progress (`domain.progress.DayProgress`); by default nothing is done.
     */
    fun todayLine(
        plan: Plan,
        today: LocalDate,
        isDone: (Item) -> Boolean = { false },
    ): TodayLine {
        val items = day(plan, today).items
        val next = items.firstOrNull { !isDone(it) }
        val upcoming = if (items.isEmpty()) nextSession(plan, today) else null
        return when {
            next != null -> TodayLine.NextUp(next)
            items.isNotEmpty() -> TodayLine.AllDone
            upcoming != null -> TodayLine.Upcoming(upcoming)
            else -> TodayLine.Nothing
        }
    }
}

/** The plan file's key for this day of the week; both enumerations run Monday to Sunday. */
val DayOfWeek.weekday: Weekday get() = Weekday.entries[ordinal]
