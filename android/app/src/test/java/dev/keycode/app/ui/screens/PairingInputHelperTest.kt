package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingInputHelperTest {

    @Test
    fun `normalizeHostUrl trims slashes and prepends http when missing`() {
        assertEquals("", PairingInputHelper.normalizeHostUrl("   "))
        assertEquals("http://127.0.0.1:3888", PairingInputHelper.normalizeHostUrl("127.0.0.1:3888/"))
        assertEquals("http://100.64.1.2:3888", PairingInputHelper.normalizeHostUrl("  http://100.64.1.2:3888/// "))
        assertEquals("https://dev.example.ts.net", PairingInputHelper.normalizeHostUrl("HTTPS://dev.example.ts.net/"))
    }

    @Test
    fun `extractFromRawInput handles apsis and legacy keycode deep links`() {
        val raw = "配对深链 : apsis://pair?url=http%3A%2F%2F100.120.121.32%3A3888&code=ab12_cd3-efg"
        val parsed = PairingInputHelper.extractFromRawInput(raw)
        assertEquals(PairingParseSource.DEEP_LINK, parsed.source)
        assertEquals("http://100.120.121.32:3888", parsed.url)
        assertEquals("AB12_CD3-EFG", parsed.code)
        assertEquals(listOf("http://100.120.121.32:3888"), parsed.candidateUrls)

        val legacy = "keycode://pair?url=https%3A%2F%2Fbox.ts.net%3A12443&code=z9y8x7w6v5u4"
        val legacyParsed = PairingInputHelper.extractFromRawInput(legacy)
        assertEquals(PairingParseSource.DEEP_LINK, legacyParsed.source)
        assertEquals("https://box.ts.net:12443", legacyParsed.url)
        assertEquals("Z9Y8X7W6V5U4", legacyParsed.code)
    }

    @Test
    fun `extractFromRawInput parses multi-line terminal output without deep link`() {
        val terminal = """
            === Apsis 配对凭证（30 分钟有效）===
            设备标签 : Android 手机
            配对码   : k9m2_p7q-1ab
            可用地址 :
              - http://192.168.1.24:3888
              - http://100.90.12.5:3888
              - http://192.168.1.24:3888
        """.trimIndent()
        val parsed = PairingInputHelper.extractFromRawInput(terminal)
        assertEquals(PairingParseSource.TERMINAL_OUTPUT, parsed.source)
        assertEquals("http://192.168.1.24:3888", parsed.url)
        assertEquals("K9M2_P7Q-1AB", parsed.code)
        assertEquals(
            listOf("http://192.168.1.24:3888", "http://100.90.12.5:3888"),
            parsed.candidateUrls,
        )

        val englishTerminal = "Pairing Code: ABCDEF123456\nURL: http://10.0.0.5:3888"
        val enParsed = PairingInputHelper.extractFromRawInput(englishTerminal)
        assertEquals(PairingParseSource.TERMINAL_OUTPUT, enParsed.source)
        assertEquals("http://10.0.0.5:3888", enParsed.url)
        assertEquals("ABCDEF123456", enParsed.code)
    }

    @Test
    fun `extractFromRawInput handles bare URLs host-port codes and noise`() {
        val urlParsed = PairingInputHelper.extractFromRawInput("https://my-host.ts.net:3888/")
        assertEquals(PairingParseSource.URL_ONLY, urlParsed.source)
        assertEquals("https://my-host.ts.net:3888", urlParsed.url)
        assertNull(urlParsed.code)

        val hostPortParsed = PairingInputHelper.extractFromRawInput("192.168.31.10:3888")
        assertEquals(PairingParseSource.URL_ONLY, hostPortParsed.source)
        assertEquals("http://192.168.31.10:3888", hostPortParsed.url)

        val ipv6Parsed = PairingInputHelper.extractFromRawInput("[::1]:3888")
        assertEquals(PairingParseSource.URL_ONLY, ipv6Parsed.source)
        assertEquals("http://[::1]:3888", ipv6Parsed.url)

        val badPortParsed = PairingInputHelper.extractFromRawInput("192.168.31.10:99999")
        assertEquals(PairingParseSource.NONE, badPortParsed.source)

        val codeParsed = PairingInputHelper.extractFromRawInput("ab12_cd3-efg")
        assertEquals(PairingParseSource.CODE_ONLY, codeParsed.source)
        assertEquals("AB12_CD3-EFG", codeParsed.code)
        assertNull(codeParsed.url)

        assertEquals(PairingParseSource.NONE, PairingInputHelper.extractFromRawInput("   ").source)
        assertEquals(PairingParseSource.NONE, PairingInputHelper.extractFromRawInput("hello world not a code").source)
    }

    @Test
    fun `extractHost and isTailscaleAddress handle CGNAT boundaries and ts-net`() {
        assertEquals("100.64.0.1", PairingInputHelper.extractHost("http://100.64.0.1:3888/health"))
        assertEquals("[::1]", PairingInputHelper.extractHost("http://[::1]:3888"))
        assertEquals("box.tail123.ts.net", PairingInputHelper.extractHost("https://user@BOX.tail123.ts.net:443/api"))

        assertFalse(PairingInputHelper.isTailscaleAddress("http://100.63.255.255:3888"))
        assertTrue(PairingInputHelper.isTailscaleAddress("http://100.64.0.0:3888"))
        assertTrue(PairingInputHelper.isTailscaleAddress("http://100.127.255.255:3888"))
        assertFalse(PairingInputHelper.isTailscaleAddress("http://100.128.0.1:3888"))
        assertFalse(PairingInputHelper.isTailscaleAddress("http://100.64.256.1:3888"))
        assertTrue(PairingInputHelper.isTailscaleAddress("https://devbox.tailnet.ts.net"))
    }

    @Test
    fun `isLoopbackAddress and detectChannelBadge classify common addresses`() {
        assertTrue(PairingInputHelper.isLoopbackAddress("http://127.0.0.1:3888"))
        assertTrue(PairingInputHelper.isLoopbackAddress("localhost:3888"))
        assertTrue(PairingInputHelper.isLoopbackAddress("http://[::1]:3888"))
        assertFalse(PairingInputHelper.isLoopbackAddress("http://192.168.1.5:3888"))

        assertNull(PairingInputHelper.detectChannelBadge("   "))
        assertEquals("Tailscale", PairingInputHelper.detectChannelBadge("https://100.88.1.2:3888"))
        assertEquals("USB / 本机", PairingInputHelper.detectChannelBadge("http://127.0.0.1:3888"))
        assertEquals("HTTPS", PairingInputHelper.detectChannelBadge("https://apsis.example.com"))
        assertEquals("局域网", PairingInputHelper.detectChannelBadge("http://10.0.0.8:3888"))
        assertEquals("局域网", PairingInputHelper.detectChannelBadge("http://172.16.4.2:3888"))
        assertEquals("局域网", PairingInputHelper.detectChannelBadge("http://192.168.50.9:3888"))
        assertNull(PairingInputHelper.detectChannelBadge("http://172.32.1.1:3888"))
        assertNull(PairingInputHelper.detectChannelBadge("http://example.com:3888"))
    }

    @Test
    fun `buildErrorHint covers expired tsnet loopback and generic network errors`() {
        assertNull(PairingInputHelper.buildErrorHint("http://127.0.0.1:3888", null, false, false))

        val expired = PairingInputHelper.buildErrorHint(
            url = "http://100.80.1.2:3888",
            errorMessage = "HTTP 401: pairing code expired",
            tsnetEnabled = false,
            tsnetReady = false,
        )
        assertEquals(PairingHintAction.NONE, expired?.action)
        assertEquals("配对码可能已失效", expired?.title)

        val tsnetDisabled = PairingInputHelper.buildErrorHint(
            url = "http://100.80.1.2:3888",
            errorMessage = "Failed to connect",
            tsnetEnabled = false,
            tsnetReady = false,
        )
        assertEquals(PairingHintAction.ENABLE_TSNET, tsnetDisabled?.action)

        val tsnetWarming = PairingInputHelper.buildErrorHint(
            url = "http://100.80.1.2:3888",
            errorMessage = "timeout",
            tsnetEnabled = true,
            tsnetReady = false,
        )
        assertEquals(PairingHintAction.NONE, tsnetWarming?.action)
        assertEquals("内置 Tailscale 尚未就绪", tsnetWarming?.title)

        val loopback = PairingInputHelper.buildErrorHint(
            url = "http://127.0.0.1:3888",
            errorMessage = "Connection refused",
            tsnetEnabled = false,
            tsnetReady = false,
        )
        assertEquals(PairingHintAction.COPY_ADB_REVERSE, loopback?.action)

        val generic = PairingInputHelper.buildErrorHint(
            url = "http://192.168.1.9:3888",
            errorMessage = "No route to host",
            tsnetEnabled = false,
            tsnetReady = false,
        )
        assertEquals(PairingHintAction.NONE, generic?.action)
        assertEquals("网络排查建议", generic?.title)
    }
}
