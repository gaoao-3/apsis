package dev.keycode.app.ui.screens

import dev.keycode.app.data.PullRequestReviewFileItem
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP6HelpersTest {
    private fun msg(id: String, role: String, text: String) = ThreadMessage(
        id = id,
        threadId = "t1",
        role = role,
        text = text,
    )

    private fun turn(
        id: String,
        answer: String = "",
        steps: List<ExecutionStepNode> = emptyList(),
    ) = ChatTimelineItem.AssistantTurn(
        id = id,
        steps = steps,
        finalAnswerText = answer,
        finalAnswerMessageId = id,
        aggregatedUsage = null,
        totalThinkingSteps = steps.count { it.hasThinking },
        totalToolCalls = steps.sumOf { it.toolCalls.size },
        totalToolDurationMs = 0L,
        failedToolCount = 0,
        runningToolCount = 0,
    )

    @Test
    fun `findTimelineSearchMatchIndices matches user system assistant thinking and tool output`() {
        val timeline = listOf(
            ChatTimelineItem.UserMessage(msg("u1", "user", "Check the HTTP server timeout")),
            ChatTimelineItem.SystemMessage(msg("s1", "system", "Switched model to Claude Sonnet")),
            turn(
                id = "a1",
                answer = "Updated the retry policy cleanly.",
                steps = listOf(
                    ExecutionStepNode(
                        id = "st1",
                        stepIndex = 0,
                        thinking = "Investigating websocket keepalive interval",
                        commentaryText = "Let me run daemon tests",
                        toolCalls = listOf(
                            ToolCallRecord(
                                toolCallId = "tc1",
                                toolName = "run_command",
                                argsSummary = "npm test -- http",
                                status = "done",
                                resultText = "All 42 specs passed",
                            ),
                        ),
                    ),
                ),
            ),
            ChatTimelineItem.UserMessage(msg("u2", "user", "Great, thanks!")),
        )

        assertTrue(findTimelineSearchMatchIndices(timeline, "").isEmpty())
        assertTrue(findTimelineSearchMatchIndices(timeline, "   ").isEmpty())
        // Matches user message (0) and assistant tool argsSummary (2), case-insensitive
        assertEquals(listOf(0, 2), findTimelineSearchMatchIndices(timeline, "http"))
        // Matches system message (1)
        assertEquals(listOf(1), findTimelineSearchMatchIndices(timeline, "SONNET"))
        // Matches thinking inside step (2)
        assertEquals(listOf(2), findTimelineSearchMatchIndices(timeline, "keepalive"))
        // Matches commentary inside step (2)
        assertEquals(listOf(2), findTimelineSearchMatchIndices(timeline, "daemon tests"))
        // Matches tool resultText inside step (2)
        assertEquals(listOf(2), findTimelineSearchMatchIndices(timeline, "42 specs"))
        // Matches finalAnswerText (2)
        assertEquals(listOf(2), findTimelineSearchMatchIndices(timeline, "retry policy"))
        // No match
        assertTrue(findTimelineSearchMatchIndices(timeline, "nonexistent-token").isEmpty())
    }

    @Test
    fun `filterPrReviewFiles handles ALL UNVIEWED and STALE including stale viewed files`() {
        val files = listOf(
            PullRequestReviewFileItem(path = "a.kt", viewed = true, staleSinceViewed = false),
            PullRequestReviewFileItem(path = "b.kt", viewed = false, staleSinceViewed = false),
            PullRequestReviewFileItem(path = "c.kt", viewed = true, staleSinceViewed = true),
        )

        assertEquals(
            listOf("a.kt", "b.kt", "c.kt"),
            filterPrReviewFiles(files, PrReviewFileFilter.ALL).map { it.path },
        )
        assertEquals(
            listOf("b.kt", "c.kt"),
            filterPrReviewFiles(files, PrReviewFileFilter.UNVIEWED).map { it.path },
        )
        assertEquals(
            listOf("c.kt"),
            filterPrReviewFiles(files, PrReviewFileFilter.STALE).map { it.path },
        )
        assertTrue(filterPrReviewFiles(emptyList(), PrReviewFileFilter.UNVIEWED).isEmpty())
    }
}
