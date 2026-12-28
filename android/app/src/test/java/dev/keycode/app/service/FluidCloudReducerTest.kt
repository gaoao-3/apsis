package dev.keycode.app.service

import dev.keycode.app.data.LiveStreamState
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.TodoSummary
import dev.keycode.app.data.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidCloudReducerTest {

    private fun thread(
        id: String = "t1",
        title: String = "修复构建",
        status: String = "idle",
        engine: String = "agy",
        todoSummary: TodoSummary = TodoSummary(),
        pendingRequest: PendingUiRequest? = null,
        lastError: String? = null,
        latestAssistantPreview: String? = null,
    ) = ThreadSummary(
        id = id,
        title = title,
        cwd = "/tmp/repo",
        status = status,
        engine = engine,
        todoSummary = todoSummary,
        pendingRequest = pendingRequest,
        lastError = lastError,
        latestAssistantPreview = latestAssistantPreview,
        updatedAt = "2026-12-02T12:00:00Z",
    )

    @Test
    fun `running thread transitions to done and then expires`() {
        val reducer = FluidCloudReducer()
        val runningSnap = reducer.reduce(
            threads = listOf(
                thread(
                    status = "running",
                    todoSummary = TodoSummary(total = 3, completed = 1, activeSubject = "运行单元测试"),
                ),
            ),
            hostname = "hina-SER",
            nowMs = 1_000L,
        )
        assertNotNull(runningSnap)
        assertEquals(FluidCloudReducer.Kind.RUNNING, runningSnap!!.kind)
        assertEquals("1/3", runningSnap.shortChip)
        assertTrue(runningSnap.subtitle.contains("Todo 1/3"))

        val doneSnap = reducer.reduce(
            threads = listOf(
                thread(
                    status = "idle",
                    todoSummary = TodoSummary(total = 3, completed = 3),
                    latestAssistantPreview = "**全部测试已通过**",
                ),
            ),
            hostname = "hina-SER",
            nowMs = 5_000L,
        )
        assertNotNull(doneSnap)
        assertEquals(FluidCloudReducer.Kind.DONE, doneSnap!!.kind)
        assertEquals("3/3完", doneSnap.shortChip)
        assertTrue(doneSnap.subtitle.contains("全部测试已通过"))

        val expired = reducer.reduce(
            threads = listOf(thread(status = "idle")),
            hostname = "hina-SER",
            nowMs = 5_000L + FluidCloudReducer.DONE_KEEP_MS + 1_000L,
        )
        assertNull(expired)
    }

    @Test
    fun `waiting approval takes priority over running threads and produces concurrent slices`() {
        val reducer = FluidCloudReducer()
        val req = PendingUiRequest(
            id = "req-1",
            threadId = "t-wait",
            method = "confirm",
            title = "执行 rm -rf dist",
        )
        val snap = reducer.reduce(
            threads = listOf(
                thread(id = "t-run", title = "编译 Android", status = "running", engine = "pi"),
                thread(id = "t-wait", title = "清理构建", status = "waiting", engine = "agy", pendingRequest = req),
            ),
            hostname = "devbox",
            nowMs = 10_000L,
        )
        assertNotNull(snap)
        assertEquals(FluidCloudReducer.Kind.WAITING, snap!!.kind)
        assertEquals("1批·1跑", snap.shortChip)
        assertTrue(snap.isMultiSession)
        assertEquals(2, snap.concurrentThreads.size)
    }

    @Test
    fun `stripMarkdownSummary removes code fences links and formatting`() {
        val raw = "## 总结\n已完成 [PR](https://example.com) 并运行 `npm test`:\n```ts\nconsole.log(1)\n```\n**全部绿灯**"
        val stripped = FluidCloudMarkdown.stripMarkdownSummary(raw)
        assertEquals("总结 已完成 PR 并运行 npm test: 全部绿灯", stripped)
    }

    @Test
    fun `completed todos from previous turn are suppressed on new running turn`() {
        val reducer = FluidCloudReducer()
        val allDoneTodos = listOf(
            TodoItem(id = 1, subject = "旧步骤1", status = "completed"),
            TodoItem(id = 2, subject = "旧步骤2", status = "completed"),
        )
        val snap = reducer.reduce(
            threads = listOf(thread(status = "running", todoSummary = TodoSummary(total = 2, completed = 2))),
            hostname = "devbox",
            digestsById = mapOf("t1" to FluidThreadDigest(todoItems = allDoneTodos)),
            nowMs = 1_000L,
        )
        assertNotNull(snap)
        assertNull(snap!!.progressTotal)
        assertTrue(snap.todoItems.isEmpty())
    }

    @Test
    fun `suppresses done and error terminal cards when emitTerminalSnapshots is false`() {
        val reducer = FluidCloudReducer()
        val runningSnap = reducer.reduce(
            threads = listOf(thread(status = "running")),
            hostname = "hina-SER",
            emitTerminalSnapshots = false,
            nowMs = 1_000L,
        )
        assertNotNull(runningSnap)
        assertEquals(FluidCloudReducer.Kind.RUNNING, runningSnap!!.kind)

        // 任务完成后流体云直接退场，避免与 NotificationHelper 的完成通知双弹
        val afterDone = reducer.reduce(
            threads = listOf(thread(status = "idle", latestAssistantPreview = "已修复")),
            hostname = "hina-SER",
            emitTerminalSnapshots = false,
            nowMs = 3_000L,
        )
        assertNull(afterDone)
    }

    @Test
    fun `analyzes live tool calls thinking and replying phases for fluid cloud`() {
        val toolLive = LiveStreamState(
            toolCalls = listOf(
                ToolCallRecord(toolCallId = "1", toolName = "read_file", argsSummary = "/repo/FluidCloudLiveUpdates.kt", status = "done"),
                ToolCallRecord(toolCallId = "2", toolName = "edit_file", argsSummary = "/repo/android/FluidCloudLiveUpdates.kt", status = "running"),
            ),
        )
        val toolSummary = FluidCloudLiveAnalyzer.analyze(toolLive)
        assertEquals(FluidLivePhase.TOOL, toolSummary.phase)
        assertEquals("改代码", toolSummary.chip)
        assertEquals("编辑 · FluidCloudLiveUpdates.kt", toolSummary.actionText)
        assertEquals(2, toolSummary.toolTotal)
        assertEquals(1, toolSummary.toolCompleted)

        val reducer = FluidCloudReducer()
        val digest = FluidThreadDigest(
            livePhase = toolSummary.phase,
            liveChip = toolSummary.chip,
            liveActionText = toolSummary.actionText,
            liveToolTotal = toolSummary.toolTotal,
            liveToolCompleted = toolSummary.toolCompleted,
        )
        val snap = reducer.reduce(
            threads = listOf(thread(status = "running")),
            hostname = "hina-SER",
            digestsById = mapOf("t1" to digest),
            nowMs = 5_000L,
        )
        assertNotNull(snap)
        assertEquals("改代码", snap!!.shortChip)
        assertTrue(snap.subtitle.contains("编辑 · FluidCloudLiveUpdates.kt"))
        assertEquals(FluidLivePhase.TOOL, snap.livePhase)
        assertEquals(1, snap.liveToolCompleted)
        assertEquals(2, snap.liveToolTotal)

        val thinkSummary = FluidCloudLiveAnalyzer.analyze(
            LiveStreamState(thinking = "第一行\n分析通知事件日志与双入队问题"),
        )
        assertEquals(FluidLivePhase.THINKING, thinkSummary.phase)
        assertEquals("思考中", thinkSummary.chip)
        assertTrue(thinkSummary.actionText!!.contains("分析通知事件日志"))

        val replySummary = FluidCloudLiveAnalyzer.analyze(
            LiveStreamState(text = "**已完成流体云优化**"),
        )
        assertEquals(FluidLivePhase.REPLYING, replySummary.phase)
        assertEquals("回复中", replySummary.chip)
        assertEquals("已完成流体云优化", replySummary.replyPreview)
    }

    @Test
    fun `waiting snapshot includes approval command details in subtitle`() {
        val reducer = FluidCloudReducer()
        val req = PendingUiRequest(
            id = "req-2",
            threadId = "t1",
            method = "confirm",
            title = "执行宿主机命令",
            message = "adb install -r app-release.apk",
        )
        val snap = reducer.reduce(
            threads = listOf(thread(status = "waiting", pendingRequest = req)),
            hostname = "hina-SER",
            nowMs = 2_000L,
        )
        assertNotNull(snap)
        assertEquals(FluidCloudReducer.Kind.WAITING, snap!!.kind)
        assertTrue(snap.subtitle.contains("执行宿主机命令"))
        assertTrue(snap.subtitle.contains("adb install -r app-release.apk"))
    }

    @Test
    fun `handles native skipped and failed todo statuses in fluid cloud`() {
        val reducer = FluidCloudReducer()
        val mixedDoneAndSkipped = listOf(
            TodoItem(id = 1, subject = "步骤1", status = "completed"),
            TodoItem(id = 2, subject = "可选步骤", status = "skipped"),
        )
        // 旧回合的 completed+skipped 视作已全部收尾，在新回合开始时被抑制
        val suppressedSnap = reducer.reduce(
            threads = listOf(thread(status = "running", todoSummary = TodoSummary(total = 2, completed = 1, skipped = 1))),
            hostname = "devbox",
            digestsById = mapOf("t1" to FluidThreadDigest(todoItems = mixedDoneAndSkipped)),
            nowMs = 1_000L,
        )
        assertNotNull(suppressedSnap)
        assertNull(suppressedSnap!!.progressTotal)
        assertTrue(suppressedSnap.todoItems.isEmpty())

        // 存在 failed 步骤时不能算全部完成，结束卡片提示失败项数
        val failedReducer = FluidCloudReducer()
        val failedTodos = listOf(
            TodoItem(id = 1, subject = "步骤1", status = "completed"),
            TodoItem(id = 2, subject = "部署", status = "failed"),
        )
        val runningFailed = failedReducer.reduce(
            threads = listOf(thread(status = "running", todoSummary = TodoSummary(total = 2, completed = 1, failed = 1))),
            hostname = "devbox",
            digestsById = mapOf("t1" to FluidThreadDigest(todoItems = failedTodos)),
            nowMs = 2_000L,
        )
        assertNotNull(runningFailed)
        assertEquals(2, runningFailed!!.progressTotal)
        assertEquals(1, runningFailed.progressDone)

        val doneWithFailure = failedReducer.reduce(
            threads = listOf(thread(status = "idle", todoSummary = TodoSummary(total = 2, completed = 1, failed = 1))),
            hostname = "devbox",
            digestsById = mapOf("t1" to FluidThreadDigest(todoItems = failedTodos)),
            nowMs = 4_000L,
        )
        assertNotNull(doneWithFailure)
        assertEquals("1失败", doneWithFailure!!.shortChip)
        assertTrue(doneWithFailure.subtitle.contains("1 项步骤失败"))
    }
}
