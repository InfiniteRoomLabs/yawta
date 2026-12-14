package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.infiniteroomlabs.yawta.R

/**
 * The display face (spec section 8): Bricolage Grotesque, for headings and numbers. Bundled as
 * static font files with their license (`assets/licenses/fonts`).
 */
val DisplayFont =
    FontFamily(
        Font(R.font.bricolage_grotesque_bold, FontWeight.Bold),
        Font(R.font.bricolage_grotesque_extrabold, FontWeight.ExtraBold),
    )

/** The body face (spec section 8): Atkinson Hyperlegible. */
val BodyFont =
    FontFamily(
        Font(R.font.atkinson_hyperlegible_regular, FontWeight.Normal),
        Font(R.font.atkinson_hyperlegible_bold, FontWeight.Bold),
    )

/**
 * The type scale, after the reference page (`docs/reference/plan-viewer.html`): the plan name in
 * [Typography.displaySmall], section titles in [Typography.headlineSmall], block titles in
 * [Typography.titleMedium], item names in [Typography.titleSmall], running text in
 * [Typography.bodyLarge], cues and meta text in [Typography.bodyMedium], and the week strip in
 * [Typography.labelMedium] (day) and [Typography.labelSmall] (day type).
 */
val YawtaTypography =
    Typography(
        displaySmall = display(FontWeight.ExtraBold, size = 38, lineHeight = 44).copy(letterSpacing = (-0.02).em),
        headlineSmall = display(FontWeight.Bold, size = 21, lineHeight = 25),
        titleMedium = display(FontWeight.Bold, size = 18, lineHeight = 21),
        titleSmall = body(FontWeight.Bold, size = 17, lineHeight = 21),
        bodyLarge = body(FontWeight.Normal, size = 17, lineHeight = 25),
        bodyMedium = body(FontWeight.Normal, size = 15, lineHeight = 22),
        labelLarge = body(FontWeight.Bold, size = 14, lineHeight = 20),
        labelMedium = display(FontWeight.Bold, size = 15, lineHeight = 18),
        labelSmall = body(FontWeight.Normal, size = 12, lineHeight = 16),
    )

private fun display(
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
) = TextStyle(fontFamily = DisplayFont, fontWeight = weight, fontSize = size.sp, lineHeight = lineHeight.sp)

private fun body(
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
) = TextStyle(fontFamily = BodyFont, fontWeight = weight, fontSize = size.sp, lineHeight = lineHeight.sp)
