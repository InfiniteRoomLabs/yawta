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

    /**
     * The record with [count] for [itemId], clamped; a count of 0 removes the entry. A count that
     * would take the record past the most items ([TrackedValues.MAX_ITEMS_PER_DAY]) is not kept, as
     * for values, so the store never writes what it would read differently.
     */
    fun withCount(
        itemId: String,
        count: Int,
    ): DayRecord {
        val clamped = Tracking.clamp(count.toLong())
        val room = itemId in items || items.size < TrackedValues.MAX_ITEMS_PER_DAY
        return when {
            clamped == 0 -> copy(items = items - itemId)
            room -> copy(items = items + (itemId to clamped))
            else -> this
        }
    }

    /**
     * The record with the value of [key] of [itemId] set to [value], or removed when [value] is
     * null. An item left with no value goes with it. The value is kept as given: [TrackedValues.normalized]
     * is the caller's check. A value that would take the record past the most items or the most
     * fields of an item ([TrackedValues.MAX_ITEMS_PER_DAY], [TrackedValues.MAX_FIELDS_PER_ITEM]) is not kept.
     */
    fun withValue(
        itemId: String,
        key: String,
        value: Double?,
    ): DayRecord = withValues(itemId, if (value == null) emptyMap() else mapOf(key to value), removing = setOf(key))

    /**
     * The record with [added] values of [itemId] set and the values of the keys [removing]
     * removed, each added value kept only while the record stays within the limits of [withValue].
     */
    fun withValues(
        itemId: String,
        added: Map<String, Double>,
        removing: Set<String> = emptySet(),
    ): DayRecord {
        var fields = values[itemId].orEmpty() - removing
        val room = itemId in values || values.size < TrackedValues.MAX_ITEMS_PER_DAY
        for ((key, value) in added) {
            if (room &&
                (key in fields || fields.size < TrackedValues.MAX_FIELDS_PER_ITEM)
            ) {
                fields = fields + (key to value)
            }
        }
        return copy(values = if (fields.isEmpty()) values - itemId else values + (itemId to fields))
    }
}
