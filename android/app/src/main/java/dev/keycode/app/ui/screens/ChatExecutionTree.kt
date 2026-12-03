package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import dev.keycode.app.ui.components.springPress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import java.util.Locale

private val LEADING_CD_PREFIX_REGEX =
    Regex("""^\s*cd\s+(?:"[^"]+"|'[^']+'|\S+)\s*(?:&&|;)\s*""")

private val SHELL_TOOL_NAMES =
    setOf("bash", "sh", "shell", "zsh", "terminal", "run_command", "run_command_background")

@Immutable
internal data class TreeIconSpec(
    @DrawableRes val iconRes: Int,
    val darkTint: Color,
    val lightTint: Color,
) {
    fun resolveTint(isDark: Boolean): Color = if (isDark) darkTint else lightTint
}

internal object TreeIcons {
    val Graph = TreeIconSpec(R.drawable.ic_tree_graph, Color(0xFF8AB4F8), Color(0xFF1A73E8))
    val Thinking = TreeIconSpec(R.drawable.ic_tree_thinking, Color(0xFFB794F4), Color(0xFF7C3AED))
    val Terminal = TreeIconSpec(R.drawable.ic_tree_terminal, Color(0xFF4ADE80), Color(0xFF0F9D58))
    val Git = TreeIconSpec(R.drawable.ic_tree_git, Color(0xFFFB7185), Color(0xFFE11D48))
    val FileRead = TreeIconSpec(R.drawable.ic_tree_file_read, Color(0xFF60A5FA), Color(0xFF2563EB))
    val FileEdit = TreeIconSpec(R.drawable.ic_tree_file_edit, Color(0xFFFBBF24), Color(0xFFD97706))
    val Search = TreeIconSpec(R.drawable.ic_tree_search, Color(0xFFC084FC), Color(0xFF9333EA))
    val Web = TreeIconSpec(R.drawable.ic_tree_web, Color(0xFF38BDF8), Color(0xFF0284C7))
    val Subagent = TreeIconSpec(R.drawable.ic_tree_subagent, Color(0xFF818CF8), Color(0xFF4F46E5))
    val Background = TreeIconSpec(R.drawable.ic_tree_task, Color(0xFFF59E0B), Color(0xFFB45309))
    val Todo = TreeIconSpec(R.drawable.ic_tree_todo, Color(0xFF2DD4BF), Color(0xFF0D9488))
    val Generic = TreeIconSpec(R.drawable.ic_tree_tool, Color(0xFF94A3B8), Color(0xFF475569))
}

/**
 * 精简命令摘要中重复的 `cd /path/to/repo && ` 前缀，让折叠树中一眼就能看清真实动作（如 `git diff ...`、`npm run build`），
 * 展开三级详情时仍保留完整原始参数。
 */
internal fun formatCompactArgsSummary(tc: ToolCallRecord): String {
    val raw = tc.argsSummary.trim()
    if (raw.isEmpty()) return ""
    if (tc.toolName.lowercase() in SHELL_TOOL_NAMES) {
        val stripped = raw.replaceFirst(LEADING_CD_PREFIX_REGEX, "").trim()
        if (stripped.isNotEmpty()) return stripped
    }
    return raw
}

private fun isGitShellCommand(tc: ToolCallRecord): Boolean {
    if (tc.toolName.lowercase() !in SHELL_TOOL_NAMES) return false
    val compact = formatCompactArgsSummary(tc)
    return compact.startsWith("git ") || compact == "git"
}

/**
 * 为工具调用匹配专属双色 SVG 图标与自适应语义色（彻底零 Emoji）。
 */
internal fun resolveToolIconSpec(tc: ToolCallRecord): TreeIconSpec =
    when (tc.taskKind) {
        "subagent" -> TreeIcons.Subagent
        "background" -> TreeIcons.Background
        else -> {
            val lower = tc.toolName.lowercase()
            when {
                lower == "git" || isGitShellCommand(tc) -> TreeIcons.Git
                lower in SHELL_TOOL_NAMES -> TreeIcons.Terminal
                lower in setOf("read", "read_file", "view", "list_dir", "ls") -> TreeIcons.FileRead
                lower in setOf(
                    "write",
                    "write_file",
                    "create_file",
                    "edit",
                    "replace",
                    "multi_replace",
                    "insert",
                    "apply_patch",
                    "delete_file",
                ) -> TreeIcons.FileEdit
                lower in setOf(
                    "grep",
                    "grep_search",
                    "search",
                    "find",
                    "glob",
                    "codebase_search",
                    "semantic_search",
                ) -> TreeIcons.Search
                lower in setOf("read_url", "fetch", "web_fetch", "browse", "search_web", "web_search") -> TreeIcons.Web
                lower in setOf("todo", "write_todo") -> TreeIcons.Todo
                else -> TreeIcons.Generic
            }
        }
    }

@DrawableRes
internal fun resolveToolIconRes(tc: ToolCallRecord): Int = resolveToolIconSpec(tc).iconRes

internal fun resolveToolTitle(tc: ToolCallRecord): String =
    when (tc.taskKind) {
        "subagent" -> "子代理 · ${tc.taskLabel ?: toolDisplayName(tc.toolName)}"
        "background" -> "后台任务 · ${tc.taskLabel ?: tc.taskId ?: toolDisplayName(tc.toolName)}"
        else -> if (isGitShellCommand(tc)) "Git" else toolDisplayName(tc.toolName)
    }

internal fun resolveTaskActionLabel(action: String?): String? =
    when (action) {
        "invoke" -> "调用"
        "run" -> "运行"
        "status" -> "查询状态"
        "kill" -> "停止"
        "send_input" -> "发送输入"
        "list" -> "列出任务"
        else -> action
    }

internal fun formatTreeDuration(ms: Long): String =
    when {
        ms >= 60_000L -> String.format(Locale.US, "%.1fm", ms / 60_000.0)
        ms >= 1_000L -> String.format(Locale.US, "%.1fs", ms / 1_000.0)
        else -> "${ms}ms"
    }

private fun formatCharCount(length: Int): String =
    if (length >= 1000) String.format(Locale.US, "%.1fk", length / 1000.0) else "$length"

/**
 * 22dp 双色语义 SVG 节点徽章：替代生硬的单色小图标与外框盒子，让每个思考/工具节点拥有独立可辨识的视觉气质。
 */
@Composable
internal fun TreeSemanticIconBadge(
    spec: TreeIconSpec,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    iconSize: Dp = 13.5.dp,
    isError: Boolean = false,
    isRunning: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    val tint =
        when {
            isError -> palette.danger
            isRunning -> palette.accent
            else -> spec.resolveTint(isDark)
        }
    val bgAlpha = if (isDark) 0.16f else 0.11f

    Box(
        modifier =
            modifier
                .size(size)
                .clip(RoundedCornerShape(7.dp))
                .background(tint.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        if (isRunning) {
            CircularProgressIndicator(
                strokeWidth = 1.6.dp,
                color = tint,
                modifier = Modifier.size(iconSize - 1.dp),
            )
        } else {
            KcIcon(
                resId = spec.iconRes,
                size = iconSize,
                tint = tint,
            )
        }
    }
}

/**
 * 矢量树枝连接线：在节点左侧绘制主干纵线与圆润二次贝塞尔分支折角（无任何 ASCII 字符）。
 */
private fun Modifier.treeBranchConnector(
    trunkX: Dp,
    branchEndX: Dp,
    anchorY: Dp,
    isLast: Boolean,
    lineColor: Color,
    strokeWidth: Dp = 1.2.dp,
    cornerRadius: Dp = 6.dp,
): Modifier =
    drawBehind {
        val tx = trunkX.toPx()
        val endX = branchEndX.toPx()
        val ay = anchorY.toPx().coerceAtMost(size.height)
        val r = cornerRadius.toPx().coerceAtMost((endX - tx).coerceAtLeast(1f) * 0.7f).coerceAtMost(ay)
        val sw = strokeWidth.toPx()

        if (!isLast) {
            drawLine(
                color = lineColor,
                start = Offset(tx, 0f),
                end = Offset(tx, size.height),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            val branchPath =
                Path().apply {
                    moveTo(tx, (ay - r).coerceAtLeast(0f))
                    quadraticTo(tx, ay, tx + r, ay)
                    lineTo(endX, ay)
                }
            drawPath(
                path = branchPath,
                color = lineColor,
                style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        } else {
            val lPath =
                Path().apply {
                    moveTo(tx, 0f)
                    lineTo(tx, (ay - r).coerceAtLeast(0f))
                    quadraticTo(tx, ay, tx + r, ay)
                    lineTo(endX, ay)
                }
            drawPath(
                path = lPath,
                color = lineColor,
                style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

private fun Modifier.treeDetailRail(
    railX: Dp,
    lineColor: Color,
    connectToBottom: Boolean = false,
    strokeWidth: Dp = 1.2.dp,
): Modifier =
    drawBehind {
        val x = railX.toPx()
        val endY = if (connectToBottom) size.height else (size.height - 6.dp.toPx()).coerceAtLeast(0f)
        drawLine(
            color = lineColor,
            start = Offset(x, 0f),
            end = Offset(x, endY),
            strokeWidth = strokeWidth.toPx(),
            cap = StrokeCap.Round,
        )
    }

/**
 * Apsis 无框通透版树状执行轨迹：
 * - 去掉每行工具调用的厚重边框盒子，让 22dp 语义双色 SVG 节点直接落在纤细流畅的矢量树枝末端；
 * - 仅在点击展开三级参数/输出或思考长文时浮出精致的色调卡片；
 * - 智能识别 Git/终端/读写/检索/子代理并精简重复 `cd <path> && ` 前缀，整棵树一眼清晰可读。
 */
@Composable
internal fun AssistantExecutionTree(
    turn: ChatTimelineItem.AssistantTurn,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    onOpenSubagent: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val visibleSteps =
        remember(turn.steps, toolDisplayMode, showThinking) {
            turn.steps.mapNotNull { step ->
                val filteredThinking = if (showThinking) step.thinking else null
                val filteredTools =
                    when (toolDisplayMode) {
                        ToolDisplayMode.ZEN -> step.toolCalls.filter { it.status == "error" || it.status == "running" }
                        else -> step.toolCalls
                    }
                val commentary = step.commentaryText
                if (filteredThinking == null && filteredTools.isEmpty() && commentary == null) {
                    null
                } else {
                    step.copy(
                        thinking = filteredThinking,
                        toolCalls = filteredTools,
                    )
                }
            }
        }

    if (visibleSteps.isEmpty()) return

    // 单步纯思考直出轻量折叠行
    if (visibleSteps.size == 1 && !visibleSteps[0].hasTools && !visibleSteps[0].hasCommentary && visibleSteps[0].hasThinking) {
        val onlyStep = visibleSteps[0]
        ThinkingCollapseBox(
            thinking = onlyStep.thinking.orEmpty(),
            initiallyExpanded = onlyStep.isLive && turn.isStreamingThinking,
            isStreaming = onlyStep.isLive && turn.isStreamingThinking,
        )
        return
    }

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.5f

    val totalTools = remember(visibleSteps) { visibleSteps.sumOf { it.toolCalls.size } }
    val totalThinking = remember(visibleSteps) { visibleSteps.count { it.hasThinking } }
    val totalDurationMs = remember(visibleSteps) { visibleSteps.sumOf { it.totalDurationMs } }
    val failedCount = remember(visibleSteps) { visibleSteps.sumOf { s -> s.toolCalls.count { it.status == "error" } } }
    val runningCount = remember(visibleSteps) { visibleSteps.sumOf { s -> s.toolCalls.count { it.status == "running" } } }
    val isActive = turn.isStreaming || runningCount > 0

    var manualExpanded by rememberSaveable(turn.id) { mutableStateOf<Boolean?>(null) }
    val defaultExpanded =
        when (toolDisplayMode) {
            ToolDisplayMode.ALL -> isActive || failedCount > 0
            ToolDisplayMode.HIDE_SUCCESS -> runningCount > 0 || failedCount > 0
            ToolDisplayMode.MINIMAL -> false
            ToolDisplayMode.ZEN -> runningCount > 0 || failedCount > 0
        }
    val expanded = manualExpanded ?: defaultExpanded

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "tree-root-chevron",
    )

    // 根节点叠层彩色双色微缩图标（优先展示出现过的不同语义类别：思考 + Git + 终端 + 读写…）
    val stackedSpecs =
        remember(visibleSteps, totalThinking) {
            val specs = ArrayList<TreeIconSpec>(3)
            if (totalThinking > 0) {
                specs.add(TreeIcons.Thinking)
            }
            for (step in visibleSteps) {
                for (tc in step.toolCalls) {
                    val spec = resolveToolIconSpec(tc)
                    if (spec !in specs) {
                        specs.add(spec)
                        if (specs.size >= 3) break
                    }
                }
                if (specs.size >= 3) break
            }
            specs.ifEmpty { listOf(TreeIcons.Graph) }
        }

    val activeTool =
        remember(visibleSteps) {
            visibleSteps.asReversed().firstNotNullOfOrNull { step ->
                step.toolCalls.lastOrNull { it.status == "running" } ?: step.toolCalls.lastOrNull()
            }
        }

    val rootTitle =
        remember(visibleSteps.size, totalThinking, totalTools, failedCount, isActive, activeTool) {
            buildTreeRootTitle(
                stepCount = visibleSteps.size,
                thinkingCount = totalThinking,
                toolCount = totalTools,
                failedCount = failedCount,
                isActive = isActive,
                activeTool = activeTool,
            )
        }

    val targetRootBg =
        when {
            failedCount > 0 -> palette.danger.copy(alpha = if (isDark) 0.11f else 0.08f)
            expanded -> palette.cardAlt.copy(alpha = if (isDark) 0.42f else 0.55f)
            isActive -> palette.accent.copy(alpha = if (isDark) 0.10f else 0.07f)
            else -> palette.cardAlt.copy(alpha = if (isDark) 0.34f else 0.48f)
        }
    val rootBg by animateColorAsState(
        targetValue = targetRootBg,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "tree-root-bg",
    )
    val trunkColor =
        when {
            failedCount > 0 -> palette.danger.copy(alpha = 0.42f)
            isActive -> palette.accent.copy(alpha = 0.45f)
            else -> palette.secondaryText.copy(alpha = if (isDark) 0.24f else 0.26f)
        }
    val defaultSubTrunkColor =
        when {
            failedCount > 0 -> palette.danger.copy(alpha = 0.34f)
            isActive -> palette.accent.copy(alpha = 0.36f)
            else -> palette.secondaryText.copy(alpha = if (isDark) 0.18f else 0.20f)
        }

    Column(modifier = modifier.fillMaxWidth()) {
        // 轻盈通透的根节点摘要行（去掉厚重外框，突出彩色双色 SVG 叠层徽章）
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .springPress(0.985f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(rootBg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        manualExpanded = !expanded
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "收起执行树" else "展开执行树",
                tint = if (expanded || isActive) palette.secondaryText else palette.mutedText,
                modifier =
                    Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
            )

            when {
                isActive -> {
                    TreeSemanticIconBadge(
                        spec = TreeIcons.Graph,
                        size = 22.dp,
                        iconSize = 13.dp,
                        isRunning = true,
                    )
                }

                failedCount > 0 -> {
                    Box(
                        modifier =
                            Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(palette.danger.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Error,
                            contentDescription = null,
                            tint = palette.danger,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                else -> {
                    StackedSemanticIconBadges(specs = stackedSpecs, palette = palette)
                }
            }

            Text(
                text = rootTitle,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color =
                    when {
                        failedCount > 0 -> palette.danger
                        isActive -> palette.accent
                        else -> palette.foreground.copy(alpha = 0.90f)
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (totalDurationMs > 0L) {
                Text(
                    text = formatTreeDuration(totalDurationMs),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                    color = palette.mutedText,
                )
            }

            if (visibleSteps.size > 1) {
                Text(
                    text = "${visibleSteps.size} 步",
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    color = if (isActive) palette.accent else palette.secondaryText,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isActive) {
                                    palette.accent.copy(alpha = 0.14f)
                                } else {
                                    palette.canvas.copy(alpha = if (isDark) 0.45f else 0.70f)
                                },
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // 折叠且运行时的单行实时叶子预告
        if (!expanded && isActive && activeTool != null) {
            val activeSpec = remember(activeTool) { resolveToolIconSpec(activeTool) }
            val activeSummary = remember(activeTool) { formatCompactArgsSummary(activeTool) }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .treeBranchConnector(
                            trunkX = 18.dp,
                            branchEndX = 30.dp,
                            anchorY = 17.dp,
                            isLast = true,
                            lineColor = palette.accent.copy(alpha = 0.44f),
                        )
                        .padding(start = 34.dp, top = 5.dp, end = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                TreeSemanticIconBadge(
                    spec = activeSpec,
                    size = 20.dp,
                    iconSize = 12.5.dp,
                    isRunning = activeTool.status == "running",
                )
                Text(
                    text = resolveToolTitle(activeTool),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.secondaryText,
                )
                if (activeSummary.isNotBlank()) {
                    Text(
                        text = activeSummary,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 展开后的无框通透层级树体
        AnimatedVisibility(
            visible = expanded,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = MotionTokens.TreeNodeSpring,
                ) + fadeIn(tween(190, easing = FastOutSlowInEasing)),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = MotionTokens.SheetCollapseSpring,
                ) + fadeOut(tween(145, easing = FastOutSlowInEasing)),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp),
            ) {
                visibleSteps.forEachIndexed { index, step ->
                    val isLastStep = index == visibleSteps.lastIndex
                    val branchColor =
                        when {
                            step.hasError -> palette.danger.copy(alpha = 0.44f)
                            step.hasRunning -> palette.accent.copy(alpha = 0.46f)
                            else -> trunkColor
                        }
                    val subBranchColor =
                        when {
                            step.hasError -> palette.danger.copy(alpha = 0.36f)
                            step.hasRunning -> palette.accent.copy(alpha = 0.38f)
                            else -> defaultSubTrunkColor
                        }
                    ExecutionStepBranch(
                        step = step,
                        isLastStep = isLastStep,
                        trunkColor = branchColor,
                        subTrunkColor = subBranchColor,
                        isStreamingThinking = step.isLive && turn.isStreamingThinking,
                        onOpenSubagent = onOpenSubagent,
                    )
                }
            }
        }
    }
}

private fun buildTreeRootTitle(
    stepCount: Int,
    thinkingCount: Int,
    toolCount: Int,
    failedCount: Int,
    isActive: Boolean,
    activeTool: ToolCallRecord?,
): String {
    if (isActive) {
        val currentAction =
            activeTool?.let { " · ${resolveToolTitle(it)}" }
                ?: if (thinkingCount > 0) " · 正在思考…" else " · 执行中…"
        return if (stepCount > 1) {
            "执行中 · 第 $stepCount 步$currentAction"
        } else {
            "执行中$currentAction"
        }
    }

    val parts = ArrayList<String>(4)
    if (thinkingCount > 0) {
        parts.add(if (thinkingCount > 1) "$thinkingCount 次思考" else "已思考")
    }
    if (toolCount > 0) {
        parts.add("$toolCount 次工具")
    }
    if (failedCount > 0) {
        parts.add("$failedCount 项出错")
    }
    return parts.ifEmpty { listOf("执行过程") }.joinToString(" · ")
}

@Composable
private fun StackedSemanticIconBadges(
    specs: List<TreeIconSpec>,
    palette: KeyCodePalette,
) {
    val isDark = palette.canvas.luminance() < 0.5f
    val badgeSize = 21.dp
    val overlapStep = 14.dp
    val totalWidth = badgeSize + overlapStep * (specs.size - 1).coerceAtLeast(0)

    Box(
        modifier = Modifier.width(totalWidth),
        contentAlignment = Alignment.CenterStart,
    ) {
        specs.forEachIndexed { idx, spec ->
            val tint = spec.resolveTint(isDark)
            Box(
                modifier =
                    Modifier
                        .offset(x = overlapStep * idx)
                        .size(badgeSize)
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.canvas)
                        .border(1.dp, palette.canvas, RoundedCornerShape(7.dp))
                        .background(tint.copy(alpha = if (isDark) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(
                    resId = spec.iconRes,
                    size = 12.5.dp,
                    tint = tint,
                )
            }
        }
    }
}

@Composable
private fun ExecutionStepBranch(
    step: ExecutionStepNode,
    isLastStep: Boolean,
    trunkColor: Color,
    subTrunkColor: Color,
    isStreamingThinking: Boolean,
    onOpenSubagent: ((String) -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val childCount = (if (step.hasCommentary) 1 else 0) + step.toolCalls.size

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .treeBranchConnector(
                    trunkX = 18.dp,
                    branchEndX = 31.dp,
                    anchorY = 18.dp,
                    isLast = isLastStep,
                    lineColor = trunkColor,
                )
                .padding(start = 34.dp, top = 2.dp, bottom = 2.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            when {
                // 情况 1：有思考节点（其触发的工具挂在下方二级因果子枝）
                step.hasThinking -> {
                    TreeThinkingBranchRow(
                        stepId = step.id,
                        thinking = step.thinking.orEmpty(),
                        isLive = isStreamingThinking,
                        hasChildren = childCount > 0,
                        subTrunkColor = subTrunkColor,
                    )
                    if (childCount > 0) {
                        ExecutionStepChildren(
                            step = step,
                            subTrunkColor = subTrunkColor,
                            onOpenSubagent = onOpenSubagent,
                        )
                    }
                }

                // 情况 2：无思考，单工具直接一级挂出
                !step.hasCommentary && step.toolCalls.size == 1 -> {
                    TreeToolCallNode(
                        tc = step.toolCalls[0],
                        onOpenSubagent = onOpenSubagent,
                    )
                }

                // 情况 3：无思考，仅一段中间说明
                step.hasCommentary && step.toolCalls.isEmpty() -> {
                    TreeCommentaryLeaf(text = step.commentaryText.orEmpty())
                }

                // 情况 4：无思考，多工具并发组
                else -> {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 32.dp)
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TreeSemanticIconBadge(
                            spec = TreeIcons.Graph,
                            isRunning = step.hasRunning,
                            isError = step.hasError,
                        )
                        Text(
                            text = "并发调用 ${step.toolCalls.size} 项工具",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.secondaryText,
                        )
                    }
                    ExecutionStepChildren(
                        step = step,
                        subTrunkColor = subTrunkColor,
                        onOpenSubagent = onOpenSubagent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExecutionStepChildren(
    step: ExecutionStepNode,
    subTrunkColor: Color,
    onOpenSubagent: ((String) -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val totalChildren = (if (step.hasCommentary) 1 else 0) + step.toolCalls.size
    var childCursor = 0

    // railX = 13.dp 正对上方 22dp 图标徽章中心（2dp padding + 11dp 半宽 = 13dp）
    Column(modifier = Modifier.fillMaxWidth()) {
        if (step.hasCommentary) {
            childCursor += 1
            val isLastChild = childCursor == totalChildren
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .treeBranchConnector(
                            trunkX = 13.dp,
                            branchEndX = 25.dp,
                            anchorY = 16.dp,
                            isLast = isLastChild,
                            lineColor = subTrunkColor,
                        )
                        .padding(start = 28.dp, top = 1.dp, bottom = 2.dp),
            ) {
                TreeCommentaryLeaf(text = step.commentaryText.orEmpty())
            }
        }

        step.toolCalls.forEach { tc ->
            childCursor += 1
            val isLastChild = childCursor == totalChildren
            val childLineColor =
                when (tc.status) {
                    "error" -> palette.danger.copy(alpha = 0.48f)
                    "running" -> palette.accent.copy(alpha = 0.50f)
                    else -> subTrunkColor
                }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .treeBranchConnector(
                            trunkX = 13.dp,
                            branchEndX = 25.dp,
                            anchorY = 17.dp,
                            isLast = isLastChild,
                            lineColor = childLineColor,
                        )
                        .padding(start = 28.dp, top = 1.dp, bottom = 2.dp),
            ) {
                TreeToolCallNode(
                    tc = tc,
                    onOpenSubagent = onOpenSubagent,
                )
            }
        }
    }
}

@Composable
private fun TreeThinkingBranchRow(
    stepId: String,
    thinking: String,
    isLive: Boolean,
    hasChildren: Boolean,
    subTrunkColor: Color,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var manualExpanded by rememberSaveable("think:$stepId") { mutableStateOf<Boolean?>(null) }
    val expanded = manualExpanded ?: isLive
    var fullExpand by remember(stepId) { mutableStateOf(false) }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "tree-think-chevron",
    )

    val phases = remember(thinking) { parseThinkingPhases(thinking) }
    val previewLine = remember(thinking) { extractLiveThoughtLine(thinking) }
    val countLabel = remember(thinking.length) { formatCharCount(thinking.length) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        manualExpanded = !expanded
                    }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TreeSemanticIconBadge(
                spec = TreeIcons.Thinking,
                isRunning = isLive,
            )
            Text(
                text = if (isLive) "思考中…" else "思考",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (isLive) palette.accent else palette.foreground.copy(alpha = 0.86f),
            )
            if (!expanded && previewLine.isNotBlank()) {
                Text(
                    text = previewLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                text = "${countLabel}字",
                style =
                    MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                color = palette.mutedText.copy(alpha = 0.85f),
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起思考" else "展开思考",
                tint = palette.mutedText,
                modifier =
                    Modifier
                        .size(15.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = MotionTokens.TreeNodeSpring,
                ) + fadeIn(tween(190, easing = FastOutSlowInEasing)),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = MotionTokens.SheetCollapseSpring,
                ) + fadeOut(tween(145, easing = FastOutSlowInEasing)),
        ) {
            val railModifier =
                Modifier.treeDetailRail(
                    railX = 13.dp,
                    lineColor = subTrunkColor,
                    connectToBottom = hasChildren,
                )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(railModifier)
                        .padding(start = 28.dp, top = 3.dp, bottom = 6.dp, end = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(palette.card.copy(alpha = 0.88f))
                            .border(0.5.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(11.dp))
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val maxPreviewChars = 1200
                        val truncated = !fullExpand && thinking.length > maxPreviewChars
                        if (phases.size > 1 && !truncated) {
                            phases.forEachIndexed { idx, phase ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${idx + 1}. ${phase.title}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.accent,
                                    )
                                    Text(
                                        text = phase.content,
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                        color = palette.secondaryText,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = if (truncated) thinking.take(maxPreviewChars) + "…" else thinking,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = palette.secondaryText,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (thinking.length > maxPreviewChars) {
                                Text(
                                    text = if (fullExpand) "收起长文" else "展开全部 ($countLabel 字)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent,
                                    modifier =
                                        Modifier
                                            .clickable { fullExpand = !fullExpand }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = "复制思考",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.mutedText,
                                modifier =
                                    Modifier
                                        .clickable {
                                            clipboard.setText(AnnotatedString(thinking))
                                            Toast.makeText(context, "思考内容已复制", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TreeCommentaryLeaf(
    text: String,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TreeSemanticIconBadge(
            spec = TreeIcons.Todo,
            size = 20.dp,
            iconSize = 12.dp,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = palette.secondaryText,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 无框通透工具节点：
 * - 收起时无笨重外框，只展示 22dp 语义双色 SVG 徽章 + 工具名 + 精简命令/路径摘要 + 耗时；
 * - 点击后原地平滑展开三级详情卡片（调用参数 / 执行输出 / 绕沙盒提示 / 子代理入口）。
 */
@Composable
internal fun TreeToolCallNode(
    tc: ToolCallRecord,
    onOpenSubagent: ((String) -> Unit)? = null,
) {
    var expanded by rememberSaveable("tool:${tc.toolCallId}") { mutableStateOf(tc.status == "error") }
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "tree-tool-chevron",
    )

    val toolTitle = remember(tc.toolName, tc.taskKind, tc.taskLabel, tc.taskId, tc.argsSummary) { resolveToolTitle(tc) }
    val iconSpec = remember(tc.toolName, tc.taskKind, tc.argsSummary) { resolveToolIconSpec(tc) }
    val compactArgs = remember(tc.toolName, tc.argsSummary) { formatCompactArgsSummary(tc) }
    val actionLabel = remember(tc.taskAction) { resolveTaskActionLabel(tc.taskAction) }
    val hasExpandableDetail = tc.argsJson.isNotBlank() || !tc.resultText.isNullOrBlank() || tc.bypassedSandbox

    val rowHighlightBg by animateColorAsState(
        targetValue =
            when {
                tc.status == "error" -> palette.danger.copy(alpha = 0.08f)
                expanded -> palette.cardAlt.copy(alpha = 0.42f)
                else -> Color.Transparent
            },
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "tree-tool-bg",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(rowHighlightBg)
                    .then(
                        if (hasExpandableDetail) {
                            Modifier.clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                expanded = !expanded
                            }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TreeSemanticIconBadge(
                spec = iconSpec,
                isError = tc.status == "error",
                isRunning = tc.status == "running",
            )

            Text(
                text = toolTitle,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (tc.status == "error") palette.danger else palette.foreground.copy(alpha = 0.90f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (compactArgs.isNotBlank()) {
                Text(
                    text = compactArgs,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (tc.status == "error") {
                Text(
                    text = "失败",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.danger,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.danger.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                )
            }

            if (tc.bypassedSandbox) {
                Text(
                    text = "宿主机",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.warning,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.warning.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                )
            }

            if (tc.durationMs != null) {
                Text(
                    text = formatTreeDuration(tc.durationMs),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                    color = palette.mutedText.copy(alpha = 0.85f),
                )
            }

            if (hasExpandableDetail) {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起详情" else "展开详情",
                    tint = palette.mutedText,
                    modifier =
                        Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        if (tc.taskKind != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actionLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                    )
                }
                tc.taskId?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (tc.taskKind == "subagent" && !tc.taskId.isNullOrBlank() && onOpenSubagent != null) {
                    val childId = tc.taskId
                    Text(
                        text = "查看完整对话 ›",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.12f))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenSubagent(childId)
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // 三级叶子：展开后的精致色调卡片
        AnimatedVisibility(
            visible = expanded && hasExpandableDetail,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = MotionTokens.TreeNodeSpring,
                ) + fadeIn(tween(190, easing = FastOutSlowInEasing)),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = MotionTokens.SheetCollapseSpring,
                ) + fadeOut(tween(145, easing = FastOutSlowInEasing)),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 30.dp, top = 4.dp, bottom = 6.dp, end = 2.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.card)
                        .border(0.5.dp, palette.border.copy(alpha = 0.60f), RoundedCornerShape(11.dp))
                        .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (tc.bypassedSandbox) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "此命令绕过终端沙盒，直接在宿主机执行。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.warning,
                        )
                    }
                }
                if (tc.argsJson.isNotBlank()) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.chrome)
                                .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "调用参数",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                        Text(
                            text = tc.argsJson,
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 16.sp,
                                ),
                            color = palette.secondaryText,
                        )
                    }
                }
                if (!tc.resultText.isNullOrBlank()) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.codeBackground)
                                .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "执行输出",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.mutedText,
                            )
                            Text(
                                text = "复制",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier =
                                    Modifier.clickable {
                                        clipboard.setText(AnnotatedString(tc.resultText))
                                        Toast.makeText(context, "输出已复制", Toast.LENGTH_SHORT).show()
                                    },
                            )
                        }
                        Text(
                            text = tc.resultText.take(2000),
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 17.sp,
                                ),
                            color = palette.codeText,
                        )
                    }
                }
            }
        }
    }
}
