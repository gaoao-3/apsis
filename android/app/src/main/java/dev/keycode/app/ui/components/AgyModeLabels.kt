package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyModeInfo

/**
 * agy 的模式 id → 中文文案。
 *
 * daemon 已经在 `/api/antigravity/modes` 里做了本地化，这里的表是**兜底**：
 * 手机连着旧版 daemon（直接透传 agy 的英文 name/description）时，
 * 界面仍然显示中文，而不是 `Auto` / `Accept edits`。
 */
internal val AGY_MODE_LABELS: Map<String, String> =
    mapOf(
        "default" to "监督询问",
        "accept-edits" to "自动接受编辑",
        "acceptEdits" to "自动接受编辑",
        "auto_edit" to "自动接受编辑",
        "auto" to "自动",
        "yolo" to "全放行",
        "bypassPermissions" to "全自动放行",
        "full-auto" to "自动沙盒",
        "read-only" to "只读规划",
        "fast" to "快速",
        // Claude / Codex 渠道设置共用本映射，保留 plan 中文文案避免回退成裸英文
        "plan" to "规划只读",
    )

internal val AGY_MODE_DESCRIPTIONS: Map<String, String> =
    mapOf(
        "default" to "执行命令与编辑文件前先询问确认",
        "accept-edits" to "自动批准工作区文件编辑，其它操作仍会询问",
        "auto_edit" to "自动批准工作区文件编辑，其它操作仍会询问",
        "auto" to "自动批准编辑与安全命令（高风险或不可逆操作仍询问）",
        "yolo" to "自动批准所有命令与编辑，不再弹窗询问（相当于 skip-permissions）",
        "bypassPermissions" to "跳过权限确认（等同 --dangerously-skip-permissions）",
        "full-auto" to "工作区内自动读写并运行沙盒命令（--full-auto）",
        "read-only" to "仅读取与分析代码（--sandbox read-only）",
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

/** 输入栏紧凑胶囊文案：避免「自动接受编辑」在窄屏上挤占过多宽度。 */
internal fun agyModeChipLabel(
    id: String?,
    fallbackName: String? = null,
): String =
    when (id?.trim().orEmpty()) {
        "accept-edits", "acceptEdits", "auto_edit" -> "自动编辑"
        else -> agyModeLabel(id, fallbackName)
    }

/**
 * Antigravity 统一 4 档运行模式目录（监督询问 / 自动接受编辑 / 自动 / 全放行）：
 * 过滤掉 plan，并在连接尚未升级的旧 daemon 时自动在末尾补齐 `yolo`（全放行）。
 */
internal fun normalizeUnifiedAgyModes(modes: List<AgyModeInfo>): List<AgyModeInfo> {
    if (modes.isEmpty()) return emptyList()
    val filtered = modes.filter { it.id != "plan" }
    if (filtered.any { it.id == "yolo" }) return filtered
    return filtered + AgyModeInfo(
        id = "yolo",
        name = AGY_MODE_LABELS.getValue("yolo"),
        description = AGY_MODE_DESCRIPTIONS.getValue("yolo"),
    )
}

/**
 * 把线程里的 `agyMode` 与旧版 `agyPermission` 归并为单一有效运行模式 ID：
 * `agyMode == "yolo"` 或 `agyPermission == "auto"` 均映射到 `yolo`（全放行），
 * 避免旧线程同时出现「模式=默认 + 权限=放行」的冲突展示。
 */
internal fun resolveUnifiedAgyModeId(
    agyMode: String?,
    agyPermission: String?,
    modes: List<AgyModeInfo>,
): String? {
    val mode = agyMode?.trim().orEmpty()
    val perm = agyPermission?.trim().orEmpty()
    if (mode == "yolo" || perm == "auto") return "yolo"
    if (mode.isNotEmpty() && mode != "plan") return mode
    return modes.firstOrNull()?.id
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
