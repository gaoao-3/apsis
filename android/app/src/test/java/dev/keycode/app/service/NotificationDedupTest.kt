package dev.keycode.app.service

import android.app.NotificationManager
import dev.keycode.app.data.KeepAliveMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationDedupTest {

    @Before
    fun reset() {
        NotificationHelper.clearDedupForTest()
    }

    @Test
    fun suppressesDuplicateWithinWindowAndAllowsAfterWindow() {
        assertFalse(NotificationHelper.shouldSuppressDuplicate("thr-1", "completed", nowMs = 1_000L))
        // 同一会话同类型事件 2 秒后经另一通道到达 -> 去重拦截
        assertTrue(NotificationHelper.shouldSuppressDuplicate("thr-1", "completed", nowMs = 3_000L))
        // 不同类型事件（如审批请求）不拦截
        assertFalse(NotificationHelper.shouldSuppressDuplicate("thr-1", "needs-input", nowMs = 3_500L))
        // 超过 8 秒窗口后允许再次提醒
        assertFalse(NotificationHelper.shouldSuppressDuplicate("thr-1", "completed", nowMs = 10_000L))
    }

    @Test
    fun suppressesSameContentFingerprintAcrossLongerWindowForDelayedFcmOrMissedCatchUp() {
        val fp = "看看这个项目|已完成卸载"
        assertFalse(NotificationHelper.shouldSuppressDuplicate("thr-1", "completed", nowMs = 1_000L, fingerprint = fp))
        // 30 秒后经断网补拉或延迟 FCM 再次到达同一内容 -> 仍被拦截
        assertTrue(NotificationHelper.shouldSuppressDuplicate("thr-1", "completed", nowMs = 31_000L, fingerprint = fp))
        // 同一会话 30 秒后产生新一轮不同回复 -> 正常放行
        assertFalse(
            NotificationHelper.shouldSuppressDuplicate(
                "thr-1",
                "completed",
                nowMs = 32_000L,
                fingerprint = "看看这个项目|第二轮新结果",
            ),
        )
    }

    @Test
    fun neverSuppressesTestPush() {
        assertFalse(NotificationHelper.shouldSuppressDuplicate("fcm-test", "test", nowMs = 1_000L))
        assertFalse(NotificationHelper.shouldSuppressDuplicate("fcm-test", "test", nowMs = 1_100L))
    }

    @Test
    fun routesEachAlertKindToDedicatedChannelAndSubText() {
        assertEquals(NotificationHelper.CHANNEL_ALERT_APPROVAL, NotificationHelper.channelIdForKind("needs-input"))
        assertEquals(NotificationHelper.CHANNEL_ALERT_FAILED, NotificationHelper.channelIdForKind("failed"))
        assertEquals(NotificationHelper.CHANNEL_ALERT_COMPLETED, NotificationHelper.channelIdForKind("completed"))
        assertEquals(NotificationHelper.CHANNEL_ALERT_SYSTEM, NotificationHelper.channelIdForKind("test"))

        assertEquals("等待确认", NotificationHelper.subTextForKind("needs-input"))
        assertEquals("执行异常", NotificationHelper.subTextForKind("failed"))
        assertEquals("任务完成", NotificationHelper.subTextForKind("completed"))
        assertEquals("FCM 测试", NotificationHelper.subTextForKind("test"))
    }

    @Test
    fun sortsApprovalBeforeFailedBeforeCompletedAndNewestFirst() {
        val approval = NotificationHelper.buildAlertSortKey("needs-input", nowMs = 1_000L)
        val failed = NotificationHelper.buildAlertSortKey("failed", nowMs = 2_000L)
        val completedOlder = NotificationHelper.buildAlertSortKey("completed", nowMs = 3_000L)
        val completedNewer = NotificationHelper.buildAlertSortKey("completed", nowMs = 4_000L)

        assertTrue(approval < failed)
        assertTrue(failed < completedNewer)
        assertTrue(completedNewer < completedOlder)
        assertNotEquals(0, NotificationHelper.alertNotificationId("thr-1"))
    }

    @Test
    fun picksHighestUrgencySummaryChannel() {
        assertEquals(
            NotificationHelper.CHANNEL_ALERT_APPROVAL,
            NotificationHelper.pickSummaryChannelId(listOf("completed", "failed", "needs-input")),
        )
        assertEquals(
            NotificationHelper.CHANNEL_ALERT_FAILED,
            NotificationHelper.pickSummaryChannelId(listOf("completed", "failed")),
        )
        assertEquals(
            NotificationHelper.CHANNEL_ALERT_COMPLETED,
            NotificationHelper.pickSummaryChannelId(listOf("completed", "test")),
        )
        assertEquals(
            NotificationHelper.CHANNEL_ALERT_SYSTEM,
            NotificationHelper.pickSummaryChannelId(listOf("test")),
        )
    }

    @Test
    fun formatsConciseGroupSummaryHeadlinesWithoutRedundantAppName() {
        val (h1, s1) = NotificationHelper.buildGroupSummaryHeadline(listOf("needs-input", "failed", "completed"))
        assertEquals("1 项待审批 · 1 项异常", h1)
        assertEquals("共 3 条会话提醒", s1)
        assertFalse(h1.contains("Apsis"))

        val (h2, s2) = NotificationHelper.buildGroupSummaryHeadline(listOf("needs-input", "completed", "completed"))
        assertEquals("1 项待审批 · 2 条已完成", h2)
        assertEquals("共 3 条会话提醒", s2)

        val (h3, s3) = NotificationHelper.buildGroupSummaryHeadline(listOf("completed", "completed"))
        assertEquals("2 条会话提醒", h3)
        assertEquals("2 个会话待查看", s3)
    }

    @Test
    fun mapsChannelImportanceToReadableStatus() {
        assertEquals("已关闭" to true, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_NONE, true))
        assertEquals("折叠" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_MIN, false))
        assertEquals("静音" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_LOW, false))
        assertEquals("提醒" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_DEFAULT, true))
        assertEquals("静默" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_DEFAULT, false))
        assertEquals("横幅" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_HIGH, true))
        assertEquals("静默横幅" to false, NotificationHelper.formatChannelStatus(NotificationManager.IMPORTANCE_HIGH, false))
    }

    @Test
    fun evaluatesDualTrackKeepAlivePolicyAccurately() {
        // SMART + FCM 就绪 + 闲置 -> 退出前台保活（零耗电）
        assertFalse(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.SMART,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = true,
                activeRuns = 0,
                withinIdleGrace = false,
            ),
        )
        // SMART + FCM 就绪 + 任务运行或 60s 缓冲期内 -> 保持前台保活
        assertTrue(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.SMART,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = true,
                activeRuns = 1,
                withinIdleGrace = false,
            ),
        )
        assertTrue(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.SMART,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = true,
                activeRuns = 0,
                withinIdleGrace = true,
            ),
        )
        // SMART + 无 FCM 令牌（国内无代理）-> 自动常驻轻量保活
        assertTrue(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.SMART,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = false,
                activeRuns = 0,
                withinIdleGrace = false,
            ),
        )
        // ALWAYS -> 即使 FCM 就绪也常驻保活；FCM_ONLY -> 永不挂前台服务
        assertTrue(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.ALWAYS,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = true,
                activeRuns = 0,
                withinIdleGrace = false,
            ),
        )
        assertFalse(
            KeepAlivePolicy.shouldRun(
                mode = KeepAliveMode.FCM_ONLY,
                hasCredentials = true,
                backgroundNotificationsEnabled = true,
                hasNotificationPermission = true,
                hasRegisteredFcm = false,
                activeRuns = 2,
                withinIdleGrace = true,
            ),
        )
    }
}
