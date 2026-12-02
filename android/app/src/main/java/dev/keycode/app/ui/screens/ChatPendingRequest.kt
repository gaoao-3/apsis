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

internal enum class ApprovalRiskLevel { SAFE, CAUTION, DANGER }

internal data class ApprovalCardPresentation(
    val riskLevel: ApprovalRiskLevel,
    val isSandboxBypass: Boolean,
    val cleanTitle: String,
    val detailPreview: String?,
)

internal fun analyzePendingRequest(request: PendingUiRequest): ApprovalCardPresentation {
    val rawTitle = request.title.trim()
    val rawMsg = request.message?.trim().orEmpty()
    val combined = "$rawTitle $rawMsg"
    val isSandboxBypass =
        rawTitle.contains("突破沙箱") ||
            combined.contains("BypassSandbox", ignoreCase = true) ||
            combined.contains("bypassSandbox", ignoreCase = true)
    val risk = when {
        isSandboxBypass ||
            rawTitle.startsWith("[高危") ||
            Regex("\\b(rm\\s+-rf|git\\s+push\\s+.*--force|git\\s+reset\\s+--hard|sudo\\b|mkfs\\b|chmod\\s+777)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(combined) -> ApprovalRiskLevel.DANGER
        rawTitle.startsWith("[安全]") -> ApprovalRiskLevel.SAFE
        else -> ApprovalRiskLevel.CAUTION
    }
    val cleanTitle = rawTitle
        .removePrefix("[高危·突破沙箱]")
        .removePrefix("[高危]")
        .removePrefix("[安全]")
        .trim()
        .ifBlank { rawTitle }

    val prettyDetail = formatApprovalDetail(rawMsg)
    return ApprovalCardPresentation(
        riskLevel = risk,
        isSandboxBypass = isSandboxBypass,
        cleanTitle = cleanTitle,
        detailPreview = prettyDetail,
    )
}

internal fun formatApprovalDetail(rawMessage: String): String? {
    val trimmed = rawMessage.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        val cmdMatch = Regex("\"(?:CommandLine|command)\"\\s*:\\s*\"([^\"]+)\"").find(trimmed)
        if (cmdMatch != null) {
            return "$ ${cmdMatch.groupValues[1].replace("\\\"", "\"").replace("\\n", "\n")}"
        }
        val pathMatch = Regex("\"(?:Path|TargetFile|path)\"\\s*:\\s*\"([^\"]+)\"").find(trimmed)
        if (pathMatch != null) {
            return pathMatch.groupValues[1]
        }
    }
    return trimmed
}

internal fun shouldStackApprovalButtons(availableWidthDp: Float, primaryLabel: String, secondaryLabel: String): Boolean {
    return availableWidthDp < 320f || (primaryLabel.length + secondaryLabel.length) > 16
}

@Composable
internal fun PendingRequestBanner(
    request: PendingUiRequest,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = dev.keycode.app.ui.theme.LocalCodeFontFamily.current
    val presentation = remember(request.id, request.title, request.message) { analyzePendingRequest(request) }
    var inputVal by remember(request.id) { mutableStateOf(request.prefill.orEmpty()) }

    val accentColor = when (presentation.riskLevel) {
        ApprovalRiskLevel.DANGER -> palette.danger
        ApprovalRiskLevel.CAUTION -> palette.warning
        ApprovalRiskLevel.SAFE -> palette.success
    }
    val containerBg = when (presentation.riskLevel) {
        ApprovalRiskLevel.DANGER -> palette.dangerSoft.copy(alpha = 0.92f)
        ApprovalRiskLevel.CAUTION -> palette.card
        ApprovalRiskLevel.SAFE -> palette.card
    }

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (presentation.riskLevel == ApprovalRiskLevel.DANGER) Icons.Rounded.Error else Icons.Rounded.Build,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = presentation.cleanTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val badgeText = when {
                    presentation.isSandboxBypass -> "突破沙箱"
                    presentation.riskLevel == ApprovalRiskLevel.DANGER -> "高危"
                    presentation.riskLevel == ApprovalRiskLevel.SAFE -> "安全"
                    else -> "需确认"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accentColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = accentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (!presentation.detailPreview.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 120.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.codeBackground)
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = presentation.detailPreview,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = codeFont,
                            lineHeight = 17.sp,
                        ),
                        color = palette.codeText,
                    )
                }
            }

            when (request.method) {
                "confirm" -> {
                    val approveText = if (presentation.riskLevel == ApprovalRiskLevel.DANGER) "确认放行（高危）" else "批准 / 确认"
                    val denyText = "拒绝"
                    androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val stack = shouldStackApprovalButtons(maxWidth.value, approveText, denyText)
                        if (stack) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { onRespond(null, true, false) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(approveText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onRespond(null, false, false) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(denyText, maxLines = 1)
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onRespond(null, true, false) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(approveText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onRespond(null, false, false) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(denyText, maxLines = 1)
                                }
                            }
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
                                Text(opt, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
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
