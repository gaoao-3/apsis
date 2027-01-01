package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.keycode.app.ui.components.RunningPulse
import dev.keycode.app.ui.components.highlightMatches
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import dev.keycode.app.ui.components.rememberRevealProgress
import dev.keycode.app.ui.components.revealProgress
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import dev.keycode.app.ui.components.ActivityInboxSheet
import dev.keycode.app.ui.components.ActivityInboxTopButton
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.BrowseFoldersResponse
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ProjectRecord
import dev.keycode.app.data.ProjectWorktreeOptionsResponse
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.formatWorktreeOriginPolicyLabel
import dev.keycode.app.data.suggestWorktreeBranchName
import dev.keycode.app.data.summarizeWorktreeMetaFeedback
import dev.keycode.app.data.toWorktreeCreateOptions
import dev.keycode.app.ui.components.DeleteWorktreeThreadDialog
import dev.keycode.app.ui.components.rememberSheetReveal
import dev.keycode.app.ui.components.sheetReveal
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.KeyCodeSearchField
import dev.keycode.app.ui.components.MetaLabel
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.ThreadRowStatusSlot
import dev.keycode.app.ui.components.resolveThreadRowBrandAlpha
import dev.keycode.app.ui.components.resolveThreadRowStatus
import dev.keycode.app.ui.components.resolveThreadTimerStartIso
import dev.keycode.app.ui.components.threadRowStatusColor
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.ui.components.GlassActionButton
import dev.keycode.app.ui.components.GradientVectorIcon
import androidx.compose.material.icons.rounded.Analytics
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.components.minAgyQuotaFraction
import dev.keycode.app.ui.components.quotaLevelColor
import dev.keycode.app.ui.components.summarizeAgyAccountQuota
import dev.keycode.app.ui.components.springPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.keycode.app.ui.components.LocalLiquidBackdrop
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.graphics.RectangleShape
import dev.keycode.app.ui.components.EditorialCard
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.EditorialSectionHeader
import dev.keycode.app.ui.components.EditorialSegmentedControl
import androidx.compose.material.icons.rounded.Language
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import dev.keycode.app.R
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWorkspace: (String) -> Unit,
    embeddedInShell: Boolean = false,
) {
    val state by store.state.collectAsState()
    val collapsedProjects = state.preferences.collapsedProjects
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    var showNewThreadSheet by remember { mutableStateOf(false) }
    var newThreadPresetProjectId by remember { mutableStateOf<String?>(null) }
    var showAddProjectSheet by remember { mutableStateOf(false) }
    var renamingThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var pendingDeleteWorktreeThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var deletingWorktreeThread by remember { mutableStateOf(false) }
    var headerMenuOpen by remember { mutableStateOf(false) }

    // 展开项目分组时的一次性错峰显影（只在此刻播放，不绑列表滚动）。
    var expandBurstGroup by remember { mutableStateOf<String?>(null) }
    var previousCollapsedGroups by remember { mutableStateOf(collapsedProjects) }
    LaunchedEffect(collapsedProjects) {
        val newlyExpanded = previousCollapsedGroups - collapsedProjects
        previousCollapsedGroups = collapsedProjects
        val burstKey = newlyExpanded.firstOrNull() ?: return@LaunchedEffect
        expandBurstGroup = burstKey
        kotlinx.coroutines.delay(700)
        if (expandBurstGroup == burstKey) expandBurstGroup = null
    }

    // 首屏骨架：启动瞬间列表还是空的，先占位 260ms，避免闪一下空状态文案。
    var homeSkeletonPassed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(260)
        homeSkeletonPassed = true
    }
    val showHomeSkeleton =
        state.threads.isEmpty() &&
            state.projects.isEmpty() &&
            !homeSkeletonPassed &&
            state.connectionState != ConnectionState.DISCONNECTED
    var showUsageSheet by remember { mutableStateOf(false) }
    var showActivityInbox by remember { mutableStateOf(false) }
    var showHostFleetSheet by remember { mutableStateOf(false) }
    var activeOnly by rememberSaveable { mutableStateOf(false) }
    var globalSearchHits by remember { mutableStateOf<List<dev.keycode.app.data.GlobalSearchHit>>(emptyList()) }
    var globalSearchLoading by remember { mutableStateOf(false) }
    var importingHubExternalId by remember { mutableStateOf<String?>(null) }
    var previewArtifactId by remember { mutableStateOf<String?>(null) }
    var hubFeedByThreadId by remember { mutableStateOf<Map<String, dev.keycode.app.data.HubFeedPost>>(emptyMap()) }

    val hubThreadFingerprint = remember(state.threads) {
        state.threads
            .filter { it.channelId == "agy-hub" }
            .take(12)
            .joinToString("|") { "${it.id}:${it.updatedAt}:${it.status}" }
    }
    LaunchedEffect(hubThreadFingerprint, state.connectionState) {
        if (hubThreadFingerprint.isEmpty() || state.connectionState != ConnectionState.CONNECTED) {
            return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.fetchHubFeedBatch(creds, limit = 12) }
            .onSuccess { res ->
                if (res.hubConnected) {
                    hubFeedByThreadId = res.posts.associateBy { it.threadId }
                }
            }
    }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            globalSearchHits = emptyList()
            globalSearchLoading = false
            return@LaunchedEffect
        }
        globalSearchLoading = true
        kotlinx.coroutines.delay(260)
        val creds = store.currentCreds()
        if (creds == null) {
            globalSearchHits = emptyList()
            globalSearchLoading = false
            return@LaunchedEffect
        }
        val res = runCatching { store.api.globalSearch(creds, q, 24) }.getOrNull()
        globalSearchHits = res?.hits.orEmpty()
        globalSearchLoading = false
    }

    val sourceList = if (state.showArchived) state.archivedThreads else state.threads
    val filteredThreads = remember(sourceList, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) sourceList
        else sourceList.filter {
            it.title.lowercase().contains(q) ||
                (it.projectName?.lowercase()?.contains(q) == true) ||
                (it.branch?.lowercase()?.contains(q) == true) ||
                (it.latestAssistantPreview?.lowercase()?.contains(q) == true) ||
                (it.pendingRequest?.title?.lowercase()?.contains(q) == true)
        }
    }

    val workingThreads = remember(filteredThreads, state.showArchived) {
        if (state.showArchived) emptyList()
        else filteredThreads
            .filter { it.status == "waiting" || it.status == "running" }
            .sortedWith(
                compareBy<ThreadSummary> { if (it.status == "waiting") 0 else 1 }
                    .thenByDescending { it.updatedAt },
            )
    }

    LaunchedEffect(workingThreads.isEmpty()) {
        if (workingThreads.isEmpty()) activeOnly = false
    }
    val visibleThreads = remember(filteredThreads, workingThreads, activeOnly) {
        if (activeOnly) workingThreads else filteredThreads
    }

    val groupedByProject = remember(visibleThreads, state.projects, searchQuery, activeOnly) {
        val byProj = visibleThreads.groupBy { it.projectId }

        fun rank(thread: ThreadSummary): Int = when {
            thread.status == "waiting" -> 0
            thread.status == "running" -> 1
            thread.pinnedAt != null -> 2
            else -> 3
        }
        val order = compareBy<ThreadSummary> { rank(it) }.thenByDescending { it.updatedAt }

        val sections = mutableListOf<Pair<ProjectRecord?, List<ThreadSummary>>>()
        for (proj in state.projects) {
            sections += proj to byProj[proj.id].orEmpty().sortedWith(order)
        }
        val ungrouped = byProj[null].orEmpty().sortedWith(order)
        if (ungrouped.isNotEmpty() || state.projects.isEmpty()) {
            sections += null to ungrouped
        }

        if (searchQuery.isBlank() && !activeOnly) sections else sections.filter { it.second.isNotEmpty() }
    }

    val palette = LocalKeyCodePalette.current
    val homeListState = rememberLazyListState()
    var isRefreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        KeyCodeHeader(
            title = "Apsis",
            showLogo = true,
            scrolled = homeListState.canScrollBackward,
            subtitleContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val latency = state.latencyMs
                    val isConnected = state.connectionState == ConnectionState.CONNECTED
                    val activeCreds = state.preferences.credentials
                    val hostBadgeColor = dev.keycode.app.ui.components.resolveHostBadgeColor(
                        activeCreds?.badgeColorHex,
                        when {
                            !isConnected -> palette.danger
                            latency == null -> palette.mutedText
                            latency < 80L -> palette.success
                            latency < 250L -> palette.warning
                            else -> palette.danger
                        },
                    )
                    val displayHost = activeCreds?.label?.takeIf { it.isNotBlank() }
                        ?: state.hostname.ifBlank { "未命名主机" }
                    dev.keycode.app.ui.components.HostSwitcherPill(
                        hostLabel = displayHost,
                        badgeColor = hostBadgeColor,
                        isConnected = isConnected,
                        latencyMs = latency,
                        hostCount = state.preferences.savedHosts.size,
                        onClick = { showHostFleetSheet = true },
                    )
                }
            },
            actions = {
                ActivityInboxTopButton(
                    attentionCount = state.activityFeed?.attentionCount ?: 0,
                    runningCount = state.activityFeed?.runningCount ?: 0,
                    offlineCount = state.offlineOutbox.size,
                    onClick = { showActivityInbox = true },
                )
                Spacer(Modifier.width(6.dp))
                Row(
                    modifier = Modifier
                        .springPress(targetScale = 0.94f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .clickable {
                            newThreadPresetProjectId = state.projects.firstOrNull()?.id
                            showNewThreadSheet = true
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "新建会话",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "新建",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                }
                Spacer(Modifier.width(2.dp))
                Box {
                    GlassActionButton(
                        icon = Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        onClick = { headerMenuOpen = true },
                        size = 38.dp,
                    )
                    DropdownMenu(
                        expanded = headerMenuOpen,
                        onDismissRequest = { headerMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("添加项目") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                headerMenuOpen = false
                                showAddProjectSheet = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("用量查询") },
                            leadingIcon = { Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                headerMenuOpen = false
                                showUsageSheet = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("内置浏览器") },
                            leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                headerMenuOpen = false
                                onOpenBrowser()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("刷新列表") },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                headerMenuOpen = false
                                scope.launch { store.refreshBootstrap() }
                            },
                        )
                        if (!embeddedInShell) {
                            DropdownMenuItem(
                                text = { Text("设置") },
                                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    headerMenuOpen = false
                                    onOpenSettings()
                                },
                            )
                        }
                    }
                }
            },
        )
        ReconnectionBanner(
            connectionState = state.connectionState,
            connectionError = state.connectionError,
            onRetry = { scope.launch { store.refreshBootstrap() } },
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            state = pullState,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    try {
                        store.refreshBootstrap()
                    } finally {
                        isRefreshing = false
                    }
                }
            },
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (showHomeSkeleton) {
                HomePreloadSkeleton(modifier = Modifier.fillMaxSize())
            } else if (filteredThreads.isEmpty() && state.projects.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = if (state.showArchived) "暂无已归档会话" else "还没有项目和会话",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "先添加一个电脑上的代码文件夹作为项目，或者直接点右上角「新建」开始对话。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showAddProjectSheet = true }) {
                                Text("添加项目")
                            }
                            Button(onClick = { showNewThreadSheet = true }) {
                                Text("新建会话")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = homeListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = if (embeddedInShell) 24.dp else 96.dp,
                    ),
                ) {
                    // 搜索栏 + 活跃/归档分段切换
                    item(key = "search-bar") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KeyCodeSearchField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = "搜索会话、历史消息或产物…",
                                modifier = Modifier.weight(1f),
                            )
                            EditorialSegmentedControl(
                                items = listOf("活跃", "归档"),
                                selectedIndex = if (state.showArchived) 1 else 0,
                                onSelect = { idx -> store.setShowArchived(idx == 1) },
                                modifier = Modifier.width(106.dp),
                            )
                        }
                    }

                    // P3-4: 全历史消息与产物检索结果（输入 >= 2 字符自动触发）
                    if (searchQuery.trim().length >= 2) {
                        item(key = "global-search-results") {
                            dev.keycode.app.ui.components.GlobalSearchResultsCard(
                                query = searchQuery.trim(),
                                loading = globalSearchLoading,
                                hits = globalSearchHits,
                                onOpenThread = onOpenThread,
                                onOpenArtifact = { artId, _ -> previewArtifactId = artId },
                                importingExternalId = importingHubExternalId,
                                onImportHubSession = { hit ->
                                    val extId = hit.externalId ?: hit.id.removePrefix("hub:")
                                    if (extId.isBlank() || importingHubExternalId != null) return@GlobalSearchResultsCard
                                    importingHubExternalId = extId
                                    scope.launch {
                                        val creds = store.currentCreds()
                                        if (creds == null) {
                                            importingHubExternalId = null
                                            return@launch
                                        }
                                        runCatching {
                                            store.api.importExternalSession(
                                                creds = creds,
                                                source = "agy",
                                                externalId = extId,
                                                preferHub = true,
                                                title = hit.threadTitle,
                                                workspaceName = hit.projectName,
                                            )
                                        }.onSuccess { res ->
                                            importingHubExternalId = null
                                            store.refreshBootstrap()
                                            onOpenThread(res.thread.id)
                                        }.onFailure { e ->
                                            importingHubExternalId = null
                                            android.widget.Toast.makeText(
                                                context,
                                                e.message ?: "导入 Hub 会话失败",
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                    }

                    // 置顶焦点区：待你处理 / 运行中
                    if (workingThreads.isNotEmpty() && !state.showArchived) {
                        val waitingCount = workingThreads.count { it.status == "waiting" }
                        val runningCount = workingThreads.size - waitingCount
                        val focusTitle = when {
                            waitingCount > 0 && runningCount > 0 -> "待你处理 $waitingCount · 运行中 $runningCount"
                            waitingCount > 0 -> "待你处理 · $waitingCount"
                            else -> "运行中 · $runningCount"
                        }
                        item(key = "focus-header") {
                            EditorialSectionHeader(
                                title = focusTitle,
                                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                                leading = {
                                    RunningPulse(
                                        color = if (waitingCount > 0) palette.warning else palette.accent,
                                        size = 10.dp,
                                    )
                                },
                                trailing = {
                                    Text(
                                        text = if (activeOnly) "显示全部" else "只看进行中",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { activeOnly = !activeOnly }
                                            .padding(horizontal = 6.dp, vertical = 3.dp),
                                    )
                                },
                            )
                        }
                        item(key = "focus-card") {
                            EditorialCard(modifier = Modifier.padding(bottom = 14.dp)) {
                                workingThreads.forEachIndexed { idx, thread ->
                                    val projectLabel = state.projects.find { it.id == thread.projectId }?.name
                                    FocusThreadRow(
                                        thread = thread,
                                        projectLabel = projectLabel,
                                        onClick = { onOpenThread(thread.id) },
                                    )
                                    if (idx < workingThreads.lastIndex) {
                                        EditorialHairline(startIndent = 38.dp)
                                    }
                                }
                            }
                        }
                    }

                    // 项目分组（Kettu 风格：项目名轻标题在卡片外，组内全部会话合一卡片 + 极细分隔线）
                    for ((proj, items) in groupedByProject) {
                        val groupKey = proj?.id ?: "none"
                        val isCollapsed =
                            groupKey in collapsedProjects && searchQuery.isBlank() && !activeOnly
                        val runningCount = items.count {
                            it.status == "running" || it.status == "waiting"
                        }

                        item(key = "proj-header-$groupKey") {
                            val searchHighlightColor = palette.accent
                            val searchHighlightBackground = palette.accentSoft
                            val chevronRotationState = animateFloatAsState(
                                targetValue = if (isCollapsed) -90f else 0f,
                                animationSpec = MotionTokens.MicroSpring,
                                label = "project-chevron",
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, bottom = 5.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        scope.launch {
                                            val next = if (groupKey in collapsedProjects) {
                                                collapsedProjects - groupKey
                                            } else {
                                                collapsedProjects + groupKey
                                            }
                                            store.prefs.setCollapsedProjects(next)
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Icon(
                                        imageVector = if (proj != null) Icons.Rounded.FolderOpen else Icons.Rounded.Source,
                                        contentDescription = null,
                                        tint = if (runningCount > 0) palette.accent else palette.mutedText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = remember(searchQuery, proj?.name) {
                                            highlightMatches(
                                                proj?.name ?: "独立会话",
                                                searchQuery,
                                                searchHighlightColor,
                                                searchHighlightBackground,
                                            )
                                        },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (items.isNotEmpty()) {
                                        Text(
                                            text = if (runningCount > 0) "${items.size} · $runningCount 运行" else "${items.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (runningCount > 0) palette.accent else palette.mutedText,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                if (proj != null && !state.showArchived) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .springPress(targetScale = 0.90f)
                                            .clip(CircleShape)
                                            .clickable {
                                                newThreadPresetProjectId = proj.id
                                                showNewThreadSheet = true
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Add,
                                            contentDescription = "新建会话",
                                            tint = palette.secondaryText,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = if (isCollapsed) "展开项目" else "折叠项目",
                                    tint = palette.mutedText,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer { rotationZ = chevronRotationState.value },
                                )
                            }
                        }

                        if (isCollapsed) {
                            // 折叠中：只保留轻标题行。
                        } else if (items.isEmpty() && proj != null && !state.showArchived) {
                            item(key = "empty-${proj.id}") {
                                EditorialCard(
                                    modifier = Modifier
                                        .padding(bottom = 8.dp)
                                        .clickable {
                                            newThreadPresetProjectId = proj.id
                                            showNewThreadSheet = true
                                        },
                                ) {
                                    Text(
                                        text = "暂无会话，点击开始新对话",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(items, key = { _, thread -> thread.id }) { index, thread ->
                                val isFirst = index == 0
                                val isLast = index == items.lastIndex
                                val cardShape = when {
                                    isFirst && isLast -> RoundedCornerShape(18.dp)
                                    isFirst -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
                                    isLast -> RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
                                    else -> RectangleShape
                                }
                                val staggerDelay =
                                    if (expandBurstGroup == groupKey) index.coerceAtMost(6) * 24 else 0
                                val cardReveal = rememberRevealProgress(
                                    key = if (staggerDelay > 0) "$expandBurstGroup-${thread.id}" else null,
                                    delayMs = staggerDelay,
                                )
                                val threadChannel =
                                    state.channels.find { it.id == (thread.channelId ?: thread.engine) }
                                        ?: state.channels.find { it.driver == thread.engine }
                                val threadChannelLabel =
                                    when {
                                        threadChannel != null && (!threadChannel.isDefault || threadChannel.driver != "pi") -> threadChannel.name
                                        thread.engine == "agy" -> "Antigravity"
                                        thread.engine == "claude" -> "Claude Code"
                                        thread.engine == "codex" -> "OpenAI Codex"
                                        else -> null
                                    }
                                EditorialThreadRow(
                                    modifier = Modifier
                                        .padding(bottom = if (isLast) 8.dp else 0.dp)
                                        .animateItem(
                                            fadeInSpec = tween(150),
                                            placementSpec = MotionTokens.PlacementSpring,
                                            fadeOutSpec = tween(120),
                                        )
                                        .revealProgress(cardReveal),
                                    thread = thread,
                                    shape = cardShape,
                                    showBottomDivider = !isLast,
                                    channelLabel = threadChannelLabel,
                                    aiFeedHeadline = hubFeedByThreadId[thread.id]?.headline?.takeIf { it.isNotBlank() },
                                    hasUnseenCompletion = thread.id in state.unseenCompletedThreadIds,
                                    hasUnsentDraft = thread.id in state.unsentDraftThreadIds,
                                    onClick = { onOpenThread(thread.id) },
                                    onRename = { renamingThread = thread },
                                    highlight = searchQuery,
                                    onOpenWorkspace = onOpenWorkspace,
                                    onTogglePin = {
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            runCatching {
                                                store.api.patchThread(creds, thread.id, pinned = thread.pinnedAt == null)
                                            }
                                        }
                                    },
                                    onToggleArchive = {
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            runCatching {
                                                store.api.patchThread(creds, thread.id, archived = thread.archivedAt == null)
                                                store.refreshBootstrap()
                                            }
                                        }
                                    },
                                    onDelete = {
                                        if (thread.worktreePath != null) {
                                            pendingDeleteWorktreeThread = thread
                                        } else {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.deleteThread(creds, thread.id) }
                                                    .onSuccess { store.refreshBootstrap() }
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
    }

    if (showNewThreadSheet) {
        NewThreadSheet(
            store = store,
            projects = state.projects,
            presetProjectId = newThreadPresetProjectId,
            onDismiss = { showNewThreadSheet = false },
            onCreated = { thread ->
                showNewThreadSheet = false
                onOpenThread(thread.id)
            },
        )
    }

    pendingDeleteWorktreeThread?.let { target ->
        val sharedByOtherThreads = state.threads.any {
            it.id != target.id && (it.worktreePath ?: it.cwd) == target.worktreePath
        }
        DeleteWorktreeThreadDialog(
            thread = target,
            sharedByOtherThreads = sharedByOtherThreads,
            busy = deletingWorktreeThread,
            onDismiss = { if (!deletingWorktreeThread) pendingDeleteWorktreeThread = null },
            onConfirm = { removeWt, force, deleteBranch ->
                val creds = store.currentCreds() ?: return@DeleteWorktreeThreadDialog
                deletingWorktreeThread = true
                scope.launch {
                    runCatching {
                        store.api.deleteThread(
                            creds = creds,
                            threadId = target.id,
                            removeWorktree = removeWt,
                            force = force,
                            deleteBranch = deleteBranch,
                        )
                    }.onSuccess { res ->
                        pendingDeleteWorktreeThread = null
                        store.refreshBootstrap()
                        val msg = when {
                            !res.worktreeError.isNullOrBlank() -> "会话已删除（${res.worktreeError}）"
                            res.worktreeRemoved && res.branchDeleted -> "已删除会话并清理 Worktree 及分支"
                            res.worktreeRemoved -> "已删除会话并清理 Worktree"
                            else -> "已删除会话"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                    }
                    deletingWorktreeThread = false
                }
            },
        )
    }

    if (showAddProjectSheet) {
        AddProjectSheet(
            store = store,
            initialPath = state.homeDir,
            onDismiss = { showAddProjectSheet = false },
            onAdded = {
                showAddProjectSheet = false
                scope.launch { store.refreshBootstrap() }
                Toast.makeText(context, "已添加项目：${it.name}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    renamingThread?.let { target ->
        var nextTitle by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingThread = null },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = nextTitle,
                    onValueChange = { nextTitle = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = nextTitle.trim()
                        if (trimmed.isNotEmpty()) {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.patchThread(creds, target.id, title = trimmed) }
                            }
                        }
                        renamingThread = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingThread = null }) { Text("取消") }
            },
        )
    }

        if (showHostFleetSheet) {
            dev.keycode.app.ui.components.HostFleetSheet(
                store = store,
                savedHosts = state.preferences.savedHosts,
                activeHost = state.preferences.credentials,
                onDismiss = { showHostFleetSheet = false },
            )
        }

        if (showActivityInbox) {
            ActivityInboxSheet(
                feed = state.activityFeed,
                loading = state.activityLoading,
                offlineOutbox = state.offlineOutbox,
                onRefresh = { store.refreshActivity() },
                onOpenThread = { tid ->
                    showActivityInbox = false
                    onOpenThread(tid)
                },
                onRetryOutbox = { store.drainOfflineOutbox() },
                onClearOutbox = { store.clearOfflineOutbox() },
                onDismiss = { showActivityInbox = false },
            )
        }

        previewArtifactId?.let { artId ->
            dev.keycode.app.ui.components.ArtifactViewerDialog(
                artifactId = artId,
                fetchArtifact = { id, version ->
                    val creds = store.currentCreds()
                        ?: return@ArtifactViewerDialog Result.failure(IllegalStateException("未连接到宿主机"))
                    runCatching { store.api.getArtifact(creds, id, version) }
                },
                onRestoreVersion = { id, version ->
                    val creds = store.currentCreds()
                        ?: return@ArtifactViewerDialog Result.failure(IllegalStateException("未连接到宿主机"))
                    runCatching { store.api.restoreArtifactVersion(creds, id, version) }
                },
                onOpenArtifact = { nextId -> previewArtifactId = nextId },
                onActivateThemePack = { pack ->
                    scope.launch {
                        store.prefs.activateThemePack(
                            packId = pack.id,
                            suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                        )
                    }
                },
                onDismiss = { previewArtifactId = null },
            )
        }

        if (showUsageSheet) {
            UsageQuerySheet(
                threads = state.threads,
                archivedThreads = state.archivedThreads,
                activeContextStats = state.activeThreadDetail?.contextStats,
                hostname = state.hostname,
                latencyMs = state.latencyMs,
                onOpenThread = { tid ->
                    showUsageSheet = false
                    onOpenThread(tid)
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
}

@Composable
private fun FocusThreadRow(
    thread: ThreadSummary,
    projectLabel: String?,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val statusSpec = remember(
        thread.status,
        thread.isCompacting,
        thread.pendingRequest?.id,
        thread.pendingRequest?.method,
        thread.autoResume?.armed,
        thread.swarmSummary,
    ) {
        resolveThreadRowStatus(
            thread = thread,
            hasUnseenCompletion = false,
            isSelected = false,
            isArchived = false,
        )
    }
    val subColor = when {
        statusSpec != null && statusSpec.kind != dev.keycode.app.ui.components.ThreadRowStatusKind.RUNNING ->
            threadRowStatusColor(statusSpec.kind, palette, isDark)
        else -> palette.secondaryText
    }
    val isWaiting = thread.status == "waiting"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProviderBrandIcon(
            provider = thread.provider,
            modelId = thread.modelId,
            engine = thread.engine,
            size = 16.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = thread.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!projectLabel.isNullOrBlank()) {
                    Text(
                        text = projectLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                    )
                }
            }
            val sub = if (isWaiting && thread.pendingRequest != null) {
                thread.pendingRequest.title
            } else {
                thread.latestAssistantPreview
            }
            if (!sub.isNullOrBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ThreadRowStatusSlot(
            statusSpec = statusSpec,
            fallbackTime = "",
            isSelected = false,
            asPill = true,
            startedAtIso = resolveThreadTimerStartIso(thread.runningStartedAt, thread.updatedAt),
        )
    }
}

@Composable
private fun EditorialThreadRow(
    modifier: Modifier = Modifier,
    thread: ThreadSummary,
    shape: androidx.compose.ui.graphics.Shape,
    showBottomDivider: Boolean,
    channelLabel: String? = null,
    aiFeedHeadline: String? = null,
    hasUnseenCompletion: Boolean = false,
    hasUnsentDraft: Boolean = false,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
    onOpenWorkspace: (String) -> Unit,
    highlight: String = "",
) {
    var menuOpen by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val menuScale = remember { Animatable(0.88f) }
    val menuAlpha = remember { Animatable(0f) }
    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            menuScale.snapTo(0.88f)
            menuAlpha.snapTo(0f)
            launch { menuAlpha.animateTo(1f, animationSpec = tween(durationMillis = 110)) }
            menuScale.animateTo(1f, animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f))
        }
    }
    val palette = LocalKeyCodePalette.current
    val isWaiting = thread.status == "waiting"
    val isError = thread.status == "error"
    val isArchived = !thread.archivedAt.isNullOrBlank()
    val statusSpec = remember(
        thread.status,
        thread.isCompacting,
        thread.pendingRequest?.id,
        thread.pendingRequest?.method,
        thread.autoResume?.armed,
        thread.swarmSummary,
        hasUnseenCompletion,
        isArchived,
    ) {
        resolveThreadRowStatus(
            thread = thread,
            hasUnseenCompletion = hasUnseenCompletion,
            isSelected = false,
            isArchived = isArchived,
        )
    }
    val brandAlpha = remember(statusSpec, isArchived) {
        resolveThreadRowBrandAlpha(
            statusSpec = statusSpec,
            isSelected = false,
            isArchived = isArchived,
        )
    }
    val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuOpen = true
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .graphicsLayer { alpha = brandAlpha },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    ProviderBrandIcon(
                        provider = thread.provider,
                        modelId = thread.modelId,
                        engine = thread.engine,
                        size = 15.dp,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (hasUnsentDraft && !isArchived) {
                        KcIcon(
                            resId = R.drawable.ic_t3_draft_pen,
                            contentDescription = "有未发送草稿",
                            tint = palette.mutedText.copy(alpha = 0.85f),
                            size = 12.dp,
                        )
                    }
                    Text(
                        text = remember(thread.title, highlight) {
                            highlightMatches(thread.title, highlight, palette.accent, palette.accentSoft)
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (statusSpec?.emphasizeTitle == true && !isArchived) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isArchived) palette.mutedText else palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (thread.pinnedAt != null) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = "已置顶",
                            tint = palette.accent,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                ThreadRowStatusSlot(
                    statusSpec = statusSpec,
                    fallbackTime = relTime,
                    isSelected = false,
                    startedAtIso = resolveThreadTimerStartIso(thread.runningStartedAt, thread.updatedAt),
                )
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "操作",
                            modifier = Modifier.size(16.dp),
                            tint = palette.mutedText.copy(alpha = 0.72f),
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        modifier = Modifier.graphicsLayer {
                            scaleX = menuScale.value
                            scaleY = menuScale.value
                            alpha = menuAlpha.value
                        },
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (thread.pinnedAt != null) "取消置顶" else "置顶会话") },
                            onClick = { menuOpen = false; onTogglePin() },
                        )
                        DropdownMenuItem(
                            text = { Text("重命名") },
                            onClick = { menuOpen = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text("打开工作区") },
                            onClick = { menuOpen = false; onOpenWorkspace(thread.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("复制会话 ID") },
                            onClick = {
                                menuOpen = false
                                clipboard.setText(AnnotatedString(thread.id))
                                Toast.makeText(context, "会话 ID 已复制", Toast.LENGTH_SHORT).show()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (thread.archivedAt != null) "恢复会话" else "归档会话") },
                            onClick = { menuOpen = false; onToggleArchive() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除会话", color = palette.danger) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }

            if (!aiFeedHeadline.isNullOrBlank() && !isWaiting && !isError && highlight.isBlank()) {
                dev.keycode.app.ui.components.HubFeedHeadlinePill(
                    headline = aiFeedHeadline,
                    modifier = Modifier.padding(start = 24.dp, end = 10.dp),
                )
            }
            val preview = when {
                isWaiting && thread.pendingRequest != null -> "等待处理：${thread.pendingRequest.title}"
                isError && !thread.lastError.isNullOrBlank() -> thread.lastError
                else -> thread.latestAssistantPreview
            }
            if (!preview.isNullOrBlank()) {
                Text(
                    text = remember(preview, highlight) {
                        highlightMatches(preview, highlight, palette.accent, palette.accentSoft)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        isWaiting -> palette.warning
                        isError -> palette.danger
                        else -> palette.secondaryText
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 10.dp),
                )
            }

            val metaParts = remember(channelLabel, thread.branch, thread.worktreePath, thread.todoSummary, thread.contextPercent, thread.cacheHitRate) {
                buildList {
                    if (!channelLabel.isNullOrBlank()) add(channelLabel to true)
                    if (!thread.branch.isNullOrBlank()) {
                        val b = if (thread.worktreePath != null) "WT:${thread.branch}" else thread.branch
                        add(b to (thread.worktreePath != null))
                    }
                    if (thread.todoSummary.total > 0) {
                        val s = thread.todoSummary
                        val todoLabel = when {
                            s.failed > 0 -> "待办 ${s.resolved}/${s.total} · ${s.failed}失败"
                            s.skipped > 0 && s.isAllResolved -> "待办 ${s.resolved}/${s.total} · ${s.skipped}跳过"
                            else -> "待办 ${s.resolved}/${s.total}"
                        }
                        add(todoLabel to false)
                    }
                    if (thread.contextPercent > 0) {
                        val ctxText = dev.keycode.app.ui.components.formatCompactContextPercent(1, thread.contextPercent)
                        val label = if (thread.cacheHitRate > 0.5) {
                            String.format(Locale.US, "窗口 %s · %.0f%%缓存", ctxText, thread.cacheHitRate)
                        } else {
                            "窗口 $ctxText"
                        }
                        add(label to false)
                    }
                }
            }
            if (metaParts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 10.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    metaParts.forEachIndexed { i, (label, accented) ->
                        if (i > 0) {
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText.copy(alpha = 0.6f),
                            )
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (accented) palette.accent else palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (showBottomDivider) {
            EditorialHairline(startIndent = 38.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewThreadSheet(
    store: KeyCodeStore,
    projects: List<ProjectRecord>,
    presetProjectId: String?,
    onDismiss: () -> Unit,
    onCreated: (ThreadSummary) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var selectedProjectId by remember { mutableStateOf(presetProjectId) }
    var title by remember { mutableStateOf("") }
    val preferencesState by store.state.collectAsState()
    val enabledChannels = remember(preferencesState.channels) {
        preferencesState.channels.filter { it.enabled }
    }
    val defaultChannel = remember(enabledChannels) {
        enabledChannels.find { it.isDefault } ?: enabledChannels.firstOrNull()
    }
    var selectedChannelId by remember(defaultChannel?.id) { mutableStateOf(defaultChannel?.id) }
    var fallbackEngine by remember { mutableStateOf("pi") }
    val selectedChannel = enabledChannels.find { it.id == selectedChannelId }
    val effectiveEngine = selectedChannel?.driver ?: fallbackEngine
    val prefs = preferencesState.preferences
    var projectWtOptions by remember(selectedProjectId) {
        mutableStateOf<ProjectWorktreeOptionsResponse?>(null)
    }
    LaunchedEffect(selectedProjectId) {
        val pid = selectedProjectId
        val creds = store.currentCreds()
        if (pid == null || creds == null) {
            projectWtOptions = null
            return@LaunchedEffect
        }
        projectWtOptions = runCatching { store.api.getProjectWorktreeOptions(creds, pid) }.getOrNull()
    }

    val existingNonMain = remember(projectWtOptions) {
        projectWtOptions?.worktrees.orEmpty().filter { !it.isMain }
    }
    val canUseWorktree = selectedProjectId != null && (projectWtOptions?.isRepo != false)
    var workspaceModeTouched by remember { mutableStateOf(false) }
    var workspaceMode by remember {
        mutableStateOf(
            if (prefs.defaultWorkspaceMode == "worktree" && selectedProjectId != null) {
                "new_worktree"
            } else {
                "root"
            },
        )
    }
    LaunchedEffect(selectedProjectId, prefs.defaultWorkspaceMode) {
        if (selectedProjectId == null) {
            workspaceMode = "root"
        } else if (!workspaceModeTouched) {
            workspaceMode = if (prefs.defaultWorkspaceMode == "worktree") "new_worktree" else "root"
        } else if (workspaceMode == "attach_worktree") {
            workspaceMode = if (prefs.defaultWorkspaceMode == "worktree") "new_worktree" else "root"
        }
    }
    var worktreeBranch by remember { mutableStateOf("") }
    var selectedBaseRef by remember(selectedProjectId) { mutableStateOf<String?>(null) }
    var runSetupScript by remember(projectWtOptions?.hasSetupScript) {
        mutableStateOf(projectWtOptions?.hasSetupScript == true)
    }
    var selectedAttachPath by remember(existingNonMain) {
        mutableStateOf(existingNonMain.firstOrNull()?.path)
    }
    var creating by remember { mutableStateOf(false) }
    val palette = LocalKeyCodePalette.current
    val mono = dev.keycode.app.ui.theme.LocalCodeFontFamily.current
    val branchPreview = remember(title, prefs.worktreeBranchNamingStrategy, prefs.worktreeBranchPrefix) {
        suggestWorktreeBranchName(
            hint = title.ifBlank { "task" },
            strategy = prefs.worktreeBranchNamingStrategy,
            prefix = prefs.worktreeBranchPrefix,
        )
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "新建会话",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )

            if (projects.isNotEmpty()) {
                Text("所属项目", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedProjectId == null,
                        onClick = {
                            selectedProjectId = null
                            workspaceMode = "root"
                        },
                        label = { Text("主目录（无项目）") },
                    )
                    for (p in projects) {
                        FilterChip(
                            selected = selectedProjectId == p.id,
                            onClick = { selectedProjectId = p.id },
                            leadingIcon = {
                                dev.keycode.app.ui.components.ProjectAvatarBadge(
                                    name = p.name,
                                    rootPath = p.rootPath,
                                    size = 18.dp,
                                    projectId = p.id,
                                    hasFavicon = p.hasFavicon,
                                )
                            },
                            label = { Text(p.name) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("会话标题（可留空，发送首条消息自动命名）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (enabledChannels.isNotEmpty()) {
                Text("Agent 渠道", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (channel in enabledChannels) {
                        FilterChip(
                            selected = selectedChannelId == channel.id,
                            onClick = {
                                selectedChannelId = channel.id
                            },
                            label = {
                                Text(if (channel.isDefault) "${channel.name} · 默认" else channel.name)
                            },
                        )
                    }
                }
                val channelHint = buildString {
                    selectedChannel?.description?.takeIf { it.isNotBlank() }?.let { append(it) }
                    val defaultModel = selectedChannel?.config?.defaultModelId?.takeIf { it.isNotBlank() }
                    if (defaultModel != null) {
                        if (isNotEmpty()) append(" · ")
                        val defaultProvider = selectedChannel.config.defaultProvider?.takeIf { it.isNotBlank() }
                        append(if (defaultProvider != null) "$defaultProvider/$defaultModel" else defaultModel)
                    }
                }
                if (channelHint.isNotBlank()) {
                    Text(
                        text = channelHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text("会话引擎", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = fallbackEngine == "pi",
                        onClick = { fallbackEngine = "pi" },
                        label = { Text("Pi（本地 RPC）") },
                    )
                    FilterChip(
                        selected = fallbackEngine == "agy",
                        onClick = { fallbackEngine = "agy" },
                        label = { Text("Antigravity（ACP）") },
                    )
                }
            }

            if (effectiveEngine == "agy") {
                Text(
                    text = "将使用单实例 Antigravity 托管运行时；如需安装或切换登录方式，请前往 设置 → Agent 管理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "工作区模式",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = workspaceMode == "root" || !canUseWorktree,
                    onClick = {
                        workspaceModeTouched = true
                        workspaceMode = "root"
                    },
                    label = { Text("本地") },
                )
                FilterChip(
                    selected = workspaceMode == "new_worktree" && canUseWorktree,
                    enabled = canUseWorktree,
                    onClick = {
                        workspaceModeTouched = true
                        workspaceMode = "new_worktree"
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.AccountTree, null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("新建 Worktree") },
                )
                if (canUseWorktree && existingNonMain.isNotEmpty()) {
                    FilterChip(
                        selected = workspaceMode == "attach_worktree",
                        onClick = {
                            workspaceModeTouched = true
                            workspaceMode = "attach_worktree"
                            if (selectedAttachPath == null) {
                                selectedAttachPath = existingNonMain.firstOrNull()?.path
                            }
                        },
                        label = { Text("已有 (${existingNonMain.size})") },
                    )
                }
            }

            if (canUseWorktree && workspaceMode == "new_worktree") {
                OutlinedTextField(
                    value = worktreeBranch,
                    onValueChange = { worktreeBranch = it },
                    label = { Text("新分支名（可选）") },
                    placeholder = { Text(branchPreview) },
                    supportingText = {
                        if (worktreeBranch.isBlank()) {
                            Text(
                                text = "留空将自动生成：$branchPreview",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                val branchChoices = remember(projectWtOptions) {
                    buildList {
                        projectWtOptions?.currentBranch?.takeIf { it.isNotBlank() && it != "HEAD (detached)" }?.let { add(it) }
                        projectWtOptions?.branches.orEmpty().forEach { b ->
                            if (b.isNotBlank() && !contains(b)) add(b)
                        }
                    }.take(8)
                }
                if (branchChoices.isNotEmpty()) {
                    Text(
                        text = "基线分支",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val defaultBaseLabel = formatWorktreeOriginPolicyLabel(
                            prefs.worktreeStartFromOriginPolicy,
                            withDefaultPrefix = true,
                        )
                        FilterChip(
                            selected = selectedBaseRef == null,
                            onClick = { selectedBaseRef = null },
                            label = { Text(defaultBaseLabel) },
                        )
                        branchChoices.forEach { b ->
                            FilterChip(
                                selected = selectedBaseRef == b,
                                onClick = { selectedBaseRef = b },
                                label = { Text(b) },
                            )
                        }
                    }
                }

                if (projectWtOptions?.hasSetupScript == true) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.cardAlt)
                            .clickable { runSetupScript = !runSetupScript }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "运行 apsis.json 初始化脚本",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                            )
                            projectWtOptions?.setupScriptPreview?.let { preview ->
                                Text(
                                    text = preview,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Switch(
                            checked = runSetupScript,
                            onCheckedChange = { runSetupScript = it },
                        )
                    }
                }
            } else if (canUseWorktree && workspaceMode == "attach_worktree") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    existingNonMain.forEach { wt ->
                        val selected = selectedAttachPath == wt.path
                        val folder = formatWorktreeFolderName(wt.path)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accentSoft else palette.cardAlt)
                                .border(
                                    width = if (selected) 1.dp else 0.5.dp,
                                    color = if (selected) palette.accent else palette.border,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { selectedAttachPath = wt.path }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { selectedAttachPath = wt.path },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = wt.branch ?: if (wt.isDetached) "游离 HEAD" else folder,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = mono,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(folder)
                                        if (wt.dirtyCount > 0) append(" · ${wt.dirtyCount} 脏改动")
                                        if (!wt.threadTitle.isNullOrBlank()) append(" · 关联: ${wt.threadTitle}")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    scope.launch {
                        creating = true
                        val creds = store.currentCreds()
                        if (creds == null) {
                            creating = false
                            return@launch
                        }
                        val createWt = canUseWorktree && workspaceMode == "new_worktree"
                        val attachPath = if (canUseWorktree && workspaceMode == "attach_worktree") {
                            selectedAttachPath
                        } else {
                            null
                        }
                        runCatching {
                            store.api.createThreadWithMeta(
                                creds = creds,
                                projectId = selectedProjectId,
                                title = title.trim().ifBlank { null },
                                createWorktree = createWt,
                                createWorktreeBranch = if (createWt) worktreeBranch.trim().ifBlank { null } else null,
                                worktreeOptions = if (createWt) {
                                    prefs.toWorktreeCreateOptions(
                                        baseRef = selectedBaseRef,
                                        runSetupScript = runSetupScript,
                                    )
                                } else {
                                    null
                                },
                                attachWorktreePath = attachPath,
                                engine = effectiveEngine,
                                channelId = selectedChannel?.id,
                                agyAccount = null,
                            )
                        }.onSuccess { result ->
                            store.upsertThreadLocally(result.thread)
                            runCatching { store.refreshBootstrap() }
                            creating = false
                            val wtFeedback = summarizeWorktreeMetaFeedback(result.worktreeMeta)
                            if (createWt && !result.thread.worktreePath.isNullOrBlank()) {
                                val label = result.thread.branch?.takeIf { it.isNotBlank() }
                                    ?: formatWorktreeFolderName(result.thread.worktreePath)
                                val msg = if (!wtFeedback.isNullOrBlank()) {
                                    "已创建隔离 Worktree: $label ($wtFeedback)"
                                } else {
                                    "已创建隔离 Worktree: $label"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } else if (!wtFeedback.isNullOrBlank()) {
                                Toast.makeText(context, wtFeedback, Toast.LENGTH_SHORT).show()
                            }
                            onCreated(result.thread)
                        }.onFailure { err ->
                            creating = false
                            Toast.makeText(context, err.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                enabled = !creating && (workspaceMode != "attach_worktree" || selectedAttachPath != null),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (creating) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text("创建并进入会话")
            }
        }
    }
}

private val CLONE_SHORTHAND_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
private val CLONE_SCP_REGEX = Regex("^([A-Za-z0-9._-]+@)?([A-Za-z0-9.-]+):([^/].+)$")
private val CLONE_WEB_SUBPATHS = setOf(
    "tree", "blob", "src", "raw", "issues", "pull", "pulls", "commits", "commit",
    "releases", "wiki", "actions", "settings", "compare", "discussions", "branches", "tags",
)

internal fun previewNormalizedCloneTarget(raw: String): Pair<String, String>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("-") || trimmed.any { it.isWhitespace() }) return null
    val low = trimmed.lowercase()
    if (low.startsWith("file:") || low.startsWith("ext:") || low.startsWith("javascript:")) return null

    if (!trimmed.contains("://") && !trimmed.contains(":") && CLONE_SHORTHAND_REGEX.matches(trimmed)) {
        val clean = trimmed.removeSuffix(".git")
        val slug = clean.substringAfter('/').takeIf { it.isNotBlank() && it != "." && it != ".." } ?: return null
        return "https://github.com/$clean.git" to slug
    }
    if (low.startsWith("https://") || low.startsWith("http://")) {
        val scheme = if (low.startsWith("http://")) "http://" else "https://"
        val withoutScheme = trimmed.substring(scheme.length)
        val noFragOrQuery = withoutScheme.substringBefore('#').substringBefore('?')
        val slashIdx = noFragOrQuery.indexOf('/')
        if (slashIdx <= 0) return null
        val hostPort = noFragOrQuery.substring(0, slashIdx)
        var segments = noFragOrQuery.substring(slashIdx + 1).split('/').filter { it.isNotBlank() }
        val dashIdx = segments.indexOf("-")
        if (dashIdx >= 2) {
            segments = segments.take(dashIdx)
        } else if (segments.size >= 3 && segments[2].lowercase() in CLONE_WEB_SUBPATHS) {
            segments = segments.take(2)
        }
        if (segments.size < 2 || segments.any { it == "." || it == ".." }) return null
        val repoPath = segments.joinToString("/").removeSuffix(".git")
        val slug = repoPath.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return null
        return "$scheme$hostPort/$repoPath.git" to slug
    }
    val noFrag = trimmed.substringBefore('#').substringBefore('?')
    if (low.startsWith("ssh://")) {
        val pathPart = noFrag.substringAfter("ssh://").substringAfter('/', "")
        val segments = pathPart.split('/').filter { it.isNotBlank() }
        if (segments.size < 2 || segments.any { it == "." || it == ".." }) return null
        val slug = segments.last().removeSuffix(".git").takeIf { it.isNotBlank() } ?: return null
        return noFrag to slug
    }
    val scp = CLONE_SCP_REGEX.matchEntire(noFrag)
    if (scp != null) {
        val segments = scp.groupValues[3].trimStart('/').split('/').filter { it.isNotBlank() }
        if (segments.size < 2 || segments.any { it == "." || it == ".." }) return null
        val slug = segments.last().removeSuffix(".git").takeIf { it.isNotBlank() } ?: return null
        return noFrag to slug
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddProjectSheet(
    store: KeyCodeStore,
    initialPath: String,
    onDismiss: () -> Unit,
    onAdded: (ProjectRecord) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current

    var mode by remember { mutableStateOf("browse") } // "browse" | "clone"
    var folderData by remember { mutableStateOf<BrowseFoldersResponse?>(null) }
    var browseError by remember { mutableStateOf<String?>(null) }
    var customName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    // Wave P5-1: Clone from Git URL state
    var cloneUrlInput by remember { mutableStateOf("") }
    var cloneBranchInput by remember { mutableStateOf("") }
    var cloneShallow by remember { mutableStateOf(true) }
    var cloning by remember { mutableStateOf(false) }
    var cloneError by remember { mutableStateOf<String?>(null) }

    fun loadDir(path: String?) {
        scope.launch {
            loading = true
            browseError = null
            val creds = store.currentCreds()
            if (creds == null) {
                browseError = "未连接到宿主机"
                loading = false
                return@launch
            }
            runCatching { store.api.browseHostFolders(creds, path) }
                .onSuccess { folderData = it }
                .onFailure { browseError = it.message ?: "无法浏览宿主机目录" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        loadDir(initialPath.ifBlank { null })
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(max = 600.dp)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "添加电脑主机项目",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )

            // Wave P5-1: 2-segment switcher (本地目录 | 克隆仓库)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("browse" to "本地目录", "clone" to "克隆仓库").forEach { (key, label) ->
                    val active = mode == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.card else Color.Transparent)
                            .border(
                                width = if (active) 0.75.dp else 0.dp,
                                color = if (active) palette.accent.copy(alpha = 0.45f) else Color.Transparent,
                                shape = RoundedCornerShape(9.dp),
                            )
                            .clickable(enabled = !cloning) { mode = key }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (active) palette.foreground else palette.mutedText,
                        )
                    }
                }
            }

            if (mode == "clone") {
                val targetParent = folderData?.currentPath?.ifBlank { initialPath } ?: initialPath
                val preview = remember(cloneUrlInput) { previewNormalizedCloneTarget(cloneUrlInput) }
                val effectiveFolder = customName.trim().ifBlank { preview?.second.orEmpty() }

                Text(
                    text = "目标父目录：${targetParent.ifBlank { "宿主机默认目录" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                OutlinedTextField(
                    value = cloneUrlInput,
                    onValueChange = {
                        cloneUrlInput = it
                        cloneError = null
                    },
                    label = { Text("仓库链接或 owner/repo") },
                    placeholder = { Text("如 pingdotgg/t3code 或 GitHub / GitLab / Forgejo 链接") },
                    singleLine = true,
                    enabled = !cloning,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (preview != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "归一化地址：${preview.first}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (effectiveFolder.isNotBlank() && targetParent.isNotBlank()) {
                            Text(
                                text = "本地路径：${targetParent.trimEnd('/')}/$effectiveFolder",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("目录/项目名（可选）") },
                        singleLine = true,
                        enabled = !cloning,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = cloneBranchInput,
                        onValueChange = { cloneBranchInput = it },
                        label = { Text("分支（可选）") },
                        singleLine = true,
                        enabled = !cloning,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (cloneShallow) "浅克隆 (--depth 1)：开启" else "浅克隆 (--depth 1)：关闭",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (cloneShallow) palette.accent else palette.secondaryText,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (cloneShallow) palette.accentSoft else palette.well)
                            .border(
                                0.75.dp,
                                if (cloneShallow) palette.accent.copy(alpha = 0.5f) else palette.hairline,
                                CircleShape,
                            )
                            .clickable(enabled = !cloning) { cloneShallow = !cloneShallow }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    Text(
                        text = "修改父目录 → 切回「本地目录」浏览",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }

                if (!cloneError.isNullOrBlank()) {
                    Text(
                        text = cloneError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                }

                Button(
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        cloning = true
                        cloneError = null
                        scope.launch {
                            runCatching {
                                store.api.cloneProject(
                                    creds = creds,
                                    repoUrl = cloneUrlInput.trim(),
                                    parentDir = targetParent.ifBlank { null },
                                    folderName = customName.trim().ifBlank { null },
                                    branch = cloneBranchInput.trim().ifBlank { null },
                                    shallow = cloneShallow,
                                    name = customName.trim().ifBlank { null },
                                )
                            }.onSuccess { res ->
                                cloning = false
                                store.upsertProjectLocally(res.project)
                                store.refreshBootstrap()
                                val msg = if (res.alreadyExisted) {
                                    "目录已是 Git 仓库，已直接注册：${res.project.name}"
                                } else {
                                    "已克隆并添加项目：${res.project.name}"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                onAdded(res.project)
                            }.onFailure { err ->
                                cloning = false
                                cloneError = err.message ?: "克隆仓库失败"
                            }
                        }
                    },
                    enabled = !cloning && cloneUrlInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (cloning) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = palette.onAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("正在宿主机克隆仓库…")
                    } else {
                        Text("克隆并添加项目")
                    }
                }
            } else {
                Text(
                    text = folderData?.currentPath ?: if (browseError != null) "宿主机目录加载失败" else "正在浏览主机目录…",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (browseError != null) palette.danger else MaterialTheme.colorScheme.primary,
                )

                if (!browseError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = browseError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.danger,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = { loadDir(folderData?.currentPath ?: initialPath.ifBlank { null }) },
                            enabled = !loading,
                        ) {
                            Text("重试")
                        }
                    }
                }

                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("项目名称（可留空自动取目录名）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val parent = folderData?.parentPath
                    OutlinedButton(
                        onClick = { if (parent != null) loadDir(parent) },
                        enabled = parent != null && !loading,
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("上一级")
                    }
                    Button(
                        onClick = {
                            val currentPath = folderData?.currentPath ?: return@Button
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching {
                                    store.api.createProject(creds, currentPath, customName.trim().ifBlank { null })
                                }.onSuccess {
                                    store.upsertProjectLocally(it)
                                    onAdded(it)
                                }
                                    .onFailure { Toast.makeText(context, it.message ?: "添加失败", Toast.LENGTH_SHORT).show() }
                            }
                        },
                        enabled = folderData != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("使用当前目录")
                    }
                }

                HorizontalDivider()

                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(folderData?.entries.orEmpty(), key = { it.fullPath }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name) },
                            supportingContent = if (entry.isGitRepo) {
                                { Text("Git 仓库", color = MaterialTheme.colorScheme.secondary) }
                            } else null,
                            leadingContent = {
                                Icon(
                                    if (entry.isGitRepo) Icons.Rounded.Source else Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = if (entry.isGitRepo) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { loadDir(entry.fullPath) },
                        )
                    }
                }
            }
        }
    }
}
