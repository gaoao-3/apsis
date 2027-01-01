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
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.platform.LocalUriHandler
import dev.keycode.app.ui.components.extractSwarmBoardUri
import dev.keycode.app.ui.components.isSwarmToolCall
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.TodoRow
import dev.keycode.app.ui.components.TodoSegmentedProgressBar
import dev.keycode.app.ui.components.summarizeTodoList
import dev.keycode.app.ui.components.toolDisplayName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
    val Graph = TreeIconSpec(R.drawable.ic_tree_graph, Color(0xFF8EB5FF), Color(0xFF3C6DD1))
    val Thinking = TreeIconSpec(R.drawable.ic_tree_thinking, Color(0xFFC5A3FF), Color(0xFF845EC2))
    val Terminal = TreeIconSpec(R.drawable.ic_tree_terminal, Color(0xFF67D8A6), Color(0xFF218F62))
    val Git = TreeIconSpec(R.drawable.ic_tree_git, Color(0xFFF68AA6), Color(0xFFD14C6E))
    val FileRead = TreeIconSpec(R.drawable.ic_tree_file_read, Color(0xFF7CB3FF), Color(0xFF3B76D6))
    val FileEdit = TreeIconSpec(R.drawable.ic_tree_file_edit, Color(0xFFF5B969), Color(0xFFD4822A))
    val Search = TreeIconSpec(R.drawable.ic_tree_search, Color(0xFFD79BF8), Color(0xFF9B51C9))
    val Web = TreeIconSpec(R.drawable.ic_tree_web, Color(0xFF6BC8F0), Color(0xFF1D8AB8))
    val Subagent = TreeIconSpec(R.drawable.ic_tree_subagent, Color(0xFF9EA6FF), Color(0xFF5C63D8))
    val Background = TreeIconSpec(R.drawable.ic_tree_task, Color(0xFFF0B85B), Color(0xFFB87A1C))
    val Todo = TreeIconSpec(R.drawable.ic_tree_todo, Color(0xFF5FD6CC), Color(0xFF198D85))
    val Approval = TreeIconSpec(R.drawable.ic_tree_approval, Color(0xFFF4B759), Color(0xFFC97A16))
    val Generic = TreeIconSpec(R.drawable.ic_tree_tool, Color(0xFFA5A1BA), Color(0xFF6C6A80))
}

private val EXPLORE_TOOL_NAMES = setOf(
    "read", "read_file", "view", "view_file", "view_file_outline", "view_code_item",
    "list_dir", "ls", "grep", "grep_search", "search", "find", "find_by_name",
    "glob", "codebase_search", "semantic_search", "codegraph_explore",
)

private val MODIFY_TOOL_NAMES = setOf(
    "write", "write_file", "write_to_file", "create_file", "edit", "edit_file",
    "replace", "replace_file_content", "multi_replace", "multi_replace_file_content",
    "insert", "apply_patch", "delete_file",
)

private val WEB_TOOL_NAMES = setOf(
    "read_url", "read_url_content", "fetch", "web_fetch", "browse", "search_web", "web_search",
)

private val TODO_TOOL_NAMES = setOf(
    "todo", "write_todo", "todowrite", "update_steps", "manage_steps",
)

internal fun isTodoToolName(rawName: String?): Boolean {
    val norm = rawName?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (norm.isEmpty()) return false
    val base = norm.substringAfterLast(':').substringAfterLast('/')
    return base in TODO_TOOL_NAMES
}

private fun normalizeTodoToolStatus(raw: String?): String =
    when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "completed", "done" -> "completed"
        "in_progress", "running", "active" -> "in_progress"
        "skipped", "skip", "cancelled", "canceled" -> "skipped"
        "failed", "error" -> "failed"
        else -> "pending"
    }

/**
 * 解析 `update_steps` / `todo` / `TodoWrite` 工具入参 JSON，供执行树展开态直接渲染有序步骤清单。
 */
internal fun parseToolCallTodoItems(
    toolName: String?,
    argsJson: String,
): List<TodoItem> {
    if (!isTodoToolName(toolName) || argsJson.isBlank()) return emptyList()
    val root = runCatching { KeyCodeJson.instance.parseToJsonElement(argsJson) as? JsonObject }.getOrNull()
        ?: return emptyList()

    fun parseEntry(obj: JsonObject, fallbackId: Int): TodoItem? {
        val rawTitle =
            (obj["title"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["subject"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["content"] as? JsonPrimitive)?.contentOrNull
                ?: ""
        val subject = rawTitle.trim()
        if (subject.isEmpty()) return null
        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: fallbackId
        val description = (obj["description"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val activeForm = (obj["activeForm"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            .ifBlank { subject }
        val status = normalizeTodoToolStatus((obj["status"] as? JsonPrimitive)?.contentOrNull)
        return TodoItem(
            id = id,
            subject = subject,
            description = description,
            activeForm = activeForm,
            status = status,
        )
    }

    val arrayField = (root["steps"] as? JsonArray)
        ?: (root["todos"] as? JsonArray)
        ?: (root["tasks"] as? JsonArray)
    if (arrayField != null) {
        return arrayField.mapIndexedNotNull { idx, el ->
            (el as? JsonObject)?.let { parseEntry(it, idx + 1) }
        }
    }

    val single = parseEntry(root, 1)
    return if (single != null) listOf(single) else emptyList()
}

private val JSON_PATH_REGEX = Regex(
    """(?i)"(?:path|file_path|filepath|targetfile|target_file|absolute_path)"\s*:\s*"([^"]+)"""",
)

@Immutable
internal data class ChangedFileEntry(
    val fullPath: String,
    val displayPath: String,
    val editCount: Int,
)

/**
 * 精简长路径（类似 Alma `msgShortenPath`）：保留末两级 `dir/File.kt`，命令或非路径原文保持不变。
 */
internal fun shortenToolTargetPath(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    // 若含空格且看起来像命令（不是单纯文件路径），不按路径截断
    if (' ' in trimmed && !trimmed.startsWith("/") && !trimmed.startsWith("~/")) {
        return trimmed
    }
    val normalized = trimmed.replace('\\', '/').trimEnd('/')
    if ('/' !in normalized) return trimmed
    val segments = normalized.split('/').filter { it.isNotEmpty() }
    if (segments.size <= 2) return normalized.removePrefix("/")
    return "${segments[segments.size - 2]}/${segments.last()}"
}

/**
 * 格式化被截断的前置输出字节量（Alma 风格「… 前面 1.4 KB 输出未显示」）。
 */
internal fun formatOmittedOutputHint(omittedChars: Int): String {
    val label =
        if (omittedChars >= 1024) {
            String.format(Locale.US, "%.1f KB", omittedChars / 1024.0)
        } else {
            "$omittedChars 字符"
        }
    return "… 前面 $label 输出未显示"
}

/**
 * 从当前轮次的工具调用中汇总本轮修改/新建的文件列表（用于 t3code 风格的底部 ChangedFilesSummaryCard）。
 */
internal fun extractChangedFilesFromSteps(steps: List<ExecutionStepNode>): List<ChangedFileEntry> {
    val counts = LinkedHashMap<String, Int>()
    for (step in steps) {
        for (tc in step.toolCalls) {
            val lower = tc.toolName.lowercase(Locale.ROOT)
            if (lower !in MODIFY_TOOL_NAMES) continue
            val candidate =
                JSON_PATH_REGEX.find(tc.argsJson)?.groupValues?.getOrNull(1)?.trim()
                    ?: tc.argsSummary.trim().takeIf { it.isNotEmpty() && ('/' in it || '.' in it) }
            if (!candidate.isNullOrBlank()) {
                counts[candidate] = (counts[candidate] ?: 0) + 1
            }
        }
    }
    return counts.entries.map { (path, count) ->
        ChangedFileEntry(
            fullPath = path,
            displayPath = shortenToolTargetPath(path),
            editCount = count,
        )
    }
}

internal fun isUnifiedDiffContent(text: String): Boolean {
    var diffSignal = 0
    val lines = text.lineSequence().take(40)
    for (line in lines) {
        if (line.startsWith("@@ ") || line.startsWith("+++ ") || line.startsWith("--- ")) {
            return true
        }
        if ((line.startsWith("+") && !line.startsWith("+++")) || (line.startsWith("-") && !line.startsWith("---"))) {
            diffSignal++
            if (diffSignal >= 2) return true
        }
    }
    return false
}

/**
 * 精简命令摘要中重复的 `cd /path/to/repo && ` 前缀，让折叠树中一眼就能看清真实动作（如 `git diff ...`、`npm run build`），
 * 展开三级详情时仍保留完整原始参数。
 */
private fun parseSwarmArgsObject(argsJson: String): JsonObject? {
    if (argsJson.isBlank()) return null
    return runCatching { KeyCodeJson.instance.parseToJsonElement(argsJson) as? JsonObject }.getOrNull()
}

private fun JsonObject.strField(vararg keys: String): String? {
    for (k in keys) {
        val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()
        if (!v.isNullOrEmpty()) return v
    }
    return null
}

internal fun formatSwarmCompactArgsSummary(tc: ToolCallRecord): String {
    val obj = parseSwarmArgsObject(tc.argsJson)
    val lower = tc.toolName.trim().lowercase(Locale.ROOT)
    val action = tc.taskAction?.trim()?.lowercase(Locale.ROOT)
        ?: obj?.strField("action")?.lowercase(Locale.ROOT)
    if (obj != null) {
        when (lower) {
            "swarm" -> {
                val name = obj.strField("name")
                val model = obj.strField("model")
                val title = obj.strField("title")
                val workspace = obj.strField("workspace")
                val channel = obj.strField("channel")
                val op = obj.strField("op")
                val parts = mutableListOf<String>()
                when (action) {
                    "add" -> {
                        if (name != null) parts += "@$name"
                        if (!workspace.isNullOrBlank() && workspace != "inherit") parts += "[$workspace]"
                        if (!model.isNullOrBlank()) parts += model
                    }
                    "model" -> {
                        if (name != null) parts += "@$name"
                        if (model != null) parts += "→ $model"
                    }
                    "kill" -> if (name != null) parts += "@$name"
                    "title" -> if (title != null) parts += title
                    "channel" -> {
                        if (op != null) parts += op
                        if (channel != null) parts += "#${channel.trimStart('#')}"
                        if (name != null) parts += "@$name"
                    }
                    "status", "models" -> Unit
                    else -> {
                        if (name != null) parts += "@$name"
                    }
                }
                if (parts.isNotEmpty()) return parts.joinToString(" ")
            }
            "post_message" -> {
                val ch = obj.strField("channel")?.trimStart('#')?.takeIf { it.isNotEmpty() && it != "main" }
                val text = obj.strField("text")?.replace('\n', ' ')?.trim()?.take(72)
                val prefix = if (ch != null) "#$ch " else ""
                if (!text.isNullOrBlank()) return "$prefix$text"
            }
            "read_board" -> {
                val ch = obj.strField("channel")
                val since = obj.strField("since")
                val seqs = (obj["seqs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                val parts = mutableListOf<String>()
                if (ch != null) parts += if (ch == "*") "全部频道" else "#${ch.trimStart('#')}"
                if (!seqs.isNullOrEmpty()) parts += seqs.joinToString(",") { "#$it" }
                else if (since != null) parts += "since #$since"
                if (parts.isNotEmpty()) return parts.joinToString(" · ")
            }
            "swarm_wait" -> {
                val since = obj.strField("since")
                val mentionsOnly = obj.strField("mentions_only")
                val parts = mutableListOf<String>()
                if (since != null) parts += "since #$since"
                if (mentionsOnly.equals("false", ignoreCase = true)) parts += "监听全部"
                if (parts.isNotEmpty()) return parts.joinToString(" · ")
            }
        }
    }
    return tc.argsSummary.trim()
}

internal fun formatCompactArgsSummary(tc: ToolCallRecord): String {
    if (isSwarmToolCall(tc)) {
        val swarmSummary = formatSwarmCompactArgsSummary(tc)
        if (swarmSummary.isNotBlank()) return swarmSummary
    }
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
    when {
        isSwarmToolCall(tc) -> TreeIcons.Subagent
        tc.taskKind == "subagent" -> TreeIcons.Subagent
        tc.taskKind == "background" -> TreeIcons.Background
        else -> {
            val lower = tc.toolName.lowercase(Locale.ROOT)
            when {
                lower == "git" || isGitShellCommand(tc) -> TreeIcons.Git
                lower in SHELL_TOOL_NAMES -> TreeIcons.Terminal
                lower.contains("codegraph") -> TreeIcons.Graph
                lower in setOf("read", "read_file", "view", "view_file", "view_file_outline", "view_code_item", "list_dir", "ls") -> TreeIcons.FileRead
                lower in MODIFY_TOOL_NAMES -> TreeIcons.FileEdit
                lower in setOf(
                    "grep",
                    "grep_search",
                    "search",
                    "find",
                    "find_by_name",
                    "glob",
                    "codebase_search",
                    "semantic_search",
                ) -> TreeIcons.Search
                lower in WEB_TOOL_NAMES -> TreeIcons.Web
                isTodoToolName(tc.toolName) -> TreeIcons.Todo
                else -> TreeIcons.Generic
            }
        }
    }

@DrawableRes
internal fun resolveToolIconRes(tc: ToolCallRecord): Int = resolveToolIconSpec(tc).iconRes

internal fun resolveToolTitle(tc: ToolCallRecord): String {
    if (isSwarmToolCall(tc)) {
        val lower = tc.toolName.trim().lowercase(Locale.ROOT)
        val action = tc.taskAction?.trim()?.lowercase(Locale.ROOT)
            ?: parseSwarmArgsObject(tc.argsJson)?.strField("action")?.lowercase(Locale.ROOT)
        return when (lower) {
            "swarm" -> when (action) {
                "add" -> "新增蜂群成员"
                "status" -> "查询蜂群状态"
                "models" -> "查询蜂群模型"
                "model" -> "切换蜂群模型"
                "kill" -> "结束蜂群成员"
                "title" -> "命名蜂群"
                "channel" -> "管理蜂群频道"
                else -> tc.taskLabel?.takeIf { it.isNotBlank() } ?: toolDisplayName(tc.toolName)
            }
            "post_message" -> "发布蜂群公告"
            "read_board" -> "读取蜂群公告"
            "swarm_wait" -> "等待蜂群消息"
            else -> tc.taskLabel?.takeIf { it.isNotBlank() } ?: toolDisplayName(tc.toolName)
        }
    }
    return when (tc.taskKind) {
        "subagent" -> "子代理 · ${tc.taskLabel ?: toolDisplayName(tc.toolName)}"
        "background" -> "后台任务 · ${tc.taskLabel ?: tc.taskId ?: toolDisplayName(tc.toolName)}"
        else -> if (isGitShellCommand(tc)) "Git" else toolDisplayName(tc.toolName)
    }
}

internal fun resolveTaskActionLabel(action: String?): String? =
    when (action?.trim()?.lowercase()) {
        "invoke" -> "调用"
        "define" -> "定义角色"
        "message" -> "发消息"
        "workflow" -> "编排工作流"
        "add" -> "新增成员"
        "run" -> "运行"
        "status" -> "查询状态"
        "kill" -> "停止"
        "kill_all" -> "全部停止"
        "send_input" -> "发送输入"
        "list" -> "列出任务"
        "models" -> "可用模型"
        "model" -> "切模型"
        "title" -> "命名群组"
        "channel" -> "管理频道"
        "subscribe" -> "订阅频道"
        "unsubscribe" -> "退订频道"
        "archive" -> "归档频道"
        "post" -> "发布公告"
        "read" -> "读取公告"
        "wait" -> "等待消息"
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

private val TOOL_EQ_PHASES = floatArrayOf(0f, 1.9f, 3.7f)
private val WORKING_DOT_OFFSETS = floatArrayOf(0f, 0.22f, 0.44f, 0.66f)

/**
 * 16×12dp 实时工具执行遥测波形指示器（100% Draw 阶段直绘，0 重组、0 每帧分配）：
 * 3 根圆头谐波微条，按工具语义色平滑呼吸律动。
 */
@Composable
internal fun ToolActivityEqualizer(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val active = dev.keycode.app.ui.components.LocalRunningAnimationsActive.current
    val phaseState = if (active) {
        val infinite = rememberInfiniteTransition(label = "tool-activity-eq")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "tool-eq-phase",
        )
    } else {
        null
    }

    Spacer(
        modifier = modifier
            .size(width = 16.dp, height = 12.dp)
            .drawBehind {
                val p = phaseState?.value ?: 0.8f
                val cols = 3
                val gapPx = 2.dp.toPx()
                val barW = ((size.width - gapPx * (cols - 1)) / cols).coerceAtLeast(1.5.dp.toPx())
                val radius = barW * 0.5f
                for (c in 0 until cols) {
                    val norm = (0.28f + 0.72f * (0.5f + 0.5f * sin(p + TOOL_EQ_PHASES[c]))).coerceIn(0.24f, 1f)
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
            },
    )
}

/**
 * Alma 同款 2×2 呼吸像素点阵（`.working-dot-grid`，100% Draw 阶段直绘，0 重组）：
 * 4 颗圆角微点按交错相位轻柔明暗呼吸，比喧闹旋转圈更克制、辨识度更高。
 */
@Composable
internal fun WorkingDotGrid(
    color: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 2.6.dp,
    gap: Dp = 1.8.dp,
) {
    val active = dev.keycode.app.ui.components.LocalRunningAnimationsActive.current
    val phaseState = if (active) {
        val infinite = rememberInfiniteTransition(label = "alma-working-dot-grid")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "working-dot-phase",
        )
    } else {
        null
    }
    val totalSize = dotSize * 2 + gap
    Spacer(
        modifier = modifier
            .size(totalSize)
            .drawBehind {
                val p = phaseState?.value ?: 0f
                val dPx = dotSize.toPx()
                val gPx = gap.toPx()
                val cr = CornerRadius(dPx * 0.28f, dPx * 0.28f)
                for (i in 0 until 4) {
                    val col = i % 2
                    val row = i / 2
                    val local = (p - WORKING_DOT_OFFSETS[i] + 1f) % 1f
                    // 对应 Alma @keyframes workingDotBlink：6% 时瞬暗至 0.14，其余柔和常亮 0.90
                    val alpha =
                        when {
                            local < 0.08f -> 0.90f - (local / 0.08f) * 0.76f
                            local < 0.22f -> 0.14f + ((local - 0.08f) / 0.14f) * 0.76f
                            else -> 0.90f
                        }
                    drawRoundRect(
                        color = color.copy(alpha = alpha.coerceIn(0.12f, 0.95f)),
                        topLeft = Offset(col * (dPx + gPx), row * (dPx + gPx)),
                        size = Size(dPx, dPx),
                        cornerRadius = cr,
                    )
                }
            },
    )
}

/**
 * 16px 光学极简图标槽位（t3code WorkLog 风格）：
 * - 零背景盒、零描边，固定 22dp 光学居中槽位，使用克制的单色 `mutedText`（仅报错转 `danger`）；
 * - 运行态使用轻盈的 2×2 呼吸微点阵，零视觉噪音。
 */
@Composable
internal fun TreeSemanticIconBadge(
    spec: TreeIconSpec,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    iconSize: Dp = 15.dp,
    isError: Boolean = false,
    isRunning: Boolean = false,
    bare: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val tint =
        when {
            isError -> palette.danger
            isRunning -> palette.secondaryText
            else -> palette.mutedText
        }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (isRunning) {
            WorkingDotGrid(
                color = tint,
                dotSize = 2.4.dp,
                gap = 1.6.dp,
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
    onOpenArtifact: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    excludeToolNames: Set<String> = emptySet(),
    excludeToolPredicate: ((dev.keycode.app.data.ToolCallRecord) -> Boolean)? = null,
) {
    val visibleSteps =
        remember(turn.steps, toolDisplayMode, showThinking, excludeToolNames, excludeToolPredicate) {
            turn.steps.mapNotNull { step ->
                val filteredThinking = if (showThinking) step.thinking else null
                val filteredTools =
                    (when (toolDisplayMode) {
                        ToolDisplayMode.ZEN -> step.toolCalls.filter { it.status == "error" || it.status == "running" }
                        else -> step.toolCalls
                    }).filterNot { it.toolName in excludeToolNames || excludeToolPredicate?.invoke(it) == true }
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

    val totalThinking = remember(visibleSteps) { visibleSteps.count { it.hasThinking } }
    val totalDurationMs = remember(visibleSteps) { visibleSteps.sumOf { it.totalDurationMs } }
    val failedCount = remember(visibleSteps) { visibleSteps.sumOf { s -> s.toolCalls.count { it.status == "error" } } }
    val runningCount = remember(visibleSteps) { visibleSteps.sumOf { s -> s.toolCalls.count { it.status == "running" } } }
    val isActive = turn.isStreaming || runningCount > 0

    // 默认全部不展开工具调用，保持主对话干净利落；点击后才按需挂载旋转动画，历史滚动零 Animatable 分配
    var manualExpanded by rememberSaveable(turn.id) { mutableStateOf<Boolean?>(null) }
    val expanded = manualExpanded ?: false

    val chevronRotationState: State<Float>? = if (manualExpanded != null) {
        val chevronAnim = remember(turn.id) { Animatable(0f) }
        LaunchedEffect(expanded) {
            chevronAnim.animateTo(
                targetValue = if (expanded) 90f else 0f,
                animationSpec = MotionTokens.AnimePopSpring,
            )
        }
        chevronAnim.asState()
    } else {
        null
    }

    // 仅在活跃运行态（或曾经历运行态）才挂载出错轻颤动画，历史已结束回合在 LazyColumn 中零 Animatable/协程开销
    val trackLiveErrors = remember(turn.id) { mutableStateOf(isActive) }
    if (isActive && !trackLiveErrors.value) {
        trackLiveErrors.value = true
    }
    val errorShakeState: State<Float>? = if (trackLiveErrors.value) {
        var prevFailedCount by remember(turn.id) { mutableStateOf(failedCount) }
        val errorShakeAnim = remember(turn.id) { Animatable(0f) }
        LaunchedEffect(failedCount) {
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
        errorShakeAnim.asState()
    } else {
        null
    }

    // 仅在运行中且可见层激活时启用一条低成本无限循环，同时驱动斜向流星扫光与树枝能量光点
    val activeFlowState: State<Float>? = if (isActive && dev.keycode.app.ui.components.LocalRunningAnimationsActive.current) {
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

    val activeTool =
        remember(visibleSteps) {
            visibleSteps.asReversed().firstNotNullOfOrNull { step ->
                step.toolCalls.lastOrNull { it.status == "running" } ?: step.toolCalls.lastOrNull()
            }
        }

    val rootTitle =
        remember(visibleSteps, totalThinking, failedCount, isActive, activeTool) {
            buildSemanticActivitySummary(
                steps = visibleSteps,
                thinkingCount = totalThinking,
                failedCount = failedCount,
                isActive = isActive,
                activeTool = activeTool,
            )
        }

    val triggerLabel = remember(totalDurationMs, rootTitle, failedCount, isActive) {
        when {
            failedCount > 0 -> rootTitle
            isActive -> rootTitle
            totalDurationMs >= 1_000L -> "已工作 ${formatTreeDuration(totalDurationMs)}"
            else -> rootTitle
        }
    }

    val motionScheduler = LocalMotionScheduler.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp),
    ) {
        // agy web `pW` 极简裸行触发头：无底框、无右侧冗余耗时徽章，chevron 紧贴文字右侧 4dp
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 30.dp)
                    .then(
                        if (errorShakeState != null) {
                            Modifier.graphicsLayer {
                                val sh = errorShakeState.value
                                if (sh > 0.001f) {
                                    val damp = (1f - sh)
                                    translationX = sin(sh * 5f * PI).toFloat() * 3.dp.toPx() * damp
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                        manualExpanded = !expanded
                    }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when {
                isActive -> Box(
                    modifier = Modifier.size(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    WorkingDotGrid(
                        color = palette.mutedText,
                        dotSize = 2.2.dp,
                        gap = 1.5.dp,
                    )
                }
                failedCount > 0 -> Icon(
                    imageVector = Icons.Rounded.Error,
                    contentDescription = null,
                    tint = palette.danger,
                    modifier = Modifier.size(14.5.dp),
                )
            }

            Text(
                text = triggerLabel,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = if (failedCount > 0) palette.danger else palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(
                        if (activeFlowState != null) {
                            Modifier.graphicsLayer {
                                val flow = activeFlowState.value
                                alpha = 0.56f + 0.44f * (0.5f + 0.5f * sin(flow * 2f * PI).toFloat())
                            }
                        } else {
                            Modifier
                        },
                    ),
            )

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "收起执行日志" else "展开执行日志",
                tint = palette.mutedText.copy(alpha = 0.72f),
                modifier =
                    Modifier
                        .size(14.dp)
                        .then(
                            if (chevronRotationState != null) {
                                Modifier.graphicsLayer { rotationZ = chevronRotationState.value }
                            } else {
                                Modifier
                            },
                        ),
            )
        }

        // agy web 展开态：pl-2 (8dp) 轻缩进极简列表，沿用可随时打断的空间弹簧曲线
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(expandFrom = Alignment.Top, animationSpec = MotionTokens.TreeNodeSpring) +
                fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = MotionTokens.SheetCollapseSpring) +
                fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                visibleSteps.forEach { step ->
                    if (step.hasThinking) {
                        TreeThinkingBranchRow(
                            stepId = step.id,
                            thinking = step.thinking.orEmpty(),
                            isLive = step.isLive && turn.isStreamingThinking,
                            hasChildren = false,
                            subTrunkColor = Color.Transparent,
                        )
                    }
                    if (step.hasCommentary) {
                        TreeCommentaryLeaf(text = step.commentaryText.orEmpty())
                    }
                    step.toolCalls.forEach { tc ->
                        TreeToolCallNode(
                            tc = tc,
                            onOpenSubagent = onOpenSubagent,
                            onOpenArtifact = onOpenArtifact,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Alma 式语义阶段归并摘要（替代生硬的「6 次工具」）：
 * - 运行中：展示正在进行的语义动作与精简路径，如「正在编辑 ChatExecutionTree.kt」；
 * - 已完成：按探索 / 修改 / 执行 / 网页 / 子代理自动聚合，如「已思考 · 已探索 3 项 · 已修改 2 处 · 已执行 1 条命令」。
 */
internal fun buildSemanticActivitySummary(
    steps: List<ExecutionStepNode>,
    thinkingCount: Int,
    failedCount: Int,
    isActive: Boolean,
    activeTool: ToolCallRecord?,
): String {
    if (isActive) {
        if (activeTool != null) {
            val lower = activeTool.toolName.lowercase(Locale.ROOT)
            val resolvedTitle = resolveToolTitle(activeTool)
            val verb =
                when {
                    isSwarmToolCall(activeTool) -> when (lower) {
                        "post_message" -> "正在发布蜂群公告"
                        "read_board" -> "正在读取蜂群公告"
                        "swarm_wait" -> "正在等待蜂群消息"
                        else -> "正在调度蜂群"
                    }
                    activeTool.taskKind == "subagent" -> "正在协作子代理"
                    activeTool.taskKind == "background" -> "后台执行中"
                    lower == "git" || isGitShellCommand(activeTool) -> "正在执行 Git"
                    lower in SHELL_TOOL_NAMES -> "正在执行"
                    lower in MODIFY_TOOL_NAMES -> "正在修改"
                    lower in EXPLORE_TOOL_NAMES -> "正在探索"
                    lower in WEB_TOOL_NAMES -> "正在检索网页"
                    isTodoToolName(activeTool.toolName) -> "正在更新步骤"
                    else -> "正在调用 $resolvedTitle"
                }
            val rawTarget = shortenToolTargetPath(formatCompactArgsSummary(activeTool)).trim()
            val target =
                if (rawTarget.equals(activeTool.toolName, ignoreCase = true) ||
                    rawTarget.equals(resolvedTitle, ignoreCase = true) ||
                    rawTarget.equals("generic", ignoreCase = true)
                ) {
                    ""
                } else {
                    rawTarget
                }
            return if (target.isNotBlank()) "$verb $target" else "$verb…"
        }
        return if (thinkingCount > 0) "正在思考…" else "执行中…"
    }

    var exploreCount = 0
    var modifyCount = 0
    var commandCount = 0
    var webCount = 0
    var todoCount = 0
    var swarmCount = 0
    var subagentCount = 0
    var otherCount = 0

    for (step in steps) {
        for (tc in step.toolCalls) {
            val lower = tc.toolName.lowercase(Locale.ROOT)
            when {
                isSwarmToolCall(tc) -> swarmCount++
                tc.taskKind == "subagent" || tc.taskKind == "background" -> subagentCount++
                lower in MODIFY_TOOL_NAMES -> modifyCount++
                lower == "git" || isGitShellCommand(tc) || lower in SHELL_TOOL_NAMES -> commandCount++
                lower in EXPLORE_TOOL_NAMES -> exploreCount++
                lower in WEB_TOOL_NAMES -> webCount++
                isTodoToolName(tc.toolName) -> todoCount++
                else -> otherCount++
            }
        }
    }

    val parts = ArrayList<String>(7)
    if (thinkingCount > 0) {
        parts.add(if (thinkingCount > 1) "思考 ${thinkingCount} 次" else "已思考")
    }
    if (swarmCount > 0) parts.add("蜂群协作 ${swarmCount} 次")
    if (exploreCount > 0) parts.add("探索 ${exploreCount} 项")
    if (modifyCount > 0) parts.add("修改 ${modifyCount} 处")
    if (commandCount > 0) parts.add("执行 ${commandCount} 条命令")
    if (webCount > 0) parts.add("查阅 ${webCount} 网页")
    if (todoCount > 0) parts.add(if (todoCount > 1) "更新步骤 ${todoCount} 次" else "更新步骤")
    if (subagentCount > 0) parts.add("${subagentCount} 个子任务")
    if (otherCount > 0 && parts.size < 3) parts.add("${otherCount} 项工具")
    if (failedCount > 0) parts.add("${failedCount} 项出错")

    return parts.ifEmpty { listOf("执行过程") }.joinToString(" · ")
}

/**
 * t3code 风格底部文件变更汇总卡（无硬描边柔色底，支持一键展开查看每个被编辑的文件路径）。
 */
@Composable
internal fun ChangedFilesSummaryCard(
    files: List<ChangedFileEntry>,
    modifier: Modifier = Modifier,
) {
    if (files.isEmpty()) return
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.5f
    val editTint = TreeIcons.FileEdit.resolveTint(isDark)
    var expanded by rememberSaveable("changed-files:${files.first().fullPath}:${files.size}") {
        mutableStateOf(false)
    }
    val chevronRotState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "changed-files-chevron",
    )

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.cardAlt.copy(alpha = if (isDark) 0.28f else 0.38f))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            KcIcon(
                resId = TreeIcons.FileEdit.iconRes,
                size = 14.dp,
                tint = editTint,
            )
            Text(
                text = "已变更 ${files.size} 个文件",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.secondaryText,
                modifier = Modifier.weight(1f),
            )
            if (!expanded && files.size == 1) {
                Text(
                    text = files[0].displayPath,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        fontSize = 11.sp,
                    ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "收起变更文件" else "展开变更文件",
                tint = palette.mutedText,
                modifier =
                    Modifier
                        .size(14.dp)
                        .graphicsLayer { rotationZ = chevronRotState.value },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.AnimeCardSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                files.forEach { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.canvas.copy(alpha = if (isDark) 0.24f else 0.45f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = file.displayPath,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                fontSize = 11.sp,
                            ),
                            color = palette.foreground.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (file.editCount > 1) {
                            Text(
                                text = "×${file.editCount}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = editTint,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (expanded) 5.dp else 4.dp),
    ) {
        specs.forEach { spec ->
            val tint = spec.resolveTint(isDark)
            KcIcon(
                resId = spec.iconRes,
                size = 14.5.dp,
                tint = tint,
            )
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
    onOpenArtifact: ((String) -> Unit)? = null,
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
                            onOpenArtifact = onOpenArtifact,
                        )
                    }
                }

                // 情况 2：无思考，单工具直接一级挂出
                !step.hasCommentary && step.toolCalls.size == 1 -> {
                    TreeToolCallNode(
                        tc = step.toolCalls[0],
                        onOpenSubagent = onOpenSubagent,
                        onOpenArtifact = onOpenArtifact,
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
                        onOpenArtifact = onOpenArtifact,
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
    onOpenArtifact: ((String) -> Unit)? = null,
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
                    onOpenArtifact = onOpenArtifact,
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

    val chevronRotationState = animateFloatAsState(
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
                    .heightIn(min = 26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        manualExpanded = !expanded
                    }
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TreeSemanticIconBadge(
                spec = TreeIcons.Thinking,
                size = 22.dp,
                iconSize = 15.dp,
                isRunning = isLive,
            )
            Text(
                text = if (isLive) "思考中…" else "思考",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
            )
            if (!expanded && previewLine.isNotBlank()) {
                Text(
                    text = previewLine,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "收起思考" else "展开思考",
                tint = palette.mutedText.copy(alpha = 0.68f),
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = if (expanded) 90f else 0f },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter =
                expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = tween(160, easing = FastOutSlowInEasing),
                ) + fadeIn(tween(130)),
            exit =
                shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = tween(140, easing = FastOutSlowInEasing),
                ) + fadeOut(tween(100)),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 30.dp, top = 3.dp, bottom = 5.dp, end = 2.dp),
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
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    val hubCodeAction = remember(tc.toolCallId, tc.toolName, tc.argsJson, tc.argsSummary, tc.resultText) {
        dev.keycode.app.ui.components.parseUnifiedCodeActionMeta(tc)
    }
    if (hubCodeAction != null) {
        dev.keycode.app.ui.components.HubWebCodeActionRow(
            meta = hubCodeAction,
            status = tc.status,
            onOpenDiff = dev.keycode.app.ui.components.LocalOpenHubDiff.current,
        )
        return
    }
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
    val uriHandler = LocalUriHandler.current

    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "tree-tool-chevron",
    )

    val toolTitle = remember(tc.toolName, tc.taskKind, tc.taskAction, tc.taskLabel, tc.taskId, tc.argsJson, tc.argsSummary) { resolveToolTitle(tc) }
    val iconSpec = remember(tc.toolName, tc.taskKind, tc.argsSummary) { resolveToolIconSpec(tc) }
    val compactArgs = remember(tc.toolName, tc.taskKind, tc.taskAction, tc.argsJson, tc.argsSummary) { shortenToolTargetPath(formatCompactArgsSummary(tc)) }
    val actionLabel = remember(tc.taskAction) { resolveTaskActionLabel(tc.taskAction) }
    val swarmBoardUri = remember(tc.resultText) { extractSwarmBoardUri(tc.resultText) }
    val isSwarmCall = remember(tc.toolName, tc.taskKind) { isSwarmToolCall(tc) }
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
                    .heightIn(min = 26.dp)
                    .clip(RoundedCornerShape(6.dp))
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
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TreeSemanticIconBadge(
                spec = iconSpec,
                size = 22.dp,
                iconSize = 15.dp,
                isError = effectiveStatus == "error",
                isRunning = effectiveStatus == "running",
            )

            Text(
                text = toolTitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (effectiveStatus == "error") palette.danger else palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (compactArgs.isNotBlank()) {
                Text(
                    text = compactArgs,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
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
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = if (isKilled) palette.warning else palette.danger,
                )
            }

            if (liveSubagent != null && liveSubagent.stepCount > 0) {
                Text(
                    text = "${liveSubagent.stepCount}步",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText.copy(alpha = 0.72f),
                )
            }

            if (tc.bypassedSandbox) {
                Text(
                    text = "宿主机",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = palette.warning,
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
                    color = palette.mutedText.copy(alpha = 0.72f),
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

        // 工具输出里带了 Swarm 看板深链（open_board）或为 Swarm 调度工具时提供一键直达看板入口
        if (swarmBoardUri != null || (isSwarmCall && tc.toolName.equals("swarm", ignoreCase = true))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 2.dp),
            ) {
                Text(
                    text = "打开蜂群看板 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accent.copy(alpha = 0.12f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                runCatching { uriHandler.openUri(swarmBoardUri ?: "sidecar://swarm") }
                            }.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // 工具输出里带了页面产物深链（keycode_create_artifact / _update_artifact）时给一个直达入口
        val artifactId = remember(tc.resultText) { extractArtifactId(tc.resultText) }
        if (artifactId != null && onOpenArtifact != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 2.dp),
            ) {
                Text(
                    text = "打开页面产物 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accent.copy(alpha = 0.12f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenArtifact(artifactId)
                            }.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // 三级叶子：t3code WorkLogDetails 风格（对齐 ms-7 缩进，无多余外层套盒）
        AnimatedVisibility(
            visible = expanded && hasExpandableDetail,
            enter = expandVertically(expandFrom = Alignment.Top, animationSpec = tween(160, easing = FastOutSlowInEasing)) +
                fadeIn(tween(130)),
            exit = shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(140, easing = FastOutSlowInEasing)) +
                fadeOut(tween(100)),
        ) {
            var showFullOutput by remember(tc.toolCallId) { mutableStateOf(false) }
            val todoPreviewItems = remember(tc.toolName, tc.argsJson) {
                parseToolCallTodoItems(tc.toolName, tc.argsJson)
            }
            var showRawTodoJson by remember(tc.toolCallId) { mutableStateOf(false) }
            val isDarkCard = palette.canvas.luminance() < 0.5f
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 30.dp, top = 3.dp, bottom = 6.dp, end = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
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
                if (todoPreviewItems.isNotEmpty()) {
                    val todoSummary = remember(todoPreviewItems) { summarizeTodoList(todoPreviewItems) }
                    val accent = when {
                        todoSummary.hasFailed -> palette.danger
                        todoSummary.isAllResolved -> palette.success
                        else -> palette.accent
                    }
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.canvas.copy(alpha = if (isDarkCard) 0.36f else 0.62f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "步骤快照 · ${todoSummary.badgeLabel}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = accent,
                            )
                            Text(
                                text = if (showRawTodoJson) "隐藏原文" else "查看原文",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.mutedText,
                                modifier = Modifier.clickable { showRawTodoJson = !showRawTodoJson },
                            )
                        }
                        if (!todoSummary.isAllResolved || todoSummary.skipped > 0 || todoSummary.hasFailed) {
                            TodoSegmentedProgressBar(
                                todos = todoPreviewItems,
                                summary = todoSummary,
                                accentColor = accent,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            todoPreviewItems.forEach { item ->
                                TodoRow(item = item)
                            }
                        }
                    }
                }
                if (tc.argsJson.isNotBlank() && (todoPreviewItems.isEmpty() || showRawTodoJson)) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.canvas.copy(alpha = if (isDarkCard) 0.36f else 0.62f))
                                .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "参数",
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
                if (!tc.resultText.isNullOrBlank() && (todoPreviewItems.isEmpty() || showRawTodoJson)) {
                    val fullResult = tc.resultText
                    val tailLimit = 1400
                    val isTruncated = !showFullOutput && fullResult.length > tailLimit
                    val displayedOutput =
                        if (isTruncated) {
                            fullResult.takeLast(tailLimit)
                        } else {
                            fullResult.take(6000)
                        }
                    val omittedCount = (fullResult.length - tailLimit).coerceAtLeast(0)
                    val looksLikeDiff = remember(displayedOutput) { isUnifiedDiffContent(displayedOutput) }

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
                                text = if (looksLikeDiff) "变更 Diff" else "输出",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.mutedText,
                            )
                            Text(
                                text = "复制",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier =
                                    Modifier.clickable {
                                        clipboard.setText(AnnotatedString(fullResult))
                                        Toast.makeText(context, "输出已复制", Toast.LENGTH_SHORT).show()
                                    },
                            )
                        }
                        if (isTruncated) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.cardAlt.copy(alpha = if (isDarkCard) 0.55f else 0.75f))
                                    .clickable { showFullOutput = true }
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = formatOmittedOutputHint(omittedCount),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = palette.mutedText,
                                )
                                Text(
                                    text = "展开全部",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.accent,
                                )
                            }
                        }
                        if (looksLikeDiff) {
                            ToolDiffCodeLines(
                                text = displayedOutput,
                                palette = palette,
                                isDark = isDarkCard,
                            )
                        } else {
                            Text(
                                text = displayedOutput,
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
}

@Composable
private fun ToolDiffCodeLines(
    text: String,
    palette: KeyCodePalette,
    isDark: Boolean,
) {
    val codeFont = dev.keycode.app.ui.theme.LocalCodeFontFamily.current
    val addBg = palette.success.copy(alpha = if (isDark) 0.14f else 0.10f)
    val delBg = palette.danger.copy(alpha = if (isDark) 0.15f else 0.10f)
    val lines = remember(text) { text.lines().take(120) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        lines.forEach { line ->
            val isAdd = line.startsWith("+") && !line.startsWith("+++")
            val isDel = line.startsWith("-") && !line.startsWith("---")
            val isHunk = line.startsWith("@@")
            val bg =
                when {
                    isAdd -> addBg
                    isDel -> delBg
                    else -> Color.Transparent
                }
            val fg =
                when {
                    isAdd -> palette.success
                    isDel -> palette.danger
                    isHunk -> palette.accent
                    else -> palette.codeText.copy(alpha = 0.85f)
                }
            Text(
                text = line.ifEmpty { " " },
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    fontFamily = codeFont,
                    lineHeight = 16.sp,
                ),
                color = fg,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (bg.alpha > 0f) {
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(bg)
                                .padding(horizontal = 4.dp)
                        } else {
                            Modifier.padding(horizontal = 4.dp)
                        },
                    ),
            )
        }
    }
}
