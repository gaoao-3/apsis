package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖 HTML/SVG 嗅探、运行时 shim 注入与 Markdown 流式围栏闭合判断，
 * 避免回归导致流式半截 HTML 反复重载或 <header> 被误匹配为 <head>。
 */
class HtmlPreviewPerformanceTest {
    @Test
    fun `isHtmlOrSvgSnippet detects html htm svg and skips non-root svg`() {
        assertTrue(isHtmlOrSvgSnippet("html", "<div>hi</div>"))
        assertTrue(isHtmlOrSvgSnippet("HTM", "<p>hi</p>"))
        assertTrue(isHtmlOrSvgSnippet("svg", "<svg/>"))
        assertTrue(isHtmlOrSvgSnippet("", "  \n <!doctype html><html></html>"))
        assertTrue(isHtmlOrSvgSnippet("", "\t<HTML><body>ok</body></HTML>"))
        assertTrue(isHtmlOrSvgSnippet("", "\n  <svg viewBox='0 0 10 10'></svg>"))
        assertFalse(isHtmlOrSvgSnippet("xml", "<note><svg/></note>"))
        assertFalse(isHtmlOrSvgSnippet("kotlin", "val x = 1"))
    }

    @Test
    fun `injectPreviewRuntimeShim targets head tag without colliding with header`() {
        val withHeaderOnly = "<html><header>nav</header><body>hi</body></html>"
        val injectedHtml = injectPreviewRuntimeShim(withHeaderOnly)
        val htmlTagEnd = injectedHtml.indexOf("<html>") + "<html>".length
        val headerPos = injectedHtml.indexOf("<header>")
        val shimPos = injectedHtml.indexOf("window.__kcInit")
        assertTrue("shim should be inside <html> before <header>", shimPos in htmlTagEnd until headerPos)

        val withHead = "<!DOCTYPE html><html><head lang=\"zh\"><title>T</title></head><body>ok</body></html>"
        val injectedHead = injectPreviewRuntimeShim(withHead)
        val headEnd = injectedHead.indexOf("<head lang=\"zh\">") + "<head lang=\"zh\">".length
        val titlePos = injectedHead.indexOf("<title>")
        val shimHeadPos = injectedHead.indexOf("window.__kcInit")
        assertTrue("shim should be inside <head> before <title>", shimHeadPos in headEnd until titlePos)
    }

    @Test
    fun `preprocessHtmlDocument handles shim toggle dark theme and viewport deduplication`() {
        val fragment = "<div class=\"card\">Hello</div>"
        val withShim = preprocessHtmlDocument(fragment, isDark = true, lang = "html", includeRuntimeShim = true)
        assertTrue(withShim.contains("window.__kcInit"))
        assertTrue(withShim.contains("color-scheme: dark"))
        assertTrue(withShim.contains("name=\"viewport\""))

        val external = preprocessHtmlDocument(fragment, isDark = false, lang = "html", includeRuntimeShim = false)
        assertFalse(external.contains("window.__kcInit"))
        assertTrue(external.contains("color-scheme: light"))

        val fullWithViewport =
            "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width\"></head><body>ok</body></html>"
        val processedFull = preprocessHtmlDocument(fullWithViewport, isDark = false, lang = "html", includeRuntimeShim = true)
        assertTrue(processedFull.contains("window.__kcInit"))
        assertEquals(
            1,
            Regex("name=\"viewport\"").findAll(processedFull).count(),
        )
    }

    @Test
    fun `splitBlocks tracks fence closure for streaming html and mermaid`() {
        val unclosedHtml = "正在生成：\n```html\n<div>loading"
        val openBlocks = splitBlocks(unclosedHtml)
        val openCode = openBlocks.filterIsInstance<MdBlock.CodeBlock>().single()
        assertEquals("html", openCode.lang)
        assertFalse(openCode.isClosed)

        val closedHtml = "$unclosedHtml</div>\n```"
        val closedBlocks = splitBlocks(closedHtml)
        val closedCode = closedBlocks.filterIsInstance<MdBlock.CodeBlock>().single()
        assertTrue(closedCode.isClosed)

        val unclosedMermaid = "```mermaid\ngraph TD\n  A-->B"
        val openMermaid = splitBlocks(unclosedMermaid).filterIsInstance<MdBlock.MermaidBlock>().single()
        assertFalse(openMermaid.isClosed)

        val closedMermaid = "$unclosedMermaid\n```"
        val finishedMermaid = splitBlocks(closedMermaid).filterIsInstance<MdBlock.MermaidBlock>().single()
        assertTrue(finishedMermaid.isClosed)
    }
}
