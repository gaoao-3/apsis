package dev.keycode.app.ui.components

import dev.keycode.app.data.ActivityItem
import dev.keycode.app.data.GitHubPrItem
import dev.keycode.app.data.GitHubRunFailedLogResponse
import dev.keycode.app.data.GitHubRunJobSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class P3WorkflowKitTest {

    @Test
    fun buildCiFixPromptIncludesRunMetaFailedJobsAndLogTail() {
        val log = GitHubRunFailedLogResponse(
            runId = 47805798775L,
            displayTitle = "feat: P3-1 GitHub PR & CI",
            workflowName = "KeyCode Build & Release",
            headBranch = "feat/p3",
            headSha = "5aa70dc",
            conclusion = "failure",
            url = "https://github.com/gaoao-3/apsis/actions/runs/47805798775",
            failedJobs = listOf(GitHubRunJobSummary(name = "Daemon Checks", status = "completed", conclusion = "failure")),
            logTail = "AssertionError: expected true",
        )
        val prompt = buildCiFixPrompt(log)
        assertTrue(prompt.contains("#47805798775"))
        assertTrue(prompt.contains("Daemon Checks"))
        assertTrue(prompt.contains("AssertionError: expected true"))
        assertTrue(prompt.contains("feat/p3"))
    }

    @Test
    fun buildPrReviewPromptFormatsBranchAndStats() {
        val pr = GitHubPrItem(
            number = 42,
            title = "Add P3 workflow",
            headRefName = "feat/p3",
            baseRefName = "main",
            additions = 210,
            deletions = 14,
            changedFiles = 5,
            url = "https://github.com/gaoao-3/apsis/pull/42",
        )
        val prompt = buildPrReviewPrompt(pr)
        assertTrue(prompt.contains("PR #42"))
        assertTrue(prompt.contains("feat/p3"))
        assertTrue(prompt.contains("+210 / -14"))
    }

    @Test
    fun filterActivityItemsPartitionsUrgentRunningAndDone() {
        val items = listOf(
            ActivityItem(id = "1", kind = "approval", title = "审批"),
            ActivityItem(id = "2", kind = "patrol_alert", title = "巡检告警"),
            ActivityItem(id = "3", kind = "running", title = "运行中"),
            ActivityItem(id = "4", kind = "queued", title = "排队"),
            ActivityItem(id = "5", kind = "recent_done", title = "完成"),
        )
        assertEquals(5, filterActivityItems(items, "all").size)
        assertEquals(listOf("1", "2"), filterActivityItems(items, "urgent").map { it.id })
        assertEquals(listOf("3", "4"), filterActivityItems(items, "running").map { it.id })
        assertEquals(listOf("5"), filterActivityItems(items, "done").map { it.id })
    }

    @Test
    fun formatRelativeShortHandlesSecondsMinutesHoursAndDays() {
        val now = 1_765_100_000_000L
        assertEquals("刚刚", formatRelativeShort(java.time.Instant.ofEpochMilli(now - 20_000L).toString(), now))
        assertEquals("5分钟前", formatRelativeShort(java.time.Instant.ofEpochMilli(now - 300_000L).toString(), now))
        assertEquals("2小时前", formatRelativeShort(java.time.Instant.ofEpochMilli(now - 7_200_000L).toString(), now))
        assertEquals("3天前", formatRelativeShort(java.time.Instant.ofEpochMilli(now - 3 * 86_400_000L).toString(), now))
    }

    @Test
    fun imageMarkupGeometryMapsScreenToImagePixelAccurately() {
        // 1000x500 landscape image inside 500x500 square canvas -> centered vertically (top=125, height=250)
        val rect = ImageMarkupGeometry.fitImageRect(500f, 500f, 1000, 500)
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(125f, rect.top, 0.01f)
        assertEquals(500f, rect.width, 0.01f)
        assertEquals(250f, rect.height, 0.01f)

        val centerNorm = ImageMarkupGeometry.screenToNormalized(250f, 250f, rect)
        assertEquals(0.5f, centerNorm.x, 0.001f)
        assertEquals(0.5f, centerNorm.y, 0.001f)

        val clamped = ImageMarkupGeometry.screenToNormalized(-40f, 600f, rect)
        assertEquals(0f, clamped.x, 0.001f)
        assertEquals(1f, clamped.y, 0.001f)

        val px = ImageMarkupGeometry.normalizedToPixel(centerNorm, 1000, 500)
        assertEquals(500f, px.first, 0.01f)
        assertEquals(250f, px.second, 0.01f)

        val (wingL, wingR) = ImageMarkupGeometry.computeArrowHead(0f to 0f, 100f to 0f, 20f)
        assertTrue(wingL.first < 100f && wingR.first < 100f)
        assertTrue(wingL.second > 0f && wingR.second < 0f)

        assertEquals("capture-annotated.png", ImageMarkupGeometry.annotatedFileName("capture.jpg"))
        assertEquals("capture-annotated.png", ImageMarkupGeometry.annotatedFileName("capture-annotated.png"))
    }
}
