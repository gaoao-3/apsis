package dev.keycode.app.ui.screens

import androidx.compose.runtime.Immutable
import dev.keycode.app.data.LiveStreamState
import dev.keycode.app.data.MessageUsage
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord

/**
 * 聊天时间线项目：将同一回合内连续的多条 assistant 思考/工具步骤聚合为单个 [AssistantTurn]，
 * 彻底消除“每调一次工具就重复模型头 + token 统计 + 复制按钮”的视觉噪音。
 */
@Immutable
internal sealed interface ChatTimelineItem {
    val stableKey: String

    @Immutable
    data class UserMessage(
        val message: ThreadMessage,
    ) : ChatTimelineItem {
        override val stableKey: String = "user:${message.id}"
    }

    @Immutable
    data class SystemMessage(
        val message: ThreadMessage,
    ) : ChatTimelineItem {
        override val stableKey: String = "system:${message.id}"
    }

    @Immutable
    data class AssistantTurn(
        val id: String,
        val steps: List<ExecutionStepNode>,
        val finalAnswerText: String,
        val finalAnswerMessageId: String?,
        val aggregatedUsage: TurnUsageSummary?,
        val totalThinkingSteps: Int,
        val totalToolCalls: Int,
        val totalToolDurationMs: Long,
        val failedToolCount: Int,
        val runningToolCount: Int,
        val isStreaming: Boolean = false,
        val isStreamingText: Boolean = false,
        val isStreamingThinking: Boolean = false,
        /** 被中途 Steering 插话截断的前置工具/思考尝试（无正文回答且紧随下一条用户消息）。 */
        val isSupersededBySteer: Boolean = false,
    ) : ChatTimelineItem {
        override val stableKey: String = "turn:$id"

        val hasExecutionTrace: Boolean
            get() = steps.isNotEmpty()
    }
}

/**
 * 执行树的一级步骤节点：对应 agent 循环中的单次“思考 -> 工具调用”迭代。
 */
@Immutable
internal data class ExecutionStepNode(
    val id: String,
    val stepIndex: Int,
    val thinking: String?,
    val commentaryText: String?,
    val toolCalls: List<ToolCallRecord>,
    val isLive: Boolean = false,
) {
    val hasThinking: Boolean get() = !thinking.isNullOrBlank()
    val hasCommentary: Boolean get() = !commentaryText.isNullOrBlank()
    val hasTools: Boolean get() = toolCalls.isNotEmpty()
    val hasError: Boolean get() = toolCalls.any { it.status == "error" }
    val hasRunning: Boolean get() = isLive || toolCalls.any { it.status == "running" }
    val totalDurationMs: Long get() = toolCalls.mapNotNull { it.durationMs }.sum()
}

/**
 * 单回合聚合用量：
 * - 上下文输入与缓存取回合最后一步快照（避免多步累加把 260K 上下文重复乘 N 次）；
 * - 输出 token 与费用跨步骤累加，真实反映本回合总产出。
 */
@Immutable
internal data class TurnUsageSummary(
    val latestInputTokens: Int,
    val latestCachedTokens: Int,
    val totalOutputTokens: Int,
    val totalCostUsd: Double,
    val stepCountWithUsage: Int,
)

/**
 * 将原始 [ThreadMessage] 列表及可选的实时 [LiveStreamState] 归并成树状时间线：
 * 1. 过滤完全空洞的 assistant 占位消息（无文本、无思考、无工具）；
 * 2. 两条非 assistant 消息（user / system）之间连续的所有 assistant 消息合并为一个 [ChatTimelineItem.AssistantTurn]；
 * 3. 若当前正在流式输出，将 [liveStream] 无缝挂载到最后一个进行中的 [AssistantTurn]（或新开回合），
 *    保证多步代理循环期间只呈现一棵持续生长的执行树，结束时无闪烁跳动。
 */
internal fun buildChatTimeline(
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState? = null,
): List<ChatTimelineItem> {
    // 1. 按非空消息 ID 去重（保留最后一条），防止快照合并/事件竞态把同一条消息拼进时间线两次。
    val dedupedMessages =
        if (messages.size <= 1) {
            messages
        } else {
            val lastIndexById = HashMap<String, Int>(messages.size)
            messages.forEachIndexed { idx, msg ->
                if (msg.id.isNotBlank()) lastIndexById[msg.id] = idx
            }
            messages.filterIndexed { idx, msg ->
                msg.id.isBlank() || lastIndexById[msg.id] == idx
            }
        }

    // 2. 若 liveStream.activeMessageId 对应的助手消息已落盘且其后已出现新的 user/system 消息
    //   （例如用户在 Swarm 唤醒或上一轮刚结束时发送新消息），该 liveStream 属于旧回合残留，必须丢弃，
    //    避免在用户消息后再次发出同 key 的 AssistantTurn 触发 LazyColumn duplicate key 闪退。
    val activeLiveId = liveStream?.activeMessageId?.takeIf { it.isNotBlank() }
    val effectiveLiveStream =
        if (liveStream == null || activeLiveId == null) {
            liveStream
        } else {
            val existingIdx = dedupedMessages.indexOfLast { it.id == activeLiveId }
            val supersededByBoundary =
                existingIdx >= 0 &&
                    (existingIdx + 1 until dedupedMessages.size).any { idx ->
                        val role = dedupedMessages[idx].role
                        role == "user" || role == "system"
                    }
            if (supersededByBoundary) null else liveStream
        }

    val result = ArrayList<ChatTimelineItem>(dedupedMessages.size + 1)
    val assistantBuffer = ArrayList<ThreadMessage>(8)

    fun flushAssistantBuffer(attachLive: LiveStreamState?) {
        if (assistantBuffer.isEmpty() && attachLive == null) return
        val turn = buildAssistantTurn(
            messages = assistantBuffer.toList(),
            liveStream = attachLive,
            fallbackId = "live-turn-${result.size}",
        )
        if (turn != null) {
            result.add(turn)
        }
        assistantBuffer.clear()
    }

    for (msg in dedupedMessages) {
        when (msg.role) {
            "user" -> {
                flushAssistantBuffer(attachLive = null)
                result.add(ChatTimelineItem.UserMessage(msg))
            }

            "system" -> {
                flushAssistantBuffer(attachLive = null)
                result.add(ChatTimelineItem.SystemMessage(msg))
            }

            else -> {
                val emptyPlaceholder =
                    msg.text.isBlank() &&
                        msg.thinking.isNullOrBlank() &&
                        msg.toolCalls.isEmpty()
                if (!emptyPlaceholder) {
                    assistantBuffer.add(msg)
                }
            }
        }
    }

    if (effectiveLiveStream != null) {
        // 如果尾部缓冲中已有与 liveStream.activeMessageId 同 ID 的已落盘消息，先移除避免同一步重复挂两次。
        val activeId = effectiveLiveStream.activeMessageId
        if (!activeId.isNullOrBlank()) {
            assistantBuffer.removeAll { it.id == activeId }
        }
        flushAssistantBuffer(attachLive = effectiveLiveStream)
    } else {
        flushAssistantBuffer(attachLive = null)
    }

    // 识别被用户中途 Steering 插话截断的前半段尝试（参考 t3code AttemptFoldTimelineRow）：
    // 非流式、无最终正文回答、包含执行轨迹且紧邻下一条用户消息的回合自动标记为可折叠尝试行。
    for (i in 0 until result.size - 1) {
        val cur = result[i]
        val next = result[i + 1]
        if (cur is ChatTimelineItem.AssistantTurn &&
            next is ChatTimelineItem.UserMessage &&
            !cur.isStreaming &&
            cur.finalAnswerText.isBlank() &&
            cur.hasExecutionTrace
        ) {
            result[i] = cur.copy(isSupersededBySteer = true)
        }
    }

    // 3. 兜底唯一性不变量：保证返回的每个 ChatTimelineItem.stableKey 全局唯一，
    //    即使远端推送异常数据，LazyColumn 也绝不会再因 Key "..." was already used 崩溃。
    if (result.size > 1) {
        val seenKeys = HashSet<String>(result.size * 2)
        for (i in result.indices) {
            val item = result[i]
            if (seenKeys.add(item.stableKey)) continue
            var suffix = 2
            val disambiguated: ChatTimelineItem = when (item) {
                is ChatTimelineItem.AssistantTurn -> {
                    var candidate = item.copy(id = "${item.id}#dup-$suffix")
                    while (!seenKeys.add(candidate.stableKey)) {
                        suffix += 1
                        candidate = item.copy(id = "${item.id}#dup-$suffix")
                    }
                    candidate
                }

                is ChatTimelineItem.UserMessage -> {
                    var candidate = item.copy(message = item.message.copy(id = "${item.message.id}#dup-$suffix"))
                    while (!seenKeys.add(candidate.stableKey)) {
                        suffix += 1
                        candidate = item.copy(message = item.message.copy(id = "${item.message.id}#dup-$suffix"))
                    }
                    candidate
                }

                is ChatTimelineItem.SystemMessage -> {
                    var candidate = item.copy(message = item.message.copy(id = "${item.message.id}#dup-$suffix"))
                    while (!seenKeys.add(candidate.stableKey)) {
                        suffix += 1
                        candidate = item.copy(message = item.message.copy(id = "${item.message.id}#dup-$suffix"))
                    }
                    candidate
                }
            }
            result[i] = disambiguated
        }
    }

    return result
}

private fun buildAssistantTurn(
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState?,
    fallbackId: String,
): ChatTimelineItem.AssistantTurn? {
    val isStreaming = liveStream != null
    val steps = ArrayList<ExecutionStepNode>(messages.size + if (isStreaming) 1 else 0)

    // 决定哪一条已落盘消息承担本回合的“最终正文回答”：
    // - 正在流式输出时，正文来自 liveStream.text，已落盘的所有 assistant 消息都是前置步骤；
    // - 回合已结束时，最后一条带正文的 assistant 消息（且之后没有新的工具步骤）升级为最终正文。
    val finalAnswerIndex: Int =
        if (isStreaming) {
            -1
        } else {
            val lastIdx = messages.lastIndex
            if (lastIdx >= 0 && messages[lastIdx].text.isNotBlank()) {
                lastIdx
            } else {
                -1
            }
        }

    var stepCounter = 0
    messages.forEachIndexed { idx, msg ->
        val trimmedThinking = msg.thinking?.trim()?.takeIf { it.isNotEmpty() }
        val isFinalAnswerHolder = idx == finalAnswerIndex
        val commentary =
            if (isFinalAnswerHolder) {
                null
            } else {
                msg.text.trim().takeIf { it.isNotEmpty() }
            }
        val hasStepContent = trimmedThinking != null || commentary != null || msg.toolCalls.isNotEmpty()
        if (hasStepContent) {
            stepCounter += 1
            steps.add(
                ExecutionStepNode(
                    id = msg.id,
                    stepIndex = stepCounter,
                    thinking = trimmedThinking,
                    commentaryText = commentary,
                    toolCalls = msg.toolCalls,
                    isLive = false,
                ),
            )
        }
    }

    val liveThinking = liveStream?.thinking?.trim()?.takeIf { it.isNotEmpty() }
    val liveTools = liveStream?.toolCalls.orEmpty()
    val liveText = liveStream?.text.orEmpty()
    if (liveStream != null && (liveThinking != null || liveTools.isNotEmpty())) {
        stepCounter += 1
        steps.add(
            ExecutionStepNode(
                id = liveStream.activeMessageId?.takeIf { it.isNotBlank() } ?: "live-step-$stepCounter",
                stepIndex = stepCounter,
                thinking = liveThinking,
                commentaryText = null,
                toolCalls = liveTools,
                isLive = true,
            ),
        )
    }

    val finalAnswerText =
        if (isStreaming) {
            liveText
        } else if (finalAnswerIndex >= 0) {
            messages[finalAnswerIndex].text
        } else {
            ""
        }

    val finalAnswerMessageId =
        if (isStreaming) {
            liveStream?.activeMessageId
        } else if (finalAnswerIndex >= 0) {
            messages[finalAnswerIndex].id
        } else {
            messages.lastOrNull()?.id
        }

    if (!isStreaming && steps.isEmpty() && finalAnswerText.isBlank()) {
        return null
    }

    val turnId =
        messages.firstOrNull()?.id
            ?: liveStream?.activeMessageId?.takeIf { it.isNotBlank() }
            ?: fallbackId

    val usageSummary = aggregateTurnUsage(messages.mapNotNull { it.usage })
    val totalThinkingSteps = steps.count { it.hasThinking }
    val allTools = steps.flatMap { it.toolCalls }
    val totalToolCalls = allTools.size
    val totalToolDurationMs = allTools.mapNotNull { it.durationMs }.sum()
    val failedToolCount = allTools.count { it.status == "error" }
    val runningToolCount = allTools.count { it.status == "running" }

    return ChatTimelineItem.AssistantTurn(
        id = turnId,
        steps = steps,
        finalAnswerText = finalAnswerText,
        finalAnswerMessageId = finalAnswerMessageId,
        aggregatedUsage = usageSummary,
        totalThinkingSteps = totalThinkingSteps,
        totalToolCalls = totalToolCalls,
        totalToolDurationMs = totalToolDurationMs,
        failedToolCount = failedToolCount,
        runningToolCount = runningToolCount,
        isStreaming = isStreaming,
        isStreamingText = isStreaming && liveText.isNotBlank(),
        isStreamingThinking = isStreaming && liveThinking != null && liveText.isBlank() && liveTools.isEmpty(),
    )
}

internal fun aggregateTurnUsage(usages: List<MessageUsage>): TurnUsageSummary? {
    if (usages.isEmpty()) return null
    val latest = usages.last()
    val totalOutput = usages.sumOf { it.outputTokens }
    val totalCost = usages.sumOf { it.costUsd }
    return TurnUsageSummary(
        latestInputTokens = latest.inputTokens,
        latestCachedTokens = latest.cachedTokens,
        totalOutputTokens = totalOutput,
        totalCostUsd = totalCost,
        stepCountWithUsage = usages.size,
    )
}

/**
 * Wave P6-2：在时间线项目（用户消息、系统消息、助手正文、思考、过渡说明及工具调用名称/参数/结果）中做大小写不敏感匹配，
 * 返回命中的 [ChatTimelineItem] 索引列表。
 */
internal fun findTimelineSearchMatchIndices(
    items: List<ChatTimelineItem>,
    query: String,
): List<Int> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val matches = ArrayList<Int>()
    items.forEachIndexed { idx, item ->
        val hit = when (item) {
            is ChatTimelineItem.UserMessage -> item.message.text.contains(q, ignoreCase = true)
            is ChatTimelineItem.SystemMessage -> item.message.text.contains(q, ignoreCase = true)
            is ChatTimelineItem.AssistantTurn -> {
                item.finalAnswerText.contains(q, ignoreCase = true) ||
                    item.steps.any { step ->
                        step.thinking?.contains(q, ignoreCase = true) == true ||
                            step.commentaryText?.contains(q, ignoreCase = true) == true ||
                            step.toolCalls.any { tc ->
                                tc.toolName.contains(q, ignoreCase = true) ||
                                    tc.argsSummary.contains(q, ignoreCase = true) ||
                                    tc.resultText?.contains(q, ignoreCase = true) == true
                            }
                    }
            }
        }
        if (hit) matches.add(idx)
    }
    return matches
}
