package com.infiniteroomlabs.yawta.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** The Material color scheme built from [tokens], so Material components take the same colors. */
fun colorSchemeOf(
    tokens: YawtaColors,
    dark: Boolean,
): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = tokens.accent,
        onPrimary = tokens.onAccent,
        secondaryContainer = tokens.accentSoft,
        onSecondaryContainer = tokens.accent,
        background = tokens.bg,
        onBackground = tokens.ink,
        surface = tokens.surface,
        onSurface = tokens.ink,
        surfaceContainer = tokens.surface,
        onSurfaceVariant = tokens.muted,
        // The outline of a control (a text field) needs 3:1 against the screen (WCAG 1.4.11); `line` is for dividers.
        outline = tokens.muted,
        outlineVariant = tokens.line,
        // The snackbar: ink is the token for such bars (spec section 8), with bg text on it.
        inverseSurface = tokens.ink,
        inverseOnSurface = tokens.bg,
    )
}

/**
 * The app theme (spec F-19): light or dark from the tokens of spec section 8, following the
 * system setting unless [darkTheme] says otherwise; no dynamic color.
 */
@Composable
fun YawtaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) DarkTokens else LightTokens
    CompositionLocalProvider(LocalYawtaColors provides tokens) {
        MaterialTheme(
            colorScheme = colorSchemeOf(tokens, darkTheme),
            typography = YawtaTypography,
            content = content,
        )
    }
}
