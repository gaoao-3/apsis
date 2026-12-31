package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.foundation.shape.CircleShape
import dev.keycode.app.data.ProcessReportResponse
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.R
import dev.keycode.app.data.TodoItem
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPhysics
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 共享待办汇总（对齐 Antigravity 原生 `update_steps` 五态：pending / in_progress / completed / skipped / failed）。
 */
@Immutable
internal data class TodoCardSummary(
    val total: Int,
    val completed: Int,
    val skipped: Int,
    val failed: Int,
    val inProgress: Int,
    val pending: Int,
    val activeItem: TodoItem?,
) {
    val resolved: Int get() = (completed + skipped).coerceAtMost(total)
    val unresolved: Int get() = (pending + inProgress + failed).coerceAtLeast(0)
    val isAllResolved: Boolean get() = total > 0 && failed == 0 && pending == 0 && inProgress == 0
    val hasActive: Boolean get() = inProgress > 0
    val hasFailed: Boolean get() = failed > 0
    val compactCountLabel: String get() = "$resolved/$total"
    val badgeLabel: String
        get() = when {
            failed > 0 -> "$resolved/$total · $failed 失败"
            isAllResolved && skipped > 0 -> "已结束 · $skipped 跳过"
            isAllResolved -> "全部完成"
            skipped > 0 -> "$resolved/$total · $skipped 跳过"
            else -> "$resolved/$total"
        }
}

internal fun summarizeTodoList(todos: List<TodoItem>): TodoCardSummary {
    var completed = 0
    var skipped = 0
    var failed = 0
    var inProgress = 0
    var pending = 0
    var activeItem: TodoItem? = null
    for (item in todos) {
        when (item.status) {
            "completed" -> completed += 1
            "skipped" -> skipped += 1
            "failed" -> failed += 1
            "in_progress" -> {
                inProgress += 1
                if (activeItem == null) activeItem = item
            }
            else -> pending += 1
        }
    }
    return TodoCardSummary(
        total = todos.size,
        completed = completed,
        skipped = skipped,
        failed = failed,
        inProgress = inProgress,
        pending = pending,
        activeItem = activeItem,
    )
}

/**
 * 会话里的待办清单卡片（参考 Antigravity 原生 `update_steps` 有序实况清单）：
 *
 * - **严格保持步骤原始顺序**：不打乱已完成 / 进行中 / 待处理位置，一眼看清执行脉络；
 * - **原生五态语义**：completed / in_progress / pending / skipped / failed 各有清晰图标与分段进度着色；
 * - **按需筛选与详情展开**：长清单提供「全部 / 未完」轻切换，进行中步骤自动滚动入视口，带描述或失败原因的条目支持展开阅读。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun TodoListCard(
    todos: List<TodoItem>,
    modifier: Modifier = Modifier,
    floatingGlass: Boolean = false,
    embedded: Boolean = false,
    onRequestCollapse: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    if (todos.isEmpty()) return

    val summary = remember(todos) { summarizeTodoList(todos) }
    val showFilterToggle = todos.size >= 5 && summary.resolved > 0 && summary.unresolved > 0
    var onlyUnresolved by rememberSaveable { mutableStateOf(false) }
    val effectiveOnlyUnresolved = showFilterToggle && onlyUnresolved
    val visibleTodos =
        remember(todos, effectiveOnlyUnresolved) {
            if (effectiveOnlyUnresolved) todos.filter { !it.isResolved } else todos
        }

    var expanded by rememberSaveable { mutableStateOf(floatingGlass || !summary.isAllResolved) }
    LaunchedEffect(summary.isAllResolved, summary.hasFailed, floatingGlass) {
        if (floatingGlass) {
            expanded = true
        } else {
            expanded = !summary.isAllResolved || summary.hasFailed
        }
    }

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val dark = palette.canvas.luminance() < 0.18f
    val containerColor =
        when {
            summary.hasFailed -> palette.danger.copy(alpha = 0.08f)
            summary.isAllResolved -> palette.success.copy(alpha = 0.10f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val accentColor =
        when {
            summary.hasFailed -> palette.danger
            summary.isAllResolved -> palette.success
            else -> palette.accent
        }
    val shape = RoundedCornerShape(if (floatingGlass) 22.dp else 16.dp)

    val cardBody: @Composable (Modifier) -> Unit = { boundsMod ->
        val containerModifier =
            when {
                embedded -> modifier.fillMaxWidth().then(boundsMod)
                floatingGlass ->
                    modifier
                        .fillMaxWidth()
                        .then(boundsMod)
                        .liquidGlassPopover(
                            shape = shape,
                            dark = dark,
                            baseColor = palette.card,
                        )
                else ->
                    modifier
                        .fillMaxWidth()
                        .then(boundsMod)
                        .clip(shape)
                        .background(containerColor)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), shape)
            }

        Column(
            modifier =
                containerModifier
                    .then(
                        if (!floatingGlass) {
                            Modifier.clickable { expanded = !expanded }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (floatingGlass && onRequestCollapse != null) {
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onRequestCollapse() }
                            } else {
                                Modifier
                            },
                        ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    KcIcon(
                        resId = R.drawable.ic_tree_todo,
                        size = 18.dp,
                        tint = accentColor,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "待办清单",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Spacer(Modifier.width(8.dp))
                    val active = summary.activeItem
                    if (!expanded && active != null) {
                        Text(
                            text = active.activeForm.ifBlank { active.subject },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (showFilterToggle && expanded) {
                        Text(
                            text = if (effectiveOnlyUnresolved) "仅未完 ${summary.unresolved}" else "全部 ${summary.total}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.5.sp,
                            ),
                            color = if (effectiveOnlyUnresolved) palette.accent else palette.mutedText,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (effectiveOnlyUnresolved) palette.accentSoft else palette.cardAlt.copy(alpha = 0.6f),
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onlyUnresolved = !onlyUnresolved
                                    }
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = summary.badgeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = accentColor,
                    )
                    val chevronRotationState = animateFloatAsState(
                        targetValue = if (floatingGlass) 0f else if (expanded) 180f else 0f,
                        animationSpec = MotionTokens.MicroSpring,
                        label = "todo-chevron",
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (floatingGlass) "收起待办清单" else null,
                        tint = palette.mutedText,
                        modifier =
                            Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = chevronRotationState.value },
                    )
                }
            }

            if (!summary.isAllResolved || summary.skipped > 0 || summary.hasFailed) {
                TodoSegmentedProgressBar(
                    todos = todos,
                    summary = summary,
                    accentColor = accentColor,
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter =
                    expandVertically(animationSpec = MotionTokens.SheetExpandSpring) +
                        fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit =
                    shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) +
                        fadeOut(tween(140, easing = FastOutSlowInEasing)),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (item in visibleTodos) {
                        TodoRow(
                            item = item,
                            autoBringIntoView = item.isInProgress,
                        )
                    }
                }
            }

            if (footer != null && expanded) {
                HorizontalDivider(
                    color = palette.separator.copy(alpha = 0.45f),
                    thickness = 0.6.dp,
                )
                footer()
            }
        }
    }

    if (embedded) {
        cardBody(Modifier)
    } else {
        LookaheadScope {
            cardBody(
                Modifier.animateBounds(
                    lookaheadScope = this@LookaheadScope,
                    boundsTransform = MotionTokens.SpatialBoundsTransform,
                ),
            )
        }
    }
}

/**
 * 分段式步骤进度条（对齐 Antigravity / 流体云进度语义）：
 * 2..16 项按原始顺序逐段着色；超出 16 项回退至平滑线性进度条。
 */
@Composable
internal fun TodoSegmentedProgressBar(
    todos: List<TodoItem>,
    summary: TodoCardSummary,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    if (todos.size in 2..16) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            todos.forEachIndexed { index, item ->
                val targetColor =
                    when (item.status) {
                        "completed" -> palette.success
                        "skipped" -> palette.mutedText.copy(alpha = 0.42f)
                        "failed" -> palette.danger
                        "in_progress" -> palette.accent
                        else -> palette.border.copy(alpha = 0.85f)
                    }
                val segColorState = animateColorAsState(
                    targetValue = targetColor,
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    label = "todo-seg-$index",
                )
                val segHeightFactorState = animateFloatAsState(
                    targetValue = if (item.isInProgress) 1f else 0f,
                    animationSpec = MotionTokens.MicroSpring,
                    label = "todo-seg-h-$index",
                )
                Spacer(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(4.5.dp)
                            .drawBehind {
                                val hPx = (3.5.dp + 1.dp * segHeightFactorState.value.coerceIn(0f, 1f)).toPx()
                                val topY = (size.height - hPx) * 0.5f
                                val r = hPx * 0.5f
                                drawRoundRect(
                                    color = segColorState.value,
                                    topLeft = Offset(0f, topY),
                                    size = Size(size.width, hPx),
                                    cornerRadius = CornerRadius(r, r),
                                )
                            },
                )
            }
        }
    } else {
        val targetProgress =
            if (summary.total > 0) summary.resolved.toFloat() / summary.total.toFloat() else 0f
        val animatedProgressState = animateFloatAsState(
            targetValue = targetProgress,
            animationSpec = MotionTokens.ContainerSpring,
            label = "todo-progress",
        )
        LinearProgressIndicator(
            progress = { animatedProgressState.value },
            modifier =
                modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp)),
            color = accentColor,
            trackColor = palette.border,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TodoRow(
    item: TodoItem,
    autoBringIntoView: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDone = item.isCompleted
    val isSkipped = item.isSkipped
    val isFailed = item.isFailed
    val isActive = item.isInProgress
    val description = item.description.trim().takeIf { it.isNotEmpty() && it != item.subject.trim() }
    var showDesc by remember(item.id, isFailed) { mutableStateOf(isFailed && description != null) }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    LaunchedEffect(autoBringIntoView, item.status) {
        if (autoBringIntoView && isActive) {
            delay(120L)
            runCatching { bringIntoViewRequester.bringIntoView() }
        }
    }

    val rowBg =
        when {
            isFailed -> palette.danger.copy(alpha = 0.08f)
            isActive -> palette.accent.copy(alpha = 0.09f)
            else -> androidx.compose.ui.graphics.Color.Transparent
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoViewRequester)
                .clip(RoundedCornerShape(9.dp))
                .background(rowBg)
                .then(
                    if (description != null) {
                        Modifier.clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showDesc = !showDesc
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (isActive || isFailed) 7.dp else 2.dp, vertical = if (isActive || isFailed) 5.dp else 3.dp)
                .graphicsLayer { alpha = if (isDone || isSkipped) 0.72f else 1f },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isDone -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "已完成",
                        tint = palette.success,
                        modifier = Modifier.size(16.dp),
                    )
                }

                isSkipped -> {
                    Icon(
                        imageVector = Icons.Rounded.RemoveCircleOutline,
                        contentDescription = "已跳过",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }

                isFailed -> {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = "执行失败",
                        tint = palette.danger,
                        modifier = Modifier.size(16.dp),
                    )
                }

                isActive -> {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(15.dp),
                        color = palette.accent,
                    )
                }

                else -> {
                    Icon(
                        imageVector = Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = "待处理",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isActive && item.activeForm.isNotBlank()) item.activeForm else item.subject,
                style =
                    MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isActive || isFailed) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = if (isDone || isSkipped) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                color =
                    when {
                        isFailed -> palette.danger
                        isDone || isSkipped -> palette.secondaryText
                        isActive -> palette.foreground
                        else -> palette.foreground.copy(alpha = 0.86f)
                    },
                modifier = Modifier.weight(1f),
            )
            if (isSkipped || isFailed) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isFailed) "失败" else "跳过",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = if (isFailed) palette.danger else palette.mutedText,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(
                                if (isFailed) palette.danger.copy(alpha = 0.14f) else palette.cardAlt.copy(alpha = 0.72f),
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = showDesc && description != null,
            enter = expandVertically(tween(150)) + fadeIn(tween(120)),
            exit = shrinkVertically(tween(130)) + fadeOut(tween(100)),
        ) {
            Text(
                text = description.orEmpty(),
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                color = if (isFailed) palette.danger.copy(alpha = 0.85f) else palette.mutedText,
                modifier = Modifier.padding(start = 24.dp, bottom = 1.dp),
            )
        }
    }
}

/**
 * 聊天页右侧边缘统一弹出式侧边栏（待办 Todo + 子代理 & 宿主机进程回收）：
 * - **上下自由拖动停靠**：按住耳标或极细条上下拖动即可停靠右侧任意高度，并自动持久化记忆；
 * - **智能自动隐藏 + 全完成彻底隐藏开关**：
 *   - 进度变化或子代理更新时以紧凑耳标短暂亮相，4.2 秒无操作或聊天滚动时自动缩成 `6–8dp` 极细贴边微光把手（零正文遮挡）；
 *   - 开启「全完成后彻底隐藏」时，待办全完成会自动隐去（若同时无子代理则整个侧边条完全消失）；
 * - **丝滑双标签弹出面板**：点按耳标或向左轻拉从停靠高度滑出液态玻璃面板，可在「待办」与「子代理 + 进程回收」间一键切换；右推或点外部即收回。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SideTodoPopoutOverlay(
    todos: List<TodoItem>,
    subagents: List<SubagentCapsuleEntry> = emptyList(),
    expandedTab: ExpandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE,
    onSelectTab: (ExpandedCapsuleDrawer) -> Unit = {},
    isScrollingChat: Boolean = false,
    observeChatScrollingBus: Boolean = false,
    savedVerticalBias: Float = -0.24f,
    onSaveVerticalBias: (Float) -> Unit = {},
    hideWhenAllDone: Boolean = false,
    onToggleHideWhenAllDone: ((Boolean) -> Unit)? = null,
    hideSubagentsWhenAllDone: Boolean = false,
    onToggleHideSubagentsWhenAllDone: ((Boolean) -> Unit)? = null,
    processReport: ProcessReportResponse? = null,
    recyclingProcesses: Boolean = false,
    onRefreshProcesses: (() -> Unit)? = null,
    onRecycleIdleProcesses: (() -> Unit)? = null,
    onOpenSubagent: (String) -> Unit = {},
    onCollapse: () -> Unit = { onSelectTab(ExpandedCapsuleDrawer.NONE) },
    modifier: Modifier = Modifier,
) {
    val hasTodos = todos.isNotEmpty()
    val hasSubagents = subagents.isNotEmpty()
    if (!hasTodos && !hasSubagents) return

    val expanded =
        (expandedTab == ExpandedCapsuleDrawer.TODO && hasTodos) ||
            (expandedTab == ExpandedCapsuleDrawer.SUBAGENTS && hasSubagents)

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionScheduler = LocalMotionScheduler.current
    val todoSummary = remember(todos) { summarizeTodoList(todos) }
    val resolvedCount = todoSummary.resolved
    val allTodosDone = hasTodos && todoSummary.isAllResolved
    val hasInProgressTodo = todoSummary.hasActive
    val hasFailedTodo = todoSummary.hasFailed
    val runningSubagentCount = subagents.count { it.isRunning }
    val anyActiveWork = hasInProgressTodo || runningSubagentCount > 0 || hasFailedTodo
    val accentColor = when {
        hasFailedTodo -> palette.danger
        hasInProgressTodo || runningSubagentCount > 0 -> palette.accent
        allTodosDone -> palette.success
        else -> palette.mutedText
    }

    var trackHeightPx by remember { mutableIntStateOf(0) }
    var panelWidthPx by remember { mutableIntStateOf(0) }
    val verticalBiasAnim = remember { Animatable(savedVerticalBias.coerceIn(-0.62f, 0.56f)) }
    val earPullOffsetX = remember { Animatable(0f) }
    val panelDragOffsetX = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var isAutoHidden by remember { mutableStateOf(false) }
    var sawIncompleteTodo by remember { mutableStateOf(hasTodos && !allTodosDone) }
    var isTodoDismissed by remember { mutableStateOf(allTodosDone && hideWhenAllDone && !expanded) }
    val allSubagentsDone = hasSubagents && runningSubagentCount == 0
    var sawRunningSubagent by remember { mutableStateOf(runningSubagentCount > 0) }
    var isSubagentsDismissed by remember { mutableStateOf(allSubagentsDone && hideSubagentsWhenAllDone && !expanded) }
    var lastOpenedTab by remember { mutableStateOf(ExpandedCapsuleDrawer.NONE) }

    LaunchedEffect(expandedTab) {
        if (expandedTab == ExpandedCapsuleDrawer.TODO || expandedTab == ExpandedCapsuleDrawer.SUBAGENTS) {
            lastOpenedTab = expandedTab
        }
    }

    LaunchedEffect(expanded) {
        if (!expanded) {
            panelDragOffsetX.snapTo(0f)
        } else {
            earPullOffsetX.snapTo(0f)
        }
    }

    LaunchedEffect(savedVerticalBias) {
        if (!isDragging) {
            verticalBiasAnim.snapTo(savedVerticalBias.coerceIn(-0.62f, 0.56f))
        }
    }

    val stateSignature = remember(todos, subagents) {
        "${todos.size}|${todoSummary.completed}|${todoSummary.skipped}|${todoSummary.failed}|${todoSummary.activeItem?.subject.orEmpty()}|${subagents.size}|$runningSubagentCount"
    }

    val effectiveScrollingChat = if (observeChatScrollingBus) {
        ChatScrollingBus.isScrolling.value
    } else {
        isScrollingChat
    }

    // 进度/子代理变化时轻巧亮相，随后自动隐藏为贴边极细把手；全完成开启彻底隐藏时退隐对应段
    LaunchedEffect(
        stateSignature,
        allTodosDone,
        allSubagentsDone,
        hideWhenAllDone,
        hideSubagentsWhenAllDone,
        expanded,
        isDragging,
        effectiveScrollingChat,
    ) {
        if (hasTodos && !allTodosDone) {
            sawIncompleteTodo = true
            isTodoDismissed = false
        }
        if (runningSubagentCount > 0) {
            sawRunningSubagent = true
            isSubagentsDismissed = false
        }
        if (expanded || isDragging) {
            isAutoHidden = false
            isTodoDismissed = false
            isSubagentsDismissed = false
            return@LaunchedEffect
        }

        val shouldDelayTodoHide = allTodosDone && hideWhenAllDone && sawIncompleteTodo
        val shouldDelaySubHide = allSubagentsDone && hideSubagentsWhenAllDone && sawRunningSubagent
        if (allTodosDone && hideWhenAllDone && !sawIncompleteTodo) {
            isTodoDismissed = true
        } else if (!allTodosDone || !hideWhenAllDone) {
            isTodoDismissed = false
        }
        if (allSubagentsDone && hideSubagentsWhenAllDone && !sawRunningSubagent) {
            isSubagentsDismissed = true
        } else if (!allSubagentsDone || !hideSubagentsWhenAllDone) {
            isSubagentsDismissed = false
        }

        if (shouldDelayTodoHide || shouldDelaySubHide) {
            isAutoHidden = false
            delay(2_200L)
            if (shouldDelayTodoHide) {
                isTodoDismissed = true
                sawIncompleteTodo = false
            }
            if (shouldDelaySubHide) {
                isSubagentsDismissed = true
                sawRunningSubagent = false
            }
        }

        if (effectiveScrollingChat) {
            isAutoHidden = true
            return@LaunchedEffect
        }
        isAutoHidden = false
        delay(if (!anyActiveWork) 1_600L else 2_800L)
        isAutoHidden = true
    }

    val showTodoInEar = hasTodos && !isTodoDismissed
    val showSubagentsInEar = hasSubagents && !isSubagentsDismissed
    val showAnyInEar = showTodoInEar || showSubagentsInEar

    fun pickDefaultExpandTab(): ExpandedCapsuleDrawer = when {
        runningSubagentCount > 0 -> ExpandedCapsuleDrawer.SUBAGENTS
        hasTodos && !allTodosDone -> ExpandedCapsuleDrawer.TODO
        lastOpenedTab == ExpandedCapsuleDrawer.SUBAGENTS && showSubagentsInEar -> ExpandedCapsuleDrawer.SUBAGENTS
        lastOpenedTab == ExpandedCapsuleDrawer.TODO && showTodoInEar -> ExpandedCapsuleDrawer.TODO
        showTodoInEar -> ExpandedCapsuleDrawer.TODO
        showSubagentsInEar -> ExpandedCapsuleDrawer.SUBAGENTS
        hasSubagents -> ExpandedCapsuleDrawer.SUBAGENTS
        else -> ExpandedCapsuleDrawer.TODO
    }

    val earExpandThresholdPx = with(density) { 42.dp.toPx() }
    val earPullMaxPx = with(density) { 76.dp.toPx() }
    val panelDismissThresholdPx = with(density) { 72.dp.toPx() }
    val panelRubberLimitPx = with(density) { 26.dp.toPx() }
    val panelDismissSpring = remember {
        spring<Float>(
            dampingRatio = 0.94f,
            stiffness = 520f,
            visibilityThreshold = 4f,
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { trackHeightPx = it.height },
    ) {
        // LookaheadScope 包裹停靠轨与可变形容器：
        // 极细贴边条 <-> 双段玻璃耳标 <-> 展开态玻璃面板（含待办/子代理双页签高度变化）全部在 Layout 阶段原地变形，
        // 中途随时可打断并自然继承速度；竖向拖动停靠位置同样在 Layout 阶段读取 Animatable（零重组）。
        LookaheadScope {
            Box(
                modifier = Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val maxX = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
                    val maxY = (constraints.maxHeight - placeable.height).coerceAtLeast(0)
                    val biasY = verticalBiasAnim.value.coerceIn(-0.62f, 0.56f)
                    val y = (((biasY + 1f) * 0.5f) * maxY).roundToInt().coerceIn(0, maxY)
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeRelative(maxX, y)
                    }
                },
                contentAlignment = Alignment.CenterEnd,
            ) {
                AnimatedVisibility(
                    visible = expanded || showAnyInEar,
                    enter = slideInHorizontally(
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f),
                        initialOffsetX = { it },
                    ) + fadeIn(MotionTokens.FadeTween),
                    exit = slideOutHorizontally(
                        animationSpec = tween(150, easing = FastOutSlowInEasing),
                        targetOffsetX = { it },
                    ) + fadeOut(MotionTokens.ExitFadeTween),
                ) {
                    Box(
                        modifier = Modifier.animateBounds(
                            lookaheadScope = this@LookaheadScope,
                            boundsTransform = MotionTokens.CompactBoundsTransform,
                        ),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        if (!expanded) {
                            // 收起态：右侧统一边缘耳标（待办 + 子代理） <-> 自动隐藏极细条
                            // 支持左拉跟手拉出展开 + 上下拖动速度继承惯性停靠
                            Box(
                                modifier = Modifier
                                    .pointerInput(trackHeightPx, showTodoInEar, hasSubagents, runningSubagentCount, allTodosDone) {
                                        var totalX = 0f
                                        var totalY = 0f
                                        var seededStart = false
                                        var dragAxis = 0 // 0=undecided, 1=horizontal, 2=vertical
                                        val velocityTracker = VelocityTracker()
                                        detectDragGestures(
                                            onDragStart = {
                                                totalX = 0f
                                                totalY = 0f
                                                seededStart = false
                                                dragAxis = 0
                                                velocityTracker.resetTracking()
                                                motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 320_000_000L)
                                            },
                                            onDragEnd = {
                                                val vel = velocityTracker.calculateVelocity()
                                                if (dragAxis == 1) {
                                                    val vx = MotionPhysics.clampInitialVelocity(vel.x)
                                                    val shouldExpand = MotionPhysics.shouldDismissWithVelocity(
                                                        offsetPx = -earPullOffsetX.value,
                                                        velocityPxPerSec = -vx,
                                                        distanceThresholdPx = earExpandThresholdPx,
                                                        velocityThresholdPxPerSec = 760f,
                                                        minOffsetForFlingPx = 14f,
                                                    )
                                                    if (shouldExpand) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        scope.launch { earPullOffsetX.snapTo(0f) }
                                                        onSelectTab(pickDefaultExpandTab())
                                                    } else {
                                                        scope.launch {
                                                            earPullOffsetX.animateTo(
                                                                targetValue = 0f,
                                                                animationSpec = MotionTokens.GestureSnapBackSpring,
                                                                initialVelocity = vx,
                                                            )
                                                        }
                                                    }
                                                } else if (dragAxis == 2 || isDragging) {
                                                    isDragging = false
                                                    val halfH = (trackHeightPx * 0.5f).coerceAtLeast(240f)
                                                    val velocityBiasPerSec = MotionPhysics.clampInitialVelocity(vel.y / halfH, 8f)
                                                    val settledBias = MotionPhysics.projectFlingBias(
                                                        currentBias = verticalBiasAnim.value,
                                                        velocityBiasPerSec = velocityBiasPerSec,
                                                        minBias = -0.62f,
                                                        maxBias = 0.56f,
                                                    )
                                                    onSaveVerticalBias(settledBias)
                                                    scope.launch {
                                                        verticalBiasAnim.animateTo(
                                                            targetValue = settledBias,
                                                            animationSpec = MotionTokens.DockVerticalSettleSpring,
                                                            initialVelocity = velocityBiasPerSec,
                                                        )
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                if (dragAxis == 1) {
                                                    scope.launch {
                                                        earPullOffsetX.animateTo(
                                                            targetValue = 0f,
                                                            animationSpec = MotionTokens.GestureSnapBackSpring,
                                                        )
                                                    }
                                                }
                                                if (isDragging) {
                                                    isDragging = false
                                                    onSaveVerticalBias(verticalBiasAnim.value)
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                if (!seededStart) {
                                                    seededStart = true
                                                    velocityTracker.addPosition(change.previousUptimeMillis, Offset(totalX, totalY))
                                                }
                                                totalX += dragAmount.x
                                                totalY += dragAmount.y
                                                velocityTracker.addPosition(change.uptimeMillis, Offset(totalX, totalY))
                                                if (dragAxis == 0) {
                                                    if (totalX < -10f && abs(totalX) > abs(totalY) * 1.15f) {
                                                        dragAxis = 1
                                                    } else if (abs(totalY) > 10f && abs(totalY) >= abs(totalX)) {
                                                        dragAxis = 2
                                                        isDragging = true
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                                if (dragAxis == 1) {
                                                    change.consume()
                                                    val mapped = if (totalX <= 0f) {
                                                        -MotionPhysics.rubberBandOffset(
                                                            rawOffsetPx = -totalX,
                                                            limitPx = earPullMaxPx,
                                                            coefficient = 0.85f,
                                                        )
                                                    } else {
                                                        MotionPhysics.rubberBandOffset(
                                                            rawOffsetPx = totalX,
                                                            limitPx = 12f,
                                                            coefficient = 0.3f,
                                                        )
                                                    }
                                                    scope.launch { earPullOffsetX.snapTo(mapped) }
                                                } else if (dragAxis == 2) {
                                                    change.consume()
                                                    val halfH = (trackHeightPx * 0.5f).coerceAtLeast(240f)
                                                    val nextBias = (verticalBiasAnim.value + dragAmount.y / halfH).coerceIn(-0.62f, 0.56f)
                                                    scope.launch { verticalBiasAnim.snapTo(nextBias) }
                                                }
                                            },
                                        )
                                    }
                                    .offset { IntOffset(earPullOffsetX.value.roundToInt(), 0) },
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                AnimatedContent(
                                    targetState = isAutoHidden,
                                    transitionSpec = {
                                        fadeIn(MotionTokens.FadeTween) togetherWith fadeOut(MotionTokens.ExitFadeTween)
                                    },
                                    label = "side-tools-auto-hide",
                                ) { slim ->
                                    if (slim) {
                                        // 自动隐藏态：宽裕隐形触控热区 + 6–8dp 极细贴边微光把手（零正文遮挡）
                                        Box(
                                            modifier = Modifier
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSelectTab(pickDefaultExpandTab())
                                                }
                                                .padding(start = 18.dp, top = 8.dp, bottom = 8.dp),
                                            contentAlignment = Alignment.CenterEnd,
                                        ) {
                                            val barShape = RoundedCornerShape(
                                                topStart = 999.dp,
                                                bottomStart = 999.dp,
                                                topEnd = 0.dp,
                                                bottomEnd = 0.dp,
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .width(if (anyActiveWork) 6.5.dp else 5.dp)
                                                    .height(if (anyActiveWork) 48.dp else 38.dp)
                                                    .clip(barShape)
                                                    .background(
                                                        accentColor.copy(
                                                            alpha = when {
                                                                anyActiveWork && dark -> 0.58f
                                                                anyActiveWork -> 0.52f
                                                                dark -> 0.34f
                                                                else -> 0.36f
                                                            },
                                                        ),
                                                    )
                                                    .border(
                                                        width = 0.5.dp,
                                                        color = accentColor.copy(alpha = if (anyActiveWork) 0.72f else 0.45f),
                                                        shape = barShape,
                                                    ),
                                            )
                                        }
                                    } else {
                                        // 活跃亮相态：紧凑统一的光场玻璃双段耳标（上半待办、下半子代理，各自点按直达对应页签）
                                        val earShape = RoundedCornerShape(
                                            topStart = 14.dp,
                                            bottomStart = 14.dp,
                                            topEnd = 0.dp,
                                            bottomEnd = 0.dp,
                                        )
                                        Column(
                                            modifier = Modifier
                                                .graphicsLayer { alpha = if (isDragging) 1f else 0.88f }
                                                .liquidGlassPopover(
                                                    shape = earShape,
                                                    dark = dark,
                                                    baseColor = palette.card,
                                                )
                                                .border(
                                                    width = if (isDragging) 1.2.dp else 0.75.dp,
                                                    color = accentColor.copy(
                                                        alpha = if (isDragging) 0.82f else if (dark) 0.36f else 0.28f,
                                                    ),
                                                    shape = earShape,
                                                )
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSelectTab(pickDefaultExpandTab())
                                                }
                                                .padding(start = 4.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronLeft,
                                                contentDescription = "展开侧边面板",
                                                tint = palette.mutedText.copy(alpha = 0.85f),
                                                modifier = Modifier.size(12.dp),
                                            )

                                            if (showTodoInEar) {
                                                val todoAccent = when {
                                                    hasFailedTodo -> palette.danger
                                                    allTodosDone -> palette.success
                                                    else -> palette.accent
                                                }
                                                Column(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSelectTab(ExpandedCapsuleDrawer.TODO)
                                                        }
                                                        .padding(vertical = 2.dp, horizontal = 1.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    when {
                                                        hasFailedTodo -> Icon(
                                                            imageVector = Icons.Rounded.Cancel,
                                                            contentDescription = "待办有失败项",
                                                            tint = palette.danger,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                        allTodosDone -> Icon(
                                                            imageVector = Icons.Rounded.CheckCircle,
                                                            contentDescription = "待办已完成",
                                                            tint = palette.success,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                        hasInProgressTodo -> CircularProgressIndicator(
                                                            strokeWidth = 1.7.dp,
                                                            color = palette.accent,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                        else -> KcIcon(
                                                            resId = R.drawable.ic_tree_todo,
                                                            size = 13.5.dp,
                                                            tint = palette.accent,
                                                        )
                                                    }
                                                    Text(
                                                        text = "$resolvedCount/${todos.size}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 9.5.sp,
                                                            lineHeight = 10.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                        ),
                                                        color = todoAccent,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }

                                            if (showTodoInEar && showSubagentsInEar) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(16.dp)
                                                        .height(0.6.dp)
                                                        .background(palette.separator.copy(alpha = 0.65f)),
                                                )
                                            }

                                            if (showSubagentsInEar) {
                                                val subAccent = if (runningSubagentCount > 0) palette.accent else palette.mutedText
                                                Column(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSelectTab(ExpandedCapsuleDrawer.SUBAGENTS)
                                                        }
                                                        .padding(vertical = 2.dp, horizontal = 1.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    if (runningSubagentCount > 0) {
                                                        CircularProgressIndicator(
                                                            strokeWidth = 1.7.dp,
                                                            color = palette.accent,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                    } else {
                                                        KcIcon(
                                                            resId = R.drawable.ic_tree_subagent,
                                                            size = 13.5.dp,
                                                            tint = palette.mutedText,
                                                        )
                                                    }
                                                    Text(
                                                        text = if (runningSubagentCount > 0) "$runningSubagentCount" else "${subagents.size}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 9.5.sp,
                                                            lineHeight = 10.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                        ),
                                                        color = subAccent,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // 展开态：原地从停靠耳标绽放的光场玻璃面板，支持实时跟手右滑 + 手指末速继承关闭/弹回
                            val panelShape = RoundedCornerShape(22.dp)
                            val showTabBar = hasTodos && hasSubagents
                            val panelInteractionSource = remember { MutableInteractionSource() }
                            Column(
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .widthIn(min = 276.dp, max = 336.dp)
                                    .onSizeChanged { panelWidthPx = it.width }
                                    .pointerInput(panelWidthPx, onCollapse) {
                                        var rawDragX = 0f
                                        var seededStart = false
                                        val velocityTracker = VelocityTracker()
                                        detectHorizontalDragGestures(
                                            onDragStart = {
                                                rawDragX = panelDragOffsetX.value
                                                seededStart = false
                                                velocityTracker.resetTracking()
                                                GlassMotion.beginGesture()
                                                motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 320_000_000L)
                                            },
                                            onDragEnd = {
                                                val vx = MotionPhysics.clampInitialVelocity(velocityTracker.calculateVelocity().x)
                                                val shouldClose = MotionPhysics.shouldDismissWithVelocity(
                                                    offsetPx = panelDragOffsetX.value,
                                                    velocityPxPerSec = vx,
                                                    distanceThresholdPx = panelDismissThresholdPx,
                                                    velocityThresholdPxPerSec = 820f,
                                                )
                                                if (shouldClose) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    val targetOut = (panelWidthPx.coerceAtLeast(300) + 48).toFloat()
                                                    scope.launch {
                                                        try {
                                                            panelDragOffsetX.animateTo(
                                                                targetValue = targetOut,
                                                                animationSpec = panelDismissSpring,
                                                                initialVelocity = vx.coerceAtLeast(0f),
                                                            )
                                                            onCollapse()
                                                        } finally {
                                                            GlassMotion.endGesture()
                                                        }
                                                    }
                                                } else {
                                                    scope.launch {
                                                        try {
                                                            panelDragOffsetX.animateTo(
                                                                targetValue = 0f,
                                                                animationSpec = MotionTokens.GestureSnapBackSpring,
                                                                initialVelocity = vx,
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
                                                        panelDragOffsetX.animateTo(
                                                            targetValue = 0f,
                                                            animationSpec = MotionTokens.GestureSnapBackSpring,
                                                        )
                                                    } finally {
                                                        GlassMotion.endGesture()
                                                    }
                                                }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                if (!seededStart) {
                                                    seededStart = true
                                                    velocityTracker.addPosition(change.previousUptimeMillis, Offset(rawDragX, 0f))
                                                }
                                                rawDragX += dragAmount
                                                velocityTracker.addPosition(change.uptimeMillis, Offset(rawDragX, 0f))
                                                val mapped = if (rawDragX >= 0f) {
                                                    rawDragX
                                                } else {
                                                    MotionPhysics.rubberBandOffset(
                                                        rawOffsetPx = rawDragX,
                                                        limitPx = panelRubberLimitPx,
                                                        coefficient = 0.42f,
                                                    )
                                                }
                                                scope.launch { panelDragOffsetX.snapTo(mapped) }
                                            },
                                        )
                                    }
                                    .offset { IntOffset(panelDragOffsetX.value.roundToInt(), 0) }
                                    .graphicsLayer {
                                        val dx = panelDragOffsetX.value
                                        val w = panelWidthPx.coerceAtLeast(240).toFloat()
                                        if (dx > 0f) {
                                            val progress = (dx / w).coerceIn(0f, 1f)
                                            alpha = (1f - progress * 0.45f).coerceIn(0.45f, 1f)
                                            val s = 1f - progress * 0.03f
                                            scaleX = s
                                            scaleY = s
                                        }
                                    }
                                    .liquidGlassPopover(
                                        shape = panelShape,
                                        dark = dark,
                                        baseColor = palette.card,
                                    )
                                    .clickable(
                                        interactionSource = panelInteractionSource,
                                        indication = null,
                                        onClick = {},
                                    ),
                            ) {
                                if (showTabBar) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SidePanelTabChip(
                                            label = "待办 $resolvedCount/${todos.size}",
                                            selected = expandedTab == ExpandedCapsuleDrawer.TODO,
                                            activeDot = hasInProgressTodo || hasFailedTodo,
                                            dotColor = if (hasFailedTodo) palette.danger else palette.accent,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelectTab(ExpandedCapsuleDrawer.TODO)
                                            },
                                        )
                                        SidePanelTabChip(
                                            label = if (runningSubagentCount > 0) "子代理 $runningSubagentCount 运行中" else "子代理 (${subagents.size})",
                                            selected = expandedTab == ExpandedCapsuleDrawer.SUBAGENTS,
                                            activeDot = runningSubagentCount > 0,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelectTab(ExpandedCapsuleDrawer.SUBAGENTS)
                                            },
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "收起侧边面板",
                                            tint = palette.mutedText,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onCollapse()
                                                }
                                                .padding(2.dp),
                                        )
                                    }
                                    HorizontalDivider(
                                        color = palette.separator.copy(alpha = 0.42f),
                                        thickness = 0.6.dp,
                                    )
                                }

                                if (expandedTab == ExpandedCapsuleDrawer.SUBAGENTS && hasSubagents) {
                                    SubagentCapsuleDrawer(
                                        subagents = subagents,
                                        processReport = processReport,
                                        recyclingProcesses = recyclingProcesses,
                                        onRefreshProcesses = onRefreshProcesses,
                                        onRecycleIdleProcesses = onRecycleIdleProcesses,
                                        onSelect = { entry ->
                                            onCollapse()
                                            onOpenSubagent(entry.childId)
                                        },
                                        embedded = true,
                                        footer = onToggleHideSubagentsWhenAllDone?.let { toggle ->
                                            {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            toggle(!hideSubagentsWhenAllDone)
                                                        }
                                                        .padding(vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = "无活跃子代理时隐藏侧边标签",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.mutedText,
                                                    )
                                                    Text(
                                                        text = if (hideSubagentsWhenAllDone) "已开启" else "保留入口",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = if (hideSubagentsWhenAllDone) palette.accent else palette.secondaryText,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(
                                                                if (hideSubagentsWhenAllDone) palette.accentSoft else palette.cardAlt.copy(alpha = 0.7f),
                                                            )
                                                            .border(
                                                                width = 0.6.dp,
                                                                color = if (hideSubagentsWhenAllDone) palette.accent.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.5f),
                                                                shape = RoundedCornerShape(999.dp),
                                                            )
                                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        },
                                    )
                                } else if (hasTodos) {
                                    TodoListCard(
                                        todos = todos,
                                        floatingGlass = true,
                                        embedded = true,
                                        onRequestCollapse = onCollapse,
                                        footer = onToggleHideWhenAllDone?.let { toggle ->
                                            {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            toggle(!hideWhenAllDone)
                                                        }
                                                        .padding(vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = "全完成后彻底隐藏待办",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.mutedText,
                                                    )
                                                    Text(
                                                        text = if (hideWhenAllDone) "已开启" else "保留极细条",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = if (hideWhenAllDone) palette.accent else palette.secondaryText,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(
                                                                if (hideWhenAllDone) palette.accentSoft else palette.cardAlt.copy(alpha = 0.7f),
                                                            )
                                                            .border(
                                                                width = 0.6.dp,
                                                                color = if (hideWhenAllDone) palette.accent.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.5f),
                                                                shape = RoundedCornerShape(999.dp),
                                                            )
                                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidePanelTabChip(
    label: String,
    selected: Boolean,
    activeDot: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dotColor: androidx.compose.ui.graphics.Color? = null,
) {
    val palette = LocalKeyCodePalette.current
    val chipShape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(chipShape)
            .background(if (selected) palette.accentSoft else palette.cardAlt.copy(alpha = 0.55f))
            .border(
                width = 0.7.dp,
                color = if (selected) palette.accent.copy(alpha = 0.55f) else palette.border.copy(alpha = 0.35f),
                shape = chipShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (activeDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor ?: palette.accent),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) palette.accent else palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
