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
    fun anchorsAtLatestPlanTurnAndUsesLastPlanItems() {
        val v1 = stepTool("1", "completed", "", "- [>] Alpha\n- [ ] Beta\n- [ ] Gamma\n")
        val v2 = stepTool("2", "completed", """{"steps":[{"title":"Alpha","status":"done"},{"title":"Beta","status":"in_progress"},{"title":"Gamma","status":"skipped"}]}""")
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn1", listOf(v1), isStreaming = false),
                HubPlanToolSnapshot("turn2", listOf(v2), isStreaming = false),
            ),
            fallbackTodos = emptyList(),
        )
        assertEquals("turn2", state.anchorTurnId)
        assertEquals("Alpha", state.items[0].title)
        assertEquals("done", state.items[0].status)
        assertEquals("skipped", state.items[2].status)
        // Last turn is idle -> in_progress icon should be pause (not isRunning)
        assertFalse(state.items[1].isRunning)
    }

    @Test
    fun steeredAttemptPlanReanchorsOntoFollowingActiveTurn() {
        val steeredPlan = stepTool("1", "completed", "", "- [>] Audit diff\n- [ ] Fix bugs\n")
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn-steered", listOf(steeredPlan), isStreaming = false, isSupersededBySteer = true),
                HubPlanToolSnapshot("turn-live", emptyList(), isStreaming = true),
            ),
            fallbackTodos = emptyList(),
        )
        assertEquals("turn-live", state.anchorTurnId)
        assertEquals(2, state.items.size)
        assertTrue(state.isAnchorTurnStreaming)
        assertTrue(state.items[0].isRunning)
    }

    @Test
    fun newerLiveFallbackTodosTakePriorityOverOlderCompletedTurnPlan() {
        val oldPlan = stepTool("1", "completed", "", "- [x] Yesterday task\n")
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn-old", listOf(oldPlan), isStreaming = false),
                HubPlanToolSnapshot("turn-now", emptyList(), isStreaming = true),
            ),
            fallbackTodos = listOf(
                dev.keycode.app.data.TodoItem(id = 1, subject = "Today active task", status = "in_progress"),
            ),
        )
        assertEquals("turn-now", state.anchorTurnId)
        assertEquals(1, state.items.size)
        assertEquals("Today active task", state.items[0].title)
        assertTrue(state.items[0].isRunning)
    }

    @Test
    fun fallbackTodosPreserveNativeFiveStatuses() {
        val state = computeHubStepPlanUiState(
            turns = listOf(HubPlanToolSnapshot("turn1", emptyList(), isStreaming = true)),
            fallbackTodos = listOf(
                dev.keycode.app.data.TodoItem(id = 1, subject = "Done", status = "completed"),
                dev.keycode.app.data.TodoItem(id = 2, subject = "Skip", status = "skipped"),
                dev.keycode.app.data.TodoItem(id = 3, subject = "Active", status = "in_progress"),
                dev.keycode.app.data.TodoItem(id = 4, subject = "Fail", status = "failed"),
                dev.keycode.app.data.TodoItem(id = 5, subject = "Wait", status = "pending"),
            ),
        )
        assertEquals("turn1", state.anchorTurnId)
        assertEquals(listOf("done", "skipped", "in_progress", "failed", "pending"), state.items.map { it.status })
        assertTrue(state.items[2].isRunning)
    }
}
