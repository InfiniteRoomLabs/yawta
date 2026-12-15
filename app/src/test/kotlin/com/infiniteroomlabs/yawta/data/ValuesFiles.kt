package com.infiniteroomlabs.yawta.data

import java.time.LocalDate

/**
 * Progress files made of many days of tracked values, for the limits tests. A day holds at most
 * 200 items' values (the store drops the rest on read), so a file near a limit has many days.
 */
internal object ValuesFiles {
    const val PLAN = "sample-week"
    private const val ID_CHARS = 4
    private const val ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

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
     * A progress file of [days] days, each with [itemsPerDay] items of [idChars]-character ids and
     * one field each, and [fillers] counts of the first day (`"<id>":1`) that make the file the
     * size or the number of values a test needs. The file holds `3 + days * (3 + 2 * itemsPerDay)`
     * JSON values, and one more for each filler.
     */
    fun text(
        days: Int,
        itemsPerDay: Int = 200,
        idChars: Int = ID_CHARS,
        fillers: List<String> = emptyList(),
    ): String {
        val items = (0 until itemsPerDay).joinToString(",") { "\"${idOf(it, idChars)}\":{\"w\":1}" }
        val counts = fillers.joinToString(",") { "\"$it\":1" }
        val day = { index: Int, extra: String -> "\"${dateOf(index)}\":{\"items\":{$extra},\"values\":{$items}}" }
        val all = (0 until days).joinToString(",") { day(it, if (it == 0) counts else "") }
        return """{"version":1,"plans":{"$PLAN":{$all}}}"""
    }

    /** The number of JSON values of [text(days, itemsPerDay)] with no fillers. */
    fun values(
        days: Int,
        itemsPerDay: Int = 200,
    ): Int = 3 + days * (3 + 2 * itemsPerDay)
}
