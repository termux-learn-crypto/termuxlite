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
    val KaliDark = TerminalTheme(
        name = "Kali Dark",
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

    val TermuxDark = TerminalTheme(
        name = "Classic Dark",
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
        surface = Color(0xFF44475A),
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
        background = Color(0xFF000000),
        foreground = Color(0xFF00FF41),
        surface = Color(0xFF0A1A0A),
        accent = Color(0xFF00FF41),
        cursor = Color(0xFF00FF41),
        palette = listOf(
            Color(0xFF003B00), Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFF00FF41),
            Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFF00FF41),
            Color(0xFF008F11), Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFF00FF41),
            Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFF00FF41), Color(0xFFD0FFD0)
        )
    )

    val Monokai = TerminalTheme(
        name = "Monokai",
        background = Color(0xFF272822),
        foreground = Color(0xFFF8F8F2),
        surface = Color(0xFF3E3D32),
        accent = Color(0xFFF92672),
        cursor = Color(0xFFF8F8F2),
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

    val Solarized = TerminalTheme(
        name = "Solarized",
        background = Color(0xFF002B36),
        foreground = Color(0xFF93A1A1),
        surface = Color(0xFF073642),
        accent = Color(0xFFB58900),
        cursor = Color(0xFF93A1A1),
        palette = listOf(
            Color(0xFF073642), Color(0xFFDC322F), Color(0xFF859900), Color(0xFFB58900),
            Color(0xFF268BD2), Color(0xFFD33682), Color(0xFF2AA198), Color(0xFFEEE8D5),
            Color(0xFF002B36), Color(0xFFCB4B16), Color(0xFF586E75), Color(0xFF657B83),
            Color(0xFF839496), Color(0xFF6C71C4), Color(0xFF93A1A1), Color(0xFFFDF6E3)
        )
    )

    val Gruvbox = TerminalTheme(
        name = "Gruvbox",
        background = Color(0xFF282828),
        foreground = Color(0xFFEBDBB2),
        surface = Color(0xFF3C3836),
        accent = Color(0xFFD79921),
        cursor = Color(0xFFEBDBB2),
        palette = listOf(
            Color(0xFF282828), Color(0xFFCC241D), Color(0xFF98971A), Color(0xFFD79921),
            Color(0xFF458588), Color(0xFFB16286), Color(0xFF689D6A), Color(0xFFA89984),
            Color(0xFF928374), Color(0xFFFB4934), Color(0xFFB8BB26), Color(0xFFFABD2F),
            Color(0xFF83A598), Color(0xFFD3869B), Color(0xFF8EC07C), Color(0xFFEBDBB2)
        )
    )

    val OneDark = TerminalTheme(
        name = "One Dark",
        background = Color(0xFF282C34),
        foreground = Color(0xFFABB2BF),
        surface = Color(0xFF21252B),
        accent = Color(0xFF61AFEF),
        cursor = Color(0xFF528BFF),
        palette = listOf(
            Color(0xFF282C34), Color(0xFFE06C75), Color(0xFF98C379), Color(0xFFE5C07B),
            Color(0xFF61AFEF), Color(0xFFC678DD), Color(0xFF56B6C2), Color(0xFFABB2BF),
            Color(0xFF5C6370), Color(0xFFE06C75), Color(0xFF98C379), Color(0xFFE5C07B),
            Color(0xFF61AFEF), Color(0xFFC678DD), Color(0xFF56B6C2), Color(0xFFFFFFFF)
        )
    )

    val Nord = TerminalTheme(
        name = "Nord",
        background = Color(0xFF2E3440),
        foreground = Color(0xFFD8DEE9),
        surface = Color(0xFF3B4252),
        accent = Color(0xFF88C0D0),
        cursor = Color(0xFF8FBCBB),
        palette = listOf(
            Color(0xFF3B4252), Color(0xFFBF616A), Color(0xFFA3BE8C), Color(0xFFEBCB8B),
            Color(0xFF81A1C1), Color(0xFFB48EAD), Color(0xFF88C0D0), Color(0xFFE5E9F0),
            Color(0xFF4C566A), Color(0xFFBF616A), Color(0xFFA3BE8C), Color(0xFFEBCB8B),
            Color(0xFF81A1C1), Color(0xFFB48EAD), Color(0xFF8FBCBB), Color(0xFFECEFF4)
        )
    )

    val TokyoNight = TerminalTheme(
        name = "Tokyo Night",
        background = Color(0xFF1A1B26),
        foreground = Color(0xFFC0CAF5),
        surface = Color(0xFF16161E),
        accent = Color(0xFF7AA2F7),
        cursor = Color(0xFFC0CAF5),
        palette = listOf(
            Color(0xFF15161E), Color(0xFFF7768E), Color(0xFF9ECE6A), Color(0xFFE0AF68),
            Color(0xFF7AA2F7), Color(0xFFBB9AF7), Color(0xFF7DCFFF), Color(0xFFA9B1D6),
            Color(0xFF414868), Color(0xFFF7768E), Color(0xFF9ECE6A), Color(0xFFE0AF68),
            Color(0xFF7AA2F7), Color(0xFFBB9AF7), Color(0xFF7DCFFF), Color(0xFFC0CAF5)
        )
    )

    val all = listOf(
        KaliDark, TermuxDark, Dracula, Matrix, Monokai, Light,
        Solarized, Gruvbox, OneDark, Nord, TokyoNight
    )

    fun byName(name: String): TerminalTheme {
        if (name == "Termux Dark") return TermuxDark
        return all.firstOrNull { it.name == name } ?: KaliDark
    }
}
