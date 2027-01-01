package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.HandoffProjectMatchCandidateDto
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.RemoteHostSnapshot
import dev.keycode.app.data.ThreadHandoffBundleDto
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThreadHandoffSheet(
    store: KeyCodeStore,
    thread: ThreadSummary,
    onDismiss: () -> Unit,
    onOpenHostFleet: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    data class HandoffHostsSlice(
        val activeHost: ConnectionCredentials?,
        val savedHosts: List<ConnectionCredentials>,
        val peerSnapshots: Map<String, RemoteHostSnapshot>,
    )

    val hostsFlow = remember(store) {
        store.state
            .map { s ->
                HandoffHostsSlice(
                    activeHost = s.preferences.credentials,
                    savedHosts = s.preferences.savedHosts,
                    peerSnapshots = s.peerHostSnapshots,
                )
            }
            .distinctUntilChanged()
    }
    val initialSlice = remember(store) {
        val s = store.state.value
        HandoffHostsSlice(
            activeHost = s.preferences.credentials,
            savedHosts = s.preferences.savedHosts,
            peerSnapshots = s.peerHostSnapshots,
        )
    }
    val hostsSlice by hostsFlow.collectAsState(initial = initialSlice)

    val otherHosts = remember(hostsSlice.savedHosts, hostsSlice.activeHost) {
        hostsSlice.savedHosts.filter { it.environmentId != hostsSlice.activeHost?.environmentId }
    }

    var selectedHostId by remember(otherHosts) {
        mutableStateOf(
            otherHosts.firstOrNull { hostsSlice.peerSnapshots[it.environmentId]?.online == true }?.environmentId
                ?: otherHosts.firstOrNull()?.environmentId
                ?: "",
        )
    }
    val targetHost = otherHosts.find { it.environmentId == selectedHostId }
    val targetPeerSnap = targetHost?.let { hostsSlice.peerSnapshots[it.environmentId] }

    var previewBundle by remember(thread.id) { mutableStateOf<ThreadHandoffBundleDto?>(null) }
    var loadingPreview by remember(thread.id) { mutableStateOf(false) }
    var previewError by remember(thread.id) { mutableStateOf<String?>(null) }

    var candidates by remember { mutableStateOf<List<HandoffProjectMatchCandidateDto>>(emptyList()) }
    var matchingProjects by remember { mutableStateOf(false) }
    var selectedProjectId by remember { mutableStateOf<String?>(null) }
    var workspaceMode by remember(thread.id) { mutableStateOf("new_worktree") }
    var archiveSource by remember(thread.id) { mutableStateOf(false) }

    var busyPhase by remember { mutableStateOf<String?>(null) }
    var submitError by remember { mutableStateOf<String?>(null) }

    // 预扫描原宿主机代码与会话摘要（100% 只读）
    LaunchedEffect(thread.id, otherHosts.size) {
        if (otherHosts.isEmpty()) return@LaunchedEffect
        val src = hostsSlice.activeHost ?: return@LaunchedEffect
        loadingPreview = true
        previewError = null
        runCatching {
            store.api.exportThreadHandoff(src, thread.id, includeGit = true, includeUncommitted = true)
        }.onSuccess { bundle ->
            previewBundle = bundle
            if (!bundle.git.isRepo) {
                workspaceMode = "context_only"
            }
        }.onFailure { err ->
            previewError = err.message ?: "打包原宿主机快照失败"
        }
        loadingPreview = false
    }

    // 根据远端 Git 指纹自动匹配目标宿主机同源仓库
    LaunchedEffect(targetHost?.environmentId, previewBundle?.git?.repoFingerprint) {
        val target = targetHost
        if (target == null) {
            candidates = emptyList()
            selectedProjectId = null
            return@LaunchedEffect
        }
        matchingProjects = true
        val matched = runCatching {
            store.api.matchHandoffProjects(
                creds = target,
                remoteOriginUrl = previewBundle?.git?.remoteOriginUrl,
                repoFingerprint = previewBundle?.git?.repoFingerprint,
                projectName = previewBundle?.source?.projectName ?: thread.projectName,
            )
        }.getOrElse {
            targetPeerSnap?.projects.orEmpty().map { p ->
                val nameHit = !thread.projectName.isNullOrBlank() &&
                    p.name.equals(thread.projectName, ignoreCase = true)
                HandoffProjectMatchCandidateDto(
                    projectId = p.id,
                    name = p.name,
                    rootPath = p.rootPath,
                    isGitRepo = true,
                    matchKind = if (nameHit) "name_match" else "available",
                    recommended = nameHit,
                )
            }
        }
        candidates = matched
        selectedProjectId = matched.firstOrNull { it.recommended }?.projectId ?: matched.firstOrNull()?.projectId
        matchingProjects = false
    }

    val selectedCandidate = candidates.find { it.projectId == selectedProjectId }
    val canTransferGit = (previewBundle?.git?.isRepo != false) && (selectedCandidate?.isGitRepo != false)

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 260.dp, max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "跨宿主机移交 · Linked Environments",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "无需 Git Push，打包未推送提交、未提交改动、待办与上下文直达目标主机",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
            }

            if (otherHosts.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard(glassCornerRadius = 16.dp)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "还没有第二台宿主机",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "先在多宿主机集群中添加另一台电脑或云端 GPU 节点，即可一键无缝移交当前代码与会话进度。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenHostFleet()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("去添加宿主机")
                    }
                }
            } else {
                // 源会话快照摘要
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard(glassCornerRadius = 14.dp)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = thread.title.ifBlank { "未命名会话" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (loadingPreview) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                            )
                        }
                    }

                    previewError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = palette.danger)
                    }

                    previewBundle?.let { b ->
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HandoffMetaChip("${b.messages.size} 条消息", palette.secondaryText, palette.well)
                            if (b.todos.isNotEmpty()) {
                                HandoffMetaChip("${b.todos.size} 条待办", palette.secondaryText, palette.well)
                            }
                            if (b.git.isRepo) {
                                b.git.branch?.let { br ->
                                    HandoffMetaChip(br, palette.accent, palette.accentSoft, mono = true)
                                }
                                if (b.git.aheadCommitsCount > 0) {
                                    HandoffMetaChip("+${b.git.aheadCommitsCount} 未推送提交", palette.accent, palette.accentSoft)
                                }
                                if (b.git.dirtyFilesCount > 0 || b.git.untrackedFilesCount > 0) {
                                    HandoffMetaChip(
                                        "${b.git.dirtyFilesCount} 处修改 · ${b.git.untrackedFilesCount} 新文件",
                                        palette.warning,
                                        palette.warning.copy(alpha = 0.14f),
                                    )
                                } else if (b.git.aheadCommitsCount == 0) {
                                    HandoffMetaChip("工作树干净", palette.success, palette.success.copy(alpha = 0.14f))
                                }
                            } else {
                                HandoffMetaChip("非 Git 目录", palette.mutedText, palette.well)
                            }
                        }
                    }
                }

                // 1. 选择目标宿主机
                Text(
                    text = "1. 目标宿主机",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.secondaryText,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    otherHosts.forEach { host ->
                        val snap = hostsSlice.peerSnapshots[host.environmentId]
                        val selected = host.environmentId == selectedHostId
                        val badgeCol = resolveHostBadgeColor(host.badgeColorHex, palette.accent)
                        val isOnline = snap?.online == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .apsisSheetCard(
                                    glassCornerRadius = 12.dp,
                                    accentBorder = if (selected) badgeCol else null,
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedHostId = host.environmentId
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (isOnline) badgeCol else palette.mutedText.copy(alpha = 0.4f)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hostDisplayName(host),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isOnline) {
                                        "${snap?.projects?.size ?: 0} 个工作区" +
                                            (snap?.latencyMs?.let { " · ${it}ms" } ?: "")
                                    } else {
                                        "等待连通 · ${host.baseUrl}"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = if (isOnline) "在线" else "离线",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isOnline) palette.success else palette.danger,
                            )
                        }
                    }
                }

                // 2. 自动匹配的目标项目
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "2. 目标项目工作区",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.secondaryText,
                    )
                    if (matchingProjects) {
                        Text("匹配同源仓库中…", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                    } else if (selectedCandidate?.matchKind == "remote_exact") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = palette.success,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                "同源 Git 仓库已匹配",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.success,
                            )
                        }
                    }
                }

                if (candidates.isEmpty()) {
                    Text(
                        text = "将使用目标宿主机默认目录",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        candidates.take(5).forEach { cand ->
                            val selected = cand.projectId == selectedProjectId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) palette.accentSoft else palette.card)
                                    .border(
                                        0.8.dp,
                                        if (selected) palette.accent.copy(alpha = 0.5f) else palette.hairline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { selectedProjectId = cand.projectId }
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cand.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = cand.rootPath,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (cand.matchKind == "remote_exact") {
                                    HandoffMetaChip("同源仓库", palette.success, palette.success.copy(alpha = 0.14f))
                                } else if (cand.matchKind == "name_match") {
                                    HandoffMetaChip("同名", palette.accent, palette.accentSoft)
                                }
                            }
                        }
                    }
                }

                // 3. 移交方式
                Text(
                    text = "3. 代码与工作区方式",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.secondaryText,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = listOf(
                        Triple("new_worktree", "隔离 Worktree", !canTransferGit),
                        Triple("context_only", "仅上下文", false),
                        Triple("root", "根目录", !canTransferGit),
                    )
                    modes.forEach { (id, label, disabled) ->
                        val active = workspaceMode == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        disabled -> palette.well.copy(alpha = 0.5f)
                                        active -> palette.accentSoft
                                        else -> palette.card
                                    },
                                )
                                .border(
                                    0.8.dp,
                                    if (active && !disabled) palette.accent.copy(alpha = 0.55f) else palette.hairline,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(enabled = !disabled) { workspaceMode = id }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (id == "new_worktree") {
                                    Icon(
                                        Icons.Rounded.AccountTree,
                                        contentDescription = null,
                                        tint = if (active && !disabled) palette.accent else palette.mutedText,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = when {
                                        disabled -> palette.mutedText.copy(alpha = 0.45f)
                                        active -> palette.accent
                                        else -> palette.foreground
                                    },
                                )
                            }
                        }
                    }
                }

                // 归档原机旧会话选项
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .clickable { archiveSource = !archiveSource }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "移交后自动归档原宿主机旧会话",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.foreground,
                    )
                    Switch(checked = archiveSource, onCheckedChange = { archiveSource = it })
                }

                submitError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.danger.copy(alpha = 0.1f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = {
                        val dest = targetHost ?: return@Button
                        submitError = null
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scope.launch {
                            val res = store.handoffThreadToHost(
                                threadId = thread.id,
                                targetHost = dest,
                                targetProjectId = selectedProjectId,
                                workspaceMode = if (canTransferGit) workspaceMode else "context_only",
                                archiveSource = archiveSource,
                                onPhaseChanged = { busyPhase = it },
                            )
                            busyPhase = null
                            res.onSuccess { imported ->
                                val summary = buildList {
                                    add("已移交至 ${hostDisplayName(dest)}")
                                    if (imported.worktreeCreated) add("已建隔离 Worktree")
                                    if (imported.gitReport.commitsFetched) add("同步未推送提交")
                                    if (imported.gitReport.patchApplied) add("已还原未提交改动")
                                    add("${imported.importedMessages} 条消息")
                                }.joinToString(" · ")
                                Toast.makeText(context, summary, Toast.LENGTH_LONG).show()
                                onDismiss()
                            }.onFailure { err ->
                                submitError = err.message ?: "跨机移交失败，请检查目标宿主机连接"
                            }
                        }
                    },
                    enabled = busyPhase == null && targetHost != null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                ) {
                    if (busyPhase != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = palette.canvas,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            if (busyPhase == "exporting") "正在打包代码与会话快照…" else "正在目标宿主机还原工作区…",
                        )
                    } else {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = targetHost?.let { "移交至 ${hostDisplayName(it)}" } ?: "开始跨机移交",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HandoffMetaChip(
    text: String,
    fg: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
    mono: Boolean = false,
) {
    val codeFont = LocalCodeFontFamily.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            fontFamily = if (mono) codeFont else MaterialTheme.typography.labelSmall.fontFamily,
            fontWeight = FontWeight.Medium,
        ),
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.5.dp),
    )
}
