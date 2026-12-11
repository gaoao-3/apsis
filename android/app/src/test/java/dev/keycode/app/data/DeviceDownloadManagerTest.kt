package dev.keycode.app.data

import dev.keycode.app.ui.theme.isThemePackArchive
import dev.keycode.app.ui.theme.isThemePackArchiveName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDownloadManagerTest {

    @Test
    fun sanitizeDownloadFileNamePreservesCompoundExtensionsAndChinese() {
        assertEquals(
            "丛雨_昼夜双生.apsis-theme.zip",
            sanitizeDownloadFileName("丛雨 昼夜双生.apsis-theme.zip", "application/zip"),
        )
        assertEquals(
            "murasame.apsis-theme.png",
            sanitizeDownloadFileName("themes/murasame.apsis-theme.png", "image/png"),
        )
        assertEquals(
            "evil.zip",
            sanitizeDownloadFileName("../../evil.zip", "application/zip"),
        )
        assertEquals(
            "export_data.csv",
            sanitizeDownloadFileName("export_data", "text/csv"),
        )
        assertEquals(
            "bundle.zip",
            sanitizeDownloadFileName("bundle", "application/zip"),
        )
        assertEquals(
            "cover.png",
            sanitizeDownloadFileName("cover", "image/png"),
        )

        val longName = "${"a".repeat(95)}.apsis-theme.zip"
        val truncated = sanitizeDownloadFileName(longName, "application/zip")
        assertTrue(truncated.length <= 80)
        assertTrue("Compound extension must be preserved: $truncated", truncated.endsWith(".apsis-theme.zip"))
    }

    @Test
    fun resolveDownloadMimeTypeMapsKnownAndCompoundExtensions() {
        assertEquals("application/zip", resolveDownloadMimeType("murasame.apsis-theme.zip", "application/octet-stream"))
        assertEquals("image/png", resolveDownloadMimeType("murasame.apsis-theme.png", "application/octet-stream"))
        assertEquals("image/png", resolveDownloadMimeType("legacy.cmo.png", "application/octet-stream"))
        assertEquals(
            "application/vnd.android.package-archive",
            resolveDownloadMimeType("apsis-v0.9.56.apk", "application/octet-stream"),
        )
        assertEquals("text/csv", resolveDownloadMimeType("report.csv", "text/plain; charset=utf-8"))
        assertEquals("application/json", resolveDownloadMimeType("data.unknown", "application/json; charset=utf-8"))
        assertEquals("application/octet-stream", resolveDownloadMimeType("blob.unknown", ""))
    }

    @Test
    fun themePackArchiveDetectionRecognizesZipAndPolyglotPng() {
        assertTrue(isThemePackArchiveName("murasame.apsis-theme.zip"))
        assertTrue(isThemePackArchiveName("MURASAME.APSIS-THEME.PNG"))
        assertTrue(isThemePackArchiveName("pack.cmo.png"))
        assertFalse(isThemePackArchiveName("normal.zip"))
        assertFalse(isThemePackArchiveName("avatar.png"))

        val zipBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        assertTrue(isThemePackArchive("murasame.apsis-theme.zip", zipBytes))
        assertFalse(isThemePackArchive("regular.zip", zipBytes))

        val polyglotBytes = ByteArray(64)
        // PNG magic + IEND marker + PK\x03\x04 payload with >=30 trailing bytes
        polyglotBytes[0] = 0x89.toByte()
        polyglotBytes[1] = 0x50
        polyglotBytes[2] = 0x4E
        polyglotBytes[3] = 0x47
        polyglotBytes[20] = 0x50
        polyglotBytes[21] = 0x4B
        polyglotBytes[22] = 0x03
        polyglotBytes[23] = 0x04
        assertTrue(isThemePackArchive("card.apsis-theme.png", polyglotBytes))

        val plainPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertFalse(isThemePackArchive("fake.apsis-theme.png", plainPng))
    }

    @Test
    fun formatDownloadSizeFormatsBytesKbAndMb() {
        assertEquals("512 B", formatDownloadSize(512))
        assertEquals("2.0 KB", formatDownloadSize(2048))
        assertEquals("2.29 MB", formatDownloadSize(2_401_239))
    }
}
