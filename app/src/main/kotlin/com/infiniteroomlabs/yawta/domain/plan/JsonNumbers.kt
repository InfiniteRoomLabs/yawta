package com.infiniteroomlabs.yawta.domain.plan

import kotlinx.serialization.json.JsonElement
import java.math.BigDecimal

/**
 * Reads numbers out of a JSON tree, as [JsonValues] reads the other values.
 * The text of a number is compared as a [BigDecimal], so a number of any size
 * is checked against its range without overflowing, and `60.0` is a whole
 * number, as JSON Schema counts it. Before that, a number written with more
 * than [PlanRules.MAX_NUMBER_LENGTH] characters is refused (rule
 * [PlanRules.NUMBER]): no value the schema allows needs that many, and
 * [BigDecimal] reads a long digit string, and strips its zeros, in quadratic
 * time.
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
        read(element, at, "an integer") { wholeNumberOf(it) }
            ?.takeIf { inRange(it, at, BigDecimal(minimum), exclusiveMinimum = false, maximum = BigDecimal(maximum)) }
            ?.toInt()

    /** The element as a whole number that is one of [allowed]. */
    fun integerIn(
        element: JsonElement?,
        at: Pointer,
        allowed: List<Int>,
    ): Int? {
        val number = read(element, at, "an integer") { wholeNumberOf(it) }
        val value = number?.let { n -> allowed.firstOrNull { n.compareTo(BigDecimal(it)) == 0 } }
        if (number != null && value == null) sink.report(at, PlanRule.ENUM, "must be one of ${allowed.joinToString()}")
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
        read(element, at, "a number") { numberOf(it) }
            ?.takeIf { inRange(it, at, minimum, exclusiveMinimum, maximum) }
            ?.toDouble()
            ?.takeIf { aboveAsDouble(it, at, minimum, exclusiveMinimum) }

    /**
     * Converts [element] with [convert] as [ErrorSink.typed] does, after refusing a literal too long
     * to be a number.
     */
    private fun <T : Any> read(
        element: JsonElement?,
        at: Pointer,
        expected: String,
        convert: (JsonElement) -> T?,
    ): T? =
        if (element != null && (literalOf(element)?.length ?: 0) > PlanRules.MAX_NUMBER_LENGTH) {
            sink.report(at, PlanRule.NUMBER, "is written with more than ${PlanRules.MAX_NUMBER_LENGTH} characters")
            null
        } else {
            sink.typed(element, at, expected, convert)
        }

    /** A decimal above an exclusive minimum can still round to it as a double (1e-400 is 0.0); that is refused too. */
    private fun aboveAsDouble(
        value: Double,
        at: Pointer,
        minimum: BigDecimal,
        exclusiveMinimum: Boolean,
    ): Boolean {
        val ok = !exclusiveMinimum || value > minimum.toDouble()
        if (!ok) sink.report(at, PlanRule.EXCLUSIVE_MINIMUM, "must be above ${minimum.toPlainString()}")
        return ok
    }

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
            low && exclusiveMinimum -> {
                sink.report(at, PlanRule.EXCLUSIVE_MINIMUM, "must be above ${minimum.toPlainString()}")
            }

            low -> {
                sink.report(at, PlanRule.MINIMUM, "must be at least ${minimum.toPlainString()}")
            }

            number > maximum -> {
                sink.report(at, PlanRule.MAXIMUM, "must be at most ${maximum.toPlainString()}")
            }
        }
        return !low && number <= maximum
    }

    /** Reading one number. */
    companion object {
        // RFC 8259 number grammar; group 3 is the exponent part.
        private val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
        private const val EXPONENT_GROUP = 3

        // The most exponent digits, leading zeros not counted, handed to
        // BigDecimal, whose scale is an Int. A number with a longer exponent
        // is taken as zero when its digits are all zeros, and otherwise as far
        // outside every range of the schema (or, with a negative exponent, as
        // next to zero).
        private const val MAX_EXPONENT_DIGITS = 6
        private val HUGE: BigDecimal = BigDecimal("1e7")

        // Below the smallest double, so it reads as 0.0, which an exclusive
        // minimum of 0 refuses; still above zero and not whole, so an integer
        // field refuses it as `type`.
        private val TINY: BigDecimal = BigDecimal("1e-400")

        /**
         * The element as a decimal number, or null when it is not a JSON number or is written
         * with more than [PlanRules.MAX_NUMBER_LENGTH] characters.
         */
        fun numberOf(element: JsonElement): BigDecimal? =
            literalOf(element)
                ?.takeIf { it.length <= PlanRules.MAX_NUMBER_LENGTH }
                ?.let { NUMBER.matchEntire(it) }
                ?.let { match ->
                    val exponent = match.groupValues[EXPONENT_GROUP]
                    val mantissa = match.value.removeSuffix(exponent)
                    val negative = exponent.getOrNull(1) == '-'
                    // Leading zeros do not make an exponent large.
                    val digits = exponent.drop(1).trimStart('+', '-').trimStart('0')
                    when {
                        exponent.isEmpty() -> BigDecimal(mantissa)
                        digits.length > MAX_EXPONENT_DIGITS -> saturated(mantissa, negative)
                        else -> BigDecimal(mantissa + "e" + (if (negative) "-" else "") + digits.ifEmpty { "0" })
                    }
                }

        private fun wholeNumberOf(element: JsonElement): BigDecimal? =
            numberOf(element)?.takeIf { it.signum() == 0 || it.stripTrailingZeros().scale() <= 0 }

        private fun saturated(
            mantissa: String,
            negativeExponent: Boolean,
        ): BigDecimal {
            val zero = mantissa.all { it == '0' || it == '.' || it == '-' }
            val magnitude =
                when {
                    zero -> BigDecimal.ZERO
                    negativeExponent -> TINY
                    else -> HUGE
                }
            return if (mantissa.startsWith('-')) magnitude.negate() else magnitude
        }
    }
}
