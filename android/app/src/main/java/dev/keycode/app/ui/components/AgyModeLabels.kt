package dev.keycode.app.ui.components

/**
 * agy 的模式 id → 中文文案。
 *
 * daemon 已经在 `/api/antigravity/modes` 里做了本地化，这里的表是**兜底**：
 * 手机连着旧版 daemon（直接透传 agy 的英文 name/description）时，
 * 界面仍然显示中文，而不是 `Auto` / `Accept edits`。
 */
internal val AGY_MODE_LABELS: Map<String, String> =
    mapOf(
        "default" to "默认",
        "accept-edits" to "自动接受编辑",
        "acceptEdits" to "自动接受编辑",
        "auto_edit" to "自动接受编辑",
        "auto" to "自动",
        "yolo" to "全放行",
        "fast" to "快速",
        // Claude / Codex 渠道设置共用本映射，保留 plan 中文文案避免回退成裸英文
        "plan" to "规划只读",
    )

internal val AGY_MODE_DESCRIPTIONS: Map<String, String> =
    mapOf(
        "default" to "执行前先询问，按权限设置放行",
        "accept-edits" to "自动批准工作区文件编辑，其它操作仍会询问",
        "auto_edit" to "自动批准工作区文件编辑，其它操作仍会询问",
        "auto" to "自动批准编辑与安全命令（不可逆操作仍询问）",
        "yolo" to "自动批准所有工具与命令执行（高风险操作仍受全局权限约束）",
        "fast" to "精简流程、优先速度的执行模式",
        "plan" to "只读分析与规划方案，不修改工作区文件",
    )

/** 已知 id 用中文名；未知 id 才回退到 daemon/agy 给的名字，最后退到 id 本身。 */
internal fun agyModeLabel(
    id: String?,
    fallbackName: String? = null,
): String {
    val key = id?.trim().orEmpty()
    AGY_MODE_LABELS[key]?.let { return it }
    val name = fallbackName?.trim().orEmpty()
    if (name.isNotEmpty()) return name
    return key
}

/** 模式说明同理：已知 id 用中文，未知 id 才用对端给的说明。 */
internal fun agyModeDescription(
    id: String?,
    fallbackDescription: String? = null,
): String? {
    val key = id?.trim().orEmpty()
    AGY_MODE_DESCRIPTIONS[key]?.let { return it }
    val description = fallbackDescription?.trim().orEmpty()
    return description.ifEmpty { null }
}

/** 权限策略 id → 中文；`follow` 表示跟随 daemon 全局设置。 */
internal fun agyPermissionLabel(id: String?): String =
    when (id?.trim().orEmpty()) {
        "follow" -> "跟随全局"
        "ask" -> "总是询问"
        "auto" -> "全部自动批准"
        else -> id?.trim().orEmpty()
    }
