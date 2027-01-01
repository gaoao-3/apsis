package dev.keycode.app.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import dev.keycode.app.voice.VoiceConfig
import dev.keycode.app.voice.VoicePhase
import dev.keycode.app.voice.VoiceTextMerger
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.keycode.app.R
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionFidelity
import dev.keycode.app.ui.theme.MotionPhysics
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.unit.sp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import dev.keycode.app.data.AgyAccountQuota
import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.ModelDescriptor
import dev.keycode.app.data.SlashCommandDescriptor
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.DslComposerSpec
import dev.keycode.app.voice.VoiceSessionState
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.launch
import java.util.Locale

private val THINKING_LABELS = mapOf(
    "off" to "无",
    "minimal" to "极低",
    "low" to "低",
    "medium" to "中",
    "high" to "高",
    "xhigh" to "极高",
    "max" to "最大",
)

private val INSTANT_SLASH_COMMANDS = setOf("/usage", "/compact", "/clear", "/git", "/search")

internal fun mergeComposerSlashCommands(
    commands: List<SlashCommandDescriptor>,
    canCompact: Boolean,
    query: String?,
    isAgyThread: Boolean = false,
): List<SlashCommandDescriptor> {
    val q = query.orEmpty().trim().lowercase(Locale.US)
    val builtIns = buildList {
        if (canCompact) {
            add(SlashCommandDescriptor("compact", "压缩当前上下文并生成摘要", "builtin"))
        }
        if (isAgyThread) {
            add(SlashCommandDescriptor("swarm", "启动多代理蜂群并行协作", "builtin"))
        }
        add(SlashCommandDescriptor("parse", "解析指定网页正文并提取为 Markdown", "builtin"))
        add(SlashCommandDescriptor("clear", "开启全新会话上下文", "builtin"))
        add(SlashCommandDescriptor("git", "查看当前 Git 状态与分支更改", "builtin"))
        add(SlashCommandDescriptor("search", "在工作区中搜索文件与符号", "builtin"))
    }
    // 将渠道实时指令与内置命令去重合并，保留核心高频指令靠前展示，支持按名称、描述与插件来源过滤
    val priorityOrder = listOf(
        "usage", "swarm", "compact", "clear", "goal", "schedule", "browser",
        "boost", "teamwork", "grill-me", "learn", "plan", "parse", "git", "search",
    )
    val priorityMap = priorityOrder.withIndex().associate { (idx, name) -> name to idx }
    return (commands + builtIns)
        .distinctBy { it.name.trimStart('/').lowercase(Locale.US) }
        .sortedWith(compareBy<SlashCommandDescriptor> { priorityMap[it.name.trimStart('/').lowercase(Locale.US)] ?: Int.MAX_VALUE })
        .filter {
            q.isEmpty() ||
                it.name.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q) ||
                it.source.lowercase(Locale.US).contains(q)
        }
        .take(64)
}

internal const val MAX_MULTI_PICK_ATTACHMENTS = 20

internal data class BatchAttachmentUploadStats(
    val totalCount: Int,
    val successCount: Int = 0,
    val tooLargeCount: Int = 0,
    val emptyCount: Int = 0,
    val readFailCount: Int = 0,
    val uploadFailCount: Int = 0,
)

internal fun formatBatchAttachmentUploadError(stats: BatchAttachmentUploadStats): String? {
    val failedTotal = stats.tooLargeCount + stats.emptyCount + stats.readFailCount + stats.uploadFailCount
    if (failedTotal <= 0) return null
    val maxMb = MAX_CLIENT_ATTACHMENT_BYTES / (1024 * 1024)
    if (stats.totalCount == 1) {
        return when {
            stats.tooLargeCount > 0 -> "单个附件不能超过 ${maxMb}MB"
            stats.emptyCount > 0 -> "附件内容为空，无法上传"
            stats.readFailCount > 0 -> "读取附件失败"
            else -> "上传附件失败，请检查连接后重试"
        }
    }
    val reasons = buildList {
        if (stats.tooLargeCount > 0) add("${stats.tooLargeCount} 个超过 ${maxMb}MB")
        if (stats.emptyCount > 0) add("${stats.emptyCount} 个为空")
        if (stats.readFailCount > 0) add("${stats.readFailCount} 个读取失败")
        if (stats.uploadFailCount > 0) add("${stats.uploadFailCount} 个上传失败")
    }
    val detail = reasons.joinToString("、")
    return if (stats.successCount > 0) {
        "已添加 ${stats.successCount} 个附件，$detail"
    } else {
        detail
    }
}

private sealed interface PickedAttachmentReadResult {
    data object TooLarge : PickedAttachmentReadResult
    data object Empty : PickedAttachmentReadResult
    data object ReadFailed : PickedAttachmentReadResult
    data class Ready(val name: String, val mime: String, val base64: String) : PickedAttachmentReadResult
}

@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
@Composable
fun ThreeTierComposer(
    textState: State<String>,
    onTextChange: (String) -> Unit,
    isRunning: Boolean,
    isCompacting: Boolean = false,
    provider: String?,
    modelId: String?,
    thinkingLevel: String,
    availableThinkingLevels: List<String>,
    models: List<ModelDescriptor>,
    commands: List<SlashCommandDescriptor>,
    contextStats: ContextStats,
    pendingAttachments: List<AttachmentRef>,
    pendingCitations: List<PendingCitation> = emptyList(),
    onRemoveCitation: ((String) -> Unit)? = null,
    onUpdateCitation: ((PendingCitation) -> Unit)? = null,
    onUploadAttachment: suspend (name: String, mime: String, base64: String) -> AttachmentRef?,
    onAddAttachment: (AttachmentRef) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onAnnotateAttachment: ((AttachmentRef) -> Unit)? = null,
    onPreviewAttachment: ((AttachmentRef) -> Unit)? = null,
    onSelectModel: (ModelDescriptor) -> Unit,
    onSelectThinking: (String) -> Unit,
    onOpenContextSheet: () -> Unit,
    onSearchFiles: suspend (String) -> List<String>,
    onSend: (mode: String) -> Unit,
    onAbort: () -> Unit,
    onRefreshModels: (suspend () -> Result<Int>)? = null,
    orchestratorSummary: String? = null,
    onOpenOrchestratorSettings: (() -> Unit)? = null,
    /** Antigravity 会话的 ACP 模式（default / accept-edits / auto / plan）。 */
    agyModes: List<AgyModeInfo> = emptyList(),
    agySandboxAvailable: Boolean = true,
    agyMode: String? = null,
    pendingAgyMode: String? = null,
    onSelectAgyMode: ((String) -> Unit)? = null,
    /** 权限策略：follow / auto / ask。 */
    agyPermission: String = "follow",
    pendingAgyPermission: String? = null,
    onSelectAgyPermission: ((String) -> Unit)? = null,
    driver: String = "pi",
    supportsSteering: Boolean = true,
    followUpBehavior: String = "steer",
    agyQuota: AgyAccountQuota? = null,
    onOpenAgyQuota: (() -> Unit)? = null,
    quotaDrawerExpanded: Boolean = false,
    canCompact: Boolean = true,
    compactBeforeSendArmed: Boolean = false,
    onToggleCompactBeforeSend: (() -> Unit)? = null,
    enterBehavior: String = "send",
    resizeImageAttachments: Boolean = true,
    voiceConfig: VoiceConfig = VoiceConfig(),
    stashedDraftCount: Int = 0,
    onStashCurrentDraft: (() -> Unit)? = null,
    onOpenStashSheet: (() -> Unit)? = null,
    onOpenWebParse: ((prefillUrl: String?) -> Unit)? = null,
    horizontalMarginOverrideDp: Dp? = null,
    bottomMarginOverrideDp: Dp? = null,
    /** t3code 风格贴合式顶部抽屉栈（环境通知 / 待发队列 / 极简审批与问答），自然贴合在悬浮输入框顶边。 */
    attachedTopContent: (@Composable () -> Unit)? = null,
    /** 输出临时附件弹出层带来的额外高度（px），便于外层扣除以避免抬高聊天窗口。 */
    attachOverlayExtraHeightOut: IntArray? = null,
    /** 递增时收起附件弹出层（例如点击聊天列表空白处）。 */
    dismissAttachDrawerNonce: Int = 0,
    /** t3code 风格：直接嵌入输入框空白态的下一步幽灵建议与物理键帽（点击填入，长按直发）。 */
    promptSuggestions: List<NextStepSuggestion> = emptyList(),
    promptSuggestionKey: String? = null,
    onSendPromptSuggestion: ((String) -> Unit)? = null,
) {
    // Reading the editor state here keeps every keystroke inside the composer's own scope.
    val text by textState

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showModelPicker by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }
    var showPermissionMenu by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var isInputFocused by remember { mutableStateOf(false) }
    var atSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSlashMenu by remember { mutableStateOf(false) }
    var activeUploadBatches by remember { mutableIntStateOf(0) }
    var uploadingTotal by remember { mutableIntStateOf(0) }
    var uploadingDone by remember { mutableIntStateOf(0) }
    val uploading = uploadingTotal > 0
    var dismissedComposerUrl by remember { mutableStateOf<String?>(null) }
    val runningSendModes = remember(supportsSteering, followUpBehavior) {
        resolveRunningSendModes(supportsSteering = supportsSteering, followUpBehavior = followUpBehavior)
    }
    val latestRunningSendModes by androidx.compose.runtime.rememberUpdatedState(runningSendModes)
    val latestResizeImageAttachments by androidx.compose.runtime.rememberUpdatedState(resizeImageAttachments)

    LaunchedEffect(dismissAttachDrawerNonce) {
        if (dismissAttachDrawerNonce > 0) {
            showAttachMenu = false
        }
    }

    val handleUrisPicked: (List<Uri>) -> Unit = { uris ->
        val uniqueUris = uris.distinct()
        if (uniqueUris.isNotEmpty()) {
            scope.launch {
                activeUploadBatches++
                uploadingTotal += uniqueUris.size
                var successCount = 0
                var tooLargeCount = 0
                var emptyCount = 0
                var readFailCount = 0
                var uploadFailCount = 0
                try {
                    for (uri in uniqueUris) {
                        val outcome = runCatching {
                            val prepared = withContext(Dispatchers.IO) {
                                val cr = context.contentResolver
                                var name = "attachment"
                                var reportedSize = -1L
                                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                                    if (c.moveToFirst()) {
                                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                        if (nameIdx >= 0) name = c.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: name
                                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) reportedSize = c.getLong(sizeIdx)
                                    }
                                }
                                if (reportedSize > MAX_CLIENT_ATTACHMENT_BYTES) {
                                    return@withContext PickedAttachmentReadResult.TooLarge
                                }
                                val stream = cr.openInputStream(uri)
                                    ?: return@withContext PickedAttachmentReadResult.ReadFailed
                                var exceeded = false
                                val bytes = stream.use { input ->
                                    val out = ByteArrayOutputStream()
                                    val buf = ByteArray(16 * 1024)
                                    var total = 0L
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n <= 0) break
                                        total += n
                                        if (total > MAX_CLIENT_ATTACHMENT_BYTES) {
                                            exceeded = true
                                            return@use null
                                        }
                                        out.write(buf, 0, n)
                                    }
                                    out.toByteArray()
                                }
                                if (exceeded) return@withContext PickedAttachmentReadResult.TooLarge
                                if (bytes == null) return@withContext PickedAttachmentReadResult.ReadFailed
                                if (bytes.isEmpty()) return@withContext PickedAttachmentReadResult.Empty
                                val rawMime = resolveAttachmentMimeType(name, cr.getType(uri))
                                val resizedPayload = maybeResizeImageAttachmentBytes(
                                    bytes = bytes,
                                    mimeType = rawMime,
                                    resizeEnabled = latestResizeImageAttachments,
                                )
                                val finalName = if (
                                    resizedPayload.resized &&
                                    resizedPayload.mimeType == "image/jpeg" &&
                                    (name.endsWith(".heic", ignoreCase = true) || name.endsWith(".heif", ignoreCase = true))
                                ) {
                                    name.substringBeforeLast('.') + ".jpg"
                                } else {
                                    name
                                }
                                val b64 = Base64.encodeToString(resizedPayload.bytes, Base64.NO_WRAP)
                                PickedAttachmentReadResult.Ready(
                                    name = finalName,
                                    mime = resizedPayload.mimeType,
                                    base64 = b64,
                                )
                            }
                            when (prepared) {
                                PickedAttachmentReadResult.TooLarge -> tooLargeCount++
                                PickedAttachmentReadResult.Empty -> emptyCount++
                                PickedAttachmentReadResult.ReadFailed -> readFailCount++
                                is PickedAttachmentReadResult.Ready -> {
                                    val ref = onUploadAttachment(prepared.name, prepared.mime, prepared.base64)
                                    if (ref != null) {
                                        onAddAttachment(ref)
                                        successCount++
                                    } else {
                                        uploadFailCount++
                                    }
                                }
                            }
                        }
                        if (outcome.isFailure) {
                            readFailCount++
                        }
                        uploadingDone++
                    }
                    formatBatchAttachmentUploadError(
                        BatchAttachmentUploadStats(
                            totalCount = uniqueUris.size,
                            successCount = successCount,
                            tooLargeCount = tooLargeCount,
                            emptyCount = emptyCount,
                            readFailCount = readFailCount,
                            uploadFailCount = uploadFailCount,
                        ),
                    )?.let { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    activeUploadBatches = (activeUploadBatches - 1).coerceAtLeast(0)
                    if (activeUploadBatches == 0) {
                        uploadingTotal = 0
                        uploadingDone = 0
                    }
                }
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_MULTI_PICK_ATTACHMENTS),
        handleUrisPicked,
    )
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), handleUrisPicked)
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), handleUrisPicked)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), handleUrisPicked)
    val voiceHandle = rememberVoiceInputHandle(
        config = voiceConfig,
        onCommitText = { spoken, autoSend ->
            val merged = VoiceTextMerger.merge(textState.value, spoken)
            onTextChange(merged)
            if (autoSend && merged.isNotBlank()) {
                onSend(if (isRunning) latestRunningSendModes.primarySendMode else "auto")
            }
        },
    )
    val voiceState by voiceHandle.state

    // Detect '/' (or fullwidth '／' from Chinese IME) trigger at tail of input
    val slashQuery = remember(text) {
        if ((text.startsWith("/") || text.startsWith("／")) && !text.contains(' ') && !text.contains('\n')) {
            text.drop(1).lowercase(Locale.US)
        } else {
            null
        }
    }
    val isAgyComposer = driver == "agy" || agyModes.isNotEmpty()
    val matchedCommands = remember(slashQuery, commands, canCompact, showSlashMenu, isAgyComposer) {
        if (slashQuery == null && !showSlashMenu) emptyList()
        else mergeComposerSlashCommands(
            commands = commands,
            canCompact = canCompact,
            query = slashQuery,
            isAgyThread = isAgyComposer,
        )
    }

    val currentModelObj = remember(provider, modelId, models) {
        findMatchingModelDescriptor(models = models, provider = provider, modelId = modelId)
    }
    val cleanModelTitle = remember(currentModelObj, provider, modelId) {
        when {
            currentModelObj != null -> formatCleanModelName(currentModelObj.name, currentModelObj.id)
            !modelId.isNullOrBlank() -> formatCleanModelName(
                stripModelThinkingSuffix(modelId) ?: modelId,
                stripModelThinkingSuffix(modelId) ?: modelId,
            )
            else -> "选择模型"
        }
    }

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val isY2kWindow = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
    val activeComposerPack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val composerTokens = activeComposerPack?.layoutTokens
    val dslComp = activeComposerPack?.layoutDsl?.chat?.composer
    val isBentoComposer = composerTokens?.useBentoStudio == true
    val useStructuredComposer = isBentoComposer || dslComp != null
    val isGlassMinimalDsl = dslComp != null &&
        dslComp.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS &&
        dslComp.headerStyle != dev.keycode.app.ui.theme.DslComposerHeaderStyle.Y2K_WINDOW_BAR
    val isT3MinimalComposer = !isBentoComposer && !isY2kWindow &&
        (dslComp == null || dslComp.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT || isGlassMinimalDsl)
    val isT3MobileResting = isT3MinimalComposer &&
        !isInputFocused &&
        text.isEmpty() &&
        pendingAttachments.isEmpty() &&
        pendingCitations.isEmpty() &&
        !voiceState.isActive &&
        !showSlashMenu &&
        stashedDraftCount == 0
    val composerCornerDp = when {
        dslComp != null -> dslComp.cornerDp.dp
        isBentoComposer -> composerTokens.composerCornerDp.dp
        isY2kWindow -> 20.dp
        else -> (composerTokens?.composerCornerDp ?: 22).dp
    }
    val composerShape = RoundedCornerShape(composerCornerDp)
    val keyCorner = if (dslComp != null) dslComp.keyCornerDp.dp else 9.dp
    val keyHeight = if (dslComp != null) dslComp.keyHeightDp.dp else 30.dp
    val toolChipShape = if (useStructuredComposer) RoundedCornerShape(keyCorner) else if (isY2kWindow) RoundedCornerShape(10.dp) else CircleShape
    val actionOrbShape = if (dslComp != null) {
        if (dslComp.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.CIRCLE_ORB) CircleShape else RoundedCornerShape(keyCorner)
    } else if (isBentoComposer) {
        RoundedCornerShape(9.dp)
    } else if (isY2kWindow) {
        RoundedCornerShape(13.dp)
    } else {
        CircleShape
    }
    val composerHorizontalMargin = horizontalMarginOverrideDp ?: (composerTokens?.composerHorizontalMarginDp ?: 10).dp
    val composerBottomMargin = bottomMarginOverrideDp ?: (composerTokens?.composerBottomMarginDp ?: 10).dp
    val showSlashAutocomplete = matchedCommands.isNotEmpty() && (slashQuery != null || showSlashMenu)
    val showAtAutocomplete = !showSlashAutocomplete && atSuggestions.isNotEmpty()
    val hasCacheTelemetry =
        contextStats.turnCachedTokens > 0 ||
            contextStats.totalCachedTokens > 0 ||
            contextStats.turnCacheHitRate > 0.0 ||
            contextStats.cumulativeCacheHitRate > 0.0
    val showTopTelemetryHeader =
        !voiceState.isActive &&
            dslComp?.headerStyle != dev.keycode.app.ui.theme.DslComposerHeaderStyle.NONE &&
            (onOpenAgyQuota != null || contextStats.contextTokens > 0 || contextStats.contextPercent > 0.0 || hasCacheTelemetry)
    val showBottomBareTelemetry = showTopTelemetryHeader && isT3MinimalComposer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 阻断悬浮输入舱（含四周外边距、卡片内部留白及底部遥测条）的触摸事件向下穿透至底层聊天列表，
            // 避免滚动后点击上下文/缓存或边缘缝隙时误触底层消息的复制、回退或长按操作。
            .pointerInput(Unit) {}
            .padding(
                start = composerHorizontalMargin,
                top = 0.dp,
                end = composerHorizontalMargin,
                bottom = if (showBottomBareTelemetry) 0.dp else composerBottomMargin,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Independent Floating 22dp Liquid Glass Autocomplete Popover (8dp gap above Composer)
        AnimatedVisibility(
            visible = showSlashAutocomplete || showAtAutocomplete,
            enter = expandVertically(animationSpec = MotionTokens.SheetExpandSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            if (showSlashAutocomplete) {
                val slashTitle = if (matchedCommands.size > 10) {
                    "斜杠快捷指令 · ${matchedCommands.size}"
                } else {
                    "斜杠快捷指令"
                }
                AutocompleteCard(
                    title = slashTitle,
                    iconRes = R.drawable.ic_kc_terminal,
                    items = matchedCommands.map { cmd ->
                        val pluginPrefix = cmd.source.takeIf { it.startsWith("plugin:") }?.removePrefix("plugin:")
                        val sub = if (!pluginPrefix.isNullOrBlank()) "[$pluginPrefix] ${cmd.description}" else cmd.description
                        "/${cmd.name}" to sub
                    },
                    onPick = { picked ->
                        showSlashMenu = false
                        onTextChange(if (picked in INSTANT_SLASH_COMMANDS) picked else "$picked ")
                    },
                    onDismiss = { showSlashMenu = false },
                )
            } else if (showAtAutocomplete) {
                AutocompleteCard(
                    title = "引用工作区文件",
                    iconRes = R.drawable.ic_kc_file_code,
                    items = atSuggestions.map { it to "工作区文件" },
                    onPick = { picked ->
                        val lastAt = text.lastIndexOf('@')
                        val next = if (lastAt != -1) {
                            "${text.substring(0, lastAt)}@$picked "
                        } else {
                            "$text@$picked "
                        }
                        onTextChange(next)
                        atSuggestions = emptyList()
                    },
                    onDismiss = { atSuggestions = emptyList() },
                )
            }
        }

        // Floating Liquid Glass Voice Live Transcript / Gesture Hint Island
        VoiceFloatingPreviewIsland(
            voiceState = voiceState,
            engineMode = voiceConfig.engine,
            onRetry = { voiceHandle.retryTranscription() },
            onDismiss = { voiceHandle.cancel() },
        )

        // THE LIQUID GLASS COMPOSER (V1 Integrated Telemetry Header + Input + Action Rail, skeleton-aware)
        // 用非可观测坐标引用保存 LayoutCoordinates：转场滑入/IME 动画零重组，下拉菜单实际展开与定位时按需读取最新窗口坐标。
        val composerBoundsHolder = remember { ComposerBoundsHolder() }
        val composerBoundsProvider: () -> IntRect = remember(composerBoundsHolder) {
            {
                val c = composerBoundsHolder.coords
                if (c != null && c.isAttached) {
                    val pos = c.positionInWindow()
                    val left = pos.x.roundToInt()
                    val top = pos.y.roundToInt()
                    IntRect(left, top, left + c.size.width, top + c.size.height)
                } else {
                    IntRect.Zero
                }
            }
        }
        val menuHorizontalEdgeMargin = if (composerHorizontalMargin > 12.dp) composerHorizontalMargin else 12.dp
        LaunchedEffect(voiceState.isActive, showSlashAutocomplete, showAtAutocomplete) {
            if (voiceState.isActive || showSlashAutocomplete || showAtAutocomplete) {
                showAttachMenu = false
            }
        }
        val showAttachDrawer = showAttachMenu && !voiceState.isActive && !showSlashAutocomplete && !showAtAutocomplete
        val showAttachedTop = attachedTopContent != null && !voiceState.isActive && !showSlashAutocomplete && !showAtAutocomplete
        val drawerMotionScheduler = LocalMotionScheduler.current
        LaunchedEffect(showAttachDrawer) {
            drawerMotionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
        }
        Column(modifier = Modifier.fillMaxWidth()) {
        ComposerAttachedSurfaceHost(
            hasAttachedTop = showAttachedTop,
            tuckOverlapDp = 14.dp,
            overlayExtraHeightOut = attachOverlayExtraHeightOut,
            overlayTop = {
                AnimatedVisibility(
                    visible = showAttachDrawer,
                    enter = expandVertically(
                        expandFrom = Alignment.Bottom,
                        animationSpec = MotionTokens.SheetExpandSpring,
                    ) + fadeIn(MotionTokens.FadeTween),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Bottom,
                        animationSpec = MotionTokens.SheetCollapseSpring,
                    ) + fadeOut(MotionTokens.ExitFadeTween),
                ) {
                    ComposerAttachmentDrawer(
                        hasText = text.isNotBlank(),
                        stashedDraftCount = stashedDraftCount,
                        horizontalInsetDp = if (showAttachedTop) 10.dp else 4.dp,
                        onPickImage = {
                            showAttachMenu = false
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onPickPdf = {
                            showAttachMenu = false
                            pdfPicker.launch(arrayOf("application/pdf"))
                        },
                        onPickMedia = {
                            showAttachMenu = false
                            mediaPicker.launch(arrayOf("audio/*", "video/*"))
                        },
                        onPickFile = {
                            showAttachMenu = false
                            filePicker.launch(arrayOf("*/*"))
                        },
                        onInsertAt = {
                            showAttachMenu = false
                            onTextChange("$text@")
                            scope.launch { atSuggestions = onSearchFiles("").take(8) }
                        },
                        onInsertSlash = {
                            showAttachMenu = false
                            if (!text.startsWith("/")) onTextChange("/$text")
                            showSlashMenu = true
                        },
                        onOpenWebParse = onOpenWebParse?.let { cb ->
                            {
                                showAttachMenu = false
                                cb(extractFirstHttpUrl(text))
                            }
                        },
                        onStashDraft = if (onStashCurrentDraft != null && text.isNotBlank()) {
                            {
                                showAttachMenu = false
                                onStashCurrentDraft()
                            }
                        } else {
                            null
                        },
                        onOpenStashSheet = onOpenStashSheet?.let { cb ->
                            {
                                showAttachMenu = false
                                cb()
                            }
                        },
                        onDismiss = { showAttachMenu = false },
                    )
                }
            },
            attachedTop = {
                if (showAttachedTop) {
                    attachedTopContent?.invoke()
                }
            },
            composerBody = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    composerBoundsHolder.coords = coords
                }
                .then(
                    when {
                        dslComp != null -> Modifier.dslSurface(
                            kind = dslComp.surface,
                            cornerDp = composerCornerDp,
                            bgColor = when {
                                dslComp.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT && !dark -> palette.canvas
                                dslComp.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS -> palette.composer
                                else -> palette.card
                            },
                            borderColor = resolveDslToneColor(dslComp.bezelTone, palette, activeComposerPack, dark),
                            innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                            dark = dark,
                            focused = isInputFocused || voiceState.isActive,
                            isComposer = true,
                        )
                        isBentoComposer -> Modifier.bentoDoubleBezelSurface(
                            cornerDp = composerCornerDp,
                            bgColor = palette.card,
                            outerBorderColor = bentoPrimaryBezelColor(dark, palette.border),
                            innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                            borderWidthDp = 1.5.dp,
                        )
                        else -> Modifier.liquidGlassComposer(
                            shape = composerShape,
                            focused = isInputFocused || voiceState.isActive,
                            dark = dark,
                            baseColor = palette.composer,
                        )
                    },
                )
                .then(
                    if (composerTokens?.composerLeftAccentRail == true || composerTokens?.composerTopAccentHairline == true) {
                        Modifier.drawWithContent {
                            drawContent()
                            if (composerTokens.composerLeftAccentRail) {
                                val railW = 3.dp.toPx()
                                val insetY = 8.dp.toPx().coerceAtMost(size.height * 0.25f)
                                drawLine(
                                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                        listOf(
                                            palette.accent.copy(alpha = 0.90f),
                                            palette.accent.copy(alpha = 0.40f),
                                        ),
                                    ),
                                    start = androidx.compose.ui.geometry.Offset(railW * 0.5f, insetY),
                                    end = androidx.compose.ui.geometry.Offset(railW * 0.5f, size.height - insetY),
                                    strokeWidth = railW,
                                    cap = StrokeCap.Round,
                                )
                            } else if (composerTokens.composerTopAccentHairline) {
                                val stripeH = 1.8.dp.toPx()
                                val insetX = (size.width * 0.14f).coerceAtMost(42.dp.toPx())
                                drawLine(
                                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            0.5f to palette.accent.copy(alpha = 0.55f),
                                            1f to Color.Transparent,
                                        ),
                                        startX = insetX,
                                        endX = size.width - insetX,
                                    ),
                                    start = androidx.compose.ui.geometry.Offset(insetX, stripeH * 0.6f),
                                    end = androidx.compose.ui.geometry.Offset(size.width - insetX, stripeH * 0.6f),
                                    strokeWidth = stripeH,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
        ) {
            if (!useStructuredComposer) {
                ThemePackComposerBackgroundLayer(
                    shape = composerShape,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(composerShape),
                verticalArrangement = Arrangement.Top,
            ) {
                if (showTopTelemetryHeader && !isT3MinimalComposer) {
                    ComposerTopTelemetryHeader(
                        dark = dark,
                        modelId = modelId,
                        agyQuota = agyQuota,
                        onOpenAgyQuota = onOpenAgyQuota,
                        quotaDrawerExpanded = quotaDrawerExpanded,
                        contextStats = contextStats,
                        isCompacting = isCompacting,
                        onOpenContextSheet = onOpenContextSheet,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 14.dp,
                            end = 10.dp,
                            top = if (isT3MobileResting) 9.dp else if (showTopTelemetryHeader && !isT3MinimalComposer) 8.dp else 10.dp,
                            bottom = if (isT3MobileResting) 6.dp else 7.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isT3MobileResting) 4.dp else 5.dp),
                ) {
            // Row 1: Inline Attachments Strip + Borderless Expanding Input Area
            if (!voiceState.isActive) {
                ComposerEditorRow(
                    text = text,
                    onTextChange = onTextChange,
                    isRunning = isRunning,
                    runningSendModes = runningSendModes,
                    enterBehavior = enterBehavior,
                    isT3MobileResting = isT3MobileResting,
                    activeComposerPack = activeComposerPack,
                    pendingCitations = pendingCitations,
                    onRemoveCitation = onRemoveCitation,
                    onUpdateCitation = onUpdateCitation,
                    pendingAttachments = pendingAttachments,
                    onAnnotateAttachment = onAnnotateAttachment,
                    onPreviewAttachment = onPreviewAttachment,
                    onRemoveAttachment = onRemoveAttachment,
                    uploading = uploading,
                    uploadingDone = uploadingDone,
                    uploadingTotal = uploadingTotal,
                    dismissedComposerUrl = dismissedComposerUrl,
                    onDismissComposerUrl = { dismissedComposerUrl = it },
                    onOpenWebParse = onOpenWebParse,
                    onSearchFiles = onSearchFiles,
                    onAtSuggestionsChange = { atSuggestions = it },
                    onInputFocusChange = { isInputFocused = it },
                    onSend = onSend,
                    scope = scope,
                    promptSuggestions = if (
                        !isRunning &&
                        !isCompacting &&
                        !voiceState.isActive &&
                        pendingAttachments.isEmpty() &&
                        pendingCitations.isEmpty()
                    ) {
                        promptSuggestions
                    } else {
                        emptyList()
                    },
                    promptSuggestionKey = promptSuggestionKey,
                    onSendPromptSuggestion = onSendPromptSuggestion,
                )
            }

            // Row 2: Single Bottom Control Rail
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (voiceState.isActive) {
                    VoiceInlineBarCenter(
                        voiceState = voiceState,
                        onCancel = { voiceHandle.cancel() },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ComposerLeftToolStrip(
                        dark = dark,
                        isT3MinimalComposer = isT3MinimalComposer,
                        useStructuredComposer = useStructuredComposer,
                        isY2kWindow = isY2kWindow,
                        dslComp = dslComp,
                        keyHeight = keyHeight,
                        toolChipShape = toolChipShape,
                        showAttachMenu = showAttachMenu,
                        onToggleAttachMenu = { showAttachMenu = !showAttachMenu },
                        stashedDraftCount = stashedDraftCount,
                        onOpenStashSheet = onOpenStashSheet,
                        models = models,
                        provider = provider,
                        modelId = modelId,
                        cleanModelTitle = cleanModelTitle,
                        thinkingLevel = thinkingLevel,
                        availableThinkingLevels = availableThinkingLevels,
                        driver = driver,
                        onOpenModelPicker = {
                            showAttachMenu = false
                            showModelPicker = true
                        },
                        agyModes = agyModes,
                        agySandboxAvailable = agySandboxAvailable,
                        agyMode = agyMode,
                        pendingAgyMode = pendingAgyMode,
                        onSelectAgyMode = onSelectAgyMode,
                        showModeMenu = showModeMenu,
                        onShowModeMenuChange = { showModeMenu = it },
                        agyPermission = agyPermission,
                        pendingAgyPermission = pendingAgyPermission,
                        onSelectAgyPermission = onSelectAgyPermission,
                        showPermissionMenu = showPermissionMenu,
                        onShowPermissionMenuChange = { showPermissionMenu = it },
                        composerBoundsProvider = composerBoundsProvider,
                        menuHorizontalEdgeMargin = menuHorizontalEdgeMargin,
                        modifier = Modifier.weight(1f),
                    )
                }

                ComposerRightActionCluster(
                    dark = dark,
                    voiceState = voiceState,
                    voiceHandle = voiceHandle,
                    hasContent = text.isNotBlank() || pendingAttachments.isNotEmpty() || pendingCitations.isNotEmpty(),
                    isRunning = isRunning,
                    isCompacting = isCompacting,
                    canCompact = canCompact,
                    runningSendModes = runningSendModes,
                    contextStats = contextStats,
                    compactBeforeSendArmed = compactBeforeSendArmed,
                    onToggleCompactBeforeSend = onToggleCompactBeforeSend,
                    isT3MinimalComposer = isT3MinimalComposer,
                    useStructuredComposer = useStructuredComposer,
                    isY2kWindow = isY2kWindow,
                    dslComp = dslComp,
                    activeComposerPack = activeComposerPack,
                    keyHeight = keyHeight,
                    actionOrbShape = actionOrbShape,
                    isBentoComposer = isBentoComposer,
                    onSend = onSend,
                    onAbort = onAbort,
                )
            }
                } // end inner input+rail Column
            } // end clipped composer Column
        } // end composer Box
            },
        ) // end ComposerAttachedSurfaceHost

        // t3code ComposerSurface.ContextStrip: 独立透明微字遥测行置于卡片下方，让输入舱轻薄如悬浮卡
        if (showBottomBareTelemetry) {
            ComposerTopTelemetryHeader(
                dark = dark,
                modelId = modelId,
                agyQuota = agyQuota,
                onOpenAgyQuota = onOpenAgyQuota,
                quotaDrawerExpanded = quotaDrawerExpanded,
                contextStats = contextStats,
                isCompacting = isCompacting,
                onOpenContextSheet = onOpenContextSheet,
                bareStrip = true,
                bareBottomPaddingDp = composerBottomMargin,
            )
        } else if (!voiceState.isActive && hasCacheTelemetry) {
            // 非极简主题（Bento / Y2K / 玻璃）：在输入框底部右侧贴合展示带 TTL 细条的缓存命中率微章
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CacheHitRatePill(
                    contextStats = contextStats,
                    isBento = isBentoComposer,
                    isY2k = isY2kWindow,
                    showStatusText = true,
                    onClick = onOpenContextSheet,
                )
            }
        }
        } // end peek+composer Column
    }

    if (showModelPicker) {
        ModelPickerSheet(
            models = models,
            selectedProvider = provider,
            selectedModelId = modelId,
            onPick = { m ->
                showModelPicker = false
                onSelectModel(m)
            },
            driver = driver,
            thinkingLevel = thinkingLevel,
            thinkingLevels = availableThinkingLevels,
            onSelectThinking = onSelectThinking,
            agyModes = agyModes,
            agySandboxAvailable = agySandboxAvailable,
            agyMode = pendingAgyMode ?: agyMode,
            onSelectAgyMode = onSelectAgyMode,
            agyPermission = pendingAgyPermission ?: agyPermission,
            onSelectAgyPermission = onSelectAgyPermission,
            onRefreshModels = onRefreshModels,
            orchestratorSummary = orchestratorSummary,
            onOpenOrchestratorSettings = onOpenOrchestratorSettings,
            onDismiss = { showModelPicker = false },
        )
    }
}

@Composable
private fun ComposerEditorRow(
    text: String,
    onTextChange: (String) -> Unit,
    isRunning: Boolean,
    runningSendModes: RunningSendModes,
    enterBehavior: String,
    isT3MobileResting: Boolean,
    activeComposerPack: ActiveThemePackState?,
    pendingCitations: List<PendingCitation>,
    onRemoveCitation: ((String) -> Unit)?,
    onUpdateCitation: ((PendingCitation) -> Unit)?,
    pendingAttachments: List<AttachmentRef>,
    onAnnotateAttachment: ((AttachmentRef) -> Unit)?,
    onPreviewAttachment: ((AttachmentRef) -> Unit)?,
    onRemoveAttachment: (String) -> Unit,
    uploading: Boolean,
    uploadingDone: Int,
    uploadingTotal: Int,
    dismissedComposerUrl: String?,
    onDismissComposerUrl: (String) -> Unit,
    onOpenWebParse: ((prefillUrl: String?) -> Unit)?,
    onSearchFiles: suspend (String) -> List<String>,
    onAtSuggestionsChange: (List<String>) -> Unit,
    onInputFocusChange: (Boolean) -> Unit,
    onSend: (mode: String) -> Unit,
    scope: CoroutineScope,
    promptSuggestions: List<NextStepSuggestion> = emptyList(),
    promptSuggestionKey: String? = null,
    onSendPromptSuggestion: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val editorContext = LocalContext.current
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var suggestionIdx by remember(promptSuggestionKey, promptSuggestions.size) { mutableIntStateOf(0) }
    var suggestionSwipeDir by remember(promptSuggestionKey) { mutableIntStateOf(1) }
    var dismissedSuggestionKey by remember { mutableStateOf<String?>(null) }
    val currentSuggestionScopeKey = promptSuggestionKey ?: "__current__"
    val activeSuggestion = if (
        promptSuggestions.isNotEmpty() &&
        dismissedSuggestionKey != currentSuggestionScopeKey
    ) {
        promptSuggestions[suggestionIdx.mod(promptSuggestions.size)]
    } else {
        null
    }
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(text.length)))
    }
    val effectiveTextFieldValue = if (text == textFieldValue.text) {
        textFieldValue
    } else {
        TextFieldValue(text = text, selection = TextRange(text.length))
    }
    SideEffect {
        if (textFieldValue.text != text) {
            textFieldValue = effectiveTextFieldValue
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                inputFocus.requestFocus()
                keyboard?.show()
            },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (pendingCitations.isNotEmpty() || pendingAttachments.isNotEmpty() || uploading) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (cite in pendingCitations) {
                    ComposerCitationChip(
                        citation = cite,
                        onRemove = { onRemoveCitation?.invoke(cite.id) },
                        onUpdate = onUpdateCitation,
                    )
                }
                if (uploading) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 1.8.dp,
                            color = palette.onAccentSoft,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (uploadingTotal > 1) {
                                "上传中 ${minOf(uploadingDone + 1, uploadingTotal)}/$uploadingTotal…"
                            } else {
                                "上传中…"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.onAccentSoft,
                        )
                    }
                }
                for (att in pendingAttachments) {
                    val kind = classifyAttachmentMedia(att)
                    val isImage = kind == AttachmentMediaKind.IMAGE
                    val canAnnotate = isImage && onAnnotateAttachment != null
                    val canPreview = onPreviewAttachment != null
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.cardAlt.copy(alpha = 0.85f))
                            .then(
                                when {
                                    canAnnotate -> Modifier.clickable { onAnnotateAttachment?.invoke(att) }
                                    canPreview -> Modifier.clickable { onPreviewAttachment?.invoke(att) }
                                    else -> Modifier
                                },
                            )
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = attachmentMediaIcon(kind),
                            contentDescription = attachmentMediaBadgeLabel(kind),
                            tint = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = att.name,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (att.sizeBytes > 0) {
                            Text(
                                text = formatBytes(att.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        }
                        if (canAnnotate) {
                            Text(
                                text = "圈注",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        } else if (canPreview && kind != AttachmentMediaKind.OTHER) {
                            Text(
                                text = attachmentMediaBadgeLabel(kind),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "移除附件",
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onRemoveAttachment(att.id) },
                            tint = palette.mutedText,
                        )
                    }
                }
            }
        }

        val detectedComposerUrl = remember(text) { extractFirstHttpUrl(text) }
        if (onOpenWebParse != null &&
            detectedComposerUrl != null &&
            detectedComposerUrl != dismissedComposerUrl &&
            !text.trimStart().let { it.startsWith("/parse") || it.startsWith("／parse") }
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.accentSoft)
                    .border(0.6.dp, palette.accent.copy(alpha = 0.35f), CircleShape)
                    .clickable { onOpenWebParse(detectedComposerUrl) }
                    .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                KcIcon(resId = R.drawable.ic_kc_globe, size = 13.dp, tint = palette.accent)
                Text(
                    text = "解析网页 · ${formatCompactUrlHostPath(detectedComposerUrl, 26)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
                    color = palette.onAccentSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "忽略网页解析提示",
                    tint = palette.mutedText,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onDismissComposerUrl(detectedComposerUrl) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 28.dp)
                    .heightIn(max = 122.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        inputFocus.requestFocus()
                        keyboard?.show()
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                val canSend = text.isNotBlank() || pendingAttachments.isNotEmpty() || pendingCitations.isNotEmpty()
                val isSendOnEnter = enterBehavior == "send"
                val showQuickClear = text.length >= 24 || text.contains('\n')
                val haptic = LocalHapticFeedback.current
                val acceptActiveSuggestion: () -> Unit = {
                    activeSuggestion?.let { sug ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val accepted = sug.prompt
                        textFieldValue = TextFieldValue(
                            text = accepted,
                            selection = TextRange(accepted.length),
                        )
                        onTextChange(accepted)
                        inputFocus.requestFocus()
                        keyboard?.show()
                    }
                }

                BasicTextField(
                    value = effectiveTextFieldValue,
                    onValueChange = { nextValue ->
                        textFieldValue = nextValue
                        val next = nextValue.text
                        if (next != text) {
                            onTextChange(next)
                        }
                        val atIdx = next.lastIndexOf('@')
                        if (atIdx != -1 && (atIdx == 0 || next[atIdx - 1].isWhitespace())) {
                            val after = next.substring(atIdx + 1)
                            if (!after.contains(' ') && !after.contains('\n')) {
                                scope.launch {
                                    onAtSuggestionsChange(onSearchFiles(after).take(8))
                                }
                            } else {
                                onAtSuggestionsChange(emptyList())
                            }
                        } else {
                            onAtSuggestionsChange(emptyList())
                        }
                    },
                    maxLines = if (isT3MobileResting) 1 else 6,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = palette.foreground,
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = if (showQuickClear) 28.dp else 0.dp)
                        .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                        .defaultMinSize(minHeight = 30.dp)
                        .focusRequester(inputFocus)
                        .onFocusChanged { onInputFocusChange(it.isFocused) }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && text.isEmpty() && activeSuggestion != null) {
                                when {
                                    event.key == Key.Tab && !event.isShiftPressed -> {
                                        acceptActiveSuggestion()
                                        return@onPreviewKeyEvent true
                                    }
                                    event.key == Key.Escape -> {
                                        dismissedSuggestionKey = currentSuggestionScopeKey
                                        return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                if (isSendOnEnter) {
                                    if (event.isShiftPressed) {
                                        false
                                    } else {
                                        if (canSend) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val altMode = runningSendModes.alternateSendMode
                                            if (isRunning && (event.isCtrlPressed || event.isMetaPressed) && altMode != null) {
                                                runningSendModes.alternateLabel?.let { label ->
                                                    Toast.makeText(editorContext, "单次切换：$label", Toast.LENGTH_SHORT).show()
                                                }
                                                onSend(altMode)
                                            } else {
                                                onSend(if (isRunning) runningSendModes.primarySendMode else "auto")
                                            }
                                        }
                                        true
                                    }
                                } else {
                                    if (event.isCtrlPressed || event.isMetaPressed) {
                                        if (canSend) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val altMode = runningSendModes.alternateSendMode
                                            if (isRunning && event.isShiftPressed && altMode != null) {
                                                runningSendModes.alternateLabel?.let { label ->
                                                    Toast.makeText(editorContext, "单次切换：$label", Toast.LENGTH_SHORT).show()
                                                }
                                                onSend(altMode)
                                            } else {
                                                onSend(if (isRunning) runningSendModes.primarySendMode else "auto")
                                            }
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                false
                            }
                        },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        autoCorrectEnabled = true,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Default,
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (canSend) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSend(if (isRunning) runningSendModes.primarySendMode else "auto")
                            }
                        },
                    ),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 30.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            innerTextField()
                            if (text.isEmpty()) {
                                if (activeSuggestion != null) {
                                    val density = LocalDensity.current
                                    val swipeThresholdPx = with(density) { 28.dp.toPx() }
                                    val suggestionRubberLimitPx = with(density) { 42.dp.toPx() }
                                    val suggestionDragX = remember(currentSuggestionScopeKey) { Animatable(0f) }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (promptSuggestions.size > 1) {
                                                    Modifier.pointerInput(currentSuggestionScopeKey, promptSuggestions.size) {
                                                        var rawDx = 0f
                                                        var seededStart = false
                                                        val velocityTracker = VelocityTracker()
                                                        detectHorizontalDragGestures(
                                                            onDragStart = {
                                                                rawDx = suggestionDragX.value
                                                                seededStart = false
                                                                velocityTracker.resetTracking()
                                                            },
                                                            onDragEnd = {
                                                                val vx = MotionPhysics.clampInitialVelocity(velocityTracker.calculateVelocity().x)
                                                                val curDx = suggestionDragX.value
                                                                val nextTriggered = MotionPhysics.shouldDismissWithVelocity(
                                                                    offsetPx = -curDx,
                                                                    velocityPxPerSec = -vx,
                                                                    distanceThresholdPx = swipeThresholdPx,
                                                                    velocityThresholdPxPerSec = 680f,
                                                                    minOffsetForFlingPx = 10f,
                                                                )
                                                                val prevTriggered = !nextTriggered && MotionPhysics.shouldDismissWithVelocity(
                                                                    offsetPx = curDx,
                                                                    velocityPxPerSec = vx,
                                                                    distanceThresholdPx = swipeThresholdPx,
                                                                    velocityThresholdPxPerSec = 680f,
                                                                    minOffsetForFlingPx = 10f,
                                                                )
                                                                if (nextTriggered) {
                                                                    suggestionSwipeDir = 1
                                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    suggestionIdx = (suggestionIdx + 1).mod(promptSuggestions.size)
                                                                    scope.launch { suggestionDragX.snapTo(0f) }
                                                                } else if (prevTriggered) {
                                                                    suggestionSwipeDir = -1
                                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    suggestionIdx = (suggestionIdx - 1).mod(promptSuggestions.size)
                                                                    scope.launch { suggestionDragX.snapTo(0f) }
                                                                } else {
                                                                    scope.launch {
                                                                        suggestionDragX.animateTo(
                                                                            targetValue = 0f,
                                                                            animationSpec = MotionTokens.GestureSnapBackSpring,
                                                                            initialVelocity = vx,
                                                                        )
                                                                    }
                                                                }
                                                            },
                                                            onDragCancel = {
                                                                scope.launch {
                                                                    suggestionDragX.animateTo(
                                                                        targetValue = 0f,
                                                                        animationSpec = MotionTokens.GestureSnapBackSpring,
                                                                    )
                                                                }
                                                            },
                                                        ) { change, dragAmount ->
                                                            change.consume()
                                                            if (!seededStart) {
                                                                seededStart = true
                                                                velocityTracker.addPosition(change.previousUptimeMillis, Offset(rawDx, 0f))
                                                            }
                                                            rawDx += dragAmount
                                                            velocityTracker.addPosition(change.uptimeMillis, Offset(rawDx, 0f))
                                                            val damped = MotionPhysics.rubberBandOffset(
                                                                rawOffsetPx = rawDx,
                                                                limitPx = suggestionRubberLimitPx,
                                                                coefficient = 0.78f,
                                                            )
                                                            scope.launch { suggestionDragX.snapTo(damped) }
                                                        }
                                                    }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .offset { IntOffset(suggestionDragX.value.roundToInt(), 0) }
                                                .graphicsLayer {
                                                    val p = (kotlin.math.abs(suggestionDragX.value) / suggestionRubberLimitPx).coerceIn(0f, 1f)
                                                    alpha = (1f - p * 0.35f).coerceIn(0.6f, 1f)
                                                },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(modifier = Modifier.weight(1f, fill = false)) {
                                                AnimatedContent(
                                                    targetState = activeSuggestion,
                                                    transitionSpec = {
                                                        val dir = suggestionSwipeDir
                                                        (fadeIn(tween(180)) + slideInHorizontally(tween(180)) { dir * (it / 8).coerceIn(10, 28) }) togetherWith
                                                            (fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { -dir * (it / 8).coerceIn(10, 28) })
                                                    },
                                                    label = "t3-ghost-suggestion",
                                                ) { sug ->
                                                    Text(
                                                        text = sug.prompt,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = palette.mutedText.copy(alpha = 0.78f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            T3InlineTabKeycap(
                                                onClick = acceptActiveSuggestion,
                                                onLongClick = onSendPromptSuggestion?.let { sendCb ->
                                                    {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        sendCb(activeSuggestion.prompt)
                                                    }
                                                },
                                            )
                                        }
                                        if (promptSuggestions.size > 1) {
                                            T3SuggestionMicroDots(
                                                count = promptSuggestions.size,
                                                activeIndex = suggestionIdx.mod(promptSuggestions.size),
                                                onCycle = {
                                                    suggestionSwipeDir = 1
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    suggestionIdx = (suggestionIdx + 1).mod(promptSuggestions.size)
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    val packHint = activeComposerPack?.effectiveComposerHint
                                    val runningHint = if (runningSendModes.primaryAction == "queue") {
                                        "输入消息加入待发队列…"
                                    } else {
                                        "输入指令引导当前任务…"
                                    }
                                    Text(
                                        text = if (isRunning) runningHint else (packHint ?: "向 Apsis 提问，输入 / 指令或 @ 文件…"),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    },
                )

                if (showQuickClear) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(palette.cardAlt.copy(alpha = 0.85f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTextChange("")
                                onAtSuggestionsChange(emptyList())
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空输入",
                            tint = palette.mutedText,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun T3InlineTabKeycap(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(5.dp)
    val borderColor = palette.foreground.copy(alpha = 0.14f)
    val bottomBevelColor = palette.foreground.copy(alpha = 0.22f)
    val glyphColor = palette.mutedText.copy(alpha = 0.85f)
    Box(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "采纳建议"
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(start = 7.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(18.dp)
                .clip(shape)
                .border(0.75.dp, borderColor, shape)
                .drawWithContent {
                    drawContent()
                    val stroke = 1.5.dp.toPx()
                    drawLine(
                        color = bottomBevelColor,
                        start = Offset(0f, size.height - stroke * 0.5f),
                        end = Offset(size.width, size.height - stroke * 0.5f),
                        strokeWidth = stroke,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(width = 11.dp, height = 9.dp)) {
                val strokeW = 1.25.dp.toPx()
                val cy = size.height * 0.5f
                val arrowEnd = size.width * 0.68f
                val headSpan = size.height * 0.28f
                drawLine(
                    color = glyphColor,
                    start = Offset(size.width * 0.10f, cy),
                    end = Offset(arrowEnd, cy),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                val chevron = Path().apply {
                    moveTo(arrowEnd - headSpan, cy - headSpan)
                    lineTo(arrowEnd, cy)
                    lineTo(arrowEnd - headSpan, cy + headSpan)
                }
                drawPath(
                    path = chevron,
                    color = glyphColor,
                    style = Stroke(
                        width = strokeW,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                drawLine(
                    color = glyphColor,
                    start = Offset(size.width * 0.90f, size.height * 0.18f),
                    end = Offset(size.width * 0.90f, size.height * 0.82f),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun T3SuggestionMicroDots(
    count: Int,
    activeIndex: Int,
    onCycle: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "切换建议"
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCycle,
            )
            .padding(start = 6.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
    ) {
        repeat(count.coerceAtMost(4)) { idx ->
            val isActive = idx == activeIndex
            val dotWidthState = animateDpAsState(
                targetValue = if (isActive) 10.dp else 3.5.dp,
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                label = "suggestion-dot-width",
            )
            val dotColorState = animateColorAsState(
                targetValue = palette.mutedText.copy(alpha = if (isActive) 0.55f else 0.22f),
                animationSpec = MotionTokens.ColorFadeTween,
                label = "suggestion-dot-color",
            )
            Spacer(
                modifier = Modifier
                    .height(3.5.dp)
                    .layout { measurable, constraints ->
                        val w = dotWidthState.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                        val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                        layout(placeable.width, placeable.height) {
                            placeable.placeRelative(0, 0)
                        }
                    }
                    .drawBehind {
                        val r = size.height * 0.5f
                        drawRoundRect(
                            color = dotColorState.value,
                            cornerRadius = CornerRadius(r, r),
                        )
                    },
            )
        }
    }
}

@Composable
private fun ComposerLeftToolStrip(
    dark: Boolean,
    isT3MinimalComposer: Boolean,
    useStructuredComposer: Boolean,
    isY2kWindow: Boolean,
    dslComp: DslComposerSpec?,
    keyHeight: Dp,
    toolChipShape: Shape,
    showAttachMenu: Boolean,
    onToggleAttachMenu: () -> Unit,
    stashedDraftCount: Int,
    onOpenStashSheet: (() -> Unit)?,
    models: List<ModelDescriptor>,
    provider: String?,
    modelId: String?,
    cleanModelTitle: String,
    thinkingLevel: String,
    availableThinkingLevels: List<String>,
    driver: String,
    onOpenModelPicker: () -> Unit,
    agyModes: List<AgyModeInfo>,
    agySandboxAvailable: Boolean,
    agyMode: String?,
    pendingAgyMode: String?,
    onSelectAgyMode: ((String) -> Unit)?,
    showModeMenu: Boolean,
    onShowModeMenuChange: (Boolean) -> Unit,
    agyPermission: String,
    pendingAgyPermission: String?,
    onSelectAgyPermission: ((String) -> Unit)?,
    showPermissionMenu: Boolean,
    onShowPermissionMenuChange: (Boolean) -> Unit,
    composerBoundsProvider: () -> IntRect,
    menuHorizontalEdgeMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Unified "+" Toggle Button (rotates 45° into × while attached drawer is open)
        val plusHaptic = LocalHapticFeedback.current
        val plusRotationState = animateFloatAsState(
            targetValue = if (showAttachMenu) 45f else 0f,
            animationSpec = MotionTokens.MicroSpring,
            label = "attach-plus-rotate",
        )
        Box(
            modifier = Modifier
                .size(if (isT3MinimalComposer) 28.dp else if (useStructuredComposer) keyHeight else if (isY2kWindow) 34.dp else 32.dp)
                .springPress(0.90f)
                .clip(if (isT3MinimalComposer) CircleShape else if (useStructuredComposer) toolChipShape else if (isY2kWindow) RoundedCornerShape(11.dp) else CircleShape)
                .background(
                    when {
                        showAttachMenu && isT3MinimalComposer -> palette.accent.copy(alpha = if (dark) 0.18f else 0.13f)
                        showAttachMenu -> palette.accent
                        isT3MinimalComposer -> Color.Transparent
                        useStructuredComposer -> palette.cardAlt
                        isY2kWindow -> palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.85f)
                        else -> palette.cardAlt.copy(alpha = 0.72f)
                    },
                )
                .then(
                    if (isT3MinimalComposer) {
                        Modifier
                    } else if (useStructuredComposer) {
                        Modifier.border(
                            1.dp,
                            if (showAttachMenu) palette.accent else palette.border,
                            toolChipShape,
                        )
                    } else if (isY2kWindow) {
                        Modifier.border(
                            1.1.dp,
                            if (showAttachMenu) Color.White.copy(alpha = 0.85f) else palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                            RoundedCornerShape(11.dp),
                        )
                    } else {
                        Modifier
                    },
                )
                .clickable {
                    plusHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleAttachMenu()
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(modifier = Modifier.graphicsLayer { rotationZ = plusRotationState.value }) {
                KcIcon(
                    resId = R.drawable.ic_kc_plus,
                    size = if (isT3MinimalComposer) 15.5.dp else 16.dp,
                    tint = when {
                        showAttachMenu && isT3MinimalComposer -> palette.accent
                        showAttachMenu -> palette.onAccent
                        isT3MinimalComposer -> palette.mutedText
                        else -> palette.secondaryText
                    },
                )
            }
        }

        if (onOpenStashSheet != null && stashedDraftCount > 0) {
            val stashSheetHaptic = LocalHapticFeedback.current
            Row(
                modifier = Modifier
                    .springPress(0.95f)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = if (dark) 0.18f else 0.13f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.34f), CircleShape)
                    .clickable {
                        stashSheetHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenStashSheet()
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bookmarks,
                    contentDescription = "草稿箱",
                    tint = palette.accent,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "草稿·$stashedDraftCount",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.accent,
                    maxLines = 1,
                )
            }
        }

        val isSoftTintComposer = dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT ||
            (dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.LIQUID_GLASS &&
                dslComp.headerStyle != dev.keycode.app.ui.theme.DslComposerHeaderStyle.Y2K_WINDOW_BAR)
        if (models.isNotEmpty() || !modelId.isNullOrBlank() || availableThinkingLevels.isNotEmpty()) {
            val modelHaptic = LocalHapticFeedback.current
            val hasThinking = availableThinkingLevels.isNotEmpty()
            val thinkActive = hasThinking && thinkingLevel != "off"
            val thinkLabel = THINKING_LABELS[thinkingLevel] ?: thinkingLevel
            val compactModelLabel = remember(cleanModelTitle, thinkActive) {
                formatCompactComposerModelLabel(cleanModelTitle, maxLen = if (thinkActive) 15 else 18)
            }
            Row(
                modifier = Modifier
                    .springPress(0.95f)
                    .clip(if (isT3MinimalComposer) RoundedCornerShape(8.dp) else toolChipShape)
                .background(Color.Transparent)
                .clickable {
                    modelHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenModelPicker()
                }
                .padding(
                    horizontal = 5.dp,
                    vertical = 5.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ProviderBrandIcon(
                    provider = provider,
                    modelId = modelId,
                    engine = driver,
                    size = 13.5.dp,
                )
                Text(
                    text = compactModelLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (thinkActive) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = palette.mutedText.copy(alpha = 0.58f),
                    )
                    Text(
                        text = thinkLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (isT3MinimalComposer) palette.mutedText else palette.accent,
                        maxLines = 1,
                    )
                }
                val activeModeId = pendingAgyMode ?: agyMode
                if (agyModes.isNotEmpty() && onSelectAgyMode != null && (activeModeId == "yolo" || activeModeId == "auto")) {
                    val dotColor = if (activeModeId == "yolo") Color(0xFFEF4444) else palette.accent
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = 0.85f)),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "切换模型、思考深度与权限模式",
                    modifier = Modifier.size(12.dp),
                    tint = palette.mutedText.copy(alpha = 0.72f),
                )
            }
        }
    }
}

@Composable
private fun ComposerAgyModeChip(
    dark: Boolean,
    isT3MinimalComposer: Boolean,
    isSoftTintComposer: Boolean,
    agyModes: List<AgyModeInfo>,
    agySandboxAvailable: Boolean,
    agyMode: String?,
    pendingAgyMode: String?,
    onSelectAgyMode: (String) -> Unit,
    isUnifiedModeChip: Boolean,
    showModeMenu: Boolean,
    onShowModeMenuChange: (Boolean) -> Unit,
    composerBoundsProvider: () -> IntRect,
    menuHorizontalEdgeMargin: Dp,
) {
    val palette = LocalKeyCodePalette.current
    val effectiveModeId = pendingAgyMode ?: agyMode
    val isModePending = pendingAgyMode != null && pendingAgyMode != agyMode
    val currentMode = agyModes.firstOrNull { it.id == effectiveModeId }
    val baseModeLabel =
        currentMode?.let { agyModeChipLabel(it.id, it.name) }
            ?: effectiveModeId?.takeIf { it.isNotBlank() }?.let { id ->
                val label = agyModeChipLabel(id)
                if (id == "auto" && !agySandboxAvailable) "$label（受限）" else label
            }
            ?: agyModes.first().let { agyModeChipLabel(it.id, it.name) }
    val modeLabel = if (isModePending) "切换中·$baseModeLabel" else baseModeLabel
    val resolvedModeId =
        effectiveModeId?.takeIf { it.isNotBlank() } ?: agyModes.firstOrNull()?.id
    val modeColor =
        when {
            isModePending -> palette.warning
            resolvedModeId == "auto" && !agySandboxAvailable -> palette.warning
            resolvedModeId == "yolo" -> palette.success
            isUnifiedModeChip && (resolvedModeId == "accept-edits" || resolvedModeId == "auto_edit" || resolvedModeId == "auto") ->
                palette.accent
            else -> palette.foreground
        }
    val modeContainerColor =
        when {
            isModePending -> palette.warning.copy(alpha = 0.16f)
            resolvedModeId == "auto" && !agySandboxAvailable -> palette.warning.copy(alpha = 0.15f)
            resolvedModeId == "yolo" -> palette.success.copy(alpha = if (dark) 0.16f else 0.12f)
            isUnifiedModeChip && (resolvedModeId == "accept-edits" || resolvedModeId == "auto_edit" || resolvedModeId == "auto") ->
                palette.accent.copy(alpha = if (dark) 0.14f else 0.10f)
            else -> palette.cardAlt.copy(alpha = 0.72f)
        }
    val modeBorderColor =
        if (isSoftTintComposer) {
            Color.Transparent
        } else when {
            isModePending -> palette.warning.copy(alpha = 0.35f)
            resolvedModeId == "auto" && !agySandboxAvailable -> palette.warning.copy(alpha = 0.32f)
            resolvedModeId == "yolo" -> palette.success.copy(alpha = 0.34f)
            isUnifiedModeChip && (resolvedModeId == "accept-edits" || resolvedModeId == "auto_edit" || resolvedModeId == "auto") ->
                palette.accent.copy(alpha = 0.28f)
            else -> palette.separator.copy(alpha = 0.40f)
        }
    val modeIconRes =
        when (resolvedModeId) {
            "yolo" -> R.drawable.ic_kc_perm_yolo
            "plan", "accept-edits", "auto_edit", "auto" -> R.drawable.ic_kc_perm_plan
            else -> R.drawable.ic_kc_perm_ask
        }
    Box {
        ComposerMetaChip(
            prefix = null,
            text = modeLabel,
            textColor = when {
                isModePending || (resolvedModeId == "auto" && !agySandboxAvailable) -> palette.warning
                resolvedModeId == "yolo" -> palette.secondaryText
                else -> palette.secondaryText
            },
            containerColor = if (isModePending) palette.warning.copy(alpha = 0.14f) else Color.Transparent,
            borderColor = if (isModePending) palette.warning.copy(alpha = 0.32f) else Color.Transparent,
            leadingIconRes = modeIconRes,
            leadingIconTintOverride = if (isModePending) palette.warning else if (resolvedModeId == "yolo") palette.success else modeColor,
            compactGhost = true,
            showDropdownArrow = !isModePending,
            onClick = { onShowModeMenuChange(true) },
        )
        ComposerGlassDropdownMenu(
            expanded = showModeMenu,
            onDismissRequest = { onShowModeMenuChange(false) },
            minWidth = 268.dp,
            maxWidth = 420.dp,
            title = if (isUnifiedModeChip) "运行模式" else "会话模式",
            composerBoundsProvider = composerBoundsProvider,
            horizontalEdgeMargin = menuHorizontalEdgeMargin,
            matchComposerWidth = true,
        ) {
            for (mode in agyModes) {
                val modeDisabled = mode.id == "auto" && !agySandboxAvailable
                val selected = mode.id == resolvedModeId
                val itemAccent =
                    when (mode.id) {
                        "yolo" -> palette.success
                        "default" -> if (isUnifiedModeChip) palette.warning else palette.accent
                        else -> palette.accent
                    }
                ComposerSelectableMenuOption(
                    title =
                        if (modeDisabled) {
                            "${agyModeLabel(mode.id, mode.name)}（需开启沙盒）"
                        } else {
                            agyModeLabel(mode.id, mode.name)
                        },
                    description = agyModeDescription(mode.id, mode.description),
                    selected = selected,
                    enabled = !modeDisabled,
                    accentColor = itemAccent,
                    onClick = {
                        onShowModeMenuChange(false)
                        onSelectAgyMode(mode.id)
                    },
                )
            }
            if (
                !agySandboxAvailable &&
                agyModes.none { it.id == "auto" } &&
                agyModes.any { it.id == "accept-edits" }
            ) {
                Text(
                    text = "Auto 模式不可用：宿主机未启用 userns 沙盒",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.mutedText,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ComposerAgyPermissionChip(
    dark: Boolean,
    isT3MinimalComposer: Boolean,
    isSoftTintComposer: Boolean,
    agyPermission: String,
    pendingAgyPermission: String?,
    onSelectAgyPermission: (String) -> Unit,
    showPermissionMenu: Boolean,
    onShowPermissionMenuChange: (Boolean) -> Unit,
    composerBoundsProvider: () -> IntRect,
    menuHorizontalEdgeMargin: Dp,
) {
    val palette = LocalKeyCodePalette.current
    val effectivePerm = pendingAgyPermission ?: agyPermission
    val isPermPending = pendingAgyPermission != null && pendingAgyPermission != agyPermission
    val basePermLabel =
        when (effectivePerm) {
            "auto" -> "放行"
            "ask" -> "询问"
            else -> "跟随"
        }
    val permissionLabel = if (isPermPending) "切换中·$basePermLabel" else basePermLabel
    val permissionColor =
        when {
            isPermPending -> palette.warning
            effectivePerm == "auto" -> palette.success
            effectivePerm == "ask" -> palette.warning
            else -> palette.foreground
        }
    val permissionContainerColor =
        when {
            isPermPending -> palette.warning.copy(alpha = 0.16f)
            effectivePerm == "auto" -> palette.success.copy(alpha = if (dark) 0.15f else 0.12f)
            effectivePerm == "ask" -> palette.warning.copy(alpha = if (dark) 0.15f else 0.12f)
            else -> palette.cardAlt.copy(alpha = 0.72f)
        }
    val permissionBorderColor =
        if (isSoftTintComposer) {
            Color.Transparent
        } else when {
            isPermPending -> palette.warning.copy(alpha = 0.35f)
            effectivePerm == "auto" -> palette.success.copy(alpha = 0.32f)
            effectivePerm == "ask" -> palette.warning.copy(alpha = 0.32f)
            else -> palette.separator.copy(alpha = 0.40f)
        }
    val permIconRes =
        when (effectivePerm) {
            "auto" -> R.drawable.ic_kc_perm_yolo
            "ask" -> R.drawable.ic_kc_perm_ask
            else -> R.drawable.ic_kc_perm_plan
        }
    Box {
        ComposerMetaChip(
            prefix = if (isPermPending || isT3MinimalComposer) null else "权限",
            text = permissionLabel,
            textColor = if (isT3MinimalComposer && !isPermPending) palette.secondaryText else permissionColor,
            containerColor = if (isT3MinimalComposer) Color.Transparent else permissionContainerColor,
            borderColor = if (isT3MinimalComposer) Color.Transparent else permissionBorderColor,
            leadingIconRes = permIconRes,
            leadingIconTintOverride = if (isT3MinimalComposer && !isPermPending) permissionColor else null,
            compactGhost = isT3MinimalComposer,
            showDropdownArrow = !isPermPending,
            onClick = { onShowPermissionMenuChange(true) },
        )
        val resolvedPerm =
            effectivePerm.takeIf { it.isNotBlank() } ?: "follow"
        ComposerGlassDropdownMenu(
            expanded = showPermissionMenu,
            onDismissRequest = { onShowPermissionMenuChange(false) },
            minWidth = 268.dp,
            maxWidth = 420.dp,
            title = "工具权限策略",
            composerBoundsProvider = composerBoundsProvider,
            horizontalEdgeMargin = menuHorizontalEdgeMargin,
            matchComposerWidth = true,
        ) {
            listOf(
                Triple("follow", "跟随全局", "使用宿主机 daemon 的默认策略"),
                Triple("auto", "全部自动批准", "不再询问（相当于 skip-permissions）"),
                Triple("ask", "全部询问", "每个工具调用执行前先问我"),
            ).forEach { (value, label, desc) ->
                val selected = value == resolvedPerm
                val itemAccent =
                    when (value) {
                        "auto" -> palette.success
                        "ask" -> palette.warning
                        else -> palette.accent
                    }
                ComposerSelectableMenuOption(
                    title = label,
                    description = desc,
                    selected = selected,
                    accentColor = itemAccent,
                    onClick = {
                        onShowPermissionMenuChange(false)
                        onSelectAgyPermission(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun ComposerRightActionCluster(
    dark: Boolean,
    voiceState: VoiceSessionState,
    voiceHandle: VoiceInputHandle,
    hasContent: Boolean,
    isRunning: Boolean,
    isCompacting: Boolean,
    canCompact: Boolean,
    runningSendModes: RunningSendModes,
    contextStats: ContextStats,
    compactBeforeSendArmed: Boolean,
    onToggleCompactBeforeSend: (() -> Unit)?,
    isT3MinimalComposer: Boolean,
    useStructuredComposer: Boolean,
    isY2kWindow: Boolean,
    dslComp: DslComposerSpec?,
    activeComposerPack: ActiveThemePackState?,
    keyHeight: Dp,
    actionOrbShape: Shape,
    onSend: (mode: String) -> Unit,
    isBentoComposer: Boolean,
    onAbort: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val orbHaptic = LocalHapticFeedback.current
    val clusterContext = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!voiceState.isActive) {
            val watchResumeCompact =
                canCompact &&
                    !isRunning &&
                    !isCompacting &&
                    contextStats.contextTokens >= RESUME_COMPACT_MIN_TOKENS &&
                    onToggleCompactBeforeSend != null
            var resumeCompactNowMs by remember(contextStats.lastRequestAt, watchResumeCompact) {
                mutableStateOf(System.currentTimeMillis())
            }
            LaunchedEffect(watchResumeCompact, contextStats.lastRequestAt, contextStats.cacheTtlMs) {
                if (!watchResumeCompact) return@LaunchedEffect
                while (true) {
                    resumeCompactNowMs = System.currentTimeMillis()
                    delay(30_000L)
                }
            }
            val showPreSendCompact =
                watchResumeCompact &&
                    shouldShowResumeCompactToggle(
                        canCompact = canCompact,
                        isRunning = isRunning,
                        isCompacting = isCompacting,
                        stats = contextStats,
                        nowMs = resumeCompactNowMs,
                    )
            AnimatedVisibility(
                visible = showPreSendCompact,
                enter = fadeIn(MotionTokens.FadeTween) +
                    scaleIn(initialScale = 0.90f, animationSpec = MotionTokens.SnappyOrbSpring),
                exit = fadeOut(MotionTokens.ExitFadeTween) +
                    scaleOut(targetScale = 0.90f, animationSpec = MotionTokens.SnappyOrbSpring),
            ) {
                val compactTok = formatTelemetryTokens(contextStats.contextTokens)
                Row(
                    modifier = Modifier
                        .springPress(0.94f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (compactBeforeSendArmed) palette.accent.copy(alpha = 0.16f) else Color.Transparent,
                        )
                        .border(
                            width = 0.65.dp,
                            color = if (compactBeforeSendArmed) palette.accent.copy(alpha = 0.55f) else palette.separator.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(9.dp),
                        )
                        .clickable {
                            orbHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleCompactBeforeSend?.invoke()
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_t3_compact,
                        size = 12.dp,
                        tint = if (compactBeforeSendArmed) palette.accent else palette.mutedText,
                    )
                    Text(
                        text = if (compactBeforeSendArmed) "先压缩 $compactTok" else "压缩 $compactTok",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (compactBeforeSendArmed) FontWeight.SemiBold else FontWeight.Medium,
                            fontFamily = LocalCodeFontFamily.current,
                        ),
                        color = if (compactBeforeSendArmed) palette.accent else palette.mutedText,
                        maxLines = 1,
                    )
                }
            }

            val alternateSendMode = runningSendModes.alternateSendMode
            AnimatedVisibility(
                visible = isRunning && hasContent && alternateSendMode != null,
                enter = fadeIn(MotionTokens.FadeTween) +
                    scaleIn(initialScale = 0.85f, animationSpec = MotionTokens.SnappyOrbSpring),
                exit = fadeOut(MotionTokens.ExitFadeTween) +
                    scaleOut(targetScale = 0.85f, animationSpec = MotionTokens.SnappyOrbSpring),
            ) {
                val isAltSteer = alternateSendMode == "steer"
                Row(
                    modifier = Modifier
                        .springPress(0.92f)
                        .clip(CircleShape)
                        .background(palette.cardAlt)
                        .clickable {
                            orbHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (alternateSendMode != null) onSend(alternateSendMode)
                        }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isAltSteer) {
                        KcIcon(
                            resId = R.drawable.ic_kc_bolt,
                            size = 12.dp,
                            tint = palette.secondaryText,
                        )
                    }
                    Text(
                        text = if (isAltSteer) "引导" else "+ 排队",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.secondaryText,
                    )
                }
            }
        }

        // Slot 1: Dedicated Ghost Mic (kept mounted across idle & hold-to-talk for zero gesture drop!)
        val showMicSlot =
            voiceState.phase != VoicePhase.TRANSCRIBING &&
                !(voiceState.phase == VoicePhase.LISTENING && voiceState.isLocked)
        if (showMicSlot) {
            VoiceMicOrb(
                voiceHandle = voiceHandle,
                compactGhost = true,
            )
        }

        // Slot 2: Fixed Rightmost Primary Action Orb (Send / Disabled Send / Stop / Steer / Voice Controls)
        val actionState = when {
            voiceState.phase == VoicePhase.TRANSCRIBING -> "voice_transcribing"
            voiceState.phase == VoicePhase.LISTENING && voiceState.isLocked -> "voice_locked"
            voiceState.phase == VoicePhase.LISTENING -> "voice_holding"
            isRunning && !hasContent -> "stop"
            isRunning && hasContent -> runningSendModes.primaryAction
            hasContent -> "send"
            else -> "send_disabled"
        }
        if (actionState != "voice_holding") {
            AnimatedContent(
                targetState = actionState,
                transitionSpec = {
                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.84f, animationSpec = MotionTokens.SnappyOrbSpring)) togetherWith
                        (fadeOut(tween(105)) + scaleOut(targetScale = 0.84f, animationSpec = MotionTokens.SnappyOrbSpring))
                },
                label = "composer-action-primary",
            ) { mode ->
                when (mode) {
                    "voice_transcribing" -> VoiceTranscribingOrb()
                    "voice_locked" -> {
                        VoiceLockedActionCluster(
                            voiceState = voiceState,
                            onConfirmInsert = { voiceHandle.finishAndCommit(false) },
                            onConfirmSend = if (!isRunning) {
                                { voiceHandle.finishAndCommit(true) }
                            } else {
                                null
                            },
                        )
                    }
                    "stop" -> {
                        val softStop = dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
                        if (isT3MinimalComposer) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .springPress(0.90f)
                                    .clip(CircleShape)
                                    .background(palette.danger.copy(alpha = 0.90f))
                                    .clickable {
                                        orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onAbort()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color.White),
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .then(if (useStructuredComposer) Modifier.size(width = if (dslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.CIRCLE_ORB) keyHeight else 34.dp, height = keyHeight) else Modifier.size(36.dp))
                                    .springPress(0.90f)
                                    .clip(actionOrbShape)
                                    .then(
                                        if (softStop) {
                                            Modifier
                                        } else {
                                            Modifier
                                                .background(palette.dangerSoft)
                                                .border(if (useStructuredComposer) 1.dp else if (isY2kWindow) 1.4.dp else 0.9.dp, palette.danger.copy(alpha = if (isY2kWindow) 0.62f else 0.42f), actionOrbShape)
                                        },
                                    )
                                    .clickable {
                                        orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onAbort()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(
                                    resId = R.drawable.ic_kc_stop,
                                    size = if (softStop) 28.dp else if (useStructuredComposer) 15.dp else 17.dp,
                                    tint = palette.danger,
                                )
                            }
                        }
                    }
                    "steer" -> {
                        val altMode = runningSendModes.alternateSendMode
                        Row(
                            modifier = Modifier
                                .springPress(0.92f)
                                .clip(actionOrbShape)
                                .background(palette.accent)
                                .then(if (isY2kWindow) Modifier.border(1.4.dp, Color.White.copy(alpha = 0.88f), actionOrbShape) else Modifier)
                                .combinedClickable(
                                    onClick = {
                                        orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSend("steer")
                                    },
                                    onLongClick = altMode?.let { flipped ->
                                        {
                                            orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            runningSendModes.alternateLabel?.let { label ->
                                                Toast.makeText(clusterContext, "单次切换：$label", Toast.LENGTH_SHORT).show()
                                            }
                                            onSend(flipped)
                                        }
                                    },
                                )
                                .padding(horizontal = if (isT3MinimalComposer) 10.dp else 11.dp, vertical = if (isT3MinimalComposer) 6.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_bolt,
                                size = 13.dp,
                                tint = palette.onAccent,
                            )
                            Text(
                                text = "引导",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = palette.onAccent,
                            )
                        }
                    }
                    "queue" -> {
                        val altMode = runningSendModes.alternateSendMode
                        Row(
                            modifier = Modifier
                                .springPress(0.92f)
                                .clip(actionOrbShape)
                                .background(palette.accent)
                                .then(if (isY2kWindow) Modifier.border(1.4.dp, Color.White.copy(alpha = 0.88f), actionOrbShape) else Modifier)
                                .combinedClickable(
                                    onClick = {
                                        orbHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSend("follow_up")
                                    },
                                    onLongClick = altMode?.let { flipped ->
                                        {
                                            orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            runningSendModes.alternateLabel?.let { label ->
                                                Toast.makeText(clusterContext, "单次切换：$label", Toast.LENGTH_SHORT).show()
                                            }
                                            onSend(flipped)
                                        }
                                    },
                                )
                                .padding(horizontal = if (isT3MinimalComposer) 10.dp else 11.dp, vertical = if (isT3MinimalComposer) 6.dp else 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "+ 排队",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = palette.onAccent,
                            )
                        }
                    }
                    else -> {
                        val canSendNow = mode == "send"
                        val useGradient = dslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.GRADIENT_RECT ||
                            (dslComp == null && !isBentoComposer && isY2kWindow)
                        val useT3MonochromeOrb = isT3MinimalComposer && !useGradient
                        val sendBg =
                            when {
                                !canSendNow -> SolidColor(palette.foreground.copy(alpha = if (dark) 0.14f else 0.10f))
                                useGradient -> Brush.linearGradient(
                                    listOf(palette.accent, activeComposerPack?.effectiveAccent2Color ?: palette.success),
                                )
                                useT3MonochromeOrb -> SolidColor(palette.foreground)
                                else -> SolidColor(palette.accent)
                            }
                        val sendTint = when {
                            !canSendNow -> palette.mutedText.copy(alpha = 0.52f)
                            useT3MonochromeOrb -> palette.canvas
                            else -> palette.onAccent
                        }
                        Box(
                            modifier = Modifier
                                .then(
                                    if (isT3MinimalComposer) {
                                        Modifier.size(30.dp)
                                    } else if (useStructuredComposer) {
                                        Modifier.size(width = if (dslComp?.sendStyle == dev.keycode.app.ui.theme.DslSendButtonStyle.CIRCLE_ORB) keyHeight else 34.dp, height = keyHeight)
                                    } else {
                                        Modifier.size(36.dp)
                                    },
                                )
                                .then(if (canSendNow) Modifier.springPress(0.90f) else Modifier)
                                .clip(actionOrbShape)
                                .background(sendBg)
                                .then(
                                    if (!canSendNow || useStructuredComposer || isT3MinimalComposer) {
                                        Modifier
                                    } else {
                                        Modifier.border(
                                            if (isY2kWindow) 1.5.dp else 0.9.dp,
                                            Color.White.copy(alpha = if (isY2kWindow) 0.92f else 0.28f),
                                            actionOrbShape,
                                        )
                                    },
                                )
                                .clickable(enabled = canSendNow) {
                                    orbHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSend("auto")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_send_up,
                                size = if (isT3MinimalComposer || useStructuredComposer) 15.5.dp else 17.dp,
                                tint = sendTint,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(32.dp)
            .springPress(targetScale = 0.92f, interactionSource = interactionSource)
            .clip(CircleShape)
            .background(palette.cardAlt.copy(alpha = 0.65f))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.foundation.LocalIndication.current,
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(16.dp),
            tint = palette.secondaryText,
        )
    }
}

private class ComposerBoundsHolder(
    var coords: LayoutCoordinates? = null,
)

@Composable
private fun ComposerGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    minWidth: Dp = 220.dp,
    maxWidth: Dp = 304.dp,
    title: String? = null,
    composerBoundsProvider: () -> IntRect = { IntRect.Zero },
    horizontalEdgeMargin: Dp = 12.dp,
    matchComposerWidth: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded
    if (!visibleState.currentState && !visibleState.targetState) return

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val density = LocalDensity.current
    val motionScheduler = LocalMotionScheduler.current
    val fidelity = GlassMotion.schedulerFidelity.value
    val composerBounds = composerBoundsProvider()
    LaunchedEffect(expanded) {
        motionScheduler.pulseAutoAnimation(
            level = MotionPriority.INTERACTIVE,
            durationNanos = if (expanded) 260_000_000L else 140_000_000L,
        )
    }
    val edgeMarginPx = with(density) { horizontalEdgeMargin.roundToPx() }
    val verticalGapPx = with(density) { 8.dp.roundToPx() }
    val topSafePx = with(density) { 48.dp.roundToPx() }
    val liftPx = with(density) { 10.dp.toPx() }

    val transition = rememberTransition(visibleState, label = "composerMenu")
    // 保留 State<Float> 引用并仅在 graphicsLayer 绘制阶段读取，实现真正 0 重组 GPU 合成动效
    val alphaState = transition.animateFloat(
        transitionSpec = {
            if (targetState) tween(durationMillis = 175, easing = MotionTokens.ColorOsLuminousEasing)
            else tween(durationMillis = 140, easing = MotionTokens.ColorOsExitEasing)
        },
        label = "composerMenuAlpha",
    ) { isVisible -> if (isVisible) 1f else 0f }
    val scaleState = transition.animateFloat(
        transitionSpec = {
            if (targetState) MotionTokens.ColorOsPopoverRevealSpring
            else tween(durationMillis = 150, easing = MotionTokens.ColorOsExitEasing)
        },
        label = "composerMenuScale",
    ) { isVisible -> if (isVisible) 1f else 0.94f }
    val translateYState = transition.animateFloat(
        transitionSpec = {
            if (targetState) MotionTokens.ColorOsPopoverRevealSpring
            else tween(durationMillis = 150, easing = MotionTokens.ColorOsExitEasing)
        },
        label = "composerMenuOffsetY",
    ) { isVisible -> if (isVisible) 0f else liftPx }

    // 用 FloatArray 引用存缩放原点，calculatePosition 写入、graphicsLayer 绘制期读取，全程零重组
    val pivotFractionX = remember { floatArrayOf(0.5f) }
    val hasComposerBounds = composerBounds.width > 0 && composerBounds.top > 0
    val resolvedWidthModifier =
        if (matchComposerWidth && hasComposerBounds) {
            val composerWidthDp = with(density) { composerBounds.width.toDp() }.coerceAtMost(maxWidth)
            Modifier.width(composerWidthDp)
        } else {
            Modifier.widthIn(min = minWidth, max = maxWidth)
        }

    val positionProvider = remember(composerBoundsProvider, edgeMarginPx, verticalGapPx, topSafePx, matchComposerWidth) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val liveBounds = composerBoundsProvider()
                val liveHasBounds = liveBounds.width > 0 && liveBounds.top > 0
                val leftBound = if (liveHasBounds) liveBounds.left else edgeMarginPx
                val rightBound = if (liveHasBounds) liveBounds.right else (windowSize.width - edgeMarginPx)
                val maxX = (rightBound - popupContentSize.width).coerceAtLeast(leftBound)
                val x =
                    if (matchComposerWidth && liveHasBounds) {
                        // 宽菜单与底部输入胶囊左右严格水平对齐（平板超宽时居中于输入胶囊）
                        val centered = liveBounds.left + (liveBounds.width - popupContentSize.width) / 2
                        centered.coerceIn(leftBound, maxX)
                    } else {
                        // 紧凑菜单沿触发胶囊左缘对齐并夹紧在输入胶囊左右边界内
                        anchorBounds.left.coerceIn(leftBound, maxX)
                    }

                // 让绽放缩放原点对准触发胶囊中心，动画自然从按钮上方“生长”出来
                val anchorCenterX = anchorBounds.left + anchorBounds.width / 2f
                pivotFractionX[0] =
                    if (popupContentSize.width > 0) {
                        ((anchorCenterX - x) / popupContentSize.width).coerceIn(0.12f, 0.88f)
                    } else {
                        0.5f
                    }

                // 垂直悬浮在整张输入胶囊卡片上方 8dp，绝不遮挡遥测条与输入框
                val baseTop = if (liveHasBounds) liveBounds.top else anchorBounds.top
                val desiredY = baseTop - popupContentSize.height - verticalGapPx
                val maxY = (windowSize.height - popupContentSize.height - edgeMarginPx).coerceAtLeast(topSafePx)
                val y = desiredY.coerceIn(topSafePx, maxY)
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            clippingEnabled = false,
        ),
    ) {
        val isY2kPop = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
        val popShape = RoundedCornerShape(if (isY2kPop) 18.dp else 20.dp)
        Surface(
            shape = popShape,
            color = palette.card.copy(alpha = if (isY2kPop) (if (dark) 0.93f else 0.96f) else (if (dark) 0.96f else 0.97f)),
            tonalElevation = 0.dp,
            shadowElevation = if (fidelity == MotionFidelity.PERFORMANCE) 0.dp else 8.dp,
            border = BorderStroke(
                width = if (isY2kPop) 1.7.dp else 0.9.dp,
                color = if (isY2kPop) {
                    Color.White.copy(alpha = if (dark) 0.72f else 0.96f)
                } else if (dark) {
                    Color.White.copy(alpha = 0.14f)
                } else {
                    palette.accent.copy(alpha = 0.18f)
                },
            ),
            modifier = resolvedWidthModifier
                .heightIn(max = 420.dp)
                .graphicsLayer {
                    alpha = alphaState.value
                    scaleX = scaleState.value
                    scaleY = scaleState.value
                    translationY = translateYState.value
                    transformOrigin = TransformOrigin(pivotFractionX[0], 1f)
                },
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
            ) {
                if (!title.isNullOrBlank()) {
                    if (isY2kPop) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            palette.accent.copy(alpha = if (dark) 0.24f else 0.20f),
                                            palette.success.copy(alpha = if (dark) 0.16f else 0.14f),
                                        ),
                                    ),
                                )
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = palette.foreground,
                            )
                            Y2kWindowControlsStrip(dark = dark)
                        }
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = palette.accent.copy(alpha = if (dark) 0.42f else 0.34f),
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp,
                            ),
                            color = palette.mutedText,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 7.dp),
                        )
                        HorizontalDivider(
                            color = palette.separator.copy(alpha = if (dark) 0.45f else 0.35f),
                            modifier = Modifier.padding(horizontal = 10.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                content()
            }
        }
    }
}

@Composable
private fun ComposerSelectableMenuOption(
    title: String,
    description: String? = null,
    selected: Boolean,
    enabled: Boolean = true,
    accentColor: Color = LocalKeyCodePalette.current.accent,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val rowShape = RoundedCornerShape(13.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .springPress(targetScale = 0.98f)
            .clip(rowShape)
            .then(
                if (selected) {
                    Modifier
                        .background(accentColor.copy(alpha = if (dark) 0.18f else 0.11f))
                        .border(
                            width = 0.75.dp,
                            color = accentColor.copy(alpha = if (dark) 0.36f else 0.24f),
                            shape = rowShape,
                        )
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) accentColor else palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    ),
                    color = if (selected) palette.secondaryText else palette.mutedText,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (dark) 0.24f else 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = accentColor,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ComposerMetaChip(
    text: String,
    textColor: Color,
    containerColor: Color,
    prefix: String? = null,
    borderColor: Color = Color.Transparent,
    leadingDotColor: Color? = null,
    leadingIconRes: Int? = null,
    leadingIconTintOverride: Color? = null,
    compactGhost: Boolean = false,
    showDropdownArrow: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isY2kChip = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
    val chipShape = when {
        compactGhost -> RoundedCornerShape(8.dp)
        isY2kChip -> RoundedCornerShape(10.dp)
        else -> CircleShape
    }
    Row(
        modifier = Modifier
            .springPress(0.95f)
            .clip(chipShape)
            .background(containerColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(if (isY2kChip) 1.15.dp else 0.75.dp, borderColor, chipShape)
                } else {
                    Modifier
                },
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(
                horizontal = if (compactGhost) 6.dp else 9.dp,
                vertical = if (compactGhost) 5.dp else 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingIconRes != null) {
            KcIcon(
                resId = leadingIconRes,
                size = 13.5.dp,
                tint = leadingIconTintOverride ?: textColor,
            )
        } else if (leadingDotColor != null) {
            StatusDot(leadingDotColor)
        }
        if (!prefix.isNullOrBlank()) {
            Text(
                text = prefix,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.5.sp,
                ),
                color = palette.mutedText,
                maxLines = 1,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (compactGhost) FontWeight.Medium else FontWeight.SemiBold,
            ),
            color = textColor,
            maxLines = 1,
        )
        if (showDropdownArrow) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(if (compactGhost) 12.5.dp else 13.dp),
                tint = palette.mutedText.copy(alpha = if (compactGhost) 0.75f else 1f),
            )
        }
    }
}

internal fun formatTelemetryTokens(n: Int): String {
    return when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 100_000 -> String.format(Locale.US, "%dK", (n + 500) / 1_000)
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000.0)
        else -> n.toString()
    }
}

@Composable
private fun ComposerTopTelemetryHeader(
    dark: Boolean,
    modelId: String?,
    agyQuota: AgyAccountQuota?,
    onOpenAgyQuota: (() -> Unit)?,
    quotaDrawerExpanded: Boolean,
    contextStats: ContextStats,
    isCompacting: Boolean = false,
    onOpenContextSheet: () -> Unit,
    bareStrip: Boolean = false,
    bareBottomPaddingDp: Dp = 10.dp,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val glassMode = LocalGlassMaterialMode.current
    val activeHeaderPack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslHeaderStyle = activeHeaderPack?.layoutDsl?.chat?.composer?.headerStyle
    val isBentoHeader = !bareStrip && (activeHeaderPack?.layoutTokens?.useBentoStudio == true ||
        dslHeaderStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.Y2K_WINDOW_BAR)
    val isCompactTelemetry = dslHeaderStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.COMPACT_TELEMETRY
    val isY2k = !bareStrip && ((dslHeaderStyle == null && LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW) ||
        dslHeaderStyle == dev.keycode.app.ui.theme.DslComposerHeaderStyle.Y2K_WINDOW_BAR)
    val isLuminousGlass = glassMode == dev.keycode.app.data.GlassMaterialMode.LUMINOUS_GLASS
    val headerBg = if (bareStrip) {
        Color.Transparent
    } else if (quotaDrawerExpanded) {
        palette.accent.copy(alpha = if (dark) 0.16f else 0.11f)
    } else if (isLuminousGlass) {
        palette.cardAlt.copy(alpha = if (dark) 0.24f else 0.18f)
    } else {
        palette.cardAlt.copy(alpha = if (dark) 0.42f else 0.30f)
    }
    val headerAccent2 = activeHeaderPack?.effectiveAccent2Color ?: palette.success
    val y2kHeaderBrush = remember(palette.accent, headerAccent2, palette.success, dark, isBentoHeader) {
        if (isBentoHeader) {
            Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = if (dark) 0.24f else 0.15f),
                    headerAccent2.copy(alpha = if (dark) 0.16f else 0.10f),
                ),
            )
        } else {
            Brush.horizontalGradient(
                listOf(
                    palette.accent.copy(alpha = if (dark) 0.24f else 0.21f),
                    palette.success.copy(alpha = if (dark) 0.16f else 0.14f),
                ),
            )
        }
    }
    val fgPrimary = if (bareStrip) palette.secondaryText else palette.foreground
    val fgMuted = palette.mutedText
    val startPad = if (bareStrip) 10.dp else if (isBentoHeader) 12.dp else 15.dp
    val endPad = if (bareStrip) 10.dp else 12.dp
    val topPad = if (bareStrip) 3.dp else if (isBentoHeader) 5.dp else 7.dp
    val bottomPad = if (bareStrip) bareBottomPaddingDp else if (isBentoHeader) 5.dp else 7.dp
    val hasCachePillInStrip = bareStrip && resolveCacheHitPillSpec(contextStats) != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    bareStrip -> Modifier
                    isY2k || isBentoHeader -> Modifier.background(y2kHeaderBrush)
                    else -> Modifier.background(headerBg)
                },
            ),
    ) {
        if (onOpenAgyQuota != null) {
            val activeGroup = remember(agyQuota, modelId) {
                resolveActiveAgyQuotaGroup(agyQuota, modelId)
            }
            val quotaInteraction = remember { MutableInteractionSource() }
            val contextInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: Antigravity Active Model Group Quota Telemetry（全高热区吸收上下边距，避免边缘漏点）
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = quotaInteraction,
                            indication = null,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenAgyQuota()
                        }
                        .padding(
                            start = startPad,
                            end = 8.dp,
                            top = topPad,
                            bottom = bottomPad,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (activeGroup != null) {
                        val b5h = activeGroup.buckets.firstOrNull { it.window == "5h" }
                        val bWk = activeGroup.buckets.firstOrNull { it.window == "weekly" }
                        val minFrac = listOfNotNull(b5h?.remainingFraction, bWk?.remainingFraction).minOrNull()
                            ?: activeGroup.buckets.minOfOrNull { it.remainingFraction }
                            ?: 1.0
                        val dotColor = if (bareStrip && minFrac > 0.30) {
                            palette.mutedText.copy(alpha = 0.65f)
                        } else {
                            quotaLevelColor(minFrac, palette)
                        }
                        val stripQuotaColor: (Double) -> Color = { frac ->
                            if (bareStrip) {
                                when {
                                    frac <= 0.15 -> palette.danger.copy(alpha = 0.88f)
                                    frac <= 0.30 -> palette.warning.copy(alpha = 0.90f)
                                    else -> fgPrimary
                                }
                            } else {
                                quotaLevelColor(frac, palette)
                            }
                        }
                        val groupLabel = formatShortQuotaGroupName(activeGroup.displayName)
                        val bottleneckBucket =
                            listOfNotNull(b5h, bWk)
                                .minByOrNull { it.remainingFraction }
                                ?: activeGroup.buckets.minByOrNull { it.remainingFraction }
                        val resetCountdown = formatCompactResetCountdown(
                            bottleneckBucket?.resetTime ?: b5h?.resetTime ?: bWk?.resetTime,
                        )
                        val telemetryText = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    color = fgPrimary,
                                    fontWeight = if (bareStrip) FontWeight.Medium else FontWeight.Bold,
                                ),
                            ) {
                                append(groupLabel)
                            }
                            if (b5h != null && bWk != null) {
                                withStyle(SpanStyle(color = fgMuted)) {
                                    append(" · 5h ")
                                }
                                withStyle(
                                    SpanStyle(
                                        color = stripQuotaColor(b5h.remainingFraction),
                                        fontWeight = if (bareStrip) FontWeight.Medium else FontWeight.Bold,
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    ),
                                ) {
                                    append(formatQuotaPercent(b5h.remainingFraction))
                                }
                                withStyle(SpanStyle(color = fgMuted)) {
                                    append(" · 周 ")
                                }
                                withStyle(
                                    SpanStyle(
                                        color = stripQuotaColor(bWk.remainingFraction),
                                        fontWeight = if (bareStrip) FontWeight.Medium else FontWeight.Bold,
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    ),
                                ) {
                                    append(formatQuotaPercent(bWk.remainingFraction))
                                }
                            } else {
                                val single = b5h ?: bWk ?: activeGroup.buckets.firstOrNull()
                                if (single != null) {
                                    withStyle(SpanStyle(color = fgMuted)) { append(" · ") }
                                    withStyle(
                                        SpanStyle(
                                            color = stripQuotaColor(single.remainingFraction),
                                            fontWeight = if (bareStrip) FontWeight.Medium else FontWeight.Bold,
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                        ),
                                    ) {
                                        append(formatQuotaPercent(single.remainingFraction))
                                    }
                                }
                            }
                            if (!resetCountdown.isNullOrBlank()) {
                                withStyle(
                                    SpanStyle(
                                        color = fgMuted,
                                        fontSize = 10.sp,
                                    ),
                                ) {
                                    append(" · $resetCountdown")
                                }
                            }
                        }

                        StatusDot(dotColor)
                        Text(
                            text = telemetryText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    } else if (agyQuota?.error != null) {
                        StatusDot(palette.warning)
                        Text(
                            text = "配额暂不可用 · 点击查看",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                            ),
                            color = palette.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    } else {
                        StatusDot(fgMuted)
                        Text(
                            text = "Antigravity 额度 · 点击展开",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                            ),
                            color = fgPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Icon(
                        imageVector = if (quotaDrawerExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (quotaDrawerExpanded) "收起配额抽屉" else "展开配额抽屉",
                        modifier = Modifier.size(15.dp),
                        tint = if (quotaDrawerExpanded) palette.accent else palette.mutedText,
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(top = topPad, bottom = bottomPad)
                        .width(0.75.dp)
                        .height(12.dp)
                        .background(palette.separator.copy(alpha = 0.65f)),
                )

                // Right: 统一缓存微章 + 上下文环点击热区，覆盖缝隙与右侧/底部留白
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = contextInteraction,
                            indication = null,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenContextSheet()
                        }
                        .padding(
                            start = 8.dp,
                            end = if (isY2k) 6.dp else endPad,
                            top = topPad,
                            bottom = bottomPad,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (hasCachePillInStrip) {
                        CacheHitRatePill(
                            contextStats = contextStats,
                            showStatusText = false,
                            onClick = null,
                        )
                    }
                    ContextUsageRingPill(
                        contextStats = contextStats,
                        palette = palette,
                        showTokenCount = !isY2k,
                        showWarmCacheDot = !hasCachePillInStrip,
                        isCompacting = isCompacting,
                        onOpenContextSheet = null,
                    )
                }
                if (isY2k) {
                    Box(
                        modifier = Modifier.padding(end = endPad, top = topPad, bottom = bottomPad),
                    ) {
                        Y2kWindowControlsStrip(dark = dark)
                    }
                }
            }
        } else {
            // 无配额抽屉时整条遥测栏均指向「上下文与缓存」面板，统一为整行无死角热区
            val stripInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = stripInteraction,
                        indication = null,
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenContextSheet()
                    }
                    .padding(
                        start = startPad,
                        end = endPad,
                        top = topPad,
                        bottom = bottomPad,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = if (contextStats.contextWindow > 0) {
                            "${formatTelemetryTokens(contextStats.contextTokens)} / ${formatTelemetryTokens(contextStats.contextWindow)}"
                        } else {
                            "上下文窗口"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (bareStrip) 10.sp else 11.sp,
                            fontFeatureSettings = "tnum",
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = if (bareStrip) fgMuted.copy(alpha = 0.62f) else fgPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (hasCachePillInStrip) {
                        CacheHitRatePill(
                            contextStats = contextStats,
                            showStatusText = false,
                            onClick = null,
                        )
                    }
                    ContextUsageRingPill(
                        contextStats = contextStats,
                        palette = palette,
                        showTokenCount = false,
                        showWarmCacheDot = !hasCachePillInStrip,
                        isCompacting = isCompacting,
                        onOpenContextSheet = null,
                    )
                }
                if (isY2k) {
                    Y2kWindowControlsStrip(dark = dark)
                }
            }
        }

        if (!bareStrip) {
            HorizontalDivider(
                thickness = if (isBentoHeader) 1.dp else if (isY2k) 1.1.dp else 0.5.dp,
                color = if (isBentoHeader) palette.border else if (isY2k) palette.accent.copy(alpha = if (dark) 0.44f else 0.36f) else palette.separator.copy(alpha = 0.45f),
            )
        }
    }
}

@Composable
internal fun Y2kWindowControlsStrip(dark: Boolean) {
    val palette = LocalKeyCodePalette.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf("—", "□", "✦").forEach { sym ->
            val shape = RoundedCornerShape(4.dp)
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(shape)
                    .background(Color.White.copy(alpha = if (dark) 0.14f else 0.62f))
                    .border(0.85.dp, palette.accent.copy(alpha = if (dark) 0.58f else 0.48f), shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = sym,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        lineHeight = 8.sp,
                        fontWeight = FontWeight.Black,
                    ),
                    color = palette.foreground.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun AutocompleteCard(
    title: String = "快捷补全",
    iconRes: Int = R.drawable.ic_kc_terminal,
    items: List<Pair<String, String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .liquidGlassPopover(
                shape = RoundedCornerShape(22.dp),
                dark = dark,
                baseColor = palette.card,
            )
            .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = palette.accent)
            Text(
                "收起",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                modifier = Modifier.clickable(onClick = onDismiss),
            )
        }
        HorizontalDivider(color = palette.separator.copy(alpha = 0.45f))
        LazyColumn {
            items(items) { (itemTitle, sub) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(itemTitle) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KcIcon(resId = iconRes, size = 15.dp, tint = palette.accent)
                    Text(
                        text = itemTitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = LocalCodeFontFamily.current,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private fun modelGroupKey(model: ModelDescriptor): String {
    val slash = model.id.indexOf('/')
    return if (slash > 0) "${model.provider}/${model.id.substring(0, slash)}" else model.provider
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    models: List<ModelDescriptor>,
    selectedProvider: String?,
    selectedModelId: String?,
    onPick: (ModelDescriptor) -> Unit,
    onDismiss: () -> Unit,
    onRefreshModels: (suspend () -> Result<Int>)? = null,
    driver: String = "pi",
    /** 与模型同层展示的思考档位；列表为空表示该模型不支持调档。 */
    thinkingLevel: String = "off",
    thinkingLevels: List<String> = emptyList(),
    onSelectThinking: ((String) -> Unit)? = null,
    /** 与模型/思考深度同层展示的运行与权限模式；已从输入栏迁入此面板。 */
    agyModes: List<AgyModeInfo> = emptyList(),
    agySandboxAvailable: Boolean = true,
    agyMode: String? = null,
    onSelectAgyMode: ((String) -> Unit)? = null,
    agyPermission: String = "follow",
    onSelectAgyPermission: ((String) -> Unit)? = null,
    onSwitchChannel: (() -> Unit)? = null,
    orchestratorSummary: String? = null,
    onOpenOrchestratorSettings: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val palette = LocalKeyCodePalette.current

    val groups = remember(models) {
        models
            .groupingBy { modelGroupKey(it) }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    val filtered = remember(models, search, selectedGroup, selectedProvider, selectedModelId) {
        val q = search.trim().lowercase()
        models
            .filter { m ->
                val groupOk = selectedGroup == null || modelGroupKey(m) == selectedGroup
                val queryOk =
                    q.isEmpty() ||
                        m.name.lowercase().contains(q) ||
                        m.id.lowercase().contains(q) ||
                        m.provider.lowercase().contains(q)
                groupOk && queryOk
            }
            .sortedByDescending { matchesModelSelection(it, selectedProvider, selectedModelId) }
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(max = 580.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "选择模型（共 ${models.size} 个）",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (onSwitchChannel != null) {
                        TextButton(onClick = onSwitchChannel) {
                            Text("切换渠道", color = palette.accent)
                        }
                    }
                if (onRefreshModels != null) {
                    TextButton(
                        enabled = !refreshing,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                refreshing = true
                                try {
                                    onRefreshModels()
                                        .onSuccess { count ->
                                            Toast.makeText(context, "已刷新模型目录（共 $count 个）", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            if (err !is kotlinx.coroutines.CancellationException) {
                                                Toast.makeText(context, err.message ?: "刷新模型目录失败", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                } finally {
                                    refreshing = false
                                }
                            }
                        },
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("刷新中…")
                        } else {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "刷新模型列表",
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("刷新")
                        }
                    }
                }
                }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索模型或供应商…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (onOpenOrchestratorSettings != null) {
                val orchShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(orchShape)
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, orchShape)
                        .clickable { onOpenOrchestratorSettings() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Orchestrator 编排模型",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "${orchestratorSummary ?: "默认预设"}  ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 思考档位与模型放在同一层：分段式紧凑滑条，选模型或调档一步到位。
            if (thinkingLevels.isNotEmpty() && onSelectThinking != null) {
                val segDark = palette.canvas.luminance() < 0.18f
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "思考深度",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                        Text(
                            text = THINKING_LABELS[thinkingLevel] ?: thinkingLevel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.secondaryText,
                        )
                    }
                    val trackShape = RoundedCornerShape(11.dp)
                    val itemShape = RoundedCornerShape(8.dp)
                    val segScheduler = LocalMotionScheduler.current
                    val selectedIndex = thinkingLevels.indexOf(thinkingLevel).coerceAtLeast(0)
                    val thumbIndexState = animateFloatAsState(
                        targetValue = selectedIndex.toFloat(),
                        animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
                        label = "thinking-seg-thumb",
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(trackShape)
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, trackShape)
                            .padding(3.dp),
                    ) {
                        val count = thinkingLevels.size.coerceAtLeast(1)
                        val gap = 3.dp
                        val totalGap = gap * (count - 1)
                        val slotWidth = ((maxWidth - totalGap) / count).coerceAtLeast(1.dp)
                        val stepPx = with(LocalDensity.current) { (slotWidth + gap).toPx() }
                        // 绘制期 GPU 流体滑动胶囊（零布局重组）
                        Box(
                            modifier = Modifier
                                .matchParentSize(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(slotWidth)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        translationX = thumbIndexState.value * stepPx
                                    }
                                    .clip(itemShape)
                                    .background(palette.keySurface)
                                    .border(
                                        0.75.dp,
                                        palette.hairline,
                                        itemShape,
                                    ),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            for (level in thinkingLevels) {
                                val selected = level == thinkingLevel
                                val labelColor by animateColorAsState(
                                    targetValue = if (selected) palette.foreground else palette.mutedText,
                                    animationSpec = MotionTokens.ColorFadeTween,
                                    label = "thinking-seg-color-$level",
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .springPress(0.95f)
                                        .clip(itemShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            segScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                                            onSelectThinking(level)
                                        }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = THINKING_LABELS[level] ?: level,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = labelColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 权限/运行模式与思考深度同层展示：不再占用输入栏横向空间。
            if (agyModes.isNotEmpty() && onSelectAgyMode != null) {
                val effectiveModeId = agyMode?.takeIf { id -> agyModes.any { it.id == id } } ?: agyModes.first().id
                val currentMode = agyModes.firstOrNull { it.id == effectiveModeId }
                val currentModeLabel = currentMode?.let { agyModeLabel(it.id, it.name) } ?: agyModeLabel(effectiveModeId)
                val restrictedSuffix = if (effectiveModeId == "auto" && !agySandboxAvailable) "（受限）" else ""
                val modeDesc = agyModeDescription(effectiveModeId, currentMode?.description)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "权限模式",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                        Text(
                            text = "$currentModeLabel$restrictedSuffix",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (effectiveModeId == "yolo") palette.danger else palette.secondaryText,
                        )
                    }
                    val trackShape = RoundedCornerShape(11.dp)
                    val itemShape = RoundedCornerShape(8.dp)
                    val segScheduler = LocalMotionScheduler.current
                    val selectedIndex = agyModes.indexOfFirst { it.id == effectiveModeId }.coerceAtLeast(0)
                    val thumbIndexState = animateFloatAsState(
                        targetValue = selectedIndex.toFloat(),
                        animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
                        label = "mode-seg-thumb",
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(trackShape)
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, trackShape)
                            .padding(3.dp),
                    ) {
                        val count = agyModes.size.coerceAtLeast(1)
                        val gap = 3.dp
                        val totalGap = gap * (count - 1)
                        val slotWidth = ((maxWidth - totalGap) / count).coerceAtLeast(1.dp)
                        val stepPx = with(LocalDensity.current) { (slotWidth + gap).toPx() }
                        Box(modifier = Modifier.matchParentSize()) {
                            Box(
                                modifier = Modifier
                                    .width(slotWidth)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        translationX = thumbIndexState.value * stepPx
                                    }
                                    .clip(itemShape)
                                    .background(palette.keySurface)
                                    .border(0.75.dp, palette.hairline, itemShape),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            for (mode in agyModes) {
                                val selected = mode.id == effectiveModeId
                                val isYolo = mode.id == "yolo"
                                val labelColor by animateColorAsState(
                                    targetValue = when {
                                        selected && isYolo -> palette.danger
                                        selected -> palette.foreground
                                        else -> palette.mutedText
                                    },
                                    animationSpec = MotionTokens.ColorFadeTween,
                                    label = "mode-seg-color-${mode.id}",
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .springPress(0.95f)
                                        .clip(itemShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            segScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                                            onSelectAgyMode(mode.id)
                                        }
                                        .padding(vertical = 7.dp, horizontal = 2.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = agyModeChipLabel(mode.id, mode.name),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = labelColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (!modeDesc.isNullOrBlank()) {
                        Text(
                            text = modeDesc,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 兼容旧式独立权限策略切换（当调用方显式传入 onSelectAgyPermission 时展示）
            if (agyModes.isNotEmpty() && onSelectAgyPermission != null) {
                val permOptions = listOf("follow", "ask", "auto")
                val trackShape = RoundedCornerShape(11.dp)
                val itemShape = RoundedCornerShape(8.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(trackShape)
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, trackShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    for (permId in permOptions) {
                        val selected = agyPermission == permId
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(itemShape)
                                .background(if (selected) palette.keySurface else Color.Transparent)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectAgyPermission(permId)
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = agyPermissionLabel(permId),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) palette.foreground else palette.mutedText,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (groups.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = selectedGroup == null,
                        onClick = { selectedGroup = null },
                        label = { Text("全部 (${models.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accentSoft,
                            selectedLabelColor = palette.accent,
                        ),
                    )
                    for ((group, count) in groups) {
                        FilterChip(
                            selected = selectedGroup == group,
                            onClick = { selectedGroup = if (selectedGroup == group) null else group },
                            label = { Text("$group ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.accentSoft,
                                selectedLabelColor = palette.accent,
                            ),
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered, key = { "${it.provider}:${it.id}" }) { m ->
                    val isSelected = matchesModelSelection(m, selectedProvider, selectedModelId)
                    val cap = buildString {
                        when (driver) {
                            "agy" -> {
                                append("Antigravity")
                                if (m.id.isNotBlank() && m.id != m.name) {
                                    append(" · ${m.id}")
                                }
                            }
                            "claude" -> {
                                append("Claude Code")
                                if (m.id.isNotBlank() && m.id != m.name) {
                                    append(" · ${m.id}")
                                }
                            }
                            "codex" -> {
                                append("OpenAI Codex")
                                if (m.id.isNotBlank() && m.id != m.name) {
                                    append(" · ${m.id}")
                                }
                            }
                            else -> {
                                append(modelGroupKey(m))
                                append(" · ${m.contextWindow / 1000}K")
                                if (m.reasoning) append(" · 推理")
                                if (m.supportsImage) append(" · 识图")
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (isSelected) palette.selected else Color.Transparent)
                            .clickable { onPick(m) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProviderBrandBadge(
                            provider = m.provider,
                            modelId = m.id,
                            engine = driver,
                            containerSize = 26.dp,
                            iconSize = 16.dp,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = formatCleanModelName(m.name, m.id),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = cap,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = "当前选择",
                                tint = palette.foreground,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PiBrandBadge(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 18.dp,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    driver: String = "pi",
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        when (driver) {
            "agy" -> {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(size * 0.65f),
                )
            }
            "claude" -> {
                Text(
                    text = "C",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (size.value * 0.60f).sp,
                        lineHeight = (size.value * 0.68f).sp,
                    ),
                    color = contentColor,
                )
            }
            "codex" -> {
                Text(
                    text = "X",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (size.value * 0.60f).sp,
                        lineHeight = (size.value * 0.68f).sp,
                    ),
                    color = contentColor,
                )
            }
            else -> {
                Text(
                    text = "π",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.65f).sp,
                        lineHeight = (size.value * 0.70f).sp,
                    ),
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun ContextUsageRingPill(
    contextStats: ContextStats,
    palette: dev.keycode.app.ui.theme.KeyCodePalette,
    showTokenCount: Boolean = false,
    showWarmCacheDot: Boolean = true,
    isCompacting: Boolean = false,
    onOpenContextSheet: (() -> Unit)? = null,
) {
    val targetPct = contextStats.contextPercent.toFloat().coerceIn(0f, 100f)
    // 独立隔离动画作用域：弧度仅在 Canvas Draw 阶段读取，绝不触发外层 ThreeTierComposer 重组
    val animatedPctState = animateFloatAsState(
        targetValue = targetPct,
        animationSpec = MotionTokens.ContainerSpring,
        label = "ctx-ring-pct",
    )
    val hasCacheHit = isPromptCacheWarm(contextStats)
    val windowKnown = contextStats.contextWindow > 0
    // 对齐 t3code ThreadDetailsUsage：80% 温和提醒、90% 高位提醒，无彩底胶囊、纯灰字轻提示
    val isCritical = windowKnown && targetPct >= 90f
    val isWarn = windowKnown && targetPct >= 80f && !isCritical
    val pctLabel = formatCompactContextPercent(
        contextTokens = contextStats.contextTokens,
        contextPercent = targetPct.toDouble(),
        contextWindow = contextStats.contextWindow,
    )
    val ringLabel = when {
        isCompacting -> "压缩中…"
        showTokenCount && contextStats.contextTokens > 0 && windowKnown ->
            "${formatTelemetryTokens(contextStats.contextTokens)} · $pctLabel"
        else -> pctLabel
    }
    val ringTint = when {
        isCritical -> palette.danger.copy(alpha = 0.82f)
        isWarn -> palette.warning.copy(alpha = 0.85f)
        else -> palette.mutedText.copy(alpha = 0.72f)
    }
    val labelColor = when {
        isCompacting -> palette.mutedText
        isCritical -> palette.danger.copy(alpha = 0.88f)
        isWarn -> palette.warning.copy(alpha = 0.90f)
        else -> palette.mutedText
    }
    val trackColor = palette.mutedText.copy(alpha = 0.22f)

    Row(
        modifier = Modifier
            .then(
                if (onOpenContextSheet != null) {
                    Modifier
                        .springPress(0.95f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenContextSheet() }
                } else {
                    Modifier
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "上下文占用 $ringLabel"
            }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (isCompacting) {
            val animationsActive = LocalRunningAnimationsActive.current
            val shimmerPhaseState = if (animationsActive) {
                val shimmerInf = rememberInfiniteTransition(label = "ctx-strip-compact-shimmer")
                shimmerInf.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1700, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "ctx-strip-compact-phase",
                )
            } else {
                null
            }
            val shimmerHighlightColor = palette.foreground.copy(alpha = 0.85f)
            KcIcon(
                resId = R.drawable.ic_t3_compact,
                size = 12.5.dp,
                tint = palette.mutedText.copy(alpha = 0.85f),
            )
            Text(
                text = ringLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = palette.mutedText,
                maxLines = 1,
                modifier = if (shimmerPhaseState != null) {
                    Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithCache {
                            val bandW = (size.width * 0.54f).coerceAtLeast(28.dp.toPx())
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
        } else {
            Box(contentAlignment = Alignment.BottomEnd) {
                Canvas(modifier = Modifier.size(13.5.dp)) {
                    val pct = animatedPctState.value
                    val strokeW = 1.75.dp.toPx()
                    val inset = strokeW * 0.5f
                    val arcSize = androidx.compose.ui.geometry.Size(
                        size.width - strokeW,
                        size.height - strokeW,
                    )
                    val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                    val sweep =
                        if (contextStats.contextTokens > 0) {
                            ((pct / 100f) * 360f).coerceAtLeast(12f)
                        } else {
                            (pct / 100f) * 360f
                        }
                    if (sweep > 0f) {
                        drawArc(
                            color = ringTint,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round),
                        )
                    }
                }
                if (hasCacheHit && showWarmCacheDot) {
                    // 带 1dp 画布隔离环的温热缓存绿点，绝不和圆弧糊在一起
                    Box(
                        modifier = Modifier
                            .size(5.5.dp)
                            .clip(CircleShape)
                            .background(palette.canvas)
                            .padding(1.dp)
                            .clip(CircleShape)
                            .background(palette.success.copy(alpha = 0.85f)),
                    )
                }
            }
            Text(
                text = ringLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                ),
                color = labelColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * 贴合输入框顶边的双层附件与快捷动作抽屉（替代偏左浮空长列表）：
 * 顶部 4 格媒体瓷砖（图片 / PDF / 音视频 / 文件）+ 底部横向快捷胶囊（@ 文件 / 指令 / 网页 / 草稿箱），
 * 底部预留 14dp 藏入输入框圆角后，与 ComposerAttachedSurfaceHost 无缝咬合。
 */
@Composable
private fun ComposerAttachmentDrawer(
    hasText: Boolean,
    stashedDraftCount: Int,
    horizontalInsetDp: Dp = 4.dp,
    onPickImage: () -> Unit,
    onPickPdf: () -> Unit,
    onPickMedia: () -> Unit,
    onPickFile: () -> Unit,
    onInsertAt: () -> Unit,
    onInsertSlash: () -> Unit,
    onOpenWebParse: (() -> Unit)?,
    onStashDraft: (() -> Unit)?,
    onOpenStashSheet: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val activePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslComp = activePack?.layoutDsl?.chat?.composer
    val isBento = activePack?.layoutTokens?.useBentoStudio == true
    val isY2k = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
    val isSoftTint = dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
    val haptic = LocalHapticFeedback.current
    val topCornerDp = when {
        dslComp != null -> dslComp.cornerDp.coerceIn(10, 22).dp
        isBento -> 12.dp
        isY2k -> 18.dp
        else -> 18.dp
    }
    val shape = RoundedCornerShape(topStart = topCornerDp, topEnd = topCornerDp, bottomStart = 0.dp, bottomEnd = 0.dp)
    val surfaceColor = when {
        isSoftTint && !dark -> palette.cardAlt.copy(alpha = 0.96f)
        isBento -> palette.card
        dark -> palette.card.copy(alpha = 0.96f)
        else -> palette.card.copy(alpha = 0.98f)
    }
    val borderWidthDp = when {
        isBento || dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.HARD_BEZEL ||
            dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.DOUBLE_BEZEL -> 1.15.dp
        isSoftTint -> 0.5.dp
        else -> 0.75.dp
    }
    val borderColor = when {
        isBento -> bentoPrimaryBezelColor(dark, palette.border)
        isY2k -> palette.accent.copy(alpha = if (dark) 0.45f else 0.36f)
        isSoftTint -> palette.separator.copy(alpha = if (dark) 0.28f else 0.24f)
        else -> palette.separator.copy(alpha = if (dark) 0.48f else 0.56f)
    }
    val tileShape = RoundedCornerShape(if (dslComp != null) dslComp.keyCornerDp.coerceIn(8, 14).dp else 12.dp)
    val tileBg = if (isSoftTint) palette.card.copy(alpha = if (dark) 0.72f else 0.92f) else palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.72f)
    val tileBorder = if (isBento) palette.border else palette.separator.copy(alpha = if (dark) 0.36f else 0.44f)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionScheduler = LocalMotionScheduler.current
    val dragOffsetY = remember { Animatable(0f) }
    var drawerHeightPx by remember { mutableIntStateOf(0) }
    val dismissThresholdPx = with(density) { 48.dp.toPx() }
    val upwardRubberLimitPx = with(density) { 18.dp.toPx() }
    val dismissOutSpring = remember {
        spring<Float>(
            dampingRatio = 0.94f,
            stiffness = 520f,
            visibilityThreshold = 4f,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalInsetDp)
            .onSizeChanged { drawerHeightPx = it.height }
            .pointerInput(drawerHeightPx, onDismiss) {
                var rawDragY = 0f
                var seededStart = false
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = {
                        rawDragY = dragOffsetY.value
                        seededStart = false
                        velocityTracker.resetTracking()
                        GlassMotion.beginGesture()
                        motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 300_000_000L)
                    },
                    onDragEnd = {
                        val vy = MotionPhysics.clampInitialVelocity(velocityTracker.calculateVelocity().y)
                        val shouldClose = MotionPhysics.shouldDismissWithVelocity(
                            offsetPx = dragOffsetY.value,
                            velocityPxPerSec = vy,
                            distanceThresholdPx = dismissThresholdPx,
                            velocityThresholdPxPerSec = 780f,
                        )
                        if (shouldClose) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val targetOut = (drawerHeightPx.coerceAtLeast(180) + 24).toFloat()
                            scope.launch {
                                try {
                                    dragOffsetY.animateTo(
                                        targetValue = targetOut,
                                        animationSpec = dismissOutSpring,
                                        initialVelocity = vy.coerceAtLeast(0f),
                                    )
                                    onDismiss()
                                } finally {
                                    GlassMotion.endGesture()
                                }
                            }
                        } else {
                            scope.launch {
                                try {
                                    dragOffsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = MotionTokens.GestureSnapBackSpring,
                                        initialVelocity = vy,
                                    )
                                } finally {
                                    GlassMotion.endGesture()
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            try {
                                dragOffsetY.animateTo(
                                    targetValue = 0f,
                                    animationSpec = MotionTokens.GestureSnapBackSpring,
                                )
                            } finally {
                                GlassMotion.endGesture()
                            }
                        }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        if (!seededStart) {
                            seededStart = true
                            velocityTracker.addPosition(change.previousUptimeMillis, Offset(0f, rawDragY))
                        }
                        rawDragY += dragAmount
                        velocityTracker.addPosition(change.uptimeMillis, Offset(0f, rawDragY))
                        val mapped = if (rawDragY >= 0f) {
                            rawDragY
                        } else {
                            MotionPhysics.rubberBandOffset(
                                rawOffsetPx = rawDragY,
                                limitPx = upwardRubberLimitPx,
                                coefficient = 0.38f,
                            )
                        }
                        scope.launch { dragOffsetY.snapTo(mapped) }
                    },
                )
            }
            .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
            .graphicsLayer {
                val dy = dragOffsetY.value
                if (dy > 0f) {
                    val h = drawerHeightPx.coerceAtLeast(160).toFloat()
                    val p = (dy / h).coerceIn(0f, 1f)
                    alpha = (1f - p * 0.42f).coerceIn(0.45f, 1f)
                }
            }
            .clip(shape)
            .background(surfaceColor)
            .border(borderWidthDp, borderColor, shape)
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(30.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(palette.mutedText.copy(alpha = if (dark) 0.32f else 0.24f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isY2k) "QUICK_ADD · 支持多选" else "添加附件与快捷动作 · 支持多选",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.mutedText,
            )
            Text(
                text = "收起",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = palette.mutedText,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDismiss()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        // Row 1: 4 equal-width optical media tiles with GPU-only staggered spring rise
        val mediaTiles = listOf(
            Triple(R.drawable.ic_kc_img_gallery, "图片", onPickImage),
            Triple(R.drawable.ic_kc_doc_pdf, "PDF", onPickPdf),
            Triple(R.drawable.ic_kc_video_reel, "音视频", onPickMedia),
            Triple(R.drawable.ic_kc_file_code, "文件", onPickFile),
        )
        val tileLiftPx = with(LocalDensity.current) { 12.dp.toPx() }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            mediaTiles.forEachIndexed { idx, (iconRes, label, onTap) ->
                val reveal = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    if (idx > 0) delay(idx * 22L)
                    reveal.animateTo(1f, animationSpec = MotionTokens.ColorOsPopoverRevealSpring)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            val p = reveal.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * tileLiftPx
                            val s = 0.93f + 0.07f * p
                            scaleX = s
                            scaleY = s
                        }
                        .springPress(0.94f)
                        .clip(tileShape)
                        .background(tileBg)
                        .border(0.65.dp, tileBorder, tileShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTap()
                        }
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KcIcon(
                        resId = iconRes,
                        size = 18.dp,
                        tint = if (isY2k) palette.accent else palette.foreground,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.secondaryText,
                        maxLines = 1,
                    )
                }
            }
        }

        // Row 2: Compact horizontal quick-action pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun QuickActionPill(iconRes: Int, label: String, accentTint: Boolean = false, onClick: () -> Unit) {
                Row(
                    modifier = Modifier
                        .springPress(0.95f)
                        .clip(CircleShape)
                        .background(tileBg)
                        .border(0.65.dp, tileBorder, CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KcIcon(
                        resId = iconRes,
                        size = 13.dp,
                        tint = if (accentTint) palette.accent else palette.mutedText,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.secondaryText,
                        maxLines = 1,
                    )
                }
            }

            QuickActionPill(R.drawable.ic_kc_at, "@ 文件", onClick = onInsertAt)
            QuickActionPill(R.drawable.ic_kc_slash_cmd, "/ 指令", onClick = onInsertSlash)
            if (onOpenWebParse != null) {
                QuickActionPill(R.drawable.ic_kc_globe, "解析网页", onClick = onOpenWebParse)
            }
            if (onStashDraft != null && hasText) {
                QuickActionPill(R.drawable.ic_kc_draft_stash, "暂存草稿", accentTint = true, onClick = onStashDraft)
            }
            if (onOpenStashSheet != null) {
                val stashLabel = if (stashedDraftCount > 0) "草稿箱 ($stashedDraftCount)" else "草稿箱"
                QuickActionPill(R.drawable.ic_kc_draft_stash, stashLabel, accentTint = stashedDraftCount > 0, onClick = onOpenStashSheet)
            }
        }
    }
}

internal fun formatCompactComposerModelLabel(cleanTitle: String, maxLen: Int = 18): String {
    val trimmed = cleanTitle.trim()
    if (trimmed.isEmpty()) return "模型"
    return trimmed
        .removePrefix("google/")
        .removePrefix("anthropic/")
        .removePrefix("openai/")
        .removePrefix("models/")
        .let { if (it.length > maxLen) it.take((maxLen - 1).coerceAtLeast(1)).trimEnd() + "…" else it }
}

private val MODEL_THINKING_SUFFIX_RE = Regex("-(off|minimal|low|medium|high|xhigh|max)$", RegexOption.IGNORE_CASE)

internal fun stripModelThinkingSuffix(modelId: String?): String? {
    val raw = modelId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (raw.startsWith("gpt-oss-", ignoreCase = true)) return raw
    return raw.replace(MODEL_THINKING_SUFFIX_RE, "")
}

internal fun matchesModelSelection(
    model: ModelDescriptor,
    selectedProvider: String?,
    selectedModelId: String?,
): Boolean {
    val targetId = selectedModelId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    val providerOk = selectedProvider.isNullOrBlank() || model.provider == selectedProvider
    if (!providerOk) return false
    if (model.id == targetId) return true
    val stripped = stripModelThinkingSuffix(targetId)
    return stripped != null && stripped != targetId && model.id == stripped
}

internal fun findMatchingModelDescriptor(
    models: List<ModelDescriptor>,
    provider: String?,
    modelId: String?,
): ModelDescriptor? {
    if (modelId.isNullOrBlank()) return null
    return models.find { matchesModelSelection(it, provider, modelId) }
        ?: models.find { matchesModelSelection(it, null, modelId) }
}

fun formatCleanModelName(name: String?, id: String?): String {
    val raw = name?.takeIf { it.isNotBlank() } ?: id ?: return "选择模型"
    val trimmed = raw.substringAfterLast('/')
    return trimmed
        .replace("deepseek-ai/", "")
        .replace("google/", "")
        .replace("anthropic/", "")
        .replace("meta-llama/", "")
        .replace("-", " ")
        .replace("_", " ")
        .replace("  ", " ")
        .trim()
}
