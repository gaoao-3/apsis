package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolLabelsTest {
    @Test
    fun `common agy and pi tool names render in Chinese`() {
        assertEquals("运行命令", toolDisplayName("run_command"))
        assertEquals("运行命令", toolDisplayName("Bash"))
        assertEquals("读取文件", toolDisplayName("read_file"))
        assertEquals("写入文件", toolDisplayName("write_file"))
        assertEquals("编辑文件", toolDisplayName("replace"))
        assertEquals("搜索内容", toolDisplayName("grep_search"))
        assertEquals("抓取网页", toolDisplayName("read_url"))
        assertEquals("网页搜索", toolDisplayName("search_web"))
        assertEquals("调用子代理", toolDisplayName("invoke_subagent"))
        assertEquals("定义子代理", toolDisplayName("define_subagent"))
        assertEquals("管理子代理", toolDisplayName("manage_subagents"))
        assertEquals("联系子代理", toolDisplayName("send_message"))
        assertEquals("多代理群组", toolDisplayName("swarm"))
        assertEquals("发布蜂群公告", toolDisplayName("post_message"))
        assertEquals("读取蜂群公告", toolDisplayName("read_board"))
        assertEquals("等待蜂群消息", toolDisplayName("swarm_wait"))
        assertEquals("编排工作流", toolDisplayName("run_workflow"))
        assertEquals("管理后台任务", toolDisplayName("manage_task"))
    }

    @Test
    fun `unknown tool keeps its identifier and empty becomes a generic label`() {
        assertEquals("some_new_tool", toolDisplayName("some_new_tool"))
        assertEquals("工具", toolDisplayName("generic"))
        assertEquals("更新任务焦点", toolDisplayName("update_focus"))
        assertEquals("工具", toolDisplayName(null))
        assertEquals("工具", toolDisplayName("   "))
    }

    @Test
    fun `semantic activity summary avoids duplicated generic target and issue preview strips markdown`() {
        val summary = dev.keycode.app.ui.screens.buildSemanticActivitySummary(
            steps = emptyList(),
            thinkingCount = 0,
            failedCount = 0,
            isActive = true,
            activeTool = dev.keycode.app.data.ToolCallRecord(
                toolCallId = "tc1",
                toolName = "generic",
                argsSummary = "generic",
                status = "running",
            ),
        )
        assertEquals("正在调用 工具…", summary)

        val cleanedIssue = dev.keycode.app.ui.screens.sanitizeIssuePreviewText(
            "### Before submitting\n- [x] I searched `existing` issues and saw [link](https://example.com) **bold**",
        )
        assertEquals("Before submitting I searched existing issues and saw link bold", cleanedIssue)
    }

    @Test
    fun `swarm tool detection, semantic titles, compact args, open_board URI and slash fallback work cleanly`() {
        val addCall = dev.keycode.app.data.ToolCallRecord(
            toolCallId = "tc-swarm-add",
            toolName = "swarm",
            taskKind = "swarm",
            taskAction = "add",
            argsJson = """{"action":"add","name":"android-swarm","workspace":"share","model":"gemini-3-pro"}""",
            resultText = "[Open the Swarm UI](sidecar://swarm/swarm_board/?auto_open=false)",
            status = "completed",
        )
        org.junit.Assert.assertTrue(isSwarmToolCall(addCall))
        assertEquals("新增蜂群成员", dev.keycode.app.ui.screens.resolveToolTitle(addCall))
        assertEquals("@android-swarm [share] gemini-3-pro", dev.keycode.app.ui.screens.formatCompactArgsSummary(addCall))
        assertEquals("sidecar://swarm/swarm_board/?auto_open=false", extractSwarmBoardUri(addCall.resultText))

        val postCall = dev.keycode.app.data.ToolCallRecord(
            toolCallId = "tc-post",
            toolName = "post_message",
            argsJson = """{"channel":"ui","text":"@coordinator [done] Finished"}""",
            status = "running",
        )
        org.junit.Assert.assertTrue(isSwarmToolCall(postCall))
        assertEquals("#ui @coordinator [done] Finished", dev.keycode.app.ui.screens.formatCompactArgsSummary(postCall))
        val activeSummary = dev.keycode.app.ui.screens.buildSemanticActivitySummary(
            steps = emptyList(),
            thinkingCount = 0,
            failedCount = 0,
            isActive = true,
            activeTool = postCall,
        )
        assertEquals("正在发布蜂群公告 #ui @coordinator [done] Finished", activeSummary)

        val agySlash = mergeComposerSlashCommands(
            commands = emptyList(),
            canCompact = true,
            query = "sw",
            isAgyThread = true,
        )
        assertEquals(listOf("swarm"), agySlash.map { it.name })
    }
}
