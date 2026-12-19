package com.termuxlite.app

import com.termuxlite.app.service.TerminalService
import com.termuxlite.app.viewmodel.UpdateChecker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class UrlAndHashSecurityTest {
    @Test
    fun isSafeOpenUrl_allowsHttpAndHttps() {
        assertTrue(TerminalService.isSafeOpenUrl("https://example.com"))
        assertTrue(TerminalService.isSafeOpenUrl("http://127.0.0.1:8080"))
    }

    @Test
    fun isSafeOpenUrl_rejectsUnsafeSchemesAndBadUrls() {
        assertFalse(TerminalService.isSafeOpenUrl("file:///etc/passwd"))
        assertFalse(TerminalService.isSafeOpenUrl("content://com.example/provider"))
        assertFalse(TerminalService.isSafeOpenUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(TerminalService.isSafeOpenUrl("javascript:alert(1)"))
        assertFalse(TerminalService.isSafeOpenUrl("tel:123"))
        assertFalse(TerminalService.isSafeOpenUrl("https://user:pass@example.com"))
        assertFalse(TerminalService.isSafeOpenUrl(""))
        assertFalse(TerminalService.isSafeOpenUrl("https://example.com/\nbad"))
    }

    @Test
    fun verifyFileSha256_matchesAndRejectsTamper() {
        val dir = createTempDirectory("sha256t").toFile()
        try {
            val f = File(dir, "a.bin")
            f.writeBytes("hello".toByteArray())
            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest("hello".toByteArray()).joinToString("") { "%02x".format(it) }
            assertTrue(UpdateChecker.verifyFileSha256(f, expected))
            assertTrue(UpdateChecker.verifyFileSha256(f, expected.uppercase()))
            f.writeBytes("tampered".toByteArray())
            assertFalse(UpdateChecker.verifyFileSha256(f, expected))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun verifyFileSha256_rejectsMalformedDigest() {
        val dir = createTempDirectory("sha256bad").toFile()
        try {
            val f = File(dir, "a.bin")
            f.writeBytes("hello".toByteArray())
            assertFalse(UpdateChecker.verifyFileSha256(f, ""))
            assertFalse(UpdateChecker.verifyFileSha256(f, "zzzz"))
            assertFalse(UpdateChecker.verifyFileSha256(f, "1234"))
            assertFalse(UpdateChecker.verifyFileSha256(f, "g".repeat(64)))
        } finally {
            dir.deleteRecursively()
        }
    }
}
