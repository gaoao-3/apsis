package dev.keycode.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointProberTest {
    @Test
    fun `normalize 去除空值与非法协议并去重`() {
        val result =
            EndpointProber.normalize(
                listOf(
                    "http://100.120.121.32:3888/",
                    "http://100.120.121.32:3888",
                    "  https://kc.example.com  ",
                    "ws://nope",
                    "",
                    null,
                    "192.168.1.141:3888",
                ),
            )
        assertEquals(listOf("http://100.120.121.32:3888", "https://kc.example.com"), result)
    }

    @Test
    fun `normalize 保留顺序`() {
        val result = EndpointProber.normalize(listOf("http://b", "http://a", "http://c"))
        assertEquals(listOf("http://b", "http://a", "http://c"), result)
    }

    @Test
    fun `isTailnetHost 精确识别 CGNAT 与 MagicDNS 域名并放行局域网`() {
        assertTrue(EndpointProber.isTailnetHost("100.64.0.1"))
        assertTrue(EndpointProber.isTailnetHost("100.120.121.32"))
        assertTrue(EndpointProber.isTailnetHost("100.127.255.254"))
        assertTrue(EndpointProber.isTailnetHost("my-mac.tail12345.ts.net"))
        assertTrue(EndpointProber.isTailnetHost("[fd7a:115c:a1e0::1]"))

        assertFalse(EndpointProber.isTailnetHost("100.63.255.255"))
        assertFalse(EndpointProber.isTailnetHost("100.128.0.1"))
        assertFalse(EndpointProber.isTailnetHost("192.168.1.141"))
        assertFalse(EndpointProber.isTailnetHost("127.0.0.1"))
        assertFalse(EndpointProber.isTailnetHost("localhost"))
        assertFalse(EndpointProber.isTailnetHost("example.com"))
        assertFalse(EndpointProber.isTailnetHost(null))
    }

    @Test
    fun `isTailnetUrl 解析 URL 主机名`() {
        assertTrue(EndpointProber.isTailnetUrl("http://100.120.121.32:3888"))
        assertTrue(EndpointProber.isTailnetUrl("https://ser.tailabc.ts.net:3888/health"))
        assertFalse(EndpointProber.isTailnetUrl("http://192.168.1.141:3888"))
        assertFalse(EndpointProber.isTailnetUrl("http://127.0.0.1:3888"))
    }

    @Test
    fun `pickFastest 在候选为空或全被排除时返回 null`() =
        runBlocking {
            assertNull(EndpointProber.pickFastest(emptyList()))
            assertNull(
                EndpointProber.pickFastest(
                    candidates = listOf("http://100.64.0.1:3888"),
                    excludeUrls = setOf("http://100.64.0.1:3888/"),
                ),
            )
        }
}
