package com.termuxlite.app

import com.termuxlite.app.viewmodel.ExtraKeysConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtraKeysConfigTest {

    @Test
    fun ctrlKeyMappingProducesExpectedControlBytes() {
        assertEquals(3.toByte(), ExtraKeysConfig.mapCtrlKey('c'))
        assertEquals(4.toByte(), ExtraKeysConfig.mapCtrlKey('D'))
        assertEquals(26.toByte(), ExtraKeysConfig.mapCtrlKey('z'))
        assertNull(ExtraKeysConfig.mapCtrlKey('1'))
    }

    @Test
    fun defaultExtraKeysContainRequiredKeys() {
        val labels = ExtraKeysConfig.defaultKeys.map { it.label }.toSet()
        val required = listOf("ESC", "TAB", "CTRL", "ALT", "FN", "HOME", "END", "PGUP", "PGDN", "^C", "^D", "^Z")
        required.forEach { key ->
            assertTrue("Missing key $key", key in labels)
        }
    }
}
