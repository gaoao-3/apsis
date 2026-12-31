package dev.keycode.app.ui.screens

import dev.keycode.app.data.PendingUiAutoReview
import dev.keycode.app.data.PendingUiFormField
import dev.keycode.app.data.PendingUiRequest
import org.junit.Assert.assertNotEquals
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

    @Test
    fun `content key changes when question 2 reuses same request id`() {
        val q1 = PendingUiRequest(
            id = "hub-req-thread-12",
            threadId = "t1",
            method = "select",
            title = "Antigravity 提问 (1/2)",
            message = "第一步选哪个？",
            options = listOf("选项 A", "选项 B"),
        )
        val q2 = PendingUiRequest(
            id = "hub-req-thread-12",
            threadId = "t1",
            method = "select",
            title = "Antigravity 提问 (2/2)",
            message = "第二步选哪个？",
            options = listOf("是", "否"),
        )
        assertNotEquals(pendingRequestContentKey(q1), pendingRequestContentKey(q2))
        assertTrue(allowsCustomOtherInSelect(q1))
        assertTrue(allowsCustomOtherInSelect(q2))

        val permSelect = PendingUiRequest(
            id = "hub-req-thread-13",
            threadId = "t1",
            method = "select",
            title = "Antigravity 权限确认",
            message = "rm -rf /tmp/demo",
            options = listOf("允许一次", "允许本会话", "拒绝"),
        )
        assertFalse(allowsCustomOtherInSelect(permSelect))

        assertEquals("q0", resolveFormFieldKey(PendingUiFormField(id = "q0", label = "Q0"), 0))
        assertEquals("field_1", resolveFormFieldKey(PendingUiFormField(id = "  ", label = "Q1"), 1))
    }

    @Test
    fun `computes safe ask body max height across normal and IME-open compact screens`() {
        // Pixel 3 compact viewport (785dp), IME closed
        val resting = computeAskScrollableBodyMaxHeightDp(
            screenHeightDp = 785f,
            topInsetDp = 28f,
            bottomInsetDp = 24f,
            imeOpen = false,
            hasActionFooter = true,
        )
        assertTrue("resting=$resting should fit comfortably without crowding top bar", resting in 200f..280f)

        // Pixel 3 compact viewport (785dp), IME open (310dp) -> shrinks cleanly so top bar & footer are never occluded
        val imeOpen = computeAskScrollableBodyMaxHeightDp(
            screenHeightDp = 785f,
            topInsetDp = 28f,
            bottomInsetDp = 310f,
            imeOpen = true,
            hasActionFooter = true,
        )
        assertTrue("imeOpen=$imeOpen must stay below resting=$resting and above floor", imeOpen in 72f..200f)
        assertTrue(imeOpen < resting)
        // Verify total vertical footprint (topInset + topBar(72) + composer(124) + header(38) + footer(44) + body + ime) <= screenHeight
        assertTrue(28f + 72f + 124f + 38f + 44f + imeOpen + 310f <= 785f)
    }
}
