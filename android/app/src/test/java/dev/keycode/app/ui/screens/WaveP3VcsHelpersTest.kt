package dev.keycode.app.ui.screens

import dev.keycode.app.data.GitHubRepoMeta
import dev.keycode.app.data.IssueCommentItem
import dev.keycode.app.data.IssueDetailItem
import dev.keycode.app.data.IssueDetailResponse
import dev.keycode.app.data.IssueInboxItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP3VcsHelpersTest {
    @Test
    fun `formatVcsProviderLabel and formatPrRefNumber distinguish GitHub GitLab Forgejo`() {
        assertEquals("GitHub", formatVcsProviderLabel("github"))
        assertEquals("GitLab", formatVcsProviderLabel("gitlab"))
        assertEquals("Forgejo", formatVcsProviderLabel("forgejo"))
        assertEquals("!12", formatPrRefNumber("gitlab", 12))
        assertEquals("#42", formatPrRefNumber("github", 42))
        assertEquals("#7", formatPrRefNumber("forgejo", 7))
    }

    @Test
    fun `filterIssueInboxItems filters by project provider label and keyword`() {
        val i1 = IssueInboxItem(
            provider = "github",
            projectId = "p1",
            projectName = "keycode",
            repo = "hina/keycode",
            number = 101,
            title = "Crash on dark theme switch",
            labels = listOf("bug", "android"),
            author = "hina",
        )
        val i2 = IssueInboxItem(
            provider = "gitlab",
            projectId = "p2",
            projectName = "portal",
            repo = "team/portal",
            number = 55,
            title = "Add Forgejo OAuth docs",
            labels = listOf("docs"),
            author = "alice",
        )
        assertEquals(listOf(i1), filterIssueInboxItems(listOf(i1, i2), "p1", null, ""))
        assertEquals(listOf(i2), filterIssueInboxItems(listOf(i1, i2), null, "gitlab", ""))
        assertEquals(listOf(i1), filterIssueInboxItems(listOf(i1, i2), null, null, "#101"))
        assertEquals(listOf(i2), filterIssueInboxItems(listOf(i1, i2), null, null, "forgejo"))
    }

    @Test
    fun `buildIssueWorktreeBranchName sanitizes titles safely`() {
        assertEquals(
            "fix/issue-42-dark-mode-crash",
            buildIssueWorktreeBranchName(42, "Dark Mode: Crash on Pixel 9 Pro?!"),
        )
        assertEquals(
            "fix/issue-9",
            buildIssueWorktreeBranchName(9, "修复中文标题无法解析的问题"),
        )
    }

    @Test
    fun `buildIssueAgentFixPrompt includes full context and recent comments`() {
        val detail = IssueDetailResponse(
            provider = "gitlab",
            projectId = "p2",
            projectName = "portal",
            repo = GitHubRepoMeta(nameWithOwner = "team/portal", url = "https://gitlab.example.com/team/portal"),
            issue = IssueDetailItem(
                number = 55,
                title = "Fix token refresh race",
                url = "https://gitlab.example.com/team/portal/-/issues/55",
                body = "Two concurrent requests trigger 401.",
                labels = listOf("bug", "auth"),
            ),
            comments = listOf(
                IssueCommentItem(id = "1", author = "alice", body = "Repro on v2.1"),
            ),
        )
        val prompt = buildIssueAgentFixPrompt(detail)
        assertTrue(prompt.contains("GitLab"))
        assertTrue(prompt.contains("team/portal #55"))
        assertTrue(prompt.contains("Two concurrent requests trigger 401."))
        assertTrue(prompt.contains("alice: Repro on v2.1"))
    }
}
