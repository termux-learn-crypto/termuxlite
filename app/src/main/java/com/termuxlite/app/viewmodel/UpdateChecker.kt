package com.termuxlite.app.viewmodel

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val downloadUrl: String,
    val sha256: String? = null,
    val isUpdateAvailable: Boolean
)

object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/termux-learn-crypto/termuxlite/releases/latest"
    private const val OWNER = "termux-learn-crypto"
    private const val REPO = "termuxlite"
    private val TRUSTED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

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
                parseReleaseJson(body, getCurrentVersion(context))
            } finally {
                conn.disconnect()
            }
        }
    }

    internal fun parseReleaseJson(body: String, currentVersion: String): UpdateInfo {
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "").trim()
        val latest = tag.removePrefix("v").removePrefix("V").trim()
        val notes = json.optString("body", "").trim()
        val rawHtmlUrl = json.optString("html_url", "").trim()
        val htmlUrl = sanitizeReleaseUrl(rawHtmlUrl)
            ?: "https://github.com/$OWNER/$REPO/releases/latest"
        val (downloadUrl, sha256) = findTrustedApkDownload(json) ?: (htmlUrl to null)
        return UpdateInfo(
            currentVersion = currentVersion,
            latestVersion = latest.ifBlank { currentVersion },
            releaseNotes = notes,
            releaseUrl = htmlUrl,
            downloadUrl = downloadUrl,
            sha256 = sha256,
            isUpdateAvailable = isNewerVersion(latest, currentVersion)
        )
    }

    internal fun sanitizeReleaseUrl(url: String): String? {
        val uri = parseHttpsUri(url) ?: return null
        if (uri.host?.lowercase() != "github.com") return null
        val path = uri.path ?: return null
        val expectedPrefix = "/$OWNER/$REPO/releases"
        if (path != expectedPrefix && !path.startsWith("$expectedPrefix/")) return null
        return uri.toString()
    }

    internal fun sanitizeDownloadUrl(url: String): String? {
        val uri = parseHttpsUri(url) ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in TRUSTED_DOWNLOAD_HOSTS) return null
        val path = uri.path ?: return null
        if (host == "github.com") {
            val expectedPrefix = "/$OWNER/$REPO/releases/download/"
            if (!path.startsWith(expectedPrefix)) return null
        }
        return uri.toString()
    }

    internal fun parseHttpsUri(url: String): URI? {
        return runCatching {
            val uri = URI(url.trim())
            if (uri.scheme?.lowercase() != "https") return null
            if (!uri.userInfo.isNullOrEmpty()) return null
            val host = uri.host ?: return null
            if (host.isBlank()) return null
            val port = uri.port
            if (port != -1 && port != 443) return null
            uri
        }.getOrNull()
    }

    internal fun extractSha256(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = Regex("\\b([A-Fa-f0-9]{64})\\b").find(text) ?: return null
        return match.groupValues[1].lowercase()
    }

    /**
     * Verifies a file's SHA-256 digest (streaming). Returns false for missing file,
     * malformed expected digest, or mismatch. Comparison is constant-time.
     *
     * Hook point (when in-app install is enabled): after downloading APK to cacheDir/updates/,
     * call verifyFileSha256(downloadedFile, updateInfo.sha256!!) before launching installer.
     * Do NOT launch installer on mismatch or missing digest; delete the temp file.
     */
    internal fun verifyFileSha256(file: java.io.File, expectedSha256: String): Boolean {
        val expected = normalizeSha256(expectedSha256) ?: return false
        if (!file.exists() || !file.isFile) return false
        val md = try {
            java.security.MessageDigest.getInstance("SHA-256")
        } catch (_: Exception) {
            return false
        }
        try {
            java.io.FileInputStream(file).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
        } catch (_: Exception) {
            return false
        }
        val actual = md.digest().joinToString("") { "%02x".format(it) }
        val expectedBytes = expected.toByteArray(Charsets.UTF_8)
        val actualBytes = actual.toByteArray(Charsets.UTF_8)
        return java.security.MessageDigest.isEqual(expectedBytes, actualBytes)
    }

    internal fun normalizeSha256(value: String?): String? {
        val v = value?.trim()?.lowercase() ?: return null
        if (!Regex("^[a-f0-9]{64}$").matches(v)) return null
        return v
    }

    private fun findTrustedApkDownload(json: JSONObject): Pair<String, String?>? {
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val safeUrl = sanitizeDownloadUrl(url) ?: continue
            val digest = extractSha256(a.optString("digest", null))
                ?: extractSha256(a.optString("sha256", null))
                ?: extractSha256(a.optString("label", null))
                ?: extractSha256(json.optString("body", ""))
            return safeUrl to digest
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
