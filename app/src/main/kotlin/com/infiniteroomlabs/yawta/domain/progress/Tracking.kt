package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.ItemKind
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.domain.plan.SetsOption
import java.time.LocalDate

/**
 * A rest the user is asked to take after a set (spec F-07). The rule only reports it; the Plan
 * screen's view model starts the rest timer with it once the tap that asked for it is stored.
 *
 * @property seconds how long the rest is, more than zero.
 */
data class RestRequest(
    val seconds: Int,
) {
    init {
        require(seconds > 0) { "a rest lasts more than zero seconds, not $seconds" }
    }
}

/**
 * What one tap on an item does.
 *
 * @property count the item's count after the tap.
 * @property rest the rest the tap asks for, or null when it asks for none.
 */
data class TapResult(
    val count: Int,
    val rest: RestRequest?,
)

/**
 * The tracking rules of one item on one day (spec F-07, F-08, section 6): the tap rule of the set
 * circles, the toggle of a check item, and when an item is done. A count is the number stored for
 * an item on a date: the sets done of a sets item, 0 or 1 for a check item.
 */
object Tracking {
    /** The smallest count. */
    const val MIN_COUNT = 0

    /**
     * The largest count the progress store keeps (spec section 6): the largest sets choice a plan
     * may have. A count read from the store is clamped to [MIN_COUNT]..[MAX_COUNT].
     */
    const val MAX_COUNT = 10

    /** The rest after a set when neither the item nor the plan sets one (spec F-07). */
    const val DEFAULT_REST_SECONDS = 60

    /** [raw] clamped to [MIN_COUNT]..[MAX_COUNT], so a stored -5 or 2147483647 reaches nobody as such. */
    fun clamp(raw: Long): Int = raw.coerceIn(MIN_COUNT.toLong(), MAX_COUNT.toLong()).toInt()

    /**
     * The number of set circles a sets item shows (spec F-11): the stored choice when it is one of
     * the plan's choices, otherwise the plan's default. A stored value is never rewritten here, so
     * a plan imported with other choices falls back to its own default.
     */
    fun chosenSets(
        option: SetsOption,
        stored: Int?,
    ): Int = stored?.takeIf { value -> option.choices.any { it.value == value } } ?: option.default

    /**
     * Tapping circle [circle] of a sets item that shows [sets] circles and has [count] (spec F-07):
     * the count becomes `circle - 1` when it is `circle`, else `circle`. A circle outside 1..[sets]
     * changes nothing. When the tap raises the count it asks for the item's rest ([restSeconds]);
     * a rest of zero asks for none. The count never goes above [sets], which is at most the
     * plan's largest choice, and a count above it from an earlier, larger choice stays until a
     * circle is tapped.
     */
    fun tapSet(
        plan: Plan,
        item: Item,
        count: Int,
        circle: Int,
        sets: Int,
    ): TapResult {
        val before = clamp(count.toLong())
        if (item.kind != ItemKind.SETS || circle !in 1..sets) return TapResult(before, rest = null)
        val after = if (before == circle) circle - 1 else circle
        val seconds = restSeconds(plan, item)
        val rest = if (after > before && seconds > 0) RestRequest(seconds) else null
        return TapResult(after, rest)
    }

    /** The check toggle (spec F-08): an item that is done becomes not done, any other becomes done. */
    fun toggleCheck(count: Int): Int = if (clamp(count.toLong()) >= 1) 0 else 1

    /** The rest after a set of [item]: its own, else the plan's default, else [DEFAULT_REST_SECONDS]. */
    fun restSeconds(
        plan: Plan,
        item: Item,
    ): Int = item.restSeconds ?: plan.defaultRestSeconds ?: DEFAULT_REST_SECONDS

    /**
     * Whether an item of [kind] with [count] is done (spec F-07, F-08): a sets item when its count
     * reaches [sets], a check item when its count is at least 1. A sets item is never done without
     * a sets choice, which a valid plan always has (V-04).
     */
    fun isDone(
        kind: ItemKind,
        count: Int,
        sets: Int?,
    ): Boolean =
        when (kind) {
            ItemKind.SETS -> sets != null && clamp(count.toLong()) >= sets
            ItemKind.CHECK -> clamp(count.toLong()) >= 1
        }
}

/**
 * The progress of one day's items (spec F-03 to F-05, F-20): which are done, how many, the first
 * that is not, whether the day is complete, and the tracked fields of its items. Two equal inputs
 * make equal values, so a screen that is given the same progress again does not change.
 *
 * @property items the day's items in plan order.
 * @property counts the stored count of each item by item id; a missing item has 0. Counts of items
 *   that are not in [items] (another plan's, an earlier version's) are kept by the store and
 *   ignored here.
 * @property sets the number of set circles, the plan's chosen sets value; null for a plan without
 *   sets items.
 * @property tracked the tracked fields of the items that have any, by item id, in the plan's order.
 */
data class DayProgress(
    val items: List<Item>,
    val counts: Map<String, Int>,
    val sets: Int?,
    val tracked: Map<String, List<TrackedState>> = emptyMap(),
) {
    private val clamped: Map<String, Int> = items.associate { it.id to Tracking.clamp((counts[it.id] ?: 0).toLong()) }

    /** The stored count of [item], clamped; 0 for an item that has none. */
    fun countOf(item: Item): Int = clamped[item.id] ?: 0

    /** Whether [item] is done on this day. */
    fun isDone(item: Item): Boolean = Tracking.isDone(item.kind, countOf(item), sets)

    /** The tracked fields of [item] on this day, in the plan's order; none for an item without any. */
    fun trackedOf(item: Item): List<TrackedState> = tracked[item.id].orEmpty()

    /** The number of done items. */
    val done: Int = items.count { isDone(it) }

    /** The number of items. */
    val total: Int get() = items.size

    /** The first item that is not done, in plan order (spec F-03), or null when every one is. */
    val nextUp: Item? = items.firstOrNull { !isDone(it) }

    /** Whether the day has at least one item and every one is done (spec F-04). */
    val isComplete: Boolean get() = items.isNotEmpty() && nextUp == null

    /** How a day's progress is made from the stored progress. */
    companion object {
        /**
         * The progress of [items] on [date] with their stored [counts] and the tracked values that
         * [history] holds.
         */
        fun of(
            items: List<Item>,
            date: LocalDate,
            counts: Map<String, Int>,
            sets: Int?,
            history: TrackedHistory,
        ): DayProgress {
            val stored = history.storedOn(date)
            val tracked =
                items.filter { it.track.isNotEmpty() }.associate { item ->
                    item.id to
                        item.track.map { field ->
                            TrackedState(
                                field,
                                stored[item.id]?.get(field.key),
                                history.lastBefore(date, item.id, field.key),
                            )
                        }
                }
            return DayProgress(items, counts, sets, tracked)
        }
    }
}
