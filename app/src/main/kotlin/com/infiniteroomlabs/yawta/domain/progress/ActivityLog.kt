package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.Weekday
import java.time.LocalDate

/** What the log says about an item's progress on a day (spec F-21). */
sealed interface LoggedProgress {
    /** The item has no count: tracked values were recorded, or the count was taken back. */
    data object NotMarkedDone : LoggedProgress

    /**
     * A sets item with sets done.
     *
     * @property done the sets done, at most [of].
     * @property of the number of sets the plan shows now.
     */
    data class SetsDone(
        val done: Int,
        val of: Int,
    ) : LoggedProgress

    /** A check item that is done. */
    data object Done : LoggedProgress

    /**
     * A count of an item the plan no longer has: the item's kind is unknown, so only the number is said.
     *
     * @property count the stored count.
     */
    data class Recorded(
        val count: Int,
    ) : LoggedProgress
}

/**
 * One tracked value of a day, with the plan's words for it when the plan still has the field.
 *
 * @property key the field key as stored.
 * @property label the field's label, or null when the plan no longer has the field.
 * @property unit the field's unit, or null when it has none or the plan no longer has the field.
 * @property value the value.
 */
data class LoggedValue(
    val key: String,
    val label: String?,
    val unit: String?,
    val value: Double,
)

/**
 * One item's line of a day in the log (spec F-21).
 *
 * @property itemId the item's id.
 * @property name the item's name, or null when the plan no longer has the item.
 * @property values the item's tracked values of the day: the plan's fields in the plan's order,
 *   then the stored keys the plan no longer has, sorted.
 * @property progress what the item's count says.
 */
data class LogEntry(
    val itemId: String,
    val name: String?,
    val values: List<LoggedValue>,
    val progress: LoggedProgress,
)

/**
 * One date of the log: its entries, the plan's items in the order the Plan screen shows that date's
 * day type, then the plan's other items, then the stored items the plan no longer has, sorted by id.
 *
 * @property date the date.
 * @property entries one for each item that has a count or a value on the date.
 */
data class LogDay(
    val date: LocalDate,
    val entries: List<LogEntry>,
)

/**
 * The log of a plan (spec F-21): which dates it lists and what each says. A date is listed when
 * its record holds any count or tracked value of the plan's id, newest first; what an item or a
 * field is called comes from the plan, and an item or a field the plan no longer has is said to
 * be unknown, not guessed at (see [LogEntry.name], [LoggedValue.label]).
 *
 * @param plan the active plan.
 */
class ActivityLog(
    plan: Plan,
) {
    private val itemsInOrder: List<Item> = plan.blocks.values.flatMap { it.items }
    private val itemsById: Map<String, Item> = itemsInOrder.associateBy { it.id }

    // The plan's items in the order a date shows them: the Plan screen's order for the day type
    // of its weekday (spec F-05), then the plan's other items in the order of its `blocks`.
    private val itemsByWeekday: Map<Weekday, List<Item>> =
        Weekday.entries.associateWith { weekday ->
            (plan.blocksOf(plan.dayTypeOn(weekday)).flatMap { it.items } + itemsInOrder).distinctBy { it.id }
        }

    /** How many entries [day] makes of [record]: the items that have a count or a value, without making them. */
    fun entryCount(record: DayRecord): Int = record.items.size + record.values.keys.count { it !in record.items }

    /** [records] without the dates whose record is empty, newest date first. */
    fun dates(records: Map<LocalDate, DayRecord>): List<LocalDate> =
        records.filterValues { !it.isEmpty }.keys.sortedDescending()

    /**
     * What [record] says on [date], with [sets] the number of sets the plan shows (null for a plan
     * without a sets choice). The items are in the order the Plan screen shows that date's day type
     * (spec F-05), then the plan's other items, then the stored items the plan no longer has.
     */
    fun day(
        date: LocalDate,
        record: DayRecord,
        sets: Int?,
    ): LogDay {
        // java.time numbers the days of the week from 1, Monday, as Weekday lists them.
        val inOrder = itemsByWeekday.getValue(Weekday.entries[date.dayOfWeek.value - 1])
        val known = inOrder.filter { it.id in record.items || it.id in record.values }
        val unknown = (record.items.keys + record.values.keys).filter { it !in itemsById }.toSortedSet()
        val entries =
            known.map { item -> entry(item, record, sets) } +
                unknown.map { id ->
                    val count = record.items[id]?.let { LoggedProgress.Recorded(it) } ?: LoggedProgress.NotMarkedDone
                    LogEntry(id, null, unplanned(record.values[id].orEmpty(), emptySet()), count)
                }
        return LogDay(date, entries)
    }

    private fun entry(
        item: Item,
        record: DayRecord,
        sets: Int?,
    ): LogEntry {
        val stored = record.values[item.id].orEmpty()
        val planned =
            item.track
                .filter { it.key in stored }
                .map { field -> LoggedValue(field.key, field.label, field.unit, stored.getValue(field.key)) }
        val values = planned + unplanned(stored, item.track.map { it.key }.toSet())
        return LogEntry(item.id, item.name, values, progressOf(item, record.items[item.id] ?: 0, sets))
    }

    /** The values of [stored] whose keys the plan does not name ([named]), sorted by key. */
    private fun unplanned(
        stored: Map<String, Double>,
        named: Set<String>,
    ): List<LoggedValue> =
        stored.entries
            .filter { it.key !in named }
            .sortedBy { it.key }
            .map { LoggedValue(it.key, label = null, unit = null, value = it.value) }

    private fun progressOf(
        item: Item,
        count: Int,
        sets: Int?,
    ): LoggedProgress {
        val clamped = Tracking.clamp(count.toLong())
        return when {
            clamped == 0 -> LoggedProgress.NotMarkedDone
            item.kind == ItemKind.CHECK -> LoggedProgress.Done
            sets == null -> LoggedProgress.Recorded(clamped)
            else -> LoggedProgress.SetsDone(minOf(clamped, sets), sets)
        }
    }
}
