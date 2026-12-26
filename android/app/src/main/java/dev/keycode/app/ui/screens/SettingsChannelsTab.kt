package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import dev.keycode.app.ui.components.AntigravityCapabilitiesSheet
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgentChannel
import dev.keycode.app.data.AgentUpdateInfo
import dev.keycode.app.data.AgentUpdatesOverview
import dev.keycode.app.data.ApiException
import dev.keycode.app.data.ChannelConfig
import dev.keycode.app.data.ChannelProbeResult
import dev.keycode.app.data.DoctorReport
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.KeyCodeUiState
import dev.keycode.app.data.PiModelEntry
import dev.keycode.app.data.PiModelProviderSummary
import dev.keycode.app.data.PiModelProviderTestResult
import dev.keycode.app.data.PiPackagesOverview
import dev.keycode.app.ui.components.AgentUpdateRowItem
import dev.keycode.app.ui.components.AgyAccountQuotaCard
import dev.keycode.app.ui.components.DoctorHealthCard
import dev.keycode.app.ui.components.PiPackagesSection
import dev.keycode.app.ui.components.ProviderBrandBadge
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.agyModeLabel
import dev.keycode.app.ui.components.agyPermissionLabel
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Composable
internal fun ChannelsTab(
    state: KeyCodeUiState,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var probingAll by remember { mutableStateOf(false) }
    var probingIds by remember { mutableStateOf(setOf<String>()) }
    var refreshingProviders by remember { mutableStateOf(false) }
    var testingProviderIds by remember { mutableStateOf(setOf<String>()) }
    var providerTestResults by remember { mutableStateOf<Map<String, PiModelProviderTestResult>>(emptyMap()) }

    var editingChannel by remember { mutableStateOf<AgentChannel?>(null) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var deletingChannel by remember { mutableStateOf<AgentChannel?>(null) }

    var editingProvider by remember { mutableStateOf<PiModelProviderSummary?>(null) }
    var showCreateProvider by remember { mutableStateOf(false) }
    var deletingProvider by remember { mutableStateOf<PiModelProviderSummary?>(null) }

    var showAgyCapabilitiesSheet by remember { mutableStateOf(false) }

    var showDoctorCard by remember { mutableStateOf(false) }
    var doctorReport by remember { mutableStateOf<DoctorReport?>(null) }
    var doctorLoading by remember { mutableStateOf(false) }
    var doctorError by remember { mutableStateOf<String?>(null) }

    var selectedChannelId by remember { mutableStateOf<String?>(null) }
    var agentUpdatesOverview by remember { mutableStateOf<AgentUpdatesOverview?>(null) }
    var updatingDrivers by remember { mutableStateOf(setOf<String>()) }
    var pendingForceDriverUpdate by remember { mutableStateOf<Pair<AgentUpdateInfo, Int>?>(null) }

    var piPackagesOverview by remember { mutableStateOf<PiPackagesOverview?>(null) }
    var piPackagesLoading by remember { mutableStateOf(false) }
    var piPackagesError by remember { mutableStateOf<String?>(null) }

    val selectedChannel = remember(state.channels, selectedChannelId) {
        state.channels.firstOrNull { it.id == selectedChannelId }
            ?: state.channels.firstOrNull { it.isDefault }
            ?: state.channels.firstOrNull()
    }

    LaunchedEffect(state.channels) {
        if (selectedChannelId == null || state.channels.none { it.id == selectedChannelId }) {
            selectedChannelId = (state.channels.firstOrNull { it.isDefault } ?: state.channels.firstOrNull())?.id
        }
    }

    fun triggerDoctor() {
        if (doctorLoading) return
        val creds = store.currentCreds() ?: run {
            doctorError = "尚未连接宿主机"
            return
        }
        doctorLoading = true
        doctorError = null
        scope.launch {
            runCatching { store.api.runDoctorReport(creds) }
                .onSuccess { doctorReport = it }
                .onFailure { doctorError = it.message ?: "体检请求失败" }
            doctorLoading = false
        }
    }

    fun loadAgentMeta(refresh: Boolean) {
        val creds = store.currentCreds() ?: return
        piPackagesLoading = true
        piPackagesError = null
        scope.launch {
            val updatesDeferred = async { runCatching { store.api.fetchAgentUpdates(creds, refresh = refresh) } }
            val piPkgsDeferred = async { runCatching { store.api.fetchPiPackages(creds, refresh = refresh) } }
            updatesDeferred.await().onSuccess { agentUpdatesOverview = it }
            piPkgsDeferred.await()
                .onSuccess {
                    piPackagesOverview = it
                    piPackagesError = null
                }.onFailure { err ->
                    piPackagesError = err.message ?: "检查 Pi 插件失败"
                }
            piPackagesLoading = false
        }
    }

    fun executeDriverUpdate(agent: AgentUpdateInfo, force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (agent.driver in updatingDrivers) return
        updatingDrivers = updatingDrivers + agent.driver
        scope.launch {
            runCatching { store.api.applyAgentUpdate(creds, agent.driver, force = force) }
                .onSuccess { resp ->
                    agentUpdatesOverview = agentUpdatesOverview?.let { cur ->
                        val nextAgents = cur.agents.map { if (it.driver == resp.agent.driver) resp.agent else it }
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
                        pendingForceDriverUpdate = agent to agent.activeRunningThreads.coerceAtLeast(1)
                    } else {
                        Toast.makeText(context, err.message ?: "更新失败", Toast.LENGTH_LONG).show()
                    }
                }
            updatingDrivers = updatingDrivers - agent.driver
        }
    }

    LaunchedEffect(Unit) {
        store.refreshChannels()
        store.refreshPiProviders()
        store.refreshAntigravityRuntime()
        loadAgentMeta(refresh = false)
    }

    val dark = palette.canvas.luminance() < 0.18f
    val agentByDriver = remember(agentUpdatesOverview) {
        agentUpdatesOverview?.agents?.associateBy { it.driver }.orEmpty()
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // T3 Code 风格统一工作台顶部操作区
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(0.75.dp, palette.separator, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val enabledCount = state.channels.count { it.enabled }
            val cliUpdates = agentUpdatesOverview?.updatableCount ?: 0
            val pluginUpdates = piPackagesOverview?.updatableCount ?: 0
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Agent 实例与能力工作台",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = buildString {
                            append("共 ${state.channels.size} 个实例 · 已启用 $enabledCount 个")
                            if (cliUpdates > 0) append(" · $cliUpdates 个引擎可升级")
                            if (pluginUpdates > 0) append(" · $pluginUpdates 个 Pi 插件可更新")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDoctorCard = !showDoctorCard
                        if (showDoctorCard && doctorReport == null) triggerDoctor()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showDoctorCard) "收起体检" else "环境体检", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        if (probingAll) return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        probingAll = true
                        scope.launch {
                            loadAgentMeta(refresh = true)
                            store
                                .probeAllChannels()
                                .onSuccess {
                                    Toast.makeText(context, "已完成全部实例探测与状态同步", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, it.message ?: "探测失败", Toast.LENGTH_SHORT).show()
                                }
                            probingAll = false
                        }
                    },
                    enabled = !probingAll,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (probingAll) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("全部探测", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showCreateChannel = true
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加实例", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }

        AnimatedVisibility(visible = showDoctorCard) {
            DoctorHealthCard(
                report = doctorReport,
                loading = doctorLoading,
                error = doctorError,
                onRunDoctor = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    triggerDoctor()
                },
            )
        }

        // Master 列表：参考 T3 Code ProviderInstanceCard
        SectionCard("Agent 实例 (${state.channels.size})") {
            if (state.channels.isEmpty()) {
                Text(
                    text = "暂无 Agent 实例，请检查主机连接状态。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            } else {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.channels.forEach { channel ->
                        val cliInfo = agentByDriver[channel.driver]
                        val extraBadge =
                            if (channel.driver == "pi" && (piPackagesOverview?.updatableCount ?: 0) > 0) {
                                "${piPackagesOverview!!.updatableCount} 插件可更新"
                            } else {
                                null
                            }
                        AgentInstanceSelectorCard(
                            channel = channel,
                            selected = selectedChannel?.id == channel.id,
                            cliInfo = cliInfo,
                            extraAlertBadge = extraBadge,
                            dark = dark,
                            onSelect = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedChannelId = channel.id
                            },
                            onToggleEnabled = { nextEnabled ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    store
                                        .updateChannel(channel.id, enabled = nextEnabled)
                                        .onFailure { Toast.makeText(context, it.message ?: "更新失败", Toast.LENGTH_SHORT).show() }
                                }
                            },
                        )
                    }
                }
            }
        }

        // Detail Inspector：选中实例的统一管理工作台
        selectedChannel?.let { activeChannel ->
            val matchedAgentUpdate = agentByDriver[activeChannel.driver]

            SelectedAgentInspectorCard(
                channel = activeChannel,
                isProbing = activeChannel.id in probingIds,
                onProbe = {
                    probingIds = probingIds + activeChannel.id
                    scope.launch {
                        store
                            .probeChannel(activeChannel.id)
                            .onSuccess { res ->
                                val msg =
                                    if (res.probe.available) {
                                        "${activeChannel.name} 可用 (${res.probe.latencyMs}ms)"
                                    } else {
                                        "${activeChannel.name} 不可用：${res.probe.error ?: "探测失败"}"
                                    }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "探测失败", Toast.LENGTH_SHORT).show()
                            }
                        probingIds = probingIds - activeChannel.id
                    }
                },
                onSetDefault = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                        store
                            .setDefaultChannel(activeChannel.id)
                            .onSuccess { Toast.makeText(context, "已将 ${activeChannel.name} 设为默认", Toast.LENGTH_SHORT).show() }
                            .onFailure { Toast.makeText(context, it.message ?: "设置失败", Toast.LENGTH_SHORT).show() }
                    }
                },
                onEdit = { editingChannel = activeChannel },
                onDelete = { deletingChannel = activeChannel },
            )

            // CLI 版本与升级条（复用更新中心统一行组件；AGY 由下方托管运行时卡片统一管理）
            if (matchedAgentUpdate != null && activeChannel.driver != "agy") {
                AgentUpdateRowItem(
                    agent = matchedAgentUpdate,
                    isUpdating = matchedAgentUpdate.updating || matchedAgentUpdate.driver in updatingDrivers,
                    enabled = state.connectionState == dev.keycode.app.data.ConnectionState.CONNECTED && updatingDrivers.isEmpty(),
                    dark = dark,
                    onActionClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (matchedAgentUpdate.activeRunningThreads > 0) {
                            pendingForceDriverUpdate = matchedAgentUpdate to matchedAgentUpdate.activeRunningThreads
                        } else {
                            executeDriverUpdate(matchedAgentUpdate, force = false)
                        }
                    },
                    onCopyText = { label, value ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(label, value))
                        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
                    },
                )
            }

            // 引擎专属能力工作区
            when (activeChannel.driver) {
                "pi" -> {
                    PiPackagesSection(
                        store = store,
                        overview = piPackagesOverview,
                        loading = piPackagesLoading,
                        error = piPackagesError,
                        onRefresh = { refresh -> loadAgentMeta(refresh = refresh) },
                        onOverviewChanged = { piPackagesOverview = it },
                    )

                    SectionCard("Pi 自定义 API 模型渠道 (${state.piProviders.size})") {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "配置 OpenAI / Anthropic / Gemini 兼容中转站或本地服务，保存后自动刷新 Pi 模型目录。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                            if (state.piModelsFilePath.isNotBlank()) {
                                Text(
                                    text = state.piModelsFilePath,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (refreshingProviders) return@OutlinedButton
                                        refreshingProviders = true
                                        scope.launch {
                                            store
                                                .refreshPiProviders()
                                                .onFailure { Toast.makeText(context, it.message ?: "刷新失败", Toast.LENGTH_SHORT).show() }
                                            refreshingProviders = false
                                        }
                                    },
                                    enabled = !refreshingProviders,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (refreshingProviders) {
                                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                                    } else {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("刷新列表", maxLines = 1)
                                }

                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showCreateProvider = true
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加 API 渠道", maxLines = 1)
                                }
                            }
                        }

                        if (state.piProviders.isEmpty()) {
                            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                            Text(
                                text = "尚未配置自定义 API 模型渠道。点击上方「添加 API 渠道」即可接入中转站或 Ollama/vLLM。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        } else {
                            state.piProviders.forEach { provider ->
                                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                                PiProviderCardItem(
                                    provider = provider,
                                    isTesting = provider.id in testingProviderIds,
                                    testResult = providerTestResults[provider.id],
                                    onTest = {
                                        testingProviderIds = testingProviderIds + provider.id
                                        scope.launch {
                                            store
                                                .testPiProvider(id = provider.id)
                                                .onSuccess { res ->
                                                    providerTestResults = providerTestResults + (provider.id to res)
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "测活失败", Toast.LENGTH_SHORT).show()
                                                }
                                            testingProviderIds = testingProviderIds - provider.id
                                        }
                                    },
                                    onEdit = { editingProvider = provider },
                                    onDelete = { deletingProvider = provider },
                                )
                            }
                        }
                    }
                }

                "agy" -> {
                    AntigravityManagedPanel(
                        store = store,
                        state = state,
                        onOpenCapabilities = { showAgyCapabilitiesSheet = true },
                    )
                }

                else -> {
                    SectionCard("引擎默认参数与运行时档案") {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "可在上方点「编辑配置」为当前 ${activeChannel.name} 实例覆盖可执行文件路径、启动参数、环境变量与默认模型。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                            OutlinedButton(
                                onClick = { editingChannel = activeChannel },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("编辑 ${activeChannel.name} 参数与环境变量")
                            }
                        }
                    }
                }
            }
        }
    }

    pendingForceDriverUpdate?.let { (targetAgent, runningCount) ->
        AlertDialog(
            onDismissRequest = { pendingForceDriverUpdate = null },
            title = { Text("检测到活跃会话正在运行") },
            text = {
                Text("${targetAgent.name} 当前有 $runningCount 个会话正在运行。确认强制执行更新吗？完成后将自动回收空闲进程。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingForceDriverUpdate = null
                        executeDriverUpdate(targetAgent, force = true)
                    },
                ) {
                    Text("确认强制更新")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingForceDriverUpdate = null }) { Text("先等等") }
            },
        )
    }

    if (showCreateChannel || editingChannel != null) {
        ChannelEditorSheet(
            initial = editingChannel,
            onDismiss = {
                showCreateChannel = false
                editingChannel = null
            },
            onProbeDraft = { driver, config ->
                store.probeChannelDraft(driver, config)
            },
            onSave = { driver, name, description, enabled, isDefault, config ->
                scope.launch {
                    val editing = editingChannel
                    val res =
                        if (editing == null) {
                            store.createChannel(driver, name, description, enabled, isDefault, config).map { }
                        } else {
                            store.updateChannel(editing.id, name, description, enabled, isDefault, config).map { }
                        }
                    res
                        .onSuccess {
                            Toast.makeText(context, if (editing == null) "渠道已创建" else "渠道已更新", Toast.LENGTH_SHORT).show()
                            showCreateChannel = false
                            editingChannel = null
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_LONG).show()
                        }
                }
            },
        )
    }

    deletingChannel?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingChannel = null },
            title = { Text("删除渠道「${target.name}」？") },
            text = { Text("已有会话不会被删除，后续操作将自动回退到当前默认渠道。") },
            confirmButton = {
                Button(
                    onClick = {
                        deletingChannel = null
                        scope.launch {
                            store
                                .deleteChannel(target.id)
                                .onSuccess { Toast.makeText(context, "已删除渠道", Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show() }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingChannel = null }) { Text("取消") }
            },
        )
    }

    if (showCreateProvider || editingProvider != null) {
        PiProviderEditorSheet(
            initial = editingProvider,
            onDismiss = {
                showCreateProvider = false
                editingProvider = null
            },
            onTest = { id, api, baseUrl, apiKey, authHeader, headers ->
                store.testPiProvider(id, api, baseUrl, apiKey, authHeader, headers)
            },
            onSave = { id, apiProtocol, baseUrl, apiKey, clearApiKey, authHeader, headers, models ->
                scope.launch {
                    store
                        .upsertPiProvider(
                            id = id,
                            apiProtocol = apiProtocol,
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            clearApiKey = clearApiKey,
                            authHeader = authHeader,
                            headers = headers,
                            models = models,
                        ).onSuccess {
                            Toast.makeText(context, "API 渠道已保存，模型目录刷新中", Toast.LENGTH_SHORT).show()
                            showCreateProvider = false
                            editingProvider = null
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_LONG).show()
                        }
                }
            },
        )
    }

    deletingProvider?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingProvider = null },
            title = { Text("删除 API 渠道「${target.id}」？") },
            text = { Text("将从 models.json 中移除该渠道及其模型定义，并重新加载 Pi 模型列表。") },
            confirmButton = {
                Button(
                    onClick = {
                        deletingProvider = null
                        scope.launch {
                            store
                                .deletePiProvider(target.id)
                                .onSuccess { Toast.makeText(context, "已移除 API 渠道", Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, it.message ?: "移除失败", Toast.LENGTH_SHORT).show() }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProvider = null }) { Text("取消") }
            },
        )
    }

    if (showAgyCapabilitiesSheet) {
        AntigravityCapabilitiesSheet(
            store = store,
            onDismiss = { showAgyCapabilitiesSheet = false },
        )
    }
}

@Composable
private fun driverDisplayLabel(driver: String): String =
    when (driver) {
        "agy" -> "Antigravity ACP"
        "claude" -> "Claude Code"
        "codex" -> "OpenAI Codex"
        else -> "Pi RPC"
    }

@Composable
private fun AgentInstanceSelectorCard(
    channel: AgentChannel,
    selected: Boolean,
    cliInfo: AgentUpdateInfo?,
    extraAlertBadge: String?,
    dark: Boolean,
    onSelect: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val probe = channel.lastProbe
    val dotColor =
        when {
            !channel.enabled -> palette.mutedText
            probe == null -> cliInfo?.let { if (it.installed) palette.success else palette.mutedText } ?: palette.mutedText
            probe.available -> palette.success
            else -> palette.danger
        }
    val cardBg =
        when {
            selected -> palette.accentSoft.copy(alpha = if (dark) 0.28f else 0.48f)
            else -> palette.cardAlt.copy(alpha = if (dark) 0.6f else 0.85f)
        }
    val borderColor = if (selected) palette.accent else palette.separator.copy(alpha = 0.8f)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(cardBg)
                .border(if (selected) 1.5.dp else 0.75.dp, borderColor, RoundedCornerShape(13.dp))
                .clickable(onClick = onSelect)
                .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProviderBrandBadge(
            provider = channel.config.defaultProvider,
            modelId = channel.config.defaultModelId,
            engine = channel.driver,
            containerSize = 34.dp,
            iconSize = 19.dp,
        )

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (channel.enabled) palette.foreground else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (channel.isDefault) {
                    ChannelBadge("默认", palette.accentSoft, palette.accent)
                }
                if (!channel.enabled) {
                    ChannelBadge("停用", palette.dangerSoft, palette.danger)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusDot(dotColor)
                Text(
                    text = driverDisplayLabel(channel.driver),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                )
                val verText = when {
                    cliInfo == null -> probe?.version
                    !cliInfo.installed -> "未安装"
                    cliInfo.updateAvailable && !cliInfo.latestVersion.isNullOrBlank() ->
                        "v${cliInfo.currentVersion ?: "?"} → v${cliInfo.latestVersion}"
                    !cliInfo.currentVersion.isNullOrBlank() -> "v${cliInfo.currentVersion}"
                    else -> probe?.version
                }
                if (!verText.isNullOrBlank()) {
                    Text(
                        text = verText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                        color = if (cliInfo?.updateAvailable == true) palette.accent else palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!extraAlertBadge.isNullOrBlank()) {
                    ChannelBadge(extraAlertBadge, palette.accentSoft, palette.accent)
                }
            }
        }

        Switch(
            checked = channel.enabled,
            onCheckedChange = onToggleEnabled,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedAgentInspectorCard(
    channel: AgentChannel,
    isProbing: Boolean,
    onProbe: () -> Unit,
    onSetDefault: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val probe = channel.lastProbe

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.card)
                .border(0.75.dp, palette.separator, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProviderBrandIcon(
                provider = channel.config.defaultProvider,
                modelId = channel.config.defaultModelId,
                engine = channel.driver,
                size = 20.dp,
            )
            Text(
                text = "${channel.name} · 实例详情",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChannelBadge(driverDisplayLabel(channel.driver), palette.chrome, palette.secondaryText)
            if (channel.isBuiltin) {
                ChannelBadge("内置", palette.chrome, palette.mutedText)
            }
        }

        if (channel.description.isNotBlank()) {
            Text(
                text = channel.description,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )
        }

        // Probe status
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dotColor =
                when {
                    probe == null -> palette.mutedText
                    probe.available -> palette.success
                    else -> palette.danger
                }
            StatusDot(dotColor)
            val probeText =
                when {
                    probe == null -> {
                        "尚未探测（点击「探测」检查宿主机可用性）"
                    }

                    probe.available -> {
                        buildString {
                            append(probe.version ?: "可用")
                            append(" · ${probe.latencyMs}ms")
                            if (!probe.detail.isNullOrBlank()) append("\n${probe.detail}")
                            if (probe.binPath.isNotBlank()) append("\n${probe.binPath}")
                        }
                    }

                    else -> {
                        "不可用：${probe.error ?: probe.binPath}"
                    }
                }
            Text(
                text = probeText,
                style = MaterialTheme.typography.labelSmall,
                color = if (probe?.available == false) palette.danger else palette.mutedText,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (channel.capabilities.streaming) ChannelCapabilityTag("流式")
            if (channel.capabilities.steering) ChannelCapabilityTag("Steering")
            if (channel.capabilities.compact) ChannelCapabilityTag("上下文压缩")
            if (channel.capabilities.apiProviders) ChannelCapabilityTag("自定义 API")
            if (channel.capabilities.modes) ChannelCapabilityTag("会话模式")
            if (channel.capabilities.permissions) ChannelCapabilityTag("权限策略")
        }

        val configSummary =
            buildList {
                channel.config.binPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add("bin=$it") }
                if (channel.config.extraArgs.isNotEmpty()) add("args=${channel.config.extraArgs.joinToString(" ")}")
                if (channel.config.env.isNotEmpty()) add("env=${channel.config.env.size}项")
                channel.config.defaultModelId?.takeIf { it.isNotBlank() }?.let { m ->
                    val p = channel.config.defaultProvider?.takeIf { it.isNotBlank() }
                    add(if (p != null) "默认模型=$p/$m" else "默认模型=$m")
                }
                channel.config.defaultMode
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add("默认模式=${agyModeLabel(it)}") }
                channel.config.defaultPermission
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add("默认权限=${agyPermissionLabel(it)}") }
            }
        if (configSummary.isNotEmpty()) {
            Text(
                text = configSummary.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                color = palette.mutedText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Action row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onProbe,
                enabled = !isProbing,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                if (isProbing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                } else {
                    Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("探测", style = MaterialTheme.typography.labelMedium)
            }

            if (!channel.isDefault && channel.enabled) {
                OutlinedButton(
                    onClick = onSetDefault,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("设为默认", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.weight(1f))

            OutlinedButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("编辑配置", style = MaterialTheme.typography.labelMedium)
            }

            if (!channel.isBuiltin) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除实例", tint = palette.danger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ChannelBadge(
    text: String,
    bg: Color,
    fg: Color,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(bg)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChannelCapabilityTag(text: String) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .border(0.75.dp, palette.separator.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ChannelEditorSheet(
    initial: AgentChannel?,
    onDismiss: () -> Unit,
    onProbeDraft: suspend (driver: String, config: ChannelConfig) -> Result<ChannelProbeResult>,
    onSave: (
        driver: String,
        name: String,
        description: String,
        enabled: Boolean,
        isDefault: Boolean,
        config: ChannelConfig,
    ) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var driver by remember(initial) { mutableStateOf(initial?.driver ?: "pi") }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var description by remember(initial) { mutableStateOf(initial?.description ?: "") }
    var enabled by remember(initial) { mutableStateOf(initial?.enabled ?: true) }
    var isDefault by remember(initial) { mutableStateOf(initial?.isDefault ?: false) }

    var binPath by remember(initial) { mutableStateOf(initial?.config?.binPath ?: "") }
    var extraArgsText by remember(initial) {
        mutableStateOf(initial?.config?.extraArgs?.joinToString(" ") ?: "")
    }
    var envText by remember(initial) {
        mutableStateOf(
            initial
                ?.config
                ?.env
                ?.entries
                ?.joinToString("\n") { "${it.key}=${it.value}" } ?: "",
        )
    }
    var defaultProvider by remember(initial) { mutableStateOf(initial?.config?.defaultProvider ?: "") }
    var defaultModelId by remember(initial) { mutableStateOf(initial?.config?.defaultModelId ?: "") }
    var defaultThinkingLevel by remember(initial) { mutableStateOf(initial?.config?.defaultThinkingLevel ?: "") }
    var defaultMode by remember(initial) { mutableStateOf(initial?.config?.defaultMode ?: "") }
    var defaultPermission by remember(initial) {
        mutableStateOf(initial?.config?.defaultPermission?.takeUnless { it == "follow" } ?: "")
    }

    var probing by remember { mutableStateOf(false) }
    var draftProbe by remember { mutableStateOf<ChannelProbeResult?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }

    fun buildConfig(): ChannelConfig {
        val args = extraArgsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val envMap = linkedMapOf<String, String>()
        envText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    val k = trimmed.substring(0, eq).trim()
                    val v = trimmed.substring(eq + 1)
                    if (k.isNotEmpty()) envMap[k] = v
                }
            }
        }
        return ChannelConfig(
            binPath = binPath.trim().ifBlank { null },
            extraArgs = args,
            env = envMap,
            defaultProvider = defaultProvider.trim().ifBlank { null },
            defaultModelId = defaultModelId.trim().ifBlank { null },
            defaultThinkingLevel = defaultThinkingLevel.trim().ifBlank { null },
            defaultMode = if (driver == "agy" || driver == "claude" || driver == "codex") defaultMode.trim().ifBlank { null } else null,
            defaultPermission = if (driver == "agy") defaultPermission.trim().ifBlank { null } else null,
            defaultAccountId = initial?.config?.defaultAccountId,
        )
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        glassContainerColor = palette.chrome,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initial == null) "新建 Agent 渠道" else "编辑渠道「${initial.name}」",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )

            Text("驱动类型", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
            if (initial == null) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "pi" to "Pi（RPC）",
                        "agy" to "Antigravity",
                        "claude" to "Claude Code",
                        "codex" to "OpenAI Codex",
                    ).forEach { (drvKey, drvLabel) ->
                        FilterChip(
                            selected = driver == drvKey,
                            onClick = {
                                driver = drvKey
                                draftProbe = null
                            },
                            label = { Text(drvLabel) },
                        )
                    }
                }
            } else {
                ChannelBadge(
                    text = when (driver) {
                        "agy" -> "Antigravity ACP"
                        "claude" -> "Claude Code"
                        "codex" -> "OpenAI Codex"
                        else -> "Pi RPC"
                    },
                    bg = palette.cardAlt,
                    fg = palette.foreground,
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("渠道名称 *") },
                placeholder = { Text("例如 Pi（主力） / Pi（低开销）/ Agy") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("描述（可选）") },
                minLines = 1,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("启用该渠道", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("设为新会话默认渠道", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = isDefault, onCheckedChange = { isDefault = it })
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f))

            OutlinedTextField(
                value = binPath,
                onValueChange = { binPath = it },
                label = { Text("可执行文件路径（可选）") },
                placeholder = {
                    Text(
                        when (driver) {
                            "agy" -> "留空使用系统 agy"
                            "claude" -> "留空使用系统 claude"
                            "codex" -> "留空使用系统 codex"
                            else -> "留空使用系统 pi"
                        },
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = extraArgsText,
                onValueChange = { extraArgsText = it },
                label = { Text("附加启动参数（空格分隔）") },
                placeholder = { Text("例如 --no-extensions --verbose") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = envText,
                onValueChange = { envText = it },
                label = { Text("环境变量（每行 KEY=VALUE）") },
                placeholder = { Text("HTTP_PROXY=http://127.0.0.1:7890") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            if (driver == "pi") {
                OutlinedTextField(
                    value = defaultProvider,
                    onValueChange = { defaultProvider = it },
                    label = { Text("默认 Provider（可选）") },
                    placeholder = { Text("例如 anthropic / my-relay") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = defaultModelId,
                    onValueChange = { defaultModelId = it },
                    label = { Text("默认模型 ID（可选）") },
                    placeholder = { Text("例如 claude-sonnet-4-5") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = defaultModelId,
                    onValueChange = { defaultModelId = it },
                    label = { Text("默认模型 ID（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("默认会话模式", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
                val modeChoices = when (driver) {
                    "claude" -> listOf("", "acceptEdits", "default", "plan", "bypassPermissions")
                    "codex" -> listOf("", "full-auto", "read-only", "yolo")
                    else -> listOf("", "default", "accept-edits", "auto", "yolo")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    modeChoices.forEach { id ->
                        val label = if (id.isEmpty()) "不指定" else agyModeLabel(id)
                        FilterChip(
                            selected = defaultMode == id,
                            onClick = { defaultMode = id },
                            label = { Text(label) },
                        )
                    }
                }
                if (driver == "agy") {
                    Text("默认权限策略", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("", "ask", "auto").forEach { id ->
                            val label = if (id.isEmpty()) "跟随全局" else agyPermissionLabel(id)
                            FilterChip(
                                selected = defaultPermission == id,
                                onClick = { defaultPermission = id },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            Text("默认思考深度（可选）", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val levels = when (driver) {
                    "agy", "codex" -> listOf("", "low", "medium", "high", "xhigh")
                    "claude" -> listOf("", "off", "low", "medium", "high", "max")
                    else -> listOf("", "off", "low", "medium", "high", "xhigh", "max")
                }
                levels.forEach { lvl ->
                    FilterChip(
                        selected = defaultThinkingLevel == lvl,
                        onClick = { defaultThinkingLevel = lvl },
                        label = { Text(if (lvl.isEmpty()) "不指定" else lvl) },
                    )
                }
            }

            // Draft probe feedback
            if (draftProbe != null || probeError != null) {
                val p = draftProbe
                val ok = p?.available == true
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (ok) palette.success.copy(alpha = 0.12f) else palette.dangerSoft)
                            .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) palette.success else palette.danger,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text =
                            if (p != null && p.available) {
                                buildString {
                                    append("探测成功：${p.version ?: "可用"} · ${p.latencyMs}ms")
                                    if (!p.detail.isNullOrBlank()) append("\n${p.detail}")
                                    if (p.binPath.isNotBlank()) append("\n${p.binPath}")
                                }
                            } else {
                                probeError ?: p?.error ?: "探测失败"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) palette.foreground else palette.danger,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        probing = true
                        probeError = null
                        scope.launch {
                            onProbeDraft(driver, buildConfig())
                                .onSuccess { draftProbe = it }
                                .onFailure { probeError = it.message ?: "探测请求失败" }
                            probing = false
                        }
                    },
                    enabled = !probing,
                    modifier = Modifier.weight(1f),
                ) {
                    if (probing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("探测草稿")
                }

                Button(
                    onClick = {
                        onSave(
                            driver,
                            name.trim(),
                            description.trim(),
                            enabled,
                            isDefault,
                            buildConfig(),
                        )
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存渠道")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PiProviderCardItem(
    provider: PiModelProviderSummary,
    isTesting: Boolean,
    testResult: PiModelProviderTestResult?,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProviderBrandBadge(
                    provider = provider.id,
                    modelId = provider.models.firstOrNull()?.id,
                    containerSize = 26.dp,
                    iconSize = 16.dp,
                )
                Text(
                    text = provider.id,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ChannelBadge(provider.api, palette.chrome, palette.secondaryText)
            }

            val (authText, authBg, authFg) =
                when (provider.authStatus) {
                    "api_key" -> Triple("Key ${provider.apiKeyPreview ?: ""}", palette.success.copy(alpha = 0.14f), palette.success)
                    "oauth" -> Triple("OAuth", palette.accentSoft, palette.accent)
                    "both" -> Triple("Key + OAuth", palette.success.copy(alpha = 0.14f), palette.success)
                    else -> Triple("未配置密钥", palette.warning.copy(alpha = 0.15f), palette.warning)
                }
            ChannelBadge(authText.trim(), authBg, authFg)
        }

        Text(
            text = provider.baseUrl,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (provider.models.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                provider.models.take(6).forEach { m ->
                    ChannelCapabilityTag(m.id)
                }
                if (provider.models.size > 6) {
                    ChannelCapabilityTag("+${provider.models.size - 6}")
                }
            }
        } else {
            Text(
                text = "暂无声明模型（可点击编辑并自动拉取）",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }

        if (testResult != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (testResult.ok) palette.success.copy(alpha = 0.12f) else palette.dangerSoft)
                        .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (testResult.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (testResult.ok) palette.success else palette.danger,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text =
                        if (testResult.ok) {
                            "连通正常 · HTTP ${testResult.statusCode ?: 200} · ${testResult.latencyMs}ms · 发现 ${testResult.discoveredModels.size} 个模型"
                        } else {
                            "连接失败：${testResult.error ?: "HTTP ${testResult.statusCode}"}"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (testResult.ok) palette.foreground else palette.danger,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onTest,
                enabled = !isTesting,
            ) {
                if (isTesting) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                } else {
                    Icon(Icons.Rounded.Science, contentDescription = null, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("测活", style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.weight(1f))

            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = "编辑 API 渠道", tint = palette.accent, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除 API 渠道", tint = palette.danger, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PiProviderEditorSheet(
    initial: PiModelProviderSummary?,
    onDismiss: () -> Unit,
    onTest: suspend (
        id: String?,
        api: String?,
        baseUrl: String?,
        apiKey: String?,
        authHeader: Boolean?,
        headers: Map<String, String>?,
    ) -> Result<PiModelProviderTestResult>,
    onSave: (
        id: String,
        apiProtocol: String,
        baseUrl: String,
        apiKey: String?,
        clearApiKey: Boolean,
        authHeader: Boolean?,
        headers: Map<String, String>?,
        models: List<PiModelEntry>,
    ) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var providerId by remember(initial) { mutableStateOf(initial?.id ?: "") }
    var apiProtocol by remember(initial) { mutableStateOf(initial?.api ?: "openai-completions") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember(initial) { mutableStateOf("") }
    var clearApiKey by remember(initial) { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }
    var authHeader by remember(initial) { mutableStateOf(initial?.authHeader ?: false) }
    var headersText by remember(initial) {
        mutableStateOf(
            initial?.headers?.entries?.joinToString("\n") { "${it.key}: ${it.value}" } ?: "",
        )
    }

    val models =
        remember(initial) {
            mutableStateListOf<PiModelEntry>().apply {
                initial?.models?.let { addAll(it) }
            }
        }
    var newModelId by remember { mutableStateOf("") }
    var newModelReasoning by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<PiModelProviderTestResult?>(null) }

    fun parseHeaders(): Map<String, String> {
        val map = linkedMapOf<String, String>()
        headersText.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            val idx = line.indexOf(':').takeIf { it > 0 } ?: line.indexOf('=')
            if (idx > 0) {
                val k = line.substring(0, idx).trim()
                val v = line.substring(idx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        glassContainerColor = palette.chrome,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initial == null) "添加 Pi API 模型渠道" else "编辑 API 渠道「${initial.id}」",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )

            OutlinedTextField(
                value = providerId,
                onValueChange = { providerId = it },
                enabled = initial == null,
                label = { Text("渠道 ID *（字母/数字/._-）") },
                placeholder = { Text("例如 my-relay / deepseek / ollama") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("API 协议", style = MaterialTheme.typography.labelMedium, color = palette.secondaryText)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    "openai-completions",
                    "openai-responses",
                    "anthropic-messages",
                    "google-generative-ai",
                ).forEach { proto ->
                    FilterChip(
                        selected = apiProtocol == proto,
                        onClick = { apiProtocol = proto },
                        label = { Text(proto, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("服务地址 *") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    if (it.isNotBlank()) clearApiKey = false
                },
                label = {
                    Text(
                        if (initial?.hasApiKey == true) {
                            "API Key（已存 ${initial.apiKeyPreview ?: ""}，留空保留）"
                        } else {
                            "API Key 或 \$ENV_VAR"
                        },
                    )
                },
                placeholder = { Text("sk-... 或 !op read ... 或 \$OPENAI_API_KEY") },
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showApiKey = !showApiKey }) {
                        Text(if (showApiKey) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (initial?.hasApiKey == true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("清除已保存的 API Key", style = MaterialTheme.typography.bodySmall, color = palette.danger)
                    Switch(
                        checked = clearApiKey,
                        onCheckedChange = {
                            clearApiKey = it
                            if (it) apiKey = ""
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("使用 Authorization: Bearer 头", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Anthropic 中转站通常需要打开；原生官方接口可关闭",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
                Switch(checked = authHeader, onCheckedChange = { authHeader = it })
            }

            OutlinedTextField(
                value = headersText,
                onValueChange = { headersText = it },
                label = { Text("自定义请求头（可选，每行 Key: Value）") },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("模型列表 (${models.size})", style = MaterialTheme.typography.labelLarge)
                OutlinedButton(
                    onClick = {
                        testing = true
                        scope.launch {
                            onTest(
                                initial?.id ?: providerId.trim().ifBlank { null },
                                apiProtocol,
                                baseUrl.trim(),
                                if (clearApiKey) "" else apiKey.trim().ifBlank { null },
                                authHeader,
                                parseHeaders(),
                            ).onSuccess { res ->
                                testResult = res
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "测活请求失败", Toast.LENGTH_SHORT).show()
                            }
                            testing = false
                        }
                    },
                    enabled = !testing && baseUrl.isNotBlank(),
                ) {
                    if (testing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("测试并发现模型")
                }
            }

            testResult?.let { res ->
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (res.ok) palette.success.copy(alpha = 0.12f) else palette.dangerSoft)
                            .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text =
                            if (res.ok) {
                                "连接成功 (HTTP ${res.statusCode ?: 200}, ${res.latencyMs}ms)，发现 ${res.discoveredModels.size} 个模型"
                            } else {
                                "连接失败：${res.error ?: "HTTP ${res.statusCode}"}"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (res.ok) palette.foreground else palette.danger,
                    )
                    if (res.ok && res.discoveredModels.isNotEmpty()) {
                        Button(
                            onClick = {
                                val existingIds = models.mapTo(hashSetOf()) { it.id }
                                var added = 0
                                res.discoveredModels.forEach { d ->
                                    if (d.id !in existingIds) {
                                        models.add(d)
                                        existingIds.add(d.id)
                                        added++
                                    }
                                }
                                Toast.makeText(context, "已导入 $added 个新模型", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text("一键导入发现的模型 (${res.discoveredModels.size})")
                        }
                    }
                }
            }

            if (models.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    models.forEachIndexed { idx, m ->
                        FilterChip(
                            selected = true,
                            onClick = { models.removeAt(idx) },
                            label = {
                                Text(
                                    text = "${m.id} ×",
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newModelId,
                    onValueChange = { newModelId = it },
                    label = { Text("手动添加模型 ID") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val trimmed = newModelId.trim()
                        if (trimmed.isNotEmpty() && models.none { it.id == trimmed }) {
                            models.add(PiModelEntry(id = trimmed, reasoning = newModelReasoning))
                            newModelId = ""
                        }
                    },
                    enabled = newModelId.isNotBlank(),
                ) {
                    Text("添加")
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(checked = newModelReasoning, onCheckedChange = { newModelReasoning = it })
                Text("新添加模型支持推理 (reasoning)", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
            }

            Button(
                onClick = {
                    onSave(
                        providerId.trim(),
                        apiProtocol.trim(),
                        baseUrl.trim(),
                        apiKey.trim().ifBlank { null },
                        clearApiKey,
                        authHeader,
                        parseHeaders(),
                        models.toList(),
                    )
                },
                enabled = providerId.isNotBlank() && baseUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("保存并刷新模型目录")
            }
        }
    }
}
