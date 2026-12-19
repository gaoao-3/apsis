package dev.keycode.app.ui.components

import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatP0WorkspaceKitTest {
    @Test
    fun parsesHostFileLinksWithLineRangesAndEncodedChinesePaths() {
        val root = "/home/hina/数据盘/projects/keycode"
        val encoded = "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode/daemon/src/db.ts#L1344-L1405"
        val parsed = parseHostFileLink(encoded, root)
        assertEquals(HostFileLinkTarget("daemon/src/db.ts", 1344, 1405), parsed)

        val relColon = parseHostFileLink("android/app/src/UsageScreen.kt:120", root)
        assertEquals(HostFileLinkTarget("android/app/src/UsageScreen.kt", 120, 120), relColon)

        // Web URLs and out-of-workspace absolute paths are rejected
        assertNull(parseHostFileLink("https://example.com/a.ts#L10", root))
        assertNull(parseHostFileLink("file:///etc/passwd", root))
        assertNull(parseHostFileLink("../secret.txt", root))
    }

    @Test
    fun parsesWindowsFileLinksLocalhostPlusColonLineAndRejectsExternalDrives() {
        val winRoot = "C:\\Users\\demo\\Projects\\apsis"
        assertEquals(
            HostFileLinkTarget("daemon/src/db.ts", 10, 20),
            parseHostFileLink("file:///C:/Users/demo/Projects/apsis/daemon/src/db.ts#L10C5-L20C8", winRoot),
        )
        assertEquals(
            HostFileLinkTarget("android/Main+Helper.kt", 42, 42),
            parseHostFileLink("file://localhost/c:/Users/demo/Projects/apsis/android/Main+Helper.kt:42:10?raw=1", winRoot),
        )
        assertEquals(
            HostFileLinkTarget("docs/foo..bar.md", null, null),
            parseHostFileLink("./docs/foo..bar.md", winRoot),
        )
        assertNull(parseHostFileLink("file:///D:/other/secret.kt", winRoot))
        assertNull(parseHostFileLink("D:\\other\\secret.kt", winRoot))
        assertNull(parseHostFileLink("javascript:alert(1)", winRoot))
        assertNull(parseHostFileLink("conversation://abc-123", winRoot))

        val tools = listOf(
            ToolCallRecord(
                toolCallId = "w1",
                toolName = "edit_file",
                argsJson = """{"Path":"c:\\Users\\demo\\Projects\\apsis\\daemon\\src\\platform.ts"}""",
                status = "completed",
            ),
            ToolCallRecord(
                toolCallId = "w2",
                toolName = "edit_file",
                argsJson = """{"Path":"D:\\outside\\secret.ts"}""",
                status = "completed",
            ),
        )
        val changed = extractTurnChangedFiles(tools, winRoot)
        assertEquals(1, changed.size)
        assertEquals("daemon/src/platform.ts", changed[0].relativePath)
    }

    @Test
    fun extractsUniqueTurnChangedFilesFromToolCalls() {
        val root = "/home/hina/数据盘/projects/keycode"
        val tools = listOf(
            ToolCallRecord(toolCallId = "1", toolName = "read_file", argsJson = """{"Path":"$root/README.md"}""", status = "done"),
            ToolCallRecord(toolCallId = "2", toolName = "write_file", argsJson = """{"Path":"$root/daemon/src/preview/previewService.ts"}""", status = "done"),
            ToolCallRecord(toolCallId = "3", toolName = "edit_file", argsJson = """{"Path":"$root/daemon/src/routes.ts"}""", status = "done"),
            ToolCallRecord(toolCallId = "4", toolName = "edit_file", argsJson = """{"Path":"$root/daemon/src/preview/previewService.ts"}""", status = "done"),
        )
        val changed = extractTurnChangedFiles(tools, root)
        assertEquals(2, changed.size)
        assertEquals(TurnChangedFile("daemon/src/preview/previewService.ts", "previewService.ts", "NEW"), changed[0])
        assertEquals(TurnChangedFile("daemon/src/routes.ts", "routes.ts", "EDIT"), changed[1])
    }

    @Test
    fun extractsChangedFilesWhenArgsJsonIsTruncatedAtDaemonLimit() {
        val root = "/home/hina/数据盘/projects/keycode"
        val tools = listOf(
            // Case 1: Edits comes before Path and gets truncated at 2000 chars -> falls back to argsSummary
            ToolCallRecord(
                toolCallId = "t1",
                toolName = "edit_file",
                argsSummary = "$root/daemon/src/agy/quota.ts",
                argsJson = """{"Edits":[{"Replacement":"very long truncated...""",
                status = "completed",
            ),
            // Case 2: Path is at start of truncated argsJson -> regex fallback
            ToolCallRecord(
                toolCallId = "t2",
                toolName = "edit_file",
                argsSummary = "",
                argsJson = """{"Path":"$root/daemon/src/engines.ts","Replacement":"truncated...""",
                status = "completed",
            ),
            // Case 3: write_file argsSummary is code body, Path truncated -> resultText header fallback
            ToolCallRecord(
                toolCallId = "t3",
                toolName = "write_file",
                argsSummary = "package dev.keycode.app\nimport foo",
                argsJson = """{"Content":"truncated...""",
                status = "completed",
                resultText = "编辑文件: $root/android/app/src/main/java/dev/keycode/app/NewFile.kt\n+ package ...",
            ),
        )
        val changed = extractTurnChangedFiles(tools, root)
        assertEquals(3, changed.size)
        assertEquals("daemon/src/agy/quota.ts", changed[0].relativePath)
        assertEquals("EDIT", changed[0].kind)
        assertEquals("daemon/src/engines.ts", changed[1].relativePath)
        assertEquals("android/app/src/main/java/dev/keycode/app/NewFile.kt", changed[2].relativePath)
        assertEquals("NEW", changed[2].kind)
    }

    @Test
    fun extractsQuoteParagraphsAndFormatsCitation() {
        val md = "第一段总结内容。\n\n```kotlin\nval x = 1\n```\n\n<!--apsis-next: 继续-->"
        val paras = extractQuoteParagraphs(md)
        assertEquals(2, paras.size)
        assertEquals("第一段总结内容。", paras[0])
        val cited = formatCitedFollowUp("第一行\n第二行")
        assertTrue(cited.startsWith("> 第一行\n> 第二行\n\n"))
    }
}
