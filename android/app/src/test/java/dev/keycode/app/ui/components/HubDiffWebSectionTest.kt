package dev.keycode.app.ui.components

import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubDiffWebSectionTest {
    @Test
    fun parseHubCodeActionMetaHandlesEditCreateDeleteAndRejectsOtherTools() {
        val edit = ToolCallRecord(
            toolCallId = "tc1",
            toolName = "edit_file",
            argsSummary = "/tmp/demo/calc.ts",
            argsJson = """{"path":"/tmp/demo/calc.ts","uri":"file:///tmp/demo/calc.ts","stepIndex":7,"action":"edit","additions":5,"deletions":5}""",
            status = "completed",
        )
        val mEdit = parseHubCodeActionMeta(edit)
        assertNotNull(mEdit)
        assertEquals("calc.ts", mEdit!!.fileName)
        assertEquals("/tmp/demo", mEdit.parentDir)
        assertEquals(7, mEdit.stepIndex)
        assertEquals("edit", mEdit.action)
        assertEquals(5, mEdit.additions)
        assertEquals(5, mEdit.deletions)

        val create = ToolCallRecord(
            toolCallId = "tc2",
            toolName = "write_file",
            argsSummary = "/tmp/demo/strings.ts",
            argsJson = """{"path":"/tmp/demo/strings.ts","stepIndex":8,"action":"create","additions":12,"deletions":0}""",
            status = "completed",
        )
        val mCreate = parseHubCodeActionMeta(create)
        assertEquals("create", mCreate!!.action)
        assertEquals(12, mCreate.additions)

        val shell = ToolCallRecord(
            toolCallId = "tc3",
            toolName = "run_command",
            argsJson = """{"commandLine":"ls"}""",
            status = "completed",
        )
        assertNull(parseHubCodeActionMeta(shell))

        val legacyEdit = ToolCallRecord(
            toolCallId = "tc4",
            toolName = "edit_file",
            argsJson = """{"Path":"/tmp/a.kt","Target":"x","Replacement":"y"}""",
            status = "completed",
        )
        assertNull(parseHubCodeActionMeta(legacyEdit))

        // Unified parser aligns Pi edit/write tools with Hub code-action rows & inline diffs
        val piEditEnriched = ToolCallRecord(
            toolCallId = "tc5",
            toolName = "edit",
            argsSummary = "src/calc.ts",
            argsJson = """{"path":"src/calc.ts","action":"edit","additions":2,"deletions":1,"diffLines":[{"text":"const a = 1;","type":"unchanged"},{"text":"const b = 2;","type":"delete"},{"text":"const b = 42;","type":"insert"},{"text":"const c = 3;","type":"insert"}]}""",
            status = "completed",
        )
        val mPiEdit = parseUnifiedCodeActionMeta(piEditEnriched)
        assertNotNull(mPiEdit)
        assertEquals("calc.ts", mPiEdit!!.fileName)
        assertEquals("edit", mPiEdit.action)
        assertEquals(2, mPiEdit.additions)
        assertEquals(1, mPiEdit.deletions)
        assertEquals(4, mPiEdit.inlineDiffLines.size)

        val pi073EditsFallback = ToolCallRecord(
            toolCallId = "tc6",
            toolName = "edit",
            argsSummary = "src/demo.kt",
            argsJson = """{"path":"src/demo.kt","edits":[{"oldText":"val x = 1","newText":"val x = 2\nval y = 3"}]}""",
            status = "completed",
        )
        val mPiFallback = parseUnifiedCodeActionMeta(pi073EditsFallback)
        assertNotNull(mPiFallback)
        assertEquals(2, mPiFallback!!.additions)
        assertEquals(1, mPiFallback.deletions)
        assertTrue(mPiFallback.inlineDiffLines.any { it.type == "insert" && it.text == "val y = 3" })

        val piWrite = ToolCallRecord(
            toolCallId = "tc7",
            toolName = "write",
            argsSummary = "README.md",
            argsJson = """{"path":"README.md","content":"# Hello\nWorld\n"}""",
            status = "completed",
        )
        val mPiWrite = parseUnifiedCodeActionMeta(piWrite)
        assertNotNull(mPiWrite)
        assertEquals("create", mPiWrite!!.action)
        assertEquals(2, mPiWrite.additions)
        assertEquals(0, mPiWrite.deletions)
    }

    @Test
    fun buildHubChangedFileEntriesAggregatesRepeatedEdits() {
        val entries = buildHubChangedFileEntries(
            listOf(
                HubCodeActionMeta("1", "/tmp/a.ts", "file:///tmp/a.ts", 4, "create", 10, 0),
                HubCodeActionMeta("2", "/tmp/a.ts", "file:///tmp/a.ts", 6, "edit", 3, 2),
                HubCodeActionMeta("3", "/tmp/b.ts", "file:///tmp/b.ts", 7, "edit", 1, 1),
            ),
        )
        assertEquals(2, entries.size)
        assertEquals("create", entries[0].action)
        assertEquals(13, entries[0].additions)
        assertEquals(2, entries[0].deletions)
        assertEquals(6, entries[0].lastStepIndex)
    }

    @Test
    fun computeUnifiedRowsFromLinesNumbersLinesAndHighlightsIntralineChange() {
        val rows = computeUnifiedRowsFromLines(
            listOf(
                HubDiffLine("export function greet(name: string) {", "unchanged"),
                HubDiffLine("  return `Hello, \${name}`;", "delete"),
                HubDiffLine("  return `Hi, \${name}`;", "insert"),
                HubDiffLine("}", "unchanged"),
            ),
            startLine = 9,
        )
        assertEquals(4, rows.size)
        assertEquals(9, rows[0].origLine)
        assertEquals(9, rows[0].modLine)
        assertEquals(10, rows[1].origLine)
        assertNull(rows[1].modLine)
        assertNull(rows[2].origLine)
        assertEquals(10, rows[2].modLine)
        assertEquals(11, rows[3].origLine)
        assertEquals(11, rows[3].modLine)

        val delSlice = rows[1].highlightRanges.single().let { rows[1].text.substring(it) }
        val insSlice = rows[2].highlightRanges.single().let { rows[2].text.substring(it) }
        assertEquals("Hello", delSlice)
        assertEquals("Hi", insSlice)
    }

    @Test
    fun computeUnifiedRowsFromTextsAndFoldUnchangedBlocks() {
        val orig = (1..15).joinToString("\n") { "line $it" } + "\n"
        val mod = orig.replace("line 2", "line TWO").replace("line 14", "line FOURTEEN")
        val rows = computeUnifiedRowsFromTexts(orig, mod)
        assertTrue(rows.any { it.kind == HubDiffRowKind.DELETE && it.text == "line 2" })
        assertTrue(rows.any { it.kind == HubDiffRowKind.INSERT && it.text == "line TWO" })

        val folded = foldUnchangedDiffRows(rows, contextLines = 2, minFoldCount = 4)
        val banner = folded.filterIsInstance<HubDiffRow.FoldBanner>().single()
        assertTrue(banner.hiddenLines.size >= 4)

        val expanded = foldUnchangedDiffRows(rows, contextLines = 2, minFoldCount = 4, expandedBlockIds = setOf(banner.blockId))
        assertTrue(expanded.none { it is HubDiffRow.FoldBanner })
        assertEquals(rows.size, expanded.size)
    }
}
