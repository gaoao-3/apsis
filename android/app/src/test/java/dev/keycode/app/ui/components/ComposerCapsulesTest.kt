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

    @Test
    fun `mergeSubagentEntries prefers live DB running status and includes swarm or nested children`() {
        val toolEntries = listOf(
            SubagentCapsuleEntry(
                childId = "child-1",
                label = "Codebase Researcher · research [branch]",
                status = "completed", // invoke_subagent 异步启动后工具调用立即 completed
            ),
            SubagentCapsuleEntry(
                childId = "child-2",
                label = "联系子代理 · child-2",
                status = "completed",
            ),
        )
        val liveFromDb = listOf(
            dev.keycode.app.data.AgySubagentSummary(
                childId = "child-1",
                parentId = "parent-1",
                directParentId = "parent-1",
                depth = 1,
                status = "running",
                title = "底层标题",
                hasTranscript = true,
            ),
            dev.keycode.app.data.AgySubagentSummary(
                childId = "child-2",
                parentId = "parent-1",
                directParentId = "parent-1",
                depth = 1,
                status = "completed",
                title = "Database Debugger",
                hasTranscript = true,
            ),
            dev.keycode.app.data.AgySubagentSummary(
                childId = "nested-3",
                parentId = "parent-1",
                directParentId = "child-1",
                depth = 2,
                status = "running",
                title = "Swarm Worker UI",
                hasTranscript = false,
            ),
        )

        val merged = mergeSubagentEntries(toolEntries, liveFromDb)
        assertEquals(3, merged.size)
        // 运行中的优先，且按 depth 升序（L1 在前、L2 在后）
        assertEquals("child-1", merged[0].childId)
        assertTrue(merged[0].isRunning)
        assertEquals("Codebase Researcher · research [branch]", merged[0].label)
        assertEquals(1, merged[0].depth)

        assertEquals("nested-3", merged[1].childId)
        assertTrue(merged[1].isRunning)
        assertEquals("Swarm Worker UI", merged[1].label)
        assertEquals(2, merged[1].depth)
        assertEquals(false, merged[1].hasTranscript)

        // 泛化的「联系子代理」标签应升级为 DB 真实标题
        assertEquals("child-2", merged[2].childId)
        assertEquals("Database Debugger", merged[2].label)
    }

    @Test
    fun `mergeSubagentEntries preserves killed status, agentName fallback, stepCount and telemetry formatting`() {
        val liveFromDb = listOf(
            dev.keycode.app.data.AgySubagentSummary(
                childId = "child-killed",
                parentId = "parent-1",
                directParentId = "parent-1",
                depth = 1,
                status = "killed",
                title = null,
                agentName = "research",
                stepCount = 7,
                killed = true,
                hasTranscript = true,
            ),
        )
        val merged = mergeSubagentEntries(emptyList(), liveFromDb)
        assertEquals(1, merged.size)
        assertEquals("research", merged[0].label)
        assertTrue(merged[0].isKilled)
        assertEquals(7, merged[0].stepCount)

        val line = dev.keycode.app.ui.screens.formatSubagentTelemetryLine(
            dev.keycode.app.data.AgySubagentTelemetry(
                model = "gemini-3-flash",
                inputTokens = 12_000L,
                outputTokens = 500L,
                cacheReadTokens = 9_000L,
                durationMs = 6_400L,
            ),
        )
        assertEquals("gemini-3-flash · 12.5K tok · 缓存 75% · 6.4s", line)
        assertEquals("定义角色", dev.keycode.app.ui.screens.resolveTaskActionLabel("define"))
        assertEquals("发消息", dev.keycode.app.ui.screens.resolveTaskActionLabel("message"))
        assertEquals("编排工作流", dev.keycode.app.ui.screens.resolveTaskActionLabel("workflow"))
    }
}
