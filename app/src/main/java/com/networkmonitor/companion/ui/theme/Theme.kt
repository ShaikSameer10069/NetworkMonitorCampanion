package com.networkmonitor.companion.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * The desktop reaches its colours through a global theme() accessor
 * (theme.h); Compose's equivalent is a CompositionLocal, so screens can read
 * the same palette without every one of them re-deriving it from
 * isSystemInDarkTheme().
 */
val LocalPalette = staticCompositionLocalOf { LightPalette }

/**
 * Maps the desktop palette onto Material 3's colour slots so the stock
 * widgets this app does use (Button, OutlinedTextField, Card) land on the
 * same colours as the hand-drawn parts. The mapping mirrors how theme.cpp's
 * stylesheet uses each token: %surface% is the page, %card% is a raised
 * panel, %accent%/%accentText% is the primary button, %border% is a hairline.
 */
private fun schemeFor(p: Palette, darkTheme: Boolean) =
    if (darkTheme) {
        darkColorScheme(
            primary = p.accent,
            onPrimary = p.accentText,
            primaryContainer = p.accentSoft,
            onPrimaryContainer = p.text,
            background = p.surface,
            onBackground = p.text,
            surface = p.card,
            onSurface = p.text,
            surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.textMuted,
            outline = p.border,
            outlineVariant = p.borderStrong,
            error = p.down,
            errorContainer = p.downSoft
        )
    } else {
        lightColorScheme(
            primary = p.accent,
            onPrimary = p.accentText,
            primaryContainer = p.accentSoft,
            onPrimaryContainer = p.text,
            background = p.surface,
            onBackground = p.text,
            surface = p.card,
            onSurface = p.text,
            surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.textMuted,
            outline = p.border,
            outlineVariant = p.borderStrong,
            error = p.down,
            errorContainer = p.downSoft
        )
    }

@Composable
fun NetworkMonitorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val pal = palette(darkTheme)
    val colorScheme = schemeFor(pal, darkTheme)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = pal.surface.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalPalette provides pal) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
