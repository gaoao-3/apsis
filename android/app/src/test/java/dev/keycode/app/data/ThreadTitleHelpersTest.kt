package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadTitleHelpersTest {

    @Test
    fun isPlaceholderThreadTitleMatchesBuiltinsCaseInsensitively() {
        assertTrue(isPlaceholderThreadTitle(null))
        assertTrue(isPlaceholderThreadTitle(""))
        assertTrue(isPlaceholderThreadTitle("  新会话 "))
        assertTrue(isPlaceholderThreadTitle("未命名会话"))
        assertTrue(isPlaceholderThreadTitle("新对话"))
        assertTrue(isPlaceholderThreadTitle("New Chat"))
        assertTrue(isPlaceholderThreadTitle("UNTITLED"))
        assertFalse(isPlaceholderThreadTitle("修复登录刷新死循环"))
    }

    @Test
    fun resolveChatTopBarTitleDisplayPrefersMeaningfulThreadTitle() {
        val named = resolveChatTopBarTitleDisplay(
            threadTitle = "排查 Worktree 合并冲突",
            modelLabel = "Gemini 2.5 Pro",
            fallbackEngineLabel = "Pi Coding Agent",
        )
        assertEquals("排查 Worktree 合并冲突", named.primaryTitle)
        assertEquals("Gemini 2.5 Pro", named.secondaryModelTag)

        val placeholder = resolveChatTopBarTitleDisplay(
            threadTitle = "新会话",
            modelLabel = "Claude 4 Sonnet",
            fallbackEngineLabel = "Pi Coding Agent",
        )
        assertEquals("Claude 4 Sonnet", placeholder.primaryTitle)
        assertNull(placeholder.secondaryModelTag)

        val placeholderFallback = resolveChatTopBarTitleDisplay(
            threadTitle = "未命名会话",
            modelLabel = null,
            fallbackEngineLabel = "Pi Coding Agent",
        )
        assertEquals("Pi Coding Agent", placeholderFallback.primaryTitle)
        assertNull(placeholderFallback.secondaryModelTag)

        val duplicate = resolveChatTopBarTitleDisplay(
            threadTitle = "GPT-4o mini",
            modelLabel = "GPT-4o mini",
            fallbackEngineLabel = "Pi Coding Agent",
        )
        assertEquals("GPT-4o mini", duplicate.primaryTitle)
        assertNull(duplicate.secondaryModelTag)
    }

    @Test
    fun groupTitleCandidatesByAgentAndMatchSelectedChannel() {
        val direct = ThreadTitleCandidateModel(
            provider = "mock-fast",
            modelId = "gemini-2.5-flash",
            name = "Gemini 2.5 Flash",
            source = "pi-provider",
            channelId = "pi",
            agentLabel = "直连 API",
            recommended = true,
        )
        val agy = ThreadTitleCandidateModel(
            provider = "agy",
            modelId = "gemini-2.5-flash",
            name = "Gemini 2.5 Flash (Agy)",
            source = "agy",
            channelId = "agy",
            agentLabel = "Antigravity",
        )
        val claudeTeam = ThreadTitleCandidateModel(
            provider = "claude-cli",
            modelId = "claude-haiku-4-5",
            name = "Claude Haiku 4.5",
            source = "claude-cli",
            channelId = "claude-team",
            agentLabel = "Claude 团队版",
        )
        val claudeDefault = ThreadTitleCandidateModel(
            provider = "claude-cli",
            modelId = "claude-haiku-4-5",
            name = "Claude Haiku 4.5",
            source = "claude-cli",
            channelId = "claude",
            agentLabel = "Claude Code",
        )

        val candidates = listOf(direct, agy, claudeDefault, claudeTeam)
        val groups = groupTitleCandidatesByAgent(candidates)
        assertEquals(listOf("直连 API", "Antigravity", "Claude Code", "Claude 团队版"), groups.map { it.label })

        val teamSettings = ThreadTitleNamingSettings(
            mode = "model",
            channelId = "claude-team",
            provider = "claude-cli",
            modelId = "claude-haiku-4-5",
        )
        assertFalse(matchesSelectedTitleCandidate(teamSettings, claudeDefault))
        assertTrue(matchesSelectedTitleCandidate(teamSettings, claudeTeam))
        assertEquals(
            "Claude Haiku 4.5 · Claude 团队版",
            formatSelectedTitleModelSummary(teamSettings, candidates),
        )
        assertEquals(
            "自动选择（优先轻量模型）",
            formatSelectedTitleModelSummary(ThreadTitleNamingSettings(), candidates),
        )
    }
}
