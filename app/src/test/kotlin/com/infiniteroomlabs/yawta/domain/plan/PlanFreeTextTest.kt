package com.infiniteroomlabs.yawta.domain.plan

import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.found
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.parse
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.planOf
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures.sample
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The lead decision of 2026-12-14 (spec section 5): the free-text fields an author writes by hand
 * allow a line feed and a tab; every other control character is still refused everywhere, and
 * names, labels, ids, and units stay on one line.
 */
class PlanFreeTextTest {
    private val cue = "/blocks/strength-circuit/items/0/cue"
    private val footnote = "/notes/0/blocks/1/text"

    /** Every field of the sample that is free text, by JSON pointer. */
    private val freeText =
        listOf(
            "/summary",
            "/dayTypes/strength/summary",
            cue,
            "/notes/0/blocks/0/entries/0/text",
            footnote,
            "/notes/2/blocks/2/text",
            "/notes/3/blocks/0/entries/0/text",
        )

    /** Every field of the sample that holds a name, a label, a unit, or other short text. */
    private val singleLine =
        listOf(
            "/name",
            "/tagline",
            "/setsOption/label",
            "/setsOption/choices/0/label",
            "/dayTypes/strength/label",
            "/blocks/strength-circuit/title",
            "/blocks/strength-circuit/meta",
            "/blocks/strength-circuit/items/0/name",
            "/blocks/strength-circuit/items/0/dose",
            "/blocks/strength-circuit/items/0/track/0/label",
            "/blocks/strength-circuit/items/0/track/0/unit",
            "/notes/0/title",
            "/notes/0/blocks/0/entries/0/lead",
            "/notes/2/blocks/0/text",
            "/notes/2/blocks/4/lead",
            "/notes/3/blocks/0/entries/0/term",
        )

    @Test
    fun happy_a_line_feed_and_a_tab_are_kept_in_every_free_text_field() {
        for (at in freeText) {
            val value = "first line\n\tsecond line"

            assertEquals(at, emptyList<Pair<String, String>>(), found(sample().edit(at, str(value))))
        }
        val plan = planOf(parse(sample().edit(cue, str("Hold it.\nBreathe out.\tSlowly."))))
        assertEquals(
            "Hold it.\nBreathe out.\tSlowly.",
            plan.blocks
                .getValue("strength-circuit")
                .items
                .first()
                .cue,
        )
    }

    @Test
    fun happy_a_plan_summary_with_blank_lines_keeps_them() {
        val plan = planOf(parse(sample().edit("/summary", str("One.\n\nTwo."))))

        assertEquals("One.\n\nTwo.", plan.summary)
    }

    @Test
    fun sad_a_line_feed_or_a_tab_in_a_name_label_unit_or_id_is_refused() {
        for (at in singleLine) {
            for (control in listOf("\n", "\t")) {
                assertEquals(
                    "$at ${control[0].code}",
                    listOf(at to PlanRules.CHARACTERS),
                    found(sample().edit(at, str("a${control}b"))),
                )
            }
        }
        // An id and a day type key are slugs: a line feed fails the pattern.
        assertEquals(
            listOf("/blocks/strength-circuit/items/0/id" to "pattern"),
            found(sample().edit("/blocks/strength-circuit/items/0/id", str("a\nb"))),
        )
    }

    @Test
    fun sad_a_carriage_return_is_refused_even_in_free_text() {
        for (at in freeText) {
            assertEquals(at, listOf(at to PlanRules.CHARACTERS), found(sample().edit(at, str("a\r\nb"))))
        }
    }

    @Test
    fun raging_every_other_control_character_is_still_refused_in_free_text() {
        // C0 controls other than line feed and tab, DEL, and C1 controls, all written as escapes.
        val controls = (0x00..0x1F).filter { it != 0x0A && it != 0x09 } + listOf(0x7F, 0x80, 0x85, 0x9F)
        for (at in freeText) {
            for (code in controls) {
                val text = withEscape(at, "a${jsonEscape(code)}b")

                assertEquals("$at $code", listOf(at to PlanRules.CHARACTERS), found(text))
            }
        }
    }

    @Test
    fun raging_a_line_or_paragraph_separator_is_refused_in_free_text_and_in_a_name() {
        // U+2028 and U+2029 are not control characters, but a layout may break a line at them; the
        // line feed is the one break, so they are refused in a single-line field and in free text.
        for (at in freeText + "/name") {
            for (code in listOf(0x2028, 0x2029)) {
                val text = withEscape(at, "a${jsonEscape(code)}b")

                assertEquals("$at $code", listOf(at to PlanRules.CHARACTERS), found(text))
            }
        }
    }

    @Test
    fun raging_a_lone_surrogate_is_still_refused_in_free_text() {
        for (at in freeText) {
            val text = withEscape(at, "a${jsonEscape(0xD800)}b")

            assertEquals(at, listOf(at to PlanRules.CHARACTERS), found(text))
        }
    }

    @Test
    fun edge_free_text_of_only_line_breaks_is_valid_and_one_character_long_at_least() {
        assertEquals(emptyList<Pair<String, String>>(), found(sample().edit(cue, str("\n"))))
        assertEquals(listOf(cue to "minLength"), found(sample().edit(cue, str(""))))
    }

    @Test
    fun edge_line_breaks_count_toward_the_length_limit() {
        val limit = SchemaLimits.TEXT

        assertEquals(emptyList<Pair<String, String>>(), found(sample().edit(cue, str("\n".repeat(limit)))))
        assertEquals(listOf(cue to "maxLength"), found(sample().edit(cue, str("\n".repeat(limit + 1)))))
    }

    @Test
    fun corner_direction_controls_stay_allowed_next_to_a_line_feed() {
        val text = "${Char(0x202E)}abc\ndef${Char(0x2069)}"

        assertEquals(emptyList<Pair<String, String>>(), found(sample().edit(cue, str(text))))
    }

    @Test
    fun corner_a_line_feed_in_free_text_does_not_hide_a_control_character_after_it() {
        // A real line feed, then the escape of ESC, written into the file text.
        val text = sample().edit(cue, str("fine\nstill fine\nMARK")).toString().replace("MARK", jsonEscape(0x1B))

        assertEquals(listOf(cue to PlanRules.CHARACTERS), found(text))
    }

    /** The sample's file text with the string at [at] holding [escaped], JSON escapes included. */
    private fun withEscape(
        at: String,
        escaped: String,
    ): String = sample().edit(at, str("MARK")).toString().replace("MARK", escaped)

    private fun jsonEscape(code: Int): String = "\\" + "u" + code.toString(HEX).padStart(4, '0')

    private companion object {
        const val HEX = 16
    }
}
