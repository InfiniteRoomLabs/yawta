package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The frame of a card: full width, [background], and a thin [outline] (spec section 8: surface and line). */
internal fun Modifier.cardFrame(
    background: Color,
    outline: Color,
): Modifier = fillMaxWidth().background(background, CardShape).border(1.dp, outline, CardShape)

/** Cards and the today card. */
internal val CardShape = RoundedCornerShape(size = 14.dp)
