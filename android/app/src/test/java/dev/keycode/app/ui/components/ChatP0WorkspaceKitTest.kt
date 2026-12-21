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

    @Test
    fun citationChipsRoundTripWithCommentsAndLegacyQuotes() {
        assertEquals("把首页与聊天的输入框顶部横幅…", formatCitationChipLabel("### 把首页与聊天的输入框顶部横幅统一成贴合抽屉", maxChars = 15))
        assertEquals("已完成 第 3 项：文件树卡片", formatCitationChipLabel("已完成 **第 3 项**：`文件树卡片`", maxChars = 24))

        val c1 = PendingCitation(id = "c1", excerpt = "第一段要点\n第二行细节", comment = "这里想改紧凑一点")
        val c2 = PendingCitation(id = "c2", excerpt = "另一段参考")
        val wire = composeMessageWithCitations("请按这个方案推进", listOf(c1, c2))
        val parsed = parseLeadingUserCitations(wire)

        assertEquals(2, parsed.citations.size)
        assertEquals("第一段要点\n第二行细节", parsed.citations[0].excerpt)
        assertEquals("这里想改紧凑一点", parsed.citations[0].comment)
        assertEquals("另一段参考", parsed.citations[1].excerpt)
        assertEquals(null, parsed.citations[1].comment)
        assertEquals("请按这个方案推进", parsed.body)

        // 普通无引用消息原样透传
        val plain = parseLeadingUserCitations("普通聊天消息")
        assertTrue(plain.citations.isEmpty())
        assertEquals("普通聊天消息", plain.body)
    }

    @Test
    fun compactsChangedFileTreeAndAggregatesDiffStats() {
        val files = listOf(
            TurnChangedFile("android/app/ui/Composer.kt", "Composer.kt", "EDIT", additions = 28, deletions = 11),
            TurnChangedFile("android/app/ui/Chips.kt", "Chips.kt", "NEW", additions = 120, deletions = 0),
            TurnChangedFile("README.md", "README.md", "EDIT", additions = 2, deletions = 1),
        )
        val tree = buildTurnChangedFileTree(files)
        assertEquals(2, tree.size)
        val dir = tree[0] as TurnFileTreeNode.Directory
        assertEquals("android/app/ui", dir.name)
        assertEquals(148, dir.additions)
        assertEquals(11, dir.deletions)
        assertEquals(2, dir.children.size)

        assertEquals(28 to 11, extractToolDiffStats("Applied 2 edits in Foo.kt (+28/-11 lines)."))
        assertEquals(
            2 to 1,
            extractToolDiffStats("@@ -1,2 +1,3 @@\n context\n-old\n+new1\n+new2"),
        )
        assertEquals(
            3 to 0,
            extractToolDiffStats(
                resultText = "Created file.",
                argsJson = """{"Path":"/repo/A.kt","Content":"line1\nline2\nline3"}""",
                isNewFile = true,
            ),
        )
        assertEquals(
            2 to 1,
            extractToolDiffStats(
                resultText = "Edited.",
                argsJson = """{"Target":"old1","Replacement":"new1\nnew2"}""",
                isNewFile = false,
            ),
        )
    }

    @Test
    fun detectsProposedPlansWithoutFalsePositives() {
        val tagged = "先看一下计划：\n\n<proposed_plan>\n# 贴合抽屉栈改造方案\n1. 构建宿主\n2. 改造审批\n</proposed_plan>\n\n确认后开始。"
        val taggedPlan = detectProposedPlan(tagged)
        assertEquals("贴合抽屉栈改造方案", taggedPlan?.title)
        assertEquals("先看一下计划：", taggedPlan?.leadingMarkdown)
        assertEquals("确认后开始。", taggedPlan?.trailingMarkdown)

        val longStructured = buildString {
            appendLine("# 聊天页重构实施方案")
            appendLine("## 一、目标")
            for (i in 1..20) appendLine("$i. 拆解步骤 $i 并补齐单元测试覆盖")
        }
        val detected = detectProposedPlan(longStructured)
        assertTrue(detected != null && detected.canCollapse)
        assertEquals("聊天页重构实施方案", detected?.title)
        val preview = buildCollapsedPlanPreview(longStructured, maxLines = 10)
        assertEquals(10, preview.lines().size)

        // 普通短回复或无计划结构的长文本不误判
        assertEquals(null, detectProposedPlan("已修完这个 bug，测试全绿。"))
    }
}
