package com.termuxlite.app

import com.termuxlite.app.linux.DebianBootstrapManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory

class DebianBootstrapVerificationTest {

    @Test
    fun parseExpectedSha256ExtractsValidDigest() {
        val sample = "a".repeat(64) + "  rootfs.tar.xz\n" + "b".repeat(64) + "  other.tar.gz\n"
        val parsed = DebianBootstrapManager.parseExpectedSha256(sample, "rootfs.tar.xz")
        assertEquals("a".repeat(64), parsed)
    }

    @Test
    fun resolveSafeTargetAllowsNormalRelativePathInsideRoot() {
        val root = createTempDirectory("tl_root").toFile()
        try {
            val target = DebianBootstrapManager.resolveSafeTarget(root, "usr/bin/bash")
            val canonicalRoot = root.canonicalFile
            val canonicalTarget = target.canonicalFile
            assertTrue(canonicalTarget.path == canonicalRoot.path || canonicalTarget.path.startsWith(canonicalRoot.path + File.separator))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = SecurityException::class)
    fun resolveSafeTargetRejectsZipSlipTraversal() {
        val root = createTempDirectory("tl_root").toFile()
        try {
            DebianBootstrapManager.resolveSafeTarget(root, "../../etc/passwd")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = SecurityException::class)
    fun ensureParentSafeRejectsSymlinkParentEscapingCanonicalRoot() {
        val root = createTempDirectory("tl_root").toFile()
        val outside = createTempDirectory("tl_outside").toFile()
        try {
            val canonicalRoot = root.canonicalFile
            // Existing symlink inside root that points outside root.
            val link = File(root, "escape")
            Files.createSymbolicLink(link.toPath(), outside.toPath())
            val target = File(root, "escape/pwned")
            DebianBootstrapManager.ensureParentSafe(target, canonicalRoot, "escape/pwned")
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun validateTarSymlinkTargetAllowsLegitimateAbsoluteSymlink() {
        val root = createTempDirectory("tl_root").toFile()
        try {
            val canonicalRoot = root.canonicalFile
            val target = File(root, "usr/bin/perl")
            target.parentFile.mkdirs()
            // Absolute PRoot symlink (valid in rootfs) should be allowed by validator.
            DebianBootstrapManager.validateTarSymlinkTarget("/usr/bin/perl5.42.3", target, canonicalRoot, "usr/bin/perl")
            // Also ensure the entry path itself is inside canonical root.
            val resolved = DebianBootstrapManager.resolveSafeTarget(root, "usr/bin/perl")
            assertTrue(DebianBootstrapManager.isInsideCanonicalRoot(resolved.canonicalFile, canonicalRoot))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = SecurityException::class)
    fun validateTarSymlinkTargetRejectsRelativeEscape() {
        val root = createTempDirectory("tl_root").toFile()
        try {
            val canonicalRoot = root.canonicalFile
            val target = File(root, "usr/bin/bad")
            target.parentFile.mkdirs()
            DebianBootstrapManager.validateTarSymlinkTarget("../../../../tmp/pwned", target, canonicalRoot, "usr/bin/bad")
        } finally {
            root.deleteRecursively()
        }
    }
}
