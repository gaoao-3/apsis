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
import androidx.compose.material.icons.rounded.WarningAmber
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
import dev.keycode.app.data.PendingUiFormField
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.HakimiAvatarMood
import dev.keycode.app.ui.components.HakimiGeminiAvatar
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiCelPill
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.resolveHakimiApprovalMood
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroInputWell
import dev.keycode.app.ui.components.retroLcdScreen
import dev.keycode.app.ui.components.retroLcdTokens
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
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
    val escalationModeLabel: String? = null,
    val escalationReason: String? = null,
    val escalationTriggerCode: String? = null,
)

internal fun localizeAutoReviewTrigger(trigger: String?): String? {
    val raw = trigger?.trim().orEmpty()
    if (raw.isEmpty()) return null
    return when (raw.lowercase(Locale.ROOT)) {
        "effective_grant" -> "命中用户 Ask 规则或显式权限策略"
        "default_grant" -> "命中内置安全保护（敏感路径或高影响操作）"
        "cross_project_isolation" -> "跨项目隔离拦截（访问当前工作区外路径）"
        "secure_mode" -> "安全模式限制，需要人工复核"
        "default_fallback" -> "未命中自动放行条件，自动升级人工确认"
        "force_ask_hook" -> "PreToolUse 钩子强制要求人工确认"
        else -> "自动审查触发：$raw"
    }
}

internal fun localizeAutoReviewModeLabel(mode: String?): String {
    return when (mode?.trim()?.lowercase(Locale.ROOT)) {
        "auto" -> "自动模式升级"
        "accept-edits" -> "自动编辑升级"
        else -> "自动审查升级"
    }
}

internal fun analyzePendingRequest(request: PendingUiRequest): ApprovalCardPresentation {
    val rawTitle = request.title.trim()
    val rawMsg = request.message?.trim().orEmpty()
    val combined = "$rawTitle $rawMsg"
    val autoReview = request.autoReview
    val isEscalated = autoReview?.decision?.equals("escalated", ignoreCase = true) == true
    val escalationReason = autoReview?.reason?.trim()?.takeIf { it.isNotEmpty() }
        ?: localizeAutoReviewTrigger(autoReview?.trigger)
        ?: if (isEscalated) "自动审查判定需人工确认" else null
    val escalationModeLabel = if (escalationReason != null) {
        localizeAutoReviewModeLabel(autoReview?.mode)
    } else {
        null
    }
    val escalationTriggerCode = autoReview?.trigger?.trim()?.takeIf { it.isNotEmpty() }

    val isSandboxBypass =
        rawTitle.contains("突破沙箱") ||
            combined.contains("BypassSandbox", ignoreCase = true) ||
            combined.contains("bypassSandbox", ignoreCase = true)
    var risk = when {
        isSandboxBypass ||
            rawTitle.startsWith("[高危") ||
            Regex("\\b(rm\\s+-rf|git\\s+push\\s+.*--force|git\\s+reset\\s+--hard|sudo\\b|mkfs\\b|chmod\\s+777)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(combined) -> ApprovalRiskLevel.DANGER
        rawTitle.startsWith("[安全]") -> ApprovalRiskLevel.SAFE
        else -> ApprovalRiskLevel.CAUTION
    }
    if (risk == ApprovalRiskLevel.SAFE && isEscalated) {
        risk = ApprovalRiskLevel.CAUTION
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
        escalationModeLabel = escalationModeLabel,
        escalationReason = escalationReason,
        escalationTriggerCode = escalationTriggerCode,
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
    val dark = palette.canvas.luminance() < 0.18f
    val materialStyle = LocalUiMaterialStyle.current
    val isRetro = materialStyle == UiMaterialStyle.RETRO_LCD
    val isHakimi = materialStyle == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)
    val codeFont = dev.keycode.app.ui.theme.LocalCodeFontFamily.current
    val presentation = remember(request.id, request.title, request.message, request.autoReview) { analyzePendingRequest(request) }
    var inputVal by remember(request.id) { mutableStateOf(request.prefill.orEmpty()) }
    val isQuestionForm = request.method == "form" && request.fields.isNotEmpty()
    val isQuestionSelect = request.method == "select"
    val isQuestion = isQuestionForm || isQuestionSelect
    val hakimiApprovalMood = remember(presentation.riskLevel, presentation.isSandboxBypass, isQuestion) {
        resolveHakimiApprovalMood(
            riskLevelKey = presentation.riskLevel.name,
            isQuestion = isQuestion,
            isSandboxBypass = presentation.isSandboxBypass,
        )
    }

    val accentColor = when {
        isHakimi && isQuestion -> hakimi.auroraMid
        isHakimi && (presentation.isSandboxBypass || presentation.riskLevel == ApprovalRiskLevel.DANGER) -> hakimi.eyeLeftRuby
        isHakimi && presentation.riskLevel == ApprovalRiskLevel.CAUTION -> hakimi.eyeRightGold
        isHakimi -> hakimi.auroraStart
        isQuestion -> if (isRetro) retro.sendYellow else palette.accent
        presentation.riskLevel == ApprovalRiskLevel.DANGER -> palette.danger
        presentation.riskLevel == ApprovalRiskLevel.CAUTION -> palette.warning
        else -> palette.success
    }
    val containerBg = when {
        isRetro -> retro.card
        isHakimi && !isQuestion && (presentation.isSandboxBypass || presentation.riskLevel == ApprovalRiskLevel.DANGER) ->
            if (dark) androidx.compose.ui.graphics.Color(0xFF2B1730) else androidx.compose.ui.graphics.Color(0xFFFFF1F6)
        isHakimi -> hakimi.cardBg
        presentation.riskLevel == ApprovalRiskLevel.DANGER && !isQuestion ->
            palette.dangerSoft.copy(alpha = 0.92f)
        else -> palette.card
    }

    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 4.dp)
        .then(
            when {
                isRetro -> Modifier.retroHardBox(
                    cornerRadius = 8.dp,
                    backgroundColor = containerBg,
                    borderColor = if (presentation.riskLevel == ApprovalRiskLevel.DANGER && !isQuestion) palette.danger else retro.border,
                    shadowColor = retro.hardShadow,
                    borderWidth = 2.dp,
                    shadowOffsetX = 2.5.dp,
                    shadowOffsetY = 3.dp,
                    topBevelColor = retro.topBevel,
                )
                isHakimi -> Modifier.hakimiAnimeCard(
                    cornerRadius = 18.dp,
                    dark = dark,
                    backgroundColor = containerBg,
                    accentBorder = when (hakimiApprovalMood) {
                        HakimiAvatarMood.HISSING -> hakimi.eyeLeftRuby
                        HakimiAvatarMood.ALERT -> hakimi.eyeRightGold
                        else -> hakimi.goldTrim
                    },
                    shadowOffsetY = 3.dp,
                    showSparkle = true,
                )
                else -> Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(containerBg)
                    .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            },
        )

    Box(modifier = cardModifier) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isHakimi) 9.dp else 6.dp),
            ) {
                if (isHakimi) {
                    HakimiGeminiAvatar(
                        size = 38.dp,
                        dark = dark,
                        mood = hakimiApprovalMood,
                    )
                } else {
                    Icon(
                        imageVector = when {
                            isQuestion -> Icons.Rounded.Psychology
                            presentation.riskLevel == ApprovalRiskLevel.DANGER -> Icons.Rounded.Error
                            else -> Icons.Rounded.Build
                        },
                        contentDescription = null,
                        tint = if (isRetro && isQuestion) retro.foreground else accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = presentation.cleanTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isHakimi) {
                        val hakimiHint = when {
                            isQuestion -> "哈基米歪头等你回答喵 ✦"
                            presentation.isSandboxBypass || presentation.riskLevel == ApprovalRiskLevel.DANGER ->
                                "猫猫高危炸毛警戒 >_< 请仔细核对！"
                            presentation.riskLevel == ApprovalRiskLevel.SAFE -> "哈基米初审安全，确认后放行 !"
                            else -> "哈基米正在盯紧审批，请核实后确认 !"
                        }
                        Text(
                            text = hakimiHint,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val badgeText = when {
                    isQuestion -> if (isHakimi) "提问 ✦" else "提问"
                    presentation.isSandboxBypass -> if (isHakimi) "炸毛拦截" else "突破沙箱"
                    presentation.riskLevel == ApprovalRiskLevel.DANGER -> if (isHakimi) "高危 >_<" else "高危"
                    presentation.riskLevel == ApprovalRiskLevel.SAFE -> if (isHakimi) "安全 ✦" else "安全"
                    else -> if (isHakimi) "盯紧审批 !" else "需确认"
                }
                Box(
                    modifier = Modifier
                        .then(
                            when {
                                isRetro -> Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isQuestion) retro.sendYellow else accentColor.copy(alpha = 0.16f))
                                    .border(1.25.dp, retro.border, RoundedCornerShape(4.dp))
                                isHakimi -> Modifier.hakimiCelPill(
                                    cornerRadius = 10.dp,
                                    dark = dark,
                                    backgroundColor = accentColor.copy(alpha = if (dark) 0.24f else 0.14f),
                                    highlightGold = hakimiApprovalMood == HakimiAvatarMood.ALERT,
                                )
                                else -> Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accentColor.copy(alpha = 0.16f))
                            },
                        )
                        .padding(horizontal = if (isHakimi) 8.dp else 6.dp, vertical = if (isHakimi) 3.dp else 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                        ),
                        color = if (isRetro && isQuestion) retro.sendYellowInk else accentColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (!presentation.escalationReason.isNullOrBlank() && !isQuestion) {
                val reasonCorner = when {
                    isRetro -> 5.dp
                    isHakimi -> 12.dp
                    else -> 10.dp
                }
                val reasonBg = when {
                    isRetro -> accentColor.copy(alpha = 0.12f)
                    isHakimi -> accentColor.copy(alpha = if (dark) 0.16f else 0.10f)
                    else -> accentColor.copy(alpha = if (dark) 0.14f else 0.09f)
                }
                val reasonBorder = when {
                    isRetro -> retro.border
                    else -> accentColor.copy(alpha = if (dark) 0.42f else 0.30f)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(reasonCorner))
                        .background(reasonBg)
                        .border(if (isRetro) 1.25.dp else 1.dp, reasonBorder, RoundedCornerShape(reasonCorner))
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(15.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = presentation.escalationModeLabel ?: "自动审查升级",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                ),
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!presentation.escalationTriggerCode.isNullOrBlank()) {
                                Text(
                                    text = presentation.escalationTriggerCode,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = codeFont,
                                        fontSize = 10.sp,
                                    ),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        Text(
                            text = presentation.escalationReason,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            ),
                            color = palette.foreground,
                        )
                    }
                }
            }

            if (!presentation.detailPreview.isNullOrBlank() && !isQuestionForm) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 120.dp)
                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                        .background(palette.codeBackground)
                        .border(if (isRetro) 1.5.dp else 1.dp, if (isRetro) retro.border else palette.separator.copy(alpha = 0.5f), RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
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

            when {
                isQuestionForm -> {
                    ElicitationFormContent(
                        requestId = request.id,
                        subtitle = request.message,
                        fields = request.fields,
                        isRetro = isRetro,
                        dark = dark,
                        onSubmitJson = { jsonValue -> onRespond(jsonValue, null, false) },
                        onCancel = { onRespond(null, null, true) },
                    )
                }
                request.method == "confirm" -> {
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
                request.method == "select" -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (opt in request.options) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isRetro) {
                                            Modifier.retroHardBox(
                                                cornerRadius = 6.dp,
                                                backgroundColor = palette.cardAlt,
                                                borderColor = retro.border,
                                                shadowColor = retro.hardShadow,
                                                borderWidth = 1.5.dp,
                                                shadowOffsetX = 1.5.dp,
                                                shadowOffsetY = 2.dp,
                                            )
                                        } else {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(palette.cardAlt)
                                                .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                        },
                                    )
                                    .clickable { onRespond(opt, null, false) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = opt,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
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

@Composable
private fun ElicitationFormContent(
    requestId: String,
    subtitle: String?,
    fields: List<PendingUiFormField>,
    isRetro: Boolean,
    dark: Boolean,
    onSubmitJson: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val retro = retroLcdTokens(dark)
    val singleAnswers = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val multiAnswers = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, List<String>>() }
    val boolAnswers = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val textAnswers = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val otherMode = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val otherTexts = remember(requestId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    val canSubmit = fields.all { field ->
        if (!field.required) return@all true
        when (field.kind) {
            "single" -> {
                if (otherMode[field.id] == true) !otherTexts[field.id].isNullOrBlank()
                else !singleAnswers[field.id].isNullOrBlank()
            }
            "multi" -> {
                val list = multiAnswers[field.id].orEmpty()
                val custom = otherTexts[field.id]?.trim().orEmpty()
                list.isNotEmpty() || (otherMode[field.id] == true && custom.isNotEmpty())
            }
            "boolean" -> boolAnswers.containsKey(field.id)
            else -> !textAnswers[field.id].isNullOrBlank()
        }
    }

    fun buildPayload(): String {
        val obj = buildJsonObject {
            for (field in fields) {
                when (field.kind) {
                    "single" -> {
                        val value = if (otherMode[field.id] == true) {
                            otherTexts[field.id]?.trim().orEmpty()
                        } else {
                            singleAnswers[field.id].orEmpty()
                        }
                        if (value.isNotEmpty()) put(field.id, JsonPrimitive(value))
                    }
                    "multi" -> {
                        val list = multiAnswers[field.id].orEmpty().toMutableList()
                        val custom = otherTexts[field.id]?.trim().orEmpty()
                        if (otherMode[field.id] == true && custom.isNotEmpty()) {
                            list.add(custom)
                        }
                        if (list.isNotEmpty()) {
                            put(field.id, buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
                        }
                    }
                    "boolean" -> {
                        boolAnswers[field.id]?.let { put(field.id, JsonPrimitive(it)) }
                    }
                    else -> {
                        val txt = textAnswers[field.id]?.trim().orEmpty()
                        if (txt.isNotEmpty()) put(field.id, JsonPrimitive(txt))
                    }
                }
            }
        }
        return obj.toString()
    }

    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryText,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 310.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        fields.forEachIndexed { idx, field ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (fields.size > 1) {
                    Text(
                        text = buildString {
                            append("${idx + 1}. ${field.label}")
                            if (field.kind == "multi") append("（可多选）")
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                } else if (field.kind == "multi") {
                    Text(
                        text = "可多选",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
                if (!field.description.isNullOrBlank()) {
                    Text(
                        text = field.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }

                when (field.kind) {
                    "single" -> {
                        field.options.forEach { opt ->
                            val selected = otherMode[field.id] != true && singleAnswers[field.id] == opt.value
                            FormOptionRow(
                                label = opt.label,
                                selected = selected,
                                multi = false,
                                isRetro = isRetro,
                                dark = dark,
                                onClick = {
                                    otherMode[field.id] = false
                                    singleAnswers[field.id] = opt.value
                                },
                            )
                        }
                        val isOther = otherMode[field.id] == true
                        FormOptionRow(
                            label = "其他（自定义输入）",
                            selected = isOther,
                            multi = false,
                            isRetro = isRetro,
                            dark = dark,
                            onClick = { otherMode[field.id] = !isOther },
                        )
                        if (isOther) {
                            FormInlineInput(
                                value = otherTexts[field.id].orEmpty(),
                                onValueChange = { otherTexts[field.id] = it },
                                placeholder = "输入你的回答…",
                                isRetro = isRetro,
                                dark = dark,
                            )
                        }
                    }
                    "multi" -> {
                        val current = multiAnswers[field.id].orEmpty()
                        field.options.forEach { opt ->
                            val selected = opt.value in current
                            FormOptionRow(
                                label = opt.label,
                                selected = selected,
                                multi = true,
                                isRetro = isRetro,
                                dark = dark,
                                onClick = {
                                    multiAnswers[field.id] =
                                        if (selected) current - opt.value else current + opt.value
                                },
                            )
                        }
                        val isOther = otherMode[field.id] == true
                        FormOptionRow(
                            label = "其他（自定义补充）",
                            selected = isOther,
                            multi = true,
                            isRetro = isRetro,
                            dark = dark,
                            onClick = { otherMode[field.id] = !isOther },
                        )
                        if (isOther) {
                            FormInlineInput(
                                value = otherTexts[field.id].orEmpty(),
                                onValueChange = { otherTexts[field.id] = it },
                                placeholder = "输入补充选项…",
                                isRetro = isRetro,
                                dark = dark,
                            )
                        }
                    }
                    "boolean" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(true to "是", false to "否").forEach { (bVal, label) ->
                                val selected = boolAnswers[field.id] == bVal
                                Box(modifier = Modifier.weight(1f)) {
                                    FormOptionRow(
                                        label = label,
                                        selected = selected,
                                        multi = false,
                                        isRetro = isRetro,
                                        dark = dark,
                                        onClick = { boolAnswers[field.id] = bVal },
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        FormInlineInput(
                            value = textAnswers[field.id].orEmpty(),
                            onValueChange = { textAnswers[field.id] = it },
                            placeholder = "请输入回答…",
                            isRetro = isRetro,
                            dark = dark,
                        )
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(0.36f)
                .then(
                    if (isRetro) {
                        Modifier.retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = palette.cardAlt,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.5.dp,
                            shadowOffsetX = 1.5.dp,
                            shadowOffsetY = 2.dp,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                    },
                )
                .clickable(onClick = onCancel)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "取消",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.secondaryText,
            )
        }
        Box(
            modifier = Modifier
                .weight(0.64f)
                .then(
                    if (isRetro) {
                        Modifier.retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = if (canSubmit) retro.sendYellow else palette.cardAlt,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.75.dp,
                            shadowOffsetX = 2.dp,
                            shadowOffsetY = 2.dp,
                            topBevelColor = if (canSubmit) retro.sendYellowHighlight else androidx.compose.ui.graphics.Color.Transparent,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canSubmit) palette.accent else palette.cardAlt)
                    },
                )
                .clickable(enabled = canSubmit) { onSubmitJson(buildPayload()) }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "提交回答",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = when {
                    !canSubmit -> palette.mutedText
                    isRetro -> retro.sendYellowInk
                    else -> palette.onAccent
                },
            )
        }
    }
}

@Composable
private fun FormOptionRow(
    label: String,
    selected: Boolean,
    multi: Boolean,
    isRetro: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val retro = retroLcdTokens(dark)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    isRetro && selected -> Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp)
                    isRetro -> Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.cardAlt)
                        .border(1.25.dp, retro.border, RoundedCornerShape(5.dp))
                    selected -> Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft)
                        .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    else -> Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt)
                        .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = when {
                multi && selected -> "[✓]"
                multi -> "[ ]"
                selected -> "●"
                else -> "○"
            },
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                fontWeight = FontWeight.Bold,
            ),
            color = when {
                isRetro && selected -> retro.lcdInk
                selected -> palette.accent
                else -> palette.mutedText
            },
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isRetro && selected) retro.lcdInk else palette.foreground,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FormInlineInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isRetro: Boolean,
    dark: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetro) {
                    Modifier.retroInputWell(dark = dark, cornerRadius = 5.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt)
                        .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                },
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
