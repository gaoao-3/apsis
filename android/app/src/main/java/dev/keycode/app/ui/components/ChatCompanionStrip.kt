package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubSideQuestionItem
import dev.keycode.app.ui.theme.LocalKeyCodePalette

enum class ChatCompanionKind {
    SUBAGENT,
    SIDE_QUESTION,
}

enum class ChatCompanionTone {
    RUNNING,
    ATTENTION,
    READY,
}

@Immutable
data class ChatCompanionChip(
    val id: String,
    val kind: ChatCompanionKind,
    val title: String,
    val statusBadge: String,
    val tone: ChatCompanionTone,
)

internal fun isSwarmWorkerCompanionEntry(
    entry: SubagentCapsuleEntry,
    swarmMemberIds: Set<String> = emptySet(),
): Boolean {
    val normalizedId = entry.childId.trim()
    if (normalizedId.isNotEmpty() && normalizedId in swarmMemberIds) return true
    val label = entry.label.trim()
    return label.startsWith("Swarm Worker", ignoreCase = true) ||
        label.startsWith("Swarm (", ignoreCase = true)
}

/**
 * 计算顶栏下方居中浮层带（Voice 通话迷你条 / Swarm 看板胶囊 / 伴随子代理条）应为消息视口与顶部遮罩预留的净空高度（dp），
 * 防止滚动正文或 Markdown 表头直接穿插在胶囊背后造成文字重叠遮挡。
 */
internal fun resolveChatTopOverlayClearanceDp(
    hasPersistentOverlay: Boolean,
    measuredOverlayHeightDp: Float,
    topGapDp: Float = 2f,
    bottomClearanceDp: Float = 6f,
    fallbackPillHeightDp: Float = 28f,
): Float {
    if (!hasPersistentOverlay) return 0f
    val contentHeight = if (measuredOverlayHeightDp > 0.5f) measuredOverlayHeightDp else fallbackPillHeightDp
    return (topGapDp + contentHeight + bottomClearanceDp).coerceAtLeast(0f)
}

/**
 * 构建主会话顶部的「子代理 / Side Chat」伴随胶囊列表。
 * 规则：
 * 1. 任何运行中或异常的子代理始终前置露出，方便随时一键切入 transcript；
 * 2. 主会话忙碌期间同时展示刚完成的子代理，空闲且全部完成时自动折叠不占位；
 * 3. 当主会话已展示 Swarm 顶部胶囊（`excludeSwarmWorkers = true`）时，自动隐藏归属该 Swarm 的
 *    成员子代理胶囊（避免与顶部的「蜂群」胶囊重复堆叠遮挡消息区），但保留普通子代理与侧聊胶囊；
 * 4. `agy-hub` 旁路问答存在运行中或有回复记录时露出紧凑胶囊，一键打开 Side Chat。
 */
internal fun buildChatCompanionItems(
    subagents: List<SubagentCapsuleEntry>,
    sideQuestions: List<HubSideQuestionItem>,
    isThreadBusy: Boolean,
    excludeSwarmWorkers: Boolean = false,
    swarmMemberIds: Set<String> = emptySet(),
): List<ChatCompanionChip> {
    val result = mutableListOf<ChatCompanionChip>()

    val visibleSubagents = subagents.filter { entry ->
        if (excludeSwarmWorkers && isSwarmWorkerCompanionEntry(entry, swarmMemberIds)) {
            return@filter false
        }
        entry.isRunning || entry.isError || (isThreadBusy && entry.status == "completed")
    }.sortedWith(
        compareBy<SubagentCapsuleEntry>(
            {
                when {
                    it.isError -> 0
                    it.isRunning -> 1
                    else -> 2
                }
            },
            { it.depth },
        ),
    )

    for (sa in visibleSubagents.take(4)) {
        val tone = when {
            sa.isError -> ChatCompanionTone.ATTENTION
            sa.isRunning -> ChatCompanionTone.RUNNING
            else -> ChatCompanionTone.READY
        }
        val badge = when {
            sa.isError -> "异常"
            sa.isRunning -> if (sa.stepCount > 0) "运行 · ${sa.stepCount}步" else "运行中"
            else -> "已完成"
        }
        result += ChatCompanionChip(
            id = sa.childId,
            kind = ChatCompanionKind.SUBAGENT,
            title = sa.label.trim().ifBlank { "子代理" }.take(18),
            statusBadge = badge,
            tone = tone,
        )
    }

    val runningSides = sideQuestions.filter { it.status.equals("running", ignoreCase = true) }
    val activeSides = sideQuestions.filter { it.messageCount > 0 || it.lastAssistantPreview.isNotBlank() }
    if (runningSides.isNotEmpty()) {
        val first = runningSides.first()
        result += ChatCompanionChip(
            id = first.sideId,
            kind = ChatCompanionKind.SIDE_QUESTION,
            title = first.title.trim().ifBlank { "侧聊" }.take(16),
            statusBadge = if (runningSides.size > 1) "${runningSides.size} 个运行中" else "思考中",
            tone = ChatCompanionTone.RUNNING,
        )
    } else if (activeSides.isNotEmpty()) {
        val latest = activeSides.last()
        val hasError = activeSides.any { it.status.equals("error", ignoreCase = true) }
        result += ChatCompanionChip(
            id = latest.sideId,
            kind = ChatCompanionKind.SIDE_QUESTION,
            title = "侧聊",
            statusBadge = if (hasError) "有异常" else "${activeSides.size} 条",
            tone = if (hasError) ChatCompanionTone.ATTENTION else ChatCompanionTone.READY,
        )
    }

    return result
}

/**
 * P2-3：主会话顶栏下方紧凑单行伴随状态横条（无活动子代理/旁路问答时自动折叠 0dp）。
 */
@Composable
fun ChatCompanionStrip(
    items: List<ChatCompanionChip>,
    onTapSubagent: (String) -> Unit,
    onTapSideQuestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current

    AnimatedVisibility(
        visible = items.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { chip ->
                val toneColor = when (chip.tone) {
                    ChatCompanionTone.RUNNING -> palette.accent
                    ChatCompanionTone.ATTENTION -> if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
                    ChatCompanionTone.READY -> palette.success
                }
                val bg = when (chip.tone) {
                    ChatCompanionTone.RUNNING -> palette.card.copy(alpha = if (dark) 0.92f else 0.96f)
                    ChatCompanionTone.ATTENTION -> toneColor.copy(alpha = if (dark) 0.18f else 0.12f)
                    ChatCompanionTone.READY -> palette.card.copy(alpha = if (dark) 0.90f else 0.95f)
                }
                val borderColor = when (chip.tone) {
                    ChatCompanionTone.ATTENTION -> toneColor.copy(alpha = 0.55f)
                    ChatCompanionTone.RUNNING -> palette.accent.copy(alpha = 0.36f)
                    ChatCompanionTone.READY -> palette.hairline
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .border(0.75.dp, borderColor, CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            when (chip.kind) {
                                ChatCompanionKind.SUBAGENT -> onTapSubagent(chip.id)
                                ChatCompanionKind.SIDE_QUESTION -> onTapSideQuestion(chip.id)
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(toneColor),
                    )
                    Icon(
                        imageVector = when (chip.kind) {
                            ChatCompanionKind.SUBAGENT -> Icons.Rounded.AccountTree
                            ChatCompanionKind.SIDE_QUESTION -> Icons.Rounded.Forum
                        },
                        contentDescription = null,
                        tint = toneColor,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = chip.title,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = chip.statusBadge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = toneColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
