package com.termuxlite.app.terminal

import androidx.compose.ui.graphics.Color

enum class CursorStyle {
    BLOCK,
    UNDERLINE,
    BAR
}

enum class TerminalFontFamily(val displayName: String) {
    MONOSPACE("Monospace"),
    SANS_SERIF("Sans Serif"),
    SERIF("Serif")
}

data class TerminalTheme(
    val name: String,
    val background: Color,
    val foreground: Color,
    val surface: Color,
    val accent: Color,
    val cursor: Color,
    val palette: List<Color>
)

object TerminalThemes {
    val TermuxDark = TerminalTheme(
        name = "Termux Dark",
        background = Color(0xFF0D1117),
        foreground = Color(0xFFE6EDF3),
        surface = Color(0xFF161B22),
        accent = Color(0xFF58A6FF),
        cursor = Color(0xFF58A6FF),
        palette = listOf(
            Color(0xFF484F58), Color(0xFFFF7B72), Color(0xFF3FB950), Color(0xFFD29922),
            Color(0xFF58A6FF), Color(0xFFBC8CFF), Color(0xFF39C5CF), Color(0xFFB1BAC4),
            Color(0xFF6E7681), Color(0xFFFFA198), Color(0xFF56D364), Color(0xFFE3B341),
            Color(0xFF79C0FF), Color(0xFFD2A8FF), Color(0xFF56D4DD), Color(0xFFF0F6FC)
        )
    )

    val Dracula = TerminalTheme(
        name = "Dracula",
        background = Color(0xFF282A36),
        foreground = Color(0xFFF8F8F2),
        surface = Color(0xFF21222C),
        accent = Color(0xFFBD93F9),
        cursor = Color(0xFFF8F8F2),
        palette = listOf(
            Color(0xFF21222C), Color(0xFFFF5555), Color(0xFF50FA7B), Color(0xFFF1FA8C),
            Color(0xFFBD93F9), Color(0xFFFF79C6), Color(0xFF8BE9FD), Color(0xFFF8F8F2),
            Color(0xFF6272A4), Color(0xFFFF6E6E), Color(0xFF69FF94), Color(0xFFFFFFA5),
            Color(0xFFD6ACFF), Color(0xFFFF92DF), Color(0xFFA4FFFF), Color(0xFFFFFFFF)
        )
    )

    val Matrix = TerminalTheme(
        name = "Matrix",
        background = Color(0xFF050A05),
        foreground = Color(0xFF00FF66),
        surface = Color(0xFF0B160B),
        accent = Color(0xFF00CC44),
        cursor = Color(0xFF00FF66),
        palette = listOf(
            Color(0xFF0B2E0B), Color(0xFFFF5555), Color(0xFF00FF66), Color(0xFFCCFF00),
            Color(0xFF00CCAA), Color(0xFF66FF99), Color(0xFF00FFCC), Color(0xFFCCFFCC),
            Color(0xFF1A4D1A), Color(0xFFFF7777), Color(0xFF33FF88), Color(0xFFDDFF44),
            Color(0xFF33DDBB), Color(0xFF99FFBB), Color(0xFF33FFDD), Color(0xFFFFFFFF)
        )
    )

    val Monokai = TerminalTheme(
        name = "Monokai",
        background = Color(0xFF272822),
        foreground = Color(0xFFF8F8F2),
        surface = Color(0xFF1E1F1C),
        accent = Color(0xFFA6E22E),
        cursor = Color(0xFFF8F8F0),
        palette = listOf(
            Color(0xFF272822), Color(0xFFF92672), Color(0xFFA6E22E), Color(0xFFF4BF75),
            Color(0xFF66D9EF), Color(0xFFAE81FF), Color(0xFFA1EFE4), Color(0xFFF8F8F2),
            Color(0xFF75715E), Color(0xFFF92672), Color(0xFFA6E22E), Color(0xFFF4BF75),
            Color(0xFF66D9EF), Color(0xFFAE81FF), Color(0xFFA1EFE4), Color(0xFFF9F8F5)
        )
    )

    val Light = TerminalTheme(
        name = "Light",
        background = Color(0xFFFAFAFA),
        foreground = Color(0xFF24292F),
        surface = Color(0xFFEAECEF),
        accent = Color(0xFF0969DA),
        cursor = Color(0xFF0969DA),
        palette = listOf(
            Color(0xFF24292F), Color(0xFFCF222E), Color(0xFF116329), Color(0xFF9A6700),
            Color(0xFF0969DA), Color(0xFF8250DF), Color(0xFF1B7C83), Color(0xFF6E7781),
            Color(0xFF57606A), Color(0xFFA40E26), Color(0xFF1A7F37), Color(0xFFBF8700),
            Color(0xFF218BFF), Color(0xFFA475F9), Color(0xFF3192AA), Color(0xFF8C959F)
        )
    )

    val all = listOf(TermuxDark, Dracula, Matrix, Monokai, Light)

    fun byName(name: String): TerminalTheme = all.firstOrNull { it.name == name } ?: TermuxDark
}
