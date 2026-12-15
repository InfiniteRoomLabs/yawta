package com.infiniteroomlabs.yawta.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The value count of a store file (spec section 6, callout of 2026-12-15): every member and every
 * element at any depth, read from the text before anything is built.
 */
class StoreFilesTest {
    /** The count [jsonValuesAtMost] finds in [text]: the smallest limit it accepts. */
    private fun countOf(text: String): Int = (0..MAX_SEARCH).first { jsonValuesAtMost(text, it) }

    @Test
    fun happy_members_and_elements_are_counted_at_every_depth() {
        val cases =
            listOf(
                "{}" to 0,
                "[]" to 0,
                "{ }" to 0,
                "[\n]" to 0,
                """{"a":1}""" to 1,
                "[0,0,0]" to 3,
                """{"a":[1,2],"b":{}}""" to 4,
                """{ "a" : 1 , "b" : { "c" : [ ] } }""" to 3,
                """{"version":1,"plans":{"p":{"2026-12-16":{"items":{"a":1,"b":2}}}}}""" to 7,
            )

        for ((text, expected) in cases) assertEquals(text, expected, countOf(text))
    }

    @Test
    fun edge_commas_and_brackets_inside_strings_are_not_values() {
        val cases =
            listOf(
                """{"a":"x,y,{[","b":"]}"}""" to 2,
                """{"a\",b":",\\",",":"\"[,"}""" to 2,
                """["\\\\",","]""" to 2,
            )

        for ((text, expected) in cases) assertEquals(text, expected, countOf(text))
    }

    @Test
    fun raging_text_that_is_not_json_is_counted_without_failing() {
        // Counted the same way; the parser refuses it afterwards.
        val cases =
            listOf(
                "" to 0,
                "," to 1,
                "[" to 0,
                "[1" to 1,
                """{"a":"never closed, [""" to 1,
                """["\""" to 1,
            )

        for ((text, expected) in cases) assertEquals(text, expected, countOf(text))
    }

    @Test
    fun edge_a_count_equal_to_the_limit_passes_and_one_more_does_not() {
        val text = "[" + List(1_000) { "0" }.joinToString(",") + "]"

        assertTrue(jsonValuesAtMost(text, 1_000))
        assertFalse(jsonValuesAtMost(text, 999))
        assertFalse(jsonValuesAtMost(text, 0))
    }

    private companion object {
        const val MAX_SEARCH = 2_000
    }
}
