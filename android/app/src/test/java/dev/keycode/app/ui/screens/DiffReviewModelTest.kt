package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffReviewModelTest {

    @Test
    fun unifiedDiffParserTracksOldAndNewLineNumbersAccurately() {
        val patch = """
            diff --git a/src/Main.kt b/src/Main.kt
            index 1111111..2222222 100644
            --- a/src/Main.kt
            +++ b/src/Main.kt
            @@ -10,4 +10,5 @@ fun main() {
             val a = 1
            -val b = 2
            +val b = 3
            +val c = 4
             println(a)
        """.trimIndent()

        val lines = UnifiedDiffParser.parse(patch)
        assertEquals(6, lines.size)

        assertEquals(DiffLineKind.HUNK, lines[0].kind)
        assertEquals(null, lines[0].anchorLineNumber)

        // Context line 10 / 10
        assertEquals(DiffLineKind.CONTEXT, lines[1].kind)
        assertEquals(10, lines[1].oldLine)
        assertEquals(10, lines[1].newLine)
        assertEquals("val a = 1", lines[1].content)

        // Deleted line old=11
        assertEquals(DiffLineKind.DEL, lines[2].kind)
        assertEquals(11, lines[2].oldLine)
        assertEquals(null, lines[2].newLine)
        assertEquals(11, lines[2].anchorLineNumber)

        // Added lines new=11, new=12
        assertEquals(DiffLineKind.ADD, lines[3].kind)
        assertEquals(null, lines[3].oldLine)
        assertEquals(11, lines[3].newLine)
        assertEquals("val b = 3", lines[3].content)

        assertEquals(DiffLineKind.ADD, lines[4].kind)
        assertEquals(12, lines[4].newLine)

        // Trailing context old=12, new=13
        assertEquals(DiffLineKind.CONTEXT, lines[5].kind)
        assertEquals(12, lines[5].oldLine)
        assertEquals(13, lines[5].newLine)
    }

    @Test
    fun guessLangMapsCommonSourceExtensions() {
        assertEquals("kotlin", UnifiedDiffParser.guessLangFromPath("android/app/GitScreen.kt"))
        assertEquals("typescript", UnifiedDiffParser.guessLangFromPath("daemon/src/routes.ts"))
        assertEquals("bash", UnifiedDiffParser.guessLangFromPath("scripts/test.sh"))
        assertEquals("json", UnifiedDiffParser.guessLangFromPath("package.json"))
    }

    @Test
    fun reviewPromptBuilderGroupsByFileAndSortsByLine() {
        val comments = listOf(
            DiffReviewComment("c1", "src/A.kt", 10, 42, DiffLineKind.ADD, "val x = null", "这里需要判空"),
            DiffReviewComment("c2", "src/A.kt", null, null, null, null, "补充单元测试"),
            DiffReviewComment("c3", "src/A.kt", 2, 12, DiffLineKind.DEL, "oldCall()", "确认没有其他调用方"),
            DiffReviewComment("c4", "src/B.ts", 5, 8, DiffLineKind.CONTEXT, "return res", "加上类型注解"),
        )
        val prompt = DiffReviewPromptBuilder.buildPrompt(comments, generalNote = "改完顺便跑一下测试")

        assertTrue(prompt.contains("### `src/A.kt`"))
        assertTrue(prompt.contains("### `src/B.ts`"))
        assertTrue(prompt.contains("- **旧 L12** (`- oldCall()`)：确认没有其他调用方"))
        assertTrue(prompt.contains("- **L42** (`+ val x = null`)：这里需要判空"))
        assertTrue(prompt.contains("- **整文件**：补充单元测试"))
        assertTrue(prompt.contains("改完顺便跑一下测试"))
        // L12 appears before L42, and L42 before file-level comment
        assertTrue(prompt.indexOf("旧 L12") < prompt.indexOf("L42"))
        assertTrue(prompt.indexOf("L42") < prompt.indexOf("整文件"))
    }
}
