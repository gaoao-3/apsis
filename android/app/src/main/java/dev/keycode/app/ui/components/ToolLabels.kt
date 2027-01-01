package dev.keycode.app.ui.components

/**
 * 工具名 → 中文标题。
 *
 * 工具名是 agy / pi 的稳定英文标识（`run_command`、`read_file`…），直接显示会在
 * 中文界面里露出英文。这里只覆盖常见工具，未知工具保留原名（宁可显示标识，
 * 也不要把不认识的工具硬编一个错的中文名）。
 */
private val TOOL_DISPLAY_NAMES: Map<String, String> =
    mapOf(
        // 命令与终端
        "run_command" to "运行命令",
        "bash" to "运行命令",
        "sh" to "运行命令",
        "shell" to "运行命令",
        "zsh" to "运行命令",
        "terminal" to "运行命令",
        "run_command_background" to "后台运行命令",
        // 文件
        "read_file" to "读取文件",
        "read" to "读取文件",
        "view" to "读取文件",
        "write_file" to "写入文件",
        "write" to "写入文件",
        "create_file" to "新建文件",
        "edit_file" to "编辑文件",
        "edit" to "编辑文件",
        "replace" to "编辑文件",
        "replace_match" to "编辑文件",
        "multi_replace" to "编辑文件",
        "insert" to "插入内容",
        "copy" to "复制代码块",
        "move" to "移动代码块",
        "undo_last_change" to "撤销修改",
        "apply_patch" to "应用补丁",
        "call_mcp_tool" to "调用 MCP",
        "list_dir" to "列出目录",
        "ls" to "列出目录",
        "glob" to "匹配文件",
        "find" to "查找文件",
        "delete_file" to "删除文件",
        // 检索
        "grep" to "搜索内容",
        "grep_search" to "搜索内容",
        "search" to "搜索内容",
        "codebase_search" to "检索代码库",
        "semantic_search" to "语义检索",
        // 网络
        "read_url" to "抓取网页",
        "fetch" to "抓取网页",
        "web_fetch" to "抓取网页",
        "browse" to "浏览网页",
        "search_web" to "网页搜索",
        "web_search" to "网页搜索",
        // 任务与交互
        "todo" to "更新待办",
        "write_todo" to "更新待办",
        "todowrite" to "更新待办",
        "ask_question" to "向你提问",
        "ask_user_question" to "向你提问",
        "define_subagent" to "定义子代理",
        "invoke_subagent" to "调用子代理",
        "agent" to "调用子代理",
        "subagent" to "调用子代理",
        "subagentworkflow" to "子代理工作流",
        "get_subagent_result" to "查询子代理结果",
        "steer_subagent" to "引导子代理",
        "manage_subagents" to "管理子代理",
        "send_message" to "联系子代理",
        "swarm" to "多代理群组",
        "post_message" to "发布蜂群公告",
        "read_board" to "读取蜂群公告",
        "swarm_wait" to "等待蜂群消息",
        "run_workflow" to "编排工作流",
        "manage_task" to "管理后台任务",
        "update_steps" to "更新任务计划",
        "manage_steps" to "更新任务计划",
        "update_focus" to "更新任务焦点",
        // 其它
        "generic" to "工具",
        "screenshot" to "截图",
        "generate_image" to "生成图片",
    )

/** 已知工具名翻成中文；未知工具保留原名。 */
internal fun toolDisplayName(toolName: String?): String {
    val raw = toolName?.trim().orEmpty()
    if (raw.isEmpty()) return "工具"
    return TOOL_DISPLAY_NAMES[raw.lowercase()] ?: raw
}

private val SWARM_TOOL_NAME_SET = setOf("swarm", "post_message", "read_board", "swarm_wait")
private val SWARM_URI_IN_TEXT_RE = Regex("""sidecar://swarm[^\s)\]"'`<>]*""", RegexOption.IGNORE_CASE)

/** 识别 Swarm 原生工具调用（兼容 Contract v2 `taskKind=="swarm"` 与历史消息的工具名）。 */
internal fun isSwarmToolCall(tc: dev.keycode.app.data.ToolCallRecord): Boolean {
    if (tc.taskKind.equals("swarm", ignoreCase = true)) return true
    return tc.toolName.trim().lowercase() in SWARM_TOOL_NAME_SET
}

/** 从工具输出中提取 `sidecar://swarm/...` 看板链接（如 `open_board`）。 */
internal fun extractSwarmBoardUri(resultText: String?): String? {
    val text = resultText ?: return null
    val raw = SWARM_URI_IN_TEXT_RE.find(text)?.value ?: return null
    return trimBalancedUrlEnd(raw).takeIf { it.isNotEmpty() }
}
