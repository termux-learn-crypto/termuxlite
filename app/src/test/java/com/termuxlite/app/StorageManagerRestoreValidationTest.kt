package com.termuxlite.app

import com.termuxlite.app.storage.StorageManager
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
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
            val mgr = StorageManager(root)
            val res = mgr.restoreFromBackup(zip, dest)
            assertTrue(res.isSuccess)
            assertTrue(File(dest, "hello.txt").exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun duplicateEntryNameIsRejected() {
        val root = createTempDirectory("smdup").toFile()
        try {
            val zip = File(root, "b.zip")
            val dest = File(root, "out").apply { mkdirs() }
            makeZip(zip, listOf("home/a.txt" to "1".toByteArray(), "home/a.txt" to "2".toByteArray()))
            val mgr = StorageManager(root)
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
            val mgr = StorageManager(root)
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
            val mgr = StorageManager(android.test.mock.MockContext())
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
