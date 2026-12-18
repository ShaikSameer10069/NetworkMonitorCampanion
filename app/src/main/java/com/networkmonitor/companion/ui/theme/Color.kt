package com.networkmonitor.companion.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * A one-for-one port of the desktop app's palette - see makeLightPalette()
 * and makeDarkPalette() in theme.cpp, and the Palette struct in theme.h.
 * Field names and hex values match the C++ side exactly on purpose: keeping
 * the phone looking like the PC is then a diff between two files rather
 * than a judgement call every time a colour changes.
 *
 * Tokens the desktop needs but a phone has no surface for (tabStrip*,
 * menu*, heartbeatEmpty) are deliberately left out.
 */
data class Palette(
    val surface: Color,
    val surfaceAlt: Color,
    val card: Color,
    val cardHover: Color,
    val border: Color,
    val borderStrong: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val up: Color,
    val upSoft: Color,
    val down: Color,
    val downSoft: Color,
    val warn: Color
) {
    /**
     * The desktop has no dedicated "never checked yet" colour - it paints an
     * Unknown pill as textMuted on surfaceAlt (statuspilldelegate.cpp:37,
     * historywindow.cpp:1576) and an Unknown chart segment as textMuted
     * (branchstatuschartwidget.cpp:67). These two aliases keep that rule in
     * one place instead of spreading it across the screens.
     */
    val unknown: Color get() = textMuted
    val unknownSoft: Color get() = surfaceAlt
}

/** theme.cpp - makeLightPalette() */
val LightPalette = Palette(
    surface = Color(0xFFF5F7FA),
    surfaceAlt = Color(0xFFEEF1F6),
    card = Color(0xFFFFFFFF),
    cardHover = Color(0xFFF3F6FB),
    border = Color(0xFFDFE4EC),
    borderStrong = Color(0xFFC7CFDB),
    text = Color(0xFF101828),
    textMuted = Color(0xFF667085),
    accent = Color(0xFF2F6FEB),
    accentText = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE8F0FE),
    up = Color(0xFF16A34A),
    upSoft = Color(0xFFDCFCE7),
    down = Color(0xFFDC2626),
    downSoft = Color(0xFFFEE2E2),
    warn = Color(0xFFD97706)
)

/**
 * theme.cpp - makeDarkPalette(). Desaturated navy-slate rather than
 * near-black, for the same reason given in the C++ comment: it keeps the
 * UP/DOWN dots readable for hours without harsh contrast behind them.
 */
val DarkPalette = Palette(
    surface = Color(0xFF131A24),
    surfaceAlt = Color(0xFF172030),
    card = Color(0xFF1A2230),
    cardHover = Color(0xFF212B3B),
    border = Color(0xFF2A3547),
    borderStrong = Color(0xFF3B485E),
    text = Color(0xFFE6ECF5),
    textMuted = Color(0xFF8FA0B8),
    accent = Color(0xFF5B8CFF),
    accentText = Color(0xFF0B1220),
    accentSoft = Color(0xFF1E2A44),
    up = Color(0xFF34D399),
    upSoft = Color(0xFF10331F),
    down = Color(0xFFF87171),
    downSoft = Color(0xFF3A1414),
    warn = Color(0xFFFBBF24)
)

/** The Compose equivalent of theme()/ThemeManager::palette() in theme.cpp. */
fun palette(darkTheme: Boolean): Palette = if (darkTheme) DarkPalette else LightPalette
