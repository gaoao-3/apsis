package dev.keycode.app.ui.components

import dev.keycode.app.data.AgySubagentSummary
import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubSubagentWebSectionTest {
    @Test
    fun twoSubagentsExtractRolesFromSummariesAndPreserveOrder() {
        val tools = listOf(
            ToolCallRecord(
                toolCallId = "t1",
                toolName = "invoke_subagent",
                status = "completed",
                taskKind = "subagent",
                taskId = "child-1",
                subagentIds = listOf("child-1"),
                taskLabel = "Math Worker One",
            ),
            ToolCallRecord(
                toolCallId = "t2",
                toolName = "invoke_subagent",
                status = "completed",
                taskKind = "subagent",
                taskId = "child-2",
                subagentIds = listOf("child-2"),
                taskLabel = "Math Worker Two",
            ),
        )
        val summaries = listOf(
            AgySubagentSummary(childId = "child-1", title = "Math Worker One", agentName = "Math Worker One", status = "completed"),
            AgySubagentSummary(childId = "child-2", title = "Math Worker Two", agentName = "Math Worker Two", status = "running"),
        )
        val refs = buildHubWebSubagentRefs(tools, summaries)
        assertEquals(2, refs.size)
        assertEquals("Math Worker One", refs[0].label)
        assertEquals("completed", refs[0].status)
        assertEquals("Math Worker Two", refs[1].label)
        assertEquals("running", refs[1].status)
    }

    @Test
    fun multiChildSingleCallExpandsAllSubagentIdsWithoutDuplicates() {
        val tools = listOf(
            ToolCallRecord(
                toolCallId = "t1",
                toolName = "invoke_subagent",
                status = "completed",
                taskKind = "subagent",
                taskId = "c1",
                subagentIds = listOf("c1", "c2"),
            ),
            ToolCallRecord(
                toolCallId = "t2",
                toolName = "invoke_subagent",
                status = "completed",
                taskKind = "subagent",
                taskId = "c1",
                subagentIds = listOf("c1"),
            ),
        )
        val refs = buildHubWebSubagentRefs(tools, emptyList())
        assertEquals(listOf("c1", "c2"), refs.map { it.childId })
    }

    @Test
    fun agentRepliesRecognizedAndMappedToSenderRole() {
        val tools = listOf(
            ToolCallRecord(
                toolCallId = "hub-agent-reply-5",
                toolName = "send_message",
                status = "completed",
                argsSummary = "Message from Math Worker One (research)",
                argsJson = """{"sender":"c1","direction":"from_subagent"}""",
                resultText = "Sent 42 to parent.",
            ),
            ToolCallRecord(toolCallId = "normal", toolName = "send_message", argsJson = """{"to":"user"}""", status = "completed"),
        )
        val summaries = listOf(AgySubagentSummary(childId = "c1", agentName = "Math Worker One", title = "Math Worker One"))
        val replies = buildHubWebAgentReplies(tools, summaries)
        assertEquals(1, replies.size)
        assertEquals("来自 Math Worker One（调研）的消息", replies[0].label)
        assertEquals("Sent 42 to parent.", replies[0].body)
        assertTrue(isHubAgentReplyTool(tools[0]))
        assertEquals("来自父代理的消息", localizeHubAgentReplyTitle("Message from Parent Agent"))
        assertEquals("来自 Worker X（同级）的消息", localizeHubAgentReplyTitle("Message from Worker X (self)"))
    }
}
