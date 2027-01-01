package dev.keycode.app.ui.screens

import android.widget.Toast
import android.app.Activity
import android.view.WindowManager
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.ChatScrollingBus
import dev.keycode.app.ui.components.ConversationScrollbar
import dev.keycode.app.ui.components.isConversationAtBottom
import dev.keycode.app.ui.components.scrollToConversationBottom
import dev.keycode.app.ui.components.toolDisplayName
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
import androidx.compose.ui.platform.LocalUriHandler
import dev.keycode.app.ui.components.extractSwarmBoardUri
import dev.keycode.app.ui.components.isSwarmToolCall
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.springPress
import androidx.compose.ui.graphics.luminance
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

@Composable
internal fun ToolCallList(
    toolCalls: List<ToolCallRecord>,
    mode: ToolDisplayMode,
    isStreaming: Boolean = false,
    /** 子代理任务项的「完整对话」入口；null 表示不提供（例如 pi 会话）。 */
    onOpenSubagent: ((String) -> Unit)? = null,
    /** 工具输出里出现 apsis://artifact/<id> 时的「打开产物」入口；null 表示不提供。 */
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    if (toolCalls.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    val hasRunning = toolCalls.any { it.status == "running" }
    val hasError = toolCalls.any { it.status == "error" }
    val allCompleted = toolCalls.all { it.status == "completed" }

    if (mode == ToolDisplayMode.ZEN && !hasError && !hasRunning) return

    // 默认不展开工具调用，保持主对话简洁
    var groupExpanded by remember(toolCalls.firstOrNull()?.toolCallId, mode) {
        mutableStateOf(false)
    }

    val chevronRotationState = animateFloatAsState(
        targetValue = if (groupExpanded) 180f else 0f,
        animationSpec = MotionTokens.AnimePopSpring,
        label = "tools-chevron",
    )

    val totalDuration = toolCalls.mapNotNull { it.durationMs }.sum()
    val syntheticStep = remember(toolCalls) {
        listOf(
            ExecutionStepNode(
                id = toolCalls.firstOrNull()?.toolCallId ?: "flat-step",
                stepIndex = 0,
                thinking = null,
                commentaryText = null,
                toolCalls = toolCalls,
                isLive = isStreaming || hasRunning,
            ),
        )
    }
    val semanticSummary = remember(syntheticStep, hasRunning, hasError) {
        buildSemanticActivitySummary(
            steps = syntheticStep,
            thinkingCount = 0,
            failedCount = toolCalls.count { it.status == "error" },
            isActive = hasRunning,
            activeTool = toolCalls.lastOrNull { it.status == "running" },
        )
    }
    val changedFiles = remember(syntheticStep, hasRunning) {
        if (hasRunning) emptyList() else extractChangedFilesFromSteps(syntheticStep)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    groupExpanded = !groupExpanded
                }
                .padding(horizontal = 2.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    hasRunning -> WorkingDotGrid(
                        color = palette.mutedText,
                        dotSize = 2.4.dp,
                        gap = 1.6.dp,
                    )
                    hasError -> Icon(Icons.Rounded.Error, contentDescription = null, tint = palette.danger, modifier = Modifier.size(14.5.dp))
                    else -> KcIcon(
                        resId = resolveToolIconRes(toolCalls.first()),
                        size = 15.dp,
                        tint = palette.mutedText,
                    )
                }
            }

            Text(
                text = semanticSummary,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = if (hasError) palette.danger else palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (totalDuration > 0L) {
                Text(
                    text = formatTreeDuration(totalDuration),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText.copy(alpha = 0.72f),
                )
            }

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (groupExpanded) "收起工具调用" else "展开工具调用",
                tint = palette.mutedText.copy(alpha = 0.65f),
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = chevronRotationState.value },
            )
        }

        AnimatedVisibility(
            visible = groupExpanded,
            enter = expandVertically(animationSpec = tween(170, easing = FastOutSlowInEasing)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(140, easing = FastOutSlowInEasing)) + fadeOut(tween(100)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                for (tc in toolCalls) {
                    SingleToolItem(tc, onOpenSubagent, onOpenArtifact)
                }
            }
        }
    }
}

@Composable
internal fun SingleToolItem(
    tc: ToolCallRecord,
    onOpenSubagent: ((String) -> Unit)? = null,
    onOpenArtifact: ((String) -> Unit)? = null,
) {
    // 反向工具通道（keycode_create_artifact / keycode_update_artifact）会在输出里返回深链
    val artifactId = remember(tc.resultText) { extractArtifactId(tc.resultText) }
    val swarmBoardUri = remember(tc.resultText) { extractSwarmBoardUri(tc.resultText) }
    val isSwarmCall = remember(tc.toolName, tc.taskKind) { isSwarmToolCall(tc) }
    var expanded by remember(tc.toolCallId) { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    val toolIconRes = resolveToolIconRes(tc)
    val toolIconSpec = resolveToolIconSpec(tc)
    val toolTitle = resolveToolTitle(tc)
    val compactArgs = remember(tc.toolName, tc.taskKind, tc.taskAction, tc.argsJson, tc.argsSummary) {
        shortenToolTargetPath(formatCompactArgsSummary(tc))
    }
    val actionLabel = resolveTaskActionLabel(tc.taskAction)
    val chevronRotState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "single-tool-chevron",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                expanded = !expanded
            }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TreeSemanticIconBadge(
                spec = toolIconSpec,
                size = 22.dp,
                iconSize = 15.dp,
                isError = tc.status == "error",
                isRunning = tc.status == "running",
            )
            Text(
                text = toolTitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = if (tc.status == "error") palette.danger else palette.secondaryText,
            )
            if (compactArgs.isNotBlank()) {
                Text(
                    text = compactArgs,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (tc.bypassedSandbox) {
                Text(
                    text = "宿主机",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = palette.warning,
                )
            }
            if (tc.durationMs != null) {
                Text(
                    text = formatTreeDuration(tc.durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText.copy(alpha = 0.72f),
                )
            }
        }

        if (tc.taskKind != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actionLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                    )
                }
                tc.taskId?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (tc.taskKind == "subagent" && !tc.taskId.isNullOrBlank() && onOpenSubagent != null) {
                    val childId = tc.taskId
                    Text(
                        text = "查看完整对话 ›",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier = Modifier.clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenSubagent(childId)
                        },
                    )
                }
            }
        }

        if (swarmBoardUri != null || (isSwarmCall && tc.toolName.equals("swarm", ignoreCase = true))) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "打开蜂群看板 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.accent.copy(alpha = 0.12f))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            runCatching { uriHandler.openUri(swarmBoardUri ?: "sidecar://swarm") }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(tween(MotionTokens.FadeDurationMs)),
            exit = shrinkVertically(animationSpec = tween(MotionTokens.ExitDurationMs, easing = FastOutSlowInEasing)) + fadeOut(tween(MotionTokens.ExitDurationMs)),
        ) {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tc.bypassedSandbox) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "这条命令绕过了 agy 终端沙盒，直接在宿主机执行。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.warning,
                        )
                    }
                }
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
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                            color = palette.secondaryText,
                        )
                    }
                }
                if (artifactId != null && onOpenArtifact != null) {
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.12f))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenArtifact(artifactId)
                                }.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "打开页面产物",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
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
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, lineHeight = 17.sp),
                                color = palette.codeText,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 工具输出里的页面产物深链（keycode_create_artifact / keycode_update_artifact 会返回）。 */
private val ARTIFACT_DEEP_LINK = Regex("""(?:apsis|keycode)://artifact/(art_[A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

/** 从工具输出中提取产物 id；没有深链时返回 null。 */
internal fun extractArtifactId(resultText: String?): String? {
    val text = resultText ?: return null
    return ARTIFACT_DEEP_LINK.find(text)?.groupValues?.getOrNull(1)
}
