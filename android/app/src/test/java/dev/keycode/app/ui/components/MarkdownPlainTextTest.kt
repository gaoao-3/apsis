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
