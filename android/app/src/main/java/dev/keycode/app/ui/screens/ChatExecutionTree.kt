package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    when (action?.trim()?.lowercase()) {
        "invoke" -> "调用"
        "define" -> "定义角色"
        "message" -> "发消息"
        "workflow" -> "编排工作流"
        "add" -> "新增节点"
        "run" -> "运行"
        "status" -> "查询状态"
        "kill" -> "停止"
        "kill_all" -> "全部停止"
        "send_input" -> "发送输入"
        "list" -> "列出任务"
        "model" -> "切模型"
        "title" -> "命名群组"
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
 * 16×12dp 实时工具执行遥测波形指示器（100% Draw 阶段直绘，0 重组）：
 * - 掌机像素 LCD 模式：3 列 4 格堆叠荧光像素 LED，错相跳动；
 * - 现代液态玻璃模式：3 根圆头谐波微条，按工具语义色平滑呼吸律动。
 */
@Composable
internal fun ToolActivityEqualizer(
    color: Color,
    isRetro: Boolean,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "tool-activity-eq")
    val phaseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tool-eq-phase",
    )

    Spacer(
        modifier = modifier
            .size(width = 16.dp, height = 12.dp)
            .drawBehind {
                val p = phaseState.value
                val phases = floatArrayOf(0f, 1.9f, 3.7f)
                val cols = 3
                val gapPx = 2.dp.toPx()
                val barW = ((size.width - gapPx * (cols - 1)) / cols).coerceAtLeast(1.5.dp.toPx())

                if (isRetro) {
                    val rows = 4
                    val cellGap = 1.dp.toPx()
                    val cellH = ((size.height - cellGap * (rows - 1)) / rows).coerceAtLeast(1.dp.toPx())
                    for (c in 0 until cols) {
                        val norm = (0.5f + 0.5f * sin(p + phases[c])).coerceIn(0f, 1f)
                        val litCount = (1 + (norm * rows).toInt()).coerceIn(1, rows)
                        val x = c * (barW + gapPx)
                        for (r in 0 until rows) {
                            val fromBottom = rows - 1 - r
                            val y = r * (cellH + cellGap)
                            val isLit = fromBottom < litCount
                            drawRect(
                                color = color.copy(alpha = if (isLit) 0.92f else 0.16f),
                                topLeft = Offset(x, y),
                                size = Size(barW, cellH),
                            )
                        }
                    }
                } else {
                    val radius = barW * 0.5f
                    for (c in 0 until cols) {
                        val norm = (0.28f + 0.72f * (0.5f + 0.5f * sin(p + phases[c]))).coerceIn(0.24f, 1f)
                        val h = (size.height * norm).coerceAtLeast(barW)
                        val x = c * (barW + gapPx) + radius
                        val topY = (size.height - h) * 0.5f
                        drawLine(
                            color = color.copy(alpha = 0.88f),
                            start = Offset(x, topY + radius),
                            end = Offset(x, (topY + h - radius).coerceAtLeast(topY + radius)),
                            strokeWidth = barW,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            },
    )
}

/**
 * 22dp 双色语义 SVG 节点徽章（精密遥测双模动效，0 帧重组）：
 * - 掌机像素 LCD 模式：外框 8 段像素追踪跑马灯（主荧光头 + 2 段余辉拖尾）+ 稳重图标微脉冲；
 * - 现代液态玻璃模式：双段精密雷达扫描光弧 + 柔和语义色呼吸光晕（严格遵循工具自身语义色）。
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
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val baseTint = spec.resolveTint(isDark)
    val tint = if (isError) palette.danger else baseTint
    val bgAlpha = if (isDark) 0.17f else 0.12f

    if (!isRunning) {
        Box(
            modifier =
                modifier
                    .size(size)
                    .clip(RoundedCornerShape(if (isRetro) 5.dp else 7.dp))
                    .background(tint.copy(alpha = bgAlpha)),
            contentAlignment = Alignment.Center,
        ) {
            KcIcon(
                resId = spec.iconRes,
                size = iconSize,
                tint = tint,
            )
        }
        return
    }

    val infinite = rememberInfiniteTransition(label = "precision-badge-telemetry")
    val phaseState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1280, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "badge-telemetry-phase",
    )
    val breathState = infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "badge-breath",
    )

    Box(
        modifier =
            modifier
                .size(size)
                .drawBehind {
                    val t = phaseState.value
                    if (isRetro) {
                        // 8 段绕方框顺时针巡检的像素荧光块
                        val segSize = 2.4.dp.toPx()
                        val pad = 0.6.dp.toPx()
                        val w = this.size.width
                        val h = this.size.height
                        val midX = (w - segSize) * 0.5f
                        val midY = (h - segSize) * 0.5f
                        val maxX = (w - segSize - pad).coerceAtLeast(pad)
                        val maxY = (h - segSize - pad).coerceAtLeast(pad)
                        val pts = arrayOf(
                            Offset(pad, pad),
                            Offset(midX, pad),
                            Offset(maxX, pad),
                            Offset(maxX, midY),
                            Offset(maxX, maxY),
                            Offset(midX, maxY),
                            Offset(pad, maxY),
                            Offset(pad, midY),
                        )
                        val head = ((t * pts.size).toInt()) % pts.size
                        for (i in pts.indices) {
                            val dist = (head - i + pts.size) % pts.size
                            val alpha = when (dist) {
                                0 -> 0.96f
                                1 -> 0.58f
                                2 -> 0.24f
                                else -> 0.08f
                            }
                            drawRect(
                                color = tint.copy(alpha = alpha),
                                topLeft = pts[i],
                                size = Size(segSize, segSize),
                            )
                        }
                    } else {
                        val deg = t * 360f
                        val strokePx = 1.4.dp.toPx()
                        val inset = strokePx * 0.65f
                        val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
                        val topLeft = Offset(inset, inset)
                        // 底层淡色轨环
                        drawCircle(
                            color = tint.copy(alpha = 0.14f),
                            radius = (this.size.minDimension * 0.5f) - inset,
                            style = Stroke(width = strokePx * 0.85f),
                        )
                        // 主雷达扫描弧（工具语义色）
                        drawArc(
                            color = tint.copy(alpha = 0.90f),
                            startAngle = deg,
                            sweepAngle = 108f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                        // 对侧微弱平衡弧
                        drawArc(
                            color = tint.copy(alpha = 0.32f),
                            startAngle = deg + 180f,
                            sweepAngle = 44f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx * 0.8f, cap = StrokeCap.Round),
                        )
                    }
                }
                .padding(if (isRetro) 3.dp else 2.2.dp)
                .clip(RoundedCornerShape(if (isRetro) 3.dp else 6.dp))
                .background(tint.copy(alpha = if (isDark) 0.20f else 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                val s = breathState.value
                scaleX = s
                scaleY = s
            },
        ) {
            KcIcon(
                resId = spec.iconRes,
                size = iconSize - 1.dp,
                tint = tint,
            )
        }
    }
}

/**
 * 矢量树枝连接线：在节点左侧绘制主干纵线与圆润二次贝塞尔分支折角，
 * 运行中支持沿折角流过的发光能量小光点（全在 drawBehind 内计算，0 重组）。
 */
private fun Modifier.treeBranchConnector(
    trunkX: Dp,
    branchEndX: Dp,
    anchorY: Dp,
    isLast: Boolean,
    lineColor: Color,
    strokeWidth: Dp = 1.2.dp,
    cornerRadius: Dp = 6.dp,
    pulseProgressState: State<Float>? = null,
    pulseColor: Color = lineColor,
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

        // 三段衰减信号包：从主干顺着贝塞尔折角流向当前活跃工具节点
        if (pulseProgressState != null) {
            fun sampleAt(tRaw: Float): Offset {
                val t = tRaw.coerceIn(0f, 1f)
                return when {
                    t < 0.55f -> {
                        val u = t / 0.55f
                        Offset(tx, u * (ay - r).coerceAtLeast(0f))
                    }
                    t < 0.75f -> {
                        val u = (t - 0.55f) / 0.20f
                        val inv = 1f - u
                        val x = inv * inv * tx + 2f * inv * u * tx + u * u * (tx + r)
                        val y = inv * inv * (ay - r).coerceAtLeast(0f) + 2f * inv * u * ay + u * u * ay
                        Offset(x, y)
                    }
                    else -> {
                        val u = (t - 0.75f) / 0.25f
                        Offset(tx + r + u * (endX - (tx + r)), ay)
                    }
                }
            }

            val headT = pulseProgressState.value.coerceIn(0f, 1f)
            val trailOffsets = floatArrayOf(0f, 0.055f, 0.11f)
            val trailRadii = floatArrayOf(2.0.dp.toPx(), 1.45.dp.toPx(), 1.0.dp.toPx())
            val trailAlphas = floatArrayOf(0.95f, 0.52f, 0.22f)
            for (i in trailOffsets.indices) {
                val segT = headT - trailOffsets[i]
                if (segT <= 0.01f || segT >= 0.99f) continue
                val pos = sampleAt(segT)
                val env = sin(segT * PI).toFloat().coerceIn(0f, 1f)
                if (i == 0) {
                    drawCircle(
                        color = pulseColor.copy(alpha = 0.26f * env),
                        radius = 4.4.dp.toPx(),
                        center = pos,
                    )
                }
                drawCircle(
                    color = pulseColor.copy(alpha = trailAlphas[i] * env),
                    radius = trailRadii[i],
                    center = pos,
                )
            }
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

    // 单步纯思考直出轻量折叠行（同样默认折叠，保持对话清爽）
    if (visibleSteps.size == 1 && !visibleSteps[0].hasTools && !visibleSteps[0].hasCommentary && visibleSteps[0].hasThinking) {
        val onlyStep = visibleSteps[0]
        ThinkingCollapseBox(
            thinking = onlyStep.thinking.orEmpty(),
            initiallyExpanded = false,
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

    // 默认全部不展开工具调用，保持主对话干净利落；点击即可展开查看完整树状执行轨迹
    var manualExpanded by rememberSaveable(turn.id) { mutableStateOf<Boolean?>(null) }
    val expanded = manualExpanded ?: false

    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.AnimePopSpring,
        label = "tree-root-chevron",
    )

    // 完成瞬间「Kira☆」星芒绽放 + Q 弹缩放反馈；出错瞬间俏皮轻颤
    var wasActive by remember(turn.id) { mutableStateOf(isActive) }
    var prevFailedCount by remember(turn.id) { mutableStateOf(failedCount) }
    val clearBurstAnim = remember(turn.id) { Animatable(0f) }
    val errorShakeAnim = remember(turn.id) { Animatable(0f) }
    val clearBurstState = clearBurstAnim.asState()
    val errorShakeState = errorShakeAnim.asState()

    LaunchedEffect(isActive, failedCount) {
        if (wasActive && !isActive && failedCount == 0 && totalTools > 0) {
            clearBurstAnim.snapTo(0f)
            clearBurstAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            )
            clearBurstAnim.snapTo(0f)
        }
        wasActive = isActive
        if (failedCount > prevFailedCount) {
            errorShakeAnim.snapTo(0f)
            errorShakeAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 380, easing = LinearEasing),
            )
            errorShakeAnim.snapTo(0f)
        }
        prevFailedCount = failedCount
    }

    // 仅在运行中启用一条低成本无限循环，同时驱动斜向流星扫光与树枝能量光点
    val activeFlowState: State<Float>? = if (isActive) {
        val activeInf = rememberInfiniteTransition(label = "anime-tree-flow")
        activeInf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "anime-flow-t",
        )
    } else {
        null
    }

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
    val rootBgState = animateColorAsState(
        targetValue = targetRootBg,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "tree-root-bg",
    )
    val motionScheduler = LocalMotionScheduler.current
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
        // 精密遥测根节点摘要行：运行期语义色底轨光束 / LCD 分段追光 + 完成瞬间翡翠确认扫光 + 出错微颤
        val activeSemanticColor = activeTool?.let { resolveToolIconSpec(it).resolveTint(isDark) } ?: palette.accent
        val clearSweepColor = palette.success
        val treeStyle = LocalUiMaterialStyle.current
        val isRetroTree = treeStyle == UiMaterialStyle.RETRO_LCD
        val isHakimiTree = treeStyle == UiMaterialStyle.ANIME_HAKIMI
        val retroTree = retroLcdTokens(isDark)
        val hakimiTree = hakimiTokens(isDark)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .graphicsLayer {
                        val b = clearBurstState.value
                        if (b > 0.001f) {
                            val settle = 1f + 0.015f * sin(b * PI).toFloat()
                            scaleX = settle
                            scaleY = settle
                        }
                        val sh = errorShakeState.value
                        if (sh > 0.001f) {
                            val damp = (1f - sh)
                            translationX = sin(sh * 5f * PI).toFloat() * 3.5.dp.toPx() * damp
                        }
                    }
                    .springPress(0.985f)
                    .then(
                        when {
                            isRetroTree -> Modifier.retroHardBox(
                                cornerRadius = 6.dp,
                                backgroundColor = if (isActive) retroTree.lcdBg else retroTree.card,
                                borderColor = if (failedCount > 0) retroTree.stopRed else retroTree.border,
                                shadowColor = retroTree.hardShadow,
                                borderWidth = 1.5.dp,
                                shadowOffsetX = 2.dp,
                                shadowOffsetY = 2.dp,
                                topBevelColor = retroTree.topBevel,
                            )
                            isHakimiTree -> Modifier.hakimiAnimeCard(
                                cornerRadius = 14.dp,
                                dark = isDark,
                                backgroundColor = if (isActive) palette.card else hakimiTree.cardBg,
                                accentBorder = when {
                                    failedCount > 0 -> hakimiTree.eyeLeftRuby
                                    isActive -> hakimiTree.goldTrim
                                    else -> hakimiTree.inkOutline
                                },
                                shadowOffsetY = 2.dp,
                                showSparkle = isActive,
                            )
                            else -> Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .drawBehind { drawRect(rootBgState.value) }
                        },
                    )
                    .drawWithCache {
                        val sheenAlpha = if (isDark) 0.11f else 0.08f
                        onDrawWithContent {
                            drawContent()
                            // 运行态精密遥测底轨（掌机=10格LCD追光；哈基米=星穹极光彗星流光；现代=语义色流光）
                            val flow = activeFlowState?.value
                            if (flow != null) {
                                if (isRetroTree) {
                                    val segCount = 10
                                    val padX = 6.dp.toPx()
                                    val gap = 2.dp.toPx()
                                    val railH = 2.2.dp.toPx()
                                    val railY = size.height - railH - 2.dp.toPx()
                                    val usableW = (size.width - padX * 2f - gap * (segCount - 1)).coerceAtLeast(10f)
                                    val segW = usableW / segCount
                                    val head = flow * (segCount + 2) - 1f
                                    for (i in 0 until segCount) {
                                        val d = head - i
                                        val a = when {
                                            d in 0f..1.1f -> 0.88f
                                            d in 1.1f..2.4f -> 0.44f
                                            d in 2.4f..3.6f -> 0.18f
                                            else -> 0.07f
                                        }
                                        drawRect(
                                            color = retroTree.lcdInk.copy(alpha = a),
                                            topLeft = Offset(padX + i * (segW + gap), railY),
                                            size = Size(segW, railH),
                                        )
                                    }
                                } else if (isHakimiTree) {
                                    val railInset = 12.dp.toPx()
                                    val railY = size.height - 3.dp.toPx()
                                    val usableW = (size.width - railInset * 2f).coerceAtLeast(12f)
                                    val cometW = usableW * 0.32f
                                    val cometX = railInset - cometW + flow * (usableW + cometW)
                                    val clampedStart = cometX.coerceIn(railInset, railInset + usableW)
                                    val clampedEnd = (cometX + cometW).coerceIn(railInset, railInset + usableW)
                                    if (clampedEnd > clampedStart) {
                                        drawLine(
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    hakimiTree.auroraStart.copy(alpha = 0.72f),
                                                    hakimiTree.eyeLeftRuby.copy(alpha = 0.66f),
                                                    hakimiTree.eyeRightGold.copy(alpha = 0.72f),
                                                ),
                                                startX = cometX,
                                                endX = cometX + cometW,
                                            ),
                                            start = Offset(clampedStart, railY),
                                            end = Offset(clampedEnd, railY),
                                            strokeWidth = 1.9.dp.toPx(),
                                            cap = StrokeCap.Round,
                                        )
                                        drawCircle(
                                            color = Color.White.copy(alpha = 0.78f),
                                            radius = 1.6.dp.toPx(),
                                            center = Offset(clampedEnd, railY),
                                        )
                                    }
                                } else {
                                    // 轻质单色语义扫光
                                    val bandW = size.width * 0.36f
                                    val startX = -bandW + flow * (size.width + bandW * 2f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                activeSemanticColor.copy(alpha = sheenAlpha),
                                                Color.Transparent,
                                            ),
                                            startX = startX,
                                            endX = startX + bandW,
                                        ),
                                    )
                                    // 底部 2dp 精密流光进度线
                                    val railH = 2.dp.toPx()
                                    val railY = size.height - railH
                                    drawRect(
                                        color = activeSemanticColor.copy(alpha = 0.12f),
                                        topLeft = Offset(0f, railY),
                                        size = Size(size.width, railH),
                                    )
                                    val cometW = size.width * 0.32f
                                    val cometX = -cometW + flow * (size.width + cometW * 1.4f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                activeSemanticColor.copy(alpha = 0.85f),
                                                activeSemanticColor.copy(alpha = 0.35f),
                                                Color.Transparent,
                                            ),
                                            startX = cometX,
                                            endX = cometX + cometW,
                                        ),
                                        topLeft = Offset(0f, railY),
                                        size = Size(size.width, railH),
                                    )
                                }
                            }
                            // 完成瞬间：利落的翡翠确认横扫（替代四芒星散射）
                            val sweep = clearBurstState.value
                            if (sweep > 0.005f && sweep < 0.995f) {
                                val fade = (1f - sweep).coerceIn(0f, 1f)
                                val sweepW = size.width * 0.42f
                                val sx = -sweepW * 0.5f + sweep * (size.width + sweepW)
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            clearSweepColor.copy(alpha = 0.24f * fade),
                                            Color.Transparent,
                                        ),
                                        startX = sx,
                                        endX = sx + sweepW,
                                    ),
                                )
                                val railH = 2.dp.toPx()
                                drawRect(
                                    color = clearSweepColor.copy(alpha = 0.72f * fade),
                                    topLeft = Offset(0f, size.height - railH),
                                    size = Size(size.width * sweep.coerceIn(0f, 1f), railH),
                                )
                            }
                        }
                    }
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 320_000_000L)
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
                        .graphicsLayer { rotationZ = chevronRotationState.value },
            )

            val badgeMode = when {
                isActive -> "running"
                failedCount > 0 -> "error"
                else -> "done"
            }
            AnimatedContent(
                targetState = badgeMode,
                transitionSpec = {
                    (scaleIn(initialScale = 0.86f, animationSpec = MotionTokens.ScaleRevealSpring) + fadeIn(MotionTokens.FadeTween)) togetherWith
                        (scaleOut(targetScale = 0.92f, animationSpec = tween(110)) + fadeOut(MotionTokens.ExitFadeTween))
                },
                label = "tree-root-badge-transition",
            ) { mode ->
                when (mode) {
                    "running" -> {
                        TreeSemanticIconBadge(
                            spec = activeTool?.let { resolveToolIconSpec(it) } ?: TreeIcons.Graph,
                            size = 22.dp,
                            iconSize = 13.dp,
                            isRunning = true,
                        )
                    }

                    "error" -> {
                        Box(
                            modifier =
                                Modifier
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(if (isRetroTree) 5.dp else 7.dp))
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
                        StackedSemanticIconBadges(specs = stackedSpecs, palette = palette, expanded = expanded)
                    }
                }
            }

            Text(
                text = rootTitle,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isRetroTree) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = if (isRetroTree) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                ),
                color =
                    when {
                        failedCount > 0 -> palette.danger
                        isRetroTree && isActive -> retroTree.lcdInk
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
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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

        // 折叠且运行时的单行「连招预告」：工具接力切换时 Q 弹翻入，左侧能量光点沿树枝流淌
        AnimatedVisibility(
            visible = !expanded && isActive && activeTool != null,
            enter = expandVertically(expandFrom = Alignment.Top, animationSpec = MotionTokens.AnimeCardSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            val currentTool = activeTool ?: return@AnimatedVisibility
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .treeBranchConnector(
                            trunkX = 18.dp,
                            branchEndX = 30.dp,
                            anchorY = 17.dp,
                            isLast = true,
                            lineColor = palette.accent.copy(alpha = 0.44f),
                            pulseProgressState = activeFlowState,
                            pulseColor = palette.accent,
                        )
                        .padding(start = 34.dp, top = 5.dp, end = 8.dp, bottom = 2.dp),
            ) {
                AnimatedContent(
                    targetState = currentTool,
                    contentKey = { "${it.toolCallId}:${it.toolName}:${it.status}" },
                    transitionSpec = {
                        (
                            slideInVertically(
                                initialOffsetY = { it / 2 },
                                animationSpec = MotionTokens.PlacementSpring,
                            ) + scaleIn(
                                initialScale = 0.94f,
                                animationSpec = MotionTokens.AnimePopSpring,
                            ) + fadeIn(MotionTokens.FadeTween)
                        ) togetherWith (
                            slideOutVertically(
                                targetOffsetY = { -it / 2 },
                                animationSpec = tween(140, easing = FastOutSlowInEasing),
                            ) + fadeOut(MotionTokens.ExitFadeTween)
                        )
                    },
                    label = "anime-live-tool-ticker",
                ) { liveTool ->
                    val activeSpec = remember(liveTool) { resolveToolIconSpec(liveTool) }
                    val activeSummary = remember(liveTool) { formatCompactArgsSummary(liveTool) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        TreeSemanticIconBadge(
                            spec = activeSpec,
                            size = 20.dp,
                            iconSize = 12.5.dp,
                            isRunning = liveTool.status == "running",
                        )
                        Text(
                            text = resolveToolTitle(liveTool),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.secondaryText,
                        )
                        if (activeSummary.isNotBlank()) {
                            Text(
                                text = activeSummary,
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    ),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (liveTool.status == "running") {
                            ToolActivityEqualizer(
                                color = if (isRetroTree) retroTree.lcdInk else activeSpec.resolveTint(isDark),
                                isRetro = isRetroTree,
                            )
                        }
                    }
                }
            }
        }

        // 展开后的无框通透层级树体（二次元卡牌波浪错峰弹入）
        AnimatedVisibility(
            visible = expanded,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = MotionTokens.AnimeCardSpring,
                ) + fadeIn(MotionTokens.FadeTween),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = MotionTokens.SheetCollapseSpring,
                ) + fadeOut(MotionTokens.ExitFadeTween),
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
                    val dealState = rememberAnimeDealProgress(key = step.id, index = index)
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val p = dealState.value.coerceIn(0f, 1.15f)
                            alpha = p.coerceIn(0f, 1f)
                            translationX = (1f - p.coerceIn(0f, 1f)) * (-10.dp.toPx())
                            val s = 0.95f + 0.05f * p
                            scaleX = s
                            scaleY = s
                        },
                    ) {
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

/** 展开执行树时的卡牌错峰弹入状态（仅在 graphicsLayer 内读取，0 重组）。 */
@Composable
private fun rememberAnimeDealProgress(
    key: Any,
    index: Int,
): State<Float> {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        val delayMs = (index.coerceAtMost(5) * 28L)
        if (delayMs > 0L) delay(delayMs)
        anim.animateTo(
            targetValue = 1f,
            animationSpec = MotionTokens.AnimePopSpring,
        )
    }
    return anim.asState()
}

@Composable
private fun StackedSemanticIconBadges(
    specs: List<TreeIconSpec>,
    palette: KeyCodePalette,
    expanded: Boolean = false,
) {
    val isDark = palette.canvas.luminance() < 0.5f
    val badgeSize = 21.dp
    val overlapStep = 14.dp
    val totalWidth = badgeSize + overlapStep * (specs.size - 1).coerceAtLeast(0) + 4.dp
    // 展开时像二次元手牌一样微幅扇形散开并轻倾，收起时 Q 弹合拢
    val fanProgressState = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = MotionTokens.AnimePopSpring,
        label = "stacked-badge-fan",
    )

    Box(
        modifier = Modifier.width(totalWidth),
        contentAlignment = Alignment.CenterStart,
    ) {
        specs.forEachIndexed { idx, spec ->
            val tint = spec.resolveTint(isDark)
            val centered = idx - (specs.size - 1) * 0.5f
            Box(
                modifier =
                    Modifier
                        .offset(x = overlapStep * idx)
                        .graphicsLayer {
                            val fan = fanProgressState.value
                            translationX = idx * 2.dp.toPx() * fan
                            rotationZ = centered * 6f * fan
                            val s = 1f + 0.05f * fan
                            scaleX = s
                            scaleY = s
                        }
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
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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
    val liveSubagent =
        if (tc.taskKind == "subagent" && !tc.taskId.isNullOrBlank()) {
            dev.keycode.app.ui.components.LocalLiveSubagentsById.current[tc.taskId.trim().lowercase()]
        } else {
            null
        }
    val effectiveStatus = when {
        liveSubagent == null -> tc.status
        liveSubagent.killed || liveSubagent.status == "killed" -> "killed"
        liveSubagent.status == "running" -> "running"
        liveSubagent.status == "failed" -> "error"
        liveSubagent.status == "completed" -> "completed"
        else -> tc.status
    }
    var expanded by rememberSaveable("tool:${tc.toolCallId}") { mutableStateOf(effectiveStatus == "error") }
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

    val rowHighlightBgState = animateColorAsState(
        targetValue =
            when {
                effectiveStatus == "error" -> palette.danger.copy(alpha = 0.08f)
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
                    .drawBehind {
                        val bg = rowHighlightBgState.value
                        if (bg.alpha > 0.004f) drawRect(bg)
                    }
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
                isError = effectiveStatus == "error",
                isRunning = effectiveStatus == "running",
            )

            Text(
                text = toolTitle,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (effectiveStatus == "error") palette.danger else palette.foreground.copy(alpha = 0.90f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (compactArgs.isNotBlank()) {
                Text(
                    text = compactArgs,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (effectiveStatus == "error" || effectiveStatus == "killed") {
                val isKilled = effectiveStatus == "killed"
                Text(
                    text = if (isKilled) "已终止" else "失败",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (isKilled) palette.warning else palette.danger,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background((if (isKilled) palette.warning else palette.danger).copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                )
            }

            if (liveSubagent != null && liveSubagent.stepCount > 0) {
                Text(
                    text = "${liveSubagent.stepCount}步",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText,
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

            if (effectiveStatus == "running") {
                val isRetroLeaf = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
                ToolActivityEqualizer(
                    color = iconSpec.resolveTint(palette.canvas.luminance() < 0.5f),
                    isRetro = isRetroLeaf,
                )
            }

            if (tc.durationMs != null) {
                Text(
                    text = formatTreeDuration(tc.durationMs),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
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

        // 三级叶子：展开后的精致色调卡片（带二次元左上角弹性绽放）
        AnimatedVisibility(
            visible = expanded && hasExpandableDetail,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = MotionTokens.AnimeCardSpring,
                ) + scaleIn(
                    initialScale = 0.95f,
                    transformOrigin = TransformOrigin(0.15f, 0f),
                    animationSpec = MotionTokens.AnimePopSpring,
                ) + fadeIn(MotionTokens.FadeTween),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = MotionTokens.SheetCollapseSpring,
                ) + fadeOut(MotionTokens.ExitFadeTween),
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
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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
