package dev.keycode.app.ui.screens

import android.widget.Toast
import android.app.Activity
import android.view.WindowManager
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.ChatScrollingBus
import dev.keycode.app.ui.components.ConversationScrollbar
import dev.keycode.app.ui.components.isConversationAtBottom
import dev.keycode.app.ui.components.scrollToConversationBottom
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.components.PiBrandBadge
import dev.keycode.app.ui.components.formatCleanModelName
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.min
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.ui.components.ContextDetailsSheet
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ThreeTierComposer
import dev.keycode.app.ui.components.TodoListCard
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.components.GlassActionButton
import dev.keycode.app.ui.components.LocalLiquidBackdrop
import androidx.compose.runtime.CompositionLocalProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.ui.res.painterResource
import dev.keycode.app.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.conflate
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
    onOpenTerminal: (String) -> Unit,
) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    // Never read through `value` during composition: keystrokes must stay inside the composer.
    val inputText = remember(threadId) { mutableStateOf("") }
    val pendingAttachments = remember { mutableStateListOf<AttachmentRef>() }
    var showContextSheet by remember { mutableStateOf(false) }
    var showBashSheet by remember { mutableStateOf(false) }
    var loadingError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(threadId) {
        loadingError = null
        store.openThread(threadId).onFailure {
            loadingError = it.message ?: "无法加载会话"
        }
    }

    DisposableEffect(threadId) {
        onDispose {
            ChatScrollingBus.isScrolling.value = false
            store.leaveThread(threadId)
        }
    }

    val detail = state.activeThreadDetail?.takeIf { it.thread.id == threadId }
    val thread = detail?.thread ?: state.threads.find { it.id == threadId }
    val messages = detail?.messages.orEmpty()
    val liveStream = detail?.liveStream
    val todos = detail?.todos.orEmpty()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    // One remembered callback keeps chat items skippable while tokens stream in.
    val runCodeOnHost: (String, String) -> Unit = remember(threadId, store) {
        { _, code ->
            scope.launch {
                val creds = store.currentCreds() ?: return@launch
                val firstLine = code.lines().firstOrNull()?.trim()?.take(35) ?: "命令"
                Toast.makeText(context, "正在后台执行: $firstLine", Toast.LENGTH_SHORT).show()
                store.api.runBash(creds, threadId, code)
            }
        }
    }

    var visiblePageSize by remember(threadId) { mutableIntStateOf(30) }
    var forceScrollTrigger by remember { mutableLongStateOf(0L) }
    var stickToBottom by remember(threadId) { mutableStateOf(true) }
    var programmaticScroll by remember(threadId) { mutableStateOf(false) }
    var userScrolling by remember(threadId) { mutableStateOf(false) }

    val cleanMessages = remember(messages) {
        messages.filterNot { msg ->
            msg.role == "assistant" && msg.text.isBlank() && msg.toolCalls.isEmpty()
        }
    }

    // Parse markdown off the main thread as soon as a thread's messages land, so the first
    // frame of a newly opened conversation never pays for block splitting.
    LaunchedEffect(threadId, cleanMessages.size) {
        val texts = cleanMessages.mapNotNull { it.text.takeIf(String::isNotBlank) }
        if (texts.isNotEmpty()) {
            withContext(kotlinx.coroutines.Dispatchers.Default) {
                texts.forEach { dev.keycode.app.ui.components.getCachedOrSplitBlocks(it) }
            }
        }
    }

    val visibleMessages = remember(cleanMessages, visiblePageSize) {
        if (cleanMessages.size <= visiblePageSize) cleanMessages else cleanMessages.takeLast(visiblePageSize)
    }

    val hasMoreHistory = remember(cleanMessages, visiblePageSize) {
        cleanMessages.size > visiblePageSize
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
    LaunchedEffect(threadId, cleanMessages.isNotEmpty()) {
        if (!hasInitialScrolled && cleanMessages.isNotEmpty()) {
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

    // Follow the live tail without re-anchoring the list on every token: when the final card
    // only grows, moving by exactly that many pixels keeps the bottom pinned with no re-measure.
    LaunchedEffect(threadId) {
        var lastTotal = -1
        var lastTailSize = 0
        var lastSnapAt = 0L
        snapshotFlow {
            val layout = listState.layoutInfo
            val tail = layout.visibleItemsInfo.lastOrNull()
            Triple(layout.totalItemsCount, tail?.index ?: -1, tail?.size ?: 0)
        }.collect { (total, tailIndex, tailSize) ->
            if (stickToBottom && !userScrolling && !listState.isScrollInProgress && total > 0) {
                val tailIsLastItem = tailIndex == total - 1
                when {
                    tailIsLastItem && total == lastTotal && tailSize > lastTailSize ->
                        listState.scrollBy((tailSize - lastTailSize).toFloat())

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
                if (index == 0 && hasMoreHistory) {
                    val oldOffset = listState.firstVisibleItemScrollOffset
                    val added = min(30, cleanMessages.size - visiblePageSize)
                    stickToBottom = false
                    visiblePageSize += 30
                    listState.scrollToItem(added, oldOffset)
                }
            }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)

    // When keyboard finishes animating up, align the bottom of the conversation above the composer
    // The weighted message viewport physically shrinks with the IME; only re-anchor if already following.
    LaunchedEffect(imeBottom) {
        if (imeBottom > 0 && stickToBottom) {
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

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                KeyCodeHeader(
                    title = thread?.title ?: "会话详情",
                    subtitle = buildString {
                        if (!thread?.projectName.isNullOrBlank()) append(thread?.projectName)
                        if (!thread?.branch.isNullOrBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(if (thread?.worktreePath != null) "WT:${thread.branch}" else thread?.branch)
                        }
                    }.ifBlank { null },
                    onBack = onBack,
                    actions = {
                        GlassActionButton(
                            iconRes = R.drawable.ic_terminal_prompt,
                            contentDescription = "交互终端",
                            onClick = { onOpenTerminal(threadId) },
                            size = 36.dp,
                        )
                        GlassActionButton(
                            icon = Icons.Rounded.FolderOpen,
                            contentDescription = "工作区文件",
                            onClick = { onOpenFiles(threadId) },
                            size = 36.dp,
                        )
                        GlassActionButton(
                            icon = Icons.Rounded.Difference,
                            contentDescription = "Git 与 Diff",
                            onClick = { onOpenGit(threadId) },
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
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
            if (loadingError != null && detail == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(loadingError!!, color = MaterialTheme.colorScheme.error)
                }
            } else if (messages.isEmpty() && liveStream == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "开始新的对话",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = "直接发送需求，或输入 / 调用技能指令、@ 引用工作区文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                },
                            )
                        },
                    contentPadding = PaddingValues(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (hasMoreHistory) {
                        item(key = "load-more-history") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = palette.groupedCard,
                                    border = BorderStroke(0.5.dp, palette.separator),
                                    modifier = Modifier.clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val oldIndex = listState.firstVisibleItemIndex
                                        val oldOffset = listState.firstVisibleItemScrollOffset
                                        val added = min(30, cleanMessages.size - visiblePageSize)
                                        visiblePageSize += 30
                                        scope.launch {
                                            listState.scrollToItem(oldIndex + added, oldOffset)
                                        }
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
                                            text = "加载更早的 ${cleanMessages.size - visiblePageSize} 条历史消息",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = palette.accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(visibleMessages, key = { it.id }) { msg ->
                        MessageItem(
                            message = msg,
                            toolDisplayMode = state.preferences.toolDisplayMode,
                            showThinking = state.preferences.showThinking,
                            chatFontSize = state.preferences.chatFontSize,
                            codeBlockWrap = state.preferences.codeBlockWrap,
                            modelName = thread?.modelId,
                            onRunCode = runCodeOnHost,
                        )
                    }
                    if (liveStream != null) {
                        item(key = "live-stream") {
                            LiveStreamItem(
                                text = liveStream.text,
                                thinking = liveStream.thinking,
                                toolCalls = liveStream.toolCalls,
                                toolDisplayMode = state.preferences.toolDisplayMode,
                                showThinking = state.preferences.showThinking,
                                chatFontSize = state.preferences.chatFontSize,
                                codeBlockWrap = state.preferences.codeBlockWrap,
                                modelName = thread?.modelId,
                                onRunCode = runCodeOnHost,
                            )
                        }
                    }
                }
            }

                // Scroll state lives inside this overlay, so the feed never recomposes while scrolling.
                ChatScrollOverlay(
                    state = listState,
                    onJumpToBottom = {
                        stickToBottom = true
                        scope.launch { alignConversationToBottom(animate = true) }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
                if (todos.isNotEmpty()) {
                    TodoListCard(
                        todos = todos,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                thread?.pendingRequest?.let { pending ->
                    PendingRequestBanner(
                        request = pending,
                        onRespond = { value, confirmed, cancelled ->
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching {
                                    store.api.respondUiRequest(
                                        creds = creds,
                                        threadId = threadId,
                                        requestId = pending.id,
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
                }

                ThreeTierComposer(
                    textState = inputText,
                    onTextChange = { inputText.value = it },
                    isRunning = thread?.status == "running" || thread?.status == "waiting",
                    provider = thread?.provider,
                    modelId = thread?.modelId,
                    thinkingLevel = thread?.thinkingLevel ?: "medium",
                    availableThinkingLevels = detail?.availableThinkingLevels.orEmpty(),
                    models = state.models,
                    commands = state.commands,
                    contextStats = detail?.contextStats ?: dev.keycode.app.data.ContextStats(),
                    pendingAttachments = pendingAttachments.toList(),
                    onUploadAttachment = { name, mime, b64 ->
                        val creds = store.currentCreds() ?: return@ThreeTierComposer null
                        runCatching { store.api.uploadAttachment(creds, name, mime, b64) }.getOrNull()
                    },
                    onAddAttachment = { pendingAttachments.add(it) },
                    onRemoveAttachment = { id -> pendingAttachments.removeAll { it.id == id } },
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
                        val outgoing = inputText.value.trim()
                        val attIds = pendingAttachments.map { it.id }
                        if (outgoing == "/compact") {
                            inputText.value = ""
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.compactThread(creds, threadId) }
                                    .onFailure { Toast.makeText(context, it.message ?: "压缩失败", Toast.LENGTH_SHORT).show() }
                            }
                            return@ThreeTierComposer
                        }
                        if (outgoing == "/clear") {
                            inputText.value = ""
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.clearThreadContext(creds, threadId) }
                                    .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
                            }
                            return@ThreeTierComposer
                        }

                        inputText.value = ""
                        pendingAttachments.clear()
                        stickToBottom = true
                        forceScrollTrigger = SystemClock.uptimeMillis()
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching {
                                store.api.sendMessage(creds, threadId, outgoing, mode, attIds)
                            }.onFailure {
                                inputText.value = outgoing
                                Toast.makeText(context, it.message ?: "发送失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onAbort = {
                        scope.launch {
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.abortThread(creds, threadId) }
                        }
                    },
                    enterBehavior = state.preferences.composerEnterBehavior,
                )
        }
    }

    if (showContextSheet && detail != null) {
        ContextDetailsSheet(
            stats = detail.contextStats,
            modelLabel = "${thread?.provider ?: "默认"} / ${thread?.modelId ?: "自动"}",
            isCompacting = thread?.isCompacting == true,
            isBusy = thread?.status == "running",
            onDismiss = { showContextSheet = false },
            onCompact = {
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching { store.api.compactThread(creds, threadId) }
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

    if (showBashSheet) {
        QuickBashSheet(
            onDismiss = { showBashSheet = false },
            onRun = { cmd ->
                val creds = store.currentCreds() ?: error("未连接")
                store.api.runBash(creds, threadId, cmd)
            },
        )
    }
}

@Composable
private fun ChatScrollOverlay(
    state: androidx.compose.foundation.lazy.LazyListState,
    onJumpToBottom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    // A boolean derived state only invalidates this overlay when it actually flips.
    val scrolledAway by remember(state) {
        derivedStateOf {
            state.layoutInfo.totalItemsCount > 1 && !state.isConversationAtBottom(tolerancePx = 40)
        }
    }

    Box(modifier = modifier) {
        ConversationScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.CenterEnd),
        )

        androidx.compose.animation.AnimatedVisibility(
            visible = scrolledAway,
            enter = fadeIn(tween(180)) + scaleIn(tween(180)),
            exit = fadeOut(tween(140)) + scaleOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(palette.cardAlt.copy(alpha = 0.94f))
                    .border(1.dp, palette.separator.copy(alpha = 0.7f), CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onJumpToBottom()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "回到底部",
                    tint = palette.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
@Composable
private fun MessageItem(
    message: ThreadMessage,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    chatFontSize: String = "medium",
    codeBlockWrap: Boolean = false,
    modelName: String? = null,
    onRunCode: ((String, String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }

    when (message.role) {
        "user" -> {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Surface(
                    color = palette.userBubble,
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.separator.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(0.88f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (message.attachments.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = message.attachments.joinToString("、") { it.name },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                )
                            }
                        }
                        if (message.text.isNotBlank()) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = fontSize,
                                    lineHeight = (fontSize.value * 1.45f).sp,
                                ),
                                color = palette.userBubbleText,
                            )
                        }
                    }
                }
            }
        }

        "system" -> {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.padding(top = 2.dp)) {
                    PiBrandBadge(
                        size = 28.dp,
                        containerColor = palette.accentSoft,
                        contentColor = palette.accent,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = modelName?.let { formatCleanModelName(it, it) } ?: "KeyCode",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )

                    if (showThinking && !message.thinking.isNullOrBlank()) {
                    ThinkingCollapseBox(thinking = message.thinking, initiallyExpanded = false, isStreaming = false)
                    }

                    ToolCallList(message.toolCalls, toolDisplayMode, isStreaming = false)

                    if (message.text.isNotBlank()) {
                        MarkdownView(
                            text = message.text,
                            wrapCode = codeBlockWrap,
                            fontSize = fontSize,
                            onRunCode = onRunCode,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        message.usage?.let { u ->
                            val denom = u.inputTokens + u.cachedTokens
                            val hitRate = if (denom > 0) (u.cachedTokens * 100.0 / denom) else 0.0
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "输入 %s · 缓存 %s (%.0f%%) · 输出 %s",
                                    fmtTokenNum(u.inputTokens),
                                    fmtTokenNum(u.cachedTokens),
                                    hitRate,
                                    fmtTokenNum(u.outputTokens),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        } ?: Spacer(Modifier.width(1.dp))

                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(message.text))
                                Toast.makeText(context, "回复已复制", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制回复",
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

/**
 * Long answers arrive token by token; re-parsing the whole markdown tree on each delta is
 * quadratic. Cap visual updates to ~12 per second — still smooth, a fraction of the work.
 */
@Composable
private fun rememberThrottled(value: String, intervalMs: Long = 80L): String {
    val latest by androidx.compose.runtime.rememberUpdatedState(value)
    var displayed by remember { androidx.compose.runtime.mutableStateOf(value) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(intervalMs)
            val target = latest
            if (target != displayed) displayed = target
        }
    }
    return displayed
}

@Composable
private fun LiveStreamItem(
    text: String,
    thinking: String,
    toolCalls: List<ToolCallRecord>,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    chatFontSize: String = "medium",
    codeBlockWrap: Boolean = false,
    modelName: String? = null,
    onRunCode: ((String, String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }
    val streamedText = rememberThrottled(text)
    val streamedThinking = rememberThrottled(thinking)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.padding(top = 2.dp)) {
            PiBrandBadge(
                size = 28.dp,
                containerColor = palette.accentSoft,
                contentColor = palette.accent,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = modelName?.let { formatCleanModelName(it, it) } ?: "KeyCode",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
            )

            if (showThinking && streamedThinking.isNotBlank()) {
                ThinkingCollapseBox(thinking = streamedThinking, initiallyExpanded = true, isStreaming = true)
            }
            ToolCallList(toolCalls, toolDisplayMode, isStreaming = true)
            if (text.isNotBlank()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    MarkdownView(
                        text = streamedText,
                        wrapCode = codeBlockWrap,
                        fontSize = fontSize,
                        onRunCode = onRunCode,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    StreamingCursor()
                }
            } else if (toolCalls.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Text(
                        text = "正在思考并组织回复…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingCursor() {
    val palette = LocalKeyCodePalette.current
    val infiniteTransition = rememberInfiniteTransition(label = "cursor-pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(450, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cursor-alpha",
    )
    Box(
        modifier = Modifier
            .padding(start = 3.dp, bottom = 4.dp)
            .size(width = 7.dp, height = 15.dp)
            .clip(RoundedCornerShape(1.5.dp))
            .background(palette.accent.copy(alpha = alpha)),
    )
}

private fun fmtTokenNum(num: Number): String {
    val n = num.toLong()
    return when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1000.0)
        else -> n.toString()
    }
}

private data class ThinkingPhase(
    val title: String,
    val content: String,
)

private fun parseThinkingPhases(thinking: String): List<ThinkingPhase> {
    val raw = thinking.trim()
    if (raw.isEmpty()) return emptyList()

    if (raw.contains("\n---\n") || raw.contains("\n\n---\n\n")) {
        val parts = raw.split(Regex("\n+---+\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            return parts.mapIndexed { idx, p ->
                ThinkingPhase(title = "阶段 ${idx + 1}", content = p)
            }
        }
    }

    val lines = raw.split('\n')
    val phases = mutableListOf<ThinkingPhase>()
    var currentTitle = "初始分析"
    val currentLines = mutableListOf<String>()
    var hasHeadings = false

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("### ") || trimmed.startsWith("## ")) {
            hasHeadings = true
            if (currentLines.any { it.isNotBlank() }) {
                phases += ThinkingPhase(title = currentTitle, content = currentLines.joinToString("\n").trim())
                currentLines.clear()
            }
            currentTitle = trimmed.trimStart('#').trim()
        } else {
            currentLines += line
        }
    }
    if (currentLines.any { it.isNotBlank() }) {
        phases += ThinkingPhase(title = currentTitle, content = currentLines.joinToString("\n").trim())
    }

    if (hasHeadings && phases.size > 1) {
        return phases
    }

    return listOf(ThinkingPhase(title = "思考过程", content = raw))
}

private fun extractLiveThoughtLine(markdown: String): String {
    val lines = markdown.split('\n').map { it.trim() }.filter { it.isNotBlank() }
    val candidate = lines.firstOrNull { l ->
        !l.startsWith("#") && !l.startsWith("---") && l.length > 4
    } ?: lines.firstOrNull() ?: ""

    return candidate
        .replace(Regex("""^[0-9]+[、.][ \t]*"""), "")
        .replace(Regex("""^#{1,6}[ \t]*"""), "")
        .replace(Regex("""`+|\*\*|~~"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(35)
}

@Composable
private fun ThinkingCollapseBox(
    thinking: String,
    initiallyExpanded: Boolean,
    isStreaming: Boolean = false,
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var fullExpand by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "thinking-chevron-rotation",
    )

    val phases = remember(thinking) { parseThinkingPhases(thinking) }
    val previewLine = remember(thinking) { extractLiveThoughtLine(thinking) }
    val charCount = thinking.length
    val countLabel = if (charCount >= 1000) String.format(Locale.US, "%.1fk", charCount / 1000.0) else "$charCount"
    val headerTitle = when {
        isStreaming -> if (phases.size > 1) "正在深度思考中… (阶段 ${phases.size})" else "正在深度思考中…"
        phases.size > 1 -> "多阶段思考 · ${phases.size} 步 · $countLabel 字"
        else -> "深度思考过程 · $countLabel 字"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt.copy(alpha = 0.50f))
            .border(1.dp, palette.separator.copy(alpha = 0.6f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = palette.accent,
                )
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                )
                if (!expanded && previewLine.isNotBlank()) {
                    Text(
                        text = "· $previewLine",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                    tint = palette.mutedText,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(MotionTokens.PageDurationMs, easing = FastOutSlowInEasing)) + fadeIn(tween(MotionTokens.FadeDurationMs)),
            exit = shrinkVertically(animationSpec = tween(MotionTokens.ExitDurationMs, easing = FastOutSlowInEasing)) + fadeOut(tween(MotionTokens.ExitDurationMs)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (fullExpand) 800.dp else 260.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (phases.size > 1) "共 ${phases.size} 个推理阶段" else "模型深度推理链",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (charCount > 350) {
                            Text(
                                text = if (fullExpand) "限制视口" else "全部展开",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier = Modifier.clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    fullExpand = !fullExpand
                                },
                            )
                        }
                        Text(
                            text = "复制思考",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                            modifier = Modifier.clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                clipboard.setText(AnnotatedString(thinking))
                                Toast.makeText(context, "思考过程已复制", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }

                if (phases.size <= 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .height(28.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(palette.accent.copy(alpha = 0.6f)),
                        )
                        Text(
                            text = thinking,
                            style = MaterialTheme.typography.bodySmall.copy(
                                lineHeight = 19.sp,
                                fontStyle = FontStyle.Italic,
                            ),
                            color = palette.secondaryText,
                        )
                    }
                } else {
                    phases.forEachIndexed { idx, phase ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(palette.accentSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = palette.accent,
                                    )
                                }
                                Text(
                                    text = phase.title,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = "${phase.content.length} 字",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (idx < phases.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.5.dp)
                                            .height(32.dp)
                                            .background(palette.separator.copy(alpha = 0.7f)),
                                    )
                                } else {
                                    Spacer(Modifier.width(1.5.dp))
                                }

                                Text(
                                    text = phase.content,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        lineHeight = 18.sp,
                                        fontStyle = FontStyle.Italic,
                                    ),
                                    color = palette.secondaryText,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (charCount > 350) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                fullExpand = !fullExpand
                            }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (fullExpand) "恢复适中高度" else "展开完整思考 (共 $charCount 字)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCallList(
    toolCalls: List<ToolCallRecord>,
    mode: ToolDisplayMode,
    isStreaming: Boolean = false,
) {
    if (toolCalls.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    val hasRunning = toolCalls.any { it.status == "running" }
    val hasError = toolCalls.any { it.status == "error" }
    val allCompleted = toolCalls.all { it.status == "completed" }

    if (mode == ToolDisplayMode.ZEN && !hasError && !hasRunning) return

    val defaultExpanded = when (mode) {
        ToolDisplayMode.ALL -> isStreaming || hasRunning || hasError
        ToolDisplayMode.HIDE_SUCCESS -> hasError || hasRunning
        ToolDisplayMode.MINIMAL -> isStreaming && hasRunning
        ToolDisplayMode.ZEN -> false
    }

    var groupExpanded by remember(toolCalls.size, mode) {
        mutableStateOf(defaultExpanded)
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (groupExpanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "tools-chevron",
    )

    val shape = RoundedCornerShape(12.dp)
    val totalDuration = toolCalls.mapNotNull { it.durationMs }.sum()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt.copy(alpha = 0.55f))
            .border(1.dp, palette.separator.copy(alpha = 0.5f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    groupExpanded = !groupExpanded
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                when {
                    hasRunning -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp), color = palette.accent)
                    hasError -> Icon(Icons.Rounded.Error, contentDescription = null, tint = palette.danger, modifier = Modifier.size(16.dp))
                    else -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(16.dp))
                }

                Text(
                    text = buildString {
                        append("工具调用 (${toolCalls.size})")
                        if (allCompleted) append(" · 全部完成")
                        else if (hasRunning) append(" · 执行中…")
                        else if (hasError) append(" · 执行出错")
                        if (totalDuration > 0) append(" · ${totalDuration}ms")
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (groupExpanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        AnimatedVisibility(
            visible = groupExpanded,
            enter = expandVertically(animationSpec = tween(MotionTokens.PageDurationMs, easing = FastOutSlowInEasing)) + fadeIn(tween(MotionTokens.FadeDurationMs)),
            exit = shrinkVertically(animationSpec = tween(MotionTokens.ExitDurationMs, easing = FastOutSlowInEasing)) + fadeOut(tween(MotionTokens.ExitDurationMs)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                for (tc in toolCalls) {
                    SingleToolItem(tc)
                }
            }
        }
    }
}

@Composable
private fun SingleToolItem(tc: ToolCallRecord) {
    var expanded by remember(tc.toolCallId) { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val toolIcon = when (tc.toolName.lowercase()) {
        "bash", "sh", "terminal", "zsh" -> "💻"
        "read", "read_file", "view" -> "📄"
        "write", "edit", "replace", "insert" -> "✏️"
        "grep", "search", "find" -> "🔍"
        "todo" -> "📋"
        "git" -> "🌿"
        else -> "🛠️"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.groupedCard)
            .border(1.dp, palette.separator.copy(alpha = 0.4f), shape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                expanded = !expanded
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                when (tc.status) {
                    "running" -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    "error" -> Icon(Icons.Rounded.Error, contentDescription = null, tint = palette.danger, modifier = Modifier.size(15.dp))
                    else -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(15.dp))
                }
                Text(
                    text = "$toolIcon ${tc.toolName}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = palette.foreground,
                )
                if (tc.argsSummary.isNotBlank()) {
                    Text(
                        text = tc.argsSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tc.durationMs != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.chrome)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${tc.durationMs}ms",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.mutedText,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(MotionTokens.PageDurationMs, easing = FastOutSlowInEasing)) + fadeIn(tween(MotionTokens.FadeDurationMs)),
            exit = shrinkVertically(animationSpec = tween(MotionTokens.ExitDurationMs, easing = FastOutSlowInEasing)) + fadeOut(tween(MotionTokens.ExitDurationMs)),
        ) {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tc.argsJson.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.chrome)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "调用参数：\n${tc.argsJson}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = palette.secondaryText,
                        )
                    }
                }
                if (!tc.resultText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.codeBackground)
                            .padding(8.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("执行输出：", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = palette.mutedText)
                                Text(
                                    text = "复制",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
                                    modifier = Modifier.clickable {
                                        clipboard.setText(AnnotatedString(tc.resultText))
                                        Toast.makeText(context, "输出已复制", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                            Text(
                                text = tc.resultText.take(2000),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 17.sp),
                                color = palette.codeText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingRequestBanner(
    request: PendingUiRequest,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    var inputVal by remember(request.id) { mutableStateOf(request.prefill.orEmpty()) }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = request.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
            if (!request.message.isNullOrBlank()) {
                Text(request.message, style = MaterialTheme.typography.bodySmall)
            }
            when (request.method) {
                "confirm" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRespond(null, true, false) }, modifier = Modifier.weight(1f)) {
                            Text("批准 / 确认")
                        }
                        OutlinedButton(onClick = { onRespond(null, false, false) }, modifier = Modifier.weight(1f)) {
                            Text("拒绝")
                        }
                    }
                }
                "select" -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (opt in request.options) {
                            OutlinedButton(
                                onClick = { onRespond(opt, null, false) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(opt)
                            }
                        }
                        OutlinedButton(
                            onClick = { onRespond(null, null, true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("取消")
                        }
                    }
                }
                else -> {
                    OutlinedTextField(
                        value = inputVal,
                        onValueChange = { inputVal = it },
                        placeholder = { Text(request.placeholder ?: "请输入内容…") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRespond(inputVal, null, false) }, modifier = Modifier.weight(1f)) {
                            Text("提交")
                        }
                        OutlinedButton(onClick = { onRespond(null, null, true) }, modifier = Modifier.weight(1f)) {
                            Text("取消")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickBashSheet(
    onDismiss: () -> Unit,
    onRun: suspend (String) -> dev.keycode.app.data.BashResponse,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var cmd by remember { mutableStateOf("") }
    var output by remember { mutableStateOf<String?>(null) }
    var exitCode by remember { mutableStateOf<Int?>(null) }
    var running by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("快捷终端命令", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            OutlinedTextField(
                value = cmd,
                onValueChange = { cmd = it },
                placeholder = { Text("例如 git status 或 pnpm test") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val trimmed = cmd.trim()
                    if (trimmed.isEmpty()) return@Button
                    scope.launch {
                        running = true
                        runCatching { onRun(trimmed) }
                            .onSuccess {
                                output = it.output.ifBlank { "(无输出)" }
                                exitCode = it.exitCode
                            }
                            .onFailure {
                                output = it.message ?: "执行失败"
                                exitCode = -1
                            }
                        running = false
                    }
                },
                enabled = !running && cmd.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (running) "正在执行…" else "在当前工作区执行")
            }
            if (output != null) {
                Text(
                    text = "退出码: $exitCode",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (exitCode == 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = output!!,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}
