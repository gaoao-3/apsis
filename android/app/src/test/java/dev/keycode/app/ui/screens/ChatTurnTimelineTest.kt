package dev.keycode.app.ui.screens

import dev.keycode.app.data.LiveStreamState
import dev.keycode.app.data.MessageUsage
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTurnTimelineTest {

    private fun assistantMsg(
        id: String,
        text: String = "",
        thinking: String? = null,
        tools: List<ToolCallRecord> = emptyList(),
        usage: MessageUsage? = null,
    ) = ThreadMessage(
        id = id,
        threadId = "t1",
        role = "assistant",
        text = text,
        thinking = thinking,
        toolCalls = tools,
        usage = usage,
    )

    private fun tool(
        id: String,
        name: String = "run_command",
        status: String = "completed",
        durationMs: Long? = 42L,
    ) = ToolCallRecord(
        toolCallId = id,
        toolName = name,
        argsSummary = "git status",
        status = status,
        durationMs = durationMs,
    )

    @Test
    fun `merges consecutive assistant steps into one execution tree turn`() {
        val messages = listOf(
            ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "提交并重启"),
            assistantMsg(
                id = "a1",
                thinking = "Now I see the diff.",
                tools = listOf(tool("tc1", "run_command", durationMs = 41L)),
                usage = MessageUsage(inputTokens = 859, cachedTokens = 262_900, outputTokens = 264),
            ),
            assistantMsg(
                id = "a2",
                text = "先暂存第一部分改动",
                thinking = "Grouping is clear.",
                tools = listOf(tool("tc2", "run_command", durationMs = 45L)),
                usage = MessageUsage(inputTokens = 1_300, cachedTokens = 263_900, outputTokens = 1_200),
            ),
            assistantMsg(
                id = "a3",
                thinking = "All committed and restarted.",
                text = "已完成提交并重启服务。",
                usage = MessageUsage(inputTokens = 682, cachedTokens = 268_500, outputTokens = 643),
            ),
        )

        val timeline = buildChatTimeline(messages)
        assertEquals(2, timeline.size)
        assertTrue(timeline[0] is ChatTimelineItem.UserMessage)

        val turn = timeline[1] as ChatTimelineItem.AssistantTurn
        assertEquals("a1", turn.id)
        assertEquals(3, turn.steps.size)
        assertEquals(3, turn.totalThinkingSteps)
        assertEquals(2, turn.totalToolCalls)
        assertEquals(86L, turn.totalToolDurationMs)
        assertEquals("已完成提交并重启服务。", turn.finalAnswerText)
        assertEquals("先暂存第一部分改动", turn.steps[1].commentaryText)
        assertNull(turn.steps[2].commentaryText)

        // 上下文取最新一步快照，输出跨步骤累加
        val usage = turn.aggregatedUsage
        assertNotNull(usage)
        assertEquals(682, usage!!.latestInputTokens)
        assertEquals(268_500, usage.latestCachedTokens)
        assertEquals(264 + 1_200 + 643, usage.totalOutputTokens)
        assertEquals(3, usage.stepCountWithUsage)
    }

    @Test
    fun `merges active liveStream seamlessly into ongoing assistant turn`() {
        val messages = listOf(
            ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "检查构建"),
            assistantMsg(
                id = "a1",
                thinking = "Checking gradle status",
                tools = listOf(tool("tc1", "read_file", durationMs = 20L)),
            ),
        )
        val live = LiveStreamState(
            activeMessageId = "a2",
            thinking = "Running tests next...",
            toolCalls = listOf(tool("tc2", "run_command", status = "running", durationMs = null)),
            text = "",
        )

        val timeline = buildChatTimeline(messages, liveStream = live)
        assertEquals(2, timeline.size)
        val turn = timeline[1] as ChatTimelineItem.AssistantTurn
        assertTrue(turn.isStreaming)
        assertEquals(2, turn.steps.size)
        assertFalse(turn.steps[0].isLive)
        assertTrue(turn.steps[1].isLive)
        assertEquals(1, turn.runningToolCount)
    }

    @Test
    fun `deduplicates activeMessageId if already persisted in messages`() {
        val messages = listOf(
            ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "hi"),
            assistantMsg(id = "a1", text = "partial", thinking = "thought"),
        )
        val live = LiveStreamState(
            activeMessageId = "a1",
            thinking = "thought updated",
            text = "partial updated",
        )

        val timeline = buildChatTimeline(messages, liveStream = live)
        val turn = timeline[1] as ChatTimelineItem.AssistantTurn
        assertEquals(1, turn.steps.size)
        assertEquals("thought updated", turn.steps[0].thinking)
        assertEquals("partial updated", turn.finalAnswerText)
    }

    @Test
    fun `keeps system messages as turn boundaries and skips empty placeholders`() {
        val messages = listOf(
            assistantMsg(id = "empty1"),
            assistantMsg(id = "a1", text = "第一段"),
            ThreadMessage(id = "s1", threadId = "t1", role = "system", text = "上下文已压缩"),
            assistantMsg(id = "a2", text = "第二段"),
        )

        val timeline = buildChatTimeline(messages)
        assertEquals(3, timeline.size)
        assertEquals("第一段", (timeline[0] as ChatTimelineItem.AssistantTurn).finalAnswerText)
        assertTrue(timeline[1] is ChatTimelineItem.SystemMessage)
        assertEquals("第二段", (timeline[2] as ChatTimelineItem.AssistantTurn).finalAnswerText)
    }

    @Test
    fun `strips redundant cd prefix and matches semantic git and terminal icons`() {
        val gitCmd = ToolCallRecord(
            toolCallId = "tc-git",
            toolName = "bash",
            argsSummary = "cd /home/hina/数据盘/persona && git diff src/index.ts",
            status = "completed",
        )
        assertEquals("git diff src/index.ts", formatCompactArgsSummary(gitCmd))
        assertEquals(TreeIcons.Git, resolveToolIconSpec(gitCmd))
        assertEquals("Git", resolveToolTitle(gitCmd))

        val buildCmd = ToolCallRecord(
            toolCallId = "tc-npm",
            toolName = "run_command",
            argsSummary = "cd \"/home/hina/my app\" && npm run build",
            status = "completed",
        )
        assertEquals("npm run build", formatCompactArgsSummary(buildCmd))
        assertEquals(TreeIcons.Terminal, resolveToolIconSpec(buildCmd))
        assertEquals("运行命令", resolveToolTitle(buildCmd))
    }

    @Test
    fun `builds Alma semantic phase summary and extracts changed files`() {
        val readTc = ToolCallRecord(
            toolCallId = "tc-1",
            toolName = "read_file",
            argsSummary = "/home/hina/projects/keycode/android/app/src/main/java/dev/keycode/app/ui/screens/ChatExecutionTree.kt",
            status = "completed",
        )
        val editTc1 = ToolCallRecord(
            toolCallId = "tc-2",
            toolName = "edit_file",
            argsJson = """{"Path":"/home/hina/projects/keycode/android/app/src/main/java/dev/keycode/app/ui/screens/ChatExecutionTree.kt"}""",
            argsSummary = "/home/hina/projects/keycode/android/app/src/main/java/dev/keycode/app/ui/screens/ChatExecutionTree.kt",
            status = "completed",
        )
        val editTc2 = ToolCallRecord(
            toolCallId = "tc-3",
            toolName = "write_file",
            argsJson = """{"Path":"/home/hina/projects/keycode/android/app/src/main/res/drawable/ic_tree_thinking.xml"}""",
            argsSummary = "ic_tree_thinking.xml",
            status = "completed",
        )
        val bashTc = ToolCallRecord(
            toolCallId = "tc-4",
            toolName = "run_command",
            argsSummary = "./gradlew :app:testDebugUnitTest",
            status = "completed",
        )
        val step = ExecutionStepNode(
            id = "step-1",
            stepIndex = 0,
            thinking = "先检查现有结构",
            commentaryText = null,
            toolCalls = listOf(readTc, editTc1, editTc2, bashTc),
            isLive = false,
        )

        val doneSummary = buildSemanticActivitySummary(
            steps = listOf(step),
            thinkingCount = 1,
            failedCount = 0,
            isActive = false,
            activeTool = null,
        )
        assertEquals("已思考 · 探索 1 项 · 修改 2 处 · 执行 1 条命令", doneSummary)

        val liveSummary = buildSemanticActivitySummary(
            steps = listOf(step),
            thinkingCount = 1,
            failedCount = 0,
            isActive = true,
            activeTool = editTc1.copy(status = "running"),
        )
        assertEquals("正在修改 screens/ChatExecutionTree.kt", liveSummary)

        val changedFiles = extractChangedFilesFromSteps(listOf(step))
        assertEquals(2, changedFiles.size)
        assertEquals("screens/ChatExecutionTree.kt", changedFiles[0].displayPath)
        assertEquals("drawable/ic_tree_thinking.xml", changedFiles[1].displayPath)

        assertEquals("screens/ChatExecutionTree.kt", shortenToolTargetPath(readTc.argsSummary))
        assertEquals("./gradlew :app:testDebugUnitTest", shortenToolTargetPath(bashTc.argsSummary))
        assertEquals("… 前面 1.5 KB 输出未显示", formatOmittedOutputHint(1536))
        assertTrue(isUnifiedDiffContent("@@ -1,2 +1,2 @@\n-old\n+new"))
        assertEquals(TreeIcons.Graph, resolveToolIconSpec(ToolCallRecord("cg", "codegraph_explore", status = "completed")))
        assertEquals(TreeIcons.Todo, resolveToolIconSpec(ToolCallRecord("td", "update_steps", status = "completed")))
    }

    @Test
    fun `parses auto compaction system notice and formats compact model label`() {
        val autoNotice = parseCompactionSystemNotice("上下文已自动压缩（432,100 → 58,400 tokens）：已保留核心改动与真机验证记录")
        assertTrue(autoNotice != null)
        assertEquals("上下文已自动压缩", autoNotice!!.title)
        assertTrue(autoNotice.isAuto)
        assertEquals("432K → 58.4K", autoNotice.tokenDeltaLabel)
        assertEquals(86, autoNotice.savedPercent)
        assertEquals("已保留核心改动与真机验证记录", autoNotice.detailNote)

        val shorthandNotice = parseCompactionSystemNotice("上下文已自动压缩（348k → 112k，Antigravity 原生历史压缩）")
        assertTrue(shorthandNotice != null)
        assertEquals("上下文已自动压缩", shorthandNotice!!.title)
        assertEquals("348K → 112K", shorthandNotice.tokenDeltaLabel)
        assertEquals(67, shorthandNotice.savedPercent)

        val manualNotice = parseCompactionSystemNotice("上下文已压缩（已浓缩 42 条历史消息，下一轮自动携带摘要衔接）")
        assertTrue(manualNotice != null)
        assertEquals("上下文已压缩", manualNotice!!.title)
        assertEquals("已浓缩 42 条历史消息，下一轮自动携带摘要衔接", manualNotice.detailNote)

        assertEquals(null, parseCompactionSystemNotice("普通系统提示"))
        assertEquals("Gemini Neon", dev.keycode.app.ui.components.formatCompactComposerModelLabel("google/Gemini Neon"))
    }

    @Test
    fun `marks steer-interrupted tool attempt followed by user message and tracks unseen completions`() {
        val toolCall = ToolCallRecord(
            toolCallId = "tc1",
            toolName = "read_file",
            argsSummary = "ChatScreen.kt",
            status = "done",
            durationMs = 45L,
        )
        val timeline = buildChatTimeline(
            messages = listOf(
                ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "重构聊天页"),
                ThreadMessage(id = "a1", threadId = "t1", role = "assistant", text = "", toolCalls = listOf(toolCall)),
                ThreadMessage(id = "u2", threadId = "t1", role = "user", text = "先别改这个文件，直接改输入框"),
                ThreadMessage(id = "a2", threadId = "t1", role = "assistant", text = "好的，已切到输入框。"),
            ),
        )
        val firstTurn = timeline[1] as ChatTimelineItem.AssistantTurn
        val secondTurn = timeline[3] as ChatTimelineItem.AssistantTurn
        assertEquals(true, firstTurn.isSupersededBySteer)
        assertEquals(false, secondTurn.isSupersededBySteer)

        val prev = listOf(
            dev.keycode.app.data.ThreadSummary(id = "t1", title = "A", cwd = "/repo", status = "running", updatedAt = "2026-12-21T00:00:00Z"),
            dev.keycode.app.data.ThreadSummary(id = "t2", title = "B", cwd = "/repo", status = "running", updatedAt = "2026-12-21T00:00:00Z"),
        )
        val next = listOf(
            dev.keycode.app.data.ThreadSummary(id = "t1", title = "A", cwd = "/repo", status = "idle", updatedAt = "2026-12-21T00:01:00Z"),
            dev.keycode.app.data.ThreadSummary(id = "t2", title = "B", cwd = "/repo", status = "idle", updatedAt = "2026-12-21T00:01:00Z"),
        )
        val unseen = dev.keycode.app.data.computeUnseenCompletedThreads(
            prevThreads = prev,
            nextThreads = next,
            activeThreadId = "t1",
            currentUnseen = emptySet(),
        )
        assertEquals(setOf("t2"), unseen)
    }

    @Test
    fun `parses update_steps and todo tool call payloads and summarizes semantically`() {
        assertEquals(true, isTodoToolName("update_steps"))
        assertEquals(true, isTodoToolName("default_api:update_steps"))
        assertEquals(true, isTodoToolName("TodoWrite"))
        assertEquals(false, isTodoToolName("read_file"))

        val parsedAgy = parseToolCallTodoItems(
            toolName = "update_steps",
            argsJson = """{"steps":[{"title":"排查现状","status":"done"},{"title":"优化组件","status":"in_progress"},{"title":"跳过项","status":"skipped"},{"title":"失败项","status":"failed"}]}""",
        )
        assertEquals(4, parsedAgy.size)
        assertEquals("completed", parsedAgy[0].status)
        assertEquals("in_progress", parsedAgy[1].status)
        assertEquals("skipped", parsedAgy[2].status)
        assertEquals("failed", parsedAgy[3].status)

        val parsedClaude = parseToolCallTodoItems(
            toolName = "TodoWrite",
            argsJson = """{"todos":[{"content":"写代码","status":"in_progress"},{"content":"跑测试","status":"pending"}]}""",
        )
        assertEquals(2, parsedClaude.size)
        assertEquals("写代码", parsedClaude[0].subject)

        assertEquals(emptyList<dev.keycode.app.data.TodoItem>(), parseToolCallTodoItems("update_steps", "not-json"))

        val todoTc = ToolCallRecord("s1", "update_steps", argsSummary = "1/4 · 优化组件", status = "completed")
        val step = ExecutionStepNode("st", 1, null, null, listOf(todoTc))
        assertEquals(
            "更新步骤",
            buildSemanticActivitySummary(
                steps = listOf(step),
                thinkingCount = 0,
                failedCount = 0,
                isActive = false,
                activeTool = null,
            ),
        )
        assertEquals(
            "正在更新步骤 1/4 · 优化组件",
            buildSemanticActivitySummary(
                steps = listOf(step),
                thinkingCount = 0,
                failedCount = 0,
                isActive = true,
                activeTool = todoTc.copy(status = "running"),
            ),
        )
    }

    @Test
    fun `drops stale liveStream after optimistic user send and guarantees unique LazyColumn stableKeys`() {
        val tid = "ffa69a30-4508-4284-9725-ae84654e3070"
        val prevAssistantId = "$tid:hub-a:194"
        // Exact crash sequence from production logcat:
        // Previous assistant turn `hub-a:194` is already committed in messages, user sends a new
        // optimistic message, while stale liveStream still carries `activeMessageId = hub-a:194`.
        val messages = listOf(
            ThreadMessage(id = "$tid:hub-u:193", threadId = tid, role = "user", text = "开始排查"),
            assistantMsg(id = prevAssistantId, text = "已完成第一轮修复。"),
            ThreadMessage(id = "local-optimistic-1", threadId = tid, role = "user", text = "继续验证", status = "sending"),
        )
        val staleLive = LiveStreamState(
            activeMessageId = prevAssistantId,
            text = "已完成第一轮修复。",
            thinking = "",
        )

        val timeline = buildChatTimeline(messages, liveStream = staleLive)
        val keys = timeline.map { it.stableKey }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(3, timeline.size)
        assertEquals("turn:$prevAssistantId", timeline[1].stableKey)
        assertTrue(timeline[2] is ChatTimelineItem.UserMessage)
        assertFalse((timeline[1] as ChatTimelineItem.AssistantTurn).isStreaming)

        // Store-level sanitizer must also drop stale liveStream superseded by a user/system boundary,
        // while preserving legitimate live updates for the trailing assistant message.
        assertNull(dev.keycode.app.data.sanitizeLiveStreamForMessages(messages, staleLive))
        assertNotNull(
            dev.keycode.app.data.sanitizeLiveStreamForMessages(
                messages.dropLast(1),
                staleLive,
            ),
        )
    }

    @Test
    fun `deduplicates repeated message ids and disambiguates any colliding stableKeys`() {
        val dupMessages = listOf(
            ThreadMessage(id = "u1", threadId = "t1", role = "user", text = "hi"),
            assistantMsg(id = "t1:hub-a:176", thinking = "old thought", text = "old"),
            assistantMsg(id = "t1:hub-a:176", thinking = "updated thought", text = "updated"),
            ThreadMessage(id = "sys-1", threadId = "t1", role = "system", text = "上下文已压缩"),
        )
        val staleLive = LiveStreamState(
            activeMessageId = "t1:hub-a:176",
            text = "stale replay",
        )

        val timeline = buildChatTimeline(dupMessages, liveStream = staleLive)
        val keys = timeline.map { it.stableKey }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(3, timeline.size)
        val turn = timeline[1] as ChatTimelineItem.AssistantTurn
        assertEquals("updated", turn.finalAnswerText)
        assertEquals(1, turn.steps.size)
        assertEquals("updated thought", turn.steps[0].thinking)
    }
}
