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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentSummary
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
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

internal fun isHubInvokeSubagentTool(tc: ToolCallRecord): Boolean =
    tc.taskKind == "subagent" || tc.toolName.trim().lowercase() == "invoke_subagent"

private val hubSubJson = Json { ignoreUnknownKeys = true }

internal fun isHubAgentReplyTool(tc: ToolCallRecord): Boolean {
    if (tc.toolName != "send_message") return false
    if (!tc.argsJson.contains("from_subagent")) return false
    return runCatching {
        hubSubJson.parseToJsonElement(tc.argsJson).jsonObject["direction"]?.jsonPrimitive?.content == "from_subagent"
    }.getOrDefault(false)
}

internal fun buildHubWebSubagentRefs(
    toolCalls: List<ToolCallRecord>,
    summaries: List<AgySubagentSummary>,
): List<HubWebSubagentRef> {
    val byId = summaries.associateBy { it.childId.lowercase() }
    val out = LinkedHashMap<String, HubWebSubagentRef>()
    for (tc in toolCalls) {
        if (!isHubInvokeSubagentTool(tc)) continue
        val ids = (tc.subagentIds.orEmpty().filter { it.isNotBlank() }.ifEmpty {
            listOfNotNull(tc.taskId?.takeIf { it.isNotBlank() })
        })
        ids.forEachIndexed { idx, rawId ->
            val key = rawId.lowercase()
            if (out.containsKey(key)) return@forEachIndexed
            val summary = byId[key]
            val roleFromArgs = extractRoleAt(tc.argsJson, idx)
            val label = (
                summary?.agentName?.takeIf { it.isNotBlank() }
                    ?: summary?.title?.takeIf { it.isNotBlank() }
                    ?: roleFromArgs
                    ?: tc.taskLabel?.substringBefore("," )?.trim()?.takeIf { it.isNotBlank() }
                    ?: "子代理 ${idx + 1}"
                ).trim()
            val status = when (summary?.status) {
                "running" -> "running"
                "killed" -> "killed"
                "error", "failed" -> "error"
                "completed" -> "completed"
                else -> if (tc.status == "running") "running" else "completed"
            }
            out[key] = HubWebSubagentRef(childId = rawId, label = label, status = status)
        }
    }
    return out.values.toList()
}

private fun extractRoleAt(argsJson: String, index: Int): String? {
    if (!argsJson.startsWith("{") && !argsJson.startsWith("[")) return null
    return runCatching {
        val el = hubSubJson.parseToJsonElement(argsJson)
        val arr = when (el) {
            is kotlinx.serialization.json.JsonArray -> el
            is kotlinx.serialization.json.JsonObject -> el["subagents"] as? kotlinx.serialization.json.JsonArray
                ?: el["Subagents"] as? kotlinx.serialization.json.JsonArray
            else -> null
        }
        val o = arr?.getOrNull(index) as? kotlinx.serialization.json.JsonObject ?: return null
        (o["role"] ?: o["Role"] ?: o["typeName"])?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

private val MESSAGE_FROM_RE = Regex("""^Message from\s+(.+?)(?:\s*\(([^)]+)\))?$""", RegexOption.IGNORE_CASE)

internal fun localizeSubagentTypeLabel(rawType: String): String = when (rawType.trim().lowercase()) {
    "research" -> "调研"
    "self" -> "同级"
    "general" -> "通用"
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
    val chevronRotation by animateFloatAsState(targetValue = if (expanded) 90f else 0f, label = "pW-chevron")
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
            modifier = Modifier.size(14.dp).rotate(chevronRotation),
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
    if (refs.isEmpty() && replies.isEmpty()) return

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
    }
}
