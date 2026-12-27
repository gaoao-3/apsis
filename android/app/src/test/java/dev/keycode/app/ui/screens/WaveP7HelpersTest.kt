package dev.keycode.app.ui.screens

import dev.keycode.app.data.GitCommitSummary
import dev.keycode.app.data.GitDiffFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP7HelpersTest {
    @Test
    fun `filterGitCommits matches hash subject body author and refs case insensitively`() {
        val commits = listOf(
            GitCommitSummary(
                hash = "42af3c901234567890",
                shortHash = "42af3c9",
                subject = "feat(wave-p6): add project management deep links",
                body = "Includes PR file filters",
                authorName = "Hina",
                refs = listOf("HEAD -> kc/wt-689e", "main"),
            ),
            GitCommitSummary(
                hash = "eac1be498765432100",
                shortHash = "eac1be4",
                subject = "feat(wave-p5): add repo clone and PR comments",
                body = "",
                authorName = "Bot CI",
                refs = listOf("tag: v0.9.90"),
            ),
        )

        assertEquals(2, filterGitCommits(commits, "").size)
        assertEquals(listOf("42af3c9"), filterGitCommits(commits, "42AF3").map { it.shortHash })
        assertEquals(listOf("42af3c9"), filterGitCommits(commits, "file filters").map { it.shortHash })
        assertEquals(listOf("eac1be4"), filterGitCommits(commits, "v0.9.90").map { it.shortHash })
        assertEquals(listOf("eac1be4"), filterGitCommits(commits, "bot ci").map { it.shortHash })
        assertTrue(filterGitCommits(commits, "nonexistent").isEmpty())
    }

    @Test
    fun `buildCommitAgentReviewPrompt summarizes commit metadata and changed files`() {
        val commit = GitCommitSummary(
            hash = "42af3c901234567890",
            shortHash = "42af3c9",
            subject = "fix: prevent stale cache on project rename",
            authorName = "Hina",
        )
        val files = listOf(
            GitDiffFile(path = "daemon/src/routes.ts", insertions = 12, deletions = 2),
            GitDiffFile(path = "daemon/src/db.ts", insertions = 20, deletions = 0),
        )

        val prompt = buildCommitAgentReviewPrompt(commit, files)
        assertTrue(prompt.contains("42af3c9"))
        assertTrue(prompt.contains("fix: prevent stale cache on project rename"))
        assertTrue(prompt.contains("daemon/src/routes.ts"))
        assertTrue(prompt.contains("+12/-2"))
    }

    @Test
    fun `parseIssueLabelsInput splits mixed delimiters deduplicates case insensitively and caps at 8`() {
        assertTrue(parseIssueLabelsInput("   ").isEmpty())
        assertEquals(
            listOf("bug", "mobile", "UX", "P1"),
            parseIssueLabelsInput("bug, mobile，BUG; UX；P1, "),
        )
        val ten = (1..10).joinToString(",") { "label-$it" }
        assertEquals(8, parseIssueLabelsInput(ten).size)
    }
}
