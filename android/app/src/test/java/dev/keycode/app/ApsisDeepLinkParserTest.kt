package dev.keycode.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApsisDeepLinkParserTest {

    @Test
    fun `parseThreadId accepts apsis and legacy keycode schemes with decoding`() {
        assertEquals("thr_123", ApsisDeepLinkParser.parseThreadId("apsis://threads/thr_123"))
        assertEquals("thr_123", ApsisDeepLinkParser.parseThreadId("keycode://threads/thr_123"))
        assertEquals("thr_123", ApsisDeepLinkParser.parseThreadId("APSIS://threads/thr_123?from=widget#top"))
        assertEquals("thr+1/a b", ApsisDeepLinkParser.parseThreadId("KeYcOdE://threads/thr%2B1%2Fa%20b?x=1"))
        assertEquals("thr+raw", ApsisDeepLinkParser.parseThreadId("apsis://threads/thr+raw"))
        assertNull(ApsisDeepLinkParser.parseThreadId("apsis://threads/"))
        assertNull(ApsisDeepLinkParser.parseThreadId("apsis://threads/?from=widget"))
        assertNull(ApsisDeepLinkParser.parseThreadId("https://example.com/threads/thr_123"))
        assertNull(ApsisDeepLinkParser.parseThreadId(null))
    }

    @Test
    fun `isNewSession accepts apsis and legacy keycode schemes`() {
        assertTrue(ApsisDeepLinkParser.isNewSession("apsis://new-session"))
        assertTrue(ApsisDeepLinkParser.isNewSession("keycode://new-session"))
        assertTrue(ApsisDeepLinkParser.isNewSession("APSIS://new-session?source=widget"))
        assertTrue(ApsisDeepLinkParser.isNewSession("KeyCode://new-session/#focus"))
        assertFalse(ApsisDeepLinkParser.isNewSession("apsis://new-session-extra"))
        assertFalse(ApsisDeepLinkParser.isNewSession("https://apsis.dev/new-session"))
        assertFalse(ApsisDeepLinkParser.isNewSession(null))
    }

    @Test
    fun `parsePairingInput accepts apsis and legacy keycode pairing links`() {
        val apsisLink = "apsis://pair?url=http%3A%2F%2F100.120.121.32%3A3888&code=ABCD1234EFGH"
        assertEquals(
            "http://100.120.121.32:3888" to "ABCD1234EFGH",
            ApsisDeepLinkParser.parsePairingInput(apsisLink),
        )

        val legacyLink = "KEYCODE://pair?url=https%3A%2F%2Fkc.example.com%3A12443&code=123456"
        assertEquals(
            "https://kc.example.com:12443" to "123456",
            ApsisDeepLinkParser.parsePairingInput(legacyLink),
        )

        assertNull(ApsisDeepLinkParser.parsePairingInput("apsis://theme?url=https%3A%2F%2Fexample.com%2Fpack.zip"))
        assertNull(ApsisDeepLinkParser.parsePairingInput("apsis://pair?url=http%3A%2F%2F127.0.0.1%3A3888"))
        assertNull(ApsisDeepLinkParser.parsePairingInput("https://example.com/pair?url=http://a&code=1"))
    }

    @Test
    fun `parseArtifactId and parseDestinationRoute handle apsis and legacy keycode schemes`() {
        assertEquals("art_1234", ApsisDeepLinkParser.parseArtifactId("apsis://artifact/art_1234"))
        assertEquals("art_legacy_9", ApsisDeepLinkParser.parseArtifactId("KEYCODE://artifact/art_legacy_9?v=3#top"))
        assertNull(ApsisDeepLinkParser.parseArtifactId("apsis://artifact/not-valid"))
        assertNull(ApsisDeepLinkParser.parseArtifactId("https://example.com/artifact/art_1234"))

        assertEquals("settings", ApsisDeepLinkParser.parseDestinationRoute("apsis://settings"))
        assertEquals("settings/chat", ApsisDeepLinkParser.parseDestinationRoute("apsis://settings/chat"))
        assertEquals("settings/updates", ApsisDeepLinkParser.parseDestinationRoute("keycode://settings/updates?from=push"))
        assertEquals("usage", ApsisDeepLinkParser.parseDestinationRoute("apsis://usage"))
        assertEquals("host", ApsisDeepLinkParser.parseDestinationRoute("apsis://host"))
        assertEquals("browser", ApsisDeepLinkParser.parseDestinationRoute("apsis://browser"))
        assertEquals("worktrees", ApsisDeepLinkParser.parseDestinationRoute("apsis://worktrees"))
        assertEquals("theme_workshop", ApsisDeepLinkParser.parseDestinationRoute("apsis://theme-workshop"))
        assertEquals("theme_workshop", ApsisDeepLinkParser.parseDestinationRoute("keycode://theme_workshop"))
        assertNull(ApsisDeepLinkParser.parseDestinationRoute("apsis://settings/.."))
        assertNull(ApsisDeepLinkParser.parseDestinationRoute("apsis://settings/a/b"))
        assertNull(ApsisDeepLinkParser.parseDestinationRoute("apsis://unknown"))
    }
}
