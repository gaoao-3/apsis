package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class P2WorkflowKitTest {
    @Test
    fun formatCheckpointKindLabel_mapsKnownAndFallbackKinds() {
        assertEquals("手动快照", formatCheckpointKindLabel("manual"))
        assertEquals("回滚保护", formatCheckpointKindLabel("safety"))
        assertEquals("回合快照", formatCheckpointKindLabel("turn"))
        assertEquals("回合快照", formatCheckpointKindLabel("unknown"))
    }

    @Test
    fun formatDoctorCategoryLabel_mapsKnownCategories() {
        assertEquals("多引擎驱动", formatDoctorCategoryLabel("engine"))
        assertEquals("基础工具链", formatDoctorCategoryLabel("toolchain"))
        assertEquals("运行环境", formatDoctorCategoryLabel("runtime"))
        assertEquals("网络与代理", formatDoctorCategoryLabel("network"))
    }

    @Test
    fun suggestForkBranchName_sanitizesTitleAndFallsBackForCjk() {
        assertEquals("fork-fix-auth-flow", suggestForkBranchName("Fix Auth Flow!"))
        assertEquals("fork-alt", suggestForkBranchName("重构支付模块"))
        assertEquals("fork-v0-9-43-p2", suggestForkBranchName("v0.9.43 P2 规划"))
    }

    @Test
    fun summarizeQueuePreview_handlesTextAttachmentsAndBlank() {
        assertEquals("先补单测再编译", summarizeQueuePreview("  先补单测再编译\n ", 0))
        assertEquals("看下截图 (+2 附件)", summarizeQueuePreview("看下截图", 2))
        assertEquals("[1 个附件]", summarizeQueuePreview("   ", 1))
        assertEquals("(空消息)", summarizeQueuePreview("", 0))
    }

    @Test
    fun shortCheckpointTime_extractsMonthDayAndHourMinute() {
        assertEquals("12/07 15:58", shortCheckpointTime("2026-12-07T15:58:24.123Z"))
    }

    @Test
    fun formatProjectActionSourceLabel_mapsSources() {
        assertEquals("自定义", formatProjectActionSourceLabel("custom"))
        assertEquals("NPM", formatProjectActionSourceLabel("npm"))
        assertEquals("脚本", formatProjectActionSourceLabel("script"))
        assertEquals("Gradle", formatProjectActionSourceLabel("gradle"))
    }

    @Test
    fun formatGitSyncBadge_formatsAheadAndBehind() {
        assertEquals("", formatGitSyncBadge(0, 0))
        assertEquals("↑2", formatGitSyncBadge(2, 0))
        assertEquals("↓3", formatGitSyncBadge(0, 3))
        assertEquals("↑1 ↓4", formatGitSyncBadge(1, 4))
    }
}
