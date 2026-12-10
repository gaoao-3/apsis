package dev.keycode.app.ui.screens

import android.widget.Toast
import android.app.Activity
import android.view.WindowManager
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.ChatScrollingBus
import dev.keycode.app.ui.components.ConversationScrollbar
import dev.keycode.app.ui.components.isConversationAtBottom
import dev.keycode.app.ui.components.scrollToConversationBottom
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.ui.components.liquidGlass
import androidx.compose.ui.graphics.Color
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.hakimiCelBubble
import dev.keycode.app.ui.components.HakimiPrismaticStreamingCursor
import dev.keycode.app.ui.components.HakimiStarlightThinkingBar
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.springPress
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.PiBrandBadge
import dev.keycode.app.ui.components.NextStepExtractor
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.formatCleanModelName
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import dev.keycode.app.ui.components.AttachmentMediaKind
import dev.keycode.app.ui.components.AttachmentPreviewSheet
import dev.keycode.app.ui.components.attachmentMediaBadgeLabel
import dev.keycode.app.ui.components.attachmentMediaIcon
import dev.keycode.app.ui.components.classifyAttachmentMedia
import dev.keycode.app.ui.components.MessageActionSheet
import dev.keycode.app.ui.components.formatBytes
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.skeuoRaisedPlate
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
import dev.keycode.app.ui.components.ContextDetailsSheet
import dev.keycode.app.ui.components.HostFileLinkTarget
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.ThreeTierComposer
import dev.keycode.app.ui.components.TodoListCard
import dev.keycode.app.ui.components.TurnChangedFilesStrip
import dev.keycode.app.ui.components.extractTurnChangedFiles
import dev.keycode.app.ui.components.KeyCodeHeader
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
            enter = fadeIn(MotionTokens.FadeTween) +
                scaleIn(initialScale = 0.78f, animationSpec = MotionTokens.SnappyOrbSpring) +
                slideInVertically(initialOffsetY = { it / 2 }, animationSpec = MotionTokens.PlacementSpring),
            exit = fadeOut(MotionTokens.ExitFadeTween) +
                scaleOut(targetScale = 0.80f, animationSpec = tween(130)) +
                slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(140)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 12.dp),
        ) {
            val dark = palette.canvas.luminance() < 0.18f
            Box(
                modifier = Modifier
                    .size(40.dp)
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
    /** 点击用户消息附件时的统一预览回调（由 ChatScreen 承载下载与缓存）。 */
    onPreviewAttachment: ((AttachmentRef) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }
    // 气泡自适应：内容短就收紧，长到上限再换行（上限＝屏宽 86%，最多 520dp）。
    val bubbleMaxWidth = minOf((LocalConfiguration.current.screenWidthDp * 0.86f).dp, 520.dp)

    when (message.role) {
        "user" -> {
            var showActions by remember { mutableStateOf(false) }
            var previewAttachment by remember { mutableStateOf<AttachmentRef?>(null) }
            val bubbleStyle = LocalUiMaterialStyle.current
            val isRetroBubble = bubbleStyle == UiMaterialStyle.RETRO_LCD
            val isSkeuoBubble = bubbleStyle == UiMaterialStyle.SKEUOMORPHIC
            val isHakimiBubble = bubbleStyle == UiMaterialStyle.ANIME_HAKIMI
            val darkBubble = palette.canvas.luminance() < 0.18f
            val retroBubble = retroLcdTokens(darkBubble)
            val hakimiBubble = hakimiTokens(darkBubble)
            val activeBubblePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
            val defaultBubbleShape = when {
                isRetroBubble -> RoundedCornerShape(6.dp)
                isSkeuoBubble -> RoundedCornerShape(16.dp)
                isHakimiBubble -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
                else -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
            }
            val resolvedBubbleShape = if (isRetroBubble || isSkeuoBubble || isHakimiBubble) {
                defaultBubbleShape
            } else {
                dev.keycode.app.ui.components.resolveThemePackUserBubbleShape(activeBubblePack, defaultBubbleShape)
            }
            val bubbleAlpha = activeBubblePack?.effectiveCardAlpha ?: 1f
            val bubbleBorderColor = activeBubblePack?.pack?.manifest?.bubble?.borderArgb?.let(::Color)
            val isAtelierBubble = activeBubblePack?.effectiveLayout == dev.keycode.app.ui.theme.ThemePackLayoutArchetype.ATELIER_RAIL
            Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Surface(
                    color = if (isRetroBubble || isSkeuoBubble || isHakimiBubble) Color.Transparent else palette.userBubble.copy(alpha = bubbleAlpha),
                    shape = resolvedBubbleShape,
                    border = if (!isRetroBubble && !isSkeuoBubble && !isHakimiBubble && (bubbleBorderColor != null || isAtelierBubble)) {
                        BorderStroke(
                            width = if (isAtelierBubble) 1.25.dp else 0.8.dp,
                            color = (bubbleBorderColor ?: palette.accent).copy(alpha = if (isAtelierBubble) 0.55f else 0.36f),
                        )
                    } else {
                        null
                    },
                    modifier = Modifier
                        .widthIn(max = bubbleMaxWidth)
                        .then(
                            when {
                                isRetroBubble -> Modifier.retroHardBox(
                                    cornerRadius = 6.dp,
                                    backgroundColor = palette.userBubble,
                                    borderColor = retroBubble.border,
                                    shadowColor = retroBubble.hardShadow,
                                    borderWidth = 1.75.dp,
                                    shadowOffsetX = 2.5.dp,
                                    shadowOffsetY = 2.5.dp,
                                    topBevelColor = retroBubble.topBevel,
                                )
                                isSkeuoBubble -> Modifier.skeuoRaisedPlate(
                                    cornerRadius = 16.dp,
                                    dark = darkBubble,
                                    surfaceTop = androidx.compose.ui.graphics.lerp(
                                        palette.userBubble,
                                        Color.White,
                                        if (darkBubble) 0.06f else 0.42f,
                                    ),
                                    surfaceBottom = palette.userBubble,
                                    shadowDepth = 2.5.dp,
                                )
                                isHakimiBubble -> Modifier.hakimiCelBubble(dark = darkBubble)
                                else -> Modifier
                            },
                        )
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { showActions = true },
                        ),
                ) {
                    Box {
                        if (!isRetroBubble && !isSkeuoBubble && !isHakimiBubble) {
                            dev.keycode.app.ui.components.ThemePackUserBubbleBackgroundLayer(
                                shape = resolvedBubbleShape,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    Column(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (message.attachments.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (attachment in message.attachments) {
                                    val kind = classifyAttachmentMedia(attachment)
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                if (onPreviewAttachment != null) {
                                                    onPreviewAttachment(attachment)
                                                } else {
                                                    previewAttachment = attachment
                                                }
                                            }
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
                        if (message.status != null) {
                            DeliveryStatusRow(message.status, message.id, onRetryMessage, palette)
                        }
                    }
                    }
                }
            }
            if (showActions) {
                MessageActionSheet(
                    subtitle = "你说的话",
                    onCopyText = {
                        clipboard.setText(AnnotatedString(message.text))
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { showActions = false },
                )
            }
            previewAttachment?.let { attachment ->
                AttachmentPreviewSheet(
                    attachment = attachment,
                    onDismiss = { previewAttachment = null },
                )
            }
        }

        "system" -> {
            Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
            var showActions by remember { mutableStateOf(false) }
            var selectableText by remember { mutableStateOf(false) }
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { if (selectableText) selectableText = false },
                        onLongClick = { showActions = true },
                    ),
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
                )

                if (message.text.isNotBlank()) {
                    MarkdownView(
                        text = message.text,
                        wrapCode = codeBlockWrap,
                        fontSize = fontSize,
                        onRunCode = onRunCode,
                        selectable = selectableText,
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
                        val animInput by animateIntAsState(
                            u.inputTokens,
                            animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
                            label = "usage-input",
                        )
                        val animCached by animateIntAsState(
                            u.cachedTokens,
                            animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
                            label = "usage-cached",
                        )
                        val animOutput by animateIntAsState(
                            u.outputTokens,
                            animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
                            label = "usage-output",
                        )
                        val denom = u.inputTokens + u.cachedTokens
                        val hitRate = if (denom > 0) (animCached * 100.0 / denom) else 0.0
                        Text(
                            text = String.format(
                                Locale.US,
                                "输入 %s · 缓存 %s (%.0f%%) · 输出 %s",
                                fmtTokenNum(animInput),
                                fmtTokenNum(animCached),
                                hitRate,
                                fmtTokenNum(animOutput),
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
            if (showActions) {
                MessageActionSheet(
                    subtitle = "助手回复",
                    selecting = selectableText,
                    onCopyText = {
                        clipboard.setText(AnnotatedString(message.text))
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    },
                    onSelectText = {
                        selectableText = !selectableText
                        Toast.makeText(
                            context,
                            if (selectableText) {
                                "已开启文本选择：长按文字选段，点一下消息退出"
                            } else {
                                "已关闭文本选择"
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                    },
                    onCopyCode = firstCodeBlock(message.text)?.let { code ->
                        {
                            clipboard.setText(AnnotatedString(code))
                            Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismiss = { showActions = false },
                )
            }
        }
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
    workspaceRoot: String? = null,
    onOpenFilePreview: ((HostFileLinkTarget) -> Unit)? = null,
    onOpenGitDiff: (() -> Unit)? = null,
    onOpenCheckpoints: (() -> Unit)? = null,
    onQuoteText: ((String) -> Unit)? = null,
    onForkFromMessage: ((messageId: String?, preview: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val fontSize = when (chatFontSize) {
        "small" -> 13.5.sp
        "large" -> 17.sp
        else -> 15.sp
    }

    var showActions by remember(turn.id) { mutableStateOf(false) }
    var selectableText by remember(turn.id) { mutableStateOf(false) }

    val displayAnswerText =
        if (turn.isStreamingText) {
            rememberThrottled(turn.finalAnswerText)
        } else {
            turn.finalAnswerText
        }

    val changedFiles = remember(turn.steps, workspaceRoot) {
        extractTurnChangedFiles(turn.steps.flatMap { it.toolCalls }, workspaceRoot)
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selectableText) selectableText = false },
                    onLongClick = { if (turn.finalAnswerText.isNotBlank()) showActions = true },
                ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 回合唯一模型品牌头（不再每个工具步骤重复）
        val isHakimiTurn = LocalUiMaterialStyle.current == UiMaterialStyle.ANIME_HAKIMI
        val darkTurn = palette.canvas.luminance() < 0.18f
        val hakimiTurn = hakimiTokens(darkTurn)
        val turnAvatarMood = dev.keycode.app.ui.components.resolveHakimiTurnMood(
            isStreaming = turn.isStreaming,
            failedToolCount = turn.failedToolCount,
            answerText = turn.finalAnswerText,
        )
        val isHissingTurn = turnAvatarMood == dev.keycode.app.ui.components.HakimiAvatarMood.HISSING
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            dev.keycode.app.ui.components.ThemePackAvatarOrFallback(size = 24.dp) {
                if (isHakimiTurn) {
                    dev.keycode.app.ui.components.HakimiGeminiAvatar(
                        size = 24.dp,
                        dark = darkTurn,
                        animated = turn.isStreaming,
                        mood = turnAvatarMood,
                    )
                } else {
                    ProviderBrandIcon(
                        provider = null,
                        modelId = modelName,
                        engine = driver,
                        size = 19.dp,
                    )
                }
            }
            val turnTitle = modelName?.let { formatCleanModelName(it, it) } ?: when (driver) {
                "agy" -> "Antigravity"
                "claude" -> "Claude Code"
                "codex" -> "OpenAI Codex"
                else -> "Apsis"
            }
            if (isHakimiTurn) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isHissingTurn) palette.dangerSoft else palette.accentSoft)
                        .border(
                            width = 1.25.dp,
                            color = if (isHissingTurn) hakimiTurn.eyeLeftRuby else hakimiTurn.inkOutline,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (isHissingTurn) "$turnTitle · 哈气 >_<" else turnTitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (isHissingTurn) palette.onDangerSoft else palette.onAccentSoft,
                    )
                    KcIcon(
                        resId = R.drawable.ic_hk_spark,
                        contentDescription = null,
                        tint = if (isHissingTurn) hakimiTurn.eyeLeftRuby else hakimiTurn.goldTrim,
                        size = 12.dp,
                    )
                }
            } else {
                Text(
                    text = turnTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.secondaryText,
                )
            }
            if (turn.isStreaming) {
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isHakimiTurn) hakimiTurn.eyeLeftRuby else palette.accent),
                )
            }
        }

        // 树状执行轨迹（思考 -> 工具调用 -> 参数与输出叶子）
        if (turn.hasExecutionTrace) {
            AssistantExecutionTree(
                turn = turn,
                toolDisplayMode = toolDisplayMode,
                showThinking = showThinking,
                onOpenSubagent = onOpenSubagent,
            )
        }

        // 最终回复正文
        if (displayAnswerText.isNotBlank()) {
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
                MarkdownView(
                    text = displayAnswerText,
                    wrapCode = codeBlockWrap,
                    fontSize = fontSize,
                    onRunCode = onRunCode,
                    selectable = selectableText,
                )
            }
        } else if (turn.isStreaming && !turn.hasExecutionTrace) {
            if (isHakimiTurn) {
                HakimiStarlightThinkingBar(
                    dark = darkTurn,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            } else {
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
        }

        // 本轮变更文件条（参考 t3code ChangedFilesTree）：仅在整轮完成后展示
        if (!turn.isStreaming && changedFiles.isNotEmpty() && onOpenFilePreview != null) {
            TurnChangedFilesStrip(
                files = changedFiles,
                onOpenFile = onOpenFilePreview,
                onOpenGitDiff = onOpenGitDiff,
                onOpenCheckpoints = onOpenCheckpoints,
            )
        }

        // 回合唯一聚合底栏：只在整轮完成后展示一次，避免每步重复统计与复制按钮
        if (!turn.isStreaming && (turn.aggregatedUsage != null || turn.finalAnswerText.isNotBlank())) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                turn.aggregatedUsage?.let { u ->
                    val animInput by animateIntAsState(
                        u.latestInputTokens,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                        label = "turn-usage-input",
                    )
                    val animCached by animateIntAsState(
                        u.latestCachedTokens,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                        label = "turn-usage-cached",
                    )
                    val animOutput by animateIntAsState(
                        u.totalOutputTokens,
                        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                        label = "turn-usage-output",
                    )
                    val denom = u.latestInputTokens + u.latestCachedTokens
                    val hitRate = if (denom > 0) (animCached * 100.0 / denom) else 0.0
                    val outputLabel = if (u.stepCountWithUsage > 1) "累计输出" else "输出"
                    Text(
                        text =
                            String.format(
                                Locale.US,
                                "输入 %s · 缓存 %s (%.0f%%) · %s %s",
                                fmtTokenNum(animInput),
                                fmtTokenNum(animCached),
                                hitRate,
                                outputLabel,
                                fmtTokenNum(animOutput),
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                } ?: Spacer(Modifier.width(1.dp))

                if (turn.finalAnswerText.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (onQuoteText != null) {
                            IconButton(
                                onClick = { onQuoteText(turn.finalAnswerText) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FormatQuote,
                                    contentDescription = "引用追问",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(NextStepExtractor.stripNextStepComments(turn.finalAnswerText)))
                                Toast.makeText(context, "回复已复制", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_copy,
                                contentDescription = "复制回复",
                                tint = palette.mutedText,
                                size = 15.dp,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showActions && turn.finalAnswerText.isNotBlank()) {
        MessageActionSheet(
            subtitle = "助手回复",
            selecting = selectableText,
            onCopyText = {
                clipboard.setText(AnnotatedString(NextStepExtractor.stripNextStepComments(turn.finalAnswerText)))
                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            },
            onSelectText = {
                selectableText = !selectableText
                Toast.makeText(
                    context,
                    if (selectableText) {
                        "已开启文本选择：长按文字选段，点一下消息退出"
                    } else {
                        "已关闭文本选择"
                    },
                    Toast.LENGTH_LONG,
                ).show()
            },
            onCopyCode = firstCodeBlock(turn.finalAnswerText)?.let { code ->
                {
                    clipboard.setText(AnnotatedString(code))
                    Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                }
            },
            onQuoteText = onQuoteText?.let { cb ->
                { cb(turn.finalAnswerText) }
            },
            onForkFromHere = onForkFromMessage?.let { cb ->
                { cb(turn.finalAnswerMessageId, turn.finalAnswerText.trim().take(80)) }
            },
            onDismiss = { showActions = false },
        )
    }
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
        )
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
            if (LocalUiMaterialStyle.current == UiMaterialStyle.ANIME_HAKIMI) {
                HakimiStarlightThinkingBar(
                    dark = palette.canvas.luminance() < 0.18f,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            } else {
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
}

@Composable
internal fun StreamingCursor() {
    val palette = LocalKeyCodePalette.current
    if (LocalUiMaterialStyle.current == UiMaterialStyle.ANIME_HAKIMI) {
        HakimiPrismaticStreamingCursor(dark = palette.canvas.luminance() < 0.18f)
        return
    }
    val infiniteTransition = rememberInfiniteTransition(label = "cursor-pulse")
    val alphaState = infiniteTransition.animateFloat(
        initialValue = 0.18f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "cursor-alpha",
    )
    Box(
        modifier = Modifier
            .padding(start = 3.dp, bottom = 4.dp)
            .size(width = 7.dp, height = 15.dp)
            .graphicsLayer {
                val a = alphaState.value
                alpha = a
                scaleY = 0.90f + 0.10f * a
            }
            .clip(RoundedCornerShape(1.5.dp))
            .background(palette.accent),
    )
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
internal fun firstCodeBlock(markdown: String): String? {
    val start = markdown.indexOf("```")
    if (start < 0) return null
    val afterFence = markdown.indexOf('\n', start)
    if (afterFence < 0) return null
    val end = markdown.indexOf("\n```", afterFence)
    if (end < 0) return null
    return markdown.substring(afterFence + 1, end).trimEnd()
}
