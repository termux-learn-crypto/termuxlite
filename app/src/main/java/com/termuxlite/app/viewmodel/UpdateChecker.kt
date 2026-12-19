package com.termuxlite.app.viewmodel

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val downloadUrl: String,
    val isUpdateAvailable: Boolean
)

object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/termux-learn-crypto/termuxlite/releases/latest"

    suspend fun check(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "KaliRootless-UpdateChecker")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error("HTTP $code")
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                val latest = tag.removePrefix("v").removePrefix("V").trim()
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/termux-learn-crypto/termuxlite/releases/latest").trim()
                val downloadUrl = findApkDownloadUrl(json) ?: htmlUrl
                val current = getCurrentVersion(context)
                UpdateInfo(
                    currentVersion = current,
                    latestVersion = latest.ifBlank { current },
                    releaseNotes = notes,
                    releaseUrl = htmlUrl,
                    downloadUrl = downloadUrl,
                    isUpdateAvailable = isNewerVersion(latest, current)
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun findApkDownloadUrl(json: JSONObject): String? {
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) return url
        }
        return null
    }

    fun getCurrentVersion(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") pm.getPackageInfo(context.packageName, 0)
            }
            pInfo.versionName ?: "0.0.0"
        }.getOrDefault("0.0.0")
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        val l = parseVersion(latest)
        val c = parseVersion(current)
        if (l.isEmpty() || c.isEmpty()) return false
        val max = maxOf(l.size, c.size)
        for (i in 0 until max) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv != cv) return lv > cv
        }
        return false
    }

    private fun parseVersion(v: String): List<Int> {
        val clean = v.trim().removePrefix("v").removePrefix("V")
        if (clean.isBlank()) return emptyList()
        return clean.split('.', '-', '_').mapNotNull { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull()
        }.takeIf { it.isNotEmpty() } ?: emptyList()
    }
}
