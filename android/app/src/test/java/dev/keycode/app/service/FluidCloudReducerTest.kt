package dev.keycode.app.service

import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.TodoSummary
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
        assertEquals("1/3 运行", runningSnap.shortChip)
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
}
