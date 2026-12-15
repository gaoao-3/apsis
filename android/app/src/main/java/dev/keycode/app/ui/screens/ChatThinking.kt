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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keycode.app.ui.components.KcIcon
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
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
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

internal data class ThinkingPhase(
    val title: String,
    val content: String,
)

internal fun parseThinkingPhases(thinking: String): List<ThinkingPhase> {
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

internal fun extractLiveThoughtLine(markdown: String): String {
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
internal fun ThinkingCollapseBox(
    thinking: String,
    initiallyExpanded: Boolean,
    isStreaming: Boolean = false,
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    var fullExpand by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val palette = LocalKeyCodePalette.current
    val motionScheduler = LocalMotionScheduler.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "thinking-chevron-rotation",
    )

    val phases = remember(thinking) { parseThinkingPhases(thinking) }
    val previewLine = remember(thinking) { extractLiveThoughtLine(thinking) }
    val charCount = thinking.length
    val countLabel = if (charCount >= 1000) String.format(Locale.US, "%.1fk", charCount / 1000.0) else "$charCount"
    val headerTitle = when {
        isStreaming -> if (phases.size > 1) "正在思考… (阶段 ${phases.size})" else "正在思考…"
        phases.size > 1 -> "已思考 · ${phases.size} 步 · $countLabel 字"
        else -> "已思考 · $countLabel 字"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 260_000_000L)
                    expanded = !expanded
                }
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                TreeSemanticIconBadge(
                    spec = TreeIcons.Thinking,
                    size = 21.dp,
                    iconSize = 13.dp,
                    isRunning = isStreaming,
                )
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (isStreaming) palette.accent else palette.secondaryText,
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

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起思考" else "展开思考",
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = chevronRotationState.value },
                tint = palette.mutedText,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            val railColor = palette.accent.copy(alpha = 0.36f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, top = 4.dp, bottom = 6.dp)
                    .drawBehind {
                        drawRoundRect(
                            color = railColor,
                            topLeft = Offset(0f, 2.dp.toPx()),
                            size = Size(2.dp.toPx(), (size.height - 4.dp.toPx()).coerceAtLeast(8.dp.toPx())),
                            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                        )
                    }
                    .padding(start = 12.dp)
                    .heightIn(max = if (fullExpand) 800.dp else 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (charCount > 350) {
                                Text(
                                    text = if (fullExpand) "收拢高度" else "完整展开",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent,
                                    modifier = Modifier.clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        fullExpand = !fullExpand
                                    },
                                )
                            }
                            Text(
                                text = "复制",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.mutedText,
                                modifier = Modifier.clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    clipboard.setText(AnnotatedString(thinking))
                                    Toast.makeText(context, "思考过程已复制", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }

                    if (phases.size <= 1) {
                        Text(
                            text = thinking,
                            style = MaterialTheme.typography.bodySmall.copy(
                                lineHeight = 19.sp,
                            ),
                            color = palette.secondaryText,
                        )
                    } else {
                        phases.forEachIndexed { idx, phase ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "${idx + 1}. ${phase.title}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = phase.content,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = palette.secondaryText,
                                )
                            }
                        }
                    }
                }
        }
    }
}
