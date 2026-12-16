package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp

/** The smallest touch target (spec F-18). */
internal val MIN_TARGET = 48.dp

/** The frame of a card: full width, [background], and a thin [outline] (spec section 8: surface and line). */
internal fun Modifier.cardFrame(
    background: Color,
    outline: Color,
): Modifier = fillMaxWidth().background(background, CardShape).border(OUTLINE, outline, CardShape)

/**
 * Which part of a card one row of a list draws, when the card spans several rows ([cardSegment]).
 *
 * @property closedTop whether the row draws the card's rounded top edge.
 * @property closedBottom whether the row draws the card's rounded bottom edge.
 */
internal enum class CardSegment(
    val closedTop: Boolean,
    val closedBottom: Boolean,
) {
    /** The first row: the rounded top and the sides. */
    TOP(closedTop = true, closedBottom = false),

    /** A row between the first and the last: the sides only. */
    MIDDLE(closedTop = false, closedBottom = false),

    /** The last row: the sides and the rounded bottom. */
    BOTTOM(closedTop = false, closedBottom = true),

    /** A card of one row, drawn whole. */
    WHOLE(closedTop = true, closedBottom = true),
}

/**
 * The [segment] of a card's frame ([cardFrame]) that one row of a list draws, so that a card whose
 * rows are composed one at a time still reads as one card: full width, [background], and a thin
 * [outline], open at an edge where the card goes on into the next row.
 */
internal fun Modifier.cardSegment(
    segment: CardSegment,
    background: Color,
    outline: Color,
): Modifier =
    fillMaxWidth().drawBehind {
        val radius = CARD_RADIUS.toPx()
        val line = OUTLINE.toPx()
        // Past an open edge the card is drawn on beyond the row, where the clip cuts it off.
        val reach = radius + line
        val top = if (segment.closedTop) 0f else -reach
        val bottom = if (segment.closedBottom) size.height else size.height + reach
        clipRect {
            drawRoundRect(background, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(radius))
            drawRoundRect(
                color = outline,
                topLeft = Offset(line / 2, top + line / 2),
                size = Size(size.width - line, bottom - top - line),
                cornerRadius = CornerRadius(radius - line / 2),
                style = Stroke(line),
            )
        }
    }

/** The corner radius of a card. */
private val CARD_RADIUS = 14.dp

/** The width of a card's outline. */
private val OUTLINE = 1.dp

/** Cards and the today card. */
internal val CardShape = RoundedCornerShape(size = CARD_RADIUS)
