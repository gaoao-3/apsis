package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 富预览识别的回归测试：diff / commit 这两种输出格式是最容易解析错的，
 * 用纯 JVM 测试锁住行为，避免以后改判定条件把已有卡片弄坏。
 */
class ToolPreviewTest {
    @Test
    fun `unified diff is detected with per-file stats`() {
        val raw =
            """
            diff --git a/app/src/Main.kt b/app/src/Main.kt
            index 1111111..2222222 100644
            --- a/app/src/Main.kt
            +++ b/app/src/Main.kt
            @@ -1,3 +1,3 @@
            -val old = 1
            +val fresh = 2
             context line
            """.trimIndent()

        val preview = detectToolPreview(raw)
        assertTrue("expected diff, got $preview", preview is ToolPreview.Diff)
        preview as ToolPreview.Diff
        assertEquals(1, preview.files.size)
        assertEquals("app/src/Main.kt", preview.files[0].path)
        assertEquals(1, preview.additions)
        assertEquals(1, preview.deletions)
    }

    @Test
    fun `bracket commit line becomes a commit card`() {
        val raw =
            """
            [main 6d5673c] fix(android): fold completed todos instead of listing them
             2 files changed, 30 insertions(+), 4 deletions(-)
            """.trimIndent()

        val preview = detectToolPreview(raw)
        assertTrue("expected commit, got $preview", preview is ToolPreview.Commit)
        preview as ToolPreview.Commit
        assertEquals("6d5673c", preview.sha)
        assertTrue(preview.subject.startsWith("fix(android)"))
        assertEquals("main", preview.branch)
        assertEquals("2 files changed, 30 insertions(+), 4 deletions(-)", preview.stats)
    }

    @Test
    fun `raw git commit header is detected`() {
        val raw =
            """
            commit 3f9a1b2c4d5e6f708192a3b4c5d6e7f8091a2b3c
            Author: Key <key@example.com>
                polish(android): motion round four
            """.trimIndent()

        val preview = detectToolPreview(raw)
        assertTrue("expected commit, got $preview", preview is ToolPreview.Commit)
        preview as ToolPreview.Commit
        assertEquals("3f9a1b2c4d5e6f708192a3b4c5d6e7f8091a2b3c", preview.sha)
        assertEquals("Author: Key <key@example.com>", preview.subject)
    }

    @Test
    fun `plain output stays plain`() {
        val preview = detectToolPreview("BUILD SUCCESSFUL in 1m 12s")
        assertTrue(preview is ToolPreview.Plain)
    }

    @Test
    fun `first fenced code block is extracted`() {
        val markdown =
            """
            说明文字

            ```kotlin
            val a = 1
            val b = 2
            ```

            结尾
            """.trimIndent()

        assertEquals("val a = 1\nval b = 2", firstCodeBlockOf(markdown))
    }
}

/** 与 ChatMessageList.firstCodeBlock 等价的实现，放在这里避免测试依赖 Android 运行时。 */
private fun firstCodeBlockOf(markdown: String): String? {
    val start = markdown.indexOf("```")
    if (start < 0) return null
    val afterFence = markdown.indexOf('\n', start)
    if (afterFence < 0) return null
    val end = markdown.indexOf("\n```", afterFence)
    if (end < 0) return null
    return markdown.substring(afterFence + 1, end).trimEnd()
}
