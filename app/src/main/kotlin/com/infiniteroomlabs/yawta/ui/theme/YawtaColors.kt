package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.toColorInt

/**
 * The design tokens of spec section 8, one set per theme.
 *
 * @property bg the screen background.
 * @property surface cards.
 * @property ink text, the selected day, the timer bar.
 * @property muted cues and meta text.
 * @property line dividers and outlines.
 * @property accent the today card, dose text, the today outline.
 * @property accentSoft timer start buttons.
 * @property onAccent text on [accent].
 * @property done filled circles, done buttons, progress, and nothing else.
 */
@Immutable
data class YawtaColors(
    val bg: Color,
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val done: Color,
)

/** The light theme's tokens. */
val LightTokens =
    YawtaColors(
        bg = token("#f3f1f6"),
        surface = token("#ffffff"),
        ink = token("#1e1929"),
        muted = token("#5f5870"),
        line = token("#dcd6e4"),
        accent = token("#a12d66"),
        accentSoft = token("#f5e1ec"),
        onAccent = token("#ffffff"),
        done = token("#1c7557"),
    )

/** The dark theme's tokens. */
val DarkTokens =
    YawtaColors(
        bg = token("#16131c"),
        surface = token("#201c29"),
        ink = token("#eee9f4"),
        muted = token("#a69fb6"),
        line = token("#37313f"),
        accent = token("#f08bb8"),
        accentSoft = token("#3b2231"),
        onAccent = token("#24101a"),
        done = token("#70d1ac"),
    )

/** The tokens of the theme in use; [YawtaTheme] provides them. */
val LocalYawtaColors = staticCompositionLocalOf { LightTokens }

/** A color token written as in spec section 8 (`#rrggbb`). */
private fun token(hex: String): Color = Color(hex.toColorInt())
