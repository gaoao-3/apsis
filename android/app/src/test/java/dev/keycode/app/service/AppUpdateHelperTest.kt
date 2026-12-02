package dev.keycode.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateHelperTest {

    @Test
    fun `version comparison handles semver and fluid suffixes`() {
        assertTrue(AppUpdateHelper.isNewer("v0.9.26", "0.9.25"))
        assertFalse(AppUpdateHelper.isNewer("0.9.25", "v0.9.25"))
        assertTrue(AppUpdateHelper.isNewer("0.9.26-fluid2", "0.9.26-fluid1"))
        assertTrue(AppUpdateHelper.isNewer("1.0.0", "0.9.99"))
    }

    @Test
    fun `trusted download url allows only github https hosts`() {
        assertTrue(AppUpdateHelper.isTrustedDownloadUrl("https://github.com/gaoao-3/keycode/releases/download/v0.9.26/app.apk"))
        assertTrue(AppUpdateHelper.isTrustedDownloadUrl("https://objects.githubusercontent.com/some/file.apk"))
        assertFalse(AppUpdateHelper.isTrustedDownloadUrl("http://github.com/gaoao-3/keycode/app.apk"))
        assertFalse(AppUpdateHelper.isTrustedDownloadUrl("https://evil.example.com/app.apk"))
    }

    @Test
    fun `parses GitHub release JSON and SHA256SUMS`() {
        val sample = """
            {
              "tag_name": "v0.9.26",
              "name": "KeyCode v0.9.26",
              "body": "Fluid updates & widgets",
              "html_url": "https://github.com/gaoao-3/keycode/releases/tag/v0.9.26",
              "assets": [
                {
                  "name": "KeyCode-v0.9.26-release.apk",
                  "browser_download_url": "https://github.com/gaoao-3/keycode/releases/download/v0.9.26/KeyCode-v0.9.26-release.apk",
                  "size": 19123456
                },
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/gaoao-3/keycode/releases/download/v0.9.26/SHA256SUMS.txt",
                  "size": 120
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateHelper.parseGitHubReleaseJson(sample)
        assertNotNull(parsed)
        assertEquals("0.9.26", parsed!!.version)
        assertEquals(19123456L, parsed.sizeBytes)
        assertNotNull(parsed.sha256Url)

        val sha = AppUpdateHelper.parseSha256ForFile(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  KeyCode-v0.9.26-release.apk",
            "KeyCode-v0.9.26-release.apk",
        )
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", sha)
    }
}
