package dev.keycode.app.ui.screens

import android.widget.Toast
import android.app.Activity
import android.view.WindowManager
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.ChatScrollingBus
import dev.keycode.app.ui.components.ConversationScrollbar
import dev.keycode.app.ui.components.isConversationAtBottom
import dev.keycode.app.ui.components.scrollToConversationBottom
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.ui.components.liquidGlass
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.springPress
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.PiBrandBadge
import dev.keycode.app.ui.components.NextStepExtractor
import dev.keycode.app.ui.components.MarkdownPlainText
import dev.keycode.app.ui.components.MessageQuickMenu
import dev.keycode.app.ui.components.MessageSegmentSheet
import dev.keycode.app.ui.components.MessageSegments
import dev.keycode.app.ui.components.QuickAction
import dev.keycode.app.ui.components.copyPlainTextToClipboard
import dev.keycode.app.ui.components.extractAllCodeBlocks
import dev.keycode.app.ui.components.joinExtractedCodeBlocks
import dev.keycode.app.ui.components.processTextWithSystem
import dev.keycode.app.ui.components.sharePlainText
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.formatCleanModelName
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import dev.keycode.app.ui.components.SubagentTreeCard
import dev.keycode.app.ui.components.LocalForkFromMessage
import dev.keycode.app.ui.components.LocalRequestStepRevert
import dev.keycode.app.ui.components.extractSubagentRootIds
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.ErrorOutline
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
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.ui.graphics.graphicsLayer
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.Offset
import dev.keycode.app.ui.components.LivingAiAvatarBadge
import dev.keycode.app.ui.components.LivingAiReplySurface
import dev.keycode.app.ui.components.LivingStreamingDot
import dev.keycode.app.ui.components.livingUserBubble
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.components.AttachmentMediaKind
import dev.keycode.app.ui.components.AttachmentPreviewSheet
import dev.keycode.app.ui.components.attachmentMediaBadgeLabel
import dev.keycode.app.ui.components.attachmentMediaIcon
import dev.keycode.app.ui.components.classifyAttachmentMedia
import dev.keycode.app.ui.components.formatBytes
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.FormatQuote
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
import dev.keycode.app.ui.components.AgyUsageMessageCard
import dev.keycode.app.ui.components.ContextDetailsSheet
import dev.keycode.app.ui.components.HandoffSystemDivider
import dev.keycode.app.ui.components.HostFileLinkTarget
import dev.keycode.app.ui.components.parseHandoffSystemNotice
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ThreeTierComposer
import dev.keycode.app.ui.components.TodoListCard
import dev.keycode.app.ui.components.TurnChangedFilesStrip
import dev.keycode.app.ui.components.extractTurnChangedFiles
import dev.keycode.app.ui.components.parseAgyUsageReport
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.formatElapsedDuration
import dev.keycode.app.ui.components.parseIsoTimestampMs
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.KeyCodePalette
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

@Composable
internal fun ChatScrollOverlay(
    state: androidx.compose.foundation.lazy.LazyListState,
    onJumpToBottom: () -> Unit,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    isRunning: Boolean = false,
    suppressWorkingPill: Boolean = false,
    runningStartedAtIso: String? = null,
    runningSubagentCount: Int = 0,
    queuedCount: Int = 0,
    onOpenSubagents: (() -> Unit)? = null,
    onAbort: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val mono = LocalCodeFontFamily.current

    // A boolean derived state only invalidates this overlay when it actually flips.
    val scrolledAway by remember(state) {
        derivedStateOf {
            state.layoutInfo.totalItemsCount > 1 && !state.isConversationAtBottom(tolerancePx = 40)
        }
    }

    val animationsActive = dev.keycode.app.ui.components.LocalRunningAnimationsActive.current
    val workingActive = (isRunning || isStreaming) && !suppressWorkingPill
    val startedAtMs = remember(runningStartedAtIso, workingActive) {
        if (workingActive) parseIsoTimestampMs(runningStartedAtIso) else null
    }
    var nowMs by remember(workingActive, startedAtMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(workingActive, startedAtMs, animationsActive) {
        if (!workingActive || startedAtMs == null || !animationsActive) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val elapsedText = if (workingActive && startedAtMs != null) {
        formatElapsedDuration((nowMs - startedAtMs).coerceAtLeast(0L))
    } else {
        null
    }

    Box(modifier = modifier) {
        ConversationScrollbar(
            state = state,
            modifier = Modifier.align(Alignment.CenterEnd),
        )

        val activePillRailDp = (LocalActiveThemePack.current?.layoutTokens?.chatHorizontalPaddingDp ?: 14).dp
        val dark = palette.canvas.luminance() < 0.18f

        // 运行态统一悬浮工作胶囊（使用 animateContentSize + 水平展收，平滑重排且杜绝温驻壳层内 LookaheadScope 崩溃）
        androidx.compose.animation.AnimatedVisibility(
            visible = workingActive,
            enter = fadeIn(MotionTokens.FadeTween) +
                scaleIn(initialScale = 0.86f, animationSpec = MotionTokens.SnappyOrbSpring) +
                slideInVertically(initialOffsetY = { it / 2 }, animationSpec = MotionTokens.PlacementSpring),
            exit = fadeOut(MotionTokens.ExitFadeTween) +
                scaleOut(targetScale = 0.90f, animationSpec = tween(150, easing = MotionTokens.ColorOsExitEasing)) +
                slideOutVertically(targetOffsetY = { it / 3 }, animationSpec = tween(160, easing = MotionTokens.ColorOsExitEasing)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = activePillRailDp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.animateContentSize(animationSpec = MotionTokens.ExpandSpring),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                        .height(34.dp)
                            .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card)
                            .then(
                                if (scrolledAway) {
                                    Modifier.clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onJumpToBottom()
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(start = 11.dp, end = if (onAbort != null) 6.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LivingStreamingDot(color = palette.accent)
                        Text(
                            text = if (isStreaming) "回复中" else "运行中",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                        )
                        if (elapsedText != null) {
                            Text(
                                text = elapsedText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = mono,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.secondaryText,
                                maxLines = 1,
                            )
                        }
                        if (runningSubagentCount > 0) {
                            Text(
                                text = "· ${runningSubagentCount} 子代理",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.accent,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .then(
                                        if (onOpenSubagents != null) {
                                            Modifier.clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOpenSubagents()
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                            )
                        }
                        if (queuedCount > 0) {
                            Text(
                                text = "· ${queuedCount} 排队",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.mutedText,
                                maxLines = 1,
                            )
                        }
                        if (onAbort != null) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .springPress(targetScale = 0.88f)
                                    .clip(CircleShape)
                                    .background(palette.dangerSoft)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onAbort()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(
                                    resId = R.drawable.ic_kc_stop,
                                    size = 11.dp,
                                    tint = palette.danger,
                                )
                            }
                        }
                    }

                androidx.compose.animation.AnimatedVisibility(
                    visible = scrolledAway,
                    enter = fadeIn(MotionTokens.FadeTween) +
                        expandHorizontally(animationSpec = MotionTokens.ExpandSpring) +
                        scaleIn(initialScale = 0.78f, animationSpec = MotionTokens.SnappyOrbSpring),
                    exit = fadeOut(MotionTokens.ExitFadeTween) +
                        shrinkHorizontally(animationSpec = tween(150, easing = MotionTokens.ColorOsExitEasing)) +
                        scaleOut(targetScale = 0.82f, animationSpec = tween(140, easing = MotionTokens.ColorOsExitEasing)),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .springPress(targetScale = 0.90f)
                            .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onJumpToBottom()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "回到底部",
                            tint = palette.foreground,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // 空闲态脱离底部时保留右下角单颗极简回底按钮
        androidx.compose.animation.AnimatedVisibility(
            visible = !workingActive && scrolledAway,
            enter = fadeIn(MotionTokens.FadeTween) +
                scaleIn(initialScale = 0.78f, animationSpec = MotionTokens.SnappyOrbSpring) +
                slideInVertically(initialOffsetY = { it / 2 }, animationSpec = MotionTokens.PlacementSpring),
            exit = fadeOut(MotionTokens.ExitFadeTween) +
                scaleOut(targetScale = 0.86f, animationSpec = tween(150, easing = MotionTokens.ColorOsExitEasing)) +
                slideOutVertically(targetOffsetY = { it / 3 }, animationSpec = tween(160, easing = MotionTokens.ColorOsExitEasing)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = activePillRailDp, bottom = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .springPress(targetScale = 0.90f)
                    .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onJumpToBottom()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "回到底部",
                    tint = palette.foreground,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
@Composable
internal fun MessageItem(
    message: ThreadMessage,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    chatFontSize: String = "medium",
    codeBlockWrap: Boolean = false,
    modelName: String? = null,
    driver: String = "pi",
    onRunCode: ((String, String) -> Unit)? = null,
    /** Tap a failed optimistic bubble to send it again. Null when there's nothing to retry. */
    onRetryMessage: ((String) -> Unit)? = null,
    /** 子代理任务项的「完整对话」入口。 */
    onOpenSubagent: ((String) -> Unit)? = null,
    /** 工具输出里的页面产物深链入口。 */
    onOpenArtifact: ((String) -> Unit)? = null,
    /** 点击用户消息附件时的统一预览回调（由 ChatScreen 承载下载与缓存）。 */
    onPreviewAttachment: ((AttachmentRef) -> Unit)? = null,
    /** 「引用追问」打开段落引用选择器。 */
    onQuoteText: ((String) -> Unit)? = null,
    /** 已在选段面板选好片段后直接挂成输入框顶部引用芯片（免二次弹窗）。 */
    onDirectQuote: ((String) -> Unit)? = null,
    /** 「重新编辑 / 转发 / 翻译」直接填入输入框；为空时退回到 onQuoteText / 剪贴板。 */
    onInsertToInput: ((String) -> Unit)? = null,
    /** 位于时间线最末尾且待携带摘要的系统交接行，显示「上下文待交接」。 */
    isPendingSystemNotice: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }

    when (message.role) {
        "user" -> {
            UserMessageBubbleItem(
                message = message,
                fontSize = fontSize,
                onRetryMessage = onRetryMessage,
                onPreviewAttachment = onPreviewAttachment,
                onQuoteText = onQuoteText,
                onDirectQuote = onDirectQuote,
                onInsertToInput = onInsertToInput,
                modifier = modifier,
            )
        }

        "system" -> {
            val compactionNotice = remember(message.text) { parseCompactionSystemNotice(message.text) }
            val handoffNotice = remember(message.text) {
                if (compactionNotice == null) parseHandoffSystemNotice(message.text) else null
            }
            when {
                compactionNotice != null -> CompactionSystemDivider(
                    notice = compactionNotice,
                    modifier = modifier,
                )
                handoffNotice != null -> HandoffSystemDivider(
                    notice = handoffNotice,
                    isPending = isPendingSystemNotice,
                    modifier = modifier,
                )
                else -> SystemNoticeDivider(
                    text = message.text,
                    modifier = modifier,
                )
            }
        }

        else -> {
            StandaloneAssistantMessageItem(
                message = message,
                toolDisplayMode = toolDisplayMode,
                showThinking = showThinking,
                fontSize = fontSize,
                codeBlockWrap = codeBlockWrap,
                modelName = modelName,
                driver = driver,
                onRunCode = onRunCode,
                onOpenSubagent = onOpenSubagent,
                onOpenArtifact = onOpenArtifact,
                onQuoteText = onQuoteText,
                onDirectQuote = onDirectQuote,
                onInsertToInput = onInsertToInput,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun UserMessageBubbleItem(
    message: ThreadMessage,
    fontSize: TextUnit,
    onRetryMessage: ((String) -> Unit)?,
    onPreviewAttachment: ((AttachmentRef) -> Unit)?,
    onQuoteText: ((String) -> Unit)?,
    onDirectQuote: ((String) -> Unit)?,
    onInsertToInput: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    // 气泡自适应：内容短就收紧，长到上限再换行（上限＝屏宽 86%，最多 520dp）。
    val bubbleMaxWidth = minOf((LocalConfiguration.current.screenWidthDp * 0.86f).dp, 520.dp)
    // 自己的消息同样过一遍隐藏注释剔除 + 纯文本降级，面板里三档复制都基于它。
    val copyableText = remember(message.text) {
        NextStepExtractor.stripNextStepComments(message.text)
    }
    var menuAnchor by remember { mutableStateOf<Offset?>(null) }
    var segmentText by remember { mutableStateOf<String?>(null) }
    var segmentInitialMode by remember { mutableIntStateOf(0) }
    val lastPressOffset = remember { FloatArray(2) }
    val bubbleWindowOrigin = remember { FloatArray(2) }
    var previewAttachment by remember { mutableStateOf<AttachmentRef?>(null) }
    val activeBubblePack = LocalActiveThemePack.current
    val haptic = LocalHapticFeedback.current
    val bubbleInteraction = remember { MutableInteractionSource() }
    var tapTriggerSeq by remember(message.id) { mutableLongStateOf(0L) }
    val isDarkBubble = palette.canvas.luminance() < 0.18f
    val resolvedBubbleStyle = activeBubblePack?.effectiveBubbleStyle ?: dev.keycode.app.ui.theme.ThemePackBubbleStyle.DEFAULT
    val defaultBubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 5.dp)
    val resolvedBubbleShape = dev.keycode.app.ui.components.resolveThemePackUserBubbleShape(
        active = activeBubblePack,
        fallback = defaultBubbleShape,
        isDarkFallback = isDarkBubble,
    )
    val bubbleTokens = activeBubblePack?.layoutTokens
    val bubbleAlpha = ((activeBubblePack?.effectiveCardAlpha ?: 1f) * (bubbleTokens?.userBubbleAlphaMultiplier ?: 1f)).coerceIn(0.92f, 1f)
    val bubbleCornerDp = (
        bubbleTokens?.userBubbleCornerOverrideDp
            ?: ((activeBubblePack?.effectiveBubbleCornerDp ?: 18) + (bubbleTokens?.userBubbleCornerOffsetDp ?: 0)).coerceIn(6, 28)
        ).dp
    val dslUserBubble = activeBubblePack?.layoutDsl?.chat?.userBubble
    val isZenBubble = if (dslUserBubble != null) {
        dslUserBubble.surface == dev.keycode.app.ui.theme.DslSurfaceKind.FRAMELESS_RAIL
    } else {
        resolvedBubbleStyle == dev.keycode.app.ui.theme.ThemePackBubbleStyle.ZEN_MANUSCRIPT ||
            bubbleTokens?.useZenManuscript == true
    }
    val isFullWidthUserBubble = dslUserBubble?.fullWidth ?: isZenBubble
    val isAtelierBubble = resolvedBubbleStyle == dev.keycode.app.ui.theme.ThemePackBubbleStyle.ATELIER_BLUEPRINT
    val isY2kBubble = resolvedBubbleStyle == dev.keycode.app.ui.theme.ThemePackBubbleStyle.Y2K_ACRYLIC
    val hasTailSpace = resolvedBubbleStyle == dev.keycode.app.ui.theme.ThemePackBubbleStyle.WASHI_FOLIO
    val hasCustomBubbleCrest = activeBubblePack?.effectiveBubbleCrestModel != null && !isY2kBubble
    val bubbleFillColor = if (isZenBubble) {
        palette.accentSoft.copy(alpha = if (isDarkBubble) 0.34f else 0.28f)
    } else {
        palette.userBubble.copy(alpha = if (isY2kBubble) 0.94f else bubbleAlpha)
    }
    val bubbleStartPad = when {
        isZenBubble -> 16.dp
        hasCustomBubbleCrest -> 28.dp
        resolvedBubbleStyle == dev.keycode.app.ui.theme.ThemePackBubbleStyle.WASHI_FOLIO && !isDarkBubble -> 22.dp
        else -> 15.dp
    }
    val bubbleEndPad = when {
        isZenBubble -> 14.dp
        isAtelierBubble -> 18.dp
        hasTailSpace -> 21.dp
        else -> 13.dp
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isZenBubble) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Surface(
            color = Color.Transparent,
            shape = resolvedBubbleShape,
            border = null,
            modifier = Modifier
                .then(if (isFullWidthUserBubble) Modifier.fillMaxWidth() else Modifier.widthIn(max = bubbleMaxWidth))
                .livingUserBubble(
                    messageId = message.id,
                    isFreshMessage = message.status == "sending",
                    interactionSource = bubbleInteraction,
                    tapTriggerSeq = tapTriggerSeq,
                    accentColor = palette.accent,
                    isDark = isDarkBubble,
                    cornerRadiusDp = if (isZenBubble) 8.dp else bubbleCornerDp,
                    shape = resolvedBubbleShape,
                    layoutArchetype = activeBubblePack?.effectiveLayout,
                    bubbleStyle = resolvedBubbleStyle,
                    fillColor = bubbleFillColor,
                    accent2Color = activeBubblePack?.effectiveAccent2Color,
                    accent3Color = activeBubblePack?.effectiveAccent3Color,
                    hasCustomCrest = hasCustomBubbleCrest,
                    isSoftTint = dslUserBubble?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT,
                )
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInWindow()
                    bubbleWindowOrigin[0] = pos.x
                    bubbleWindowOrigin[1] = pos.y
                }
                .pointerInput(message.id) {
                    // 在 Initial 阶段仅记录真实按下坐标，不消费事件，保留内嵌链接可点与系统触感。
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                            if (down != null) {
                                lastPressOffset[0] = down.position.x
                                lastPressOffset[1] = down.position.y
                            }
                        }
                    }
                }
                .combinedClickable(
                    interactionSource = bubbleInteraction,
                    indication = null,
                    onClick = {
                        tapTriggerSeq += 1L
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuAnchor = Offset(
                            bubbleWindowOrigin[0] + lastPressOffset[0],
                            bubbleWindowOrigin[1] + lastPressOffset[1],
                        )
                    },
                ),
        ) {
            Box {
                if (!isZenBubble) {
                    dev.keycode.app.ui.components.ThemePackUserBubbleBackgroundLayer(
                        shape = resolvedBubbleShape,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                if (hasCustomBubbleCrest && !isZenBubble) {
                    dev.keycode.app.ui.components.ThemePackBubbleCrestBadge(
                        size = 15.dp,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 8.dp, top = 8.dp),
                    )
                }
                Column(
                    modifier = Modifier.padding(
                        start = bubbleStartPad,
                        end = bubbleEndPad,
                        top = if (isZenBubble) 9.dp else 10.dp,
                        bottom = if (isZenBubble) 9.dp else 10.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (message.attachments.isNotEmpty()) {
                        UserMessageAttachmentsColumn(
                            attachments = message.attachments,
                            onOpenAttachment = { attachment ->
                                if (onPreviewAttachment != null) {
                                    onPreviewAttachment(attachment)
                                } else {
                                    previewAttachment = attachment
                                }
                            },
                        )
                    }
                    if (message.text.isNotBlank()) {
                        // 自己发的话也允许选段复制，且内嵌链接直接可点；前置引用块收折为紧凑引用芯片。
                        val parsedUserMsg = remember(message.text) {
                            dev.keycode.app.ui.components.parseLeadingUserCitations(message.text)
                        }
                        val userLinkColor = if (isZenBubble) palette.accent else palette.userBubbleText
                        if (parsedUserMsg.citations.isNotEmpty()) {
                            dev.keycode.app.ui.components.UserBubbleCitationsRow(
                                citations = parsedUserMsg.citations,
                                onBubbleTint = if (isZenBubble) palette.foreground else palette.userBubbleText,
                                isZenBubble = isZenBubble,
                            )
                        }
                        if (parsedUserMsg.body.isNotBlank()) {
                            val userAnnotatedText = remember(parsedUserMsg.body, userLinkColor) {
                                dev.keycode.app.ui.components.buildUserBubbleAnnotatedString(parsedUserMsg.body, userLinkColor)
                            }
                            // 移除常驻 SelectionContainer，避免长按时系统选词浮条与自定义快捷菜单双层打架；
                            // 自由拖选通过菜单首行「选字」一键打开纯净选字面板。
                            Text(
                                text = userAnnotatedText,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = fontSize,
                                    lineHeight = (fontSize.value * 1.45f).sp,
                                    fontWeight = if (isZenBubble) FontWeight.Medium else FontWeight.Normal,
                                ),
                                color = if (isZenBubble) palette.foreground else palette.userBubbleText,
                            )
                        }
                    }
                    if (message.status != null) {
                        DeliveryStatusRow(message.status, message.id, onRetryMessage, palette)
                    }
                }
            }
        }
    }
    menuAnchor?.let { anchor ->
        MessageQuickMenu(
            anchor = anchor,
            useWindowCoordinates = true,
            actions =
                buildList {
                    add(
                        QuickAction(Icons.Rounded.ContentCopy, "复制") {
                            copyPlainTextToClipboard(context, copyableText, toastMessage = "已复制")
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.TextFields, "选字") {
                            segmentInitialMode = 1
                            segmentText = copyableText
                        },
                    )
                    val editHandler = onInsertToInput ?: onQuoteText
                    if (editHandler != null) {
                        add(
                            QuickAction(Icons.Rounded.Edit, "重新编辑") {
                                editHandler(copyableText)
                                Toast.makeText(context, "已填入输入框", Toast.LENGTH_SHORT).show()
                            },
                        )
                    } else {
                        add(
                            QuickAction(Icons.Rounded.Forward, "转发") {
                                copyPlainTextToClipboard(context, copyableText, toastMessage = "已复制到剪贴板")
                            },
                        )
                    }
                    add(
                        QuickAction(Icons.Rounded.Translate, "翻译") {
                            val prompt = translationPrompt(copyableText)
                            val target = onInsertToInput ?: onQuoteText
                            if (target != null) {
                                target(prompt)
                                Toast.makeText(context, "翻译指令已放入输入框", Toast.LENGTH_SHORT).show()
                            } else {
                                copyPlainTextToClipboard(context, prompt, toastMessage = "翻译指令已复制")
                            }
                        },
                    )
                },
            moreActions =
                buildList {
                    add(
                        QuickAction(Icons.Rounded.Notes, "按段选") {
                            segmentInitialMode = 0
                            segmentText = copyableText
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.DataObject, "纯文本") {
                            copyPlainTextToClipboard(context, MarkdownPlainText.convert(copyableText), toastMessage = "已复制纯文本")
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.Share, "分享") {
                            sharePlainText(context, "Apsis 消息", MarkdownPlainText.convert(copyableText))
                        },
                    )
                    val forkCb = LocalForkFromMessage.current
                    if (forkCb != null && message.id.isNotBlank() && message.status == null) {
                        add(
                            QuickAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉") {
                                menuAnchor = null
                                forkCb(message.id, copyableText.take(80))
                            },
                        )
                    }
                    val revertCb = LocalRequestStepRevert.current
                    if (revertCb != null && message.id.isNotBlank()) {
                        add(
                            QuickAction(Icons.Rounded.Refresh, "回退") {
                                menuAnchor = null
                                revertCb(message.id, copyableText.take(80))
                            },
                        )
                    }
                },
            onDismiss = { menuAnchor = null },
        )
    }
    segmentText?.let { raw ->
        MessageSegmentSheet(
            rawMarkdown = raw,
            segments = MessageSegments.splitRich(raw),
            initialMode = segmentInitialMode,
            onDismiss = { segmentText = null },
            onCopyMarkdown = { picked ->
                copyPlainTextToClipboard(context, MessageSegments.joinMarkdown(picked), toastMessage = "已复制 ${picked.size} 段 Markdown")
                segmentText = null
            },
            onCopyPlain = { picked ->
                copyPlainTextToClipboard(context, MessageSegments.joinPlainText(picked), toastMessage = "纯文本已复制")
                segmentText = null
            },
            onQuote = (onDirectQuote ?: onQuoteText)?.let { cb ->
                { joined: String ->
                    cb(joined)
                    segmentText = null
                }
            },
        )
    }
    previewAttachment?.let { attachment ->
        AttachmentPreviewSheet(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
        )
    }
}

@Composable
private fun UserMessageAttachmentsColumn(
    attachments: List<AttachmentRef>,
    onOpenAttachment: (AttachmentRef) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val audioAttachments = remember(attachments) {
        attachments.filter { classifyAttachmentMedia(it) == AttachmentMediaKind.AUDIO }
    }
    val collapseAudio = audioAttachments.size >= 2
    val otherAttachments = remember(attachments, collapseAudio) {
        if (collapseAudio) attachments.filter { classifyAttachmentMedia(it) != AttachmentMediaKind.AUDIO } else attachments
    }
    var audioExpanded by remember(attachments) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (collapseAudio) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { audioExpanded = !audioExpanded }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = attachmentMediaIcon(AttachmentMediaKind.AUDIO),
                    contentDescription = "语音输入",
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "语音输入 · ${audioAttachments.size} 段音频",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.accent,
                )
                Icon(
                    imageVector = if (audioExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (audioExpanded) "收起音频" else "展开音频",
                    tint = palette.mutedText,
                    modifier = Modifier.size(15.dp),
                )
            }
            if (audioExpanded) {
                Column(
                    modifier = Modifier.padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (attachment in audioAttachments) {
                        UserAttachmentRow(attachment = attachment, onOpenAttachment = onOpenAttachment)
                    }
                }
            }
        }
        for (attachment in otherAttachments) {
            UserAttachmentRow(attachment = attachment, onOpenAttachment = onOpenAttachment)
        }
    }
}

@Composable
private fun UserAttachmentRow(
    attachment: AttachmentRef,
    onOpenAttachment: (AttachmentRef) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val kind = classifyAttachmentMedia(attachment)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onOpenAttachment(attachment) }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = attachmentMediaIcon(kind),
            contentDescription = attachmentMediaBadgeLabel(kind),
            tint = palette.accent,
            modifier = Modifier.size(15.dp),
        )
        if (kind != AttachmentMediaKind.OTHER) {
            Text(
                text = attachmentMediaBadgeLabel(kind),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.accentSoft.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp, vertical = 0.5.dp),
            )
        }
        Text(
            text = attachment.name,
            style = MaterialTheme.typography.labelSmall,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (attachment.sizeBytes > 0) {
            Text(
                text = formatBytes(attachment.sizeBytes),
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }
    }
}

@Composable
private fun StandaloneAssistantMessageItem(
    message: ThreadMessage,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    fontSize: TextUnit,
    codeBlockWrap: Boolean,
    modelName: String?,
    driver: String,
    onRunCode: ((String, String) -> Unit)?,
    onOpenSubagent: ((String) -> Unit)?,
    onOpenArtifact: ((String) -> Unit)?,
    onQuoteText: ((String) -> Unit)?,
    onDirectQuote: ((String) -> Unit)?,
    onInsertToInput: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val revertFromMsg = LocalRequestStepRevert.current
    val palette = LocalKeyCodePalette.current
    var menuAnchor by remember { mutableStateOf<Offset?>(null) }
    var segmentText by remember { mutableStateOf<String?>(null) }
    var segmentInitialMode by remember { mutableIntStateOf(0) }
    val replyWindowOrigin = remember { FloatArray(2) }
    // 复制/引用一律用剔除隐藏注释后的文本：MarkdownView 渲染时自己会 sanitize，
    // 但剪贴板拿的是原始 markdown，不处理就会把 <!--apsis-next: ...--> 一起复制出去。
    val copyableText = remember(message.text) {
        NextStepExtractor.stripNextStepComments(message.text)
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ProviderBrandIcon(
                provider = null,
                modelId = modelName,
                engine = driver,
                size = 19.dp,
            )
            Text(
                text = modelName?.let { formatCleanModelName(it, it) } ?: when (driver) {
                    "agy" -> "Antigravity"
                    "claude" -> "Claude Code"
                    "codex" -> "OpenAI Codex"
                    else -> "Apsis"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.secondaryText,
            )
        }

        if (showThinking && !message.thinking.isNullOrBlank()) {
            ThinkingCollapseBox(thinking = message.thinking, initiallyExpanded = false, isStreaming = false)
        }

        ToolCallList(
            message.toolCalls,
            toolDisplayMode,
            isStreaming = false,
            onOpenSubagent = onOpenSubagent,
            onOpenArtifact = onOpenArtifact,
        )
        val subRootIds = remember(message.toolCalls) { extractSubagentRootIds(message.toolCalls) }
        if (subRootIds.isNotEmpty() && onOpenSubagent != null) {
            SubagentTreeCard(
                rootChildIds = subRootIds,
                onOpenSubagent = onOpenSubagent,
            )
        }

        val activeStandalonePack = LocalActiveThemePack.current
        if (message.text.isNotBlank()) {
            val agyUsageReport = remember(message.text) { parseAgyUsageReport(message.text) }
            LivingAiReplySurface(
                activePack = activeStandalonePack,
                isStreaming = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInWindow()
                        replyWindowOrigin[0] = pos.x
                        replyWindowOrigin[1] = pos.y
                    }
                    .pointerInput(message.id) {
                        detectTapGestures(onLongPress = {
                            menuAnchor = Offset(replyWindowOrigin[0] + it.x, replyWindowOrigin[1] + it.y)
                        })
                    },
            ) {
                if (agyUsageReport != null) {
                    AgyUsageMessageCard(
                        report = agyUsageReport,
                        rawMarkdown = message.text,
                        wrapCode = codeBlockWrap,
                        fontSize = fontSize,
                        onRunCode = onRunCode,
                    )
                } else {
                    MarkdownView(
                        text = message.text,
                        wrapCode = codeBlockWrap,
                        fontSize = fontSize,
                        onRunCode = onRunCode,
                    )
                }
            }
        }

        val bookmarkedIds = dev.keycode.app.ui.components.LocalBookmarkedMessageIds.current
        val toggleBookmark = dev.keycode.app.ui.components.LocalToggleMessageBookmark.current
        AssistantReplyFooterRow(
            itemKey = message.id,
            copyableText = copyableText,
            inputTokens = message.usage?.inputTokens,
            cachedTokens = message.usage?.cachedTokens,
            outputTokens = message.usage?.outputTokens,
            outputLabel = "输出",
            usageAnimDurationMs = 620,
            isBookmarked = message.id in bookmarkedIds,
            onToggleBookmark = toggleBookmark?.let { cb -> { cb(message.id) } },
            onOpenSegment = {
                segmentInitialMode = 0
                segmentText = copyableText
            },
            onQuoteText = onQuoteText,
            onRevert = revertFromMsg?.let { cb -> { cb(message.id, copyableText.trim().take(80)) } },
        )
    }

    AssistantReplyMenuAndSegmentOverlays(
        menuAnchor = menuAnchor,
        segmentText = segmentText,
        segmentInitialMode = segmentInitialMode,
        copyableText = copyableText,
        includeQuoteQuickAction = false,
        onDismissMenu = { menuAnchor = null },
        onOpenSegment = { raw, mode ->
            segmentInitialMode = mode
            segmentText = raw
        },
        onDismissSegment = { segmentText = null },
        onQuoteText = onQuoteText,
        onDirectQuote = onDirectQuote,
        onInsertToInput = onInsertToInput,
        onForkFromMessage = LocalForkFromMessage.current?.let { cb ->
            { cb(message.id, copyableText.trim().take(80)) }
        },
        onRevertFromMessage = revertFromMsg?.let { cb -> { cb(message.id, copyableText.trim().take(80)) } },
    )
}

@Composable
private fun AssistantReplyFooterRow(
    itemKey: String,
    copyableText: String,
    inputTokens: Int?,
    cachedTokens: Int?,
    outputTokens: Int?,
    outputLabel: String = "输出",
    usageAnimDurationMs: Int = 520,
    isBookmarked: Boolean = false,
    onToggleBookmark: (() -> Unit)? = null,
    onOpenSegment: () -> Unit,
    onQuoteText: ((String) -> Unit)?,
    onRevert: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val isBentoFooter = LocalActiveThemePack.current?.let { p ->
        p.layoutDsl?.chat?.aiBlock?.footerStyle == dev.keycode.app.ui.theme.DslAiFooterStyle.HARDWARE_CHIPS ||
            (p.layoutDsl == null && p.layoutTokens.useBentoStudio)
    } == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isBentoFooter) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (inputTokens != null && cachedTokens != null && outputTokens != null) {
            val usageLabel = remember(inputTokens, cachedTokens, outputTokens) {
                val denom = inputTokens + cachedTokens
                val hitRate = if (denom > 0) (cachedTokens * 100.0 / denom) else 0.0
                String.format(
                    Locale.US,
                    "%s · %.0f%% · %s",
                    fmtTokenNum(inputTokens),
                    hitRate,
                    fmtTokenNum(outputTokens),
                )
            }
            Text(
                text = usageLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (isBentoFooter) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else MaterialTheme.typography.labelSmall.fontFamily,
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = palette.mutedText.copy(alpha = 0.65f),
            )
        } else {
            Spacer(Modifier.width(1.dp))
        }

        if (copyableText.isNotBlank()) {
            val actionHaptic = LocalHapticFeedback.current
            var copiedRecently by remember(itemKey, copyableText) { mutableStateOf(false) }
            if (copiedRecently) {
                LaunchedEffect(Unit) {
                    delay(1600L)
                    copiedRecently = false
                }
            }
            if (isBentoFooter) {
                val chipShape = RoundedCornerShape(7.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (onToggleBookmark != null) {
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(chipShape)
                                .background(if (isBookmarked) palette.warning.copy(alpha = 0.16f) else palette.cardAlt)
                                .border(
                                    1.dp,
                                    if (isBookmarked) palette.warning.copy(alpha = 0.55f) else palette.border,
                                    chipShape,
                                )
                                .clickable {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleBookmark()
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (isBookmarked) "已藏" else "收藏",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (isBookmarked) palette.warning else palette.foreground,
                                maxLines = 1,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(chipShape)
                            .background(palette.cardAlt)
                            .border(1.dp, palette.border, chipShape)
                            .clickable {
                                actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenSegment()
                            }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "选段",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                        )
                    }
                    if (onQuoteText != null) {
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(chipShape)
                                .background(palette.cardAlt)
                                .border(1.dp, palette.border, chipShape)
                                .clickable {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onQuoteText(copyableText)
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "引用",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                            )
                        }
                    }
                    if (onRevert != null) {
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(chipShape)
                                .background(palette.cardAlt)
                                .border(1.dp, palette.border, chipShape)
                                .clickable {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRevert()
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "回退",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.accent,
                                maxLines = 1,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(chipShape)
                            .background(if (copiedRecently) palette.accentSoft else palette.cardAlt)
                            .border(
                                1.dp,
                                if (copiedRecently) palette.accent.copy(alpha = 0.55f) else palette.border,
                                chipShape,
                            )
                            .combinedClickable(
                                onClick = {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyPlainTextToClipboard(
                                        context,
                                        copyableText,
                                        label = "Markdown",
                                        toastMessage = "已复制 Markdown",
                                    )
                                    copiedRecently = true
                                },
                                onLongClick = {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    copyPlainTextToClipboard(
                                        context,
                                        MarkdownPlainText.convert(copyableText),
                                        label = "Plain text",
                                        toastMessage = "已复制纯文本",
                                    )
                                    copiedRecently = true
                                },
                            )
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (copiedRecently) "已复制" else "复制",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (copiedRecently) palette.accent else palette.foreground,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (onToggleBookmark != null) {
                        IconButton(
                            onClick = {
                                actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleBookmark()
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = if (isBookmarked) "取消收藏" else "收藏回复",
                                tint = if (isBookmarked) palette.warning else palette.mutedText,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenSegment()
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        KcIcon(
                            resId = R.drawable.ic_t3_select_text,
                            contentDescription = "分段选择",
                            tint = palette.mutedText,
                            size = 15.dp,
                        )
                    }
                    if (onQuoteText != null) {
                        IconButton(
                            onClick = {
                                actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onQuoteText(copyableText)
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_t3_citation,
                                contentDescription = "引用追问",
                                tint = palette.mutedText,
                                size = 15.dp,
                            )
                        }
                    }
                    if (onRevert != null) {
                        IconButton(
                            onClick = onRevert,
                            modifier = Modifier.size(32.dp),
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_undo_revert,
                                contentDescription = "回退到此步",
                                tint = palette.mutedText,
                                size = 16.dp,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyPlainTextToClipboard(
                                        context,
                                        copyableText,
                                        label = "Markdown",
                                        toastMessage = "已复制 Markdown",
                                    )
                                    copiedRecently = true
                                },
                                onLongClick = {
                                    actionHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    copyPlainTextToClipboard(
                                        context,
                                        MarkdownPlainText.convert(copyableText),
                                        label = "Plain text",
                                        toastMessage = "已复制纯文本",
                                    )
                                    copiedRecently = true
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (copiedRecently) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已复制",
                                tint = palette.success,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            KcIcon(
                                resId = R.drawable.ic_kc_copy,
                                contentDescription = "复制回复（长按复制纯文本）",
                                tint = palette.mutedText,
                                size = 15.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantReplyMenuAndSegmentOverlays(
    menuAnchor: Offset?,
    segmentText: String?,
    segmentInitialMode: Int = 0,
    copyableText: String,
    includeQuoteQuickAction: Boolean,
    onDismissMenu: () -> Unit,
    onOpenSegment: (String, Int) -> Unit,
    onDismissSegment: () -> Unit,
    onQuoteText: ((String) -> Unit)?,
    onDirectQuote: ((String) -> Unit)?,
    onInsertToInput: ((String) -> Unit)?,
    onForkFromMessage: (() -> Unit)? = null,
    onRevertFromMessage: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    menuAnchor?.let { anchor ->
        val replyPlain = MarkdownPlainText.convert(copyableText)
        val codeBlocks = remember(copyableText) { extractAllCodeBlocks(copyableText) }
        val insertTarget = onInsertToInput ?: onQuoteText
        MessageQuickMenu(
            anchor = anchor,
            useWindowCoordinates = true,
            actions =
                buildList {
                    add(
                        QuickAction(Icons.Rounded.ContentCopy, "复制") {
                            copyPlainTextToClipboard(context, copyableText, label = "Markdown", toastMessage = "已复制 Markdown")
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.Notes, "纯文本") {
                            copyPlainTextToClipboard(context, replyPlain, toastMessage = "已复制纯文本")
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.TextFields, "选字") {
                            onOpenSegment(copyableText, 1)
                        },
                    )
                    if (includeQuoteQuickAction && onQuoteText != null) {
                        add(
                            QuickAction(Icons.Rounded.FormatQuote, "引用") {
                                onQuoteText(copyableText)
                            },
                        )
                    }
                },
            moreActions =
                buildList {
                    add(
                        QuickAction(Icons.Rounded.TextFields, "按段选") {
                            onOpenSegment(copyableText, 0)
                        },
                    )
                    if (codeBlocks.isNotEmpty()) {
                        val codeLabel = if (codeBlocks.size == 1) "代码" else "代码(${codeBlocks.size})"
                        add(
                            QuickAction(Icons.Rounded.DataObject, codeLabel) {
                                copyPlainTextToClipboard(
                                    context,
                                    joinExtractedCodeBlocks(codeBlocks),
                                    label = "Code",
                                    toastMessage = if (codeBlocks.size == 1) "已复制代码" else "已复制 ${codeBlocks.size} 段代码",
                                )
                            },
                        )
                    }
                    add(
                        QuickAction(Icons.Rounded.Forward, "转发") {
                            if (insertTarget != null) {
                                insertTarget(copyableText)
                                Toast.makeText(context, "已放入输入框", Toast.LENGTH_SHORT).show()
                            } else {
                                copyPlainTextToClipboard(context, copyableText, toastMessage = "已复制")
                            }
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.Translate, "翻译") {
                            val prompt = translationPrompt(copyableText)
                            if (insertTarget != null) {
                                insertTarget(prompt)
                                Toast.makeText(context, "翻译指令已放入输入框", Toast.LENGTH_SHORT).show()
                            } else {
                                copyPlainTextToClipboard(context, prompt, toastMessage = "翻译指令已复制")
                            }
                        },
                    )
                    add(
                        QuickAction(Icons.Rounded.Share, "分享") {
                            sharePlainText(context, "Apsis 回复", replyPlain)
                        },
                    )
                    if (onForkFromMessage != null) {
                        add(
                            QuickAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉") {
                                onForkFromMessage()
                            },
                        )
                    }
                    if (onRevertFromMessage != null) {
                        add(
                            QuickAction(Icons.Rounded.Refresh, "回退") {
                                onRevertFromMessage()
                            },
                        )
                    }
                },
            onDismiss = onDismissMenu,
        )
    }
    segmentText?.let { raw ->
        MessageSegmentSheet(
            rawMarkdown = raw,
            segments = MessageSegments.splitRich(raw),
            initialMode = segmentInitialMode,
            onDismiss = onDismissSegment,
            onCopyMarkdown = { picked ->
                copyPlainTextToClipboard(context, MessageSegments.joinMarkdown(picked), toastMessage = "已复制 ${picked.size} 段 Markdown")
                onDismissSegment()
            },
            onCopyPlain = { picked ->
                copyPlainTextToClipboard(context, MessageSegments.joinPlainText(picked), toastMessage = "纯文本已复制")
                onDismissSegment()
            },
            onQuote = (onDirectQuote ?: onQuoteText)?.let { cb ->
                { joined: String ->
                    cb(joined)
                    onDismissSegment()
                }
            },
        )
    }
}

/**
 * Long answers arrive token by token; re-parsing the whole markdown tree on each delta is
 * quadratic. Cap visual updates to ~12 per second — still smooth, a fraction of the work.
 */
@Composable
internal fun rememberThrottled(value: String, intervalMs: Long = 80L): String {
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

/**
 * Delivery state under a user bubble: a small spinner while the daemon hasn't acknowledged, and a
 * tappable "failed, tap to retry" row when it didn't go through.
 */
@Composable
private fun DeliveryStatusRow(
    status: String,
    messageId: String,
    onRetryMessage: ((String) -> Unit)?,
    palette: KeyCodePalette,
) {
    val failed = status == "failed"
    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            .then(
                if (failed && onRetryMessage != null) {
                    Modifier.clickable { onRetryMessage(messageId) }
                } else Modifier,
            ),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = "发送失败",
                tint = palette.danger,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "发送失败 · 点按重试",
                style = MaterialTheme.typography.labelSmall,
                color = palette.danger,
            )
        } else {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                strokeWidth = 1.5.dp,
                color = palette.userBubbleText.copy(alpha = 0.6f),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "发送中",
                style = MaterialTheme.typography.labelSmall,
                color = palette.userBubbleText.copy(alpha = 0.6f),
            )
        }
    }
}

private val HUB_AGY_EXCLUDE_TOOLS = setOf("update_steps", "manage_steps", "invoke_subagent")
private val AGY_EXCLUDE_TOOLS = setOf("update_steps", "manage_steps")
private val UNIFIED_PLAN_EXCLUDE_TOOLS = setOf("update_steps", "manage_steps", "todo", "write_todo", "todowrite")
private val HUB_AGY_EXCLUDE_PREDICATE: (ToolCallRecord) -> Boolean = { tc ->
    dev.keycode.app.ui.components.isHubInvokeSubagentTool(tc) ||
        dev.keycode.app.ui.components.isHubSubagentAuxTool(tc) ||
        dev.keycode.app.ui.components.isHubAgentReplyTool(tc) ||
        dev.keycode.app.ui.components.isHubSystemNoticeTool(tc)
}
private val PI_SUBAGENT_EXCLUDE_PREDICATE: (ToolCallRecord) -> Boolean = { tc ->
    dev.keycode.app.ui.components.isHubInvokeSubagentTool(tc) ||
        dev.keycode.app.ui.components.isHubSubagentAuxTool(tc)
}

@Composable
internal fun AssistantTurnItem(
    turn: ChatTimelineItem.AssistantTurn,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    chatFontSize: String = "medium",
    codeBlockWrap: Boolean = false,
    modelName: String? = null,
    driver: String = "pi",
    onRunCode: ((String, String) -> Unit)? = null,
    onOpenSubagent: ((String) -> Unit)? = null,
    /** 工具输出里的页面产物深链入口。 */
    onOpenArtifact: ((String) -> Unit)? = null,
    workspaceRoot: String? = null,
    onOpenFilePreview: ((HostFileLinkTarget) -> Unit)? = null,
    onOpenGitDiff: (() -> Unit)? = null,
    onOpenCheckpoints: (() -> Unit)? = null,
    onQuoteText: ((String) -> Unit)? = null,
    onDirectQuote: ((String) -> Unit)? = null,
    onInsertToInput: ((String) -> Unit)? = null,
    onForkFromMessage: ((messageId: String?, preview: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val revertFromMsg = LocalRequestStepRevert.current
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }

    var menuAnchor by remember(turn.id) { mutableStateOf<Offset?>(null) }
    var segmentText by remember(turn.id) { mutableStateOf<String?>(null) }
    var segmentInitialMode by remember(turn.id) { mutableIntStateOf(0) }
    val turnReplyWindowOrigin = remember { FloatArray(2) }
    val copyableAnswerText = remember(turn.finalAnswerText) {
        NextStepExtractor.stripNextStepComments(turn.finalAnswerText)
    }

    val displayAnswerText =
        if (turn.isStreamingText) {
            rememberThrottled(turn.finalAnswerText)
        } else {
            turn.finalAnswerText
        }

    val allTurnToolCalls = remember(turn.steps) {
        if (turn.steps.isEmpty()) emptyList() else turn.steps.flatMap { it.toolCalls }
    }
    val changedFiles = remember(allTurnToolCalls, workspaceRoot) {
        extractTurnChangedFiles(allTurnToolCalls, workspaceRoot)
    }

    val activeTurnPack = LocalActiveThemePack.current

    // t3code AttemptFoldTimelineRow：被中途 Steering 插话截断的前半段尝试自动折叠成一行灰字
    if (turn.isSupersededBySteer) {
        SteerSupersededAttemptRow(
            turn = turn,
            toolDisplayMode = toolDisplayMode,
            showThinking = showThinking,
            onOpenSubagent = onOpenSubagent,
            onOpenArtifact = onOpenArtifact,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 回合唯一模型品牌头（禅意手稿流隐藏头像缩进以拉满阅读幅宽）
        val isZenTurn = activeTurnPack?.layoutTokens?.useZenManuscript == true
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isZenTurn) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(palette.accent),
                )
            } else {
                LivingAiAvatarBadge(isStreaming = turn.isStreaming, size = 20.dp) {
                    dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 20.dp) {
                        ProviderBrandIcon(
                            provider = null,
                            modelId = modelName,
                            engine = driver,
                            size = 16.dp,
                        )
                    }
                }
            }
            val turnTitle = modelName?.let { formatCleanModelName(it, it) } ?: when (driver) {
                "agy" -> "Antigravity"
                "pi" -> "Pi"
                "claude" -> "Claude Code"
                "codex" -> "OpenAI Codex"
                else -> "Apsis"
            }
            Text(
                text = turnTitle,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.mutedText,
            )
            if (turn.isStreaming) {
                LivingStreamingDot(color = palette.accent)
            }
        }

        // 树状执行轨迹（思考 -> 工具调用；Pi 与 Agy Hub 统一使用内联 StepPlan / CodeAction / Subagent 渲染）
        val isHubTransport = dev.keycode.app.ui.components.LocalIsHubTransport.current
        val isHubAgy = driver == "agy" && isHubTransport
        val useHubSubagentInline = isHubAgy || driver == "pi"
        val hubPlanUi = dev.keycode.app.ui.components.LocalHubStepPlanUiState.current
        val toolExcludeNames = when {
            isHubAgy -> HUB_AGY_EXCLUDE_TOOLS
            driver == "agy" -> AGY_EXCLUDE_TOOLS
            hubPlanUi.items.isNotEmpty() -> UNIFIED_PLAN_EXCLUDE_TOOLS
            else -> emptySet()
        }
        val toolExcludePredicate = when {
            isHubAgy -> HUB_AGY_EXCLUDE_PREDICATE
            driver == "pi" -> PI_SUBAGENT_EXCLUDE_PREDICATE
            else -> null
        }
        if (turn.steps.isNotEmpty()) {
            AssistantExecutionTree(
                turn = turn,
                toolDisplayMode = toolDisplayMode,
                showThinking = showThinking,
                onOpenSubagent = onOpenSubagent,
                onOpenArtifact = onOpenArtifact,
                excludeToolNames = toolExcludeNames,
                excludeToolPredicate = toolExcludePredicate,
            )
        }
        if (useHubSubagentInline && allTurnToolCalls.isNotEmpty()) {
            dev.keycode.app.ui.components.HubSubagentWebInlineSection(
                toolCalls = allTurnToolCalls,
                isTurnStreaming = turn.isStreaming,
                onOpenSubagent = onOpenSubagent,
            )
        }
        val turnSubRootIds = remember(allTurnToolCalls, useHubSubagentInline) {
            if (useHubSubagentInline || allTurnToolCalls.isEmpty()) emptySet() else extractSubagentRootIds(allTurnToolCalls)
        }
        if (!useHubSubagentInline && turnSubRootIds.isNotEmpty() && onOpenSubagent != null) {
            SubagentTreeCard(
                rootChildIds = turnSubRootIds,
                onOpenSubagent = onOpenSubagent,
            )
        }

        if (hubPlanUi.anchorTurnId == turn.id && hubPlanUi.items.isNotEmpty()) {
            dev.keycode.app.ui.components.HubStepPlanCardSection()
        }
        // 最终回复正文（启用主题包时呈现灵动柔雾承载卡 + 陀螺仪微光描边 + 流式呼吸光晕）
        if (displayAnswerText.isNotBlank()) {
            LivingAiReplySurface(
                activePack = activeTurnPack,
                isStreaming = turn.isStreamingText,
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInWindow()
                        turnReplyWindowOrigin[0] = pos.x
                        turnReplyWindowOrigin[1] = pos.y
                    }
                    .pointerInput(turn.id) {
                        detectTapGestures(onLongPress = {
                            menuAnchor = Offset(turnReplyWindowOrigin[0] + it.x, turnReplyWindowOrigin[1] + it.y)
                        })
                    },
            ) {
                if (turn.isStreamingText) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        MarkdownView(
                            text = displayAnswerText,
                            wrapCode = codeBlockWrap,
                            fontSize = fontSize,
                            onRunCode = onRunCode,
                            isStreaming = true,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        StreamingCursor()
                    }
                } else {
                    val agyUsageReport = remember(displayAnswerText) { parseAgyUsageReport(displayAnswerText) }
                    val proposedPlan = remember(displayAnswerText, agyUsageReport) {
                        if (agyUsageReport == null) {
                            dev.keycode.app.ui.components.detectProposedPlan(displayAnswerText)
                        } else {
                            null
                        }
                    }
                    when {
                        agyUsageReport != null -> {
                            AgyUsageMessageCard(
                                report = agyUsageReport,
                                rawMarkdown = displayAnswerText,
                                wrapCode = codeBlockWrap,
                                fontSize = fontSize,
                                onRunCode = onRunCode,
                            )
                        }
                        proposedPlan != null -> {
                            dev.keycode.app.ui.components.ProposedPlanCard(
                                plan = proposedPlan,
                                wrapCode = codeBlockWrap,
                                fontSize = fontSize,
                                onRunCode = onRunCode,
                                onInsertToInput = onInsertToInput,
                            )
                        }
                        else -> {
                            MarkdownView(
                                text = displayAnswerText,
                                wrapCode = codeBlockWrap,
                                fontSize = fontSize,
                                onRunCode = onRunCode,
                            )
                        }
                    }
                }
            }
        } else if (turn.isStreaming && !turn.hasExecutionTrace) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = palette.accent)
                Text(
                    text = "正在思考并组织回复…",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        }

        // 本轮变更文件条（全引擎对齐 Agy Hub 1:1 `changed-files-card`；无法提取代码编辑元数据时降级 t3code ChangedFilesTree）
        val hubTurnCodeActions = remember(turn.steps) {
            dev.keycode.app.ui.components.extractUnifiedTurnCodeActions(turn.steps.flatMap { it.toolCalls })
        }
        if (!turn.isStreaming && hubTurnCodeActions.isNotEmpty()) {
            dev.keycode.app.ui.components.HubWebChangedFilesCard(
                actions = hubTurnCodeActions,
                isTurnStreaming = turn.isStreaming,
                onOpenDiff = dev.keycode.app.ui.components.LocalOpenHubDiff.current,
            )
        } else if (!turn.isStreaming && changedFiles.isNotEmpty() && onOpenFilePreview != null) {
            TurnChangedFilesStrip(
                files = changedFiles,
                onOpenFile = onOpenFilePreview,
                onOpenGitDiff = onOpenGitDiff,
                onOpenCheckpoints = onOpenCheckpoints,
            )
        }

        // 回合唯一聚合底栏：只在整轮完成后展示一次，避免每步重复统计与复制按钮
        if (!turn.isStreaming && (turn.aggregatedUsage != null || turn.finalAnswerText.isNotBlank())) {
            val bookmarkedIds = dev.keycode.app.ui.components.LocalBookmarkedMessageIds.current
            val toggleBookmark = dev.keycode.app.ui.components.LocalToggleMessageBookmark.current
            val bookmarkTargetId = turn.finalAnswerMessageId ?: turn.id
            AssistantReplyFooterRow(
                itemKey = turn.id,
                copyableText = copyableAnswerText,
                inputTokens = turn.aggregatedUsage?.latestInputTokens,
                cachedTokens = turn.aggregatedUsage?.latestCachedTokens,
                outputTokens = turn.aggregatedUsage?.totalOutputTokens,
                outputLabel = if ((turn.aggregatedUsage?.stepCountWithUsage ?: 0) > 1) "累计输出" else "输出",
                usageAnimDurationMs = 520,
                isBookmarked = bookmarkTargetId in bookmarkedIds,
                onToggleBookmark = toggleBookmark?.let { cb -> { cb(bookmarkTargetId) } },
                onOpenSegment = {
                    segmentInitialMode = 0
                    segmentText = copyableAnswerText
                },
                onQuoteText = onQuoteText,
                onRevert = turn.finalAnswerMessageId?.let { mid -> revertFromMsg?.let { cb -> { cb(mid, copyableAnswerText.trim().take(80)) } } },
            )
        }
    }

    AssistantReplyMenuAndSegmentOverlays(
        menuAnchor = menuAnchor,
        segmentText = segmentText,
        segmentInitialMode = segmentInitialMode,
        copyableText = copyableAnswerText,
        includeQuoteQuickAction = true,
        onDismissMenu = { menuAnchor = null },
        onOpenSegment = { raw, mode ->
            segmentInitialMode = mode
            segmentText = raw
        },
        onDismissSegment = { segmentText = null },
        onQuoteText = onQuoteText,
        onDirectQuote = onDirectQuote,
        onInsertToInput = onInsertToInput,
        onForkFromMessage = onForkFromMessage?.let { cb ->
            { cb(turn.finalAnswerMessageId, turn.finalAnswerText.trim().take(80)) }
        },
        onRevertFromMessage = turn.finalAnswerMessageId?.let { mid -> revertFromMsg?.let { cb -> { cb(mid, copyableAnswerText.trim().take(80)) } } },
    )
}


/** 把一段正文包成「让当前模型翻译」的指令，放进输入框由用户确认再发。 */
private fun translationPrompt(text: String): String {
    val body = MarkdownPlainText.convert(NextStepExtractor.stripNextStepComments(text))
    val hasCjk = body.any { it.code in 0x4E00..0x9FFF }
    val target = if (hasCjk) "英文" else "中文"
    return "把下面这段内容翻译成$target，只给译文，保留代码块与专有名词：\n\n$body"
}

@Composable
internal fun LiveStreamItem(
    text: String,
    thinking: String,
    toolCalls: List<ToolCallRecord>,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    chatFontSize: String = "medium",
    codeBlockWrap: Boolean = false,
    modelName: String? = null,
    driver: String = "pi",
    onRunCode: ((String, String) -> Unit)? = null,
    onOpenSubagent: ((String) -> Unit)? = null,
    /** 工具输出里的页面产物深链入口。 */
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }
    val streamedText = rememberThrottled(text)
    val streamedThinking = rememberThrottled(thinking)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            ProviderBrandIcon(
                provider = null,
                modelId = modelName,
                engine = driver,
                size = 19.dp,
            )
            Text(
                text = modelName?.let { formatCleanModelName(it, it) } ?: when (driver) {
                    "agy" -> "Antigravity"
                    "claude" -> "Claude Code"
                    "codex" -> "OpenAI Codex"
                    else -> "Apsis"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.secondaryText,
            )
        }

        if (showThinking && streamedThinking.isNotBlank()) {
            ThinkingCollapseBox(thinking = streamedThinking, initiallyExpanded = true, isStreaming = true)
        }
        ToolCallList(
            toolCalls,
            toolDisplayMode,
            isStreaming = true,
            onOpenSubagent = onOpenSubagent,
            onOpenArtifact = onOpenArtifact,
        )
        val liveSubRootIds = remember(toolCalls) { extractSubagentRootIds(toolCalls) }
        if (liveSubRootIds.isNotEmpty() && onOpenSubagent != null) {
            SubagentTreeCard(
                rootChildIds = liveSubRootIds,
                onOpenSubagent = onOpenSubagent,
            )
        }
        if (text.isNotBlank()) {
            Row(verticalAlignment = Alignment.Bottom) {
                MarkdownView(
                    text = streamedText,
                    wrapCode = codeBlockWrap,
                    fontSize = fontSize,
                    onRunCode = onRunCode,
                    isStreaming = true,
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
                    color = palette.mutedText,
                )
            }
        }
    }
}

@Composable
internal fun StreamingCursor() {
    val palette = LocalKeyCodePalette.current
    val active = dev.keycode.app.ui.components.LocalRunningAnimationsActive.current
    val alphaState = if (active) {
        val infiniteTransition = rememberInfiniteTransition(label = "cursor-pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.18f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cursor-alpha",
        )
    } else {
        null
    }
    Box(
        modifier = Modifier
            .padding(start = 3.dp, bottom = 4.dp)
            .size(width = 7.dp, height = 15.dp)
            .graphicsLayer {
                val a = alphaState?.value ?: 0.72f
                alpha = a
                scaleY = 0.90f + 0.10f * a
            }
            .clip(RoundedCornerShape(1.5.dp))
            .background(palette.accent),
    )
}

internal data class CompactionNotice(
    val title: String,
    val isAuto: Boolean,
    val isError: Boolean,
    val tokenDeltaLabel: String?,
    val savedPercent: Int?,
    val detailNote: String?,
)

/**
 * 被中途 Steering 插话截断的前半段尝试折叠行（对齐 t3code AttemptFoldTimelineRow）：
 * 默认收折为一行轻量灰字（含新 ic_t3_steer_cut 图标），点开可复盘完整执行轨迹。
 */
@Composable
private fun SteerSupersededAttemptRow(
    turn: ChatTimelineItem.AssistantTurn,
    toolDisplayMode: ToolDisplayMode,
    showThinking: Boolean,
    onOpenSubagent: ((String) -> Unit)? = null,
    onOpenArtifact: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    var expanded by remember(turn.id) { mutableStateOf(false) }

    val summaryLabel = remember(turn.totalToolCalls, turn.totalThinkingSteps) {
        when {
            turn.totalToolCalls > 0 -> "${turn.totalToolCalls} 次工具调用"
            turn.totalThinkingSteps > 0 -> "已思考 ${turn.totalThinkingSteps} 步"
            else -> "前置尝试"
        }
    }
    val rowShape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(palette.cardAlt.copy(alpha = if (dark) 0.34f else 0.48f))
                .border(0.65.dp, palette.separator.copy(alpha = 0.45f), rowShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "收起已截断尝试" else "展开已截断尝试",
                tint = palette.mutedText,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = if (expanded) 180f else -90f },
            )
            KcIcon(
                resId = R.drawable.ic_t3_steer_cut,
                size = 13.dp,
                tint = palette.mutedText.copy(alpha = 0.88f),
            )
            Text(
                text = summaryLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.foreground.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "· 已插话转向",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = palette.mutedText,
                maxLines = 1,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = tween(160)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(130)) + fadeOut(tween(100)),
        ) {
            AssistantExecutionTree(
                turn = turn,
                toolDisplayMode = toolDisplayMode,
                showThinking = showThinking,
                onOpenSubagent = onOpenSubagent,
                onOpenArtifact = onOpenArtifact,
            )
        }
    }
}

private val COMPACTION_TOKEN_ARROW_REGEX = Regex(
    """([0-9][0-9,]*(?:\.[0-9]+)?\s*[kKmM]?)\s*(?:→|->)\s*([0-9][0-9,]*(?:\.[0-9]+)?\s*[kKmM]?)\s*(?:tokens?)?""",
    RegexOption.IGNORE_CASE,
)
private val COMPACTION_TOKEN_SINGLE_REGEX = Regex(
    """(压缩前|压缩后)\s*([0-9][0-9,]*(?:\.[0-9]+)?\s*[kKmM]?)\s*(?:tokens?)?""",
    RegexOption.IGNORE_CASE,
)

private fun parseCompactionTokenCount(raw: String): Int? {
    val clean = raw.replace(",", "").trim()
    if (clean.isEmpty()) return null
    val suffix = clean.lastOrNull()?.lowercaseChar()
    return when (suffix) {
        'k' -> clean.dropLast(1).trim().toDoubleOrNull()?.let { (it * 1_000.0).toInt() }
        'm' -> clean.dropLast(1).trim().toDoubleOrNull()?.let { (it * 1_000_000.0).toInt() }
        else -> clean.toDoubleOrNull()?.toInt()
    }
}

internal fun parseCompactionSystemNotice(rawText: String): CompactionNotice? {
    val text = rawText.trim()
    if (text.isEmpty()) return null
    val isCompaction =
        text.contains("上下文已自动压缩") ||
            text.contains("上下文已压缩") ||
            text.contains("自动压缩失败") ||
            text.startsWith("Context compacted", ignoreCase = true)
    if (!isCompaction) return null

    val isError = text.contains("失败")
    val isAuto = text.contains("自动压缩")
    val title = when {
        isError -> "上下文自动压缩失败"
        isAuto -> "上下文已自动压缩"
        else -> "上下文已压缩"
    }

    val arrowMatch = COMPACTION_TOKEN_ARROW_REGEX.find(text)
    var tokenDeltaLabel: String? = null
    var savedPercent: Int? = null
    if (arrowMatch != null) {
        val before = parseCompactionTokenCount(arrowMatch.groupValues[1])
        val after = parseCompactionTokenCount(arrowMatch.groupValues[2])
        if (before != null && after != null && before > 0) {
            tokenDeltaLabel = "${dev.keycode.app.ui.components.formatTelemetryTokens(before)} → ${dev.keycode.app.ui.components.formatTelemetryTokens(after)}"
            if (after < before) {
                savedPercent = (((before - after).toDouble() / before.toDouble()) * 100.0).toInt().coerceIn(1, 99)
            }
        }
    } else {
        val singleMatch = COMPACTION_TOKEN_SINGLE_REGEX.find(text)
        if (singleMatch != null) {
            val prefix = singleMatch.groupValues[1]
            val count = parseCompactionTokenCount(singleMatch.groupValues[2])
            if (count != null && count > 0) {
                tokenDeltaLabel = "$prefix ${dev.keycode.app.ui.components.formatTelemetryTokens(count)}"
            }
        }
    }

    val colonNote = text.substringAfter('：', "").trim().ifBlank {
        text.substringAfter(": ", "").trim()
    }
    val parenNote = Regex("""[（(]([^）)]+)[）)]""").find(text)?.groupValues?.getOrNull(1)?.trim()
        ?.takeIf {
            !COMPACTION_TOKEN_ARROW_REGEX.containsMatchIn(it) &&
                !COMPACTION_TOKEN_SINGLE_REGEX.containsMatchIn(it)
        }
    val detailNote = colonNote.ifBlank { parenNote.orEmpty() }.takeIf { it.isNotBlank() }

    return CompactionNotice(
        title = title,
        isAuto = isAuto,
        isError = isError,
        tokenDeltaLabel = tokenDeltaLabel,
        savedPercent = savedPercent,
        detailNote = detailNote,
    )
}

@Composable
internal fun LiveCompactionTimelineRow(
    contextStats: dev.keycode.app.data.ContextStats?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    val lineColor = palette.separator.copy(alpha = if (isDark) 0.50f else 0.65f)
    val animationsActive = dev.keycode.app.ui.components.LocalRunningAnimationsActive.current
    val shimmerPhaseState = if (animationsActive) {
        val shimmerInf = rememberInfiniteTransition(label = "live-compaction-shimmer")
        shimmerInf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "live-compaction-phase",
        )
    } else {
        null
    }
    val usageSuffix = remember(contextStats) {
        if (contextStats != null && contextStats.contextTokens > 0 && contextStats.contextWindow > 0) {
            " · ${dev.keycode.app.ui.components.formatTelemetryTokens(contextStats.contextTokens)} / ${dev.keycode.app.ui.components.formatTelemetryTokens(contextStats.contextWindow)}"
        } else {
            ""
        }
    }
    val shimmerHighlightColor = palette.foreground.copy(alpha = 0.88f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.6.dp)
                .background(lineColor),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            KcIcon(
                resId = R.drawable.ic_t3_compact,
                size = 12.5.dp,
                tint = palette.mutedText.copy(alpha = 0.85f),
            )
            Text(
                text = "正在压缩上下文…$usageSuffix",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (shimmerPhaseState != null) {
                    Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithCache {
                            val bandW = (size.width * 0.44f).coerceAtLeast(36.dp.toPx())
                            val bandBrush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, shimmerHighlightColor, Color.Transparent),
                                startX = 0f,
                                endX = bandW,
                            )
                            onDrawWithContent {
                                drawContent()
                                val x = -bandW + shimmerPhaseState.value * (size.width + bandW)
                                clipRect {
                                    withTransform({ translate(left = x) }) {
                                        drawRect(
                                            brush = bandBrush,
                                            size = Size(bandW, size.height),
                                            blendMode = BlendMode.SrcAtop,
                                        )
                                    }
                                }
                            }
                        }
                } else {
                    Modifier
                },
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.6.dp)
                .background(lineColor),
        )
    }
}

@Composable
private fun CompactionSystemDivider(
    notice: CompactionNotice,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    var expanded by remember(notice) { mutableStateOf(false) }
    val lineColor = if (notice.isError) {
        palette.danger.copy(alpha = 0.30f)
    } else {
        palette.separator.copy(alpha = if (isDark) 0.50f else 0.65f)
    }
    val textColor = if (notice.isError) palette.danger else palette.mutedText
    val hasDetail = !notice.detailNote.isNullOrBlank()
    val hasExpandableDetail = hasDetail && !notice.isError && (notice.detailNote?.length ?: 0) >= 16

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (hasExpandableDetail) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(0.6.dp)
                    .background(lineColor),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (notice.isError) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = textColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp),
                    )
                } else {
                    KcIcon(
                        resId = R.drawable.ic_t3_compact,
                        size = 12.5.dp,
                        tint = textColor.copy(alpha = 0.85f),
                    )
                }
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
                if (!notice.tokenDeltaLabel.isNullOrBlank()) {
                    val deltaText = if (notice.savedPercent != null) {
                        "${notice.tokenDeltaLabel} (-${notice.savedPercent}%)"
                    } else {
                        notice.tokenDeltaLabel
                    }
                    Text(
                        text = deltaText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = textColor.copy(alpha = 0.82f),
                        maxLines = 1,
                    )
                }
                if (notice.isError && hasDetail) {
                    Text(
                        text = "· ${notice.detailNote}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = textColor.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasExpandableDetail) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起摘要" else "展开摘要",
                        tint = palette.mutedText.copy(alpha = 0.70f),
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(0.6.dp)
                    .background(lineColor),
            )
        }

        AnimatedVisibility(
            visible = expanded && hasExpandableDetail,
            enter = expandVertically(animationSpec = tween(160)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(130)) + fadeOut(tween(100)),
        ) {
            Text(
                text = notice.detailNote.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                ),
                color = palette.mutedText.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun SystemNoticeDivider(
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.6.dp)
                .background(palette.separator.copy(alpha = if (isDark) 0.48f else 0.62f)),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = palette.mutedText,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.6.dp)
                .background(palette.separator.copy(alpha = if (isDark) 0.48f else 0.62f)),
        )
    }
}

internal fun fmtTokenNum(num: Number): String {
    val n = num.toLong()
    return when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1000.0)
        else -> n.toString()
    }
}

/** 取消息里第一段围栏代码，用于「复制代码块」。 */
internal fun firstCodeBlock(markdown: String): String? =
    extractAllCodeBlocks(markdown).firstOrNull()?.code
