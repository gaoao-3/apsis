package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.keycode.app.R
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ProjectRecord
import dev.keycode.app.data.ProjectWorktreeOptionsResponse
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.formatWorktreeBranchNamingLabel
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.formatWorktreeOriginPolicyLabel
import dev.keycode.app.data.summarizeWorktreeMetaFeedback
import dev.keycode.app.data.toWorktreeCreateOptions
import dev.keycode.app.ui.components.BottomDockRoundedMask
import dev.keycode.app.ui.components.BentoDrawerBannerCard
import dev.keycode.app.ui.components.BentoDrawerDockKey
import dev.keycode.app.ui.components.BentoPortraitHeroCard
import dev.keycode.app.ui.components.BentoQuickActionDock
import dev.keycode.app.ui.components.BentoRecentThreadCard
import dev.keycode.app.ui.components.DslHomeRenderActions
import dev.keycode.app.ui.components.DslHomeRenderData
import dev.keycode.app.ui.components.DslHomeTreeRenderer
import dev.keycode.app.ui.components.DslRecentThreadItem
import dev.keycode.app.ui.components.bentoDoubleBezelSurface
import dev.keycode.app.ui.components.bentoHardSurface
import dev.keycode.app.ui.components.bentoMicroDotCanvas
import dev.keycode.app.ui.components.bentoPrimaryBezelColor
import dev.keycode.app.ui.components.dslBackdropCanvas
import dev.keycode.app.ui.components.dslSurface
import dev.keycode.app.ui.components.resolveDslToneColor
import dev.keycode.app.ui.components.DeleteWorktreeThreadDialog
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.TopChromeEdgeMask
import dev.keycode.app.ui.components.GlassMotion
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.LocalLiquidBackdrop
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.RunningPulse
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.components.formatCleanModelName
import dev.keycode.app.ui.components.liquidGlassComposer
import dev.keycode.app.ui.components.liquidGlassDrawer
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.liquidGlassPopover
import dev.keycode.app.ui.components.springPress
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.Schedule
import dev.keycode.app.ui.components.ExternalSessionsSheet
import dev.keycode.app.ui.components.ScheduledTasksSheet
import dev.keycode.app.ui.components.VoiceFloatingPreviewIsland
import dev.keycode.app.ui.components.VoiceInlineBarCenter
import dev.keycode.app.ui.components.VoiceLockedActionCluster
import dev.keycode.app.ui.components.VoiceMicOrb
import dev.keycode.app.ui.components.VoiceTranscribingOrb
import dev.keycode.app.ui.components.rememberVoiceInputHandle
import dev.keycode.app.voice.VoicePhase
import dev.keycode.app.voice.VoiceTextMerger
import dev.keycode.app.voice.toVoiceConfig
import dev.keycode.app.ui.components.ThemePackIconOrFallback
import dev.keycode.app.ui.components.themePackEnvironmentTouchPassThrough
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackIconSlot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Immutable
private data class MainShellUiSlice(
    val projects: List<ProjectRecord>,
    val threads: List<ThreadSummary>,
    val archivedThreads: List<ThreadSummary>,
    val collapsedProjects: Set<String>,
    val connectionState: ConnectionState,
    val connectionError: String?,
    val hostname: String,
    val homeDir: String,
    val latencyMs: Long?,
    val pendingShellThreadId: String?,
    val pendingOpenNewSession: Boolean,
    val unseenCompletedThreadIds: Set<String>,
    val unsentDraftThreadIds: Set<String>,
)

@Composable
fun MainShellScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenWorkspace: (String) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenHost: () -> Unit,
    onOpenUsage: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenSettingsSubPage: (String) -> Unit,
    onNavigateToWorktrees: () -> Unit,
    onOpenGitWorktrees: ((String) -> Unit)? = null,
) {
    // 仅订阅主壳层与侧边栏需要的最小切片，彻底隔离流式输出（activeThreadDetail）对侧边栏与外框的高频重组
    val shellSliceFlow = remember(store) {
        store.state
            .map { s ->
                MainShellUiSlice(
                    projects = s.projects,
                    threads = s.threads,
                    archivedThreads = s.archivedThreads,
                    collapsedProjects = s.preferences.collapsedProjects,
                    connectionState = s.connectionState,
                    connectionError = s.connectionError,
                    hostname = s.hostname.ifBlank { s.preferences.credentials?.hostname ?: "开发主机" },
                    homeDir = s.homeDir,
                    latencyMs = s.latencyMs,
                    pendingShellThreadId = s.pendingShellThreadId,
                    pendingOpenNewSession = s.pendingOpenNewSession,
                    unseenCompletedThreadIds = s.unseenCompletedThreadIds,
                    unsentDraftThreadIds = s.unsentDraftThreadIds,
                )
            }
            .distinctUntilChanged()
    }
    val initialShellSlice = remember(store) {
        val s = store.state.value
        MainShellUiSlice(
            projects = s.projects,
            threads = s.threads,
            archivedThreads = s.archivedThreads,
            collapsedProjects = s.preferences.collapsedProjects,
            connectionState = s.connectionState,
            connectionError = s.connectionError,
            hostname = s.hostname.ifBlank { s.preferences.credentials?.hostname ?: "开发主机" },
            homeDir = s.homeDir,
            latencyMs = s.latencyMs,
            pendingShellThreadId = s.pendingShellThreadId,
            pendingOpenNewSession = s.pendingOpenNewSession,
            unseenCompletedThreadIds = s.unseenCompletedThreadIds,
            unsentDraftThreadIds = s.unsentDraftThreadIds,
        )
    }
    val state by shellSliceFlow.collectAsState(initial = initialShellSlice)
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var activeThreadId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastVisitedThreadId by rememberSaveable { mutableStateOf<String?>(null) }
    var allowHomeExit by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewThreadSheet by remember { mutableStateOf(false) }
    var newThreadPresetProjectId by remember { mutableStateOf<String?>(null) }
    var showAddProjectSheet by remember { mutableStateOf(false) }
    var showExternalSessionsSheet by remember { mutableStateOf(false) }
    var showScheduledTasksSheet by remember { mutableStateOf(false) }
    var showAgyCapabilitiesSheet by remember { mutableStateOf(false) }
    var renamingThread by remember { mutableStateOf<ThreadSummary?>(null) }

    // 统一单壳层会话跳转：承接来自用量页 / 主机页 / 通知深链的会话打开请求
    LaunchedEffect(state.pendingShellThreadId) {
        val pending = state.pendingShellThreadId ?: return@LaunchedEffect
        activeThreadId = pending
        lastVisitedThreadId = pending
        allowHomeExit = false
        store.consumePendingShellThreadId()
        if (drawerState.isOpen) {
            drawerState.close()
        }
        store.openThread(pending)
        val existsInList = state.threads.any { it.id == pending } || state.archivedThreads.any { it.id == pending }
        if (!existsInList) {
            store.refreshBootstrap()
        }
    }

    // P4-3 桌面小组件一键新会话：清空当前选中线程直达欢迎新对话画布
    LaunchedEffect(state.pendingOpenNewSession) {
        if (!state.pendingOpenNewSession) return@LaunchedEffect
        activeThreadId = null
        store.consumePendingOpenNewSession()
        if (drawerState.isOpen) {
            drawerState.close()
        }
    }

    // 主页 2 秒防误退计时窗口
    LaunchedEffect(allowHomeExit) {
        if (allowHomeExit) {
            kotlinx.coroutines.delay(2_000L)
            allowHomeExit = false
        }
    }

    // 抽屉打开（无论是点菜单按钮还是左边缘手势滑出）或关闭切换瞬间，立刻清除焦点并收起软键盘；
    // 仅在状态跃迁边沿触发，保证侧边栏完全打开后仍可正常点击搜索框输入。
    LaunchedEffect(drawerState, dismissKeyboard) {
        var closedBaselineOffset = Float.NaN
        var wasDrawerEngaged = drawerState.currentValue == DrawerValue.Open
        snapshotFlow {
            val offset = drawerState.currentOffset
            val cur = drawerState.currentValue
            val target = drawerState.targetValue
            if (cur == DrawerValue.Closed && !drawerState.isAnimationRunning && !offset.isNaN()) {
                if (closedBaselineOffset.isNaN() || offset < closedBaselineOffset) {
                    closedBaselineOffset = offset
                }
            }
            val draggedRightFromClosed =
                cur == DrawerValue.Closed &&
                    !offset.isNaN() &&
                    !closedBaselineOffset.isNaN() &&
                    offset > closedBaselineOffset + 12f
            cur == DrawerValue.Open || target == DrawerValue.Open || draggedRightFromClosed
        }
            .distinctUntilChanged()
            .collect { engaged ->
                if (engaged != wasDrawerEngaged) {
                    wasDrawerEngaged = engaged
                    dismissKeyboard()
                }
            }
    }

    // 抽屉滑动动画期间拉高 120Hz 帧率预算并暂停 lens 折射，保持锁帧跟手
    val motionScheduler = LocalMotionScheduler.current
    DisposableEffect(drawerState.isAnimationRunning) {
        if (!drawerState.isAnimationRunning) {
            onDispose {}
        } else {
            GlassMotion.gestureActive.value = true
            val lease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
            onDispose {
                lease.close()
                GlassMotion.gestureActive.value = false
            }
        }
    }

    val attentionCount = remember(state.threads) {
        state.threads.count { it.status == "waiting" }
    }
    val runningCount = remember(state.threads) {
        state.threads.count { it.status == "running" }
    }

    // 如果当前会话曾经出现在已加载列表里、随后被删除，自动回到 Gemini 新对话欢迎画布；
    // 刚由通知 / 深链 / 分叉 / Worktree 跳转进来的会话尚未出现在旧列表前绝不误踢回主页。
    var seenActiveThreadInStore by remember(activeThreadId) { mutableStateOf(false) }
    LaunchedEffect(state.threads, state.archivedThreads, activeThreadId) {
        val current = activeThreadId ?: return@LaunchedEffect
        val exists = state.threads.any { it.id == current } || state.archivedThreads.any { it.id == current }
        if (exists) {
            seenActiveThreadInStore = true
        } else if (seenActiveThreadInStore && (state.threads.isNotEmpty() || state.archivedThreads.isNotEmpty())) {
            activeThreadId = null
        }
    }

    // 分层返回处理（抽屉打开 -> 关闭抽屉；会话中 -> 返回主页；主页 -> 2 秒内再滑一次退出）
    BackHandler(enabled = drawerState.isOpen) {
        dismissKeyboard()
        scope.launch { drawerState.close() }
    }
    BackHandler(enabled = !drawerState.isOpen && activeThreadId != null) {
        dismissKeyboard()
        lastVisitedThreadId = activeThreadId
        activeThreadId = null
        allowHomeExit = false
    }
    BackHandler(enabled = !drawerState.isOpen && activeThreadId == null && !allowHomeExit) {
        allowHomeExit = true
        Toast.makeText(context, "再滑一次退出 Apsis", Toast.LENGTH_SHORT).show()
    }

    // 切换不同会话（Chat -> Chat）时用零重组 Draw 阶段轻盈淡入+微浮，避免双 ChatScreen 并存掉帧
    val threadSwitchReveal = remember { Animatable(1f) }
    var lastRenderedThreadId by remember { mutableStateOf<String?>(null) }
    var lastNonNullThreadId by remember { mutableStateOf(activeThreadId) }
    if (activeThreadId != null) {
        lastNonNullThreadId = activeThreadId
    }
    LaunchedEffect(activeThreadId) {
        val next = activeThreadId
        val prev = lastRenderedThreadId
        lastRenderedThreadId = next
        if (next != null && prev != null && next != prev) {
            motionScheduler.pulseAutoAnimation(
                level = MotionPriority.CRITICAL,
                durationNanos = 240_000_000L,
            )
            threadSwitchReveal.snapTo(0f)
            threadSwitchReveal.animateTo(1f, animationSpec = MotionTokens.PageDepthSpring)
        } else if ((next != null) != (prev != null)) {
            motionScheduler.pulseAutoAnimation(
                level = MotionPriority.CRITICAL,
                durationNanos = 260_000_000L,
            )
            threadSwitchReveal.snapTo(1f)
        } else {
            threadSwitchReveal.snapTo(1f)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.28f),
        drawerContent = {
            GeminiFloatingDrawerContent(
                store = store,
                projects = state.projects,
                threads = state.threads,
                archivedThreads = state.archivedThreads,
                collapsedProjects = state.collapsedProjects,
                unseenCompletedThreadIds = state.unseenCompletedThreadIds,
                unsentDraftThreadIds = state.unsentDraftThreadIds,
                activeThreadId = activeThreadId,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                connectionState = state.connectionState,
                hostname = state.hostname,
                latencyMs = state.latencyMs,
                attentionCount = attentionCount,
                onSelectThread = { tid ->
                    dismissKeyboard()
                    activeThreadId = tid
                    lastVisitedThreadId = tid
                    allowHomeExit = false
                    scope.launch { drawerState.close() }
                },
                onStartNewChat = {
                    dismissKeyboard()
                    if (activeThreadId != null) {
                        lastVisitedThreadId = activeThreadId
                    }
                    activeThreadId = null
                    allowHomeExit = false
                    scope.launch { drawerState.close() }
                },
                onNewThreadInProject = { pid ->
                    newThreadPresetProjectId = pid
                    showNewThreadSheet = true
                },
                onAddProject = { showAddProjectSheet = true },
                onRenameThread = { renamingThread = it },
                onOpenHost = {
                    scope.launch { drawerState.close() }
                    onOpenHost()
                },
                onOpenUsage = {
                    scope.launch { drawerState.close() }
                    onOpenUsage()
                },
                onOpenBrowser = {
                    scope.launch { drawerState.close() }
                    onOpenBrowser()
                },
                onOpenExternalSessions = {
                    scope.launch { drawerState.close() }
                    showExternalSessionsSheet = true
                },
                onOpenScheduledTasks = {
                    scope.launch { drawerState.close() }
                    showScheduledTasksSheet = true
                },
                onOpenAgyCapabilities = {
                    scope.launch { drawerState.close() }
                    showAgyCapabilitiesSheet = true
                },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                },
            )
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas),
        ) {
            val currentTid = activeThreadId
            AnimatedContent(
                targetState = currentTid != null,
                transitionSpec = {
                    val enteringChat = targetState
                    if (enteringChat) {
                        (
                            slideInHorizontally(
                                initialOffsetX = { (it * 0.16f).toInt() },
                                animationSpec = MotionTokens.ColorOsPageSlideSpring,
                            ) + fadeIn(MotionTokens.ContentEnterFadeTween) +
                                scaleIn(initialScale = 0.955f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                        ) togetherWith (
                            slideOutHorizontally(
                                targetOffsetX = { -(it * 0.06f).toInt() },
                                animationSpec = MotionTokens.ColorOsPageSlideSpring,
                            ) + fadeOut(MotionTokens.ContentExitFadeTween) +
                                scaleOut(targetScale = 0.935f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                        )
                    } else {
                        (
                            slideInHorizontally(
                                initialOffsetX = { -(it * 0.06f).toInt() },
                                animationSpec = MotionTokens.ColorOsPageSlideSpring,
                            ) + fadeIn(MotionTokens.ContentEnterFadeTween) +
                                scaleIn(initialScale = 0.935f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                        ) togetherWith (
                            slideOutHorizontally(
                                targetOffsetX = { (it * 0.18f).toInt() },
                                animationSpec = MotionTokens.ColorOsPageSlideSpring,
                            ) + fadeOut(MotionTokens.ContentExitFadeTween) +
                                scaleOut(targetScale = 0.95f, animationSpec = MotionTokens.ColorOsPageDepthSpring)
                        )
                    }
                },
                label = "shell-welcome-chat-transition",
            ) { inChat ->
                val activeTid = activeThreadId ?: lastNonNullThreadId
                if (inChat && activeTid != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val p = threadSwitchReveal.value.coerceIn(0f, 1f)
                                if (p < 0.999f) {
                                    alpha = 0.65f + 0.35f * p
                                    translationY = (1f - p) * 8.dp.toPx()
                                    val s = 0.992f + 0.008f * p
                                    scaleX = s
                                    scaleY = s
                                }
                            },
                    ) {
                        ChatScreen(
                            store = store,
                            threadId = activeTid,
                            onBack = {
                                lastVisitedThreadId = activeThreadId
                                activeThreadId = null
                                allowHomeExit = false
                            },
                            onOpenFiles = onOpenWorkspace,
                            onOpenGit = onOpenGit,
                            onOpenGitWorktrees = onOpenGitWorktrees,
                            onOpenThread = { newId ->
                                activeThreadId = newId
                                lastVisitedThreadId = newId
                                allowHomeExit = false
                                scope.launch { store.openThread(newId) }
                            },
                            isDrawerRoot = true,
                            onOpenDrawer = {
                                dismissKeyboard()
                                scope.launch { drawerState.open() }
                            },
                            onReturnHome = {
                                dismissKeyboard()
                                lastVisitedThreadId = activeThreadId
                                activeThreadId = null
                                allowHomeExit = false
                            },
                            attentionCount = attentionCount,
                        )
                    }
                } else {
                    GeminiWelcomeCanvas(
                        store = store,
                        projects = state.projects,
                        threads = state.threads,
                        lastVisitedThreadId = lastVisitedThreadId,
                        connectionState = state.connectionState,
                        connectionError = state.connectionError,
                        latencyMs = state.latencyMs,
                        attentionCount = attentionCount + runningCount,
                        onOpenDrawer = {
                            dismissKeyboard()
                            scope.launch { drawerState.open() }
                        },
                        onOpenHost = onOpenHost,
                        onOpenUsage = onOpenUsage,
                        onOpenNewThreadSheet = { pid ->
                            newThreadPresetProjectId = pid
                            showNewThreadSheet = true
                        },
                        onOpenExistingThread = { tid ->
                            activeThreadId = tid
                            lastVisitedThreadId = tid
                            allowHomeExit = false
                        },
                        onCreatedAndSent = { tid ->
                            activeThreadId = tid
                            lastVisitedThreadId = tid
                            allowHomeExit = false
                        },
                        onOpenScheduledTasks = { showScheduledTasksSheet = true },
                        onOpenCapabilities = { showAgyCapabilitiesSheet = true },
                        onOpenAppearance = { onOpenSettingsSubPage("appearance") },
                        onOpenBrowser = onOpenBrowser,
                        onOpenExternalSessions = { showExternalSessionsSheet = true },
                    )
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
            onCreated = { created ->
                showNewThreadSheet = false
                activeThreadId = created.id
                lastVisitedThreadId = created.id
                allowHomeExit = false
                scope.launch { drawerState.close() }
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
                Toast.makeText(context, "已添加项目：${it.name}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showExternalSessionsSheet) {
        ExternalSessionsSheet(
            store = store,
            onDismiss = { showExternalSessionsSheet = false },
            onOpenThread = { tid ->
                activeThreadId = tid
                lastVisitedThreadId = tid
                allowHomeExit = false
            },
        )
    }

    if (showScheduledTasksSheet) {
        ScheduledTasksSheet(
            store = store,
            projects = state.projects,
            defaultCwd = state.homeDir,
            onDismiss = { showScheduledTasksSheet = false },
        )
    }

    if (showAgyCapabilitiesSheet) {
        dev.keycode.app.ui.components.AntigravityCapabilitiesSheet(
            store = store,
            threadId = activeThreadId,
            onDismiss = { showAgyCapabilitiesSheet = false },
        )
    }

    renamingThread?.let { target ->
        var nextTitle by remember(target.id) { mutableStateOf(target.title) }
        var summarizing by remember(target.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!summarizing) renamingThread = null },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = nextTitle,
                    onValueChange = { nextTitle = it },
                    singleLine = true,
                    enabled = !summarizing,
                    label = { Text("会话标题") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = !summarizing && nextTitle.isNotBlank(),
                    onClick = {
                        val trimmed = nextTitle.trim()
                        renamingThread = null
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.patchThread(creds, target.id, title = trimmed) }
                                .onSuccess { store.refreshBootstrap() }
                                .onFailure { Toast.makeText(context, it.message ?: "重命名失败", Toast.LENGTH_SHORT).show() }
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = !summarizing,
                        onClick = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                summarizing = true
                                runCatching { store.api.summarizeThreadTitle(creds, target.id, dryRun = true) }
                                    .onSuccess { res ->
                                        nextTitle = res.title
                                        res.fallbackReason?.let { reason ->
                                            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .onFailure { err ->
                                        Toast.makeText(context, err.message ?: "AI 总结失败", Toast.LENGTH_SHORT).show()
                                    }
                                summarizing = false
                            }
                        },
                    ) {
                        if (summarizing) {
                            CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text("AI 总结")
                    }
                    TextButton(
                        enabled = !summarizing,
                        onClick = { renamingThread = null },
                    ) { Text("取消") }
                }
            },
        )
    }
}

private fun formatDrawerRelativeTime(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        val instant = Instant.parse(iso)
        val now = Instant.now()
        val diff = Duration.between(instant, now)
        val mins = diff.toMinutes()
        when {
            mins < 1L -> "刚刚"
            mins < 60L -> "${mins}分钟前"
            mins < 24L * 60L -> "${diff.toHours()}小时前"
            mins < 48L * 60L -> "昨天"
            else -> {
                val local = instant.atZone(ZoneId.systemDefault())
                DateTimeFormatter.ofPattern("MM/dd").format(local)
            }
        }
    }.getOrDefault("")
}

@Composable
private fun GeminiFloatingDrawerContent(
    store: KeyCodeStore,
    projects: List<ProjectRecord>,
    threads: List<ThreadSummary>,
    archivedThreads: List<ThreadSummary>,
    collapsedProjects: Set<String>,
    unseenCompletedThreadIds: Set<String>,
    unsentDraftThreadIds: Set<String>,
    activeThreadId: String?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    connectionState: ConnectionState,
    hostname: String,
    latencyMs: Long?,
    attentionCount: Int,
    onSelectThread: (String) -> Unit,
    onStartNewChat: () -> Unit,
    onNewThreadInProject: (String?) -> Unit,
    onAddProject: () -> Unit,
    onRenameThread: (ThreadSummary) -> Unit,
    onOpenHost: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenExternalSessions: () -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenAgyCapabilities: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var searchFocused by remember { mutableStateOf(false) }
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteWorktreeThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var deletingWorktreeThread by remember { mutableStateOf(false) }

    val runAiSummarizeThread: (ThreadSummary) -> Unit = { target ->
        scope.launch {
            val creds = store.currentCreds() ?: return@launch
            runCatching { store.api.summarizeThreadTitle(creds, target.id) }
                .onSuccess { res ->
                    store.refreshBootstrap()
                    val msg = res.fallbackReason ?: "已更新标题：${res.title}"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    Toast.makeText(context, err.message ?: "总结标题失败", Toast.LENGTH_SHORT).show()
                }
        }
    }

    val filteredThreads = remember(threads, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val list = if (q.isEmpty()) threads else threads.filter {
            it.title.lowercase().contains(q) ||
                it.projectName.orEmpty().lowercase().contains(q) ||
                it.modelId.orEmpty().lowercase().contains(q) ||
                it.branch.orEmpty().lowercase().contains(q)
        }
        list.sortedWith(
            compareByDescending<ThreadSummary> { it.pinnedAt != null }
                .thenByDescending { it.status == "waiting" }
                .thenByDescending { it.status == "running" }
                .thenByDescending { it.updatedAt },
        )
    }

    val filteredArchived = remember(archivedThreads, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) archivedThreads else archivedThreads.filter {
            it.title.lowercase().contains(q) ||
                it.projectName.orEmpty().lowercase().contains(q) ||
                it.modelId.orEmpty().lowercase().contains(q)
        }
    }

    val threadsByProject = remember(filteredThreads) {
        filteredThreads.groupBy { it.projectId ?: "__no_project__" }
    }
    val orderedProjects = remember(projects, threadsByProject) {
        projects.sortedWith(
            compareByDescending<ProjectRecord> { !threadsByProject[it.id].isNullOrEmpty() }
                .thenByDescending { proj ->
                    threadsByProject[proj.id]?.maxOfOrNull { it.updatedAt } ?: proj.createdAt
                },
        )
    }
    val orphanThreads = threadsByProject["__no_project__"].orEmpty()

    val searchBorderColor by animateColorAsState(
        targetValue = if (searchFocused) palette.accent.copy(alpha = 0.55f) else palette.border,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "drawer-search-border",
    )

    val drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    val activeDrawerPack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val hasDrawerPackWallpaper = activeDrawerPack?.pack?.modelFor(dev.keycode.app.ui.theme.ThemePackSlot.DRAWER_BG) != null
    val drawerTokens = activeDrawerPack?.layoutTokens
    val isFolioDrawer = hasDrawerPackWallpaper && drawerTokens?.useFolioStageSheet == true
    val isSplitOrbitDrawer = drawerTokens?.useSplitOrbitDrawer == true
    val isRailDrawer = drawerTokens?.useRightThumbRail == true
    val isZenDrawer = drawerTokens?.useZenManuscript == true
    val isBentoDrawer = drawerTokens?.useBentoStudio == true
    val drawerDsl = activeDrawerPack?.layoutDsl?.drawer
    val drawerDslBackdrop = activeDrawerPack?.effectiveBackdropFor("drawer")
    val useCardedDrawerThreads = isBentoDrawer || drawerDsl?.threadsStyle == dev.keycode.app.ui.theme.DslDrawerThreadsStyle.CARDED
    val useGridDrawerDock = isBentoDrawer || drawerDsl?.dockStyle == dev.keycode.app.ui.theme.DslDrawerDockStyle.GRID_3X2
    val showDrawerWallpaper = hasDrawerPackWallpaper && when {
        drawerDslBackdrop != null -> drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FULL_WALLPAPER ||
            drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER ||
            drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP
        else -> !isBentoDrawer
    }
    val drawerCardCorner = (drawerTokens?.drawerCardCornerDp ?: 14).dp
    val drawerCardShape = RoundedCornerShape(drawerCardCorner)
    val drawerIslandShape = RoundedCornerShape(22.dp)
    val drawerIslandAlpha = ((activeDrawerPack?.effectiveCardAlpha ?: 0.90f) * 0.94f).coerceIn(0.76f, 0.96f)
    val drawerSurface = if (dark) palette.card else palette.canvas

    Surface(
        shape = drawerShape,
        color = drawerSurface,
        contentColor = palette.foreground,
        shadowElevation = 14.dp,
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(min = 300.dp, max = 328.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    when {
                        drawerDslBackdrop != null -> Modifier.dslBackdropCanvas(
                            spec = drawerDslBackdrop,
                            palette = palette,
                            isDark = dark,
                        )
                        isBentoDrawer -> Modifier.bentoMicroDotCanvas(
                            canvasColor = palette.canvas,
                            dotColor = palette.mutedText.copy(alpha = if (dark) 0.14f else 0.12f),
                        )
                        else -> Modifier
                    },
                ),
        ) {
            if (showDrawerWallpaper) {
                dev.keycode.app.ui.components.ThemePackWallpaperLayer(
                    slot = dev.keycode.app.ui.theme.ThemePackSlot.DRAWER_BG,
                    applyScrim = drawerDslBackdrop?.kind != dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER,
                )
            }
            if (isZenDrawer && hasDrawerPackWallpaper) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to palette.canvas.copy(alpha = 0.65f),
                                    0.25f to palette.canvas.copy(alpha = 0.88f),
                                    1f to palette.canvas.copy(alpha = 0.94f),
                                ),
                            ),
                        ),
                )
            }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val strokeW = 0.75.dp.toPx()
                    val x = size.width - strokeW * 0.5f
                    val insetY = 24.dp.toPx()
                    drawLine(
                        color = palette.border,
                        start = Offset(x, insetY),
                        end = Offset(x, (size.height - insetY).coerceAtLeast(insetY)),
                        strokeWidth = strokeW,
                    )
                }
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (isFolioDrawer) 10.dp else 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (isSplitOrbitDrawer) 10.dp else 10.dp),
        ) {
            if (isFolioDrawer) {
                Spacer(Modifier.height(64.dp))
            } else if (isSplitOrbitDrawer && hasDrawerPackWallpaper) {
                Spacer(Modifier.height(34.dp))
            } else if (isRailDrawer && hasDrawerPackWallpaper) {
                Spacer(Modifier.height(48.dp))
            }
            var lastArchivedUndo by remember { mutableStateOf<Pair<String, String>?>(null) }
            LaunchedEffect(lastArchivedUndo) {
                if (lastArchivedUndo != null) {
                    kotlinx.coroutines.delay(4500L)
                    lastArchivedUndo = null
                }
            }
            val archiveThreadWithUndo: (ThreadSummary) -> Unit = { target ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching { store.api.patchThread(creds, target.id, archived = true) }
                        .onSuccess {
                            lastArchivedUndo = target.id to target.title.ifBlank { "未命名会话" }
                            store.refreshBootstrap()
                        }
                }
            }
            Column(
                modifier = if (isFolioDrawer) {
                    val stageShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 18.dp, bottomEnd = 22.dp)
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(stageShape)
                        .background(palette.card.copy(alpha = drawerIslandAlpha))
                        .border(0.85.dp, palette.border.copy(alpha = 0.78f), stageShape)
                        .padding(12.dp)
                } else {
                    Modifier.weight(1f).fillMaxWidth()
                },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isFolioDrawer) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.45f)),
                    )
                }
                // Header: BENTO_STUDIO 使用紧凑隔离头图模块，其余骨架保持品牌标 + 添加项目 + 「新对话」胶囊
                if (isBentoDrawer || (drawerDsl != null && drawerDsl.bannerEnabled)) {
                    BentoDrawerBannerCard(
                        activePack = activeDrawerPack,
                        onAddProject = onAddProject,
                        onNewChat = onStartNewChat,
                        modifier = if (drawerDsl != null) Modifier.height(drawerDsl.bannerHeightDp.dp) else Modifier,
                    )
                } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSplitOrbitDrawer) {
                                Modifier
                                    .clip(drawerIslandShape)
                                    .background(palette.card.copy(alpha = drawerIslandAlpha))
                                    .border(0.8.dp, palette.border, drawerIslandShape)
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            } else {
                                Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val brandText = activeDrawerPack?.effectiveDrawerBrand ?: "Apsis"
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStartNewChat()
                            }
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 28.dp) {
                            KcIcon(
                                resId = R.drawable.ic_apsis_mark,
                                size = 24.dp,
                                tint = Color.Unspecified,
                            )
                        }
                        Text(
                            text = brandText,
                            style = (if (brandText.length > 10) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.2).sp,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .springPress(0.90f)
                                .clip(CircleShape)
                                .background(palette.cardAlt.copy(alpha = if (dark) 0.60f else 0.85f))
                                .border(0.75.dp, palette.border, CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onAddProject()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "添加项目",
                                tint = palette.secondaryText,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .springPress(0.94f)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = if (dark) 0.18f else 0.12f))
                                .border(0.75.dp, palette.accent.copy(alpha = if (dark) 0.34f else 0.28f), CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onStartNewChat()
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_new_chat,
                                size = 14.dp,
                                tint = palette.accent,
                            )
                            Text(
                                text = "新对话",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.accent,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                }

                // 中段主区：在三拼浮岛骨架下聚合成独立会话卡片（搜索 + 待审批 + 会话树）
                Column(
                    modifier = if (isSplitOrbitDrawer) {
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(drawerIslandShape)
                            .background(palette.card.copy(alpha = drawerIslandAlpha))
                            .border(0.8.dp, palette.border, drawerIslandShape)
                            .padding(10.dp)
                    } else {
                        Modifier.weight(1f).fillMaxWidth()
                    },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                if (isZenDrawer) {
                    EditorialHairline()
                }
                // 搜索框：带聚焦高亮描边与一键清除按钮
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(drawerCardShape)
                        .background(palette.cardAlt.copy(alpha = if (dark) 0.58f else 0.85f))
                        .border(0.75.dp, searchBorderColor, drawerCardShape)
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_kc_search,
                        size = 15.dp,
                        tint = if (searchFocused) palette.accent else palette.mutedText,
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "搜索会话、项目或模型…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { searchFocused = it.isFocused },
                        )
                    }
                    AnimatedVisibility(
                        visible = searchQuery.isNotEmpty(),
                        enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.8f),
                        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(palette.mutedText.copy(alpha = 0.18f))
                                .clickable { onSearchChange("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除搜索",
                                tint = palette.secondaryText,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }

                // 待审批提醒胶囊
                if (attentionCount > 0) {
                    val waitingThread = threads.firstOrNull { it.status == "waiting" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springPress(0.97f)
                            .clip(drawerCardShape)
                            .background(palette.warning.copy(alpha = if (dark) 0.15f else 0.12f))
                            .border(0.75.dp, palette.warning.copy(alpha = 0.30f), drawerCardShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                waitingThread?.let { onSelectThread(it.id) }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusDot(palette.warning)
                        Text(
                            text = "$attentionCount 个会话等待确认权限",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                // 按项目树状分组的会话列表
                val railColor = palette.secondaryText.copy(alpha = if (dark) 0.18f else 0.22f)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    orderedProjects.forEach { proj ->
                        val projThreads = threadsByProject[proj.id].orEmpty()
                        val hasThreads = projThreads.isNotEmpty()
                        val hasRunningOrWaiting = projThreads.any { it.status == "running" || it.status == "waiting" }
                        val isCollapsed = (proj.id in collapsedProjects && searchQuery.isBlank()) || !hasThreads

                        item(key = "proj_${proj.id}", contentType = "proj_group") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(placementSpec = MotionTokens.PlacementSpring),
                            ) {
                                val chevronRotState = animateFloatAsState(
                                    targetValue = if (!isCollapsed && hasThreads) 90f else 0f,
                                    animationSpec = MotionTokens.MicroSpring,
                                    label = "proj-chevron-${proj.id}",
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (hasThreads) {
                                                scope.launch {
                                                    val next = if (proj.id in collapsedProjects) collapsedProjects - proj.id else collapsedProjects + proj.id
                                                    store.prefs.setCollapsedProjects(next)
                                                }
                                            } else {
                                                onNewThreadInProject(proj.id)
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = if (hasThreads) palette.mutedText else palette.mutedText.copy(alpha = 0.28f),
                                            modifier = Modifier
                                                .size(15.dp)
                                                .graphicsLayer { rotationZ = chevronRotState.value },
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(
                                                    when {
                                                        hasRunningOrWaiting -> palette.accent.copy(alpha = if (dark) 0.18f else 0.12f)
                                                        hasThreads -> palette.cardAlt.copy(alpha = if (dark) 0.78f else 0.92f)
                                                        else -> palette.cardAlt.copy(alpha = if (dark) 0.42f else 0.58f)
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            KcIcon(
                                                resId = R.drawable.ic_kc_folder,
                                                size = 13.dp,
                                                tint = when {
                                                    hasRunningOrWaiting -> palette.accent
                                                    hasThreads -> palette.secondaryText
                                                    else -> palette.mutedText
                                                },
                                            )
                                        }
                                        Text(
                                            text = proj.name,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (hasThreads) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = if (hasThreads) palette.foreground else palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (hasThreads) {
                                            Text(
                                                text = "${projThreads.size}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                    fontWeight = FontWeight.Normal,
                                                ),
                                                color = palette.mutedText,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .springPress(0.88f)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNewThreadInProject(proj.id)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "在 ${proj.name} 新建会话",
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }

                                AnimatedVisibility(
                                    visible = !isCollapsed && hasThreads,
                                    enter = expandVertically(
                                        expandFrom = Alignment.Top,
                                        animationSpec = MotionTokens.TreeNodeSpring,
                                    ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                                    exit = shrinkVertically(
                                        shrinkTowards = Alignment.Top,
                                        animationSpec = MotionTokens.SheetCollapseSpring,
                                    ) + fadeOut(tween(140, easing = FastOutSlowInEasing)),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .drawBehind {
                                                val x = if (useCardedDrawerThreads) 8.dp.toPx() else 14.dp.toPx()
                                                drawLine(
                                                    color = railColor,
                                                    start = Offset(x, 2.dp.toPx()),
                                                    end = Offset(x, (size.height - 8.dp.toPx()).coerceAtLeast(2.dp.toPx())),
                                                    strokeWidth = 1.2.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                )
                                            }
                                            .padding(start = if (useCardedDrawerThreads) 14.dp else 22.dp, top = if (useCardedDrawerThreads) 4.dp else 2.dp, bottom = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (useCardedDrawerThreads) 6.dp else 3.dp),
                                    ) {
                                        projThreads.forEach { thread ->
                                            DrawerThreadRow(
                                                thread = thread,
                                                selected = thread.id == activeThreadId,
                                                hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                                                hasUnsentDraft = thread.id in unsentDraftThreadIds,
                                                isBentoStyle = useCardedDrawerThreads,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSelectThread(thread.id)
                                                },
                                                onPinToggle = {
                                                    scope.launch {
                                                        val creds = store.currentCreds() ?: return@launch
                                                        runCatching { store.api.patchThread(creds, thread.id, pinned = thread.pinnedAt == null) }
                                                            .onSuccess { store.refreshBootstrap() }
                                                    }
                                                },
                                                onRename = { onRenameThread(thread) },
                                                onAiSummarize = { runAiSummarizeThread(thread) },
                                                onArchive = { archiveThreadWithUndo(thread) },
                                                onDelete = {
                                                    if (thread.worktreePath != null) {
                                                        pendingDeleteWorktreeThread = thread
                                                    } else {
                                                        scope.launch {
                                                            val creds = store.currentCreds() ?: return@launch
                                                            runCatching { store.api.deleteThread(creds, thread.id) }
                                                                .onSuccess { store.refreshBootstrap() }
                                                                .onFailure { Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show() }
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

                    if (orphanThreads.isNotEmpty()) {
                        item(key = "hdr_orphan", contentType = "orphan_header") {
                            Text(
                                text = "其他会话",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.mutedText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        items(orphanThreads, key = { it.id }, contentType = { "drawer_thread" }) { thread ->
                            Box(
                                modifier = Modifier
                                    .animateItem(placementSpec = MotionTokens.PlacementSpring)
                                    .padding(bottom = if (useCardedDrawerThreads) 6.dp else 0.dp),
                            ) {
                                DrawerThreadRow(
                                    thread = thread,
                                    selected = thread.id == activeThreadId,
                                    hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                                    hasUnsentDraft = thread.id in unsentDraftThreadIds,
                                    isBentoStyle = useCardedDrawerThreads,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectThread(thread.id)
                                    },
                                    onPinToggle = {
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            runCatching { store.api.patchThread(creds, thread.id, pinned = thread.pinnedAt == null) }
                                                .onSuccess { store.refreshBootstrap() }
                                        }
                                    },
                                    onRename = { onRenameThread(thread) },
                                    onAiSummarize = { runAiSummarizeThread(thread) },
                                    onArchive = { archiveThreadWithUndo(thread) },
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

                    // 可折叠「已归档」入口（仅存在归档会话时出现，不污染空列表）
                    if (filteredArchived.isNotEmpty()) {
                        item(key = "archived_section", contentType = "archived_section") {
                            val archRotState = animateFloatAsState(
                                targetValue = if (archivedExpanded) 90f else 0f,
                                animationSpec = MotionTokens.MicroSpring,
                                label = "archived-chevron",
                            )
                            Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            archivedExpanded = !archivedExpanded
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = palette.mutedText,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .graphicsLayer { rotationZ = archRotState.value },
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Archive,
                                        contentDescription = null,
                                        tint = palette.mutedText,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = "已归档 (${filteredArchived.size})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.mutedText,
                                    )
                                }
                                AnimatedVisibility(
                                    visible = archivedExpanded,
                                    enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(tween(180)),
                                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(tween(140)),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(start = if (useCardedDrawerThreads) 8.dp else 10.dp, top = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (useCardedDrawerThreads) 6.dp else 3.dp),
                                    ) {
                                        filteredArchived.forEach { thread ->
                                            DrawerThreadRow(
                                                thread = thread,
                                                selected = thread.id == activeThreadId,
                                                isArchived = true,
                                                isBentoStyle = useCardedDrawerThreads,
                                                onClick = { onSelectThread(thread.id) },
                                                onPinToggle = {},
                                                onRename = { onRenameThread(thread) },
                                                onAiSummarize = { runAiSummarizeThread(thread) },
                                                onArchive = {
                                                    scope.launch {
                                                        val creds = store.currentCreds() ?: return@launch
                                                        runCatching { store.api.patchThread(creds, thread.id, archived = false) }
                                                            .onSuccess { store.refreshBootstrap() }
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

                    if (filteredThreads.isEmpty() && projects.isEmpty()) {
                        item(key = "empty_drawer") {
                            Text(
                                text = if (searchQuery.isNotBlank()) "未找到匹配的会话或项目" else "暂无会话，点击右上角「新对话」直接开始。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 18.dp),
                            )
                        }
                    }
                }
                }

                pendingDeleteWorktreeThread?.let { target ->
                    val allKnown = threads + archivedThreads
                    val sharedByOtherThreads = allKnown.any {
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

                // 原地无弹窗撤销归档灰字条（对齐 t3code SidebarThreadUndoNotice）
                AnimatedVisibility(
                    visible = lastArchivedUndo != null,
                    enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(MotionTokens.FadeTween),
                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
                ) {
                    val undoPair = lastArchivedUndo
                    if (undoPair != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.88f))
                                .border(0.65.dp, palette.separator.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "已归档「${undoPair.second}」",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "撤销",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val restoreId = undoPair.first
                                        lastArchivedUndo = null
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            runCatching { store.api.patchThread(creds, restoreId, archived = false) }
                                                .onSuccess { store.refreshBootstrap() }
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                // 统一内凹托盘式底部工具坞：主机状态行 + 功能栏（三拼模式下呈独立底岛）
                val connColor = when (connectionState) {
                    ConnectionState.CONNECTED -> palette.success
                    ConnectionState.CONNECTING -> palette.warning
                    else -> palette.danger
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (useGridDrawerDock) {
                                Modifier.bentoHardSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    bgColor = palette.card,
                                    borderColor = palette.border,
                                    borderWidthDp = 1.25.dp,
                                )
                            } else {
                                val dockShape = if (isSplitOrbitDrawer) drawerIslandShape else RoundedCornerShape(18.dp)
                                Modifier
                                    .clip(dockShape)
                                    .background(
                                        if (isSplitOrbitDrawer) {
                                            palette.card.copy(alpha = drawerIslandAlpha)
                                        } else {
                                            palette.cardAlt.copy(alpha = if (dark) 0.50f else 0.72f)
                                        },
                                    )
                                    .border(0.75.dp, palette.border, dockShape)
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springPress(0.98f)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenHost()
                            }
                            .padding(horizontal = 11.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(connColor.copy(alpha = if (dark) 0.16f else 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_host,
                                size = 14.5.dp,
                                tint = connColor,
                            )
                        }
                        Text(
                            text = hostname,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(connColor.copy(alpha = if (dark) 0.15f else 0.11f))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StatusDot(connColor)
                            Text(
                                text = when {
                                    connectionState == ConnectionState.CONNECTED && latencyMs != null -> "${latencyMs}ms"
                                    connectionState == ConnectionState.CONNECTED -> "在线"
                                    connectionState == ConnectionState.CONNECTING -> "连接中"
                                    else -> "离线"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = connColor,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }

                    if (useGridDrawerDock) {
                        val isSoftDock = activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
                        @Composable
                        fun DockBadge(bgHex: Long, content: @Composable () -> Unit) {
                            if (isSoftDock) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(bgHex)),
                                    contentAlignment = Alignment.Center,
                                ) { content() }
                            } else {
                                content()
                            }
                        }
                        val dockGlyphTint = if (isSoftDock) Color.White else palette.accent
                        val dockGlyphSize = if (isSoftDock) 12.dp else 14.dp
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        DockBadge(if (dark) 0xFFD978A0 else 0xFFF49FC0) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoveToInbox,
                                                contentDescription = "电脑接力",
                                                tint = dockGlyphTint,
                                                modifier = Modifier.size(dockGlyphSize),
                                            )
                                        }
                                    },
                                    label = "接力",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenExternalSessions()
                                    },
                                )
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        DockBadge(if (dark) 0xFFDC996C else 0xFFF5B98C) {
                                            Icon(
                                                imageVector = Icons.Rounded.Schedule,
                                                contentDescription = "定时巡检",
                                                tint = dockGlyphTint,
                                                modifier = Modifier.size(dockGlyphSize),
                                            )
                                        }
                                    },
                                    label = "巡检",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenScheduledTasks()
                                    },
                                )
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        DockBadge(if (dark) 0xFF9885DF else 0xFFB7A5F6) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = "能力中心",
                                                tint = dockGlyphTint,
                                                modifier = Modifier.size(dockGlyphSize),
                                            )
                                        }
                                    },
                                    label = "能力",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenAgyCapabilities()
                                    },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        DockBadge(if (dark) 0xFF66BEA2 else 0xFF86D8BE) {
                                            KcIcon(resId = R.drawable.ic_kc_usage, size = dockGlyphSize, tint = dockGlyphTint)
                                        }
                                    },
                                    label = "用量",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenUsage()
                                    },
                                )
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        DockBadge(if (dark) 0xFF6BADE6 else 0xFF8CC8F8) {
                                            KcIcon(resId = R.drawable.ic_kc_globe, size = dockGlyphSize, tint = dockGlyphTint)
                                        }
                                    },
                                    label = "浏览",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenBrowser()
                                    },
                                )
                                BentoDrawerDockKey(
                                    softTint = isSoftDock,
                                    icon = {
                                        ThemePackIconOrFallback(
                                            slot = ThemePackIconSlot.SETTINGS,
                                            size = if (isSoftDock) 20.dp else 14.dp,
                                            tint = palette.accent,
                                            contentDescription = "设置",
                                        ) {
                                            DockBadge(if (dark) 0xFF7C98E4 else 0xFF9BB4F8) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Tune,
                                                    contentDescription = "设置",
                                                    tint = dockGlyphTint,
                                                    modifier = Modifier.size(dockGlyphSize),
                                                )
                                            }
                                        }
                                    },
                                    label = "设置",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenSettings()
                                    },
                                )
                            }
                        }
                    } else {
                    EditorialHairline(startIndent = 10.dp, endIndent = 10.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DrawerDockActionTile(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.MoveToInbox,
                                    contentDescription = "电脑接力",
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = "电脑接力",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenExternalSessions()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(18.dp)
                                .background(palette.border),
                        )
                        DrawerDockActionTile(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = "定时巡检",
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = "定时巡检",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenScheduledTasks()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(18.dp)
                                .background(palette.border),
                        )
                        DrawerDockActionTile(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "能力中心",
                                    tint = palette.secondaryText,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = "能力中心",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenAgyCapabilities()
                            },
                        )
                    }

                    EditorialHairline(startIndent = 10.dp, endIndent = 10.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DrawerDockActionTile(
                            icon = { KcIcon(resId = R.drawable.ic_kc_usage, size = 15.dp, tint = palette.secondaryText) },
                            label = "用量",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenUsage()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(18.dp)
                                .background(palette.border),
                        )
                        DrawerDockActionTile(
                            icon = { KcIcon(resId = R.drawable.ic_kc_globe, size = 15.dp, tint = palette.secondaryText) },
                            label = "浏览器",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenBrowser()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(18.dp)
                                .background(palette.border),
                        )
                        DrawerDockActionTile(
                            icon = {
                                ThemePackIconOrFallback(
                                    slot = ThemePackIconSlot.SETTINGS,
                                    size = 15.dp,
                                    tint = palette.secondaryText,
                                    contentDescription = "设置",
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = "设置",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            },
                            label = "设置",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenSettings()
                            },
                        )
                    }
                    }
                }
            }
            }
        }
        }
    }

@Composable
private fun DrawerThreadRow(
    thread: ThreadSummary,
    selected: Boolean,
    isArchived: Boolean = false,
    hasUnseenCompletion: Boolean = false,
    hasUnsentDraft: Boolean = false,
    isBentoStyle: Boolean = false,
    onClick: () -> Unit,
    onPinToggle: () -> Unit,
    onRename: () -> Unit,
    onAiSummarize: (() -> Unit)? = null,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    var menuOpen by remember { mutableStateOf(false) }

    val rowBgState = animateColorAsState(
        targetValue = when {
            isBentoStyle && selected -> palette.accent.copy(alpha = if (dark) 0.16f else 0.10f)
            isBentoStyle -> palette.card
            selected -> palette.accent.copy(alpha = if (dark) 0.16f else 0.11f)
            else -> Color.Transparent
        },
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "drawer-row-bg",
    )
    val rowBorderState = animateColorAsState(
        targetValue = when {
            isBentoStyle && selected -> palette.accent.copy(alpha = 0.55f)
            isBentoStyle -> palette.border
            selected -> palette.accent.copy(alpha = if (dark) 0.30f else 0.24f)
            else -> Color.Transparent
        },
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "drawer-row-border",
    )

    val modelShort = remember(thread.modelId, thread.engine) {
        thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) }
            ?: when (thread.engine) {
                "agy" -> "Antigravity"
                "claude" -> "Claude Code"
                "codex" -> "OpenAI Codex"
                else -> null
            }
    }
    val timeText = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
    val subtitle = remember(modelShort, thread.branch, thread.worktreePath, timeText) {
        buildList {
            if (!modelShort.isNullOrBlank()) add(modelShort)
            val branchText = when {
                thread.worktreePath != null && !thread.branch.isNullOrBlank() -> "WT:${thread.branch}"
                thread.worktreePath != null -> "WT"
                !thread.branch.isNullOrBlank() -> thread.branch
                else -> null
            }
            if (!branchText.isNullOrBlank()) add(branchText)
            if (timeText.isNotBlank()) add(timeText)
        }.joinToString(" · ")
    }

    val rowCornerDp = if (isBentoStyle) 11.dp else 13.dp
    val rowStrokeDp = if (isBentoStyle && selected) 1.25.dp else if (isBentoStyle) 1.dp else 0.75.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .springPress(0.985f)
            .clip(RoundedCornerShape(rowCornerDp))
            .drawBehind {
                val radiusPx = rowCornerDp.toPx()
                val cr = CornerRadius(radiusPx, radiusPx)
                val bg = rowBgState.value
                if (bg.alpha > 0.005f) {
                    drawRoundRect(color = bg, cornerRadius = cr)
                }
                val bd = rowBorderState.value
                if (bd.alpha > 0.005f) {
                    drawRoundRect(color = bd, cornerRadius = cr, style = Stroke(width = rowStrokeDp.toPx()))
                }
            }
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = expandHorizontally(animationSpec = MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkHorizontally(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(24.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
            )
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (selected) {
                        palette.accent.copy(alpha = if (dark) 0.18f else 0.14f)
                    } else {
                        palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            ProviderBrandIcon(
                provider = thread.provider,
                modelId = thread.modelId,
                engine = thread.engine,
                size = 14.5.dp,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = thread.title.ifBlank { "未命名会话" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (selected || (hasUnseenCompletion && thread.status == "idle")) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected || (hasUnseenCompletion && thread.status == "idle")) palette.foreground else palette.foreground.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (thread.status == "running") {
                    RunningPulse(color = palette.accent, size = 7.dp)
                } else if (thread.status == "waiting") {
                    StatusDot(palette.warning)
                } else if (hasUnseenCompletion && !selected) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(palette.success),
                    )
                } else if (thread.pinnedAt != null) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        tint = palette.accent.copy(alpha = 0.85f),
                        modifier = Modifier.size(11.dp),
                    )
                }
                if (hasUnsentDraft && !selected) {
                    KcIcon(
                        resId = R.drawable.ic_t3_draft_pen,
                        contentDescription = "有未发送草稿",
                        tint = palette.mutedText.copy(alpha = 0.88f),
                        size = 12.dp,
                    )
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = if (selected) palette.secondaryText else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable { menuOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "更多操作",
                    tint = if (selected) palette.secondaryText else palette.mutedText.copy(alpha = 0.78f),
                    modifier = Modifier.size(15.dp),
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                if (!isArchived) {
                    DropdownMenuItem(
                        text = { Text(if (thread.pinnedAt != null) "取消置顶" else "置顶会话") },
                        leadingIcon = { Icon(Icons.Rounded.PushPin, null, modifier = Modifier.size(17.dp)) },
                        onClick = { menuOpen = false; onPinToggle() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("重命名") },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(17.dp)) },
                    onClick = { menuOpen = false; onRename() },
                )
                if (onAiSummarize != null) {
                    DropdownMenuItem(
                        text = { Text("AI 总结标题") },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(17.dp)) },
                        onClick = { menuOpen = false; onAiSummarize() },
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (isArchived) "取消归档" else "归档") },
                    leadingIcon = {
                        Icon(
                            if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                            null,
                            modifier = Modifier.size(17.dp),
                        )
                    },
                    onClick = { menuOpen = false; onArchive() },
                )
                DropdownMenuItem(
                    text = { Text("删除", color = palette.danger) },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.danger, modifier = Modifier.size(17.dp)) },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun DrawerDockActionTile(
    icon: @Composable () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = modifier
            .springPress(0.94f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = palette.secondaryText,
            maxLines = 1,
        )
    }
}

/**
 * Gemini Web 对话优先根画布（无底栏，顶栏悬浮液态玻璃三联 + 中央极简问候/快捷起始 + 底部 28dp 液态玻璃药丸输入框）。
 */
@Composable
private fun GeminiWelcomeCanvas(
    store: KeyCodeStore,
    projects: List<ProjectRecord>,
    threads: List<ThreadSummary>,
    lastVisitedThreadId: String? = null,
    connectionState: ConnectionState,
    connectionError: String?,
    latencyMs: Long?,
    attentionCount: Int,
    onOpenDrawer: () -> Unit,
    onOpenHost: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenExistingThread: (String) -> Unit,
    onCreatedAndSent: (String) -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
    onOpenCapabilities: () -> Unit = {},
    onOpenAppearance: () -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    onOpenExternalSessions: () -> Unit = {},
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val defaultChannel = remember(state.channels) {
        state.channels.firstOrNull { it.enabled && it.isDefault }
            ?: state.channels.firstOrNull { it.enabled }
            ?: state.channels.firstOrNull()
    }
    val defaultProvider = defaultChannel?.config?.defaultProvider ?: state.models.firstOrNull()?.provider
    val defaultModelId = defaultChannel?.config?.defaultModelId ?: state.models.firstOrNull()?.id
    val defaultModelLabel = remember(defaultChannel, defaultModelId) {
        when {
            !defaultModelId.isNullOrBlank() -> formatCleanModelName(defaultModelId, defaultModelId)
            defaultChannel != null -> defaultChannel.name
            else -> "Apsis AI"
        }
    }

    var selectedProjectId by rememberSaveable(projects.size) {
        mutableStateOf(
            threads.maxByOrNull { it.updatedAt }?.projectId
                ?: projects.firstOrNull()?.id,
        )
    }
    val selectedProject = projects.find { it.id == selectedProjectId } ?: projects.firstOrNull()
    var projectMenuOpen by remember { mutableStateOf(false) }

    var heroWorkspaceMode by rememberSaveable {
        mutableStateOf(if (state.preferences.defaultWorkspaceMode == "worktree") "new_worktree" else "root")
    }
    var heroWorkspaceTouched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.preferences.defaultWorkspaceMode) {
        if (!heroWorkspaceTouched) {
            heroWorkspaceMode = if (state.preferences.defaultWorkspaceMode == "worktree") "new_worktree" else "root"
        }
    }
    var heroBaseRef by rememberSaveable { mutableStateOf<String?>(null) }
    var heroAttachWorktreePath by rememberSaveable { mutableStateOf<String?>(null) }
    var heroAttachLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var heroWorktreeMenuOpen by remember { mutableStateOf(false) }
    var projectWtOptions by remember(selectedProject?.id) {
        mutableStateOf<ProjectWorktreeOptionsResponse?>(null)
    }
    var lastLoadedProjectId by rememberSaveable { mutableStateOf<String?>(selectedProject?.id) }
    LaunchedEffect(selectedProject?.id, state.preferences.credentials?.baseUrl) {
        val pid = selectedProject?.id
        if (pid != lastLoadedProjectId) {
            lastLoadedProjectId = pid
            heroBaseRef = null
            heroAttachWorktreePath = null
            heroAttachLabel = null
            if (heroWorkspaceMode == "attach_worktree") {
                heroWorkspaceMode = if (state.preferences.defaultWorkspaceMode == "worktree") "new_worktree" else "root"
            }
        }
        val creds = store.currentCreds()
        if (pid == null || creds == null) {
            projectWtOptions = null
            return@LaunchedEffect
        }
        projectWtOptions = runCatching { store.api.getProjectWorktreeOptions(creds, pid) }.getOrNull()
    }

    var heroText by remember { mutableStateOf("") }
    var heroFocused by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var showHostFleetSheet by remember { mutableStateOf(false) }

    val lastVisitedThread = remember(threads, lastVisitedThreadId) {
        lastVisitedThreadId?.let { id -> threads.find { it.id == id } }
    }
    val recentThreads = remember(threads, lastVisitedThreadId) {
        threads
            .filter { it.id != lastVisitedThreadId }
            .sortedWith(
                compareByDescending<ThreadSummary> { it.status == "waiting" }
                    .thenByDescending { it.status == "running" }
                    .thenByDescending { it.updatedAt },
            )
            .take(3)
    }

    fun launchWithPrompt(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || creating) return
        val targetProject = selectedProject
        if (targetProject == null) {
            onOpenNewThreadSheet(null)
            return
        }
        scope.launch {
            creating = true
            val creds = store.currentCreds()
            if (creds == null) {
                creating = false
                Toast.makeText(context, "未连接到宿主机", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val effectiveEngine = defaultChannel?.driver ?: "pi"
            val effectiveCreateWt = heroWorkspaceMode == "new_worktree" && (projectWtOptions?.isRepo != false)
            val effectiveAttachPath = if (heroWorkspaceMode == "attach_worktree") heroAttachWorktreePath else null
            runCatching {
                store.api.createThreadWithMeta(
                    creds = creds,
                    projectId = targetProject.id,
                    title = trimmed.take(32),
                    createWorktree = effectiveCreateWt,
                    worktreeOptions = if (effectiveCreateWt) {
                        state.preferences.toWorktreeCreateOptions(baseRef = heroBaseRef)
                    } else {
                        null
                    },
                    attachWorktreePath = effectiveAttachPath,
                    engine = effectiveEngine,
                    channelId = defaultChannel?.id,
                    agyAccount = null,
                )
            }.onSuccess { result ->
                val created = result.thread
                heroText = ""
                store.refreshBootstrap()
                onCreatedAndSent(created.id)
                summarizeWorktreeMetaFeedback(result.worktreeMeta)?.let { fb ->
                    Toast.makeText(context, fb, Toast.LENGTH_SHORT).show()
                }
                store.sendOptimistic(created.id, trimmed, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "新建会话失败", Toast.LENGTH_SHORT).show()
            }
            creating = false
        }
    }

    val activeHomePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val hasHomePackWallpaper = activeHomePack?.pack?.modelFor(dev.keycode.app.ui.theme.ThemePackSlot.HOME_BG) != null
    val welcomeBackdrop = rememberLayerBackdrop {
        drawRect(palette.canvas)
        drawContent()
    }

    val homeEnvController = dev.keycode.app.ui.components.LocalThemePackEnvironment.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .themePackEnvironmentTouchPassThrough(homeEnvController)
            .then(
                if (hasHomePackWallpaper) {
                    Modifier.background(palette.canvas)
                } else {
                    Modifier
                        .background(palette.canvas)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    palette.accent.copy(alpha = if (dark) 0.13f else 0.08f),
                                    Color.Transparent,
                                ),
                                center = Offset(240f, 0f),
                                radius = 960f,
                            ),
                        )
                },
            ),
    ) {
        val homeTokens = activeHomePack?.layoutTokens
        val homeHorizontalPad = (homeTokens?.homeHorizontalPaddingDp ?: 20).dp
        val homeSectionGap = (homeTokens?.homeSectionSpacingDp ?: 18).dp
        val homeCardCorner = (homeTokens?.homeCardCornerDp ?: 18).dp
        val homeCardShape = RoundedCornerShape(homeCardCorner)
        val homeScaledTopSafe = activeHomePack?.effectiveScaledTopSafeDp ?: 0
        val isCenteredHomeHero = homeTokens?.homeHeroAlignment == dev.keycode.app.ui.theme.ThemePackHomeHeroAlignment.CENTER
        val showHomeLeftRail = homeTokens?.homeShowLeftAccentRail == true
        val isFolioHome = hasHomePackWallpaper && homeTokens?.useFolioStageSheet == true
        val isRailHome = homeTokens?.useRightThumbRail == true
        val isZenHome = homeTokens?.useZenManuscript == true
        val isBentoHome = homeTokens?.useBentoStudio == true
        val homeDsl = activeHomePack?.layoutDsl
        val homeDslBackdrop = activeHomePack?.effectiveBackdropFor("home")
        val showHomeWallpaperLayer = hasHomePackWallpaper && when {
            homeDslBackdrop != null -> homeDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FULL_WALLPAPER ||
                homeDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER ||
                homeDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP
            else -> !isBentoHome
        }
        val useDynamicHomeTree = homeDsl != null && homeDsl.home.isNotEmpty() && activeHomePack != null
        var homeRailCollapsed by rememberSaveable { mutableStateOf(false) }
        val effectiveHomeStartPad = if (isFolioHome || isBentoHome) 14.dp else homeHorizontalPad
        val effectiveHomeEndPad = if (isFolioHome || isBentoHome) 14.dp else homeHorizontalPad + if (isRailHome && !homeRailCollapsed) 48.dp else 0.dp

        // 预先汇总首页用量/主机状态，供 BENTO_STUDIO 顶部双堆叠模块舱与其余骨架共用
        val defaultAgy = remember(state.agyAccounts) {
            state.agyAccounts.firstOrNull { it.isDefault && it.enabled }
                ?: state.agyAccounts.firstOrNull { it.enabled }
        }
        val minQuotaPct = remember(defaultAgy) {
            defaultAgy?.quota?.groups
                ?.flatMap { it.buckets }
                ?.mapNotNull { it.remainingFraction }
                ?.minOrNull()
                ?.let { (it * 100.0).coerceIn(0.0, 100.0).toInt() }
        }
        val homeUsage = state.homeUsageStats30d
            ?: state.usageStats?.takeIf { it.rangeDays == 30 }
            ?: state.usageStats
        val usageCost30d = homeUsage?.totalCostUsd ?: 0.0
        val homeUsageRangeTag = when (homeUsage?.rangeDays) {
            1 -> "24h"
            7 -> "7天"
            90 -> "90天"
            else -> "30天"
        }
        val homeUsageKindLabel = when {
            homeUsage != null && homeUsage.apiPaidCostUsd > 0.0 && homeUsage.subscriptionCostUsd <= 0.0 -> "${homeUsageRangeTag}实付"
            homeUsage != null && homeUsage.apiPaidCostUsd > 0.0 -> "${homeUsageRangeTag}消耗"
            else -> "${homeUsageRangeTag}等价"
        }
        val activeCreds = state.preferences.credentials
        val hostLabel = activeCreds?.label?.takeIf { it.isNotBlank() }
            ?: state.hostname.ifBlank { activeCreds?.hostname ?: "开发主机" }
        val hostBadgeColor = dev.keycode.app.ui.components.resolveHostBadgeColor(
            activeCreds?.badgeColorHex,
            if (connectionState == ConnectionState.CONNECTED) palette.success else palette.warning,
        )
        val hostOnline = connectionState == ConnectionState.CONNECTED
        val usageHeadline = if (usageCost30d > 0.0) {
            if (usageCost30d >= 1.0) String.format(java.util.Locale.US, "$%.2f", usageCost30d)
            else String.format(java.util.Locale.US, "$%.4f", usageCost30d)
        } else if (minQuotaPct != null) {
            "${minQuotaPct}%"
        } else {
            "查看详情"
        }

        // 底层背景与首页滚动内容统一纳入 welcomeBackdrop，供顶栏与底栏输入框实时折射壁纸与卡片
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(welcomeBackdrop)
                .then(
                    when {
                        homeDslBackdrop != null -> Modifier.dslBackdropCanvas(
                            spec = homeDslBackdrop,
                            palette = palette,
                            isDark = dark,
                        )
                        isBentoHome -> Modifier.bentoMicroDotCanvas(
                            canvasColor = palette.canvas,
                            dotColor = palette.mutedText.copy(alpha = if (dark) 0.14f else 0.12f),
                        )
                        else -> Modifier
                    },
                ),
        ) {
        if (showHomeWallpaperLayer) {
            dev.keycode.app.ui.components.ThemePackWallpaperLayer(
                slot = dev.keycode.app.ui.theme.ThemePackSlot.HOME_BG,
                applyScrim = homeDslBackdrop?.kind != dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER,
            )
        }
        if (homeDslBackdrop?.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP && hasHomePackWallpaper) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.24f to palette.canvas.copy(alpha = 0.86f),
                                1f to palette.canvas.copy(alpha = 0.96f),
                            ),
                        ),
                    ),
            )
        }

        if (isZenHome && hasHomePackWallpaper) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.24f to palette.canvas.copy(alpha = 0.84f),
                                1f to palette.canvas.copy(alpha = 0.94f),
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(
                    top = when {
                        homeDsl != null -> (homeDsl.topBar.heightDp + 18).dp
                        isBentoHome -> 56.dp
                        else -> 74.dp + (if (hasHomePackWallpaper) (homeScaledTopSafe / 2).dp else 0.dp)
                    },
                    bottom = 176.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(homeSectionGap),
        ) {
            if (useDynamicHomeTree && homeDsl != null && activeHomePack != null) {
                val usageSubText = buildString {
                    if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
                    if (usageCost30d > 0.0) {
                        if (isNotEmpty()) append(" · ")
                        append(homeUsageKindLabel)
                    }
                    if (isEmpty()) append("查看真实配额")
                }
                val hostSubText = buildString {
                    latencyMs?.let { append("${it}ms · ") }
                    append("${projects.size} 项目 · ${threads.size} 会话")
                }
                val dslCandidateThreads = remember(threads) {
                    threads
                        .sortedWith(
                            compareByDescending<ThreadSummary> { it.status == "waiting" }
                                .thenByDescending { it.status == "running" }
                                .thenByDescending { it.updatedAt },
                        )
                        .take(6)
                }
                val dslRecentItems = dslCandidateThreads.map { thread ->
                    val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                    val sub = listOfNotNull(
                        thread.projectName?.takeIf { it.isNotBlank() },
                        thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                        relTime.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { "最近更新" }
                    DslRecentThreadItem(
                        id = thread.id,
                        title = thread.title.ifBlank { "未命名会话" },
                        subtitle = sub,
                        relTime = relTime,
                        hasWorktree = !thread.worktreePath.isNullOrBlank(),
                    )
                }
                DslHomeTreeRenderer(
                    nodes = homeDsl.home,
                    activePack = activeHomePack,
                    data = DslHomeRenderData(
                        usageHeadline = usageHeadline,
                        usageSubtitle = usageSubText,
                        minQuotaPct = minQuotaPct,
                        hostLabel = hostLabel,
                        hostSubtitle = hostSubText,
                        hostOnline = hostOnline,
                        hostBadgeColor = hostBadgeColor,
                        hostCount = state.preferences.savedHosts.size,
                        projectCount = projects.size,
                        threadCount = threads.size,
                        latencyMs = latencyMs,
                        recentThreads = dslRecentItems,
                    ),
                    actions = DslHomeRenderActions(
                        onNewChat = { onOpenNewThreadSheet(selectedProject?.id) },
                        onOpenScheduled = onOpenScheduledTasks,
                        onOpenCapabilities = onOpenCapabilities,
                        onOpenAppearance = onOpenAppearance,
                        onOpenUsage = onOpenUsage,
                        onOpenBrowser = onOpenBrowser,
                        onOpenExternalSessions = onOpenExternalSessions,
                        onOpenHost = onOpenHost,
                        onSwitchHost = { showHostFleetSheet = true },
                        onOpenThread = onOpenExistingThread,
                        onLaunchPrompt = { launchWithPrompt(it) },
                    ),
                    railDp = homeDsl.railDp.dp,
                    gapDp = homeDsl.gapDp.dp,
                )
            } else {
            if (!isBentoHome) {
                Spacer(Modifier.height(10.dp))
            }

            // 主界面欢迎区：BENTO_STUDIO 使用 14dp 齐边非对称模块舱；其余骨架保持既有排版
            if (isBentoHome) {
                val bentoKpiColor = activeHomePack.effectiveAccent2Color ?: palette.accent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(228.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BentoPortraitHeroCard(
                        activePack = activeHomePack,
                        modifier = Modifier
                            .weight(0.46f)
                            .fillMaxHeight(),
                    )
                    Column(
                        modifier = Modifier
                            .weight(0.54f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .springPress(0.97f)
                                .bentoHardSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    bgColor = palette.card,
                                    borderColor = palette.border,
                                    borderWidthDp = 1.5.dp,
                                )
                                .clickable(onClick = onOpenUsage)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "用量与额度",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.mutedText,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (minQuotaPct != null && minQuotaPct < 25) palette.warning else bentoKpiColor),
                                )
                            }
                            Text(
                                text = usageHeadline,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = bentoKpiColor,
                                maxLines = 1,
                            )
                            Text(
                                text = buildString {
                                    if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
                                    if (usageCost30d > 0.0) {
                                        if (isNotEmpty()) append(" · ")
                                        append(homeUsageKindLabel)
                                    }
                                    if (isEmpty()) append("查看真实配额")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (minQuotaPct != null && minQuotaPct < 25) palette.warning else palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .springPress(0.97f)
                                .bentoHardSurface(
                                    shape = RoundedCornerShape(14.dp),
                                    bgColor = palette.card,
                                    borderColor = palette.border,
                                    borderWidthDp = 1.5.dp,
                                )
                                .clickable(onClick = onOpenHost)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (hostOnline) hostBadgeColor else palette.warning),
                                    )
                                    Text(
                                        text = "开发主机",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.mutedText,
                                    )
                                }
                                Text(
                                    text = if (state.preferences.savedHosts.size > 1) "切换(${state.preferences.savedHosts.size})" else "切换",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accentSoft)
                                        .clickable { showHostFleetSheet = true }
                                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                )
                            }
                            Text(
                                text = hostLabel,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    latencyMs?.let { append("${it}ms · ") }
                                    append("${projects.size} 项目 · ${threads.size} 会话")
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                BentoQuickActionDock(
                    onNewChat = { onOpenNewThreadSheet(selectedProject?.id) },
                    onOpenScheduled = onOpenScheduledTasks,
                    onOpenCapabilities = onOpenCapabilities,
                    onOpenAppearance = onOpenAppearance,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            } else if (hasHomePackWallpaper) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = homeHorizontalPad),
                    horizontalAlignment = if (isCenteredHomeHero) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Spacer(Modifier.height((homeScaledTopSafe * 0.45f).dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            10.dp,
                            if (isCenteredHomeHero) Alignment.CenterHorizontally else Alignment.Start,
                        ),
                    ) {
                        dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 40.dp) {
                            KcIcon(
                                resId = R.drawable.ic_apsis_mark,
                                size = 34.dp,
                                tint = Color.Unspecified,
                            )
                        }
                        Surface(
                            shape = if (showHomeLeftRail) RoundedCornerShape(8.dp) else RoundedCornerShape(999.dp),
                            color = palette.card.copy(alpha = 0.78f),
                            border = androidx.compose.foundation.BorderStroke(0.75.dp, if (showHomeLeftRail) palette.accent.copy(alpha = 0.45f) else palette.border),
                        ) {
                            Text(
                                text = activeHomePack.pack.manifest.name,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    val haloShadow = androidx.compose.ui.graphics.Shadow(
                        color = palette.canvas.copy(alpha = if (dark) 0.82f else 0.90f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 12f,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showHomeLeftRail && !isCenteredHomeHero) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(palette.accent),
                            )
                        }
                        Text(
                            text = activeHomePack.effectiveHomeGreeting ?: "今天想构建什么？",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.5).sp,
                                shadow = haloShadow,
                            ),
                            color = palette.foreground,
                            textAlign = if (isCenteredHomeHero) TextAlign.Center else TextAlign.Start,
                        )
                    }
                    Text(
                        text = activeHomePack.effectiveHomeSubtitle ?: if (selectedProject != null) {
                            "当前工作区：${selectedProject.name} · 直接键入即可发起会话"
                        } else {
                            "左上角打开侧边栏选择或添加宿主机项目"
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(shadow = haloShadow),
                        color = palette.secondaryText,
                        textAlign = if (isCenteredHomeHero) TextAlign.Center else TextAlign.Start,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_apsis_mark,
                        size = 42.dp,
                        tint = Color.Unspecified,
                    )
                    Text(
                        text = activeHomePack?.effectiveHomeGreeting ?: "今天想构建什么？",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = palette.foreground,
                    )
                    Text(
                        text = activeHomePack?.effectiveHomeSubtitle ?: if (selectedProject != null) {
                            "当前工作区：${selectedProject.name} · 直接键入即可发起会话"
                        } else {
                            "左上角打开侧边栏选择或添加宿主机项目"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedText,
                    )
                }

                // Quick Prompt Starter Pills (Edge-to-edge full-bleed scroll, zero hard clipping!)
                val starters = listOf(
                    Triple("检查当前 Git 变更并总结要点", R.drawable.ic_tree_git, if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)),
                    Triple("运行测试并排查所有报错", R.drawable.ic_tree_terminal, if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)),
                    Triple("梳理当前项目核心架构", R.drawable.ic_tree_graph, if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    starters.forEach { (prompt, iconRes, badgeTint) ->
                        Row(
                            modifier = Modifier
                                .springPress(0.95f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                                .clickable { launchWithPrompt(prompt) }
                                .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badgeTint.copy(alpha = if (dark) 0.18f else 0.13f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(resId = iconRes, size = 14.dp, tint = badgeTint)
                            }
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.foreground,
                            )
                        }
                    }
                }
            }

            val homeCardAlpha = if (hasHomePackWallpaper) {
                (activeHomePack.effectiveCardAlpha * (homeTokens?.homeCardAlphaMultiplier ?: 1f)).coerceIn(0.56f, 0.98f)
            } else {
                1f
            }

            // 画卷承托（FOLIO_STAGE）：在顶部画窗与欢迎语之下，用整块 26dp 承托大卡收拢会话与状态卡片
            val folioStageHomeShape = RoundedCornerShape(26.dp)
            Column(
                modifier = if (isFolioHome) {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .clip(folioStageHomeShape)
                        .background(palette.card.copy(alpha = (homeCardAlpha * 1.04f).coerceIn(0.80f, 0.96f)))
                        .border(0.9.dp, palette.border.copy(alpha = 0.74f), folioStageHomeShape)
                        .padding(top = 10.dp, bottom = 14.dp)
                } else {
                    Modifier.fillMaxWidth()
                },
                verticalArrangement = Arrangement.spacedBy(homeSectionGap),
            ) {
                if (isFolioHome) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.45f)),
                    )
                }

            // Quick Resume Card for the chat the user just navigated back from
            if (lastVisitedThread != null) {
                val resumeRel = remember(lastVisitedThread.updatedAt) { formatDrawerRelativeTime(lastVisitedThread.updatedAt) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                        .springPress(0.97f)
                        .clip(homeCardShape)
                        .background(
                            when {
                                isFolioHome -> palette.cardAlt.copy(alpha = if (dark) 0.58f else 0.86f)
                                hasHomePackWallpaper -> palette.card.copy(alpha = homeCardAlpha)
                                else -> palette.accent.copy(alpha = if (dark) 0.13f else 0.08f)
                            },
                        )
                        .border(0.85.dp, palette.accent.copy(alpha = if (dark) 0.38f else 0.28f), homeCardShape)
                        .clickable { onOpenExistingThread(lastVisitedThread.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.card.copy(alpha = if (dark) 0.88f else 0.96f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProviderBrandIcon(
                            provider = lastVisitedThread.provider,
                            modelId = lastVisitedThread.modelId,
                            engine = lastVisitedThread.engine,
                            size = 18.dp,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "继续刚才的对话",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.accent,
                        )
                        Text(
                            text = lastVisitedThread.title.ifBlank { "未命名会话" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val resumeSub = listOfNotNull(
                            lastVisitedThread.projectName?.takeIf { it.isNotBlank() },
                            lastVisitedThread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                            resumeRel.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (resumeSub.isNotBlank()) {
                            Text(
                                text = resumeSub,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "回到对话 ›",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                    )
                }
            }

            // Recent Active Threads Quick-Resume Card（禅意文档流渲染为编号索引目录行）
            if (recentThreads.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (isZenHome) "INDEX // 最近手稿" else "继续最近会话",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = if (isZenHome) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else MaterialTheme.typography.labelMedium.fontFamily,
                        ),
                        color = palette.mutedText,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    if (isZenHome) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            recentThreads.forEachIndexed { idx, thread ->
                                if (idx > 0) EditorialHairline()
                                val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenExistingThread(thread.id) }
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = String.format(java.util.Locale.US, "%02d", idx + 1),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = palette.accent,
                                    )
                                    Text(
                                        text = thread.title.ifBlank { "未命名会话" },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!thread.worktreePath.isNullOrBlank()) {
                                        Text(
                                            text = "WT",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(palette.accentSoft)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    Text(
                                        text = relTime.ifBlank { "最近" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                    } else if (isBentoHome) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recentThreads.forEach { thread ->
                                val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                                val sub = listOfNotNull(
                                    thread.projectName?.takeIf { it.isNotBlank() },
                                    thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                                    relTime.takeIf { it.isNotBlank() },
                                ).joinToString(" · ").ifBlank { "最近更新" }
                                BentoRecentThreadCard(
                                    title = thread.title.ifBlank { "未命名会话" },
                                    subtitle = sub,
                                    hasWorktree = !thread.worktreePath.isNullOrBlank(),
                                    onClick = { onOpenExistingThread(thread.id) },
                                )
                            }
                        }
                    } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(homeCardShape)
                            .background(
                                if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                                else palette.card.copy(alpha = homeCardAlpha),
                            )
                            .then(
                                if (showHomeLeftRail) {
                                    Modifier.drawWithContent {
                                        drawContent()
                                        drawRect(
                                            color = palette.accent.copy(alpha = 0.80f),
                                            topLeft = Offset.Zero,
                                            size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .border(0.75.dp, palette.border, homeCardShape),
                    ) {
                        recentThreads.forEachIndexed { idx, thread ->
                            if (idx > 0) EditorialHairline(startIndent = 54.dp)
                            val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenExistingThread(thread.id) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.90f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ProviderBrandIcon(
                                        provider = thread.provider,
                                        modelId = thread.modelId,
                                        engine = thread.engine,
                                        size = 17.dp,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = thread.title.ifBlank { "未命名会话" },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val wtTag = thread.worktreePath
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { "WT:${thread.branch?.takeIf { b -> b.isNotBlank() } ?: "隔离"}" }
                                    val sub = listOfNotNull(
                                        thread.projectName?.takeIf { it.isNotBlank() },
                                        thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                                        relTime.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (wtTag != null || sub.isNotBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (wtTag != null) {
                                                Text(
                                                    text = wtTag,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 10.sp,
                                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = palette.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(palette.accentSoft)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            if (sub.isNotBlank()) {
                                                Text(
                                                    text = sub,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.mutedText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (thread.status == "running") {
                                    RunningPulse(color = palette.accent, size = 8.dp)
                                } else if (thread.status == "waiting") {
                                    StatusDot(palette.warning)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = palette.mutedText.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }

            // Compact Workbench Status Glance Row (Usage & Quota + Host Telemetry; BENTO_STUDIO 已置顶至双堆叠模块舱)
            if (isBentoHome) {
                // Already rendered in top Bento grid.
            } else if (homeTokens?.homeCompactGlanceStrip == true) {
                // 禅意文档流：轻盈单行状态条，将双列信息折叠进一条通透横栏以保留大面积画幅呼吸感
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                        .clip(homeCardShape)
                        .background(palette.card.copy(alpha = homeCardAlpha))
                        .border(0.75.dp, palette.border.copy(alpha = 0.72f), homeCardShape)
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenUsage),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "额度",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                        Text(
                            text = usageHeadline,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                        )
                        if (minQuotaPct != null && usageCost30d > 0.0) {
                            Text(
                                text = "${minQuotaPct}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (minQuotaPct < 25) palette.warning else palette.mutedText,
                                maxLines = 1,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(0.8.dp)
                            .height(16.dp)
                            .background(palette.separator),
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onOpenHost),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hostOnline) hostBadgeColor else palette.warning),
                        )
                        Text(
                            text = hostLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = latencyMs?.let { "${it}ms" } ?: "${projects.size}项",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                        )
                    }
                }
            } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Left Glance Card: Usage & Quota
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .springPress(0.97f)
                        .clip(homeCardShape)
                        .background(
                            if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                            else palette.card.copy(alpha = homeCardAlpha),
                        )
                        .then(
                            if (showHomeLeftRail) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    drawRect(
                                        color = palette.accent.copy(alpha = 0.78f),
                                        topLeft = Offset.Zero,
                                        size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .border(0.75.dp, palette.border, homeCardShape)
                        .clickable(onClick = onOpenUsage)
                        .padding(start = if (showHomeLeftRail) 15.dp else 13.dp, end = 13.dp, top = 11.dp, bottom = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "用量与额度",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.mutedText.copy(alpha = 0.6f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = usageHeadline,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                    )
                    Text(
                        text = buildString {
                            if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
                            if (usageCost30d > 0.0) {
                                if (isNotEmpty()) append(" · ")
                                append(homeUsageKindLabel)
                            }
                            if (isEmpty()) append("真实费用与配额")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (minQuotaPct != null && minQuotaPct < 25) palette.warning else palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Right Glance Card: Host Status
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .springPress(0.97f)
                        .clip(homeCardShape)
                        .background(
                            if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                            else palette.card.copy(alpha = homeCardAlpha),
                        )
                        .then(
                            if (showHomeLeftRail) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    drawRect(
                                        color = hostBadgeColor.copy(alpha = 0.78f),
                                        topLeft = Offset.Zero,
                                        size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .border(0.75.dp, palette.border, homeCardShape)
                        .clickable(onClick = onOpenHost)
                        .padding(start = if (showHomeLeftRail) 15.dp else 13.dp, end = 13.dp, top = 11.dp, bottom = 11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (hostOnline) hostBadgeColor else palette.warning),
                            )
                            Text(
                                text = "开发主机",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.mutedText,
                            )
                        }
                        Text(
                            text = if (state.preferences.savedHosts.size > 1) "切换(${state.preferences.savedHosts.size})" else "切换",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.accentSoft)
                                .clickable { showHostFleetSheet = true }
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = hostLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            latencyMs?.let { append("${it}ms · ") }
                            append("${projects.size} 项目 · ${threads.size} 会话")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            }
            }
            } // end else (!useDynamicHomeTree)
        }
        }

        if (showHostFleetSheet) {
            dev.keycode.app.ui.components.HostFleetSheet(
                store = store,
                savedHosts = state.preferences.savedHosts,
                activeHost = state.preferences.credentials,
                onDismiss = { showHostFleetSheet = false },
            )
        }

        // Top Floating Liquid Glass Chrome + Edge & Bottom Dock Masks
        CompositionLocalProvider(LocalLiquidBackdrop provides welcomeBackdrop) {
            if (!hasHomePackWallpaper) {
                TopChromeEdgeMask(
                    height = 104.dp,
                    color = palette.canvas,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            val hideHomeDockMask = isBentoHome || (homeDsl != null && homeDsl.chat.composer.surface != dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS)
            if (!hideHomeDockMask) {
                BottomDockRoundedMask(
                    height = if (hasHomePackWallpaper) 114.dp else 164.dp,
                    color = palette.canvas,
                    dark = dark,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.ime),
                )
            }

            val homeTopBarOrbShape = dev.keycode.app.ui.components.resolveThemePackTopBarOrbShape(activeHomePack, CircleShape)
            val homeTopBarCapsuleShape = dev.keycode.app.ui.components.resolveThemePackTopBarCapsuleShape(activeHomePack, CircleShape)
            val homeTopBarHorizontalPad = (homeTokens?.topBarHorizontalPaddingDp ?: 12).dp

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = homeTopBarHorizontalPad, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val homeDslTop = homeDsl?.topBar
                    val homeTopSize = when {
                        homeDslTop != null -> homeDslTop.heightDp.dp
                        isBentoHome -> 38.dp
                        else -> 44.dp
                    }
                    val homeTopBezel = homeDslTop?.let { resolveDslToneColor(it.bezelTone, palette, activeHomePack, dark) }
                        ?: bentoPrimaryBezelColor(dark, palette.border)
                    // Left Menu Button
                    val homeBareBtn = homeDslTop?.bareButtons == true
                    val homeBareTitle = homeDslTop?.bareTitle == true
                    Box(
                        modifier = Modifier
                            .size(homeTopSize)
                            .springPress(0.90f)
                            .then(
                                when {
                                    homeBareBtn -> Modifier.clip(CircleShape)
                                    homeDslTop != null -> Modifier.dslSurface(
                                        kind = homeDslTop.surface,
                                        cornerDp = homeDslTop.cornerDp.dp,
                                        bgColor = palette.card,
                                        borderColor = homeTopBezel,
                                        innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                        dark = dark,
                                    )
                                    isBentoHome -> Modifier.bentoHardSurface(
                                        shape = homeTopBarOrbShape,
                                        bgColor = palette.card,
                                        borderColor = homeTopBezel,
                                        borderWidthDp = 1.5.dp,
                                    )
                                    else -> Modifier.liquidGlassPill(shape = homeTopBarOrbShape, dark = dark, baseColor = palette.card)
                                },
                            )
                            .clickable(onClick = onOpenDrawer),
                        contentAlignment = Alignment.Center,
                    ) {
                        KcIcon(resId = R.drawable.ic_kc_menu, size = if (homeBareBtn) 28.dp else 19.dp, tint = palette.foreground)
                        if (attentionCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(9.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.warning),
                            )
                        }
                    }

                    // Center 44dp Model & Workspace Glass Capsule (双行居中紧凑排版，与聊天页统一)
                    val welcomeProject = selectedProject?.name?.takeIf { it.isNotBlank() }
                    val welcomeChannel = defaultChannel?.name?.takeIf { it.isNotBlank() && it != defaultModelLabel }
                    val isHeroWt = heroWorkspaceMode != "root" && (projectWtOptions?.isRepo != false)
                    val heroWtLabel = if (isHeroWt) {
                        heroAttachLabel?.takeIf { it.isNotBlank() }
                            ?: heroBaseRef?.takeIf { it.isNotBlank() }
                            ?: "WT"
                    } else {
                        null
                    }
                    val hasWelcomeSubline = welcomeProject != null || heroWtLabel != null || welcomeChannel != null || latencyMs != null
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(homeTopSize)
                            .springPress(0.97f)
                            .then(
                                when {
                                    homeBareTitle -> Modifier.clip(RoundedCornerShape(12.dp))
                                    homeDslTop != null -> Modifier.dslSurface(
                                        kind = homeDslTop.surface,
                                        cornerDp = homeDslTop.cornerDp.dp,
                                        bgColor = palette.card,
                                        borderColor = homeTopBezel,
                                        innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                        dark = dark,
                                    )
                                    isBentoHome -> Modifier.bentoHardSurface(
                                        shape = homeTopBarCapsuleShape,
                                        bgColor = palette.card,
                                        borderColor = homeTopBezel,
                                        borderWidthDp = 1.5.dp,
                                    )
                                    else -> Modifier.liquidGlassPill(shape = homeTopBarCapsuleShape, dark = dark, baseColor = palette.card)
                                },
                            )
                            .then(
                                if (homeTokens?.topBarAccentHairline == true) {
                                    Modifier.drawWithContent {
                                        drawContent()
                                        val h = 1.6.dp.toPx()
                                        val inset = (size.width * 0.16f).coerceAtMost(36.dp.toPx())
                                        drawLine(
                                            brush = Brush.horizontalGradient(
                                                colorStops = arrayOf(
                                                    0f to Color.Transparent,
                                                    0.5f to palette.accent.copy(alpha = 0.65f),
                                                    1f to Color.Transparent,
                                                ),
                                                startX = inset,
                                                endX = size.width - inset,
                                            ),
                                            start = Offset(inset, size.height - h * 0.6f),
                                            end = Offset(size.width - inset, size.height - h * 0.6f),
                                            strokeWidth = h,
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onOpenNewThreadSheet(selectedProject?.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        dev.keycode.app.ui.components.ThemePackTopbarBackgroundLayer(
                            shape = homeTopBarCapsuleShape,
                            modifier = Modifier.matchParentSize(),
                        )
                        // 首页顶栏去重（模型与工作区已收归底部输入框）：居中精简为主机/品牌名 + 渠道与延迟
                        val topHostTitle = hostLabel.ifBlank { activeHomePack?.effectiveDrawerBrand ?: "Apsis" }
                        val topSubParts = buildList {
                            if (welcomeChannel != null) add(welcomeChannel)
                            if (heroWtLabel != null) add("WT:$heroWtLabel")
                            if (latencyMs != null) add("${latencyMs}ms")
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.5.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = topHostTitle,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp,
                                        lineHeight = 16.sp,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "配置新会话模型与渠道",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            if (topSubParts.isNotEmpty()) {
                                Text(
                                    text = topSubParts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                        fontSize = 10.sp,
                                        lineHeight = 12.5.sp,
                                    ),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Right 44dp Host Status Glass Orb（右侧竖栏模式隐藏顶栏右球，收拢至右缘拇指竖条）
                    if (!isRailHome) {
                        val hostDotColor = when (connectionState) {
                            ConnectionState.CONNECTED -> palette.success
                            ConnectionState.CONNECTING -> palette.warning
                            else -> palette.danger
                        }
                        Box(
                            modifier = Modifier
                                .size(homeTopSize)
                                .springPress(0.90f)
                                .then(
                                    when {
                                        homeBareBtn -> Modifier.clip(CircleShape)
                                        homeDslTop != null -> Modifier.dslSurface(
                                            kind = homeDslTop.surface,
                                            cornerDp = homeDslTop.cornerDp.dp,
                                            bgColor = palette.card,
                                            borderColor = homeTopBezel,
                                            innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                            dark = dark,
                                        )
                                        isBentoHome -> Modifier.bentoHardSurface(
                                            shape = homeTopBarOrbShape,
                                            bgColor = palette.card,
                                            borderColor = homeTopBezel,
                                            borderWidthDp = 1.5.dp,
                                        )
                                        else -> Modifier.liquidGlassPill(shape = homeTopBarOrbShape, dark = dark, baseColor = palette.card)
                                    },
                                )
                                .clickable(onClick = onOpenHost),
                            contentAlignment = Alignment.Center,
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_host,
                                size = if (homeBareBtn) 28.dp else 18.dp,
                                tint = if (homeDslTop?.accentRightIcon ?: isBentoHome) palette.accent else palette.foreground,
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(9.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(hostDotColor),
                            )
                        }
                    }
                }

                ReconnectionBanner(
                    connectionState = connectionState,
                    connectionError = connectionError,
                    onRetry = { scope.launch { store.refreshBootstrap() } },
                )
            }

            // 主界面右侧竖栏（ATELIER_RAIL）：右缘拇指区快捷工具条
            if (isRailHome) {
                val haptic = LocalHapticFeedback.current
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .padding(
                            end = if (homeRailCollapsed) 0.dp else 10.dp,
                            bottom = 132.dp,
                        ),
                ) {
                    if (homeRailCollapsed) {
                        val pillShape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
                        Box(
                            modifier = Modifier
                                .liquidGlassPill(shape = pillShape, dark = dark, baseColor = palette.card)
                                .border(0.75.dp, palette.border, pillShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    homeRailCollapsed = false
                                }
                                .padding(horizontal = 4.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "展开右侧竖栏",
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        val railShape = RoundedCornerShape(18.dp)
                        Column(
                            modifier = Modifier
                                .liquidGlassPopover(shape = railShape, dark = dark, baseColor = palette.card)
                                .border(0.8.dp, palette.border, railShape)
                                .padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .springPress(0.90f)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(palette.accentSoft)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenNewThreadSheet(selectedProject?.id)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(resId = R.drawable.ic_kc_new_chat, size = 16.dp, tint = palette.accent)
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .springPress(0.90f)
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenUsage()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(resId = R.drawable.ic_kc_usage, size = 16.dp, tint = palette.foreground)
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .springPress(0.90f)
                                    .clip(RoundedCornerShape(11.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenHost()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(resId = R.drawable.ic_kc_host, size = 16.dp, tint = palette.foreground)
                            }
                            HorizontalDivider(
                                color = palette.separator.copy(alpha = 0.55f),
                                thickness = 0.6.dp,
                                modifier = Modifier.width(22.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        homeRailCollapsed = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "收起右侧竖栏",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Floating 28dp Liquid Glass Hero Composer
            val heroVoiceConfig = remember(state.preferences) { state.preferences.toVoiceConfig() }
            val heroVoiceHandle = rememberVoiceInputHandle(
                config = heroVoiceConfig,
                onCommitText = { spoken, autoSend ->
                    val merged = VoiceTextMerger.merge(heroText, spoken)
                    heroText = merged
                    if (autoSend && merged.isNotBlank() && !creating) {
                        launchWithPrompt(merged)
                    }
                },
            )
            val heroVoiceState by heroVoiceHandle.state

            val heroComposerHorizontalPad = (homeTokens?.composerHorizontalMarginDp ?: 12).dp
            val heroComposerBottomPad = (homeTokens?.composerBottomMarginDp ?: 12).dp
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(start = heroComposerHorizontalPad, end = heroComposerHorizontalPad, top = 8.dp, bottom = heroComposerBottomPad),
            ) {
                VoiceFloatingPreviewIsland(
                    voiceState = heroVoiceState,
                    engineMode = heroVoiceConfig.engine,
                    onRetry = { heroVoiceHandle.retryTranscription() },
                    onDismiss = { heroVoiceHandle.cancel() },
                )

                if (!heroVoiceState.isActive) {
                    dev.keycode.app.ui.components.ThemePackComposerPeekSticker(
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val isY2kHome = dev.keycode.app.ui.components.LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
                val homeDslComp = homeDsl?.chat?.composer
                val useStructuredHomeComp = isBentoHome || homeDslComp != null
                val heroComposerCornerDp = when {
                    homeDslComp != null -> homeDslComp.cornerDp.dp
                    isBentoHome -> (homeTokens?.composerCornerDp ?: 16).dp
                    isY2kHome -> 20.dp
                    else -> (homeTokens?.composerCornerDp ?: 28).dp
                }
                val heroComposerShape = RoundedCornerShape(heroComposerCornerDp)
                val heroKeyCorner = if (homeDslComp != null) homeDslComp.keyCornerDp.dp else 9.dp
                val heroKeyHeight = if (homeDslComp != null) homeDslComp.keyHeightDp.dp else 30.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            when {
                                homeDslComp != null -> Modifier.dslSurface(
                                    kind = homeDslComp.surface,
                                    cornerDp = heroComposerCornerDp,
                                    bgColor = if (homeDslComp.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT) {
                                        if (dark) palette.card.copy(alpha = 0.88f) else palette.card.copy(alpha = 0.92f)
                                    } else {
                                        palette.card
                                    },
                                    borderColor = resolveDslToneColor(homeDslComp.bezelTone, palette, activeHomePack, dark),
                                    innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                                    dark = dark,
                                    focused = heroFocused || heroVoiceState.isActive,
                                )
                                isBentoHome -> Modifier.bentoDoubleBezelSurface(
                                    cornerDp = heroComposerCornerDp,
                                    bgColor = palette.card,
                                    outerBorderColor = bentoPrimaryBezelColor(dark, palette.border),
                                    innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                                    borderWidthDp = 1.5.dp,
                                )
                                else -> Modifier.liquidGlassComposer(
                                    shape = heroComposerShape,
                                    focused = heroFocused || heroVoiceState.isActive,
                                    dark = dark,
                                    baseColor = palette.composer,
                                )
                            },
                        )
                        .then(
                            if (homeTokens?.composerLeftAccentRail == true || homeTokens?.composerTopAccentHairline == true) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    if (homeTokens.composerLeftAccentRail) {
                                        val railW = 3.dp.toPx()
                                        val insetY = 8.dp.toPx().coerceAtMost(size.height * 0.25f)
                                        drawLine(
                                            brush = Brush.verticalGradient(
                                                listOf(
                                                    palette.accent.copy(alpha = 0.90f),
                                                    palette.accent.copy(alpha = 0.40f),
                                                ),
                                            ),
                                            start = Offset(railW * 0.5f, insetY),
                                            end = Offset(railW * 0.5f, size.height - insetY),
                                            strokeWidth = railW,
                                            cap = StrokeCap.Round,
                                        )
                                    } else if (homeTokens.composerTopAccentHairline) {
                                        val stripeH = 1.8.dp.toPx()
                                        val insetX = (size.width * 0.14f).coerceAtMost(42.dp.toPx())
                                        drawLine(
                                            brush = Brush.horizontalGradient(
                                                colorStops = arrayOf(
                                                    0f to Color.Transparent,
                                                    0.5f to palette.accent.copy(alpha = 0.55f),
                                                    1f to Color.Transparent,
                                                ),
                                                startX = insetX,
                                                endX = size.width - insetX,
                                            ),
                                            start = Offset(insetX, stripeH * 0.6f),
                                            end = Offset(size.width - insetX, stripeH * 0.6f),
                                            strokeWidth = stripeH,
                                            cap = StrokeCap.Round,
                                        )
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                        .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
                ) {
                    if (!useStructuredHomeComp) {
                        dev.keycode.app.ui.components.ThemePackComposerBackgroundLayer(
                            shape = heroComposerShape,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(heroComposerShape),
                ) {
                val isSoftHomeComposer = homeDslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
                val showHeroWindowBar = when {
                    isSoftHomeComposer -> false
                    homeDslComp != null -> homeDslComp.headerStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.Y2K_WINDOW_BAR ||
                        homeDslComp.headerStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.COMPACT_TELEMETRY
                    else -> isY2kHome || isBentoHome
                }
                if (showHeroWindowBar && !heroVoiceState.isActive) {
                    val isCompactHeroBar = homeDslComp?.headerStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.COMPACT_TELEMETRY
                    val heroAccent2 = activeHomePack?.effectiveAccent2Color ?: palette.success
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    if (useStructuredHomeComp) {
                                        listOf(
                                            palette.accent.copy(alpha = if (dark) 0.24f else 0.15f),
                                            heroAccent2.copy(alpha = if (dark) 0.16f else 0.10f),
                                        )
                                    } else {
                                        listOf(
                                            palette.accent.copy(alpha = if (dark) 0.24f else 0.20f),
                                            palette.success.copy(alpha = if (dark) 0.16f else 0.14f),
                                        )
                                    },
                                ),
                            )
                            .padding(horizontal = if (useStructuredHomeComp) 12.dp else 14.dp, vertical = if (useStructuredHomeComp) 5.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (useStructuredHomeComp) heroAccent2 else palette.success),
                            )
                            Text(
                                text = "APSIS // ${(selectedProject?.name ?: "NEW_CHAT").uppercase()}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!isCompactHeroBar) {
                            dev.keycode.app.ui.components.Y2kWindowControlsStrip(dark = dark)
                        }
                    }
                    HorizontalDivider(
                        thickness = if (useStructuredHomeComp) 1.dp else 1.1.dp,
                        color = if (useStructuredHomeComp) palette.border else palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 15.dp,
                            end = 12.dp,
                            top = if (isY2kHome) 10.dp else 12.dp,
                            bottom = 9.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!heroVoiceState.isActive) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (heroText.isEmpty()) {
                                val heroPackHint = activeHomePack?.effectiveComposerHint
                                Text(
                                    text = heroPackHint ?: "向 Apsis 提问，直接发起新会话…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val isSendOnEnter = state.preferences.composerEnterBehavior != "newline"
                            val canLaunchHero = heroText.isNotBlank() && !creating
                            val heroHaptic = LocalHapticFeedback.current
                            BasicTextField(
                                value = heroText,
                                onValueChange = { heroText = it },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.foreground),
                                cursorBrush = SolidColor(palette.accent),
                                maxLines = 5,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { heroFocused = it.isFocused }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                            if (isSendOnEnter) {
                                                if (event.isShiftPressed) {
                                                    false
                                                } else {
                                                    if (canLaunchHero) {
                                                        heroHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        launchWithPrompt(heroText)
                                                    }
                                                    true
                                                }
                                            } else {
                                                if (event.isCtrlPressed || event.isMetaPressed) {
                                                    if (canLaunchHero) {
                                                        heroHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        launchWithPrompt(heroText)
                                                    }
                                                    true
                                                } else {
                                                    false
                                                }
                                            }
                                        } else {
                                            false
                                        }
                                    },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (heroVoiceState.isActive) {
                            VoiceInlineBarCenter(
                                voiceState = heroVoiceState,
                                onCancel = { heroVoiceHandle.cancel() },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                // "+" Advanced New Thread Sheet (t3code ghost trigger when native/soft)
                                val isT3HomeComposer = !isY2kHome && (!useStructuredHomeComp || isSoftHomeComposer)
                                val homeChipShape = if (isT3HomeComposer) RoundedCornerShape(8.dp) else if (useStructuredHomeComp) RoundedCornerShape(heroKeyCorner) else if (isY2kHome) RoundedCornerShape(10.dp) else CircleShape
                                Box(
                                    modifier = Modifier
                                        .size(if (isT3HomeComposer) 28.dp else if (useStructuredHomeComp) heroKeyHeight else if (isY2kHome) 34.dp else 32.dp)
                                        .springPress(0.90f)
                                        .clip(homeChipShape)
                                        .background(
                                            when {
                                                isT3HomeComposer -> Color.Transparent
                                                useStructuredHomeComp -> palette.cardAlt
                                                else -> palette.cardAlt.copy(alpha = if (isY2kHome) 0.80f else 0.72f)
                                            },
                                        )
                                        .then(
                                            if (isT3HomeComposer) {
                                                Modifier
                                            } else if (useStructuredHomeComp && !isSoftHomeComposer) {
                                                Modifier.border(1.dp, palette.border, homeChipShape)
                                            } else if (isY2kHome && !isSoftHomeComposer) {
                                                Modifier.border(1.1.dp, palette.accent.copy(alpha = if (dark) 0.44f else 0.36f), homeChipShape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable { onOpenNewThreadSheet(selectedProject?.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KcIcon(resId = R.drawable.ic_kc_plus, size = 15.dp, tint = if (isT3HomeComposer) palette.mutedText else palette.secondaryText)
                                }

                                // Model Switcher Inline Trigger in Home Composer (opens New Thread / Model & Channel Sheet)
                                Row(
                                    modifier = Modifier
                                        .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                                        .springPress(0.95f)
                                        .clip(homeChipShape)
                                        .background(
                                            if (isT3HomeComposer) Color.Transparent else palette.cardAlt.copy(alpha = 0.72f),
                                        )
                                        .clickable { onOpenNewThreadSheet(selectedProject?.id) }
                                        .padding(
                                            horizontal = if (isT3HomeComposer) 4.dp else 8.dp,
                                            vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    ProviderBrandIcon(
                                        provider = defaultProvider,
                                        modelId = defaultModelId,
                                        engine = defaultChannel?.driver,
                                        size = 13.5.dp,
                                    )
                                    Text(
                                        text = dev.keycode.app.ui.components.formatCompactComposerModelLabel(defaultModelLabel),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "切换模型",
                                        modifier = Modifier.size(12.dp),
                                        tint = palette.mutedText.copy(alpha = 0.72f),
                                    )
                                }

                                // Project Switcher (t3code ghost inline trigger when native/soft)
                                Box(modifier = Modifier.widthIn(max = 104.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                                            .springPress(0.95f)
                                            .clip(homeChipShape)
                                            .background(
                                                when {
                                                    isT3HomeComposer -> Color.Transparent
                                                    useStructuredHomeComp -> palette.cardAlt
                                                    else -> palette.accent.copy(alpha = if (dark) 0.18f else 0.13f)
                                                },
                                            )
                                            .then(
                                                if (isT3HomeComposer || isSoftHomeComposer) {
                                                    Modifier
                                                } else {
                                                    Modifier.border(
                                                        if (useStructuredHomeComp) 1.dp else if (isY2kHome) 1.15.dp else 0.75.dp,
                                                        if (useStructuredHomeComp) palette.accent.copy(alpha = 0.50f) else palette.accent.copy(alpha = if (isY2kHome) 0.56f else if (dark) 0.34f else 0.28f),
                                                        homeChipShape,
                                                    )
                                                },
                                            )
                                            .clickable { projectMenuOpen = true }
                                            .padding(
                                                horizontal = if (isT3HomeComposer) 5.dp else 8.dp,
                                                vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        KcIcon(
                                            resId = R.drawable.ic_kc_folder,
                                            size = 13.5.dp,
                                            tint = if (isT3HomeComposer) palette.mutedText else palette.accent,
                                        )
                                        Text(
                                            text = selectedProject?.name ?: "选择项目",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isT3HomeComposer) FontWeight.Medium else FontWeight.SemiBold,
                                            ),
                                            color = if (isT3HomeComposer) palette.secondaryText else palette.accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isT3HomeComposer) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(12.5.dp),
                                                tint = palette.mutedText.copy(alpha = 0.75f),
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = projectMenuOpen,
                                        onDismissRequest = { projectMenuOpen = false },
                                    ) {
                                        projects.forEach { proj ->
                                            DropdownMenuItem(
                                                text = { Text(proj.name) },
                                                onClick = {
                                                    selectedProjectId = proj.id
                                                    projectMenuOpen = false
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("高级新建（Worktree / 渠道）", color = palette.accent) },
                                            onClick = {
                                                projectMenuOpen = false
                                                onOpenNewThreadSheet(selectedProject?.id)
                                            },
                                        )
                                    }
                                }

                                // Workspace Mode Pill (本地 / WT / 已有 WT)
                                val isRepo = projectWtOptions?.isRepo != false
                                val isWtMode = heroWorkspaceMode != "root" && isRepo
                                val wtPillLabel = when {
                                    !isRepo -> "本地"
                                    heroWorkspaceMode == "attach_worktree" && !heroAttachLabel.isNullOrBlank() ->
                                        "WT·${heroAttachLabel!!.take(10)}"
                                    heroWorkspaceMode == "new_worktree" && !heroBaseRef.isNullOrBlank() ->
                                        "WT·${heroBaseRef!!.take(10)}"
                                    heroWorkspaceMode == "new_worktree" -> "WT"
                                    else -> "本地"
                                }
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                                            .springPress(0.95f)
                                            .clip(homeChipShape)
                                            .background(
                                                when {
                                                    isT3HomeComposer -> Color.Transparent
                                                    isWtMode -> palette.accent.copy(alpha = if (dark) 0.18f else 0.13f)
                                                    useStructuredHomeComp -> palette.cardAlt
                                                    else -> palette.cardAlt.copy(alpha = if (isY2kHome) 0.80f else 0.72f)
                                                },
                                            )
                                            .then(
                                                if (isT3HomeComposer) {
                                                    Modifier
                                                } else {
                                                    Modifier.border(
                                                        width = if (useStructuredHomeComp) 1.dp else if (isY2kHome || isWtMode) 1.0.dp else 0.75.dp,
                                                        color = if (isWtMode) {
                                                            palette.accent.copy(alpha = if (dark) 0.50f else 0.40f)
                                                        } else {
                                                            palette.border
                                                        },
                                                        shape = homeChipShape,
                                                    )
                                                },
                                            )
                                            .clickable { heroWorktreeMenuOpen = true }
                                            .padding(
                                                horizontal = if (isT3HomeComposer) 6.dp else 9.dp,
                                                vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (isWtMode) Icons.Rounded.AccountTree else Icons.AutoMirrored.Rounded.AltRoute,
                                            contentDescription = "工作区模式",
                                            tint = if (isWtMode) palette.accent else palette.mutedText,
                                            modifier = Modifier.size(13.5.dp),
                                        )
                                        Text(
                                            text = wtPillLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isWtMode) FontWeight.SemiBold else FontWeight.Medium,
                                            ),
                                            color = if (isWtMode) palette.accent else palette.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isT3HomeComposer) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(12.5.dp),
                                                tint = palette.mutedText.copy(alpha = 0.75f),
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = heroWorktreeMenuOpen,
                                        onDismissRequest = { heroWorktreeMenuOpen = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("主目录（本地）") },
                                            trailingIcon = if (heroWorkspaceMode == "root" || !isRepo) {
                                                { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                heroWorkspaceTouched = true
                                                heroWorkspaceMode = "root"
                                                heroBaseRef = null
                                                heroAttachWorktreePath = null
                                                heroAttachLabel = null
                                                heroWorktreeMenuOpen = false
                                            },
                                        )
                                        val originDesc = formatWorktreeOriginPolicyLabel(
                                            state.preferences.worktreeStartFromOriginPolicy,
                                        )
                                        val namingDesc = formatWorktreeBranchNamingLabel(
                                            state.preferences.worktreeBranchNamingStrategy,
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text("新建隔离 Worktree")
                                                    Text(
                                                        text = if (!isRepo) {
                                                            "当前项目非 Git 仓库"
                                                        } else {
                                                            "$originDesc · 命名 $namingDesc"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.mutedText,
                                                    )
                                                }
                                            },
                                            enabled = isRepo,
                                            trailingIcon = if (heroWorkspaceMode == "new_worktree" && isRepo && heroBaseRef == null) {
                                                { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                heroWorkspaceTouched = true
                                                heroWorkspaceMode = "new_worktree"
                                                heroBaseRef = null
                                                heroAttachWorktreePath = null
                                                heroAttachLabel = null
                                                heroWorktreeMenuOpen = false
                                            },
                                        )
                                        val topBranches = projectWtOptions?.branches.orEmpty().distinct().take(4)
                                        if (isRepo && topBranches.isNotEmpty()) {
                                            topBranches.forEach { b ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "  基于 $b 新建",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = if (heroWorkspaceMode == "new_worktree" && heroBaseRef == b) {
                                                        { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                                                    } else {
                                                        null
                                                    },
                                                    onClick = {
                                                        heroWorkspaceTouched = true
                                                        heroWorkspaceMode = "new_worktree"
                                                        heroBaseRef = b
                                                        heroAttachWorktreePath = null
                                                        heroAttachLabel = null
                                                        heroWorktreeMenuOpen = false
                                                    },
                                                )
                                            }
                                        }
                                        val existingNonMain = projectWtOptions?.worktrees.orEmpty().filter { !it.isMain }
                                        if (isRepo && existingNonMain.isNotEmpty()) {
                                            HorizontalDivider()
                                            existingNonMain.forEach { wt ->
                                                val label = wt.branch ?: formatWorktreeFolderName(wt.path)
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "已有 WT: $label",
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = if (heroWorkspaceMode == "attach_worktree" && heroAttachWorktreePath == wt.path) {
                                                        { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                                                    } else {
                                                        null
                                                    },
                                                    onClick = {
                                                        heroWorkspaceTouched = true
                                                        heroWorkspaceMode = "attach_worktree"
                                                        heroAttachWorktreePath = wt.path
                                                        heroAttachLabel = label
                                                        heroBaseRef = null
                                                        heroWorktreeMenuOpen = false
                                                    },
                                                )
                                            }
                                        }
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("高级新建（自定义分支名 / 脚本）", color = palette.accent) },
                                            onClick = {
                                                heroWorktreeMenuOpen = false
                                                onOpenNewThreadSheet(selectedProject?.id)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Fixed Dual-Slot Right Action Cluster: Ghost Mic + Dedicated Send/Creating Orb
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            val showHeroMicSlot =
                                heroVoiceState.phase != VoicePhase.TRANSCRIBING &&
                                    !(heroVoiceState.phase == VoicePhase.LISTENING && heroVoiceState.isLocked) &&
                                    !creating
                            if (showHeroMicSlot) {
                                VoiceMicOrb(
                                    voiceHandle = heroVoiceHandle,
                                    compactGhost = true,
                                )
                            }

                            val heroPrimaryState = when {
                                heroVoiceState.phase == VoicePhase.TRANSCRIBING -> "voice_transcribing"
                                heroVoiceState.phase == VoicePhase.LISTENING && heroVoiceState.isLocked -> "voice_locked"
                                heroVoiceState.phase == VoicePhase.LISTENING -> "voice_holding"
                                creating -> "creating"
                                heroText.isNotBlank() -> "send"
                                else -> "send_disabled"
                            }
                            if (heroPrimaryState != "voice_holding") {
                                AnimatedContent(
                                    targetState = heroPrimaryState,
                                    transitionSpec = {
                                        (fadeIn(tween(150)) + scaleIn(initialScale = 0.86f)) togetherWith
                                            (fadeOut(tween(110)) + scaleOut(targetScale = 0.86f))
                                    },
                                    label = "hero-action-primary",
                                ) { mode ->
                                    when (mode) {
                                        "voice_transcribing" -> VoiceTranscribingOrb()
                                        "voice_locked" -> {
                                            VoiceLockedActionCluster(
                                                voiceState = heroVoiceState,
                                                onConfirmInsert = { heroVoiceHandle.finishAndCommit(false) },
                                                onConfirmSend = { heroVoiceHandle.finishAndCommit(true) },
                                            )
                                        }
                                        "creating" -> {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.accent),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(
                                                    strokeWidth = 2.dp,
                                                    color = palette.onAccent,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                        "send", "send_disabled" -> {
                                            val canLaunch = mode == "send"
                                            val homeSendShape = when {
                                                homeDslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.CIRCLE_ORB -> CircleShape
                                                useStructuredHomeComp -> RoundedCornerShape(heroKeyCorner)
                                                isY2kHome -> RoundedCornerShape(13.dp)
                                                else -> CircleShape
                                            }
                                            val useHeroGrad = homeDslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.GRADIENT_RECT ||
                                                (homeDslComp == null && !isBentoHome && isY2kHome)
                                            val useT3HeroSend = !isY2kHome && !useStructuredHomeComp && activeHomePack == null
                                            Box(
                                                modifier = Modifier
                                                    .then(
                                                        if (useT3HeroSend) {
                                                            Modifier.size(32.dp)
                                                        } else if (useStructuredHomeComp) {
                                                            Modifier.size(
                                                                width = if (homeDslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.CIRCLE_ORB) heroKeyHeight else 34.dp,
                                                                height = heroKeyHeight,
                                                            )
                                                        } else {
                                                            Modifier.size(if (isY2kHome) 36.dp else 32.dp)
                                                        },
                                                    )
                                                    .then(if (canLaunch) Modifier.springPress(0.90f) else Modifier)
                                                    .clip(homeSendShape)
                                                    .background(
                                                        when {
                                                            !canLaunch -> SolidColor(palette.foreground.copy(alpha = if (dark) 0.11f else 0.09f))
                                                            useHeroGrad -> Brush.linearGradient(listOf(palette.accent, activeHomePack?.effectiveAccent2Color ?: palette.success))
                                                            useT3HeroSend -> SolidColor(palette.foreground)
                                                            else -> SolidColor(palette.accent)
                                                        },
                                                    )
                                                    .then(
                                                        if (!canLaunch || useStructuredHomeComp || useT3HeroSend) {
                                                            Modifier
                                                        } else if (isY2kHome) {
                                                            Modifier.border(1.5.dp, Color.White.copy(alpha = 0.92f), homeSendShape)
                                                        } else {
                                                            Modifier
                                                        },
                                                    )
                                                    .clickable(enabled = canLaunch) { launchWithPrompt(heroText) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                KcIcon(
                                                    resId = R.drawable.ic_kc_send_up,
                                                    size = if (useStructuredHomeComp || useT3HeroSend) 15.5.dp else 16.5.dp,
                                                    tint = when {
                                                        !canLaunch -> palette.mutedText.copy(alpha = 0.50f)
                                                        useT3HeroSend -> palette.canvas
                                                        else -> palette.onAccent
                                                    },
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
                }
            }
        }
    }
}
