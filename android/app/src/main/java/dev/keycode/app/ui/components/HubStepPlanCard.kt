package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pixel-accurate Compose port of Hub Web's inline Todo / Step Plan UI (`main.js`):
 *  - Collapsed trigger: `pUc` (`step-plan-chip`) -> 12px progress ring (`oUc`) + `"done/total steps"` (+ failed / skipped parts).
 *  - Expanded card: `nUc` (`step-plan`) -> transparent `rounded-xl border` (1dp, alpha 0.06), px-3 py-2 (12dp/8dp), gap-2 (8dp) list.
 *  - Each item row: `lUc` (`step-plan-item`) -> 16dp icon box (`kUc`) + gap-3 (12dp) + title (`text-base` 14px, muted for done, line-through for skipped).
 *  - Screen-reader-only status labels (`iUc` wrapped in `sr-only`) are mapped to semantics contentDescription.
 */
@Immutable
data class HubPlanStepItem(
    val title: String,
    /** Raw Hub Web status: pending | in_progress | done | skipped | failed */
    val status: String,
    val isRunning: Boolean = false,
    val activeForm: String = "",
)

@Immutable
data class HubStepPlanUiState(
    val anchorTurnId: String? = null,
    val items: List<HubPlanStepItem> = emptyList(),
    val isAnchorTurnStreaming: Boolean = false,
)

val LocalHubStepPlanUiState = compositionLocalOf { HubStepPlanUiState() }
val LocalHubPlanHeading = compositionLocalOf { "执行方案" }
val LocalSaveHubPlanToWorkspace =
    compositionLocalOf<(suspend (relPath: String, markdown: String) -> Result<String>)?> { null }

data class HubPlanToolSnapshot(
    val turnId: String,
    val toolCalls: List<ToolCallRecord>,
    val isStreaming: Boolean,
    val isSupersededBySteer: Boolean = false,
)

private fun isHubStepsTool(name: String): Boolean {
    val norm = name.trim().lowercase()
    return norm == "update_steps" || norm == "manage_steps" || norm == "todo" || norm == "write_todo" || norm == "todowrite"
}

private val CHECKBOX_STATUS = mapOf(
    ' ' to "pending",
    '>' to "in_progress",
    'x' to "done",
    'X' to "done",
    '-' to "skipped",
    '!' to "failed",
)
private val MARKDOWN_BOX_RE = Regex("""^\s*[-*]\s+\[([ >xX\-!])]\s+(\S.*)$""")
private val RPIV_TODO_LIST_LINE_RE =
    Regex("""^\[(pending|in_progress|completed|done|skipped|failed|deleted)]\s+#\d+\s+(.+)$""", RegexOption.IGNORE_CASE)

private val hubPlanJson = Json { ignoreUnknownKeys = true }

private fun parseStepListFromJson(json: Any?): List<HubPlanStepItem>? {
    val arr: List<HubPlanStepItem>? = when (json) {
        is String -> {
            val trimmed = json.trim()
            if (trimmed.startsWith("{")) {
                val obj = runCatching { hubPlanJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                if (obj != null) parseStepListFromJson(obj) else null
            } else {
                val element = runCatching { hubPlanJson.parseToJsonElement(trimmed) }.getOrNull()
                when (element) {
                    is JsonArray -> parseStepListFromJson(element)
                    is JsonObject -> parseStepListFromJson(element)
                    else -> null
                }
            }
        }
        is JsonObject -> when {
            "steps" in json -> parseStepListFromJson(json["steps"])
            "tasks" in json -> parseStepListFromJson(json["tasks"])
            "todos" in json -> parseStepListFromJson(json["todos"])
            else -> null
        }
        is JsonArray -> {
            val out = ArrayList<HubPlanStepItem>()
            for (el in json) {
                val o = (el as? JsonObject) ?: continue
                val rawSt = (o["status"] as? JsonPrimitive)?.content?.trim()?.lowercase().orEmpty()
                if (rawSt == "deleted") continue
                val title = ((o["title"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    ?: (o["subject"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    ?: (o["content"] as? JsonPrimitive)?.content.orEmpty()).trim()
                if (title.isBlank()) continue
                val activeForm = (o["activeForm"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val st = when (rawSt) {
                    "done", "completed" -> "done"
                    "in_progress", "running" -> "in_progress"
                    "skipped" -> "skipped"
                    "failed", "error" -> "failed"
                    else -> "pending"
                }
                out.add(HubPlanStepItem(title = title, status = st, activeForm = activeForm))
            }
            out
        }
        else -> null
    }
    return arr?.takeIf { it.isNotEmpty() }
}

private fun parseRpivTodoListLines(text: String?): List<HubPlanStepItem>? {
    if (text.isNullOrBlank()) return null
    val out = ArrayList<HubPlanStepItem>()
    for (line in text.split('\n')) {
        val m = RPIV_TODO_LIST_LINE_RE.find(line.trim()) ?: continue
        val rawSt = m.groupValues[1].lowercase()
        if (rawSt == "deleted") continue
        var rest = m.groupValues[2].trim().replace(Regex("""\s+⛓\s*#\d+(?:,#\d+)*\s*$"""), "").trim()
        var activeForm = ""
        if (rawSt == "in_progress") {
            val formMatch = Regex("""^(.*)\s+\(([^()]+)\)$""").find(rest)
            if (formMatch != null && formMatch.groupValues[1].isNotBlank()) {
                rest = formMatch.groupValues[1].trim()
                activeForm = formMatch.groupValues[2].trim()
            }
        }
        if (rest.isBlank()) continue
        val st = when (rawSt) {
            "done", "completed" -> "done"
            "in_progress" -> "in_progress"
            "skipped" -> "skipped"
            "failed" -> "failed"
            else -> "pending"
        }
        out.add(HubPlanStepItem(title = rest, status = st, activeForm = activeForm))
    }
    return out.takeIf { it.isNotEmpty() }
}

private fun parseMarkdownChecklist(md: String?): List<HubPlanStepItem>? {
    if (md.isNullOrBlank()) return null
    val out = ArrayList<HubPlanStepItem>()
    for (line in md.split('\n')) {
        val m = MARKDOWN_BOX_RE.find(line.trimEnd('\r')) ?: continue
        val title = m.groupValues[2].trim()
        if (title.isEmpty()) continue
        val ch = m.groupValues[1].firstOrNull() ?: ' '
        out.add(HubPlanStepItem(title = title, status = CHECKBOX_STATUS[ch] ?: "pending"))
    }
    return out.takeIf { it.isNotEmpty() }
}

/** Extract settled items from a single `update_steps` / Pi `todo` tool call following Hub Web `iXc` priority. */
internal fun extractSettledStepsFromToolCall(tc: ToolCallRecord): List<HubPlanStepItem>? {
    if (!isHubStepsTool(tc.toolName) || tc.status == "error") return null
    if (tc.status != "completed") return null
    val fromMd = parseMarkdownChecklist(tc.resultText)
    if (fromMd != null) return fromMd
    val fromRpiv = parseRpivTodoListLines(tc.resultText)
    if (fromRpiv != null) return fromRpiv
    val parsedObj = runCatching { hubPlanJson.parseToJsonElement(tc.argsJson).jsonObject }.getOrNull()
    if (parsedObj != null) {
        val fromObj = parseStepListFromJson(parsedObj)
        if (fromObj != null) return fromObj
    }
    return runCatching { parseStepListFromJson(hubPlanJson.parseToJsonElement(tc.argsJson)) }.getOrNull()
}

private fun isClearedTodoToolCall(tc: ToolCallRecord): Boolean {
    if (tc.toolName.trim().lowercase() != "todo" || tc.status != "completed") return false
    val obj = runCatching { hubPlanJson.parseToJsonElement(tc.argsJson).jsonObject }.getOrNull() ?: return false
    val action = (obj["action"] as? JsonPrimitive)?.content?.trim()?.lowercase()
    return action == "clear"
}

/**
 * Projects Hub inline Todo / Step Plan state onto the chat timeline:
 *  - Collects the latest settled `update_steps` items across all turns (including mid-turn
 *    steered attempts so a follow-up message never drops the active plan).
 *  - Anchors the inline card on the **latest** non-superseded turn that owns the active plan
 *    (instead of locking onto an ancient turn 10+ messages earlier, and never anchoring on a
 *    `SteerSupersededAttemptRow` which does not render the plan card).
 *  - Falls back to daemon-pushed live `fallbackTodos` when no settled `update_steps` exists in
 *    loaded turns or when a live streaming turn already received newer `todos.updated` items.
 */
fun computeHubStepPlanUiState(
    turns: List<HubPlanToolSnapshot>,
    fallbackTodos: List<dev.keycode.app.data.TodoItem>,
): HubStepPlanUiState {
    var latestPlanTurnId: String? = null
    var latestPlanTurnSuperseded = false
    var latestItems: List<HubPlanStepItem>? = null
    var sawIncrementalTodo = false

    for (turn in turns) {
        for (tc in turn.toolCalls) {
            if (tc.toolName.trim().lowercase() == "todo" && tc.status == "completed") {
                sawIncrementalTodo = true
                if (isClearedTodoToolCall(tc)) {
                    latestPlanTurnId = null
                    latestPlanTurnSuperseded = false
                    latestItems = null
                    continue
                }
            }
            val extracted = extractSettledStepsFromToolCall(tc) ?: continue
            latestPlanTurnId = turn.turnId
            latestPlanTurnSuperseded = turn.isSupersededBySteer
            latestItems = extracted
        }
    }

    val latestVisibleTurn = turns.lastOrNull { !it.isSupersededBySteer } ?: turns.lastOrNull()
    val tailTurnStreaming = turns.lastOrNull()?.isStreaming == true

    fun mapFallbackTodos(streaming: Boolean): List<HubPlanStepItem> =
        fallbackTodos.map { t ->
            HubPlanStepItem(
                title = t.subject,
                status = when (t.status) {
                    "in_progress" -> "in_progress"
                    "completed" -> "done"
                    "skipped" -> "skipped"
                    "failed" -> "failed"
                    else -> "pending"
                },
                isRunning = streaming && t.status == "in_progress",
                activeForm = t.activeForm,
            )
        }

    if (fallbackTodos.isNotEmpty() && latestVisibleTurn != null) {
        val mapped = mapFallbackTodos(streaming = latestVisibleTurn.isStreaming || tailTurnStreaming)
        val differsFromToolSnapshot =
            latestItems == null ||
                mapped.map { it.title to it.status } != latestItems.map { it.title to it.status }
        val hasNewerLiveFallback =
            latestItems == null ||
                (sawIncrementalTodo && differsFromToolSnapshot) ||
                ((latestVisibleTurn.isStreaming || tailTurnStreaming) && differsFromToolSnapshot)
        if (hasNewerLiveFallback) {
            return HubStepPlanUiState(
                anchorTurnId = latestVisibleTurn.turnId,
                items = mapped,
                isAnchorTurnStreaming = latestVisibleTurn.isStreaming || tailTurnStreaming,
            )
        }
    }

    if (latestPlanTurnId != null && latestItems != null) {
        val anchorTurn = if (!latestPlanTurnSuperseded) {
            turns.firstOrNull { it.turnId == latestPlanTurnId } ?: latestVisibleTurn
        } else {
            latestVisibleTurn
        } ?: return HubStepPlanUiState()
        val effectiveStreaming =
            anchorTurn.isStreaming || (tailTurnStreaming && anchorTurn.turnId == latestVisibleTurn?.turnId)
        val styledItems = latestItems.map {
            it.copy(isRunning = effectiveStreaming && it.status == "in_progress")
        }
        return HubStepPlanUiState(
            anchorTurnId = anchorTurn.turnId,
            items = styledItems,
            isAnchorTurnStreaming = effectiveStreaming,
        )
    }

    return HubStepPlanUiState()
}

// --- Official Material Symbols SVG paths (viewBox "0 -960 960 960", fill=currentColor) ---
internal const val PATH_CHECK_CIRCLE =
    "M423.23-309.85L692.15-578.77L650-620.92L423.23-394.15l-114-114L267.08-466L423.23-309.85ZM480.07-100q-78.84,0-148.2-29.92T211.18-211.13T129.93-331.76T100-479.93t29.92-148.2t81.21-120.68t120.63-81.25T479.93-860t148.2,29.92t120.68,81.25t81.25,120.63T860-480.07t-29.92,148.2T748.87-211.18T628.24-129.93T480.07-100ZM480-160q134,0 227-93t93-227T707-707T480-800T253-707T160-480t93,227t227,93Zm0-320Z"
private const val PATH_ERROR =
    "M502.92-300.15q9.38-9.38 9.38-22.92T502.92-346T480-355.38T457.08-346t-9.38,22.92t9.38,22.92T480-290.77t22.92-9.38ZM450-436.92h60v-240H450v240ZM480.07-100q-78.84,0-148.2-29.92T211.18-211.13T129.93-331.76T100-479.93t29.92-148.2t81.21-120.68t120.63-81.25T479.93-860t148.2,29.92t120.68,81.25t81.25,120.63T860-480.07t-29.92,148.2T748.87-211.18T628.24-129.93T480.07-100ZM480-160q134,0 227-93t93-227T707-707T480-800T253-707T160-480t93,227t227,93Zm0-320Z"
private const val PATH_CIRCLE =
    "M480.07-100q-78.84,0-148.2-29.92T211.18-211.13T129.93-331.76T100-479.93t29.92-148.2t81.21-120.68t120.63-81.25T479.93-860t148.2,29.92t120.68,81.25t81.25,120.63T860-480.07t-29.92,148.2T748.87-211.18T628.24-129.93T480.07-100ZM480-160q134,0 227-93t93-227T707-707T480-800T253-707T160-480t93,227t227,93Zm0-320Z"
private const val PATH_PAUSE =
    "M530-220V-740H740v520H530Zm-310,0V-740H430v520H220Zm370-60h90V-680H590v400Zm-310,0h90V-680H280v400Zm0-400v400V-680Zm310,0v400V-680Z"

@Composable
internal fun MaterialSymbolPath(
    pathData: String,
    iconSize: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember(pathData) { PathParser().parsePathString(pathData).toPath() }
    Canvas(modifier = modifier.size(iconSize)) {
        val s = this.size.width / 960f
        withTransform({
            translate(0f, 960f * s)
            scale(s, s, pivot = Offset.Zero)
        }) {
            drawPath(path = path, color = color)
        }
    }
}

/** `jUc` dashed circle: viewBox 16, r=5.83, strokeWidth=1, dash=[3.35, 2.75], offset=1.68. */
@Composable
private fun DashedCircleIcon(color: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val unit = size.width / 16f
        val radius = 5.83f * unit
        drawCircle(
            color = color,
            radius = radius,
            style = Stroke(
                width = 1f * unit,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.35f * unit, 2.75f * unit), 1.68f * unit),
            ),
        )
    }
}

// PMc = ["0s", "-1.05s", "-0.35s", "-0.7s"] on a 1.4s period -> phases [0, 0.75, 0.25, 0.5]
private val AGENT_STATE_DOT_OFFSETS = floatArrayOf(0f, 0.75f, 0.25f, 0.5f)

/** `UMc` agent-state-dot spinner: 单节点 2x2 圆点 Draw 阶段直绘（0 重组、0 离屏裁剪、响应隐藏层暂停）。 */
@Composable
internal fun AgentStateDots(color: Color) {
    val active = LocalRunningAnimationsActive.current
    val phaseState = if (active) {
        val transition = rememberInfiniteTransition(label = "umc-dots")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1400, easing = LinearEasing)),
            label = "umc-phase",
        )
    } else {
        null
    }
    Spacer(
        modifier = Modifier
            .size(16.dp)
            .semantics { contentDescription = "status-loading-spinner" }
            .drawBehind {
                val phase = phaseState?.value
                val dotSizePx = 4.dp.toPx()
                val gapPx = 2.dp.toPx()
                val radius = dotSizePx * 0.5f
                val gridSpan = dotSizePx * 2f + gapPx
                val startX = (size.width - gridSpan) * 0.5f + radius
                val startY = (size.height - gridSpan) * 0.5f + radius
                val step = dotSizePx + gapPx
                for (i in 0 until 4) {
                    val col = i % 2
                    val row = i / 2
                    val alpha = if (phase != null) {
                        val p = (phase + AGENT_STATE_DOT_OFFSETS[i]) % 1f
                        val wave = 0.5f - 0.5f * kotlin.math.cos((2.0 * PI * p).toFloat())
                        0.2f + 0.8f * wave
                    } else {
                        0.68f
                    }
                    drawCircle(
                        color = color,
                        radius = radius,
                        center = Offset(startX + col * step, startY + row * step),
                        alpha = alpha,
                    )
                }
            },
    )
}

@Composable
private fun PlanStatusIcon(status: String, isRunning: Boolean, iconColor: Color, secondaryColor: Color, errorColor: Color) {
    Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
        when (status) {
            "done" -> MaterialSymbolPath(PATH_CHECK_CIRCLE, 16.dp, iconColor)
            "failed" -> MaterialSymbolPath(PATH_ERROR, 16.dp, errorColor)
            "in_progress" -> {
                if (isRunning) {
                    AgentStateDots(secondaryColor.copy(alpha = 0.7f))
                } else {
                    MaterialSymbolPath(PATH_PAUSE, 14.dp, secondaryColor)
                }
            }
            "skipped" -> DashedCircleIcon(secondaryColor.copy(alpha = 0.6f))
            else -> MaterialSymbolPath(PATH_CIRCLE, 16.dp, secondaryColor)
        }
    }
}

/** `oUc` 12px ring progress: track strokeOpacity 0.25, width 2 in 14 viewBox, rotate(-90). */
@Composable
private fun PlanProgressRing(done: Int, total: Int, color: Color) {
    Canvas(modifier = Modifier.size(12.dp)) {
        val unit = size.width / 14f
        val radius = 4.5f * unit
        val strokeW = 2f * unit
        val topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius)
        val arcSize = Size(radius * 2f, radius * 2f)
        drawCircle(color = color.copy(alpha = color.alpha * 0.25f), radius = radius, style = Stroke(width = strokeW))
        if (total > 0 && done > 0) {
            val sweep = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) * 360f
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        }
    }
}

private fun hubStatusLabelZh(status: String): String = when (status) {
    "pending" -> "未开始"
    "in_progress" -> "进行中"
    "done" -> "已完成"
    "skipped" -> "已跳过"
    "failed" -> "失败"
    else -> status
}

@Composable
fun HubStepPlanCardSection(modifier: Modifier = Modifier) {
    val state = LocalHubStepPlanUiState.current
    if (state.items.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val planHeading = LocalHubPlanHeading.current
    val savePlanToWorkspace = LocalSaveHubPlanToWorkspace.current
    val muted = palette.secondaryText
    val foreground = palette.foreground
    val errorColor = palette.danger
    var showSaveDialog by rememberSaveable(state.anchorTurnId) { mutableStateOf(false) }
    var savePathInput by rememberSaveable(state.anchorTurnId) { mutableStateOf("plan.md") }
    var savingPlan by remember { mutableStateOf(false) }
    // `mUc` counts: skipped excluded from denominator `total`.
    var done = 0
    var skipped = 0
    var failed = 0
    for (it in state.items) {
        when (it.status) {
            "done" -> done++
            "skipped" -> skipped++
            "failed" -> failed++
        }
    }
    val total = state.items.size - skipped
    val summaryLabel = listOfNotNull(
        if (total > 0) "$done/$total 步" else null,
        if (failed > 0) "$failed 失败" else null,
        if (skipped > 0) "$skipped 已跳过" else null,
    ).joinToString(" · ")

    var expanded by rememberSaveable(state.anchorTurnId) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (palette.canvas.luminance() < 0.5f) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.08f)

    Column(modifier = modifier.fillMaxWidth()) {
        // `pUc` chip: -ml-1.5 (-6dp) aligns ring visually with body text left edge.
        Row(
            modifier = Modifier
                .offset(x = (-6).dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { expanded = !expanded },
                )
                .heightIn(min = 32.dp)
                .padding(start = 4.dp, end = 6.dp)
                .semantics {
                    contentDescription = "$summaryLabel。" + if (expanded) "隐藏计划" else "显示计划"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlanProgressRing(done = done, total = total, color = muted)
            Text(
                text = summaryLabel,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                color = if (expanded) foreground.copy(alpha = 0.85f) else muted,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
        }

        // `nUc` card: transparent bg, rounded-xl (12dp), border (alpha 0.06), px-3 py-2, items gap-2 (8dp).
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(shape)
                    .border(1.dp, borderColor, shape)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { contentDescription = "计划，已完成 $done 步，共 $total 步" },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in state.items) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "${item.title}，${hubStatusLabelZh(item.status)}" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PlanStatusIcon(
                            status = item.status,
                            isRunning = item.isRunning,
                            iconColor = muted,
                            secondaryColor = muted,
                            errorColor = errorColor,
                        )
                        val displayTitle = if (item.status == "in_progress" && item.activeForm.isNotBlank() && item.activeForm != item.title) {
                            "${item.title} · ${item.activeForm}"
                        } else {
                            item.title
                        }
                        Text(
                            text = displayTitle,
                            modifier = Modifier.weight(1f, fill = true),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            color = when (item.status) {
                                "done", "skipped" -> muted
                                else -> foreground
                            },
                            textDecoration = if (item.status == "skipped") TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = borderColor, thickness = 0.75.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val md = formatHubStepPlanAsMarkdown(state.items, heading = planHeading)
                                copyPlainTextToClipboard(
                                    context = context,
                                    text = md,
                                    label = "Plan",
                                    toastMessage = "已复制计划 Markdown",
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制计划",
                            tint = muted,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "复制",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = muted,
                        )
                    }
                    if (savePlanToWorkspace != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accentSoft)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showSaveDialog = true
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = "保存到工作区",
                                tint = palette.onAccentSoft,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "保存到工作区",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.onAccentSoft,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog && savePlanToWorkspace != null) {
        val sanitized = sanitizePlanRelativePath(savePathInput)
        AlertDialog(
            onDismissRequest = { if (!savingPlan) showSaveDialog = false },
            title = { Text("保存计划到工作区") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "将以标准 Markdown 任务清单写入当前会话工作区相对路径。",
                        fontSize = 13.sp,
                        color = muted,
                    )
                    OutlinedTextField(
                        value = savePathInput,
                        onValueChange = { savePathInput = it },
                        label = { Text("相对路径") },
                        placeholder = { Text("plan.md") },
                        singleLine = true,
                        isError = savePathInput.isNotBlank() && sanitized == null,
                        supportingText = if (savePathInput.isNotBlank() && sanitized == null) {
                            { Text("请输入工作区内的有效相对路径（不可含 ..）") }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !savingPlan && sanitized != null,
                    onClick = {
                        val relPath = sanitized ?: return@TextButton
                        val markdown = formatHubStepPlanAsMarkdown(state.items, heading = planHeading)
                        savingPlan = true
                        scope.launch {
                            savePlanToWorkspace(relPath, markdown)
                                .onSuccess { savedPath ->
                                    savingPlan = false
                                    showSaveDialog = false
                                    Toast.makeText(context, "已保存到 $savedPath", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { err ->
                                    savingPlan = false
                                    Toast.makeText(context, err.message ?: "保存计划失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                ) {
                    Text(if (savingPlan) "保存中…" else "保存")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !savingPlan,
                    onClick = { showSaveDialog = false },
                ) {
                    Text("取消")
                }
            },
        )
    }
}

