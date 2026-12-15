package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsSectionRoutingTest {
    @Test
    fun resolvesAllFourGroupSectionTitlesAndFallback() {
        assertEquals("外观与主题", resolveSettingsSectionTitle("appearance"))
        assertEquals("字体与排版", resolveSettingsSectionTitle("fonts"))
        assertEquals("对话与工作区", resolveSettingsSectionTitle("chat"))
        assertEquals("语音输入与转写", resolveSettingsSectionTitle("voice"))
        assertEquals("模型与 Agent 渠道", resolveSettingsSectionTitle("channels"))
        assertEquals("主机与隧道", resolveSettingsSectionTitle("host"))
        assertEquals("通知与流体云实况", resolveSettingsSectionTitle("notifications"))
        assertEquals("更新中心", resolveSettingsSectionTitle("updates"))
        assertEquals("设置", resolveSettingsSectionTitle("unknown"))
    }
}
