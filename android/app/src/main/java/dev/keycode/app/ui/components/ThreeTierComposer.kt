package dev.keycode.app.ui.components

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountQuota
import dev.keycode.app.data.AgyModeInfo
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.ModelDescriptor
import dev.keycode.app.data.SlashCommandDescriptor
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import androidx.compose.ui.graphics.Color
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

@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
@Composable
fun ThreeTierComposer(
    textState: State<String>,
    onTextChange: (String) -> Unit,
    isRunning: Boolean,
    provider: String?,
    modelId: String?,
    thinkingLevel: String,
    availableThinkingLevels: List<String>,
    models: List<ModelDescriptor>,
    commands: List<SlashCommandDescriptor>,
    contextStats: ContextStats,
    pendingAttachments: List<AttachmentRef>,
    onUploadAttachment: suspend (name: String, mime: String, base64: String) -> AttachmentRef?,
    onAddAttachment: (AttachmentRef) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onSelectModel: (ModelDescriptor) -> Unit,
    onSelectThinking: (String) -> Unit,
    onOpenContextSheet: () -> Unit,
    onSearchFiles: suspend (String) -> List<String>,
    onSend: (mode: String) -> Unit,
    onAbort: () -> Unit,
    onRefreshModels: (suspend () -> Result<Int>)? = null,
    /** Antigravity 会话的 ACP 模式（default / accept-edits / auto / plan）。 */
    agyModes: List<AgyModeInfo> = emptyList(),
    agySandboxAvailable: Boolean = true,
    agyMode: String? = null,
    onSelectAgyMode: ((String) -> Unit)? = null,
    /** 权限策略：follow / auto / ask。 */
    agyPermission: String = "follow",
    onSelectAgyPermission: ((String) -> Unit)? = null,
    driver: String = "pi",
    agyQuota: AgyAccountQuota? = null,
    onOpenAgyQuota: (() -> Unit)? = null,
    canCompact: Boolean = true,
    enterBehavior: String = "send",
) {
    // Reading the editor state here keeps every keystroke inside the composer's own scope.
    val text by textState

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showModelPicker by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }
    var showPermissionMenu by remember { mutableStateOf(false) }
    var showThinkingMenu by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var atSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSlashMenu by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }

    val handleUriPicked: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            scope.launch {
                uploading = true
                runCatching {
                    val cr = context.contentResolver
                    val mime = cr.getType(uri) ?: "application/octet-stream"
                    var name = "attachment"
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: name
                    }
                    val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    if (bytes.size > 12 * 1024 * 1024) {
                        Toast.makeText(context, "单个附件不能超过 12MB", Toast.LENGTH_SHORT).show()
                    } else if (bytes.isNotEmpty()) {
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        val ref = onUploadAttachment(name, mime, b64)
                        if (ref != null) onAddAttachment(ref)
                    }
                }.onFailure {
                    Toast.makeText(context, "读取附件失败", Toast.LENGTH_SHORT).show()
                }
                uploading = false
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), handleUriPicked)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), handleUriPicked)
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val joined = if (text.isBlank()) spoken else "${text.trimEnd()} $spoken"
                onTextChange(joined)
            }
        }
    }

    // Detect '/' or '@' trigger at tail of input
    val slashQuery = remember(text) {
        if (text.startsWith("/") && !text.contains(' ') && !text.contains('\n')) {
            text.drop(1).lowercase()
        } else {
            null
        }
    }
    val matchedCommands = remember(slashQuery, commands, canCompact) {
        if (slashQuery == null && !showSlashMenu) emptyList()
        else {
            val q = slashQuery.orEmpty()
            val builtIns = buildList {
                if (canCompact) {
                    add(SlashCommandDescriptor("compact", "压缩当前上下文并生成摘要", "builtin"))
                }
                add(SlashCommandDescriptor("clear", "开启全新会话上下文", "builtin"))
                add(SlashCommandDescriptor("git", "查看当前 Git 状态与分支更改", "builtin"))
                add(SlashCommandDescriptor("search", "在工作区中搜索文件与符号", "builtin"))
            }
            (builtIns + commands)
                .filter { q.isEmpty() || it.name.lowercase().contains(q) }
                .take(8)
        }
    }

    val currentModelObj = remember(provider, modelId, models) {
        models.find { it.provider == provider && it.id == modelId }
    }
    val cleanModelTitle = remember(currentModelObj, provider, modelId) {
        when {
            currentModelObj != null -> formatCleanModelName(currentModelObj.name, currentModelObj.id)
            !modelId.isNullOrBlank() -> formatCleanModelName(modelId, modelId)
            else -> "选择模型"
        }
    }

    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val surfaceAlpha = if (isDark) 0.68f else 0.76f

    Surface(
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = 0.dp, end = 10.dp, bottom = 6.dp)
            .liquidGlass(
                shape = RoundedCornerShape(22.dp),
                baseColor = palette.chrome,
                dark = isDark,
                shadowElevation = 6.dp,
                surfaceAlpha = surfaceAlpha,
                blurRadius = 14.dp,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val showSlashAutocomplete = matchedCommands.isNotEmpty() && (slashQuery != null || showSlashMenu)
            val showAtAutocomplete = !showSlashAutocomplete && atSuggestions.isNotEmpty()
            // Slash / @ Autocomplete overlay above composer
            AnimatedVisibility(
                visible = showSlashAutocomplete || showAtAutocomplete,
                enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
                exit = shrinkVertically(animationSpec = tween(140)) + fadeOut(MotionTokens.ExitFadeTween),
            ) {
                if (showSlashAutocomplete) {
                    AutocompleteCard(
                        items = matchedCommands.map { "/${it.name}" to it.description },
                        onPick = { picked ->
                            showSlashMenu = false
                            onTextChange("$picked ")
                        },
                        onDismiss = { showSlashMenu = false },
                    )
                } else if (showAtAutocomplete) {
                    AutocompleteCard(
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

            // Tier 1: Top Meta Row (Model + Thinking + Context/Cache Pill)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Model Pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.groupedCard.copy(alpha = 0.78f))
                        .clickable { showModelPicker = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PiBrandBadge(
                        size = 18.dp,
                        containerColor = palette.accentSoft,
                        contentColor = palette.accent,
                        driver = driver,
                    )
                    Text(
                        text = cleanModelTitle,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "选择模型",
                        modifier = Modifier.size(16.dp),
                        tint = palette.mutedText,
                    )
                }

                // Independent Reasoning Tier Pill；模型不支持调档时禁用，不展示伪选项
                val hasThinkingLevels = availableThinkingLevels.isNotEmpty()
                Box {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.groupedCard.copy(alpha = 0.78f))
                            .clickable(enabled = hasThinkingLevels) { showThinkingMenu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = if (hasThinkingLevels) {
                                "思考档位：${THINKING_LABELS[thinkingLevel] ?: thinkingLevel}"
                            } else {
                                "当前模型固定思考档位"
                            },
                            modifier = Modifier.size(17.dp),
                            tint = if (!hasThinkingLevels || thinkingLevel == "off") {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                        if (hasThinkingLevels && thinkingLevel != "off") {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 5.dp, bottom = 5.dp)
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showThinkingMenu && hasThinkingLevels,
                        onDismissRequest = { showThinkingMenu = false },
                    ) {
                        Text(
                            "选择思考档位",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        val levels = availableThinkingLevels
                        for (lv in levels) {
                            DropdownMenuItem(
                                text = { Text(THINKING_LABELS[lv] ?: lv) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Psychology,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                },
                                trailingIcon = {
                                    if (lv == thinkingLevel) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "当前档位",
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                },
                                onClick = {
                                    showThinkingMenu = false
                                    onSelectThinking(lv)
                                },
                            )
                        }
                    }
                }

            }

            // Tier 2: Attachment Strip + Input Card
            val inputFocus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.composer.copy(alpha = 0.42f))
                    .border(
                        width = 0.5.dp,
                        color = palette.separator.copy(alpha = 0.40f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        inputFocus.requestFocus()
                        keyboard?.show()
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (pendingAttachments.isNotEmpty() || uploading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (uploading) {
                            Text(
                                text = "正在上传附件…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        for (att in pendingAttachments) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = att.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除附件",
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onRemoveAttachment(att.id) },
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 28.dp)
                        .heightIn(max = 140.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            inputFocus.requestFocus()
                            keyboard?.show()
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val canSend = text.isNotBlank() || pendingAttachments.isNotEmpty()
                    val isSendOnEnter = enterBehavior == "send"
                    val haptic = LocalHapticFeedback.current

                    BasicTextField(
                        value = text,
                        onValueChange = { next ->
                            onTextChange(next)
                            val atIdx = next.lastIndexOf('@')
                            if (atIdx != -1 && (atIdx == 0 || next[atIdx - 1].isWhitespace())) {
                                val after = next.substring(atIdx + 1)
                                if (!after.contains(' ') && !after.contains('\n')) {
                                    scope.launch {
                                        atSuggestions = onSearchFiles(after).take(8)
                                    }
                                } else {
                                    atSuggestions = emptyList()
                                }
                            } else {
                                atSuggestions = emptyList()
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                            .defaultMinSize(minHeight = 28.dp)
                            .focusRequester(inputFocus)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                    if (isSendOnEnter) {
                                        if (event.isShiftPressed) {
                                            false
                                        } else {
                                            if (canSend) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onSend(if (isRunning) "steer" else "auto")
                                            }
                                            true
                                        }
                                    } else {
                                        if (event.isCtrlPressed || event.isMetaPressed) {
                                            if (canSend) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onSend(if (isRunning) "steer" else "auto")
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
                                    onSend(if (isRunning) "steer" else "auto")
                                }
                            },
                        ),
                        decorationBox = { innerTextField ->
                            if (text.isEmpty()) {
                                Text(
                                    text = if (isRunning) "输入指令引导当前任务…" else "输入消息…（/ 指令 · @ 文件）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        },
                    )
                }
            }

            // Tier 3: Bottom Quick Actions + Secondary Session Pills + Voice + Send/Abort
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        QuickChip(icon = Icons.Rounded.Add, label = "附件") {
                            showAttachMenu = true
                        }
                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("相册图片") },
                                onClick = {
                                    showAttachMenu = false
                                    imagePicker.launch("image/*")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("选择文件") },
                                onClick = {
                                    showAttachMenu = false
                                    filePicker.launch(arrayOf("*/*"))
                                },
                            )
                        }
                    }

                    QuickChip(icon = Icons.Rounded.Terminal, label = "/") {
                        if (!text.startsWith("/")) onTextChange("/$text")
                        showSlashMenu = !showSlashMenu
                    }

                    QuickChip(icon = Icons.Rounded.AlternateEmail, label = "@") {
                        onTextChange("$text@")
                        scope.launch {
                            atSuggestions = onSearchFiles("").take(8)
                        }
                    }
                }

                // 中段可横向滑动区：承载渠道模式、权限策略与额度摘要，不挤压左右按钮也不挤占模型栏。
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                // Context & Cache Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.groupedCard.copy(alpha = 0.78f))
                        .clickable { onOpenContextSheet() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // 数字滚动：百分比变化时平滑过渡，而不是直接跳数。
                    val animatedContextPct by animateFloatAsState(
                        targetValue = contextStats.contextPercent.toFloat(),
                        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
                        label = "ctx-percent",
                    )
                    val animatedCachePct by animateFloatAsState(
                        targetValue = contextStats.turnCacheHitRate.toFloat(),
                        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
                        label = "cache-percent",
                    )
                    val pctColor = if (contextStats.contextPercent >= 85.0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        text = String.format(Locale.US, "%.0f%%", animatedContextPct),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = pctColor,
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = String.format(Locale.US, "%.0f%%缓存", animatedCachePct),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.success,
                    )
                }
                    if (agyModes.isNotEmpty() && onSelectAgyMode != null) {
                        val currentMode = agyModes.firstOrNull { it.id == agyMode }
                        val modeLabel =
                            currentMode?.let { it.name.ifBlank { it.id } }
                                ?: agyMode?.takeIf { it.isNotBlank() }?.let {
                                    if (it == "auto" && !agySandboxAvailable) "Auto (受限)" else it
                                }
                                ?: agyModes.first().let { it.name.ifBlank { it.id } }
                        val modeColor =
                            if (agyMode == "auto" && !agySandboxAvailable) {
                                palette.warning
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        Box {
                            ComposerMetaChip(
                                text = modeLabel,
                                textColor = modeColor,
                                containerColor = palette.groupedCard.copy(alpha = 0.72f),
                                showDropdownArrow = true,
                                onClick = { showModeMenu = true },
                            )
                            DropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                                for (mode in agyModes) {
                                    val modeDisabled = mode.id == "auto" && !agySandboxAvailable
                                    DropdownMenuItem(
                                        enabled = !modeDisabled,
                                        text = {
                                            Column {
                                                Text(
                                                    if (modeDisabled) {
                                                        "${mode.name.ifBlank { mode.id }}（需开启沙盒）"
                                                    } else {
                                                        mode.name.ifBlank { mode.id }
                                                    },
                                                )
                                                mode.description?.takeIf { it.isNotBlank() }?.let {
                                                    Text(
                                                        text = it,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.mutedText,
                                                    )
                                                }
                                            }
                                        },
                                        onClick = {
                                            showModeMenu = false
                                            onSelectAgyMode(mode.id)
                                        },
                                    )
                                }
                                if (!agySandboxAvailable && agyModes.none { it.id == "auto" }) {
                                    DropdownMenuItem(
                                        enabled = false,
                                        text = {
                                            Text(
                                                text = "Auto 模式不可用：宿主机未启用 userns 沙盒",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.mutedText,
                                            )
                                        },
                                        onClick = {},
                                    )
                                }
                            }
                        }
                    }

                    if (agyModes.isNotEmpty() && onSelectAgyPermission != null) {
                        val permissionLabel =
                            when (agyPermission) {
                                "auto" -> "自动"
                                "ask" -> "询问"
                                else -> "跟随"
                            }
                        val permissionColor =
                            when (agyPermission) {
                                "auto" -> palette.success
                                "ask" -> palette.warning
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        Box {
                            ComposerMetaChip(
                                text = permissionLabel,
                                textColor = permissionColor,
                                containerColor = palette.groupedCard.copy(alpha = 0.72f),
                                showDropdownArrow = true,
                                onClick = { showPermissionMenu = true },
                            )
                            DropdownMenu(
                                expanded = showPermissionMenu,
                                onDismissRequest = { showPermissionMenu = false },
                            ) {
                                listOf(
                                    Triple("follow", "跟随全局", "用宿主机 daemon 的默认策略"),
                                    Triple("auto", "全部自动批准", "不再询问（相当于 skip-permissions）"),
                                    Triple("ask", "全部询问", "每个工具调用都先问我"),
                                ).forEach { (value, label, desc) ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(label)
                                                Text(
                                                    text = desc,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.mutedText,
                                                )
                                            }
                                        },
                                        onClick = {
                                            showPermissionMenu = false
                                            onSelectAgyPermission(value)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (onOpenAgyQuota != null) {
                        val minFrac = minAgyQuotaFraction(agyQuota)
                        val quotaTint =
                            when {
                                minFrac != null -> quotaLevelColor(minFrac, palette)
                                agyQuota?.error != null -> palette.warning
                                else -> palette.secondaryText
                            }
                        val quotaLabel =
                            when {
                                minFrac != null -> formatQuotaPercent(minFrac)
                                agyQuota?.error != null -> "异常"
                                else -> "额度"
                            }
                        ComposerMetaChip(
                            text = quotaLabel,
                            textColor = quotaTint,
                            containerColor = quotaTint.copy(alpha = 0.14f),
                            leadingDotColor = quotaTint,
                            onClick = onOpenAgyQuota,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(
                        modifier = Modifier
                            .size(34.dp)
                            .springPress(targetScale = 0.91f)
                            .clip(CircleShape)
                            .background(palette.cardAlt.copy(alpha = 0.48f)),
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，识别后将填入输入框")
                            }
                            runCatching { speechLauncher.launch(intent) }.onFailure {
                                Toast.makeText(context, "当前系统未安装语音识别服务", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "语音输入",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (isRunning && text.isBlank() && pendingAttachments.isEmpty()) {
                        ComposerSendButton(
                            icon = Icons.Rounded.Stop,
                            contentDescription = "停止",
                            onClick = onAbort,
                            containerColor = palette.danger,
                            contentColor = palette.canvas,
                        )
                    } else {
                        val canSend = text.isNotBlank() || pendingAttachments.isNotEmpty()
                        ComposerSendButton(
                            icon = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = if (isRunning) "引导发送" else "发送",
                            onClick = { if (canSend) onSend(if (isRunning) "steer" else "auto") },
                            enabled = canSend,
                            containerColor = if (canSend) palette.prominentAction else palette.groupedCard,
                            contentColor = if (canSend) palette.onProminentAction else palette.mutedText,
                        )
                    }
                }
            }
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
            onRefreshModels = onRefreshModels,
            onDismiss = { showModelPicker = false },
        )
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
            .springPress(targetScale = 0.93f, interactionSource = interactionSource)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardAlt.copy(alpha = 0.44f))
            .border(0.5.dp, palette.separator.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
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

@Composable
private fun ComposerMetaChip(
    text: String,
    textColor: Color,
    containerColor: Color,
    leadingDotColor: Color? = null,
    showDropdownArrow: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingDotColor != null) {
            StatusDot(leadingDotColor)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 1,
        )
        if (showDropdownArrow) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = palette.mutedText,
            )
        }
    }
}

@Composable
private fun AutocompleteCard(
    items: List<Pair<String, String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 200.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = 0.92f))
            .border(0.75.dp, palette.separator.copy(alpha = 0.75f), RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("快捷补全", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = palette.accent)
            Text(
                "收起",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                modifier = Modifier.clickable(onClick = onDismiss),
            )
        }
        HorizontalDivider(color = palette.separator.copy(alpha = 0.45f))
        LazyColumn {
            items(items) { (title, sub) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(title) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (sub.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
private fun ModelPickerSheet(
    models: List<ModelDescriptor>,
    selectedProvider: String?,
    selectedModelId: String?,
    onPick: (ModelDescriptor) -> Unit,
    onDismiss: () -> Unit,
    onRefreshModels: (suspend () -> Result<Int>)? = null,
    driver: String = "pi",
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
            .sortedByDescending { it.provider == selectedProvider && it.id == selectedModelId }
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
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
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索模型或供应商…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(filtered, key = { "${it.provider}:${it.id}" }) { m ->
                    val isSelected = m.provider == selectedProvider && m.id == selectedModelId
                    ListItem(
                        leadingContent = {
                            PiBrandBadge(
                                size = 28.dp,
                                containerColor = if (isSelected) palette.accentSoft else palette.groupedCard,
                                contentColor = if (isSelected) palette.accent else palette.secondaryText,
                                driver = driver,
                            )
                        },
                        headlineContent = {
                            Text(
                                formatCleanModelName(m.name, m.id),
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) palette.accent else palette.foreground,
                            )
                        },
                        supportingContent = {
                            val cap = buildString {
                                if (driver == "agy") {
                                    append("Antigravity ACP")
                                    if (m.id.isNotBlank() && m.id != m.name) {
                                        append(" · ${m.id}")
                                    }
                                } else {
                                    append(modelGroupKey(m))
                                    append(" · ${m.contextWindow / 1000}K")
                                    if (m.reasoning) append(" · 推理")
                                    if (m.supportsImage) append(" · 识图")
                                }
                            }
                            Text(cap, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                        },
                        trailingContent = {
                            if (isSelected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "当前选择",
                                    tint = palette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (isSelected) {
                                    Modifier
                                        .background(palette.accentSoft.copy(alpha = 0.35f))
                                        .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onPick(m) },
                    )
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
        if (driver == "agy") {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(size * 0.65f),
            )
        } else {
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
