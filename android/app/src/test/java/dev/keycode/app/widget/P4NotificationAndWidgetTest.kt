package dev.keycode.app.widget

import dev.keycode.app.service.NotificationHelper
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P4NotificationAndWidgetTest {

    @Test
    fun routesNotificationAlertActionsAccuratelyByKindAndRequestMethod() {
        assertEquals(
            NotificationHelper.AlertActionLayout.APPROVE_DENY_AND_REPLY,
            NotificationHelper.resolveAlertActionLayout(
                kind = "needs-input",
                threadId = "thr-1",
                requestId = "req-1",
                requestMethod = "confirm",
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.APPROVE_DENY_AND_REPLY,
            NotificationHelper.resolveAlertActionLayout(
                kind = "needs-input",
                threadId = "thr-1",
                requestId = "req-2",
                requestMethod = null,
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.INPUT_AND_CANCEL,
            NotificationHelper.resolveAlertActionLayout(
                kind = "needs-input",
                threadId = "thr-1",
                requestId = "req-3",
                requestMethod = "input",
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.INPUT_AND_CANCEL,
            NotificationHelper.resolveAlertActionLayout(
                kind = "needs-input",
                threadId = "thr-1",
                requestId = "req-4",
                requestMethod = "select",
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.REPLY_AND_MARK_READ,
            NotificationHelper.resolveAlertActionLayout(
                kind = "completed",
                threadId = "thr-1",
                requestId = null,
                requestMethod = null,
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.REPLY_AND_MARK_READ,
            NotificationHelper.resolveAlertActionLayout(
                kind = "failed",
                threadId = "thr-1",
                requestId = null,
                requestMethod = null,
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.NONE,
            NotificationHelper.resolveAlertActionLayout(
                kind = "test",
                threadId = "thr-test",
                requestId = null,
                requestMethod = null,
            ),
        )
        assertEquals(
            NotificationHelper.AlertActionLayout.NONE,
            NotificationHelper.resolveAlertActionLayout(
                kind = "completed",
                threadId = "   ",
                requestId = null,
                requestMethod = null,
            ),
        )
    }

    @Test
    fun providesContextualQuickReplyChoicesForAlertKinds() {
        val completed = NotificationHelper.quickReplyChoicesForKind("completed")
        val failed = NotificationHelper.quickReplyChoicesForKind("failed")
        val needsInput = NotificationHelper.quickReplyChoicesForKind("needs-input")

        assertTrue(completed.isNotEmpty())
        assertTrue(failed.any { it.contains("修复") || it.contains("重试") })
        assertTrue(needsInput.isNotEmpty())
    }

    @Test
    fun picksOnlyConfirmPendingApprovalForInlineWidgetBar() {
        val inputOnly = WidgetSessionItem(
            id = "thr-input",
            title = "选择分支",
            waiting = true,
            pendingRequestId = "req-input",
            pendingRequestMethod = "select",
            pendingRequestTitle = "请选择发布分支",
        )
        val confirmItem = WidgetSessionItem(
            id = "thr-confirm",
            title = "执行部署脚本",
            waiting = true,
            pendingRequestId = "req-confirm",
            pendingRequestMethod = "confirm",
            pendingRequestTitle = "允许运行 deploy.sh",
        )

        assertNull(WidgetFormatter.pickTopConfirmApproval(listOf(inputOnly)))
        val picked = WidgetFormatter.pickTopConfirmApproval(listOf(inputOnly, confirmItem))
        assertNotNull(picked)
        assertEquals("thr-confirm", picked?.id)
        assertEquals("⚠ 允许运行 deploy.sh", WidgetFormatter.formatApprovalHeadline(picked!!))
    }

    @Test
    fun formatsLcdWidgetStatusCountsPrefixesAndFooterCleanly() {
        assertEquals("1 待批 · 2 运行", WidgetFormatter.formatStatusCounts(1, 2, connected = true))
        assertEquals("2 项待审批", WidgetFormatter.formatStatusCounts(2, 0, connected = true))
        assertEquals("3 个运行中", WidgetFormatter.formatStatusCounts(0, 3, connected = true))
        assertEquals("READY · 空闲", WidgetFormatter.formatStatusCounts(0, 0, connected = true))
        assertEquals("OFFLINE · 点击重连", WidgetFormatter.formatStatusCounts(0, 0, connected = false))

        assertEquals("⚠ ", WidgetFormatter.formatSessionPrefix(WidgetSessionItem(waiting = true)))
        assertEquals("▶ ", WidgetFormatter.formatSessionPrefix(WidgetSessionItem(running = true)))
        assertEquals("○ ", WidgetFormatter.formatSessionPrefix(WidgetSessionItem()))

        assertEquals("SYNC 01:12 · 点击会话直达", WidgetFormatter.formatSyncFooter("01:12", "点击会话直达"))
        assertEquals("APSIS LCD · 点击会话直达", WidgetFormatter.formatSyncFooter("", "点击会话直达"))
    }

    @Test
    fun deserializesLegacyWidgetSnapshotJsonWithoutNewFields() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val legacyJson = """
            {
              "hostname": "devbox",
              "waitingCount": 1,
              "runningCount": 2,
              "topSessions": [
                {"id": "t1", "title": "Fix bug", "subtitle": "keycode", "waiting": true, "running": false}
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<WidgetSessionsSnapshot>(legacyJson)
        assertEquals("devbox", parsed.hostname)
        assertTrue(parsed.connected)
        assertEquals("", parsed.updatedAtLabel)
        assertNull(parsed.statusBanner)
        assertEquals(1, parsed.topSessions.size)
        assertNull(parsed.topSessions.first().pendingRequestId)
    }

    @Test
    fun resolvesResponsiveWidgetRowBudgetsFor4x2And4x3Sizes() {
        // 4x2 compact (< 210dp): quota uses 2 roomy rows; sessions drops to 2 rows only when approval bar is shown
        assertEquals(2, WidgetFormatter.resolveQuotaRowCount(0))
        assertEquals(2, WidgetFormatter.resolveQuotaRowCount(176))
        assertEquals(2, WidgetFormatter.resolveQuotaRowCount(209))
        assertEquals(3, WidgetFormatter.resolveSessionRowCount(176, hasApprovalBar = false))
        assertEquals(2, WidgetFormatter.resolveSessionRowCount(176, hasApprovalBar = true))

        // 4x3 expanded (>= 210dp): both quota and sessions render all 3 rows cleanly
        assertEquals(3, WidgetFormatter.resolveQuotaRowCount(210))
        assertEquals(3, WidgetFormatter.resolveQuotaRowCount(268))
        assertEquals(3, WidgetFormatter.resolveSessionRowCount(210, hasApprovalBar = true))
        assertEquals(3, WidgetFormatter.resolveSessionRowCount(268, hasApprovalBar = false))
    }
}
