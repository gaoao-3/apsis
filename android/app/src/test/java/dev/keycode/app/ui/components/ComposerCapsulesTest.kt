package dev.keycode.app.ui.components

import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerCapsulesTest {

    @Test
    fun `extractSubagentEntries deduplicates by childId and prioritizes running subagents`() {
        val msg = ThreadMessage(
            id = "m1",
            threadId = "t1",
            role = "assistant",
            text = "",
            toolCalls = listOf(
                ToolCallRecord(
                    toolCallId = "tc1",
                    toolName = "invoke_subagent",
                    status = "completed",
                    taskKind = "subagent",
                    taskId = "child-done",
                    taskLabel = "代码调研",
                ),
                ToolCallRecord(
                    toolCallId = "tc2",
                    toolName = "run_command",
                    status = "running",
                    taskKind = "background",
                    taskId = "bg-1",
                    taskLabel = "gradle build",
                ),
            ),
        )
        val live = listOf(
            ToolCallRecord(
                toolCallId = "tc3",
                toolName = "invoke_subagent",
                status = "running",
                taskKind = "subagent",
                taskId = "child-run",
                taskLabel = "修复测试",
            ),
        )

        val entries = extractSubagentEntries(listOf(msg), live)
        assertEquals(2, entries.size)
        assertEquals("child-run", entries[0].childId)
        assertTrue(entries[0].isRunning)
        assertEquals("child-done", entries[1].childId)
    }
}
