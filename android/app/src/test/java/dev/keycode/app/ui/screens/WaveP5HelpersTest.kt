package dev.keycode.app.ui.screens

import dev.keycode.app.data.GitHubRepoMeta
import dev.keycode.app.data.PullRequestDetailPr
import dev.keycode.app.data.PullRequestFilesDetailResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP5HelpersTest {
    @Test
    fun `previewNormalizedCloneTarget normalizes shorthand, Forgejo README anchors, GitLab subgroups, and blocks unsafe input`() {
        assertEquals(
            "https://github.com/pingdotgg/t3code.git" to "t3code",
            previewNormalizedCloneTarget("pingdotgg/t3code"),
        )
        assertEquals(
            "https://codeberg.org/hina/demo.git" to "demo",
            previewNormalizedCloneTarget("https://codeberg.org/hina/demo/src/branch/main/README.md#heading"),
        )
        assertEquals(
            "https://gitlab.example.com/org/sub/portal.git" to "portal",
            previewNormalizedCloneTarget("https://gitlab.example.com/org/sub/portal/-/merge_requests/19#note_1"),
        )
        assertEquals(
            "git@github.com:gaoao-3/apsis.git" to "apsis",
            previewNormalizedCloneTarget("git@github.com:gaoao-3/apsis.git"),
        )
        assertNull(previewNormalizedCloneTarget("--upload-pack=evil"))
        assertNull(previewNormalizedCloneTarget("file:///etc/passwd"))
    }

    @Test
    fun `buildPrReviewCommentMarkdown formats numbered file notes with platform ref`() {
        val detail = PullRequestFilesDetailResponse(
            provider = "gitlab",
            projectId = "p1",
            projectName = "portal",
            repo = GitHubRepoMeta(nameWithOwner = "team/portal"),
            pr = PullRequestDetailPr(number = 19, title = "Fix auth"),
        )
        val md = buildPrReviewCommentMarkdown(
            detail = detail,
            notes = listOf(
                "src/auth.ts" to "Need null check",
                "src/api.ts" to "Retry 401 once",
            ),
        )
        assertTrue(md.contains("!19"))
        assertTrue(md.contains("1. **`src/auth.ts`**：Need null check"))
        assertTrue(md.contains("2. **`src/api.ts`**：Retry 401 once"))
        assertEquals("", buildPrReviewCommentMarkdown(detail, emptyList()))
    }

    @Test
    fun `computeActivityInboxBadgeCount sums non-negative attention and offline outbox counts`() {
        assertEquals(5, computeActivityInboxBadgeCount(attentionCount = 3, offlineOutboxCount = 2))
        assertEquals(0, computeActivityInboxBadgeCount(attentionCount = -1, offlineOutboxCount = 0))
    }
}
