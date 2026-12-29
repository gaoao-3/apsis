package dev.keycode.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentSummary
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/** 当前会话实时子代理树数据（含嵌套 directParentId / depth）。 */
val LocalSubagentTreeData = compositionLocalOf<List<AgySubagentSummary>> { emptyList() }

/** 请求对指定消息执行步骤回退（messageId, previewText）；仅在 Hub 渠道会话中非空。 */
val LocalRequestStepRevert = compositionLocalOf<((String, String) -> Unit)?> { null }

/** 从指定消息节点分叉新会话（messageId, previewText）；用于用户气泡与独立助手回复菜单。 */
val LocalForkFromMessage = compositionLocalOf<((String?, String) -> Unit)?> { null }

/** Wave P12-3: 当前会话已收藏书签的消息 ID 集合与切换回调。 */
val LocalBookmarkedMessageIds = compositionLocalOf<Set<String>> { emptySet() }
val LocalToggleMessageBookmark = compositionLocalOf<((String) -> Unit)?> { null }

data class SubagentTreeNode(
    val summary: AgySubagentSummary,
    val children: List<SubagentTreeNode>,
    val isLastSibling: Boolean,
    val ancestorLastFlags: List<Boolean>,
)

/**
 * Pure tree builder from flat AgySubagentSummary list (supports arbitrary nested subagents).
 * When [rootChildIds] is non-empty, scopes the forest to those subagents (e.g. spawned within one turn)
 * plus their descendants.
 */
fun buildSubagentForest(
    subagents: List<AgySubagentSummary>,
    rootChildIds: Set<String>? = null,
): List<SubagentTreeNode> {
    if (subagents.isEmpty()) return emptyList()
    val byId = LinkedHashMap<String, AgySubagentSummary>()
    for (s in subagents) {
        val key = s.childId.trim().lowercase()
        if (key.isNotEmpty() && !byId.containsKey(key)) byId[key] = s
    }

    val inScope: Set<String> = if (rootChildIds != null && rootChildIds.isNotEmpty()) {
        val wanted = rootChildIds.map { it.trim().lowercase() }.toSet()
        val scope = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        for (w in wanted) if (byId.containsKey(w)) { scope.add(w); queue.add(w) }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for ((id, s) in byId) {
                if (id !in scope && s.directParentId.trim().lowercase() == cur) {
                    scope.add(id)
                    queue.add(id)
                }
            }
        }
        scope
    } else {
        byId.keys.toSet()
    }

    val childrenOf = HashMap<String, MutableList<AgySubagentSummary>>()
    val roots = mutableListOf<AgySubagentSummary>()

    for (id in inScope) {
        val s = byId[id] ?: continue
        val parentLower = s.directParentId.trim().lowercase().ifEmpty { s.parentId.trim().lowercase() }
        if (parentLower.isNotEmpty() && parentLower in inScope && parentLower != id) {
            childrenOf.getOrPut(parentLower) { mutableListOf() }.add(s)
        } else {
            roots.add(s)
        }
    }

    val visited = mutableSetOf<String>()
    fun buildNode(s: AgySubagentSummary, last: Boolean, ancestorFlags: List<Boolean>): SubagentTreeNode {
        val id = s.childId.trim().lowercase()
        visited.add(id)
        val kids = (childrenOf[id] ?: emptyList()).filter { it.childId.trim().lowercase() !in visited }
        val nodes = kids.mapIndexed { idx, k ->
            buildNode(k, last = idx == kids.size - 1, ancestorFlags = ancestorFlags + last)
        }
        return SubagentTreeNode(summary = s, children = nodes, isLastSibling = last, ancestorLastFlags = ancestorFlags)
    }

    return roots.mapIndexed { idx, r -> buildNode(r, last = idx == roots.size - 1, ancestorFlags = emptyList()) }
}

fun flattenSubagentForest(nodes: List<SubagentTreeNode>): List<SubagentTreeNode> {
    val out = mutableListOf<SubagentTreeNode>()
    fun visit(n: SubagentTreeNode) {
        out.add(n)
        n.children.forEach(::visit)
    }
    nodes.forEach(::visit)
    return out
}

/** Extract child conversation IDs spawned by the tool calls of one assistant turn/message. */
fun extractSubagentRootIds(toolCalls: List<ToolCallRecord>): Set<String> {
    val out = linkedSetOf<String>()
    for (tc in toolCalls) {
        if (tc.taskKind == "subagent") {
            tc.subagentIds?.filter { it.isNotBlank() }?.let { out.addAll(it) }
            tc.taskId?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
    }
    return out
}

private fun statusLabel(status: String): String = when (status.lowercase()) {
    "running", "busy" -> "运行中"
    "completed", "done" -> "已完成"
    "failed", "error" -> "执行失败"
    "killed", "interrupted", "stopped" -> "已停止"
    else -> status
}

private fun statusColor(status: String, palette: KeyCodePalette): Color = when (status.lowercase()) {
    "running", "busy" -> palette.accent
    "completed", "done" -> palette.success
    "failed", "error" -> palette.danger
    else -> palette.mutedText
}

@Composable
fun SubagentTreeCard(
    modifier: Modifier = Modifier,
    rootChildIds: Set<String>? = null,
    onOpenSubagent: (String) -> Unit,
) {
    val allSubagents = LocalSubagentTreeData.current
    val forest = remember(allSubagents, rootChildIds) {
        buildSubagentForest(allSubagents, rootChildIds)
    }
    val flat = remember(forest) { flattenSubagentForest(forest) }
    if (flat.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    var expanded by remember { mutableStateOf(true) }
    val expandedNodes = remember { mutableStateMapOf<String, Boolean>() }
    val runningCount = flat.count { it.summary.status.equals("running", ignoreCase = true) }
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.cardAlt.copy(alpha = 0.75f), shape)
            .border(1.dp, palette.border.copy(alpha = 0.85f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KcIcon(
                resId = dev.keycode.app.R.drawable.ic_tree_subagent,
                contentDescription = null,
                tint = if (runningCount > 0) palette.accent else palette.mutedText,
                size = 16.dp,
            )
            Text(
                text = "子代理树 (${flat.size})",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp),
                color = palette.foreground,
            )
            Text(
                text = if (runningCount > 0) "$runningCount 运行中" else "全部完成",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = if (runningCount > 0) palette.accent else palette.mutedText,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起子代理树" else "展开子代理树",
                tint = palette.mutedText,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                forest.forEach { node ->
                    SubagentTreeNodeRow(
                        node = node,
                        expandedNodes = expandedNodes,
                        onOpenSubagent = onOpenSubagent,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubagentTreeNodeRow(
    node: SubagentTreeNode,
    expandedNodes: MutableMap<String, Boolean>,
    onOpenSubagent: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val summary = node.summary
    val connectorColor = palette.border.copy(alpha = 0.95f)
    val dotColor = statusColor(summary.status, palette)
    val nodeExpanded = expandedNodes[summary.childId] ?: false

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expandedNodes[summary.childId] = !nodeExpanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(
                modifier = Modifier
                    .width(((node.ancestorLastFlags.size + 1) * 14).dp)
                    .height(28.dp),
            ) {
                val strokePx = 1.2.dp.toPx()
                val railSpacing = 14.dp.toPx()
                node.ancestorLastFlags.forEachIndexed { idx, isLast ->
                    if (!isLast) {
                        val x = idx * railSpacing + railSpacing * 0.5f
                        drawLine(connectorColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = strokePx)
                    }
                }
                val lastRailIdx = node.ancestorLastFlags.size
                val cx = lastRailIdx * railSpacing + railSpacing * 0.5f
                drawLine(
                    connectorColor,
                    Offset(cx, 0f),
                    Offset(cx, if (node.isLastSibling) size.height * 0.5f else size.height),
                    strokeWidth = strokePx,
                )
                drawLine(
                    connectorColor,
                    Offset(cx, size.height * 0.5f),
                    Offset(size.width, size.height * 0.5f),
                    strokeWidth = strokePx,
                )
            }

            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summary.title ?: summary.agentName ?: "子代理",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (summary.depth > 1) {
                        Text(
                            text = "L${summary.depth}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.accent,
                            modifier = Modifier
                                .background(palette.accentSoft, RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    Text(
                        text = "${statusLabel(summary.status)} · ${summary.stepCount}步",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = dotColor,
                    )
                }
                if (!nodeExpanded && !summary.preview.isNullOrBlank()) {
                    Text(
                        text = summary.preview ?: "",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "查看对话 ›",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = palette.accent,
                modifier = Modifier
                    .clickable { onOpenSubagent(summary.childId) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
        if (nodeExpanded) {
            val indent = ((node.ancestorLastFlags.size + 1) * 14 + 14).dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = indent, top = 2.dp, bottom = 4.dp, end = 4.dp)
                    .background(palette.card, RoundedCornerShape(8.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = summary.preview?.takeIf { it.isNotBlank() } ?: summary.title ?: "子代理执行中…",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = palette.secondaryText,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "打开完整子代理对话 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier = Modifier.clickable { onOpenSubagent(summary.childId) },
                )
            }
        }

        node.children.forEach { child ->
            SubagentTreeNodeRow(
                node = child,
                expandedNodes = expandedNodes,
                onOpenSubagent = onOpenSubagent,
            )
        }
    }
}
