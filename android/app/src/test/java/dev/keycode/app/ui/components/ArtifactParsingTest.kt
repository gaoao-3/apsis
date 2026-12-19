package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactParsingTest {

    @Test
    fun parsesArtifactCommentMarker() {
        assertEquals("art_1a2b3c4d5e6f7a8b", parseArtifactCommentId("<!--apsis-artifact: art_1a2b3c4d5e6f7a8b-->"))
        assertEquals("art_abc_123", parseArtifactCommentId("  <!--  apsis-artifact : art_abc_123  --> "))
        assertNull(parseArtifactCommentId("<!-- normal comment -->"))
        assertNull(parseArtifactCommentId("<!--apsis-next: hello-->"))
    }

    @Test
    fun parsesArtifactUriScheme() {
        assertEquals("art_9988aabb", parseArtifactSchemeId("apsis://artifact/art_9988aabb"))
        assertEquals("art_9988aabb", parseArtifactSchemeId("APSIS://ARTIFACT/art_9988aabb?v=2"))
        assertEquals("art_old123", parseArtifactSchemeId("keycode://artifact/art_old123"))
        assertNull(parseArtifactSchemeId("https://example.com/art_9988aabb"))
        assertNull(parseArtifactSchemeId("file:///tmp/a.html"))
    }

    @Test
    fun parsesArtifactFenceAttributes() {
        val meta = parseArtifactFenceMeta("""title="架构对比页" kind="html" note="v1 初稿" id="art_01abc"""")
        assertEquals("art_01abc", meta.id)
        assertEquals("架构对比页", meta.title)
        assertEquals("html", meta.kind)
        assertEquals("v1 初稿", meta.note)

        val mdMeta = parseArtifactFenceMeta("kind=md title='设计说明'")
        assertEquals("markdown", mdMeta.kind)
        assertEquals("设计说明", mdMeta.title)
    }

    @Test
    fun injectsThemeAndViewportShimIntoHtml() {
        val wrapped = injectApsisArtifactShim("<h1>Hello</h1>", isDark = true, desktopViewport = false)
        assertTrue(wrapped.contains("window.apsis={theme:'dark'"))
        assertTrue(wrapped.contains("width=device-width"))

        val fullDoc = injectApsisArtifactShim(
            "<!DOCTYPE html><html><head><title>T</title></head><body>Hi</body></html>",
            isDark = false,
            desktopViewport = true,
            uiStyle = "retro",
            accentHex = "#4ADE80",
        )
        assertTrue(fullDoc.contains("id=\"apsis-motion-kit\""))
        assertTrue(fullDoc.contains("styleName='retro'"))
        assertTrue(fullDoc.contains("--apsis-accent:#4ADE80"))
        assertTrue(fullDoc.contains("motion:motion"))
        assertTrue(fullDoc.contains("flipNumber:function"))
        assertTrue(fullDoc.contains("transition:function"))
        assertTrue(fullDoc.contains("configure:function"))
        assertTrue(fullDoc.contains("sortable:function"))
        assertTrue(fullDoc.contains("kanban:function"))
        assertTrue(fullDoc.contains("animateChart:function"))
        assertTrue(fullDoc.contains("apsis-drag-active"))
        assertTrue(fullDoc.contains("apsis-lane-over"))
        assertTrue(fullDoc.contains("window.apsis={theme:'light'"))
        assertTrue(fullDoc.contains("width=1024"))
    }

    @Test
    fun markdownPromotesArtifactCommentAndStandaloneLinkToArtifactCardBlock() {
        val md = """
            已完成原型设计：

            <!--apsis-artifact: art_aabbccdd-->

            [第二版设计稿](apsis://artifact/art_11223344)
        """.trimIndent()
        val blocks = splitBlocks(md)
        val artBlocks = blocks.filterIsInstance<MdBlock.ArtifactCardBlock>()
        assertEquals(2, artBlocks.size)
        assertEquals("art_aabbccdd", artBlocks[0].artifactId)
        assertEquals("art_11223344", artBlocks[1].artifactId)
        assertEquals("第二版设计稿", artBlocks[1].fallbackTitle)
    }

    @Test
    fun stripsExistingViewportMetaSoDesktopToggleTakesEffect() {
        val raw = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <meta name="description" content="viewport showcase">
              <META CONTENT="width=device-width" NAME='viewport' />
            </head>
            <body>Hi</body>
            </html>
        """.trimIndent()

        val desktop = injectApsisArtifactShim(
            rawHtml = raw,
            isDark = true,
            desktopViewport = true,
            artifactId = "art_test_01",
            version = 3,
        )
        assertEquals(1, Regex("""name="viewport"""", RegexOption.IGNORE_CASE).findAll(desktop).count())
        assertFalse("old mobile viewport meta should be stripped", desktop.contains("width=device-width"))
        assertTrue("desktop 1024px viewport meta should be injected", desktop.contains("width=1024"))
        assertTrue("non-viewport meta must remain intact", desktop.contains("""name="description" content="viewport showcase""""))
        assertTrue(desktop.contains("viewport:'desktop'"))
        assertTrue(desktop.contains("var aid='art_test_01';"))
        assertTrue(desktop.contains("var ver=3;"))
    }

    @Test
    fun shimDoesNotCollideWithHeaderTagAndExposesExtendedBridge() {
        val noHead = "<html><header class=\"top\">Nav</header><body>Main</body></html>"
        val injected = injectApsisArtifactShim(
            rawHtml = noHead,
            isDark = false,
            desktopViewport = false,
            artifactId = "art_safe'bad",
            version = 2,
        )
        val htmlEnd = injected.indexOf("<html>") + "<html>".length
        val headerPos = injected.indexOf("<header")
        val headStart = injected.indexOf("<head>")
        assertTrue("synthesized <head> must precede <header>", headStart in htmlEnd until headerPos)
        assertTrue(injected.contains("copyText:function"))
        assertTrue(injected.contains("toast:function"))
        assertTrue(injected.contains("haptic:function"))
        assertTrue(injected.contains("openArtifact:function"))
        assertTrue(injected.contains("downloadFile:function"))
        assertTrue(injected.contains("setState:function"))
        assertTrue(injected.contains("getState:function"))
        assertTrue(injected.contains("window.matchMedia=function"))
        assertTrue(injected.contains("closest('a[download]')"))
        assertTrue(injected.contains("addEventListener('error'"))
        assertTrue(injected.contains("addEventListener('unhandledrejection'"))
        assertTrue("unsafe characters stripped from artifactId", injected.contains("var aid='art_safebad';"))
    }

    @Test
    fun decodesPlainBase64AndUrlEncodedDownloadPayloads() {
        val (csvBytes, csvMime) = decodeDownloadPayload("a,b\n1,2", "text/csv")
        assertEquals("text/csv", csvMime)
        assertEquals("a,b\n1,2", csvBytes.toString(Charsets.UTF_8))

        // Base64 "hello" -> aGVsbG8=
        val (b64Bytes, b64Mime) = decodeDownloadPayload("data:image/png;base64,aGVsbG8=", "")
        assertEquals("image/png", b64Mime)
        assertEquals("hello", b64Bytes.toString(Charsets.UTF_8))

        val (urlBytes, urlMime) = decodeDownloadPayload("data:text/plain;charset=utf-8,hello%20apsis", "")
        assertEquals("text/plain", urlMime)
        assertEquals("hello apsis", urlBytes.toString(Charsets.UTF_8))
    }

    @Test
    fun rewritesPrefersColorSchemeOnlyInsideStyleBlocks() {
        val raw = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                @media (prefers-color-scheme: dark) { body { background: #000; } }
                @media screen and (prefers-color-scheme: light) and (min-width: 780px) { .g { display: grid; } }
              </style>
            </head>
            <body><p>Demo text: (prefers-color-scheme: dark)</p></body>
            </html>
        """.trimIndent()

        val forcedLight = rewritePrefersColorSchemeCss(raw, isDark = false)
        assertTrue(forcedLight.contains("@media (max-width: 0px) { body { background: #000; } }"))
        assertTrue(forcedLight.contains("@media screen and (min-width: 0px) and (min-width: 780px)"))
        assertTrue("body text must not be rewritten", forcedLight.contains("<p>Demo text: (prefers-color-scheme: dark)</p>"))

        val forcedDark = rewritePrefersColorSchemeCss(raw, isDark = true)
        assertTrue(forcedDark.contains("@media (min-width: 0px) { body { background: #000; } }"))
        assertTrue(forcedDark.contains("@media screen and (max-width: 0px) and (min-width: 780px)"))
    }

    @Test
    fun deduplicatesRepeatedArtifactCardsAndPreservesFallbackTitle() {
        // 1. Standalone link followed immediately by comment marker (exact bug reproduction)
        val linkThenComment = """
            [预览页](apsis://artifact/art_same_01)
            <!--apsis-artifact: art_same_01-->
        """.trimIndent()
        val res1 = splitBlocks(linkThenComment).filterIsInstance<MdBlock.ArtifactCardBlock>()
        assertEquals(1, res1.size)
        assertEquals("art_same_01", res1[0].artifactId)
        assertEquals("预览页", res1[0].fallbackTitle)

        // 2. Reverse order: comment first, standalone link second upgrades missing fallbackTitle
        val commentThenLink = """
            <!--apsis-artifact: art_same_02-->

            [补标题](apsis://artifact/art_same_02)
        """.trimIndent()
        val res2 = splitBlocks(commentThenLink).filterIsInstance<MdBlock.ArtifactCardBlock>()
        assertEquals(1, res2.size)
        assertEquals("art_same_02", res2[0].artifactId)
        assertEquals("补标题", res2[0].fallbackTitle)

        // 3. Fence + comment, BlockQuote + top-level comment, and distinct IDs kept in order
        val mixed = """
            ```apsis-artifact id="art_same_03" title="围栏标题"
            ```

            <!--apsis-artifact: art_same_03-->

            > <!--apsis-artifact: art_same_04-->

            [引用外重复](apsis://artifact/art_same_04)

            [卡片 A](apsis://artifact/art_a)

            [卡片 B](apsis://artifact/art_b)
        """.trimIndent()
        val blocks = splitBlocks(mixed)
        val allCards = mutableListOf<MdBlock.ArtifactCardBlock>()
        fun collect(list: List<MdBlock>) {
            for (b in list) {
                when (b) {
                    is MdBlock.ArtifactCardBlock -> allCards += b
                    is MdBlock.QuoteBlock -> collect(b.blocks)
                    else -> Unit
                }
            }
        }
        collect(blocks)
        assertEquals(listOf("art_same_03", "art_same_04", "art_a", "art_b"), allCards.map { it.artifactId })
        assertEquals("围栏标题", allCards[0].fallbackTitle)
    }
}
