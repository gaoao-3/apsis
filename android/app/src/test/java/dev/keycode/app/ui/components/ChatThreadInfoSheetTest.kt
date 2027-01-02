package dev.keycode.app.ui.components

import dev.keycode.app.data.ThreadSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatThreadInfoSheetTest {

    @Test
    fun `resolveThreadInfoPrimaryPath prefers worktreePath over cwd`() {
        val worktreeThread = ThreadSummary(
            id = "t-1",
            title = "Swarm 兼容",
            cwd = "/home/hina/projects/keycode",
            worktreePath = "/home/hina/.keycode/worktrees/keycode-3af7441f",
            branch = "kc/wt-77f4",
        )
        assertEquals(
            "/home/hina/.keycode/worktrees/keycode-3af7441f",
            resolveThreadInfoPrimaryPath(worktreeThread),
        )

        val localThread = worktreeThread.copy(worktreePath = "  ")
        assertEquals("/home/hina/projects/keycode", resolveThreadInfoPrimaryPath(localThread))
    }

    @Test
    fun `resolveThreadInfoEngineLabel, thinking label, status meta, session id and stats line format cleanly`() {
        val hubThread = ThreadSummary(
            id = "t-hub",
            title = "启动",
            cwd = "/repo",
            channelId = "agy-hub",
            engine = "agy",
            agySessionId = "agy-sess-123",
            status = "running",
            thinkingLevel = "xhigh",
            contextPercent = 56.4,
            cacheHitRate = 98.7,
        )
        assertEquals("Antigravity Hub", resolveThreadInfoEngineLabel(hubThread, "agy"))
        assertEquals("极高", resolveThreadInfoThinkingLabel(hubThread.thinkingLevel))
        assertEquals(ThreadInfoStatusMeta("运行中", "running"), resolveThreadInfoStatusMeta(hubThread))
        assertEquals("agy-sess-123", resolveThreadInfoSessionId(hubThread))
        assertEquals("14 条消息 · 上下文 56% · 缓存 99%", formatThreadInfoStatsLine(14, hubThread.contextPercent, hubThread.cacheHitRate))

        val archivedThread = hubThread.copy(
            channelId = "pi",
            engine = "pi",
            agySessionId = null,
            status = "idle",
            archivedAt = "2027-01-01T00:00:00Z",
            thinkingLevel = "off",
        )
        assertEquals("Pi Coding Agent", resolveThreadInfoEngineLabel(archivedThread, "pi"))
        assertEquals("关闭", resolveThreadInfoThinkingLabel(archivedThread.thinkingLevel))
        assertEquals(ThreadInfoStatusMeta("已归档", "archived"), resolveThreadInfoStatusMeta(archivedThread))
        assertEquals("t-hub", resolveThreadInfoSessionId(archivedThread))
        assertEquals("3 条消息", formatThreadInfoStatsLine(3, 0.0, 0.0))
    }
}
