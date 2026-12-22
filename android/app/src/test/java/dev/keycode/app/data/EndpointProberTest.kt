package dev.keycode.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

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

    @Test
    fun `isSameHost 与 matchesEnvironment 准确匹配主机和环境`() {
        assertTrue(EndpointProber.isSameHost("http://100.120.121.32:4567/health", "100.120.121.32"))
        assertTrue(EndpointProber.isSameHost("https://MY-HOST.ts.net:3888", "my-host.ts.net."))
        assertFalse(EndpointProber.isSameHost("http://100.120.121.32:3888", "100.120.121.99"))
        assertFalse(EndpointProber.isSameHost("http://100.120.121.32:3888", null))

        val envA = HealthResponse(ok = true, environmentId = "env-a")
        assertTrue(EndpointProber.matchesEnvironment(envA, "env-a"))
        assertFalse(EndpointProber.matchesEnvironment(envA, "env-b"))
        assertTrue(EndpointProber.matchesEnvironment(envA, ""))
        assertTrue(EndpointProber.matchesEnvironment(HealthResponse(ok = true, environmentId = ""), "env-a"))
    }

    private class LocalMockHealthServer(
        private val respond: (authorizationHeader: String?) -> String,
    ) : AutoCloseable {
        private val running = AtomicBoolean(true)
        private val serverSocket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String = "http://127.0.0.1:${serverSocket.localPort}"

        private val worker =
            thread(isDaemon = true, name = "endpoint-prober-test-http") {
                while (running.get()) {
                    val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                    runCatching {
                        socket.use { client ->
                            client.soTimeout = 2_000
                            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                            reader.readLine() ?: return@use
                            var authHeader: String? = null
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                if (line.startsWith("Authorization:", ignoreCase = true)) {
                                    authHeader = line.substringAfter(':', "").trim()
                                }
                            }
                            val bodyBytes = respond(authHeader).toByteArray(Charsets.UTF_8)
                            val response =
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                            val out = client.getOutputStream()
                            out.write(response.toByteArray(Charsets.UTF_8))
                            out.write(bodyBytes)
                            out.flush()
                        }
                    }
                }
            }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
            worker.join(1_000)
        }
    }

    @Test
    fun `probeWithUrls 携带 Bearer 令牌读取候选地址且未鉴权返回空列表`() =
        runBlocking {
            LocalMockHealthServer { auth ->
                if (auth == "Bearer secret-token") {
                    """{"ok":true,"environmentId":"env-a","urls":["http://100.64.0.2:3888","http://192.168.1.9:3888"]}"""
                } else {
                    """{"ok":true,"environmentId":"env-a","urls":[]}"""
                }
            }.use { server ->
                val authed = EndpointProber.probeWithUrls(server.baseUrl, accessToken = "secret-token")
                assertNotNull(authed)
                assertEquals(listOf("http://100.64.0.2:3888", "http://192.168.1.9:3888"), authed?.second)

                val unauthed = EndpointProber.probeWithUrls(server.baseUrl)
                assertNotNull(unauthed)
                assertEquals(emptyList<String>(), unauthed?.second)
            }
        }

    @Test
    fun `pickFastestWithHealth 忽略 environmentId 不匹配的节点`() =
        runBlocking {
            LocalMockHealthServer {
                """{"ok":true,"environmentId":"env-wrong","urls":["http://10.0.0.1:3888"]}"""
            }.use { wrongServer ->
                LocalMockHealthServer {
                    """{"ok":true,"environmentId":"env-right","urls":["http://10.0.0.2:3888"]}"""
                }.use { rightServer ->
                    val picked =
                        EndpointProber.pickFastestWithHealth(
                            candidates = listOf(wrongServer.baseUrl, rightServer.baseUrl),
                            accessToken = "tok",
                            expectedEnvironmentId = "env-right",
                        )
                    assertNotNull(picked)
                    assertEquals(rightServer.baseUrl, picked?.first)
                    assertEquals("env-right", picked?.second?.environmentId)
                    assertEquals(listOf("http://10.0.0.2:3888"), picked?.second?.urls)
                }
            }
        }
}
