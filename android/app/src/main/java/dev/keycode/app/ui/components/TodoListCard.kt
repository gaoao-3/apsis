package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    onRequestCollapse: (() -> Unit)? = null,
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
        if (floatingGlass) {
            modifier
                .fillMaxWidth()
                .liquidGlassPopover(
                    shape = shape,
                    dark = dark,
                    baseColor = palette.card,
                )
        } else {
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
                val chevronRotation by animateFloatAsState(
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
                            .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        val targetProgress = completedCount.toFloat() / todos.size.toFloat()
        val animatedProgress by animateFloatAsState(
            targetValue = targetProgress,
            animationSpec = MotionTokens.ContainerSpring,
            label = "todo-progress",
        )
        if (!allDone) {
            LinearProgressIndicator(
                progress = { animatedProgress },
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
                    val doneChevron by animateFloatAsState(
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
                                    .graphicsLayer { rotationZ = doneChevron },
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
