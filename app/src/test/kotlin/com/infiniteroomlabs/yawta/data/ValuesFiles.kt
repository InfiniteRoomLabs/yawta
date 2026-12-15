package com.infiniteroomlabs.yawta.data

import com.infiniteroomlabs.yawta.domain.progress.TrackedValues
import org.junit.Assert.assertTrue
import java.time.LocalDate

/**
 * Progress files made of many days of tracked values, for the limits tests. A day holds at most
 * 200 items' values (the store drops the rest on read), so a file near a limit has many days.
 */
internal object ValuesFiles {
    const val PLAN = "sample-week"
    private const val ID_CHARS = 4
    private const val ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

    /** The days of the file at the value bound: 3 + 620 * 403 = 249863 values. */
    const val DAYS_AT_THE_VALUE_BOUND = 620

    /** The filler counts that bring the file at the value bound to exactly the bound. */
    const val FILLERS_AT_THE_VALUE_BOUND = 137

    /** The date of day [index] of a file: 2000-01-01 and on. */
    fun dateOf(index: Int): LocalDate = LocalDate.of(2000, 1, 1).plusDays(index.toLong())

    /** An id of [chars] characters for [index]: four characters of the index, behind `a`s. */
    fun idOf(
        index: Int,
        chars: Int = ID_CHARS,
    ): String {
        var rest = index
        val tail =
            buildString {
                repeat(ID_CHARS) {
                    append(ID_ALPHABET[rest % ID_ALPHABET.length])
                    rest /= ID_ALPHABET.length
                }
            }
        return "a".repeat(chars - ID_CHARS) + tail
    }

    /**
     * A progress file of [days] days, each with the most items a day keeps
     * ([TrackedValues.MAX_ITEMS_PER_DAY]) of [idChars]-character ids and one field each, and
     * [fillers] counts of the first day (`"<id>":1`) that make the file the size or the number of
     * values a test needs. The file holds `3 + days * (3 + 2 * 200)` JSON values, and one more for
     * each filler.
     */
    fun text(
        days: Int,
        idChars: Int = ID_CHARS,
        fillers: List<String> = emptyList(),
    ): String {
        val items =
            (0 until TrackedValues.MAX_ITEMS_PER_DAY).joinToString(",") { "\"${idOf(it, idChars)}\":{\"w\":1}" }
        val counts = fillers.joinToString(",") { "\"$it\":1" }
        val day = { index: Int, extra: String -> "\"${dateOf(index)}\":{\"items\":{$extra},\"values\":{$items}}" }
        val all = (0 until days).joinToString(",") { day(it, if (it == 0) counts else "") }
        return """{"version":1,"plans":{"$PLAN":{$all}}}"""
    }

    /**
     * A file of exactly [StoreFiles.MAX_VALUES] values in the shape a plan can make: the densest
     * file the limits allow in this shape.
     */
    fun atTheValueBound(): String =
        text(DAYS_AT_THE_VALUE_BOUND, fillers = List(FILLERS_AT_THE_VALUE_BOUND) { idOf(it) }).also {
            assertTrue(jsonValuesAtMost(it, StoreFiles.MAX_VALUES) && !jsonValuesAtMost(it, StoreFiles.MAX_VALUES - 1))
        }
}
