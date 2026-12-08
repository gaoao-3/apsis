package dev.keycode.app.ui.components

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgyCapabilitiesOverview
import dev.keycode.app.data.AgyCustomizationItem
import dev.keycode.app.data.AgyMcpServerInfo
import dev.keycode.app.data.AgyPluginInfo
import dev.keycode.app.data.AgyStorageSummary
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch
import java.util.Locale

internal fun formatBytesCompact(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe < 1024L) return "${safe} B"
    val kb = safe / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

internal fun customizationKindLabel(kind: String): String =
    when (kind.lowercase(Locale.US)) {
        "rule" -> "规则"
        "skill" -> "技能"
        "hook" -> "Hook"
        "agent" -> "代理"
        "command" -> "命令"
        else -> kind
    }

internal fun filterAgyCustomizations(
    items: List<AgyCustomizationItem>,
    selectedKind: String?,
): List<AgyCustomizationItem> =
    if (selectedKind.isNullOrBlank()) {
        items
    } else {
        items.filter { it.kind.equals(selectedKind, ignoreCase = true) }
    }

internal fun parseArgsLine(raw: String): List<String> =
    raw.trim()
        .takeIf { it.isNotEmpty() }
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        ?: emptyList()

internal fun parseEnvLines(raw: String): Map<String, String> {
    val result = linkedMapOf<String, String>()
    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
        val idx = trimmed.indexOf('=')
        if (idx > 0) {
            val k = trimmed.substring(0, idx).trim()
            val v = trimmed.substring(idx + 1).trim()
            if (k.isNotEmpty()) result[k] = v
        }
    }
    return result
}

private enum class AgyCapTab(val label: String) {
    MCP("MCP"),
    PLUGINS("插件"),
    CUSTOMIZATIONS("规则技能"),
    STORAGE("存储 CLI"),
}

/**
 * Antigravity 能力中心底部抽屉：
 * 集中管理宿主机 agy 的 MCP 服务器、插件、工作区/全局规则技能、磁盘存储压缩与 CLI 更新日志。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityCapabilitiesSheet(
    store: KeyCodeStore,
    threadId: String? = null,
    cwd: String? = null,
    accountId: String? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var overview by remember { mutableStateOf<AgyCapabilitiesOverview?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableStateOf(AgyCapTab.MCP) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    // Mutation busy states
    var mutatingKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAddMcpForm by remember { mutableStateOf(false) }
    var pendingDeleteMcp by remember { mutableStateOf<AgyMcpServerInfo?>(null) }
    var selectedCustomKind by remember { mutableStateOf<String?>(null) }

    // Storage & CLI tab state
    var compacting by remember { mutableStateOf(false) }
    var compactOutput by remember { mutableStateOf<String?>(null) }
    var changelogExpanded by remember { mutableStateOf(false) }
    var changelogLoading by remember { mutableStateOf(false) }
    var changelogText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(threadId, cwd, accountId, reloadNonce) {
        loading = true
        errorMsg = null
        val creds = store.currentCreds()
        if (creds == null) {
            errorMsg = "未连接到开发主机"
            loading = false
            return@LaunchedEffect
        }
        runCatching {
            store.api.fetchAgyCapabilities(
                creds = creds,
                threadId = threadId,
                cwd = cwd,
                accountId = accountId,
            )
        }.onSuccess {
            overview = it
        }.onFailure { err ->
            errorMsg = err.message ?: "加载 Antigravity 能力中心失败"
        }
        loading = false
    }

    fun triggerReload() {
        reloadNonce++
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Antigravity 能力中心",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        overview?.cliVersion?.let { ver ->
                            AgyCapPill(
                                text = "v$ver",
                                color = palette.accent,
                                isRetro = isRetro,
                            )
                        }
                    }
                    val subtitle = buildString {
                        val ws = overview?.workspacePath?.substringAfterLast('/')
                        if (!ws.isNullOrBlank()) {
                            append("项目：$ws")
                        } else {
                            append("全局宿主机环境")
                        }
                        overview?.storage?.let { st ->
                            append(" · ${st.conversationCount} 会话 · ${formatBytesCompact(st.totalBytes)}")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        triggerReload()
                    },
                    enabled = !loading,
                ) {
                    if (loading) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = palette.secondaryText,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.secondaryText,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 4-Tab selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AgyCapTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val count = when (tab) {
                        AgyCapTab.MCP -> overview?.mcpServers?.size
                        AgyCapTab.PLUGINS -> overview?.plugins?.size
                        AgyCapTab.CUSTOMIZATIONS -> overview?.customizations?.size
                        AgyCapTab.STORAGE -> null
                    }
                    val label = if (count != null) "${tab.label} ($count)" else tab.label
                    val shape = RoundedCornerShape(if (isRetro) 4.dp else 999.dp)
                    val bg = when {
                        selected && isRetro -> palette.accent
                        selected -> palette.accent.copy(alpha = 0.16f)
                        isRetro -> retro.card
                        else -> palette.card
                    }
                    val borderColor = when {
                        selected -> palette.accent
                        isRetro -> retro.border
                        else -> palette.border
                    }
                    val textColor = when {
                        selected && isRetro -> Color.White
                        selected -> palette.accent
                        else -> palette.secondaryText
                    }
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(bg)
                            .border(if (isRetro) 1.25.dp else 0.75.dp, borderColor, shape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeTab = tab
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = textColor,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Content body
            val data = overview
            when {
                loading && data == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                            Text(
                                text = "正在读取宿主机 Antigravity 配置…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                    }
                }

                errorMsg != null && data == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = errorMsg ?: "加载失败",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.danger,
                            )
                            OutlinedButton(onClick = { triggerReload() }) {
                                Text("重试")
                            }
                        }
                    }
                }

                data != null -> {
                    when (activeTab) {
                        AgyCapTab.MCP -> {
                            AgyMcpTabContent(
                                modifier = Modifier.weight(1f),
                                servers = data.mcpServers,
                                mutatingKeys = mutatingKeys,
                                showAddForm = showAddMcpForm,
                                isRetro = isRetro,
                                onToggleAddForm = { showAddMcpForm = !showAddMcpForm },
                                onAddServer = { name, transport, commandOrUrl, args, env ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        val key = "add:$name"
                                        mutatingKeys = mutatingKeys + key
                                        runCatching {
                                            store.api.addAgyMcpServer(
                                                creds = creds,
                                                name = name,
                                                transport = transport,
                                                commandOrUrl = commandOrUrl,
                                                args = args,
                                                env = env,
                                            )
                                        }.onSuccess {
                                            showAddMcpForm = false
                                            Toast.makeText(context, "已添加 MCP：$name", Toast.LENGTH_SHORT).show()
                                            triggerReload()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "添加 MCP 失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                                onToggleServer = { server, enabled ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        val key = "mcp:${server.name}"
                                        mutatingKeys = mutatingKeys + key
                                        runCatching {
                                            store.api.toggleAgyMcpServer(creds, server.name, enabled)
                                        }.onSuccess {
                                            Toast.makeText(
                                                context,
                                                if (enabled) "已启用 ${server.name}" else "已停用 ${server.name}",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            triggerReload()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "切换失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                                onRequestDelete = { server -> pendingDeleteMcp = server },
                            )
                        }

                        AgyCapTab.PLUGINS -> {
                            AgyPluginsTabContent(
                                modifier = Modifier.weight(1f),
                                plugins = data.plugins,
                                mutatingKeys = mutatingKeys,
                                isRetro = isRetro,
                                onTogglePlugin = { plugin, enabled ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        val key = "plugin:${plugin.name}"
                                        mutatingKeys = mutatingKeys + key
                                        runCatching {
                                            store.api.toggleAgyPlugin(creds, plugin.name, enabled)
                                        }.onSuccess {
                                            Toast.makeText(
                                                context,
                                                if (enabled) "已启用插件 ${plugin.name}" else "已停用插件 ${plugin.name}",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            triggerReload()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "切换插件失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                            )
                        }

                        AgyCapTab.CUSTOMIZATIONS -> {
                            AgyCustomizationsTabContent(
                                modifier = Modifier.weight(1f),
                                items = data.customizations,
                                selectedKind = selectedCustomKind,
                                isRetro = isRetro,
                                onSelectKind = { selectedCustomKind = it },
                            )
                        }

                        AgyCapTab.STORAGE -> {
                            AgyStorageTabContent(
                                modifier = Modifier.weight(1f),
                                storage = data.storage,
                                homePath = data.homePath,
                                compacting = compacting,
                                compactOutput = compactOutput,
                                changelogExpanded = changelogExpanded,
                                changelogLoading = changelogLoading,
                                changelogText = changelogText,
                                isRetro = isRetro,
                                onRunCompact = { dryRun, undo ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        compacting = true
                                        runCatching {
                                            store.api.compactAgyConversations(
                                                creds = creds,
                                                threadId = threadId,
                                                dryRun = dryRun,
                                                undo = undo,
                                            )
                                        }.onSuccess { res ->
                                            compactOutput = res.output.ifBlank {
                                                when {
                                                    undo -> "已完成撤销恢复"
                                                    dryRun -> "预演完成（无变更）"
                                                    else -> "压缩完成"
                                                }
                                            }
                                            if (!dryRun) triggerReload()
                                        }.onFailure { err ->
                                            compactOutput = "执行失败：${err.message ?: "未知错误"}"
                                        }
                                        compacting = false
                                    }
                                },
                                onToggleChangelog = {
                                    val next = !changelogExpanded
                                    changelogExpanded = next
                                    if (next && changelogText == null && !changelogLoading) {
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            changelogLoading = true
                                            runCatching { store.api.fetchAgyChangelog(creds) }
                                                .onSuccess { changelogText = it.changelog }
                                                .onFailure { changelogText = "读取更新日志失败：${it.message}" }
                                            changelogLoading = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDeleteMcp?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMcp = null },
            title = { Text("移除 MCP 服务器？") },
            text = { Text("将从宿主机 Antigravity 配置中移除「${target.name}」。此操作不会删除本地二进制文件。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteMcp = null
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            val key = "mcp:${target.name}"
                            mutatingKeys = mutatingKeys + key
                            runCatching { store.api.removeAgyMcpServer(creds, target.name) }
                                .onSuccess {
                                    Toast.makeText(context, "已移除 MCP：${target.name}", Toast.LENGTH_SHORT).show()
                                    triggerReload()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "移除失败", Toast.LENGTH_SHORT).show()
                                }
                            mutatingKeys = mutatingKeys - key
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMcp = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgyMcpTabContent(
    modifier: Modifier,
    servers: List<AgyMcpServerInfo>,
    mutatingKeys: Set<String>,
    showAddForm: Boolean,
    isRetro: Boolean,
    onToggleAddForm: () -> Unit,
    onAddServer: (name: String, transport: String, commandOrUrl: String, args: List<String>, env: Map<String, String>) -> Unit,
    onToggleServer: (AgyMcpServerInfo, Boolean) -> Unit,
    onRequestDelete: (AgyMcpServerInfo) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var nameDraft by remember { mutableStateOf("") }
    var transportDraft by remember { mutableStateOf("stdio") }
    var commandDraft by remember { mutableStateOf("") }
    var argsDraft by remember { mutableStateOf("") }
    var envDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "mcp-toolbar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已配置 MCP 服务器（密钥值自动脱敏）",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                )
                OutlinedButton(
                    onClick = onToggleAddForm,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = if (showAddForm) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddForm) "收起" else "添加 MCP", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (showAddForm) {
            item(key = "mcp-add-form") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard(accentBorder = palette.accent)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "新增 MCP 服务器",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("stdio" to "STDIO 命令", "http" to "HTTP URL").forEach { (id, label) ->
                            val selected = transportDraft == id
                            val shape = RoundedCornerShape(if (isRetro) 4.dp else 999.dp)
                            Box(
                                modifier = Modifier
                                    .clip(shape)
                                    .background(if (selected) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                                    .border(1.dp, if (selected) palette.accent else palette.border, shape)
                                    .clickable { transportDraft = id }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) palette.accent else palette.secondaryText,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("名称（如 context7）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = commandDraft,
                        onValueChange = { commandDraft = it },
                        label = { Text(if (transportDraft == "http") "服务 URL" else "执行命令（如 npx / uvx）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (transportDraft == "stdio") {
                        OutlinedTextField(
                            value = argsDraft,
                            onValueChange = { argsDraft = it },
                            label = { Text("启动参数（空格分隔，可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = envDraft,
                        onValueChange = { envDraft = it },
                        label = { Text("环境变量（每行 KEY=VALUE，可选）") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val submitting = mutatingKeys.any { it.startsWith("add:") }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            enabled = !submitting && nameDraft.isNotBlank() && commandDraft.isNotBlank(),
                            onClick = {
                                val nm = nameDraft.trim()
                                val cmd = commandDraft.trim()
                                val parsedArgs = if (transportDraft == "stdio") parseArgsLine(argsDraft) else emptyList()
                                val parsedEnv = parseEnvLines(envDraft)
                                onAddServer(nm, transportDraft, cmd, parsedArgs, parsedEnv)
                            },
                        ) {
                            Text(if (submitting) "保存中…" else "保存到 agy")
                        }
                    }
                }
            }
        }

        if (servers.isEmpty()) {
            item(key = "mcp-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前未配置任何 MCP 服务器。\n点右上角「添加 MCP」可快速接入 STDIO 或 HTTP 工具。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            }
        } else {
            items(servers, key = { "${it.source}:${it.name}" }) { server ->
                val busy = "mcp:${server.name}" in mutatingKeys
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = server.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                AgyCapPill(
                                    text = server.transport.uppercase(Locale.US),
                                    color = if (server.transport == "plugin") palette.secondaryText else palette.accent,
                                    isRetro = isRetro,
                                )
                                if (server.source.startsWith("plugin:")) {
                                    AgyCapPill(
                                        text = server.source.removePrefix("plugin:"),
                                        color = palette.success,
                                        isRetro = isRetro,
                                    )
                                }
                            }
                        }
                        if (!server.readOnly) {
                            IconButton(
                                onClick = { onRequestDelete(server) },
                                enabled = !busy,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除",
                                    tint = palette.danger.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Switch(
                            checked = server.enabled,
                            onCheckedChange = { next -> onToggleServer(server, next) },
                            enabled = !server.readOnly && !busy,
                        )
                    }
                    if (server.commandOrUrl.isNotBlank()) {
                        val cmdLine = buildString {
                            append(server.commandOrUrl)
                            if (server.args.isNotEmpty()) {
                                append(' ')
                                append(server.args.joinToString(" "))
                            }
                        }
                        Text(
                            text = cmdLine,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                            ),
                            color = palette.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (server.readOnly) {
                        Text(
                            text = "由插件托管提供，请在「插件」标签页开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    if (server.envKeys.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            server.envKeys.forEach { k ->
                                AgyCapPill(
                                    text = "ENV:$k",
                                    color = palette.warning,
                                    isRetro = isRetro,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgyPluginsTabContent(
    modifier: Modifier,
    plugins: List<AgyPluginInfo>,
    mutatingKeys: Set<String>,
    isRetro: Boolean,
    onTogglePlugin: (AgyPluginInfo, Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (plugins.isEmpty()) {
            item(key = "plugins-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "未发现已安装的 Antigravity 插件。\n可在宿主机终端通过 `agy plugin install` 安装插件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            }
        } else {
            items(plugins, key = { it.name }) { plugin ->
                val busy = "plugin:${plugin.name}" in mutatingKeys
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = plugin.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (plugin.version.isNotBlank()) {
                                    AgyCapPill(
                                        text = "v${plugin.version}",
                                        color = palette.accent,
                                        isRetro = isRetro,
                                    )
                                }
                            }
                            if (plugin.source.isNotBlank()) {
                                Text(
                                    text = plugin.source,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Switch(
                            checked = plugin.enabled,
                            onCheckedChange = { next -> onTogglePlugin(plugin, next) },
                            enabled = !busy,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (plugin.skills.isNotEmpty()) {
                            AgyCapPill("技能 ${plugin.skills.size}", palette.accent, isRetro)
                        }
                        if (plugin.rules.isNotEmpty()) {
                            AgyCapPill("规则 ${plugin.rules.size}", palette.success, isRetro)
                        }
                        if (plugin.mcpServers.isNotEmpty()) {
                            AgyCapPill("MCP ${plugin.mcpServers.size}", palette.warning, isRetro)
                        }
                        if (plugin.hooks.isNotEmpty()) {
                            AgyCapPill("Hook ${plugin.hooks.size}", palette.secondaryText, isRetro)
                        }
                    }

                    val details = buildList {
                        if (plugin.skills.isNotEmpty()) add("Skills: ${plugin.skills.joinToString(", ")}")
                        if (plugin.rules.isNotEmpty()) add("Rules: ${plugin.rules.joinToString(", ")}")
                        if (plugin.mcpServers.isNotEmpty()) add("MCP: ${plugin.mcpServers.joinToString(", ")}")
                    }
                    if (details.isNotEmpty()) {
                        Text(
                            text = details.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgyCustomizationsTabContent(
    modifier: Modifier,
    items: List<AgyCustomizationItem>,
    selectedKind: String?,
    isRetro: Boolean,
    onSelectKind: (String?) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val filtered = remember(items, selectedKind) { filterAgyCustomizations(items, selectedKind) }
    val workspaceItems = remember(filtered) { filtered.filter { it.scope == "workspace" } }
    val globalItems = remember(filtered) { filtered.filter { it.scope != "workspace" } }

    val filterOptions = listOf(
        null to "全部",
        "rule" to "规则",
        "skill" to "技能",
        "agent" to "代理",
        "command" to "命令",
        "hook" to "Hook",
    )

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "custom-filter-row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                filterOptions.forEach { (kindKey, label) ->
                    val active = selectedKind == kindKey
                    val shape = RoundedCornerShape(if (isRetro) 4.dp else 999.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                            .border(1.dp, if (active) palette.accent else palette.border, shape)
                            .clickable { onSelectKind(kindKey) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (active) palette.accent else palette.secondaryText,
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "custom-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前筛选下未发现规则、技能或自定义配置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            }
        }

        if (workspaceItems.isNotEmpty()) {
            item(key = "hdr-workspace") {
                Text(
                    text = "当前项目 Workspace (${workspaceItems.size})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.accent,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(workspaceItems, key = { "ws:${it.path}:${it.name}" }) { item ->
                AgyCustomizationCard(item = item, isRetro = isRetro)
            }
        }

        if (globalItems.isNotEmpty()) {
            item(key = "hdr-global") {
                Text(
                    text = "全局 ~/.gemini (${globalItems.size})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.secondaryText,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(globalItems, key = { "gl:${it.path}:${it.name}" }) { item ->
                AgyCustomizationCard(item = item, isRetro = isRetro)
            }
        }
    }
}

@Composable
private fun AgyCustomizationCard(
    item: AgyCustomizationItem,
    isRetro: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    val kindColor = when (item.kind.lowercase(Locale.US)) {
        "rule" -> palette.success
        "skill" -> palette.accent
        "hook" -> palette.warning
        "agent" -> palette.accent
        else -> palette.secondaryText
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard()
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AgyCapPill(
                text = customizationKindLabel(item.kind),
                color = kindColor,
                isRetro = isRetro,
            )
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatBytesCompact(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = palette.mutedText,
            )
        }
        if (item.description.isNotBlank()) {
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = item.path,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
            ),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AgyStorageTabContent(
    modifier: Modifier,
    storage: AgyStorageSummary,
    homePath: String,
    compacting: Boolean,
    compactOutput: String?,
    changelogExpanded: Boolean,
    changelogLoading: Boolean,
    changelogText: String?,
    isRetro: Boolean,
    onRunCompact: (dryRun: Boolean, undo: Boolean) -> Unit,
    onToggleChangelog: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "storage-summary") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Antigravity 会话存储概览",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StorageMetricItem("磁盘占用", formatBytesCompact(storage.totalBytes), palette.accent)
                    StorageMetricItem("会话总数", "${storage.conversationCount}", palette.foreground)
                    StorageMetricItem("子代理", "${storage.subagentCount}", palette.secondaryText)
                }
                if (homePath.isNotBlank()) {
                    Text(
                        text = "数据目录：$homePath/.gemini/antigravity-cli",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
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
                        onClick = { onRunCompact(true, false) },
                        enabled = !compacting,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (compacting) "执行中…" else "预演压缩", maxLines = 1)
                    }
                    Button(
                        onClick = { onRunCompact(false, false) },
                        enabled = !compacting,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (compacting) "压缩中…" else "压缩闲置会话", maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { onRunCompact(false, true) },
                        enabled = !compacting,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("撤销上次压缩 (--undo)", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (!compactOutput.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 10.dp))
                            .background(palette.canvas)
                            .border(0.75.dp, palette.border, RoundedCornerShape(if (isRetro) 4.dp else 10.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = compactOutput,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            color = palette.foreground,
                        )
                    }
                }
            }
        }

        if (storage.topConversations.isNotEmpty()) {
            item(key = "top-convs-hdr") {
                Text(
                    text = "体积最大的会话 (Top ${storage.topConversations.size})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.secondaryText,
                )
            }
            items(storage.topConversations, key = { it.id }) { conv ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = conv.title.ifBlank { conv.id.take(12) },
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (conv.isSubagent) {
                                AgyCapPill("子代理", palette.secondaryText, isRetro)
                            }
                        }
                        Text(
                            text = conv.id.take(16) + (conv.updatedAt?.let { " · ${it.take(10)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = formatBytesCompact(conv.sizeBytes),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.accent,
                    )
                }
            }
        }

        item(key = "agy-changelog") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleChangelog),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Antigravity CLI 更新日志 (agy changelog)",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Icon(
                        imageVector = if (changelogExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.secondaryText,
                    )
                }
                AnimatedVisibility(visible = changelogExpanded) {
                    when {
                        changelogLoading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "正在读取 agy changelog…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }
                        !changelogText.isNullOrBlank() -> {
                            Text(
                                text = changelogText.take(6000),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                ),
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageMetricItem(
    label: String,
    value: String,
    valueColor: Color,
) {
    val palette = LocalKeyCodePalette.current
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = valueColor,
        )
    }
}

@Composable
private fun AgyCapPill(
    text: String,
    color: Color,
    isRetro: Boolean,
) {
    val shape = RoundedCornerShape(if (isRetro) 3.dp else 999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(color.copy(alpha = 0.14f))
            .border(0.75.dp, color.copy(alpha = 0.45f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
            ),
            color = color,
            maxLines = 1,
        )
    }
}
