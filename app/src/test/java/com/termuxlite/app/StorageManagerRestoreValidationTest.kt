package com.termuxlite.app

import com.termuxlite.app.storage.StorageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class StorageManagerRestoreValidationTest {
    private fun makeZip(file: File, entries: List<Pair<String, ByteArray>>, dirs: List<String> = emptyList()) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            dirs.forEach { d ->
                zos.putNextEntry(ZipEntry(d))
                zos.closeEntry()
            }
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    @Test
    fun normalZipRestoresSuccessfully() {
        val root = createTempDirectory("smok").toFile()
        try {
            val zip = File(root, "b.zip")
            val dest = File(root, "out").apply { mkdirs() }
            makeZip(zip, listOf("home/hello.txt" to "hi".toByteArray()))
            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue(res.isSuccess)
            assertTrue(File(dest, "home/hello.txt").exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun duplicateEntryNameIsRejected() {
        val root = createTempDirectory("smdup").toFile()
        try {
            val zip = File(root, "b.zip")
            val dest = File(root, "out").apply { mkdirs() }
            makeZip(zip, listOf("home/a.txt" to "1".toByteArray(), "home/a.txt" to "2".toByteArray()))
            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue(res.isFailure)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun pathTraversalIsRejected() {
        val root = createTempDirectory("smtrav").toFile()
        try {
            val zip = File(root, "b.zip")
            val dest = File(root, "out").apply { mkdirs() }
            makeZip(zip, listOf("home/../evil.txt" to "x".toByteArray()))
            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue(res.isFailure)
        } finally { root.deleteRecursively() }
    }
}

class StorageManagerBackupRoundTripTest {
    @Test
    fun backupRestoresHomeAndUsrToExactOriginalLocations() {
        val root = createTempDirectory("smrt").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val home = File(filesDir, "home").apply { mkdirs() }
            val usr = File(filesDir, "usr/etc").apply { mkdirs() }
            File(home, ".bashrc").writeText("echo hi")
            File(usr, "config.txt").writeText("ok")

            val zip = File(root, "backup.zip")
            val mgr = StorageManager()
            val backup = mgr.createBackupZip(listOf(home, File(filesDir, "usr")), zip)
            assertTrue(backup.isSuccess)

            val dest = File(root, "restore").apply { mkdirs() }
            val restore = mgr.restoreFromBackup(zip, dest)
            assertTrue("restore failed: ${restore.exceptionOrNull()}", restore.isSuccess)

            // Must restore to exact original relative locations under dest root.
            assertTrue(File(dest, "home/.bashrc").exists())
            assertTrue(File(dest, "usr/etc/config.txt").exists())
            org.junit.Assert.assertEquals("echo hi", File(dest, "home/.bashrc").readText())
            org.junit.Assert.assertEquals("ok", File(dest, "usr/etc/config.txt").readText())

            // Old buggy mapping would have flattened these.
            assertTrue(!File(dest, ".bashrc").exists())
            assertTrue(!File(dest, "config.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}

class StorageManagerRestoreSymlinkSafetyTest {
    private fun makeZip(file: File, entries: List<Pair<String, ByteArray>>, dirs: List<String> = emptyList()) {
        java.util.zip.ZipOutputStream(FileOutputStream(file)).use { zos ->
            dirs.forEach { d ->
                zos.putNextEntry(java.util.zip.ZipEntry(d))
                zos.closeEntry()
            }
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(java.util.zip.ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    @Test
    fun directoryEntryThroughSymlinkOutsideRootFailsAndCreatesNothingOutside() {
        val root = createTempDirectory("smsymdir").toFile()
        try {
            val dest = File(root, "dest").apply { mkdirs() }
            val outside = File(root, "outside").apply { mkdirs() }
            // Pre-existing symlink inside dest pointing outside root.
            File(dest, "home").mkdirs()
            Files.createSymbolicLink(File(dest, "home/escape").toPath(), outside.toPath())

            val zip = File(root, "b.zip")
            makeZip(zip, emptyList(), dirs = listOf("home/escape/dir/"))

            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue("expected failure", res.isFailure)
            assertTrue(!File(outside, "dir").exists())
            assertTrue(!File(outside, "dir").isDirectory)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun fileEntryThroughSymlinkedParentOutsideRootFailsAndCreatesNothingOutside() {
        val root = createTempDirectory("smsymfile").toFile()
        try {
            val dest = File(root, "dest").apply { mkdirs() }
            val outside = File(root, "outside").apply { mkdirs() }
            File(dest, "home").mkdirs()
            Files.createSymbolicLink(File(dest, "home/escape").toPath(), outside.toPath())

            val zip = File(root, "b.zip")
            makeZip(zip, listOf("home/escape/pwned.txt" to "x".toByteArray()))

            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue("expected failure", res.isFailure)
            assertTrue(!File(outside, "pwned.txt").exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun finalTargetSymlinkFailsClosedWithoutModifyingTarget() {
        val root = createTempDirectory("smsymtarget").toFile()
        try {
            val dest = File(root, "dest").apply { mkdirs() }
            val outside = File(root, "outside.txt").apply { writeText("original") }
            val parent = File(dest, "home").apply { mkdirs() }
            Files.createSymbolicLink(File(parent, ".bashrc").toPath(), outside.toPath())

            val zip = File(root, "b.zip")
            makeZip(zip, listOf("home/.bashrc" to "owned".toByteArray()))

            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue("expected failure", res.isFailure)
            // Target file must remain unchanged and symlink must remain.
            assertEquals("original", outside.readText())
            assertTrue(Files.isSymbolicLink(File(parent, ".bashrc").toPath()))
        } finally { root.deleteRecursively() }
    }

    @Test
    fun normalNestedDirectoriesAndFilesRestoreCleanly() {
        val root = createTempDirectory("smok2").toFile()
        try {
            val dest = File(root, "dest").apply { mkdirs() }
            val zip = File(root, "b.zip")
            makeZip(
                zip,
                entries = listOf(
                    "home/.bashrc" to "echo hi".toByteArray(),
                    "home/sub/dir/file.txt" to "ok".toByteArray()
                ),
                dirs = listOf("home/", "home/sub/", "home/sub/dir/")
            )

            val mgr = StorageManager()
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue("restore failed: ${res.exceptionOrNull()}", res.isSuccess)
            assertTrue(File(dest, "home/.bashrc").exists())
            assertTrue(File(dest, "home/sub/dir/file.txt").exists())
            assertEquals("echo hi", File(dest, "home/.bashrc").readText())
            assertEquals("ok", File(dest, "home/sub/dir/file.txt").readText())
        } finally { root.deleteRecursively() }
    }
}

class StorageManagerBackupSymlinkSafetyTest {
    @Test
    fun backupSkipsSymlinkPointingOutsideRoot() {
        val root = createTempDirectory("smbaklink").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val home = File(filesDir, "home").apply { mkdirs() }
            File(home, ".bashrc").writeText("ok")
            val outside = File(root, "outside-secret.txt").apply { writeText("TOPSECRET") }
            Files.createSymbolicLink(File(home, "leak.txt").toPath(), outside.toPath())

            val zip = File(root, "backup.zip")
            val mgr = StorageManager()
            val res = mgr.createBackupZip(listOf(home), zip)
            assertTrue("backup failed: ${res.exceptionOrNull()}", res.isSuccess)

            val names = mutableListOf<String>()
            java.util.zip.ZipInputStream(java.io.FileInputStream(zip)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    names.add(e.name)
                    zis.closeEntry()
                }
            }
            assertTrue(names.any { it.endsWith(".bashrc") })
            assertTrue("symlink entry must not be included", names.none { it.endsWith("leak.txt") })

            // Also ensure outside content was not copied into archive by extracting entries textually.
            val extracted = mutableMapOf<String, ByteArray>()
            java.util.zip.ZipInputStream(java.io.FileInputStream(zip)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (!e.isDirectory) extracted[e.name] = zis.readBytes()
                    zis.closeEntry()
                }
            }
            assertTrue(extracted.values.none { String(it) == "TOPSECRET" })
        } finally {
            root.deleteRecursively()
        }
    }
}
