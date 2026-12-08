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
        assertEquals("编排工作流", toolDisplayName("run_workflow"))
        assertEquals("管理后台任务", toolDisplayName("manage_task"))
    }

    @Test
    fun `unknown tool keeps its identifier and empty becomes a generic label`() {
        assertEquals("some_new_tool", toolDisplayName("some_new_tool"))
        assertEquals("工具", toolDisplayName(null))
        assertEquals("工具", toolDisplayName("   "))
    }
}
