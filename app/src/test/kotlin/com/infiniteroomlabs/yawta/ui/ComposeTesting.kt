package com.infiniteroomlabs.yawta.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals

/** [content] with text scaled by [fontScale], as the system font size setting scales it (spec F-18). */
@Composable
fun FontScale(
    fontScale: Float,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), content = content)
}

/**
 * Fails when a text on screen is clipped or cut off: a line that reaches past the width the text
 * was given, text taller than its height, or lines dropped by a line limit. `hasVisualOverflow`
 * cannot say this: Compose lays a short line out in a paragraph as wide as the constraint and
 * then reports the text's own, narrower size, so every short single line would count. With
 * [within], only the texts inside the nodes it matches count; a text that [ellipsized] names may
 * drop lines past its line limit (the timer bar's label ends in an ellipsis on purpose), but never
 * reach past its width or height.
 */
fun ComposeTestRule.assertNoTextOverflows(
    within: SemanticsMatcher? = null,
    ellipsized: (String) -> Boolean = { false },
) {
    val texts = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
    val clipped =
        onAllNodes(within?.let { texts and hasAnyAncestor(it) } ?: texts)
            .fetchSemanticsNodes()
            .flatMap { node ->
                val results = mutableListOf<TextLayoutResult>()
                val laidOut = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
                check(laidOut) { "no text layout for node ${node.id}" }
                results
                    .filter { it.isClipped(allowEllipsis = ellipsized(it.layoutInput.text.text)) }
                    .map { "${it.layoutInput.text.text} (${it.size})" }
            }
    assertEquals("texts that overflow their bounds", emptyList<String>(), clipped)
}

/**
 * [text] as the app writes plan text into one of its own sentences, in a first-strong isolate.
 * Built from code points, so no direction control is written into a source file (ktlint rewrites
 * an escape into the raw character), and independent of the production `isolate`.
 */
internal fun iso(text: String): String = "${Char(FIRST_STRONG_ISOLATE)}$text${Char(POP_DIRECTIONAL_ISOLATE)}"

private const val FIRST_STRONG_ISOLATE = 0x2068
private const val POP_DIRECTIONAL_ISOLATE = 0x2069

private fun TextLayoutResult.isClipped(allowEllipsis: Boolean = false): Boolean {
    val tolerance = 1f
    val wider = (0 until lineCount).any { getLineRight(it) > size.width + tolerance || getLineLeft(it) < -tolerance }
    val taller = multiParagraph.height > size.height + tolerance
    return wider || taller || (multiParagraph.didExceedMaxLines && !allowEllipsis)
}

/**
 * Presses the confirmation's Import button once it answers: it stays disabled for a moment after a
 * question appears (spec F-14), so a tap meant for a question that was replaced cannot confirm it.
 */
fun ComposeTestRule.confirmImport() {
    val import = hasText("Import") and hasClickAction()
    waitUntil(CONFIRM_WAIT_MS) { onAllNodes(import and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithText("Import").performClick()
}

private const val CONFIRM_WAIT_MS = 5_000L
