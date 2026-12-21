package dev.keycode.app.ui.screens

import android.app.Activity
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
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
import androidx.compose.foundation.layout.imeNestedScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Psychology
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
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
import dev.keycode.app.ui.components.themePackEnvironmentTouchPassThrough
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
import java.util.Locale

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
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    // 列表滚动期间向帧调度器声明 INTERACTIVE 租约，锁定 120Hz、暂停昂贵 lens 折射并放宽流式合帧
    rememberMotionLease(
        active = listState.isScrollInProgress,
        level = MotionPriority.INTERACTIVE,
    )

    // Never read through `value` during composition: keystrokes must stay inside the composer.
    val inputText = remember(threadId) { mutableStateOf("") }
    val pendingAttachments = remember { mutableStateListOf<AttachmentRef>() }
    val stagedImageBytes = remember(threadId) { androidx.compose.runtime.mutableStateMapOf<String, ByteArray>() }
    var annotatingAttachment by remember(threadId) { mutableStateOf<AttachmentRef?>(null) }
    var previewingAttachment by remember(threadId) { mutableStateOf<AttachmentRef?>(null) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showEngineSheet by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showAgyQuotaSheet by remember { mutableStateOf(false) }
    var showAgyCapabilitiesSheet by remember { mutableStateOf(false) }
    var showBashSheet by remember { mutableStateOf(false) }
    var showCheckpointsSheet by remember { mutableStateOf(false) }
    var checkpoints by remember(threadId) { mutableStateOf<List<TurnCheckpointItem>>(emptyList()) }
    var checkpointsLoading by remember(threadId) { mutableStateOf(false) }
    var daemonQueueItems by remember(threadId) { mutableStateOf<List<QueuedMessageItem>>(emptyList()) }
    var forkTarget by remember(threadId) { mutableStateOf<Pair<String?, String>?>(null) }
    var showWorktreeHandoffDialog by remember(threadId) { mutableStateOf(false) }
    var worktreeHandoffBusy by remember(threadId) { mutableStateOf(false) }
    var chatGitStatusResp by remember(threadId) { mutableStateOf<GitStatusResponse?>(null) }
    var chatWorktreesResp by remember(threadId) { mutableStateOf<GitWorktreesResponse?>(null) }
    var scopedPreviewToken by remember { mutableStateOf<String?>(null) }
    val activeCredsForPreview = store.currentCreds()
    LaunchedEffect(activeCredsForPreview?.baseUrl, activeCredsForPreview?.accessToken) {
        val creds = activeCredsForPreview
        if (creds == null) {
            scopedPreviewToken = null
        } else {
            scopedPreviewToken = runCatching { store.api.mintPreviewSessionToken(creds) }.getOrNull()
        }
    }
    val browserSession = rememberPreviewBrowserSession(
        threadId = threadId,
        daemonBaseUrlProvider = { store.currentCreds()?.baseUrl },
        accessTokenProvider = { scopedPreviewToken ?: store.currentCreds()?.accessToken },
    )
    var openArtifactId by remember { mutableStateOf<String?>(null) }
    var showArtifactLibrary by remember { mutableStateOf(false) }
    var artifactsLoading by remember { mutableStateOf(false) }
    var quickPreviewFile by remember { mutableStateOf<HostFileLinkTarget?>(null) }
    var quoteSourceMarkdown by remember { mutableStateOf<String?>(null) }
    var freshSessionArmed by remember(threadId) { mutableStateOf(false) }
    var compactBeforeSendArmed by remember(threadId) { mutableStateOf(false) }
    LaunchedEffect(threadId) {
        store.markThreadVisited(threadId)
    }
    // 严格在 snapshotFlow 中观测草稿非空态，绝不在 ChatScreen 组合期直接读取 inputText.value（避免每敲一字重组全页）
    LaunchedEffect(threadId) {
        snapshotFlow { inputText.value.isNotBlank() }
            .distinctUntilChanged()
            .collect { hasDraft ->
                store.setThreadHasDraft(threadId, hasDraft)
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
    var showPromptStashSheet by remember { mutableStateOf(false) }
    var stashedDrafts by remember { mutableStateOf(PromptStashStore.loadStashed(context)) }
    var sentHistory by remember { mutableStateOf(PromptStashStore.loadHistory(context)) }
    var loadingError by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember(threadId) { mutableIntStateOf(0) }
    val activeBaseUrl = state.preferences.credentials?.baseUrl

    LaunchedEffect(threadId, reloadNonce, activeBaseUrl) {
        loadingError = null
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
            store.leaveThread(threadId)
        }
    }

    val detail = state.activeThreadDetail?.takeIf { it.thread.id == threadId }
    // 连接从断开/重连切回 CONNECTED 时，若会话仍未加载成功则立刻自动重试。
    LaunchedEffect(state.connectionState, detail == null, loadingError != null) {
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
        mutableStateOf(detail != null || store.peekCachedThreadDetail(threadId) != null)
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
    val thread = detail?.thread ?: state.threads.find { it.id == threadId }
    val messages = detail?.messages.orEmpty()
    val liveStream = detail?.liveStream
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
        val fromTools =
            (liveStream?.toolCalls.orEmpty().asSequence() +
                detail?.messages.orEmpty().asSequence().flatMap { it.toolCalls.asSequence() })
                .firstOrNull { it.taskId.equals(childId, ignoreCase = true) }
                ?.taskLabel
        val fromDb = liveSubagents.firstOrNull { it.childId.equals(childId, ignoreCase = true) }?.title
        openSubagent = childId to (fromTools ?: fromDb)
    }
    LaunchedEffect(threadId, currentDriver, thread?.agySessionId) {
        if (!supportsHarnessModes) {
            agyModes = emptyList()
            return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.fetchAgyModes(creds, threadId = threadId) }
            .onSuccess {
                agyModes = it.modes
                agySandboxAvailable = it.sandboxAvailable
            }
    }
    LaunchedEffect(threadId, isAgyThread) {
        if (!isAgyThread) return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.fetchAgyModels(creds) }.onSuccess { models ->
            agyModels = models.map { it.toModelDescriptor() }
        }
        if (agyAccountInfo != null && agyAccountInfo.quota == null) {
            store.loadAgyQuotas(accountId = agyAccountInfo.id, force = false)
        }
    }

    var isLoadingOlder by remember(threadId) { mutableStateOf(false) }
    var forceScrollTrigger by remember { mutableLongStateOf(0L) }
    var stickToBottom by remember(threadId) { mutableStateOf(true) }
    var programmaticScroll by remember(threadId) { mutableStateOf(false) }
    var userScrolling by remember(threadId) { mutableStateOf(false) }
    // 右上角单行极简工作区拓展浮层开关
    var showWorkspaceMenu by remember(threadId) { mutableStateOf(false) }

    val timelineItems =
        remember(messages, liveStream) {
            buildChatTimeline(messages = messages, liveStream = liveStream)
        }
    val latestTimelineItems = rememberUpdatedState(timelineItems)

    // Parse markdown off the main thread as soon as a thread's messages land, so the first
    // frame of a newly opened conversation never pays for block splitting.
    LaunchedEffect(threadId, messages.size) {
        val texts = messages.mapNotNull { it.text.takeIf(String::isNotBlank) }
        if (texts.isNotEmpty()) {
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                texts.forEach {
                    dev.keycode.app.ui.components
                        .getCachedOrSplitBlocks(it)
                }
            }
        }
    }

    // 历史分页由服务端驱动：打开会话只拿最近一页，上滚时再按游标补更早的。
    val hasMoreHistory = detail?.hasMoreHistory == true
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
    LaunchedEffect(threadId, timelineItems.isNotEmpty()) {
        if (!hasInitialScrolled && timelineItems.isNotEmpty()) {
            hasInitialScrolled = true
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

    // Two emissions per gesture instead of one per scrolled pixel.
    LaunchedEffect(listState, threadId) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                userScrolling = scrolling
                ChatScrollingBus.isScrolling.value = scrolling
                if (!scrolling && !programmaticScroll) {
                    stickToBottom = listState.isConversationAtBottom(tolerancePx = 64)
                }
            }
    }

    // Follow the live tail without re-anchoring the list on every token: scroll by exact bottom pixel overshoot
    // (guarded by programmaticScroll) so streaming keeps pinned smoothly even across collapsible cards.
    LaunchedEffect(threadId) {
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
            if (stickToBottom && !userScrolling && !listState.isScrollInProgress && total > 0) {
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
    LaunchedEffect(listState) {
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
    // 仅订阅布尔态 imeVisible，避免软键盘 120Hz 弹起/收起动画的 30+ 帧里每帧触发整个 ChatScreen 全量重组
    val imeInsets = WindowInsets.ime
    val imeVisible by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }

    // When keyboard finishes animating up, align the bottom of the conversation above the composer
    // The weighted message viewport physically shrinks with the IME; only re-anchor if already following.
    LaunchedEffect(imeVisible) {
        if (imeVisible && stickToBottom) {
            withFrameNanos { }
            alignConversationToBottom()
        }
    }

    val isStreaming = liveStream != null
    val keepScreenOn = state.preferences.keepScreenOnWhileStreaming && isStreaming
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

    val chatBackdrop = rememberLayerBackdrop()
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val attachOverlayExtraHeightPx = remember { intArrayOf(0) }
    var dismissAttachDrawerNonce by remember(threadId) { mutableIntStateOf(0) }
    var expandedCapsuleDrawer by rememberSaveable(threadId) { mutableStateOf(ExpandedCapsuleDrawer.NONE) }
    val topBarHeightDp = with(density) { if (topBarHeightPx > 0) topBarHeightPx.toDp() else 84.dp }
    val bottomBarHeightDp = with(density) { if (bottomBarHeightPx > 0) bottomBarHeightPx.toDp() else 148.dp }

    LaunchedEffect(bottomBarHeightPx) {
        if (bottomBarHeightPx > 0 && stickToBottom) {
            withFrameNanos { }
            alignConversationToBottom()
        }
    }

    LaunchedEffect(thread?.worktreePath, thread?.cwd) {
        val cwd = thread?.worktreePath?.takeIf { it.isNotBlank() } ?: thread?.cwd?.takeIf { it.isNotBlank() }
        if (cwd != null) {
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
    val activeThemePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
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
    val chatEnvController = dev.keycode.app.ui.components.LocalThemePackEnvironment.current
    val chatActivePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val isChatRunningForEnv = thread?.status == "running" || thread?.status == "waiting"
    var prevChatRunningForEnv by remember(threadId) { mutableStateOf(isChatRunningForEnv) }
    LaunchedEffect(isChatRunningForEnv, chatEnvController) {
        chatEnvController?.updateAiThinking(isChatRunningForEnv)
        if (prevChatRunningForEnv && !isChatRunningForEnv) {
            chatEnvController?.onAiTurnFinished()
        }
        prevChatRunningForEnv = isChatRunningForEnv
    }
    DisposableEffect(chatEnvController) {
        onDispose { chatEnvController?.updateAiThinking(false) }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .themePackEnvironmentTouchPassThrough(chatEnvController)
                .background(palette.canvas),
    ) {
        // 底层内容区：仅在开启实时玻璃模糊时被 chatBackdrop 捕获，半透明模式跳过额外全屏离屏拷贝。
        val captureChatBackdrop =
            dev.keycode.app.ui.components.LocalGlassMaterialMode.current !=
                dev.keycode.app.data.GlassMaterialMode.TRANSLUCENT
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(if (captureChatBackdrop) Modifier.layerBackdrop(chatBackdrop) else Modifier)
                    .then(
                        when {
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
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        ) {
            if (showChatWallpaperLayer) {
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
            val folioStageShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
            val folioStageAlpha = ((activeThemePack?.effectiveCardAlpha ?: 0.90f) * 0.94f).coerceIn(0.76f, 0.96f)
            val insetStageShape = RoundedCornerShape((chatDslStage?.cornerDp ?: 24).dp)
            val isDarkChatCanvas = palette.canvas.luminance() < 0.18f
            val insetStageFill = (
                if (isDarkChatCanvas) chatDslStage?.darkFillArgb ?: chatDslStage?.fillArgb
                else chatDslStage?.fillArgb ?: chatDslStage?.darkFillArgb
                )?.let(::Color) ?: palette.cardAlt
            Box(
                modifier = when {
                    isInsetChatStage && chatDslStage != null -> Modifier
                        .fillMaxSize()
                        .layout { measurable, constraints ->
                            val topPx = (topBarHeightDp + 2.dp).roundToPx().coerceAtLeast(0)
                            val sidePx = chatDslStage.insetHorizontalDp.dp.roundToPx()
                            val bottomPx = (if (chatDslStage.wrapComposer) 8.dp else bottomBarHeightDp + 4.dp).roundToPx().coerceAtLeast(0)
                            val innerMaxW = (constraints.maxWidth - sidePx * 2).coerceAtLeast(0)
                            val innerMaxH = (constraints.maxHeight - topPx - bottomPx).coerceAtLeast(0)
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minWidth = constraints.minWidth.coerceAtMost(innerMaxW),
                                    maxWidth = innerMaxW,
                                    minHeight = constraints.minHeight.coerceAtMost(innerMaxH),
                                    maxHeight = innerMaxH,
                                ),
                            )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.placeRelative(sidePx, topPx)
                            }
                        }
                        .clip(insetStageShape)
                        .background(insetStageFill.copy(alpha = chatDslStage.fillAlpha))
                        .then(
                            if (chatDslStage.borderAlpha > 0.005f) {
                                Modifier.border(0.75.dp, palette.border.copy(alpha = chatDslStage.borderAlpha), insetStageShape)
                            } else {
                                Modifier
                            },
                        )
                    isFolioStage -> Modifier
                        .fillMaxSize()
                        .layout { measurable, constraints ->
                            val topPx = (topBarHeightDp + animatedFolioTopSafeState.value).roundToPx().coerceAtLeast(0)
                            val sidePx = 8.dp.roundToPx()
                            val innerMaxW = (constraints.maxWidth - sidePx * 2).coerceAtLeast(0)
                            val innerMaxH = (constraints.maxHeight - topPx).coerceAtLeast(0)
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minWidth = constraints.minWidth.coerceAtMost(innerMaxW),
                                    maxWidth = innerMaxW,
                                    minHeight = constraints.minHeight.coerceAtMost(innerMaxH),
                                    maxHeight = innerMaxH,
                                ),
                            )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.placeRelative(sidePx, topPx)
                            }
                        }
                        .clip(folioStageShape)
                        .background(palette.card.copy(alpha = folioStageAlpha))
                        .border(0.9.dp, palette.border.copy(alpha = 0.72f), folioStageShape)
                    else -> Modifier.fillMaxSize()
                },
            ) {
            if (chatDslWatermark?.enabled == true && activeThemePack != null) {
                dev.keycode.app.ui.components.ThemePackChatWatermarkLayer(
                    spec = chatDslWatermark,
                    activePack = activeThemePack,
                    imeVisible = imeVisible,
                    modifier = Modifier.padding(
                        top = if (isInsetChatStage || isFolioStage) 0.dp else topBarHeightDp,
                        bottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 0.dp else bottomBarHeightDp,
                    ),
                )
            }
            if (isPreloading) {
                // 预加载占位由下方覆盖层绘制，这里保持空白，避免闪出「开始新的对话」。
            } else if (loadingError != null && detail == null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(
                                top = if (isFolioStage || isInsetChatStage) 18.dp else topBarHeightDp,
                                bottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 18.dp else bottomBarHeightDp,
                            )
                            .graphicsLayer { alpha = contentRevealState.value }
                            .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = loadingError!!,
                            color = palette.danger,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = {
                                loadingError = null
                                store.reconnectNow(threadId)
                                reloadNonce++
                            },
                            shape = CircleShape,
                        ) {
                            Text("重新连接并加载")
                        }
                    }
                }
            } else if (messages.isEmpty() && liveStream == null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(
                                top = if (isFolioStage || isInsetChatStage) 18.dp else topBarHeightDp,
                                bottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 18.dp else bottomBarHeightDp,
                            )
                            .graphicsLayer { alpha = contentRevealState.value }
                            .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val wtPath = thread?.worktreePath?.takeIf { it.isNotBlank() }
                        if (wtPath != null) {
                            val wtLabel = thread?.branch?.takeIf { it.isNotBlank() }
                                ?: formatWorktreeFolderName(wtPath)
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountTree,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "Worktree · $wtLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = "开始新的对话",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "直接发送需求，或输入 / 调用技能指令、@ 引用工作区文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                            textAlign = TextAlign.Center,
                        )
                        val starterHaptic = LocalHapticFeedback.current
                        val starters = remember(wtPath != null) {
                            listOf(
                                "检查 Git 变更" to "检查当前工作区 Git 变更并总结核心改动",
                                "梳理项目结构" to "梳理当前项目目录结构与核心模块职责",
                                "运行测试排查" to "运行相关测试并排查潜在报错或回归",
                                "总结最近提交" to "查看最近几次 Git 提交并概括开发进度",
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            starters.forEach { (chipLabel, prompt) ->
                                Box(
                                    modifier = Modifier
                                        .springPress(targetScale = 0.96f)
                                        .clip(CircleShape)
                                        .background(palette.cardAlt.copy(alpha = 0.85f))
                                        .border(0.75.dp, palette.separator, CircleShape)
                                        .clickable {
                                            starterHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            inputText.value = prompt
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val lastCompletedTurn = (timelineItems.lastOrNull() as? ChatTimelineItem.AssistantTurn)
                    ?.takeIf { !it.isStreaming && thread?.status != "running" && thread?.status != "waiting" }
                val nextStepSuggestions = remember(
                    lastCompletedTurn?.id,
                    lastCompletedTurn?.finalAnswerText,
                    lastCompletedTurn?.totalToolCalls,
                    lastCompletedTurn?.failedToolCount,
                ) {
                    if (lastCompletedTurn == null) {
                        emptyList()
                    } else {
                        NextStepExtractor.extractContextual(
                            finalAnswerText = lastCompletedTurn.finalAnswerText,
                            toolCalls = lastCompletedTurn.steps.flatMap { it.toolCalls },
                            failedToolCount = lastCompletedTurn.failedToolCount,
                        )
                    }
                }

                // 标准无壁纸模式上方已由 TopChromeEdgeMask 做柔和遮罩，无需为整屏 LazyColumn 开启昂贵的
                // CompositingStrategy.Offscreen + BlendMode.DstIn 离屏 FBO，显著降低 120Hz 滚动 GPU 带宽。
                val needsOffscreenTopFade = hasChatPackWallpaper || isFolioStage || isInsetChatStage
                val stableOnRetryMessage = remember(threadId) {
                    { messageId: String ->
                        store.retryLocalMessage(threadId, messageId) { err ->
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                val stableOnOpenArtifact = remember { { id: String -> openArtifactId = id } }
                val stableOnPreviewAttachment = remember { { att: AttachmentRef -> previewingAttachment = att } }
                val stableOnQuoteText = remember { { md: String -> quoteSourceMarkdown = md } }
                val stableOnDirectQuote = remember(threadId) { { excerpt: String -> addCitationChip(excerpt) } }
                val stableOnInsertToInput = remember(threadId) {
                    { text: String ->
                        inputText.value = if (inputText.value.isBlank()) text else "${inputText.value}\n\n$text"
                    }
                }
                val stableOnOpenFilePreview = remember { { target: HostFileLinkTarget -> quickPreviewFile = target } }
                val stableOnOpenGitDiff = remember(threadId, onOpenGit) { { onOpenGit(threadId) } }
                val stableOnOpenCheckpoints = remember { { showCheckpointsSheet = true } }
                val stableOnForkFromMessage = remember { { msgId: String?, preview: String -> forkTarget = msgId to preview } }

                CompositionLocalProvider(
                    dev.keycode.app.ui.components.LocalLiveSubagentsById provides liveSubagentsById,
                ) {
                LazyColumn(
                    state = listState,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val r = contentRevealState.value
                                alpha = r
                                translationY = (1f - r) * 6.dp.toPx()
                                if (needsOffscreenTopFade) {
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                            }
                            .then(
                                if (needsOffscreenTopFade) {
                                    Modifier.drawWithCache {
                                        val fadeEndPx = when {
                                            isFolioStage || isInsetChatStage -> 20.dp.toPx()
                                            hasCollapsibleCanopy -> (topBarHeightDp + 12.dp).toPx().coerceAtMost(size.height * 0.42f)
                                            else -> (topBarHeightDp + 14.dp).toPx().coerceAtMost(size.height * 0.34f)
                                        }
                                        val fadeStartPx = when {
                                            isFolioStage || isInsetChatStage -> 4.dp.toPx()
                                            hasCollapsibleCanopy -> (topBarHeightDp - 1.dp).coerceAtLeast(0.dp).toPx()
                                            else -> (topBarHeightDp * 0.56f).toPx().coerceAtMost(fadeEndPx * 0.72f)
                                        }
                                        val maxStop = if (hasCollapsibleCanopy) 0.97f else 0.85f
                                        val stop = if (fadeEndPx > 1f) (fadeStartPx / fadeEndPx).coerceIn(0f, maxStop) else 0f
                                        val topFadeBrush = if (fadeEndPx > 1f) {
                                            Brush.verticalGradient(
                                                colorStops = arrayOf(
                                                    0f to Color.Transparent,
                                                    stop to Color.Transparent,
                                                    1f to Color.Black,
                                                ),
                                                startY = 0f,
                                                endY = fadeEndPx,
                                            )
                                        } else {
                                            null
                                        }
                                        onDrawWithContent {
                                            drawContent()
                                            if (topFadeBrush != null) {
                                                drawRect(
                                                    brush = topFadeBrush,
                                                    size = Size(size.width, fadeEndPx),
                                                    blendMode = BlendMode.DstIn,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .then(if (hasCollapsibleCanopy) Modifier.nestedScroll(canopyNestedScroll) else Modifier)
                            .overscroll(rememberOverscrollEffect())
                            .pointerInput(Unit) {
                                // 使用 Initial 阶段无侵入监听轻点，确保点在消息正文/SelectionContainer 上也能收起浮层附件抽屉
                                awaitEachGesture {
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    val slop = viewConfiguration.touchSlop
                                    var moved = false
                                    while (true) {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if ((change.position - down.position).getDistance() > slop) {
                                            moved = true
                                        }
                                        if (!change.pressed) {
                                            if (!moved) {
                                                dismissAttachDrawerNonce++
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                        if (expandedCapsuleDrawer != ExpandedCapsuleDrawer.NONE) {
                                            expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                                        }
                                        if (showWorkspaceMenu) {
                                            showWorkspaceMenu = false
                                        }
                                        dismissAttachDrawerNonce++
                                    },
                                )
                            },
                    contentPadding =
                        PaddingValues(
                            start = if (isInsetChatStage) 12.dp else (chatLayoutTokens?.chatHorizontalPaddingDp ?: 14).dp,
                            top = if (isFolioStage || isInsetChatStage) 16.dp else topBarHeightDp + 10.dp,
                            end = (
                                (if (isInsetChatStage) 12 else (chatLayoutTokens?.chatHorizontalPaddingDp ?: 14)) +
                                    if (isRightThumbRail && !rightRailCollapsed && !isFolioStage && !isInsetChatStage) 52 else 0
                                ).dp,
                            bottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 14.dp else bottomBarHeightDp + 10.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(
                        (chatLayoutTokens?.chatItemSpacingDp ?: 12).dp,
                    ),
                ) {
                    if (chatDsl?.chat?.headerStage?.kind == dev.keycode.app.ui.theme.DslChatHeaderStageKind.SCROLL_AWAY_HERO && activeThemePack != null) {
                        item(key = "dsl-chat-scroll-hero") {
                            DslChatHeaderStage(
                                spec = chatDsl.chat.headerStage,
                                activePack = activeThemePack,
                                collapsed = false,
                                onToggleCollapse = {},
                            )
                        }
                    }
                    if (!isFolioStage && chatDsl == null && hasChatPackWallpaper && activeThemePack.effectiveScaledTopSafeDp > 0) {
                        item(key = "theme-pack-top-safe-window") {
                            Spacer(Modifier.height(activeThemePack.effectiveScaledTopSafeDp.dp))
                        }
                    }
                    if (hasMoreHistory) {
                        item(key = "load-more-history") {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = palette.groupedCard,
                                    border = BorderStroke(0.5.dp, palette.separator),
                                    modifier =
                                        Modifier
                                            .springPress(targetScale = 0.97f)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                loadOlder()
                                            },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.History,
                                            contentDescription = null,
                                            tint = palette.accent,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text =
                                                if (isLoadingOlder) {
                                                    "正在加载更早的历史…"
                                                } else {
                                                    "加载更早的 ${remainingHistory.coerceAtLeast(1)} 条历史消息"
                                                },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = palette.accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 不对消息项加 Modifier.animateItem：Compose 1.9 的 LazyLayoutItemAnimator 与
                    // scrollToItem/scrollBy 自动跟底及历史前插冲突（b/455884472），会残留 placementDelta 导致气泡重叠。
                    items(
                        items = timelineItems,
                        key = { it.stableKey },
                        contentType = { item ->
                            when (item) {
                                is ChatTimelineItem.UserMessage -> "user"
                                is ChatTimelineItem.SystemMessage -> "system"
                                is ChatTimelineItem.AssistantTurn -> "assistant_turn"
                            }
                        },
                    ) { item ->
                        when (item) {
                            is ChatTimelineItem.UserMessage -> {
                                MessageItem(
                                    message = item.message,
                                    toolDisplayMode = state.preferences.toolDisplayMode,
                                    showThinking = state.preferences.showThinking,
                                    chatFontSize = state.preferences.chatFontSize,
                                    codeBlockWrap = state.preferences.codeBlockWrap,
                                    modelName = thread?.modelId,
                                    driver = currentDriver,
                                    onRunCode = runCodeOnHost,
                                    onRetryMessage = stableOnRetryMessage,
                                    onOpenSubagent = if (isAgyThread) openSubagentSheet else null,
                                    onOpenArtifact = stableOnOpenArtifact,
                                    onPreviewAttachment = stableOnPreviewAttachment,
                                    onQuoteText = stableOnQuoteText,
                                    onDirectQuote = stableOnDirectQuote,
                                    onInsertToInput = stableOnInsertToInput,
                                )
                            }

                            is ChatTimelineItem.SystemMessage -> {
                                MessageItem(
                                    message = item.message,
                                    toolDisplayMode = state.preferences.toolDisplayMode,
                                    showThinking = state.preferences.showThinking,
                                    chatFontSize = state.preferences.chatFontSize,
                                    codeBlockWrap = state.preferences.codeBlockWrap,
                                    modelName = thread?.modelId,
                                    driver = currentDriver,
                                    onRunCode = runCodeOnHost,
                                    onOpenSubagent = if (isAgyThread) openSubagentSheet else null,
                                    onOpenArtifact = stableOnOpenArtifact,
                                    onPreviewAttachment = stableOnPreviewAttachment,
                                    onQuoteText = stableOnQuoteText,
                                    onDirectQuote = stableOnDirectQuote,
                                    onInsertToInput = stableOnInsertToInput,
                                )
                            }

                            is ChatTimelineItem.AssistantTurn -> {
                                AssistantTurnItem(
                                    turn = item,
                                    toolDisplayMode = state.preferences.toolDisplayMode,
                                    showThinking = state.preferences.showThinking,
                                    chatFontSize = state.preferences.chatFontSize,
                                    codeBlockWrap = state.preferences.codeBlockWrap,
                                    modelName = thread?.modelId,
                                    driver = currentDriver,
                                    onRunCode = runCodeOnHost,
                                    onOpenSubagent = if (isAgyThread) openSubagentSheet else null,
                                    onOpenArtifact = stableOnOpenArtifact,
                                    workspaceRoot = workspaceCwd,
                                    onOpenFilePreview = stableOnOpenFilePreview,
                                    onOpenGitDiff = stableOnOpenGitDiff,
                                    onOpenCheckpoints = stableOnOpenCheckpoints,
                                    onQuoteText = stableOnQuoteText,
                                    onDirectQuote = stableOnDirectQuote,
                                    onInsertToInput = stableOnInsertToInput,
                                    onForkFromMessage = stableOnForkFromMessage,
                                )
                            }
                        }
                    }

                    // 正在自动压缩上下文时，在时间线末尾呈现 t3code 风格极简灰字细线微光行
                    if (thread?.isCompacting == true) {
                        item(key = "live-compaction-row", contentType = "compaction_live") {
                            LiveCompactionTimelineRow(
                                contextStats = detail?.contextStats,
                                onClick = { showContextSheet = true },
                            )
                        }
                    }

                    // 单手「下一步建议胶囊」：仅在最新一条是已完成的 AI 回合且当前空闲时出现
                    if (lastCompletedTurn != null && nextStepSuggestions.isNotEmpty()) {
                        item(key = "next-step-suggestions:${lastCompletedTurn.id}", contentType = "next_suggestions") {
                            NextStepSuggestionStrip(
                                suggestions = nextStepSuggestions,
                                visible = true,
                                onSendSuggestion = { prompt ->
                                    stickToBottom = true
                                    forceScrollTrigger = SystemClock.uptimeMillis()
                                    store.sendOptimistic(threadId, prompt, "auto", emptyList()) { err ->
                                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onFillSuggestion = { prompt ->
                                    inputText.value = prompt
                                    Toast.makeText(context, "已填入输入框，可修改后发送", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
                } // end CompositionLocalProvider(LocalLiveSubagentsById)
            }
            if (isFolioStage) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 7.dp)
                        .width(36.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.45f)),
                )
            }
            }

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
                            .padding(top = topBarHeightDp, bottom = bottomBarHeightDp),
                    onRetry = {
                        loadingError = null
                        store.reconnectNow(threadId)
                        reloadNonce++
                    },
                )
            }
        }

        // 上层玻璃悬浮层：消费 chatBackdrop，实现顶栏、回到底部按钮与输入框的实时模糊折射。
        CompositionLocalProvider(LocalLiquidBackdrop provides if (captureChatBackdrop) chatBackdrop else null) {
            val chromeDark = palette.canvas.luminance() < 0.18f
            val navBarBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            val dockMaskBottomInset = if (imeVisible) 0.dp else navBarBottomDp

            // 顶部状态栏 + 单行悬浮顶栏柔和遮罩（主题包壁纸或圆角内舱激活时跳过，防止遮挡圆角边沿）
            if (!hasChatPackWallpaper && !isInsetChatStage) {
                TopChromeEdgeMask(
                    height = topBarHeightDp + 16.dp,
                    color = palette.canvas,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            // 底部单层柔和 S 曲线羽化遮罩（BENTO_STUDIO 与非玻璃 DSL 表面跳过）
            val hideChatDockMask = isBentoStudio || (chatDsl != null && chatDsl.chat.composer.surface != dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS)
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
                            .windowInsetsPadding(WindowInsets.ime),
                )
            }

            ChatScrollOverlay(
                state = listState,
                isStreaming = isStreaming,
                onJumpToBottom = {
                    stickToBottom = true
                    scope.launch { alignConversationToBottom(animate = true) }
                },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .layout { measurable, constraints ->
                            val topPx = (
                                if (isFolioStage) topBarHeightDp + animatedFolioTopSafeState.value else topBarHeightDp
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

            Column(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
            ) {
                val dark = palette.canvas.luminance() < 0.18f
                val activeModelsList = when {
                    isAgyThread -> agyModels
                    isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
                    else -> state.models
                }
                val activeModelObj = remember(thread?.provider, thread?.modelId, activeModelsList) {
                    activeModelsList.find { it.provider == thread?.provider && it.id == thread?.modelId }
                        ?: activeModelsList.find { it.id == thread?.modelId }
                }
                val topModelLabel = remember(activeModelObj, thread?.modelId, currentDriver) {
                    val raw = activeModelObj?.name?.takeIf { it.isNotBlank() }
                        ?: thread?.modelId?.takeIf { it.isNotBlank() }
                    raw?.let { formatCleanModelName(it, thread?.modelId) }
                }
                val fallbackEngineLabel = when (currentDriver) {
                    "agy" -> "Antigravity"
                    "claude" -> "Claude Code"
                    "codex" -> "OpenAI Codex"
                    else -> "Pi Coding Agent"
                }
                val topBarTitleDisplay = remember(thread?.title, topModelLabel, fallbackEngineLabel) {
                    resolveChatTopBarTitleDisplay(
                        threadTitle = thread?.title,
                        modelLabel = topModelLabel,
                        fallbackEngineLabel = fallbackEngineLabel,
                    )
                }
                val topProject = thread?.projectName?.takeIf { it.isNotBlank() }
                val topBranch = thread?.branch?.takeIf { it.isNotBlank() }
                val isTopWt = !thread?.worktreePath.isNullOrBlank()
                val hasTopSubline = topProject != null || topBranch != null

                // 主顶栏（测量给 topBarHeightPx，避免下方轻工具条收起时引发列表跳动）
                val topBarTokens = activeThemePack?.layoutTokens
                val topBarOrbShape = dev.keycode.app.ui.components.resolveThemePackTopBarOrbShape(activeThemePack, CircleShape)
                val topBarCapsuleShape = dev.keycode.app.ui.components.resolveThemePackTopBarCapsuleShape(activeThemePack, CircleShape)
                val topBarHorizontalPad = (topBarTokens?.topBarHorizontalPaddingDp ?: 12).dp
                val hasPackAvatar = activeThemePack?.effectiveAvatarModel != null
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { topBarHeightPx = it.height },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(start = topBarHorizontalPad, end = topBarHorizontalPad, top = 8.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val dslTop = chatDsl?.topBar
                        val topBarControlSize = when {
                            dslTop != null -> dslTop.heightDp.dp
                            isBentoStudio -> 38.dp
                            else -> 44.dp
                        }
                        val topBarBezel = dslTop?.let { resolveDslToneColor(it.bezelTone, palette, activeThemePack, dark) }
                            ?: bentoPrimaryBezelColor(dark, palette.border)
                        // Left Menu / Back Button
                        val bareTopBtn = dslTop?.bareButtons == true
                        Box(
                            modifier = Modifier
                                .size(topBarControlSize)
                                .springPress(0.90f)
                                .then(
                                    when {
                                        bareTopBtn -> Modifier.clip(CircleShape)
                                        dslTop != null -> Modifier.dslSurface(
                                            kind = dslTop.surface,
                                            cornerDp = dslTop.cornerDp.dp,
                                            bgColor = palette.card,
                                            borderColor = topBarBezel,
                                            innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                            dark = dark,
                                        )
                                        isBentoStudio -> Modifier.bentoHardSurface(
                                            shape = topBarOrbShape,
                                            bgColor = palette.card,
                                            borderColor = topBarBezel,
                                            borderWidthDp = 1.5.dp,
                                        )
                                        else -> Modifier.liquidGlassPill(shape = topBarOrbShape, dark = dark, baseColor = palette.card)
                                    },
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (isDrawerRoot && onOpenDrawer != null) onOpenDrawer() else onBack()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isDrawerRoot && onOpenDrawer != null) {
                                KcIcon(resId = R.drawable.ic_kc_menu, size = if (bareTopBtn) 28.dp else 19.dp, tint = palette.foreground)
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
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回",
                                    tint = palette.foreground,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        // Center Floating Model & Context Capsule
                        val bareTopTitle = dslTop?.bareTitle == true
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(topBarControlSize)
                                .springPress(0.97f)
                                .then(
                                    when {
                                        bareTopTitle -> Modifier.clip(RoundedCornerShape(12.dp))
                                        dslTop != null -> Modifier.dslSurface(
                                            kind = dslTop.surface,
                                            cornerDp = dslTop.cornerDp.dp,
                                            bgColor = palette.card,
                                            borderColor = topBarBezel,
                                            innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                            dark = dark,
                                        )
                                        isBentoStudio -> Modifier.bentoHardSurface(
                                            shape = topBarCapsuleShape,
                                            bgColor = palette.card,
                                            borderColor = topBarBezel,
                                            borderWidthDp = 1.5.dp,
                                        )
                                        else -> Modifier.liquidGlassPill(shape = topBarCapsuleShape, dark = dark, baseColor = palette.card)
                                    },
                                )
                                .then(
                                    if (topBarTokens?.topBarAccentHairline == true) {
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
                                                start = androidx.compose.ui.geometry.Offset(inset, size.height - h * 0.6f),
                                                end = androidx.compose.ui.geometry.Offset(size.width - inset, size.height - h * 0.6f),
                                                strokeWidth = h,
                                            )
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showModelPicker = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!isBentoStudio && dslTop == null) {
                                dev.keycode.app.ui.components.ThemePackTopbarBackgroundLayer(
                                    shape = topBarCapsuleShape,
                                    modifier = Modifier.matchParentSize(),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (hasPackAvatar) {
                                    dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 26.dp) {}
                                    Spacer(Modifier.width(8.dp))
                                }
                                Column(
                                    modifier = if (hasPackAvatar) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(1.5.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = topBarTitleDisplay.primaryTitle,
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
                                    }
                                    if (hasTopSubline) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (topProject != null) {
                                                Text(
                                                    text = topProject,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 10.5.sp,
                                                        lineHeight = 12.5.sp,
                                                    ),
                                                    color = palette.mutedText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (topBranch != null) {
                                                if (topProject != null) {
                                                    Text(
                                                        text = "·",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                        color = palette.mutedText.copy(alpha = 0.7f),
                                                    )
                                                }
                                                if (isTopWt) {
                                                    Row(
                                                        modifier = Modifier
                                                            .weight(1f, fill = false)
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(palette.accentSoft)
                                                            .padding(horizontal = 4.5.dp, vertical = 0.5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.AccountTree,
                                                            contentDescription = null,
                                                            tint = palette.accent,
                                                            modifier = Modifier.size(9.5.dp),
                                                        )
                                                        Text(
                                                            text = topBranch,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                                fontSize = 9.5.sp,
                                                                lineHeight = 11.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = palette.accent,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false),
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        text = topBranch,
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                            fontSize = 10.sp,
                                                            lineHeight = 12.5.sp,
                                                        ),
                                                        color = palette.mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Right 38dp Workspace Extensions Orb（右侧竖栏模式隐藏顶栏右球，将工具收拢到右缘拇指区）
                        if (!isRightThumbRail) {
                            ChatTopRightExtensionOrb(
                                expanded = showWorkspaceMenu,
                                dark = dark,
                                hasArtifacts = workspaceArtifacts.isNotEmpty(),
                                onToggle = { showWorkspaceMenu = !showWorkspaceMenu },
                                shape = topBarOrbShape,
                                useBentoHardBezel = isBentoStudio,
                                dslTopBar = dslTop,
                                dslBezelColor = if (dslTop != null) topBarBezel else null,
                            )
                        }
                    }

                    if (chatDsl?.chat?.headerStage?.kind == dev.keycode.app.ui.theme.DslChatHeaderStageKind.COLLAPSIBLE_CANOPY && activeThemePack != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = chatDsl.railDp.dp, end = chatDsl.railDp.dp, top = 4.dp, bottom = 6.dp),
                        ) {
                            DslChatHeaderStage(
                                spec = chatDsl.chat.headerStage,
                                activePack = activeThemePack,
                                collapsed = canopyCollapsed,
                                onToggleCollapse = {
                                    canopyCollapsed = !canopyCollapsed
                                },
                            )
                        }
                    }

                }
            }

            val toolSubagentEntries = remember(messages, liveStream?.toolCalls, isAgyThread) {
                if (isAgyThread) {
                    extractSubagentEntries(messages, liveStream?.toolCalls.orEmpty())
                } else {
                    emptyList()
                }
            }
            val subagentEntries = remember(toolSubagentEntries, liveSubagents, isAgyThread) {
                if (isAgyThread) {
                    dev.keycode.app.ui.components.mergeSubagentEntries(toolSubagentEntries, liveSubagents)
                } else {
                    emptyList()
                }
            }
            val queuedForThread = state.queuedMessagesByThread[threadId].orEmpty()
            val isThreadBusy = thread?.status == "running" || thread?.status == "waiting"

            // agy 实时子代理列表轮询：同步真实后台 running/completed 状态，并自动发现 swarm / workflow / 嵌套子代理
            LaunchedEffect(threadId, isAgyThread, isThreadBusy, toolSubagentEntries.size) {
                if (!isAgyThread) {
                    liveSubagents = emptyList()
                    return@LaunchedEffect
                }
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
                ExpandedCapsuleDrawer.QUEUE -> queuedForThread.isNotEmpty()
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
            if (todos.isNotEmpty() || subagentEntries.isNotEmpty()) {
                dev.keycode.app.ui.components.SideTodoPopoutOverlay(
                    todos = todos,
                    subagents = subagentEntries,
                    expandedTab = expandedCapsuleDrawer,
                    onSelectTab = { expandedCapsuleDrawer = it },
                    isScrollingChat = listState.isScrollInProgress,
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
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .padding(top = topBarHeightDp, bottom = bottomBarHeightDp),
                )
            }

            // 右侧竖栏骨架（ATELIER_RAIL）：右缘拇指黄金区可折叠竖排快捷条
            if (isRightThumbRail) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .zIndex(3f)
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                        .padding(
                            end = if (rightRailCollapsed) 0.dp else 8.dp,
                            bottom = bottomBarHeightDp + 12.dp,
                        ),
                ) {
                    if (rightRailCollapsed) {
                        val pillShape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
                        Box(
                            modifier = Modifier
                                .liquidGlassPill(shape = pillShape, dark = chromeDark, baseColor = palette.card)
                                .border(0.75.dp, palette.border, pillShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    rightRailCollapsed = false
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
                                .liquidGlassPopover(shape = railShape, dark = chromeDark, baseColor = palette.card)
                                .border(0.8.dp, palette.border, railShape)
                                .padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            val items = listOf(
                                Triple(Icons.Rounded.Apps, "工作区工具") { showWorkspaceMenu = !showWorkspaceMenu },
                                Triple(Icons.Rounded.FolderOpen, "文件") { onOpenFiles(threadId) },
                                Triple(Icons.Rounded.AccountTree, "Git") { onOpenGit(threadId) },
                                Triple(Icons.Rounded.Terminal, "终端") { showBashSheet = true },
                            )
                            items.forEachIndexed { idx, (icon, desc, action) ->
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .springPress(0.90f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (idx == 0) palette.accentSoft else Color.Transparent)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            action()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = desc,
                                        tint = if (idx == 0) palette.accent else palette.foreground,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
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
                                        rightRailCollapsed = true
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

            Column(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
            ) {
                // 悬浮液态玻璃抽屉（Todo / 子代理 / 待发队列 / 双组配额）：不参与 bottomBarHeightPx 测量，
                // 展开时直接浮于对话上方，彻底解决展开抽屉把聊天内容抬高的问题。
                ComposerExpandedDrawerHost(
                    expandedDrawer = expandedCapsuleDrawer,
                    onCollapse = { expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE },
                    todos = todos,
                    subagents = subagentEntries,
                    queuedMessages = queuedForThread,
                    onOpenSubagent = openSubagentSheet,
                    onSendQueuedNow = { item ->
                        stickToBottom = true
                        forceScrollTrigger = SystemClock.uptimeMillis()
                        store.sendQueuedNow(threadId, item.id, isRunning = isThreadBusy) { err ->
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onEditQueued = { item ->
                        store.removeQueuedMessage(threadId, item.id)
                        inputText.value = if (inputText.value.isBlank()) item.text else "${inputText.value}\n${item.text}"
                        if (item.attachments.isNotEmpty()) {
                            pendingAttachments.addAll(item.attachments)
                        }
                    },
                    onRemoveQueued = { item ->
                        store.removeQueuedMessage(threadId, item.id)
                    },
                    onClearQueue = {
                        store.clearQueuedMessages(threadId)
                    },
                    agyAccountInfo = agyAccountInfo,
                    activeModelId = thread?.modelId,
                    agyQuotaRefreshing =
                        state.agyQuotaRefreshingAll ||
                            (agyAccountInfo?.id?.let { it in state.agyQuotaRefreshingIds } == true),
                    onRefreshAgyQuota = {
                        scope.launch {
                            store.loadAgyQuotas(accountId = agyAccountInfo?.id ?: thread?.agyAccount, force = true)
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "刷新额度失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    onOpenFullQuotaSheet = {
                        expandedCapsuleDrawer = ExpandedCapsuleDrawer.NONE
                        showAgyQuotaSheet = true
                    },
                    processReport = hostProcessReport,
                    recyclingProcesses = recyclingProcesses,
                    onRefreshProcesses = refreshHostProcesses,
                    onRecycleIdleProcesses = recycleIdleHostProcesses,
                )

                // 常驻底部 Dock（胶囊行 + 扒栏挂件同层并排 + 待审批条 + 输入框）：
                // 扣除附件弹出层带来的额外高度，确保弹出附件时直接浮于对话上方、不抬高聊天窗口。
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                val baseHeightPx = (coords.size.height - attachOverlayExtraHeightPx[0]).coerceAtLeast(0)
                                if (baseHeightPx > 0 && bottomBarHeightPx != baseHeightPx) {
                                    bottomBarHeightPx = baseHeightPx
                                }
                            },
                ) {
                    val hasComposerPeek = activeThemePack?.effectiveComposerPeekModel != null
                    val hasFloatingCapsules = queuedForThread.isNotEmpty()
                    if (hasFloatingCapsules || hasComposerPeek) {
                        Box(modifier = Modifier.fillMaxWidth().zIndex(2f)) {
                            if (hasFloatingCapsules) {
                                ComposerFloatingCapsulesRow(
                                    expandedDrawer = expandedCapsuleDrawer,
                                    onChangeDrawer = { expandedCapsuleDrawer = it },
                                    todos = todos,
                                    subagents = subagentEntries,
                                    queuedMessages = queuedForThread,
                                    onOpenSubagent = openSubagentSheet,
                                    endReservedDp = if (hasComposerPeek) 92.dp else 0.dp,
                                    modifier = Modifier.align(Alignment.BottomStart),
                                )
                            }
                            if (hasComposerPeek) {
                                dev.keycode.app.ui.components.ThemePackComposerPeekSticker(
                                    modifier = Modifier.align(Alignment.BottomEnd),
                                )
                            }
                        }
                    }

                    var pendingAgyMode by remember(threadId) { mutableStateOf<String?>(null) }
                    var pendingAgyPermission by remember(threadId) { mutableStateOf<String?>(null) }
                    val composerModes =
                        if (!supportsHarnessModes) {
                            emptyList()
                        } else if (isAgyThread) {
                            dev.keycode.app.ui.components.normalizeUnifiedAgyModes(agyModes)
                        } else {
                            agyModes
                        }
                    val resolvedComposerMode =
                        if (isAgyThread) {
                            dev.keycode.app.ui.components.resolveUnifiedAgyModeId(
                                agyMode = thread?.agyMode,
                                agyPermission = thread?.agyPermission,
                                modes = composerModes,
                            )
                        } else {
                            thread?.agyMode
                        }
                    LaunchedEffect(resolvedComposerMode) {
                        if (pendingAgyMode != null && resolvedComposerMode == pendingAgyMode) pendingAgyMode = null
                    }
                    LaunchedEffect(thread?.agyPermission) {
                        if (pendingAgyPermission != null && thread?.agyPermission == pendingAgyPermission) pendingAgyPermission = null
                    }
                    LaunchedEffect(threadId, thread?.status, messages.size) {
                        val creds = store.currentCreds() ?: return@LaunchedEffect
                        runCatching { store.api.listQueuedMessages(creds, threadId) }
                            .onSuccess { daemonQueueItems = it }
                    }

                    val threadOutboxItems = remember(state.offlineOutbox, threadId) {
                        state.offlineOutbox.filter { it.threadId == threadId }
                    }
                    val pendingRequest = thread?.pendingRequest
                    val attachedDrawerEntries = buildList {
                        if (state.connectionState != ConnectionState.CONNECTED) {
                            add(
                                ComposerDrawerEntry(
                                    id = "connection",
                                    group = ComposerDrawerGroup.ENVIRONMENT,
                                    tone = if (state.connectionState == ConnectionState.CONNECTING) {
                                        ComposerDrawerTone.DEFAULT
                                    } else {
                                        ComposerDrawerTone.DANGER
                                    },
                                ) {
                                    ConnectionStatusDrawerRow(
                                        connectionState = state.connectionState,
                                        connectionError = state.connectionError,
                                        onRetry = {
                                            loadingError = null
                                            store.reconnectNow(threadId)
                                            reloadNonce++
                                        },
                                    )
                                },
                            )
                        }
                        if (threadOutboxItems.isNotEmpty()) {
                            add(
                                ComposerDrawerEntry(
                                    id = "offline-outbox",
                                    group = ComposerDrawerGroup.ENVIRONMENT,
                                    tone = ComposerDrawerTone.WARNING,
                                ) {
                                    OfflineOutboxDrawerRow(
                                        items = threadOutboxItems,
                                        isConnected = state.connectionState == ConnectionState.CONNECTED,
                                        onRetryAll = { store.drainOfflineOutbox() },
                                        onRemove = { store.removeOfflineOutboxItem(it) },
                                        onClear = { store.clearOfflineOutbox(threadId) },
                                    )
                                },
                            )
                        }
                        if (freshSessionArmed) {
                            add(
                                ComposerDrawerEntry(
                                    id = "fresh-session-armed",
                                    group = ComposerDrawerGroup.ATTENTION,
                                    tone = ComposerDrawerTone.DEFAULT,
                                ) {
                                    FreshSessionArmedDrawerRow(
                                        onDismiss = { freshSessionArmed = false },
                                    )
                                },
                            )
                        }
                        if (daemonQueueItems.isNotEmpty()) {
                            add(
                                ComposerDrawerEntry(
                                    id = "daemon-queue",
                                    group = ComposerDrawerGroup.ATTENTION,
                                    tone = ComposerDrawerTone.DEFAULT,
                                ) {
                                    QueuedMessagesDrawerRow(
                                        items = daemonQueueItems,
                                        onSendNow = { itemId ->
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.sendQueuedMessageNow(creds, threadId, itemId) }
                                                    .onSuccess { updated ->
                                                        daemonQueueItems = updated
                                                        store.openThread(threadId)
                                                    }
                                                    .onFailure { Toast.makeText(context, it.message ?: "插队发送失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        },
                                        onRemove = { itemId ->
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.removeQueuedMessage(creds, threadId, itemId) }
                                                    .onSuccess { daemonQueueItems = it }
                                                    .onFailure { Toast.makeText(context, it.message ?: "移除失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        },
                                        onClearAll = {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching { store.api.clearQueuedMessages(creds, threadId) }
                                                    .onSuccess { daemonQueueItems = it }
                                                    .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        },
                                    )
                                },
                            )
                        }
                        if (pendingRequest != null) {
                            add(
                                ComposerDrawerEntry(
                                    id = "pending-request:${pendingRequest.id}",
                                    group = ComposerDrawerGroup.ATTENTION,
                                    tone = resolvePendingRequestDrawerTone(pendingRequest),
                                ) {
                                    PendingRequestBanner(
                                        request = pendingRequest,
                                        attached = true,
                                        onRespond = { value, confirmed, cancelled ->
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                runCatching {
                                                    store.api.respondUiRequest(
                                                        creds = creds,
                                                        threadId = threadId,
                                                        requestId = pendingRequest.id,
                                                        value = value,
                                                        confirmed = confirmed,
                                                        cancelled = cancelled,
                                                    )
                                                }.onFailure {
                                                    Toast.makeText(context, it.message ?: "回复请求失败", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }

                    ThreeTierComposer(
                    attachOverlayExtraHeightOut = attachOverlayExtraHeightPx,
                    dismissAttachDrawerNonce = dismissAttachDrawerNonce,
                    attachedTopContent = if (attachedDrawerEntries.isNotEmpty()) {
                        {
                            ComposerAttachedDrawerStack(
                                entries = attachedDrawerEntries,
                            )
                        }
                    } else {
                        null
                    },
                    showPeekSticker = false,
                    horizontalMarginOverrideDp = if (isInsetChatStage && chatDslStage?.wrapComposer == true) {
                        (chatDslStage.insetHorizontalDp + 10).dp
                    } else {
                        null
                    },
                    bottomMarginOverrideDp = if (isInsetChatStage && chatDslStage?.wrapComposer == true) {
                        16.dp
                    } else {
                        null
                    },
                    textState = inputText,
                    onTextChange = { inputText.value = it },
                    isRunning = thread?.status == "running" || thread?.status == "waiting",
                    isCompacting = thread?.isCompacting == true,
                    provider = thread?.provider,
                    modelId = thread?.modelId,
                    thinkingLevel = thread?.thinkingLevel ?: "medium",
                    availableThinkingLevels = detail?.availableThinkingLevels.orEmpty(),
                    models = when {
                        isAgyThread -> agyModels
                        isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
                        else -> state.models
                    },
                    commands = if (isAgyThread && state.agyCommands.isNotEmpty()) state.agyCommands else state.commands,
                    agyModes = composerModes,
                    agySandboxAvailable = agySandboxAvailable,
                    agyMode = resolvedComposerMode,
                    pendingAgyMode = pendingAgyMode,
                    onSelectAgyMode = { modeId ->
                        pendingAgyMode = modeId
                        scope.launch {
                            val creds = store.currentCreds() ?: run {
                                pendingAgyMode = null
                                return@launch
                            }
                            runCatching {
                                if (isAgyThread) {
                                    if (modeId == "yolo") {
                                        val modeRes = runCatching { store.api.updateAgyMode(creds, threadId, "yolo") }
                                        if (modeRes.isFailure) {
                                            // 兼容未重启前的旧 daemon：不支持直接切 yolo 时走 permission=auto
                                            store.api.updateAgyPermission(creds, threadId, "auto")
                                        }
                                    } else {
                                        store.api.updateAgyMode(creds, threadId, modeId)
                                        val desiredPerm = if (modeId == "default") "ask" else "follow"
                                        if (thread?.agyPermission != desiredPerm) {
                                            runCatching { store.api.updateAgyPermission(creds, threadId, desiredPerm) }
                                        }
                                    }
                                } else {
                                    store.api.updateAgyMode(creds, threadId, modeId)
                                }
                            }
                                .onSuccess { store.openThread(threadId) }
                                .onFailure {
                                    pendingAgyMode = null
                                    Toast.makeText(context, it.message ?: "切换模式失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    agyPermission = thread?.agyPermission ?: "follow",
                    pendingAgyPermission = pendingAgyPermission,
                    onSelectAgyPermission =
                        if (isAgyThread) {
                            null
                        } else {
                            { policy ->
                                pendingAgyPermission = policy
                                scope.launch {
                                    val creds = store.currentCreds() ?: run {
                                        pendingAgyPermission = null
                                        return@launch
                                    }
                                    runCatching { store.api.updateAgyPermission(creds, threadId, policy) }
                                        .onSuccess { store.openThread(threadId) }
                                        .onFailure {
                                            pendingAgyPermission = null
                                            Toast.makeText(context, it.message ?: "更新权限策略失败", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            }
                        },
                    driver = currentDriver,
                    agyQuota = agyAccountInfo?.quota,
                    onOpenAgyQuota =
                        if (isAgyThread && agyAccountInfo != null) {
                            {
                                val next =
                                    if (expandedCapsuleDrawer == ExpandedCapsuleDrawer.QUOTA) {
                                        ExpandedCapsuleDrawer.NONE
                                    } else {
                                        ExpandedCapsuleDrawer.QUOTA
                                    }
                                expandedCapsuleDrawer = next
                                if (next == ExpandedCapsuleDrawer.QUOTA && agyAccountInfo.quota == null) {
                                    scope.launch {
                                        store.loadAgyQuotas(accountId = agyAccountInfo.id, force = false)
                                    }
                                }
                            }
                        } else {
                            null
                        },
                    quotaDrawerExpanded = expandedCapsuleDrawer == ExpandedCapsuleDrawer.QUOTA,
                    canCompact = canCompact,
                    compactBeforeSendArmed = compactBeforeSendArmed,
                    onToggleCompactBeforeSend = { compactBeforeSendArmed = !compactBeforeSendArmed },
                    contextStats =
                        detail?.contextStats ?: dev.keycode.app.data
                            .ContextStats(),
                    pendingAttachments = pendingAttachments.toList(),
                    pendingCitations = pendingCitations.toList(),
                    onRemoveCitation = { citeId -> pendingCitations.removeAll { it.id == citeId } },
                    onUpdateCitation = { updated ->
                        val idx = pendingCitations.indexOfFirst { it.id == updated.id }
                        if (idx >= 0) pendingCitations[idx] = updated
                    },
                    onUploadAttachment = { name, mime, b64 ->
                        val creds = store.currentCreds() ?: return@ThreeTierComposer null
                        runCatching { store.api.uploadAttachment(creds, name, mime, b64) }
                            .onSuccess { uploaded ->
                                if (mime.startsWith("image/", ignoreCase = true) && !mime.equals("image/svg+xml", ignoreCase = true)) {
                                    val decoded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull()
                                    }
                                    if (decoded != null) stagedImageBytes[uploaded.id] = decoded
                                }
                            }
                            .getOrNull()
                    },
                    onAddAttachment = { pendingAttachments.add(it) },
                    onRemoveAttachment = { id ->
                        pendingAttachments.removeAll { it.id == id }
                        stagedImageBytes.remove(id)
                    },
                    onAnnotateAttachment = { att -> annotatingAttachment = att },
                    onPreviewAttachment = { att -> previewingAttachment = att },
                    onSelectModel = { m ->
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching {
                                store.api.updateModelAndThinking(
                                    creds = creds,
                                    threadId = threadId,
                                    provider = m.provider,
                                    modelId = m.id,
                                )
                            }.onSuccess {
                                store.openThread(threadId)
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "切换模型失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onSelectThinking = { lv ->
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching {
                                store.api.updateModelAndThinking(
                                    creds = creds,
                                    threadId = threadId,
                                    thinkingLevel = lv,
                                )
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "设置思考档位失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onOpenContextSheet = { showContextSheet = true },
                    onSearchFiles = { q ->
                        val creds = store.currentCreds() ?: return@ThreeTierComposer emptyList()
                        runCatching { store.api.searchWorkspaceFiles(creds, threadId, q) }.getOrDefault(emptyList())
                    },
                    onSend = { mode ->
                        val rawOutgoing = inputText.value.trim()
                        val baseOutgoing = if (rawOutgoing.startsWith("／")) "/${rawOutgoing.drop(1)}" else rawOutgoing
                        val pendingAttachmentsSnapshot = pendingAttachments.toList()
                        val pendingCitationsSnapshot = pendingCitations.toList()
                        val isInstantSlash = pendingCitationsSnapshot.isEmpty() && (
                            baseOutgoing == "/compact" ||
                                baseOutgoing == "/git" ||
                                baseOutgoing == "/search" ||
                                baseOutgoing == "/clear" ||
                                baseOutgoing == "/parse" ||
                                baseOutgoing.startsWith("/parse ") ||
                                baseOutgoing.startsWith("/parse\n")
                            )
                        val outgoing = if (isInstantSlash) {
                            baseOutgoing
                        } else {
                            composeMessageWithCitations(baseOutgoing, pendingCitationsSnapshot)
                        }
                        if (outgoing == "/compact") {
                            inputText.value = ""
                            if (!canCompact) {
                                Toast.makeText(
                                    context,
                                    "当前渠道不支持上下文压缩，可用 /clear 重开上下文",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                return@ThreeTierComposer
                            }
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                Toast.makeText(context, "正在压缩历史上下文…", Toast.LENGTH_SHORT).show()
                                runCatching { store.api.compactThread(creds, threadId) }
                                    .onSuccess { msg ->
                                        Toast.makeText(context, msg ?: "上下文已压缩", Toast.LENGTH_SHORT).show()
                                        store.openThread(threadId)
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "压缩失败", Toast.LENGTH_SHORT).show() }
                            }
                            return@ThreeTierComposer
                        }
                        if (outgoing == "/git") {
                            inputText.value = ""
                            onOpenGit(threadId)
                            return@ThreeTierComposer
                        }
                        if (outgoing == "/search") {
                            inputText.value = ""
                            onOpenFiles(threadId)
                            return@ThreeTierComposer
                        }
                        if (outgoing == "/clear") {
                            inputText.value = ""
                            if (!freshSessionArmed) {
                                freshSessionArmed = true
                                Toast.makeText(context, "已武装新上下文：发送下一条消息时清空（再输 /clear 立即清空）", Toast.LENGTH_SHORT).show()
                            } else {
                                freshSessionArmed = false
                                scope.launch {
                                    val creds = store.currentCreds() ?: return@launch
                                    runCatching { store.api.clearThreadContext(creds, threadId) }
                                        .onSuccess { Toast.makeText(context, "已立即清空上下文", Toast.LENGTH_SHORT).show() }
                                        .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
                                }
                            }
                            return@ThreeTierComposer
                        }
                        if (outgoing == "/parse") {
                            inputText.value = ""
                            webParseUrlPrefill = ""
                            showWebParseUrlDialog = true
                            return@ThreeTierComposer
                        }
                        if (outgoing.startsWith("/parse ") || outgoing.startsWith("/parse\n")) {
                            val parsedTarget = parseSlashParseCommandUrl(outgoing)
                            if (parsedTarget != null) {
                                inputText.value = ""
                                launchWebParse(parsedTarget)
                            } else {
                                Toast.makeText(context, "请输入有效链接，例如：/parse https://example.com", Toast.LENGTH_SHORT).show()
                            }
                            return@ThreeTierComposer
                        }

                        val runClearBeforeSend = freshSessionArmed
                        val runCompactBeforeSend = !runClearBeforeSend && compactBeforeSendArmed && canCompact
                        freshSessionArmed = false
                        compactBeforeSendArmed = false
                        inputText.value = ""
                        pendingAttachments.clear()
                        pendingCitations.clear()
                        if (outgoing.isNotBlank() && !outgoing.startsWith("/")) {
                            sentHistory = PromptStashStore.recordHistory(context, outgoing)
                            chatEnvController?.onUserMessageSent(outgoing, chatActivePack?.pack?.manifest)
                        }
                        val shouldQueueLocally =
                            (thread?.status == "running" || thread?.status == "waiting") &&
                                (mode == "follow_up" || (supportsHarnessModes && mode != "steer"))
                        if (shouldQueueLocally) {
                            val creds = store.currentCreds()
                            if (creds != null) {
                                scope.launch {
                                    runCatching {
                                        store.api.enqueueMessage(
                                            creds = creds,
                                            threadId = threadId,
                                            text = outgoing,
                                            mode = mode,
                                            attachmentIds = pendingAttachmentsSnapshot.map { it.id },
                                        )
                                    }.onSuccess { res ->
                                        daemonQueueItems = res.items
                                        Toast.makeText(context, "已持久化加入宿主机待发队列（${res.items.size} 条）", Toast.LENGTH_SHORT).show()
                                    }.onFailure {
                                        // 兼容旧版未支持 /queue 的守护进程
                                        store.enqueueMessage(threadId, outgoing, pendingAttachmentsSnapshot)
                                        Toast.makeText(context, "已加入本地待发队列，本轮结束后自动发送", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else {
                                store.enqueueMessage(threadId, outgoing, pendingAttachmentsSnapshot)
                                Toast.makeText(context, "已加入待发队列，本轮结束后自动发送", Toast.LENGTH_SHORT).show()
                            }
                        } else if (runClearBeforeSend || runCompactBeforeSend) {
                            scope.launch {
                                val creds = store.currentCreds()
                                if (creds != null) {
                                    if (runClearBeforeSend) {
                                        runCatching { store.api.clearThreadContext(creds, threadId) }
                                    } else {
                                        Toast.makeText(context, "正在先压缩上下文再发送…", Toast.LENGTH_SHORT).show()
                                        runCatching { store.api.compactThread(creds, threadId) }
                                    }
                                }
                                stickToBottom = true
                                forceScrollTrigger = SystemClock.uptimeMillis()
                                store.sendOptimistic(threadId, outgoing, mode, pendingAttachmentsSnapshot) { err ->
                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } else {
                            stickToBottom = true
                            forceScrollTrigger = SystemClock.uptimeMillis()
                            store.sendOptimistic(threadId, outgoing, mode, pendingAttachmentsSnapshot) { err ->
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onAbort = {
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.abortThread(creds, threadId) }
                        }
                    },
                    onRefreshModels = {
                        if (isAgyThread) {
                            val creds = store.currentCreds()
                            if (creds == null) {
                                Result.failure(IllegalStateException("未连接"))
                            } else {
                                runCatching {
                                    val models = store.api.fetchAgyModels(creds, force = true)
                                    agyModels = models.map { it.toModelDescriptor() }
                                    models.size
                                }
                            }
                        } else {
                            store.refreshCatalog().map { it.models.size }
                        }
                    },
                    enterBehavior = state.preferences.composerEnterBehavior,
                    voiceConfig = state.preferences.toVoiceConfig(),
                    stashedDraftCount = stashedDrafts.size,
                    onStashCurrentDraft = {
                        val current = inputText.value.trim()
                        if (current.isNotEmpty()) {
                            stashedDrafts = PromptStashStore.stashDraft(context, current)
                            inputText.value = ""
                            Toast.makeText(context, "草稿已暂存（共 ${stashedDrafts.size} 条）", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenStashSheet = {
                        stashedDrafts = PromptStashStore.loadStashed(context)
                        sentHistory = PromptStashStore.loadHistory(context)
                        showPromptStashSheet = true
                    },
                    onOpenWebParse = { prefill ->
                        webParseUrlPrefill = prefill.orEmpty()
                        showWebParseUrlDialog = true
                    },
                )
                }
            }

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
                onOpenAgyCapabilities = { showAgyCapabilitiesSheet = true },
                onReturnHome = { (onReturnHome ?: onBack)() },
            )
        }
    }


    if (showModelPicker) {
        ModelPickerSheet(
            models = when {
                isAgyThread -> agyModels
                isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
                else -> state.models
            },
            selectedProvider = thread?.provider,
            selectedModelId = thread?.modelId,
            onPick = { m ->
                showModelPicker = false
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.updateModelAndThinking(
                            creds = creds,
                            threadId = threadId,
                            provider = m.provider,
                            modelId = m.id,
                        )
                    }.onSuccess {
                        store.openThread(threadId)
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "切换模型失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showModelPicker = false },
            onRefreshModels = {
                if (isAgyThread) {
                    val creds = store.currentCreds()
                    if (creds == null) {
                        Result.failure(IllegalStateException("未连接"))
                    } else {
                        runCatching {
                            val models = store.api.fetchAgyModels(creds, force = true)
                            agyModels = models.map { it.toModelDescriptor() }
                            models.size
                        }
                    }
                } else {
                    store.refreshCatalog().map { it.models.size }
                }
            },
            driver = currentDriver,
            thinkingLevel = thread?.thinkingLevel ?: "medium",
            thinkingLevels = detail?.availableThinkingLevels.orEmpty(),
            onSelectThinking = { lv ->
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.updateModelAndThinking(
                            creds = creds,
                            threadId = threadId,
                            thinkingLevel = lv,
                        )
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "设置思考档位失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSwitchChannel = {
                showModelPicker = false
                showEngineSheet = true
            },
        )
    }

    openSubagent?.let { (childId, label) ->
        val mergedForSheet = remember(messages, liveStream?.toolCalls, liveSubagents, isAgyThread) {
            if (isAgyThread) {
                dev.keycode.app.ui.components.mergeSubagentEntries(
                    extractSubagentEntries(messages, liveStream?.toolCalls.orEmpty()),
                    liveSubagents,
                )
            } else {
                emptyList()
            }
        }
        SubagentTranscriptSheet(
            store = store,
            threadId = threadId,
            childId = childId,
            title = label,
            allSubagents = mergedForSheet,
            onSwitchSubagent = { nextId, nextTitle -> openSubagent = nextId to nextTitle },
            onDismiss = { openSubagent = null },
        )
    }
    if (showContextSheet && detail != null) {
        ContextDetailsSheet(
            stats = detail.contextStats,
            modelLabel = "${thread?.provider ?: "默认"} / ${thread?.modelId ?: "自动"}",
            isCompacting = thread?.isCompacting == true,
            isBusy = thread?.status == "running",
            canCompact = canCompact,
            onDismiss = { showContextSheet = false },
            onCompact = {
                if (!canCompact) {
                    Toast.makeText(context, "当前渠道不支持上下文压缩", Toast.LENGTH_SHORT).show()
                } else {
                    showContextSheet = false
                    scope.launch {
                        val creds = store.currentCreds() ?: return@launch
                        Toast.makeText(context, "正在压缩历史上下文…", Toast.LENGTH_SHORT).show()
                        runCatching { store.api.compactThread(creds, threadId) }
                            .onSuccess { msg ->
                                Toast.makeText(context, msg ?: "上下文已压缩", Toast.LENGTH_SHORT).show()
                                store.openThread(threadId)
                            }
                            .onFailure { err ->
                                Toast.makeText(context, err.message ?: "压缩失败", Toast.LENGTH_SHORT).show()
                            }
                    }
                }
            },
            onClear = {
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching { store.api.clearThreadContext(creds, threadId) }
                }
            },
        )
    }

    if (showAgyCapabilitiesSheet) {
        AntigravityCapabilitiesSheet(
            store = store,
            threadId = threadId,
            onDismiss = { showAgyCapabilitiesSheet = false },
        )
    }

    if (showEngineSheet) {
        EngineSwitchSheet(
            channels = state.channels,
            currentChannelId = thread?.channelId,
            currentEngine = thread?.engine ?: "pi",
            currentAccount = thread?.agyAccount,
            accounts = state.agyAccounts,
            isBusy = thread?.status == "running",
            onLoadQuotas = {
                scope.launch { store.loadAgyQuotas(force = false) }
            },
            onDismiss = { showEngineSheet = false },
            onSwitch = { channelId, engine, account, carry ->
                showEngineSheet = false
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.switchThreadChannel(
                            creds = creds,
                            threadId = threadId,
                            channelId = channelId,
                            engine = engine,
                            agyAccount = account,
                            carryHistory = carry,
                        )
                    }
                        .onSuccess {
                            store.openThread(threadId)
                            store.refreshBootstrap()
                        }
                        .onFailure {
                            Toast.makeText(
                                context,
                                it.message ?: "切换渠道失败",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                }
            },
        )
    }

    if (showAgyQuotaSheet) {
        AgyQuotaSheet(
            accounts = state.agyAccounts,
            focusedAccountId = thread?.agyAccount,
            isRefreshingAll = state.agyQuotaRefreshingAll,
            refreshingIds = state.agyQuotaRefreshingIds,
            onAutoLoad = {
                scope.launch { store.loadAgyQuotas(force = false) }
            },
            onRefreshAll = {
                scope.launch {
                    store.loadAgyQuotas(force = true).onFailure {
                        Toast.makeText(context, it.message ?: "刷新额度失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onRefreshAccount = { accountId ->
                scope.launch {
                    store.loadAgyQuotas(accountId = accountId, force = true).onFailure {
                        Toast.makeText(context, it.message ?: "刷新额度失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showAgyQuotaSheet = false },
        )
    }
    if (showBashSheet) {
        QuickBashSheet(
            workspaceLabel = thread?.worktreePath ?: thread?.cwd.orEmpty(),
            onDismiss = { showBashSheet = false },
            onRun = { cmd ->
                val creds = store.currentCreds() ?: error("未连接")
                store.api.runBash(creds, threadId, cmd)
            },
            onSendToAgent = { snippet ->
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n$snippet"
            },
            onOpenUrl = { url ->
                browserSession.openUrl(url, PreviewBrowserDisplayMode.FULLSCREEN)
            },
            onLoadProjectActions = {
                val creds = store.currentCreds() ?: return@QuickBashSheet emptyList()
                store.api.listProjectActions(creds, threadId)
            },
            pty = PtyTerminalCallbacks(
                onOpen = { restart ->
                    val creds = store.currentCreds() ?: error("未连接")
                    store.api.openTerminal(creds, threadId, restart = restart)
                },
                onPoll = { sinceSeq ->
                    val creds = store.currentCreds() ?: error("未连接")
                    store.api.pollTerminal(creds, threadId, sinceSeq = sinceSeq)
                },
                onWrite = { data ->
                    val creds = store.currentCreds() ?: error("未连接")
                    store.api.writeTerminalInput(creds, threadId, data)
                },
                onSignal = { sig ->
                    val creds = store.currentCreds() ?: error("未连接")
                    store.api.sendTerminalSignal(creds, threadId, sig)
                },
                onClear = {
                    val creds = store.currentCreds() ?: error("未连接")
                    store.api.clearTerminal(creds, threadId)
                },
            ),
        )
    }

    if (browserSession.displayMode == PreviewBrowserDisplayMode.FULLSCREEN) {
        val creds = store.currentCreds()
        PreviewBrowserDialog(
            session = browserSession,
            daemonBaseUrl = creds?.baseUrl,
            accessToken = scopedPreviewToken ?: creds?.accessToken,
            onFetchLocalServers = {
                val activeCreds = store.currentCreds() ?: return@PreviewBrowserDialog emptyList()
                store.api.fetchPreviewPorts(activeCreds)
            },
            onSendToAgent = { snippet ->
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n$snippet"
            },
            onAttachScreenshot = { fileName, base64Png, pageUrl ->
                val activeCreds = store.currentCreds()
                    ?: return@PreviewBrowserDialog Result.failure(IllegalStateException("尚未连接主机"))
                runCatching {
                    val uploaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        store.api.uploadAttachment(activeCreds, fileName, "image/png", base64Png)
                    }
                    pendingAttachments.add(uploaded)
                    if (inputText.value.isBlank()) {
                        inputText.value = "请查看这张浏览器截图（$pageUrl）："
                    }
                }
            },
            onParseWebPage = { url, renderedHtml ->
                val activeCreds = store.currentCreds()
                    ?: return@PreviewBrowserDialog Result.failure(IllegalStateException("尚未连接主机"))
                runCatching { store.api.parseWebPage(activeCreds, url, renderedHtml) }
            },
            onAttachParsedWebPage = { page ->
                attachParsedWebPage(page)
            },
        )
    }

    if (showWebParseUrlDialog) {
        WebParseUrlDialog(
            initialUrl = webParseUrlPrefill,
            onDismiss = { showWebParseUrlDialog = false },
            onSubmit = { targetUrl ->
                showWebParseUrlDialog = false
                launchWebParse(targetUrl)
            },
        )
    }

    webParseActiveUrl?.let { targetUrl ->
        WebPageParserDialog(
            targetUrl = targetUrl,
            loading = webParseLoading,
            page = webParseResult,
            errorMessage = webParseError,
            onDismiss = {
                webParseActiveUrl = null
                webParseLoading = false
                webParseResult = null
                webParseError = null
            },
            onRetry = { launchWebParse(targetUrl) },
            onOpenInBrowser = { url ->
                browserSession.openUrl(url, PreviewBrowserDisplayMode.FULLSCREEN)
            },
            onAttachMarkdown = { page -> attachParsedWebPage(page) },
            onInsertToComposer = { page ->
                val snippet = buildParsedWebInlinePrompt(page)
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n\n$snippet"
                Toast.makeText(context, "已填入网页正文到输入框", Toast.LENGTH_SHORT).show()
            },
        )
    }

    openArtifactId?.let { artId ->
        ArtifactViewerDialog(
            artifactId = artId,
            fetchArtifact = { id, version -> store.fetchArtifact(id, version) },
            onRestoreVersion = { id, version -> store.restoreArtifactVersion(id, version) },
            onSendFeedback = { prompt ->
                stickToBottom = true
                forceScrollTrigger = SystemClock.uptimeMillis()
                store.sendOptimistic(threadId, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            },
            onOpenArtifact = { targetId -> openArtifactId = targetId },
            onActivateThemePack = { pack ->
                scope.launch {
                    store.prefs.activateThemePack(
                        packId = pack.id,
                        suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                        topSafeDp = pack.manifest.stage.topSafeDp,
                        cardAlpha = pack.manifest.stage.cardAlpha,
                        scrimAlpha = pack.manifest.stage.scrimAlpha,
                        composerBgAlpha = pack.manifest.composer.bgAlpha,
                        bubbleCornerDp = pack.manifest.bubble.cornerDp,
                    )
                }
            },
            onDismiss = { openArtifactId = null },
        )
    }

    if (showArtifactLibrary) {
        val workspaceName = workspaceCwd?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "当前工作区"
        ArtifactLibrarySheet(
            artifacts = workspaceArtifacts,
            workspaceLabel = workspaceName,
            loading = artifactsLoading,
            onRefresh = {
                scope.launch {
                    artifactsLoading = true
                    store.loadArtifacts(workspaceCwd = workspaceCwd)
                    artifactsLoading = false
                }
            },
            onOpenArtifact = { id -> openArtifactId = id },
            onDeleteArtifact = { id ->
                scope.launch {
                    store.deleteArtifact(id).onFailure {
                        Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showArtifactLibrary = false },
        )
    }

    quickPreviewFile?.let { target ->
        WorkspaceFileQuickPreviewDialog(
            target = target,
            onReadFile = { relPath ->
                val creds = store.currentCreds() ?: error("尚未连接主机")
                store.api.readFilePreview(creds, threadId, relPath)
            },
            onQuoteCodeToAgent = { snippet ->
                inputText.value = if (inputText.value.isBlank()) snippet else "${inputText.value}\n$snippet"
            },
            onDownloadRawBytes = { relPath ->
                val creds = store.currentCreds() ?: error("尚未连接主机")
                store.api.downloadWorkspaceFileBytes(creds, threadId, relPath)
            },
            onActivateThemePack = { pack ->
                scope.launch {
                    store.prefs.activateThemePack(
                        packId = pack.id,
                        suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                        topSafeDp = pack.manifest.stage.topSafeDp,
                        cardAlpha = pack.manifest.stage.cardAlpha,
                        scrimAlpha = pack.manifest.stage.scrimAlpha,
                        composerBgAlpha = pack.manifest.composer.bgAlpha,
                        bubbleCornerDp = pack.manifest.bubble.cornerDp,
                    )
                }
            },
            onDismiss = { quickPreviewFile = null },
        )
    }

    if (showPromptStashSheet) {
        PromptStashSheet(
            stashedDrafts = stashedDrafts,
            sentHistory = sentHistory,
            onPickItem = { item, fromStash ->
                val current = inputText.value.trim()
                if (current.isNotEmpty() && current != item.text) {
                    stashedDrafts = PromptStashStore.stashDraft(context, current)
                }
                if (fromStash) {
                    stashedDrafts = PromptStashStore.removeStashed(context, item.id)
                }
                inputText.value = item.text
            },
            onDeleteStash = { id ->
                stashedDrafts = PromptStashStore.removeStashed(context, id)
            },
            onClearHistory = {
                sentHistory = PromptStashStore.clearHistory(context)
            },
            onDismiss = { showPromptStashSheet = false },
        )
    }

    quoteSourceMarkdown?.let { md ->
        AssistantQuotePickerSheet(
            sourceMarkdown = md,
            onConfirmQuote = { excerpt ->
                addCitationChip(excerpt)
            },
            onDismiss = { quoteSourceMarkdown = null },
        )
    }

    if (showCheckpointsSheet) {
        CheckpointsSheet(
            checkpoints = checkpoints,
            loading = checkpointsLoading,
            onRefresh = {
                val creds = store.currentCreds() ?: return@CheckpointsSheet
                checkpointsLoading = true
                scope.launch {
                    runCatching { store.api.listCheckpoints(creds, threadId) }
                        .onSuccess { checkpoints = it }
                        .onFailure { Toast.makeText(context, it.message ?: "读取检查点失败", Toast.LENGTH_SHORT).show() }
                    checkpointsLoading = false
                }
            },
            onCaptureManual = { label ->
                val creds = store.currentCreds()
                    ?: return@CheckpointsSheet Result.failure(IllegalStateException("尚未连接主机"))
                runCatching {
                    val res = store.api.createCheckpoint(creds, threadId, label)
                    checkpoints = res.checkpoints
                    res.checkpoint
                }
            },
            onLoadDiff = { chkId ->
                val creds = store.currentCreds()
                    ?: return@CheckpointsSheet Result.failure(IllegalStateException("尚未连接主机"))
                runCatching { store.api.getCheckpointDiff(creds, threadId, chkId) }
            },
            onRestore = { chkId ->
                val creds = store.currentCreds()
                    ?: return@CheckpointsSheet Result.failure(IllegalStateException("尚未连接主机"))
                runCatching {
                    val res = store.api.restoreCheckpoint(creds, threadId, chkId)
                    checkpoints = res.checkpoints
                    res
                }
            },
            onDismiss = { showCheckpointsSheet = false },
        )
    }

    LaunchedEffect(showWorktreeHandoffDialog, threadId) {
        if (showWorktreeHandoffDialog) {
            val creds = store.currentCreds() ?: return@LaunchedEffect
            val status = runCatching { store.api.getGitStatus(creds, threadId) }.getOrNull()
            val wts = runCatching { store.api.listGitWorktrees(creds, threadId) }.getOrNull()
            chatGitStatusResp = status
            chatWorktreesResp = wts
            if (status != null && !status.status.isRepo) {
                showWorktreeHandoffDialog = false
                Toast.makeText(context, "当前会话目录不是 Git 仓库", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (showWorktreeHandoffDialog) {
        WorktreeHandoffDialog(
            threadTitle = thread?.title ?: "当前会话",
            currentBranch = chatGitStatusResp?.status?.branch ?: thread?.branch,
            branches = chatGitStatusResp?.branches?.takeIf { it.isNotEmpty() }
                ?: chatWorktreesResp?.branches.orEmpty(),
            existingWorktrees = chatWorktreesResp?.worktrees.orEmpty(),
            dirtyCount = chatGitStatusResp?.status?.files?.size ?: 0,
            hasSetupScript = chatWorktreesResp?.hasSetupScript == true,
            setupScriptPreview = chatWorktreesResp?.setupScriptPreview,
            preferences = state.preferences,
            busy = worktreeHandoffBusy,
            onDismiss = { if (!worktreeHandoffBusy) showWorktreeHandoffDialog = false },
            onCreateAndSwitch = { branchName, options ->
                val creds = store.currentCreds() ?: return@WorktreeHandoffDialog
                worktreeHandoffBusy = true
                scope.launch {
                    runCatching {
                        store.api.createOrAttachWorktree(
                            creds = creds,
                            threadId = threadId,
                            branchName = branchName,
                            worktreeOptions = options,
                        )
                    }.onSuccess { res ->
                        showWorktreeHandoffDialog = false
                        val summary = summarizeWorktreeMetaFeedback(res.worktreeMeta)
                        val msg = buildString {
                            append("已切换到 Worktree: ${res.thread.branch ?: ""}")
                            if (!summary.isNullOrBlank()) append(" ($summary)")
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        store.refreshBootstrap()
                        store.openThread(threadId)
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "切换 Worktree 失败", Toast.LENGTH_LONG).show()
                    }
                    worktreeHandoffBusy = false
                }
            },
            onAttachExisting = { targetPath ->
                val creds = store.currentCreds() ?: return@WorktreeHandoffDialog
                worktreeHandoffBusy = true
                scope.launch {
                    runCatching {
                        store.api.createOrAttachWorktree(
                            creds = creds,
                            threadId = threadId,
                            attachWorktreePath = targetPath,
                        )
                    }.onSuccess { res ->
                        showWorktreeHandoffDialog = false
                        Toast.makeText(
                            context,
                            "已切换到 ${res.thread.branch ?: "工作区"}",
                            Toast.LENGTH_SHORT,
                        ).show()
                        store.refreshBootstrap()
                        store.openThread(threadId)
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "切换失败", Toast.LENGTH_LONG).show()
                    }
                    worktreeHandoffBusy = false
                }
            },
        )
    }

    forkTarget?.let { (upToMsgId, preview) ->
        ForkThreadDialog(
            sourceTitle = thread?.title ?: "当前会话",
            upToMessagePreview = preview.takeIf { it.isNotBlank() },
            onConfirm = { newTitle, createWorktree, branchName ->
                forkTarget = null
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.forkThread(
                            creds = creds,
                            threadId = threadId,
                            upToMessageId = upToMsgId,
                            title = newTitle,
                            createWorktree = createWorktree,
                            branchName = branchName,
                            worktreeOptions = state.preferences.toWorktreeCreateOptions(),
                        )
                    }.onSuccess { res ->
                        Toast.makeText(
                            context,
                            "已分叉新会话（复制 ${res.copiedMessages} 条消息）",
                            Toast.LENGTH_SHORT,
                        ).show()
                        store.refreshBootstrap()
                        onOpenThread?.invoke(res.thread.id) ?: store.openThread(res.thread.id)
                    }.onFailure { e ->
                        Toast.makeText(context, e.message ?: "分叉会话失败", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { forkTarget = null },
        )
    }

    previewingAttachment?.let { targetAtt ->
        dev.keycode.app.ui.components.AttachmentPreviewSheet(
            attachment = targetAtt,
            initialBytes = stagedImageBytes[targetAtt.id],
            onLoadBytes = { att ->
                val creds = store.currentCreds() ?: return@AttachmentPreviewSheet null
                runCatching { store.api.downloadAttachmentBytes(creds, att.id) }.getOrNull()
            },
            onCopyPath = {
                Toast.makeText(context, "已复制路径", Toast.LENGTH_SHORT).show()
            },
            onActivateThemePack = { pack ->
                scope.launch {
                    store.prefs.activateThemePack(
                        packId = pack.id,
                        suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                        topSafeDp = pack.manifest.stage.topSafeDp,
                        cardAlpha = pack.manifest.stage.cardAlpha,
                        scrimAlpha = pack.manifest.stage.scrimAlpha,
                        composerBgAlpha = pack.manifest.composer.bgAlpha,
                        bubbleCornerDp = pack.manifest.bubble.cornerDp,
                    )
                }
            },
            onDismiss = { previewingAttachment = null },
        )
    }

    annotatingAttachment?.let { targetAtt ->
        dev.keycode.app.ui.components.ImageMarkupDialog(
            attachment = targetAtt,
            initialBytes = stagedImageBytes[targetAtt.id],
            loadAttachmentBytes = {
                val creds = store.currentCreds() ?: return@ImageMarkupDialog null
                runCatching { store.api.downloadAttachmentBytes(creds, targetAtt.id) }.getOrNull()
            },
            onDismiss = { annotatingAttachment = null },
            onSaveAnnotated = { name, mime, base64, previewBytes ->
                val creds = store.currentCreds() ?: return@ImageMarkupDialog
                runCatching { store.api.uploadAttachment(creds, name, mime, base64) }
                    .onSuccess { uploaded ->
                        val idx = pendingAttachments.indexOfFirst { it.id == targetAtt.id }
                        if (idx >= 0) {
                            pendingAttachments[idx] = uploaded
                        } else {
                            pendingAttachments.add(uploaded)
                        }
                        stagedImageBytes.remove(targetAtt.id)
                        stagedImageBytes[uploaded.id] = previewBytes
                        annotatingAttachment = null
                        Toast.makeText(context, "已完成截图圈注", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e ->
                        Toast.makeText(context, e.message ?: "上传标注图失败", Toast.LENGTH_LONG).show()
                    }
            },
        )
    }
    }
}

private fun AgyModelInfo.toModelDescriptor(): ModelDescriptor {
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
