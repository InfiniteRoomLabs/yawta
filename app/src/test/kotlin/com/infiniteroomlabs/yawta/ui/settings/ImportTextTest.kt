package com.infiniteroomlabs.yawta.ui.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The text of a refusal: one per rule, and a path that is safe to show. */
@RunWith(AndroidJUnit4::class)
class ImportTextTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun happy_every_rule_has_its_own_text_that_formats_with_its_numbers() {
        val texts = mutableSetOf<String>()
        val general = context.getString(problemText(null).id)
        for (rule in PlanRule.entries) {
            val problem = problemText(rule)
            val text = problem.number?.let { context.getString(problem.id, it) } ?: context.getString(problem.id)

            assertTrue("$rule has no text of its own", text != general)
            assertFalse("$rule has a placeholder left: $text", text.contains("%"))
            assertTrue("$rule shares its text with another rule: $text", texts.add(text))
        }
    }

    @Test
    fun sad_an_unknown_rule_has_a_general_text() {
        val general = context.getString(problemText(null).id)

        assertEquals("The file breaks a rule of the plan format.", general)
    }

    @Test
    fun happy_a_short_ordinary_path_is_shown_as_it_is() {
        assertEquals("/blocks/strength-circuit/items/0/id", displayPath("/blocks/strength-circuit/items/0/id"))
        assertEquals("", displayPath(""))
    }

    @Test
    fun edge_a_path_of_exactly_the_limit_is_whole_and_one_more_is_cut() {
        val exact = "/" + "a".repeat(MAX_SHOWN_PATH - 1)

        assertEquals(exact, displayPath(exact))
        assertEquals(exact + "...", displayPath(exact + "b"))
    }

    @Test
    fun raging_control_and_direction_characters_are_written_out() {
        assertEquals("/a\\u0007b", displayPath("/a\u0007b"))
        assertEquals("/\\u202e\\u2066x\\u2069", displayPath("/${Char(0x202E)}${Char(0x2066)}x${Char(0x2069)}"))
        assertEquals("/\\u200f/\\u0085\\u2028", displayPath("/${Char(0x200F)}/\u0085${Char(0x2028)}"))
        assertEquals("/a\\u0020b", displayPath("/a b"))
    }

    @Test
    fun raging_a_lone_surrogate_and_a_private_use_character_are_written_out() {
        assertEquals("/\\ud800x", displayPath("/\uD800x"))
        assertEquals("/\\ue000", displayPath("/${Char(0xE000)}"))
    }

    @Test
    fun edge_letters_of_other_scripts_and_emoji_are_shown_as_they_are() {
        assertEquals(
            "/${Char(0x00E9)}${Char(0x4E2D)}/${String(Character.toChars(0x1F600))}",
            displayPath("/${Char(0x00E9)}${Char(0x4E2D)}/${String(Character.toChars(0x1F600))}"),
        )
    }

    @Test
    fun raging_a_hundred_thousand_characters_are_cut_to_the_limit_and_never_inside_a_surrogate_pair() {
        val long = "/" + "${String(Character.toChars(0x1F600))}".repeat(HUGE)

        val shown = displayPath(long)

        assertTrue(shown.endsWith("..."))
        assertTrue(shown.length <= MAX_SHOWN_PATH + "...".length)
        assertFalse("no half of a pair", shown.removeSuffix("...").last().isHighSurrogate())
    }

    @Test
    fun raging_escapes_do_not_make_the_shown_path_longer_than_the_limit() {
        val shown = displayPath("\u0007".repeat(HUGE))

        assertTrue(shown.length <= MAX_SHOWN_PATH + "...".length)
        assertTrue(shown.endsWith("..."))
    }

    private companion object {
        const val HUGE = 100_000
    }
}
