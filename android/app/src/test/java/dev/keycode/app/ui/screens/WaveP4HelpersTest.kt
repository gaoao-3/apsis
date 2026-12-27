package dev.keycode.app.ui.screens

import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.computeUnseenCompletedThreads
import dev.keycode.app.data.normalizeThreadDraftsMap
import dev.keycode.app.ui.components.formatVcsCiHeaderLabel
import dev.keycode.app.ui.components.formatVcsCreatePrLabel
import dev.keycode.app.ui.components.formatVcsPrSectionLabel
import dev.keycode.app.ui.components.normalizeQueuedEditMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP4HelpersTest {
    @Test
    fun `normalizeThreadDraftsMap strips blanks enforces length cap and keeps newest entries`() {
        val raw = linkedMapOf(
            "t1" to "oldest draft",
            "t2" to "   ",
            " " to "orphan",
            "t3" to "x".repeat(50),
            "t4" to "newest draft",
        )
        val normalized = normalizeThreadDraftsMap(raw, maxThreads = 2, maxCharsPerDraft = 12)
        assertEquals(listOf("t3", "t4"), normalized.keys.toList())
        assertEquals(12, normalized["t3"]?.length)
        assertEquals("newest draft", normalized["t4"])
    }

    @Test
    fun `computeUnseenCompletedThreads marks background finish but ignores actively viewed thread`() {
        val prev = listOf(
            ThreadSummary(id = "active", title = "Active", cwd = "/tmp", status = "running"),
            ThreadSummary(id = "bg", title = "Background", cwd = "/tmp", status = "running"),
        )
        val next = listOf(
            ThreadSummary(id = "active", title = "Active", cwd = "/tmp", status = "idle"),
            ThreadSummary(id = "bg", title = "Background", cwd = "/tmp", status = "idle"),
        )
        val unseen = computeUnseenCompletedThreads(
            prevThreads = prev,
            nextThreads = next,
            activeThreadId = "active",
            currentUnseen = setOf("active"),
        )
        assertFalse("active" in unseen)
        assertTrue("bg" in unseen)
    }

    @Test
    fun `normalizeQueuedEditMode and VCS multi-platform overview labels match platforms`() {
        assertEquals("steer", normalizeQueuedEditMode("STEER"))
        assertEquals("auto", normalizeQueuedEditMode("auto"))
        assertEquals("follow_up", normalizeQueuedEditMode("unknown"))

        assertEquals("提 MR", formatVcsCreatePrLabel("gitlab"))
        assertEquals("提 PR", formatVcsCreatePrLabel("github"))
        assertTrue(formatVcsCiHeaderLabel("gitlab", 3).contains("GitLab CI"))
        assertTrue(formatVcsCiHeaderLabel("forgejo", 2).contains("Forgejo"))
        assertTrue(formatVcsPrSectionLabel("gitlab", 4).contains("Merge Requests"))
        assertTrue(formatVcsPrSectionLabel("github", 4).contains("Pull Requests"))
    }
}
