package dev.keycode.app.ui.screens

import dev.keycode.app.data.PendingUiRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRequestRiskTest {

    @Test
    fun `detects sandbox bypass and extracts clean command preview`() {
        val req = PendingUiRequest(
            id = "r1",
            threadId = "t1",
            method = "confirm",
            title = "[高危·突破沙箱] run_command",
            message = """{"CommandLine":"rm -rf build/","BypassSandbox":true}""",
        )
        val info = analyzePendingRequest(req)
        assertEquals(ApprovalRiskLevel.DANGER, info.riskLevel)
        assertTrue(info.isSandboxBypass)
        assertEquals("run_command", info.cleanTitle)
        assertEquals("$ rm -rf build/", info.detailPreview)
    }

    @Test
    fun `stacks approval buttons on narrow widths or long labels`() {
        assertTrue(shouldStackApprovalButtons(300f, "批准", "拒绝"))
        assertTrue(shouldStackApprovalButtons(400f, "确认放行（高危突破沙箱）", "拒绝并中止"))
        assertFalse(shouldStackApprovalButtons(380f, "批准 / 确认", "拒绝"))
    }
}
