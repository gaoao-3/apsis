package dev.keycode.app.data

private val PLACEHOLDER_THREAD_TITLES = setOf(
    "",
    "新会话",
    "未命名会话",
    "新对话",
    "new chat",
    "untitled",
)

fun isPlaceholderThreadTitle(title: String?): Boolean =
    (title ?: "").trim().lowercase() in PLACEHOLDER_THREAD_TITLES

data class ChatTopBarTitleDisplay(
    val primaryTitle: String,
    val secondaryModelTag: String?,
)

/**
 * 解析对话页顶栏主/副标题显示：
 * - 若会话已有非占位标题（如智能首句、模型总结或手动重命名），主标题显示会话标题，
 *   副标题附带当前模型简名（与主标题不重复时）。
 * - 若仍是占位标题（如「新会话」），主标题沿用当前模型/驱动名，避免无意义的占位词占 C 位。
 */
fun resolveChatTopBarTitleDisplay(
    threadTitle: String?,
    modelLabel: String?,
    fallbackEngineLabel: String,
): ChatTopBarTitleDisplay {
    val cleanTitle = threadTitle?.trim().orEmpty()
    val cleanModel = modelLabel?.trim()?.takeIf { it.isNotEmpty() }
    if (!isPlaceholderThreadTitle(cleanTitle)) {
        return ChatTopBarTitleDisplay(
            primaryTitle = cleanTitle,
            secondaryModelTag = cleanModel?.takeIf { it != cleanTitle },
        )
    }
    return ChatTopBarTitleDisplay(
        primaryTitle = cleanModel ?: fallbackEngineLabel,
        secondaryModelTag = null,
    )
}

data class TitleModelAgentGroup(
    val key: String,
    val label: String,
    val models: List<ThreadTitleCandidateModel>,
)

fun groupTitleCandidatesByAgent(
    candidates: List<ThreadTitleCandidateModel>,
): List<TitleModelAgentGroup> {
    if (candidates.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<ThreadTitleCandidateModel>>()
    val labels = linkedMapOf<String, String>()
    for (cand in candidates) {
        val defaultLabel = when (cand.source) {
            "pi-provider" -> "直连 API"
            "agy" -> "Antigravity"
            "pi-catalog" -> "Pi Coding Agent"
            "claude-cli" -> "Claude Code"
            "codex-cli" -> "OpenAI Codex"
            else -> cand.source
        }
        val groupKey = if (cand.source == "pi-provider") {
            "pi-provider"
        } else {
            "${cand.channelId?.takeIf { it.isNotBlank() } ?: cand.source}::${cand.source}"
        }
        val groupLabel = cand.agentLabel?.trim()?.takeIf { it.isNotEmpty() } ?: defaultLabel
        labels.putIfAbsent(groupKey, groupLabel)
        grouped.getOrPut(groupKey) { mutableListOf() }.add(cand)
    }
    return grouped.entries.map { (key, models) ->
        TitleModelAgentGroup(
            key = key,
            label = labels[key] ?: key,
            models = models,
        )
    }
}

fun matchesSelectedTitleCandidate(
    settings: ThreadTitleNamingSettings,
    cand: ThreadTitleCandidateModel,
): Boolean {
    if (settings.provider != cand.provider || settings.modelId != cand.modelId) return false
    val selectedChannel = settings.channelId?.trim()?.takeIf { it.isNotEmpty() }
    val candChannel = cand.channelId?.trim()?.takeIf { it.isNotEmpty() }
    return selectedChannel == null || candChannel == null || selectedChannel == candChannel
}

fun formatSelectedTitleModelSummary(
    settings: ThreadTitleNamingSettings,
    candidates: List<ThreadTitleCandidateModel>,
): String {
    val provider = settings.provider?.trim()?.takeIf { it.isNotEmpty() }
    val modelId = settings.modelId?.trim()?.takeIf { it.isNotEmpty() }
    if (provider == null || modelId == null) {
        return "自动选择（优先轻量模型）"
    }
    val active = candidates.find { matchesSelectedTitleCandidate(settings, it) }
    val modelDisplay = active?.name?.trim()?.takeIf { it.isNotEmpty() } ?: modelId
    val agentTag = active?.agentLabel?.trim()?.takeIf { it.isNotEmpty() } ?: provider
    return "$modelDisplay · $agentTag"
}
