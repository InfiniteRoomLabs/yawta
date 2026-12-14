package com.infiniteroomlabs.yawta.domain.plan

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/**
 * Reads numbers out of a JSON tree, as [JsonValues] reads the other values.
 * The text of a number is compared as a [BigDecimal], so a number of any size
 * is checked against its range without overflowing, and `60.0` is a whole
 * number, as JSON Schema counts it.
 */
internal class JsonNumbers(
    private val sink: ErrorSink,
) {
    /** The element as a whole number from [minimum] to [maximum]. */
    fun integer(
        element: JsonElement?,
        at: Pointer,
        minimum: Int,
        maximum: Int,
    ): Int? =
        sink
            .typed(element, at, "an integer") { wholeNumberOf(it) }
            ?.takeIf { inRange(it, at, BigDecimal(minimum), exclusiveMinimum = false, maximum = BigDecimal(maximum)) }
            ?.toInt()

    /** The element as a whole number that is one of [allowed]. */
    fun integerIn(
        element: JsonElement?,
        at: Pointer,
        allowed: List<Int>,
    ): Int? {
        val number = sink.typed(element, at, "an integer") { wholeNumberOf(it) }
        val value = number?.let { n -> allowed.firstOrNull { n.compareTo(BigDecimal(it)) == 0 } }
        if (number != null && value == null) sink.report(at, "enum", "must be one of ${allowed.joinToString()}")
        return value
    }

    /** The element as a number from [minimum] (exclusive when [exclusiveMinimum]) to [maximum]. */
    fun number(
        element: JsonElement?,
        at: Pointer,
        minimum: BigDecimal,
        exclusiveMinimum: Boolean,
        maximum: BigDecimal,
    ): Double? =
        sink
            .typed(element, at, "a number") { numberOf(it) }
            ?.takeIf { inRange(it, at, minimum, exclusiveMinimum, maximum) }
            ?.toDouble()

    /** Whether [number] lies in the range; reports `minimum`, `exclusiveMinimum`, or `maximum` if not. */
    private fun inRange(
        number: BigDecimal,
        at: Pointer,
        minimum: BigDecimal,
        exclusiveMinimum: Boolean,
        maximum: BigDecimal,
    ): Boolean {
        val low = if (exclusiveMinimum) number <= minimum else number < minimum
        when {
            low && exclusiveMinimum -> sink.report(at, "exclusiveMinimum", "must be above ${minimum.toPlainString()}")
            low -> sink.report(at, "minimum", "must be at least ${minimum.toPlainString()}")
            number > maximum -> sink.report(at, "maximum", "must be at most ${maximum.toPlainString()}")
        }
        return !low && number <= maximum
    }

    private companion object {
        // RFC 8259 number grammar; group 3 is the exponent part.
        val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
        const val EXPONENT_GROUP = 3

        // The longest exponent part ("e", a sign, six digits) handed to
        // BigDecimal as written. A longer one could overflow its scale, so
        // such a number is taken as zero when its digits are all zeros, and
        // otherwise as far outside every range of the schema (or, with a
        // negative exponent, as next to zero).
        const val MAX_EXPONENT_LENGTH = 8
        val HUGE: BigDecimal = BigDecimal("1e7")
        val TINY: BigDecimal = BigDecimal("1e-7")

        fun numberOf(element: JsonElement): BigDecimal? =
            (element as? JsonPrimitive)
                ?.takeIf { it !is JsonNull && !it.isString }
                ?.let { NUMBER.matchEntire(it.content) }
                ?.let { match ->
                    val exponent = match.groupValues[EXPONENT_GROUP]
                    when {
                        exponent.length <= MAX_EXPONENT_LENGTH -> BigDecimal(match.value)
                        else -> saturated(match.value, exponent)
                    }
                }

        fun wholeNumberOf(element: JsonElement): BigDecimal? =
            numberOf(element)?.takeIf { it.signum() == 0 || it.stripTrailingZeros().scale() <= 0 }

        fun saturated(
            number: String,
            exponent: String,
        ): BigDecimal {
            val zero = number.removeSuffix(exponent).all { it == '0' || it == '.' || it == '-' }
            val magnitude =
                when {
                    zero -> BigDecimal.ZERO
                    exponent.getOrNull(1) == '-' -> TINY
                    else -> HUGE
                }
            return if (number.startsWith('-')) magnitude.negate() else magnitude
        }
    }
}
