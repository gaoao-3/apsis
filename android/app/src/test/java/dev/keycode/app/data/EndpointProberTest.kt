package dev.keycode.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `pickFastest 在候选为空时返回 null`() =
        runBlocking {
            assertNull(EndpointProber.pickFastest(emptyList()))
        }
}
