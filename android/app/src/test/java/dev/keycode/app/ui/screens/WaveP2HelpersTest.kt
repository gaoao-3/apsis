package dev.keycode.app.ui.screens

import dev.keycode.app.data.GitHubPrChecksSummary
import dev.keycode.app.data.GitHubRepoMeta
import dev.keycode.app.data.HubSideQuestionItem
import dev.keycode.app.data.PullRequestDetailPr
import dev.keycode.app.data.PullRequestFilesDetailResponse
import dev.keycode.app.data.PullRequestInboxItem
import dev.keycode.app.data.ThreadPrBadge
import dev.keycode.app.data.UsageDailyStat
import dev.keycode.app.data.UsageModelStat
import dev.keycode.app.data.UsageResponse
import dev.keycode.app.ui.components.ChatCompanionKind
import dev.keycode.app.ui.components.ChatCompanionTone
import dev.keycode.app.ui.components.SubagentCapsuleEntry
import dev.keycode.app.ui.components.ThreadRowMetaSlot
import dev.keycode.app.ui.components.buildChatCompanionItems
import dev.keycode.app.ui.components.hasThreadRowMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP2HelpersTest {
    @Test
    fun `computeUsagePeriodRecap summarizes peak day top model and cache savings`() {
        val daily = listOf(
            UsageDailyStat(date = "2026-12-25", cost = 1.5, total = 500_000L),
            UsageDailyStat(date = "2026-12-26", cost = 6.25, total = 2_400_000L),
        )
        val stats = UsageResponse(
            rangeDays = 7,
            totalProcessed = 2_900_000L,
            totalCostUsd = 7.75,
            cacheSavedUsd = 3.12,
            overallCacheHitRate = 0.72,
            activeDays = 2,
            avgDailyTokens = 1_450_000L,
            daily = daily,
            models = listOf(
                UsageModelStat(modelId = "claude-opus-4-5", costUsd = 6.0, totalTokens = 2_000_000L, percentage = 77.4),
                UsageModelStat(modelId = "gemini-3-flash", costUsd = 1.75, totalTokens = 900_000L, percentage = 22.6),
            ),
        )

        val recap = computeUsagePeriodRecap(stats, daily, rangeLabel = "7天", isCostMode = true)
        assertNotNull(recap)
        assertEquals(2, recap!!.activeDays)
        assertEquals("12-26", recap.peakLabel)
        assertEquals("claude opus 4 5", recap.topModelName)
        assertEquals(77, recap.topModelSharePercent)
        assertEquals(72, recap.cacheHitRatePercent)
        val share = formatUsageRecapShareText(recap)
        assertTrue(share.contains("7天用量回顾"))
        assertTrue(share.contains("72%"))

        val emptyRecap = computeUsagePeriodRecap(UsageResponse(), emptyList(), "7天", true)
        assertNull(emptyRecap)
    }

    @Test
    fun `WorkspaceInspectorTab parses route keys cleanly`() {
        assertEquals(WorkspaceInspectorTab.FILES, WorkspaceInspectorTab.fromKey("files"))
        assertEquals(WorkspaceInspectorTab.GIT, WorkspaceInspectorTab.fromKey("changes"))
        assertEquals(WorkspaceInspectorTab.GIT, WorkspaceInspectorTab.fromKey("worktrees"))
        assertEquals(WorkspaceInspectorTab.TERMINAL, WorkspaceInspectorTab.fromKey("pty"))
        assertEquals(WorkspaceInspectorTab.FILES, WorkspaceInspectorTab.fromKey(null))
    }

    @Test
    fun `buildChatCompanionItems prioritizes errors and running items and hides idle completed`() {
        val subs = listOf(
            SubagentCapsuleEntry(childId = "s-done", label = "Done helper", status = "completed"),
            SubagentCapsuleEntry(childId = "s-run", label = "Researcher", status = "running", stepCount = 5),
            SubagentCapsuleEntry(childId = "s-err", label = "Builder", status = "error"),
        )
        val sides = listOf(
            HubSideQuestionItem(sideId = "side-1", title = "Check API", status = "running", messageCount = 1),
        )

        val idleItems = buildChatCompanionItems(subs, sides, isThreadBusy = false)
        assertEquals(3, idleItems.size)
        assertEquals("s-err", idleItems[0].id)
        assertEquals(ChatCompanionTone.ATTENTION, idleItems[0].tone)
        assertEquals("s-run", idleItems[1].id)
        assertEquals("运行 · 5步", idleItems[1].statusBadge)
        assertEquals(ChatCompanionKind.SIDE_QUESTION, idleItems[2].kind)

        val allDoneIdle = buildChatCompanionItems(
            subagents = listOf(SubagentCapsuleEntry(childId = "s-done", label = "Done", status = "completed")),
            sideQuestions = emptyList(),
            isThreadBusy = false,
        )
        assertTrue(allDoneIdle.isEmpty())
    }

    @Test
    fun `filterPullRequestInboxItems and ThreadRowMetaSlot PR slot work accurately`() {
        val pr1 = PullRequestInboxItem(
            projectId = "p1",
            projectName = "keycode",
            repo = "hina/keycode",
            number = 42,
            title = "Wave P2 PR inbox",
            state = "OPEN",
            isDraft = false,
            headRefName = "feat/p2",
            checks = GitHubPrChecksSummary(pass = 1, fail = 1, pending = 0, state = "failure"),
        )
        val pr2 = PullRequestInboxItem(
            projectId = "p2",
            projectName = "t3code",
            repo = "hina/t3code",
            number = 18,
            title = "Draft experiment",
            state = "OPEN",
            isDraft = true,
            headRefName = "wip/exp",
            checks = GitHubPrChecksSummary(pass = 2, fail = 0, pending = 0, state = "success"),
        )

        assertEquals(listOf(pr1), filterPullRequestInboxItems(listOf(pr1, pr2), null, PullRequestQuickFilter.CI_FAILED, ""))
        assertEquals(listOf(pr2), filterPullRequestInboxItems(listOf(pr1, pr2), null, PullRequestQuickFilter.DRAFT, ""))
        assertEquals(listOf(pr1), filterPullRequestInboxItems(listOf(pr1, pr2), "p1", PullRequestQuickFilter.ALL, "#42"))

        val prompt = buildPrAgentFixPrompt(
            PullRequestFilesDetailResponse(
                projectId = "p1",
                repo = GitHubRepoMeta(nameWithOwner = "hina/keycode"),
                pr = PullRequestDetailPr(number = 42, title = "Wave P2", headRefName = "feat/p2", baseRefName = "main"),
            ),
            listOf("daemon/src/db.ts" to "补充边界测试"),
        )
        assertTrue(prompt.contains("PR #42"))
        assertTrue(prompt.contains("[daemon/src/db.ts] 补充边界测试"))

        val badge = ThreadPrBadge(number = 42, state = "OPEN", checksState = "success")
        assertTrue(
            hasThreadRowMeta(
                branch = null,
                worktreePath = null,
                todoTotal = 0,
                contextPercent = 0.0,
                prBadge = badge,
                visibleSlots = setOf(ThreadRowMetaSlot.PR.key),
            ),
        )
        assertFalse(
            hasThreadRowMeta(
                branch = null,
                worktreePath = null,
                todoTotal = 0,
                contextPercent = 0.0,
                prBadge = badge,
                visibleSlots = emptySet(),
            ),
        )
    }
}
