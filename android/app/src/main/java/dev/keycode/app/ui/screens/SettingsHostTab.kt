package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.DatabaseCompactionResultDto
import dev.keycode.app.data.DatabaseStatsResponse
import dev.keycode.app.data.DeviceJoinRequestDto
import dev.keycode.app.data.DeviceRecordDto
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.EditorialNavigationRow
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.TsnetTunnelCard
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.formatBytesCompact
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun HostRootScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onOpenUsage: (() -> Unit)? = null,
    onOpenUpdates: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val isConnected = state.connectionState == ConnectionState.CONNECTED
    val subtitle = buildString {
        append(state.hostname.ifBlank { state.preferences.credentials?.hostname ?: "开发主机" })
        if (isConnected && state.latencyMs != null) {
            append(" · ${state.latencyMs}ms")
        } else if (!isConnected) {
            append(" · 未连接")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette),
    ) {
        KeyCodeHeader(
            title = "主机与隧道",
            subtitle = subtitle,
            scrolled = scrollState.canScrollBackward,
            onBack = onBack,
        )
        ReconnectionBanner(
            connectionState = state.connectionState,
            connectionError = state.connectionError,
            onRetry = { scope.launch { store.refreshBootstrap() } },
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            HostTabContainer(
                state = state,
                store = store,
                onOpenThread = onOpenThread,
                onOpenUsage = onOpenUsage,
                onOpenUpdates = onOpenUpdates,
                scrollState = scrollState,
            )
        }
    }
}

@Composable
internal fun HostTabContainer(
    state: dev.keycode.app.data.KeyCodeUiState,
    store: KeyCodeStore,
    onOpenThread: ((String) -> Unit)? = null,
    onOpenUsage: (() -> Unit)? = null,
    onOpenUpdates: (() -> Unit)? = null,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    val scope = rememberCoroutineScope()
    var showUsageSheet by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }

    HostTab(
        state = state,
        store = store,
        onOpenUsage = {
            if (onOpenUsage != null) onOpenUsage() else showUsageSheet = true
        },
        onOpenUpdates = onOpenUpdates,
        onDisconnectClick = { showDisconnectDialog = true },
        scrollState = scrollState,
    )

    if (showUsageSheet) {
        UsageQuerySheet(
            threads = state.threads,
            archivedThreads = state.archivedThreads,
            activeContextStats = state.activeThreadDetail?.contextStats,
            hostname = state.hostname.ifBlank { state.preferences.credentials?.hostname.orEmpty().ifBlank { "开发主机" } },
            latencyMs = state.latencyMs,
            onOpenThread = { tid ->
                showUsageSheet = false
                onOpenThread?.invoke(tid)
            },
            onRefresh = {
                scope.launch {
                    store.refreshUsageStats(days = state.usageDays, usageScope = state.usageScope, forceSync = true)
                    store.refreshBootstrap()
                }
            },
            onSelectDays = { days -> store.fetchUsageStats(days) },
            usageStats = state.usageStats,
            agyAccounts = state.agyAccounts,
            agyQuotaRefreshingAll = state.agyQuotaRefreshingAll,
            agyQuotaRefreshingIds = state.agyQuotaRefreshingIds,
            onLoadAgyQuotas = { scope.launch { store.loadAgyQuotas(force = false) } },
            onRefreshAgyQuotasAll = { scope.launch { store.loadAgyQuotas(force = true) } },
            onRefreshAgyQuotaAccount = { accountId ->
                scope.launch { store.loadAgyQuotas(accountId = accountId, force = true) }
            },
            onDismiss = { showUsageSheet = false },
        )
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text("断开并清除配对？") },
            text = { Text("清除后将退出当前工作区并返回配对页，下次连接需重新扫码或输入配对码。") },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        scope.launch { store.disconnect() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认断开")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
internal fun HostTab(
    state: dev.keycode.app.data.KeyCodeUiState,
    store: KeyCodeStore,
    onOpenUsage: () -> Unit,
    onOpenUpdates: (() -> Unit)? = null,
    onDisconnectClick: () -> Unit,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    val palette = LocalKeyCodePalette.current
    val listItemColors = editorialListItemColors()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val creds = state.preferences.credentials
    val latency = state.latencyMs
    val isConnected = state.connectionState == ConnectionState.CONNECTED
    val status = state.hostStatus
    val dotColor = when {
        !isConnected -> palette.danger
        latency == null -> palette.mutedText
        latency < 80L -> palette.success
        latency < 250L -> palette.warning
        else -> palette.danger
    }

    var showAddHostDialog by remember { mutableStateOf(false) }
    var trustedDevices by remember(creds?.environmentId) { mutableStateOf<List<DeviceRecordDto>>(emptyList()) }
    var currentDeviceId by remember(creds?.environmentId) { mutableStateOf<String?>(null) }
    var hostPendingJoins by remember(creds?.environmentId) { mutableStateOf<List<DeviceJoinRequestDto>>(emptyList()) }
    var devicesRefreshTick by remember { mutableIntStateOf(0) }
    var deviceActionBusyId by remember { mutableStateOf<String?>(null) }
    var revokingDevice by remember { mutableStateOf<DeviceRecordDto?>(null) }

    var dbStats by remember(creds?.environmentId) { mutableStateOf<DatabaseStatsResponse?>(null) }
    var dbStatsUnavailable by remember(creds?.environmentId) { mutableStateOf(false) }
    var dbRefreshTick by remember { mutableIntStateOf(0) }
    var dbRetentionIndex by remember { mutableIntStateOf(0) } // 0=7天, 1=30天, 2=立即清空(0天)
    var dbCompactingMode by remember { mutableStateOf<String?>(null) } // "incremental" | "vacuum" | "fts"
    var showVacuumConfirmDialog by remember { mutableStateOf(false) }
    var lastDbCompactBeforeBytes by remember { mutableStateOf<Long?>(null) }
    var lastDbCompactAfterBytes by remember { mutableStateOf<Long?>(null) }
    var lastDbCompactResult by remember { mutableStateOf<DatabaseCompactionResultDto?>(null) }

    val dbRetentionDays = when (dbRetentionIndex) {
        1 -> 30
        2 -> 0
        else -> 7
    }

    LaunchedEffect(creds?.baseUrl, creds?.accessToken, state.pendingJoinRequests.size, devicesRefreshTick) {
        val activeCreds = creds ?: return@LaunchedEffect
        runCatching { store.api.listDevices(activeCreds) }
            .onSuccess { res ->
                currentDeviceId = res.currentDeviceId
                trustedDevices = res.devices
                hostPendingJoins = res.pendingRequests
            }
    }

    LaunchedEffect(creds?.baseUrl, creds?.accessToken, dbRefreshTick) {
        val activeCreds = creds ?: return@LaunchedEffect
        runCatching { store.api.getDatabaseStats(activeCreds) }
            .onSuccess { res ->
                dbStats = res
                dbStatsUnavailable = false
            }
            .onFailure {
                dbStats = null
                dbStatsUnavailable = true
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Section 1: 当前活跃主机状态与操作
        SectionCard("当前活跃主机") {
            ListItem(
                colors = listItemColors,
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusDot(dotColor)
                        Text(
                            text = creds?.hostname?.let { it.ifBlank { "开发主机" } } ?: "未配对",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        if (isConnected && latency != null) {
                            Text(
                                text = "${latency}ms",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = dotColor,
                            )
                        }
                    }
                },
                supportingContent = {
                    Text(
                        text = creds?.baseUrl ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                },
                trailingContent = {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            store.triggerManualPing()
                            Toast.makeText(context, "正在测试 RTT 延迟…", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.cardAlt),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("测速", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                    }
                },
            )

            EditorialHairline(startIndent = 16.dp)

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("用量查询仪表盘") },
                supportingContent = {
                    Text(
                        text = "查看 Token 消耗、缓存命中与会话排行",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Analytics, contentDescription = null, tint = palette.accent) },
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.mutedText) },
                modifier = Modifier.clickable(onClick = onOpenUsage),
            )
        }

        // Section 1.5: 内置 Tailscale 隧道控制
        SectionCard("网络隧道") {
            TsnetTunnelCard(
                store = store,
                tsnetStatus = state.tsnetStatus,
                enabled = state.preferences.tsnetEnabled,
                savedAuthKey = state.preferences.tsnetAuthKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        // Section 2: 主机系统硬件规格与监控
        if (status != null) {
            SectionCard("主机硬件与系统监控") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HostSpecRow("系统内核", "${status.platform} · ${status.release} (${status.arch})")
                    HostSpecRow("CPU 处理器", "${status.cpuCount} 核心 · ${status.cpuModel}")
                    val usedMb = status.memory.usedBytes / (1024 * 1024)
                    val totalMb = status.memory.totalBytes / (1024 * 1024)
                    val memPercent = if (totalMb > 0) (usedMb * 100 / totalMb).toInt() else 0
                    HostSpecRow("系统物理内存", "${usedMb / 1024}GB / ${totalMb / 1024}GB ($memPercent%)")
                    val rssMb = status.memory.processRssBytes / (1024 * 1024)
                    HostSpecRow("守护进程占用", "Node ${status.nodeVersion} · ${rssMb}MB RSS")
                    val sysHours = status.systemUptimeSeconds / 3600
                    val daemonHours = status.daemonUptimeSeconds / 3600
                    HostSpecRow("运行时长", "系统已运行 ${sysHours}小时 · 守护进程已运行 ${daemonHours}小时")
                    HostSpecRow("会话与项目数", "${status.threadsCount} 个活跃会话 · ${status.projectsCount} 个项目")

                    if (status.advertiseUrls.isNotEmpty()) {
                        Text("可用网络访问入口:", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            status.advertiseUrls.take(3).forEach { url ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", url))
                                        Toast.makeText(context, "已复制地址", Toast.LENGTH_SHORT).show()
                                    },
                                    label = { Text(url.removePrefix("https://").removePrefix("http://"), style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 2.2: SQLite 数据库与存储瘦身 (Wave 3)
        if (creds != null) {
            val activeDbStats = dbStats
            val ftsBadgeLabel = activeDbStats?.stats?.let { st ->
                "FTS5 ${st.ftsVersion} · ${if (st.ftsHealthy) "正常" else "需重建"}"
            }
            SectionCard("SQLite 数据库与存储瘦身", trailingLabel = ftsBadgeLabel) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activeDbStats != null) {
                        val s = activeDbStats.stats
                        val totalBytes = activeDbStats.dbFileBytes + activeDbStats.walFileBytes
                        val uncompTotal =
                            s.uncompressedToolCallCount + s.uncompressedThinkingCount + s.uncompressedArtifactVersionCount

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Storage,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (s.ftsHealthy) palette.success.copy(alpha = 0.14f)
                                            else palette.warning.copy(alpha = 0.16f),
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = if (s.ftsHealthy) "FTS5 索引健康" else "FTS5 索引需重建",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (s.ftsHealthy) palette.success else palette.warning,
                                    )
                                }
                            }
                            TextButton(
                                enabled = dbCompactingMode == null,
                                onClick = { dbRefreshTick += 1 },
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("刷新", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        HostSpecRow(
                            "磁盘占用 (DB+WAL)",
                            "${formatBytesCompact(totalBytes)}（主库 ${formatBytesCompact(activeDbStats.dbFileBytes)} · WAL ${formatBytesCompact(activeDbStats.walFileBytes)}）",
                        )
                        HostSpecRow(
                            "消息 / 产物",
                            "${s.messageCount} 条 · ${s.artifactCount} 个（空闲页 ${s.freelistCount}）",
                        )
                        HostSpecRow(
                            "可回收软删产物",
                            "${formatBytesCompact(s.softDeletedArtifactBytes)}（${s.softDeletedArtifactCount} 个 / ${s.softDeletedArtifactVersionCount} 版本）",
                        )
                        HostSpecRow(
                            "待压缩 / 过期配对码",
                            "未压缩 $uncompTotal 项 · 过期 ${s.stalePairingTokenCount} 条",
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "软删产物保留策略",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                            SettingsSegmentedBar(
                                items = listOf("保留 7 天", "保留 30 天", "清空软删"),
                                selectedIndex = dbRetentionIndex,
                                onSelect = { idx ->
                                    if (dbCompactingMode == null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        dbRetentionIndex = idx
                                    }
                                },
                            )
                        }

                        if (!s.ftsHealthy) {
                            OutlinedButton(
                                enabled = dbCompactingMode == null,
                                onClick = {
                                    dbCompactingMode = "fts"
                                    val beforeBytes = totalBytes
                                    scope.launch {
                                        runCatching {
                                            store.api.compactDatabase(
                                                creds = creds,
                                                vacuum = false,
                                                deletedArtifactRetentionDays = dbRetentionDays,
                                                rebuildFts = true,
                                            )
                                        }.onSuccess { out ->
                                            dbStats = DatabaseStatsResponse(
                                                dbFileBytes = out.dbFileBytes,
                                                walFileBytes = out.walFileBytes,
                                                shmFileBytes = out.shmFileBytes,
                                                stats = out.stats,
                                            )
                                            lastDbCompactBeforeBytes = beforeBytes
                                            lastDbCompactAfterBytes = out.dbFileBytes + out.walFileBytes
                                            lastDbCompactResult = out.result
                                            Toast.makeText(context, "FTS5 索引已重建完成", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "重建 FTS5 失败", Toast.LENGTH_LONG).show()
                                        }
                                        dbCompactingMode = null
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (dbCompactingMode == "fts") {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("重建 FTS5 全文索引")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                enabled = dbCompactingMode == null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    dbCompactingMode = "incremental"
                                    val beforeBytes = totalBytes
                                    scope.launch {
                                        runCatching {
                                            store.api.compactDatabase(
                                                creds = creds,
                                                vacuum = false,
                                                deletedArtifactRetentionDays = dbRetentionDays,
                                            )
                                        }.onSuccess { out ->
                                            val afterBytes = out.dbFileBytes + out.walFileBytes
                                            dbStats = DatabaseStatsResponse(
                                                dbFileBytes = out.dbFileBytes,
                                                walFileBytes = out.walFileBytes,
                                                shmFileBytes = out.shmFileBytes,
                                                stats = out.stats,
                                            )
                                            lastDbCompactBeforeBytes = beforeBytes
                                            lastDbCompactAfterBytes = afterBytes
                                            lastDbCompactResult = out.result
                                            val freed = (beforeBytes - afterBytes).coerceAtLeast(0L)
                                            val msg = if (freed > 0L) {
                                                "增量瘦身完成，回收 ${formatBytesCompact(freed)}"
                                            } else {
                                                "增量瘦身与 WAL 截断已完成"
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "增量瘦身失败", Toast.LENGTH_LONG).show()
                                        }
                                        dbCompactingMode = null
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                if (dbCompactingMode == "incremental") {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("增量瘦身", maxLines = 1)
                            }
                            Button(
                                enabled = dbCompactingMode == null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showVacuumConfirmDialog = true
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                if (dbCompactingMode == "vacuum") {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.onAccent,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("深度 VACUUM", maxLines = 1)
                            }
                        }

                        val compactRes = lastDbCompactResult
                        val compactBefore = lastDbCompactBeforeBytes
                        val compactAfter = lastDbCompactAfterBytes
                        if (compactRes != null && compactBefore != null && compactAfter != null) {
                            val totalCompressed =
                                compactRes.compressedMessages + compactRes.compressedThinking + compactRes.compressedArtifacts
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = buildString {
                                        append("上次瘦身：${formatBytesCompact(compactBefore)} → ${formatBytesCompact(compactAfter)}")
                                        append(" · 压缩 $totalCompressed 条")
                                        append(" · 清理软删 ${compactRes.purgedArtifacts} 个 / 过期令牌 ${compactRes.purgedPairingTokens} 条")
                                        if (compactRes.vacuumed) append(" · 已 VACUUM")
                                        if (compactRes.ftsRebuilt) append(" · FTS5 已重建")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = palette.onAccentSoft,
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (dbStatsUnavailable) {
                                    "当前宿主机 Daemon 尚未启用数据库统计接口（重启 keycode.service 后生效）"
                                } else {
                                    "正在读取 SQLite 数据库状态…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { dbRefreshTick += 1 }) {
                                Text("刷新")
                            }
                        }
                    }
                }
            }
        }

        // Section 2.5: 受信任设备与入网审批 (Milestone 3)
        if (creds != null) {
            SectionCard("受信任设备与入网审批 (${trustedDevices.size})") {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    if (hostPendingJoins.isNotEmpty()) {
                        hostPendingJoins.forEach { req ->
                            val busy = deviceActionBusyId == req.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = req.deviceLabel.ifBlank { "新设备" },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        Text(
                                            text = "${req.clientPlatform} · ${req.remoteIp}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.accentSoft)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = req.verificationCode,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = palette.accent,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                ) {
                                    OutlinedButton(
                                        enabled = !busy,
                                        onClick = {
                                            deviceActionBusyId = req.id
                                            scope.launch {
                                                store.denyDeviceJoinRequest(creds, req.id)
                                                    .onSuccess {
                                                        hostPendingJoins = it.pendingRequests
                                                        Toast.makeText(context, "已拒绝「${req.deviceLabel}」入网", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .onFailure {
                                                        Toast.makeText(context, it.message ?: "拒绝失败", Toast.LENGTH_SHORT).show()
                                                    }
                                                deviceActionBusyId = null
                                            }
                                        },
                                    ) { Text("拒绝") }
                                    Button(
                                        enabled = !busy,
                                        onClick = {
                                            deviceActionBusyId = req.id
                                            scope.launch {
                                                store.approveDeviceJoinRequest(creds, req.id)
                                                    .onSuccess {
                                                        hostPendingJoins = it.pendingRequests
                                                        trustedDevices = it.devices
                                                        Toast.makeText(context, "已批准「${req.deviceLabel}」入网", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .onFailure {
                                                        Toast.makeText(context, it.message ?: "批准失败", Toast.LENGTH_SHORT).show()
                                                    }
                                                deviceActionBusyId = null
                                            }
                                        },
                                    ) { Text("批准入网") }
                                }
                            }
                            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }

                    if (trustedDevices.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "暂无设备列表（宿主机升级后可管理）",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { devicesRefreshTick += 1 }) {
                                Text("刷新")
                            }
                        }
                    } else {
                        trustedDevices.forEachIndexed { idx, dev ->
                            val isSelf = dev.id == currentDeviceId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = dev.label.ifBlank { "已授权设备" },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        if (isSelf) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.accentSoft)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text("当前设备", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                            }
                                        }
                                    }
                                    Text(
                                        text = "活跃：${dev.lastSeenAt.take(16).replace('T', ' ')}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                                if (!isSelf) {
                                    TextButton(
                                        enabled = deviceActionBusyId != dev.id,
                                        onClick = { revokingDevice = dev },
                                    ) {
                                        Text("撤销", style = MaterialTheme.typography.labelMedium, color = palette.danger)
                                    }
                                }
                            }
                            if (idx < trustedDevices.lastIndex) {
                                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        }

        // Section 3: 已保存主机列表与多主机切换 (Multi-Host Switcher)
        SectionCard("已配对主机列表 (${state.preferences.savedHosts.size})") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                state.preferences.savedHosts.forEachIndexed { index, host ->
                    val isCurrent = host.environmentId == creds?.environmentId || host.baseUrl == creds?.baseUrl
                    val primaryName = host.label.ifBlank { host.hostname.ifBlank { "开发主机" } }
                    val subtitleText = if (host.label.isNotBlank() && host.hostname.isNotBlank() && host.label != host.hostname) {
                        "${host.hostname} · ${host.baseUrl}"
                    } else {
                        host.baseUrl
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!isCurrent) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        store.switchToHost(host)
                                        Toast.makeText(context, "已切换到主机 $primaryName", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = primaryName,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.success.copy(alpha = 0.15f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text("当前使用", style = MaterialTheme.typography.labelSmall, color = palette.success)
                                    }
                                }
                            }
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }

                        if (!isCurrent) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        store.prefs.removeHost(host.environmentId)
                                        Toast.makeText(context, "已移除主机", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            ) {
                                Text("移除", style = MaterialTheme.typography.labelMedium, color = palette.danger)
                            }
                        }
                    }
                    if (index < state.preferences.savedHosts.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAddHostDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("添加 / 配对新主机…", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.accent)
                }
            }
        }

        // Section 4: 断开配对操作
        SectionCard("危险操作") {
            OutlinedButton(
                onClick = onDisconnectClick,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Rounded.LinkOff, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("断开并清除当前配对")
            }
        }

        if (onOpenUpdates != null) {
            SectionCard("软件与引擎更新") {
                EditorialNavigationRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "前往更新中心",
                    subtitle = "统一管理客户端 APK、宿主机 Daemon 与 Agent CLI",
                    trailingValue = "v${BuildConfig.VERSION_NAME}",
                    iconTint = palette.accent,
                    iconContainer = palette.accentSoft,
                    onClick = onOpenUpdates,
                )
            }
        }

        SectionCard("关于 Apsis") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("版本") },
                trailingContent = { Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium, color = palette.mutedText) },
            )
            EditorialHairline(startIndent = 16.dp)
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("构建环境") },
                trailingContent = { Text(if (BuildConfig.DEBUG) "Debug 开发版" else "Release 旗舰高刷版", style = MaterialTheme.typography.bodyMedium, color = palette.mutedText) },
            )
            EditorialHairline(startIndent = 16.dp)
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("设备引擎") },
                supportingContent = { Text("${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT})") },
            )
        }
    }

    if (showVacuumConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showVacuumConfirmDialog = false },
            title = { Text("执行深度 VACUUM？") },
            text = {
                Text(
                    if (dbRetentionDays == 0) {
                        "将物理清空全部已软删除产物、重组数据库文件并重建 FTS5 索引，期间数据库短暂独占约 1 秒。"
                    } else {
                        "将清理 $dbRetentionDays 天前的软删除产物、重组数据库文件并重建 FTS5 索引，期间数据库短暂独占约 1 秒。"
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val activeCreds = creds ?: return@Button
                        showVacuumConfirmDialog = false
                        dbCompactingMode = "vacuum"
                        val beforeBytes = (dbStats?.dbFileBytes ?: 0L) + (dbStats?.walFileBytes ?: 0L)
                        scope.launch {
                            runCatching {
                                store.api.compactDatabase(
                                    creds = activeCreds,
                                    vacuum = true,
                                    deletedArtifactRetentionDays = dbRetentionDays,
                                )
                            }.onSuccess { out ->
                                val afterBytes = out.dbFileBytes + out.walFileBytes
                                dbStats = DatabaseStatsResponse(
                                    dbFileBytes = out.dbFileBytes,
                                    walFileBytes = out.walFileBytes,
                                    shmFileBytes = out.shmFileBytes,
                                    stats = out.stats,
                                )
                                lastDbCompactBeforeBytes = beforeBytes
                                lastDbCompactAfterBytes = afterBytes
                                lastDbCompactResult = out.result
                                val freed = (beforeBytes - afterBytes).coerceAtLeast(0L)
                                val msg = if (freed > 0L) {
                                    "深度 VACUUM 完成，共回收 ${formatBytesCompact(freed)}"
                                } else {
                                    "深度 VACUUM 与 FTS5 重建已完成"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "深度 VACUUM 失败", Toast.LENGTH_LONG).show()
                            }
                            dbCompactingMode = null
                        }
                    },
                ) { Text("确认执行") }
            },
            dismissButton = {
                TextButton(onClick = { showVacuumConfirmDialog = false }) { Text("取消") }
            },
        )
    }

    if (showAddHostDialog) {
        AddHostDialog(
            store = store,
            onDismiss = { showAddHostDialog = false },
        )
    }

    revokingDevice?.let { target ->
        AlertDialog(
            onDismissRequest = { revokingDevice = null },
            title = { Text("撤销设备授权？") },
            text = { Text("撤销后，设备「${target.label}」的访问令牌将立即失效，需重新配对或审批入网。") },
            confirmButton = {
                Button(
                    onClick = {
                        val activeCreds = creds ?: return@Button
                        revokingDevice = null
                        deviceActionBusyId = target.id
                        scope.launch {
                            runCatching { store.api.revokeDevice(activeCreds, target.id) }
                                .onSuccess { res ->
                                    trustedDevices = res.devices
                                    Toast.makeText(context, "已撤销「${target.label}」授权", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, err.message ?: "撤销失败", Toast.LENGTH_SHORT).show()
                                }
                            deviceActionBusyId = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("确认撤销") }
            },
            dismissButton = {
                TextButton(onClick = { revokingDevice = null }) { Text("取消") }
            },
        )
    }
}

@Composable
internal fun AddHostDialog(
    store: KeyCodeStore,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var joinMode by remember { mutableIntStateOf(0) } // 0 = 配对码, 1 = 免密审批
    var url by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配对新主机") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                dev.keycode.app.ui.components.EditorialSegmentedControl(
                    items = listOf("配对码", "免密审批"),
                    selectedIndex = joinMode,
                    onSelect = { joinMode = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (joinMode == 1) {
                    dev.keycode.app.ui.components.PasswordlessJoinSection(
                        store = store,
                        initialUrl = url,
                        showHostAliasField = true,
                        onUrlChange = { url = it },
                        onJoined = { creds ->
                            Toast.makeText(context, "审批通过并已切换至 ${creds.label.ifBlank { creds.hostname }}", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        },
                    )
                } else {
                    Text("输入新主机的访问地址与 30 分钟配对码：", style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("主机地址") },
                        placeholder = { Text("例如 http://192.168.1.10:3888") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.uppercase() },
                        label = { Text("12 位配对码") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (joinMode == 0) {
                Button(
                    onClick = {
                        val cleanUrl = url.trim().trimEnd('/')
                        val cleanCode = code.trim().uppercase()
                        if (cleanUrl.isBlank() || cleanCode.isBlank()) return@Button
                        loading = true
                        scope.launch {
                            runCatching {
                                val deviceModel = android.os.Build.MODEL?.trim().orEmpty().ifBlank { "Android" }
                                val res = store.api.exchangePair(cleanUrl, cleanCode, deviceModel)
                                val creds = dev.keycode.app.data.ConnectionCredentials(
                                    baseUrl = cleanUrl,
                                    accessToken = res.accessToken,
                                    environmentId = res.environmentId,
                                    hostname = res.hostname,
                                )
                                store.prefs.saveCredentials(creds)
                                Toast.makeText(context, "配对新主机成功并已切换", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }.onFailure { err ->
                                loading = false
                                Toast.makeText(context, err.message ?: "配对失败", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !loading && url.isNotBlank() && code.isNotBlank(),
                ) {
                    Text(if (loading) "配对中…" else "确认配对")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}
