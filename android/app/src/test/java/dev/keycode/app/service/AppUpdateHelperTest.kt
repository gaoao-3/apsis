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
        assertTrue(AppUpdateHelper.isTrustedDownloadUrl("https://github.com/gaoao-3/apsis/releases/download/v0.9.26/app.apk"))
        assertTrue(AppUpdateHelper.isTrustedDownloadUrl("https://objects.githubusercontent.com/some/file.apk"))
        assertFalse(AppUpdateHelper.isTrustedDownloadUrl("http://github.com/gaoao-3/apsis/app.apk"))
        assertFalse(AppUpdateHelper.isTrustedDownloadUrl("https://evil.example.com/app.apk"))
    }

    @Test
    fun `parses GitHub release JSON and SHA256SUMS for Apsis and legacy KeyCode assets`() {
        val sample = """
            {
              "tag_name": "v0.9.67",
              "name": "Apsis v0.9.67",
              "body": "Fluid updates & widgets",
              "html_url": "https://github.com/gaoao-3/apsis/releases/tag/v0.9.67",
              "assets": [
                {
                  "name": "Apsis-v0.9.67-release.apk",
                  "browser_download_url": "https://github.com/gaoao-3/apsis/releases/download/v0.9.67/Apsis-v0.9.67-release.apk",
                  "size": 19123456
                },
                {
                  "name": "SHA256SUMS.txt",
                  "browser_download_url": "https://github.com/gaoao-3/apsis/releases/download/v0.9.67/SHA256SUMS.txt",
                  "size": 120
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateHelper.parseGitHubReleaseJson(sample)
        assertNotNull(parsed)
        assertEquals("Apsis v0.9.67", parsed!!.title)
        assertEquals("0.9.67", parsed.version)
        assertEquals("Apsis-v0.9.67-release.apk", parsed.apkName)
        assertEquals(19123456L, parsed.sizeBytes)
        assertNotNull(parsed.sha256Url)

        val sha = AppUpdateHelper.parseSha256ForFile(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  Apsis-v0.9.67-release.apk",
            "Apsis-v0.9.67-release.apk",
        )
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", sha)

        val legacySample = """
            {
              "tag_name": "v0.9.26",
              "name": "KeyCode v0.9.26",
              "body": "Legacy release",
              "html_url": "https://github.com/gaoao-3/apsis/releases/tag/v0.9.26",
              "assets": [
                {
                  "name": "KeyCode-v0.9.26-release.apk",
                  "browser_download_url": "https://github.com/gaoao-3/apsis/releases/download/v0.9.26/KeyCode-v0.9.26-release.apk",
                  "size": 18123456
                }
              ]
            }
        """.trimIndent()
        val legacyParsed = AppUpdateHelper.parseGitHubReleaseJson(legacySample)
        assertNotNull(legacyParsed)
        assertEquals("0.9.26", legacyParsed!!.version)
        assertEquals("KeyCode-v0.9.26-release.apk", legacyParsed.apkName)
        val legacySha = AppUpdateHelper.parseSha256ForFile(
            "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210  KeyCode-v0.9.26-release.apk",
            "KeyCode-v0.9.26-release.apk",
        )
        assertEquals("fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210", legacySha)
    }
}
