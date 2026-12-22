package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgentUpdateInfo
import dev.keycode.app.data.AgentUpdatesOverview
import dev.keycode.app.data.ApiException
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.PiPackagesOverview
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

internal fun formatAgentInstallSourceLabel(source: String): String =
    when (source.lowercase()) {
        "native" -> "原生 CLI"
        "managed" -> "托管安装"
        "npm" -> "npm 全局"
        "pnpm" -> "pnpm 全局"
        "custom" -> "自定义路径"
        "missing" -> "未安装"
        else -> source
    }

internal fun formatAgentVersionSummary(agent: AgentUpdateInfo): String {
    if (!agent.installed) {
        return agent.latestVersion?.let { "未安装 · 最新 v$it" } ?: "宿主机未安装"
    }
    val cur = agent.currentVersion?.let { "v$it" } ?: agent.rawVersion ?: "版本未知"
    return when {
        agent.updateAvailable && !agent.latestVersion.isNullOrBlank() ->
            "$cur → v${agent.latestVersion}"
        !agent.latestVersion.isNullOrBlank() ->
            "$cur · 已是最新"
        agent.updateCheckMode == "self_updater" ->
            "$cur · 支持 CLI 自更新"
        !agent.checkError.isNullOrBlank() ->
            "$cur · 查版受限"
        else -> cur
    }
}

internal fun isEligibleForBatchAgentUpdate(agent: AgentUpdateInfo): Boolean =
    agent.installed &&
        agent.canUpdate &&
        (agent.updateAvailable || (agent.updateCheckMode == "self_updater" && agent.latestVersion.isNullOrBlank()))

internal fun resolveAgentActionLabel(agent: AgentUpdateInfo): String =
    when {
        !agent.installed && agent.canInstall -> "一键安装"
        !agent.installed -> "手动安装"
        agent.updateAvailable -> "立即更新"
        agent.updateCheckMode == "self_updater" && agent.latestVersion.isNullOrBlank() -> "检查并升级"
        agent.canUpdate -> "重新安装最新"
        else -> "暂不可用"
    }

internal fun summarizeAgentUpdatesHeader(overview: AgentUpdatesOverview?): String {
    if (overview == null) return "支持检查并一键升级 agy / pi / claude / codex"
    val total = overview.agents.size
    val installed = overview.installedCount
    val updatable = overview.updatableCount
    return buildString {
        append("已安装 $installed/$total")
        if (updatable > 0) {
            append(" · $updatable 个可更新")
        } else if (installed > 0) {
            append(" · 均为最新或支持自更新")
        }
    }
}

internal fun formatAgentDurationLabel(durationMs: Long): String =
    when {
        durationMs < 1_000L -> "${durationMs.coerceAtLeast(0L)}ms"
        durationMs < 60_000L -> String.format(java.util.Locale.US, "%.1fs", durationMs / 1000.0)
        else -> "${durationMs / 60_000L}m ${(durationMs % 60_000L) / 1000L}s"
    }

@Composable
fun AgentUpdateManagerCard(
    store: KeyCodeStore,
    isConnected: Boolean,
    modifier: Modifier = Modifier,
    autoLoad: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var overview by remember { mutableStateOf<AgentUpdatesOverview?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var updatingDrivers by remember { mutableStateOf(setOf<String>()) }
    var updatingAll by remember { mutableStateOf(false) }
    var pendingForceConfirm by remember { mutableStateOf<Pair<AgentUpdateInfo?, Int>?>(null) }

    var piPackagesOverview by remember { mutableStateOf<PiPackagesOverview?>(null) }
    var piPackagesLoading by remember { mutableStateOf(false) }
    var piPackagesError by remember { mutableStateOf<String?>(null) }

    fun loadPiPackages(refresh: Boolean) {
        if (piPackagesLoading) return
        val creds = store.currentCreds() ?: return
        piPackagesLoading = true
        piPackagesError = null
        scope.launch {
            runCatching { store.api.fetchPiPackages(creds, refresh = refresh) }
                .onSuccess {
                    piPackagesOverview = it
                    piPackagesError = null
                }.onFailure { err ->
                    piPackagesError = err.message ?: "获取 Pi 插件列表失败"
                }
            piPackagesLoading = false
        }
    }

    fun loadUpdates(refresh: Boolean) {
        if (loading) return
        val creds = store.currentCreds() ?: run {
            error = "尚未连接宿主机"
            return
        }
        loading = true
        error = null
        piPackagesLoading = true
        piPackagesError = null
        scope.launch {
            val updatesDeferred = async { runCatching { store.api.fetchAgentUpdates(creds, refresh = refresh) } }
            val piPkgsDeferred = async { runCatching { store.api.fetchPiPackages(creds, refresh = refresh) } }
            updatesDeferred.await()
                .onSuccess {
                    overview = it
                    error = null
                }.onFailure { err ->
                    error = err.message ?: "检查 Agent 更新失败"
                }
            piPkgsDeferred.await()
                .onSuccess {
                    piPackagesOverview = it
                    piPackagesError = null
                }.onFailure { err ->
                    piPackagesError = err.message ?: "检查 Pi 插件失败"
                }
            loading = false
            piPackagesLoading = false
        }
    }

    fun executeSingleUpdate(agent: AgentUpdateInfo, force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (agent.driver in updatingDrivers || updatingAll) return
        updatingDrivers = updatingDrivers + agent.driver
        scope.launch {
            runCatching { store.api.applyAgentUpdate(creds, agent.driver, force = force) }
                .onSuccess { resp ->
                    overview = overview?.let { cur ->
                        val nextAgents = cur.agents.map { item ->
                            if (item.driver == resp.agent.driver) resp.agent else item
                        }
                        cur.copy(
                            installedCount = nextAgents.count { it.installed },
                            updatableCount = nextAgents.count { it.updateAvailable },
                            agents = nextAgents,
                        )
                    }
                    store.refreshChannels()
                    Toast.makeText(context, resp.result.message, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    if (err is ApiException && err.code == 409 && !force && err.message.contains("活跃会话")) {
                        pendingForceConfirm = agent to agent.activeRunningThreads.coerceAtLeast(1)
                    } else {
                        Toast.makeText(context, err.message ?: "更新失败", Toast.LENGTH_LONG).show()
                    }
                }
            updatingDrivers = updatingDrivers - agent.driver
        }
    }

    fun executeUpdateAll(force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (updatingAll || updatingDrivers.isNotEmpty()) return
        updatingAll = true
        scope.launch {
            runCatching { store.api.applyAllAgentUpdates(creds, force = force) }
                .onSuccess { resp ->
                    overview = resp.overview
                    store.refreshChannels()
                    val okCount = resp.results.count { it.ok }
                    val changedCount = resp.results.count { it.ok && it.updated }
                    val msg = when {
                        resp.results.isEmpty() -> "当前没有需要更新的 Agent"
                        changedCount > 0 -> "已完成批量更新：$changedCount 个已升级（共执行 ${resp.results.size} 项）"
                        okCount == resp.results.size -> "检查完毕，${resp.results.size} 个引擎均已是最新"
                        else -> "批量更新完成：成功 $okCount/${resp.results.size}，请展开查看日志"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "批量更新失败", Toast.LENGTH_LONG).show()
                }
            updatingAll = false
        }
    }

    LaunchedEffect(isConnected, autoLoad) {
        if (autoLoad && isConnected && overview == null && !loading) {
            loadUpdates(refresh = false)
        }
    }

    val eligibleBatchAgents = remember(overview) {
        overview?.agents?.filter(::isEligibleForBatchAgentUpdate).orEmpty()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(0.75.dp, palette.separator, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部标题与操作栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Agent 引擎更新管理",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Text(
                    text = summarizeAgentUpdatesHeader(overview),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loading || updatingAll) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = palette.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 操作按钮行：检查更新 + 一键全部更新
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                enabled = isConnected && !loading && !updatingAll,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    loadUpdates(refresh = true)
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (loading) "检查中…" else "检查更新",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }

            if (eligibleBatchAgents.isNotEmpty()) {
                Button(
                    enabled = isConnected && !loading && !updatingAll && updatingDrivers.isEmpty(),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val runningTotal = eligibleBatchAgents.sumOf { it.activeRunningThreads }
                        if (runningTotal > 0) {
                            pendingForceConfirm = null to runningTotal
                        } else {
                            executeUpdateAll(force = false)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (updatingAll) "批量更新中…" else "一键更新全部",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        if (!error.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.danger.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = palette.danger,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = error!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val agents = overview?.agents.orEmpty()
        if (agents.isEmpty() && !loading && error == null) {
            Text(
                text = if (isConnected) "点击「检查更新」检测宿主机 4 大 Agent CLI 版本状态。" else "请先连接宿主机后再管理 Agent 更新。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                agents.forEach { agent ->
                    AgentUpdateRowItem(
                        agent = agent,
                        isUpdating = updatingAll || agent.updating || agent.driver in updatingDrivers,
                        enabled = isConnected && !updatingAll && updatingDrivers.isEmpty(),
                        dark = dark,
                        onActionClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (agent.activeRunningThreads > 0) {
                                pendingForceConfirm = agent to agent.activeRunningThreads
                            } else {
                                executeSingleUpdate(agent, force = false)
                            }
                        },
                        onCopyText = { label, value ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(label, value))
                            Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }

        if (piPackagesOverview != null || agents.any { it.driver == "pi" && it.installed }) {
            PiPackagesSection(
                store = store,
                overview = piPackagesOverview,
                loading = piPackagesLoading,
                error = piPackagesError,
                onRefresh = { loadPiPackages(refresh = it) },
                onOverviewChanged = { piPackagesOverview = it },
                title = "Pi 插件与扩展更新",
            )
        }
    }

    pendingForceConfirm?.let { (targetAgent, runningCount) ->
        AlertDialog(
            onDismissRequest = { pendingForceConfirm = null },
            title = { Text("检测到活跃会话正在运行") },
            text = {
                val scopeLabel = targetAgent?.name ?: "待更新的 Agent 引擎"
                Text(
                    "$scopeLabel 当前有 $runningCount 个会话正在运行或等待交互。" +
                        "继续升级不会强制杀死运行中任务，但建议等当前回合结束；升级完成后会自动回收空闲常驻进程并在新会话生效。确定要立即执行吗？",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingForceConfirm = null
                        if (targetAgent != null) {
                            executeSingleUpdate(targetAgent, force = true)
                        } else {
                            executeUpdateAll(force = true)
                        }
                    },
                ) {
                    Text("确认强制更新")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingForceConfirm = null }) {
                    Text("先等等")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentUpdateRowItem(
    agent: AgentUpdateInfo,
    isUpdating: Boolean,
    enabled: Boolean,
    dark: Boolean,
    onActionClick: () -> Unit,
    onCopyText: (label: String, value: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    var expanded by remember(agent.driver) { mutableStateOf(false) }

    val statusColor = when {
        !agent.installed -> palette.mutedText
        agent.updateAvailable -> palette.accent
        !agent.latestVersion.isNullOrBlank() -> palette.success
        agent.updateCheckMode == "self_updater" -> palette.warning
        !agent.checkError.isNullOrBlank() -> palette.warning
        else -> palette.success
    }
    val statusBadge = when {
        !agent.installed -> "未安装"
        agent.updateAvailable -> "有新版"
        !agent.latestVersion.isNullOrBlank() -> "最新"
        agent.updateCheckMode == "self_updater" -> "自更新"
        !agent.checkError.isNullOrBlank() -> "查版失败"
        else -> "最新"
    }
    val canTrigger = (agent.installed && agent.canUpdate) || (!agent.installed && agent.canInstall)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.82f))
            .border(
                width = if (agent.updateAvailable) 1.dp else 0.75.dp,
                color = if (agent.updateAvailable) palette.accent.copy(alpha = 0.48f) else palette.separator,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable { expanded = !expanded }
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            ProviderBrandBadge(
                provider = agent.driver,
                engine = agent.driver,
                containerSize = 32.dp,
                iconSize = 18.dp,
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = agent.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            text = statusBadge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            ),
                            color = statusColor,
                        )
                    }
                }

                Text(
                    text = formatAgentVersionSummary(agent),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                    color = if (agent.updateAvailable) palette.accent else palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isUpdating) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "执行中",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                    )
                }
            } else if (canTrigger) {
                val emphasize = agent.updateAvailable || !agent.installed
                if (emphasize) {
                    Button(
                        enabled = enabled,
                        onClick = onActionClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text(
                            text = resolveAgentActionLabel(agent),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                } else {
                    OutlinedButton(
                        enabled = enabled,
                        onClick = onActionClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text(
                            text = resolveAgentActionLabel(agent),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 附加元信息标签（安装来源、运行中会话警告、详情切换）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.card)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = formatAgentInstallSourceLabel(agent.installSource),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.mutedText,
                )
            }

            if (agent.activeRunningThreads > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.warning.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = palette.warning,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = "${agent.activeRunningThreads} 个会话运行中",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = palette.warning,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.card)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (expanded) "收起详情" else "命令与日志",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = palette.accent,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        // 最近一次执行结果横幅
        agent.lastResult?.let { res ->
            val resColor = if (res.ok) palette.success else palette.danger
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(resColor.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (res.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = resColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "${res.message} · ${formatAgentDurationLabel(res.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = resColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 折叠详情：路径、更新命令、执行输出与 Changelog 预览
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.6f), thickness = 0.5.dp)

                if (!agent.binPath.isNullOrBlank()) {
                    Text(
                        text = "二进制路径：${agent.binPath}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.secondaryText,
                    )
                }

                if (!agent.checkError.isNullOrBlank()) {
                    Text(
                        text = agent.checkError,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning,
                    )
                }

                // 执行命令框（一键复制）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.codeBackground)
                        .clickable { onCopyText("更新命令", agent.updateCommand) }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = agent.updateCommand,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.codeText,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制命令",
                        tint = palette.mutedText,
                        modifier = Modifier.size(14.dp),
                    )
                }

                // 最近执行日志
                val lastOut = agent.lastResult?.output?.takeIf { it.isNotBlank() }
                if (lastOut != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "最近执行输出",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.mutedText,
                            )
                            Text(
                                text = "复制日志",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier = Modifier.clickable { onCopyText("更新日志", lastOut) },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.codeBackground)
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = lastOut,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = codeFont,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                ),
                                color = palette.codeText,
                                maxLines = 18,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 变更日志预览（如 agy changelog）
                if (!agent.changelogPreview.isNullOrBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "最近版本变更日志",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.separator, RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = agent.changelogPreview,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                ),
                                color = palette.secondaryText,
                                maxLines = 14,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 供主机与隧道页「应用与守护进程更新」卡片快速唤起的 Agent 更新管理弹窗。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentUpdateManagerSheet(
    store: KeyCodeStore,
    isConnected: Boolean,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "宿主机 Agent 更新管理",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.mutedText,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AgentUpdateManagerCard(
                    store = store,
                    isConnected = isConnected,
                    autoLoad = true,
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
