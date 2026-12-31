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

    @Test
    fun piRpivTodoTasksAndIncrementalFallbackTodosAlignWithHubStepPlan() {
        val createTodo = ToolCallRecord(
            toolCallId = "tc-1",
            toolName = "todo",
            argsSummary = "create",
            argsJson = """{"action":"create","tasks":[{"subject":"Inspect Pi","status":"pending"},{"subject":"Obsolete","status":"deleted"}]}""",
            status = "completed",
            resultText = "Created #1: Inspect Pi (pending)",
        )
        val parsed = extractSettledStepsFromToolCall(createTodo)!!
        assertEquals(1, parsed.size)
        assertEquals("Inspect Pi", parsed[0].title)
        assertEquals("pending", parsed[0].status)

        // Subsequent incremental update: even when turn is idle, live DB fallbackTodos takes precedence over stale create argsJson
        val updateTodo = ToolCallRecord(
            toolCallId = "tc-2",
            toolName = "todo",
            argsSummary = "update",
            argsJson = """{"action":"update","id":1,"status":"completed"}""",
            status = "completed",
            resultText = "Updated #1 (pending → completed)",
        )
        val state = computeHubStepPlanUiState(
            turns = listOf(
                HubPlanToolSnapshot("turn1", listOf(createTodo), isStreaming = false),
                HubPlanToolSnapshot("turn2", listOf(updateTodo), isStreaming = false),
            ),
            fallbackTodos = listOf(
                dev.keycode.app.data.TodoItem(id = 1, subject = "Inspect Pi", status = "completed"),
                dev.keycode.app.data.TodoItem(id = 2, subject = "Wire Subagents", activeForm = "Wiring subagents", status = "in_progress"),
            ),
        )
        assertEquals("turn2", state.anchorTurnId)
        assertEquals(listOf("done", "in_progress"), state.items.map { it.status })
        assertEquals("Wiring subagents", state.items[1].activeForm)

        // List result format fallback
        val listTodo = ToolCallRecord(
            toolCallId = "tc-3",
            toolName = "todo",
            argsSummary = "list",
            argsJson = """{"action":"list"}""",
            status = "completed",
            resultText = "[completed] #1 Build\n[in_progress] #2 Verify (Verifying UI) ⛓ #1\n[deleted] #3 Old",
        )
        val listed = extractSettledStepsFromToolCall(listTodo)!!
        assertEquals(2, listed.size)
        assertEquals("Verify", listed[1].title)
        assertEquals("Verifying UI", listed[1].activeForm)
    }

    @Test
    fun piSubagentToolsProduceHubInlineRefsAndExcludeAuxCalls() {
        val spawn1 = ToolCallRecord(
            toolCallId = "tc-a1",
            toolName = "Agent",
            argsSummary = "Audit routes",
            argsJson = """{"description":"Audit routes","subagent_type":"Explore","prompt":"Check routes"}""",
            status = "completed",
            resultText = "Running in background (ID: ag_101)",
            taskKind = "subagent",
            taskId = "ag_101",
            taskAction = "invoke",
            taskLabel = "Audit routes",
            subagentIds = listOf("ag_101"),
        )
        val spawn2Historical = ToolCallRecord(
            toolCallId = "tc-a2",
            toolName = "Agent",
            argsSummary = "",
            argsJson = """{"description":"Check UI layout","subagent_type":"Plan"}""",
            status = "completed",
            resultText = "Done checking UI layout.",
        )
        val auxGet = ToolCallRecord(
            toolCallId = "tc-get",
            toolName = "get_subagent_result",
            argsSummary = "ag_101",
            argsJson = """{"agent_id":"ag_101"}""",
            status = "completed",
            resultText = "Agent: ag_101\nDone",
            taskKind = "subagent",
            taskId = "ag_101",
            taskAction = "status",
        )

        assertTrue(isHubInvokeSubagentTool(spawn1))
        assertTrue(isHubInvokeSubagentTool(spawn2Historical))
        assertFalse(isHubInvokeSubagentTool(auxGet))
        assertTrue(isHubSubagentAuxTool(auxGet))

        val refs = buildHubWebSubagentRefs(listOf(spawn1, spawn2Historical, auxGet), emptyList())
        assertEquals(2, refs.size)
        assertEquals("ag_101", refs[0].childId)
        assertEquals("Audit routes", refs[0].label)
        assertEquals("running", refs[0].status)
        assertEquals("tc-a2", refs[1].childId)
        assertEquals("Check UI layout", refs[1].label)
        assertEquals("completed", refs[1].status)
    }
}
