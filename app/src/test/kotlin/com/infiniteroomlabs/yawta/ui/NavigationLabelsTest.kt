package com.infiniteroomlabs.yawta.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.infiniteroomlabs.yawta.domain.plan.PlanFixtures
import com.infiniteroomlabs.yawta.ui.log.LogUiState
import com.infiniteroomlabs.yawta.ui.plan.PlanActions
import com.infiniteroomlabs.yawta.ui.plan.PlanUiState
import com.infiniteroomlabs.yawta.ui.theme.YawtaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The bottom navigation at the largest text size on the narrowest screen (Phase 10, spec F-18, the
 * Phase 4 review gate callout of section 8): "Notes" and "Settings" broke inside the word at font
 * scale 2.0 on a 320 dp wide screen, because the bar's labels and the week strip shared one text
 * style. A label is one line that fits its item whatever the setting, in both themes, and the item
 * stays 48 dp high.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h640dp")
class NavigationLabelsTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(ComponentActivityRegistration()).around(compose)

    private val labels = listOf("Plan", "Log", "Notes", "Settings")

    private fun show(
        fontScale: Float,
        dark: Boolean,
    ) {
        val state = PlanUiState.Ready.of(PlanFixtures.samplePlan, isSample = true, today = LocalDate.of(2026, 12, 16))
        compose.setContent {
            FontScale(fontScale) {
                YawtaTheme(darkTheme = dark) {
                    YawtaApp(state, PlanActions(), log = LogUiState.Loading)
                }
            }
        }
    }

    /** The label of a navigation item (the text inside a clickable item), not a heading of a screen. */
    private fun label(text: String): SemanticsNodeInteraction =
        compose.onNode(hasText(text) and hasAnyAncestor(hasClickAction()), useUnmergedTree = true)

    /** How the label was laid out: one line means no word was broken. */
    private fun layout(text: String): TextLayoutResult {
        val result = mutableListOf<TextLayoutResult>()
        val action = label(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        compose.runOnUiThread { action.action?.invoke(result) }
        return result.single()
    }

    private fun assertLabelsFit(
        fontScale: Float,
        dark: Boolean,
    ) {
        show(fontScale, dark)

        for (text in labels) {
            label(text).assertIsDisplayed()
            val laid = layout(text)
            assertEquals("$text is on one line at font scale $fontScale", 1, laid.lineCount)
            // One line is what maxLines = 1 gives by itself; the text must also fit on it, not be cut.
            val cut = laid.multiParagraph.didExceedMaxLines || laid.hasVisualOverflow
            assertFalse("$text is cut at font scale $fontScale", cut)
        }
        // The items are tall enough to touch.
        for (text in labels) compose.onNode(hasText(text) and hasClickAction()).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun edge_at_font_scale_two_on_a_320_dp_screen_every_label_is_one_line_in_the_light_theme() =
        assertLabelsFit(2f, dark = false)

    @Test
    fun edge_at_font_scale_two_on_a_320_dp_screen_every_label_is_one_line_in_the_dark_theme() =
        assertLabelsFit(2f, dark = true)

    @Test
    fun happy_at_the_default_size_every_label_is_one_line_too() = assertLabelsFit(1f, dark = false)

    @Test
    fun happy_a_destination_is_still_reached_from_its_label_at_font_scale_two() {
        show(2f, dark = false)

        compose.onNode(hasText("Notes") and hasClickAction()).performClick()

        compose.onNodeWithText("Rules").assertIsDisplayed()
    }
}
