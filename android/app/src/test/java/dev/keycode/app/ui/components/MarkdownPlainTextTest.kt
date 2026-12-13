package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownPlainTextTest {
    @Test
    fun convertDropsMarkupButKeepsContent() {
        val md =
            """
            ## 结论

            **改法**：把 `selectable` 打开。

            ```kotlin
            val x = 1
            ```

            - 第一项
            - 第二项
            """.trimIndent()

        val plain = MarkdownPlainText.convert(md)
        assertFalse("标题井号应被去掉", plain.contains("##"))
        assertFalse("粗体星号应被去掉", plain.contains("**"))
        assertFalse("行内反引号应被去掉", plain.contains("`"))
        assertFalse("围栏标记应被去掉", plain.contains("```"))
        assertTrue(plain.contains("结论"))
        assertTrue(plain.contains("改法"))
        assertTrue(plain.contains("val x = 1"))
        assertTrue(plain.contains("· 第一项"))
        assertTrue(plain.contains("· 第二项"))
    }

    @Test
    fun convertKeepsLinkTargetsAndImageAlt() {
        val plain = MarkdownPlainText.convert("见 [文档](https://example.com/a) 与 ![截图](https://x/y.png)")
        assertTrue(plain.contains("文档（https://example.com/a）"))
        assertTrue(plain.contains("截图"))
        assertFalse(plain.contains("]("))
    }

    @Test
    fun convertStripsHiddenNextStepComments() {
        val plain = MarkdownPlainText.convert("好了。\n\n<!--apsis-next: 下一步-->")
        assertEquals("好了。", plain)
    }

    @Test
    fun convertHandlesBlankAndCodeOnly() {
        assertEquals("", MarkdownPlainText.convert("   "))
        assertEquals("echo hi", MarkdownPlainText.convert("```bash\necho hi\n```"))
    }
}

class MessageSegmentsTest {
    @Test
    fun splitsParagraphsAndKeepsCodeBlockWhole() {
        val md =
            """
            第一段。

            第二段。

            ```kotlin
            val a = 1
            val b = 2
            ```
            """.trimIndent()
        val segs = MessageSegments.split(md)
        assertEquals(listOf("第一段。", "第二段。", "val a = 1\nval b = 2"), segs)
    }

    @Test
    fun longParagraphSplitsOnSentenceEndAndDropsHiddenComments() {
        val body = "甲".repeat(120) + "。" + "乙".repeat(120) + "！"
        val segs = MessageSegments.split("$body\n\n<!--apsis-next: 下一步-->")
        assertEquals(2, segs.size)
        assertTrue(segs[0].endsWith("。"))
        assertTrue(segs[1].endsWith("！"))
        assertFalse(segs.joinToString().contains("apsis-next"))
    }

    @Test
    fun segmentsAreDisplayReadyWithoutMarkup() {
        val segs = MessageSegments.split("## 标题\n\n**加粗**的句子，带 `code` 内联。\n\n```kotlin\nval a = 1\n```")
        assertTrue(segs.none { it.contains("##") || it.contains("**") || it.contains("`") })
        assertTrue(segs.contains("标题"))
        assertTrue("代码片段内容必须保留", segs.any { it.contains("val a = 1") })
    }

    @Test
    fun joinUsesBlankLineBetweenSegments() {
        assertEquals("a\n\nb", MessageSegments.join(listOf("a", "b")))
    }
}
