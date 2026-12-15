package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgyModeLabelsTest {
    @Test
    fun `known agy mode ids render in Chinese`() {
        assertEquals("默认", agyModeLabel("default", "Default"))
        assertEquals("自动接受编辑", agyModeLabel("accept-edits", "Accept edits"))
        assertEquals("自动接受编辑", agyModeLabel("acceptEdits", "Accept edits"))
        assertEquals("自动接受编辑", agyModeLabel("auto_edit", "Auto edit"))
        assertEquals("自动", agyModeLabel("auto", "Auto"))
        assertEquals("全放行", agyModeLabel("yolo", "YOLO"))
        assertEquals("快速", agyModeLabel("fast", "Fast"))
        assertEquals("规划只读", agyModeLabel("plan", "Plan"))
    }

    @Test
    fun `unknown mode keeps server name then falls back to id`() {
        assertEquals("Brand new", agyModeLabel("brand-new-mode", "Brand new"))
        assertEquals("brand-new-mode", agyModeLabel("brand-new-mode", null))
        assertEquals("", agyModeLabel(null))
    }

    @Test
    fun `descriptions prefer the localised text for known ids`() {
        assertEquals("自动批准编辑与安全命令（不可逆操作仍询问）", agyModeDescription("auto", "Auto-approve all"))
        assertEquals("Keep me", agyModeDescription("brand-new-mode", "Keep me"))
        assertNull(agyModeDescription("brand-new-mode", "  "))
    }

    @Test
    fun `permission ids render in Chinese`() {
        assertEquals("跟随全局", agyPermissionLabel("follow"))
        assertEquals("总是询问", agyPermissionLabel("ask"))
        assertEquals("全部自动批准", agyPermissionLabel("auto"))
    }
}
