package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.keycode.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

@Immutable
data class SubagentCapsuleEntry(
    val childId: String,
    val label: String,
    val status: String, // "running" | "completed" | "error"
) {
    val isRunning: Boolean get() = status == "running"
    val isError: Boolean get() = status == "error"
}

@Immutable
data class QueuedMessageItem(
    val id: String,
    val text: String,
    val attachments: List<AttachmentRef> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

/** 从历史消息与实时流工具调用中去重提取子代理会话摘要（运行中的优先排在最前）。 */
internal fun extractSubagentEntries(
    messages: List<ThreadMessage>,
    liveToolCalls: List<ToolCallRecord>,
): List<SubagentCapsuleEntry> {
    val byId = LinkedHashMap<String, SubagentCapsuleEntry>()
    fun ingest(tc: ToolCallRecord) {
        if (tc.taskKind != "subagent") return
        val id = tc.taskId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val label = tc.taskLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: tc.argsSummary.trim().take(28).ifBlank { "子代理 ${id.take(6)}" }
        val existing = byId[id]
        val nextStatus = when {
            tc.status == "running" -> "running"
            tc.status == "error" -> "error"
            existing?.status == "running" && tc.status == "completed" -> "completed"
            else -> tc.status
        }
        byId[id] = SubagentCapsuleEntry(
            childId = id,
            label = if (label.isNotBlank()) label else existing?.label ?: id.take(8),
            status = nextStatus,
        )
    }
    messages.forEach { msg -> msg.toolCalls.forEach(::ingest) }
    liveToolCalls.forEach(::ingest)
    return byId.values.sortedWith(
        compareByDescending<SubagentCapsuleEntry> { it.isRunning }
            .thenByDescending { it.isError },
    )
}

enum class ExpandedCapsuleDrawer { NONE, TODO, SUBAGENTS, QUEUE }

/**
 * 悬浮抽屉宿主页（Todo / 子代理 / 排队发送）：
 * 放置在 `bottomBarHeightPx` 测量容器之外，以液态玻璃卡片从胶囊处向上绽放浮在对话上方，
 * 展开与收起绝不抬高对话内容，也绝不触发 LazyColumn 底部重排抖动。
 */
@Composable
fun ComposerExpandedDrawerHost(
    expandedDrawer: ExpandedCapsuleDrawer,
    onCollapse: () -> Unit,
    todos: List<TodoItem>,
    subagents: List<SubagentCapsuleEntry>,
    queuedMessages: List<QueuedMessageItem>,
    onOpenSubagent: (String) -> Unit,
    onSendQueuedNow: (QueuedMessageItem) -> Unit,
    onEditQueued: (QueuedMessageItem) -> Unit,
    onRemoveQueued: (QueuedMessageItem) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionScheduler = LocalMotionScheduler.current
    LaunchedEffect(expandedDrawer) {
        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
    }
    val bloomOrigin = TransformOrigin(0.24f, 1f)
    val enterAnim =
        expandVertically(
            expandFrom = Alignment.Bottom,
            animationSpec = MotionTokens.SheetExpandSpring,
        ) +
            scaleIn(
                initialScale = 0.94f,
                transformOrigin = bloomOrigin,
                animationSpec = MotionTokens.ScaleRevealSpring,
            ) +
            fadeIn(tween(180, easing = FastOutSlowInEasing))
    val exitAnim =
        shrinkVertically(
            shrinkTowards = Alignment.Bottom,
            animationSpec = MotionTokens.SheetCollapseSpring,
        ) +
            scaleOut(
                targetScale = 0.96f,
                transformOrigin = bloomOrigin,
                animationSpec = tween(150, easing = FastOutSlowInEasing),
            ) +
            fadeOut(tween(130, easing = FastOutSlowInEasing))

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        AnimatedVisibility(
            visible = expandedDrawer == ExpandedCapsuleDrawer.TODO && todos.isNotEmpty(),
            enter = enterAnim,
            exit = exitAnim,
        ) {
            TodoListCard(
                todos = todos,
                floatingGlass = true,
                onRequestCollapse = onCollapse,
            )
        }

        AnimatedVisibility(
            visible = expandedDrawer == ExpandedCapsuleDrawer.SUBAGENTS && subagents.isNotEmpty(),
            enter = enterAnim,
            exit = exitAnim,
        ) {
            SubagentCapsuleDrawer(
                subagents = subagents,
                onSelect = { entry ->
                    onCollapse()
                    onOpenSubagent(entry.childId)
                },
            )
        }

        AnimatedVisibility(
            visible = expandedDrawer == ExpandedCapsuleDrawer.QUEUE && queuedMessages.isNotEmpty(),
            enter = enterAnim,
            exit = exitAnim,
        ) {
            ComposerQueuePanel(
                items = queuedMessages,
                onSendNow = onSendQueuedNow,
                onEdit = onEditQueued,
                onRemove = onRemoveQueued,
                onClearAll = onClearQueue,
            )
        }
    }
}

/**
 * 输入框上方紧凑悬浮胶囊行（固定单行高度，归属底部常驻 Dock 测量）：
 * 点击任意胶囊只切换上方的 [ComposerExpandedDrawerHost]，不改变 Dock 高度。
 */
@Composable
fun ComposerFloatingCapsulesRow(
    expandedDrawer: ExpandedCapsuleDrawer,
    onChangeDrawer: (ExpandedCapsuleDrawer) -> Unit,
    todos: List<TodoItem>,
    subagents: List<SubagentCapsuleEntry>,
    queuedMessages: List<QueuedMessageItem>,
    onOpenSubagent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (todos.isEmpty() && subagents.isEmpty() && queuedMessages.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    if (expandedDrawer == ExpandedCapsuleDrawer.TODO && todos.isEmpty()) {
        onChangeDrawer(ExpandedCapsuleDrawer.NONE)
    }
    if (expandedDrawer == ExpandedCapsuleDrawer.SUBAGENTS && subagents.isEmpty()) {
        onChangeDrawer(ExpandedCapsuleDrawer.NONE)
    }
    if (expandedDrawer == ExpandedCapsuleDrawer.QUEUE && queuedMessages.isEmpty()) {
        onChangeDrawer(ExpandedCapsuleDrawer.NONE)
    }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 3.dp)
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (todos.isNotEmpty()) {
            val done = todos.count { it.status == "completed" }
            val allDone = done >= todos.size
            val active = todos.firstOrNull { it.status == "in_progress" }
            val label =
                when {
                    allDone -> "Todo $done/${todos.size} 已完成"
                    active != null -> "Todo $done/${todos.size} · ${active.activeForm.ifBlank { active.subject }}"
                    else -> "Todo $done/${todos.size}"
                }
            FloatingCapsulePill(
                text = label,
                accent = if (allDone) palette.success else palette.accent,
                selected = expandedDrawer == ExpandedCapsuleDrawer.TODO,
                leading = {
                    if (allDone) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = palette.success,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        KcIcon(
                            resId = R.drawable.ic_tree_todo,
                            size = 14.5.dp,
                            tint = palette.accent,
                        )
                    }
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChangeDrawer(
                        if (expandedDrawer == ExpandedCapsuleDrawer.TODO) {
                            ExpandedCapsuleDrawer.NONE
                        } else {
                            ExpandedCapsuleDrawer.TODO
                        },
                    )
                },
            )
        }

        if (subagents.isNotEmpty()) {
            val runningCount = subagents.count { it.isRunning }
            val label =
                when {
                    runningCount > 0 -> "子代理 $runningCount 运行中"
                    subagents.size == 1 -> "子代理 · ${subagents.first().label}"
                    else -> "子代理 (${subagents.size})"
                }
            FloatingCapsulePill(
                text = label,
                accent = if (runningCount > 0) palette.accent else palette.secondaryText,
                selected = expandedDrawer == ExpandedCapsuleDrawer.SUBAGENTS,
                leading = {
                    if (runningCount > 0) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            color = palette.accent,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        KcIcon(
                            resId = R.drawable.ic_tree_subagent,
                            size = 14.5.dp,
                            tint = palette.accent,
                        )
                    }
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (subagents.size == 1) {
                        onOpenSubagent(subagents.first().childId)
                    } else {
                        onChangeDrawer(
                            if (expandedDrawer == ExpandedCapsuleDrawer.SUBAGENTS) {
                                ExpandedCapsuleDrawer.NONE
                            } else {
                                ExpandedCapsuleDrawer.SUBAGENTS
                            },
                        )
                    }
                },
            )
        }

        if (queuedMessages.isNotEmpty()) {
            FloatingCapsulePill(
                text = "排队发送 (${queuedMessages.size})",
                accent = palette.warning,
                selected = expandedDrawer == ExpandedCapsuleDrawer.QUEUE,
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Queue,
                        contentDescription = null,
                        tint = palette.warning,
                        modifier = Modifier.size(14.dp),
                    )
                },
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChangeDrawer(
                        if (expandedDrawer == ExpandedCapsuleDrawer.QUEUE) {
                            ExpandedCapsuleDrawer.NONE
                        } else {
                            ExpandedCapsuleDrawer.QUEUE
                        },
                    )
                },
            )
        }
    }
}

/** 兼容入口：统一组合抽屉宿主页与胶囊行。 */
@Composable
fun ComposerFloatingCapsulesBar(
    todos: List<TodoItem>,
    subagents: List<SubagentCapsuleEntry>,
    queuedMessages: List<QueuedMessageItem>,
    onOpenSubagent: (String) -> Unit,
    onSendQueuedNow: (QueuedMessageItem) -> Unit,
    onEditQueued: (QueuedMessageItem) -> Unit,
    onRemoveQueued: (QueuedMessageItem) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (todos.isEmpty() && subagents.isEmpty() && queuedMessages.isEmpty()) return
    var expandedDrawer by rememberSaveable { mutableStateOf(ExpandedCapsuleDrawer.NONE) }
    Column(modifier = modifier.fillMaxWidth()) {
        ComposerExpandedDrawerHost(
            expandedDrawer = expandedDrawer,
            onCollapse = { expandedDrawer = ExpandedCapsuleDrawer.NONE },
            todos = todos,
            subagents = subagents,
            queuedMessages = queuedMessages,
            onOpenSubagent = onOpenSubagent,
            onSendQueuedNow = onSendQueuedNow,
            onEditQueued = onEditQueued,
            onRemoveQueued = onRemoveQueued,
            onClearQueue = onClearQueue,
        )
        ComposerFloatingCapsulesRow(
            expandedDrawer = expandedDrawer,
            onChangeDrawer = { expandedDrawer = it },
            todos = todos,
            subagents = subagents,
            queuedMessages = queuedMessages,
            onOpenSubagent = onOpenSubagent,
        )
    }
}

@Composable
private fun FloatingCapsulePill(
    text: String,
    accent: Color,
    selected: Boolean,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(999.dp)
    val base = if (selected) accent else palette.card

    Row(
        modifier = Modifier
            .springPress(0.95f)
            .liquidGlassPill(
                shape = shape,
                dark = dark,
                baseColor = base,
                enableLens = false,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading()
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val chevronRotation by animateFloatAsState(
            targetValue = if (selected) 180f else 0f,
            animationSpec = MotionTokens.MicroSpring,
            label = "capsule-pill-chevron",
        )
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = palette.mutedText,
            modifier =
                Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = chevronRotation },
        )
    }
}

@Composable
private fun SubagentCapsuleDrawer(
    subagents: List<SubagentCapsuleEntry>,
    onSelect: (SubagentCapsuleEntry) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassPopover(
                shape = shape,
                dark = dark,
                baseColor = palette.card,
            )
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = "子代理会话 (${subagents.size})",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = palette.mutedText,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        subagents.forEachIndexed { idx, entry ->
            if (idx > 0) HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(entry) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    entry.isRunning -> CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    entry.isError -> Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier.size(16.dp),
                    )
                    else -> Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = palette.success,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when {
                        entry.isRunning -> "运行中"
                        entry.isError -> "出错"
                        else -> "查看记录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.isRunning) palette.accent else palette.mutedText,
                )
            }
        }
    }
}

@Composable
fun ComposerQueuePanel(
    items: List<QueuedMessageItem>,
    onSendNow: (QueuedMessageItem) -> Unit,
    onEdit: (QueuedMessageItem) -> Unit,
    onRemove: (QueuedMessageItem) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassPopover(
                shape = shape,
                dark = dark,
                baseColor = palette.card,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(palette.warning),
                )
                Text(
                    text = "待发消息队列 (${items.size}) · 回合结束后自动发送",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            TextButton(onClick = onClearAll) {
                Text("清空", style = MaterialTheme.typography.labelSmall, color = palette.danger)
            }
        }

        items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${index + 1}.",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.text.ifBlank { "[${item.attachments.size} 个附件]" },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.foreground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.attachments.isNotEmpty() && item.text.isNotBlank()) {
                        Text(
                            text = "+ ${item.attachments.size} 个附件",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
                IconButton(onClick = { onSendNow(item) }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "立即发送",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = { onEdit(item) }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "放回编辑",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = { onRemove(item) }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "移除",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
