package dev.keycode.app.ui.components

import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.ui.screens.ChatTimelineItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatP0ExperienceHelpersTest {

    @Test
    fun `resolveRunningSendModes respects preference and supports long-press flip when steering is available`() {
        val defaultSteer = resolveRunningSendModes(supportsSteering = true, followUpBehavior = "steer")
        assertEquals("steer", defaultSteer.primaryAction)
        assertEquals("steer", defaultSteer.primarySendMode)
        assertEquals("follow_up", defaultSteer.alternateSendMode)
        assertEquals("排队发送", defaultSteer.alternateLabel)

        val defaultQueue = resolveRunningSendModes(supportsSteering = true, followUpBehavior = "queue")
        assertEquals("queue", defaultQueue.primaryAction)
        assertEquals("follow_up", defaultQueue.primarySendMode)
        assertEquals("steer", defaultQueue.alternateSendMode)
        assertEquals("实时引导", defaultQueue.alternateLabel)

        val noSteer = resolveRunningSendModes(supportsSteering = false, followUpBehavior = "steer")
        assertEquals("queue", noSteer.primaryAction)
        assertEquals("follow_up", noSteer.primarySendMode)
        assertNull(noSteer.alternateSendMode)
        assertNull(noSteer.alternateLabel)
    }

    @Test
    fun `findLastUserMessageListIndex accounts for history header and empty timelines`() {
        val u1 = ChatTimelineItem.UserMessage(
            ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "first", createdAt = ""),
        )
        val a1 = ChatTimelineItem.AssistantTurn(
            id = "a1",
            steps = emptyList(),
            finalAnswerText = "reply",
            finalAnswerMessageId = "a1",
            aggregatedUsage = null,
            totalThinkingSteps = 0,
            totalToolCalls = 0,
            totalToolDurationMs = 0L,
            failedToolCount = 0,
            runningToolCount = 0,
        )
        val u2 = ChatTimelineItem.UserMessage(
            ThreadMessage(id = "u2", threadId = "t1", role = "user", text = "second", createdAt = ""),
        )
        val items = listOf(u1, a1, u2, a1.copy(id = "a2"))

        assertEquals(2, findLastUserMessageListIndex(items, hasHistoryHeader = false))
        assertEquals(3, findLastUserMessageListIndex(items, hasHistoryHeader = true))
        assertNull(findLastUserMessageListIndex(listOf(a1), hasHistoryHeader = false))
    }

    @Test
    fun `shouldTickStreamHaptic throttles growth at 320ms and fires immediately on new message`() {
        val m1 = StreamingMessageMark(id = "msg-1", textLength = 10)
        // New message ticks immediately
        assertTrue(shouldTickStreamHaptic(previous = null, latest = m1, lastTickAtMs = 1000L, nowMs = 1050L))
        // Same length does not tick
        assertFalse(shouldTickStreamHaptic(previous = m1, latest = m1, lastTickAtMs = 1050L, nowMs = 1500L))
        // Growth within throttle window does not tick
        assertFalse(
            shouldTickStreamHaptic(
                previous = m1,
                latest = m1.copy(textLength = 25),
                lastTickAtMs = 1050L,
                nowMs = 1300L,
            ),
        )
        // Growth after 320ms ticks
        assertTrue(
            shouldTickStreamHaptic(
                previous = m1,
                latest = m1.copy(textLength = 25),
                lastTickAtMs = 1050L,
                nowMs = 1370L,
            ),
        )
        // Transition to a new streaming message ticks even inside throttle window
        assertTrue(
            shouldTickStreamHaptic(
                previous = m1,
                latest = StreamingMessageMark(id = "msg-2", textLength = 4),
                lastTickAtMs = 1370L,
                nowMs = 1400L,
            ),
        )
        // Null latest never ticks
        assertFalse(shouldTickStreamHaptic(previous = m1, latest = null, lastTickAtMs = 0L, nowMs = 2000L))
    }

    @Test
    fun `computeScaledImageDimensions and shouldResizeAttachmentImage enforce 2000px cap safely`() {
        assertNull(computeScaledImageDimensions(1920, 1080, 2000))
        assertNull(computeScaledImageDimensions(2000, 2000, 2000))
        assertEquals(2000 to 1500, computeScaledImageDimensions(4000, 3000, 2000))
        assertEquals(1000 to 2000, computeScaledImageDimensions(1500, 3000, 2000))
        assertNull(computeScaledImageDimensions(0, 1000, 2000))

        assertTrue(shouldResizeAttachmentImage("image/jpeg", resizeEnabled = true))
        assertTrue(shouldResizeAttachmentImage("image/png", resizeEnabled = true))
        assertFalse(shouldResizeAttachmentImage("image/gif", resizeEnabled = true))
        assertFalse(shouldResizeAttachmentImage("image/svg+xml", resizeEnabled = true))
        assertFalse(shouldResizeAttachmentImage("application/pdf", resizeEnabled = true))
        assertFalse(shouldResizeAttachmentImage("image/jpeg", resizeEnabled = false))
    }

    @Test
    fun `formatHubStepPlanAsMarkdown and sanitizePlanRelativePath format and guard paths cleanly`() {
        val md = formatHubStepPlanAsMarkdown(
            items = listOf(
                HubPlanStepItem("调研现状", "done"),
                HubPlanStepItem("实现 P0 改动", "in_progress"),
                HubPlanStepItem("跳过旧路径", "skipped"),
                HubPlanStepItem("运行回归测试", "pending"),
            ),
            heading = "P0 迭代计划",
        )
        assertTrue(md.startsWith("# P0 迭代计划\n\n"))
        assertTrue(md.contains("- [x] 调研现状"))
        assertTrue(md.contains("- [>] 实现 P0 改动"))
        assertTrue(md.contains("- [-] 跳过旧路径"))
        assertTrue(md.contains("- [ ] 运行回归测试"))

        assertEquals("plan.md", sanitizePlanRelativePath("  /plan.md "))
        assertEquals("docs/p0-plan.md", sanitizePlanRelativePath("docs\\p0-plan.md"))
        assertNull(sanitizePlanRelativePath("../secret.md"))
        assertNull(sanitizePlanRelativePath("   "))
    }
}
