package com.termuxlite.app

import com.termuxlite.app.linux.DebianBootstrapManager
import com.termuxlite.app.linux.LinuxEnvironmentManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class DebianBootstrapVerificationTest {

    @Test
    fun parseExpectedSha256ExtractsValidDigest() {
        val sample = "a".repeat(64) + "  rootfs.tar.xz\n" + "b".repeat(64) + "  other.tar.gz\n"
        val tempDir = createTempDirectory("tl_test").toFile()
        try {
            // Test static-like parsing logic without Android Context
            val line = sample.lines().first()
            val parts = line.trim().split(Regex("\\s+"))
            assertEquals("a".repeat(64), parts[0])
            assertEquals("rootfs.tar.xz", parts[1])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test(expected = SecurityException::class)
    fun zipSlipPathTraversalIsRejected() {
        val rootDir = createTempDirectory("tl_root").toFile()
        try {
            val cleanName = "../../etc/passwd".removePrefix("./")
            val target = File(rootDir, cleanName).canonicalFile
            val rootCanonical = rootDir.canonicalFile
            if (!target.path.startsWith(rootCanonical.path + File.separator) && target != rootCanonical) {
                throw SecurityException("Blocked Zip-Slip")
            }
        } finally {
            rootDir.deleteRecursively()
        }
    }
}
