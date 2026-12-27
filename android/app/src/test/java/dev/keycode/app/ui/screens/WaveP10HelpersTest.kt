package dev.keycode.app.ui.screens

import dev.keycode.app.data.PullRequestReviewFileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP10HelpersTest {

    @Test
    fun validateWorkspaceEntryName_and_joinWorkspacePath_guardUnsafeSegments() {
        assertNull(validateWorkspaceEntryName(""))
        assertNull(validateWorkspaceEntryName("   /  "))
        assertNull(validateWorkspaceEntryName("../secret.txt"))
        assertNull(validateWorkspaceEntryName(".git/hooks/pre-commit"))
        assertNull(validateWorkspaceEntryName("foo/./bar"))

        assertEquals("notes.md", validateWorkspaceEntryName("  /notes.md/ "))
        assertEquals("docs/api/spec.md", validateWorkspaceEntryName("docs\\api\\spec.md"))

        assertEquals("notes.md", joinWorkspacePath("", "notes.md"))
        assertEquals("daemon/src/demo.ts", joinWorkspacePath("daemon/src", "demo.ts"))
        assertEquals("daemon/src/demo.ts", joinWorkspacePath("/daemon/src/", "/demo.ts/"))
    }

    @Test
    fun sanitizeVcsMarkdownForDisplay_cleansBotHtmlWhilePreservingCodeBlocks() {
        val raw = """
            <!-- coderabbit auto-generated -->
            <a href="https://app.coderabbit.ai/badge"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img/dark.svg"><img src="https://img/light.svg" alt="Explain"></picture></a>
            <details>
            <summary>&nbsp;&nbsp;<sub><picture><img width="16" alt="Minor" src="https://img/minor.svg"></picture></sub> · 2 Findings</summary>
            <dl><dd>
            <ol>
            <li><a href="https://example.com/file#L10">HybridMenu.kt</a> &amp; <code>resetKey</code> should dismiss menu.<br/>Keep <b>focus</b> clean.</li>
            </ol>
            </dd></dl>
            </details>
            Keep inline `<div>literal</div>` intact.
            ```html
            <details><summary>Raw Code</summary></details>
            ```
        """.trimIndent()

        val cleaned = sanitizeVcsMarkdownForDisplay(raw)

        // Raw HTML wrapper noise stripped
        assertFalse("Expected <picture> removed: $cleaned", cleaned.contains("<picture"))
        assertFalse("Expected <details> removed: $cleaned", cleaned.contains("<dl>"))
        assertFalse("Expected comment removed: $cleaned", cleaned.contains("auto-generated"))

        // Semantic content converted cleanly to Markdown
        assertTrue("Expected summary heading: $cleaned", cleaned.contains("> **▾ · 2 Findings**"))
        assertTrue("Expected markdown link: $cleaned", cleaned.contains("[HybridMenu.kt](https://example.com/file#L10)"))
        assertTrue("Expected decoded ampersand & inline code: $cleaned", cleaned.contains("& `resetKey`"))
        assertTrue("Expected bold conversion: $cleaned", cleaned.contains("**focus**"))

        // Inline and fenced code preserved verbatim
        assertTrue("Expected inline code preserved: $cleaned", cleaned.contains("`<div>literal</div>`"))
        assertTrue(
            "Expected fenced HTML preserved: $cleaned",
            cleaned.contains("<details><summary>Raw Code</summary></details>"),
        )
    }

    @Test
    fun filterPrReviewFiles_supportsPathQueryCombinedWithStatusFilter() {
        val files = listOf(
            PullRequestReviewFileItem(path = "android/app/PullRequestsScreen.kt", viewed = false),
            PullRequestReviewFileItem(path = "android/app/GitScreen.kt", viewed = true),
            PullRequestReviewFileItem(path = "daemon/src/routes.ts", viewed = false, staleSinceViewed = true),
        )

        assertEquals(
            listOf("android/app/PullRequestsScreen.kt", "android/app/GitScreen.kt"),
            filterPrReviewFiles(files, PrReviewFileFilter.ALL, "android/").map { it.path },
        )
        assertEquals(
            listOf("android/app/PullRequestsScreen.kt"),
            filterPrReviewFiles(files, PrReviewFileFilter.UNVIEWED, "screen").map { it.path },
        )
        assertEquals(
            listOf("daemon/src/routes.ts"),
            filterPrReviewFiles(files, PrReviewFileFilter.STALE, "ROUTES").map { it.path },
        )
    }
}
