package dev.keycode.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.keycode.app.R
import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AgyModelInfo
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.GitStatusResponse
import dev.keycode.app.data.GitWorktreesResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ModelDescriptor
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ProcessReportResponse
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.resolveChatTopBarTitleDisplay
import dev.keycode.app.data.summarizeWorktreeMetaFeedback
import dev.keycode.app.data.toWorktreeCreateOptions
import dev.keycode.app.ui.components.WorktreeHandoffDialog
import dev.keycode.app.ui.components.bentoMicroDotCanvas
import dev.keycode.app.voice.toVoiceConfig
import dev.keycode.app.ui.components.ChatScrollingBus
import dev.keycode.app.ui.components.AgyQuotaSheet
import dev.keycode.app.ui.components.AntigravityCapabilitiesSheet
import dev.keycode.app.ui.components.ArtifactHostCallbacks
import dev.keycode.app.ui.components.ArtifactLibrarySheet
import dev.keycode.app.ui.components.ArtifactViewerDialog
import dev.keycode.app.ui.components.AssistantQuotePickerSheet
import dev.keycode.app.ui.components.HostFileLinkTarget
import dev.keycode.app.ui.components.LocalArtifactHost
import dev.keycode.app.ui.components.PromptStashSheet
import dev.keycode.app.ui.components.PromptStashStore
import dev.keycode.app.ui.components.WorkspaceFileQuickPreviewDialog
import dev.keycode.app.ui.components.parseHostFileLink
import dev.keycode.app.ui.components.ComposerFloatingCapsulesBar
import dev.keycode.app.ui.components.ContextDetailsSheet
import dev.keycode.app.ui.components.EngineSwitchSheet
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.QueuedMessageItem
import dev.keycode.app.data.TurnCheckpointItem
import dev.keycode.app.ui.components.CheckpointsSheet
import dev.keycode.app.ui.components.ForkThreadDialog
import dev.keycode.app.ui.components.ComposerAttachedDrawerStack
import dev.keycode.app.ui.components.ComposerDrawerEntry
import dev.keycode.app.ui.components.ComposerDrawerGroup
import dev.keycode.app.ui.components.ComposerDrawerTone
import dev.keycode.app.ui.components.ConnectionStatusDrawerRow
import dev.keycode.app.ui.components.FreshSessionArmedDrawerRow
import dev.keycode.app.ui.components.OfflineOutboxDrawerRow
import dev.keycode.app.ui.components.PendingCitation
import dev.keycode.app.ui.components.QueuedMessagesDrawerRow
import dev.keycode.app.ui.components.composeMessageWithCitations
import dev.keycode.app.ui.components.PreviewBrowserDialog
import dev.keycode.app.ui.components.PreviewBrowserDisplayMode
import dev.keycode.app.ui.components.WebPageParserDialog
import dev.keycode.app.ui.components.WebParseUrlDialog
import dev.keycode.app.ui.components.buildParsedWebAttachmentFileName
import dev.keycode.app.ui.components.buildParsedWebInlinePrompt
import dev.keycode.app.ui.components.buildParsedWebMarkdownDocument
import dev.keycode.app.ui.components.parseSlashParseCommandUrl
import dev.keycode.app.ui.components.rememberPreviewBrowserSession
import dev.keycode.app.ui.components.ConversationScrollbar
import dev.keycode.app.ui.components.GlassActionButton
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.LocalLiquidBackdrop
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ModelPickerSheet
import dev.keycode.app.ui.components.PiBrandBadge
import dev.keycode.app.ui.components.NextStepExtractor
import dev.keycode.app.ui.components.NextStepSuggestionStrip
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.ComposerExpandedDrawerHost
import dev.keycode.app.ui.components.ComposerFloatingCapsulesRow
import dev.keycode.app.ui.components.ExpandedCapsuleDrawer
import dev.keycode.app.ui.components.ThreeTierComposer
import dev.keycode.app.ui.components.TodoListCard
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.extractSubagentEntries
import dev.keycode.app.ui.components.formatCleanModelName
import dev.keycode.app.ui.components.isConversationAtBottom
import dev.keycode.app.ui.components.BottomDockRoundedMask
import dev.keycode.app.ui.components.ChatTopRightExtensionOrb
import dev.keycode.app.ui.components.ChatWorkspaceExtensionOverlay
import dev.keycode.app.ui.components.DslChatHeaderStage
import dev.keycode.app.ui.components.bentoHardSurface
import dev.keycode.app.ui.components.bentoPrimaryBezelColor
import dev.keycode.app.ui.components.dslBackdropCanvas
import dev.keycode.app.ui.components.dslSurface
import dev.keycode.app.ui.components.resolveDslToneColor
import dev.keycode.app.ui.components.TopChromeEdgeMask
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.liquidGlassPopover
import dev.keycode.app.ui.components.scrollToConversationBottom
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.rememberMotionLease
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private val ZeroChatWindowInsets = WindowInsets(0, 0, 0, 0)

private object ChatChromeHeightCache {
    private val topByKey = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val bottomByKey = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun getTop(key: String): Int = topByKey[key] ?: 0
    fun setTop(key: String, px: Int) {
        if (px > 0) topByKey[key] = px
    }

    fun getBottom(key: String): Int = bottomByKey[key] ?: 0
    fun setBottom(key: String, px: Int) {
        if (px > 0) bottomByKey[key] = px
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateWhileActive(active: Boolean): T {
    val frozenRef = remember(this) { arrayOf<Any?>(value) }
    @Suppress("UNCHECKED_CAST")
    return if (active) {
        val live by collectAsState()
        frozenRef[0] = live
        live
    } else {
        frozenRef[0] as T
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
@Composable
fun ChatScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
    onOpenFiles: (String) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenThread: ((String) -> Unit)? = null,
    isDrawerRoot: Boolean = false,
    onOpenDrawer: (() -> Unit)? = null,
    onReturnHome: (() -> Unit)? = null,
    attentionCount: Int = 0,
    onOpenGitWorktrees: ((String) -> Unit)? = null,
    initialSearchQuery: String? = null,
    onInitialSearchConsumed: () -> Unit = {},
    useSharedShellBackdrop: Boolean = false,
    isActiveInShell: Boolean = true,
) {
    // 温驻隐藏态（isActiveInShell=false）停止订阅 store.state 并冻结最后一帧快照，
    // 既避免退场滑出期被 leaveThread 清空闪烁，也杜绝主页操作期间后台重组。
    val state = store.state.collectAsStateWhileActive(active = isActiveInShell)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val motionScheduler = LocalMotionScheduler.current

    // 命中内存缓存或退场温驻时保持最近一份完整会话详情，首帧直出零骨架闪屏
    val lastKnownDetailHolder = remember(threadId) {
        arrayOf<dev.keycode.app.data.ThreadDetail?>(store.peekCachedThreadDetail(threadId))
    }
    val liveDetail = state.activeThreadDetail?.takeIf { it.thread.id == threadId }
    if (liveDetail != null) {
        lastKnownDetailHolder[0] = liveDetail
    }
    val detail = liveDetail ?: lastKnownDetailHolder[0]
    val thread = detail?.thread ?: state.threads.find { it.id == threadId }
    val messages = detail?.messages.orEmpty()
    val liveStream = detail?.liveStream
    val timelineItems =
        remember(messages, liveStream) {
            buildChatTimeline(messages = messages, liveStream = liveStream)
        }
    val isThreadBusy = thread?.status == "running" || thread?.status == "waiting"
    val hasMoreHistory = detail?.hasMoreHistory == true
    val initialListIndex = remember(threadId) {
        if (timelineItems.isEmpty()) {
            0
        } else if (state.preferences.openThreadAtLastUserMessage && !isThreadBusy) {
            dev.keycode.app.ui.components.findLastUserMessageListIndex(
                timelineItems = timelineItems,
                hasHistoryHeader = hasMoreHistory,
            ) ?: (timelineItems.lastIndex + if (hasMoreHistory) 1 else 0)
        } else {
            (timelineItems.lastIndex + if (hasMoreHistory) 1 else 0).coerceAtLeast(0)
        }
    }
    val listState = rememberSaveable(
        threadId,
        saver = androidx.compose.foundation.lazy.LazyListState.Saver,
    ) {
        androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = initialListIndex)
    }

    // Never read through `value` during composition: keystrokes must stay inside the composer.
    // Wave P4-1: 从 KeyCodeStore 持久草稿恢复本会话未发内容，切会话/看 Diff/冷启不丢失。
    val inputText = remember(threadId) { mutableStateOf(store.getThreadDraft(threadId)) }
    val pendingAttachments = remember(threadId) { mutableStateListOf<AttachmentRef>() }
    val stagedImageBytes = remember(threadId) { androidx.compose.runtime.mutableStateMapOf<String, ByteArray>() }
    var annotatingAttachment by remember(threadId) { mutableStateOf<AttachmentRef?>(null) }
    var previewingAttachment by remember(threadId) { mutableStateOf<AttachmentRef?>(null) }
    var showContextSheet by remember(threadId) { mutableStateOf(false) }
    var showThreadInfoSheet by remember(threadId) { mutableStateOf(false) }
    var showEngineSheet by remember(threadId) { mutableStateOf(false) }
    var showModelPicker by remember(threadId) { mutableStateOf(false) }
    var showAgyQuotaSheet by remember(threadId) { mutableStateOf(false) }
    var showAgyCapabilitiesSheet by remember(threadId) { mutableStateOf(false) }
    var showBashSheet by remember(threadId) { mutableStateOf(false) }
    var showCheckpointsSheet by remember(threadId) { mutableStateOf(false) }
    var daemonQueueItems by remember(threadId) { mutableStateOf<List<QueuedMessageItem>>(emptyList()) }
    var forkTarget by remember(threadId) { mutableStateOf<Pair<String?, String>?>(null) }
    var showThreadHandoffSheet by remember(threadId) { mutableStateOf(false) }
    var showHostFleetFromChat by remember(threadId) { mutableStateOf(false) }
    var showExportMarkdownDialog by remember(threadId) { mutableStateOf(false) }
    var showBookmarksSheet by remember(threadId) { mutableStateOf(false) }
    val threadBookmarkIds = state.bookmarkedMessageIdsByThread[threadId].orEmpty()
    var showBattleArenaSheet by remember(threadId) { mutableStateOf(false) }
    var battleInitialPrompt by remember(threadId) { mutableStateOf("") }
    var revertTarget by remember(threadId) { mutableStateOf<Pair<String, String>?>(null) }
    var showWorktreeHandoffDialog by remember(threadId) { mutableStateOf(false) }
    var scopedPreviewToken by remember { mutableStateOf<String?>(null) }
    var scopedPreviewCredKey by remember { mutableStateOf<String?>(null) }
    val activeCredsForPreview = store.currentCreds()
    LaunchedEffect(activeCredsForPreview?.baseUrl, activeCredsForPreview?.accessToken, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        val creds = activeCredsForPreview
        if (creds == null) {
            scopedPreviewToken = null
            scopedPreviewCredKey = null
        } else {
            val key = "${creds.baseUrl}|${creds.accessToken}"
            if (scopedPreviewToken != null && scopedPreviewCredKey == key) return@LaunchedEffect
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
            scopedPreviewToken = runCatching { store.api.mintPreviewSessionToken(creds) }.getOrNull()
            if (scopedPreviewToken != null) {
                scopedPreviewCredKey = key
            }
        }
    }
    val browserSession = rememberPreviewBrowserSession(
        threadId = threadId,
        daemonBaseUrlProvider = { store.currentCreds()?.baseUrl },
        accessTokenProvider = { scopedPreviewToken ?: store.currentCreds()?.accessToken },
    )
    var openArtifactId by remember(threadId) { mutableStateOf<String?>(null) }
    var showArtifactLibrary by remember(threadId) { mutableStateOf(false) }
    var artifactsLoading by remember(threadId) { mutableStateOf(false) }
    var quickPreviewFile by remember(threadId) { mutableStateOf<HostFileLinkTarget?>(null) }
    var quoteSourceMarkdown by remember(threadId) { mutableStateOf<String?>(null) }
    var freshSessionArmed by remember(threadId) { mutableStateOf(false) }
    var compactBeforeSendArmed by remember(threadId) { mutableStateOf(false) }
    // Wave P4-1: 会话切入及正在观看期间回合刚结束时，即时清除未读完成标（对齐 t3code #66914）
    val currentThreadStatus = state.threads.firstOrNull { it.id == threadId }?.status
    LaunchedEffect(threadId, currentThreadStatus, state.unseenCompletedThreadIds, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (threadId in state.unseenCompletedThreadIds || currentThreadStatus == "idle") {
            store.markThreadVisited(threadId)
        }
    }
    // 若冷启动磁盘草稿在首帧之后才载入且输入框仍空，仅补恢复一次草稿（不干扰后续手动清空）
    var hydratedColdDraft by remember(threadId) { mutableStateOf(inputText.value.isNotEmpty()) }
    LaunchedEffect(threadId, state.unsentDraftThreadIds, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (!hydratedColdDraft && inputText.value.isEmpty() && threadId in state.unsentDraftThreadIds) {
            val saved = store.getThreadDraft(threadId)
            if (saved.isNotEmpty()) {
                inputText.value = saved
                hydratedColdDraft = true
            }
        }
    }
    // Wave P8-3: 接收来自工作区文件/Grep 引用回填到当前会话输入框的外部草稿更新
    var lastExternalDraftRev by remember(threadId) { mutableLongStateOf(store.draftExternalRevision.value) }
    LaunchedEffect(threadId, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        store.draftExternalRevision.collect { rev ->
            if (rev > lastExternalDraftRev) {
                lastExternalDraftRev = rev
                val latest = store.getThreadDraft(threadId)
                if (latest != inputText.value) {
                    inputText.value = latest
                }
            }
        }
    }
    // 严格在 snapshotFlow 中观测草稿变更并防抖落盘，绝不在 ChatScreen 组合期直接读取 inputText.value（避免每敲一字重组全页）
    LaunchedEffect(threadId, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        snapshotFlow { inputText.value }
            .distinctUntilChanged()
            .collect { value ->
                store.saveThreadDraft(threadId, value, immediatePersist = value.isEmpty())
            }
    }
    androidx.compose.runtime.DisposableEffect(threadId) {
        onDispose {
            store.saveThreadDraft(threadId, inputText.value, immediatePersist = true)
        }
    }
    val pendingCitations = remember(threadId) { mutableStateListOf<PendingCitation>() }
    val addCitationChip: (String) -> Unit = { rawExcerpt ->
        val clean = rawExcerpt.trim()
        if (clean.isNotEmpty()) {
            val duplicate = pendingCitations.any { it.excerpt.trim() == clean }
            if (!duplicate) {
                if (pendingCitations.size >= 6) {
                    pendingCitations.removeAt(0)
                }
                pendingCitations.add(
                    PendingCitation(
                        id = "cite-${SystemClock.uptimeMillis()}-${pendingCitations.size}",
                        excerpt = clean,
                    ),
                )
            }
            Toast.makeText(context, "已添加引用芯片，可直接输入追问", Toast.LENGTH_SHORT).show()
        }
    }
    var showWebParseUrlDialog by remember { mutableStateOf(false) }
    var webParseUrlPrefill by remember { mutableStateOf("") }
    var webParseActiveUrl by remember { mutableStateOf<String?>(null) }
    var webParseLoading by remember { mutableStateOf(false) }
    var webParseResult by remember { mutableStateOf<dev.keycode.app.data.ParsedWebPage?>(null) }
    var webParseError by remember { mutableStateOf<String?>(null) }

    fun launchWebParse(url: String, renderedHtml: String? = null) {
        val creds = store.currentCreds()
        if (creds == null) {
            Toast.makeText(context, "尚未连接主机", Toast.LENGTH_SHORT).show()
            return
        }
        webParseActiveUrl = url
        webParseLoading = true
        webParseResult = null
        webParseError = null
        scope.launch {
            runCatching { store.api.parseWebPage(creds, url, renderedHtml) }
                .onSuccess { res ->
                    webParseResult = res
                    webParseError = null
                }
                .onFailure { err ->
                    webParseResult = null
                    webParseError = err.message ?: "网页解析失败"
                }
            webParseLoading = false
        }
    }

    suspend fun attachParsedWebPage(page: dev.keycode.app.data.ParsedWebPage): Result<Unit> {
        val activeCreds = store.currentCreds()
            ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val fileName = buildParsedWebAttachmentFileName(page)
            val b64 = withContext(kotlinx.coroutines.Dispatchers.IO) {
                android.util.Base64.encodeToString(
                    buildParsedWebMarkdownDocument(page).toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP,
                )
            }
            val uploaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                store.api.uploadAttachment(activeCreds, fileName, "text/markdown", b64)
            }
            pendingAttachments.add(uploaded)
            if (inputText.value.isBlank()) {
                val titleLabel = page.title.ifBlank { page.siteName.ifBlank { "网页文档" } }
                inputText.value = "请阅读并分析这篇解析后的网页内容（$titleLabel）："
            }
            Toast.makeText(context, "已附加网页 Markdown 到输入框", Toast.LENGTH_SHORT).show()
        }
    }
    var showPromptStashSheet by remember(threadId) { mutableStateOf(false) }
    var stashedDrafts by remember { mutableStateOf(PromptStashStore.peekStashed().orEmpty()) }
    var sentHistory by remember { mutableStateOf(PromptStashStore.peekHistory().orEmpty()) }
    LaunchedEffect(isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (PromptStashStore.peekStashed() == null || PromptStashStore.peekHistory() == null) {
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
            val (loadedStashed, loadedHistory) = withContext(kotlinx.coroutines.Dispatchers.IO) {
                PromptStashStore.loadStashed(context) to PromptStashStore.loadHistory(context)
            }
            stashedDrafts = loadedStashed
            sentHistory = loadedHistory
        }
    }
    var loadingError by remember(threadId) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(threadId) { mutableIntStateOf(0) }
    val activeBaseUrl = state.preferences.credentials?.baseUrl
    val leftThreadFlag = remember(threadId) { booleanArrayOf(false) }
    if (isActiveInShell) {
        leftThreadFlag[0] = false
    }

    LaunchedEffect(threadId, reloadNonce, activeBaseUrl, isActiveInShell) {
        if (!isActiveInShell) {
            store.saveThreadDraft(threadId, inputText.value, immediatePersist = true)
            ChatScrollingBus.isScrolling.value = false
            // 等退场滑出动画结束后再释放服务端订阅与 activeThreadDetail，避免退场期间主线程额外抖动
            withTimeoutOrNull(450L) { motionScheduler.awaitIdle() }
            if (!leftThreadFlag[0]) {
                leftThreadFlag[0] = true
                store.leaveThread(threadId)
            }
            return@LaunchedEffect
        }
        loadingError = null
        // 已有缓存快照时先避让 120Hz 滑入转场，待动画稳定后静默刷新远端最新状态；冷打开无缓存时立刻拉取。
        if (detail != null && reloadNonce == 0) {
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
        }
        store.openThread(threadId).onFailure {
            // 已有缓存快照时不覆盖为报错空屏，交给顶部重连条提示。
            if (state.activeThreadDetail?.thread?.id != threadId && store.peekCachedThreadDetail(threadId) == null) {
                loadingError = it.message ?: "无法加载会话"
            }
        }
        // 消费从系统 ShareActivity 分享进来的草稿文本与本地缓存附件
        store.consumeSharedDraft(threadId)?.let { draft ->
            if (draft.text.isNotBlank()) {
                inputText.value = if (inputText.value.isBlank()) draft.text else "${inputText.value}\n${draft.text}"
            }
            val creds = store.currentCreds()
            if (creds != null && draft.files.isNotEmpty()) {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    draft.files.forEach { fileCopy ->
                        try {
                            val b64 = fileCopy.readBase64()
                            if (b64 != null) {
                                runCatching { store.api.uploadAttachment(creds, fileCopy.name, fileCopy.mimeType, b64) }
                                    .onSuccess { uploaded ->
                                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            pendingAttachments.add(uploaded)
                                        }
                                    }
                            }
                        } finally {
                            fileCopy.discard()
                        }
                    }
                }
            } else {
                draft.files.forEach { it.discard() }
            }
        }
    }

    DisposableEffect(threadId) {
        onDispose {
            ChatScrollingBus.isScrolling.value = false
            if (!leftThreadFlag[0]) {
                leftThreadFlag[0] = true
                store.leaveThread(threadId)
            }
        }
    }

    // 连接从断开/重连切回 CONNECTED 时，若会话仍未加载成功则立刻自动重试。
    LaunchedEffect(state.connectionState, detail == null, loadingError != null, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (state.connectionState == dev.keycode.app.data.ConnectionState.CONNECTED && (detail == null || loadingError != null)) {
            loadingError = null
            store.openThread(threadId).onFailure {
                if (store.peekCachedThreadDetail(threadId) == null) {
                    loadingError = it.message ?: "无法加载会话"
                }
            }
        }
    }
    // 骨架最小显示时长：命中内存缓存时 0ms 直接展示，冷加载时保底 260ms 防止一帧闪烁。
    var skeletonFloorPassed by remember(threadId) {
        mutableStateOf(detail != null)
    }
    LaunchedEffect(threadId) {
        if (!skeletonFloorPassed) {
            delay(260)
            skeletonFloorPassed = true
        }
    }
    val isPreloading = (detail == null || !skeletonFloorPassed) && loadingError == null
    // 骨架淡出的同时让内容轻微显影，延迟到 Draw 阶段避免整页重组。
    val contentRevealState = animateFloatAsState(
        targetValue = if (isPreloading) 0f else 1f,
        animationSpec = MotionTokens.PageDepthSpring,
        label = "chat-content-reveal",
    )
    val todos = detail?.todos.orEmpty()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    // One remembered callback keeps chat items skippable while tokens stream in.
    val runCodeOnHost: (String, String) -> Unit =
        remember(threadId, store) {
            { _, code ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    val firstLine =
                        code
                            .lines()
                            .firstOrNull()
                            ?.trim()
                            ?.take(35) ?: "命令"
                    Toast.makeText(context, "正在后台执行: $firstLine", Toast.LENGTH_SHORT).show()
                    store.api.runBash(creds, threadId, code)
                }
            }
        }

    // Antigravity 会话的模型目录来自 agy 自身（gemini-3.8-flash-high/medium/low 等），
    // 与 pi 的模型目录不是同一套。
    val currentChannel =
        state.channels.find { it.id == (thread?.channelId ?: thread?.engine) }
            ?: state.channels.find { it.driver == thread?.engine }
    val currentDriver = currentChannel?.driver ?: thread?.engine ?: "pi"
    val isAgyThread = currentDriver == "agy"
    val isCliHarnessThread = currentDriver == "claude" || currentDriver == "codex"
    val supportsHarnessModes = isAgyThread || isCliHarnessThread
    val canCompact = isAgyThread || (currentChannel?.capabilities?.compact ?: (currentDriver == "pi"))
    val agyAccountInfo =
        if (isAgyThread && !thread?.agyAccount.isNullOrBlank()) {
            state.agyAccounts.find { it.id == thread?.agyAccount }
                ?: state.disabledAgyAccounts.find { it.id == thread?.agyAccount }
        } else {
            null
        }
    var agyModels by remember(threadId) { mutableStateOf<List<ModelDescriptor>>(emptyList()) }
    var agyModes by remember(threadId) { mutableStateOf<List<AgyModeInfo>>(emptyList()) }
    var agySandboxAvailable by remember(threadId) { mutableStateOf(true) }
    // 子代理完整对话：点开任务项时按需拉取，只读不改会话状态。
    var openSubagent by remember(threadId) { mutableStateOf<Pair<String, String?>?>(null) }
    var liveSubagents by remember(threadId) { mutableStateOf<List<dev.keycode.app.data.AgySubagentSummary>>(emptyList()) }
    val liveSubagentsById = remember(liveSubagents) {
        liveSubagents.associateBy { it.childId.trim().lowercase() }
    }
    // 任务项里只带固定 ID，点开时依次从实时子代理列表、实时流与历史消息里提取最佳标题。
    val openSubagentSheet: (String) -> Unit = { childId ->
        val matchedTool =
            (liveStream?.toolCalls.orEmpty().asSequence() +
                detail?.messages.orEmpty().asSequence().flatMap { it.toolCalls.asSequence() })
                .firstOrNull { tc ->
                    tc.taskId.equals(childId, ignoreCase = true) ||
                        tc.toolCallId.equals(childId, ignoreCase = true) ||
                        tc.subagentIds.orEmpty().any { it.equals(childId, ignoreCase = true) }
                }
        val fromTools = matchedTool?.taskLabel?.takeIf { it.isNotBlank() }
            ?: matchedTool?.let { dev.keycode.app.ui.components.extractRoleAt(it.argsJson, 0) }
        val matchedLive = liveSubagents.firstOrNull { it.childId.equals(childId, ignoreCase = true) }
        val fromDb = matchedLive?.title?.takeIf { it.isNotBlank() } ?: matchedLive?.agentName
        openSubagent = childId to (fromTools ?: fromDb)
    }
    LaunchedEffect(threadId, currentDriver, thread?.agySessionId, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (!supportsHarnessModes) {
            agyModes = emptyList()
            return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: return@LaunchedEffect
        withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
        runCatching { store.api.fetchAgyModes(creds, threadId = threadId) }
            .onSuccess {
                agyModes = it.modes
                agySandboxAvailable = it.sandboxAvailable
            }
    }
    LaunchedEffect(threadId, isAgyThread, isActiveInShell) {
        if (!isActiveInShell || !isAgyThread) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
        runCatching { store.api.fetchAgyModels(creds) }.onSuccess { models ->
            agyModels = models.map { it.toModelDescriptor() }
        }
        if (agyAccountInfo != null && agyAccountInfo.quota == null) {
            store.loadAgyQuotas(accountId = agyAccountInfo.id, force = false)
        }
    }

    var isLoadingOlder by remember(threadId) { mutableStateOf(false) }
    var forceScrollTrigger by remember(threadId) { mutableLongStateOf(0L) }
    var stickToBottom by remember(threadId) { mutableStateOf(true) }
    var programmaticScroll by remember(threadId) { mutableStateOf(false) }
    // 右上角单行极简工作区拓展浮层开关
    var showWorkspaceMenu by remember(threadId) { mutableStateOf(false) }
    // Wave P6-2: 长会话内搜索定位
    var showInThreadSearch by remember(threadId) { mutableStateOf(false) }
    var inThreadSearchQuery by remember(threadId) { mutableStateOf("") }
    var inThreadSearchCursor by remember(threadId) { mutableIntStateOf(0) }
    val inThreadSearchFocusRequester = remember { FocusRequester() }

    // Milestone 5: Hub Full-Duplex Live Voice Call (hosted in KeyCodeStore so leaving/rotating screen never hangs up)
    val voiceController = store.voiceCallController
    val voiceCallUiState by voiceController.state.collectAsState()
    var showVoiceCallSheet by remember(threadId) { mutableStateOf(false) }
    var voiceHealth by remember(threadId) { mutableStateOf<dev.keycode.app.data.HubVoiceHealthResponse?>(null) }

    // Milestone 6: Engineering Workbench sheets (Swarm / Side Questions / Hub PTY / Chapters / Artifact Snapshots)
    var showSwarmBoardSheet by remember(threadId) { mutableStateOf(false) }
    var swarmSheetTarget by remember(threadId) { mutableStateOf<dev.keycode.app.ui.components.SwarmBoardDeepLink?>(null) }
    var showSideQuestionSheet by remember(threadId) { mutableStateOf(false) }
    var sideQuestionDraft by remember(threadId) { mutableStateOf("") }
    var sideQuestionInitialId by remember(threadId) { mutableStateOf<String?>(null) }
    var hubSideQuestions by remember(threadId) { mutableStateOf<List<dev.keycode.app.data.HubSideQuestionItem>>(emptyList()) }
    var showHubTerminalSheet by remember(threadId) { mutableStateOf(false) }
    var showChapterNavigatorSheet by remember(threadId) { mutableStateOf(false) }
    var showArtifactSnapshotsSheet by remember(threadId) { mutableStateOf(false) }
    LaunchedEffect(threadId, thread?.channelId, showSideQuestionSheet, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        if (thread?.channelId != "agy-hub") {
            hubSideQuestions = emptyList()
            return@LaunchedEffect
        }
        if (!showSideQuestionSheet) {
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
        }
        while (true) {
            val creds = store.currentCreds() ?: break
            val fetched = runCatching { store.api.fetchHubSideQuestions(creds, threadId) }.getOrNull()
            if (fetched != null) {
                hubSideQuestions = fetched.items
            } else {
                break
            }
            val anyRunning = fetched.items.any { it.status.equals("running", ignoreCase = true) }
            if (anyRunning) {
                delay(3_000L)
            } else {
                break
            }
        }
    }
    LaunchedEffect(state.preferences.hubVoiceLowBandwidth, state.preferences.hubVoiceDsp) {
        voiceController.syncTransportPreferences(
            lowBandwidthOpus = state.preferences.hubVoiceLowBandwidth,
            dspEnabled = state.preferences.hubVoiceDsp,
        )
    }
    val serverSupportsVoiceOpus = voiceHealth?.supportedCodecs.orEmpty().let { codecs ->
        codecs.isEmpty() || codecs.any { it.equals("opus", ignoreCase = true) }
    }
    LaunchedEffect(showVoiceCallSheet, threadId) {
        if (!showVoiceCallSheet || thread?.channelId != "agy-hub") return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.fetchHubVoiceHealth(creds) }
            .onSuccess { voiceHealth = it }
    }
    val startHubVoiceCallWithPermission: (Boolean) -> Unit = { granted ->
        val creds = store.currentCreds()
        if (creds == null) {
            Toast.makeText(context, "尚未连接到开发主机", Toast.LENGTH_SHORT).show()
        } else {
            if (!granted) {
                Toast.makeText(context, "未授予麦克风权限，将以静音收听/文字注入模式接入语音通话", Toast.LENGTH_LONG).show()
            }
            voiceController.startCall(
                creds = creds,
                threadId = threadId,
                threadTitle = thread?.title.orEmpty(),
                hasMicPermission = granted,
                keepTranscript = voiceCallUiState.phase == dev.keycode.app.voice.HubVoiceCallPhase.ERROR,
                serverSupportsOpus = serverSupportsVoiceOpus,
            )
        }
    }
    val voiceMicPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        startHubVoiceCallWithPermission(granted)
    }
    val requestStartVoiceCall: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startHubVoiceCallWithPermission(true)
        } else {
            voiceMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val latestTimelineItems = rememberUpdatedState(timelineItems)

    // Parse markdown off the main thread once slide-in settles, avoiding CPU contention during 120Hz transitions.
    LaunchedEffect(threadId, messages.size, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        val texts = messages.mapNotNull { it.text.takeIf(String::isNotBlank) }
        if (texts.isNotEmpty()) {
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                texts.forEach {
                    dev.keycode.app.ui.components
                        .getCachedOrSplitBlocks(it)
                }
            }
        }
    }

    // 历史分页由服务端驱动：打开会话只拿最近一页，上滚时再按游标补更早的。
    val remainingHistory = ((detail?.totalMessages ?: messages.size) - messages.size).coerceAtLeast(0)
    val hasMoreHistoryRef = rememberUpdatedState(hasMoreHistory)

    // 翻更早的历史：拉一页服务端消息，再按稳定条目 key 把视口钉回当前正在读的位置。
    val loadOlder: () -> Unit = {
        if (!isLoadingOlder && hasMoreHistoryRef.value) {
            scope.launch {
                if (isLoadingOlder) return@launch
                isLoadingOlder = true
                val anchorKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key
                val oldIndex = listState.firstVisibleItemIndex
                val oldOffset = listState.firstVisibleItemScrollOffset
                stickToBottom = false
                try {
                    val added = store.loadOlderMessages(threadId)
                    if (added > 0) {
                        withFrameNanos { }
                        val items = latestTimelineItems.value
                        val headerOffset = if (hasMoreHistoryRef.value) 1 else 0
                        val targetIndex =
                            if (anchorKey != null) {
                                val found = items.indexOfFirst { it.stableKey == anchorKey }
                                if (found >= 0) found + headerOffset else (oldIndex + added)
                            } else {
                                oldIndex + added
                            }
                        listState.scrollToItem(targetIndex, oldOffset)
                    }
                } finally {
                    isLoadingOlder = false
                }
            }
        }
    }

    suspend fun alignConversationToBottom(animate: Boolean = false) {
        programmaticScroll = true
        try {
            // Bounded: never chase a layout that keeps reporting itself as not-yet-at-the-bottom.
            repeat(3) { attempt ->
                listState.scrollToConversationBottom(animate && attempt == 0)
                withFrameNanos { }
                if (listState.isConversationAtBottom(tolerancePx = 2)) return
            }
        } finally {
            programmaticScroll = false
            stickToBottom = true
        }
    }

    var hasInitialScrolled by remember(threadId) { mutableStateOf(false) }
    LaunchedEffect(threadId, timelineItems.isNotEmpty(), isActiveInShell) {
        if (isActiveInShell && !hasInitialScrolled && timelineItems.isNotEmpty()) {
            hasInitialScrolled = true
            if (showInThreadSearch && inThreadSearchQuery.isNotBlank()) {
                return@LaunchedEffect
            }
            if (state.preferences.openThreadAtLastUserMessage && !isThreadBusy) {
                val targetIdx = dev.keycode.app.ui.components.findLastUserMessageListIndex(
                    timelineItems = timelineItems,
                    hasHistoryHeader = hasMoreHistory,
                )
                if (targetIdx != null) {
                    programmaticScroll = true
                    try {
                        listState.scrollToItem(targetIdx)
                    } finally {
                        programmaticScroll = false
                        stickToBottom = listState.isConversationAtBottom(tolerancePx = 64)
                    }
                    return@LaunchedEffect
                }
            }
            alignConversationToBottom()
        }
    }

    // Sending always expresses an explicit intent to read the newest response.
    LaunchedEffect(forceScrollTrigger) {
        if (forceScrollTrigger > 0L) {
            stickToBottom = true
            withFrameNanos { }
            withFrameNanos { }
            alignConversationToBottom(animate = true)
        }
    }

    // Two emissions per gesture instead of one per scrolled pixel; 同步驱动 MotionPriority 租约，零 ChatScreen 组合期重组
    LaunchedEffect(listState, threadId, motionScheduler, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        var scrollLease: dev.keycode.app.ui.theme.MotionLease? = null
        try {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    ChatScrollingBus.isScrolling.value = scrolling
                    if (scrolling) {
                        if (scrollLease == null) {
                            scrollLease = motionScheduler.beginMotion(MotionPriority.INTERACTIVE)
                        }
                    } else {
                        scrollLease?.close()
                        scrollLease = null
                        if (!programmaticScroll) {
                            stickToBottom = listState.isConversationAtBottom(tolerancePx = 64)
                        }
                    }
                }
        } finally {
            scrollLease?.close()
            ChatScrollingBus.isScrolling.value = false
        }
    }

    // Follow the live tail without re-anchoring the list on every token: scroll by exact bottom pixel overshoot
    // (guarded by programmaticScroll) so streaming keeps pinned smoothly even across collapsible cards.
    LaunchedEffect(threadId, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        var lastTotal = -1
        var lastTailSize = 0
        var lastSnapAt = 0L
        snapshotFlow {
            val layout = listState.layoutInfo
            val tail = layout.visibleItemsInfo.lastOrNull()
            val viewportContentEnd = layout.viewportEndOffset - layout.afterContentPadding
            val tailOvershoot = if (tail != null && tail.index == layout.totalItemsCount - 1) {
                tail.offset + tail.size - viewportContentEnd
            } else {
                0
            }
            Triple(layout.totalItemsCount, tail?.index ?: -1, tail?.size ?: 0) to tailOvershoot
        }.collect { (triple, tailOvershoot) ->
            val (total, tailIndex, tailSize) = triple
            if (lastTotal == -1 && total > 0 && tailIndex == total - 1 && tailOvershoot <= 4) {
                // 温驻切回且已在底部时直接播种基线，避免滑入转场第 1 帧重复触发 alignConversationToBottom 抖动
                lastTotal = total
                lastTailSize = tailSize
                return@collect
            }
            if (stickToBottom && !listState.isScrollInProgress && total > 0) {
                val tailIsLastItem = tailIndex == total - 1
                when {
                    tailIsLastItem && total == lastTotal && tailSize != lastTailSize && tailOvershoot > 0 -> {
                        programmaticScroll = true
                        try {
                            listState.scrollBy(tailOvershoot.toFloat())
                        } finally {
                            programmaticScroll = false
                        }
                    }

                    !tailIsLastItem || total != lastTotal -> {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastSnapAt >= 80L) {
                            lastSnapAt = now
                            alignConversationToBottom()
                        }
                    }
                }
            }
            lastTotal = total
            lastTailSize = tailSize
        }
    }

    // Load older batches without moving the message currently being read.
    LaunchedEffect(listState, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                if (index == 0 && hasMoreHistoryRef.value && !isLoadingOlder) {
                    loadOlder()
                }
            }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    // 仅订阅布尔态 imeVisible，并在温驻隐藏态屏蔽 IME insets，避免在主页打字时触发后台 ChatScreen 120Hz 逐帧重测
    val imeInsets = if (isActiveInShell) WindowInsets.ime else ZeroChatWindowInsets
    val imeVisible by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }

    val latestStickToBottom = rememberUpdatedState(stickToBottom)
    // 120Hz 键盘跟手同步：在协程 snapshotFlow 内监听 IME 高度像素增量（零主界面重组），
    // 键盘拉起时逐帧将列表偏移 1:1 锁定到输入框顶沿，并在键盘运动期间拉高 VRR 刷新率。
    LaunchedEffect(isActiveInShell, imeInsets, density) {
        if (!isActiveInShell) return@LaunchedEffect
        var lastImeBottomPx = imeInsets.getBottom(density)
        snapshotFlow { imeInsets.getBottom(density) }
            .collect { currentImeBottomPx ->
                val deltaPx = currentImeBottomPx - lastImeBottomPx
                lastImeBottomPx = currentImeBottomPx
                if (deltaPx != 0) {
                    motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 140_000_000L)
                }
                if (deltaPx > 0 && latestStickToBottom.value && !listState.isScrollInProgress) {
                    val consumed = listState.dispatchRawDelta(deltaPx.toFloat())
                    val remaining = deltaPx.toFloat() - consumed
                    if (remaining > 1f) {
                        withFrameNanos { }
                        if (latestStickToBottom.value && !listState.isScrollInProgress) {
                            listState.dispatchRawDelta(remaining)
                        }
                    }
                }
            }
    }

    // 兜底对齐：若键盘展开首帧结束后仍余留可滚距离且处于追底态，轻柔补齐最后几像素。
    LaunchedEffect(imeVisible, isActiveInShell) {
        if (isActiveInShell && imeVisible && stickToBottom && !listState.isScrollInProgress) {
            withFrameNanos { }
            if (listState.canScrollForward) {
                alignConversationToBottom()
            }
        }
    }

    val isStreaming = liveStream != null
    val latestLiveStreamRef = rememberUpdatedState(liveStream)
    val streamHapticsActive =
        isActiveInShell && state.preferences.streamingHapticsEnabled && state.preferences.hapticFeedbackEnabled
    LaunchedEffect(threadId, streamHapticsActive) {
        if (!streamHapticsActive) return@LaunchedEffect
        var seeded = false
        var previousMark: dev.keycode.app.ui.components.StreamingMessageMark? = null
        var lastTickAtMs = 0L
        snapshotFlow {
            val ls = latestLiveStreamRef.value
            if (ls == null) {
                null
            } else {
                val id = ls.activeMessageId?.takeIf { it.isNotBlank() } ?: "live:$threadId"
                val len = ls.text.length + ls.thinking.length
                if (len > 0) dev.keycode.app.ui.components.StreamingMessageMark(id = id, textLength = len) else null
            }
        }
            .distinctUntilChanged()
            .collect { latest ->
                if (!seeded) {
                    seeded = true
                    previousMark = latest
                    return@collect
                }
                val nowMs = SystemClock.uptimeMillis()
                if (
                    dev.keycode.app.ui.components.shouldTickStreamHaptic(
                        previous = previousMark,
                        latest = latest,
                        lastTickAtMs = lastTickAtMs,
                        nowMs = nowMs,
                    )
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lastTickAtMs = nowMs
                }
                previousMark = latest
            }
    }
    val keepScreenOn = isActiveInShell && state.preferences.keepScreenOnWhileStreaming && isStreaming
    DisposableEffect(keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val activeThemePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val chromeHeightKey = "${density.density}:${activeThemePack?.pack?.id.orEmpty()}"
    val chatBackdrop = rememberLayerBackdrop()
    var topBarHeightPx by remember(chromeHeightKey) {
        mutableIntStateOf(ChatChromeHeightCache.getTop(chromeHeightKey))
    }
    var bottomBarHeightPx by remember(chromeHeightKey) {
        mutableIntStateOf(ChatChromeHeightCache.getBottom(chromeHeightKey))
    }
    val attachOverlayExtraHeightPx = remember { intArrayOf(0) }
    var dismissAttachDrawerNonce by remember(threadId) { mutableIntStateOf(0) }
    var expandedCapsuleDrawer by rememberSaveable(threadId) { mutableStateOf(ExpandedCapsuleDrawer.NONE) }
    val topBarHeightDp = with(density) { if (topBarHeightPx > 0) topBarHeightPx.toDp() else 84.dp }
    val bottomBarHeightDp = with(density) { if (bottomBarHeightPx > 0) bottomBarHeightPx.toDp() else 148.dp }

    var lastAlignedBottomBarPx by remember(threadId) { mutableIntStateOf(bottomBarHeightPx) }
    LaunchedEffect(bottomBarHeightPx, isActiveInShell) {
        if (isActiveInShell && bottomBarHeightPx > 0 && bottomBarHeightPx != lastAlignedBottomBarPx && stickToBottom) {
            lastAlignedBottomBarPx = bottomBarHeightPx
            withFrameNanos { }
            alignConversationToBottom()
        } else if (bottomBarHeightPx > 0) {
            lastAlignedBottomBarPx = bottomBarHeightPx
        }
    }

    LaunchedEffect(thread?.worktreePath, thread?.cwd, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        val cwd = thread?.worktreePath?.takeIf { it.isNotBlank() } ?: thread?.cwd?.takeIf { it.isNotBlank() }
        if (cwd != null) {
            withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
            artifactsLoading = true
            store.loadArtifacts(workspaceCwd = cwd)
            artifactsLoading = false
        }
    }

    val workspaceCwd = thread?.worktreePath?.takeIf { it.isNotBlank() } ?: thread?.cwd
    val workspaceArtifacts = remember(state.artifacts, workspaceCwd) {
        if (workspaceCwd.isNullOrBlank()) state.artifacts
        else state.artifacts.filter { it.workspaceCwd == workspaceCwd || it.workspaceCwd == null }
    }
    val artifactsById = remember(state.artifacts) { state.artifacts.associateBy { it.id } }
    val artifactHost = remember(artifactsById, threadId, workspaceCwd) {
        ArtifactHostCallbacks(
            artifactsById = artifactsById,
            onOpenArtifact = { id -> openArtifactId = id },
            onFetchSummary = { id ->
                store.fetchArtifact(id).getOrNull()?.let { d ->
                    dev.keycode.app.data.ArtifactSummary(
                        id = d.id,
                        title = d.title,
                        kind = d.kind,
                        threadId = d.threadId,
                        workspaceCwd = d.workspaceCwd,
                        currentVersion = d.currentVersion,
                        latestNote = d.latestNote,
                        sizeBytes = d.sizeBytes,
                        createdAt = d.createdAt,
                        updatedAt = d.updatedAt,
                    )
                }
            },
            onSaveHtmlAsArtifact = { title, html ->
                scope.launch {
                    store.createArtifact(
                        title = title,
                        kind = "html",
                        content = html,
                        note = "从聊天 HTML 预览保存",
                        threadId = threadId,
                        workspaceCwd = workspaceCwd,
                    ).onSuccess { saved ->
                        openArtifactId = saved.id
                        Toast.makeText(context, "已保存页面产物「${saved.title}」v${saved.currentVersion}", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    val inAppUriHandler = remember(browserSession, workspaceCwd, context, onOpenThread, onReturnHome, onBack, store) {
        object : UriHandler {
            override fun openUri(uri: String) {
                when (val action = dev.keycode.app.ui.components.classifyInAppLink(uri, workspaceCwd)) {
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenArtifact -> {
                        openArtifactId = action.artifactId
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenSwarmBoard -> {
                        swarmSheetTarget = action.target
                        showSwarmBoardSheet = true
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenThread -> {
                        if (onOpenThread != null) {
                            onOpenThread(action.threadId)
                        } else {
                            store.requestOpenThreadInShell(action.threadId)
                            onBack()
                        }
                    }
                    dev.keycode.app.ui.components.InAppLinkAction.OpenNewSession -> {
                        store.requestOpenNewSessionInShell()
                        (onReturnHome ?: onBack)()
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenThemeDeepLink -> {
                        dev.keycode.app.ui.components.dispatchAppDeepLinkToMainActivity(context, action.rawUri)
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenAppDeepLink -> {
                        dev.keycode.app.ui.components.dispatchAppDeepLinkToMainActivity(context, action.rawUri)
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenHostFile -> {
                        quickPreviewFile = action.target
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenWebUrl -> {
                        browserSession.openUrl(action.url, PreviewBrowserDisplayMode.FULLSCREEN)
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.OpenExternalSystem -> {
                        dev.keycode.app.ui.components.openExternalUriSafely(context, action.uri)
                    }
                    is dev.keycode.app.ui.components.InAppLinkAction.Blocked -> {
                        Toast.makeText(context, action.reason, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalArtifactHost provides artifactHost,
        LocalUriHandler provides inAppUriHandler,
    ) {
    val hasChatPackWallpaper = activeThemePack?.pack?.modelFor(dev.keycode.app.ui.theme.ThemePackSlot.CHAT_BG) != null
    val chatLayoutTokens = activeThemePack?.layoutTokens
    val isBentoStudio = chatLayoutTokens?.useBentoStudio == true
    val chatDsl = activeThemePack?.layoutDsl
    val chatDslBackdrop = activeThemePack?.effectiveBackdropFor("chat")
    val chatDslStage = chatDsl?.chat?.stage
    val isInsetChatStage = chatDslStage?.kind == dev.keycode.app.ui.theme.DslChatStageKind.INSET_CARD
    val chatDslWatermark = chatDsl?.chat?.watermark
    val showChatWallpaperLayer = hasChatPackWallpaper && when {
        chatDslBackdrop != null -> chatDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FULL_WALLPAPER ||
            chatDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER ||
            chatDslBackdrop.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP
        else -> !isBentoStudio
    }
    val isFolioStage = chatDsl == null && !isBentoStudio && hasChatPackWallpaper && chatLayoutTokens?.useFolioStageSheet == true
    val isRightThumbRail = chatLayoutTokens?.useRightThumbRail == true
    val isZenManuscript = chatDsl == null && !isBentoStudio && hasChatPackWallpaper && chatLayoutTokens?.useZenManuscript == true
    val hasCollapsibleCanopy = chatDsl?.chat?.headerStage?.kind == dev.keycode.app.ui.theme.DslChatHeaderStageKind.COLLAPSIBLE_CANOPY
    var canopyCollapsed by rememberSaveable(threadId) { mutableStateOf(false) }
    val canopyNestedScroll = remember(threadId, hasCollapsibleCanopy) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (hasCollapsibleCanopy && source == NestedScrollSource.UserInput) {
                    val atVeryTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (!canopyCollapsed && kotlin.math.abs(available.y) > 10f && !(available.y > 0f && atVeryTop)) {
                        canopyCollapsed = true
                    } else if (canopyCollapsed && available.y > 20f && atVeryTop) {
                        canopyCollapsed = false
                    }
                }
                return Offset.Zero
            }
        }
    }
    var rightRailCollapsed by rememberSaveable(threadId) { mutableStateOf(false) }
    val animatedFolioTopSafeState = animateDpAsState(
        targetValue = if (!isFolioStage) {
            0.dp
        } else if (imeVisible) {
            10.dp
        } else {
            activeThemePack.effectiveScaledTopSafeDp.dp
        },
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "folio-top-safe",
    )

    val supportsSubagents = isAgyThread || currentDriver == "pi"
    val toolSubagentEntries = remember(messages, liveStream?.toolCalls, supportsSubagents) {
        if (supportsSubagents) {
            extractSubagentEntries(messages, liveStream?.toolCalls.orEmpty())
        } else {
            emptyList()
        }
    }
    val subagentEntries = remember(toolSubagentEntries, liveSubagents, supportsSubagents) {
        if (supportsSubagents) {
            dev.keycode.app.ui.components.mergeSubagentEntries(toolSubagentEntries, liveSubagents)
        } else {
            emptyList()
        }
    }
    val queuedForThread = state.queuedMessagesByThread[threadId].orEmpty()
    val hasPendingUiRequest = thread?.pendingRequest != null

    // Live Swarm status snapshot: WS-triggered + gentle fallback polling so Swarm stays live even while coordinator sleeps
    var polledSwarmSnapshot by remember(threadId) { mutableStateOf<dev.keycode.app.data.SwarmSnapshot?>(null) }
    var swarmRefreshNonce by remember(threadId) { mutableIntStateOf(0) }
    val isSwarmCapableThread = thread?.channelId == "agy-hub" ||
        thread?.swarmSummary != null ||
        (thread?.engine == "agy" && !thread.agySessionId.isNullOrBlank())
    LaunchedEffect(threadId, isActiveInShell) {
        if (!isActiveInShell) return@LaunchedEffect
        store.swarmUpdates.collect { ev ->
            if (ev.threadId == threadId) {
                swarmRefreshNonce++
            }
        }
    }
    LaunchedEffect(threadId, isSwarmCapableThread, isActiveInShell, swarmRefreshNonce) {
        if (!isActiveInShell || !isSwarmCapableThread) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        while (true) {
            val snap = runCatching { store.api.fetchHubSwarmSnapshot(creds, threadId) }.getOrNull()
            if (snap != null) {
                polledSwarmSnapshot = snap
            }
            val activeNow = (snap?.found == true && snap.workingCount > 0) ||
                thread?.swarmSummary?.active == true ||
                isThreadBusy
            val openSwarm = snap?.found == true && !snap.closed
            if (!activeNow && !openSwarm) break
            kotlinx.coroutines.delay(if (activeNow) 4_500L else 10_000L)
        }
    }
    val liveSwarmSnap = polledSwarmSnapshot?.takeIf { it.found }
    val liveSwarmSummary = thread?.swarmSummary
    val liveSwarmActive = liveSwarmSnap?.let { it.workingCount > 0 }
        ?: (liveSwarmSummary?.active == true)
    val liveSwarmWorking = liveSwarmSnap?.workingCount
        ?: (liveSwarmSummary?.workingCount ?: 0)
    val liveSwarmTotal = liveSwarmSnap?.let { resolveSwarmLiveWorkerTotal(it) }
        ?: (liveSwarmSummary?.effectiveTotalWorkers ?: 0)
    val liveSwarmQuotaAlert = (liveSwarmSnap?.quotaCount ?: 0) > 0 ||
        (liveSwarmSummary?.quotaCount ?: 0) > 0 ||
        liveSwarmSummary?.quotaAlert == true
    val liveSwarmErrorAlert = (liveSwarmSnap?.errorCount ?: 0) > 0 ||
        (liveSwarmSummary?.errorCount ?: 0) > 0
    val liveSwarmStallAlert = liveSwarmSnap?.stall != null ||
        (liveSwarmSnap?.stuckCount ?: 0) > 0 ||
        (liveSwarmSummary?.stuckCount ?: 0) > 0 ||
        liveSwarmSummary?.stallAlert == true
    val liveSwarmNeedsYou = liveSwarmSnap?.needsYou == true ||
        liveSwarmSummary?.needsYou == true ||
        (liveSwarmSnap?.systemAttention?.isNotEmpty() == true) ||
        (liveSwarmSummary?.attentionCount ?: 0) > 0
    val liveSwarmHasAlert = liveSwarmQuotaAlert || liveSwarmErrorAlert || liveSwarmStallAlert || liveSwarmNeedsYou
    val liveSwarmHeadSeq = liveSwarmSnap?.headSeq ?: (liveSwarmSummary?.headSeq ?: 0)
    val hasLiveSwarm = liveSwarmSnap != null || liveSwarmSummary != null

    val swarmMemberConvIds = remember(liveSwarmSnap) {
        liveSwarmSnap?.members
            ?.mapNotNull { it.conversationId.trim().takeIf(String::isNotBlank) }
            ?.toSet()
            .orEmpty()
    }
    val companionChips = remember(subagentEntries, hubSideQuestions, isThreadBusy, hasLiveSwarm, swarmMemberConvIds) {
        dev.keycode.app.ui.components.buildChatCompanionItems(
            subagents = subagentEntries,
            sideQuestions = hubSideQuestions,
            isThreadBusy = isThreadBusy,
            excludeSwarmWorkers = hasLiveSwarm,
            swarmMemberIds = swarmMemberConvIds,
        )
    }
    val showSwarmTopPill = hasLiveSwarm && !showWorkspaceMenu && !showInThreadSearch
    val showVoiceTopPill = voiceCallUiState.isLive && !showVoiceCallSheet && !showInThreadSearch
    val showCompanionTopStrip = companionChips.isNotEmpty() && !(hasPendingUiRequest && imeVisible) && !showInThreadSearch
    val showTopOverlayBand = showVoiceTopPill || showSwarmTopPill || showCompanionTopStrip
    val hasPersistentTopOverlay = showTopOverlayBand ||
        ((showWorkspaceMenu || showInThreadSearch) && (hasLiveSwarm || voiceCallUiState.isLive || companionChips.isNotEmpty()))
    var topOverlayHeightPx by remember(threadId) { mutableIntStateOf(0) }
    LaunchedEffect(hasPersistentTopOverlay) {
        if (!hasPersistentTopOverlay) {
            topOverlayHeightPx = 0
        }
    }
    val rawTopOverlayClearanceDp = dev.keycode.app.ui.components.resolveChatTopOverlayClearanceDp(
        hasPersistentOverlay = hasPersistentTopOverlay,
        measuredOverlayHeightDp = with(density) { topOverlayHeightPx.toDp().value },
    ).dp
    val animatedTopOverlayClearanceDp by animateDpAsState(
        targetValue = rawTopOverlayClearanceDp,
        animationSpec = tween(durationMillis = 160),
        label = "chat-top-overlay-clearance",
    )
    val effectiveTopBarHeightDp = topBarHeightDp + animatedTopOverlayClearanceDp

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .then(if (useSharedShellBackdrop) Modifier else Modifier.background(palette.canvas)),
    ) {
        // 底层内容区：仅在开启实时玻璃模糊且未复用共享底布时被 chatBackdrop 捕获，半透明模式跳过额外全屏离屏拷贝。
        val captureChatBackdrop =
            !useSharedShellBackdrop &&
                dev.keycode.app.ui.components.LocalGlassMaterialMode.current !=
                dev.keycode.app.data.GlassMaterialMode.TRANSLUCENT
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(if (captureChatBackdrop) Modifier.layerBackdrop(chatBackdrop) else Modifier)
                    .then(
                        when {
                            useSharedShellBackdrop -> Modifier
                            chatDslBackdrop != null -> Modifier.dslBackdropCanvas(
                                spec = chatDslBackdrop,
                                palette = palette,
                                isDark = palette.canvas.luminance() < 0.18f,
                            )
                            isBentoStudio -> Modifier.bentoMicroDotCanvas(
                                canvasColor = palette.canvas,
                                dotColor = palette.mutedText.copy(alpha = if (palette.canvas.luminance() < 0.18f) 0.14f else 0.12f),
                            )
                            hasChatPackWallpaper -> Modifier
                            else -> Modifier.ambientCanvas(palette)
                        },
                    )
                    .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars)),
        ) {
            if (!useSharedShellBackdrop && showChatWallpaperLayer) {
                dev.keycode.app.ui.components.ThemePackWallpaperLayer(
                    slot = dev.keycode.app.ui.theme.ThemePackSlot.CHAT_BG,
                    applyScrim = chatDslBackdrop?.kind != dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER,
                )
            }
            if (chatDslBackdrop?.kind == dev.keycode.app.ui.theme.DslBackdropKind.FEATHERED_TOP && hasChatPackWallpaper) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    0.22f to palette.canvas.copy(alpha = 0.86f),
                                    1f to palette.canvas.copy(alpha = 0.96f),
                                ),
                            ),
                        ),
                )
            }
            if (isZenManuscript) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    0.22f to palette.canvas.copy(alpha = 0.86f),
                                    1f to palette.canvas.copy(alpha = 0.94f),
                                ),
                            ),
                        ),
                )
            }
            ChatMessageStage(
                store = store,
                state = state,
                threadId = threadId,
                thread = thread,
                detail = detail,
                messages = messages,
                liveStream = liveStream,
                timelineItems = timelineItems,
                listState = listState,
                inputText = inputText,
                isPreloading = isPreloading,
                loadingError = loadingError,
                contentRevealState = contentRevealState,
                animatedFolioTopSafeState = animatedFolioTopSafeState,
                activeThemePack = activeThemePack,
                chatLayoutTokens = chatLayoutTokens,
                chatDsl = chatDsl,
                chatDslStage = chatDslStage,
                chatDslWatermark = chatDslWatermark,
                hasChatPackWallpaper = hasChatPackWallpaper,
                isInsetChatStage = isInsetChatStage,
                isFolioStage = isFolioStage,
                isRightThumbRail = isRightThumbRail,
                rightRailCollapsed = rightRailCollapsed,
                hasCollapsibleCanopy = hasCollapsibleCanopy,
                canopyNestedScroll = canopyNestedScroll,
                isActiveInShell = isActiveInShell,
                imeVisible = imeVisible,
                topBarHeightDp = effectiveTopBarHeightDp,
                bottomBarHeightDp = bottomBarHeightDp,
                isAgyThread = isAgyThread,
                currentDriver = currentDriver,
                workspaceCwd = workspaceCwd,
                hasMoreHistory = hasMoreHistory,
                remainingHistory = remainingHistory,
                isLoadingOlder = isLoadingOlder,
                liveSubagentsById = liveSubagentsById,
                runCodeOnHost = runCodeOnHost,
                openSubagentSheet = openSubagentSheet,
                addCitationChip = addCitationChip,
                loadOlder = loadOlder,
                onRetryLoading = {
                    loadingError = null
                    store.reconnectNow(threadId)
                    reloadNonce++
                },
                onOpenArtifact = { id -> openArtifactId = id },
                onPreviewAttachment = { att -> previewingAttachment = att },
                onQuoteText = { md -> quoteSourceMarkdown = md },
                onOpenFilePreview = { target -> quickPreviewFile = target },
                onOpenGit = onOpenGit,
                onOpenCheckpoints = { showCheckpointsSheet = true },
                onOpenContextSheet = { showContextSheet = true },
                onForkFromMessage = { msgId, preview -> forkTarget = msgId to preview },
                onRequestRevert = if (thread?.channelId == "agy-hub") ({ msgId: String, preview: String -> revertTarget = msgId to preview }) else null,
                onTriggerScrollToBottom = {
                    stickToBottom = true
                    forceScrollTrigger = SystemClock.uptimeMillis()
                },
                onDismissAttachDrawer = { dismissAttachDrawerNonce++ },
                onDismissOverlays = {
                    if (expandedCapsuleDrawer != ExpandedCapsuleDrawer.NONE) {
                        expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                    }
                    if (showWorkspaceMenu) {
                        showWorkspaceMenu = false
                    }
                    dismissAttachDrawerNonce++
                },
            )

            androidx.compose.animation.AnimatedVisibility(
                visible = isPreloading,
                enter = fadeIn(animationSpec = tween(durationMillis = 120)),
                exit = fadeOut(animationSpec = tween(durationMillis = 220)),
                label = "chat-preload",
            ) {
                ChatPreloadSkeleton(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(top = effectiveTopBarHeightDp, bottom = bottomBarHeightDp),
                    onRetry = {
                        loadingError = null
                        store.reconnectNow(threadId)
                        reloadNonce++
                    },
                )
            }
        }

        // 上层玻璃悬浮层：消费 chatBackdrop（或共享底布 backdrop），实现顶栏、回到底部按钮与输入框的实时模糊折射。
        val inheritedChatBackdrop = LocalLiquidBackdrop.current
        CompositionLocalProvider(
            LocalLiquidBackdrop provides if (useSharedShellBackdrop) inheritedChatBackdrop else if (captureChatBackdrop) chatBackdrop else null,
        ) {
            val chromeDark = palette.canvas.luminance() < 0.18f
            val navBarBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            val dockMaskBottomInset = if (imeVisible) 0.dp else navBarBottomDp

            // 顶部状态栏 + 单行悬浮顶栏（含 Swarm/Voice/伴随胶囊带）柔和遮罩（主题包壁纸或圆角内舱激活时跳过，防止遮挡圆角边沿）
            if (!hasChatPackWallpaper && !isInsetChatStage) {
                TopChromeEdgeMask(
                    height = effectiveTopBarHeightDp + 18.dp,
                    color = palette.canvas,
                    solidBottomDp = if (animatedTopOverlayClearanceDp > 0.5.dp) effectiveTopBarHeightDp - 2.dp else null,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            // 底部单层柔和 S 曲线羽化遮罩（BENTO_STUDIO、INSET_CARD 与非玻璃 DSL 表面跳过）
            val hideChatDockMask = isBentoStudio || isInsetChatStage ||
                (chatDsl != null && chatDsl.chat.composer.surface != dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS)
            if (!hideChatDockMask) {
                BottomDockRoundedMask(
                    height = when {
                        isFolioStage -> bottomBarHeightDp + dockMaskBottomInset + 8.dp
                        hasChatPackWallpaper -> bottomBarHeightDp * 0.72f + dockMaskBottomInset + 12.dp
                        else -> bottomBarHeightDp + dockMaskBottomInset + 28.dp
                    },
                    color = if (isFolioStage) palette.card else palette.canvas,
                    dark = chromeDark,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(imeInsets),
                )
            }

            LaunchedEffect(thread?.pendingRequest?.id) {
                if (thread?.pendingRequest != null) {
                    expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                    showWorkspaceMenu = false
                }
            }

            ChatScrollOverlay(
                state = listState,
                isStreaming = isStreaming,
                isRunning = isThreadBusy,
                suppressWorkingPill = hasPendingUiRequest,
                runningStartedAtIso = dev.keycode.app.ui.components.resolveThreadTimerStartIso(
                    runningStartedAt = thread?.runningStartedAt,
                    updatedAt = thread?.updatedAt,
                ),
                runningSubagentCount = subagentEntries.count { it.isRunning },
                queuedCount = daemonQueueItems.size + queuedForThread.size,
                onOpenSubagents = if (subagentEntries.isNotEmpty()) {
                    { expandedCapsuleDrawer = ExpandedCapsuleDrawer.SUBAGENTS }
                } else {
                    null
                },
                onAbort = if (isThreadBusy) {
                    {
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.abortThread(creds, threadId) }
                        }
                    }
                } else {
                    null
                },
                onJumpToBottom = {
                    stickToBottom = true
                    scope.launch { alignConversationToBottom(animate = true) }
                },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars))
                        .layout { measurable, constraints ->
                            val topPx = (
                                if (isFolioStage) effectiveTopBarHeightDp + animatedFolioTopSafeState.value else effectiveTopBarHeightDp
                            ).roundToPx().coerceAtLeast(0)
                            val bottomPx = bottomBarHeightDp.roundToPx().coerceAtLeast(0)
                            val innerMaxH = (constraints.maxHeight - topPx - bottomPx).coerceAtLeast(0)
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minHeight = constraints.minHeight.coerceAtMost(innerMaxH),
                                    maxHeight = innerMaxH,
                                ),
                            )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.placeRelative(0, topPx)
                            }
                        },
            )

            ChatTopChromeBar(
                state = state,
                thread = thread,
                agyModels = agyModels,
                isAgyThread = isAgyThread,
                isCliHarnessThread = isCliHarnessThread,
                currentDriver = currentDriver,
                activeThemePack = activeThemePack,
                chatDsl = chatDsl,
                isBentoStudio = isBentoStudio,
                isRightThumbRail = isRightThumbRail,
                isDrawerRoot = isDrawerRoot,
                attentionCount = attentionCount,
                workspaceArtifactsCount = workspaceArtifacts.size,
                showWorkspaceMenu = showWorkspaceMenu,
                canopyCollapsed = canopyCollapsed,
                onTopBarHeightChanged = { h ->
                    ChatChromeHeightCache.setTop(chromeHeightKey, h)
                    if (topBarHeightPx != h) {
                        topBarHeightPx = h
                    }
                },
                onOpenDrawer = onOpenDrawer,
                onBack = onBack,
                onOpenThreadInfo = { showThreadInfoSheet = true },
                onToggleWorkspaceMenu = { showWorkspaceMenu = !showWorkspaceMenu },
                onToggleCanopyCollapsed = { canopyCollapsed = !canopyCollapsed },
                modifier = Modifier.align(Alignment.TopCenter),
            )

            // agy / Pi 实时子代理列表轮询：同步真实后台 running/completed 状态，并自动发现 swarm / workflow / 嵌套子代理
            LaunchedEffect(threadId, supportsSubagents, isThreadBusy, toolSubagentEntries.size, isActiveInShell) {
                if (!isActiveInShell) return@LaunchedEffect
                if (!supportsSubagents) {
                    liveSubagents = emptyList()
                    return@LaunchedEffect
                }
                withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
                while (true) {
                    val creds = store.currentCreds() ?: break
                    val fetched = runCatching { store.api.fetchAgySubagents(creds, threadId) }.getOrNull()
                    if (fetched != null) {
                        liveSubagents = fetched.subagents
                    } else {
                        // 旧版 Daemon 尚无 /subagents 接口时静默降级为工具调用提取，不重试刷日志
                        break
                    }
                    val anySubagentRunning = fetched.subagents.any { it.status == "running" }
                    if (isThreadBusy || anySubagentRunning) {
                        kotlinx.coroutines.delay(3_000L)
                    } else {
                        break
                    }
                }
            }

            val hasVisibleCapsuleDrawer = when (expandedCapsuleDrawer) {
                ExpandedCapsuleDrawer.TODO -> todos.isNotEmpty()
                ExpandedCapsuleDrawer.SUBAGENTS -> subagentEntries.isNotEmpty()
                ExpandedCapsuleDrawer.QUEUE -> queuedForThread.isNotEmpty() || daemonQueueItems.isNotEmpty()
                ExpandedCapsuleDrawer.QUOTA -> agyAccountInfo != null
                ExpandedCapsuleDrawer.NONE -> false
            }
            LaunchedEffect(expandedCapsuleDrawer, hasVisibleCapsuleDrawer) {
                if (expandedCapsuleDrawer != ExpandedCapsuleDrawer.NONE && !hasVisibleCapsuleDrawer) {
                    expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                }
            }
            if (hasVisibleCapsuleDrawer) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = { expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE },
                                )
                            },
                )
            }

            var hostProcessReport by remember { mutableStateOf<ProcessReportResponse?>(null) }
            var recyclingProcesses by remember { mutableStateOf(false) }
            val refreshHostProcesses: () -> Unit = {
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching { store.api.fetchProcessReport(creds) }
                        .onSuccess { hostProcessReport = it }
                }
            }
            val recycleIdleHostProcesses: () -> Unit = {
                if (!recyclingProcesses) {
                    scope.launch {
                        val creds = store.currentCreds() ?: return@launch
                        recyclingProcesses = true
                        runCatching { store.api.recycleProcesses(creds) }
                            .onSuccess { res ->
                                val mb = res.reclaimedRssBytes / (1024.0 * 1024.0)
                                val msg = if (res.recycledSessions > 0) {
                                    String.format(
                                        java.util.Locale.US,
                                        "已回收 %d 个空闲会话（释放约 %.0f MB）",
                                        res.recycledSessions,
                                        mb,
                                    )
                                } else {
                                    "当前无空闲常驻进程需要回收"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                runCatching { store.api.fetchProcessReport(creds) }
                                    .onSuccess { hostProcessReport = it }
                            }
                            .onFailure { err ->
                                Toast.makeText(context, err.message ?: "回收宿主机进程失败", Toast.LENGTH_SHORT).show()
                            }
                        recyclingProcesses = false
                    }
                }
            }
            LaunchedEffect(expandedCapsuleDrawer) {
                if (expandedCapsuleDrawer == ExpandedCapsuleDrawer.SUBAGENTS) {
                    val creds = store.currentCreds() ?: return@LaunchedEffect
                    runCatching { store.api.fetchProcessReport(creds) }
                        .onSuccess { hostProcessReport = it }
                }
            }

            // 右侧边缘统一弹出式侧边栏（待办 Todo + 子代理 & 宿主机进程回收）：
            // 支持上下自由拖动停靠记忆、滚动/闲置自动缩成极细贴边条、全完成彻底隐藏开关与双页签切换
            // 全渠道统一采用与 Agy Hub 一致的内联 StepPlan 卡片呈现待办，右侧悬浮抽屉仅保留子代理面板避免双份重复。
            val hasInlinePlanHost = timelineItems.any { it is ChatTimelineItem.AssistantTurn }
            val sideOverlayTodos = if (thread?.channelId == "agy-hub" || hasInlinePlanHost) emptyList() else todos
            if (sideOverlayTodos.isNotEmpty() || subagentEntries.isNotEmpty()) {
                dev.keycode.app.ui.components.SideTodoPopoutOverlay(
                    todos = sideOverlayTodos,
                    subagents = subagentEntries,
                    expandedTab = if (sideOverlayTodos.isEmpty() && expandedCapsuleDrawer == ExpandedCapsuleDrawer.TODO) ExpandedCapsuleDrawer.SUBAGENTS else expandedCapsuleDrawer,
                    onSelectTab = { expandedCapsuleDrawer = it },
                    observeChatScrollingBus = true,
                    savedVerticalBias = state.preferences.sideTodoVerticalBias,
                    onSaveVerticalBias = { bias ->
                        scope.launch { store.prefs.setSideTodoVerticalBias(bias) }
                    },
                    hideWhenAllDone = state.preferences.hideCompletedSideTodo,
                    onToggleHideWhenAllDone = { enabled ->
                        scope.launch { store.prefs.setHideCompletedSideTodo(enabled) }
                    },
                    hideSubagentsWhenAllDone = state.preferences.hideCompletedSideSubagents,
                    onToggleHideSubagentsWhenAllDone = { enabled ->
                        scope.launch { store.prefs.setHideCompletedSideSubagents(enabled) }
                    },
                    processReport = hostProcessReport,
                    recyclingProcesses = recyclingProcesses,
                    onRefreshProcesses = refreshHostProcesses,
                    onRecycleIdleProcesses = recycleIdleHostProcesses,
                    onOpenSubagent = openSubagentSheet,
                    onCollapse = {
                        if (expandedCapsuleDrawer == ExpandedCapsuleDrawer.TODO ||
                            expandedCapsuleDrawer == ExpandedCapsuleDrawer.SUBAGENTS
                        ) {
                            expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(4f)
                        .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars))
                        .padding(top = effectiveTopBarHeightDp, bottom = bottomBarHeightDp),
                )
            }

            // 右侧竖栏骨架（ATELIER_RAIL）：右缘拇指黄金区可折叠竖排快捷条
            if (isRightThumbRail) {
                ChatRightAtelierRail(
                    collapsed = rightRailCollapsed,
                    chromeDark = chromeDark,
                    onExpand = { rightRailCollapsed = false },
                    onCollapse = { rightRailCollapsed = true },
                    onToggleWorkspaceMenu = { showWorkspaceMenu = !showWorkspaceMenu },
                    onOpenFiles = { onOpenFiles(threadId) },
                    onOpenGit = { onOpenGit(threadId) },
                    onOpenTerminal = { showBashSheet = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .zIndex(3f)
                        .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars))
                        .padding(
                            end = if (rightRailCollapsed) 0.dp else 8.dp,
                            bottom = bottomBarHeightDp + 12.dp,
                        ),
                )
            }

            val lastCompletedTurn = (timelineItems.lastOrNull() as? ChatTimelineItem.AssistantTurn)
                ?.takeIf { !it.isStreaming && !isThreadBusy && !freshSessionArmed }
            var hubFeedPost by remember(threadId) { mutableStateOf<dev.keycode.app.data.HubFeedPost?>(null) }
            LaunchedEffect(threadId, thread?.channelId, lastCompletedTurn?.id, isActiveInShell) {
                if (!isActiveInShell) return@LaunchedEffect
                if (thread?.channelId != "agy-hub" || lastCompletedTurn == null) {
                    hubFeedPost = null
                    return@LaunchedEffect
                }
                val creds = store.currentCreds() ?: return@LaunchedEffect
                withTimeoutOrNull(650L) { motionScheduler.awaitIdle() }
                hubFeedPost = runCatching {
                    store.api.fetchHubFeedPost(creds, threadId)
                }.getOrNull()
            }
            val nextStepSuggestions = remember(
                lastCompletedTurn?.id,
                lastCompletedTurn?.finalAnswerText,
                lastCompletedTurn?.totalToolCalls,
                lastCompletedTurn?.failedToolCount,
                hubFeedPost,
            ) {
                if (lastCompletedTurn == null) {
                    emptyList()
                } else {
                    val localFallback = NextStepExtractor.extractContextual(
                        finalAnswerText = lastCompletedTurn.finalAnswerText,
                        toolCalls = lastCompletedTurn.steps.flatMap { it.toolCalls },
                        failedToolCount = lastCompletedTurn.failedToolCount,
                    )
                    dev.keycode.app.ui.components.mergeHubFeedNextStepSuggestions(
                        post = hubFeedPost,
                        fallback = localFallback,
                    )
                }
            }

            val insetStageSpec = if (isInsetChatStage) chatDslStage else null
            val insetScrimFill = if (insetStageSpec != null) {
                (if (chromeDark) insetStageSpec.darkFillArgb ?: insetStageSpec.fillArgb
                else insetStageSpec.fillArgb ?: insetStageSpec.darkFillArgb)
                    ?.let(::Color) ?: palette.cardAlt
            } else {
                palette.canvas
            }
            val skipBottomFrostedScrim = isBentoStudio ||
                (hasChatPackWallpaper && chatDslBackdrop?.kind == dev.keycode.app.ui.theme.DslBackdropKind.CLEAN_WALLPAPER)
            if (!skipBottomFrostedScrim) {
                val insetClipMod = if (insetStageSpec != null) {
                    Modifier
                        .padding(horizontal = insetStageSpec.insetHorizontalDp.dp)
                        .clip(
                            RoundedCornerShape(
                                bottomStart = insetStageSpec.cornerDp.dp,
                                bottomEnd = insetStageSpec.cornerDp.dp,
                            ),
                        )
                } else {
                    Modifier
                }
                ChatBottomDockFrostedScrim(
                    baseColor = insetScrimFill,
                    dark = chromeDark,
                    backdrop = if (captureChatBackdrop) chatBackdrop else null,
                    bottomBarHeightDp = bottomBarHeightDp,
                    imeInsets = imeInsets,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .then(insetClipMod),
                )
            }

            ChatBottomDockContainer(
                store = store,
                state = state,
                scope = scope,
                threadId = threadId,
                thread = thread,
                detail = detail,
                messagesSize = messages.size,
                inputText = inputText,
                promptSuggestions = nextStepSuggestions,
                promptSuggestionKey = lastCompletedTurn?.id,
                pendingAttachments = pendingAttachments,
                pendingCitations = pendingCitations,
                stagedImageBytes = stagedImageBytes,
                todos = todos,
                subagentEntries = subagentEntries,
                queuedForThread = queuedForThread,
                daemonQueueItems = daemonQueueItems,
                onDaemonQueueItemsChange = { daemonQueueItems = it },
                expandedCapsuleDrawer = expandedCapsuleDrawer,
                onExpandedCapsuleDrawerChange = { expandedCapsuleDrawer = it },
                freshSessionArmed = freshSessionArmed,
                onFreshSessionArmedChange = { freshSessionArmed = it },
                compactBeforeSendArmed = compactBeforeSendArmed,
                onCompactBeforeSendArmedChange = { compactBeforeSendArmed = it },
                agyAccountInfo = agyAccountInfo,
                agyModels = agyModels,
                onAgyModelsChange = { agyModels = it },
                agyModes = agyModes,
                agySandboxAvailable = agySandboxAvailable,
                isAgyThread = isAgyThread,
                isCliHarnessThread = isCliHarnessThread,
                supportsHarnessModes = supportsHarnessModes,
                canCompact = canCompact,
                currentChannel = currentChannel,
                currentDriver = currentDriver,
                isThreadBusy = isThreadBusy,
                activeThemePack = activeThemePack,
                chatDslStage = chatDslStage,
                isInsetChatStage = isInsetChatStage,
                attachOverlayExtraHeightPx = attachOverlayExtraHeightPx,
                dismissAttachDrawerNonce = dismissAttachDrawerNonce,
                hostProcessReport = hostProcessReport,
                recyclingProcesses = recyclingProcesses,
                stashedDrafts = stashedDrafts,
                onStashedDraftsChange = { stashedDrafts = it },
                onSentHistoryChange = { sentHistory = it },
                onBottomBarHeightChanged = { baseHeightPx ->
                    ChatChromeHeightCache.setBottom(chromeHeightKey, baseHeightPx)
                    if (bottomBarHeightPx != baseHeightPx) {
                        bottomBarHeightPx = baseHeightPx
                    }
                },
                onTriggerScrollToBottom = {
                    stickToBottom = true
                    forceScrollTrigger = SystemClock.uptimeMillis()
                },
                onRetryLoading = {
                    loadingError = null
                    store.reconnectNow(threadId)
                    reloadNonce++
                },
                onOpenSubagent = openSubagentSheet,
                onOpenSwarmBoard = if (hasLiveSwarm || isSwarmCapableThread) ({
                    swarmSheetTarget = null
                    showSwarmBoardSheet = true
                }) else null,
                onShowAgyQuotaSheet = { showAgyQuotaSheet = true },
                onShowModelPicker = { showModelPicker = true },
                onShowContextSheet = { showContextSheet = true },
                onShowPromptStashSheet = { showPromptStashSheet = true },
                onAnnotateAttachment = { att -> annotatingAttachment = att },
                onPreviewAttachment = { att -> previewingAttachment = att },
                onOpenGit = onOpenGit,
                onOpenFiles = onOpenFiles,
                onOpenWebParse = { prefill ->
                    webParseUrlPrefill = prefill.orEmpty()
                    showWebParseUrlDialog = true
                },
                onLaunchWebParse = { url -> launchWebParse(url) },
                onRefreshProcesses = refreshHostProcesses,
                onRecycleIdleProcesses = recycleIdleHostProcesses,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(if (hasPendingUiRequest) 5f else 2f)
                    .padding(top = effectiveTopBarHeightDp + 4.dp)
                    .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars)),
            )

            // 右上角工作区拓展悬浮菜单（位于顶层 Z 轴，承接产物 / 文件 / Git / 终端 / 浏览器 / 快照 / 分叉 / 能力 / 返回主页）
            ChatWorkspaceExtensionOverlay(
                visible = showWorkspaceMenu,
                topOffsetDp = topBarHeightDp + 4.dp,
                dark = chromeDark,
                artifactCount = workspaceArtifacts.size,
                shortBranch = thread?.branch?.takeIf { it.isNotBlank() && it.length <= 14 },
                isAgyThread = isAgyThread,
                isWorktreeThread = thread?.worktreePath != null,
                onWorktreeAction = {
                    if (thread?.worktreePath != null) {
                        (onOpenGitWorktrees ?: onOpenGit)(threadId)
                    } else {
                        showWorktreeHandoffDialog = true
                    }
                },
                onDismiss = { showWorkspaceMenu = false },
                onOpenArtifacts = {
                    showArtifactLibrary = true
                    scope.launch {
                        artifactsLoading = true
                        store.loadArtifacts(workspaceCwd = workspaceCwd)
                        artifactsLoading = false
                    }
                },
                onOpenFiles = { onOpenFiles(threadId) },
                onOpenGit = { onOpenGit(threadId) },
                onOpenTerminal = { showBashSheet = true },
                onOpenBrowser = {
                    browserSession.openStartPage()
                },
                onOpenCheckpoints = { showCheckpointsSheet = true },
                onForkThread = { forkTarget = null to "" },
                onHandoffToHost = { showThreadHandoffSheet = true },
                onOpenSearchInThread = { showInThreadSearch = true },
                bookmarkCount = threadBookmarkIds.size,
                onOpenBookmarks = { showBookmarksSheet = true },
                onExportMarkdown = { showExportMarkdownDialog = true },
                onOpenBattleMode = if (thread?.channelId == "agy-hub") ({
                    battleInitialPrompt = inputText.value
                    showBattleArenaSheet = true
                }) else null,
                onOpenVoiceCall = if (thread?.channelId == "agy-hub") ({
                    showVoiceCallSheet = true
                }) else null,
                voiceCallActive = voiceCallUiState.isLive,
                onOpenSwarmBoard = if (
                    thread?.channelId == "agy-hub" ||
                    thread?.swarmSummary != null ||
                    (thread?.engine == "agy" && !thread.agySessionId.isNullOrBlank())
                ) ({
                    swarmSheetTarget = null
                    showSwarmBoardSheet = true
                }) else null,
                swarmBadge = when {
                    liveSwarmHasAlert -> "!"
                    liveSwarmWorking > 0 -> "$liveSwarmWorking"
                    hasLiveSwarm && liveSwarmTotal > 0 -> "$liveSwarmTotal"
                    else -> null
                },
                swarmActive = liveSwarmActive,
                swarmHasAlert = liveSwarmHasAlert,
                onOpenSideQuestions = if (thread?.channelId == "agy-hub") ({
                    sideQuestionInitialId = null
                    sideQuestionDraft = ""
                    showSideQuestionSheet = true
                }) else null,
                onOpenHubTerminal = if (thread?.channelId == "agy-hub") ({
                    showHubTerminalSheet = true
                }) else null,
                onOpenChapters = if (thread?.channelId == "agy-hub") ({
                    showChapterNavigatorSheet = true
                }) else null,
                onOpenArtifactSnapshots = if (thread?.channelId == "agy-hub") ({
                    showArtifactSnapshotsSheet = true
                }) else null,
                onOpenAgyCapabilities = { showAgyCapabilitiesSheet = true },
                onReturnHome = { (onReturnHome ?: onBack)() },
            )

            // Wave P6-2: 会话内搜索定位浮条
            val inThreadSearchMatches = remember(timelineItems, inThreadSearchQuery, showInThreadSearch) {
                if (!showInThreadSearch) emptyList() else findTimelineSearchMatchIndices(timelineItems, inThreadSearchQuery)
            }
            fun jumpToSearchMatch(targetCursor: Int) {
                if (inThreadSearchMatches.isEmpty()) return
                val size = inThreadSearchMatches.size
                val normalized = ((targetCursor % size) + size) % size
                inThreadSearchCursor = normalized
                val targetListIdx = inThreadSearchMatches[normalized] + if (hasMoreHistory) 1 else 0
                stickToBottom = false
                scope.launch {
                    programmaticScroll = true
                    try {
                        listState.animateScrollToItem(targetListIdx)
                    } finally {
                        programmaticScroll = false
                    }
                }
            }
            BackHandler(enabled = isActiveInShell && showInThreadSearch) {
                showInThreadSearch = false
                inThreadSearchQuery = ""
                inThreadSearchCursor = 0
            }
            LaunchedEffect(isActiveInShell) {
                if (!isActiveInShell) {
                    withTimeoutOrNull(450L) { motionScheduler.awaitIdle() }
                    showWorkspaceMenu = false
                    showInThreadSearch = false
                    showThreadInfoSheet = false
                    expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                }
            }
            LaunchedEffect(threadId, initialSearchQuery, isActiveInShell) {
                if (!isActiveInShell) return@LaunchedEffect
                val q = initialSearchQuery?.trim().orEmpty()
                if (q.isNotEmpty()) {
                    showInThreadSearch = true
                    inThreadSearchQuery = q
                    inThreadSearchCursor = 0
                    onInitialSearchConsumed()
                }
            }
            LaunchedEffect(showInThreadSearch, isActiveInShell) {
                if (isActiveInShell && showInThreadSearch && inThreadSearchQuery.isEmpty()) {
                    runCatching { inThreadSearchFocusRequester.requestFocus() }
                }
            }
            LaunchedEffect(showInThreadSearch, inThreadSearchQuery, inThreadSearchMatches.size) {
                if (!showInThreadSearch) return@LaunchedEffect
                if (inThreadSearchMatches.isEmpty()) {
                    inThreadSearchCursor = 0
                } else {
                    val nextCursor = inThreadSearchCursor.coerceIn(0, inThreadSearchMatches.lastIndex)
                    inThreadSearchCursor = nextCursor
                    val targetListIdx = inThreadSearchMatches[nextCursor] + if (hasMoreHistory) 1 else 0
                    stickToBottom = false
                    programmaticScroll = true
                    try {
                        listState.animateScrollToItem(targetListIdx)
                    } finally {
                        programmaticScroll = false
                    }
                }
            }
            AnimatedVisibility(
                visible = showInThreadSearch,
                enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { -it / 2 },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(150)) { -it / 2 },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topBarHeightDp + 6.dp, start = 14.dp, end = 14.dp)
                    .zIndex(6f),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.card.copy(alpha = 0.97f),
                    shadowElevation = 6.dp,
                    border = BorderStroke(0.75.dp, palette.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (inThreadSearchQuery.isEmpty()) {
                                Text(
                                    text = "在当前会话内搜索消息、思考或工具输出…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = inThreadSearchQuery,
                                onValueChange = {
                                    inThreadSearchQuery = it
                                    inThreadSearchCursor = 0
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                                cursorBrush = SolidColor(palette.accent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(inThreadSearchFocusRequester),
                            )
                        }
                        if (inThreadSearchQuery.isNotBlank()) {
                            val matchCount = inThreadSearchMatches.size
                            val counterText = if (matchCount == 0) "0/0" else "${inThreadSearchCursor + 1}/$matchCount"
                            Text(
                                text = counterText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (matchCount > 0) palette.accent else palette.danger,
                            )
                        }
                        IconButton(
                            enabled = inThreadSearchMatches.isNotEmpty(),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                jumpToSearchMatch(inThreadSearchCursor - 1)
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "上一条匹配",
                                tint = if (inThreadSearchMatches.isNotEmpty()) palette.foreground else palette.mutedText.copy(alpha = 0.4f),
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            enabled = inThreadSearchMatches.isNotEmpty(),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                jumpToSearchMatch(inThreadSearchCursor + 1)
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "下一条匹配",
                                tint = if (inThreadSearchMatches.isNotEmpty()) palette.foreground else palette.mutedText.copy(alpha = 0.4f),
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                showInThreadSearch = false
                                inThreadSearchQuery = ""
                                inThreadSearchCursor = 0
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭搜索",
                                tint = palette.mutedText,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }

            // Milestone 5 + P2-3 + Swarm: unified TopCenter overlay column (Voice mini pill + Live Swarm pill + Companion strip) — zero Z-overlap
            if (showTopOverlayBand) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topBarHeightDp + 2.dp)
                        .onSizeChanged { size ->
                            if (size.height != topOverlayHeightPx) {
                                topOverlayHeightPx = size.height
                            }
                        }
                        .zIndex(4f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (showVoiceTopPill) {
                        dev.keycode.app.ui.components.HubVoiceCallMiniPill(
                            uiState = voiceCallUiState,
                            onExpand = { showVoiceCallSheet = true },
                            onToggleMute = { voiceController.toggleMute() },
                            onHangup = { voiceController.stopCall(keepTranscript = true) },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    if (showSwarmTopPill) {
                        val swarmPillTone = when {
                            liveSwarmErrorAlert -> palette.danger
                            liveSwarmQuotaAlert || liveSwarmStallAlert -> palette.warning
                            liveSwarmActive -> palette.success
                            else -> palette.accent
                        }
                        val swarmPillLabel = when {
                            liveSwarmWorking > 0 && liveSwarmHasAlert -> "蜂群 · $liveSwarmWorking/$liveSwarmTotal 运行中 · 有告警"
                            liveSwarmWorking > 0 -> "蜂群 · $liveSwarmWorking/$liveSwarmTotal 运行中"
                            liveSwarmQuotaAlert -> "蜂群 · 额度受限"
                            liveSwarmErrorAlert -> "蜂群 · 成员报错"
                            liveSwarmStallAlert -> "蜂群 · 检测到停滞"
                            liveSwarmNeedsYou -> "蜂群 · 待处理"
                            liveSwarmTotal > 0 && liveSwarmHeadSeq > 0 -> "蜂群 · $liveSwarmTotal 成员 · #$liveSwarmHeadSeq"
                            liveSwarmTotal > 0 -> "蜂群 · $liveSwarmTotal 成员"
                            liveSwarmHeadSeq > 0 -> "蜂群看板 · #$liveSwarmHeadSeq"
                            else -> "蜂群看板"
                        }
                        Surface(
                            onClick = {
                                swarmSheetTarget = null
                                showSwarmBoardSheet = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = palette.card.copy(alpha = 0.94f),
                            border = BorderStroke(
                                0.75.dp,
                                if (liveSwarmActive || liveSwarmHasAlert) swarmPillTone.copy(alpha = 0.48f) else palette.hairline,
                            ),
                            shadowElevation = 2.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (liveSwarmActive) {
                                    dev.keycode.app.ui.components.RunningPulse(color = swarmPillTone, size = 7.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Groups,
                                        contentDescription = null,
                                        tint = swarmPillTone,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = swarmPillLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (liveSwarmActive || liveSwarmHasAlert) palette.foreground else palette.secondaryText,
                                )
                            }
                        }
                    }
                    if (showCompanionTopStrip) {
                        dev.keycode.app.ui.components.ChatCompanionStrip(
                            items = companionChips,
                            onTapSubagent = { childId -> openSubagentSheet(childId) },
                            onTapSideQuestion = { sideId ->
                                sideQuestionInitialId = sideId
                                sideQuestionDraft = ""
                                showSideQuestionSheet = true
                            },
                        )
                    }
                }
            }
        }
    }

    if (isActiveInShell) {
    if (showVoiceCallSheet && thread?.channelId == "agy-hub") {
        dev.keycode.app.ui.components.HubVoiceCallSheet(
            threadTitle = if (voiceCallUiState.isLive && voiceCallUiState.activeThreadTitle.isNotBlank()) {
                voiceCallUiState.activeThreadTitle
            } else {
                thread.title
            },
            uiState = voiceCallUiState,
            voices = voiceHealth?.voices.orEmpty(),
            hubVoiceReady = voiceHealth?.ready ?: true,
            serverSupportsOpus = serverSupportsVoiceOpus,
            onSelectVoice = { voiceController.selectVoice(it) },
            onSelectSpeed = { voiceController.setPlaybackSpeed(it) },
            onToggleLowBandwidth = { enabled ->
                voiceController.setLowBandwidthOpus(enabled)
                scope.launch { store.prefs.setHubVoiceLowBandwidth(enabled) }
            },
            onToggleDsp = { enabled ->
                voiceController.setDspEnabled(enabled)
                scope.launch { store.prefs.setHubVoiceDsp(enabled) }
            },
            onStartCall = requestStartVoiceCall,
            onHangup = { voiceController.stopCall(keepTranscript = true) },
            onToggleMute = { voiceController.toggleMute() },
            onToggleSpeaker = { voiceController.toggleSpeaker() },
            onSendText = { voiceController.sendTextTranscript(it) },
            onMinimize = { showVoiceCallSheet = false },
            onDismiss = { showVoiceCallSheet = false },
        )
    }

    if (showSwarmBoardSheet && thread != null) {
        HubSwarmBoardSheet(
            store = store,
            threadId = threadId,
            initialTarget = swarmSheetTarget,
            onOpenMemberTranscript = { member ->
                showSwarmBoardSheet = false
                if (member.conversationId.isNotBlank()) {
                    openSubagentSheet(member.conversationId)
                }
            },
            onInsertSwarmPrompt = { cmd ->
                inputText.value = if (inputText.value.isBlank()) cmd else "$cmd${inputText.value}"
                showSwarmBoardSheet = false
                swarmSheetTarget = null
            },
            onSelectRecentSwarm = { sw ->
                val matched = (state.threads + state.archivedThreads).firstOrNull {
                    it.agySessionId.equals(sw.coordinatorConvId, ignoreCase = true) ||
                        it.id.equals(sw.coordinatorConvId, ignoreCase = true)
                }
                if (matched != null) {
                    showSwarmBoardSheet = false
                    swarmSheetTarget = null
                    if (onOpenThread != null) {
                        onOpenThread(matched.id)
                    } else {
                        store.requestOpenThreadInShell(matched.id)
                        onBack()
                    }
                    true
                } else {
                    false
                }
            },
            onDismiss = {
                showSwarmBoardSheet = false
                swarmSheetTarget = null
            },
        )
    }

    if (showSideQuestionSheet && thread?.channelId == "agy-hub") {
        HubSideQuestionSheet(
            store = store,
            threadId = threadId,
            initialSideId = sideQuestionInitialId,
            initialDraft = sideQuestionDraft,
            onInsertToMainComposer = { snippet ->
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n\n$snippet"
                showHubTerminalSheet = false
            },
            onDismiss = {
                showSideQuestionSheet = false
                sideQuestionInitialId = null
            },
        )
    }

    if (showHubTerminalSheet && thread?.channelId == "agy-hub") {
        HubTerminalSheet(
            store = store,
            threadId = threadId,
            onQuoteToChat = { snippet ->
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n$snippet"
            },
            onAskSideQuestion = { prompt ->
                sideQuestionInitialId = null
                sideQuestionDraft = prompt
                showSideQuestionSheet = true
            },
            onDismiss = { showHubTerminalSheet = false },
        )
    }

    if (showChapterNavigatorSheet && thread?.channelId == "agy-hub") {
        HubChapterNavigatorSheet(
            store = store,
            threadId = threadId,
            onJumpToMessageId = { targetMsgId ->
                val idx = timelineItems.indexOfFirst { item ->
                    when (item) {
                        is ChatTimelineItem.UserMessage -> item.message.id == targetMsgId
                        is ChatTimelineItem.AssistantTurn -> item.id == targetMsgId || item.steps.any { it.id == targetMsgId }
                        else -> false
                    }
                }
                if (idx >= 0) {
                    val headerOffset = if (hasMoreHistory) 1 else 0
                    stickToBottom = false
                    scope.launch {
                        listState.animateScrollToItem(idx + headerOffset)
                    }
                }
            },
            onDismiss = { showChapterNavigatorSheet = false },
        )
    }

    if (showArtifactSnapshotsSheet && thread?.channelId == "agy-hub") {
        HubArtifactSnapshotsSheet(
            store = store,
            threadId = threadId,
            onDismiss = { showArtifactSnapshotsSheet = false },
        )
    }

    if (showThreadInfoSheet && thread != null) {
        val activeModelsForInfo = when {
            isAgyThread -> agyModels
            isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
            else -> state.models
        }
        val activeModelObjForInfo = remember(thread.provider, thread.modelId, activeModelsForInfo) {
            dev.keycode.app.ui.components.findMatchingModelDescriptor(
                activeModelsForInfo,
                thread.provider,
                thread.modelId,
            )
        }
        val infoModelLabel = remember(activeModelObjForInfo, thread.modelId) {
            val raw = activeModelObjForInfo?.name?.takeIf(String::isNotBlank)
                ?: dev.keycode.app.ui.components.stripModelThinkingSuffix(thread.modelId)?.takeIf(String::isNotBlank)
                ?: thread.modelId?.takeIf(String::isNotBlank)
            raw?.let { dev.keycode.app.ui.components.formatCleanModelName(it, activeModelObjForInfo?.id ?: thread.modelId) }
        }
        dev.keycode.app.ui.components.ChatThreadInfoSheet(
            thread = thread,
            currentDriver = currentDriver,
            modelLabel = infoModelLabel,
            messageCount = messages.size,
            onRenameTitle = { nextTitle ->
                runCatching {
                    val creds = store.currentCreds() ?: throw IllegalStateException("尚未连接主机")
                    val updated = store.api.patchThread(creds, thread.id, title = nextTitle)
                    store.applyLocalModelThinkingUpdate(threadId = thread.id, updatedThread = updated)
                    store.refreshBootstrap()
                }
            },
            onAiSummarizeTitle = {
                runCatching {
                    val creds = store.currentCreds() ?: throw IllegalStateException("尚未连接主机")
                    val res = store.api.summarizeThreadTitle(creds, thread.id, dryRun = true)
                    res.title to res.fallbackReason
                }
            },
            onTogglePin = {
                runCatching {
                    val creds = store.currentCreds() ?: throw IllegalStateException("尚未连接主机")
                    val nextPinned = thread.pinnedAt == null
                    val updated = store.api.patchThread(creds, thread.id, pinned = nextPinned)
                    store.applyLocalModelThinkingUpdate(threadId = thread.id, updatedThread = updated)
                    store.refreshBootstrap()
                    nextPinned
                }
            },
            onScrollToTop = {
                stickToBottom = false
                scope.launch {
                    programmaticScroll = true
                    try {
                        listState.animateScrollToItem(0)
                    } finally {
                        programmaticScroll = false
                    }
                }
            },
            onOpenSearch = { showInThreadSearch = true },
            onOpenFiles = { onOpenFiles(threadId) },
            onOpenGit = {
                if (thread.worktreePath != null) {
                    (onOpenGitWorktrees ?: onOpenGit)(threadId)
                } else {
                    onOpenGit(threadId)
                }
            },
            onOpenContextSheet = { showContextSheet = true },
            onOpenChapters = if (thread.channelId == "agy-hub") ({ showChapterNavigatorSheet = true }) else null,
            onForkThread = { forkTarget = null to "" },
            onExportMarkdown = { showExportMarkdownDialog = true },
            onDismiss = { showThreadInfoSheet = false },
        )
    }


    ChatScreenModalsHost(
        store = store,
        state = state,
        scope = scope,
        threadId = threadId,
        thread = thread,
        detail = detail,
        messages = messages,
        liveStream = liveStream,
        liveSubagents = liveSubagents,
        agyModels = agyModels,
        onAgyModelsChange = { agyModels = it },
        isAgyThread = isAgyThread,
        isCliHarnessThread = isCliHarnessThread,
        supportsHarnessModes = supportsHarnessModes,
        agyModes = agyModes,
        agySandboxAvailable = agySandboxAvailable,
        canCompact = canCompact,
        currentDriver = currentDriver,
        workspaceCwd = workspaceCwd,
        workspaceArtifacts = workspaceArtifacts,
        artifactsLoading = artifactsLoading,
        onArtifactsLoadingChange = { artifactsLoading = it },
        scopedPreviewToken = scopedPreviewToken,
        browserSession = browserSession,
        inputText = inputText,
        pendingAttachments = pendingAttachments,
        stagedImageBytes = stagedImageBytes,
        showModelPicker = showModelPicker,
        onShowModelPickerChange = { showModelPicker = it },
        openSubagent = openSubagent,
        onOpenSubagentChange = { openSubagent = it },
        showContextSheet = showContextSheet,
        onShowContextSheetChange = { showContextSheet = it },
        showAgyCapabilitiesSheet = showAgyCapabilitiesSheet,
        onShowAgyCapabilitiesSheetChange = { showAgyCapabilitiesSheet = it },
        showEngineSheet = showEngineSheet,
        onShowEngineSheetChange = { showEngineSheet = it },
        showAgyQuotaSheet = showAgyQuotaSheet,
        onShowAgyQuotaSheetChange = { showAgyQuotaSheet = it },
        showBashSheet = showBashSheet,
        onShowBashSheetChange = { showBashSheet = it },
        showWebParseUrlDialog = showWebParseUrlDialog,
        onShowWebParseUrlDialogChange = { showWebParseUrlDialog = it },
        webParseUrlPrefill = webParseUrlPrefill,
        webParseActiveUrl = webParseActiveUrl,
        webParseLoading = webParseLoading,
        webParseResult = webParseResult,
        webParseError = webParseError,
        onDismissWebParseDialog = {
            webParseActiveUrl = null
            webParseLoading = false
            webParseResult = null
            webParseError = null
        },
        onLaunchWebParse = { url -> launchWebParse(url) },
        onAttachParsedWebPage = { page -> attachParsedWebPage(page) },
        openArtifactId = openArtifactId,
        onOpenArtifactIdChange = { openArtifactId = it },
        showArtifactLibrary = showArtifactLibrary,
        onShowArtifactLibraryChange = { showArtifactLibrary = it },
        quickPreviewFile = quickPreviewFile,
        onQuickPreviewFileChange = { quickPreviewFile = it },
        showPromptStashSheet = showPromptStashSheet,
        onShowPromptStashSheetChange = { showPromptStashSheet = it },
        stashedDrafts = stashedDrafts,
        onStashedDraftsChange = { stashedDrafts = it },
        sentHistory = sentHistory,
        onSentHistoryChange = { sentHistory = it },
        quoteSourceMarkdown = quoteSourceMarkdown,
        onQuoteSourceMarkdownChange = { quoteSourceMarkdown = it },
        onAddCitationChip = addCitationChip,
        showCheckpointsSheet = showCheckpointsSheet,
        onShowCheckpointsSheetChange = { showCheckpointsSheet = it },
        showWorktreeHandoffDialog = showWorktreeHandoffDialog,
        onShowWorktreeHandoffDialogChange = { showWorktreeHandoffDialog = it },
        forkTarget = forkTarget,
        onForkTargetChange = { forkTarget = it },
        revertTarget = revertTarget,
        onRevertTargetChange = { revertTarget = it },
        previewingAttachment = previewingAttachment,
        onPreviewingAttachmentChange = { previewingAttachment = it },
        annotatingAttachment = annotatingAttachment,
        onAnnotatingAttachmentChange = { annotatingAttachment = it },
        onOpenThread = onOpenThread,
        onTriggerScrollToBottom = {
            stickToBottom = true
            forceScrollTrigger = SystemClock.uptimeMillis()
        },
    )
    if (showExportMarkdownDialog) {
        dev.keycode.app.ui.components.ThreadMarkdownExportDialog(
            store = store,
            threadId = threadId,
            onDismiss = { showExportMarkdownDialog = false },
        )
    }
    if (showThreadHandoffSheet && thread != null) {
        dev.keycode.app.ui.components.ThreadHandoffSheet(
            store = store,
            thread = thread,
            onDismiss = { showThreadHandoffSheet = false },
            onOpenHostFleet = { showHostFleetFromChat = true },
        )
    }
    if (showHostFleetFromChat) {
        dev.keycode.app.ui.components.HostFleetSheet(
            store = store,
            savedHosts = state.preferences.savedHosts,
            activeHost = state.preferences.credentials,
            onDismiss = { showHostFleetFromChat = false },
        )
    }
    if (showBattleArenaSheet) {
        HubBattleArenaSheet(
            store = store,
            threadId = threadId,
            availableModels = agyModels,
            initialPrompt = battleInitialPrompt,
            onDismiss = { showBattleArenaSheet = false },
        )
    }
    if (showBookmarksSheet) {
        val bookmarkEntries = remember(timelineItems, threadBookmarkIds) {
            resolveBookmarkedTimelineEntries(timelineItems, threadBookmarkIds)
        }
        ChatBookmarksBottomSheet(
            entries = bookmarkEntries,
            onJump = { entry ->
                showBookmarksSheet = false
                val headerOffset = if (hasMoreHistory) 1 else 0
                stickToBottom = false
                scope.launch {
                    programmaticScroll = true
                    try {
                        listState.animateScrollToItem(entry.timelineIndex + headerOffset)
                    } finally {
                        programmaticScroll = false
                    }
                }
            },
            onRemove = { msgId ->
                store.toggleMessageBookmark(threadId, msgId)
            },
            onDismiss = { showBookmarksSheet = false },
        )
    }
    }
    }
}

@Composable
private fun ChatBottomDockFrostedScrim(
    baseColor: Color,
    dark: Boolean,
    backdrop: com.kyant.backdrop.Backdrop?,
    bottomBarHeightDp: androidx.compose.ui.unit.Dp,
    imeInsets: WindowInsets = WindowInsets.ime,
    modifier: Modifier = Modifier,
) {
    val navBarInsets = WindowInsets.navigationBars
    val combinedInsets = remember(imeInsets, navBarInsets) { imeInsets.union(navBarInsets) }
    dev.keycode.app.ui.components.BottomDockFrostedScrim(
        baseColor = baseColor,
        dark = dark,
        backdrop = backdrop,
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val baseHeightPx = (bottomBarHeightDp + 26.dp).roundToPx().coerceAtLeast(0)
                val bottomInsetPx = combinedInsets.getBottom(this).coerceAtLeast(0)
                val targetHeightPx = (baseHeightPx + bottomInsetPx).coerceAtMost(constraints.maxHeight)
                val placeable = measurable.measure(
                    constraints.copy(
                        minHeight = targetHeightPx,
                        maxHeight = targetHeightPx,
                    ),
                )
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            },
    )
}

internal data class BookmarkedReplyEntry(
    val messageId: String,
    val timelineIndex: Int,
    val ordinalLabel: String,
    val preview: String,
)

internal fun resolveBookmarkedTimelineEntries(
    timelineItems: List<ChatTimelineItem>,
    bookmarkedIds: List<String>,
): List<BookmarkedReplyEntry> {
    if (bookmarkedIds.isEmpty() || timelineItems.isEmpty()) return emptyList()
    val result = ArrayList<BookmarkedReplyEntry>(bookmarkedIds.size)
    for (id in bookmarkedIds.asReversed()) {
        val idx = timelineItems.indexOfFirst { item ->
            when (item) {
                is ChatTimelineItem.AssistantTurn ->
                    item.finalAnswerMessageId == id || item.id == id || item.steps.any { it.id == id }
                is ChatTimelineItem.UserMessage -> item.message.id == id
                is ChatTimelineItem.SystemMessage -> item.message.id == id
            }
        }
        if (idx < 0) continue
        val item = timelineItems[idx]
        val rawText = when (item) {
            is ChatTimelineItem.AssistantTurn -> item.finalAnswerText.ifBlank { item.steps.lastOrNull()?.commentaryText.orEmpty() }
            is ChatTimelineItem.UserMessage -> item.message.text
            is ChatTimelineItem.SystemMessage -> item.message.text
        }
        val cleanPreview = dev.keycode.app.ui.components.MarkdownPlainText
            .convert(rawText)
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { "（无文本预览）" }
            .take(140)
        val ordinal = when (item) {
            is ChatTimelineItem.AssistantTurn -> "回复 #${idx + 1}"
            is ChatTimelineItem.UserMessage -> "提问 #${idx + 1}"
            is ChatTimelineItem.SystemMessage -> "系统 #${idx + 1}"
        }
        result += BookmarkedReplyEntry(
            messageId = id,
            timelineIndex = idx,
            ordinalLabel = ordinal,
            preview = cleanPreview,
        )
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatBookmarksBottomSheet(
    entries: List<BookmarkedReplyEntry>,
    onJump: (BookmarkedReplyEntry) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                        imageVector = Icons.Rounded.Bookmarks,
                        contentDescription = null,
                        tint = palette.warning,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (entries.isEmpty()) "会话书签" else "会话书签 (${entries.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                }
                Text(
                    text = "点击跳转",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
            if (entries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.well)
                        .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "当前会话暂无收藏的回复",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "点击任意助手回复底部的书签图标，即可把关键结论固定到这里，随时一键回跳。",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(entries, key = { it.messageId }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.cardAlt)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .clickable { onJump(entry) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = null,
                                tint = palette.warning,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(15.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = entry.ordinalLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.warning,
                                )
                                Text(
                                    text = entry.preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.foreground,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onRemove(entry.messageId) },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除书签",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun AgyModelInfo.toModelDescriptor(): ModelDescriptor {
    val effectiveWindow =
        contextWindow.takeIf { it > 0 }
            ?: if (modelId.lowercase().startsWith("claude-opus-5") || modelId.lowercase().startsWith("claude-sonnet-5")) {
                840_000
            } else {
                512_000
            }
    return ModelDescriptor(
        provider = "agy",
        id = modelId,
        name = name,
        reasoning = true,
        supportsImage = true,
        contextWindow = effectiveWindow,
        maxTokens = 65_536,
    )
}
