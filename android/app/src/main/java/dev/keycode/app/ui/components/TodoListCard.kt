package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.foundation.shape.CircleShape
import dev.keycode.app.data.ProcessReportResponse
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.R
import dev.keycode.app.data.TodoItem
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 会话里的待办卡片。
 *
 * 只把「未完成」的条目铺开：已完成的收进一个可展开的次级分组，
 * 否则一次会话做完十几项之后，卡片会占掉半个屏幕的已完成条目。
 */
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

    val completedCount = todos.count { it.status == "completed" }
    val activeTodos =
        todos
            .filter { it.status != "completed" }
            .sortedBy { if (it.status == "in_progress") 0 else 1 }
    val doneTodos = todos.filter { it.status == "completed" }
    val allDone = activeTodos.isEmpty()
    var expanded by rememberSaveable { mutableStateOf(floatingGlass || !allDone) }
    var showDone by rememberSaveable { mutableStateOf(allDone) }

    LaunchedEffect(allDone, floatingGlass) {
        if (floatingGlass) {
            expanded = true
            if (allDone) showDone = true
        } else {
            expanded = !allDone
        }
    }

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val containerColor =
        if (allDone) {
            palette.success.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        }
    val accentColor = if (allDone) palette.success else palette.accent
    val shape = RoundedCornerShape(if (floatingGlass) 22.dp else 16.dp)

    val containerModifier =
        when {
            embedded -> modifier.fillMaxWidth()
            floatingGlass ->
                modifier
                    .fillMaxWidth()
                    .liquidGlassPopover(
                        shape = shape,
                        dark = dark,
                        baseColor = palette.card,
                    )
            else ->
                modifier
                    .fillMaxWidth()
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
                val active = activeTodos.firstOrNull { it.status == "in_progress" }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (allDone) "全部完成" else "${todos.size - activeTodos.size}/${todos.size}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                )
                Spacer(Modifier.width(4.dp))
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

        val targetProgress = completedCount.toFloat() / todos.size.toFloat()
        val animatedProgressState = animateFloatAsState(
            targetValue = targetProgress,
            animationSpec = MotionTokens.ContainerSpring,
            label = "todo-progress",
        )
        if (!allDone) {
            LinearProgressIndicator(
                progress = { animatedProgressState.value },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = palette.border,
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
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (item in activeTodos) {
                    TodoRow(item = item)
                }

                if (doneTodos.isNotEmpty()) {
                    val doneChevronState = animateFloatAsState(
                        targetValue = if (showDone) 180f else 0f,
                        animationSpec = MotionTokens.MicroSpring,
                        label = "todo-done-chevron",
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showDone = !showDone }
                                .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = palette.success.copy(alpha = 0.85f),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "已完成 ${doneTodos.size} 项",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                        Spacer(Modifier.weight(1f))
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = if (showDone) "收起已完成" else "展开已完成",
                            tint = palette.mutedText,
                            modifier =
                                Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = doneChevronState.value },
                        )
                    }
                    AnimatedVisibility(
                        visible = showDone,
                        enter =
                            expandVertically(animationSpec = MotionTokens.TreeNodeSpring) +
                                fadeIn(tween(180, easing = FastOutSlowInEasing)),
                        exit =
                            shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) +
                                fadeOut(tween(140, easing = FastOutSlowInEasing)),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (item in doneTodos) {
                                TodoRow(item = item, dimmed = true)
                            }
                        }
                    }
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

@Composable
private fun TodoRow(
    item: TodoItem,
    dimmed: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val isDone = item.status == "completed"
    val isActive = item.status == "in_progress"
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = if (dimmed) 0.7f else 1f },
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

            isActive -> {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(15.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            else -> {
                Icon(
                    imageVector = Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = "待处理",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (isActive && item.activeForm.isNotBlank()) item.activeForm else item.subject,
            style =
                MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                ),
            color =
                when {
                    isDone -> MaterialTheme.colorScheme.onSurfaceVariant
                    isActive -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                },
        )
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
@Composable
fun SideTodoPopoutOverlay(
    todos: List<TodoItem>,
    subagents: List<SubagentCapsuleEntry> = emptyList(),
    expandedTab: ExpandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE,
    onSelectTab: (ExpandedCapsuleDrawer) -> Unit = {},
    isScrollingChat: Boolean = false,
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
    val doneCount = todos.count { it.status == "completed" }
    val allTodosDone = hasTodos && doneCount >= todos.size
    val hasInProgressTodo = todos.any { it.status == "in_progress" }
    val runningSubagentCount = subagents.count { it.isRunning }
    val anyActiveWork = hasInProgressTodo || runningSubagentCount > 0
    val accentColor = when {
        anyActiveWork -> palette.accent
        allTodosDone -> palette.success
        else -> palette.mutedText
    }

    var trackHeightPx by remember { mutableIntStateOf(0) }
    var verticalBias by remember { mutableFloatStateOf(savedVerticalBias.coerceIn(-0.62f, 0.56f)) }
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

    LaunchedEffect(savedVerticalBias) {
        if (!isDragging) {
            verticalBias = savedVerticalBias.coerceIn(-0.62f, 0.56f)
        }
    }

    val stateSignature = remember(todos, subagents) {
        "${todos.size}|$doneCount|${todos.firstOrNull { it.status == "in_progress" }?.subject.orEmpty()}|${subagents.size}|$runningSubagentCount"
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
        isScrollingChat,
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

        if (isScrollingChat) {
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { trackHeightPx = it.height },
    ) {
        Box(
            modifier = Modifier.align(BiasAlignment(1f, verticalBias)),
            contentAlignment = Alignment.CenterEnd,
        ) {
            // 收起态：右侧统一边缘耳标（待办 + 子代理） <-> 自动隐藏极细条
            AnimatedVisibility(
                visible = !expanded && showAnyInEar,
                enter = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f),
                    initialOffsetX = { it },
                ) + fadeIn(tween(150)),
                exit = slideOutHorizontally(
                    animationSpec = tween(140),
                    targetOffsetX = { it },
                ) + fadeOut(tween(110)),
            ) {
                Box(
                    modifier = Modifier
                        .pointerInput(trackHeightPx, showTodoInEar, hasSubagents, runningSubagentCount, allTodosDone) {
                            var totalX = 0f
                            var totalY = 0f
                            var expandedFired = false
                            var verticalLocked = false
                            detectDragGestures(
                                onDragStart = {
                                    totalX = 0f
                                    totalY = 0f
                                    expandedFired = false
                                    verticalLocked = false
                                },
                                onDragEnd = {
                                    if (isDragging) {
                                        isDragging = false
                                        onSaveVerticalBias(verticalBias)
                                    }
                                },
                                onDragCancel = {
                                    if (isDragging) {
                                        isDragging = false
                                        onSaveVerticalBias(verticalBias)
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    totalX += dragAmount.x
                                    totalY += dragAmount.y
                                    if (!verticalLocked && !expandedFired && totalX < -26f && abs(totalX) > abs(totalY) * 1.2f) {
                                        expandedFired = true
                                        change.consume()
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTab(pickDefaultExpandTab())
                                        return@detectDragGestures
                                    }
                                    if (!expandedFired && (verticalLocked || (abs(totalY) > 10f && abs(totalY) >= abs(totalX)))) {
                                        if (!verticalLocked) {
                                            verticalLocked = true
                                            isDragging = true
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        change.consume()
                                        val halfH = (trackHeightPx * 0.5f).coerceAtLeast(240f)
                                        verticalBias = (verticalBias + dragAmount.y / halfH).coerceIn(-0.62f, 0.56f)
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    AnimatedContent(
                        targetState = isAutoHidden,
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInHorizontally(tween(200)) { it / 2 }) togetherWith
                                (fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { it / 2 })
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
                            // 活跃亮相态：紧凑统一的液态玻璃双段耳标（上半待办、下半子代理，各自点按直达对应页签）
                            val earShape = RoundedCornerShape(
                                topStart = 14.dp,
                                bottomStart = 14.dp,
                                topEnd = 0.dp,
                                bottomEnd = 0.dp,
                            )
                            Column(
                                modifier = Modifier
                                    .graphicsLayer { alpha = if (isDragging) 1f else 0.86f }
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
                                    val todoAccent = if (allTodosDone) palette.success else palette.accent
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
                                            text = "$doneCount/${todos.size}",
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
            }

            // 展开态：从停靠高度滑出的液态玻璃侧边面板（支持待办 / 子代理+进程回收 双页签与右滑收回）
            AnimatedVisibility(
                visible = expanded,
                enter = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
                    initialOffsetX = { it },
                ) + fadeIn(tween(160, easing = FastOutSlowInEasing)),
                exit = slideOutHorizontally(
                    animationSpec = tween(170, easing = FastOutSlowInEasing),
                    targetOffsetX = { it },
                ) + fadeOut(tween(120)),
            ) {
                val panelShape = RoundedCornerShape(22.dp)
                val showTabBar = hasTodos && hasSubagents
                val panelInteractionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .widthIn(min = 276.dp, max = 336.dp)
                        .liquidGlassPopover(
                            shape = panelShape,
                            dark = dark,
                            baseColor = palette.card,
                        )
                        .clickable(
                            interactionSource = panelInteractionSource,
                            indication = null,
                            onClick = {},
                        )
                        .pointerInput(Unit) {
                            var totalDrag = 0f
                            var fired = false
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    totalDrag = 0f
                                    fired = false
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    totalDrag += dragAmount
                                    if (!fired && totalDrag > 44f) {
                                        fired = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onCollapse()
                                    }
                                },
                            )
                        },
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
                                label = "待办 $doneCount/${todos.size}",
                                selected = expandedTab == ExpandedCapsuleDrawer.TODO,
                                activeDot = hasInProgressTodo,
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

@Composable
private fun SidePanelTabChip(
    label: String,
    selected: Boolean,
    activeDot: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
                    .background(palette.accent),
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
