package dev.keycode.app.ui.screens

import dev.keycode.app.data.PendingUiAutoReview
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.ui.components.ComposerDrawerEntry
import dev.keycode.app.ui.components.ComposerDrawerGroup
import dev.keycode.app.ui.components.ComposerDrawerTone
import dev.keycode.app.ui.components.orderComposerDrawerEntries
import dev.keycode.app.ui.components.resolveComposerDrawerStackTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertNull(info.escalationReason)
    }

    @Test
    fun `extracts autoReview escalation reason and upgrades safe badge to caution`() {
        val req = PendingUiRequest(
            id = "r2",
            threadId = "t1",
            method = "confirm",
            title = "[安全] read_file",
            message = "/other-repo/.env.local",
            autoReview = PendingUiAutoReview(
                decision = "escalated",
                mode = "auto",
                trigger = "force_ask_hook",
                reason = "PreToolUse 钩子强制要求人工确认",
            ),
        )
        val info = analyzePendingRequest(req)
        assertEquals(ApprovalRiskLevel.CAUTION, info.riskLevel)
        assertEquals("自动模式升级", info.escalationModeLabel)
        assertEquals("PreToolUse 钩子强制要求人工确认", info.escalationReason)
        assertEquals("force_ask_hook", info.escalationTriggerCode)

        // 当服务端未给 reason 时，端上也能根据 trigger 枚举兜底本地化
        val fallbackReq = req.copy(
            id = "r3",
            autoReview = PendingUiAutoReview(
                decision = "escalated",
                mode = "accept-edits",
                trigger = "cross_project_isolation",
                reason = null,
            ),
        )
        val fallbackInfo = analyzePendingRequest(fallbackReq)
        assertEquals("自动编辑升级", fallbackInfo.escalationModeLabel)
        assertEquals("跨项目隔离拦截（访问当前工作区外路径）", fallbackInfo.escalationReason)
        assertEquals("cross_project_isolation", fallbackInfo.escalationTriggerCode)
    }

    @Test
    fun `stacks approval buttons on narrow widths or long labels`() {
        assertTrue(shouldStackApprovalButtons(300f, "批准", "拒绝"))
        assertTrue(shouldStackApprovalButtons(400f, "确认放行（高危突破沙箱）", "拒绝并中止"))
        assertFalse(shouldStackApprovalButtons(380f, "批准 / 确认", "拒绝"))
    }

    @Test
    fun `orders attached drawer entries with environment above attention and resolves strongest tone`() {
        val entries = listOf(
            ComposerDrawerEntry("approval", ComposerDrawerGroup.ATTENTION, ComposerDrawerTone.WARNING) {},
            ComposerDrawerEntry("conn", ComposerDrawerGroup.ENVIRONMENT, ComposerDrawerTone.DEFAULT) {},
            ComposerDrawerEntry("queue", ComposerDrawerGroup.ATTENTION, ComposerDrawerTone.DEFAULT) {},
            ComposerDrawerEntry("outbox", ComposerDrawerGroup.ENVIRONMENT, ComposerDrawerTone.DANGER) {},
        )
        val ordered = orderComposerDrawerEntries(entries)
        assertEquals(listOf("conn", "outbox", "approval", "queue"), ordered.map { it.id })
        assertEquals(ComposerDrawerTone.DANGER, resolveComposerDrawerStackTone(ordered))

        val dangerConfirm = PendingUiRequest(
            id = "d1",
            threadId = "t1",
            method = "confirm",
            title = "[高危] run_command",
            message = "rm -rf /tmp/x",
        )
        val selectQuestion = PendingUiRequest(
            id = "q1",
            threadId = "t1",
            method = "select",
            title = "请选择方案",
            options = listOf("方案 A", "方案 B"),
        )
        assertEquals(ComposerDrawerTone.DANGER, resolvePendingRequestDrawerTone(dangerConfirm))
        assertEquals(ComposerDrawerTone.DEFAULT, resolvePendingRequestDrawerTone(selectQuestion))
    }
}
