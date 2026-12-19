package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max
import kotlin.math.min

/**
 * Contrast of the colors the screens draw, in both themes (Phase 10, spec F-18, WCAG 2.1): 4.5 to 1
 * for the text and 3 to 1 for the lines and shapes that identify a control (a field's outline, an
 * empty set circle, a pill, the outline of a button). The ratios are computed from the tokens of
 * spec section 8 and the Material scheme built from them, so a changed token fails here. `line` is
 * left out of the controls on purpose: it is the divider and the card frame, which identify nothing.
 */
@RunWith(AndroidJUnit4::class)
class ContrastTest {
    private fun ratio(
        a: Color,
        b: Color,
    ): Double {
        val x = a.luminance().toDouble()
        val y = b.luminance().toDouble()
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun assertAtLeast(
        minimum: Double,
        theme: String,
        what: String,
        foreground: Color,
        background: Color,
    ) {
        val actual = ratio(foreground, background)
        assertTrue("$theme: $what is ${"%.2f".format(actual)} to 1, needs $minimum", actual >= minimum)
    }

    private fun themes() = listOf("light" to LightTokens, "dark" to DarkTokens)

    @Test
    fun happy_every_text_the_screens_draw_has_4_5_to_1_on_its_background_in_both_themes() {
        for ((name, c) in themes()) {
            assertAtLeast(TEXT, name, "ink on bg", c.ink, c.bg)
            assertAtLeast(TEXT, name, "ink on surface", c.ink, c.surface)
            assertAtLeast(TEXT, name, "ink on accentSoft", c.ink, c.accentSoft)
            assertAtLeast(TEXT, name, "muted on bg", c.muted, c.bg)
            assertAtLeast(TEXT, name, "muted on surface", c.muted, c.surface)
            assertAtLeast(TEXT, name, "muted on accentSoft", c.muted, c.accentSoft)
            assertAtLeast(TEXT, name, "accent on bg", c.accent, c.bg)
            assertAtLeast(TEXT, name, "accent on surface", c.accent, c.surface)
            assertAtLeast(TEXT, name, "accent on accentSoft", c.accent, c.accentSoft)
            assertAtLeast(TEXT, name, "onAccent on accent", c.onAccent, c.accent)
            assertAtLeast(TEXT, name, "done on surface", c.done, c.surface)
            assertAtLeast(TEXT, name, "bg on ink (the timer bar and the snackbar)", c.bg, c.ink)
        }
    }

    @Test
    fun happy_every_outline_that_identifies_a_control_has_3_to_1_against_the_screen_and_the_card() {
        for ((name, c) in themes()) {
            // The empty set circle, the unselected sets pill and day buttons, the outlined and step buttons.
            assertAtLeast(CONTROL, name, "muted outline on bg", c.muted, c.bg)
            assertAtLeast(CONTROL, name, "muted outline on surface", c.muted, c.surface)
            // The filled set circle and the selected pill and day, the today outline.
            assertAtLeast(CONTROL, name, "done on surface", c.done, c.surface)
            assertAtLeast(CONTROL, name, "ink on surface", c.ink, c.surface)
            assertAtLeast(CONTROL, name, "accent on surface", c.accent, c.surface)
        }
    }

    @Test
    fun happy_the_material_roles_the_components_use_meet_the_same_ratios() {
        for ((name, tokens, dark) in listOf(Triple("light", LightTokens, false), Triple("dark", DarkTokens, true))) {
            val scheme = colorSchemeOf(tokens, dark)
            assertAtLeast(TEXT, name, "primary button text", scheme.onPrimary, scheme.primary)
            assertAtLeast(
                TEXT,
                name,
                "navigation icon on its indicator",
                scheme.onSecondaryContainer,
                scheme.secondaryContainer,
            )
            assertAtLeast(TEXT, name, "the refusal (error) on the screen", scheme.error, scheme.background)
            assertAtLeast(TEXT, name, "the refusal (error) on a card", scheme.error, scheme.surface)
            assertAtLeast(CONTROL, name, "the text field's outline on the screen", scheme.outline, scheme.background)
            assertAtLeast(CONTROL, name, "the text field's outline on a card", scheme.outline, scheme.surface)
            assertAtLeast(TEXT, name, "variant text on a card", scheme.onSurfaceVariant, scheme.surface)
        }
    }

    @Test
    fun corner_the_divider_color_is_not_used_to_identify_a_control_it_would_not_reach_3_to_1() {
        // The reason the control outlines are `muted`: `line` is a decoration, and well below 3 to 1.
        for ((name, c) in themes()) {
            assertTrue("$name: line on bg", ratio(c.line, c.bg) < CONTROL)
            assertTrue("$name: line on surface", ratio(c.line, c.surface) < CONTROL)
        }
    }

    private companion object {
        const val TEXT = 4.5
        const val CONTROL = 3.0
    }
}
