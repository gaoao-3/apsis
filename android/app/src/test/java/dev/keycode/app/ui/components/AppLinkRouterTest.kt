package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLinkRouterTest {

    @Test
    fun `isSafeExternalScheme allows safe schemes and rejects dangerous schemes`() {
        listOf("http", "https", "HTTP", "mailto", "tel", "sms", "geo", "apsis", "keycode").forEach {
            assertTrue("expected safe: $it", isSafeExternalScheme(it))
        }
        listOf("file", "content", "javascript", "data", "blob", "about", "chrome", "", null).forEach {
            assertFalse("expected blocked: $it", isSafeExternalScheme(it))
        }
    }

    @Test
    fun `parseAndroidIntentFallbackUrl extracts decoded http or https fallback only`() {
        val ok = "intent://example.com/path#Intent;scheme=https;package=com.example;S.browser_fallback_url=https%3A%2F%2Fexample.com%2Fa%2Bb%3Fx%3D1;end"
        assertEquals("https://example.com/a+b?x=1", parseAndroidIntentFallbackUrl(ok))

        val unsafe = "intent://x#Intent;S.browser_fallback_url=javascript%3Aalert(1);end"
        assertNull(parseAndroidIntentFallbackUrl(unsafe))

        val fileFallback = "intent://x#Intent;S.browser_fallback_url=file%3A%2F%2F%2Fetc%2Fpasswd;end"
        assertNull(parseAndroidIntentFallbackUrl(fileFallback))

        assertNull(parseAndroidIntentFallbackUrl("https://example.com"))
    }

    @Test
    fun `trimBalancedUrlEnd preserves balanced parens and strips sentence punctuation`() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Kotlin_(programming_language)",
            trimBalancedUrlEnd("https://en.wikipedia.org/wiki/Kotlin_(programming_language)"),
        )
        assertEquals(
            "https://en.wikipedia.org/wiki/Kotlin_(programming_language)",
            trimBalancedUrlEnd("https://en.wikipedia.org/wiki/Kotlin_(programming_language)).。"),
        )
        assertEquals(
            "https://example.com/docs/a",
            trimBalancedUrlEnd("https://example.com/docs/a,；！"),
        )
        assertEquals(
            "https://example.com/arr[0]",
            trimBalancedUrlEnd("https://example.com/arr[0]]"),
        )
    }

    @Test
    fun `classifyInAppLink routes all supported and blocked URI categories`() {
        val root = "/home/user/repo"

        assertEquals(
            InAppLinkAction.OpenArtifact("art_abc123"),
            classifyInAppLink("apsis://artifact/art_abc123", root),
        )
        assertEquals(
            InAppLinkAction.OpenArtifact("art_legacy1"),
            classifyInAppLink("keycode://artifact/art_legacy1?v=2", root),
        )
        assertEquals(
            InAppLinkAction.OpenSwarmBoard("sidecar://swarm/swarm_board/?auto_open=false"),
            classifyInAppLink("sidecar://swarm/swarm_board/?auto_open=false", root),
        )
        assertEquals(
            InAppLinkAction.OpenSwarmBoard("sidecar://swarm"),
            classifyInAppLink("sidecar://swarm", root),
        )
        assertEquals(
            InAppLinkAction.OpenThread("thr_42"),
            classifyInAppLink("apsis://threads/thr_42", root),
        )
        assertEquals(
            InAppLinkAction.OpenNewSession,
            classifyInAppLink("apsis://new-session", root),
        )
        assertTrue(
            classifyInAppLink("apsis://theme?url=https%3A%2F%2Fexample.com%2Fp.zip", root) is InAppLinkAction.OpenThemeDeepLink,
        )
        assertTrue(
            classifyInAppLink("apsis://settings/chat", root) is InAppLinkAction.OpenAppDeepLink,
        )
        assertEquals(
            InAppLinkAction.OpenHostFile(HostFileLinkTarget("src/Main.kt", 10, 20)),
            classifyInAppLink("file:///home/user/repo/src/Main.kt#L10-L20", root),
        )
        assertEquals(
            InAppLinkAction.OpenHostFile(HostFileLinkTarget("src/Main.kt", 42, 42)),
            classifyInAppLink("file:///C:/repo/src/Main.kt:42", "C:\\repo"),
        )
        assertTrue(classifyInAppLink("file:///etc/passwd", root) is InAppLinkAction.Blocked)
        assertTrue(classifyInAppLink("file:///D:/other/secret.kt", "C:\\repo") is InAppLinkAction.Blocked)
        assertEquals(
            InAppLinkAction.OpenWebUrl("https://example.com/a"),
            classifyInAppLink("https://example.com/a", root),
        )
        assertEquals(
            InAppLinkAction.OpenWebUrl("https://www.example.com/docs"),
            classifyInAppLink("www.example.com/docs", root),
        )
        assertEquals(
            InAppLinkAction.OpenExternalSystem("mailto:hi@example.com"),
            classifyInAppLink("mailto:hi@example.com", root),
        )
        assertEquals(
            InAppLinkAction.OpenExternalSystem("tel:+8613800000000"),
            classifyInAppLink("tel:+8613800000000", root),
        )
        assertEquals(
            InAppLinkAction.OpenWebUrl("https://fallback.example.com/p"),
            classifyInAppLink(
                "intent://host#Intent;S.browser_fallback_url=https%3A%2F%2Ffallback.example.com%2Fp;end",
                root,
            ),
        )
        assertTrue(classifyInAppLink("#section-1", root) is InAppLinkAction.Blocked)
        assertTrue(classifyInAppLink("conversation://3829aac0", root) is InAppLinkAction.Blocked)
        assertTrue(classifyInAppLink("javascript:alert(1)", root) is InAppLinkAction.Blocked)
        assertTrue(classifyInAppLink("", root) is InAppLinkAction.Blocked)
    }

    @Test
    fun `buildUserBubbleAnnotatedString marks bare URLs with balanced parens and sidecar swarm URI`() {
        val text = "看看 https://en.wikipedia.org/wiki/Kotlin_(programming_language) 和 sidecar://swarm/swarm_board/?auto_open=false，谢谢"
        val annotated = buildUserBubbleAnnotatedString(text, Color.Cyan)
        val links = annotated.getLinkAnnotations(0, annotated.length)
        assertEquals(2, links.size)
        assertTrue(links[0].item.toString().contains("https://en.wikipedia.org/wiki/Kotlin_(programming_language)"))
        assertTrue(links[1].item.toString().contains("sidecar://swarm/swarm_board/?auto_open=false"))
    }

    @Test
    fun `parseSwarmSidecarUri parses tab, channel, seq, fragment, member and auto_open`() {
        val deep = parseSwarmSidecarUri("sidecar://swarm/swarm_board/?tab=board&channel=%23ui&seq=12&auto_open=false")
        assertEquals("open_board", deep?.action)
        assertEquals("board", deep?.tab)
        assertEquals("ui", deep?.channel)
        assertEquals(12, deep?.seq)
        assertEquals(false, deep?.autoOpen)

        val memberLink = parseSwarmSidecarUri("sidecar://swarm/members/android-swarm")
        assertEquals("members", memberLink?.tab)
        assertEquals("android-swarm", memberLink?.member)

        val fragLink = parseSwarmSidecarUri("sidecar://swarm#42")
        assertEquals("board", fragLink?.tab)
        assertEquals(42, fragLink?.seq)

        assertNull(parseSwarmSidecarUri("https://example.com"))
    }
}
