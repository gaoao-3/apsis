package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class P1WorkflowUtilsTest {
    @Test
    fun formatsCronPresetsAndCustomExpressions() {
        assertEquals("每小时", formatCronSummary("0 * * * *"))
        assertEquals("每天 08:00", formatCronSummary("0 8 * * *"))
        assertEquals("工作日 09:00", formatCronSummary("0 9 * * 1-5"))
        assertEquals("每 5 分钟", formatCronSummary("*/5 * * * *"))
        assertEquals("每天 22:30", formatCronSummary("30 22 * * *"))
    }

    @Test
    fun formatsEngineAndNotifyLabels() {
        assertEquals("Claude Code", formatEngineLabel("claude"))
        assertEquals("OpenAI Codex", formatEngineLabel("codex"))
        assertEquals("Antigravity", formatEngineLabel("agy"))
        assertEquals("仅报错推送", formatNotifyModeLabel("on_error"))
        assertEquals("每次推送", formatNotifyModeLabel("always"))
        assertEquals("静默", formatNotifyModeLabel("never"))
    }
}
