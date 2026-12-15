package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import kotlinx.serialization.json.JsonElement
import java.math.BigDecimal

/** How the progress store reads a tracked value (spec section 6, F-20) out of a store file. */
internal object TrackedNumbers {
    private val MAX = BigDecimal.valueOf(TrackedValues.MAX)

    /**
     * [element] as a tracked value: a number from 0 to 100000, kept with two decimals, or null
     * when it is anything else (text, a negative number, a number above the range, too long, not a
     * number). It is read by the rule counts are read by ([StoreFiles.wholeNumber]): RFC 8259
     * numbers only, written with at most [StoreFiles.MAX_NUMBER_CHARS] characters, and one whose
     * exponent has more than six digits never reaches [BigDecimal] with it, so it reads as far
     * outside the range (or, with a negative exponent, as zero). The range is checked on the decimal
     * before it becomes a double, and both halves of the check matter: `-1e-400` would become `-0.0`
     * and `100000.004` would round onto the limit, and neither is a number from 0 to 100000 as
     * written (spec section 6). A kept number is then rounded through a double; typed text is
     * rounded on its decimal text instead ([TrackedValues.parse]).
     */
    fun read(element: JsonElement?): Double? {
        val number = storeDecimalOf(element)
        return when {
            number == null -> null
            number.signum() < 0 || number > MAX -> null
            else -> TrackedValues.normalized(number.toDouble())
        }
    }
}
