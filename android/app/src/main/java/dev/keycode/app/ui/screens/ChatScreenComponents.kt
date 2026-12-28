package dev.keycode.app.ui.screens

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.ui.zIndex
import dev.keycode.app.R
import dev.keycode.app.data.AgentChannel
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AgySubagentSummary
import dev.keycode.app.data.ArtifactSummary
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.GitStatusResponse
import dev.keycode.app.data.GitWorktreesResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.KeyCodeUiState
import dev.keycode.app.data.LiveStreamState
import dev.keycode.app.data.ModelDescriptor
import dev.keycode.app.data.OfflineOutboxItem
import dev.keycode.app.data.ParsedWebPage
import dev.keycode.app.data.ProcessReportResponse
import dev.keycode.app.data.QueuedMessageItem as DaemonQueuedMessageItem
import dev.keycode.app.data.ThreadDetail
import dev.keycode.app.data.ThreadMessage
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.TodoItem
import dev.keycode.app.data.TurnCheckpointItem
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.resolveChatTopBarTitleDisplay
import dev.keycode.app.data.summarizeWorktreeMetaFeedback
import dev.keycode.app.data.toWorktreeCreateOptions
import dev.keycode.app.ui.components.AgyQuotaSheet
import dev.keycode.app.ui.components.AntigravityCapabilitiesSheet
import dev.keycode.app.ui.components.ArtifactLibrarySheet
import dev.keycode.app.ui.components.ArtifactViewerDialog
import dev.keycode.app.ui.components.AssistantQuotePickerSheet
import dev.keycode.app.ui.components.AttachmentPreviewSheet
import dev.keycode.app.ui.components.ChatTopRightExtensionOrb
import dev.keycode.app.ui.components.CheckpointsSheet
import dev.keycode.app.ui.components.ComposerAttachedDrawerStack
import dev.keycode.app.ui.components.ComposerDrawerEntry
import dev.keycode.app.ui.components.ComposerDrawerGroup
import dev.keycode.app.ui.components.ComposerDrawerTone
import dev.keycode.app.ui.components.ComposerExpandedDrawerHost
import dev.keycode.app.ui.components.ComposerFloatingCapsulesRow
import dev.keycode.app.ui.components.ConnectionStatusDrawerRow
import dev.keycode.app.ui.components.ContextDetailsSheet
import dev.keycode.app.ui.components.DslChatHeaderStage
import dev.keycode.app.ui.components.EngineSwitchSheet
import dev.keycode.app.ui.components.ExpandedCapsuleDrawer
import dev.keycode.app.ui.components.ForkThreadDialog
import dev.keycode.app.ui.components.FreshSessionArmedDrawerRow
import dev.keycode.app.ui.components.HostFileLinkTarget
import dev.keycode.app.ui.components.ImageMarkupDialog
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.LocalLiveSubagentsById
import dev.keycode.app.ui.components.ModelPickerSheet
import dev.keycode.app.ui.components.NextStepExtractor
import dev.keycode.app.ui.components.NextStepSuggestion
import dev.keycode.app.ui.components.OfflineOutboxDrawerRow
import dev.keycode.app.ui.components.PendingCitation
import dev.keycode.app.ui.components.PreviewBrowserDialog
import dev.keycode.app.ui.components.PreviewBrowserDisplayMode
import dev.keycode.app.ui.components.PreviewBrowserSessionState
import dev.keycode.app.ui.components.PromptStashItem
import dev.keycode.app.ui.components.PromptStashSheet
import dev.keycode.app.ui.components.PromptStashStore
import dev.keycode.app.ui.components.QueuedMessageItem as ComposerQueuedMessageItem
import dev.keycode.app.ui.components.QueuedMessagesDrawerRow
import dev.keycode.app.ui.components.SubagentCapsuleEntry
import dev.keycode.app.ui.components.ThemePackAvatarOrFallback
import dev.keycode.app.ui.components.ThemePackChatWatermarkLayer
import dev.keycode.app.ui.components.ThemePackComposerPeekSticker
import dev.keycode.app.ui.components.ThemePackEnvironmentController
import dev.keycode.app.ui.components.ThemePackTopbarBackgroundLayer
import dev.keycode.app.ui.components.ThreeTierComposer
import dev.keycode.app.ui.components.WebPageParserDialog
import dev.keycode.app.ui.components.WebParseUrlDialog
import dev.keycode.app.ui.components.WorkspaceFileQuickPreviewDialog
import dev.keycode.app.ui.components.WorktreeHandoffDialog
import dev.keycode.app.ui.components.bentoHardSurface
import dev.keycode.app.ui.components.bentoPrimaryBezelColor
import dev.keycode.app.ui.components.buildParsedWebInlinePrompt
import dev.keycode.app.ui.components.composeMessageWithCitations
import dev.keycode.app.ui.components.dslSurface
import dev.keycode.app.ui.components.extractSubagentEntries
import dev.keycode.app.ui.components.interactiveBubbleFollow
import dev.keycode.app.ui.components.findMatchingModelDescriptor
import dev.keycode.app.ui.components.formatCleanModelName
import dev.keycode.app.ui.components.stripModelThinkingSuffix
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.liquidGlassPopover
import dev.keycode.app.ui.components.mergeSubagentEntries
import dev.keycode.app.ui.components.normalizeUnifiedAgyModes
import dev.keycode.app.ui.components.parseSlashParseCommandUrl
import dev.keycode.app.ui.components.resolveDslToneColor
import dev.keycode.app.ui.components.resolveThemePackTopBarCapsuleShape
import dev.keycode.app.ui.components.resolveThemePackTopBarOrbShape
import dev.keycode.app.ui.components.resolveUnifiedAgyModeId
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.DslChatHeaderStageKind
import dev.keycode.app.ui.theme.DslChatStageSpec
import dev.keycode.app.ui.theme.DslChatWatermarkSpec
import dev.keycode.app.ui.theme.DslTopBarSpec
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackLayoutDsl
import dev.keycode.app.ui.theme.ThemePackLayoutTokens
import dev.keycode.app.voice.toVoiceConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ChatMessageStage(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState?,
    timelineItems: List<ChatTimelineItem>,
    listState: LazyListState,
    inputText: MutableState<String>,
    isPreloading: Boolean,
    loadingError: String?,
    contentRevealState: State<Float>,
    animatedFolioTopSafeState: State<Dp>,
    activeThemePack: ActiveThemePackState?,
    chatLayoutTokens: ThemePackLayoutTokens?,
    chatDsl: ThemePackLayoutDsl?,
    chatDslStage: DslChatStageSpec?,
    chatDslWatermark: DslChatWatermarkSpec?,
    hasChatPackWallpaper: Boolean,
    isInsetChatStage: Boolean,
    isFolioStage: Boolean,
    isRightThumbRail: Boolean,
    rightRailCollapsed: Boolean,
    hasCollapsibleCanopy: Boolean,
    canopyNestedScroll: NestedScrollConnection,
    imeVisible: Boolean,
    topBarHeightDp: Dp,
    bottomBarHeightDp: Dp,
    isAgyThread: Boolean,
    currentDriver: String,
    workspaceCwd: String?,
    hasMoreHistory: Boolean,
    remainingHistory: Int,
    isLoadingOlder: Boolean,
    liveSubagentsById: Map<String, AgySubagentSummary>,
    runCodeOnHost: (String, String) -> Unit,
    openSubagentSheet: (String) -> Unit,
    addCitationChip: (String) -> Unit,
    loadOlder: () -> Unit,
    onRetryLoading: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onPreviewAttachment: (AttachmentRef) -> Unit,
    onQuoteText: (String) -> Unit,
    onOpenFilePreview: (HostFileLinkTarget) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenCheckpoints: () -> Unit,
    onOpenContextSheet: () -> Unit,
    onForkFromMessage: (String?, String) -> Unit,
    onRequestRevert: ((String, String) -> Unit)? = null,
    onTriggerScrollToBottom: () -> Unit,
    onDismissAttachDrawer: () -> Unit,
    onDismissOverlays: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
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
                    val bottomPx = (if (chatDslStage.wrapComposer) 8.dp else bottomBarHeightDp + 10.dp).roundToPx().coerceAtLeast(0)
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
            ThemePackChatWatermarkLayer(
                spec = chatDslWatermark,
                activePack = activeThemePack,
                imeVisible = imeVisible,
                modifier = Modifier.padding(
                    top = if (isInsetChatStage || isFolioStage) 0.dp else topBarHeightDp,
                    bottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 0.dp else bottomBarHeightDp,
                ),
            )
        }
        when {
            isPreloading -> {
                // 预加载占位由覆盖层绘制，避免闪出「开始新的对话」。
            }
            loadingError != null && detail == null -> {
                ChatLoadingErrorState(
                    loadingError = loadingError,
                    topPadding = if (isFolioStage || isInsetChatStage) 18.dp else topBarHeightDp,
                    bottomPadding = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 18.dp else bottomBarHeightDp,
                    contentRevealState = contentRevealState,
                    onRetry = onRetryLoading,
                )
            }
            messages.isEmpty() && liveStream == null -> {
                ChatEmptyConversationState(
                    thread = thread,
                    inputText = inputText,
                    topPadding = if (isFolioStage || isInsetChatStage) 18.dp else topBarHeightDp,
                    bottomPadding = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 18.dp else bottomBarHeightDp,
                    contentRevealState = contentRevealState,
                )
            }
            else -> {
                ChatTimelineList(
                    store = store,
                    state = state,
                    threadId = threadId,
                    thread = thread,
                    detail = detail,
                    timelineItems = timelineItems,
                    listState = listState,
                    inputText = inputText,
                    contentRevealState = contentRevealState,
                    activeThemePack = activeThemePack,
                    chatLayoutTokens = chatLayoutTokens,
                    chatDsl = chatDsl,
                    chatDslStage = chatDslStage,
                    hasChatPackWallpaper = hasChatPackWallpaper,
                    isInsetChatStage = isInsetChatStage,
                    isFolioStage = isFolioStage,
                    isRightThumbRail = isRightThumbRail,
                    rightRailCollapsed = rightRailCollapsed,
                    hasCollapsibleCanopy = hasCollapsibleCanopy,
                    canopyNestedScroll = canopyNestedScroll,
                    topBarHeightDp = topBarHeightDp,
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
                    onOpenArtifact = onOpenArtifact,
                    onPreviewAttachment = onPreviewAttachment,
                    onQuoteText = onQuoteText,
                    onOpenFilePreview = onOpenFilePreview,
                    onOpenGit = onOpenGit,
                    onOpenCheckpoints = onOpenCheckpoints,
                    onOpenContextSheet = onOpenContextSheet,
                    onForkFromMessage = onForkFromMessage,
                    onRequestRevert = onRequestRevert,
                    onTriggerScrollToBottom = onTriggerScrollToBottom,
                    onDismissAttachDrawer = onDismissAttachDrawer,
                    onDismissOverlays = onDismissOverlays,
                )
            }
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
}

@Composable
private fun ChatLoadingErrorState(
    loadingError: String,
    topPadding: Dp,
    bottomPadding: Dp,
    contentRevealState: State<Float>,
    onRetry: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topPadding, bottom = bottomPadding)
            .graphicsLayer { alpha = contentRevealState.value }
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = loadingError,
                color = palette.danger,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onRetry,
                shape = CircleShape,
            ) {
                Text("重新连接并加载")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatEmptyConversationState(
    thread: ThreadSummary?,
    inputText: MutableState<String>,
    topPadding: Dp,
    bottomPadding: Dp,
    contentRevealState: State<Float>,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topPadding, bottom = bottomPadding)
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
                val wtLabel = thread.branch?.takeIf { it.isNotBlank() }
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
                            fontFamily = LocalCodeFontFamily.current,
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
}

@Composable
private fun ChatTimelineList(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    timelineItems: List<ChatTimelineItem>,
    listState: LazyListState,
    inputText: MutableState<String>,
    contentRevealState: State<Float>,
    activeThemePack: ActiveThemePackState?,
    chatLayoutTokens: ThemePackLayoutTokens?,
    chatDsl: ThemePackLayoutDsl?,
    chatDslStage: DslChatStageSpec?,
    hasChatPackWallpaper: Boolean,
    isInsetChatStage: Boolean,
    isFolioStage: Boolean,
    isRightThumbRail: Boolean,
    rightRailCollapsed: Boolean,
    hasCollapsibleCanopy: Boolean,
    canopyNestedScroll: NestedScrollConnection,
    topBarHeightDp: Dp,
    bottomBarHeightDp: Dp,
    isAgyThread: Boolean,
    currentDriver: String,
    workspaceCwd: String?,
    hasMoreHistory: Boolean,
    remainingHistory: Int,
    isLoadingOlder: Boolean,
    liveSubagentsById: Map<String, AgySubagentSummary>,
    runCodeOnHost: (String, String) -> Unit,
    openSubagentSheet: (String) -> Unit,
    addCitationChip: (String) -> Unit,
    loadOlder: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onPreviewAttachment: (AttachmentRef) -> Unit,
    onQuoteText: (String) -> Unit,
    onOpenFilePreview: (HostFileLinkTarget) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenCheckpoints: () -> Unit,
    onOpenContextSheet: () -> Unit,
    onForkFromMessage: (String?, String) -> Unit,
    onRequestRevert: ((String, String) -> Unit)? = null,
    onTriggerScrollToBottom: () -> Unit,
    onDismissAttachDrawer: () -> Unit,
    onDismissOverlays: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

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
    val stableOnDirectQuote = remember(threadId) { { excerpt: String -> addCitationChip(excerpt) } }
    val stableOnInsertToInput = remember(threadId) {
        { text: String ->
            inputText.value = if (inputText.value.isBlank()) text else "${inputText.value}\n\n$text"
        }
    }
    val stableOnOpenGitDiff = remember(threadId, onOpenGit) { { onOpenGit(threadId) } }
    val isHubChannel = thread?.channelId == "agy-hub"
    var openHubDiff by remember(threadId) { mutableStateOf<dev.keycode.app.ui.components.HubDiffRequest?>(null) }
    val fetchHubTurnDiffStats = remember(threadId, isHubChannel) {
        if (isHubChannel) {
            val fn: suspend (Int) -> dev.keycode.app.ui.components.HubTurnDiffResponse? = { stepIndex ->
                val creds = store.currentCreds()
                if (creds == null) {
                    null
                } else {
                    runCatching { store.api.getHubTurnDiff(creds, threadId, stepIndex, statsOnly = true) }.getOrNull()
                }
            }
            fn
        } else {
            null
        }
    }
    val stableOnOpenHubDiff = remember(threadId, isHubChannel) {
        if (isHubChannel) {
            { req: dev.keycode.app.ui.components.HubDiffRequest -> openHubDiff = req }
        } else {
            null
        }
    }

    val hubPlanUiState = remember(timelineItems, detail?.todos, currentDriver) {
        if (currentDriver != "agy") {
            dev.keycode.app.ui.components.HubStepPlanUiState()
        } else {
            val turns = timelineItems.filterIsInstance<ChatTimelineItem.AssistantTurn>().map { turn ->
                dev.keycode.app.ui.components.HubPlanToolSnapshot(
                    turnId = turn.id,
                    toolCalls = turn.steps.flatMap { s -> s.toolCalls },
                    isStreaming = turn.isStreaming || turn.isStreamingText || turn.isStreamingThinking,
                )
            }
            dev.keycode.app.ui.components.computeHubStepPlanUiState(turns, detail?.todos.orEmpty())
        }
    }
    val stableOnSaveHubPlan: suspend (String, String) -> Result<String> = remember(threadId) {
        { relPath, markdown ->
            val creds = store.currentCreds()
            if (creds == null) {
                Result.failure(IllegalStateException("尚未连接到开发主机"))
            } else {
                runCatching {
                    val res = store.api.writeWorkspaceFile(
                        creds = creds,
                        threadId = threadId,
                        relPath = relPath,
                        content = markdown,
                    )
                    res.relativePath.ifBlank { relPath }
                }
            }
        }
    }
    val hubPlanHeading = thread?.title?.takeIf { it.isNotBlank() } ?: "执行方案"
    val bookmarkedIds = remember(state.bookmarkedMessageIdsByThread, threadId) {
        state.bookmarkedMessageIdsByThread[threadId].orEmpty().toSet()
    }
    val stableOnToggleBookmark = remember(threadId) {
        { msgId: String ->
            val added = store.toggleMessageBookmark(threadId, msgId)
            Toast.makeText(
                context,
                if (added) "已收藏到会话书签" else "已取消书签收藏",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val chatEnvForBubbles = dev.keycode.app.ui.components.LocalThemePackEnvironment.current
    val chatEnvLevel = dev.keycode.app.ui.components.LocalThemeEnvironmentLevel.current
    val bubbleFollowEnabled = chatEnvLevel != dev.keycode.app.ui.theme.ThemePackEnvironmentLevel.OFF
    val bubbleFollowDark = palette.canvas.luminance() < 0.18f
    val bubbleScrollConnection = dev.keycode.app.ui.components.rememberInteractiveBubbleScrollConnection(
        controller = chatEnvForBubbles,
        enabled = bubbleFollowEnabled,
    )
    // 若当前主题显式关闭了背景粒子层，仍在有滚动冲量或波纹传播时兜底推进弹簧回正，避免气泡停留在偏移位
    LaunchedEffect(chatEnvForBubbles, bubbleFollowEnabled) {
        if (!bubbleFollowEnabled || chatEnvForBubbles == null) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            val activeDynamics = kotlin.math.abs(chatEnvForBubbles.scrollElasticDp) > 0.03f ||
                kotlin.math.abs(chatEnvForBubbles.scrollElasticVelDp) > 0.25f ||
                chatEnvForBubbles.rippleWaveEnvelope > 0.008f
            if (!activeDynamics) {
                lastNs = 0L
                kotlinx.coroutines.delay(90L)
                continue
            }
            androidx.compose.runtime.withFrameNanos { now ->
                if (now - chatEnvForBubbles.lastDynamicsStepNanos > 28_000_000L) {
                    val dt = if (lastNs == 0L) 1f / 60f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.004f, 0.08f)
                    chatEnvForBubbles.stepInteractiveDynamics(dt * 60f, now)
                }
                lastNs = now
            }
        }
    }
    CompositionLocalProvider(
        LocalLiveSubagentsById provides liveSubagentsById,
        dev.keycode.app.ui.components.LocalSubagentTreeData provides liveSubagentsById.values.toList(),
        dev.keycode.app.ui.components.LocalRequestStepRevert provides onRequestRevert,
        dev.keycode.app.ui.components.LocalBookmarkedMessageIds provides bookmarkedIds,
        dev.keycode.app.ui.components.LocalToggleMessageBookmark provides stableOnToggleBookmark,
        dev.keycode.app.ui.components.LocalHubStepPlanUiState provides hubPlanUiState,
        dev.keycode.app.ui.components.LocalHubPlanHeading provides hubPlanHeading,
        dev.keycode.app.ui.components.LocalSaveHubPlanToWorkspace provides stableOnSaveHubPlan,
        dev.keycode.app.ui.components.LocalIsHubTransport provides isHubChannel,
        dev.keycode.app.ui.components.LocalOpenHubDiff provides stableOnOpenHubDiff,
        dev.keycode.app.ui.components.LocalFetchHubTurnDiffStats provides fetchHubTurnDiffStats,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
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
                                else -> (topBarHeightDp + 18.dp).toPx().coerceAtMost(size.height * 0.36f)
                            }
                            val fadeStartPx = when {
                                isFolioStage || isInsetChatStage -> 4.dp.toPx()
                                hasCollapsibleCanopy -> (topBarHeightDp - 1.dp).coerceAtLeast(0.dp).toPx()
                                else -> (topBarHeightDp - 6.dp).coerceAtLeast(0.dp).toPx().coerceAtMost(fadeEndPx * 0.92f)
                            }
                            val maxStop = if (hasCollapsibleCanopy) 0.97f else 0.94f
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
                .then(if (bubbleFollowEnabled) Modifier.nestedScroll(bubbleScrollConnection) else Modifier)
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
                                    onDismissAttachDrawer()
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
                            onDismissOverlays()
                        },
                    )
                },
            contentPadding = PaddingValues(
                start = if (isInsetChatStage) 12.dp else (chatLayoutTokens?.chatHorizontalPaddingDp ?: 14).dp,
                top = if (isFolioStage || isInsetChatStage) 16.dp else topBarHeightDp + 10.dp,
                end = (
                    (if (isInsetChatStage) 12 else (chatLayoutTokens?.chatHorizontalPaddingDp ?: 14)) +
                        if (isRightThumbRail && !rightRailCollapsed && !isFolioStage && !isInsetChatStage) 52 else 0
                    ).dp,
                bottom = run {
                    val workingCapsuleClearance =
                        if (thread?.status == "running" || thread?.status == "waiting" || detail?.liveStream != null) {
                            38.dp
                        } else {
                            0.dp
                        }
                    val baseBottom = if (isInsetChatStage && chatDslStage?.wrapComposer == false) 24.dp else bottomBarHeightDp + 28.dp
                    baseBottom + workingCapsuleClearance
                },
            ),
            verticalArrangement = Arrangement.spacedBy(
                (chatLayoutTokens?.chatItemSpacingDp ?: 12).dp,
            ),
        ) {
            if (chatDsl?.chat?.headerStage?.kind == DslChatHeaderStageKind.SCROLL_AWAY_HERO && activeThemePack != null) {
                item(key = "dsl-chat-scroll-hero") {
                    DslChatHeaderStage(
                        spec = chatDsl.chat.headerStage,
                        activePack = activeThemePack,
                        collapsed = false,
                        onToggleCollapse = {},
                    )
                }
            }
            if (!isFolioStage && chatDsl == null && hasChatPackWallpaper && activeThemePack != null && activeThemePack.effectiveScaledTopSafeDp > 0) {
                item(key = "theme-pack-top-safe-window") {
                    Spacer(Modifier.height(activeThemePack.effectiveScaledTopSafeDp.dp))
                }
            }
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
                            modifier = Modifier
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
                                    text = if (isLoadingOlder) {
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
                            onOpenArtifact = onOpenArtifact,
                            onPreviewAttachment = onPreviewAttachment,
                            onQuoteText = onQuoteText,
                            onDirectQuote = stableOnDirectQuote,
                            onInsertToInput = stableOnInsertToInput,
                            modifier = Modifier.interactiveBubbleFollow(
                                accentColor = palette.accent,
                                isDark = bubbleFollowDark,
                                isUserBubble = true,
                                enabled = bubbleFollowEnabled,
                            ),
                        )
                    }
                    is ChatTimelineItem.SystemMessage -> {
                        val isPendingHandoff = timelineItems.lastOrNull()?.stableKey == item.stableKey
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
                            onOpenArtifact = onOpenArtifact,
                            onPreviewAttachment = onPreviewAttachment,
                            onQuoteText = onQuoteText,
                            onDirectQuote = stableOnDirectQuote,
                            onInsertToInput = stableOnInsertToInput,
                            isPendingSystemNotice = isPendingHandoff,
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
                            onOpenArtifact = onOpenArtifact,
                            workspaceRoot = workspaceCwd,
                            onOpenFilePreview = onOpenFilePreview,
                            onOpenGitDiff = stableOnOpenGitDiff,
                            onOpenCheckpoints = onOpenCheckpoints,
                            onQuoteText = onQuoteText,
                            onDirectQuote = stableOnDirectQuote,
                            onInsertToInput = stableOnInsertToInput,
                            onForkFromMessage = onForkFromMessage,
                            modifier = Modifier.interactiveBubbleFollow(
                                accentColor = palette.accent,
                                isDark = bubbleFollowDark,
                                isUserBubble = false,
                                enabled = bubbleFollowEnabled,
                            ),
                        )
                    }
                }
            }

            if (thread?.isCompacting == true) {
                item(key = "live-compaction-row", contentType = "compaction_live") {
                    LiveCompactionTimelineRow(
                        contextStats = detail?.contextStats,
                        onClick = onOpenContextSheet,
                    )
                }
            }
        }
    }

    openHubDiff?.let { req ->
        HubDiffWebSheet(
            store = store,
            threadId = threadId,
            request = req,
            onDismiss = { openHubDiff = null },
        )
    }
}

@Composable
internal fun ChatTopChromeBar(
    state: KeyCodeUiState,
    thread: ThreadSummary?,
    agyModels: List<ModelDescriptor>,
    isAgyThread: Boolean,
    isCliHarnessThread: Boolean,
    currentDriver: String,
    activeThemePack: ActiveThemePackState?,
    chatDsl: ThemePackLayoutDsl?,
    isBentoStudio: Boolean,
    isRightThumbRail: Boolean,
    isDrawerRoot: Boolean,
    attentionCount: Int,
    workspaceArtifactsCount: Int,
    showWorkspaceMenu: Boolean,
    canopyCollapsed: Boolean,
    onTopBarHeightChanged: (Int) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    onBack: () -> Unit,
    onShowModelPicker: () -> Unit,
    onToggleWorkspaceMenu: () -> Unit,
    onToggleCanopyCollapsed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Column(modifier = modifier.fillMaxWidth()) {
        val dark = palette.canvas.luminance() < 0.18f
        val activeModelsList = when {
            isAgyThread -> agyModels
            isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
            else -> state.models
        }
        val activeModelObj = remember(thread?.provider, thread?.modelId, activeModelsList) {
            findMatchingModelDescriptor(activeModelsList, thread?.provider, thread?.modelId)
        }
        val topModelLabel = remember(activeModelObj, thread?.modelId, currentDriver) {
            val raw = activeModelObj?.name?.takeIf { it.isNotBlank() }
                ?: stripModelThinkingSuffix(thread?.modelId)?.takeIf { it.isNotBlank() }
                ?: thread?.modelId?.takeIf { it.isNotBlank() }
            raw?.let { formatCleanModelName(it, activeModelObj?.id ?: thread?.modelId) }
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

        val topBarTokens = activeThemePack?.layoutTokens
        val topBarOrbShape = resolveThemePackTopBarOrbShape(activeThemePack, CircleShape)
        val topBarCapsuleShape = resolveThemePackTopBarCapsuleShape(activeThemePack, CircleShape)
        val topBarHorizontalPad = (topBarTokens?.topBarHorizontalPaddingDp ?: 12).dp
        val hasPackAvatar = activeThemePack?.effectiveAvatarModel != null

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {}
                .onSizeChanged { onTopBarHeightChanged(it.height) },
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
                val isBareMinimal = activeThemePack == null && dslTop == null && !isBentoStudio
                val topBarControlSize = when {
                    dslTop != null -> dslTop.heightDp.dp
                    isBentoStudio -> 38.dp
                    isBareMinimal -> 40.dp
                    else -> 44.dp
                }
                val topBarBezel = dslTop?.let { resolveDslToneColor(it.bezelTone, palette, activeThemePack, dark) }
                    ?: bentoPrimaryBezelColor(dark, palette.border)
                val bareTopBtn = dslTop?.bareButtons == true || isBareMinimal
                val bareBtnIconSize = when {
                    dslTop?.bareButtons == true -> 28.dp
                    isBareMinimal -> 20.dp
                    else -> 19.dp
                }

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
                        KcIcon(resId = R.drawable.ic_kc_menu, size = bareBtnIconSize, tint = palette.foreground)
                        if (attentionCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(if (isBareMinimal) 7.dp else 9.dp)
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
                            modifier = Modifier.size(if (isBareMinimal) 20.dp else 18.dp),
                        )
                    }
                }

                ChatTopBarTitleCapsule(
                    primaryTitle = topBarTitleDisplay.primaryTitle,
                    topProject = topProject,
                    topBranch = topBranch,
                    isTopWt = isTopWt,
                    hasTopSubline = hasTopSubline,
                    hasPackAvatar = hasPackAvatar,
                    topBarControlSize = topBarControlSize,
                    topBarCapsuleShape = topBarCapsuleShape,
                    topBarBezel = topBarBezel,
                    topBarTokens = topBarTokens,
                    dslTop = dslTop,
                    isBentoStudio = isBentoStudio,
                    isBareMinimal = isBareMinimal,
                    dark = dark,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onShowModelPicker()
                    },
                    modifier = Modifier.weight(1f),
                )

                if (!isRightThumbRail) {
                    ChatTopRightExtensionOrb(
                        expanded = showWorkspaceMenu,
                        dark = dark,
                        hasArtifacts = workspaceArtifactsCount > 0,
                        onToggle = onToggleWorkspaceMenu,
                        shape = topBarOrbShape,
                        useBentoHardBezel = isBentoStudio,
                        dslTopBar = dslTop,
                        dslBezelColor = if (dslTop != null) topBarBezel else null,
                        forceBare = isBareMinimal,
                    )
                }
            }

            if (chatDsl?.chat?.headerStage?.kind == DslChatHeaderStageKind.COLLAPSIBLE_CANOPY && activeThemePack != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = chatDsl.railDp.dp, end = chatDsl.railDp.dp, top = 4.dp, bottom = 6.dp),
                ) {
                    DslChatHeaderStage(
                        spec = chatDsl.chat.headerStage,
                        activePack = activeThemePack,
                        collapsed = canopyCollapsed,
                        onToggleCollapse = onToggleCanopyCollapsed,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatTopBarTitleCapsule(
    primaryTitle: String,
    topProject: String?,
    topBranch: String?,
    isTopWt: Boolean,
    hasTopSubline: Boolean,
    hasPackAvatar: Boolean,
    topBarControlSize: Dp,
    topBarCapsuleShape: Shape,
    topBarBezel: Color,
    topBarTokens: ThemePackLayoutTokens?,
    dslTop: DslTopBarSpec?,
    isBentoStudio: Boolean,
    isBareMinimal: Boolean = false,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val bareTopTitle = dslTop?.bareTitle == true || isBareMinimal
    Box(
        modifier = modifier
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
                            start = Offset(inset, size.height - h * 0.6f),
                            end = Offset(size.width - inset, size.height - h * 0.6f),
                            strokeWidth = h,
                        )
                    }
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (!isBentoStudio && dslTop == null && !isBareMinimal) {
            ThemePackTopbarBackgroundLayer(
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
                ThemePackAvatarOrFallback(size = 26.dp) {}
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
                        text = primaryTitle,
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
                                            fontFamily = LocalCodeFontFamily.current,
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
                                        fontFamily = LocalCodeFontFamily.current,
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
}

@Composable
internal fun ChatRightAtelierRail(
    collapsed: Boolean,
    chromeDark: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onToggleWorkspaceMenu: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenGit: () -> Unit,
    onOpenTerminal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Box(modifier = modifier) {
        if (collapsed) {
            val pillShape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
            Box(
                modifier = Modifier
                    .liquidGlassPill(shape = pillShape, dark = chromeDark, baseColor = palette.card)
                    .border(0.75.dp, palette.border, pillShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onExpand()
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
                    Triple(Icons.Rounded.Apps, "工作区工具", onToggleWorkspaceMenu),
                    Triple(Icons.Rounded.FolderOpen, "文件", onOpenFiles),
                    Triple(Icons.Rounded.AccountTree, "Git", onOpenGit),
                    Triple(Icons.Rounded.Terminal, "终端", onOpenTerminal),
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
                            onCollapse()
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

@Composable
internal fun ChatBottomDockContainer(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    messagesSize: Int,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    pendingCitations: SnapshotStateList<PendingCitation>,
    stagedImageBytes: SnapshotStateMap<String, ByteArray>,
    todos: List<TodoItem>,
    subagentEntries: List<SubagentCapsuleEntry>,
    queuedForThread: List<ComposerQueuedMessageItem>,
    daemonQueueItems: List<DaemonQueuedMessageItem>,
    onDaemonQueueItemsChange: (List<DaemonQueuedMessageItem>) -> Unit,
    onEditDaemonQueuedItem: (DaemonQueuedMessageItem) -> Unit = {},
    expandedCapsuleDrawer: ExpandedCapsuleDrawer,
    onExpandedCapsuleDrawerChange: (ExpandedCapsuleDrawer) -> Unit,
    freshSessionArmed: Boolean,
    onFreshSessionArmedChange: (Boolean) -> Unit,
    compactBeforeSendArmed: Boolean,
    onCompactBeforeSendArmedChange: (Boolean) -> Unit,
    agyAccountInfo: AgyAccountInfo?,
    agyModels: List<ModelDescriptor>,
    onAgyModelsChange: (List<ModelDescriptor>) -> Unit,
    agyModes: List<AgyModeInfo>,
    agySandboxAvailable: Boolean,
    isAgyThread: Boolean,
    isCliHarnessThread: Boolean,
    supportsHarnessModes: Boolean,
    canCompact: Boolean,
    currentChannel: AgentChannel?,
    currentDriver: String,
    isThreadBusy: Boolean,
    activeThemePack: ActiveThemePackState?,
    chatActivePack: ActiveThemePackState?,
    chatEnvController: ThemePackEnvironmentController?,
    chatDslStage: DslChatStageSpec?,
    isInsetChatStage: Boolean,
    attachOverlayExtraHeightPx: IntArray,
    dismissAttachDrawerNonce: Int,
    hostProcessReport: ProcessReportResponse?,
    recyclingProcesses: Boolean,
    stashedDrafts: List<PromptStashItem>,
    onStashedDraftsChange: (List<PromptStashItem>) -> Unit,
    onSentHistoryChange: (List<PromptStashItem>) -> Unit,
    onBottomBarHeightChanged: (Int) -> Unit,
    onTriggerScrollToBottom: () -> Unit,
    onRetryLoading: () -> Unit,
    onOpenSubagent: (String) -> Unit,
    onShowAgyQuotaSheet: () -> Unit,
    onShowModelPicker: () -> Unit = {},
    onShowContextSheet: () -> Unit,
    onShowPromptStashSheet: () -> Unit,
    onAnnotateAttachment: (AttachmentRef) -> Unit,
    onPreviewAttachment: (AttachmentRef) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenFiles: (String) -> Unit,
    onOpenWebParse: (String?) -> Unit,
    onLaunchWebParse: (String) -> Unit,
    onRefreshProcesses: () -> Unit,
    onRecycleIdleProcesses: () -> Unit,
    promptSuggestions: List<NextStepSuggestion> = emptyList(),
    promptSuggestionKey: String? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var editingQueuedTarget by remember(threadId) { mutableStateOf<EditingQueuedMessageTarget?>(null) }
    var savingQueuedEdit by remember(threadId) { mutableStateOf(false) }

    editingQueuedTarget?.let { target ->
        QueuedMessageEditDialog(
            initialText = target.text,
            initialMode = target.mode,
            busy = savingQueuedEdit,
            onDismiss = { if (!savingQueuedEdit) editingQueuedTarget = null },
            onPullToComposer = {
                val pulled = target
                if (pulled.isDaemon) {
                    savingQueuedEdit = true
                    scope.launch {
                        val creds = store.currentCreds()
                        if (creds != null) {
                            runCatching { store.api.removeQueuedMessage(creds, threadId, pulled.id) }
                                .onSuccess { updated ->
                                    onDaemonQueueItemsChange(updated)
                                    val existing = inputText.value.trim()
                                    val restored = pulled.text.trim()
                                    if (restored.isNotEmpty()) {
                                        inputText.value = if (existing.isEmpty()) restored else "$existing\n$restored"
                                    }
                                    editingQueuedTarget = null
                                    Toast.makeText(context, "已拉回输入框编辑", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "拉回编辑失败", Toast.LENGTH_SHORT).show() }
                        }
                        savingQueuedEdit = false
                    }
                } else {
                    store.removeQueuedMessage(threadId, pulled.id)
                    inputText.value = if (inputText.value.isBlank()) pulled.text else "${inputText.value}\n${pulled.text}"
                    if (pulled.localAttachments.isNotEmpty()) {
                        pendingAttachments.addAll(pulled.localAttachments)
                    }
                    editingQueuedTarget = null
                    Toast.makeText(context, "已拉回输入框编辑", Toast.LENGTH_SHORT).show()
                }
            },
            onSave = { nextText, nextMode ->
                val edited = target
                val cleanMode = dev.keycode.app.ui.components.normalizeQueuedEditMode(nextMode)
                if (edited.isDaemon) {
                    savingQueuedEdit = true
                    scope.launch {
                        val creds = store.currentCreds()
                        if (creds != null) {
                            runCatching {
                                store.api.updateQueuedMessage(creds, threadId, edited.id, nextText, cleanMode)
                            }.onSuccess { updated ->
                                onDaemonQueueItemsChange(updated)
                                editingQueuedTarget = null
                                Toast.makeText(context, "已更新排队消息", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "更新排队消息失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                        savingQueuedEdit = false
                    }
                } else {
                    store.updateQueuedMessage(threadId, edited.id, nextText, cleanMode)
                    editingQueuedTarget = null
                    Toast.makeText(context, "已更新排队消息", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 悬浮液态玻璃抽屉（Todo / 子代理 / 待发队列 / 双组配额）：不参与 bottomBarHeightPx 测量。
        ComposerExpandedDrawerHost(
            expandedDrawer = expandedCapsuleDrawer,
            onCollapse = { onExpandedCapsuleDrawerChange(ExpandedCapsuleDrawer.NONE) },
            todos = todos,
            subagents = subagentEntries,
            queuedMessages = queuedForThread,
            onOpenSubagent = onOpenSubagent,
            onSendQueuedNow = { item ->
                onTriggerScrollToBottom()
                store.sendQueuedNow(threadId, item.id, isRunning = isThreadBusy) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            },
            onEditQueued = { item ->
                editingQueuedTarget = EditingQueuedMessageTarget(
                    id = item.id,
                    text = item.text,
                    mode = item.mode,
                    isDaemon = false,
                    localAttachments = item.attachments,
                )
            },
            onRemoveQueued = { item ->
                store.removeQueuedMessage(threadId, item.id)
            },
            onClearQueue = {
                store.clearQueuedMessages(threadId)
            },
            agyAccountInfo = agyAccountInfo,
            activeModelId = thread?.modelId,
            agyQuotaRefreshing = state.agyQuotaRefreshingAll ||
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
                onExpandedCapsuleDrawerChange(ExpandedCapsuleDrawer.NONE)
                onShowAgyQuotaSheet()
            },
            processReport = hostProcessReport,
            recyclingProcesses = recyclingProcesses,
            onRefreshProcesses = onRefreshProcesses,
            onRecycleIdleProcesses = onRecycleIdleProcesses,
        )

        ChatComposerDockSection(
            store = store,
            state = state,
            scope = scope,
            threadId = threadId,
            thread = thread,
            detail = detail,
            messagesSize = messagesSize,
            inputText = inputText,
            pendingAttachments = pendingAttachments,
            pendingCitations = pendingCitations,
            stagedImageBytes = stagedImageBytes,
            todos = todos,
            subagentEntries = subagentEntries,
            queuedForThread = queuedForThread,
            daemonQueueItems = daemonQueueItems,
            onDaemonQueueItemsChange = onDaemonQueueItemsChange,
            onEditDaemonQueuedItem = { item ->
                editingQueuedTarget = EditingQueuedMessageTarget(
                    id = item.id,
                    text = item.text,
                    mode = item.mode,
                    isDaemon = true,
                )
            },
            expandedCapsuleDrawer = expandedCapsuleDrawer,
            onExpandedCapsuleDrawerChange = onExpandedCapsuleDrawerChange,
            freshSessionArmed = freshSessionArmed,
            onFreshSessionArmedChange = onFreshSessionArmedChange,
            compactBeforeSendArmed = compactBeforeSendArmed,
            onCompactBeforeSendArmedChange = onCompactBeforeSendArmedChange,
            agyAccountInfo = agyAccountInfo,
            agyModels = agyModels,
            onAgyModelsChange = onAgyModelsChange,
            agyModes = agyModes,
            agySandboxAvailable = agySandboxAvailable,
            isAgyThread = isAgyThread,
            isCliHarnessThread = isCliHarnessThread,
            supportsHarnessModes = supportsHarnessModes,
            canCompact = canCompact,
            currentChannel = currentChannel,
            currentDriver = currentDriver,
            activeThemePack = activeThemePack,
            chatActivePack = chatActivePack,
            chatEnvController = chatEnvController,
            chatDslStage = chatDslStage,
            isInsetChatStage = isInsetChatStage,
            attachOverlayExtraHeightPx = attachOverlayExtraHeightPx,
            dismissAttachDrawerNonce = dismissAttachDrawerNonce,
            stashedDrafts = stashedDrafts,
            onStashedDraftsChange = onStashedDraftsChange,
            onSentHistoryChange = onSentHistoryChange,
            onBottomBarHeightChanged = onBottomBarHeightChanged,
            onTriggerScrollToBottom = onTriggerScrollToBottom,
            onRetryLoading = onRetryLoading,
            onOpenSubagent = onOpenSubagent,
            onShowModelPicker = onShowModelPicker,
            onShowContextSheet = onShowContextSheet,
            onShowPromptStashSheet = onShowPromptStashSheet,
            onAnnotateAttachment = onAnnotateAttachment,
            onPreviewAttachment = onPreviewAttachment,
            onOpenGit = onOpenGit,
            onOpenFiles = onOpenFiles,
            onOpenWebParse = onOpenWebParse,
            onLaunchWebParse = onLaunchWebParse,
            promptSuggestions = promptSuggestions,
            promptSuggestionKey = promptSuggestionKey,
        )
    }
}

@Composable
private fun ChatComposerDockSection(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    messagesSize: Int,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    pendingCitations: SnapshotStateList<PendingCitation>,
    stagedImageBytes: SnapshotStateMap<String, ByteArray>,
    todos: List<TodoItem>,
    subagentEntries: List<SubagentCapsuleEntry>,
    queuedForThread: List<ComposerQueuedMessageItem>,
    daemonQueueItems: List<DaemonQueuedMessageItem>,
    onDaemonQueueItemsChange: (List<DaemonQueuedMessageItem>) -> Unit,
    onEditDaemonQueuedItem: (DaemonQueuedMessageItem) -> Unit = {},
    expandedCapsuleDrawer: ExpandedCapsuleDrawer,
    onExpandedCapsuleDrawerChange: (ExpandedCapsuleDrawer) -> Unit,
    freshSessionArmed: Boolean,
    onFreshSessionArmedChange: (Boolean) -> Unit,
    compactBeforeSendArmed: Boolean,
    onCompactBeforeSendArmedChange: (Boolean) -> Unit,
    agyAccountInfo: AgyAccountInfo?,
    agyModels: List<ModelDescriptor>,
    onAgyModelsChange: (List<ModelDescriptor>) -> Unit,
    agyModes: List<AgyModeInfo>,
    agySandboxAvailable: Boolean,
    isAgyThread: Boolean,
    isCliHarnessThread: Boolean,
    supportsHarnessModes: Boolean,
    canCompact: Boolean,
    currentChannel: AgentChannel?,
    currentDriver: String,
    activeThemePack: ActiveThemePackState?,
    chatActivePack: ActiveThemePackState?,
    chatEnvController: ThemePackEnvironmentController?,
    chatDslStage: DslChatStageSpec?,
    isInsetChatStage: Boolean,
    attachOverlayExtraHeightPx: IntArray,
    dismissAttachDrawerNonce: Int,
    stashedDrafts: List<PromptStashItem>,
    onStashedDraftsChange: (List<PromptStashItem>) -> Unit,
    onSentHistoryChange: (List<PromptStashItem>) -> Unit,
    onBottomBarHeightChanged: (Int) -> Unit,
    onTriggerScrollToBottom: () -> Unit,
    onRetryLoading: () -> Unit,
    onOpenSubagent: (String) -> Unit,
    onShowModelPicker: () -> Unit = {},
    onShowContextSheet: () -> Unit,
    onShowPromptStashSheet: () -> Unit,
    onAnnotateAttachment: (AttachmentRef) -> Unit,
    onPreviewAttachment: (AttachmentRef) -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenFiles: (String) -> Unit,
    onOpenWebParse: (String?) -> Unit,
    onLaunchWebParse: (String) -> Unit,
    promptSuggestions: List<NextStepSuggestion> = emptyList(),
    promptSuggestionKey: String? = null,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                val baseHeightPx = (coords.size.height - attachOverlayExtraHeightPx[0]).coerceAtLeast(0)
                if (baseHeightPx > 0) {
                    onBottomBarHeightChanged(baseHeightPx)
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
                        onChangeDrawer = onExpandedCapsuleDrawerChange,
                        todos = todos,
                        subagents = subagentEntries,
                        queuedMessages = queuedForThread,
                        onOpenSubagent = onOpenSubagent,
                        endReservedDp = if (hasComposerPeek) 92.dp else 0.dp,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
                if (hasComposerPeek) {
                    ThemePackComposerPeekSticker(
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
                normalizeUnifiedAgyModes(agyModes)
            } else {
                agyModes
            }
        val resolvedComposerMode =
            if (isAgyThread) {
                resolveUnifiedAgyModeId(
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
        LaunchedEffect(threadId, thread?.status, messagesSize) {
            val creds = store.currentCreds() ?: return@LaunchedEffect
            runCatching { store.api.listQueuedMessages(creds, threadId) }
                .onSuccess { onDaemonQueueItemsChange(it) }
        }

        var showComposerOrchestratorDialog by remember(threadId) { mutableStateOf(false) }
        var composerOrchestratorState by remember(threadId) {
            mutableStateOf<dev.keycode.app.data.HubOrchestratorSettingsState?>(null)
        }
        LaunchedEffect(threadId, thread?.channelId) {
            if (thread?.channelId != "agy-hub") return@LaunchedEffect
            val creds = store.currentCreds() ?: return@LaunchedEffect
            runCatching { store.api.fetchHubOrchestratorSettings(creds) }
                .onSuccess { composerOrchestratorState = it }
        }

        val threadOutboxItems = remember(state.offlineOutbox, threadId) {
            state.offlineOutbox.filter { it.threadId == threadId }
        }
        var autoResumeBusy by remember(threadId) { mutableStateOf(false) }
        val attachedDrawerEntries = buildChatAttachedDrawerEntries(
            store = store,
            state = state,
            scope = scope,
            context = context,
            threadId = threadId,
            thread = thread,
            inputText = inputText,
            threadOutboxItems = threadOutboxItems,
            freshSessionArmed = freshSessionArmed,
            onFreshSessionArmedChange = onFreshSessionArmedChange,
            daemonQueueItems = daemonQueueItems,
            onDaemonQueueItemsChange = onDaemonQueueItemsChange,
            onEditDaemonQueuedItem = onEditDaemonQueuedItem,
            autoResumeBusy = autoResumeBusy,
            onAutoResumeBusyChange = { autoResumeBusy = it },
            onShowModelPicker = onShowModelPicker,
            onTriggerScrollToBottom = onTriggerScrollToBottom,
            onRetryLoading = onRetryLoading,
        )

        ThreeTierComposer(
            attachOverlayExtraHeightOut = attachOverlayExtraHeightPx,
            dismissAttachDrawerNonce = dismissAttachDrawerNonce,
            promptSuggestions = promptSuggestions,
            promptSuggestionKey = promptSuggestionKey,
            onSendPromptSuggestion = { prompt ->
                onTriggerScrollToBottom()
                store.sendOptimistic(threadId, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            },
            attachedTopContent = if (attachedDrawerEntries.isNotEmpty()) {
                {
                    ComposerAttachedDrawerStack(entries = attachedDrawerEntries)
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
            onSelectAgyPermission = null,
            driver = currentDriver,
            supportsSteering = currentChannel?.capabilities?.steering ?: !isCliHarnessThread,
            followUpBehavior = state.preferences.followUpBehavior,
            agyQuota = agyAccountInfo?.quota,
            onOpenAgyQuota = if (isAgyThread && agyAccountInfo != null) {
                {
                    val next = if (expandedCapsuleDrawer == ExpandedCapsuleDrawer.QUOTA) {
                        ExpandedCapsuleDrawer.NONE
                    } else {
                        ExpandedCapsuleDrawer.QUOTA
                    }
                    onExpandedCapsuleDrawerChange(next)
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
            onToggleCompactBeforeSend = { onCompactBeforeSendArmedChange(!compactBeforeSendArmed) },
            contextStats = detail?.contextStats ?: ContextStats(),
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
                            val decoded = withContext(Dispatchers.IO) {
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
            onAnnotateAttachment = onAnnotateAttachment,
            onPreviewAttachment = onPreviewAttachment,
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
                    }.onSuccess { res ->
                        store.applyLocalModelThinkingUpdate(
                            threadId = threadId,
                            availableThinkingLevels = res.availableThinkingLevels,
                            updatedThread = res.thread,
                        )
                        store.openThread(threadId)
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "切换模型失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSelectThinking = { lv ->
                scope.launch {
                    store.updateThreadThinking(threadId = threadId, level = lv)
                        .onFailure {
                            Toast.makeText(context, it.message ?: "设置思考档位失败", Toast.LENGTH_SHORT).show()
                        }
                }
            },
            onOpenContextSheet = onShowContextSheet,
            onSearchFiles = { q ->
                val creds = store.currentCreds() ?: return@ThreeTierComposer emptyList()
                runCatching { store.api.searchWorkspaceFiles(creds, threadId, q) }.getOrDefault(emptyList())
            },
            onSend = { mode ->
                handleChatComposerSend(
                    mode = mode,
                    store = store,
                    scope = scope,
                    context = context,
                    threadId = threadId,
                    thread = thread,
                    inputText = inputText,
                    pendingAttachments = pendingAttachments,
                    pendingCitations = pendingCitations,
                    freshSessionArmed = freshSessionArmed,
                    onFreshSessionArmedChange = onFreshSessionArmedChange,
                    compactBeforeSendArmed = compactBeforeSendArmed,
                    onCompactBeforeSendArmedChange = onCompactBeforeSendArmedChange,
                    canCompact = canCompact,
                    supportsHarnessModes = supportsHarnessModes,
                    onDaemonQueueItemsChange = onDaemonQueueItemsChange,
                    onSentHistoryChange = onSentHistoryChange,
                    chatEnvController = chatEnvController,
                    chatActivePack = chatActivePack,
                    onTriggerScrollToBottom = onTriggerScrollToBottom,
                    onOpenGit = onOpenGit,
                    onOpenFiles = onOpenFiles,
                    onOpenWebParse = onOpenWebParse,
                    onLaunchWebParse = onLaunchWebParse,
                )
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
                            onAgyModelsChange(models.map { it.toModelDescriptor() })
                            models.size
                        }
                    }
                } else if (isCliHarnessThread) {
                    runCatching {
                        store.refreshBootstrap()
                        store.state.value.harnessModels[currentDriver].orEmpty().size
                    }
                } else {
                    store.refreshCatalog().map { it.models.size }
                }
            },
            orchestratorSummary = if (thread?.channelId == "agy-hub") {
                dev.keycode.app.ui.components.formatOrchestratorSummaryBadge(composerOrchestratorState)
            } else null,
            onOpenOrchestratorSettings = if (thread?.channelId == "agy-hub") {
                { showComposerOrchestratorDialog = true }
            } else null,
            enterBehavior = state.preferences.composerEnterBehavior,
            resizeImageAttachments = state.preferences.resizeImageAttachments,
            voiceConfig = state.preferences.toVoiceConfig(),
            stashedDraftCount = stashedDrafts.size,
            onStashCurrentDraft = {
                val current = inputText.value.trim()
                if (current.isNotEmpty()) {
                    val updated = PromptStashStore.stashDraft(context, current)
                    onStashedDraftsChange(updated)
                    inputText.value = ""
                    Toast.makeText(context, "草稿已暂存（共 ${updated.size} 条）", Toast.LENGTH_SHORT).show()
                }
            },
            onOpenStashSheet = {
                onStashedDraftsChange(PromptStashStore.loadStashed(context))
                onSentHistoryChange(PromptStashStore.loadHistory(context))
                onShowPromptStashSheet()
            },
            onOpenWebParse = onOpenWebParse,
        )
        if (showComposerOrchestratorDialog) {
            dev.keycode.app.ui.components.HubOrchestratorSettingsDialog(
                store = store,
                onUpdated = { composerOrchestratorState = it },
                onDismiss = { showComposerOrchestratorDialog = false },
            )
        }
    }
}

private fun buildChatAttachedDrawerEntries(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    context: android.content.Context,
    threadId: String,
    thread: ThreadSummary?,
    inputText: MutableState<String>,
    threadOutboxItems: List<OfflineOutboxItem>,
    freshSessionArmed: Boolean,
    onFreshSessionArmedChange: (Boolean) -> Unit,
    daemonQueueItems: List<DaemonQueuedMessageItem>,
    onDaemonQueueItemsChange: (List<DaemonQueuedMessageItem>) -> Unit,
    onEditDaemonQueuedItem: (DaemonQueuedMessageItem) -> Unit = {},
    autoResumeBusy: Boolean = false,
    onAutoResumeBusyChange: (Boolean) -> Unit = {},
    onShowModelPicker: () -> Unit = {},
    onTriggerScrollToBottom: () -> Unit = {},
    onRetryLoading: () -> Unit,
): List<ComposerDrawerEntry> {
    val pendingRequest = thread?.pendingRequest
    return buildList {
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
                        onRetry = onRetryLoading,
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
                        onDismiss = { onFreshSessionArmedChange(false) },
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
                        onEdit = onEditDaemonQueuedItem,
                        onSendNow = { itemId ->
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.sendQueuedMessageNow(creds, threadId, itemId) }
                                    .onSuccess { updated ->
                                        onDaemonQueueItemsChange(updated)
                                        store.openThread(threadId)
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "插队发送失败", Toast.LENGTH_SHORT).show() }
                            }
                        },
                        onRemove = { itemId ->
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.removeQueuedMessage(creds, threadId, itemId) }
                                    .onSuccess { onDaemonQueueItemsChange(it) }
                                    .onFailure { Toast.makeText(context, it.message ?: "移除失败", Toast.LENGTH_SHORT).show() }
                            }
                        },
                        onClearAll = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                runCatching { store.api.clearQueuedMessages(creds, threadId) }
                                    .onSuccess { onDaemonQueueItemsChange(it) }
                                    .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
                            }
                        },
                    )
                },
            )
        }
        val autoResumeState = thread?.autoResume
        if (autoResumeState != null && thread.status != "running" && thread.status != "waiting") {
            add(
                ComposerDrawerEntry(
                    id = "auto-resume:${autoResumeState.armed}:${autoResumeState.updatedAt}",
                    group = ComposerDrawerGroup.ATTENTION,
                    tone = if (autoResumeState.armed) ComposerDrawerTone.DEFAULT else ComposerDrawerTone.WARNING,
                ) {
                    dev.keycode.app.ui.components.AutoResumeDrawerRow(
                        autoResume = autoResumeState,
                        busy = autoResumeBusy,
                        onArmWithReset = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                onAutoResumeBusyChange(true)
                                runCatching {
                                    store.api.armThreadAutoResume(
                                        creds = creds,
                                        threadId = threadId,
                                        resumeAt = autoResumeState.resetAt,
                                    )
                                }.onSuccess {
                                    store.openThread(threadId)
                                    Toast.makeText(context, "已武装到点自动续跑", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "设置自动续跑失败", Toast.LENGTH_SHORT).show()
                                }
                                onAutoResumeBusyChange(false)
                            }
                        },
                        onArmDelayMinutes = { mins ->
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                onAutoResumeBusyChange(true)
                                runCatching {
                                    store.api.armThreadAutoResume(
                                        creds = creds,
                                        threadId = threadId,
                                        delayMinutes = mins,
                                    )
                                }.onSuccess {
                                    store.openThread(threadId)
                                    Toast.makeText(context, "已武装 $mins 分钟后自动续跑", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "设置自动续跑失败", Toast.LENGTH_SHORT).show()
                                }
                                onAutoResumeBusyChange(false)
                            }
                        },
                        onCancelArm = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                onAutoResumeBusyChange(true)
                                runCatching {
                                    store.api.cancelThreadAutoResume(creds, threadId, dismiss = false)
                                }.onSuccess {
                                    store.openThread(threadId)
                                    Toast.makeText(context, "已取消自动续跑", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "取消失败", Toast.LENGTH_SHORT).show()
                                }
                                onAutoResumeBusyChange(false)
                            }
                        },
                        onDismiss = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                onAutoResumeBusyChange(true)
                                runCatching {
                                    store.api.cancelThreadAutoResume(creds, threadId, dismiss = true)
                                }.onSuccess {
                                    store.openThread(threadId)
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "忽略失败", Toast.LENGTH_SHORT).show()
                                }
                                onAutoResumeBusyChange(false)
                            }
                        },
                        onRetryNow = {
                            val retryPrompt = autoResumeState.prompt.ifBlank { "继续完成刚才未完成的任务" }
                            onTriggerScrollToBottom()
                            scope.launch {
                                store.currentCreds()?.let { creds ->
                                    runCatching { store.api.cancelThreadAutoResume(creds, threadId, dismiss = true) }
                                }
                            }
                            store.sendOptimistic(threadId, retryPrompt, "auto", emptyList()) { err ->
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSwitchModel = onShowModelPicker,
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
}

private fun handleChatComposerSend(
    mode: String,
    store: KeyCodeStore,
    scope: CoroutineScope,
    context: android.content.Context,
    threadId: String,
    thread: ThreadSummary?,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    pendingCitations: SnapshotStateList<PendingCitation>,
    freshSessionArmed: Boolean,
    onFreshSessionArmedChange: (Boolean) -> Unit,
    compactBeforeSendArmed: Boolean,
    onCompactBeforeSendArmedChange: (Boolean) -> Unit,
    canCompact: Boolean,
    supportsHarnessModes: Boolean,
    onDaemonQueueItemsChange: (List<DaemonQueuedMessageItem>) -> Unit,
    onSentHistoryChange: (List<PromptStashItem>) -> Unit,
    chatEnvController: ThemePackEnvironmentController?,
    chatActivePack: ActiveThemePackState?,
    onTriggerScrollToBottom: () -> Unit,
    onOpenGit: (String) -> Unit,
    onOpenFiles: (String) -> Unit,
    onOpenWebParse: (String?) -> Unit,
    onLaunchWebParse: (String) -> Unit,
) {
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
            return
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
        return
    }
    if (outgoing == "/git") {
        inputText.value = ""
        onOpenGit(threadId)
        return
    }
    if (outgoing == "/search") {
        inputText.value = ""
        onOpenFiles(threadId)
        return
    }
    if (outgoing == "/clear") {
        inputText.value = ""
        if (!freshSessionArmed) {
            onFreshSessionArmedChange(true)
            Toast.makeText(context, "已武装新上下文：发送下一条消息时清空（再输 /clear 立即清空）", Toast.LENGTH_SHORT).show()
        } else {
            onFreshSessionArmedChange(false)
            scope.launch {
                val creds = store.currentCreds() ?: return@launch
                runCatching { store.api.clearThreadContext(creds, threadId) }
                    .onSuccess { Toast.makeText(context, "已立即清空上下文", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
            }
        }
        return
    }
    if (outgoing == "/parse") {
        inputText.value = ""
        onOpenWebParse("")
        return
    }
    if (outgoing.startsWith("/parse ") || outgoing.startsWith("/parse\n")) {
        val parsedTarget = parseSlashParseCommandUrl(outgoing)
        if (parsedTarget != null) {
            inputText.value = ""
            onLaunchWebParse(parsedTarget)
        } else {
            Toast.makeText(context, "请输入有效链接，例如：/parse https://example.com", Toast.LENGTH_SHORT).show()
        }
        return
    }

    val runClearBeforeSend = freshSessionArmed
    val isManualCompactCmd = outgoing.trim().equals("/compact", ignoreCase = true) ||
        outgoing.trim().startsWith("/compact ", ignoreCase = true)
    val runCompactBeforeSend = !runClearBeforeSend && !isManualCompactCmd && compactBeforeSendArmed && canCompact
    onFreshSessionArmedChange(false)
    onCompactBeforeSendArmedChange(false)
    inputText.value = ""
    pendingAttachments.clear()
    pendingCitations.clear()
    if (outgoing.isNotBlank() && !outgoing.startsWith("/")) {
        onSentHistoryChange(PromptStashStore.recordHistory(context, outgoing))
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
                    onDaemonQueueItemsChange(res.items)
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
                        .onFailure { err ->
                            Toast.makeText(
                                context,
                                "先压缩失败（${err.message ?: "未知错误"}），继续发送消息",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                }
            }
            onTriggerScrollToBottom()
            store.sendOptimistic(threadId, outgoing, mode, pendingAttachmentsSnapshot) { err ->
                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
            }
        }
    } else {
        onTriggerScrollToBottom()
        store.sendOptimistic(threadId, outgoing, mode, pendingAttachmentsSnapshot) { err ->
            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatScreenModalsHost(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState?,
    liveSubagents: List<AgySubagentSummary>,
    agyModels: List<ModelDescriptor>,
    onAgyModelsChange: (List<ModelDescriptor>) -> Unit,
    isAgyThread: Boolean,
    isCliHarnessThread: Boolean,
    supportsHarnessModes: Boolean = false,
    agyModes: List<AgyModeInfo> = emptyList(),
    agySandboxAvailable: Boolean = true,
    canCompact: Boolean,
    currentDriver: String,
    workspaceCwd: String?,
    workspaceArtifacts: List<ArtifactSummary>,
    artifactsLoading: Boolean,
    onArtifactsLoadingChange: (Boolean) -> Unit,
    scopedPreviewToken: String?,
    browserSession: PreviewBrowserSessionState,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    stagedImageBytes: SnapshotStateMap<String, ByteArray>,
    showModelPicker: Boolean,
    onShowModelPickerChange: (Boolean) -> Unit,
    openSubagent: Pair<String, String?>?,
    onOpenSubagentChange: (Pair<String, String?>?) -> Unit,
    showContextSheet: Boolean,
    onShowContextSheetChange: (Boolean) -> Unit,
    showAgyCapabilitiesSheet: Boolean,
    onShowAgyCapabilitiesSheetChange: (Boolean) -> Unit,
    showEngineSheet: Boolean,
    onShowEngineSheetChange: (Boolean) -> Unit,
    showAgyQuotaSheet: Boolean,
    onShowAgyQuotaSheetChange: (Boolean) -> Unit,
    showBashSheet: Boolean,
    onShowBashSheetChange: (Boolean) -> Unit,
    showWebParseUrlDialog: Boolean,
    onShowWebParseUrlDialogChange: (Boolean) -> Unit,
    webParseUrlPrefill: String,
    webParseActiveUrl: String?,
    webParseLoading: Boolean,
    webParseResult: ParsedWebPage?,
    webParseError: String?,
    onDismissWebParseDialog: () -> Unit,
    onLaunchWebParse: (String) -> Unit,
    onAttachParsedWebPage: suspend (ParsedWebPage) -> Result<Unit>,
    openArtifactId: String?,
    onOpenArtifactIdChange: (String?) -> Unit,
    showArtifactLibrary: Boolean,
    onShowArtifactLibraryChange: (Boolean) -> Unit,
    quickPreviewFile: HostFileLinkTarget?,
    onQuickPreviewFileChange: (HostFileLinkTarget?) -> Unit,
    showPromptStashSheet: Boolean,
    onShowPromptStashSheetChange: (Boolean) -> Unit,
    stashedDrafts: List<PromptStashItem>,
    onStashedDraftsChange: (List<PromptStashItem>) -> Unit,
    sentHistory: List<PromptStashItem>,
    onSentHistoryChange: (List<PromptStashItem>) -> Unit,
    quoteSourceMarkdown: String?,
    onQuoteSourceMarkdownChange: (String?) -> Unit,
    onAddCitationChip: (String) -> Unit,
    showCheckpointsSheet: Boolean,
    onShowCheckpointsSheetChange: (Boolean) -> Unit,
    showWorktreeHandoffDialog: Boolean,
    onShowWorktreeHandoffDialogChange: (Boolean) -> Unit,
    forkTarget: Pair<String?, String>?,
    onForkTargetChange: (Pair<String?, String>?) -> Unit,
    revertTarget: Pair<String, String>?,
    onRevertTargetChange: (Pair<String, String>?) -> Unit,
    previewingAttachment: AttachmentRef?,
    onPreviewingAttachmentChange: (AttachmentRef?) -> Unit,
    annotatingAttachment: AttachmentRef?,
    onAnnotatingAttachmentChange: (AttachmentRef?) -> Unit,
    onOpenThread: ((String) -> Unit)?,
    onTriggerScrollToBottom: () -> Unit,
) {
    ChatEngineAndModelModals(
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
        onAgyModelsChange = onAgyModelsChange,
        isAgyThread = isAgyThread,
        isCliHarnessThread = isCliHarnessThread,
        supportsHarnessModes = supportsHarnessModes,
        agyModes = agyModes,
        agySandboxAvailable = agySandboxAvailable,
        canCompact = canCompact,
        currentDriver = currentDriver,
        showModelPicker = showModelPicker,
        onShowModelPickerChange = onShowModelPickerChange,
        openSubagent = openSubagent,
        onOpenSubagentChange = onOpenSubagentChange,
        showContextSheet = showContextSheet,
        onShowContextSheetChange = onShowContextSheetChange,
        showAgyCapabilitiesSheet = showAgyCapabilitiesSheet,
        onShowAgyCapabilitiesSheetChange = onShowAgyCapabilitiesSheetChange,
        inputText = inputText,
        showEngineSheet = showEngineSheet,
        onShowEngineSheetChange = onShowEngineSheetChange,
        showAgyQuotaSheet = showAgyQuotaSheet,
        onShowAgyQuotaSheetChange = onShowAgyQuotaSheetChange,
    )

    ChatBrowserAndArtifactModals(
        store = store,
        scope = scope,
        threadId = threadId,
        thread = thread,
        workspaceCwd = workspaceCwd,
        workspaceArtifacts = workspaceArtifacts,
        artifactsLoading = artifactsLoading,
        onArtifactsLoadingChange = onArtifactsLoadingChange,
        scopedPreviewToken = scopedPreviewToken,
        browserSession = browserSession,
        inputText = inputText,
        pendingAttachments = pendingAttachments,
        showBashSheet = showBashSheet,
        onShowBashSheetChange = onShowBashSheetChange,
        showWebParseUrlDialog = showWebParseUrlDialog,
        onShowWebParseUrlDialogChange = onShowWebParseUrlDialogChange,
        webParseUrlPrefill = webParseUrlPrefill,
        webParseActiveUrl = webParseActiveUrl,
        webParseLoading = webParseLoading,
        webParseResult = webParseResult,
        webParseError = webParseError,
        onDismissWebParseDialog = onDismissWebParseDialog,
        onLaunchWebParse = onLaunchWebParse,
        onAttachParsedWebPage = onAttachParsedWebPage,
        openArtifactId = openArtifactId,
        onOpenArtifactIdChange = onOpenArtifactIdChange,
        showArtifactLibrary = showArtifactLibrary,
        onShowArtifactLibraryChange = onShowArtifactLibraryChange,
        quickPreviewFile = quickPreviewFile,
        onQuickPreviewFileChange = onQuickPreviewFileChange,
        onTriggerScrollToBottom = onTriggerScrollToBottom,
    )

    ChatWorkspaceAndAttachmentModals(
        store = store,
        state = state,
        scope = scope,
        threadId = threadId,
        thread = thread,
        inputText = inputText,
        pendingAttachments = pendingAttachments,
        stagedImageBytes = stagedImageBytes,
        showPromptStashSheet = showPromptStashSheet,
        onShowPromptStashSheetChange = onShowPromptStashSheetChange,
        stashedDrafts = stashedDrafts,
        onStashedDraftsChange = onStashedDraftsChange,
        sentHistory = sentHistory,
        onSentHistoryChange = onSentHistoryChange,
        quoteSourceMarkdown = quoteSourceMarkdown,
        onQuoteSourceMarkdownChange = onQuoteSourceMarkdownChange,
        onAddCitationChip = onAddCitationChip,
        showCheckpointsSheet = showCheckpointsSheet,
        onShowCheckpointsSheetChange = onShowCheckpointsSheetChange,
        showWorktreeHandoffDialog = showWorktreeHandoffDialog,
        onShowWorktreeHandoffDialogChange = onShowWorktreeHandoffDialogChange,
        forkTarget = forkTarget,
        onForkTargetChange = onForkTargetChange,
        revertTarget = revertTarget,
        onRevertTargetChange = onRevertTargetChange,
        previewingAttachment = previewingAttachment,
        onPreviewingAttachmentChange = onPreviewingAttachmentChange,
        annotatingAttachment = annotatingAttachment,
        onAnnotatingAttachmentChange = onAnnotatingAttachmentChange,
        onOpenThread = onOpenThread,
    )
}

@Composable
private fun ChatEngineAndModelModals(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    detail: ThreadDetail?,
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState?,
    liveSubagents: List<AgySubagentSummary>,
    agyModels: List<ModelDescriptor>,
    onAgyModelsChange: (List<ModelDescriptor>) -> Unit,
    isAgyThread: Boolean,
    isCliHarnessThread: Boolean,
    supportsHarnessModes: Boolean = false,
    agyModes: List<AgyModeInfo> = emptyList(),
    agySandboxAvailable: Boolean = true,
    canCompact: Boolean,
    currentDriver: String,
    showModelPicker: Boolean,
    onShowModelPickerChange: (Boolean) -> Unit,
    openSubagent: Pair<String, String?>?,
    onOpenSubagentChange: (Pair<String, String?>?) -> Unit,
    showContextSheet: Boolean,
    onShowContextSheetChange: (Boolean) -> Unit,
    showAgyCapabilitiesSheet: Boolean,
    onShowAgyCapabilitiesSheetChange: (Boolean) -> Unit,
    inputText: MutableState<String>,
    showEngineSheet: Boolean,
    onShowEngineSheetChange: (Boolean) -> Unit,
    showAgyQuotaSheet: Boolean,
    onShowAgyQuotaSheetChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var showHubOrchestratorDialog by remember { mutableStateOf(false) }
    var hubOrchestratorState by remember(threadId) {
        mutableStateOf<dev.keycode.app.data.HubOrchestratorSettingsState?>(null)
    }
    LaunchedEffect(showModelPicker, thread?.channelId) {
        if (!showModelPicker || thread?.channelId != "agy-hub") return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.fetchHubOrchestratorSettings(creds) }
            .onSuccess { hubOrchestratorState = it }
    }
    if (showModelPicker) {
        val modalModes = when {
            !supportsHarnessModes -> emptyList()
            isAgyThread -> normalizeUnifiedAgyModes(agyModes)
            else -> agyModes
        }
        val modalResolvedMode = if (isAgyThread) {
            resolveUnifiedAgyModeId(
                agyMode = thread?.agyMode,
                agyPermission = thread?.agyPermission,
                modes = modalModes,
            )
        } else {
            thread?.agyMode
        }
        var modalPendingMode by remember(threadId) { mutableStateOf<String?>(null) }
        LaunchedEffect(modalResolvedMode) {
            if (modalPendingMode != null && modalResolvedMode == modalPendingMode) modalPendingMode = null
        }
        ModelPickerSheet(
            models = when {
                isAgyThread -> agyModels
                isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
                else -> state.models
            },
            selectedProvider = thread?.provider,
            selectedModelId = thread?.modelId,
            onPick = { m ->
                onShowModelPickerChange(false)
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.updateModelAndThinking(
                            creds = creds,
                            threadId = threadId,
                            provider = m.provider,
                            modelId = m.id,
                        )
                    }.onSuccess { res ->
                        store.applyLocalModelThinkingUpdate(
                            threadId = threadId,
                            availableThinkingLevels = res.availableThinkingLevels,
                            updatedThread = res.thread,
                        )
                        store.openThread(threadId)
                    }.onFailure {
                        Toast.makeText(context, it.message ?: "切换模型失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { onShowModelPickerChange(false) },
            onRefreshModels = {
                if (isAgyThread) {
                    val creds = store.currentCreds()
                    if (creds == null) {
                        Result.failure(IllegalStateException("未连接"))
                    } else {
                        runCatching {
                            val models = store.api.fetchAgyModels(creds, force = true)
                            onAgyModelsChange(models.map { it.toModelDescriptor() })
                            models.size
                        }
                    }
                } else if (isCliHarnessThread) {
                    runCatching {
                        store.refreshBootstrap()
                        store.state.value.harnessModels[currentDriver].orEmpty().size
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
                    store.updateThreadThinking(threadId = threadId, level = lv)
                        .onFailure {
                            Toast.makeText(context, it.message ?: "设置思考档位失败", Toast.LENGTH_SHORT).show()
                        }
                }
            },
            agyModes = modalModes,
            agySandboxAvailable = agySandboxAvailable,
            agyMode = modalPendingMode ?: modalResolvedMode,
            onSelectAgyMode = if (modalModes.isNotEmpty()) {
                { modeId ->
                    modalPendingMode = modeId
                    scope.launch {
                        val creds = store.currentCreds() ?: run {
                            modalPendingMode = null
                            return@launch
                        }
                        runCatching {
                            if (isAgyThread) {
                                if (modeId == "yolo") {
                                    val modeRes = runCatching { store.api.updateAgyMode(creds, threadId, "yolo") }
                                    if (modeRes.isFailure) {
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
                                modalPendingMode = null
                                Toast.makeText(context, it.message ?: "切换模式失败", Toast.LENGTH_SHORT).show()
                            }
                    }
                }
            } else null,
            onSwitchChannel = {
                onShowModelPickerChange(false)
                onShowEngineSheetChange(true)
            },
            orchestratorSummary = if (thread?.channelId == "agy-hub") {
                dev.keycode.app.ui.components.formatOrchestratorSummaryBadge(hubOrchestratorState)
            } else null,
            onOpenOrchestratorSettings = if (thread?.channelId == "agy-hub") {
                { showHubOrchestratorDialog = true }
            } else null,
        )
    }

    if (showHubOrchestratorDialog) {
        dev.keycode.app.ui.components.HubOrchestratorSettingsDialog(
            store = store,
            onUpdated = { hubOrchestratorState = it },
            onDismiss = { showHubOrchestratorDialog = false },
        )
    }

    openSubagent?.let { (childId, label) ->
        val mergedForSheet = remember(messages, liveStream?.toolCalls, liveSubagents, isAgyThread) {
            if (isAgyThread) {
                mergeSubagentEntries(
                    extractSubagentEntries(messages, liveStream?.toolCalls.orEmpty()),
                    liveSubagents,
                )
            } else {
                emptyList()
            }
        }
        if (thread?.channelId == "agy-hub") {
            HubSubagentWebTranscriptSheet(
                store = store,
                threadId = threadId,
                childId = childId,
                title = label,
                allSubagents = mergedForSheet,
                onSwitchSubagent = { nextId, nextTitle -> onOpenSubagentChange(nextId to nextTitle) },
                onDismiss = { onOpenSubagentChange(null) },
            )
        } else {
            SubagentTranscriptSheet(
                store = store,
                threadId = threadId,
                childId = childId,
                title = label,
                allSubagents = mergedForSheet,
                onSwitchSubagent = { nextId, nextTitle -> onOpenSubagentChange(nextId to nextTitle) },
                onDismiss = { onOpenSubagentChange(null) },
            )
        }
    }

    if (showContextSheet && detail != null) {
        val activeModelsForContext = when {
            isAgyThread -> agyModels
            isCliHarnessThread -> state.harnessModels[currentDriver].orEmpty()
            else -> state.models
        }
        val resolvedContextModelName = remember(thread?.provider, thread?.modelId, activeModelsForContext, currentDriver) {
            val matched = activeModelsForContext.find { it.provider == thread?.provider && it.id == thread?.modelId }
                ?: activeModelsForContext.find { it.id == thread?.modelId }
            val raw = matched?.name?.takeIf { it.isNotBlank() } ?: thread?.modelId?.takeIf { it.isNotBlank() }
            raw?.let { formatCleanModelName(it, thread?.modelId) } ?: when (currentDriver) {
                "agy" -> "Antigravity"
                "claude" -> "Claude Code"
                "codex" -> "OpenAI Codex"
                else -> "Pi Coding Agent"
            }
        }
        ContextDetailsSheet(
            stats = detail.contextStats,
            modelLabel = resolvedContextModelName,
            isCompacting = thread?.isCompacting == true,
            isBusy = thread?.status == "running",
            canCompact = canCompact,
            onDismiss = { onShowContextSheetChange(false) },
            onCompact = {
                if (!canCompact) {
                    Toast.makeText(context, "当前渠道不支持上下文压缩", Toast.LENGTH_SHORT).show()
                } else {
                    onShowContextSheetChange(false)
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
            onAttachMcpResource = { res ->
                val token = res.promptToken.ifBlank { "[mcp-resource:${res.serverName}|${res.name}|${res.uri}]" }
                inputText.value = if (inputText.value.isBlank()) {
                    "$token "
                } else {
                    "${inputText.value.trimEnd()}\n$token "
                }
                Toast.makeText(context, "已引用 MCP 资源：${res.name}", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { onShowAgyCapabilitiesSheetChange(false) },
        )
    }

    if (showEngineSheet) {
        EngineSwitchSheet(
            channels = state.channels,
            currentChannelId = thread?.channelId,
            currentEngine = thread?.engine ?: "pi",
            isBusy = thread?.status == "running",
            onDismiss = { onShowEngineSheetChange(false) },
            onSwitch = { channelId, engine, carry ->
                onShowEngineSheetChange(false)
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.switchThreadChannel(
                            creds = creds,
                            threadId = threadId,
                            channelId = channelId,
                            engine = engine,
                            agyAccount = null,
                            carryHistory = carry,
                        )
                    }
                        .onSuccess {
                            store.openThread(threadId)
                            store.refreshBootstrap()
                        }
                        .onFailure {
                            Toast.makeText(context, it.message ?: "切换渠道失败", Toast.LENGTH_SHORT).show()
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
            onDismiss = { onShowAgyQuotaSheetChange(false) },
        )
    }
}

@Composable
private fun ChatBrowserAndArtifactModals(
    store: KeyCodeStore,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    workspaceCwd: String?,
    workspaceArtifacts: List<ArtifactSummary>,
    artifactsLoading: Boolean,
    onArtifactsLoadingChange: (Boolean) -> Unit,
    scopedPreviewToken: String?,
    browserSession: PreviewBrowserSessionState,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    showBashSheet: Boolean,
    onShowBashSheetChange: (Boolean) -> Unit,
    showWebParseUrlDialog: Boolean,
    onShowWebParseUrlDialogChange: (Boolean) -> Unit,
    webParseUrlPrefill: String,
    webParseActiveUrl: String?,
    webParseLoading: Boolean,
    webParseResult: ParsedWebPage?,
    webParseError: String?,
    onDismissWebParseDialog: () -> Unit,
    onLaunchWebParse: (String) -> Unit,
    onAttachParsedWebPage: suspend (ParsedWebPage) -> Result<Unit>,
    openArtifactId: String?,
    onOpenArtifactIdChange: (String?) -> Unit,
    showArtifactLibrary: Boolean,
    onShowArtifactLibraryChange: (Boolean) -> Unit,
    quickPreviewFile: HostFileLinkTarget?,
    onQuickPreviewFileChange: (HostFileLinkTarget?) -> Unit,
    onTriggerScrollToBottom: () -> Unit,
) {
    val context = LocalContext.current
    if (showBashSheet) {
        QuickBashSheet(
            workspaceLabel = thread?.worktreePath ?: thread?.cwd.orEmpty(),
            onDismiss = { onShowBashSheetChange(false) },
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
                    val uploaded = withContext(Dispatchers.IO) {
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
                onAttachParsedWebPage(page)
            },
        )
    }

    if (showWebParseUrlDialog) {
        WebParseUrlDialog(
            initialUrl = webParseUrlPrefill,
            onDismiss = { onShowWebParseUrlDialogChange(false) },
            onSubmit = { targetUrl ->
                onShowWebParseUrlDialogChange(false)
                onLaunchWebParse(targetUrl)
            },
        )
    }

    webParseActiveUrl?.let { targetUrl ->
        WebPageParserDialog(
            targetUrl = targetUrl,
            loading = webParseLoading,
            page = webParseResult,
            errorMessage = webParseError,
            onDismiss = onDismissWebParseDialog,
            onRetry = { onLaunchWebParse(targetUrl) },
            onOpenInBrowser = { url ->
                browserSession.openUrl(url, PreviewBrowserDisplayMode.FULLSCREEN)
            },
            onAttachMarkdown = { page -> onAttachParsedWebPage(page) },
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
                onTriggerScrollToBottom()
                store.sendOptimistic(threadId, prompt, "auto", emptyList()) { err ->
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            },
            onOpenArtifact = onOpenArtifactIdChange,
            onActivateThemePack = { pack ->
                scope.launch {
                    store.prefs.activateThemePack(
                        packId = pack.id,
                        suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                    )
                }
            },
            onDismiss = { onOpenArtifactIdChange(null) },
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
                    onArtifactsLoadingChange(true)
                    store.loadArtifacts(workspaceCwd = workspaceCwd)
                    onArtifactsLoadingChange(false)
                }
            },
            onOpenArtifact = onOpenArtifactIdChange,
            onDeleteArtifact = { id ->
                scope.launch {
                    store.deleteArtifact(id).onFailure {
                        Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { onShowArtifactLibraryChange(false) },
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
                    )
                }
            },
            onDismiss = { onQuickPreviewFileChange(null) },
        )
    }
}

@Composable
private fun ChatWorkspaceAndAttachmentModals(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    scope: CoroutineScope,
    threadId: String,
    thread: ThreadSummary?,
    inputText: MutableState<String>,
    pendingAttachments: SnapshotStateList<AttachmentRef>,
    stagedImageBytes: SnapshotStateMap<String, ByteArray>,
    showPromptStashSheet: Boolean,
    onShowPromptStashSheetChange: (Boolean) -> Unit,
    stashedDrafts: List<PromptStashItem>,
    onStashedDraftsChange: (List<PromptStashItem>) -> Unit,
    sentHistory: List<PromptStashItem>,
    onSentHistoryChange: (List<PromptStashItem>) -> Unit,
    quoteSourceMarkdown: String?,
    onQuoteSourceMarkdownChange: (String?) -> Unit,
    onAddCitationChip: (String) -> Unit,
    showCheckpointsSheet: Boolean,
    onShowCheckpointsSheetChange: (Boolean) -> Unit,
    showWorktreeHandoffDialog: Boolean,
    onShowWorktreeHandoffDialogChange: (Boolean) -> Unit,
    forkTarget: Pair<String?, String>?,
    onForkTargetChange: (Pair<String?, String>?) -> Unit,
    revertTarget: Pair<String, String>?,
    onRevertTargetChange: (Pair<String, String>?) -> Unit,
    previewingAttachment: AttachmentRef?,
    onPreviewingAttachmentChange: (AttachmentRef?) -> Unit,
    annotatingAttachment: AttachmentRef?,
    onAnnotatingAttachmentChange: (AttachmentRef?) -> Unit,
    onOpenThread: ((String) -> Unit)?,
) {
    val context = LocalContext.current
    var checkpoints by remember(threadId) { mutableStateOf<List<TurnCheckpointItem>>(emptyList()) }
    var checkpointsLoading by remember(threadId) { mutableStateOf(false) }
    var worktreeHandoffBusy by remember(threadId) { mutableStateOf(false) }
    var chatGitStatusResp by remember(threadId) { mutableStateOf<GitStatusResponse?>(null) }
    var chatWorktreesResp by remember(threadId) { mutableStateOf<GitWorktreesResponse?>(null) }

    if (showPromptStashSheet) {
        PromptStashSheet(
            stashedDrafts = stashedDrafts,
            sentHistory = sentHistory,
            onPickItem = { item, fromStash ->
                val current = inputText.value.trim()
                if (current.isNotEmpty() && current != item.text) {
                    onStashedDraftsChange(PromptStashStore.stashDraft(context, current))
                }
                if (fromStash) {
                    onStashedDraftsChange(PromptStashStore.removeStashed(context, item.id))
                }
                inputText.value = item.text
            },
            onDeleteStash = { id ->
                onStashedDraftsChange(PromptStashStore.removeStashed(context, id))
            },
            onClearHistory = {
                onSentHistoryChange(PromptStashStore.clearHistory(context))
            },
            onDismiss = { onShowPromptStashSheetChange(false) },
        )
    }

    quoteSourceMarkdown?.let { md ->
        AssistantQuotePickerSheet(
            sourceMarkdown = md,
            onConfirmQuote = onAddCitationChip,
            onDismiss = { onQuoteSourceMarkdownChange(null) },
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
            onDismiss = { onShowCheckpointsSheetChange(false) },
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
                onShowWorktreeHandoffDialogChange(false)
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
            onDismiss = { if (!worktreeHandoffBusy) onShowWorktreeHandoffDialogChange(false) },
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
                        onShowWorktreeHandoffDialogChange(false)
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
                        onShowWorktreeHandoffDialogChange(false)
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
            isHubThread = thread?.channelId == "agy-hub",
            onConfirm = { newTitle, createWorktree, branchName, hubNewWorktree ->
                onForkTargetChange(null)
                scope.launch {
                    val creds = store.currentCreds() ?: return@launch
                    runCatching {
                        store.api.forkThread(
                            creds = creds,
                            threadId = threadId,
                            upToMessageId = upToMsgId,
                            title = newTitle,
                            createWorktree = createWorktree,
                            hubNewWorktree = hubNewWorktree,
                            branchName = branchName,
                            worktreeOptions = state.preferences.toWorktreeCreateOptions(),
                        )
                    }.onSuccess { res ->
                        val forkToast = when {
                            hubNewWorktree && res.nativeForked -> "已创建 Hub 原生 Worktree 分叉（${res.copiedMessages} 条消息）"
                            res.nativeForked -> "已原生分叉新会话（${res.copiedMessages} 条消息）"
                            else -> "已分叉新会话（复制 ${res.copiedMessages} 条消息）"
                        }
                        Toast.makeText(
                            context,
                            forkToast,
                            Toast.LENGTH_SHORT,
                        ).show()
                        store.refreshBootstrap()
                        onOpenThread?.invoke(res.thread.id) ?: store.openThread(res.thread.id)
                    }.onFailure { e ->
                        Toast.makeText(context, e.message ?: "分叉会话失败", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { onForkTargetChange(null) },
        )
    }

    revertTarget?.let { (msgId, preview) ->
        StepRevertDialog(
            store = store,
            threadId = threadId,
            messageId = msgId,
            previewText = preview,
            onPrefill = { text -> inputText.value = text },
            onDismiss = { onRevertTargetChange(null) },
        )
    }

    previewingAttachment?.let { targetAtt ->
        AttachmentPreviewSheet(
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
                    )
                }
            },
            onDismiss = { onPreviewingAttachmentChange(null) },
        )
    }

    annotatingAttachment?.let { targetAtt ->
        ImageMarkupDialog(
            attachment = targetAtt,
            initialBytes = stagedImageBytes[targetAtt.id],
            loadAttachmentBytes = {
                val creds = store.currentCreds() ?: return@ImageMarkupDialog null
                runCatching { store.api.downloadAttachmentBytes(creds, targetAtt.id) }.getOrNull()
            },
            onDismiss = { onAnnotatingAttachmentChange(null) },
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
                        onAnnotatingAttachmentChange(null)
                        Toast.makeText(context, "已完成截图圈注", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e ->
                        Toast.makeText(context, e.message ?: "上传标注图失败", Toast.LENGTH_LONG).show()
                    }
            },
        )
    }
}

private data class EditingQueuedMessageTarget(
    val id: String,
    val text: String,
    val mode: String,
    val isDaemon: Boolean,
    val localAttachments: List<AttachmentRef> = emptyList(),
)

@Composable
private fun QueuedMessageEditDialog(
    initialText: String,
    initialMode: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onPullToComposer: () -> Unit,
    onSave: (text: String, mode: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var text by remember(initialText) { mutableStateOf(initialText) }
    var mode by remember(initialMode) {
        mutableStateOf(dev.keycode.app.ui.components.normalizeQueuedEditMode(initialMode))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Text(
                text = "编辑待发消息",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("修改这条排队指令…", style = MaterialTheme.typography.bodySmall) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(
                        "follow_up" to "回合后顺发",
                        "steer" to "插话引导",
                    ).forEach { (key, label) ->
                        val active = mode == key
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (active) palette.accent else palette.secondaryText,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) palette.accentSoft else palette.well)
                                .border(
                                    0.75.dp,
                                    if (active) palette.accent.copy(alpha = 0.55f) else palette.hairline,
                                    CircleShape,
                                )
                                .clickable(enabled = !busy) { mode = key }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = !busy, onClick = onPullToComposer) {
                    Text("拉回输入框", color = palette.secondaryText)
                }
                TextButton(enabled = !busy, onClick = onDismiss) {
                    Text("取消", color = palette.mutedText)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && text.isNotBlank(),
                onClick = { onSave(text.trim(), mode) },
            ) {
                Text(
                    text = if (busy) "保存中…" else "保存修改",
                    color = palette.accent,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    )
}
