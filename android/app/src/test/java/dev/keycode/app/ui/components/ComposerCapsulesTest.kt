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

    @Test
    fun subagentLogCleanupStripsDuplicateTimestampsAndDisambiguatesSiblings() {
        val rawImageOut = """
            Created At: 2026-12-08T21:54:20+08:00
            Completed At: 2026-12-08T21:57:11+08:00
            Created At: 2026-12-08T21:54:20+08:00
            Completed At: 2026-12-08T21:57:11+08:00
            Generated image is saved at /home/hina/.local/state/magpie-agy-bridge/accounts/390f07506958a457/.gemini/antigravity-cli/brain/1b73c4fa-25ed-42bf-8399-29001c5c2d90/theme_avatar_1796738231652.jpg.
        """.trimIndent()
        val imgStep = dev.keycode.app.data.AgySubagentStep(
            kind = "tool",
            toolName = "generate_image",
            text = rawImageOut,
            status = "completed",
        )
        val parsedImg = dev.keycode.app.ui.screens.parseSubagentToolStep(imgStep)
        assertEquals("生成图片", parsedImg.actionTitle)
        assertEquals("theme_avatar_1796738231652.jpg", parsedImg.artifactFileName)
        assertEquals(
            "/home/hina/.local/state/magpie-agy-bridge/accounts/390f07506958a457/.gemini/antigravity-cli/brain/1b73c4fa-25ed-42bf-8399-29001c5c2d90/theme_avatar_1796738231652.jpg",
            parsedImg.artifactFullPath,
        )
        assertEquals("已保存生成图片：theme_avatar_1796738231652.jpg", parsedImg.headline)
        assertEquals(171_000L, parsedImg.durationMs)
        org.junit.Assert.assertFalse(parsedImg.headline.contains("Created At"))

        val sendStep = dev.keycode.app.data.AgySubagentStep(
            kind = "tool",
            toolName = "send_message",
            toolArgs = "\"/home/hina/.local/state/magpie-agy-bridge/accounts/390f07506958a457/.gemini/antigravity-cli/brain/1b73c4fa-25ed-42bf-8399-29001c5c2d90/theme_avatar_v2.jpg\"",
            text = "Created At: 2026-12-08T21:58:28+08:00\nCompleted At: 2026-12-08T21:58:29+08:00\nMessage sent to \"1b73c4fa-25ed-42bf-8399-29001c5c2d90\".",
            status = "completed",
        )
        val parsedSend = dev.keycode.app.ui.screens.parseSubagentToolStep(sendStep)
        assertEquals("回报主代理", parsedSend.actionTitle)
        assertEquals("已发回主代理：theme_avatar_v2.jpg", parsedSend.headline)
        assertEquals(1_000L, parsedSend.durationMs)

        val mission = dev.keycode.app.ui.screens.summarizeSubagentMission(
            listOf(
                dev.keycode.app.data.AgySubagentStep(kind = "user", text = "绘制主题头像"),
                imgStep,
                dev.keycode.app.data.AgySubagentStep(kind = "thinking", text = "构图检查中"),
                sendStep,
            ),
        )
        assertEquals("绘制主题头像", mission.missionPrompt)
        assertEquals(listOf("生成图片", "回报主代理", "思考"), mission.activityBadges)
        assertEquals(listOf("theme_avatar_1796738231652.jpg", "theme_avatar_v2.jpg"), mission.deliverables)
        assertEquals(
            "/home/hina/.local/state/magpie-agy-bridge/accounts/390f07506958a457/.gemini/antigravity-cli/brain/1b73c4fa-25ed-42bf-8399-29001c5c2d90/theme_avatar_1796738231652.jpg",
            mission.deliverablePaths["theme_avatar_1796738231652.jpg"],
        )

        val chips = dev.keycode.app.ui.screens.buildDisambiguatedSubagentChips(
            listOf(
                SubagentCapsuleEntry("id-1", "image-generator", "completed"),
                SubagentCapsuleEntry("id-2", "image-generator", "completed"),
                SubagentCapsuleEntry("id-3", "research", "completed"),
            ),
        )
        assertEquals(listOf("绘图代理 #1", "绘图代理 #2", "调研代理"), chips.map { it.second })
    }

    @Test
    fun `stripModelThinkingSuffix and findMatchingModelDescriptor match legacy suffixed Hub model IDs`() {
        assertEquals("gemini-helium", stripModelThinkingSuffix("gemini-helium-medium"))
        assertEquals("gemini-4-neon", stripModelThinkingSuffix("gemini-4-neon-xhigh"))
        assertEquals("gpt-oss-120b-medium", stripModelThinkingSuffix("gpt-oss-120b-medium"))
        assertEquals("gemini-pro-orchestrator-neon", stripModelThinkingSuffix("gemini-pro-orchestrator-neon"))

        val models = listOf(
            dev.keycode.app.data.ModelDescriptor(provider = "agy", id = "gemini-helium", name = "Gemini Helium"),
            dev.keycode.app.data.ModelDescriptor(provider = "agy", id = "claude-opus-5-5", name = "Claude Opus 5.5"),
        )
        val matched = findMatchingModelDescriptor(models, provider = "agy", modelId = "gemini-helium-medium")
        assertEquals("gemini-helium", matched?.id)
        assertTrue(matchesModelSelection(models[0], "agy", "gemini-helium-high"))
        org.junit.Assert.assertFalse(matchesModelSelection(models[1], "agy", "gemini-helium-high"))
    }

    @Test
    fun `buildChatCompanionItems hides redundant swarm workers when swarm top pill is active`() {
        val subagents = listOf(
            SubagentCapsuleEntry(childId = "conv-monitor", label = "Swarm Worker (monitor)", status = "completed"),
            SubagentCapsuleEntry(childId = "conv-worker-1", label = "daemon-swarm", status = "running", stepCount = 4),
            SubagentCapsuleEntry(childId = "conv-research", label = "Codebase Researcher", status = "running", stepCount = 2),
        )
        val sides = listOf(
            dev.keycode.app.data.HubSideQuestionItem(
                sideId = "side-1",
                title = "协议核对",
                status = "idle",
                messageCount = 2,
                lastAssistantPreview = "已完成",
            ),
        )

        val filtered = buildChatCompanionItems(
            subagents = subagents,
            sideQuestions = sides,
            isThreadBusy = true,
            excludeSwarmWorkers = true,
            swarmMemberIds = setOf("conv-worker-1"),
        )
        assertEquals(listOf("conv-research", "side-1"), filtered.map { it.id })

        val unfiltered = buildChatCompanionItems(
            subagents = subagents,
            sideQuestions = sides,
            isThreadBusy = true,
            excludeSwarmWorkers = false,
            swarmMemberIds = setOf("conv-worker-1"),
        )
        assertEquals(
            listOf("conv-worker-1", "conv-research", "conv-monitor", "side-1"),
            unfiltered.map { it.id },
        )
    }

    @Test
    fun `resolveChatTopOverlayClearanceDp reserves measured overlay height and collapses to zero when inactive`() {
        assertEquals(0f, resolveChatTopOverlayClearanceDp(hasPersistentOverlay = false, measuredOverlayHeightDp = 32f), 0.001f)
        assertEquals(36f, resolveChatTopOverlayClearanceDp(hasPersistentOverlay = true, measuredOverlayHeightDp = 0f), 0.001f)
        assertEquals(40f, resolveChatTopOverlayClearanceDp(hasPersistentOverlay = true, measuredOverlayHeightDp = 32f), 0.001f)
        assertEquals(76f, resolveChatTopOverlayClearanceDp(hasPersistentOverlay = true, measuredOverlayHeightDp = 68f), 0.001f)
    }
}
