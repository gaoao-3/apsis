package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.SwarmMemberInfo
import dev.keycode.app.data.SwarmSnapshot
import dev.keycode.app.data.SwarmSummaryBrief
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal fun formatSwarmMemberStatusLabel(status: String): String =
    when (status.lowercase()) {
        "working" -> "执行中"
        "waiting" -> "待命"
        "killed" -> "已结束"
        "stuck" -> "疑似卡住"
        "error" -> "报错"
        "quota" -> "额度受限"
        else -> status
    }

internal fun formatWorkstreamStateLabel(state: String): String =
    when (state.lowercase()) {
        "queued" -> "排队"
        "active" -> "进行中"
        "blocked" -> "受阻"
        "review" -> "待审"
        "done" -> "完成"
        "failed" -> "失败"
        else -> state
    }

/**
 * Milestone 6.1 — Zero-Sidecar Native Swarm Board Sheet.
 * Directly displays `<appData>/brain/<conv>/.system_generated/swarm/` (Overview / Members / Board).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HubSwarmBoardSheet(
    store: KeyCodeStore,
    threadId: String,
    onOpenMemberTranscript: (SwarmMemberInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var snapshot by remember(threadId) { mutableStateOf<SwarmSnapshot?>(null) }
    var recentSwarms by remember(threadId) { mutableStateOf<List<SwarmSummaryBrief>>(emptyList()) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var activeTab by remember { mutableStateOf("overview") } // overview | members | board
    var reloadNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(threadId, reloadNonce) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        while (isActive) {
            val snap = runCatching { store.api.fetchHubSwarmSnapshot(creds, threadId) }.getOrNull()
            if (snap != null) {
                snapshot = snap
                if (!snap.found) {
                    recentSwarms = runCatching { store.api.fetchHubRecentSwarms(creds, 8) }.getOrDefault(emptyList())
                }
            }
            loading = false
            delay(3500L)
        }
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = snapshot?.takeIf { it.found }?.title?.ifBlank { "Swarm 蜂群看板" } ?: "Swarm 蜂群看板",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = snapshot?.takeIf { it.found }?.let { s ->
                            "${s.members.size} 成员 · ${s.workingCount} 执行中 · 公告 #${s.headSeq}"
                        } ?: "零 Sidecar 直读本机 Swarm 状态"
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = palette.mutedText,
                        )
                    }
                }
                Row {
                    IconButton(onClick = { reloadNonce++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (loading && snapshot == null) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            } else if (snapshot == null || !snapshot!!.found) {
                // Empty state + recent host swarms
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item(key = "swarm-empty") {
                        val ctx = LocalContext.current
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(palette.accentSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                                Column {
                                    Text(
                                        text = "当前会话尚未启动 Swarm 蜂群",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = "零 Sidecar 实时监控，支持总览 / 花名册 / 公告板",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("协调者", "并行子代理", "共享公告板").forEach { step ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.well)
                                            .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(step, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), color = palette.secondaryText)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.selected)
                                    .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Swarm Command", "/swarm "))
                                        Toast.makeText(ctx, "已复制 /swarm 指令，粘贴发送即可启动蜂群", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "  复制 /swarm 启动指令",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = palette.foreground,
                                )
                            }
                        }
                    }
                    if (recentSwarms.isNotEmpty()) {
                        item(key = "recent-header") {
                            Text(
                                text = "宿主机近期 Swarm 记录（${recentSwarms.size}）",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.mutedText,
                            )
                        }
                        items(recentSwarms, key = { it.coordinatorConvId }) { sw ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sw.title,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${sw.memberCount} 成员 · ${sw.workingCount} 运行中 · 公告 #${sw.headSeq}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val snap = snapshot!!
                // 3-Tab Switcher
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "overview" to "总览",
                        "members" to "成员 (${snap.members.size})",
                        "board" to "公告板 (${snap.posts.size})",
                    ).forEach { (id, label) ->
                        val selected = activeTab == id
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(if (selected) palette.selected else palette.well)
                                .border(0.75.dp, if (selected) palette.border else palette.hairline, shape)
                                .clickable { activeTab = id }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (selected) palette.foreground else palette.secondaryText,
                            )
                        }
                    }
                }

                when (activeTab) {
                    "overview" -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            snap.overview?.let { ov ->
                                item(key = "ov-headline") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (!ov.phaseLabel.isNullOrBlank()) {
                                            val phaseText = if (ov.phaseIndex != null && ov.phaseTotal != null && ov.phaseTotal > 0) {
                                                "阶段 ${ov.phaseIndex}/${ov.phaseTotal} · ${ov.phaseLabel}"
                                            } else {
                                                ov.phaseLabel
                                            }
                                            Text(
                                                text = phaseText,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(palette.accentSoft)
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = ov.headline.ifBlank { snap.plan?.goalTitle?.ifBlank { snap.title } ?: snap.title },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        val goalSummary = ov.summary?.takeIf { it.isNotBlank() }
                                            ?: snap.plan?.goalLine?.takeIf { it.isNotBlank() }
                                        if (!goalSummary.isNullOrBlank()) {
                                            Text(
                                                text = goalSummary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = palette.secondaryText,
                                            )
                                        }
                                    }
                                }
                            }

                            val allAttention = snap.systemAttention + (snap.overview?.attention.orEmpty())
                            if (allAttention.isNotEmpty()) {
                                item(key = "ov-att-hdr") {
                                    Text("需关注告警 (${allAttention.size})", style = MaterialTheme.typography.labelMedium, color = palette.warning)
                                }
                                items(allAttention, key = { it.id }) { att ->
                                    val tint = if (att.severity == "high") palette.danger else palette.warning
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(tint.copy(alpha = 0.10f))
                                            .border(0.75.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(att.title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                                            if (att.why.isNotBlank()) {
                                                Text(att.why, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                            }
                                        }
                                    }
                                }
                            }

                            val workstreams = snap.overview?.workstreams.orEmpty()
                            if (workstreams.isNotEmpty()) {
                                item(key = "ov-ws-hdr") {
                                    Text("工作流进度 (${workstreams.size})", style = MaterialTheme.typography.labelMedium, color = palette.mutedText)
                                }
                                items(workstreams, key = { it.id }) { ws ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = ws.title,
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = formatWorkstreamStateLabel(ws.state),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when (ws.state) {
                                                    "done" -> palette.success
                                                    "failed", "blocked" -> palette.danger
                                                    "active" -> palette.accent
                                                    else -> palette.mutedText
                                                },
                                            )
                                        }
                                        if (ws.note.isNotBlank()) {
                                            Text(ws.note, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                        }
                                        if (ws.owners.isNotEmpty()) {
                                            val memberMap = remember(snap.members) {
                                                snap.members.associateBy { it.name.lowercase() }
                                            }
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                ws.owners.forEach { owner ->
                                                    val m = memberMap[owner.lowercase()]
                                                    val dotColor = when (m?.status) {
                                                        "working" -> palette.success
                                                        "stuck", "quota" -> palette.warning
                                                        "error" -> palette.danger
                                                        else -> palette.mutedText
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(palette.well)
                                                            .clickable(enabled = m != null && m.conversationId.isNotBlank()) {
                                                                if (m != null) onOpenMemberTranscript(m)
                                                            }
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(dotColor),
                                                        )
                                                        Text(
                                                            text = if (m != null) "$owner · ${formatSwarmMemberStatusLabel(m.status)}" else owner,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            color = palette.secondaryText,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (snap.overview == null && allAttention.isEmpty()) {
                                item(key = "ov-plain") {
                                    Text(
                                        text = if (snap.narratorState == "absent") {
                                            "总览计划尚未生成，可切至「成员」或「公告板」查看实时进度。"
                                        } else {
                                            "Narrator 总览尚未生成（状态：${snap.narratorState}），可切至「成员」或「公告板」查看实时进度。"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                    }

                    "members" -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(snap.members, key = { it.name }) { member ->
                                val statusColor = when (member.status) {
                                    "working" -> palette.success
                                    "stuck", "quota" -> palette.warning
                                    "error" -> palette.danger
                                    else -> palette.mutedText
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                        .clickable(enabled = member.conversationId.isNotBlank()) {
                                            onOpenMemberTranscript(member)
                                        }
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                                            Text(
                                                text = member.name,
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                            )
                                            Text(
                                                text = member.role,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = palette.mutedText,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.well)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (member.unreadCount > 0) {
                                                Text(
                                                    text = "${member.unreadCount} 未读",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                                    color = palette.accent,
                                                )
                                            }
                                            Text(
                                                text = formatSwarmMemberStatusLabel(member.status),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                color = statusColor,
                                            )
                                        }
                                    }
                                    val assignedTask = member.task?.takeIf { it.isNotBlank() }
                                        ?: snap.plan?.tasks?.get(member.name)?.takeIf { it.isNotBlank() }
                                    if (!assignedTask.isNullOrBlank()) {
                                        Text(
                                            text = assignedTask,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.secondaryText,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val detail = member.lastError ?: member.activity ?: member.model
                                    if (!detail.isNullOrBlank() && detail != assignedTask) {
                                        Text(
                                            text = detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                member.lastError != null -> palette.danger
                                                member.activity != null -> palette.accent
                                                else -> palette.mutedText
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (!member.model.isNullOrBlank() && detail != member.model) {
                                        Text(
                                            text = "${member.model} · 已读 #${member.lastReadSeq}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontFamily = LocalCodeFontFamily.current,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(snap.posts.asReversed(), key = { it.seq }) { post ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = post.agent,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        Text(
                                            text = "#${post.seq}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = LocalCodeFontFamily.current,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = palette.mutedText,
                                        )
                                    }
                                    if (post.mentions.isNotEmpty()) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            post.mentions.forEach { m ->
                                                Text(
                                                    text = "@$m",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = palette.accent,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(palette.accentSoft)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)
                                    Text(
                                        text = post.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.secondaryText,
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
