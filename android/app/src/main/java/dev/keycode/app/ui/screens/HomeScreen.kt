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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.ui.components.rememberSheetReveal
import dev.keycode.app.ui.components.sheetReveal
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.KeyCodeSearchField
import dev.keycode.app.ui.components.MetaLabel
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.keycode.app.ui.components.ambientCanvas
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
    var activeOnly by rememberSaveable { mutableStateOf(false) }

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
        else filteredThreads.filter { it.status == "running" || it.status == "waiting" }
    }

    // 「只看进行中」只收窄展示范围，项目分组逻辑保持不变。
    LaunchedEffect(workingThreads.isEmpty()) {
        if (workingThreads.isEmpty()) activeOnly = false
    }
    val visibleThreads = remember(filteredThreads, workingThreads, activeOnly) {
        if (activeOnly) workingThreads else filteredThreads
    }

    val groupedByProject = remember(visibleThreads, state.projects, searchQuery, activeOnly) {
        val byProj = visibleThreads.groupBy { it.projectId }

        // 进行中/等待中的会话必须留在各自项目里（并排在最前）：
        // 之前把它们抽到「进行中」区块后，项目就只剩下「暂无会话」，看起来像 bug。
        fun rank(thread: ThreadSummary): Int = when {
            thread.status == "running" || thread.status == "waiting" -> 0
            thread.pinnedAt != null -> 1
            else -> 2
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

        // 搜索或「只看进行中」时只保留有内容的项目，避免满屏「暂无会话」。
        if (searchQuery.isBlank() && !activeOnly) sections else sections.filter { it.second.isNotEmpty() }
    }

    val palette = LocalKeyCodePalette.current
    val density = LocalDensity.current
    val homeBackdrop = rememberLayerBackdrop()
    val homeListState = rememberLazyListState()
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val topBarHeightDp = with(density) { if (topBarHeightPx > 0) topBarHeightPx.toDp() else 84.dp }
    var isRefreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        // 底层内容区：铺满全屏并带氛围光晕，被 homeBackdrop 捕获，供毛玻璃顶栏与悬浮按钮实时模糊折射。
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
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topBarHeightDp),
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(homeBackdrop)
                .ambientCanvas(palette),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                if (showHomeSkeleton) {
                    HomePreloadSkeleton(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topBarHeightDp),
                    )
                } else if (filteredThreads.isEmpty() && state.projects.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = topBarHeightDp)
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
                            )
                            Text(
                                text = "先添加一个电脑上的代码文件夹作为项目，或者直接点右下角「新建会话」开始对话。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            top = topBarHeightDp + 8.dp,
                            bottom = 104.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "search-bar") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KeyCodeSearchField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = "搜索会话、项目或分支…",
                                    modifier = Modifier.weight(1f),
                                )
                                FilterChip(
                                    selected = state.showArchived,
                                    onClick = { store.setShowArchived(!state.showArchived) },
                                    label = { Text(if (state.showArchived) "已归档" else "活跃") },
                                )
                            }
                        }
                        if (workingThreads.isNotEmpty()) {
                            item(key = "header-working") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.accentSoft.copy(alpha = if (activeOnly) 0.55f else 0.28f))
                                        .border(
                                            0.75.dp,
                                            palette.accent.copy(alpha = if (activeOnly) 0.55f else 0.25f),
                                            RoundedCornerShape(12.dp),
                                        )
                                        .clickable { activeOnly = !activeOnly }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RunningPulse(
                                        color = palette.accent,
                                        size = 12.dp,
                                    )
                                    Text(
                                        text = if (activeOnly) {
                                            "只看进行中（${workingThreads.size}）"
                                        } else {
                                            "${workingThreads.size} 个会话进行中"
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = palette.accent,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        text = if (activeOnly) "显示全部" else "只看这些",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                    )
                                }
                            }
                        }

                        for ((proj, items) in groupedByProject) {
                            item(key = "proj-header-${proj?.id ?: "none"}") {
                                val groupKey = proj?.id ?: "none"
                                val isCollapsed =
                                    groupKey in collapsedProjects && searchQuery.isBlank() && !activeOnly
                                val runningCount = items.count {
                                    it.status == "running" || it.status == "waiting"
                                }
                                val headerShape = RoundedCornerShape(14.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .clip(headerShape)
                                        .background(palette.groupedCard.copy(alpha = 0.72f))
                                        .border(0.75.dp, palette.separator.copy(alpha = 0.65f), headerShape)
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
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                if (runningCount > 0) palette.accentSoft else palette.cardAlt,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (proj != null) Icons.Rounded.FolderOpen else Icons.Rounded.Source,
                                            contentDescription = null,
                                            tint = if (runningCount > 0) palette.accent else palette.secondaryText,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    val searchHighlightColor = palette.accent
                                    val searchHighlightBackground = palette.accentSoft
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = remember(searchQuery, proj?.name) {
                                                    highlightMatches(
                                                        proj?.name ?: "独立会话",
                                                        searchQuery,
                                                        searchHighlightColor,
                                                        searchHighlightBackground,
                                                    )
                                                },
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = palette.foreground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (items.isNotEmpty()) {
                                                Text(
                                                    text = if (runningCount > 0) "${items.size} · $runningCount 运行" else "${items.size}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (runningCount > 0) palette.accent else palette.mutedText,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(
                                                            if (runningCount > 0) palette.accentSoft.copy(alpha = 0.7f) else palette.cardAlt,
                                                        )
                                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                        if (proj != null) {
                                            Text(
                                                text = remember(searchQuery, proj.rootPath) {
                                                    highlightMatches(
                                                        proj.rootPath,
                                                        searchQuery,
                                                        searchHighlightColor,
                                                        searchHighlightBackground,
                                                    )
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (proj != null && !state.showArchived) {
                                        Row(
                                            modifier = Modifier
                                                .springPress(targetScale = 0.93f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(palette.accentSoft.copy(alpha = 0.65f))
                                                .clickable {
                                                    newThreadPresetProjectId = proj.id
                                                    showNewThreadSheet = true
                                                }
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Add,
                                                contentDescription = "新建会话",
                                                tint = palette.accent,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                "新会话",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                            )
                                        }
                                    }
                                    val chevronRotation by animateFloatAsState(
                                        targetValue = if (isCollapsed) 0f else 180f,
                                        animationSpec = MotionTokens.MicroSpring,
                                        label = "project-chevron",
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ExpandMore,
                                        contentDescription = if (isCollapsed) "展开项目" else "折叠项目",
                                        tint = palette.mutedText,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .graphicsLayer { rotationZ = chevronRotation },
                                    )
                                }
                            }

                            val groupKeyForItems = proj?.id ?: "none"
                            val collapsedForItems =
                                groupKeyForItems in collapsedProjects && searchQuery.isBlank() && !activeOnly
                            if (collapsedForItems) {
                                // 折叠中：只保留标题行。
                            } else if (items.isEmpty() && proj != null && !state.showArchived) {
                                item(key = "empty-${proj.id}") {
                                    Text(
                                        text = "暂无会话，点击右侧「新会话」开始。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            } else {
                                itemsIndexed(items, key = { _, thread -> thread.id }) { index, thread ->
                                    val staggerDelay =
                                        if (expandBurstGroup == groupKeyForItems) index.coerceAtMost(6) * 26 else 0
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
                                            else -> null
                                        }
                                    ThreadCard(
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = tween(150),
                                            placementSpec = MotionTokens.PlacementSpring,
                                            fadeOutSpec = tween(120),
                                        )
                                            .revealProgress(cardReveal),
                                        thread = thread,
                                        channelLabel = threadChannelLabel,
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
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.deleteThread(creds, thread.id) }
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

        // 上层玻璃悬浮层：顶栏与新建会话 FAB 消费 homeBackdrop 实时模糊折射。
        CompositionLocalProvider(LocalLiquidBackdrop provides homeBackdrop) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { topBarHeightPx = it.height },
            ) {
                KeyCodeHeader(
                    title = "KeyCode",
                    showLogo = true,
                    scrolled = homeListState.canScrollBackward,
                    subtitleContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            val latency = state.latencyMs
                            val isConnected = state.connectionState == ConnectionState.CONNECTED
                            val dotColor = when {
                                !isConnected -> palette.danger
                                latency == null -> palette.mutedText
                                latency < 80L -> palette.success
                                latency < 250L -> palette.warning
                                else -> palette.danger
                            }
                            StatusDot(dotColor)
                            val hostText = buildString {
                                append(state.hostname.ifBlank { "hina-SER" })
                                if (isConnected && latency != null) {
                                    append(" · ${latency}ms")
                                } else if (!isConnected) {
                                    append(" · 未连接")
                                }
                            }
                            Text(
                                hostText,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        GlassActionButton(
                            iconRes = R.drawable.ic_browser_globe,
                            contentDescription = "内置浏览器",
                            onClick = onOpenBrowser,
                            size = 36.dp,
                        )
                        GlassActionButton(
                            icon = Icons.Rounded.Analytics,
                            contentDescription = "用量查询",
                            onClick = { showUsageSheet = true },
                            size = 36.dp,
                        )
                        GlassActionButton(
                            icon = Icons.Rounded.CreateNewFolder,
                            contentDescription = "添加项目",
                            onClick = { showAddProjectSheet = true },
                            size = 36.dp,
                        )
                        GlassActionButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "设置",
                            onClick = onOpenSettings,
                            size = 36.dp,
                        )
                    },
                )
                ReconnectionBanner(
                    connectionState = state.connectionState,
                    connectionError = state.connectionError,
                    onRetry = { scope.launch { store.refreshBootstrap() } },
                )
            }

            FloatingActionButton(
                onClick = {
                    newThreadPresetProjectId = state.projects.firstOrNull()?.id
                    showNewThreadSheet = true
                },
                shape = RoundedCornerShape(16.dp),
                containerColor = palette.prominentAction,
                contentColor = palette.onProminentAction,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 16.dp)
                    .springPress(targetScale = 0.93f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GradientVectorIcon(
                        iconRes = R.drawable.ic_sparkles_gradient,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                    )
                    Text("新建会话", style = MaterialTheme.typography.labelLarge)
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
                onRefresh = { scope.launch { store.refreshBootstrap() } },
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
private fun ThreadCard(
    modifier: Modifier = Modifier,
    thread: ThreadSummary,
    channelLabel: String? = null,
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
    // 菜单弹簧入场：只在打开时播一次，关闭交给 DropdownMenu 自己的淡出。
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
    val isRunning = thread.status == "running"
    val isWaiting = thread.status == "waiting"
    val isError = thread.status == "error"
    val shape = RoundedCornerShape(14.dp)
    val borderColor = when {
        isRunning -> palette.accent.copy(alpha = 0.55f)
        isWaiting -> palette.warning.copy(alpha = 0.65f)
        isError -> palette.danger.copy(alpha = 0.55f)
        else -> palette.separator
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .springPress(targetScale = 0.98f)
            .clip(shape)
            .background(
                when {
                    isWaiting -> palette.warning.copy(alpha = 0.13f)
                    isError -> palette.danger.copy(alpha = 0.10f)
                    isRunning -> palette.accentSoft.copy(alpha = 0.22f)
                    else -> palette.card
                },
            )
            .border(if (isRunning || isWaiting || isError) 1.dp else 0.75.dp, borderColor, shape)
            .border(1.dp, palette.separator, shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    menuOpen = true
                },
            )
            .padding(start = 13.dp, end = 6.dp, top = 11.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isRunning -> RunningPulse(color = palette.accent, size = 14.dp)
                // 等待用户处理：琥珀色脉冲，和 running 的强调色区分开。
                isWaiting -> RunningPulse(color = palette.warning, size = 14.dp)
                thread.pinnedAt != null -> Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = "已置顶",
                    tint = palette.accent,
                    modifier = Modifier.size(13.dp),
                )
                else -> StatusDot(if (isError) palette.danger else palette.mutedText)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = remember(thread.title, highlight) {
                    highlightMatches(thread.title, highlight, palette.accent, palette.accentSoft)
                },
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "操作",
                        modifier = Modifier.size(17.dp),
                        tint = palette.mutedText,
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
                modifier = Modifier.padding(end = 8.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!channelLabel.isNullOrBlank()) {
                MetaLabel(
                    text = channelLabel,
                    color = palette.accent,
                )
            }
            if (!thread.branch.isNullOrBlank()) {
                MetaLabel(
                    text = if (thread.worktreePath != null) "WT:${thread.branch}" else thread.branch,
                    color = if (thread.worktreePath != null) palette.accent else palette.mutedText,
                )
            }
            if (thread.todoSummary.total > 0) {
                MetaLabel(
                    text = "待办 ${thread.todoSummary.completed}/${thread.todoSummary.total}",
                    color = palette.success,
                )
            }
            if (thread.contextPercent > 0) {
                MetaLabel(
                    text = String.format(Locale.US, "%.0f%% · %.0f%%缓存", thread.contextPercent, thread.cacheHitRate),
                    color = palette.mutedText,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewThreadSheet(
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
    var agyAccountId by remember(defaultChannel?.id, preferencesState.agyAccounts, preferencesState.defaultAgyAccountId) {
        mutableStateOf(
            defaultChannel?.config?.defaultAccountId?.takeIf { defId ->
                preferencesState.agyAccounts.any { it.id == defId && it.healthStatus != "disabled" }
            }
                ?: preferencesState.defaultAgyAccountId?.takeIf { defId ->
                    preferencesState.agyAccounts.any { it.id == defId && it.healthStatus != "disabled" }
                }
                ?: preferencesState.agyAccounts
                    .firstOrNull { it.isDefault && it.healthStatus != "disabled" }
                    ?.id
                ?: preferencesState.agyAccounts
                    .firstOrNull { it.healthStatus != "disabled" }
                    ?.id,
        )
    }
    val isDefaultWorktree = preferencesState.preferences.defaultWorkspaceMode == "worktree"
    var worktreeBranch by remember { mutableStateOf(if (isDefaultWorktree) "feat-${(System.currentTimeMillis() / 1000) % 10000}" else "") }
    var creating by remember { mutableStateOf(false) }
    val palette = LocalKeyCodePalette.current

    LaunchedEffect(effectiveEngine, preferencesState.agyAccounts.size) {
        if (effectiveEngine == "agy" &&
            preferencesState.agyAccounts.isNotEmpty() &&
            preferencesState.agyAccounts.all { it.quota == null }
        ) {
            store.loadAgyQuotas(force = false)
        }
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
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
                        onClick = { selectedProjectId = null },
                        label = { Text("主目录（无项目）") },
                    )
                    for (p in projects) {
                        FilterChip(
                            selected = selectedProjectId == p.id,
                            onClick = { selectedProjectId = p.id },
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
                                val defAcc = channel.config.defaultAccountId
                                if (channel.driver == "agy" &&
                                    !defAcc.isNullOrBlank() &&
                                    preferencesState.agyAccounts.any { it.id == defAcc && it.healthStatus != "disabled" }
                                ) {
                                    agyAccountId = defAcc
                                }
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
                if (preferencesState.agyAccounts.isEmpty()) {
                    Text(
                        text = "宿主机上还没发现 Antigravity 账号（影子 HOME 为空）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        "使用的 Antigravity 账号",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val usableAccounts =
                        preferencesState.agyAccounts
                            .filter { it.healthStatus != "disabled" }
                            .sortedWith(
                                compareByDescending<AgyAccountInfo> { it.isDefault }
                                    .thenBy { it.displayName().lowercase() },
                            )
                    val blockedCount = preferencesState.agyAccounts.size - usableAccounts.size
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (account in usableAccounts) {
                            val selected = agyAccountId == account.id
                            val quotaSummary = summarizeAgyAccountQuota(account.quota)
                            val minFraction = minAgyQuotaFraction(account.quota)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) palette.accentSoft else palette.cardAlt.copy(alpha = 0.5f))
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) palette.accent else palette.separator,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { agyAccountId = account.id }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text =
                                        buildString {
                                            if (account.healthStatus == "ok") append("✓ ")
                                            append(account.displayName())
                                            if (account.isDefault) append(" · 默认")
                                        },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (selected) palette.accent else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!account.label.isNullOrBlank() && account.label.trim() != account.email) {
                                    Text(
                                        text = account.email,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (quotaSummary != null) {
                                    Text(
                                        text = quotaSummary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (minFraction != null) {
                                            quotaLevelColor(minFraction, palette)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        buildString {
                            append("每个账号一份独立登录态，互不踢线；会话绑定创建时的账号。")
                            if (blockedCount > 0) {
                                append("\n已隐藏 $blockedCount 个被 Google 停用的账号。")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = worktreeBranch,
                onValueChange = { worktreeBranch = it },
                label = { Text("可选：在新 Git Worktree 分支中隔离运行") },
                placeholder = { Text("例如 feat/mobile-refactor（留空则直接用当前目录）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    scope.launch {
                        creating = true
                        val creds = store.currentCreds()
                        if (creds == null) {
                            creating = false
                            return@launch
                        }
                        runCatching {
                            store.api.createThread(
                                creds = creds,
                                projectId = selectedProjectId,
                                title = title.trim().ifBlank { null },
                                createWorktreeBranch = worktreeBranch.trim().ifBlank { null },
                                engine = effectiveEngine,
                                channelId = selectedChannel?.id,
                                agyAccount = if (effectiveEngine == "agy") agyAccountId else null,
                            )
                        }.onSuccess { created ->
                            creating = false
                            onCreated(created)
                        }.onFailure { err ->
                            creating = false
                            Toast.makeText(context, err.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                enabled = !creating,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddProjectSheet(
    store: KeyCodeStore,
    initialPath: String,
    onDismiss: () -> Unit,
    onAdded: (ProjectRecord) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var folderData by remember { mutableStateOf<BrowseFoldersResponse?>(null) }
    var customName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    fun loadDir(path: String?) {
        scope.launch {
            loading = true
            val creds = store.currentCreds() ?: return@launch
            runCatching { store.api.browseHostFolders(creds, path) }
                .onSuccess { folderData = it }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        loadDir(initialPath.ifBlank { null })
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(max = 580.dp)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "添加电脑主机项目",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = folderData?.currentPath ?: "正在浏览主机目录…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )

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
                            }.onSuccess { onAdded(it) }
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
