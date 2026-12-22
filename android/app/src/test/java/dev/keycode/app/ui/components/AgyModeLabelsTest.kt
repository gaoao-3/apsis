package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AntigravityRuntimeStatus
import dev.keycode.app.data.KeyCodeJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgyModeLabelsTest {
    @Test
    fun `known agy mode ids render in Chinese`() {
        assertEquals("监督询问", agyModeLabel("default", "Default"))
        assertEquals("自动接受编辑", agyModeLabel("accept-edits", "Accept edits"))
        assertEquals("自动接受编辑", agyModeLabel("acceptEdits", "Accept edits"))
        assertEquals("自动接受编辑", agyModeLabel("auto_edit", "Auto edit"))
        assertEquals("自动", agyModeLabel("auto", "Auto"))
        assertEquals("全放行", agyModeLabel("yolo", "YOLO"))
        assertEquals("全自动放行", agyModeLabel("bypassPermissions", "Bypass permissions"))
        assertEquals("自动沙盒", agyModeLabel("full-auto", "Full auto"))
        assertEquals("只读规划", agyModeLabel("read-only", "Read only"))
        assertEquals("快速", agyModeLabel("fast", "Fast"))
        assertEquals("规划只读", agyModeLabel("plan", "Plan"))
        assertEquals("自动编辑", agyModeChipLabel("accept-edits", "Accept edits"))
        assertEquals("全放行", agyModeChipLabel("yolo", "YOLO"))
    }

    @Test
    fun `unknown mode keeps server name then falls back to id`() {
        assertEquals("Brand new", agyModeLabel("brand-new-mode", "Brand new"))
        assertEquals("brand-new-mode", agyModeLabel("brand-new-mode", null))
        assertEquals("", agyModeLabel(null))
    }

    @Test
    fun `descriptions prefer the localised text for known ids`() {
        assertEquals("自动批准编辑与安全命令（高风险或不可逆操作仍询问）", agyModeDescription("auto", "Auto-approve all"))
        assertEquals("跳过权限确认（等同 --dangerously-skip-permissions）", agyModeDescription("bypassPermissions"))
        assertEquals("工作区内自动读写并运行沙盒命令（--full-auto）", agyModeDescription("full-auto"))
        assertEquals("仅读取与分析代码（--sandbox read-only）", agyModeDescription("read-only"))
        assertEquals("Keep me", agyModeDescription("brand-new-mode", "Keep me"))
        assertNull(agyModeDescription("brand-new-mode", "  "))
    }

    @Test
    fun `unified agy modes filter plan and always append yolo`() {
        val raw = listOf(
            AgyModeInfo("default", "Default"),
            AgyModeInfo("accept-edits", "Accept edits"),
            AgyModeInfo("auto", "Auto"),
            AgyModeInfo("plan", "Plan"),
        )
        val unified = normalizeUnifiedAgyModes(raw)
        assertEquals(listOf("default", "accept-edits", "auto", "yolo"), unified.map { it.id })
        assertEquals("yolo", resolveUnifiedAgyModeId("default", "auto", unified))
        assertEquals("auto", resolveUnifiedAgyModeId("auto", "follow", unified))
        assertEquals("default", resolveUnifiedAgyModeId(null, "follow", unified))
    }

    @Test
    fun `permission ids render in Chinese`() {
        assertEquals("跟随全局", agyPermissionLabel("follow"))
        assertEquals("总是询问", agyPermissionLabel("ask"))
        assertEquals("全部自动批准", agyPermissionLabel("auto"))
    }

    @Test
    fun `antigravity runtime status ignores legacy orchestrator json field`() {
        val decoded =
            KeyCodeJson.instance.decodeFromString(
                AntigravityRuntimeStatus.serializer(),
                """{"installed":true,"managedVersion":"1.6.0","config":{"authMethod":"oauth-personal","orchestrator":{"planner":"gemini-4-neon","executor":"gemini-helium-high"}}}""",
            )
        assertEquals(true, decoded.installed)
        assertEquals("oauth-personal", decoded.config.authMethod)
    }
}
