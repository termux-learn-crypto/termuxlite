package com.termuxlite.app.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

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
        val destFile = File(targetDir, safeName)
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
}
