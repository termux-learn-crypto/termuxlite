package com.termuxlite.app.terminal

class Vt100Emulator(
    val buffer: TerminalScreenBuffer = TerminalScreenBuffer(),
    private val onTitleChanged: (String) -> Unit = {}
) {
    companion object {
        const val MAX_CSI_LENGTH = 1024
        const val MAX_OSC_LENGTH = 64 * 1024
        const val MAX_ESC_INTERMEDIATE_LENGTH = 32
    }

    private enum class State {
        NORMAL,
        ESC,
        CSI,
        OSC,
        OSC_ESC
    }

    private var state = State.NORMAL
    private val csiParams = StringBuilder()
    private val oscBuffer = StringBuilder()
    private var currentStyle = TerminalStyle()

    fun processText(text: String) {
        for (ch in text) {
            processChar(ch)
        }
    }

    private fun processChar(ch: Char) {
        when (state) {
            State.NORMAL -> handleNormal(ch)
            State.ESC -> handleEsc(ch)
            State.CSI -> handleCsi(ch)
            State.OSC -> handleOsc(ch)
            State.OSC_ESC -> {
                if (ch == '\\') {
                    dispatchOsc(oscBuffer.toString())
                    resetOscBuffer()
                    state = State.NORMAL
                } else {
                    // ESC was seen; if appending would overflow, abort OSC.
                    if (oscBuffer.length + 2 > MAX_OSC_LENGTH) {
                        resetOscBuffer()
                        state = State.NORMAL
                    } else {
                        oscBuffer.append('\u001B').append(ch)
                        state = State.OSC
                    }
                }
            }
        }
    }

    private fun handleNormal(ch: Char) {
        when (ch) {
            '\u001B' -> state = State.ESC
            '\r' -> buffer.cursorCol = 0
            '\n', '\u000B', '\u000C' -> buffer.lineFeed()
            '\b' -> if (buffer.cursorCol > 0) buffer.cursorCol--
            '\t' -> {
                val nextStop = ((buffer.cursorCol / 8) + 1) * 8
                buffer.cursorCol = nextStop.coerceAtMost(buffer.cols - 1)
            }
            '\u0007' -> { /* BEL ignored */ }
            else -> {
                if (ch.code >= 32) {
                    buffer.putChar(ch, currentStyle)
                }
            }
        }
    }

    private fun handleEsc(ch: Char) {
        when (ch) {
            '[' -> {
                resetCsiBuffer()
                state = State.CSI
            }
            ']' -> {
                resetOscBuffer()
                state = State.OSC
            }
            '7' -> {
                buffer.saveCursor()
                state = State.NORMAL
            }
            '8' -> {
                buffer.restoreCursor()
                state = State.NORMAL
            }
            'M' -> {
                buffer.reverseIndex()
                state = State.NORMAL
            }
            'c' -> {
                // RIS / full reset.
                currentStyle = TerminalStyle()
                buffer.clearScreen(2)
                buffer.cursorRow = 0
                buffer.cursorCol = 0
                buffer.bracketedPasteMode = false
                buffer.mouseTrackingEnabled = false
                buffer.cursorVisible = true
                buffer.scrollTop = 0
                buffer.scrollBottom = buffer.rows - 1
                state = State.NORMAL
            }
            else -> state = State.NORMAL
        }
    }

    private fun resetOscBuffer() {
        oscBuffer.setLength(0)
        if (oscBuffer.capacity() > MAX_OSC_LENGTH) {
            oscBuffer.trimToSize()
            oscBuffer.ensureCapacity(256)
        }
    }

    private fun resetCsiBuffer() {
        csiParams.setLength(0)
        if (csiParams.capacity() > MAX_CSI_LENGTH) {
            csiParams.trimToSize()
            csiParams.ensureCapacity(64)
        }
    }

    private fun handleOsc(ch: Char) {
        when (ch) {
            '\u0007' -> {
                dispatchOsc(oscBuffer.toString())
                resetOscBuffer()
                state = State.NORMAL
            }
            '\u001B' -> state = State.OSC_ESC
            else -> {
                if (oscBuffer.length >= MAX_OSC_LENGTH) {
                    // Drop runaway OSC payload and resume parsing cleanly.
                    resetOscBuffer()
                    state = State.NORMAL
                    return
                }
                oscBuffer.append(ch)
            }
        }
    }

    private fun dispatchOsc(payload: String) {
        val idx = payload.indexOf(';')
        if (idx > 0) {
            val code = payload.substring(0, idx)
            val title = payload.substring(idx + 1)
            if (code == "0" || code == "2") {
                onTitleChanged(title)
            }
        }
    }

    private fun handleCsi(ch: Char) {
        if (ch.code in 0x40..0x7E) {
            dispatchCsi(csiParams.toString(), ch)
            resetCsiBuffer()
            state = State.NORMAL
        } else {
            if (csiParams.length >= MAX_CSI_LENGTH) {
                // Drop runaway CSI sequence and resume parsing cleanly.
                resetCsiBuffer()
                state = State.NORMAL
                return
            }
            csiParams.append(ch)
        }
    }

    private fun dispatchCsi(rawParams: String, cmd: Char) {
        if (rawParams.isNotEmpty() && rawParams[0] in charArrayOf('>', '<', '=', '!')) return
        val isPrivate = rawParams.startsWith("?")
        val cleanParams = if (isPrivate) rawParams.substring(1) else rawParams
        val params = if (cleanParams.isEmpty()) emptyList() else cleanParams.split(";").map { it.toIntOrNull() ?: 0 }
        fun p(index: Int, default: Int = 1): Int = params.getOrNull(index)?.takeIf { it > 0 } ?: default
        fun pZero(index: Int): Int = params.getOrNull(index) ?: 0

        if (isPrivate) {
            when (cmd) {
                'h' -> {
                    if (params.contains(1049) || params.contains(47)) buffer.setAlternateScreen(true)
                    if (params.contains(25)) buffer.cursorVisible = true
                    if (params.any { it in listOf(1000, 1002, 1003, 1006) }) buffer.mouseTrackingEnabled = true
                    if (params.contains(2004)) buffer.bracketedPasteMode = true
                }
                'l' -> {
                    if (params.contains(1049) || params.contains(47)) buffer.setAlternateScreen(false)
                    if (params.contains(25)) buffer.cursorVisible = false
                    if (params.any { it in listOf(1000, 1002, 1003, 1006) }) buffer.mouseTrackingEnabled = false
                    if (params.contains(2004)) buffer.bracketedPasteMode = false
                }
            }
            return
        }

        when (cmd) {
            'A' -> buffer.cursorRow = (buffer.cursorRow - p(0)).coerceAtLeast(0)
            'B' -> buffer.cursorRow = (buffer.cursorRow + p(0)).coerceAtMost(buffer.rows - 1)
            'C' -> buffer.cursorCol = (buffer.cursorCol + p(0)).coerceAtMost(buffer.cols - 1)
            'D' -> buffer.cursorCol = (buffer.cursorCol - p(0)).coerceAtLeast(0)
            'E' -> {
                buffer.cursorRow = (buffer.cursorRow + p(0)).coerceAtMost(buffer.rows - 1)
                buffer.cursorCol = 0
            }
            'F' -> {
                buffer.cursorRow = (buffer.cursorRow - p(0)).coerceAtLeast(0)
                buffer.cursorCol = 0
            }
            'G' -> buffer.cursorCol = (p(0) - 1).coerceIn(0, buffer.cols - 1)
            'X' -> {
                val row = buffer.activeGrid()[buffer.cursorRow]
                val end = (buffer.cursorCol + p(0)).coerceAtMost(buffer.cols)
                for (c in buffer.cursorCol until end) row[c] = TerminalCell()
            }
            'd' -> buffer.cursorRow = (p(0) - 1).coerceIn(0, buffer.rows - 1)
            'H', 'f' -> {
                buffer.cursorRow = (p(0) - 1).coerceIn(0, buffer.rows - 1)
                buffer.cursorCol = (p(1) - 1).coerceIn(0, buffer.cols - 1)
            }
            'J' -> buffer.clearScreen(pZero(0))
            'K' -> buffer.clearLine(pZero(0))
            'L' -> buffer.insertLines(p(0))
            'M' -> buffer.deleteLines(p(0))
            'P' -> buffer.deleteChars(p(0))
            '@' -> buffer.insertBlankChars(p(0))
            'S' -> buffer.scrollUp(p(0))
            'T' -> buffer.scrollDown(p(0))
            'r' -> {
                val top = (p(0, 1) - 1).coerceIn(0, buffer.rows - 1)
                val bottom = (p(1, buffer.rows) - 1).coerceIn(top, buffer.rows - 1)
                buffer.scrollTop = top
                buffer.scrollBottom = bottom
            }
            's' -> buffer.saveCursor()
            'u' -> buffer.restoreCursor()
            'm' -> applySgr(if (params.isEmpty()) listOf(0) else params)
        }
    }

    private fun applySgr(params: List<Int>) {
        var i = 0
        while (i < params.size) {
            when (val code = params[i]) {
                0 -> currentStyle = TerminalStyle()
                1 -> currentStyle = currentStyle.copy(bold = true)
                3 -> currentStyle = currentStyle.copy(italic = true)
                4 -> currentStyle = currentStyle.copy(underline = true)
                7 -> currentStyle = currentStyle.copy(inverse = true)
                22 -> currentStyle = currentStyle.copy(bold = false)
                23 -> currentStyle = currentStyle.copy(italic = false)
                24 -> currentStyle = currentStyle.copy(underline = false)
                27 -> currentStyle = currentStyle.copy(inverse = false)
                in 30..37 -> currentStyle = currentStyle.copy(fgColor = code - 30)
                39 -> currentStyle = currentStyle.copy(fgColor = TerminalStyle.DEFAULT_FG)
                in 40..47 -> currentStyle = currentStyle.copy(bgColor = code - 40)
                49 -> currentStyle = currentStyle.copy(bgColor = TerminalStyle.DEFAULT_BG)
                in 90..97 -> currentStyle = currentStyle.copy(fgColor = code - 90 + 8)
                in 100..107 -> currentStyle = currentStyle.copy(bgColor = code - 100 + 8)
                38, 48 -> {
                    val isFg = code == 38
                    if (i + 2 < params.size && params[i + 1] == 5) {
                        val color256 = params[i + 2].coerceIn(0, 255)
                        currentStyle = if (isFg) currentStyle.copy(fgColor = color256) else currentStyle.copy(bgColor = color256)
                        i += 2
                    } else if (i + 4 < params.size && params[i + 1] == 2) {
                        val r = params[i + 2].coerceIn(0, 255)
                        val g = params[i + 3].coerceIn(0, 255)
                        val b = params[i + 4].coerceIn(0, 255)
                        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        currentStyle = if (isFg) currentStyle.copy(fgColor = argb) else currentStyle.copy(bgColor = argb)
                        i += 4
                    }
                }
            }
            i++
        }
    }
}
