package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.AgyCapabilitiesOverview
import dev.keycode.app.data.AgyCustomizationContentResponse
import dev.keycode.app.data.AgyCustomizationItem
import dev.keycode.app.data.AgyMcpServerInfo
import dev.keycode.app.data.AgyPluginInfo
import dev.keycode.app.data.AgyStorageReclaimPolicy
import dev.keycode.app.data.AgyStorageReclaimRunResult
import dev.keycode.app.data.AgyStorageSummary
import dev.keycode.app.data.AgyStoredConversationInfo
import dev.keycode.app.data.HubMarketplaceCatalog
import dev.keycode.app.data.HubMarketplaceItem
import dev.keycode.app.data.HubPermissionsState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch
import java.util.Locale

private object AgyCapabilitiesOverviewCache {
    private val map = LinkedHashMap<String, AgyCapabilitiesOverview>(16, 0.75f, true)

    @Synchronized
    fun get(key: String): AgyCapabilitiesOverview? = map[key]

    @Synchronized
    fun put(key: String, value: AgyCapabilitiesOverview) {
        map[key] = value
        while (map.size > 16) {
            val oldest = map.entries.firstOrNull()?.key ?: break
            map.remove(oldest)
        }
    }
}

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

internal fun customizationScopeLabel(scope: String): String =
    when (scope.lowercase(Locale.US)) {
        "workspace" -> "项目"
        "global" -> "全局"
        "plugin" -> "插件"
        "builtin" -> "内置"
        else -> scope
    }

internal fun filterAgyCustomizations(
    items: List<AgyCustomizationItem>,
    selectedKind: String?,
    query: String = "",
): List<AgyCustomizationItem> {
    val q = query.trim().lowercase(Locale.US)
    return items.filter { item ->
        val kindOk = selectedKind.isNullOrBlank() || item.kind.equals(selectedKind, ignoreCase = true)
        val queryOk = q.isEmpty() ||
            item.name.lowercase(Locale.US).contains(q) ||
            item.description.lowercase(Locale.US).contains(q) ||
            item.path.lowercase(Locale.US).contains(q)
        kindOk && queryOk
    }
}

internal fun trimChangelogAtLineBoundary(raw: String, maxChars: Int = 8000): String {
    if (raw.length <= maxChars) return raw
    val slice = raw.substring(0, maxChars)
    val lastNewline = slice.lastIndexOf('\n')
    val clean = if (lastNewline > maxChars / 2) slice.substring(0, lastNewline) else slice
    return "$clean\n\n…（已截断，完整日志可在宿主机运行 agy changelog 查看）"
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

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制：$label", Toast.LENGTH_SHORT).show()
}

private enum class AgyCapTab(val label: String) {
    MCP("MCP"),
    PLUGINS("已装"),
    MARKETPLACE("商店"),
    CUSTOMIZATIONS("规则技能"),
    STORAGE("权限存储"),
}

private data class CustomizationModalRequest(
    val path: String,
    val title: String,
    val kind: String,
    val scope: String,
    val editable: Boolean,
    val isCreateNew: Boolean = false,
    val initialContent: String = "",
)

/**
 * Antigravity 能力中心底部抽屉：
 * 集中管理宿主机 agy 的 MCP 服务器、插件、工作区/全局/插件/内置规则技能（支持全文预览与在线编辑）、
 * 托管运行时会话存储压缩与 CLI 更新日志。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityCapabilitiesSheet(
    store: KeyCodeStore,
    threadId: String? = null,
    cwd: String? = null,
    accountId: String? = null,
    onAttachMcpResource: ((dev.keycode.app.data.HubMcpResourceInfo) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val initialThreadAccount = remember(threadId, accountId, state.threads) {
        accountId ?: threadId?.let { tid -> state.threads.find { it.id == tid }?.agyAccount }
    }
    var selectedAccountId by remember(threadId, accountId) { mutableStateOf(initialThreadAccount) }

    val activeCreds = store.currentCreds()
    val cacheKey = remember(activeCreds?.baseUrl, threadId, cwd, selectedAccountId) {
        "${activeCreds?.baseUrl.orEmpty()}|${threadId.orEmpty()}|${cwd.orEmpty()}|${selectedAccountId.orEmpty()}"
    }

    var overview by remember(cacheKey) { mutableStateOf(AgyCapabilitiesOverviewCache.get(cacheKey)) }
    var loading by remember(cacheKey) { mutableStateOf(overview == null) }
    var refreshing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableStateOf(AgyCapTab.MCP) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var forceNextReload by remember { mutableStateOf(false) }

    // Mutation busy states
    var mutatingKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAddMcpForm by remember { mutableStateOf(false) }
    var mcpFormResetNonce by remember { mutableIntStateOf(0) }
    var pendingDeleteMcp by remember { mutableStateOf<AgyMcpServerInfo?>(null) }

    // Customizations tab state
    var selectedCustomKind by remember { mutableStateOf<String?>(null) }
    var customSearchQuery by remember { mutableStateOf("") }
    var builtinExpanded by remember { mutableStateOf(false) }
    var viewingCustom by remember { mutableStateOf<CustomizationModalRequest?>(null) }

    // Storage & CLI tab state
    var compactingAll by remember { mutableStateOf(false) }
    var compactingSessionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmCompactAll by remember { mutableStateOf(false) }
    var compactOutput by remember { mutableStateOf<String?>(null) }
    var reclaimPolicy by remember(cacheKey) { mutableStateOf(overview?.storage?.reclaimPolicy ?: AgyStorageReclaimPolicy()) }
    var reclaimSaving by remember { mutableStateOf(false) }
    var reclaimRunning by remember { mutableStateOf(false) }
    var reclaimResult by remember(cacheKey) { mutableStateOf<AgyStorageReclaimRunResult?>(null) }
    var confirmReclaimNow by remember { mutableStateOf(false) }
    var changelogExpanded by remember { mutableStateOf(false) }
    var changelogLoading by remember { mutableStateOf(false) }
    var changelogText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(overview?.storage?.reclaimPolicy) {
        overview?.storage?.reclaimPolicy?.let { reclaimPolicy = it }
    }

    // Hub Marketplace & Permissions state
    var marketplaceCatalog by remember(cacheKey) { mutableStateOf<HubMarketplaceCatalog?>(null) }
    var marketplaceLoading by remember { mutableStateOf(false) }
    var marketplaceError by remember { mutableStateOf<String?>(null) }
    var marketplaceReloadNonce by remember { mutableIntStateOf(0) }
    var forceMarketplaceReload by remember { mutableStateOf(false) }
    var viewingMarketplaceItem by remember { mutableStateOf<HubMarketplaceItem?>(null) }
    var showCustomMarketplacesDialog by remember { mutableStateOf(false) }
    var customMarketplaceBusy by remember { mutableStateOf(false) }
    var viewingPluginReadme by remember { mutableStateOf<AgyPluginInfo?>(null) }
    var pendingUninstallPlugin by remember { mutableStateOf<AgyPluginInfo?>(null) }
    var hubPermissions by remember(cacheKey) { mutableStateOf<HubPermissionsState?>(null) }
    var permissionsLoading by remember { mutableStateOf(false) }
    var permissionsUpdating by remember { mutableStateOf(false) }
    var permissionsReloadNonce by remember { mutableIntStateOf(0) }
    var hubOrchestrator by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubOrchestratorSettingsState?>(null) }
    var orchestratorLoading by remember { mutableStateOf(false) }
    var orchestratorUpdating by remember { mutableStateOf(false) }
    var orchestratorReloadNonce by remember { mutableIntStateOf(0) }
    var oauthTarget by remember { mutableStateOf<HubOAuthTarget?>(null) }
    var liveBackgroundTasks by remember(cacheKey) { mutableStateOf<List<dev.keycode.app.data.HubBackgroundTaskInfo>?>(null) }
    var bgTasksLoading by remember { mutableStateOf(false) }

    // Milestone 3: Cloud MCP Catalog (99 templates) & Live MCP Resources
    var marketplaceSubTab by remember(cacheKey) { mutableStateOf("plugins") } // "plugins" | "cloud_mcp"
    var cloudMcpCatalog by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubCloudMcpCatalog?>(null) }
    var cloudMcpLoading by remember { mutableStateOf(false) }
    var cloudMcpError by remember { mutableStateOf<String?>(null) }
    var cloudMcpReloadNonce by remember { mutableIntStateOf(0) }
    var forceCloudMcpReload by remember { mutableStateOf(false) }
    var pendingInstallCloudMcp by remember { mutableStateOf<dev.keycode.app.data.HubCloudMcpItem?>(null) }
    var mcpResources by remember(cacheKey) { mutableStateOf<List<dev.keycode.app.data.HubMcpResourceInfo>>(emptyList()) }
    var mcpResourcesHubConnected by remember(cacheKey) { mutableStateOf(false) }
    var mcpResourcesLoading by remember { mutableStateOf(false) }
    var mcpResourcesReloadNonce by remember { mutableIntStateOf(0) }
    var previewingMcpResource by remember { mutableStateOf<dev.keycode.app.data.HubMcpResourceInfo?>(null) }

    // Milestone 4: Control Plane, 20K Token Base, Build-with-Google & Live Diagnostics
    var controlPlaneState by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubControlPlaneSettingsState?>(null) }
    var controlPlaneLoading by remember { mutableStateOf(false) }
    var controlPlaneUpdating by remember { mutableStateOf(false) }
    var controlPlaneReloadNonce by remember { mutableIntStateOf(0) }
    var tokenBaseAudit by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubTokenBaseAudit?>(null) }
    var tokenBaseLoading by remember { mutableStateOf(false) }
    var tokenBaseReloadNonce by remember { mutableIntStateOf(0) }
    var buildWithGoogle by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubBuildWithGoogleCatalog?>(null) }
    var buildWithGoogleLoading by remember { mutableStateOf(false) }
    var buildWithGoogleReloadNonce by remember { mutableIntStateOf(0) }
    var hubDiagnostics by remember(cacheKey) { mutableStateOf<dev.keycode.app.data.HubDiagnosticsSnapshot?>(null) }
    var diagnosticsLoading by remember { mutableStateOf(false) }
    var diagnosticsReloadNonce by remember { mutableIntStateOf(0) }
    var showNativeMemorySheet by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab, cacheKey, controlPlaneReloadNonce) {
        if (activeTab != AgyCapTab.STORAGE && controlPlaneReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        controlPlaneLoading = true
        runCatching { store.api.fetchHubControlPlaneSettings(creds) }
            .onSuccess { controlPlaneState = it }
        controlPlaneLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, tokenBaseReloadNonce) {
        if (activeTab != AgyCapTab.CUSTOMIZATIONS && tokenBaseReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        tokenBaseLoading = true
        runCatching { store.api.fetchHubTokenBase(creds, cwd = overview?.workspacePath ?: cwd) }
            .onSuccess { tokenBaseAudit = it }
        tokenBaseLoading = false
    }

    LaunchedEffect(activeTab, marketplaceSubTab, cacheKey, buildWithGoogleReloadNonce) {
        if (activeTab != AgyCapTab.MARKETPLACE || marketplaceSubTab != "plugins") {
            if (buildWithGoogleReloadNonce == 0) return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: return@LaunchedEffect
        if (buildWithGoogle != null && buildWithGoogleReloadNonce == 0) return@LaunchedEffect
        buildWithGoogleLoading = true
        runCatching { store.api.fetchHubBuildWithGoogle(creds) }
            .onSuccess { buildWithGoogle = it }
        buildWithGoogleLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, diagnosticsReloadNonce) {
        if (activeTab != AgyCapTab.STORAGE && diagnosticsReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        diagnosticsLoading = true
        runCatching { store.api.fetchHubDiagnostics(creds) }
            .onSuccess { hubDiagnostics = it }
        diagnosticsLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, mcpResourcesReloadNonce) {
        if (activeTab != AgyCapTab.MCP && mcpResourcesReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        mcpResourcesLoading = true
        runCatching { store.api.fetchHubMcpResources(creds) }
            .onSuccess { res ->
                mcpResources = res.resources
                mcpResourcesHubConnected = res.hubConnected
            }
        mcpResourcesLoading = false
    }

    LaunchedEffect(activeTab, marketplaceSubTab, cacheKey, cloudMcpReloadNonce) {
        if (activeTab != AgyCapTab.MARKETPLACE || marketplaceSubTab != "cloud_mcp") {
            if (cloudMcpReloadNonce == 0) return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: return@LaunchedEffect
        val force = forceCloudMcpReload
        forceCloudMcpReload = false
        if (!force && cloudMcpCatalog != null && cloudMcpReloadNonce == 0) return@LaunchedEffect
        cloudMcpLoading = true
        cloudMcpError = null
        runCatching { store.api.fetchHubCloudMcpCatalog(creds, force = force) }
            .onSuccess { cloudMcpCatalog = it }
            .onFailure { cloudMcpError = it.message ?: "加载云端 MCP 市场失败" }
        cloudMcpLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, marketplaceReloadNonce) {
        if (activeTab != AgyCapTab.MARKETPLACE && marketplaceReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        val force = forceMarketplaceReload
        forceMarketplaceReload = false
        if (!force && marketplaceCatalog != null && marketplaceReloadNonce == 0) return@LaunchedEffect
        marketplaceLoading = true
        marketplaceError = null
        runCatching { store.api.fetchHubMarketplace(creds, force = force) }
            .onSuccess { marketplaceCatalog = it }
            .onFailure { marketplaceError = it.message ?: "加载插件商店失败" }
        marketplaceLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, permissionsReloadNonce) {
        if (activeTab != AgyCapTab.STORAGE && permissionsReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        permissionsLoading = true
        runCatching { store.api.fetchHubPermissions(creds) }
            .onSuccess { hubPermissions = it }
        permissionsLoading = false
    }

    LaunchedEffect(activeTab, cacheKey, orchestratorReloadNonce) {
        if (activeTab != AgyCapTab.STORAGE && orchestratorReloadNonce == 0) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        orchestratorLoading = true
        runCatching {
            store.api.fetchHubOrchestratorSettings(creds, force = orchestratorReloadNonce > 0)
        }.onSuccess { hubOrchestrator = it }
        orchestratorLoading = false
    }

    LaunchedEffect(cacheKey, reloadNonce) {
        val cached = AgyCapabilitiesOverviewCache.get(cacheKey)
        if (cached != null && overview == null) {
            overview = cached
        }
        loading = overview == null
        refreshing = true
        errorMsg = null
        val creds = store.currentCreds()
        if (creds == null) {
            errorMsg = "未连接到开发主机"
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        val force = forceNextReload
        forceNextReload = false
        runCatching {
            store.api.fetchAgyCapabilities(
                creds = creds,
                threadId = threadId,
                cwd = cwd,
                accountId = selectedAccountId,
                force = force,
            )
        }.onSuccess { fetched ->
            AgyCapabilitiesOverviewCache.put(cacheKey, fetched)
            overview = fetched
        }.onFailure { err ->
            errorMsg = err.message ?: "加载 Antigravity 能力中心失败"
        }
        loading = false
        refreshing = false
    }

    fun triggerReload(force: Boolean = false) {
        forceNextReload = force
        reloadNonce++
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
        ) {
            // Header（简洁不拥挤，版本号并入副标题行）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Antigravity 能力中心",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildString {
                        overview?.cliVersion?.let { ver ->
                            append("agy v$ver · ")
                        }
                        if (overview?.hubConnected == true) {
                            append("Hub 直连 · ")
                        }
                        val ws = overview?.workspacePath?.substringAfterLast('/')
                        if (!ws.isNullOrBlank()) {
                            append("项目：$ws")
                        } else {
                            append("全局环境")
                        }
                        overview?.storage?.let { st ->
                            append(" · ${st.conversationCount} 会话 · ${formatBytesCompact(st.totalBytes)}")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        triggerReload(force = true)
                        if (activeTab == AgyCapTab.MARKETPLACE) {
                            forceMarketplaceReload = true
                            marketplaceReloadNonce++
                            buildWithGoogleReloadNonce++
                        } else if (activeTab == AgyCapTab.CUSTOMIZATIONS) {
                            tokenBaseReloadNonce++
                        } else if (activeTab == AgyCapTab.STORAGE) {
                            permissionsReloadNonce++
                            controlPlaneReloadNonce++
                            diagnosticsReloadNonce++
                        }
                    },
                    enabled = !refreshing && !marketplaceLoading,
                ) {
                    if (refreshing || marketplaceLoading) {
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

            // 5-Tab selector（静墨低对比选中态）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                AgyCapTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val count = when (tab) {
                        AgyCapTab.MCP -> overview?.mcpServers?.size
                        AgyCapTab.PLUGINS -> overview?.plugins?.size
                        AgyCapTab.MARKETPLACE -> marketplaceCatalog?.totalCount?.takeIf { it > 0 }
                        AgyCapTab.CUSTOMIZATIONS -> overview?.customizations?.size
                        AgyCapTab.STORAGE -> null
                    }
                    val label = if (count != null) "${tab.label} $count" else tab.label
                    val shape = RoundedCornerShape(999.dp)
                    val bg = if (selected) palette.selected else palette.well
                    val borderColor = if (selected) palette.border else palette.hairline
                    val textColor = if (selected) palette.foreground else palette.secondaryText
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(bg)
                            .border(0.75.dp, borderColor, shape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeTab = tab
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                fontFeatureSettings = "tnum",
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
                            OutlinedButton(onClick = { triggerReload(force = true) }) {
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
                                formResetNonce = mcpFormResetNonce,
                                onToggleAddForm = { showAddMcpForm = !showAddMcpForm },
                                onJumpToPlugins = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTab = AgyCapTab.PLUGINS
                                },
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
                                            mcpFormResetNonce++
                                            showAddMcpForm = false
                                            Toast.makeText(context, "已添加 MCP：$name", Toast.LENGTH_SHORT).show()
                                            triggerReload(force = true)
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
                                            store.api.toggleAgyMcpServer(
                                                creds = creds,
                                                name = server.name,
                                                enabled = enabled,
                                                hubServerName = server.hubServerName,
                                            )
                                        }.onSuccess {
                                            Toast.makeText(
                                                context,
                                                if (enabled) "已启用 ${server.name}" else "已停用 ${server.name}",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            triggerReload(force = true)
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "切换失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                                onOpenOAuth = { server ->
                                    oauthTarget = HubOAuthTarget.McpServer(
                                        displayName = server.name,
                                        hubServerName = server.hubServerName ?: server.name,
                                        hasAuthToken = server.hasAuthToken,
                                        initialAuthUrl = server.authUrl,
                                    )
                                },
                                onRequestDelete = { server -> pendingDeleteMcp = server },
                                mcpResources = mcpResources,
                                mcpResourcesLoading = mcpResourcesLoading,
                                hubConnected = data.hubConnected || mcpResourcesHubConnected,
                                onRefreshResources = { mcpResourcesReloadNonce++ },
                                onSelectResource = { res -> previewingMcpResource = res },
                            )
                        }

                        AgyCapTab.PLUGINS -> {
                            AgyPluginsTabContent(
                                modifier = Modifier.weight(1f),
                                plugins = data.plugins,
                                authProviders = data.authProviders,
                                hubConnected = data.hubConnected,
                                mutatingKeys = mutatingKeys,
                                onOpenMarketplace = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTab = AgyCapTab.MARKETPLACE
                                },
                                onOpenPluginAuth = { provider ->
                                    oauthTarget = HubOAuthTarget.PluginProvider(provider)
                                },
                                onOpenReadme = { plugin -> viewingPluginReadme = plugin },
                                onUpgradePlugin = { plugin ->
                                    val mpId = plugin.marketplaceId ?: return@AgyPluginsTabContent
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        val key = "plugin:${plugin.name}"
                                        mutatingKeys = mutatingKeys + key
                                        runCatching {
                                            store.api.installHubMarketplacePlugin(creds, mpId, isUpgrade = true)
                                        }.onSuccess {
                                            Toast.makeText(context, "已升级 ${plugin.displayName ?: plugin.name}", Toast.LENGTH_SHORT).show()
                                            triggerReload(force = true)
                                            forceMarketplaceReload = true
                                            marketplaceReloadNonce++
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "升级插件失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                                onRequestUninstall = { plugin -> pendingUninstallPlugin = plugin },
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
                                            triggerReload(force = true)
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "切换插件失败", Toast.LENGTH_SHORT).show()
                                        }
                                        mutatingKeys = mutatingKeys - key
                                    }
                                },
                            )
                        }

                        AgyCapTab.MARKETPLACE -> {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    listOf(
                                        "plugins" to "插件市场 (${marketplaceCatalog?.totalCount ?: 111})",
                                        "cloud_mcp" to "云端 MCP (${cloudMcpCatalog?.totalCount ?: 99})",
                                    ).forEach { (id, label) ->
                                        val active = marketplaceSubTab == id
                                        val shape = RoundedCornerShape(10.dp)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(shape)
                                                .background(if (active) palette.selected else palette.well)
                                                .border(
                                                    width = if (active) 1.dp else 0.75.dp,
                                                    color = if (active) palette.foreground else palette.hairline,
                                                    shape = shape,
                                                )
                                                .clickable { marketplaceSubTab = id }
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (active) palette.foreground else palette.secondaryText,
                                            )
                                        }
                                    }
                                }

                                if (marketplaceSubTab == "plugins") {
                                    HubMarketplaceTabContent(
                                        modifier = Modifier.weight(1f),
                                        catalog = marketplaceCatalog,
                                        loading = marketplaceLoading,
                                        errorMsg = marketplaceError,
                                        mutatingIds = mutatingKeys,
                                        buildWithGoogleHeader = {
                                            HubBuildWithGoogleStrip(
                                                catalog = buildWithGoogle,
                                                loading = buildWithGoogleLoading,
                                                mutatingIds = mutatingKeys,
                                                onInstall = { plugin ->
                                                    scope.launch {
                                                        val creds = store.currentCreds() ?: return@launch
                                                        val key = "bwg:${plugin.uid}"
                                                        mutatingKeys = mutatingKeys + key
                                                        runCatching {
                                                            store.api.installHubBuildWithGoogle(creds, plugin.uid)
                                                        }.onSuccess {
                                                            Toast.makeText(context, "已安装 Google 官方插件 ${plugin.name}", Toast.LENGTH_LONG).show()
                                                            triggerReload(force = true)
                                                            buildWithGoogleReloadNonce++
                                                        }.onFailure { err ->
                                                            Toast.makeText(context, err.message ?: "安装失败", Toast.LENGTH_LONG).show()
                                                        }
                                                        mutatingKeys = mutatingKeys - key
                                                    }
                                                },
                                            )
                                        },
                                        onRetry = {
                                            forceMarketplaceReload = true
                                            marketplaceReloadNonce++
                                            buildWithGoogleReloadNonce++
                                        },
                                        onInstallOrUpgrade = { item ->
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                mutatingKeys = mutatingKeys + item.id
                                                runCatching {
                                                    store.api.installHubMarketplacePlugin(
                                                        creds = creds,
                                                        id = item.id,
                                                        isUpgrade = item.updateAvailable,
                                                    )
                                                }.onSuccess { res ->
                                                    val msg = buildString {
                                                        append(if (res.isUpgrade) "已升级 " else "已安装 ")
                                                        append(item.displayName)
                                                        if (res.requiresOAuthHint) append("（如需 OAuth 授权请在详情中查看指引）")
                                                    }
                                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                    triggerReload(force = true)
                                                    forceMarketplaceReload = true
                                                    marketplaceReloadNonce++
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "安装失败", Toast.LENGTH_LONG).show()
                                                }
                                                mutatingKeys = mutatingKeys - item.id
                                            }
                                        },
                                        onOpenDetail = { item -> viewingMarketplaceItem = item },
                                        onOpenCustomMarketplaces = { showCustomMarketplacesDialog = true },
                                    )
                                } else {
                                    HubCloudMcpStoreContent(
                                        modifier = Modifier.weight(1f),
                                        catalog = cloudMcpCatalog,
                                        loading = cloudMcpLoading,
                                        errorMsg = cloudMcpError,
                                        mutatingIds = mutatingKeys,
                                        onRetry = {
                                            forceCloudMcpReload = true
                                            cloudMcpReloadNonce++
                                        },
                                        onInstallItem = { item ->
                                            if (item.variables.isNotEmpty()) {
                                                pendingInstallCloudMcp = item
                                            } else {
                                                scope.launch {
                                                    val creds = store.currentCreds() ?: return@launch
                                                    val key = "cloud-mcp:${item.id}"
                                                    mutatingKeys = mutatingKeys + key
                                                    runCatching {
                                                        store.api.installHubCloudMcpTemplate(creds, item.id)
                                                    }.onSuccess { res ->
                                                        val hint = if (res.requiresOAuth) "（请到 MCP 页点击去登录完成 OAuth）" else ""
                                                        Toast.makeText(context, "已安装 ${item.title}$hint", Toast.LENGTH_LONG).show()
                                                        triggerReload(force = true)
                                                        forceCloudMcpReload = true
                                                        cloudMcpReloadNonce++
                                                        mcpResourcesReloadNonce++
                                                    }.onFailure { err ->
                                                        Toast.makeText(context, err.message ?: "安装云端 MCP 失败", Toast.LENGTH_LONG).show()
                                                    }
                                                    mutatingKeys = mutatingKeys - key
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        AgyCapTab.CUSTOMIZATIONS -> {
                            AgyCustomizationsTabContent(
                                modifier = Modifier.weight(1f),
                                items = data.customizations,
                                workspacePath = data.workspacePath,
                                tokenBaseAudit = tokenBaseAudit,
                                tokenBaseLoading = tokenBaseLoading,
                                onRefreshTokenBase = { tokenBaseReloadNonce++ },
                                onOpenNativeMemory = if (data.hubConnected) ({ showNativeMemorySheet = true }) else null,
                                selectedKind = selectedCustomKind,
                                searchQuery = customSearchQuery,
                                builtinExpanded = builtinExpanded,
                                onSelectKind = { selectedCustomKind = it },
                                onSearchQueryChange = { customSearchQuery = it },
                                onToggleBuiltinExpanded = { builtinExpanded = !builtinExpanded },
                                onOpenItem = { item ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewingCustom = CustomizationModalRequest(
                                        path = item.path,
                                        title = item.name,
                                        kind = item.kind,
                                        scope = item.scope,
                                        editable = item.editable,
                                    )
                                },
                                onCreateWorkspaceGemini = { wsPath ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val targetPath = "${wsPath.trimEnd('/')}/GEMINI.md"
                                    viewingCustom = CustomizationModalRequest(
                                        path = targetPath,
                                        title = "GEMINI.md",
                                        kind = "rule",
                                        scope = "workspace",
                                        editable = true,
                                        isCreateNew = true,
                                        initialContent = "# 项目规则 (GEMINI.md)\n\n- 代码风格与架构约定：\n- 测试与构建命令：\n",
                                    )
                                },
                            )
                        }

                        AgyCapTab.STORAGE -> {
                            AgyStorageTabContent(
                                modifier = Modifier.weight(1f),
                                storage = data.storage,
                                homePath = data.homePath,
                                hubConnected = data.hubConnected,
                                backgroundTasks = liveBackgroundTasks ?: data.backgroundTasks,
                                bgTasksLoading = bgTasksLoading,
                                onRefreshBackgroundTasks = {
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        bgTasksLoading = true
                                        runCatching { store.api.fetchHubBackgroundTasks(creds) }
                                            .onSuccess { liveBackgroundTasks = it.tasks }
                                        bgTasksLoading = false
                                    }
                                },
                                hubPermissions = hubPermissions,
                                permissionsLoading = permissionsLoading,
                                permissionsUpdating = permissionsUpdating,
                                hubOrchestrator = hubOrchestrator,
                                orchestratorLoading = orchestratorLoading,
                                orchestratorUpdating = orchestratorUpdating,
                                onSelectOrchestratorMode = { mode ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        orchestratorUpdating = true
                                        runCatching {
                                            store.api.updateHubOrchestratorSettings(creds = creds, mode = mode)
                                        }.onSuccess { updated ->
                                            hubOrchestrator = updated
                                            Toast.makeText(
                                                context,
                                                if (mode == "custom") "已切换为自定义双模型" else "已恢复服务端默认编排",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新编排模式失败", Toast.LENGTH_SHORT).show()
                                        }
                                        orchestratorUpdating = false
                                    }
                                },
                                onSelectOrchestratorPlanner = { modelId ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        orchestratorUpdating = true
                                        runCatching {
                                            store.api.updateHubOrchestratorSettings(
                                                creds = creds,
                                                mode = "custom",
                                                plannerModelId = modelId,
                                                includePlanner = true,
                                            )
                                        }.onSuccess { updated ->
                                            hubOrchestrator = updated
                                            Toast.makeText(context, "已更新规划模型", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新规划模型失败", Toast.LENGTH_SHORT).show()
                                        }
                                        orchestratorUpdating = false
                                    }
                                },
                                onSelectOrchestratorExecutor = { modelId ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        orchestratorUpdating = true
                                        runCatching {
                                            store.api.updateHubOrchestratorSettings(
                                                creds = creds,
                                                mode = "custom",
                                                executorModelId = modelId,
                                                includeExecutor = true,
                                            )
                                        }.onSuccess { updated ->
                                            hubOrchestrator = updated
                                            Toast.makeText(context, "已更新执行模型", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新执行模型失败", Toast.LENGTH_SHORT).show()
                                        }
                                        orchestratorUpdating = false
                                    }
                                },
                                onRefreshOrchestrator = { orchestratorReloadNonce++ },
                                controlPlaneState = controlPlaneState,
                                controlPlaneLoading = controlPlaneLoading,
                                controlPlaneUpdating = controlPlaneUpdating,
                                onToggleAiCredits = { enabled ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        controlPlaneUpdating = true
                                        runCatching {
                                            store.api.updateHubControlPlaneSettings(creds, useAiCredits = enabled)
                                        }.onSuccess { controlPlaneState = it }
                                            .onFailure { Toast.makeText(context, it.message ?: "更新 AI Credits 失败", Toast.LENGTH_SHORT).show() }
                                        controlPlaneUpdating = false
                                    }
                                },
                                onSelectResponseLanguage = { code ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        controlPlaneUpdating = true
                                        runCatching {
                                            store.api.updateHubControlPlaneSettings(creds, responseLanguage = code)
                                        }.onSuccess { controlPlaneState = it }
                                            .onFailure { Toast.makeText(context, it.message ?: "更新语言偏好失败", Toast.LENGTH_SHORT).show() }
                                        controlPlaneUpdating = false
                                    }
                                },
                                onSelectQueueStrategy = { strategy ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        controlPlaneUpdating = true
                                        runCatching {
                                            store.api.updateHubControlPlaneSettings(creds, queuedMessageDeliveryStrategy = strategy)
                                        }.onSuccess { controlPlaneState = it }
                                            .onFailure { Toast.makeText(context, it.message ?: "更新队列策略失败", Toast.LENGTH_SHORT).show() }
                                        controlPlaneUpdating = false
                                    }
                                },
                                onRefreshControlPlane = { controlPlaneReloadNonce++ },
                                hubDiagnostics = hubDiagnostics,
                                diagnosticsLoading = diagnosticsLoading,
                                onRefreshDiagnostics = { diagnosticsReloadNonce++ },
                                onSelectPermissionPreset = { presetId ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        permissionsUpdating = true
                                        runCatching {
                                            store.api.updateHubPermissions(creds, globalPreset = presetId)
                                        }.onSuccess { updated ->
                                            hubPermissions = updated
                                            Toast.makeText(context, "已更新 Hub 全局权限预设", Toast.LENGTH_SHORT).show()
                                            triggerReload(force = false)
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新权限预设失败", Toast.LENGTH_LONG).show()
                                        }
                                        permissionsUpdating = false
                                    }
                                },
                                onSelectArtifactReviewMode = { mode ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        permissionsUpdating = true
                                        runCatching {
                                            store.api.updateHubPermissions(creds, artifactReviewMode = mode)
                                        }.onSuccess { updated ->
                                            hubPermissions = updated
                                            Toast.makeText(context, "已更新产物审阅策略", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新审阅策略失败", Toast.LENGTH_LONG).show()
                                        }
                                        permissionsUpdating = false
                                    }
                                },
                                onUpdatePermissionGrants = { nextGrants ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        permissionsUpdating = true
                                        runCatching {
                                            store.api.updateHubPermissions(creds, grants = nextGrants)
                                        }.onSuccess { updated ->
                                            hubPermissions = updated
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "更新细粒度规则失败", Toast.LENGTH_LONG).show()
                                        }
                                        permissionsUpdating = false
                                    }
                                },
                                onRevokePluginGrant = { grantId, pluginName ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        permissionsUpdating = true
                                        runCatching {
                                            store.api.revokeHubPluginGrant(creds, grantId, pluginName)
                                        }.onSuccess { updated ->
                                            hubPermissions = updated
                                            Toast.makeText(context, "已撤销插件权限", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "撤销失败", Toast.LENGTH_SHORT).show()
                                        }
                                        permissionsUpdating = false
                                    }
                                },
                                onRefreshPermissions = { permissionsReloadNonce++ },
                                reclaimPolicy = reclaimPolicy,
                                reclaimSaving = reclaimSaving,
                                reclaimRunning = reclaimRunning,
                                reclaimResult = reclaimResult,
                                onUpdateReclaimPolicy = { nextPolicy ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        reclaimPolicy = nextPolicy
                                        reclaimSaving = true
                                        runCatching {
                                            store.api.updateAgyStorageReclaimPolicy(creds, nextPolicy)
                                        }.onSuccess { saved ->
                                            reclaimPolicy = saved
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "保存回收策略失败", Toast.LENGTH_SHORT).show()
                                        }
                                        reclaimSaving = false
                                    }
                                },
                                onDryRunReclaim = {
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        reclaimRunning = true
                                        runCatching {
                                            store.api.runAgyStorageReclaim(creds, dryRun = true)
                                        }.onSuccess { res ->
                                            reclaimResult = res
                                            reclaimPolicy = res.policy
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "预演回收失败", Toast.LENGTH_LONG).show()
                                        }
                                        reclaimRunning = false
                                    }
                                },
                                onRequestReclaimNow = { confirmReclaimNow = true },
                                compactingAll = compactingAll,
                                compactingSessionIds = compactingSessionIds,
                                compactOutput = compactOutput,
                                changelogExpanded = changelogExpanded,
                                changelogLoading = changelogLoading,
                                changelogText = changelogText,
                                onDryRunAll = {
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        compactingAll = true
                                        runCatching {
                                            store.api.compactAgyConversations(
                                                creds = creds,
                                                threadId = threadId,
                                                accountId = selectedAccountId,
                                                scope = "all",
                                                dryRun = true,
                                            )
                                        }.onSuccess { res ->
                                            compactOutput = res.output.ifBlank { "预演完成（当前无需要压缩的闲置会话）" }
                                        }.onFailure { err ->
                                            compactOutput = "预演失败：${err.message ?: "未知错误"}"
                                        }
                                        compactingAll = false
                                    }
                                },
                                onRequestCompactAll = { confirmCompactAll = true },
                                onUndoCompact = {
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        compactingAll = true
                                        runCatching {
                                            store.api.compactAgyConversations(
                                                creds = creds,
                                                threadId = threadId,
                                                accountId = selectedAccountId,
                                                scope = "all",
                                                undo = true,
                                            )
                                        }.onSuccess { res ->
                                            compactOutput = res.output.ifBlank { "已完成撤销恢复" }
                                            triggerReload(force = false)
                                        }.onFailure { err ->
                                            compactOutput = "撤销失败：${err.message ?: "未知错误"}"
                                        }
                                        compactingAll = false
                                    }
                                },
                                onCompactSingle = { conv ->
                                    scope.launch {
                                        val creds = store.currentCreds() ?: return@launch
                                        compactingSessionIds = compactingSessionIds + conv.id
                                        runCatching {
                                            store.api.compactAgyConversations(
                                                creds = creds,
                                                threadId = threadId,
                                                accountId = selectedAccountId,
                                                sessionIds = listOf(conv.id),
                                                dryRun = false,
                                            )
                                        }.onSuccess { res ->
                                            compactOutput = "[${conv.title.ifBlank { conv.id.take(8) }}]\n" +
                                                res.output.ifBlank { "单会话压缩完成" }
                                            triggerReload(force = false)
                                        }.onFailure { err ->
                                            compactOutput = "压缩失败：${err.message ?: "未知错误"}"
                                        }
                                        compactingSessionIds = compactingSessionIds - conv.id
                                    }
                                },
                                onCopySessionId = { conv ->
                                    copyTextToClipboard(context, "会话 ID", conv.id)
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

    if (confirmReclaimNow) {
        AlertDialog(
            onDismissRequest = { confirmReclaimNow = false },
            title = { Text("立即回收旧会话？") },
            text = {
                Text(
                    "将按当前策略（${formatReclaimModeLabel(reclaimPolicy.mode)} · 超过 ${reclaimPolicy.maxAgeDays} 天 · 保留最近 ${reclaimPolicy.keepRecentCount} 个主会话）回收本地 Antigravity 旧会话与孤立缓存。\n\n运行中与已置顶会话自动跳过，Apsis 聊天记录不受影响。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmReclaimNow = false
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            reclaimRunning = true
                            runCatching {
                                store.api.runAgyStorageReclaim(creds, dryRun = false)
                            }.onSuccess { res ->
                                reclaimResult = res
                                reclaimPolicy = res.policy
                                Toast.makeText(context, res.summary, Toast.LENGTH_LONG).show()
                                triggerReload(force = false)
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "回收失败", Toast.LENGTH_LONG).show()
                            }
                            reclaimRunning = false
                        }
                    },
                ) {
                    Text("确认回收")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReclaimNow = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (confirmCompactAll) {
        AlertDialog(
            onDismissRequest = { confirmCompactAll = false },
            title = { Text("压缩全部闲置会话？") },
            text = {
                Text("将对所有闲置 Antigravity 会话执行磁盘压缩（agy 会自动保留原始备份，支持随时撤销）。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmCompactAll = false
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            compactingAll = true
                            runCatching {
                                store.api.compactAgyConversations(
                                    creds = creds,
                                    threadId = threadId,
                                    accountId = selectedAccountId,
                                    scope = "all",
                                    dryRun = false,
                                )
                            }.onSuccess { res ->
                                compactOutput = res.output.ifBlank { "全部闲置会话压缩完成" }
                                triggerReload(force = false)
                            }.onFailure { err ->
                                compactOutput = "执行失败：${err.message ?: "未知错误"}"
                            }
                            compactingAll = false
                        }
                    },
                ) {
                    Text("开始压缩")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCompactAll = false }) {
                    Text("取消")
                }
            },
        )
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
                                    triggerReload(force = true)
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

    viewingCustom?.let { req ->
        AgyCustomizationViewerDialog(
            store = store,
            request = req,
            threadId = threadId,
            cwd = cwd ?: overview?.workspacePath,
            onSaved = {
                viewingCustom = null
                Toast.makeText(context, "已保存 ${req.title}", Toast.LENGTH_SHORT).show()
                triggerReload(force = false)
            },
            onDismiss = { viewingCustom = null },
        )
    }

    viewingPluginReadme?.let { plugin ->
        HubPluginReadmeDialog(
            plugin = plugin,
            onDismiss = { viewingPluginReadme = null },
        )
    }

    oauthTarget?.let { target ->
        HubOAuthSignInDialog(
            store = store,
            target = target,
            onCompleted = { triggerReload(force = true) },
            onDismiss = { oauthTarget = null },
        )
    }

    viewingMarketplaceItem?.let { item ->
        HubMarketplaceDetailSheet(
            store = store,
            item = item,
            busy = item.id in mutatingKeys || ("plugin:${item.installedPluginName}" in mutatingKeys),
            onInstallOrUpgrade = { target ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    mutatingKeys = mutatingKeys + target.id
                    runCatching {
                        store.api.installHubMarketplacePlugin(creds, target.id, isUpgrade = target.updateAvailable)
                    }.onSuccess { res ->
                        Toast.makeText(
                            context,
                            if (res.isUpgrade) "已升级 ${target.displayName}" else "已安装 ${target.displayName}",
                            Toast.LENGTH_SHORT,
                        ).show()
                        viewingMarketplaceItem = null
                        triggerReload(force = true)
                        forceMarketplaceReload = true
                        marketplaceReloadNonce++
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "安装失败", Toast.LENGTH_LONG).show()
                    }
                    mutatingKeys = mutatingKeys - target.id
                }
            },
            onUninstall = { pluginName ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    val key = "plugin:$pluginName"
                    mutatingKeys = mutatingKeys + key
                    runCatching { store.api.uninstallHubPlugin(creds, pluginName) }
                        .onSuccess {
                            Toast.makeText(context, "已卸载插件 $pluginName", Toast.LENGTH_SHORT).show()
                            viewingMarketplaceItem = null
                            triggerReload(force = true)
                            forceMarketplaceReload = true
                            marketplaceReloadNonce++
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "卸载失败", Toast.LENGTH_LONG).show()
                        }
                    mutatingKeys = mutatingKeys - key
                }
            },
            onDismiss = { viewingMarketplaceItem = null },
        )
    }

    pendingUninstallPlugin?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUninstallPlugin = null },
            title = { Text("卸载插件？") },
            text = { Text("将从宿主机 Antigravity 中卸载「${target.displayName ?: target.name}」。之后可随时在商店重新安装。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingUninstallPlugin = null
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            val key = "plugin:${target.name}"
                            mutatingKeys = mutatingKeys + key
                            runCatching { store.api.uninstallHubPlugin(creds, target.name) }
                                .onSuccess {
                                    Toast.makeText(context, "已卸载 ${target.displayName ?: target.name}", Toast.LENGTH_SHORT).show()
                                    triggerReload(force = true)
                                    forceMarketplaceReload = true
                                    marketplaceReloadNonce++
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "卸载失败", Toast.LENGTH_LONG).show()
                                }
                            mutatingKeys = mutatingKeys - key
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认卸载")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstallPlugin = null }) {
                    Text("取消")
                }
            },
        )
    }

    if (showCustomMarketplacesDialog) {
        HubCustomMarketplacesDialog(
            marketplaces = marketplaceCatalog?.customMarketplaces.orEmpty(),
            busy = customMarketplaceBusy,
            onAdd = { source, gitRef, autoSync ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    customMarketplaceBusy = true
                    runCatching { store.api.addHubCustomMarketplace(creds, source, gitRef, autoSync) }
                        .onSuccess {
                            Toast.makeText(context, "已添加自定义市场源", Toast.LENGTH_SHORT).show()
                            forceMarketplaceReload = true
                            marketplaceReloadNonce++
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "添加市场源失败", Toast.LENGTH_LONG).show()
                        }
                    customMarketplaceBusy = false
                }
            },
            onSync = { name ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    customMarketplaceBusy = true
                    runCatching { store.api.syncHubCustomMarketplace(creds, name) }
                        .onSuccess {
                            Toast.makeText(context, "已同步市场：$name", Toast.LENGTH_SHORT).show()
                            forceMarketplaceReload = true
                            marketplaceReloadNonce++
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "同步失败", Toast.LENGTH_LONG).show()
                        }
                    customMarketplaceBusy = false
                }
            },
            onRemove = { name ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    customMarketplaceBusy = true
                    runCatching { store.api.removeHubCustomMarketplace(creds, name) }
                        .onSuccess {
                            Toast.makeText(context, "已移除市场：$name", Toast.LENGTH_SHORT).show()
                            forceMarketplaceReload = true
                            marketplaceReloadNonce++
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "移除失败", Toast.LENGTH_LONG).show()
                        }
                    customMarketplaceBusy = false
                }
            },
            onDismiss = { showCustomMarketplacesDialog = false },
        )
    }

    pendingInstallCloudMcp?.let { target ->
        val key = "cloud-mcp:${target.id}"
        HubCloudMcpInstallDialog(
            item = target,
            busy = key in mutatingKeys,
            onConfirm = { vars ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    mutatingKeys = mutatingKeys + key
                    runCatching {
                        store.api.installHubCloudMcpTemplate(creds, target.id, vars)
                    }.onSuccess { res ->
                        pendingInstallCloudMcp = null
                        val hint = if (res.requiresOAuth) "（请到 MCP 页点击去登录完成 OAuth）" else ""
                        Toast.makeText(context, "已安装 ${target.title}$hint", Toast.LENGTH_LONG).show()
                        triggerReload(force = true)
                        forceCloudMcpReload = true
                        cloudMcpReloadNonce++
                        mcpResourcesReloadNonce++
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "安装失败", Toast.LENGTH_LONG).show()
                    }
                    mutatingKeys = mutatingKeys - key
                }
            },
            onDismiss = { pendingInstallCloudMcp = null },
        )
    }

    previewingMcpResource?.let { res ->
        HubMcpResourcePreviewDialog(
            store = store,
            resource = res,
            workspacePath = overview?.workspacePath ?: cwd,
            onAttachToChat = onAttachMcpResource?.let { attach ->
                { chosen ->
                    previewingMcpResource = null
                    attach(chosen)
                    onDismiss()
                }
            },
            onDismiss = { previewingMcpResource = null },
        )
    }

    if (showNativeMemorySheet) {
        dev.keycode.app.ui.screens.HubNativeMemorySheet(
            store = store,
            onDismiss = { showNativeMemorySheet = false },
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
    formResetNonce: Int,
    onToggleAddForm: () -> Unit,
    onJumpToPlugins: () -> Unit,
    onAddServer: (name: String, transport: String, commandOrUrl: String, args: List<String>, env: Map<String, String>) -> Unit,
    onToggleServer: (AgyMcpServerInfo, Boolean) -> Unit,
    onOpenOAuth: (AgyMcpServerInfo) -> Unit,
    onRequestDelete: (AgyMcpServerInfo) -> Unit,
    mcpResources: List<dev.keycode.app.data.HubMcpResourceInfo>,
    mcpResourcesLoading: Boolean,
    hubConnected: Boolean,
    onRefreshResources: () -> Unit,
    onSelectResource: (dev.keycode.app.data.HubMcpResourceInfo) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var nameDraft by remember(formResetNonce) { mutableStateOf("") }
    var transportDraft by remember(formResetNonce) { mutableStateOf("stdio") }
    var commandDraft by remember(formResetNonce) { mutableStateOf("") }
    var argsDraft by remember(formResetNonce) { mutableStateOf("") }
    var envDraft by remember(formResetNonce) { mutableStateOf("") }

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
                            val shape = RoundedCornerShape(999.dp)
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
                            if (submitting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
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
                val isPluginProvided = server.readOnly && server.source.startsWith("plugin:")
                var toolsExpanded by remember(server.name) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .then(if (isPluginProvided) Modifier.clickable(onClick = onJumpToPlugins) else Modifier)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // Hub 实时运行态指示灯
                                server.runtimeStatus?.let { st ->
                                    val dotColor = when (st) {
                                        "ready" -> palette.success
                                        "error" -> palette.danger
                                        "connecting" -> palette.warning
                                        else -> palette.mutedText
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                }
                                Text(
                                    text = server.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                AgyCapPill(
                                    text = server.transport.uppercase(Locale.US),
                                    color = palette.secondaryText,
                                )
                            }
                            val runtimeLine = buildList {
                                when (server.runtimeStatus) {
                                    "ready" -> add("运行就绪")
                                    "error" -> add("连接异常")
                                    "connecting" -> add("连接中")
                                    "disabled" -> add("已停用")
                                }
                                server.toolsCount?.let { cnt -> if (cnt > 0 || server.runtimeStatus == "ready") add("$cnt 工具") }
                                server.serverVersion?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                                if (server.source.startsWith("plugin:")) {
                                    add("插件 ${server.source.removePrefix("plugin:")}")
                                }
                            }.joinToString(" · ")
                            if (runtimeLine.isNotBlank()) {
                                Text(
                                    text = runtimeLine,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (server.runtimeStatus == "error") palette.danger else palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (busy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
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
                        if (isPluginProvided && !server.canHubToggle) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AgyCapPill(
                                    text = if (server.enabled) "已启用" else "已停用",
                                    color = if (server.enabled) palette.success else palette.mutedText,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "前往插件页管理",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            Switch(
                                checked = server.enabled,
                                onCheckedChange = { next -> onToggleServer(server, next) },
                                enabled = (!server.readOnly || server.canHubToggle) && !busy,
                                colors = onyxSwitchColors(palette),
                            )
                        }
                    }
                    if (server.supportsOAuth) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (server.hasAuthToken) "OAuth 已授权" else "需要 OAuth 登录授权",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (server.hasAuthToken) palette.secondaryText else palette.warning,
                            )
                            HubTonalMiniButton(
                                label = if (server.hasAuthToken) "管理授权" else "去登录",
                                emphasized = !server.hasAuthToken,
                                onClick = { onOpenOAuth(server) },
                            )
                        }
                    }
                    if (server.toolErrors.isNotEmpty()) {
                        Text(
                            text = "异常：${server.toolErrors.first()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (server.toolNames.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.well)
                                .border(0.6.dp, palette.hairline, RoundedCornerShape(8.dp))
                                .clickable { toolsExpanded = !toolsExpanded }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "已注册工具 (${server.toolNames.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = palette.secondaryText,
                            )
                            Icon(
                                imageVector = if (toolsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = palette.mutedText,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        AnimatedVisibility(visible = toolsExpanded) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                server.toolNames.forEach { tName ->
                                    HubMicroBadge(tName, palette.foreground)
                                }
                            }
                        }
                    }
                    if (!isPluginProvided && server.commandOrUrl.isNotBlank()) {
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
                                fontFamily = LocalCodeFontFamily.current,
                                fontSize = 11.5.sp,
                            ),
                            color = palette.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "hub-mcp-resources-card") {
            HubMcpResourcesCard(
                resources = mcpResources,
                loading = mcpResourcesLoading,
                hubConnected = hubConnected,
                onRefresh = onRefreshResources,
                onSelectResource = onSelectResource,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgyPluginsTabContent(
    modifier: Modifier,
    plugins: List<AgyPluginInfo>,
    authProviders: List<dev.keycode.app.data.HubAuthProviderInfo>,
    hubConnected: Boolean,
    mutatingKeys: Set<String>,
    onOpenMarketplace: () -> Unit,
    onOpenPluginAuth: (dev.keycode.app.data.HubAuthProviderInfo) -> Unit,
    onOpenReadme: (AgyPluginInfo) -> Unit,
    onUpgradePlugin: (AgyPluginInfo) -> Unit,
    onRequestUninstall: (AgyPluginInfo) -> Unit,
    onTogglePlugin: (AgyPluginInfo, Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (hubConnected) {
            item(key = "plugins-store-banner") {
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, shape)
                        .clickable(onClick = onOpenMarketplace)
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "浏览官方与合作插件商店",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "111 个官方插件一键安装、升级与自定义市场源",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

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
                        text = "未发现已安装的 Antigravity 插件。\n可切换到「商店」标签一键浏览并安装。",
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HubPluginLogoBox(
                            logoUrl = plugin.logoUrl,
                            fallbackName = plugin.displayName ?: plugin.name,
                            size = 36.dp,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = plugin.displayName ?: plugin.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (plugin.isBuiltin) {
                                    HubMicroBadge("内置", palette.secondaryText)
                                } else if (plugin.version.isNotBlank()) {
                                    HubMicroBadge("v${plugin.version}", palette.mutedText)
                                }
                            }
                            if (!plugin.description.isNullOrBlank()) {
                                Text(
                                    text = plugin.description,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                                    color = palette.mutedText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (plugin.source.isNotBlank()) {
                                Text(
                                    text = plugin.source,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (busy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        }
                        Switch(
                            checked = plugin.enabled,
                            onCheckedChange = { next -> onTogglePlugin(plugin, next) },
                            enabled = !busy,
                            colors = onyxSwitchColors(palette),
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (plugin.skills.isNotEmpty()) {
                            HubMicroBadge("技能 ${plugin.skills.size}", palette.secondaryText)
                        }
                        if (plugin.rules.isNotEmpty()) {
                            HubMicroBadge("规则 ${plugin.rules.size}", palette.secondaryText)
                        }
                        if (plugin.mcpServers.isNotEmpty()) {
                            HubMicroBadge("MCP ${plugin.mcpServers.size}", palette.secondaryText)
                        }
                        if (plugin.hooks.isNotEmpty()) {
                            HubMicroBadge("Hook ${plugin.hooks.size}", palette.secondaryText)
                        }
                        if (plugin.sidecarsCount > 0) {
                            HubMicroBadge("Sidecar ${plugin.sidecarsCount}（仅桌面端）", palette.mutedText)
                        }
                    }

                    val pluginAuthProvider = remember(authProviders, plugin.name) {
                        authProviders.firstOrNull { it.plugin.equals(plugin.name, ignoreCase = true) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!plugin.readme.isNullOrBlank()) {
                            HubTonalMiniButton(
                                label = "查看说明",
                                emphasized = false,
                                onClick = { onOpenReadme(plugin) },
                            )
                        }
                        if (pluginAuthProvider != null) {
                            val accCount = pluginAuthProvider.accounts.size
                            HubTonalMiniButton(
                                label = if (accCount > 0) "账号 ($accCount)" else "授权登录",
                                emphasized = accCount == 0,
                                onClick = { onOpenPluginAuth(pluginAuthProvider) },
                            )
                        }
                        if (!plugin.updateAvailableVersion.isNullOrBlank() && !plugin.marketplaceId.isNullOrBlank()) {
                            HubTonalMiniButton(
                                label = "升级至 v${plugin.updateAvailableVersion}",
                                emphasized = true,
                                onClick = { onUpgradePlugin(plugin) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (hubConnected && !plugin.isBuiltin) {
                            Text(
                                text = "卸载",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !busy) { onRequestUninstall(plugin) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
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
    workspacePath: String?,
    tokenBaseAudit: dev.keycode.app.data.HubTokenBaseAudit?,
    tokenBaseLoading: Boolean,
    onRefreshTokenBase: () -> Unit,
    onOpenNativeMemory: (() -> Unit)? = null,
    selectedKind: String?,
    searchQuery: String,
    builtinExpanded: Boolean,
    onSelectKind: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleBuiltinExpanded: () -> Unit,
    onOpenItem: (AgyCustomizationItem) -> Unit,
    onCreateWorkspaceGemini: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val filtered = remember(items, selectedKind, searchQuery) {
        filterAgyCustomizations(items, selectedKind, searchQuery)
    }
    val workspaceItems = remember(filtered) { filtered.filter { it.scope == "workspace" } }
    val userAndPluginItems = remember(filtered) { filtered.filter { it.scope == "global" || it.scope == "plugin" } }
    val builtinItems = remember(filtered) { filtered.filter { it.scope == "builtin" } }
    val hasWorkspaceGemini = remember(items) {
        items.any { it.scope == "workspace" && it.name.equals("GEMINI.md", ignoreCase = true) }
    }
    val showBuiltinNow = builtinExpanded || searchQuery.isNotBlank()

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
        item(key = "custom-token-base-audit") {
            HubTokenBaseAuditCard(
                audit = tokenBaseAudit,
                loading = tokenBaseLoading,
                onRefresh = onRefreshTokenBase,
                onInspectDuplicateSkill = { dupName ->
                    onSelectKind("skill")
                    onSearchQueryChange(dupName)
                },
            )
        }

        if (onOpenNativeMemory != null) {
            item(key = "custom-native-memory-entry") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenNativeMemory)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Hub 原生长期记忆库",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "查看、编辑或清理宿主机 Antigravity 跨会话原生记忆",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "打开长期记忆库",
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        item(key = "custom-search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("搜索规则、技能或路径…", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "custom-filter-row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filterOptions.forEach { (kindKey, label) ->
                    val active = selectedKind == kindKey
                    val shape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) palette.selected else palette.well)
                            .border(
                                0.75.dp,
                                if (active) palette.foreground.copy(alpha = 0.24f) else palette.hairline,
                                shape,
                            )
                            .clickable { onSelectKind(kindKey) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (active) palette.foreground else palette.secondaryText,
                        )
                    }
                }
                if (!workspacePath.isNullOrBlank() && !hasWorkspaceGemini) {
                    Spacer(Modifier.width(4.dp))
                    val shape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(palette.success.copy(alpha = 0.14f))
                            .border(1.dp, palette.success.copy(alpha = 0.6f), shape)
                            .clickable { onCreateWorkspaceGemini(workspacePath) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "+ 新建 GEMINI.md",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.success,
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
                AgyCustomizationCard(item = item, onClick = { onOpenItem(item) })
            }
        }

        if (userAndPluginItems.isNotEmpty()) {
            item(key = "hdr-user-plugin") {
                Text(
                    text = "用户全局与插件 (${userAndPluginItems.size})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.secondaryText,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(userAndPluginItems, key = { "up:${it.path}:${it.name}" }) { item ->
                AgyCustomizationCard(item = item, onClick = { onOpenItem(item) })
            }
        }

        if (builtinItems.isNotEmpty()) {
            item(key = "hdr-builtin") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleBuiltinExpanded)
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "CLI 内置技能 (${builtinItems.size})",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.mutedText,
                    )
                    Icon(
                        imageVector = if (showBuiltinNow) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (showBuiltinNow) {
                items(builtinItems, key = { "bi:${it.path}:${it.name}" }) { item ->
                    AgyCustomizationCard(item = item, onClick = { onOpenItem(item) })
                }
            }
        }
    }
}

@Composable
private fun AgyCustomizationCard(
    item: AgyCustomizationItem,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val kindColor = when (item.kind.lowercase(Locale.US)) {
        "rule" -> palette.success
        "hook" -> palette.warning
        else -> palette.secondaryText
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard()
            .clickable(onClick = onClick)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HubMicroBadge(
                text = customizationKindLabel(item.kind),
                tint = kindColor,
            )
            if (item.scope == "plugin") {
                HubMicroBadge(
                    text = item.pluginName?.takeIf { it.isNotBlank() } ?: "插件",
                    tint = palette.mutedText,
                )
            }
            item.hubStatus?.let { st ->
                val (stLabel, stTint) = when (st) {
                    "disabled" -> "已停用" to palette.mutedText
                    "error" -> "异常" to palette.danger
                    else -> "Hub 已加载" to palette.success
                }
                HubMicroBadge(text = stLabel, tint = stTint)
            }
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.editable) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "可编辑",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = formatBytesCompact(item.sizeBytes),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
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
                fontFamily = LocalCodeFontFamily.current,
                fontSize = 10.5.sp,
            ),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AgyCustomizationViewerDialog(
    store: KeyCodeStore,
    request: CustomizationModalRequest,
    threadId: String?,
    cwd: String?,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember(request.path) { mutableStateOf(!request.isCreateNew) }
    var loadError by remember(request.path) { mutableStateOf<String?>(null) }
    var loaded by remember(request.path) { mutableStateOf<AgyCustomizationContentResponse?>(null) }
    var isEditing by remember(request.path) { mutableStateOf(request.isCreateNew) }
    var draftText by remember(request.path) { mutableStateOf(request.initialContent) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(request.path, request.isCreateNew) {
        if (request.isCreateNew) return@LaunchedEffect
        loading = true
        loadError = null
        val creds = store.currentCreds()
        if (creds == null) {
            loadError = "未连接开发主机"
            loading = false
            return@LaunchedEffect
        }
        runCatching {
            store.api.readAgyCustomization(
                creds = creds,
                filePath = request.path,
                threadId = threadId,
                cwd = cwd,
            )
        }.onSuccess { res ->
            loaded = res
            draftText = res.content
        }.onFailure { err ->
            loadError = err.message ?: "读取文件失败"
        }
        loading = false
    }

    val effectiveEditable = loaded?.editable ?: request.editable

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f)
                .apsisSheetCard(accentBorder = palette.border)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HubMicroBadge(customizationKindLabel(request.kind), palette.foreground)
                        HubMicroBadge(customizationScopeLabel(request.scope), palette.secondaryText)
                        Text(
                            text = request.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = request.path,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = LocalCodeFontFamily.current,
                            fontSize = 10.sp,
                        ),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!loading && loadError == null && draftText.isNotBlank()) {
                    IconButton(
                        onClick = { copyTextToClipboard(context, request.title, draftText) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制内容",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                IconButton(
                    onClick = { if (!saving) onDismiss() },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText)
                }
            }

            // Body
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.canvas)
                    .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                when {
                    loading -> {
                        Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                        }
                    }

                    loadError != null -> {
                        Text(
                            text = loadError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.danger,
                        )
                    }

                    isEditing -> {
                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = LocalCodeFontFamily.current,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(),
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = draftText.ifBlank { "（空文件）" },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = LocalCodeFontFamily.current,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                ),
                                color = palette.foreground,
                            )
                            if (loaded?.truncated == true) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "…（文件超过 256 KB，仅展示前 256 KB）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.warning,
                                )
                            }
                        }
                    }
                }
            }

            // Footer actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (effectiveEditable) {
                        if (isEditing) "编辑模式" else "支持在线编辑"
                    } else {
                        "只读（插件或 CLI 内置）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isEditing) {
                        TextButton(
                            enabled = !saving,
                            onClick = {
                                if (request.isCreateNew) {
                                    onDismiss()
                                } else {
                                    draftText = loaded?.content ?: ""
                                    isEditing = false
                                }
                            },
                        ) {
                            Text("取消")
                        }
                        Button(
                            enabled = !saving && loadError == null,
                            onClick = {
                                scope.launch {
                                    val creds = store.currentCreds() ?: return@launch
                                    saving = true
                                    runCatching {
                                        store.api.writeAgyCustomization(
                                            creds = creds,
                                            filePath = request.path,
                                            content = draftText,
                                            threadId = threadId,
                                            cwd = cwd,
                                        )
                                    }.onSuccess {
                                        onSaved()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                                    saving = false
                                }
                            },
                        ) {
                            Text(if (saving) "保存中…" else "保存")
                        }
                    } else if (effectiveEditable && !loading && loadError == null) {
                        OutlinedButton(onClick = { isEditing = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("编辑")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgyStorageTabContent(
    modifier: Modifier,
    storage: AgyStorageSummary,
    homePath: String,
    hubConnected: Boolean,
    backgroundTasks: List<dev.keycode.app.data.HubBackgroundTaskInfo>,
    bgTasksLoading: Boolean,
    onRefreshBackgroundTasks: () -> Unit,
    hubPermissions: HubPermissionsState?,
    permissionsLoading: Boolean,
    permissionsUpdating: Boolean,
    hubOrchestrator: dev.keycode.app.data.HubOrchestratorSettingsState?,
    orchestratorLoading: Boolean,
    orchestratorUpdating: Boolean,
    onSelectOrchestratorMode: (String) -> Unit,
    onSelectOrchestratorPlanner: (String) -> Unit,
    onSelectOrchestratorExecutor: (String) -> Unit,
    onRefreshOrchestrator: () -> Unit,
    controlPlaneState: dev.keycode.app.data.HubControlPlaneSettingsState?,
    controlPlaneLoading: Boolean,
    controlPlaneUpdating: Boolean,
    onToggleAiCredits: (Boolean) -> Unit,
    onSelectResponseLanguage: (String) -> Unit,
    onSelectQueueStrategy: (String) -> Unit,
    onRefreshControlPlane: () -> Unit,
    hubDiagnostics: dev.keycode.app.data.HubDiagnosticsSnapshot?,
    diagnosticsLoading: Boolean,
    onRefreshDiagnostics: () -> Unit,
    onSelectPermissionPreset: (String) -> Unit,
    onSelectArtifactReviewMode: (String) -> Unit,
    onUpdatePermissionGrants: (dev.keycode.app.data.HubPermissionGrantsConfig) -> Unit,
    onRevokePluginGrant: (grantId: String, pluginName: String) -> Unit,
    onRefreshPermissions: () -> Unit,
    reclaimPolicy: AgyStorageReclaimPolicy,
    reclaimSaving: Boolean,
    reclaimRunning: Boolean,
    reclaimResult: AgyStorageReclaimRunResult?,
    onUpdateReclaimPolicy: (AgyStorageReclaimPolicy) -> Unit,
    onDryRunReclaim: () -> Unit,
    onRequestReclaimNow: () -> Unit,
    compactingAll: Boolean,
    compactingSessionIds: Set<String>,
    compactOutput: String?,
    changelogExpanded: Boolean,
    changelogLoading: Boolean,
    changelogText: String?,
    onDryRunAll: () -> Unit,
    onRequestCompactAll: () -> Unit,
    onUndoCompact: () -> Unit,
    onCompactSingle: (AgyStoredConversationInfo) -> Unit,
    onCopySessionId: (AgyStoredConversationInfo) -> Unit,
    onToggleChangelog: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "hub-control-plane") {
            HubControlPlaneCard(
                state = controlPlaneState,
                loading = controlPlaneLoading,
                updating = controlPlaneUpdating,
                onToggleAiCredits = onToggleAiCredits,
                onSelectLanguage = onSelectResponseLanguage,
                onSelectQueueStrategy = onSelectQueueStrategy,
                onRefresh = onRefreshControlPlane,
            )
        }
        item(key = "hub-orchestrator-settings") {
            HubOrchestratorSettingsCard(
                state = hubOrchestrator,
                loading = orchestratorLoading,
                updating = orchestratorUpdating,
                onSelectMode = onSelectOrchestratorMode,
                onSelectPlanner = onSelectOrchestratorPlanner,
                onSelectExecutor = onSelectOrchestratorExecutor,
                onRefresh = onRefreshOrchestrator,
            )
        }
        item(key = "hub-permissions") {
            HubPermissionsSectionCard(
                permissions = hubPermissions,
                loading = permissionsLoading,
                updating = permissionsUpdating,
                onSelectPreset = onSelectPermissionPreset,
                onSelectArtifactReviewMode = onSelectArtifactReviewMode,
                onUpdateGrants = onUpdatePermissionGrants,
                onRevokeGrant = onRevokePluginGrant,
                onRefresh = onRefreshPermissions,
            )
        }
        item(key = "hub-diagnostics") {
            HubLiveDiagnosticsCard(
                diagnostics = hubDiagnostics,
                loading = diagnosticsLoading,
                onRefresh = onRefreshDiagnostics,
            )
        }
        item(key = "hub-background-tasks") {
            HubBackgroundTasksCard(
                hubConnected = hubConnected,
                tasks = backgroundTasks,
                loading = bgTasksLoading,
                onRefresh = onRefreshBackgroundTasks,
            )
        }
        item(key = "storage-reclaim") {
            AgyStorageReclaimCard(
                policy = reclaimPolicy,
                saving = reclaimSaving,
                running = reclaimRunning,
                result = reclaimResult,
                onUpdatePolicy = onUpdateReclaimPolicy,
                onDryRun = onDryRunReclaim,
                onRequestRunNow = onRequestReclaimNow,
            )
        }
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
                    StorageMetricItem("磁盘占用", formatBytesCompact(storage.totalBytes), palette.foreground)
                    StorageMetricItem("会话总数", "${storage.conversationCount}", palette.foreground)
                    StorageMetricItem("子代理", "${storage.subagentCount}", palette.secondaryText)
                }
                val resolvedDataDir = storage.dataDir?.takeIf { it.isNotBlank() }
                    ?: homePath.takeIf { it.isNotBlank() }?.let { base ->
                        val normalized = base.trimEnd('/')
                        if (normalized.endsWith("/antigravity/profile")) {
                            "$normalized/antigravity-acp"
                        } else {
                            "$normalized/.gemini/antigravity-cli"
                        }
                    }
                if (!resolvedDataDir.isNullOrBlank()) {
                    Text(
                        text = "数据目录：$resolvedDataDir",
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
                        onClick = onDryRunAll,
                        enabled = !compactingAll,
                        border = BorderStroke(0.75.dp, palette.hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.well,
                            contentColor = palette.secondaryText,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (compactingAll) "执行中…" else "预演全部", maxLines = 1)
                    }
                    Button(
                        onClick = onRequestCompactAll,
                        enabled = !compactingAll,
                        border = BorderStroke(0.75.dp, palette.foreground.copy(alpha = 0.22f)),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.selected,
                            contentColor = palette.foreground,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (compactingAll) "压缩中…" else "压缩全部闲置", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onUndoCompact,
                    enabled = !compactingAll,
                    border = BorderStroke(0.75.dp, palette.hairline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = palette.secondaryText,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("撤销上次压缩 (--undo)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                if (!compactOutput.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.canvas)
                            .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        Text(
                            text = compactOutput,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = LocalCodeFontFamily.current,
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
                    text = "体积最大的会话 (Top ${storage.topConversations.size} · 点击行复制 ID)",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.secondaryText,
                )
            }
            items(storage.topConversations, key = { it.id }) { conv ->
                val busy = conv.id in compactingSessionIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .apsisSheetCard()
                        .clickable { onCopySessionId(conv) }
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
                                AgyCapPill("子代理", palette.secondaryText)
                            }
                        }
                        Text(
                            text = conv.id.take(16) + (conv.updatedAt?.let { " · ${it.take(10)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = LocalCodeFontFamily.current,
                                fontSize = 10.5.sp,
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = formatBytesCompact(conv.sizeBytes),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.foreground,
                    )
                    val btnShape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .clip(btnShape)
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, btnShape)
                            .clickable(enabled = !busy && !compactingAll) { onCompactSingle(conv) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = palette.foreground,
                                modifier = Modifier.size(12.dp),
                            )
                        } else {
                            Text(
                                text = "压缩",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                ),
                                color = palette.secondaryText,
                            )
                        }
                    }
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
                                text = trimChangelogAtLineBoundary(changelogText),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = LocalCodeFontFamily.current,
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
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = valueColor,
        )
    }
}

@Composable
private fun AgyCapPill(
    text: String,
    color: Color,
) {
    val shape = RoundedCornerShape(999.dp)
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
