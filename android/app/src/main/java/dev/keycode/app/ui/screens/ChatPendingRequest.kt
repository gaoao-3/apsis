package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.PendingUiFormField
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.ui.components.ComposerDrawerTone
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.copyPlainTextToClipboard
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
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

internal fun resolvePendingRequestDrawerTone(request: PendingUiRequest): ComposerDrawerTone {
    val isQuestion =
        (request.method == "form" && request.fields.isNotEmpty()) ||
            request.method == "select" ||
            request.method == "input" ||
            request.method == "editor"
    if (isQuestion) return ComposerDrawerTone.DEFAULT
    val presentation = analyzePendingRequest(request)
    return when (presentation.riskLevel) {
        ApprovalRiskLevel.DANGER -> ComposerDrawerTone.DANGER
        ApprovalRiskLevel.CAUTION -> ComposerDrawerTone.WARNING
        ApprovalRiskLevel.SAFE -> ComposerDrawerTone.DEFAULT
    }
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

/**
 * t3code 风格极简审批 / 问答面板：
 * 默认以 `attached = true` 嵌在 [dev.keycode.app.ui.components.ComposerAttachedDrawerStack] 中，
 * 零独立浮卡边框、可折叠单行头部、单选 200ms 自动推进、主操作精简为「拒绝 / 批准 + ···」。
 */
@Composable
internal fun PendingRequestBanner(
    request: PendingUiRequest,
    attached: Boolean = true,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val presentation = remember(request.id, request.title, request.message, request.autoReview) {
        analyzePendingRequest(request)
    }
    val isQuestionForm = request.method == "form" && request.fields.isNotEmpty()
    val isQuestionSelect = request.method == "select"
    val isQuestionInput = request.method == "input" || request.method == "editor"

    val containerModifier = if (attached) {
        Modifier.fillMaxWidth()
    } else {
        val accent = when {
            isQuestionForm || isQuestionSelect || isQuestionInput -> palette.separator
            presentation.riskLevel == ApprovalRiskLevel.DANGER -> palette.danger.copy(alpha = 0.4f)
            presentation.riskLevel == ApprovalRiskLevel.CAUTION -> palette.warning.copy(alpha = 0.35f)
            else -> palette.separator
        }
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(0.75.dp, accent, RoundedCornerShape(16.dp))
    }

    Box(modifier = containerModifier) {
        when {
            request.method == "confirm" -> MinimalApprovalDrawerBody(
                request = request,
                presentation = presentation,
                onRespond = onRespond,
            )
            isQuestionSelect -> MinimalSelectQuestionDrawerBody(
                request = request,
                presentation = presentation,
                onRespond = onRespond,
            )
            isQuestionForm -> MinimalStepFormDrawerBody(
                request = request,
                presentation = presentation,
                onRespond = onRespond,
            )
            else -> MinimalInputQuestionDrawerBody(
                request = request,
                presentation = presentation,
                onRespond = onRespond,
            )
        }
    }
}

/**
 * 极简权限审批行（对齐 t3code ComposerBanner.Row(layout = "approval") + ComposerPendingApprovalActions）：
 * 左图标 + 标题/审查灰字说明 + 轻量代码预览 + 右下「拒绝 / 批准 + ···」操作簇。
 */
@Composable
private fun MinimalApprovalDrawerBody(
    request: PendingUiRequest,
    presentation: ApprovalCardPresentation,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val codeFont = LocalCodeFontFamily.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    var showOverflowMenu by remember(request.id) { mutableStateOf(false) }

    val isDanger = presentation.riskLevel == ApprovalRiskLevel.DANGER
    val iconTint = when (presentation.riskLevel) {
        ApprovalRiskLevel.DANGER -> palette.danger
        ApprovalRiskLevel.CAUTION -> palette.warning
        ApprovalRiskLevel.SAFE -> palette.mutedText
    }
    val approveLabel = if (isDanger) "确认放行" else "批准"
    val approveBg = if (isDanger) palette.danger else palette.foreground
    val approveFg = if (isDanger) Color.White else palette.canvas

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.padding(top = 1.5.dp)) {
                if (isDanger) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(15.dp),
                    )
                } else if (presentation.riskLevel == ApprovalRiskLevel.CAUTION) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(15.dp),
                    )
                } else {
                    KcIcon(
                        resId = TreeIcons.Approval.iconRes,
                        size = 15.dp,
                        tint = iconTint,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = presentation.cleanTitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.foreground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (presentation.isSandboxBypass || isDanger) {
                        Text(
                            text = if (presentation.isSandboxBypass) "突破沙箱" else "高危",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.danger,
                            maxLines = 1,
                        )
                    }
                }
                if (!presentation.escalationReason.isNullOrBlank()) {
                    Text(
                        text = buildString {
                            presentation.escalationModeLabel?.let { append("$it · ") }
                            append(presentation.escalationReason)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        ),
                        color = palette.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (!presentation.detailPreview.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 92.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.codeBackground.copy(alpha = if (dark) 0.72f else 0.85f))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Text(
                    text = presentation.detailPreview,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        fontFamily = codeFont,
                        lineHeight = 16.sp,
                    ),
                    color = palette.codeText,
                )
            }
        }

        // t3code ComposerPendingApprovalActions：右侧紧凑双键「拒绝 / 批准」+ 「···」次要菜单
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .springPress(0.95f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .border(0.75.dp, palette.separator.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRespond(null, false, false)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "拒绝",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = palette.secondaryText,
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .springPress(0.95f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(approveBg)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRespond(null, true, false)
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = approveLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = approveFg,
                )
            }
            Spacer(Modifier.width(4.dp))
            Box {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .border(0.75.dp, palette.separator.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showOverflowMenu = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多审批选项",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false },
                ) {
                    if (!presentation.detailPreview.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("复制请求详情", style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                copyPlainTextToClipboard(
                                    context,
                                    presentation.detailPreview,
                                    label = "Approval detail",
                                    toastMessage = "已复制详情",
                                )
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("取消此次确认", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            onRespond(null, null, true)
                        },
                    )
                }
            }
        }
    }
}

/**
 * 极简可折叠单选提问（method == "select"，对齐 t3code ComposerPendingUserInputPanel）：
 * 标题栏支持收起看聊天；点击选项先展示干净的选中圆点，180ms 后丝滑提交。
 */
@Composable
private fun MinimalSelectQuestionDrawerBody(
    request: PendingUiRequest,
    presentation: ApprovalCardPresentation,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var collapsed by remember(request.id) { mutableStateOf(false) }
    var optimisticPick by remember(request.id) { mutableStateOf<String?>(null) }
    var submitJob by remember(request.id) { mutableStateOf<Job?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
    ) {
        MinimalQuestionHeaderRow(
            header = presentation.cleanTitle,
            collapsedSummary = presentation.detailPreview ?: request.options.firstOrNull(),
            stepCounter = null,
            collapsed = collapsed,
            onToggleCollapse = { collapsed = !collapsed },
            onDismiss = {
                submitJob?.cancel()
                onRespond(null, null, true)
            },
        )

        AnimatedVisibility(
            visible = !collapsed,
            enter = expandVertically(animationSpec = tween(160)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(130)) + fadeOut(tween(100)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 9.dp)
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!presentation.detailPreview.isNullOrBlank()) {
                    Text(
                        text = presentation.detailPreview,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        ),
                        color = palette.foreground.copy(alpha = 0.86f),
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
                request.options.forEachIndexed { idx, opt ->
                    val selected = optimisticPick == opt
                    T3OptionRow(
                        label = opt,
                        description = null,
                        indexNumber = idx + 1,
                        selected = selected,
                        multi = false,
                        enabled = optimisticPick == null || selected,
                        onClick = {
                            if (optimisticPick != null) return@T3OptionRow
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            optimisticPick = opt
                            submitJob?.cancel()
                            submitJob = scope.launch {
                                delay(180L)
                                onRespond(opt, null, false)
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 极简分步问答抽屉（method == "form"，对齐 t3code ComposerPendingUserInputPanel）：
 * - 多题时顶部显示 `1/N` 进度并逐题呈现，不再一屏堆砌所有表单；
 * - 单选 / 是非题点中预设选项后 200ms 自动推进到下一题；
 * - 头部可随时折叠为单行查看对话，支持 `×` 取消。
 */
@Composable
private fun MinimalStepFormDrawerBody(
    request: PendingUiRequest,
    presentation: ApprovalCardPresentation,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val fields = request.fields

    var collapsed by remember(request.id) { mutableStateOf(false) }
    var questionIndex by remember(request.id) { mutableIntStateOf(0) }
    var autoAdvanceJob by remember(request.id) { mutableStateOf<Job?>(null) }

    val singleAnswers = remember(request.id) { mutableStateMapOf<String, String>() }
    val multiAnswers = remember(request.id) { mutableStateMapOf<String, List<String>>() }
    val boolAnswers = remember(request.id) { mutableStateMapOf<String, Boolean>() }
    val textAnswers = remember(request.id) { mutableStateMapOf<String, String>() }
    val otherMode = remember(request.id) { mutableStateMapOf<String, Boolean>() }
    val otherTexts = remember(request.id) { mutableStateMapOf<String, String>() }

    val safeIndex = questionIndex.coerceIn(0, (fields.size - 1).coerceAtLeast(0))
    val activeField = fields.getOrNull(safeIndex) ?: return
    val isLastQuestion = safeIndex >= fields.lastIndex

    LaunchedEffect(safeIndex) {
        // 切换题目时取消旧自动推进任务
        autoAdvanceJob?.cancel()
    }

    fun isFieldAnswered(field: PendingUiFormField): Boolean {
        if (!field.required) return true
        return when (field.kind) {
            "single" -> if (otherMode[field.id] == true) !otherTexts[field.id].isNullOrBlank()
            else !singleAnswers[field.id].isNullOrBlank()
            "multi" -> {
                val list = multiAnswers[field.id].orEmpty()
                val custom = otherTexts[field.id]?.trim().orEmpty()
                list.isNotEmpty() || (otherMode[field.id] == true && custom.isNotEmpty())
            }
            "boolean" -> boolAnswers.containsKey(field.id)
            else -> !textAnswers[field.id].isNullOrBlank()
        }
    }

    val canAdvance = isFieldAnswered(activeField)
    val canSubmitAll = fields.all(::isFieldAnswered)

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

    fun scheduleAutoAdvanceIfEligible() {
        if (isLastQuestion) return
        autoAdvanceJob?.cancel()
        autoAdvanceJob = scope.launch {
            delay(200L)
            questionIndex = (safeIndex + 1).coerceAtMost(fields.lastIndex)
        }
    }

    val headerLabel = if (fields.size > 1) presentation.cleanTitle else activeField.label.ifBlank { presentation.cleanTitle }
    val collapsedPreview = if (fields.size > 1) activeField.label else request.message

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
    ) {
        MinimalQuestionHeaderRow(
            header = headerLabel,
            collapsedSummary = collapsedPreview,
            stepCounter = if (fields.size > 1) "${safeIndex + 1}/${fields.size}" else null,
            collapsed = collapsed,
            onToggleCollapse = { collapsed = !collapsed },
            onDismiss = {
                autoAdvanceJob?.cancel()
                onRespond(null, null, true)
            },
        )

        AnimatedVisibility(
            visible = !collapsed,
            enter = expandVertically(animationSpec = tween(160)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(130)) + fadeOut(tween(100)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (fields.size > 1) {
                        Text(
                            text = buildString {
                                append(activeField.label)
                                if (activeField.kind == "multi") append("（可多选）")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 18.sp,
                            ),
                            color = palette.foreground.copy(alpha = 0.90f),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    } else {
                        val sub = request.message?.takeIf { it.isNotBlank() }
                        if (sub != null) {
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                ),
                                color = palette.foreground.copy(alpha = 0.85f),
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        if (activeField.kind == "multi") {
                            Text(
                                text = "可多选",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = palette.mutedText,
                            )
                        }
                    }

                    if (!activeField.description.isNullOrBlank()) {
                        Text(
                            text = activeField.description,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            ),
                            color = palette.mutedText,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }

                    when (activeField.kind) {
                        "single" -> {
                            activeField.options.forEachIndexed { idx, opt ->
                                val selected = otherMode[activeField.id] != true && singleAnswers[activeField.id] == opt.value
                                T3OptionRow(
                                    label = opt.label,
                                    description = null,
                                    indexNumber = idx + 1,
                                    selected = selected,
                                    multi = false,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        otherMode[activeField.id] = false
                                        singleAnswers[activeField.id] = opt.value
                                        scheduleAutoAdvanceIfEligible()
                                    },
                                )
                            }
                            val isOther = otherMode[activeField.id] == true
                            T3OptionRow(
                                label = "其他（自定义输入）",
                                description = null,
                                indexNumber = activeField.options.size + 1,
                                selected = isOther,
                                multi = false,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    autoAdvanceJob?.cancel()
                                    otherMode[activeField.id] = !isOther
                                },
                            )
                            if (isOther) {
                                FormInlineInput(
                                    value = otherTexts[activeField.id].orEmpty(),
                                    onValueChange = { otherTexts[activeField.id] = it },
                                    placeholder = "输入你的回答…",
                                )
                            }
                        }
                        "multi" -> {
                            val current = multiAnswers[activeField.id].orEmpty()
                            activeField.options.forEachIndexed { idx, opt ->
                                val selected = opt.value in current
                                T3OptionRow(
                                    label = opt.label,
                                    description = null,
                                    indexNumber = idx + 1,
                                    selected = selected,
                                    multi = true,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        multiAnswers[activeField.id] =
                                            if (selected) current - opt.value else current + opt.value
                                    },
                                )
                            }
                            val isOther = otherMode[activeField.id] == true
                            T3OptionRow(
                                label = "其他（自定义补充）",
                                description = null,
                                indexNumber = activeField.options.size + 1,
                                selected = isOther,
                                multi = true,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    otherMode[activeField.id] = !isOther
                                },
                            )
                            if (isOther) {
                                FormInlineInput(
                                    value = otherTexts[activeField.id].orEmpty(),
                                    onValueChange = { otherTexts[activeField.id] = it },
                                    placeholder = "输入补充选项…",
                                )
                            }
                        }
                        "boolean" -> {
                            listOf(true to "是", false to "否").forEachIndexed { idx, (bVal, label) ->
                                val selected = boolAnswers[activeField.id] == bVal
                                T3OptionRow(
                                    label = label,
                                    description = null,
                                    indexNumber = idx + 1,
                                    selected = selected,
                                    multi = false,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        boolAnswers[activeField.id] = bVal
                                        scheduleAutoAdvanceIfEligible()
                                    },
                                )
                            }
                        }
                        else -> {
                            FormInlineInput(
                                value = textAnswers[activeField.id].orEmpty(),
                                onValueChange = { textAnswers[activeField.id] = it },
                                placeholder = "请输入回答…",
                            )
                        }
                    }
                }

                // 底部极简步进 / 提交操作栏（对齐 t3code ComposerPrimaryActions pendingAction）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (safeIndex > 0) {
                        Box(
                            modifier = Modifier
                                .springPress(0.95f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .border(0.75.dp, palette.separator.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    autoAdvanceJob?.cancel()
                                    questionIndex = (safeIndex - 1).coerceAtLeast(0)
                                }
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "上一题",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.secondaryText,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    val primaryEnabled = if (isLastQuestion) canSubmitAll else canAdvance
                    val primaryText = if (isLastQuestion) "提交" else "下一题"
                    Box(
                        modifier = Modifier
                            .springPress(0.95f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (primaryEnabled) palette.foreground else palette.foreground.copy(alpha = 0.12f),
                            )
                            .clickable(enabled = primaryEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                autoAdvanceJob?.cancel()
                                if (isLastQuestion) {
                                    onRespond(buildPayload(), null, false)
                                } else {
                                    questionIndex = (safeIndex + 1).coerceAtMost(fields.lastIndex)
                                }
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = primaryText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (primaryEnabled) palette.canvas else palette.mutedText,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 极简文本输入提问（method == "input" 或兜底）。
 */
@Composable
private fun MinimalInputQuestionDrawerBody(
    request: PendingUiRequest,
    presentation: ApprovalCardPresentation,
    onRespond: (value: String?, confirmed: Boolean?, cancelled: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    var collapsed by remember(request.id) { mutableStateOf(false) }
    var inputVal by remember(request.id) { mutableStateOf(request.prefill.orEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
    ) {
        MinimalQuestionHeaderRow(
            header = presentation.cleanTitle,
            collapsedSummary = presentation.detailPreview,
            stepCounter = null,
            collapsed = collapsed,
            onToggleCollapse = { collapsed = !collapsed },
            onDismiss = { onRespond(null, null, true) },
        )

        AnimatedVisibility(
            visible = !collapsed,
            enter = expandVertically(animationSpec = tween(160)) + fadeIn(tween(130)),
            exit = shrinkVertically(animationSpec = tween(130)) + fadeOut(tween(100)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!presentation.detailPreview.isNullOrBlank()) {
                    Text(
                        text = presentation.detailPreview,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                        color = palette.foreground.copy(alpha = 0.85f),
                    )
                }
                FormInlineInput(
                    value = inputVal,
                    onValueChange = { inputVal = it },
                    placeholder = request.placeholder ?: "请输入内容…",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .springPress(0.95f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.foreground)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRespond(inputVal, null, false)
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "提交",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = palette.canvas,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalQuestionHeaderRow(
    header: String,
    collapsedSummary: String?,
    stepCounter: String?,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val mono = LocalCodeFontFamily.current
    val chevronRot by animateFloatAsState(
        targetValue = if (collapsed) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "q-header-chev",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleCollapse()
            }
            .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = !collapsed || collapsedSummary.isNullOrBlank()),
        )
        if (collapsed && !collapsedSummary.isNullOrBlank()) {
            Text(
                text = "· $collapsedSummary",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (stepCounter != null) {
            Text(
                text = stepCounter,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontFamily = mono,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.mutedText,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = if (collapsed) "展开问题" else "收起问题",
            tint = palette.mutedText,
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer { rotationZ = chevronRot },
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDismiss()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "关闭提问",
                tint = palette.mutedText,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * 无边框通透选项行（对齐 t3code ComposerPendingUserInputPanel）：
 * 矢量 Radio / Checkbox + 清晰标签 + 右侧淡灰编号。
 */
@Composable
private fun T3OptionRow(
    label: String,
    description: String?,
    indexNumber: Int,
    selected: Boolean,
    multi: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val rowBg = if (selected) palette.foreground.copy(alpha = 0.06f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(rowBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier.padding(top = 1.5.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (multi) {
                T3OptionCheckbox(checked = selected)
            } else {
                T3OptionRadio(checked = selected)
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    lineHeight = 18.sp,
                ),
                color = if (selected) palette.foreground else palette.foreground.copy(alpha = 0.78f),
            )
            if (!description.isNullOrBlank() && description != label) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.mutedText,
                )
            }
        }
        if (indexNumber in 1..9) {
            Text(
                text = indexNumber.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontFamily = mono,
                ),
                color = palette.mutedText.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 2.dp, end = 2.dp),
            )
        }
    }
}

@Composable
private fun T3OptionRadio(checked: Boolean) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(if (checked) palette.foreground else Color.Transparent)
            .border(
                width = 1.25.dp,
                color = if (checked) palette.foreground else palette.foreground.copy(alpha = 0.45f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.canvas),
            )
        }
    }
}

@Composable
private fun T3OptionCheckbox(checked: Boolean) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(4.5.dp)
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(shape)
            .background(if (checked) palette.foreground else Color.Transparent)
            .border(
                width = 1.25.dp,
                color = if (checked) palette.foreground else palette.foreground.copy(alpha = 0.45f),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.canvas,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

@Composable
private fun FormInlineInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(palette.cardAlt.copy(alpha = 0.72f))
            .border(0.75.dp, palette.separator.copy(alpha = 0.60f), RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = palette.mutedText,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.5.sp,
                color = palette.foreground,
            ),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
