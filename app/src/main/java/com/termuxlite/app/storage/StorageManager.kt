package com.termuxlite.app.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class ProjectTemplate(val label: String, val description: String) {
    PYTHON("Python", "main.py + requirements.txt"),
    FLASK("Python / Flask", "Flask web app skeleton"),
    FASTAPI("Python / FastAPI", "FastAPI web API skeleton"),
    NODE("Node.js", "package.json + index.js"),
    WEB("HTML / CSS / JS", "Static website starter")
}

class StorageManager(private val context: Context? = null) {

    fun getDisplayName(uri: Uri): String {
        (context ?: error("Context required")).contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx) ?: "imported_file"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "imported_file"
    }

    fun importDocument(uri: Uri, targetDir: File): Result<File> = runCatching {
        if (!targetDir.exists()) targetDir.mkdirs()
        val safeName = getDisplayName(uri).replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = uniqueFile(targetDir, safeName)

        // Best-effort declared size check (may be missing/unknown).
        val declaredSize = (context ?: error("Context required")).contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
            } else null
        }
        if (declaredSize != null && declaredSize > MAX_IMPORT_FILE_BYTES) {
            throw IOException("Selected file is too large (${declaredSize / 1024 / 1024} MB). Max allowed is ${MAX_IMPORT_FILE_BYTES / 1024 / 1024} MB.")
        }

        var total = 0L
        try {
            (context ?: error("Context required")).contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n.toLong()
                        if (total > MAX_IMPORT_FILE_BYTES) {
                            throw IOException("Import exceeded max allowed size (${MAX_IMPORT_FILE_BYTES / 1024 / 1024} MB).")
                        }
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            } ?: error("Unable to open selected document")
        } catch (e: Exception) {
            runCatching { if (destFile.exists()) destFile.delete() }
            throw e
        }
        destFile
    }

    fun exportFile(sourceFile: File, destUri: Uri): Result<Unit> = runCatching {
        require(sourceFile.exists() && sourceFile.isFile) { "Source file does not exist" }
        (context ?: error("Context required")).contentResolver.openOutputStream(destUri)?.use { output ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(output)
            }
        } ?: error("Unable to write to destination URI")
    }

    /** Copies a user-selected TTF/OTF font into the app's fonts directory. */
    fun importFont(uri: Uri, fontsDir: File): Result<File> = runCatching {
        val rawName = getDisplayName(uri)
        val ext = rawName.substringAfterLast('.', "").lowercase()
        require(ext in setOf("ttf", "otf")) { "Please pick a .ttf or .otf font file" }
        if (!fontsDir.exists()) fontsDir.mkdirs()

        val declaredSize = (context ?: error("Context required")).contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
            } else null
        }
        if (declaredSize != null && declaredSize > MAX_FONT_IMPORT_BYTES) {
            throw IOException("Font file is too large (${declaredSize / 1024 / 1024} MB). Max allowed is ${MAX_FONT_IMPORT_BYTES / 1024 / 1024} MB.")
        }

        val dest = File(fontsDir, "custom-font.$ext")
        val temp = File(fontsDir, ".custom-font-import.tmp")
        var total = 0L
        val header = ByteArray(4)
        var headerRead = 0
        try {
            (context ?: error("Context required")).contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        if (headerRead < 4) {
                            val toCopy = minOf(4 - headerRead, n)
                            System.arraycopy(buf, 0, header, headerRead, toCopy)
                            headerRead += toCopy
                        }
                        total += n.toLong()
                        if (total > MAX_FONT_IMPORT_BYTES) {
                            throw IOException("Font file exceeds max allowed size (${MAX_FONT_IMPORT_BYTES / 1024 / 1024} MB).")
                        }
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            } ?: error("Unable to open selected font")

            if (total <= 0L) throw IOException("Selected font file is empty")
            if (headerRead < 4 || !isSupportedFontHeader(header)) {
                throw IOException("Invalid font file content (expected TTF/OTF)")
            }

            // Remove previous custom font variants to avoid stale duplicate.
            fontsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("custom-font.") && f.name != dest.name) {
                    runCatching { f.delete() }
                }
            }
            if (dest.exists()) runCatching { dest.delete() }
            if (!temp.renameTo(dest)) {
                temp.copyTo(dest, overwrite = true)
                runCatching { temp.delete() }
            }
        } catch (e: Exception) {
            runCatching { if (temp.exists()) temp.delete() }
            throw e
        }
        dest
    }

    private fun isSupportedFontHeader(header: ByteArray): Boolean {
        if (header.size < 4) return false
        // TTF: 0x00010000 or "true" or "typ1"
        val isTtf = (header[0] == 0x00.toByte() && header[1] == 0x01.toByte() && header[2] == 0x00.toByte() && header[3] == 0x00.toByte()) ||
            (header[0] == 't'.code.toByte() && header[1] == 'r'.code.toByte() && header[2] == 'u'.code.toByte() && header[3] == 'e'.code.toByte()) ||
            (header[0] == 't'.code.toByte() && header[1] == 'y'.code.toByte() && header[2] == 'p'.code.toByte() && header[3] == '1'.code.toByte())
        // OTF/CFF: "OTTO"
        val isOtf = header[0] == 'O'.code.toByte() && header[1] == 'T'.code.toByte() && header[2] == 'T'.code.toByte() && header[3] == 'O'.code.toByte()
        return isTtf || isOtf
    }

    // ---- Projects ---------------------------------------------------------

    fun createProject(template: ProjectTemplate, parent: File, rawName: String): Result<File> = runCatching {
        val name = rawName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "-").ifEmpty { "project" }
        val dir = File(parent, name)
        require(!dir.exists() || (dir.isDirectory && (dir.list()?.isEmpty() != false))) {
            "Directory $name already exists and is not empty"
        }
        dir.mkdirs()
        val files: Map<String, String> = when (template) {
            ProjectTemplate.PYTHON -> mapOf(
                "main.py" to PYTHON_MAIN,
                "requirements.txt" to "",
                "README.md" to "# $name\n\nPython project created with KaliRootless.\n"
            )
            ProjectTemplate.FLASK -> mapOf(
                "app.py" to FLASK_APP,
                "requirements.txt" to "flask>=3.0\n",
                "templates/index.html" to FLASK_INDEX,
                "README.md" to "# $name\n\nRun: `python3 app.py` then open http://127.0.0.1:5000\n"
            )
            ProjectTemplate.FASTAPI -> mapOf(
                "main.py" to FASTAPI_APP,
                "requirements.txt" to "fastapi\nuvicorn\n",
                "README.md" to "# $name\n\nRun: `uvicorn main:app --host 127.0.0.1 --port 8000`\n\nFor explicit LAN access (trusted networks only): `uvicorn main:app --host 0.0.0.0 --port 8000`\n"
            )
            ProjectTemplate.NODE -> mapOf(
                "package.json" to NODE_PACKAGE.replace("\$NAME", name),
                "index.js" to NODE_INDEX,
                "README.md" to "# $name\n\nRun: `npm install && node index.js`\n"
            )
            ProjectTemplate.WEB -> mapOf(
                "index.html" to WEB_INDEX.replace("\$NAME", name),
                "style.css" to WEB_CSS,
                "script.js" to WEB_JS,
                "README.md" to "# $name\n\nOpen index.html in the KaliRootless editor or a browser.\n"
            )
        }
        files.forEach { (path, content) ->
            val f = File(dir, path)
            f.parentFile?.mkdirs()
            f.writeText(content)
        }
        dir
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        val suffix = if (ext.isEmpty()) "" else ".$ext"
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base-$i$suffix")
            i++
        }
        return candidate
    }

    // ---- Safe directory creation (ZIP restore) ---------------------------

    internal fun ensureSafeDirectory(rootPath: Path, dirPath: Path): Path {
        val root = rootPath.toAbsolutePath().normalize()
        val target = dirPath.toAbsolutePath().normalize()
        if (!target.startsWith(root)) {
            throw IOException("Restore path escapes root: $target")
        }

        if (target == root) {
            if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(root)) {
                    throw IOException("Refusing to use symlinked restore root: $root")
                }
                if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Restore root is not a directory: $root")
                }
            } else {
                Files.createDirectory(root)
            }
            return root
        }

        val relative = root.relativize(target)
        var current = root
        for (i in 0 until relative.nameCount) {
            val segment = relative.getName(i)
            current = current.resolve(segment).normalize()
            if (!current.startsWith(root)) {
                throw IOException("Restore path escapes root: $current")
            }

            // Check symlink FIRST (NOFOLLOW semantics).
            if (Files.isSymbolicLink(current)) {
                throw IOException("Refusing to traverse symlink during restore: $current")
            }

            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Path component is not a directory: $current")
                }
            } else {
                try {
                    Files.createDirectory(current)
                } catch (e: FileAlreadyExistsException) {
                    // Race/existing path: re-check and fail closed.
                    if (Files.isSymbolicLink(current)) {
                        throw IOException("Refusing to traverse symlink during restore: $current", e)
                    }
                    if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                        throw IOException("Path component is not a directory: $current", e)
                    }
                }
            }
        }
        return current
    }

    // ---- Backup / restore -------------------------------------------------

    /**
     * Creates a zip containing [sources]. Entries are stored relative to each source's
     * parent directory (so a `home` folder backup restores into `home/`).
     */
    fun createBackupZip(sources: List<File>, destFile: File): Result<File> = runCatching {
        destFile.parentFile?.mkdirs()
        val destCanonical = destFile.canonicalPath
        ZipOutputStream(FileOutputStream(destFile)).use { zos ->
            sources.forEach { source ->
                val root = source.parentFile ?: source
                val basePath = root.absolutePath.trimEnd('/') + "/"
                source.walkTopDown().onEnter { dir ->
                    val p = dir.toPath()
                    !Files.isSymbolicLink(p)
                }.forEach { file ->
                    val path = file.toPath()
                    // Skip symlinks (files/dirs) and never follow them.
                    if (Files.isSymbolicLink(path)) return@forEach
                    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return@forEach
                    // Never include the archive that is currently being written.
                    if (file.canonicalPath == destCanonical) return@forEach
                    val rel = file.absolutePath.removePrefix(basePath)
                    zos.putNextEntry(ZipEntry(rel))
                    Files.newInputStream(path).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        destFile
    }

    /**
     * Restores a zip created by [createBackupZip]. Entries are written under [destDir]
     * preserving the exact relative path stored in the archive (e.g. `home/.bashrc` ->
     * `destDir/home/.bashrc`, `usr/...` -> `destDir/usr/...`), with zip-slip
     * protection and zip-bomb/size validation.
     */
    fun restoreFromBackup(zipFile: File, destDir: File): Result<Unit> = runCatching {
        require(zipFile.exists() && zipFile.isFile) { "Backup archive not found" }
        val archiveBytes = zipFile.length()
        if (archiveBytes > MAX_RESTORE_ARCHIVE_BYTES) {
            throw IOException("Backup archive is too large (${archiveBytes / 1024 / 1024} MB). Max allowed is ${MAX_RESTORE_ARCHIVE_BYTES / 1024 / 1024} MB.")
        }
        val rootPath = destDir.toPath().toAbsolutePath().normalize()
        ensureSafeDirectory(rootPath, rootPath)
        val freeSpace = runCatching { destDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (freeSpace != Long.MAX_VALUE && freeSpace < archiveBytes + (64L * 1024L * 1024L)) {
            throw IOException("Not enough free space to restore backup safely.")
        }

        // Transactional restore: extract/validate into staging first, then commit.
        val stagingPath = Files.createTempDirectory(rootPath, ".restore-staging-")
        val stagedFiles = mutableListOf<Path>() // relative paths
        val seenEntries = mutableSetOf<String>()
        var entryCount = 0
        var totalBytesRead = 0L

        try {
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_RESTORE_ENTRY_COUNT) {
                    throw IOException("Backup archive has too many entries (>$MAX_RESTORE_ENTRY_COUNT).")
                }

                val rawName = entry.name.replace('\\', '/')
                val normalizedName = rawName.trim().trimStart('/')
                if (normalizedName.isBlank() || normalizedName.contains('\u0000') || rawName.startsWith("/")) {
                    throw IOException("Invalid entry name in backup.")
                }
                // Preserve full relative path as stored by createBackupZip (e.g. home/.bashrc, usr/...).
                // Only strip a leading "./" and trailing slash for directory keys.
                val relativePath = normalizedName.removePrefix("./").trimEnd('/')
                if (relativePath.isBlank() || relativePath.contains('\u0000')) {
                    throw IOException("Invalid entry name in backup.")
                }
                val segments = relativePath.split('/')
                if (segments.any { it.isBlank() || it == "." || it == ".." }) {
                    throw IOException("Unsafe path in backup: $rawName")
                }

                val normalizedKey = relativePath.lowercase() + if (entry.isDirectory) "/" else ""
                if (!seenEntries.add(normalizedKey)) {
                    throw IOException("Duplicate entry in backup: $rawName")
                }

                val targetPath = stagingPath.resolve(relativePath).normalize()
                if (!targetPath.startsWith(stagingPath)) {
                    throw IOException("Unsafe path in backup: $rawName")
                }

                if (!entry.isDirectory) {
                    if (entry.size >= 0 && entry.size > MAX_RESTORE_ENTRY_BYTES) {
                        throw IOException("Backup entry is too large: $rawName")
                    }
                    val remainingTotal = MAX_RESTORE_TOTAL_BYTES - totalBytesRead
                    val remainingSpace = if (freeSpace == Long.MAX_VALUE) Long.MAX_VALUE else (freeSpace - totalBytesRead - (64L * 1024L * 1024L))
                    if (remainingTotal <= 0L || remainingSpace <= 0L) {
                        throw IOException("Backup restore would exceed safe size/free-space limits.")
                    }

                    val parent = targetPath.parent ?: stagingPath
                    // Validate/create parent dirs segment-by-segment (no blind createDirectories).
                    ensureSafeDirectory(stagingPath, parent)

                    // Inspect final target with NOFOLLOW_LINKS before writing.
                    if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                        if (Files.isSymbolicLink(targetPath)) {
                            throw IOException("Refusing to overwrite symlink during restore: $rawName")
                        }
                        if (Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                            throw IOException("Refusing to overwrite directory with file during restore: $rawName")
                        }
                    }

                    val tempPath = Files.createTempFile(parent, ".restore-", ".part")
                    var moved = false
                    var entryBytesRead = 0L
                    try {
                        Files.newOutputStream(tempPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                entryBytesRead += n.toLong()
                                totalBytesRead += n.toLong()
                                if (entryBytesRead > MAX_RESTORE_ENTRY_BYTES) {
                                    throw IOException("Backup entry exceeded max size: $rawName")
                                }
                                if (totalBytesRead > MAX_RESTORE_TOTAL_BYTES) {
                                    throw IOException("Backup restore exceeded total size limit.")
                                }
                                if (entry.compressedSize > 0 &&
                                    entryBytesRead > MAX_COMPRESSION_RATIO_MIN_BYTES &&
                                    (entryBytesRead / entry.compressedSize) > MAX_COMPRESSION_RATIO
                                ) {
                                    throw IOException("Suspicious compression ratio in backup entry: $rawName")
                                }
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                        if (entry.size >= 0 && entryBytesRead != entry.size) {
                            throw IOException("Backup entry size mismatch: $rawName")
                        }
                        try {
                            Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                        } catch (_: AtomicMoveNotSupportedException) {
                            Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING)
                        }
                        moved = true
                        stagedFiles.add(stagingPath.relativize(targetPath))
                    } finally {
                        if (!moved) {
                            runCatching { Files.deleteIfExists(tempPath) }
                        }
                    }
                } else {
                    // Validate/create directory entry path segment-by-segment.
                    ensureSafeDirectory(stagingPath, targetPath)
                }

                zis.closeEntry()
            }
        }

        // Commit phase: only after full validation/extraction succeeded.
        val committedBackups = mutableListOf<Pair<Path, Path>>() // dst, backup
        val committedTargets = mutableListOf<Path>()
        try {
            for (rel in stagedFiles) {
                val src = stagingPath.resolve(rel).normalize()
                val dst = rootPath.resolve(rel).normalize()
                if (!src.startsWith(stagingPath) || !dst.startsWith(rootPath)) {
                    throw IOException("Unsafe staged restore path: $rel")
                }
                val dstParent = dst.parent ?: rootPath
                ensureSafeDirectory(rootPath, dstParent)

                if (Files.exists(dst, LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(dst)) {
                        throw IOException("Refusing to overwrite symlink during restore commit: $rel")
                    }
                    if (Files.isDirectory(dst, LinkOption.NOFOLLOW_LINKS)) {
                        throw IOException("Refusing to overwrite directory during restore commit: $rel")
                    }
                    val backup = Files.createTempFile(dstParent, ".restore-bak-", ".tmp")
                    Files.deleteIfExists(backup)
                    Files.move(dst, backup, StandardCopyOption.REPLACE_EXISTING)
                    committedBackups.add(dst to backup)
                }

                try {
                    Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING)
                }
                committedTargets.add(dst)
            }
            // Commit succeeded: remove backups.
            committedBackups.forEach { (_, backup) -> runCatching { Files.deleteIfExists(backup) } }
        } catch (e: Exception) {
            // Best-effort rollback: restore backups for files we replaced.
            for ((dst, backup) in committedBackups.asReversed()) {
                runCatching {
                    if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
                        Files.move(backup, dst, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
            }
            for (dst in committedTargets.asReversed()) {
                val hadBackup = committedBackups.any { it.first == dst }
                if (!hadBackup) runCatching { if (Files.exists(dst, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(dst, LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(dst) }
            }
            throw e
        }
        } finally {
            runCatching { stagingPath.toFile().deleteRecursively() }
        }
    }

    companion object {
        internal const val MAX_RESTORE_ARCHIVE_BYTES: Long = 512L * 1024L * 1024L
        internal const val MAX_RESTORE_TOTAL_BYTES: Long = 2L * 1024L * 1024L * 1024L
        internal const val MAX_RESTORE_ENTRY_BYTES: Long = 256L * 1024L * 1024L
        internal const val MAX_RESTORE_ENTRY_COUNT: Int = 50_000
        internal const val MAX_COMPRESSION_RATIO: Long = 100L
        internal const val MAX_COMPRESSION_RATIO_MIN_BYTES: Long = 1L * 1024L * 1024L
        internal const val MAX_IMPORT_FILE_BYTES: Long = 100L * 1024L * 1024L
        internal const val MAX_FONT_IMPORT_BYTES: Long = 20L * 1024L * 1024L

        private val PYTHON_MAIN = """
            #!/usr/bin/env python3
            # Entry point for the project.

            def main() -> None:
                print("Hello from KaliRootless!")


            if __name__ == "__main__":
                main()
        """.trimIndent()

        private val FLASK_APP = """
            import os
            from flask import Flask, render_template

            app = Flask(__name__)


            @app.get("/")
            def index():
                return render_template("index.html", title="Flask on KaliRootless")


            if __name__ == "__main__":
                # Default to localhost for safety. Set FLASK_ALLOW_LAN=1 to bind LAN explicitly.
                # Debug is intentionally always off (never expose debugger, especially on LAN).
                allow_lan = os.environ.get("FLASK_ALLOW_LAN") == "1"
                host = "0.0.0.0" if allow_lan else "127.0.0.1"
                port = int(os.environ.get("PORT", "5000"))
                if not (1 <= port <= 65535):
                    raise ValueError("PORT must be between 1 and 65535")
                app.run(host=host, port=port, debug=False)
        """.trimIndent()

        private val FLASK_INDEX = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>{{ title }}</title>
              <style>
                body { font-family: system-ui, sans-serif; margin: 3rem; background: #0d1117; color: #e6edf3; }
                h1 { color: #58a6ff; }
              </style>
            </head>
            <body>
              <h1>{{ title }}</h1>
              <p>Your Flask app is running.</p>
            </body>
            </html>
        """.trimIndent()

        private val FASTAPI_APP = """
            from fastapi import FastAPI

            app = FastAPI(title="KaliRootless API")


            @app.get("/")
            def root():
                return {"message": "Hello from FastAPI on KaliRootless"}


            @app.get("/health")
            def health():
                return {"status": "ok"}
        """.trimIndent()

        private val NODE_PACKAGE = """
            {
              "name": "${'$'}NAME",
              "version": "1.0.0",
              "private": true,
              "main": "index.js",
              "scripts": {
                "start": "node index.js"
              }
            }
        """.trimIndent()

        private val NODE_INDEX = """
            const http = require("http");

            const rawPort = process.env.PORT || "3000";
            const port = Number.parseInt(rawPort, 10);
            if (!Number.isInteger(port) || port < 1 || port > 65535) {
              throw new Error("PORT must be an integer between 1 and 65535");
            }

            // Default to localhost for safety. Set ALLOW_LAN=1 to bind LAN explicitly.
            const allowLan = process.env.ALLOW_LAN === "1";
            const host = allowLan ? "0.0.0.0" : "127.0.0.1";

            const server = http.createServer((req, res) => {
              res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
              res.end("Hello from Node.js on KaliRootless!\n");
            });

            server.listen(port, host, () => {
              const shownHost = host === "0.0.0.0" ? "0.0.0.0" : "127.0.0.1";
              console.log(`Server listening on http://${'$'}{shownHost}:${'$'}{port}`);
            });
        """.trimIndent()

        private val WEB_INDEX = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>${'$'}NAME</title>
              <link rel="stylesheet" href="style.css">
            </head>
            <body>
              <main>
                <h1>${'$'}NAME</h1>
                <p>Static website starter created with KaliRootless.</p>
                <button id="hello">Say hello</button>
              </main>
              <script src="script.js"></script>
            </body>
            </html>
        """.trimIndent()

        private val WEB_CSS = """
            :root { color-scheme: dark; }
            * { box-sizing: border-box; }
            body {
              margin: 0;
              min-height: 100vh;
              display: grid;
              place-items: center;
              background: #0d1117;
              color: #e6edf3;
              font-family: system-ui, sans-serif;
            }
            main { text-align: center; padding: 2rem; }
            h1 { color: #58a6ff; }
            button {
              margin-top: 1rem;
              padding: 0.6rem 1.2rem;
              border-radius: 8px;
              border: 0;
              background: #58a6ff;
              color: #0d1117;
              font-weight: 700;
            }
        """.trimIndent()

        private val WEB_JS = """
            const button = document.getElementById("hello");
            if (button) {
              button.addEventListener("click", () => {
                const p = document.createElement("p");
                p.textContent = "Hello from script.js!";
                document.querySelector("main").appendChild(p);
              });
            }
        """.trimIndent()
    }
}
