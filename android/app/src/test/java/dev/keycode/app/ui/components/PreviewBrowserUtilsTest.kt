package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewBrowserUtilsTest {
    @Test
    fun resolvesLoopbackDomainsAndSearchQueries() {
        assertEquals("http://localhost:5173", resolvePreviewAddressInput("localhost:5173"))
        assertEquals("http://localhost:5173", resolvePreviewAddressInput("localhost：5173"))
        assertEquals("https://example.com", resolvePreviewAddressInput("example。com"))
        assertEquals("http://127.0.0.1:3000/app", resolvePreviewAddressInput("127.0.0.1:3000/app"))
        assertEquals("http://192.168.1.20:8080", resolvePreviewAddressInput("192.168.1.20:8080"))
        assertEquals("https://example.com/docs", resolvePreviewAddressInput("example.com/docs"))
        assertEquals("https://github.com/t3dotgg", resolvePreviewAddressInput("https://github.com/t3dotgg"))
        assertEquals(
            "https://www.google.com/search?q=jetpack+compose+webview",
            resolvePreviewAddressInput("jetpack compose webview"),
        )
        assertEquals("", resolvePreviewAddressInput("javascript:alert(1)"))
    }

    @Test
    fun rewritesLoopbackUrlsThroughDaemonProxyAndStripsTokenOnDisplay() {
        val base = "https://dev.tailnet.ts.net:8443"
        val loaded = toWebViewLoadUrl(
            displayUrl = "http://localhost:5173/dashboard?tab=2#top",
            daemonBaseUrl = base,
            accessToken = "secret-tok",
        )
        assertEquals(
            "https://dev.tailnet.ts.net:8443/api/preview/proxy/5173/dashboard?tab=2&token=secret-tok#top",
            loaded,
        )

        val restored = fromWebViewUrlToDisplayUrl(loaded, base)
        assertEquals("http://localhost:5173/dashboard?tab=2#top", restored)

        // External HTTPS URL stays untouched
        val external = "https://developer.android.com/compose"
        assertEquals(external, toWebViewLoadUrl(external, base, "secret-tok"))
        assertEquals(external, fromWebViewUrlToDisplayUrl(external, base))
    }

    @Test
    fun formatsPickedElementAndConsoleLogsForAgent() {
        val elPrompt = formatPickedElementPrompt(
            pageUrl = "http://localhost:5173/settings",
            element = PickedElementInfo(
                tag = "button",
                selector = "button.save-btn",
                text = "保存配置",
                rect = "120×40 @ (24, 480)",
                styles = "color: rgb(255,255,255); font-size: 14px",
                htmlSnippet = "<button class=\"save-btn\">保存配置</button>",
            ),
            userNote = "把这个按钮改成圆角 8px",
        )
        assertTrue(elPrompt.contains("把这个按钮改成圆角 8px"))
        assertTrue(elPrompt.contains("`button.save-btn`"))
        assertTrue(elPrompt.contains("`http://localhost:5173/settings`"))

        val logPrompt = formatConsoleLogsPrompt(
            pageUrl = "http://localhost:5173/",
            entries = listOf(
                PreviewConsoleEntry(1L, "error", "TypeError: Cannot read properties of undefined", "App.tsx:42"),
                PreviewConsoleEntry(2L, "network", "GET /api/user -> 500"),
            ),
        )
        assertTrue(logPrompt.contains("[ERROR] TypeError"))
        assertTrue(logPrompt.contains("[NETWORK] GET /api/user -> 500"))
    }

    @Test
    fun extractsAndNormalizesLocalPreviewUrlsFromAgentAndTerminalOutput() {
        val sample = """
            VITE v6.1.0 ready in 180 ms
              ➜  Local:   http://127.0.0.1:5173/
              ➜  API:     http://0.0.0.0:3100/dashboard?tab=1.
              ➜  Ignore:  http://localhost:80/ and https://example.com
              ➜  Dup:     http://localhost:5173/
        """.trimIndent()
        assertEquals(
            listOf("http://localhost:5173/", "http://localhost:3100/dashboard?tab=1"),
            extractLocalPreviewUrls(sample),
        )
    }

    @Test
    fun ignoresProxyDaemonAndApiUrlsAndPreventsRecursiveProxyWrapping() {
        val noisy = """
            Environment=HTTP_PROXY=http://127.0.0.1:7890
            Environment=HTTPS_PROXY=http://127.0.0.1:7891
            Daemon=http://127.0.0.1:3888/api/preview/proxy/5173/
            Relay=http://127.0.0.1:3425/v1/chat/completions
            Ollama=http://localhost:11434/api/tags
            RealDev=http://127.0.0.1:5174/preview
        """.trimIndent()
        assertEquals(
            listOf("http://localhost:5174/preview"),
            extractLocalPreviewUrls(noisy),
        )

        // 已带 /api/preview/proxy/ 或指向 daemon 自身端口（如 adb reverse 127.0.0.1:3888）时绝不再套娃包装
        val alreadyProxied = "http://127.0.0.1:3888/api/preview/proxy/5173/dashboard"
        assertEquals(
            alreadyProxied,
            toWebViewLoadUrl(alreadyProxied, "http://127.0.0.1:3888", "pv_token"),
        )
        val daemonSelf = "http://127.0.0.1:3888/health"
        assertEquals(
            daemonSelf,
            toWebViewLoadUrl(daemonSelf, "http://127.0.0.1:3888", "pv_token"),
        )
        // 普通本地开发端口仍正常走反代
        assertEquals(
            "http://127.0.0.1:3888/api/preview/proxy/5173/app?token=pv_token",
            toWebViewLoadUrl("http://localhost:5173/app", "http://127.0.0.1:3888", "pv_token"),
        )
    }
}
