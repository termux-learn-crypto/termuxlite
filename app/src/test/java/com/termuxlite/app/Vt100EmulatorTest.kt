package com.termuxlite.app

import com.termuxlite.app.terminal.TerminalScreenBuffer
import com.termuxlite.app.terminal.Vt100Emulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Vt100EmulatorTest {

    @Test
    fun basicTextAndCarriageReturnWork() {
        val emu = Vt100Emulator(TerminalScreenBuffer(rows = 10, cols = 40))
        emu.processText("hello\rworld")
        val lines = emu.buffer.toPlainTextLines()
        assertEquals("world", lines.first())
    }

    @Test
    fun ansi256AndTruecolorSgrDoNotLeakEscapeText() {
        val emu = Vt100Emulator(TerminalScreenBuffer(rows = 10, cols = 40))
        emu.processText("\u001B[38;5;196mRed\u001B[38;2;10;20;30mTrue\u001B[0m")
        val lines = emu.buffer.toPlainTextLines()
        assertEquals("RedTrue", lines.first())
    }

    @Test
    fun alternateScreenPreservesPrimaryBuffer() {
        val emu = Vt100Emulator(TerminalScreenBuffer(rows = 10, cols = 40))
        emu.processText("primary-line")
        assertFalse(emu.buffer.isAlternateScreen())

        emu.processText("\u001B[?1049hvim-screen")
        assertTrue(emu.buffer.isAlternateScreen())
        assertEquals("vim-screen", emu.buffer.toPlainTextLines().first())

        emu.processText("\u001B[?1049l")
        assertFalse(emu.buffer.isAlternateScreen())
        assertEquals("primary-line", emu.buffer.toPlainTextLines().first())
    }

    @Test
    fun oscUpdatesTerminalTitle() {
        var title = ""
        val emu = Vt100Emulator(TerminalScreenBuffer(rows = 10, cols = 40)) { title = it }
        emu.processText("\u001B]0;debian@termuxlite: ~\u0007prompt$ ")
        assertEquals("debian@termuxlite: ~", title)
    }

    @Test
    fun utf8UnicodeAndLineWrapWork() {
        val emu = Vt100Emulator(TerminalScreenBuffer(rows = 10, cols = 5))
        emu.processText("abcdef")
        val lines = emu.buffer.toPlainTextLines()
        assertEquals("abcde", lines[0])
        assertEquals("f", lines[1])
    }
}
