package dev.keycode.app.ui.components

import dev.keycode.app.data.HubDuplicateSkillWarning
import dev.keycode.app.data.HubFeedPost
import dev.keycode.app.data.HubFeedPostAction
import dev.keycode.app.data.HubPermissionGrantsConfig
import dev.keycode.app.data.HubTokenBaseAudit
import dev.keycode.app.data.HubTokenBaseChildItem
import dev.keycode.app.data.HubTokenBaseGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubMilestone4HelpersTest {

    @Test
    fun `computeTokenBaseSummary computes segments, usage percentage, and duplicate waste`() {
        val audit = HubTokenBaseAudit(
            hubConnected = true,
            customizationBudget = 20_000,
            remainingBudget = 12_000,
            usedBudget = 8_000,
            groups = listOf(
                HubTokenBaseGroup(
                    name = "skills",
                    type = "TOKEN_TYPE_SKILLS",
                    numTokens = 5_000,
                    items = listOf(
                        HubTokenBaseChildItem("android-cli", 1_500),
                        HubTokenBaseChildItem("android-cli", 1_200),
                    ),
                ),
                HubTokenBaseGroup(
                    name = "rules",
                    type = "TOKEN_TYPE_RULES",
                    numTokens = 3_000,
                ),
            ),
            duplicateSkills = listOf(
                HubDuplicateSkillWarning("android-cli", count = 2, totalTokens = 2_700, wastedTokens = 1_200),
            ),
        )

        val summary = computeTokenBaseSummary(audit)
        assertEquals(8_000, summary.usedBudget)
        assertEquals(40f, summary.usagePercent, 0.01f)
        assertEquals(1_200, summary.totalDuplicateWastedTokens)
        assertEquals(2, summary.segments.size)
        assertEquals("技能", summary.segments[0].label)
        assertEquals("规则", summary.segments[1].label)
    }

    @Test
    fun `mergeHubFeedNextStepSuggestions prioritizes Hub send actions and deduplicates`() {
        val post = HubFeedPost(
            threadId = "t1",
            cascadeId = "c1",
            headline = "Finished tests",
            actions = listOf(
                HubFeedPostAction("a1", "运行回归测试", "请运行全部回归测试", "send"),
                HubFeedPostAction("a2", "Mark done", "", "done"),
                HubFeedPostAction("a3", "提交代码", "提交当前改动到 git", "send"),
            ),
        )
        val fallback = listOf(
            NextStepSuggestion("运行回归测试", "dup", NextStepIconKind.TEST),
            NextStepSuggestion("检查性能", "检查性能", NextStepIconKind.FOLLOW_UP),
            NextStepSuggestion("额外建议", "extra", NextStepIconKind.FOLLOW_UP),
        )

        val merged = mergeHubFeedNextStepSuggestions(post, fallback, maxCount = 3)
        assertEquals(3, merged.size)
        assertEquals("运行回归测试", merged[0].label)
        assertEquals(NextStepIconKind.TEST, merged[0].iconKind)
        assertTrue(merged[0].isFromModel)
        assertEquals("提交代码", merged[1].label)
        assertEquals(NextStepIconKind.GIT, merged[1].iconKind)
        assertEquals("检查性能", merged[2].label)
    }

    @Test
    fun `mergeHubFeedNextStepSuggestions prefers explicit model apsis-next suggestions over Hub FeedPost actions`() {
        val post = HubFeedPost(
            threadId = "t1",
            cascadeId = "c1",
            headline = "Finished optimization",
            actions = listOf(
                HubFeedPostAction("a1", "Show the detailed performance comparison report", "Show report", "send"),
            ),
        )
        val explicit = listOf(
            NextStepSuggestion("把优化整理并提交 commit", "把优化整理并提交 commit", NextStepIconKind.GIT, isFromModel = true),
            NextStepSuggestion("继续排查冷切尖刺", "继续排查冷切尖刺", NextStepIconKind.MODEL_HINT, isFromModel = true),
        )

        val merged = mergeHubFeedNextStepSuggestions(post, explicit, maxCount = 3)
        assertEquals(3, merged.size)
        assertEquals("把优化整理并提交 commit", merged[0].label)
        assertEquals("继续排查冷切尖刺", merged[1].label)
        assertEquals("Show the detailed performanc", merged[2].label)
    }

    @Test
    fun `add and remove permission grant rules move across buckets cleanly`() {
        val initial = HubPermissionGrantsConfig(allow = listOf("Bash(git status)"))
        val moved = addPermissionGrantRule(initial, "deny", "Bash(git status)")
        assertEquals(emptyList<String>(), moved.allow)
        assertEquals(listOf("Bash(git status)"), moved.deny)

        val removed = removePermissionGrantRule(moved, "deny", "Bash(git status)")
        assertEquals(emptyList<String>(), removed.deny)
    }

    @Test
    fun `formatCompactTokenCount formats small and large token counts`() {
        assertEquals("450", formatCompactTokenCount(450))
        assertEquals("1.5K", formatCompactTokenCount(1_500))
        assertEquals("20.0K", formatCompactTokenCount(20_000))
    }
}
