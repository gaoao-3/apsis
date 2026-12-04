package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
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
        )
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
}
