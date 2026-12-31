package dev.keycode.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentSummary
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pixel-accurate port of Hub Web's inline Subagent UI (`main.js`):
 *  - Multi-subagent group `zWc` (`subagent-group-collapsible`): collapsed row `"Started N subagents ›"` (or `"Starting N subagents"`).
 *    Expanded rows render `agent-ref-view` items (`fWc`): 16dp icon (opacity-50 check_circle when done / UMc four-dot spinner
 *    while running) + 4dp gap + role title in muted foreground, min-h-8 (32dp), pl-2 (8dp), gap-0.5 (2dp) between items.
 *  - Single subagent (Web `yWc` rule: group only when >= 2 steps): renders the single `agent-ref-view` row directly without a wrapper.
 *  - Clicking an `agent-ref-view` opens that subagent's detail tab (`onViewSubagent` -> Subagent Tab on Web).
 *  - Subagent-to-parent reply rows render as Web's low-key collapsible `"Message from <role>"` row (`pW`).
 */

val LocalIsHubTransport = compositionLocalOf { false }

@Immutable
data class HubWebSubagentRef(
    val childId: String,
    val label: String,
    val status: String, // running | completed | error | killed
)

@Immutable
data class HubWebAgentReply(
    val toolCallId: String,
    val senderId: String,
    val label: String,
    val body: String,
)

@Immutable
data class HubSystemNotice(
    val toolCallId: String,
    val kind: String, // system_event | from_peer
    val label: String,
    val body: String,
)

private val HUB_SUBAGENT_INVOKE_TOOL_NAMES = setOf(
    "invoke_subagent",
    "agent",
    "subagent",
    "subagentworkflow",
    "workflow",
    "run_workflow",
)
private val HUB_SUBAGENT_AUX_TOOL_NAMES = setOf(
    "get_subagent_result",
    "steer_subagent",
    "subagent_result",
    "check_subagent",
    "send_subagent_message",
)

internal fun isHubInvokeSubagentTool(tc: ToolCallRecord): Boolean {
    val norm = tc.toolName.trim().lowercase()
    if (norm in HUB_SUBAGENT_AUX_TOOL_NAMES) return false
    if (tc.taskKind == "subagent") {
        val action = tc.taskAction?.trim()?.lowercase()
        return action != "status" && action != "message"
    }
    return norm in HUB_SUBAGENT_INVOKE_TOOL_NAMES
}

internal fun isHubSubagentAuxTool(tc: ToolCallRecord): Boolean {
    val norm = tc.toolName.trim().lowercase()
    if (norm in HUB_SUBAGENT_AUX_TOOL_NAMES) return true
    if (tc.taskKind == "subagent") {
        val action = tc.taskAction?.trim()?.lowercase()
        return action == "status" || action == "message"
    }
    return false
}

private val hubSubJson = Json { ignoreUnknownKeys = true }

private fun extractHubMessageDirection(tc: ToolCallRecord): String? {
    if (tc.toolName != "send_message") return null
    if (!tc.argsJson.contains("direction")) return null
    return runCatching {
        hubSubJson.parseToJsonElement(tc.argsJson).jsonObject["direction"]?.jsonPrimitive?.content
    }.getOrNull()
}

internal fun isHubAgentReplyTool(tc: ToolCallRecord): Boolean =
    extractHubMessageDirection(tc) == "from_subagent"

internal fun isHubSystemNoticeTool(tc: ToolCallRecord): Boolean {
    val dir = extractHubMessageDirection(tc)
    return dir == "system_event" || dir == "from_peer"
}

internal fun buildHubSystemNotices(toolCalls: List<ToolCallRecord>): List<HubSystemNotice> {
    val out = ArrayList<HubSystemNotice>()
    for (tc in toolCalls) {
        val dir = extractHubMessageDirection(tc) ?: continue
        if (dir != "system_event" && dir != "from_peer") continue
        val label = tc.argsSummary.trim().takeIf { it.isNotBlank() }
            ?: if (dir == "from_peer") "来自其他会话的消息" else "后台任务通知"
        out.add(
            HubSystemNotice(
                toolCallId = tc.toolCallId,
                kind = dir,
                label = label,
                body = tc.resultText.orEmpty(),
            ),
        )
    }
    return out
}

internal val PATH_NOTIFICATIONS =
    "M160-200v-80h80v-280q0-83 50-147.5T420-792v-28q0-25 17.5-42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 130 84.5T720-560v280h80v80H160Zm320-300Zm0 420q-33 0-56.5-23.5T400-160h160q0 33-23.5 56.5T480-80ZM320-280h320v-280q0-66-47-113t-113-47q-66 0-113 47t-47 113v280Z"

private val SUBAGENT_ID_IN_TEXT_RE =
    Regex("""(?:\(ID:\s*|\bAgent:\s*)([a-zA-Z0-9._-]{4,64})""", RegexOption.IGNORE_CASE)

internal fun extractFallbackSubagentId(tc: ToolCallRecord): String? {
    tc.taskId?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    tc.subagentIds?.firstOrNull { it.isNotBlank() }?.let { return it.trim() }
    if (tc.argsJson.trimStart().startsWith("{")) {
        runCatching {
            val obj = hubSubJson.parseToJsonElement(tc.argsJson).jsonObject
            for (k in listOf("agent_id", "agentId", "resume", "taskId")) {
                val v = obj[k]?.jsonPrimitive?.content?.trim()
                if (!v.isNullOrEmpty()) return v
            }
        }
    }
    SUBAGENT_ID_IN_TEXT_RE.find(tc.resultText.orEmpty())?.groupValues?.getOrNull(1)?.let { return it }
    return tc.toolCallId.trim().takeIf { it.isNotEmpty() }
}

internal fun buildHubWebSubagentRefs(
    toolCalls: List<ToolCallRecord>,
    summaries: List<AgySubagentSummary>,
): List<HubWebSubagentRef> {
    val byId = summaries.associateBy { it.childId.lowercase() }
    val out = LinkedHashMap<String, HubWebSubagentRef>()
    for (tc in toolCalls) {
        if (!isHubInvokeSubagentTool(tc)) continue
        val ids = tc.subagentIds.orEmpty().filter { it.isNotBlank() }.ifEmpty {
            listOfNotNull(extractFallbackSubagentId(tc))
        }
        ids.forEachIndexed { idx, rawId ->
            val key = rawId.lowercase()
            if (out.containsKey(key)) return@forEachIndexed
            val summary = byId[key]
            val roleFromArgs = extractRoleAt(tc.argsJson, idx)
            val label = (
                summary?.title?.takeIf { it.isNotBlank() }
                    ?: summary?.agentName?.takeIf { it.isNotBlank() }
                    ?: roleFromArgs
                    ?: tc.taskLabel?.substringBefore(",")?.trim()?.takeIf { it.isNotBlank() }
                    ?: tc.argsSummary.trim().takeIf { it.isNotBlank() }
                    ?: "子代理 ${idx + 1}"
                ).trim()
            val status = when (summary?.status) {
                "running" -> "running"
                "killed" -> "killed"
                "error", "failed" -> "error"
                "completed" -> "completed"
                else -> when {
                    tc.status == "running" -> "running"
                    tc.status == "error" -> "error"
                    tc.resultText?.contains("Running in background", ignoreCase = true) == true -> "running"
                    else -> "completed"
                }
            }
            out[key] = HubWebSubagentRef(childId = rawId, label = label, status = status)
        }
    }
    return out.values.toList()
}

internal fun extractRoleAt(argsJson: String, index: Int): String? {
    val trimmed = argsJson.trimStart()
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
    return runCatching {
        val el = hubSubJson.parseToJsonElement(trimmed)
        val arr = when (el) {
            is kotlinx.serialization.json.JsonArray -> el
            is kotlinx.serialization.json.JsonObject -> el["subagents"] as? kotlinx.serialization.json.JsonArray
                ?: el["Subagents"] as? kotlinx.serialization.json.JsonArray
            else -> null
        }
        val o = if (arr != null) {
            arr.getOrNull(index) as? kotlinx.serialization.json.JsonObject
        } else {
            el as? kotlinx.serialization.json.JsonObject
        } ?: return null
        val desc = (o["description"] ?: o["Description"])?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() }
        val name = (o["name"] ?: o["role"] ?: o["Role"])?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() }
        val typeName = (o["subagent_type"] ?: o["typeName"] ?: o["TypeName"])?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() }
        when {
            desc != null -> desc
            name != null -> name
            typeName != null -> localizeSubagentTypeLabel(typeName)
            else -> null
        }
    }.getOrNull()
}

private val MESSAGE_FROM_RE = Regex("""^Message from\s+(.+?)(?:\s*\(([^)]+)\))?$""", RegexOption.IGNORE_CASE)

internal fun localizeSubagentTypeLabel(rawType: String): String = when (rawType.trim().lowercase()) {
    "research" -> "调研"
    "self" -> "同级"
    "general", "general-purpose" -> "通用"
    "explore" -> "探索"
    "plan" -> "规划"
    "browser" -> "浏览器"
    "image-generator" -> "绘图"
    else -> rawType.trim()
}

private fun formatFromSenderZh(sender: String, localizedType: String? = null): String {
    val clean = sender.trim()
    val hasAscii = clean.any { it.code < 128 && it.isLetterOrDigit() }
    val left = if (hasAscii) " " else ""
    return if (!localizedType.isNullOrBlank()) {
        "来自$left$clean（$localizedType）的消息"
    } else {
        val right = if (hasAscii) " " else ""
        "来自$left$clean${right}的消息"
    }
}

internal fun localizeHubAgentReplyTitle(rawTitle: String): String {
    val trimmed = rawTitle.trim()
    val m = MESSAGE_FROM_RE.matchEntire(trimmed) ?: return trimmed
    val rawSender = m.groupValues[1].trim()
    val sender = if (rawSender.equals("Parent Agent", ignoreCase = true)) "父代理" else rawSender
    val rawType = m.groupValues[2].trim()
    return formatFromSenderZh(
        sender = sender,
        localizedType = rawType.takeIf { it.isNotEmpty() }?.let(::localizeSubagentTypeLabel),
    )
}

internal fun buildHubWebAgentReplies(
    toolCalls: List<ToolCallRecord>,
    summaries: List<AgySubagentSummary>,
): List<HubWebAgentReply> {
    val byId = summaries.associateBy { it.childId.lowercase() }
    val out = ArrayList<HubWebAgentReply>()
    for (tc in toolCalls) {
        if (!isHubAgentReplyTool(tc)) continue
        val sender = runCatching {
            hubSubJson.parseToJsonElement(tc.argsJson).jsonObject["sender"]?.jsonPrimitive?.content
        }.getOrNull().orEmpty()
        val summary = byId[sender.lowercase()]
        val officialTitle = tc.argsSummary.trim().takeIf { it.startsWith("Message from", ignoreCase = true) }
        val label = officialTitle?.let(::localizeHubAgentReplyTitle)
            ?: run {
                val role = summary?.agentName?.takeIf { it.isNotBlank() }
                    ?: summary?.title?.takeIf { it.isNotBlank() }
                    ?: if (sender.isNotBlank() && sender != "unknown") sender.take(8) else "子代理"
                formatFromSenderZh(role)
            }
        out.add(
            HubWebAgentReply(
                toolCallId = tc.toolCallId,
                senderId = sender,
                label = label,
                body = tc.resultText.orEmpty(),
            ),
        )
    }
    return out
}

internal val PATH_CHEVRON_RIGHT =
    "M517.85-480l-184-184L376-706.15L602.15-480L376-253.85L333.85-296l184-184Z"

/** Exact port of Hub Web `pW` collapsible trigger row. */
@Composable
internal fun HubWebCollapsibleRow(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "pW-chevron",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            )
            .heightIn(min = 32.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leading != null) {
            leading()
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        MaterialSymbolPath(
            pathData = PATH_CHEVRON_RIGHT,
            iconSize = 14.dp,
            color = palette.secondaryText,
            modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = chevronRotationState.value },
        )
    }
}

/** Exact port of Hub Web `fWc` `agent-ref-view` row: icon + 4dp gap + role title, clickable to open detail tab. */
@Composable
internal fun HubSubagentRefRow(
    label: String,
    status: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val muted = palette.secondaryText
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .let { base -> if (onClick != null) base.clickable(onClick = onClick) else base }
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box16 {
            when (status) {
                "running" -> AgentStateDots(muted.copy(alpha = 0.7f))
                "killed" -> MaterialSymbolPath("M480-80q-75 0-140.5-28.5t-114-77q-48.5-48.5-77-114T120-440q0-75 28.5-140.5t77-114q48.5-48.5 114-77T480-800q75 0 140.5 28.5t114 77q48.5 48.5 77 114T840-440q0 75-28.5 140.5t-77 114q-48.5 48.5-114 77T480-80Zm0-60q134 0 227-93t93-227q0-52-17.5-99.5T732-641L240-149q41 39 90 54t150 15Z", 16.dp, muted.copy(alpha = 0.5f))
                "error" -> MaterialSymbolPath("M502.92-300.15q9.38-9.38 9.38-22.92T502.92-346T480-355.38T457.08-346t-9.38,22.92t9.38,22.92T480-290.77t22.92-9.38ZM450-436.92h60v-240H450v240ZM480-80q-83 0-156-31.5T197-197q-54-54-85.5-127T80-480q0-83 31.5-156T197-763q54-54 127-85.5T480-880q83 0 156 31.5T763-763q54 54 85.5 127T880-480q0 83-31.5 156T763-197q-54 54-127 85.5T480-80Zm0-60q142 0 241-99t99-241q0-142-99-241t-241-99q-142 0-241 99t-99 241q0 142 99 241t241 99Z", 16.dp, palette.danger)
                else -> MaterialSymbolPath(PATH_CHECK_CIRCLE, 16.dp, muted.copy(alpha = 0.5f))
            }
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Box16(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
        content()
    }
}

/**
 * Renders Web's inline subagent section for a turn: `Started N subagents` collapsible group (or single ref row)
 * followed by low-key `Message from <role>` collapsible reply rows.
 */
@Composable
fun HubSubagentWebInlineSection(
    toolCalls: List<ToolCallRecord>,
    isTurnStreaming: Boolean,
    onOpenSubagent: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val summaries = LocalSubagentTreeData.current
    val refs = remember(toolCalls, summaries) { buildHubWebSubagentRefs(toolCalls, summaries) }
    val replies = remember(toolCalls, summaries) { buildHubWebAgentReplies(toolCalls, summaries) }
    val systemNotices = remember(toolCalls) { buildHubSystemNotices(toolCalls) }
    if (refs.isEmpty() && replies.isEmpty() && systemNotices.isEmpty()) return

    val palette = LocalKeyCodePalette.current

    Column(modifier = modifier.fillMaxWidth()) {
        if (refs.isNotEmpty()) {
            // `yWc`: only group when >= 2 subagents; single subagent renders standalone ref row.
            if (refs.size == 1) {
                val item = refs[0]
                HubSubagentRefRow(
                    label = item.label,
                    status = item.status,
                    onClick = onOpenSubagent?.let { cb -> { cb(item.childId) } },
                )
            } else {
                val anyRunning = refs.any { it.status == "running" } || (isTurnStreaming && refs.any { it.status != "completed" })
                val groupLabel = "${if (anyRunning) "正在启动" else "已启动"} ${refs.size} 个子代理"
                var expanded by rememberSaveable("hub-sub-group:${refs.first().childId}") { mutableStateOf(false) }
                HubWebCollapsibleRow(
                    label = groupLabel,
                    expanded = expanded,
                    onToggle = { expanded = !expanded },
                )
                if (expanded) {
                    Column(
                        modifier = Modifier.padding(start = 8.dp).padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (item in refs) {
                            HubSubagentRefRow(
                                label = item.label,
                                status = item.status,
                                onClick = onOpenSubagent?.let { cb -> { cb(item.childId) } },
                            )
                        }
                    }
                }
            }
        }

        // Subagent-to-parent replies (`Message from ...`): low-key collapsible rows, no heavy card.
        for (reply in replies) {
            var open by rememberSaveable(reply.toolCallId) { mutableStateOf(false) }
            HubWebCollapsibleRow(
                label = reply.label,
                expanded = open,
                onToggle = { open = !open },
            )
            if (open && reply.body.isNotBlank()) {
                Text(
                    text = reply.body,
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, bottom = 6.dp),
                    fontSize = 13.5.sp,
                    color = palette.foreground,
                )
            }
        }

        // Background task / self-event / peer notifications: visually distinct from real subagents, grouped when >= 2.
        if (systemNotices.size == 1) {
            val notice = systemNotices[0]
            var open by rememberSaveable(notice.toolCallId) { mutableStateOf(false) }
            HubWebCollapsibleRow(
                label = notice.label,
                expanded = open,
                onToggle = { open = !open },
                leading = {
                    Box16 {
                        MaterialSymbolPath(
                            pathData = PATH_NOTIFICATIONS,
                            iconSize = 14.dp,
                            color = palette.secondaryText.copy(alpha = 0.7f),
                        )
                    }
                },
            )
            if (open && notice.body.isNotBlank()) {
                Text(
                    text = notice.body,
                    modifier = Modifier.padding(start = 24.dp, end = 8.dp, bottom = 6.dp),
                    fontSize = 13.sp,
                    color = palette.mutedText,
                )
            }
        } else if (systemNotices.size >= 2) {
            val allSelfEvents = systemNotices.all { it.kind == "system_event" }
            val groupLabel = if (allSelfEvents) {
                "后台通知 (${systemNotices.size})"
            } else {
                "内部消息 (${systemNotices.size})"
            }
            var groupOpen by rememberSaveable("hub-sys-group:${systemNotices.first().toolCallId}") { mutableStateOf(false) }
            HubWebCollapsibleRow(
                label = groupLabel,
                expanded = groupOpen,
                onToggle = { groupOpen = !groupOpen },
                leading = {
                    Box16 {
                        MaterialSymbolPath(
                            pathData = PATH_NOTIFICATIONS,
                            iconSize = 14.dp,
                            color = palette.secondaryText.copy(alpha = 0.7f),
                        )
                    }
                },
            )
            if (groupOpen) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (notice in systemNotices) {
                        var itemOpen by rememberSaveable(notice.toolCallId) { mutableStateOf(false) }
                        HubWebCollapsibleRow(
                            label = notice.label,
                            expanded = itemOpen,
                            onToggle = { itemOpen = !itemOpen },
                        )
                        if (itemOpen && notice.body.isNotBlank()) {
                            Text(
                                text = notice.body,
                                modifier = Modifier.padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
                                fontSize = 13.sp,
                                color = palette.mutedText,
                            )
                        }
                    }
                }
            }
        }
    }
}
