package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubMilestone6HelpersTest {

    @Test
    fun `buildHubTerminalWsUrl converts http and https cleanly`() {
        assertEquals(
            "wss://dev.local:3888/api/hub/terminals/term-42/ws",
            buildHubTerminalWsUrl("https://dev.local:3888/", "term-42"),
        )
        assertEquals(
            "ws://127.0.0.1:3888/api/hub/terminals/t%201/ws",
            buildHubTerminalWsUrl("http://127.0.0.1:3888", "t 1"),
        )
    }

    @Test
    fun `formatSideQuestionInsertSnippet includes question and answer`() {
        val text = formatSideQuestionInsertSnippet("为什么会死锁？", "因为两把锁获取顺序不一致。")
        assertTrue(text.startsWith("Side question: 为什么会死锁？"))
        assertTrue(text.contains("因为两把锁获取顺序不一致。"))
    }

    @Test
    fun `swarm member and workstream status labels map to concise Chinese`() {
        assertEquals("执行中", formatSwarmMemberStatusLabel("working"))
        assertEquals("额度受限", formatSwarmMemberStatusLabel("quota"))
        assertEquals("疑似卡住", formatSwarmMemberStatusLabel("stuck"))
        assertEquals("进行中", formatWorkstreamStateLabel("active"))
        assertEquals("受阻", formatWorkstreamStateLabel("blocked"))
    }
}
