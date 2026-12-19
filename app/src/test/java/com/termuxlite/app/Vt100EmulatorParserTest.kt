package com.termuxlite.app

import com.termuxlite.app.terminal.Vt100Emulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Vt100EmulatorParserTest {
    @Test
    fun unterminatedCsiDoesNotHangAndResumesNormalText() {
        val emu = Vt100Emulator()
        val longCsi = "\u001B[" + "1;".repeat(3000) // > MAX_CSI_LENGTH, never terminated
        emu.processText(longCsi)
        emu.processText("OK")
        val row = emu.buffer.activeGrid()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertTrue(row.contains("OK"))
    }

    @Test
    fun unterminatedOscDoesNotHangAndDoesNotDispatch() {
        var title: String? = null
        val emu = Vt100Emulator(onTitleChanged = { title = it })
        val longOsc = "\u001B]2;" + "A".repeat(70_000) // > MAX_OSC_LENGTH
        emu.processText(longOsc)
        emu.processText("OK")
        val row = emu.buffer.activeGrid()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertTrue(row.contains("OK"))
        // title should not be set to the huge/partial payload
        assertTrue(title == null || (title?.length ?: 0) < 1024)
    }

    @Test
    fun normalCsiAndOscStillWork() {
        var title: String? = null
        val emu = Vt100Emulator(onTitleChanged = { title = it })
        emu.processText("\u001B]2;MyTitle\u0007")
        emu.processText("\u001B[31mHi\u001B[0m")
        assertEquals("MyTitle", title)
        val row = emu.buffer.activeGrid()[0].joinToString("") { it.char.toString() }.trimEnd()
        assertTrue(row.contains("Hi"))
    }
}
