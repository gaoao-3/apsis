package dev.keycode.app.ui.components

import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubStepPlanParseTest {
    private fun stepTool(id: String, status: String, argsJson: String, resultText: String? = null) = ToolCallRecord(
        toolCallId = id,
        toolName = "update_steps",
        argsSummary = "",
        argsJson = argsJson,
        status = status,
        resultText = resultText,
    )

    @Test
    fun markdownResultTakesPrecedenceOverArgsJson() {
        val tc = stepTool(
            id = "1",
            status = "completed",
            argsJson = """{"steps":[{"title":"A","status":"in_progress"}]}""",
            resultText = "- [x] A\n- [>] B\n- [ ] C\n",
        )
        val items = extractSettledStepsFromToolCall(tc)!!
        assertEquals(listOf("done", "in_progress", "pending"), items.map { it.status })
        assertEquals(listOf("A", "B", "C"), items.map { it.title })
    }

    @Test
    fun runningToolNeverOverwritesPreviousSettledPlan() {
        val settled = stepTool("1", "completed", """{"steps":[{"title":"Old","status":"pending"}]}""")
        val streaming = stepTool("2", "running", """{"steps":[{"title":"Par""")
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn1", listOf(settled), isStreaming = false),
                HubPlanToolSnapshot("turn2", listOf(streaming), isStreaming = true),
            ),
            fallbackTodos = emptyList(),
        )
        assertEquals("turn1", state.anchorTurnId)
        assertEquals(1, state.items.size)
        assertEquals("Old", state.items[0].title)
    }

    @Test
    fun anchorsAtFirstPlanTurnAndUsesLastPlanItems() {
        val v1 = stepTool("1", "completed", "", "- [>] Alpha\n- [ ] Beta\n- [ ] Gamma\n")
        val v2 = stepTool("2", "completed", """{"steps":[{"title":"Alpha","status":"done"},{"title":"Beta","status":"in_progress"},{"title":"Gamma","status":"skipped"}]}""")
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn1", listOf(v1), isStreaming = false),
                HubPlanToolSnapshot("turn2", listOf(v2), isStreaming = false),
            ),
            fallbackTodos = emptyList(),
        )
        assertEquals("turn1", state.anchorTurnId)
        assertEquals("Alpha", state.items[0].title)
        assertEquals("done", state.items[0].status)
        assertEquals("skipped", state.items[2].status)
        // Last turn is idle -> in_progress icon should be pause (not isRunning)
        assertFalse(state.items[1].isRunning)
    }
}
