package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Refresh
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.AgyQuotaGroup
import dev.keycode.app.data.ProcessReportResponse
import dev.keycode.app.data.ThreadSwarmSummary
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPhysics
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

val LocalLiveSubagentsById = androidx.compose.runtime.compositionLocalOf<Map<String, dev.keycode.app.data.AgySubagentSummary>> {
    emptyMap()
}

@Immutable
data class SubagentCapsuleEntry(
    val childId: String,
    val label: String,
    val status: String, // "running" | "completed" | "error" | "killed"
    val depth: Int = 1,
    val stepCount: Int = 0,
    val hasTranscript: Boolean = true,
) {
    val isRunning: Boolean get() = status == "running"
    val isError: Boolean get() = status == "error"
    val isKilled: Boolean get() = status == "killed"
}

@Immutable
data class QueuedMessageItem(
    val id: String,
    val text: String,
    val mode: String = "follow_up",
    val attachments: List<AttachmentRef> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

/** 从历史消息与实时流工具调用中去重提取子代理会话摘要（运行中的优先排在最前；同时支持 Agy 与 Pi 子代理）。 */
internal fun extractSubagentEntries(
    messages: List<ThreadMessage>,
    liveToolCalls: List<ToolCallRecord>,
): List<SubagentCapsuleEntry> {
    val byId = LinkedHashMap<String, SubagentCapsuleEntry>()
    fun ingest(tc: ToolCallRecord) {
        val isInvoke = isHubInvokeSubagentTool(tc)
        val isAux = isHubSubagentAuxTool(tc)
        if (!isInvoke && !isAux && tc.taskKind != "subagent") return
        val id = extractFallbackSubagentId(tc)?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val key = id.lowercase()
        val existing = byId[key]
        if (isAux && existing == null) return
        val label = tc.taskLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractRoleAt(tc.argsJson, 0)
            ?: tc.argsSummary.trim().take(32).ifBlank { "子代理 ${id.take(6)}" }
        val nextStatus = when {
            tc.status == "running" -> "running"
            tc.status == "error" -> "error"
            isInvoke && tc.resultText?.contains("Running in background", ignoreCase = true) == true -> "running"
            existing?.status == "running" && tc.status == "completed" -> "completed"
            else -> tc.status
        }
        byId[key] = SubagentCapsuleEntry(
            childId = id,
            label = if (isInvoke && label.isNotBlank()) label else existing?.label ?: label.ifBlank { id.take(8) },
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

/**
 * 将工具调用提取的子代理条目与 Daemon `/api/threads/:id/subagents` 的实时 DB 状态合并：
 * - 修复 `invoke_subagent` 异步立即返回后工具调用变 completed、但子代理仍在后台运行的失真问题；
 * - 自动纳入 `swarm` / `run_workflow` / 嵌套子孙代理，并保留 `invoke_subagent` 里的角色名与层级深度。
 */
internal fun mergeSubagentEntries(
    toolEntries: List<SubagentCapsuleEntry>,
    liveSubagents: List<dev.keycode.app.data.AgySubagentSummary>,
): List<SubagentCapsuleEntry> {
    if (liveSubagents.isEmpty()) return toolEntries
    val merged = LinkedHashMap<String, SubagentCapsuleEntry>()
    toolEntries.forEach { entry ->
        merged[entry.childId.lowercase()] = entry
    }
    liveSubagents.forEach { live ->
        val id = live.childId.trim().lowercase()
        if (id.isEmpty()) return@forEach
        val existing = merged[id]
        val resolvedStatus = when {
            live.killed || live.status == "killed" -> "killed"
            live.status == "running" -> "running"
            live.status == "failed" -> "error"
            live.status == "completed" -> "completed"
            else -> existing?.status ?: "completed"
        }
        val bestLabel = existing?.label?.takeIf {
            it.isNotBlank() && !it.startsWith("联系子代理") && !it.startsWith("管理子代理")
        }
            ?: live.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: live.agentName?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.label?.takeIf { it.isNotBlank() }
            ?: "子代理 ${id.take(6)}"
        merged[id] = SubagentCapsuleEntry(
            childId = live.childId.trim(),
            label = bestLabel,
            status = resolvedStatus,
            depth = live.depth.coerceAtLeast(1),
            stepCount = live.stepCount,
            hasTranscript = live.hasTranscript,
        )
    }
    return merged.values.sortedWith(
        compareByDescending<SubagentCapsuleEntry> { it.isRunning }
            .thenByDescending { it.isError }
            .thenBy { it.depth },
    )
}

enum class ExpandedCapsuleDrawer { NONE, TODO, SUBAGENTS, QUEUE, QUOTA }

/**
 * 悬浮抽屉宿主页（Todo / 子代理 / 排队发送 / 账号配额详单）：
 * 放置在 `bottomBarHeightPx` 测量容器之外，以液态玻璃卡片从胶囊/眉栏处向上绽放浮在对话上方，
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
    agyAccountInfo: AgyAccountInfo? = null,
    activeModelId: String? = null,
    agyQuotaRefreshing: Boolean = false,
    onRefreshAgyQuota: (() -> Unit)? = null,
    onOpenFullQuotaSheet: (() -> Unit)? = null,
    processReport: ProcessReportResponse? = null,
    recyclingProcesses: Boolean = false,
    onRefreshProcesses: (() -> Unit)? = null,
    onRecycleIdleProcesses: (() -> Unit)? = null,
    swarmSummary: ThreadSwarmSummary? = null,
    onOpenSwarmBoard: (() -> Unit)? = null,
    showBottomTodoDrawer: Boolean = false,
    showBottomSubagentDrawer: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val motionScheduler = LocalMotionScheduler.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val activeDrawer = when {
        showBottomTodoDrawer && expandedDrawer == ExpandedCapsuleDrawer.TODO && todos.isNotEmpty() -> ExpandedCapsuleDrawer.TODO
        showBottomSubagentDrawer && expandedDrawer == ExpandedCapsuleDrawer.SUBAGENTS && subagents.isNotEmpty() -> ExpandedCapsuleDrawer.SUBAGENTS
        expandedDrawer == ExpandedCapsuleDrawer.QUEUE && queuedMessages.isNotEmpty() -> ExpandedCapsuleDrawer.QUEUE
        expandedDrawer == ExpandedCapsuleDrawer.QUOTA && agyAccountInfo != null -> ExpandedCapsuleDrawer.QUOTA
        else -> ExpandedCapsuleDrawer.NONE
    }
    var lastRenderedDrawer by remember { mutableStateOf(ExpandedCapsuleDrawer.NONE) }
    if (activeDrawer != ExpandedCapsuleDrawer.NONE) {
        lastRenderedDrawer = activeDrawer
    }
    val dragOffsetY = remember { Animatable(0f) }
    var drawerHeightPx by remember { mutableIntStateOf(0) }
    val dismissThresholdPx = with(density) { 56.dp.toPx() }
    val upwardRubberLimitPx = with(density) { 22.dp.toPx() }
    val dismissOutSpring = remember {
        spring<Float>(
            dampingRatio = 0.94f,
            stiffness = 520f,
            visibilityThreshold = 4f,
        )
    }

    LaunchedEffect(activeDrawer) {
        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
        if (activeDrawer == ExpandedCapsuleDrawer.NONE) {
            dragOffsetY.snapTo(0f)
        }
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

    // 切换 Todo / 子代理 / 队列 / 配额面板时使用 animateContentSize 平滑变形（规避温驻壳层内 LookaheadScope 崩溃），
    // 并支持下滑实时跟手与松手末速继承关闭/弹回。
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        AnimatedVisibility(
            visible = activeDrawer != ExpandedCapsuleDrawer.NONE,
            enter = enterAnim,
            exit = exitAnim,
        ) {
            val drawerToDisplay = if (activeDrawer != ExpandedCapsuleDrawer.NONE) activeDrawer else lastRenderedDrawer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                    .onSizeChanged { drawerHeightPx = it.height }
                        .pointerInput(drawerHeightPx, onCollapse) {
                            var rawDragY = 0f
                            var seededStart = false
                            val velocityTracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = {
                                    rawDragY = dragOffsetY.value
                                    seededStart = false
                                    velocityTracker.resetTracking()
                                    GlassMotion.beginGesture()
                                    motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 300_000_000L)
                                },
                                onDragEnd = {
                                    val vy = MotionPhysics.clampInitialVelocity(velocityTracker.calculateVelocity().y)
                                    val shouldClose = MotionPhysics.shouldDismissWithVelocity(
                                        offsetPx = dragOffsetY.value,
                                        velocityPxPerSec = vy,
                                        distanceThresholdPx = dismissThresholdPx,
                                        velocityThresholdPxPerSec = 820f,
                                    )
                                    if (shouldClose) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val targetDown = (drawerHeightPx.coerceAtLeast(220) + 32).toFloat()
                                        scope.launch {
                                            try {
                                                dragOffsetY.animateTo(
                                                    targetValue = targetDown,
                                                    animationSpec = dismissOutSpring,
                                                    initialVelocity = vy.coerceAtLeast(0f),
                                                )
                                                onCollapse()
                                            } finally {
                                                GlassMotion.endGesture()
                                            }
                                        }
                                    } else {
                                        scope.launch {
                                            try {
                                                dragOffsetY.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = MotionTokens.GestureSnapBackSpring,
                                                    initialVelocity = vy,
                                                )
                                            } finally {
                                                GlassMotion.endGesture()
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        try {
                                            dragOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = MotionTokens.GestureSnapBackSpring,
                                            )
                                        } finally {
                                            GlassMotion.endGesture()
                                        }
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    if (!seededStart) {
                                        seededStart = true
                                        velocityTracker.addPosition(change.previousUptimeMillis, Offset(0f, rawDragY))
                                    }
                                    rawDragY += dragAmount
                                    velocityTracker.addPosition(change.uptimeMillis, Offset(0f, rawDragY))
                                    val mapped = if (rawDragY >= 0f) {
                                        rawDragY
                                    } else {
                                        MotionPhysics.rubberBandOffset(
                                            rawOffsetPx = rawDragY,
                                            limitPx = upwardRubberLimitPx,
                                            coefficient = 0.40f,
                                        )
                                    }
                                    scope.launch { dragOffsetY.snapTo(mapped) }
                                },
                            )
                        }
                        .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                        .graphicsLayer {
                            val dy = dragOffsetY.value
                            if (dy > 0f) {
                                val h = drawerHeightPx.coerceAtLeast(180).toFloat()
                                val p = (dy / h).coerceIn(0f, 1f)
                                alpha = (1f - p * 0.42f).coerceIn(0.45f, 1f)
                                val s = 1f - p * 0.03f
                                scaleX = s
                                scaleY = s
                            }
                        },
                ) {
                    when (drawerToDisplay) {
                        ExpandedCapsuleDrawer.TODO -> {
                            if (todos.isNotEmpty()) {
                                TodoListCard(
                                    todos = todos,
                                    floatingGlass = true,
                                    onRequestCollapse = onCollapse,
                                )
                            }
                        }
                        ExpandedCapsuleDrawer.SUBAGENTS -> {
                            if (subagents.isNotEmpty()) {
                                SubagentCapsuleDrawer(
                                    subagents = subagents,
                                    processReport = processReport,
                                    recyclingProcesses = recyclingProcesses,
                                    onRefreshProcesses = onRefreshProcesses,
                                    onRecycleIdleProcesses = onRecycleIdleProcesses,
                                    swarmSummary = swarmSummary,
                                    onOpenSwarmBoard = if (onOpenSwarmBoard != null) {
                                        {
                                            onCollapse()
                                            onOpenSwarmBoard()
                                        }
                                    } else {
                                        null
                                    },
                                    onSelect = { entry ->
                                        onCollapse()
                                        onOpenSubagent(entry.childId)
                                    },
                                )
                            }
                        }
                        ExpandedCapsuleDrawer.QUEUE -> {
                            if (queuedMessages.isNotEmpty()) {
                                ComposerQueuePanel(
                                    items = queuedMessages,
                                    onSendNow = onSendQueuedNow,
                                    onEdit = onEditQueued,
                                    onRemove = onRemoveQueued,
                                    onClearAll = onClearQueue,
                                )
                            }
                        }
                        ExpandedCapsuleDrawer.QUOTA -> {
                            if (agyAccountInfo != null) {
                                QuotaFloatingDrawerPanel(
                                    account = agyAccountInfo,
                                    activeModelId = activeModelId,
                                    isRefreshing = agyQuotaRefreshing,
                                    onRefresh = onRefreshAgyQuota,
                                    onOpenFullSheet = {
                                        onCollapse()
                                        onOpenFullQuotaSheet?.invoke()
                                    },
                                    onCollapse = onCollapse,
                                )
                            }
                        }
                        ExpandedCapsuleDrawer.NONE -> Unit
                    }
                }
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
    showTodoPill: Boolean = false,
    showSubagentPill: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val showTodos = showTodoPill && todos.isNotEmpty()
    val showSubagents = showSubagentPill && subagents.isNotEmpty()
    if (!showTodos && !showSubagents && queuedMessages.isEmpty()) return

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
                .padding(start = 10.dp, end = 10.dp, top = 3.dp, bottom = 3.dp)
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showTodos) {
            val summary = summarizeTodoList(todos)
            val active = summary.activeItem
            val label =
                when {
                    summary.hasFailed -> "Todo ${summary.resolved}/${summary.total} · ${summary.failed} 失败"
                    summary.isAllResolved && summary.skipped > 0 -> "Todo ${summary.resolved}/${summary.total} · ${summary.skipped} 跳过"
                    summary.isAllResolved -> "Todo ${summary.resolved}/${summary.total} 已完成"
                    active != null -> "Todo ${summary.resolved}/${summary.total} · ${active.activeForm.ifBlank { active.subject }}"
                    else -> "Todo ${summary.resolved}/${summary.total}"
                }
            val pillAccent =
                when {
                    summary.hasFailed -> palette.danger
                    summary.isAllResolved -> palette.success
                    else -> palette.accent
                }
            FloatingCapsulePill(
                text = label,
                accent = pillAccent,
                selected = expandedDrawer == ExpandedCapsuleDrawer.TODO,
                leading = {
                    when {
                        summary.hasFailed -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = palette.danger,
                            modifier = Modifier.size(14.dp),
                        )
                        summary.isAllResolved -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = palette.success,
                            modifier = Modifier.size(14.dp),
                        )
                        else -> KcIcon(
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

        if (showSubagents) {
            val runningCount = subagents.count { it.isRunning }
            val label =
                when {
                    runningCount > 0 && subagents.size == 1 -> "子代理运行中 · ${subagents.first().label}"
                    runningCount > 0 -> "子代理 $runningCount 运行中"
                    subagents.size == 1 -> "历史子代理 · ${subagents.first().label}"
                    else -> "历史子代理 (${subagents.size})"
                }
            FloatingCapsulePill(
                text = label,
                accent = if (runningCount > 0) palette.accent else palette.mutedText,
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
                            tint = palette.mutedText,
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
            .widthIn(max = 310.dp)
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
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
            ),
            color = palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        val chevronRotationState = animateFloatAsState(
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
                    .graphicsLayer { rotationZ = chevronRotationState.value },
        )
    }
}

@Composable
internal fun SubagentCapsuleDrawer(
    subagents: List<SubagentCapsuleEntry>,
    processReport: ProcessReportResponse?,
    recyclingProcesses: Boolean,
    onRefreshProcesses: (() -> Unit)?,
    onRecycleIdleProcesses: (() -> Unit)?,
    onSelect: (SubagentCapsuleEntry) -> Unit,
    swarmSummary: ThreadSwarmSummary? = null,
    onOpenSwarmBoard: (() -> Unit)? = null,
    embedded: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(22.dp)
    val runningCount = subagents.count { it.isRunning }
    val doneCount = subagents.size - runningCount

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (embedded) {
                    Modifier.padding(top = 2.dp, bottom = 4.dp)
                } else {
                    Modifier
                        .liquidGlassPopover(
                            shape = shape,
                            dark = dark,
                            baseColor = palette.card,
                        )
                        .padding(vertical = 8.dp)
                },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (runningCount > 0) {
                    "子代理 · $runningCount 运行中 · $doneCount 已完成"
                } else {
                    "历史子代理记录 ($doneCount 已完成 · 无活跃进程)"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (runningCount > 0) palette.accent else palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onRefreshProcesses != null) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新宿主机进程状态",
                    tint = palette.mutedText,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRefreshProcesses),
                )
            }
        }

        if (swarmSummary != null && onOpenSwarmBoard != null) {
            val swarmAccent = when {
                swarmSummary.hasAlert -> palette.warning
                swarmSummary.active -> palette.success
                else -> palette.accent
            }
            val swarmLine = buildString {
                append(swarmSummary.title.ifBlank { "Swarm 蜂群" })
                append(" · ")
                if (swarmSummary.workingCount > 0) {
                    append("${swarmSummary.workingCount}/${swarmSummary.effectiveTotalWorkers} 运行中")
                } else if (swarmSummary.hasAlert) {
                    append("需关注")
                } else {
                    append("${swarmSummary.effectiveTotalWorkers} 成员")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(swarmAccent.copy(alpha = 0.12f))
                    .border(0.6.dp, swarmAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenSwarmBoard)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = swarmAccent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = swarmLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "打开看板 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = swarmAccent,
                )
            }
        }

        // 宿主机代理与子代理进程树实时状态、自动回收策略与一键回收条
        if (processReport != null) {
            val rssMb = processReport.totalRssBytes / (1024.0 * 1024.0)
            val rssLabel = if (rssMb >= 1024.0) {
                String.format(java.util.Locale.US, "%.2f GB", rssMb / 1024.0)
            } else {
                String.format(java.util.Locale.US, "%.0f MB", rssMb)
            }
            val autoPolicy = processReport.autoRecycle
            val autoSubtitle = autoPolicy?.let { p ->
                val subMin = (p.subagentIdleReapMs / 60_000L).coerceAtLeast(1L)
                val base = "自动回收：空闲 ${subMin}m 释放 · 温热上限 ${p.maxIdleAgySessions}"
                if (p.autoRecycledSessions > 0) {
                    val savedMb = p.autoReclaimedRssBytes / (1024.0 * 1024.0)
                    "$base · 已回收 ${p.autoRecycledSessions} 次（约 ${String.format(java.util.Locale.US, "%.0f", savedMb)} MB）"
                } else {
                    base
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = 0.72f))
                    .border(0.6.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = if (processReport.idleSessions > 0) palette.accent else palette.mutedText,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "宿主机进程 ${processReport.totalProcesses} 个 · $rssLabel（${processReport.idleSessions} 空闲）",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onRecycleIdleProcesses != null) {
                        val canRecycle = processReport.idleSessions > 0 && !recyclingProcesses
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (canRecycle) palette.accentSoft else palette.card.copy(alpha = 0.6f),
                                )
                                .border(
                                    0.6.dp,
                                    if (canRecycle) palette.accent.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.4f),
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable(enabled = canRecycle, onClick = onRecycleIdleProcesses)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (recyclingProcesses) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.5.dp,
                                    color = palette.accent,
                                    modifier = Modifier.size(11.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = null,
                                    tint = if (canRecycle) palette.accent else palette.mutedText,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                            Text(
                                text = if (processReport.idleSessions > 0) "回收空闲" else "已精简",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = if (canRecycle) palette.accent else palette.mutedText,
                            )
                        }
                    }
                }
                if (autoSubtitle != null) {
                    Text(
                        text = autoSubtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                        color = palette.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState()),
        ) {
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
                    if (entry.depth > 1) {
                        Text(
                            text = "L${entry.depth}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.accentSoft)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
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
                            entry.isRunning -> if (entry.stepCount > 0) "运行中 · ${entry.stepCount}步" else "运行中"
                            entry.isKilled -> "已终止"
                            entry.isError -> "出错"
                            !entry.hasTranscript -> "初始化"
                            entry.stepCount > 0 -> "${entry.stepCount}步 · 查看"
                            else -> "查看记录"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            entry.isRunning -> palette.accent
                            entry.isKilled -> palette.warning
                            entry.isError -> palette.danger
                            else -> palette.mutedText
                        },
                    )
                }
            }
        }

        if (footer != null) {
            HorizontalDivider(
                color = palette.separator.copy(alpha = 0.45f),
                thickness = 0.6.dp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                footer()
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

/**
 * 方案 V1 原地展开的双组配额液态玻璃抽屉：
 * 展示当前账号（及套餐档位）、Gemini 与 Claude/GPT 双组的 5h / 周双进度条与重置倒计时，
 * 并高亮标注当前会话所用的模型组，支持一键刷新与跳转完整多账号管理。
 */
@Composable
private fun QuotaFloatingDrawerPanel(
    account: AgyAccountInfo,
    activeModelId: String?,
    isRefreshing: Boolean,
    onRefresh: (() -> Unit)?,
    onOpenFullSheet: () -> Unit,
    onCollapse: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val quota = account.quota
    val activeGroup = resolveActiveAgyQuotaGroup(quota, activeModelId)
    val checkedAgo = formatQuotaCheckedAgo(quota?.checkedAt)
    val fgPrimary = palette.foreground
    val fgMuted = palette.mutedText

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidGlassPopover(
                shape = RoundedCornerShape(22.dp),
                dark = dark,
                baseColor = palette.card,
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // 顶部账号头 + 刷新 / 切账号快捷按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = account.displayName().substringBefore('@'),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = fgPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    quota?.planTier?.takeIf { it.isNotBlank() }?.let { rawTier ->
                        val shortTier = when {
                            rawTier.contains("ultra", ignoreCase = true) -> "ULTRA"
                            rawTier.contains("pro", ignoreCase = true) -> "PRO"
                            else -> rawTier.take(10).uppercase()
                        }
                        QuotaPill(
                            text = shortTier,
                            bg = palette.accentSoft,
                            fg = palette.accent,
                        )
                    }
                }
                if (checkedAgo != null) {
                    Text(
                        text = checkedAgo,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                        ),
                        color = fgMuted,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (onRefresh != null) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.cardAlt.copy(alpha = 0.85f))
                            .border(
                                width = 0.6.dp,
                                color = palette.border,
                                shape = CircleShape,
                            )
                            .clickable(enabled = !isRefreshing) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRefresh()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                strokeWidth = 1.6.dp,
                                color = fgPrimary,
                                modifier = Modifier.size(11.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "刷新额度",
                                tint = fgPrimary,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        Text(
                            text = "刷新",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = fgPrimary,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .border(
                            width = 0.6.dp,
                            color = palette.accent.copy(alpha = 0.32f),
                            shape = CircleShape,
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenFullSheet()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "全账号 ›",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.accent,
                    )
                }
            }
        }

        // 各模型组双窗口详单（5小时 + 周额度）
        val groups = quota?.groups.orEmpty()
        if (groups.isEmpty()) {
            val statusMsg = when {
                isRefreshing -> "正在查询官方配额…"
                !quota?.error.isNullOrBlank() -> "查询异常：${quota?.error}"
                else -> "暂无本地配额缓存，点击右上角刷新"
            }
            Text(
                text = statusMsg,
                style = MaterialTheme.typography.bodySmall,
                color = if (!quota?.error.isNullOrBlank()) palette.warning else palette.mutedText,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.cardAlt.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        } else {
            groups.forEach { group ->
                val isCurrentGroup = activeGroup?.displayName == group.displayName
                QuotaDrawerGroupBlock(
                    group = group,
                    isCurrent = isCurrentGroup,
                    dark = dark,
                )
            }
        }

        // AI 积分（若存在）+ 底部收起轻提示
        val credits = quota?.credits.orEmpty()
        if (credits.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                credits.forEach { c ->
                    val label = if (c.creditType.equals("GOOGLE_ONE_AI", ignoreCase = true)) "AI 积分" else c.creditType
                    QuotaPill(
                        text = "$label: ${c.creditAmount ?: "0"}",
                        bg = palette.cardAlt.copy(alpha = 0.72f),
                        fg = palette.secondaryText,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "收起",
                    style = MaterialTheme.typography.labelSmall,
                    color = fgMuted,
                    modifier = Modifier.clickable(onClick = onCollapse),
                )
            }
        }
    }
}

@Composable
private fun QuotaDrawerGroupBlock(
    group: AgyQuotaGroup,
    isCurrent: Boolean,
    dark: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    val b5h = group.buckets.firstOrNull { it.window.equals("5h", ignoreCase = true) }
    val bWk = group.buckets.firstOrNull { it.window.equals("weekly", ignoreCase = true) }
    val minFrac = group.buckets.minOfOrNull { it.remainingFraction }
    val fgPrimary = palette.foreground
    val fgMuted = palette.mutedText

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = if (dark) 0.50f else 0.72f))
            .border(
                width = if (isCurrent) 0.9.dp else 0.5.dp,
                color = if (isCurrent) palette.accent.copy(alpha = 0.45f) else palette.border,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = group.displayName,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                ),
                color = fgPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isCurrent) {
                QuotaPill(
                    text = "当前会话模型",
                    bg = palette.accentSoft,
                    fg = palette.accent,
                )
            } else if (minFrac != null) {
                Text(
                    text = "瓶颈 ${formatQuotaPercent(minFrac)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, fontSize = 10.sp),
                    color = fgMuted,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val bucketsToShow = buildList {
                if (b5h != null) add("5小时窗口" to b5h)
                if (bWk != null) add("周额度" to bWk)
                if (isEmpty()) {
                    group.buckets.take(2).forEach { add(formatQuotaWindowLabel(it.window) to it) }
                }
            }
            bucketsToShow.forEach { (label, bucket) ->
                val frac = bucket.remainingFraction.coerceIn(0.0, 1.0)
                val tone = quotaLevelColor(frac, palette)
                val resetText = formatQuotaResetCountdown(bucket.resetTime) ?: if (frac >= 0.995) "满额待用" else "—"
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                            ),
                            color = fgMuted,
                        )
                        Text(
                            text = formatQuotaPercent(frac),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                fontSize = 11.5.sp,
                            ),
                            color = tone,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(palette.card.copy(alpha = 0.85f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac.toFloat().coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(tone),
                        )
                    }
                    Text(
                        text = resetText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                        ),
                        color = fgMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
