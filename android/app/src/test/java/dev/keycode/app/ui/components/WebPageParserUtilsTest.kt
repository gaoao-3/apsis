package dev.keycode.app.ui.components

import dev.keycode.app.data.ParsedWebPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageParserUtilsTest {

    @Test
    fun decodeEvaluateJavascriptStringDecodesJsonWrappedHtmlAndRejectsNull() {
        assertNull(decodeEvaluateJavascriptString(null))
        assertNull(decodeEvaluateJavascriptString("null"))
        assertNull(decodeEvaluateJavascriptString("\"\""))
        assertEquals(
            "<html><body>Hi</body></html>",
            decodeEvaluateJavascriptString("\"\\u003Chtml><body>Hi</body></html>\""),
        )
    }

    @Test
    fun extractFirstHttpUrlTrimsSentencePunctuationAndBalancesParens() {
        assertEquals(
            "https://example.com/wiki/Kotlin_(programming_language)",
            extractFirstHttpUrl("请看 https://example.com/wiki/Kotlin_(programming_language)。"),
        )
        assertEquals(
            "http://127.0.0.1:5173/docs",
            extractFirstHttpUrl("本地预览 (http://127.0.0.1:5173/docs)!"),
        )
        assertNull(extractFirstHttpUrl("没有链接 ftp://example.com/file"))
    }

    @Test
    fun parseSlashParseCommandUrlSupportsFullwidthSlashAndRejectsSearchQueries() {
        assertEquals("https://example.com/post", parseSlashParseCommandUrl("/parse https://example.com/post"))
        assertEquals("https://example.com/post", parseSlashParseCommandUrl("／parse example.com/post"))
        assertEquals("http://localhost:3000/app", parseSlashParseCommandUrl("/parse localhost:3000/app"))
        assertNull(parseSlashParseCommandUrl("/parse"))
        assertNull(parseSlashParseCommandUrl("/parse just keywords"))
        assertNull(parseSlashParseCommandUrl("/parser https://example.com"))
    }

    @Test
    fun formatCompactUrlHostPathAndAttachmentFileNameAreSafeAndReadable() {
        assertEquals(
            "example.com/docs/getting-started",
            formatCompactUrlHostPath("https://www.example.com/docs/getting-started"),
        )
        val page = ParsedWebPage(
            url = "https://www.example.com/a",
            finalUrl = "https://www.example.com/a",
            title = "Apsis: 网页 / 解析？指南",
            siteName = "Example",
            author = "Alice",
            publishedAt = "2026-12-19",
            excerpt = "摘要内容",
            markdown = "# 标题\n\n正文内容",
            wordCount = 120,
            readingMinutes = 1,
        )
        val fileName = buildParsedWebAttachmentFileName(page)
        assertTrue(fileName.startsWith("web-example.com-"))
        assertTrue(fileName.endsWith(".md"))
        assertTrue(!fileName.contains("/"))
        assertTrue(!fileName.contains(":"))
    }

    @Test
    fun buildParsedWebMarkdownDocumentAndInlinePromptFormatMetadataAndTruncate() {
        val longBody = "正文段落 ".repeat(1000)
        val page = ParsedWebPage(
            url = "https://example.com/article",
            finalUrl = "https://example.com/article",
            title = "测试标题",
            siteName = "测试站",
            author = "Bob",
            publishedAt = "2026-12-19",
            excerpt = "这是一段简短摘要。",
            markdown = longBody,
            wordCount = 1000,
            readingMinutes = 4,
            truncated = true,
        )
        val doc = buildParsedWebMarkdownDocument(page)
        assertTrue(doc.contains("# 测试标题"))
        assertTrue(doc.contains("- 来源：https://example.com/article"))
        assertTrue(doc.contains("- 作者：Bob"))
        assertTrue(doc.contains("已按段落边界截断"))

        val prompt = buildParsedWebInlinePrompt(page, maxBodyChars = 200)
        assertTrue(prompt.contains("标题：测试标题"))
        assertTrue(prompt.contains("已截断"))
        assertTrue(prompt.length < 600)
    }
}
