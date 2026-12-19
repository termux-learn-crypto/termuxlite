package com.termuxlite.app

import com.termuxlite.app.viewmodel.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun rejectsNonHttpsAndUntrustedHosts() {
        assertNull(UpdateChecker.sanitizeDownloadUrl("http://github.com/termux-learn-crypto/termuxlite/releases/download/v1/app.apk"))
        assertNull(UpdateChecker.sanitizeDownloadUrl("https://evil.example/app.apk"))
        assertNull(UpdateChecker.sanitizeDownloadUrl("https://github.com/other/repo/releases/download/v1/app.apk"))
        assertNull(UpdateChecker.sanitizeDownloadUrl("https://user@github.com/termux-learn-crypto/termuxlite/releases/download/v1/app.apk"))
    }

    @Test
    fun acceptsTrustedReleaseDownloadUrl() {
        val url = "https://github.com/termux-learn-crypto/termuxlite/releases/download/v2.2.0/app-release.apk"
        assertEquals(url, UpdateChecker.sanitizeDownloadUrl(url))
    }

    @Test
    fun rejectsWrongRepoReleasePage() {
        assertNull(UpdateChecker.sanitizeReleaseUrl("https://github.com/evil/repo/releases/tag/v1"))
    }

    @Test
    fun parsesReleaseJsonAndSanitizesUrls() {
        val json = """
            {
              "tag_name":"v9.9.9",
              "html_url":"https://github.com/termux-learn-crypto/termuxlite/releases/tag/v9.9.9",
              "body":"notes\nSHA-256: aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "assets":[
                {"name":"app-release.apk","browser_download_url":"https://github.com/termux-learn-crypto/termuxlite/releases/download/v9.9.9/app-release.apk"}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseReleaseJson(json, "2.2.0")
        assertEquals("9.9.9", info.latestVersion)
        assertTrue(info.isUpdateAvailable)
        assertTrue(info.downloadUrl.contains("termux-learn-crypto/termuxlite"))
        assertTrue(info.sha256?.length == 64)
    }
}
