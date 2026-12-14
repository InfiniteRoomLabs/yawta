package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.errorsOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.found
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.parse
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.planOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hostile input (spec section 5, Appendix B "raging"): the parser never
 * throws, and each case is refused with the rule that names what is wrong.
 * Escapes are written as JSON escapes in the file text, never as raw
 * characters in this source.
 */
class PlanHostileInputTest {
    @Test
    fun raging_a_five_megabyte_file_is_refused_by_its_size_alone() {
        val bytes = ByteArray(5 * 1024 * 1024) { '['.code.toByte() }

        assertEquals(listOf("" to "V-08"), found(bytes))
    }

    @Test
    fun raging_nesting_one_hundred_thousand_levels_deep_is_refused_before_the_json_parser() {
        // 100000 levels fit in the size limit only as arrays of arrays.
        val arrays = "[".repeat(100_000) + "]".repeat(100_000)
        val objects = "{\"a\":".repeat(40_000) + "1" + "}".repeat(40_000)

        assertEquals(listOf("/0".repeat(PlanRules.MAX_DEPTH) to PlanRules.DEPTH), found(arrays))
        assertEquals(listOf("/a".repeat(PlanRules.MAX_DEPTH) to PlanRules.DEPTH), found(objects))
    }

    @Test
    fun raging_the_depth_error_points_where_the_nesting_went_too_deep() {
        val lead = "/notes/0/blocks/0/entries/0/lead"
        val deep = sample().edit(lead, deepArray(PlanRules.MAX_DEPTH))

        // The lead sits seven levels deep, so its ninth nested array is one level too many.
        assertEquals(listOf(lead + "/0".repeat(9) to PlanRules.DEPTH), found(deep))
    }

    @Test
    fun raging_ten_thousand_items_are_refused_without_reading_them_all() {
        val items = (1..10_000).joinToString(",") { "{\"id\":\"i$it\",\"name\":\"n\",\"kind\":\"check\"}" }
        val text = "{\"blocks\":{\"b\":{\"title\":\"t\",\"items\":[$items]}}}"

        assertEquals(listOf("" to "V-08"), found(text))
    }

    @Test
    fun raging_control_characters_and_lone_surrogates_in_text_are_refused() {
        val values =
            listOf(
                "a" + jsonEscape(0x0000) + "b",
                "line" + jsonEscape(0x000A) + "break",
                jsonEscape(0x001B) + "[31m",
                "del" + jsonEscape(0x007F),
                "c1" + jsonEscape(0x0085),
                "high" + jsonEscape(0xD800),
                jsonEscape(0xDC00) + "low first",
                jsonEscape(0xDC00) + jsonEscape(0xD800),
            )
        for (value in values) {
            assertEquals("'$value'", listOf("/name" to PlanRules.CHARACTERS), found(withName(value)))
        }
    }

    @Test
    fun raging_an_escaped_surrogate_pair_is_one_character_and_valid() {
        val name = planOf(parse(withName(jsonEscape(0xD83D) + jsonEscape(0xDE00)))).name

        assertEquals(String(Character.toChars(0x1F600)), name)
    }

    @Test
    fun raging_negative_and_overflowing_numbers_are_range_errors() {
        val at = "/defaultRestSeconds"
        val cases =
            mapOf(
                "99999999999999999999999999" to "maximum",
                "-99999999999999999999999999" to "minimum",
                "2147483648" to "maximum",
                "-2147483649" to "minimum",
                "1e400" to "maximum",
                "1e999999999999" to "maximum",
                "-1e999999999999" to "minimum",
                "1e-999999999999" to "type",
                "0.5" to "type",
            )
        for ((literal, rule) in cases) {
            assertEquals(literal, listOf(at to rule), found(sample().edit(at, rawNumber(literal))))
        }
    }

    @Test
    fun raging_an_extreme_exponent_on_a_decimal_field_is_judged_by_its_sign() {
        val step = "/blocks/walk-day/items/0/track/0/step"
        val start = "/blocks/walk-day/items/0/track/0/start"

        assertEquals(listOf(step to "maximum"), found(sample().edit(step, rawNumber("1e99999999"))))
        assertEquals(listOf(start to "minimum"), found(sample().edit(start, rawNumber("-1e-99999999"))))
        assertTrue(planOf(parse(sample().edit(step, rawNumber("1e-99999999")))).itemCount > 0)
    }

    @Test
    fun raging_a_zero_with_an_extreme_exponent_is_still_zero() {
        val rest = planOf(parse(sample().edit("/defaultRestSeconds", rawNumber("0e999999999999"))))
        val start = "/blocks/walk-day/items/0/track/0/start"
        val field = planOf(parse(sample().edit(start, rawNumber("-0.000e-999999999999")))).blocks.getValue("walk-day")

        assertEquals(0, rest.defaultRestSeconds)
        assertEquals(0.0, field.items[0].track[0].start ?: -1.0, 0.0)
    }

    @Test
    fun raging_bytes_that_are_not_utf8_are_refused() {
        val cases =
            listOf(
                byteArrayOf(0xC3.toByte(), 0x28),
                byteArrayOf('{'.code.toByte(), 0xFF.toByte(), '}'.code.toByte()),
                // A UTF-16 surrogate encoded as UTF-8 (CESU-8), which UTF-8 forbids.
                byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()),
            )
        for (bytes in cases) {
            assertEquals(listOf("" to PlanRules.ENCODING), found(bytes))
        }
    }

    @Test
    fun raging_a_property_named_twice_is_refused_also_when_escaped() {
        // JsonObject.toString() writes compact JSON, without spaces.
        val name = "\"name\":\"Sample Week\""
        val plain = sample().toString().replaceFirst(name, "$name, $name")
        val escaped = sample().toString().replaceFirst(name, "$name, \"n" + jsonEscape('a'.code) + "me\": \"Other\"")

        assertTrue(name in sample().toString())
        assertEquals(listOf("/name" to PlanRules.DUPLICATE_KEY), found(plain))
        assertEquals(listOf("/name" to PlanRules.DUPLICATE_KEY), found(escaped))
    }

    @Test
    fun raging_a_duplicate_inside_an_array_points_at_its_element() {
        val catCow = "\"id\":\"cat-cow\""
        val text = sample().toString().replace(catCow, "$catCow, \"kind\": \"check\"")

        assertTrue(catCow in sample().toString())
        assertEquals(listOf("/blocks/daily-mobility/items/1/kind" to PlanRules.DUPLICATE_KEY), found(text))
    }

    @Test
    fun raging_text_that_only_looks_like_a_repeated_key_is_not_one() {
        val cue = "say \\\"name\\\": twice, \\\"name\\\": \\\\ and \\/ end " + jsonEscape(0x00E9)
        val text = sample().edit("/blocks/walk-day/items/0/cue", str("CUE")).toString().replace("CUE", cue)
        val read = planOf(parse(text)).blocks.getValue("walk-day").items[0]

        assertEquals("say \"name\": twice, \"name\": \\ and / end " + Char(0x00E9), read.cue)
    }

    @Test
    fun raging_malformed_escapes_and_unterminated_text_do_not_throw() {
        val cases =
            listOf(
                "{\"a\\",
                "{\"a\\u12",
                "{\"a\\uZZZZ\": 1}",
                "{\"a\\q\": 1}",
                "{\"a\": \"unterminated",
                "]]]]}}}}",
                "{\"week\": NaN}",
                "{\"week\": Infinity}",
                "{\"schemaVersion\": 1, \"id\": hello}",
            )
        for (text in cases) {
            assertTrue("'$text' must be refused", errorsOf(parse(text)).isNotEmpty())
        }
    }

    /** The sample plan's text with its name written as [jsonText], which may hold escapes. */
    private fun withName(jsonText: String): String {
        val text = sample().edit("/name", str("PLACEHOLDER")).toString()
        return text.replace("PLACEHOLDER", jsonText)
    }

    /** `[[[...]]]` nested [depth] levels, as a JSON tree. */
    private fun deepArray(depth: Int) = rawNumber("[".repeat(depth) + "]".repeat(depth))

    /** A JSON unicode escape (backslash, u, four hex digits), built at run time. */
    private fun jsonEscape(code: Int): String = "\\" + "u" + code.toString(HEX).padStart(4, '0')

    private companion object {
        const val HEX = 16
    }
}
