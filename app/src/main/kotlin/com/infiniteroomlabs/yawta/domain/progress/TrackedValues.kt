package com.infiniteroomlabs.yawta.domain.progress

import com.infiniteroomlabs.yawta.domain.plan.Item
import com.infiniteroomlabs.yawta.domain.plan.PlanRules
import com.infiniteroomlabs.yawta.domain.plan.SchemaLimits
import com.infiniteroomlabs.yawta.domain.plan.TrackField
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * A stored value and the date it was stored for.
 *
 * @property date the date the value belongs to.
 * @property value the value, as stored.
 */
data class DatedValue(
    val date: LocalDate,
    val value: Double,
)

/**
 * What the stored tracked values of one plan say (spec F-20), read for one date at a time. The
 * progress store makes one; the rules in [TrackedValues] and [DayProgress] only ask.
 */
interface TrackedHistory {
    /** The values stored for [date]: item id, then field key, then the value. */
    fun storedOn(date: LocalDate): Map<String, Map<String, Double>>

    /** The value of [key] of [itemId] stored on the latest date before [date], or null when there is none. */
    fun lastBefore(
        date: LocalDate,
        itemId: String,
        key: String,
    ): DatedValue?

    /** The history of nothing. */
    companion object {
        /** No value on any date. */
        val NONE: TrackedHistory =
            object : TrackedHistory {
                override fun storedOn(date: LocalDate): Map<String, Map<String, Double>> = emptyMap()

                override fun lastBefore(
                    date: LocalDate,
                    itemId: String,
                    key: String,
                ): DatedValue? = null
            }
    }
}

/**
 * One tracked field of an item on one date (spec F-20).
 *
 * @property field the plan's definition of the field.
 * @property stored the value stored for the date, or null when there is none.
 * @property last the value stored on the latest earlier date, or null when there is none.
 */
data class TrackedState(
    val field: TrackField,
    val stored: Double?,
    val last: DatedValue?,
) {
    /** The value the input shows: see [TrackedValues.shown]. */
    val shown: Double? = TrackedValues.shown(field, stored, last?.value)
}

/** What a typed text says about a tracked value (spec F-20). */
sealed interface TypedValue {
    /** The text is empty: the stored value is removed. */
    data object Cleared : TypedValue

    /**
     * The text is a number the store keeps.
     *
     * @property value the number, rounded to two decimals, from 0 to 100000.
     */
    data class Valid(
        val value: Double,
    ) : TypedValue

    /** The text is not a number the store keeps: nothing changes. */
    data object Refused : TypedValue
}

/**
 * The rules of tracked values (spec F-20, section 6): what is shown for a field on a date, what
 * is written, which numbers are kept, and what a typed text means. A value is a number from 0 to
 * 100000, kept with at most two decimals.
 */
object TrackedValues {
    /** The smallest value. */
    const val MIN = 0.0

    /** The largest value: the plan's `start` may be this too, so what is shown can always be kept. */
    const val MAX = 100_000.0

    /** The most decimals a value keeps. */
    const val DECIMALS = 2

    /** The most characters of text one input takes; a longer text is refused whole (a paste included). */
    const val MAX_TYPED_CHARS = 16

    /** The smallest step of a minus or plus press: a `step` below it would change nothing. */
    const val MIN_STEP = 0.01

    /**
     * The most items a day keeps values for, and counts for: the most items a plan may have (V-07).
     * A plan never has more, so a file that holds more is not one this app wrote, and the rest is
     * dropped on read and never written: an object of a hundred thousand items must not hold the
     * start, and a day of a quarter million counts must not hold the Log.
     */
    const val MAX_ITEMS_PER_DAY = PlanRules.MAX_ITEMS

    /** The most fields an item keeps values for: the most tracked fields an item may have (spec section 5). */
    const val MAX_FIELDS_PER_ITEM = SchemaLimits.MAX_TRACK_FIELDS

    private const val RADIX = 10
    private const val ZERO_DIGIT = '0'
    private const val GROUP_DIGITS = 3
    private val SEPARATORS = setOf('.', ',')

    /** [value] when it is finite and from [MIN] to [MAX], rounded to [DECIMALS] decimals, otherwise null. */
    fun normalized(value: Double): Double? =
        value
            // Anything far above the range is refused before it is rounded; a value that rounds onto the limit is kept.
            .takeIf { it.isFinite() && it >= MIN && it <= MAX + 1 }
            ?.let { BigDecimal.valueOf(it).setScale(DECIMALS, RoundingMode.HALF_UP).toDouble() }
            ?.takeIf { it <= MAX }

    /**
     * The value an input shows for [field] on a date (spec F-20): the [stored] value; else, unless
     * the field says `carry: false`, the [earlier] value stored on a day before; else the field's
     * `start`; else null, an empty input.
     */
    fun shown(
        field: TrackField,
        stored: Double?,
        earlier: Double?,
    ): Double? = stored ?: earlier.takeIf { field.carry } ?: field.start?.let(::normalized)

    /**
     * The values to write to a day when its item gains a set or is marked done (spec F-20): the
     * shown value of every field that has none stored for the day, except a field with
     * `carry: false`, which is written only by an edit. [storedOf] and [earlierOf] give a field's
     * stored value and its earlier value by key.
     */
    fun writtenOnProgress(
        fields: List<TrackField>,
        storedOf: (String) -> Double?,
        earlierOf: (String) -> Double?,
    ): Map<String, Double> =
        fields
            .filter { it.carry && storedOf(it.key) == null }
            .mapNotNull { field -> shown(field, null, earlierOf(field.key))?.let { field.key to it } }
            .toMap()

    /** The values [item] writes on [date] when it gains a set or is marked done, by field key. */
    fun writtenOnProgress(
        item: Item,
        date: LocalDate,
        history: TrackedHistory,
    ): Map<String, Double> {
        val stored = history.storedOn(date)[item.id].orEmpty()
        return writtenOnProgress(item.track, stored::get) { key -> history.lastBefore(date, item.id, key)?.value }
    }

    /**
     * One press of minus ([direction] -1) or plus (1) on [field] (spec F-20): [current] (the input's
     * number, or the shown value when the input holds none) moves by the field's `step`, and stays
     * from [MIN] to [MAX]. An input with no number starts from the field's `start`, else from 0.
     */
    fun stepped(
        current: Double?,
        field: TrackField,
        direction: Int,
    ): Double {
        val step = (field.step ?: MIN_STEP).coerceIn(MIN_STEP, MAX)
        val from = current?.takeIf { it.isFinite() } ?: field.start ?: MIN
        // A value in the range always normalizes; the check carries no value, so a log never shows one.
        return checkNotNull(normalized((from + direction * step).coerceIn(MIN, MAX)))
    }

    /**
     * What [text], typed into an input, means. Empty text clears the value. A number is digits (any
     * script's decimal digits) with at most one decimal separator, a point, a comma, or
     * [decimalSeparator] (the device's, as the number keyboard shows it), and nothing else: no sign,
     * no exponent, no grouping, no spaces inside. The device's [groupingSeparator], when it is not
     * its decimal separator, is grouping when it is the only separator and exactly three digits
     * follow it ("1,000" in English, "1.000" in German), so that text is refused, never read as 1.
     * The number is rounded to two decimals and must be from 0 to 100000. Text of more than
     * [MAX_TYPED_CHARS] characters is refused before it is read.
     */
    fun parse(
        text: String,
        decimalSeparator: Char = '.',
        groupingSeparator: Char? = null,
    ): TypedValue {
        val trimmed = text.trim()
        val digits = StringBuilder(trimmed.length)
        var separators = 0
        var separator: Char? = null
        var digitsAfter = 0
        var refused = trimmed.length > MAX_TYPED_CHARS
        if (!refused) {
            for (c in trimmed) {
                val digit = Character.digit(c, RADIX)
                when {
                    digit >= 0 -> {
                        digits.append(ZERO_DIGIT + digit)
                        digitsAfter++
                    }

                    c in SEPARATORS || c == decimalSeparator -> {
                        separators++
                        separator = c
                        digitsAfter = 0
                        digits.append('.')
                    }

                    else -> {
                        refused = true
                    }
                }
            }
        }
        val grouped = separators == 1 && groups(separator, digitsAfter, groupingSeparator, decimalSeparator)
        return when {
            trimmed.isEmpty() -> TypedValue.Cleared
            refused || separators > 1 || grouped -> TypedValue.Refused
            digits.none { it != '.' } -> TypedValue.Refused
            else -> numberOf(digits.toString())
        }
    }

    /**
     * Whether [separator], followed by [digitsAfter] digits, is the device's [grouping] of
     * thousands and not its [decimal] separator.
     */
    private fun groups(
        separator: Char?,
        digitsAfter: Int,
        grouping: Char?,
        decimal: Char,
    ): Boolean = grouping != decimal && separator == grouping && digitsAfter == GROUP_DIGITS

    private fun numberOf(plain: String): TypedValue {
        // At most MAX_TYPED_CHARS digits and one point (BigDecimal reads "5." and ".5"): no exponent,
        // so nothing here overflows.
        val value = BigDecimal(plain).setScale(DECIMALS, RoundingMode.HALF_UP).toDouble()
        return if (value <= MAX) TypedValue.Valid(value) else TypedValue.Refused
    }
}
