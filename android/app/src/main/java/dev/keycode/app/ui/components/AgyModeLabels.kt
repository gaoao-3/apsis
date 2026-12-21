package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AntigravityOrchestratorConfig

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

internal data class OrchestratorModelSpec(
    val baseModel: String,
    val effort: String,
)

private val ORCHESTRATOR_EFFORT_SUFFIX_RE = Regex("""^(.+)-(low|medium|high|xhigh|max)$""", RegexOption.IGNORE_CASE)

private val ORCHESTRATOR_MODEL_LABELS: Map<String, String> =
    mapOf(
        "gemini-4-neon" to "Gemini Neon",
        "gemini-4-carbon" to "Gemini Carbon",
        "gemini-helium" to "Gemini Helium",
        "gemini-4-helium" to "Gemini Helium",
        "gemini-4-hydrogen" to "Gemini Hydrogen",
        "gemini-4-argon" to "Gemini Argon",
        "claude-opus-5-5" to "Claude Opus 5.5",
        "claude-sonnet-5-5" to "Claude Sonnet 5.5",
        "claude-opus-5" to "Claude Opus 5",
        "claude-sonnet-5" to "Claude Sonnet 5",
    )

internal fun splitOrchestratorModelSpec(raw: String): OrchestratorModelSpec {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return OrchestratorModelSpec("", "")
    val match = ORCHESTRATOR_EFFORT_SUFFIX_RE.matchEntire(trimmed)
    if (match != null) {
        val base = match.groupValues[1]
        if (!base.lowercase().startsWith("gpt-oss-")) {
            return OrchestratorModelSpec(baseModel = base, effort = match.groupValues[2].lowercase())
        }
    }
    return OrchestratorModelSpec(baseModel = trimmed, effort = "")
}

internal fun composeOrchestratorModelSpec(baseModel: String, effort: String): String {
    val base = baseModel.trim()
    if (base.isEmpty()) return ""
    val eff = effort.trim().lowercase()
    return if (eff.isEmpty()) base else "$base-$eff"
}

internal fun supportedOrchestratorEfforts(baseModel: String): List<String> {
    val norm = baseModel.trim().lowercase()
    if (norm.isEmpty() || norm.startsWith("gpt-oss-")) return emptyList()
    return when {
        norm.startsWith("gemini-4-neon") ||
            norm.startsWith("gemini-helium") ||
            norm.startsWith("gemini-4-helium") ||
            norm.startsWith("gemini-4-hydrogen") -> listOf("low", "medium", "high", "xhigh")
        norm.startsWith("claude-opus-5") ||
            norm.startsWith("claude-sonnet-5") -> listOf("low", "medium", "high", "max")
        norm.startsWith("gemini-4-carbon") ||
            norm.startsWith("gemini-4-argon") -> listOf("low", "medium", "high")
        else -> listOf("low", "medium", "high")
    }
}

internal fun formatOrchestratorEffortLabel(effort: String): String =
    when (effort.trim().lowercase()) {
        "" -> "默认档位"
        "low" -> "Low"
        "medium" -> "Medium"
        "high" -> "High"
        "xhigh" -> "Extra"
        "max" -> "Max"
        else -> effort
    }

internal fun formatOrchestratorModelLabel(raw: String, roleDefaultLabel: String): String {
    val spec = splitOrchestratorModelSpec(raw)
    if (spec.baseModel.isEmpty()) return roleDefaultLabel
    val baseLabel = ORCHESTRATOR_MODEL_LABELS[spec.baseModel.lowercase()] ?: spec.baseModel
    return if (spec.effort.isEmpty()) {
        baseLabel
    } else {
        "$baseLabel (${formatOrchestratorEffortLabel(spec.effort)})"
    }
}

internal fun formatOrchestratorSummary(config: AntigravityOrchestratorConfig): String =
    "${formatOrchestratorModelLabel(config.planner, "默认 (Neon)")} → ${formatOrchestratorModelLabel(config.executor, "默认 (Hydrogen)")}"

/** 权限策略 id → 中文；`follow` 表示跟随 daemon 全局设置。 */
internal fun agyPermissionLabel(id: String?): String =
    when (id?.trim().orEmpty()) {
        "follow" -> "跟随全局"
        "ask" -> "总是询问"
        "auto" -> "全部自动批准"
        else -> id?.trim().orEmpty()
    }
