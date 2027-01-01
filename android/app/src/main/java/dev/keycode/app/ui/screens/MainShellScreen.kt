package dev.keycode.app.ui.screens

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.imeNestedScroll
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
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPhysics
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
import dev.keycode.app.ui.components.DrawerInboxFilter
import dev.keycode.app.ui.components.DrawerRowDensity
import dev.keycode.app.ui.components.DrawerSwipeAction
import dev.keycode.app.ui.components.LocalProjectFaviconAuth
import dev.keycode.app.ui.components.ProjectAvatarBadge
import dev.keycode.app.ui.components.ProjectFaviconAuth
import dev.keycode.app.ui.components.SnoozePreset
import dev.keycode.app.ui.components.ThreadRowDisplayConfig
import dev.keycode.app.ui.components.ThreadRowMetaLine
import dev.keycode.app.ui.components.ThreadRowMetaSlot
import dev.keycode.app.ui.components.ThreadRowStatusSlot
import dev.keycode.app.ui.components.clampDrawerSwipeOffset
import dev.keycode.app.ui.components.computeDrawerInboxFilterCounts
import dev.keycode.app.ui.components.computeSnoozeTarget
import dev.keycode.app.ui.components.filterDrawerInboxThreads
import dev.keycode.app.ui.components.formatSnoozeRemaining
import dev.keycode.app.ui.components.highlightMatches
import dev.keycode.app.ui.components.isThreadSnoozed
import dev.keycode.app.ui.components.resolveDrawerSwipeAction
import dev.keycode.app.ui.components.resolveDrawerSwipeActionWithVelocity
import dev.keycode.app.ui.components.resolveThreadRowBrandAlpha
import dev.keycode.app.ui.components.resolveThreadRowStatus
import dev.keycode.app.ui.components.resolveThreadTimerStartIso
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
import dev.keycode.app.ui.components.LocalRunningAnimationsActive
import dev.keycode.app.ui.components.RunningPulse
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.components.formatCleanModelName
import dev.keycode.app.ui.components.liquidGlassComposer
import dev.keycode.app.ui.components.liquidGlassDrawer
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.liquidGlassPopover
import dev.keycode.app.ui.components.luminousAmbientCanvas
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
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackIconSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val ShellPageSlideFloatSpring = spring<Float>(
    dampingRatio = 0.91f,
    stiffness = 410f,
    visibilityThreshold = 0.001f,
)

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
    val drawerRowDensity: String = "compact",
    val threadRowTitleMaxLines: Int = 1,
    val threadRowMetaSlots: Set<String> = ThreadRowMetaSlot.DEFAULT_KEYS,
    val threadRowShowElapsedTimer: Boolean = true,
    val activityAttentionCount: Int = 0,
    val offlineOutboxCount: Int = 0,
    val peerAttentionCount: Int = 0,
    val pendingJoinRequests: List<dev.keycode.app.data.PendingHostJoinRequest> = emptyList(),
)

internal fun computeActivityInboxBadgeCount(attentionCount: Int, offlineOutboxCount: Int): Int =
    (attentionCount.coerceAtLeast(0) + offlineOutboxCount.coerceAtLeast(0))

@Composable
fun MainShellScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenWorkspace: (String) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenHost: () -> Unit,
    onOpenUsage: () -> Unit = {},
    onOpenPullRequests: () -> Unit = {},
    onOpenProjectVcs: (tab: String, projectId: String) -> Unit = { _, _ -> },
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
                    drawerRowDensity = s.preferences.drawerRowDensity,
                    threadRowTitleMaxLines = s.preferences.threadRowTitleMaxLines,
                    threadRowMetaSlots = s.preferences.threadRowMetaSlots,
                    threadRowShowElapsedTimer = s.preferences.threadRowShowElapsedTimer,
                    activityAttentionCount = s.activityFeed?.attentionCount ?: 0,
                    offlineOutboxCount = s.offlineOutbox.size,
                    peerAttentionCount = s.peerHostSnapshots.values.sumOf { it.attentionCount },
                    pendingJoinRequests = s.pendingJoinRequests,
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
            drawerRowDensity = s.preferences.drawerRowDensity,
            threadRowTitleMaxLines = s.preferences.threadRowTitleMaxLines,
            threadRowMetaSlots = s.preferences.threadRowMetaSlots,
            threadRowShowElapsedTimer = s.preferences.threadRowShowElapsedTimer,
            activityAttentionCount = s.activityFeed?.attentionCount ?: 0,
            offlineOutboxCount = s.offlineOutbox.size,
            peerAttentionCount = s.peerHostSnapshots.values.sumOf { it.attentionCount },
            pendingJoinRequests = s.pendingJoinRequests,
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

    val voiceCallUiState by store.voiceCallController.state.collectAsState()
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
    var showActivityInboxSheet by remember { mutableStateOf(false) }
    var renamingThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var projectMenuTarget by remember { mutableStateOf<ProjectRecord?>(null) }
    var renamingProject by remember { mutableStateOf<ProjectRecord?>(null) }
    var removingProject by remember { mutableStateOf<ProjectRecord?>(null) }
    var projectMutating by remember { mutableStateOf(false) }
    // Wave P7-3: 全局搜索命中后跳转到会话并自动定位匹配消息
    var pendingInThreadSearch by remember { mutableStateOf<Pair<String, String>?>(null) }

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
    val drawerWidthFallbackPx = with(LocalDensity.current) { 312.dp.toPx() }
    val drawerClosedSpanPxRef = remember(drawerWidthFallbackPx) { floatArrayOf(drawerWidthFallbackPx) }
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
                if (offset < -64f) {
                    drawerClosedSpanPxRef[0] = abs(offset)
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

    // 抽屉滑动动画期间拉高 120Hz 帧率预算并暂停 lens 折射（snapshotFlow 观测，零 MainShellScreen 重组）
    val motionScheduler = LocalMotionScheduler.current
    LaunchedEffect(drawerState, motionScheduler) {
        var activeLease: dev.keycode.app.ui.theme.MotionLease? = null
        var gestureHeld = false
        try {
            snapshotFlow { drawerState.isAnimationRunning }
                .distinctUntilChanged()
                .collect { animating ->
                    if (animating) {
                        if (!gestureHeld) {
                            GlassMotion.beginGesture()
                            gestureHeld = true
                        }
                        if (activeLease == null) {
                            activeLease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
                        }
                    } else {
                        activeLease?.close()
                        activeLease = null
                        if (gestureHeld) {
                            GlassMotion.endGesture()
                            gestureHeld = false
                        }
                    }
                }
        } finally {
            activeLease?.close()
            if (gestureHeld) {
                GlassMotion.endGesture()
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

    val shellHaptic = LocalHapticFeedback.current
    val shellDensity = LocalDensity.current
    // 主页与最近会话双层常驻 + 纯 GPU 滑入滑出 / 原点绽放 / 120Hz 预测性跟手返回（0f=主页，1f=会话）：
    // 双向切换零冷创建重组，隐藏层不放置且暂停呼吸动画
    val chatTransitionProgress = remember { Animatable(if (activeThreadId != null) 1f else 0f) }
    val predictiveBackProgress = remember { Animatable(0f) }
    val predictiveBackCommitProgress = remember { Animatable(0f) }
    var predictiveBackMode by remember { mutableStateOf(false) }
    var predictiveBackRightEdge by remember { mutableStateOf(false) }
    var predictiveBackTouchDeltaY by remember { mutableFloatStateOf(0f) }
    val lastHomeTouchOrigin = remember { floatArrayOf(0.5f, 0.5f) }
    val threadOriginById = remember { HashMap<String, Pair<Float, Float>>() }
    var activeOriginX by remember { mutableFloatStateOf(0.5f) }
    var activeOriginY by remember { mutableFloatStateOf(0.5f) }
    var activeHasCardOrigin by remember { mutableStateOf(false) }
    var predictiveSettleJob by remember { mutableStateOf<Job?>(null) }
    val predictiveHandledCommitRef = remember { booleanArrayOf(false) }
    val transitionCornerShapes = remember { Array(29) { RoundedCornerShape(it.dp) } }
    val maxPredictiveDriftYPx = with(shellDensity) { 22.dp.toPx() }
    val maxOriginShiftYPx = with(shellDensity) { 56.dp.toPx() }

    var chatSettledHidden by remember { mutableStateOf(activeThreadId == null) }
    var homeSettledHidden by remember { mutableStateOf(activeThreadId != null) }
    var parkedThreadId by remember { mutableStateOf<String?>(activeThreadId) }
    val threadSwitchReveal = remember { Animatable(1f) }
    var lastRenderedThreadId by remember { mutableStateOf<String?>(activeThreadId) }

    // 分层返回处理（抽屉打开 -> 关闭抽屉；会话中 -> 120Hz 预测性跟手返回主页；主页 -> 2 秒内再滑一次退出）
    BackHandler(enabled = drawerState.isOpen) {
        dismissKeyboard()
        scope.launch { drawerState.close() }
    }
    PredictiveBackHandler(enabled = !drawerState.isOpen && activeThreadId != null) { backEvents: Flow<BackEventCompat> ->
        predictiveSettleJob?.cancel()
        predictiveSettleJob = null
        var hadLiveDrag = false
        var startTouchY = Float.NaN
        var lastProgress = 0f
        var lastTimeMs = 0L
        var latestVelocityPerSec = 0f
        var activeLease: dev.keycode.app.ui.theme.MotionLease? = null
        var gestureHeld = false
        try {
            backEvents.collect { event ->
                val nowMs = event.frameTimeMillis.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
                val clampedP = if (event.progress.isFinite()) event.progress.coerceIn(0f, 1f) else lastProgress
                if (!hadLiveDrag) {
                    hadLiveDrag = true
                    startTouchY = if (event.touchY.isFinite()) event.touchY else Float.NaN
                    dismissKeyboard()
                    homeSettledHidden = false
                    predictiveBackRightEdge = event.swipeEdge == BackEventCompat.EDGE_RIGHT
                    predictiveBackTouchDeltaY = 0f
                    predictiveBackCommitProgress.snapTo(0f)
                    predictiveBackMode = true
                    activeLease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
                    GlassMotion.beginGesture()
                    gestureHeld = true
                } else {
                    val dtMs = (nowMs - lastTimeMs).coerceAtLeast(1L)
                    val instVel = (clampedP - lastProgress) / (dtMs / 1000f)
                    if (instVel.isFinite()) {
                        latestVelocityPerSec = latestVelocityPerSec * 0.45f + instVel * 0.55f
                    }
                }
                lastProgress = clampedP
                lastTimeMs = nowMs
                predictiveBackRightEdge = event.swipeEdge == BackEventCompat.EDGE_RIGHT
                if (startTouchY.isFinite() && event.touchY.isFinite()) {
                    predictiveBackTouchDeltaY = event.touchY - startTouchY
                }
                predictiveBackProgress.snapTo(clampedP)
                chatTransitionProgress.snapTo((1f - clampedP * 0.45f).coerceIn(0.05f, 0.995f))
            }
            // 用户松手确认返回主页
            dismissKeyboard()
            val committingTid = activeThreadId
            if (hadLiveDrag) {
                shellHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                predictiveHandledCommitRef[0] = true
                val releaseVel = MotionPhysics.clampInitialVelocity(latestVelocityPerSec.coerceAtLeast(0.45f), 8f)
                val leaseToClose = activeLease
                activeLease = null
                val heldGlass = gestureHeld
                gestureHeld = false
                committingTid?.let { tid ->
                    threadOriginById[tid]?.let { (ox, oy) ->
                        activeOriginX = ox
                        activeOriginY = oy
                        activeHasCardOrigin = true
                    }
                }
                lastVisitedThreadId = committingTid
                activeThreadId = null
                allowHomeExit = false
                // 在主壳层独立 scope 内完成连续松手退场，防止 enabled=false 取消 PredictiveBackHandler 协程
                predictiveSettleJob = scope.launch {
                    try {
                        predictiveBackCommitProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = 0.92f,
                                stiffness = 460f,
                                visibilityThreshold = 0.004f,
                            ),
                            initialVelocity = releaseVel,
                        )
                        chatTransitionProgress.snapTo(0f)
                        predictiveBackProgress.snapTo(0f)
                        predictiveBackCommitProgress.snapTo(0f)
                        predictiveBackTouchDeltaY = 0f
                        predictiveBackMode = false
                        chatSettledHidden = true
                    } finally {
                        predictiveHandledCommitRef[0] = false
                        if (heldGlass) GlassMotion.endGesture()
                        leaseToClose?.close()
                    }
                }
            } else {
                lastVisitedThreadId = committingTid
                activeThreadId = null
                allowHomeExit = false
            }
        } catch (ce: CancellationException) {
            if (hadLiveDrag && !predictiveHandledCommitRef[0]) {
                val cancelVel = MotionPhysics.clampInitialVelocity(latestVelocityPerSec.coerceAtMost(-0.25f), 8f)
                val leaseToClose = activeLease
                activeLease = null
                val heldGlass = gestureHeld
                gestureHeld = false
                predictiveSettleJob = scope.launch {
                    try {
                        predictiveBackProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = MotionTokens.ColorOsFluidBackSpring,
                            initialVelocity = cancelVel,
                        )
                        predictiveBackTouchDeltaY = 0f
                        predictiveBackCommitProgress.snapTo(0f)
                        predictiveBackMode = false
                        if (activeThreadId != null) {
                            chatTransitionProgress.snapTo(1f)
                            homeSettledHidden = true
                        }
                    } finally {
                        if (heldGlass) GlassMotion.endGesture()
                        leaseToClose?.close()
                    }
                }
            }
            throw ce
        } finally {
            if (gestureHeld) GlassMotion.endGesture()
            activeLease?.close()
        }
    }
    BackHandler(enabled = !drawerState.isOpen && activeThreadId == null && !allowHomeExit) {
        allowHomeExit = true
        Toast.makeText(context, "再滑一次退出 Apsis", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(state.threads, state.archivedThreads, parkedThreadId, activeThreadId, chatSettledHidden) {
        val parked = parkedThreadId ?: return@LaunchedEffect
        if (activeThreadId == parked || !chatSettledHidden) return@LaunchedEffect
        val exists = state.threads.any { it.id == parked } || state.archivedThreads.any { it.id == parked }
        if (!exists && (state.threads.isNotEmpty() || state.archivedThreads.isNotEmpty())) {
            parkedThreadId = null
        }
    }
    LaunchedEffect(activeThreadId) {
        val next = activeThreadId
        val prev = lastRenderedThreadId
        lastRenderedThreadId = next
        if (next != null) {
            // 若用户在中途打断预测性返回提交并点击进入新会话，立即接管过渡状态
            predictiveSettleJob?.cancel()
            predictiveSettleJob = null
            predictiveHandledCommitRef[0] = false
            if (predictiveBackMode) {
                predictiveBackMode = false
                predictiveBackProgress.snapTo(0f)
                predictiveBackCommitProgress.snapTo(0f)
                predictiveBackTouchDeltaY = 0f
            }
        }
        if (next != null && prev != null && next != prev) {
            parkedThreadId = next
            chatSettledHidden = false
            homeSettledHidden = true
            val lease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
            GlassMotion.beginGesture()
            try {
                if (chatTransitionProgress.value < 0.999f) {
                    chatTransitionProgress.snapTo(1f)
                }
                threadSwitchReveal.snapTo(0f)
                threadSwitchReveal.animateTo(1f, animationSpec = MotionTokens.PageDepthSpring)
            } finally {
                GlassMotion.endGesture()
                lease.close()
            }
        } else if (next != null) {
            parkedThreadId = next
            chatSettledHidden = false
            threadSwitchReveal.snapTo(1f)
            if (chatTransitionProgress.value < 0.999f) {
                val lease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
                GlassMotion.beginGesture()
                try {
                    chatTransitionProgress.animateTo(1f, animationSpec = ShellPageSlideFloatSpring)
                } finally {
                    GlassMotion.endGesture()
                    lease.close()
                }
            }
            homeSettledHidden = true
        } else {
            homeSettledHidden = false
            threadSwitchReveal.snapTo(1f)
            if (predictiveHandledCommitRef[0]) {
                return@LaunchedEffect
            }
            prev?.let { tid ->
                val savedOrigin = threadOriginById[tid]
                if (savedOrigin != null) {
                    activeOriginX = savedOrigin.first
                    activeOriginY = savedOrigin.second
                    activeHasCardOrigin = true
                }
            }
            if (chatTransitionProgress.value > 0.001f) {
                val lease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
                GlassMotion.beginGesture()
                try {
                    chatTransitionProgress.animateTo(0f, animationSpec = ShellPageSlideFloatSpring)
                } finally {
                    GlassMotion.endGesture()
                    lease.close()
                }
            }
            chatSettledHidden = true
        }
    }

    val faviconAuth = remember(state.connectionState, state.hostname) {
        store.currentCreds()?.let { ProjectFaviconAuth(baseUrl = it.baseUrl, accessToken = it.accessToken) }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalProjectFaviconAuth provides faviconAuth,
    ) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.28f),
        drawerContent = {
            DrawerRunningAnimationGate(drawerState = drawerState) {
            GeminiFloatingDrawerContent(
                store = store,
                projects = state.projects,
                threads = state.threads,
                archivedThreads = state.archivedThreads,
                collapsedProjects = state.collapsedProjects,
                unseenCompletedThreadIds = state.unseenCompletedThreadIds,
                unsentDraftThreadIds = state.unsentDraftThreadIds,
                rowConfig = ThreadRowDisplayConfig(
                    detailed = DrawerRowDensity.fromKey(state.drawerRowDensity) == DrawerRowDensity.DETAILED,
                    titleMaxLines = state.threadRowTitleMaxLines,
                    visibleSlots = state.threadRowMetaSlots,
                    showElapsedTimer = state.threadRowShowElapsedTimer,
                ),
                activeThreadId = activeThreadId,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                connectionState = state.connectionState,
                hostname = state.hostname,
                latencyMs = state.latencyMs,
                attentionCount = attentionCount,
                onSelectThread = { tid ->
                    dismissKeyboard()
                    pendingInThreadSearch = null
                    activeHasCardOrigin = false
                    activeOriginX = 0.5f
                    activeOriginY = 0.5f
                    activeThreadId = tid
                    lastVisitedThreadId = tid
                    allowHomeExit = false
                    scope.launch { drawerState.close() }
                },
                onSelectThreadWithSearch = { tid, query ->
                    dismissKeyboard()
                    val clean = query.trim()
                    pendingInThreadSearch = if (clean.isNotEmpty()) tid to clean else null
                    activeHasCardOrigin = false
                    activeOriginX = 0.5f
                    activeOriginY = 0.5f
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
                onProjectLongPress = { projectMenuTarget = it },
                onRenameThread = { renamingThread = it },
                onOpenHost = {
                    scope.launch { drawerState.close() }
                    onOpenHost()
                },
                onOpenUsage = {
                    scope.launch { drawerState.close() }
                    onOpenUsage()
                },
                onOpenPullRequests = {
                    scope.launch { drawerState.close() }
                    onOpenPullRequests()
                },
                activityBadgeCount = computeActivityInboxBadgeCount(
                    attentionCount = state.activityAttentionCount,
                    offlineOutboxCount = state.offlineOutboxCount,
                ),
                onOpenActivityInbox = {
                    scope.launch { drawerState.close() }
                    showActivityInboxSheet = true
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
            }
        },
    ) {
        val shellActivePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
        val shellDark = palette.canvas.luminance() < 0.18f
        val shellHomeBgModel = shellActivePack?.pack?.modelFor(
            dev.keycode.app.ui.theme.ThemePackSlot.HOME_BG,
            isDark = shellActivePack.isDark,
        )
        val shellChatBgModel = shellActivePack?.pack?.modelFor(
            dev.keycode.app.ui.theme.ThemePackSlot.CHAT_BG,
            isDark = shellActivePack.isDark,
        )
        val shellHomeDslBg = shellActivePack?.effectiveBackdropFor("home")
        val shellChatDslBg = shellActivePack?.effectiveBackdropFor("chat")
        val shellSameWallpaper = shellActivePack != null &&
            shellHomeBgModel != null &&
            shellHomeBgModel == shellChatBgModel &&
            shellHomeDslBg?.kind == shellChatDslBg?.kind &&
            shellHomeDslBg?.kind != dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP &&
            shellHomeDslBg?.kind != dev.keycode.app.ui.theme.DslBackdropKind.MICRO_DOT &&
            shellHomeDslBg?.kind != dev.keycode.app.ui.theme.DslBackdropKind.BLUEPRINT_GRID &&
            shellHomeDslBg?.kind != dev.keycode.app.ui.theme.DslBackdropKind.SOLID_CANVAS &&
            !(shellHomeDslBg == null && shellActivePack.layoutTokens.useBentoStudio)
        val shellBothPlainNoWallpaper = shellActivePack == null ||
            (shellHomeBgModel == null && shellChatBgModel == null && shellHomeDslBg?.kind == shellChatDslBg?.kind)
        val useSharedShellBackdrop = shellSameWallpaper || shellBothPlainNoWallpaper
        val shellSharedBackdrop = rememberLayerBackdrop {
            drawRect(palette.canvas)
            drawContent()
        }
        val captureSharedShellBackdrop = useSharedShellBackdrop &&
            dev.keycode.app.ui.components.LocalGlassMaterialMode.current !=
            dev.keycode.app.data.GlassMaterialMode.TRANSLUCENT

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.shell),
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // 侧栏拉出期间纯 GPU 景深视差（Draw 阶段读取 drawerState.currentOffset，零 MainShellScreen 重组）
                    val rawOffset = drawerState.currentOffset
                    val span = drawerClosedSpanPxRef[0].coerceAtLeast(1f)
                    val openFraction = if (rawOffset.isNaN()) {
                        if (drawerState.currentValue == DrawerValue.Open) 1f else 0f
                    } else {
                        ((rawOffset + span) / span).coerceIn(0f, 1f)
                    }
                    if (openFraction > 0.002f) {
                        val parallax = MotionPhysics.resolveDrawerParallaxSpec(
                            openFraction = openFraction,
                            viewportWidthPx = size.width,
                        )
                        transformOrigin = TransformOrigin(0.85f, 0.5f)
                        scaleX = parallax.scale
                        scaleY = parallax.scale
                        translationX = parallax.translationX
                        val c = parallax.cornerDp.coerceIn(0, 28)
                        if (c > 0) {
                            shape = transitionCornerShapes[c]
                            clip = true
                        } else {
                            clip = false
                        }
                    } else {
                        clip = false
                    }
                }
                .background(palette.canvas),
        ) {
            // 共享静态底布层：首页与会话共用同一套底布供液态玻璃折射，切页/拖抽屉不重绘离屏缓冲
            if (useSharedShellBackdrop) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (captureSharedShellBackdrop) Modifier.layerBackdrop(shellSharedBackdrop) else Modifier)
                        .then(
                            when {
                                shellHomeDslBg != null && !shellSameWallpaper -> Modifier.dslBackdropCanvas(
                                    spec = shellHomeDslBg,
                                    palette = palette,
                                    isDark = shellDark,
                                )
                                shellActivePack?.layoutTokens?.useBentoStudio == true && !shellSameWallpaper -> Modifier.bentoMicroDotCanvas(
                                    canvasColor = palette.canvas,
                                    dotColor = palette.mutedText.copy(alpha = if (shellDark) 0.14f else 0.12f),
                                )
                                shellSameWallpaper -> Modifier
                                else -> Modifier.luminousAmbientCanvas(palette = palette, dark = shellDark)
                            },
                        ),
                ) {
                    if (shellSameWallpaper) {
                        dev.keycode.app.ui.components.ThemePackWallpaperLayer(
                            slot = dev.keycode.app.ui.theme.ThemePackSlot.HOME_BG,
                            applyScrim = shellHomeDslBg?.kind != dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER,
                        )
                    }
                }
            }

            val parentAnimationsActive = LocalRunningAnimationsActive.current
            CompositionLocalProvider(
                LocalLiquidBackdrop provides if (captureSharedShellBackdrop) shellSharedBackdrop else LocalLiquidBackdrop.current,
            ) {
                // Layer 0：主页常驻并由 GPU GraphicsLayer 驱动进出（含预测性返回景深浮现与卡片原点景深），
                // 被动监听首次触点锚定点击卡片位置（零额外回调/零重组），隐藏态跳过放置与呼吸动画
                CompositionLocalProvider(
                    LocalRunningAnimationsActive provides (parentAnimationsActive && !homeSettledHidden),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    val w = size.width.coerceAtLeast(1).toFloat()
                                    val h = size.height.coerceAtLeast(1).toFloat()
                                    lastHomeTouchOrigin[0] = (down.position.x / w).coerceIn(0.15f, 0.85f)
                                    lastHomeTouchOrigin[1] = (down.position.y / h).coerceIn(0.14f, 0.86f)
                                }
                            }
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) {
                                    val inPredictive = predictiveBackMode
                                    val p = chatTransitionProgress.value.coerceIn(0f, 1f)
                                    if (inPredictive || p < 0.999f) {
                                        placeable.placeWithLayer(0, 0) {
                                            if (inPredictive) {
                                                val spec = MotionPhysics.resolvePredictiveBackLayerSpec(
                                                    backProgress = predictiveBackProgress.value,
                                                    commitProgress = predictiveBackCommitProgress.value,
                                                    isRightEdge = predictiveBackRightEdge,
                                                    touchDeltaYPx = predictiveBackTouchDeltaY,
                                                    viewportWidthPx = size.width,
                                                    maxVerticalDriftPx = maxPredictiveDriftYPx,
                                                    originYFraction = activeOriginY,
                                                )
                                                transformOrigin = TransformOrigin.Center
                                                scaleX = spec.homeScale
                                                scaleY = spec.homeScale
                                                translationX = spec.homeTranslationX
                                                alpha = spec.homeAlpha
                                            } else if (p > 0.001f) {
                                                val spec = MotionPhysics.resolveShellOriginLayerSpec(
                                                    chatProgress = p,
                                                    hasCardOrigin = activeHasCardOrigin,
                                                    originYFraction = activeOriginY,
                                                    viewportWidthPx = size.width,
                                                    maxOriginShiftYPx = maxOriginShiftYPx,
                                                    useSharedShellBackdrop = useSharedShellBackdrop,
                                                )
                                                transformOrigin = if (activeHasCardOrigin) {
                                                    TransformOrigin(activeOriginX, activeOriginY)
                                                } else {
                                                    TransformOrigin.Center
                                                }
                                                scaleX = spec.homeScale
                                                scaleY = spec.homeScale
                                                translationX = spec.homeTranslationX
                                                alpha = spec.homeAlpha
                                            }
                                        }
                                    }
                                }
                            }
                            .drawWithContent {
                                drawContent()
                                val scrimAlpha = if (predictiveBackMode) {
                                    MotionPhysics.resolvePredictiveBackLayerSpec(
                                        backProgress = predictiveBackProgress.value,
                                        commitProgress = predictiveBackCommitProgress.value,
                                        isRightEdge = predictiveBackRightEdge,
                                        touchDeltaYPx = predictiveBackTouchDeltaY,
                                        viewportWidthPx = size.width,
                                        maxVerticalDriftPx = maxPredictiveDriftYPx,
                                        originYFraction = activeOriginY,
                                    ).homeScrimAlpha
                                } else {
                                    val p = chatTransitionProgress.value.coerceIn(0f, 1f)
                                    if (p in 0.001f..0.999f) {
                                        MotionPhysics.resolveShellOriginLayerSpec(
                                            chatProgress = p,
                                            hasCardOrigin = activeHasCardOrigin,
                                            originYFraction = activeOriginY,
                                            viewportWidthPx = size.width,
                                            maxOriginShiftYPx = maxOriginShiftYPx,
                                            useSharedShellBackdrop = useSharedShellBackdrop,
                                        ).homeScrimAlpha
                                    } else {
                                        0f
                                    }
                                }
                                if (scrimAlpha > 0.002f) {
                                    drawRect(color = Color.Black.copy(alpha = scrimAlpha))
                                }
                            },
                    ) {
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
                                val ox = lastHomeTouchOrigin[0]
                                val oy = lastHomeTouchOrigin[1]
                                threadOriginById[tid] = ox to oy
                                activeOriginX = ox
                                activeOriginY = oy
                                activeHasCardOrigin = true
                                activeThreadId = tid
                                lastVisitedThreadId = tid
                                allowHomeExit = false
                            },
                            onCreatedAndSent = { tid ->
                                val ox = lastHomeTouchOrigin[0]
                                val oy = lastHomeTouchOrigin[1]
                                threadOriginById[tid] = ox to oy
                                activeOriginX = ox
                                activeOriginY = oy
                                activeHasCardOrigin = true
                                activeThreadId = tid
                                lastVisitedThreadId = tid
                                allowHomeExit = false
                            },
                            onOpenScheduledTasks = { showScheduledTasksSheet = true },
                            onOpenCapabilities = { showAgyCapabilitiesSheet = true },
                            onOpenAppearance = { onOpenSettingsSubPage("appearance") },
                            onOpenBrowser = onOpenBrowser,
                            onOpenExternalSessions = { showExternalSessionsSheet = true },
                            useSharedShellBackdrop = useSharedShellBackdrop,
                            isActiveInShell = !homeSettledHidden,
                        )
                        if (voiceCallUiState.isLive && voiceCallUiState.activeThreadId != null) {
                            dev.keycode.app.ui.components.HubVoiceCallMiniPill(
                                uiState = voiceCallUiState,
                                onExpand = {
                                    val targetTid = voiceCallUiState.activeThreadId
                                    if (targetTid != null) {
                                        activeThreadId = targetTid
                                        lastVisitedThreadId = targetTid
                                        allowHomeExit = false
                                    }
                                },
                                onToggleMute = { store.voiceCallController.toggleMute() },
                                onHangup = { store.voiceCallController.stopCall(keepTranscript = true) },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 128.dp, start = 16.dp, end = 16.dp),
                            )
                        }
                    }
                }

                // Layer 1：最近会话温驻，退场后不放置（零 GPU 绘制/触控拦截/状态订阅/动画），再次进入秒开零冷创建
                val mountedChatTid = activeThreadId ?: parkedThreadId
                if (mountedChatTid != null) {
                    CompositionLocalProvider(
                        LocalRunningAnimationsActive provides (parentAnimationsActive && (activeThreadId != null || !chatSettledHidden)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) {
                                        val inPredictive = predictiveBackMode
                                        val commitP = predictiveBackCommitProgress.value.coerceIn(0f, 1f)
                                        val p = chatTransitionProgress.value.coerceIn(0f, 1f)
                                        val shouldPlace = if (inPredictive) commitP < 0.995f else p > 0.001f
                                        if (shouldPlace) {
                                            placeable.placeWithLayer(0, 0) {
                                                val sw = threadSwitchReveal.value.coerceIn(0f, 1f)
                                                if (inPredictive) {
                                                    val spec = MotionPhysics.resolvePredictiveBackLayerSpec(
                                                        backProgress = predictiveBackProgress.value,
                                                        commitProgress = commitP,
                                                        isRightEdge = predictiveBackRightEdge,
                                                        touchDeltaYPx = predictiveBackTouchDeltaY,
                                                        viewportWidthPx = size.width,
                                                        maxVerticalDriftPx = maxPredictiveDriftYPx,
                                                        originYFraction = activeOriginY,
                                                    )
                                                    transformOrigin = TransformOrigin.Center
                                                    scaleX = spec.chatScale
                                                    scaleY = spec.chatScale
                                                    translationX = spec.chatTranslationX
                                                    translationY = spec.chatTranslationY
                                                    alpha = spec.chatAlpha
                                                    val corner = spec.chatCornerDp.coerceIn(0, 28)
                                                    if (corner > 0) {
                                                        shape = transitionCornerShapes[corner]
                                                        clip = true
                                                        shadowElevation = 14.dp.toPx() * (corner / 28f)
                                                    } else {
                                                        clip = false
                                                        shadowElevation = 0f
                                                    }
                                                } else if (p < 0.999f) {
                                                    val spec = MotionPhysics.resolveShellOriginLayerSpec(
                                                        chatProgress = p,
                                                        hasCardOrigin = activeHasCardOrigin,
                                                        originYFraction = activeOriginY,
                                                        viewportWidthPx = size.width,
                                                        maxOriginShiftYPx = maxOriginShiftYPx,
                                                        useSharedShellBackdrop = useSharedShellBackdrop,
                                                    )
                                                    transformOrigin = if (activeHasCardOrigin) {
                                                        TransformOrigin(activeOriginX, activeOriginY)
                                                    } else {
                                                        TransformOrigin.Center
                                                    }
                                                    scaleX = spec.chatScale
                                                    scaleY = spec.chatScale
                                                    translationX = spec.chatTranslationX
                                                    translationY = spec.chatTranslationY
                                                    alpha = spec.chatAlpha
                                                    val corner = spec.chatCornerDp.coerceIn(0, 28)
                                                    if (corner > 0) {
                                                        shape = transitionCornerShapes[corner]
                                                        clip = true
                                                        shadowElevation = 10.dp.toPx() * (corner / 24f).coerceIn(0f, 1f)
                                                    } else {
                                                        clip = false
                                                        shadowElevation = 0f
                                                    }
                                                } else if (sw < 0.999f) {
                                                    clip = false
                                                    shadowElevation = 0f
                                                    transformOrigin = TransformOrigin.Center
                                                    alpha = 0.65f + 0.35f * sw
                                                    translationY = (1f - sw) * 8.dp.toPx()
                                                    val s = 0.992f + 0.008f * sw
                                                    scaleX = s
                                                    scaleY = s
                                                } else {
                                                    clip = false
                                                    shadowElevation = 0f
                                                }
                                            }
                                        }
                                    }
                                }
                                .drawBehind {
                                    // 仅在预测性返回剥离或卡片原点绽放瞬间铺设实底，杜绝共享底布下主页文字穿透前景卡片，稳态零开销
                                    if (useSharedShellBackdrop) {
                                        val fillAlpha = when {
                                            predictiveBackMode -> (predictiveBackProgress.value * 7f).coerceIn(0f, 1f)
                                            activeHasCardOrigin -> {
                                                val p = chatTransitionProgress.value.coerceIn(0f, 1f)
                                                if (p in 0.005f..0.992f) (1f - ((p - 0.78f).coerceAtLeast(0f) / 0.22f)).coerceIn(0f, 1f) else 0f
                                            }
                                            else -> 0f
                                        }
                                        if (fillAlpha > 0.005f) {
                                            drawRect(color = palette.canvas.copy(alpha = fillAlpha))
                                        }
                                    }
                                }
                                .drawWithContent {
                                    drawContent()
                                    val cornerDp = when {
                                        predictiveBackMode -> MotionPhysics.resolvePredictiveBackLayerSpec(
                                            backProgress = predictiveBackProgress.value,
                                            commitProgress = predictiveBackCommitProgress.value,
                                            isRightEdge = predictiveBackRightEdge,
                                            touchDeltaYPx = predictiveBackTouchDeltaY,
                                            viewportWidthPx = size.width,
                                            maxVerticalDriftPx = maxPredictiveDriftYPx,
                                            originYFraction = activeOriginY,
                                        ).chatCornerDp
                                        activeHasCardOrigin -> {
                                            val p = chatTransitionProgress.value.coerceIn(0f, 1f)
                                            if (p in 0.005f..0.992f) {
                                                MotionPhysics.resolveShellOriginLayerSpec(
                                                    chatProgress = p,
                                                    hasCardOrigin = true,
                                                    originYFraction = activeOriginY,
                                                    viewportWidthPx = size.width,
                                                    maxOriginShiftYPx = maxOriginShiftYPx,
                                                    useSharedShellBackdrop = useSharedShellBackdrop,
                                                ).chatCornerDp
                                            } else {
                                                0
                                            }
                                        }
                                        else -> 0
                                    }
                                    if (cornerDp > 0) {
                                        val r = cornerDp.dp.toPx()
                                        val edgeAlpha = (cornerDp / 28f).coerceIn(0f, 1f) * if (shellDark) 0.50f else 0.36f
                                        drawRoundRect(
                                            color = palette.border.copy(alpha = edgeAlpha),
                                            cornerRadius = CornerRadius(r, r),
                                            style = Stroke(width = 0.85.dp.toPx()),
                                        )
                                    }
                                },
                        ) {
                            ChatScreen(
                                store = store,
                                threadId = mountedChatTid,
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
                                initialSearchQuery = pendingInThreadSearch?.takeIf { it.first == mountedChatTid }?.second,
                                onInitialSearchConsumed = {
                                    if (pendingInThreadSearch?.first == mountedChatTid) {
                                        pendingInThreadSearch = null
                                    }
                                },
                                useSharedShellBackdrop = useSharedShellBackdrop,
                                isActiveInShell = activeThreadId != null,
                            )
                        }
                    }
                }

                // Milestone 3: 跨宿主机悬浮入网审批通知卡片（覆盖 Home 与 Chat 顶层，自动避让状态栏）
                if (state.pendingJoinRequests.isNotEmpty()) {
                    dev.keycode.app.ui.components.DeviceJoinApprovalOverlay(
                        requests = state.pendingJoinRequests,
                        store = store,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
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
            onCreated = { created ->
                showNewThreadSheet = false
                store.upsertThreadLocally(created)
                val createdPid = created.projectId
                if (createdPid != null && createdPid in state.collapsedProjects) {
                    scope.launch {
                        store.prefs.setCollapsedProjects(state.collapsedProjects - createdPid)
                    }
                }
                activeThreadId = created.id
                lastVisitedThreadId = created.id
                allowHomeExit = false
                scope.launch { drawerState.close() }
            },
        )
    }
    } // end LocalProjectFaviconAuth CompositionLocalProvider

    if (showAddProjectSheet) {
        AddProjectSheet(
            store = store,
            initialPath = state.homeDir,
            onDismiss = { showAddProjectSheet = false },
            onAdded = { added ->
                showAddProjectSheet = false
                store.upsertProjectLocally(added)
                scope.launch { runCatching { store.refreshBootstrap() } }
                Toast.makeText(context, "已添加项目：${added.name}", Toast.LENGTH_SHORT).show()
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

    if (showActivityInboxSheet) {
        val fullState by store.state.collectAsState()
        dev.keycode.app.ui.components.ActivityInboxSheet(
            feed = fullState.activityFeed,
            loading = fullState.activityLoading,
            offlineOutbox = fullState.offlineOutbox,
            onRefresh = { store.refreshActivity() },
            onOpenThread = { tid ->
                showActivityInboxSheet = false
                activeThreadId = tid
                lastVisitedThreadId = tid
                allowHomeExit = false
            },
            onRetryOutbox = { store.drainOfflineOutbox() },
            onClearOutbox = { store.clearOfflineOutbox() },
            onDismiss = { showActivityInboxSheet = false },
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

    projectMenuTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { projectMenuTarget = null },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = target.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = target.rootPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProjectMenuActionRow(
                        label = "查看该项目 PR",
                        icon = Icons.Rounded.Merge,
                        tint = palette.foreground,
                        onClick = {
                            projectMenuTarget = null
                            scope.launch { drawerState.close() }
                            onOpenProjectVcs("pulls", target.id)
                        },
                    )
                    ProjectMenuActionRow(
                        label = "查看该项目 Issues",
                        icon = Icons.Rounded.Forum,
                        tint = palette.foreground,
                        onClick = {
                            projectMenuTarget = null
                            scope.launch { drawerState.close() }
                            onOpenProjectVcs("issues", target.id)
                        },
                    )
                    ProjectMenuActionRow(
                        label = "重命名项目",
                        icon = Icons.Rounded.Edit,
                        tint = palette.foreground,
                        onClick = {
                            projectMenuTarget = null
                            renamingProject = target
                        },
                    )
                    ProjectMenuActionRow(
                        label = "移出项目列表",
                        icon = Icons.Rounded.DeleteOutline,
                        tint = palette.danger,
                        onClick = {
                            projectMenuTarget = null
                            removingProject = target
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { projectMenuTarget = null }) { Text("关闭") }
            },
        )
    }

    renamingProject?.let { target ->
        var nextName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { if (!projectMutating) renamingProject = null },
            title = { Text("重命名项目") },
            text = {
                OutlinedTextField(
                    value = nextName,
                    onValueChange = { nextName = it },
                    singleLine = true,
                    enabled = !projectMutating,
                    label = { Text("项目名称") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = !projectMutating && nextName.isNotBlank(),
                    onClick = {
                        val trimmed = nextName.trim()
                        scope.launch {
                            projectMutating = true
                            val creds = store.currentCreds()
                            if (creds != null) {
                                runCatching { store.api.updateProject(creds, target.id, trimmed) }
                                    .onSuccess {
                                        renamingProject = null
                                        store.refreshBootstrap()
                                        Toast.makeText(context, "已重命名项目：$trimmed", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure {
                                        Toast.makeText(context, it.message ?: "重命名项目失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                            projectMutating = false
                        }
                    },
                ) {
                    if (projectMutating) {
                        CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !projectMutating,
                    onClick = { renamingProject = null },
                ) { Text("取消") }
            },
        )
    }

    removingProject?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!projectMutating) removingProject = null },
            title = { Text("移出项目列表") },
            text = {
                Text(
                    text = "仅从 Apsis 项目列表移除「${target.name}」，不会删除宿主机本地目录（${target.rootPath}）与代码文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    enabled = !projectMutating,
                    onClick = {
                        scope.launch {
                            projectMutating = true
                            val creds = store.currentCreds()
                            if (creds != null) {
                                runCatching { store.api.deleteProject(creds, target.id) }
                                    .onSuccess {
                                        removingProject = null
                                        store.refreshBootstrap()
                                        Toast.makeText(context, "已移出项目：${target.name}", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure {
                                        Toast.makeText(context, it.message ?: "移出项目失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                            projectMutating = false
                        }
                    },
                ) {
                    if (projectMutating) {
                        CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("确认移出")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !projectMutating,
                    onClick = { removingProject = null },
                ) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ProjectMenuActionRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.well.copy(alpha = 0.72f))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = tint,
        )
    }
}

internal fun formatDrawerRelativeTime(iso: String): String {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GeminiFloatingDrawerContent(
    store: KeyCodeStore,
    projects: List<ProjectRecord>,
    threads: List<ThreadSummary>,
    archivedThreads: List<ThreadSummary>,
    collapsedProjects: Set<String>,
    unseenCompletedThreadIds: Set<String>,
    unsentDraftThreadIds: Set<String>,
    rowConfig: ThreadRowDisplayConfig = ThreadRowDisplayConfig(),
    activeThreadId: String?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    connectionState: ConnectionState,
    hostname: String,
    latencyMs: Long?,
    attentionCount: Int,
    onSelectThread: (String) -> Unit,
    onSelectThreadWithSearch: (String, String) -> Unit = { tid, _ -> onSelectThread(tid) },
    onStartNewChat: () -> Unit,
    onNewThreadInProject: (String?) -> Unit,
    onAddProject: () -> Unit,
    onProjectLongPress: (ProjectRecord) -> Unit = {},
    onRenameThread: (ThreadSummary) -> Unit,
    onOpenHost: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenPullRequests: () -> Unit = {},
    activityBadgeCount: Int = 0,
    onOpenActivityInbox: () -> Unit = {},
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
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var snoozedExpanded by rememberSaveable { mutableStateOf(false) }
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }
    var activeInboxFilterKey by rememberSaveable { mutableStateOf(DrawerInboxFilter.ALL.key) }
    var showRowEditorSheet by remember { mutableStateOf(false) }
    var snoozingThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var pendingDeleteWorktreeThread by remember { mutableStateOf<ThreadSummary?>(null) }
    var deletingWorktreeThread by remember { mutableStateOf(false) }
    var drawerGlobalHits by remember { mutableStateOf<List<dev.keycode.app.data.GlobalSearchHit>>(emptyList()) }
    var drawerGlobalLoading by remember { mutableStateOf(false) }
    var importingDrawerHubId by remember { mutableStateOf<String?>(null) }
    var hubAccountsState by remember { mutableStateOf<dev.keycode.app.data.HubAccountsStateResponse?>(null) }
    var showHubAccountSheet by remember { mutableStateOf(false) }

    LaunchedEffect(connectionState) {
        if (connectionState == ConnectionState.CONNECTED) {
            val creds = store.currentCreds() ?: return@LaunchedEffect
            val loaded = runCatching { store.api.fetchHubAccounts(creds) }.getOrNull()
            if (loaded != null) {
                hubAccountsState = loaded
            }
        }
    }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            drawerGlobalHits = emptyList()
            drawerGlobalLoading = false
            return@LaunchedEffect
        }
        drawerGlobalLoading = true
        kotlinx.coroutines.delay(260)
        val creds = store.currentCreds()
        if (creds == null) {
            drawerGlobalHits = emptyList()
            drawerGlobalLoading = false
            return@LaunchedEffect
        }
        val res = runCatching { store.api.globalSearch(creds, q, 20) }.getOrNull()
        drawerGlobalHits = res?.hits.orEmpty()
        drawerGlobalLoading = false
    }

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

    val hasAnySnoozed = remember(threads) { threads.any { !it.snoozedUntil.isNullOrBlank() } }
    var snoozeNowMs by remember(hasAnySnoozed) { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hasAnySnoozed) {
        if (!hasAnySnoozed) return@LaunchedEffect
        while (true) {
            snoozeNowMs = System.currentTimeMillis()
            kotlinx.coroutines.delay(30_000L)
        }
    }
    val snoozedThreads = remember(threads, snoozeNowMs) {
        threads.filter { isThreadSnoozed(it, snoozeNowMs) }
            .sortedBy { it.snoozedUntil.orEmpty() }
    }
    val unsnoozedThreads = remember(threads, snoozeNowMs) {
        threads.filter { !isThreadSnoozed(it, snoozeNowMs) }
    }
    val unsnoozeThread: (ThreadSummary) -> Unit = { target ->
        scope.launch {
            val creds = store.currentCreds() ?: return@launch
            runCatching { store.api.patchThread(creds, target.id, clearSnooze = true) }
                .onSuccess {
                    store.refreshBootstrap()
                    Toast.makeText(context, "已唤醒会话", Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(context, it.message ?: "取消稍后提醒失败", Toast.LENGTH_SHORT).show() }
        }
    }

    val inboxFilter = DrawerInboxFilter.fromKey(activeInboxFilterKey)
    val inboxCounts = remember(unsnoozedThreads, unseenCompletedThreadIds) {
        computeDrawerInboxFilterCounts(unsnoozedThreads, unseenCompletedThreadIds)
    }
    val filteredThreads = remember(threads, unsnoozedThreads, searchQuery, inboxFilter, unseenCompletedThreadIds) {
        val q = searchQuery.trim().lowercase()
        val basePool = if (q.isEmpty()) unsnoozedThreads else threads
        val byStatus = filterDrawerInboxThreads(basePool, inboxFilter, unseenCompletedThreadIds)
        val list = if (q.isEmpty()) byStatus else byStatus.filter {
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
                it.modelId.orEmpty().lowercase().contains(q) ||
                it.branch.orEmpty().lowercase().contains(q)
        }
    }
    val trimmedSearchQuery = searchQuery.trim()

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

    val drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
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
    val isDetailedDrawerRows = rowConfig.detailed
    val useCardedDrawerThreads = isBentoDrawer || drawerDsl?.threadsStyle == dev.keycode.app.ui.theme.DslDrawerThreadsStyle.CARDED
    val useGridDrawerDock = isBentoDrawer || drawerDsl?.dockStyle == dev.keycode.app.ui.theme.DslDrawerDockStyle.GRID_3X2
    val showDrawerWallpaper = hasDrawerPackWallpaper && when {
        drawerDslBackdrop != null -> drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FULL_WALLPAPER ||
            drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER ||
            drawerDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP
        else -> !isBentoDrawer
    }
    val isSoftDrawerSurface = !isBentoDrawer && (
        showDrawerWallpaper ||
            activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT ||
            activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.TONAL_FLAT ||
            activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS
        )
    val drawerCardCorner = (drawerTokens?.drawerCardCornerDp ?: 12).dp
    val drawerRowCorner = if (useCardedDrawerThreads) drawerCardCorner else 10.dp
    val drawerCardShape = RoundedCornerShape(drawerCardCorner)
    val drawerIslandShape = RoundedCornerShape(20.dp)
    val drawerIslandAlpha = ((activeDrawerPack?.effectiveCardAlpha ?: 0.90f) * 0.94f).coerceIn(0.76f, 0.96f)
    val drawerSurface = palette.shell

    Surface(
        shape = drawerShape,
        color = drawerSurface,
        contentColor = palette.foreground,
        shadowElevation = 4.dp,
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
                        color = palette.hairline,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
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
                DrawerHeaderBar(
                    isBentoDrawer = isBentoDrawer,
                    drawerDsl = drawerDsl,
                    activeDrawerPack = activeDrawerPack,
                    isSplitOrbitDrawer = isSplitOrbitDrawer,
                    drawerIslandShape = drawerIslandShape,
                    drawerIslandAlpha = drawerIslandAlpha,
                    dark = dark,
                    searchVisible = searchExpanded || searchQuery.isNotEmpty(),
                    detailedRows = isDetailedDrawerRows,
                    onToggleRowDensity = {
                        val next = if (isDetailedDrawerRows) "compact" else "detailed"
                        scope.launch { store.prefs.setDrawerRowDensity(next) }
                    },
                    onOpenRowEditor = { showRowEditorSheet = true },
                    onToggleSearch = {
                        if (searchExpanded || searchQuery.isNotEmpty()) {
                            searchExpanded = false
                            if (searchQuery.isNotEmpty()) onSearchChange("")
                        } else {
                            searchExpanded = true
                        }
                    },
                    onAddProject = onAddProject,
                    onStartNewChat = onStartNewChat,
                )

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
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                if (isZenDrawer) {
                    EditorialHairline()
                }
                DrawerSearchAndAttentionHeader(
                    searchVisible = isBentoDrawer || (drawerDsl?.bannerEnabled == true) || searchExpanded || searchQuery.isNotEmpty(),
                    searchQuery = searchQuery,
                    onSearchChange = onSearchChange,
                    onCloseSearch = {
                        searchExpanded = false
                        onSearchChange("")
                    },
                    searchFocused = searchFocused,
                    onSearchFocusChange = { searchFocused = it },
                    drawerCardShape = drawerCardShape,
                    dark = dark,
                    attentionCount = attentionCount,
                    threads = threads,
                    onSelectThread = onSelectThread,
                )

                // P1-1 多并行收件箱状态筛选胶囊（全部 / 待处理 / 运行中）
                if (threads.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 1.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val chipSpecs = listOf(
                            Triple(DrawerInboxFilter.ALL, inboxCounts.all, false),
                            Triple(DrawerInboxFilter.ATTENTION, inboxCounts.attention, true),
                            Triple(DrawerInboxFilter.RUNNING, inboxCounts.running, true),
                        )
                        chipSpecs.forEach { (filterItem, count, showCountBadge) ->
                            val active = inboxFilter == filterItem
                            val accentTone = when (filterItem) {
                                DrawerInboxFilter.ATTENTION -> if (count > 0) palette.warning else palette.accent
                                else -> palette.accent
                            }
                            Row(
                                modifier = Modifier
                                    .springPress(0.95f)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            active -> accentTone.copy(alpha = if (dark) 0.22f else 0.14f)
                                            showDrawerWallpaper -> palette.card.copy(alpha = if (dark) 0.48f else 0.72f)
                                            else -> palette.well
                                        },
                                    )
                                    .border(
                                        width = 0.7.dp,
                                        color = if (active) accentTone.copy(alpha = 0.55f) else palette.hairline.copy(alpha = 0.55f),
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeInboxFilterKey = filterItem.key
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = filterItem.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (active) accentTone else palette.secondaryText,
                                    maxLines = 1,
                                )
                                if (showCountBadge && count > 0) {
                                    Text(
                                        text = "$count",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (active) accentTone else palette.mutedText,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Wave P2-B: 跨项目 PR 收件箱轻入口胶囊（保留清爽单手抽屉与现有 Dock）
                        val openPrBadgeCount = remember(threads) {
                            threads.mapNotNull { it.prBadge?.takeIf { b -> b.state.equals("OPEN", ignoreCase = true) }?.number }.distinct().size
                        }
                        Row(
                            modifier = Modifier
                                .springPress(0.95f)
                                .clip(CircleShape)
                                .background(
                                    if (showDrawerWallpaper) palette.card.copy(alpha = if (dark) 0.48f else 0.72f) else palette.well,
                                )
                                .border(
                                    width = 0.7.dp,
                                    color = palette.hairline.copy(alpha = 0.55f),
                                    shape = CircleShape,
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenPullRequests()
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Merge,
                                contentDescription = "跨项目 PR 收件箱",
                                tint = palette.accent,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "PR·Issue",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.secondaryText,
                                maxLines = 1,
                            )
                            if (openPrBadgeCount > 0) {
                                Text(
                                    text = "$openPrBadgeCount",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = palette.accent,
                                    maxLines = 1,
                                )
                            }
                        }

                        // Wave P5-3: 全局活动中心（待审批 / 告警 / 运行中 / 排队 / 离线待发箱）轻入口胶囊
                        Row(
                            modifier = Modifier
                                .springPress(0.95f)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        activityBadgeCount > 0 -> palette.warning.copy(alpha = if (dark) 0.20f else 0.14f)
                                        showDrawerWallpaper -> palette.card.copy(alpha = if (dark) 0.48f else 0.72f)
                                        else -> palette.well
                                    },
                                )
                                .border(
                                    width = 0.7.dp,
                                    color = if (activityBadgeCount > 0) palette.warning.copy(alpha = 0.55f) else palette.hairline.copy(alpha = 0.55f),
                                    shape = CircleShape,
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenActivityInbox()
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = "全局活动中心",
                                tint = if (activityBadgeCount > 0) palette.warning else palette.secondaryText,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "活动",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (activityBadgeCount > 0) palette.warning else palette.secondaryText,
                                maxLines = 1,
                            )
                            if (activityBadgeCount > 0) {
                                Text(
                                    text = "$activityBadgeCount",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = palette.warning,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // 按项目树状分组的会话列表
                val railColor = if (showDrawerWallpaper) palette.hairline.copy(alpha = 0.55f) else palette.hairline
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    orderedProjects.forEach { proj ->
                        val projThreads = threadsByProject[proj.id].orEmpty()
                        val hasThreads = projThreads.isNotEmpty()
                        if (inboxFilter != DrawerInboxFilter.ALL && !hasThreads) {
                            return@forEach
                        }
                        if (trimmedSearchQuery.isNotEmpty() && !hasThreads && !proj.name.contains(trimmedSearchQuery, ignoreCase = true)) {
                            return@forEach
                        }
                        val hasRunningOrWaiting = projThreads.any { it.status == "running" || it.status == "waiting" }
                        val isCollapsed = (proj.id in collapsedProjects && searchQuery.isBlank() && inboxFilter == DrawerInboxFilter.ALL) || !hasThreads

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
                                        .combinedClickable(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                if (hasThreads) {
                                                    scope.launch {
                                                        val next = if (proj.id in collapsedProjects) collapsedProjects - proj.id else collapsedProjects + proj.id
                                                        store.prefs.setCollapsedProjects(next)
                                                    }
                                                } else {
                                                    onNewThreadInProject(proj.id)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onProjectLongPress(proj)
                                            },
                                        )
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
                                                .size(14.dp)
                                                .graphicsLayer { rotationZ = chevronRotState.value },
                                        )
                                        ProjectAvatarBadge(
                                            name = proj.name,
                                            rootPath = proj.rootPath,
                                            size = 18.dp,
                                            emphasize = hasRunningOrWaiting,
                                            projectId = proj.id,
                                            hasFavicon = proj.hasFavicon,
                                        )
                                        Text(
                                            text = proj.name,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (hasThreads) FontWeight.SemiBold else FontWeight.Medium,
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
                                                    fontSize = 11.sp,
                                                    fontFeatureSettings = "tnum",
                                                    fontWeight = FontWeight.Normal,
                                                ),
                                                color = palette.mutedText.copy(alpha = 0.68f),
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
                                                val x = if (useCardedDrawerThreads) 7.dp.toPx() else 10.dp.toPx()
                                                drawLine(
                                                    color = railColor,
                                                    start = Offset(x, 2.dp.toPx()),
                                                    end = Offset(x, (size.height - 6.dp.toPx()).coerceAtLeast(2.dp.toPx())),
                                                    strokeWidth = 0.75.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                )
                                            }
                                            .padding(start = if (useCardedDrawerThreads) 16.dp else 18.dp, top = if (useCardedDrawerThreads) 3.dp else 1.dp, bottom = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (useCardedDrawerThreads) 5.dp else 2.dp),
                                    ) {
                                        projThreads.forEach { thread ->
                                            DrawerThreadRow(
                                                thread = thread,
                                                selected = thread.id == activeThreadId,
                                                hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                                                hasUnsentDraft = thread.id in unsentDraftThreadIds,
                                                isBentoStyle = useCardedDrawerThreads,
                                                softCardSurface = isSoftDrawerSurface,
                                                hasWallpaperBackdrop = showDrawerWallpaper,
                                                cornerDp = drawerRowCorner,
                                                rowConfig = rowConfig,
                                                highlight = trimmedSearchQuery,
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
                                                onSnooze = { snoozingThread = thread },
                                                onUnsnooze = if (isThreadSnoozed(thread, snoozeNowMs)) ({ unsnoozeThread(thread) }) else null,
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
                                    .padding(bottom = if (useCardedDrawerThreads) 3.dp else 0.dp),
                            ) {
                                DrawerThreadRow(
                                    thread = thread,
                                    selected = thread.id == activeThreadId,
                                    hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                                    hasUnsentDraft = thread.id in unsentDraftThreadIds,
                                    isBentoStyle = useCardedDrawerThreads,
                                    softCardSurface = isSoftDrawerSurface,
                                    hasWallpaperBackdrop = showDrawerWallpaper,
                                    cornerDp = drawerRowCorner,
                                    rowConfig = rowConfig,
                                    highlight = trimmedSearchQuery,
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
                                    onSnooze = { snoozingThread = thread },
                                    onUnsnooze = if (isThreadSnoozed(thread, snoozeNowMs)) ({ unsnoozeThread(thread) }) else null,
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

                    // 可折叠「稍后提醒」收件箱区（P1-4：暂离主列表，展示唤醒倒计时并支持随时恢复）
                    if (snoozedThreads.isNotEmpty() && inboxFilter == DrawerInboxFilter.ALL && trimmedSearchQuery.isEmpty()) {
                        item(key = "snoozed_section", contentType = "snoozed_section") {
                            val snoozeRotState = animateFloatAsState(
                                targetValue = if (snoozedExpanded) 90f else 0f,
                                animationSpec = MotionTokens.MicroSpring,
                                label = "snoozed-chevron",
                            )
                            Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            snoozedExpanded = !snoozedExpanded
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
                                            .graphicsLayer { rotationZ = snoozeRotState.value },
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = "稍后提醒 (${snoozedThreads.size})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.secondaryText,
                                    )
                                }
                                AnimatedVisibility(
                                    visible = snoozedExpanded,
                                    enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(tween(180)),
                                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(tween(140)),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(start = if (useCardedDrawerThreads) 8.dp else 10.dp, top = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (useCardedDrawerThreads) 5.dp else 2.dp),
                                    ) {
                                        snoozedThreads.forEach { thread ->
                                            DrawerThreadRow(
                                                thread = thread,
                                                selected = thread.id == activeThreadId,
                                                hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                                                hasUnsentDraft = thread.id in unsentDraftThreadIds,
                                                isBentoStyle = useCardedDrawerThreads,
                                                softCardSurface = isSoftDrawerSurface,
                                                hasWallpaperBackdrop = showDrawerWallpaper,
                                                cornerDp = drawerRowCorner,
                                                rowConfig = rowConfig,
                                                snoozeRemainingLabel = formatSnoozeRemaining(thread.snoozedUntil, snoozeNowMs),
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
                                                onSnooze = { snoozingThread = thread },
                                                onUnsnooze = { unsnoozeThread(thread) },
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
                            }
                        }
                    }

                    // 可折叠「已归档」入口（仅存在归档会话时出现，状态筛选激活且未搜索时先收起聚焦活跃任务）
                    if (filteredArchived.isNotEmpty() && (inboxFilter == DrawerInboxFilter.ALL || trimmedSearchQuery.isNotEmpty())) {
                        val showArchivedList = archivedExpanded || trimmedSearchQuery.isNotEmpty()
                        item(key = "archived_section", contentType = "archived_section") {
                            val archRotState = animateFloatAsState(
                                targetValue = if (showArchivedList) 90f else 0f,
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
                                    visible = showArchivedList,
                                    enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(tween(180)),
                                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(tween(140)),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(start = if (useCardedDrawerThreads) 8.dp else 10.dp, top = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(if (useCardedDrawerThreads) 5.dp else 2.dp),
                                    ) {
                                        filteredArchived.forEach { thread ->
                                            DrawerThreadRow(
                                                thread = thread,
                                                selected = thread.id == activeThreadId,
                                                isArchived = true,
                                                isBentoStyle = useCardedDrawerThreads,
                                                softCardSurface = isSoftDrawerSurface,
                                                hasWallpaperBackdrop = showDrawerWallpaper,
                                                cornerDp = drawerRowCorner,
                                                rowConfig = rowConfig,
                                                highlight = trimmedSearchQuery,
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

                    if (trimmedSearchQuery.length >= 2) {
                        item(key = "drawer_global_search_results") {
                            dev.keycode.app.ui.components.GlobalSearchResultsCard(
                                query = trimmedSearchQuery,
                                loading = drawerGlobalLoading,
                                hits = drawerGlobalHits,
                                onOpenThread = { tid -> onSelectThreadWithSearch(tid, trimmedSearchQuery) },
                                importingExternalId = importingDrawerHubId,
                                onImportHubSession = { hit ->
                                    val extId = hit.externalId ?: hit.id.removePrefix("hub:")
                                    if (extId.isBlank() || importingDrawerHubId != null) return@GlobalSearchResultsCard
                                    importingDrawerHubId = extId
                                    scope.launch {
                                        val creds = store.currentCreds()
                                        if (creds == null) {
                                            importingDrawerHubId = null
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
                                            importingDrawerHubId = null
                                            store.refreshBootstrap()
                                            onSelectThreadWithSearch(res.thread.id, trimmedSearchQuery)
                                        }.onFailure { e ->
                                            importingDrawerHubId = null
                                            Toast.makeText(
                                                context,
                                                e.message ?: "导入 Hub 会话失败",
                                                Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                            )
                        }
                    }

                    if (inboxFilter != DrawerInboxFilter.ALL && filteredThreads.isEmpty()) {
                        item(key = "empty_inbox_filter") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "当前「${inboxFilter.label}」筛选下暂无会话",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.accentSoft)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            activeInboxFilterKey = DrawerInboxFilter.ALL.key
                                        }
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "查看全部会话",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.accent,
                                    )
                                }
                            }
                        }
                    } else if (filteredThreads.isEmpty() && filteredArchived.isEmpty() && projects.isEmpty()) {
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

                DrawerUndoArchiveBanner(
                    lastArchivedUndo = lastArchivedUndo,
                    drawerCardShape = drawerCardShape,
                    dark = dark,
                    onUndo = { restoreId ->
                        lastArchivedUndo = null
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.patchThread(creds, restoreId, archived = false) }
                                .onSuccess { store.refreshBootstrap() }
                        }
                    },
                )

                DrawerBottomToolsDock(
                    connectionState = connectionState,
                    hostname = hostname,
                    latencyMs = latencyMs,
                    useGridDrawerDock = useGridDrawerDock,
                    isSplitOrbitDrawer = isSplitOrbitDrawer,
                    drawerIslandShape = drawerIslandShape,
                    drawerIslandAlpha = drawerIslandAlpha,
                    activeDrawerPack = activeDrawerPack,
                    dark = dark,
                    activeHubAccount = hubAccountsState?.activeAccount
                        ?: hubAccountsState?.accounts?.firstOrNull { it.isActive },
                    hubAccountCount = hubAccountsState?.accounts?.size ?: 0,
                    onOpenHubAccountSwitcher = {
                        showHubAccountSheet = true
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            val latest = runCatching { store.api.fetchHubAccounts(creds) }.getOrNull()
                            if (latest != null) hubAccountsState = latest
                        }
                    },
                    onOpenHost = onOpenHost,
                    onOpenExternalSessions = onOpenExternalSessions,
                    onOpenScheduledTasks = onOpenScheduledTasks,
                    onOpenAgyCapabilities = onOpenAgyCapabilities,
                    onOpenUsage = onOpenUsage,
                    onOpenBrowser = onOpenBrowser,
                    onOpenSettings = onOpenSettings,
                )

                if (showHubAccountSheet) {
                    dev.keycode.app.ui.components.HubAccountSwitcherSheet(
                        store = store,
                        state = hubAccountsState,
                        hostname = hostname,
                        connectionState = connectionState,
                        latencyMs = latencyMs,
                        onStateUpdated = { updated -> hubAccountsState = updated },
                        onOpenHost = onOpenHost,
                        onDismiss = { showHubAccountSheet = false },
                    )
                }

                if (showRowEditorSheet) {
                    ThreadRowCustomizationSheet(
                        config = rowConfig,
                        onSelectPreset = { preset ->
                            scope.launch { store.prefs.applyThreadRowPreset(preset) }
                        },
                        onToggleDetailed = { enabled ->
                            scope.launch {
                                store.prefs.setDrawerRowDensity(if (enabled) "detailed" else "compact")
                            }
                        },
                        onSelectTitleMaxLines = { lines ->
                            scope.launch { store.prefs.setThreadRowTitleMaxLines(lines) }
                        },
                        onToggleMetaSlot = { slotKey ->
                            val nextSlots = if (slotKey in rowConfig.visibleSlots) {
                                rowConfig.visibleSlots - slotKey
                            } else {
                                rowConfig.visibleSlots + slotKey
                            }
                            scope.launch {
                                store.prefs.setThreadRowMetaSlots(nextSlots)
                                if (!rowConfig.detailed && slotKey in nextSlots) {
                                    store.prefs.setDrawerRowDensity("detailed")
                                }
                            }
                        },
                        onToggleElapsedTimer = { enabled ->
                            scope.launch { store.prefs.setThreadRowShowElapsedTimer(enabled) }
                        },
                        onDismiss = { showRowEditorSheet = false },
                    )
                }

                snoozingThread?.let { target ->
                    SnoozeThreadPickerSheet(
                        threadTitle = target.title.ifBlank { "未命名会话" },
                        alreadySnoozed = isThreadSnoozed(target, snoozeNowMs),
                        onPickIso = { iso, hintLabel ->
                            snoozingThread = null
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.patchThread(creds, target.id, snoozedUntil = iso) }
                                    .onSuccess {
                                        store.refreshBootstrap()
                                        Toast.makeText(context, "已设置稍后提醒（$hintLabel）", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "设置稍后提醒失败", Toast.LENGTH_SHORT).show() }
                            }
                        },
                        onClearSnooze = {
                            snoozingThread = null
                            unsnoozeThread(target)
                        },
                        onDismiss = { snoozingThread = null },
                    )
                }
            }
            }

        }
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerHeaderBar(
    isBentoDrawer: Boolean,
    drawerDsl: dev.keycode.app.ui.theme.DslDrawerSpec?,
    activeDrawerPack: dev.keycode.app.ui.theme.ActiveThemePackState?,
    isSplitOrbitDrawer: Boolean,
    drawerIslandShape: RoundedCornerShape,
    drawerIslandAlpha: Float,
    dark: Boolean,
    searchVisible: Boolean,
    detailedRows: Boolean,
    onToggleRowDensity: () -> Unit,
    onOpenRowEditor: () -> Unit,
    onToggleSearch: () -> Unit,
    onAddProject: () -> Unit,
    onStartNewChat: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    // Header: BENTO_STUDIO 使用紧凑隔离头图模块，其余采用极简无框单行（品牌标 + 搜索 / 添加项目 / 新对话裸图标）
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
                    Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                .padding(horizontal = 2.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 26.dp) {
                KcIcon(
                    resId = R.drawable.ic_apsis_mark,
                    size = 22.dp,
                    tint = Color.Unspecified,
                )
            }
            Text(
                text = brandText,
                style = (if (brandText.length > 10) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).copy(
                    fontWeight = FontWeight.SemiBold,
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
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
                    .background(if (detailedRows) palette.selected else Color.Transparent)
                    .combinedClickable(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleRowDensity()
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpenRowEditor()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (detailedRows) Icons.Outlined.ViewAgenda else Icons.Rounded.Dehaze,
                    contentDescription = if (detailedRows) "切换单行紧凑（长按自定义行样式）" else "切换双行详情（长按自定义行样式）",
                    tint = if (detailedRows) palette.foreground else palette.secondaryText,
                    modifier = Modifier.size(16.5.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
                    .background(if (searchVisible) palette.selected else Color.Transparent)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSearch()
                    },
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(
                    resId = R.drawable.ic_kc_search,
                    size = 17.dp,
                    tint = if (searchVisible) palette.foreground else palette.secondaryText,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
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
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .springPress(0.90f)
                    .clip(CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStartNewChat()
                    },
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(
                    resId = R.drawable.ic_kc_new_chat,
                    size = 17.dp,
                    tint = palette.foreground,
                )
            }
        }
    }
    }

}

@Composable
private fun DrawerSearchAndAttentionHeader(
    searchVisible: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    searchFocused: Boolean,
    onSearchFocusChange: (Boolean) -> Unit,
    drawerCardShape: RoundedCornerShape,
    dark: Boolean,
    attentionCount: Int,
    threads: List<ThreadSummary>,
    onSelectThread: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val searchBorderColorState = animateColorAsState(
        targetValue = if (searchFocused) palette.border else palette.hairline,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "drawer-search-border",
    )
    LaunchedEffect(searchVisible) {
        if (searchVisible && searchQuery.isEmpty()) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    // 可折叠极简搜索栏（默认收起，点击顶栏放大镜丝滑展开；边框色在 Draw 阶段读取，聚焦动效零重组）
    AnimatedVisibility(
        visible = searchVisible,
        enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(MotionTokens.FadeTween),
        exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
    ) {
        val searchBoxShape = remember { RoundedCornerShape(10.dp) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(searchBoxShape)
                .background(palette.well)
                .drawBehind {
                    val strokePx = 0.75.dp.toPx()
                    val half = strokePx * 0.5f
                    val radiusPx = 10.dp.toPx()
                    drawRoundRect(
                        color = searchBorderColorState.value,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx),
                    )
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KcIcon(
                resId = R.drawable.ic_kc_search,
                size = 14.dp,
                tint = if (searchFocused) palette.foreground else palette.mutedText,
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
                        .focusRequester(focusRequester)
                        .onFocusChanged { onSearchFocusChange(it.isFocused) },
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(palette.mutedText.copy(alpha = 0.14f))
                    .clickable(onClick = onCloseSearch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭搜索",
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

}

@Composable
private fun DrawerUndoArchiveBanner(
    lastArchivedUndo: Pair<String, String>?,
    drawerCardShape: RoundedCornerShape,
    dark: Boolean,
    onUndo: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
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
                            onUndo(undoPair.first)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }

}

@Composable
private fun DrawerBottomToolsDock(
    connectionState: ConnectionState,
    hostname: String,
    latencyMs: Long?,
    useGridDrawerDock: Boolean,
    isSplitOrbitDrawer: Boolean,
    drawerIslandShape: RoundedCornerShape,
    drawerIslandAlpha: Float,
    activeDrawerPack: dev.keycode.app.ui.theme.ActiveThemePackState?,
    dark: Boolean,
    activeHubAccount: dev.keycode.app.data.HubAccountItemDto? = null,
    hubAccountCount: Int = 0,
    onOpenHubAccountSwitcher: () -> Unit = {},
    onOpenHost: () -> Unit,
    onOpenExternalSessions: () -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenAgyCapabilities: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    // 统一内凹托盘式底部工具坞：主机状态行 + 功能栏（三拼模式下呈独立底岛）
    val connColor = when (connectionState) {
        ConnectionState.CONNECTED -> palette.success
        ConnectionState.CONNECTING -> palette.warning
        else -> palette.danger
    }
    if (!useGridDrawerDock && !isSplitOrbitDrawer) {
        // 极简无框底栏：顶部发丝线 + 5 项单色工具条 + 宿主机与设置底行（去掉厚重三层外框）
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EditorialHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DrawerMinimalUtilityIcon(
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.MoveToInbox,
                            contentDescription = "电脑接力",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = "接力",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenExternalSessions()
                    },
                )
                DrawerMinimalUtilityIcon(
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = "定时巡检",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = "巡检",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenScheduledTasks()
                    },
                )
                DrawerMinimalUtilityIcon(
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "能力中心",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = "能力",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenAgyCapabilities()
                    },
                )
                DrawerMinimalUtilityIcon(
                    icon = { KcIcon(resId = R.drawable.ic_kc_usage, size = 16.dp, tint = palette.secondaryText) },
                    label = "用量",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenUsage()
                    },
                )
                DrawerMinimalUtilityIcon(
                    icon = { KcIcon(resId = R.drawable.ic_kc_globe, size = 16.dp, tint = palette.secondaryText) },
                    label = "浏览",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenBrowser()
                    },
                )
            }
            EditorialHairline()
            dev.keycode.app.ui.components.HubAccountDrawerCard(
                activeAccount = activeHubAccount,
                accountCount = hubAccountCount,
                connectionState = connectionState,
                hostname = hostname,
                latencyMs = latencyMs,
                isSwitching = false,
                onOpenSwitcher = onOpenHubAccountSwitcher,
                onOpenSettings = onOpenSettings,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (useGridDrawerDock) {
                    val gridShape = RoundedCornerShape(14.dp)
                    val isSoftGrid = activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT ||
                        activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.TONAL_FLAT ||
                        activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS
                    if (isSoftGrid) {
                        Modifier
                            .clip(gridShape)
                            .background(palette.card.copy(alpha = if (dark) 0.80f else 0.92f))
                            .border(0.75.dp, palette.hairline.copy(alpha = 0.58f), gridShape)
                    } else {
                        Modifier.bentoHardSurface(
                            shape = gridShape,
                            bgColor = palette.card,
                            borderColor = palette.border,
                            borderWidthDp = 1.25.dp,
                        )
                    }
                } else {
                    val dockShape = if (isSplitOrbitDrawer) drawerIslandShape else RoundedCornerShape(14.dp)
                    Modifier
                        .clip(dockShape)
                        .background(
                            if (isSplitOrbitDrawer) {
                                palette.card.copy(alpha = drawerIslandAlpha)
                            } else {
                                palette.well
                            },
                        )
                        .border(0.75.dp, palette.hairline, dockShape)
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
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(connColor)
            Text(
                text = hostname,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when {
                    connectionState == ConnectionState.CONNECTED && latencyMs != null -> "${latencyMs}ms"
                    connectionState == ConnectionState.CONNECTED -> "在线"
                    connectionState == ConnectionState.CONNECTING -> "连接中"
                    else -> "离线"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = palette.mutedText,
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.mutedText,
                modifier = Modifier.size(14.dp),
            )
        }

        if (useGridDrawerDock) {
            val isSoftDock = activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT ||
                activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.TONAL_FLAT ||
                activeDrawerPack?.layoutDsl?.topBar?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS
            val dockGlyphTint = if (isSoftDock) palette.secondaryText else palette.accent
            val dockGlyphSize = 14.5.dp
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
                            Icon(
                                imageVector = Icons.Rounded.MoveToInbox,
                                contentDescription = "电脑接力",
                                tint = dockGlyphTint,
                                modifier = Modifier.size(dockGlyphSize),
                            )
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
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = "定时巡检",
                                tint = dockGlyphTint,
                                modifier = Modifier.size(dockGlyphSize),
                            )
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
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "能力中心",
                                tint = dockGlyphTint,
                                modifier = Modifier.size(dockGlyphSize),
                            )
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
                            KcIcon(resId = R.drawable.ic_kc_usage, size = dockGlyphSize, tint = dockGlyphTint)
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
                            KcIcon(resId = R.drawable.ic_kc_globe, size = dockGlyphSize, tint = dockGlyphTint)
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
                                size = 15.dp,
                                tint = dockGlyphTint,
                                contentDescription = "设置",
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "设置",
                                    tint = dockGlyphTint,
                                    modifier = Modifier.size(dockGlyphSize),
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerThreadRow(
    thread: ThreadSummary,
    selected: Boolean,
    isArchived: Boolean = false,
    hasUnseenCompletion: Boolean = false,
    hasUnsentDraft: Boolean = false,
    isBentoStyle: Boolean = false,
    softCardSurface: Boolean = false,
    hasWallpaperBackdrop: Boolean = false,
    cornerDp: Dp = if (isBentoStyle) 11.dp else 10.dp,
    rowConfig: ThreadRowDisplayConfig = ThreadRowDisplayConfig(),
    highlight: String = "",
    snoozeRemainingLabel: String? = null,
    onClick: () -> Unit,
    onPinToggle: () -> Unit,
    onRename: () -> Unit,
    onAiSummarize: (() -> Unit)? = null,
    onSnooze: (() -> Unit)? = null,
    onUnsnooze: (() -> Unit)? = null,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val detailed = rowConfig.detailed
    val titleMaxLines = rowConfig.safeTitleMaxLines
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeScope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }

    val thresholdPx = with(density) { 74.dp.toPx() }
    val maxSwipePx = with(density) { 104.dp.toPx() }
    val swipeOffset = remember(thread.id, isArchived) { Animatable(0f) }
    val rawDragRef = remember(thread.id, isArchived) { floatArrayOf(0f) }
    val motionScheduler = LocalMotionScheduler.current
    var lastDetentAction by remember(thread.id, isArchived) { mutableStateOf(DrawerSwipeAction.NONE) }
    // 仅在越过 1px / 切换左右方向时翻转，拖拽与回弹期间的连续偏移全部延迟到 Layout/Draw 阶段读取（0 重组）
    val isSwiping by remember(swipeOffset) {
        derivedStateOf { abs(swipeOffset.value) > 1f }
    }
    val isStartSwipe by remember(swipeOffset) {
        derivedStateOf { swipeOffset.value > 0f }
    }

    val rowBgState = animateColorAsState(
        targetValue = when {
            selected && hasWallpaperBackdrop -> palette.selected.copy(alpha = if (dark) 0.84f else 0.90f)
            selected -> palette.selected
            isBentoStyle && softCardSurface && hasWallpaperBackdrop ->
                palette.card.copy(alpha = if (dark) 0.56f else 0.72f)
            isBentoStyle && softCardSurface ->
                palette.card.copy(alpha = if (dark) 0.84f else 0.92f)
            isBentoStyle -> palette.card
            else -> Color.Transparent
        },
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "drawer-row-bg",
    )
    val rowBorderState = animateColorAsState(
        targetValue = when {
            selected && softCardSurface -> palette.border.copy(alpha = if (dark) 0.62f else 0.76f)
            selected -> palette.hairline
            isBentoStyle && softCardSurface && hasWallpaperBackdrop ->
                palette.hairline.copy(alpha = 0.36f)
            isBentoStyle -> palette.hairline
            else -> Color.Transparent
        },
        animationSpec = tween(160, easing = FastOutSlowInEasing),
        label = "drawer-row-border",
    )

    val timeText = snoozeRemainingLabel ?: remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
    val statusSpec = remember(
        thread.status,
        thread.isCompacting,
        thread.pendingRequest?.id,
        thread.pendingRequest?.method,
        thread.autoResume?.armed,
        thread.swarmSummary,
        hasUnseenCompletion,
        selected,
        isArchived,
    ) {
        resolveThreadRowStatus(
            thread = thread,
            hasUnseenCompletion = hasUnseenCompletion,
            isSelected = selected,
            isArchived = isArchived,
        )
    }
    val brandAlpha = remember(statusSpec, selected, isArchived) {
        resolveThreadRowBrandAlpha(
            statusSpec = statusSpec,
            isSelected = selected,
            isArchived = isArchived,
        )
    }
    val emphasizeTitle = selected || statusSpec?.emphasizeTitle == true
    val titleColor = when {
        isArchived -> palette.mutedText.copy(alpha = if (highlight.isNotBlank()) 0.62f else 0.72f)
        emphasizeTitle -> palette.foreground
        else -> palette.foreground.copy(alpha = 0.84f)
    }
    val rowCornerDp = cornerDp
    val rowShape = RoundedCornerShape(rowCornerDp)
    val rowStrokeDp = 0.75.dp
    val rawTitle = thread.title.ifBlank { "未命名会话" }
    val renderedTitle = remember(rawTitle, highlight, palette.accent, palette.accentSoft) {
        highlightMatches(rawTitle, highlight, palette.accent, palette.accentSoft)
    }
    val dragState = rememberDraggableState { delta ->
        if (menuOpen) return@rememberDraggableState
        val minRaw = if (isArchived) 0f else -maxSwipePx * 2.4f
        val raw = (rawDragRef[0] + delta).coerceIn(minRaw, maxSwipePx * 2.4f)
        rawDragRef[0] = raw
        val mapped = if (abs(raw) <= thresholdPx) {
            raw
        } else {
            val over = abs(raw) - thresholdPx
            val dampedOver = dev.keycode.app.ui.theme.MotionPhysics.rubberBandOffset(
                rawOffsetPx = over,
                limitPx = (maxSwipePx - thresholdPx).coerceAtLeast(12f),
                coefficient = 0.48f,
            )
            (thresholdPx + dampedOver) * if (raw >= 0f) 1f else -1f
        }
        val next = clampDrawerSwipeOffset(
            rawOffsetPx = mapped,
            maxOffsetPx = maxSwipePx,
            isArchived = isArchived,
        )
        val detent = resolveDrawerSwipeAction(next, thresholdPx, isArchived)
        if (detent != DrawerSwipeAction.NONE && detent != lastDetentAction) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastDetentAction = detent
        swipeScope.launch { swipeOffset.snapTo(next) }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape),
    ) {
        if (isSwiping) {
            val revealColor = when {
                isStartSwipe && isArchived -> palette.success
                isStartSwipe -> palette.accent
                else -> palette.warning
            }
            val revealLabel = when {
                isStartSwipe && isArchived -> "恢复"
                isStartSwipe && thread.pinnedAt != null -> "取消置顶"
                isStartSwipe -> "置顶"
                else -> "归档"
            }
            val revealIcon = when {
                isStartSwipe && isArchived -> Icons.Rounded.Unarchive
                isStartSwipe -> Icons.Rounded.PushPin
                else -> Icons.Rounded.Archive
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val rawOffset = swipeOffset.value
                        val progress = (abs(rawOffset) / thresholdPx).coerceIn(0f, 1f)
                        val reached = resolveDrawerSwipeAction(
                            offsetPx = rawOffset,
                            thresholdPx = thresholdPx,
                            isArchived = isArchived,
                        ) != DrawerSwipeAction.NONE
                        drawRect(color = revealColor.copy(alpha = if (reached) 0.24f else 0.12f * progress))
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = if (isStartSwipe) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.graphicsLayer {
                        val progress = (abs(swipeOffset.value) / thresholdPx).coerceIn(0f, 1f)
                        alpha = (0.35f + 0.65f * progress).coerceIn(0f, 1f)
                    },
                ) {
                    if (!isStartSwipe) {
                        Text(
                            text = revealLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = revealColor,
                        )
                    }
                    Icon(
                        imageVector = revealIcon,
                        contentDescription = revealLabel,
                        tint = revealColor,
                        modifier = Modifier.size(14.dp),
                    )
                    if (isStartSwipe) {
                        Text(
                            text = revealLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = revealColor,
                        )
                    }
                }
            }

        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = dragState,
                    enabled = !menuOpen,
                    onDragStarted = {
                        rawDragRef[0] = swipeOffset.value
                        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 260_000_000L)
                    },
                    onDragStopped = { velocity ->
                        val clampedVelocity = dev.keycode.app.ui.theme.MotionPhysics.clampInitialVelocity(velocity)
                        val action = resolveDrawerSwipeActionWithVelocity(
                            offsetPx = swipeOffset.value,
                            velocityPxPerSec = clampedVelocity,
                            thresholdPx = thresholdPx,
                            isArchived = isArchived,
                        )
                        rawDragRef[0] = 0f
                        lastDetentAction = DrawerSwipeAction.NONE
                        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 260_000_000L)
                        swipeScope.launch {
                            swipeOffset.animateTo(
                                targetValue = 0f,
                                animationSpec = MotionTokens.GestureSnapBackSpring,
                                initialVelocity = clampedVelocity,
                            )
                        }
                        when (action) {
                            DrawerSwipeAction.PIN_TOGGLE -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPinToggle()
                            }
                            DrawerSwipeAction.ARCHIVE -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onArchive()
                            }
                            DrawerSwipeAction.UNARCHIVE -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onArchive()
                            }
                            DrawerSwipeAction.NONE -> Unit
                        }
                    },
                )
                .offset { IntOffset(swipeOffset.value.roundToInt(), 0) }
                .springPress(0.985f)
                .clip(rowShape)
                .drawBehind {
                    val radiusPx = rowCornerDp.toPx()
                    val cr = CornerRadius(radiusPx, radiusPx)
                    val bg = rowBgState.value
                    if (abs(swipeOffset.value) > 1f && bg.alpha < 0.95f) {
                        drawRoundRect(color = palette.shell, cornerRadius = cr)
                    }
                    if (bg.alpha > 0.005f) {
                        drawRoundRect(color = bg, cornerRadius = cr)
                    }
                    val bd = rowBorderState.value
                    if (bd.alpha > 0.005f) {
                        drawRoundRect(color = bd, cornerRadius = cr, style = Stroke(width = rowStrokeDp.toPx()))
                    }
                }
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
                .padding(start = 8.dp, end = 2.dp, top = if (detailed) 7.5.dp else 8.dp, bottom = if (detailed) 7.5.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = if (titleMaxLines > 1) Alignment.Top else Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                // 左侧固定保留引擎图标（不再被状态点顶掉），按 T3 策略对空闲/归档行降权
                Box(
                    modifier = Modifier
                        .padding(top = if (titleMaxLines > 1) 2.dp else 0.dp)
                        .size(16.dp)
                        .graphicsLayer { alpha = brandAlpha },
                    contentAlignment = Alignment.Center,
                ) {
                    ProviderBrandIcon(
                        provider = thread.provider,
                        modelId = thread.modelId,
                        engine = thread.engine,
                        size = 15.dp,
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = if (titleMaxLines > 1) Alignment.Top else Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.5.dp),
                ) {
                    if (hasUnsentDraft && !selected && !isArchived) {
                        KcIcon(
                            resId = R.drawable.ic_t3_draft_pen,
                            contentDescription = "有未发送草稿",
                            tint = palette.mutedText.copy(alpha = 0.85f),
                            size = 11.5.dp,
                        )
                    }
                    Text(
                        text = renderedTitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = if (emphasizeTitle && !isArchived) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = titleColor,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isArchived && highlight.isNotBlank()) {
                        Text(
                            text = "归档",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = palette.mutedText.copy(alpha = 0.8f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.well)
                                .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
                        )
                    }
                    if (!detailed && !thread.worktreePath.isNullOrBlank() && ThreadRowMetaSlot.WORKTREE.key in rowConfig.visibleSlots) {
                        Text(
                            text = "WT",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium,
                            ),
                            color = palette.secondaryText,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.well)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    if (!detailed && thread.prBadge != null && thread.prBadge.number > 0 && ThreadRowMetaSlot.PR.key in rowConfig.visibleSlots) {
                        dev.keycode.app.ui.components.ThreadPrLightBadge(
                            prBadge = thread.prBadge,
                            isArchived = isArchived,
                        )
                    }
                    if (thread.pinnedAt != null) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = null,
                            tint = palette.mutedText.copy(alpha = 0.72f),
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
                ThreadRowStatusSlot(
                    statusSpec = statusSpec,
                    fallbackTime = timeText,
                    isSelected = selected,
                    startedAtIso = resolveThreadTimerStartIso(thread.runningStartedAt, thread.updatedAt),
                    showElapsedTimer = rowConfig.showElapsedTimer,
                    modifier = Modifier.padding(top = if (titleMaxLines > 1) 1.5.dp else 0.dp),
                )
                Box {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "更多操作",
                            tint = if (selected) palette.secondaryText else palette.mutedText.copy(alpha = 0.36f),
                            modifier = Modifier.size(13.5.dp),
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
                            if (onUnsnooze != null) {
                                DropdownMenuItem(
                                    text = { Text("取消稍后提醒") },
                                    leadingIcon = { Icon(Icons.Rounded.Schedule, null, tint = palette.accent, modifier = Modifier.size(17.dp)) },
                                    onClick = { menuOpen = false; onUnsnooze() },
                                )
                            } else if (onSnooze != null && thread.status != "running" && thread.status != "waiting") {
                                DropdownMenuItem(
                                    text = { Text("稍后提醒") },
                                    leadingIcon = { Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(17.dp)) },
                                    onClick = { menuOpen = false; onSnooze() },
                                )
                            }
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
            if (detailed) {
                val cleanModel = remember(thread.modelId) {
                    thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(null, it) }
                }
                ThreadRowMetaLine(
                    branch = thread.branch,
                    worktreePath = thread.worktreePath,
                    todoCompleted = thread.todoSummary.resolved,
                    todoTotal = thread.todoSummary.total,
                    contextPercent = thread.contextPercent,
                    isArchived = isArchived,
                    modelLabel = cleanModel,
                    prBadge = thread.prBadge,
                    visibleSlots = rowConfig.visibleSlots,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 23.dp, end = 22.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnoozeThreadPickerSheet(
    threadTitle: String,
    alreadySnoozed: Boolean,
    onPickIso: (iso: String, clockHint: String) -> Unit,
    onClearSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val nowMs = remember { System.currentTimeMillis() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.card,
        contentColor = palette.foreground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "稍后提醒",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Text(
                    text = "「$threadTitle」将暂时收纳至侧栏底部，到点后自动回到主列表并提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.well)
                    .border(0.7.dp, palette.hairline, RoundedCornerShape(14.dp)),
            ) {
                SnoozePreset.entries.forEachIndexed { idx, preset ->
                    val (iso, clockHint) = remember(preset, nowMs) { computeSnoozeTarget(preset, nowMs) }
                    if (idx > 0) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPickIso(iso, clockHint)
                            }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                            )
                        }
                        Text(
                            text = clockHint,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = palette.mutedText,
                        )
                    }
                }
            }
            if (alreadySnoozed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClearSnooze()
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "立即取消稍后提醒",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                }
            }

        }
    }
}

@Composable
private fun DrawerMinimalUtilityIcon(
    icon: @Composable () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = modifier
            .springPress(0.92f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Normal,
            ),
            color = palette.mutedText,
            maxLines = 1,
        )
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

@Composable
private fun DrawerRunningAnimationGate(
    drawerState: DrawerState,
    content: @Composable () -> Unit,
) {
    val parentActive = LocalRunningAnimationsActive.current
    val drawerVisible by remember(drawerState) {
        derivedStateOf {
            drawerState.currentValue == DrawerValue.Open || drawerState.isAnimationRunning
        }
    }
    CompositionLocalProvider(LocalRunningAnimationsActive provides (parentActive && drawerVisible)) {
        content()
    }
}

private data class WelcomeCanvasUiSlice(
    val channels: List<dev.keycode.app.data.AgentChannel>,
    val models: List<dev.keycode.app.data.ModelDescriptor>,
    val agyAccounts: List<dev.keycode.app.data.AgyAccountInfo>,
    val homeUsageStats30d: dev.keycode.app.data.UsageResponse?,
    val usageStats: dev.keycode.app.data.UsageResponse?,
    val hostname: String,
    val unseenCompletedThreadIds: Set<String>,
    val unsentDraftThreadIds: Set<String>,
    val preferences: dev.keycode.app.data.AppPreferences,
    val peerHostSnapshots: Map<String, dev.keycode.app.data.RemoteHostSnapshot>,
)

private fun extractWelcomeCanvasSlice(s: dev.keycode.app.data.KeyCodeUiState): WelcomeCanvasUiSlice =
    WelcomeCanvasUiSlice(
        channels = s.channels,
        models = s.models,
        agyAccounts = s.agyAccounts,
        homeUsageStats30d = s.homeUsageStats30d,
        usageStats = s.usageStats,
        hostname = s.hostname,
        unseenCompletedThreadIds = s.unseenCompletedThreadIds,
        unsentDraftThreadIds = s.unsentDraftThreadIds,
        preferences = s.preferences,
        peerHostSnapshots = s.peerHostSnapshots,
    )

/**
 * Gemini Web 对话优先根画布（无底栏，顶栏悬浮液态玻璃三联 + 中央极简问候/快捷起始 + 底部 28dp 液态玻璃药丸输入框）。
 */
@OptIn(ExperimentalLayoutApi::class)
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
    useSharedShellBackdrop: Boolean = false,
    isActiveInShell: Boolean = true,
) {
    val welcomeSliceFlow = remember(store) {
        store.state
            .map(::extractWelcomeCanvasSlice)
            .distinctUntilChanged()
    }
    val initialWelcomeSlice = remember(store) { extractWelcomeCanvasSlice(store.state.value) }
    val state by welcomeSliceFlow.collectAsState(initial = initialWelcomeSlice)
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
    var wtOptionsRefreshTick by remember { mutableStateOf(0) }
    val projectWtSignature = remember(threads, selectedProject?.id) {
        val pid = selectedProject?.id
        if (pid == null) {
            ""
        } else {
            threads
                .asSequence()
                .filter { it.projectId == pid && !it.worktreePath.isNullOrBlank() }
                .joinToString("|") { "${it.id}:${it.worktreePath}:${it.branch}" }
        }
    }
    var lastLoadedProjectId by rememberSaveable { mutableStateOf<String?>(selectedProject?.id) }
    LaunchedEffect(
        selectedProject?.id,
        state.preferences.credentials?.baseUrl,
        isActiveInShell,
        heroWorktreeMenuOpen,
        projectWtSignature,
        wtOptionsRefreshTick,
    ) {
        val pid = selectedProject?.id
        val projectChanged = pid != lastLoadedProjectId
        if (projectChanged) {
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
        if (!isActiveInShell && !heroWorktreeMenuOpen && !projectChanged) {
            return@LaunchedEffect
        }
        runCatching { store.api.getProjectWorktreeOptions(creds, pid) }
            .onSuccess { projectWtOptions = it }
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
                store.upsertThreadLocally(created)
                wtOptionsRefreshTick += 1
                store.refreshBootstrap()
                onCreatedAndSent(created.id)
                val wtFeedback = summarizeWorktreeMetaFeedback(result.worktreeMeta)
                if (!created.worktreePath.isNullOrBlank()) {
                    val label = created.branch?.takeIf { it.isNotBlank() }
                        ?: formatWorktreeFolderName(created.worktreePath)
                    val msg = if (!wtFeedback.isNullOrBlank()) {
                        "已创建隔离 Worktree: $label ($wtFeedback)"
                    } else {
                        "已创建隔离 Worktree: $label"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                } else if (!wtFeedback.isNullOrBlank()) {
                    Toast.makeText(context, wtFeedback, Toast.LENGTH_SHORT).show()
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
    var liveWelcomeBackdropReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(580L)
        liveWelcomeBackdropReady = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                when {
                    useSharedShellBackdrop -> Modifier
                    hasHomePackWallpaper -> Modifier.background(palette.canvas)
                    else -> Modifier.luminousAmbientCanvas(palette = palette, dark = dark)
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

        val zeroHomeImeInsets = remember { WindowInsets(0, 0, 0, 0) }
        val activeHomeImeInsets = if (isActiveInShell) WindowInsets.ime else zeroHomeImeInsets

        val captureHomeWallpaperBackdrop = !useSharedShellBackdrop &&
            showHomeWallpaperLayer &&
            liveWelcomeBackdropReady &&
            homeDsl != null
        val homeWallpaperBackdrop = rememberLayerBackdrop {
            drawRect(palette.canvas)
            drawContent()
        }

        // 底层背景与首页滚动内容统一纳入 welcomeBackdrop，供顶栏与底栏输入框实时折射壁纸与卡片
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!useSharedShellBackdrop && liveWelcomeBackdropReady) Modifier.layerBackdrop(welcomeBackdrop) else Modifier)
                .then(
                    when {
                        useSharedShellBackdrop -> Modifier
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (captureHomeWallpaperBackdrop) Modifier.layerBackdrop(homeWallpaperBackdrop) else Modifier),
        ) {
        if (!useSharedShellBackdrop && showHomeWallpaperLayer) {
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
        }

        CompositionLocalProvider(
            LocalLiquidBackdrop provides if (captureHomeWallpaperBackdrop) homeWallpaperBackdrop else LocalLiquidBackdrop.current,
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .windowInsetsPadding(activeHomeImeInsets.union(WindowInsets.navigationBars))
                .padding(
                    top = when {
                        homeDsl != null -> (homeDsl.topBar.heightDp + 18).dp
                        isBentoHome -> 56.dp
                        activeHomePack == null -> 58.dp
                        else -> 74.dp + (if (hasHomePackWallpaper) (homeScaledTopSafe / 2).dp else 0.dp)
                    },
                    bottom = 176.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(homeSectionGap),
        ) {
            if (useDynamicHomeTree && homeDsl != null && activeHomePack != null) {
                WelcomeDynamicHomeBranch(
                    homeDsl = homeDsl,
                    activeHomePack = activeHomePack,
                    projects = projects,
                    threads = threads,
                    selectedProjectId = selectedProject?.id,
                    usageHeadline = usageHeadline,
                    homeUsageKindLabel = homeUsageKindLabel,
                    usageCost30d = usageCost30d,
                    minQuotaPct = minQuotaPct,
                    hostLabel = hostLabel,
                    hostOnline = hostOnline,
                    hostBadgeColor = hostBadgeColor,
                    savedHostsCount = state.preferences.savedHosts.size,
                    latencyMs = latencyMs,
                    onOpenNewThreadSheet = onOpenNewThreadSheet,
                    onOpenScheduledTasks = onOpenScheduledTasks,
                    onOpenCapabilities = onOpenCapabilities,
                    onOpenAppearance = onOpenAppearance,
                    onOpenUsage = onOpenUsage,
                    onOpenBrowser = onOpenBrowser,
                    onOpenExternalSessions = onOpenExternalSessions,
                    onOpenHost = onOpenHost,
                    onSwitchHost = { showHostFleetSheet = true },
                    onOpenExistingThread = onOpenExistingThread,
                    onLaunchPrompt = { launchWithPrompt(it) },
                )
            } else {
                WelcomeClassicScrollBody(
                    dark = dark,
                    activeHomePack = activeHomePack,
                    hasHomePackWallpaper = hasHomePackWallpaper,
                    homeTokens = homeTokens,
                    homeHorizontalPad = homeHorizontalPad,
                    homeSectionGap = homeSectionGap,
                    homeCardShape = homeCardShape,
                    homeScaledTopSafe = homeScaledTopSafe,
                    isCenteredHomeHero = isCenteredHomeHero,
                    showHomeLeftRail = showHomeLeftRail,
                    isFolioHome = isFolioHome,
                    isZenHome = isZenHome,
                    isBentoHome = isBentoHome,
                    effectiveHomeStartPad = effectiveHomeStartPad,
                    effectiveHomeEndPad = effectiveHomeEndPad,
                    projects = projects,
                    threads = threads,
                    selectedProject = selectedProject,
                    lastVisitedThread = lastVisitedThread,
                    recentThreads = recentThreads,
                    minQuotaPct = minQuotaPct,
                    usageCost30d = usageCost30d,
                    homeUsageKindLabel = homeUsageKindLabel,
                    usageHeadline = usageHeadline,
                    hostLabel = hostLabel,
                    hostBadgeColor = hostBadgeColor,
                    hostOnline = hostOnline,
                    savedHostsCount = state.preferences.savedHosts.size,
                    latencyMs = latencyMs,
                    onOpenNewThreadSheet = onOpenNewThreadSheet,
                    onOpenScheduledTasks = onOpenScheduledTasks,
                    onOpenCapabilities = onOpenCapabilities,
                    onOpenAppearance = onOpenAppearance,
                    onOpenUsage = onOpenUsage,
                    onOpenHost = onOpenHost,
                    onSwitchHost = { showHostFleetSheet = true },
                    onOpenExistingThread = onOpenExistingThread,
                    onLaunchPrompt = { launchWithPrompt(it) },
                    unseenCompletedThreadIds = state.unseenCompletedThreadIds,
                    unsentDraftThreadIds = state.unsentDraftThreadIds,
                    peerHostSnapshots = state.peerHostSnapshots,
                    onOpenPeerThread = { host, tid ->
                        scope.launch { store.openThreadOnHost(host, tid) }
                    },
                    activeThemeLabel = remember(
                        dark,
                        state.preferences.darkThemePresetId,
                        state.preferences.lightThemePresetId,
                        state.preferences.dynamicColors,
                    ) {
                        val presetId = if (dark) {
                            state.preferences.darkThemePresetId
                        } else {
                            state.preferences.lightThemePresetId
                        }
                        if (state.preferences.dynamicColors && presetId.isBlank()) {
                            "动态取色"
                        } else {
                            val preset = dev.keycode.app.ui.theme.findMinimalThemePreset(presetId, dark)
                            when (preset.id) {
                                dev.keycode.app.ui.theme.DEFAULT_DARK_PRESET_ID,
                                dev.keycode.app.ui.theme.DEFAULT_LIGHT_PRESET_ID,
                                -> "精工墨纸"
                                else -> preset.name
                            }
                        }
                    },
                )
            }
        }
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
        val inheritedWelcomeBackdrop = LocalLiquidBackdrop.current
        CompositionLocalProvider(
            LocalLiquidBackdrop provides if (useSharedShellBackdrop) inheritedWelcomeBackdrop else if (liveWelcomeBackdropReady) welcomeBackdrop else null,
        ) {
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
                            .windowInsetsPadding(activeHomeImeInsets),
                )
            }

            WelcomeTopChromeBar(
                dark = dark,
                activeHomePack = activeHomePack,
                homeTokens = homeTokens,
                homeDsl = homeDsl,
                isBentoHome = isBentoHome,
                isRailHome = isRailHome,
                selectedProjectId = selectedProject?.id,
                defaultChannel = defaultChannel,
                defaultModelLabel = defaultModelLabel,
                heroWorkspaceMode = heroWorkspaceMode,
                projectWtOptions = projectWtOptions,
                heroAttachLabel = heroAttachLabel,
                heroBaseRef = heroBaseRef,
                hostLabel = hostLabel,
                connectionState = connectionState,
                connectionError = connectionError,
                latencyMs = latencyMs,
                attentionCount = attentionCount + state.peerHostSnapshots.values.sumOf { it.attentionCount },
                onOpenDrawer = onOpenDrawer,
                onOpenNewThreadSheet = onOpenNewThreadSheet,
                onOpenHost = onOpenHost,
                onRetryConnect = { scope.launch { store.refreshBootstrap() } },
                modifier = Modifier.align(Alignment.TopCenter),
            )

            if (isRailHome) {
                WelcomeRightAtelierRail(
                    dark = dark,
                    collapsed = homeRailCollapsed,
                    selectedProjectId = selectedProject?.id,
                    onToggleCollapsed = { homeRailCollapsed = it },
                    onOpenNewThreadSheet = onOpenNewThreadSheet,
                    onOpenUsage = onOpenUsage,
                    onOpenHost = onOpenHost,
                    imeInsets = activeHomeImeInsets,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }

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

            WelcomeHeroComposerDock(
                dark = dark,
                activeHomePack = activeHomePack,
                homeTokens = homeTokens,
                homeDsl = homeDsl,
                isBentoHome = isBentoHome,
                heroVoiceConfig = heroVoiceConfig,
                heroVoiceHandle = heroVoiceHandle,
                heroVoiceState = heroVoiceState,
                heroText = heroText,
                heroFocused = heroFocused,
                creating = creating,
                composerEnterBehavior = state.preferences.composerEnterBehavior,
                worktreeStartFromOriginPolicy = state.preferences.worktreeStartFromOriginPolicy,
                worktreeBranchNamingStrategy = state.preferences.worktreeBranchNamingStrategy,
                defaultProvider = defaultProvider,
                defaultModelId = defaultModelId,
                defaultChannelDriver = defaultChannel?.driver,
                defaultModelLabel = defaultModelLabel,
                projects = projects,
                selectedProject = selectedProject,
                projectMenuOpen = projectMenuOpen,
                heroWorkspaceMode = heroWorkspaceMode,
                heroBaseRef = heroBaseRef,
                heroAttachWorktreePath = heroAttachWorktreePath,
                heroAttachLabel = heroAttachLabel,
                heroWorktreeMenuOpen = heroWorktreeMenuOpen,
                projectWtOptions = projectWtOptions,
                onHeroTextChange = { heroText = it },
                onHeroFocusedChange = { heroFocused = it },
                onLaunchPrompt = { launchWithPrompt(it) },
                onProjectMenuOpenChange = { projectMenuOpen = it },
                onSelectProject = { selectedProjectId = it },
                onHeroWorktreeMenuOpenChange = { heroWorktreeMenuOpen = it },
                onSelectRootWorkspace = {
                    heroWorkspaceTouched = true
                    heroWorkspaceMode = "root"
                    heroBaseRef = null
                    heroAttachWorktreePath = null
                    heroAttachLabel = null
                },
                onSelectNewWorktree = { base ->
                    heroWorkspaceTouched = true
                    heroWorkspaceMode = "new_worktree"
                    heroBaseRef = base
                    heroAttachWorktreePath = null
                    heroAttachLabel = null
                },
                onSelectAttachWorktree = { path, label ->
                    heroWorkspaceTouched = true
                    heroWorkspaceMode = "attach_worktree"
                    heroAttachWorktreePath = path
                    heroAttachLabel = label
                    heroBaseRef = null
                },
                onOpenNewThreadSheet = onOpenNewThreadSheet,
                imeInsets = activeHomeImeInsets,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
