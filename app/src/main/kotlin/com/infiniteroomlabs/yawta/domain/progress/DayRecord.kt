package com.infiniteroomlabs.yawta.domain.progress

/**
 * The progress of one plan on one date (spec section 6).
 *
 * @property items the count of each item id; an item without progress has no entry.
 * @property values the day's tracked values (spec F-20): for each item id, the value of each field
 *   key, a number from 0 to 100000 with at most two decimals. An item without a value has no entry.
 */
data class DayRecord(
    val items: Map<String, Int> = emptyMap(),
    val values: Map<String, Map<String, Double>> = emptyMap(),
) {
    /** Whether the record holds nothing to keep. */
    val isEmpty: Boolean get() = items.isEmpty() && values.isEmpty()

    /** The record with [count] for [itemId], clamped; a count of 0 removes the entry. */
    fun withCount(
        itemId: String,
        count: Int,
    ): DayRecord {
        val clamped = Tracking.clamp(count.toLong())
        return copy(items = if (clamped == 0) items - itemId else items + (itemId to clamped))
    }

    /**
     * The record with the value of [key] of [itemId] set to [value], or removed when [value] is
     * null. An item left with no value goes with it. The value is kept as given: [TrackedValues.normalized]
     * is the caller's check.
     */
    fun withValue(
        itemId: String,
        key: String,
        value: Double?,
    ): DayRecord = withValues(itemId, if (value == null) emptyMap() else mapOf(key to value), removing = setOf(key))

    /** The record with [added] values of [itemId] set and the values of the keys [removing] removed. */
    fun withValues(
        itemId: String,
        added: Map<String, Double>,
        removing: Set<String> = emptySet(),
    ): DayRecord {
        val fields = (values[itemId].orEmpty() - removing) + added
        return copy(values = if (fields.isEmpty()) values - itemId else values + (itemId to fields))
    }
}
