package com.termuxlite.app.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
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

class StorageManager(private val context: Context) {

    fun getDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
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
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("Unable to open selected document")
        destFile
    }

    fun exportFile(sourceFile: File, destUri: Uri): Result<Unit> = runCatching {
        require(sourceFile.exists() && sourceFile.isFile) { "Source file does not exist" }
        context.contentResolver.openOutputStream(destUri)?.use { output ->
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
        val dest = File(fontsDir, "custom-font.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: error("Unable to open selected font")
        dest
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
                "README.md" to "# $name\n\nPython project created with TermuxLite.\n"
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
                "README.md" to "# $name\n\nRun: `uvicorn main:app --host 0.0.0.0 --port 8000`\n"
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
                "README.md" to "# $name\n\nOpen index.html in the TermuxLite editor or a browser.\n"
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
                source.walkTopDown().forEach { file ->
                    // Never include the archive that is currently being written.
                    if (!file.isFile || file.canonicalPath == destCanonical) return@forEach
                    val rel = file.absolutePath.removePrefix(basePath)
                    zos.putNextEntry(ZipEntry(rel))
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        destFile
    }

    /**
     * Restores a zip created by [createBackupZip]. Entries are written under [destDir]
     * after stripping the leading source folder name (e.g. `home/`), with zip-slip
     * protection.
     */
    fun restoreFromBackup(zipFile: File, destDir: File): Result<Unit> = runCatching {
        require(zipFile.exists() && zipFile.isFile) { "Backup archive not found" }
        if (!destDir.exists()) destDir.mkdirs()
        val destCanonical = destDir.canonicalPath
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.replace('\\', '/')
                    val stripped = name.substringAfter('/', name)
                    val target = File(destDir, stripped)
                    val targetCanonical = target.canonicalPath
                    require(targetCanonical == destCanonical || targetCanonical.startsWith(destCanonical + File.separator)) {
                        "Unsafe path in backup: $name"
                    }
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out -> zis.copyTo(out) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    companion object {
        private val PYTHON_MAIN = """
            #!/usr/bin/env python3
            # Entry point for the project.

            def main() -> None:
                print("Hello from TermuxLite!")


            if __name__ == "__main__":
                main()
        """.trimIndent()

        private val FLASK_APP = """
            from flask import Flask, render_template

            app = Flask(__name__)


            @app.get("/")
            def index():
                return render_template("index.html", title="Flask on TermuxLite")


            if __name__ == "__main__":
                app.run(host="0.0.0.0", port=5000, debug=True)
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

            app = FastAPI(title="TermuxLite API")


            @app.get("/")
            def root():
                return {"message": "Hello from FastAPI on TermuxLite"}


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

            const port = process.env.PORT || 3000;
            const server = http.createServer((req, res) => {
              res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
              res.end("Hello from Node.js on TermuxLite!\n");
            });

            server.listen(port, "0.0.0.0", () => {
              console.log(`Server listening on http://127.0.0.1:${'$'}{port}`);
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
                <p>Static website starter created with TermuxLite.</p>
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
