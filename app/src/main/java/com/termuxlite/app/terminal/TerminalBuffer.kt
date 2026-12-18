package com.termuxlite.app.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

data class TerminalStyle(
    val fgColor: Int = DEFAULT_FG,
    val bgColor: Int = DEFAULT_BG,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val inverse: Boolean = false
) {
    companion object {
        const val DEFAULT_FG = -1
        const val DEFAULT_BG = -2
    }
}

data class TerminalCell(
    var char: Char = ' ',
    var style: TerminalStyle = TerminalStyle()
)

class TerminalScreenBuffer(
    var rows: Int = 28,
    var cols: Int = 80,
    private val maxScrollback: Int = 3000
) {
    private var primaryGrid: Array<Array<TerminalCell>> = createGrid(rows, cols)
    private var altGrid: Array<Array<TerminalCell>> = createGrid(rows, cols)
    private var usingAltScreen = false

    val scrollback = ArrayDeque<Array<TerminalCell>>()

    var cursorRow = 0
    var cursorCol = 0
    var cursorVisible = true
    var scrollTop = 0
    var scrollBottom = rows - 1
    var mouseTrackingEnabled = false
    var bracketedPasteMode = false

    /** Number of oldest scrollback rows evicted; lets views shift absolute selections. */
    var scrollbackTrimmedRows: Long = 0
        private set

    /** Incremented when scrollback is wiped; selections must be dropped. */
    var scrollbackResetCount: Int = 0
        private set

    /** Incremented on primary/alt screen switches; absolute rows are not comparable. */
    var alternateScreenChanges: Int = 0
        private set

    private var savedCursorRow = 0
    private var savedCursorCol = 0

    private fun createGrid(r: Int, c: Int): Array<Array<TerminalCell>> =
        Array(r) { Array(c) { TerminalCell() } }

    fun activeGrid(): Array<Array<TerminalCell>> = if (usingAltScreen) altGrid else primaryGrid

    fun isAlternateScreen(): Boolean = usingAltScreen

    fun setAlternateScreen(enabled: Boolean) {
        if (enabled == usingAltScreen) return
        usingAltScreen = enabled
        alternateScreenChanges++
        if (enabled) {
            altGrid = createGrid(rows, cols)
            savedCursorRow = cursorRow
            savedCursorCol = cursorCol
            cursorRow = 0
            cursorCol = 0
        } else {
            mouseTrackingEnabled = false
            cursorRow = savedCursorRow.coerceIn(0, rows - 1)
            cursorCol = savedCursorCol.coerceIn(0, cols - 1)
        }
    }

    fun saveCursor() {
        savedCursorRow = cursorRow
        savedCursorCol = cursorCol
    }

    fun restoreCursor() {
        cursorRow = savedCursorRow.coerceIn(0, rows - 1)
        cursorCol = savedCursorCol.coerceIn(0, cols - 1)
    }

    fun resize(newRows: Int, newCols: Int) {
        if (newRows <= 0 || newCols <= 0) return
        if (newRows == rows && newCols == cols) return

        primaryGrid = resizeGrid(primaryGrid, newRows, newCols)
        altGrid = resizeGrid(altGrid, newRows, newCols)
        // Scrollback lines are intentionally kept at their original width so
        // temporary/transient width shrinks do not destroy off-screen content.
        rows = newRows
        cols = newCols
        scrollTop = 0
        scrollBottom = rows - 1
        cursorRow = cursorRow.coerceIn(0, rows - 1)
        cursorCol = cursorCol.coerceIn(0, cols - 1)
    }

    private fun resizeGrid(old: Array<Array<TerminalCell>>, newRows: Int, newCols: Int): Array<Array<TerminalCell>> {
        val next = createGrid(newRows, newCols)
        val copyR = minOf(old.size, newRows)
        for (r in 0 until copyR) {
            val src = old[r]
            val keepWidth = if (newCols < src.size && hasNonBlankBeyond(src, newCols)) src.size else newCols
            val row = if (keepWidth == newCols) {
                next[r]
            } else {
                Array(keepWidth) { c -> if (c < newCols) next[r][c] else TerminalCell() }
            }
            val copyC = minOf(src.size, row.size)
            for (c in 0 until copyC) {
                row[c] = src[c].copy()
            }
            next[r] = row
        }
        return next
    }

    private fun hasNonBlankBeyond(row: Array<TerminalCell>, colsLimit: Int): Boolean {
        for (c in colsLimit until row.size) {
            val cell = row[c]
            if (cell.char != ' ' || cell.style != TerminalStyle()) return true
        }
        return false
    }

    fun putChar(ch: Char, style: TerminalStyle) {
        if (cursorCol >= cols) {
            cursorCol = 0
            lineFeed()
        }
        val grid = activeGrid()
        grid[cursorRow][cursorCol] = TerminalCell(ch, style)
        cursorCol++
    }

    fun lineFeed() {
        if (cursorRow == scrollBottom) {
            scrollUp(1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    fun reverseIndex() {
        if (cursorRow == scrollTop) {
            scrollDown(1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    fun scrollUp(lines: Int) {
        val grid = activeGrid()
        val count = lines.coerceIn(1, scrollBottom - scrollTop + 1)
        repeat(count) {
            if (!usingAltScreen && scrollTop == 0) {
                if (scrollback.size >= maxScrollback) {
                    scrollback.removeFirst()
                    scrollbackTrimmedRows++
                }
                scrollback.addLast(grid[0].map { it.copy() }.toTypedArray())
            }
            for (r in scrollTop until scrollBottom) {
                grid[r] = grid[r + 1]
            }
            grid[scrollBottom] = Array(cols) { TerminalCell() }
        }
    }

    fun scrollDown(lines: Int) {
        val grid = activeGrid()
        val count = lines.coerceIn(1, scrollBottom - scrollTop + 1)
        repeat(count) {
            for (r in scrollBottom downTo scrollTop + 1) {
                grid[r] = grid[r - 1]
            }
            grid[scrollTop] = Array(cols) { TerminalCell() }
        }
    }

    fun clearScreen(mode: Int) {
        val grid = activeGrid()
        when (mode) {
            0 -> {
                clearLine(0)
                for (r in cursorRow + 1 until rows) {
                    grid[r] = Array(cols) { TerminalCell() }
                }
            }
            1 -> {
                for (r in 0 until cursorRow) {
                    grid[r] = Array(cols) { TerminalCell() }
                }
                clearLine(1)
            }
            2, 3 -> {
                if (mode == 3 && !usingAltScreen) {
                    scrollback.clear()
                    scrollbackResetCount++
                }
                for (r in 0 until rows) {
                    grid[r] = Array(cols) { TerminalCell() }
                }
            }
        }
    }

    fun clearLine(mode: Int) {
        val grid = activeGrid()
        val row = grid[cursorRow]
        when (mode) {
            0 -> for (c in cursorCol until cols) row[c] = TerminalCell()
            1 -> for (c in 0..cursorCol.coerceAtMost(cols - 1)) row[c] = TerminalCell()
            2 -> for (c in 0 until cols) row[c] = TerminalCell()
        }
    }

    fun insertLines(count: Int) {
        if (cursorRow < scrollTop || cursorRow > scrollBottom) return
        val grid = activeGrid()
        repeat(count.coerceAtLeast(1)) {
            for (r in scrollBottom downTo cursorRow + 1) {
                grid[r] = grid[r - 1]
            }
            grid[cursorRow] = Array(cols) { TerminalCell() }
        }
    }

    fun deleteLines(count: Int) {
        if (cursorRow < scrollTop || cursorRow > scrollBottom) return
        val grid = activeGrid()
        repeat(count.coerceAtLeast(1)) {
            for (r in cursorRow until scrollBottom) {
                grid[r] = grid[r + 1]
            }
            grid[scrollBottom] = Array(cols) { TerminalCell() }
        }
    }

    fun deleteChars(count: Int) {
        val row = activeGrid()[cursorRow]
        val n = count.coerceIn(1, cols - cursorCol)
        for (c in cursorCol until cols - n) {
            row[c] = row[c + n]
        }
        for (c in cols - n until cols) {
            row[c] = TerminalCell()
        }
    }

    fun insertBlankChars(count: Int) {
        val row = activeGrid()[cursorRow]
        val n = count.coerceIn(1, cols - cursorCol)
        for (c in cols - 1 downTo cursorCol + n) {
            row[c] = row[c - n]
        }
        for (c in cursorCol until cursorCol + n) {
            row[c] = TerminalCell()
        }
    }

    fun toPlainTextLines(): List<String> {
        val lines = mutableListOf<String>()
        if (!usingAltScreen) {
            scrollback.forEach { row ->
                lines.add(row.joinToString("") { it.char.toString() }.trimEnd())
            }
        }
        activeGrid().forEach { row ->
            lines.add(row.joinToString("") { it.char.toString() }.trimEnd())
        }
        // Trim trailing empty lines below cursor on primary screen
        while (lines.size > (if (!usingAltScreen) scrollback.size + cursorRow + 1 else rows)) {
            if (lines.last().isEmpty()) lines.removeAt(lines.lastIndex) else break
        }
        return lines
    }

    fun renderAnnotatedString(theme: TerminalTheme, searchQuery: String = ""): AnnotatedString {
        val builder = AnnotatedString.Builder()
        val allRows = mutableListOf<Array<TerminalCell>>()
        if (!usingAltScreen) {
            allRows.addAll(scrollback)
        }
        val grid = activeGrid()
        val visibleLimit = if (usingAltScreen) rows else maxOf(cursorRow + 1, grid.indexOfLast { r -> r.any { it.char != ' ' } } + 1)
        for (r in 0 until visibleLimit.coerceIn(1, rows)) {
            allRows.add(grid[r])
        }

        val queryLower = searchQuery.lowercase()
        val cursorAbsoluteRow = if (usingAltScreen) cursorRow else scrollback.size + cursorRow

        allRows.forEachIndexed { rowIdx, row ->
            val trimmedLen = if (rowIdx == cursorAbsoluteRow) {
                maxOf(cursorCol + 1, row.indexOfLast { it.char != ' ' } + 1).coerceAtMost(cols)
            } else {
                (row.indexOfLast { it.char != ' ' } + 1).coerceAtLeast(0)
            }
            val rowText = if (trimmedLen > 0) String(CharArray(trimmedLen) { row[it].char }) else ""
            val matchStart = if (queryLower.isNotEmpty()) rowText.lowercase().indexOf(queryLower) else -1

            for (c in 0 until trimmedLen) {
                val cell = row[c]
                val style = cell.style
                val isCursor = cursorVisible && rowIdx == cursorAbsoluteRow && c == cursorCol
                val isSearchMatch = matchStart >= 0 && c in matchStart until (matchStart + queryLower.length)

                var fg = resolveColor(style.fgColor, theme, isFg = true)
                var bg = resolveColor(style.bgColor, theme, isFg = false)

                if (style.inverse || isCursor) {
                    val tmp = fg
                    fg = if (bg == Color.Unspecified) theme.background else bg
                    bg = if (isCursor) theme.cursor else tmp
                }
                if (isSearchMatch) {
                    bg = Color(0xFFD29922)
                    fg = Color(0xFF000000)
                }

                builder.pushStyle(
                    SpanStyle(
                        color = fg,
                        background = bg,
                        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (style.underline) TextDecoration.Underline else TextDecoration.None
                    )
                )
                builder.append(cell.char)
                builder.pop()
            }
            if (rowIdx < allRows.lastIndex) {
                builder.append('\n')
            }
        }
        return builder.toAnnotatedString()
    }

    fun renderAnnotatedLines(theme: TerminalTheme, searchQuery: String = ""): List<AnnotatedString> {
        val allRows = mutableListOf<Array<TerminalCell>>()
        if (!usingAltScreen) {
            allRows.addAll(scrollback)
        }
        val grid = activeGrid()
        val visibleLimit = if (usingAltScreen) rows else maxOf(cursorRow + 1, grid.indexOfLast { r -> r.any { it.char != ' ' } } + 1)
        for (r in 0 until visibleLimit.coerceIn(1, rows)) {
            allRows.add(grid[r])
        }

        val queryLower = searchQuery.lowercase()
        val cursorAbsoluteRow = if (usingAltScreen) cursorRow else scrollback.size + cursorRow

        return allRows.indices.mapIndexed { rowIdx, _ ->
            val builder = AnnotatedString.Builder()
            val row = allRows[rowIdx]
            val lastNonSpace = row.indexOfLast { it.char != ' ' }
            val lastStyled = row.indexOfLast { it.char != ' ' || it.style.bgColor != TerminalStyle.DEFAULT_BG }
            val trimmedLen = if (rowIdx == cursorAbsoluteRow) {
                maxOf(cursorCol + 1, lastNonSpace + 1, lastStyled + 1).coerceAtMost(cols)
            } else {
                maxOf(lastNonSpace + 1, lastStyled + 1).coerceAtLeast(0)
            }
            val rowText = if (trimmedLen > 0) String(CharArray(trimmedLen) { row[it].char }) else ""
            val matchStart = if (queryLower.isNotEmpty()) rowText.lowercase().indexOf(queryLower) else -1

            for (c in 0 until trimmedLen) {
                val cell = row[c]
                val style = cell.style
                val isCursor = cursorVisible && rowIdx == cursorAbsoluteRow && c == cursorCol
                val isSearchMatch = matchStart >= 0 && c in matchStart until (matchStart + queryLower.length)

                var fg = resolveColor(style.fgColor, theme, isFg = true)
                var bg = resolveColor(style.bgColor, theme, isFg = false)

                if (style.inverse || isCursor) {
                    val tmp = fg
                    fg = if (bg == Color.Unspecified) theme.background else bg
                    bg = if (isCursor) theme.cursor else tmp
                }
                if (isSearchMatch) {
                    bg = Color(0xFFD29922)
                    fg = Color(0xFF000000)
                }

                builder.pushStyle(
                    SpanStyle(
                        color = fg,
                        background = bg,
                        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (style.underline) TextDecoration.Underline else TextDecoration.None
                    )
                )
                builder.append(cell.char)
                builder.pop()
            }
            builder.append('\n')
            return@mapIndexed builder.toAnnotatedString()
        }
    }

    private fun resolveColor(code: Int, theme: TerminalTheme, isFg: Boolean): Color {
        return when {
            code == TerminalStyle.DEFAULT_FG -> theme.foreground
            code == TerminalStyle.DEFAULT_BG -> Color.Unspecified
            code in 0..15 -> theme.palette[code]
            code in 16..231 -> {
                val idx = code - 16
                Color((idx / 36) * 51, ((idx / 6) % 6) * 51, (idx % 6) * 51)
            }
            code in 232..255 -> {
                val v = (code - 232) * 10 + 8
                Color(v, v, v)
            }
            code ushr 24 == 0xFF -> Color(code)
            else -> if (isFg) theme.foreground else Color.Unspecified
        }
    }
}
