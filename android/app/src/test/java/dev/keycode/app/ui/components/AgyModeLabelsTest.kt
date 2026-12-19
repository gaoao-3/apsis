package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AntigravityOrchestratorConfig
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
    fun `orchestrator model helpers split compose label and decode json`() {
        assertEquals(OrchestratorModelSpec("gemini-helium", "high"), splitOrchestratorModelSpec("gemini-helium-high"))
        assertEquals(OrchestratorModelSpec("gemini-4-neon", "xhigh"), splitOrchestratorModelSpec("gemini-4-neon-xhigh"))
        assertEquals(OrchestratorModelSpec("gpt-oss-120b-medium", ""), splitOrchestratorModelSpec("gpt-oss-120b-medium"))
        assertEquals("gemini-helium-xhigh", composeOrchestratorModelSpec("gemini-helium", "xhigh"))
        assertEquals("gemini-helium", composeOrchestratorModelSpec("gemini-helium", ""))
        assertEquals("", composeOrchestratorModelSpec("", "high"))

        assertEquals(listOf("low", "medium", "high", "xhigh"), supportedOrchestratorEfforts("gemini-helium"))
        assertEquals(listOf("low", "medium", "high", "max"), supportedOrchestratorEfforts("claude-opus-5-5"))
        assertEquals(
            "Gemini Neon → Gemini Helium (High)",
            formatOrchestratorSummary(AntigravityOrchestratorConfig("gemini-4-neon", "gemini-helium-high")),
        )
        assertEquals(
            "默认 (Neon) → 默认 (Hydrogen)",
            formatOrchestratorSummary(AntigravityOrchestratorConfig("", "")),
        )

        val decoded =
            KeyCodeJson.instance.decodeFromString(
                AntigravityRuntimeStatus.serializer(),
                """{"installed":true,"managedVersion":"1.6.0","config":{"authMethod":"oauth-personal","orchestrator":{"planner":"gemini-4-neon","executor":"gemini-helium-high"}}}""",
            )
        assertEquals("gemini-4-neon", decoded.config.orchestrator.planner)
        assertEquals("gemini-helium-high", decoded.config.orchestrator.executor)
    }
}
