package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.CheckpointDiffSummary
import dev.keycode.app.data.CheckpointRestoreResponse
import dev.keycode.app.data.DoctorCheckItem
import dev.keycode.app.data.DoctorReport
import dev.keycode.app.data.GitDiffFile
import dev.keycode.app.data.GitStashEntry
import dev.keycode.app.data.QueuedMessageItem
import dev.keycode.app.data.TurnCheckpointItem
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch

// --- Pure helpers (unit-tested in P2WorkflowKitTest) ---

internal fun formatCheckpointKindLabel(kind: String): String =
    when (kind.lowercase()) {
        "manual" -> "手动快照"
        "safety" -> "回滚保护"
        else -> "回合快照"
    }

internal fun formatDoctorCategoryLabel(category: String): String =
    when (category.lowercase()) {
        "engine" -> "多引擎驱动"
        "toolchain" -> "基础工具链"
        "runtime" -> "运行环境"
        "network" -> "网络与代理"
        else -> category
    }

internal fun suggestForkBranchName(threadTitle: String, fallbackSuffix: String = "alt"): String {
    val ascii =
        threadTitle
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(24)
    val base = ascii.ifBlank { fallbackSuffix }
    return "fork-$base"
}

internal fun summarizeQueuePreview(text: String, attachmentCount: Int): String {
    val normalized = text.replace(Regex("\\s+"), " ").trim()
    return when {
        normalized.isNotEmpty() && attachmentCount > 0 ->
            "${normalized.take(48)} (+${attachmentCount} 附件)"
        normalized.isNotEmpty() -> normalized.take(56)
        attachmentCount > 0 -> "[${attachmentCount} 个附件]"
        else -> "(空消息)"
    }
}

internal fun shortCheckpointTime(iso: String): String {
    val tIdx = iso.indexOf('T')
    if (tIdx <= 0 || tIdx + 6 > iso.length) return iso.take(16)
    val date = iso.substring(5, tIdx).replace('-', '/')
    val time = iso.substring(tIdx + 1, (tIdx + 6).coerceAtMost(iso.length))
    return "$date $time"
}

internal fun formatProjectActionSourceLabel(source: String): String =
    when (source.lowercase()) {
        "custom" -> "自定义"
        "npm" -> "NPM"
        "script" -> "脚本"
        "make" -> "Make"
        "gradle" -> "Gradle"
        "toolchain" -> "工具链"
        else -> source
    }

internal fun formatGitSyncBadge(ahead: Int, behind: Int): String =
    buildString {
        if (ahead > 0) append("↑$ahead")
        if (behind > 0) {
            if (isNotEmpty()) append(" ")
            append("↓$behind")
        }
    }

// --- P2-1: 回合代码检查点时间轴 & 一键回滚弹窗 ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckpointsSheet(
    checkpoints: List<TurnCheckpointItem>,
    loading: Boolean,
    onRefresh: () -> Unit,
    onCaptureManual: suspend (String?) -> Result<TurnCheckpointItem>,
    onLoadDiff: suspend (String) -> Result<CheckpointDiffSummary>,
    onRestore: suspend (String) -> Result<CheckpointRestoreResponse>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var capturing by remember { mutableStateOf(false) }
    var showCaptureDialog by remember { mutableStateOf(false) }
    var captureLabel by remember { mutableStateOf("") }

    var expandedDiffId by remember { mutableStateOf<String?>(null) }
    var diffCache by remember { mutableStateOf<Map<String, CheckpointDiffSummary>>(emptyMap()) }
    var loadingDiffId by remember { mutableStateOf<String?>(null) }

    var pendingRestore by remember { mutableStateOf<TurnCheckpointItem?>(null) }
    var restoring by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onRefresh() }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "代码检查点 (${checkpoints.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = "每轮对话前自动无损快照，不污染 Git 历史",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", modifier = Modifier.size(18.dp))
                    }
                    OutlinedButton(
                        onClick = { showCaptureDialog = true },
                        enabled = !capturing,
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("手动快照", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (loading && checkpoints.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else if (checkpoints.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.cardAlt)
                            .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无代码检查点。在 Git 工作区发送消息或点右上角「手动快照」即可生成。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(checkpoints, key = { _, it -> it.id }) { idx, chk ->
                        val isExpanded = expandedDiffId == chk.id
                        val diff = diffCache[chk.id]
                        val isSafety = chk.kind == "safety"
                        val isManual = chk.kind == "manual"
                        val rowReveal = rememberRevealProgress(key = chk.id, delayMs = idx.coerceAtMost(5) * 26)
                        val badgeColor =
                            when {
                                isSafety -> Color(0xFFF59E0B)
                                isManual -> Color(0xFF38BDF8)
                                else -> MaterialTheme.colorScheme.primary
                            }

                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .revealProgress(rowReveal)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.card)
                                    .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = "#${chk.seq}",
                                        style =
                                            MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = LocalCodeFontFamily.current,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                        color = badgeColor,
                                    )
                                    Box(
                                        modifier =
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(badgeColor.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = formatCheckpointKindLabel(chk.kind),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeColor,
                                        )
                                    }
                                    Text(
                                        text = chk.label.ifBlank { "回合快照" },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = shortCheckpointTime(chk.createdAt),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                                    color = palette.mutedText,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text =
                                        buildString {
                                            append(chk.treeSha.take(7))
                                            if (!chk.branch.isNullOrBlank()) append(" · ${chk.branch}")
                                            if (chk.fileCount > 0) append(" · ${chk.fileCount} 文件")
                                        },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                                    color = palette.mutedText,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        onClick = {
                                            if (isExpanded) {
                                                expandedDiffId = null
                                            } else {
                                                expandedDiffId = chk.id
                                                loadingDiffId = chk.id
                                                scope.launch {
                                                    onLoadDiff(chk.id)
                                                        .onSuccess { d -> diffCache = diffCache + (chk.id to d) }
                                                        .onFailure { e ->
                                                            Toast.makeText(context, e.message ?: "对比失败", Toast.LENGTH_SHORT).show()
                                                        }
                                                    loadingDiffId = null
                                                }
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Rounded.Difference, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(if (isExpanded) "收起" else "对比", style = MaterialTheme.typography.labelMedium)
                                    }
                                    TextButton(
                                        onClick = { pendingRestore = chk },
                                        enabled = !restoring,
                                    ) {
                                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(if (isSafety) "撤销回滚" else "回滚", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isExpanded,
                                enter = expandVertically(animationSpec = MotionTokens.SheetExpandSpring) + fadeIn(MotionTokens.FadeTween),
                                exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.cardAlt)
                                            .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (loadingDiffId == chk.id) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Text("正在对比工作区差异…", style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else if (diff != null) {
                                        Text(
                                            text =
                                                if (diff.filesChanged == 0) {
                                                    "当前工作区与该检查点完全一致"
                                                } else {
                                                    "${diff.filesChanged} 个文件有变更 (+${diff.insertions} / -${diff.deletions})"
                                                },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        if (diff.statText.isNotBlank()) {
                                            Text(
                                                text = diff.statText,
                                                style =
                                                    MaterialTheme.typography.bodySmall.copy(
                                                        fontFamily = LocalCodeFontFamily.current,
                                                        fontSize = 11.sp,
                                                    ),
                                                color = palette.secondaryText,
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCaptureDialog) {
        AlertDialog(
            onDismissRequest = { showCaptureDialog = false },
            title = { Text("创建手动代码快照") },
            text = {
                OutlinedTextField(
                    value = captureLabel,
                    onValueChange = { captureLabel = it },
                    label = { Text("备注标签（可选）") },
                    placeholder = { Text("例如：重构前保底") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        capturing = true
                        val label = captureLabel.trim().ifBlank { null }
                        showCaptureDialog = false
                        captureLabel = ""
                        scope.launch {
                            onCaptureManual(label)
                                .onSuccess {
                                    Toast.makeText(context, "已创建代码快照 #${it.seq}", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { e ->
                                    Toast.makeText(context, e.message ?: "快照失败", Toast.LENGTH_SHORT).show()
                                }
                            capturing = false
                        }
                    },
                ) {
                    Text("立即拍摄")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        captureLabel = ""
                        showCaptureDialog = false
                    },
                ) { Text("取消") }
            },
        )
    }

    pendingRestore?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!restoring) pendingRestore = null },
            title = {
                Text("回滚工作区到 #${target.seq}？")
            },
            text = {
                Text(
                    "将把工作区代码恢复到「${target.label.ifBlank { "回合快照" }}」（${target.treeSha.take(7)}）。\n\n" +
                        "回滚前会自动拍一份「回滚保护」快照，可随时一键撤销，且绝不会删除 .gitignore 忽略的依赖和配置目录。",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                Button(
                    enabled = !restoring,
                    onClick = {
                        restoring = true
                        scope.launch {
                            onRestore(target.id)
                                .onSuccess { res ->
                                    diffCache = emptyMap()
                                    expandedDiffId = null
                                    Toast.makeText(
                                        context,
                                        "已回滚到 #${res.restored.seq}（恢复 ${res.restoredFiles} / 清理 ${res.removedFiles} 文件）",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                                .onFailure { e ->
                                    Toast.makeText(context, e.message ?: "回滚失败", Toast.LENGTH_SHORT).show()
                                }
                            restoring = false
                            pendingRestore = null
                        }
                    },
                ) {
                    Text(if (restoring) "回滚中…" else "确认回滚")
                }
            },
            dismissButton = {
                TextButton(enabled = !restoring, onClick = { pendingRestore = null }) { Text("取消") }
            },
        )
    }
}

// --- P2-2: 运行中待发消息队列胶囊条 ---

@Composable
fun QueuedMessagesStrip(
    items: List<QueuedMessageItem>,
    onSendNow: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(true) }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "queue-chevron-rot",
    )

    AnimatedVisibility(
        visible = items.isNotEmpty(),
        enter = expandVertically(animationSpec = MotionTokens.SheetExpandSpring) + fadeIn(MotionTokens.FadeTween),
        exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        modifier = modifier,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.card)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Queue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "待发队列 · ${items.size} 条（本轮结束后自动发送）",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        modifier =
                            Modifier
                                .springPress(0.92f)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onClearAll()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotationState.value },
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = MotionTokens.SheetExpandSpring) + fadeIn(MotionTokens.FadeTween),
                exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items.forEachIndexed { idx, item ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.cardAlt)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                                color = palette.mutedText,
                            )
                            Text(
                                text = summarizeQueuePreview(item.text, item.attachmentIds.size),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = "立即插队发送",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier =
                                    Modifier
                                        .springPress(0.88f)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSendNow(item.id)
                                        }
                                        .padding(1.dp),
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除",
                                tint = palette.mutedText,
                                modifier =
                                    Modifier
                                        .springPress(0.88f)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onRemove(item.id)
                                        }
                                        .padding(1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- P2-2: 会话分叉弹窗 ---

@Composable
fun ForkThreadDialog(
    sourceTitle: String,
    upToMessagePreview: String?,
    isHubThread: Boolean = false,
    onConfirm: (title: String, createWorktree: Boolean, branchName: String?, hubNewWorktree: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(sourceTitle) {
        val clean = sourceTitle.replace(Regex("\\s*\\(分叉(?:\\s*\\d+)?\\)\\s*$"), "").trim().ifBlank { "新会话" }
        mutableStateOf("$clean (分叉)")
    }
    var createWorktree by remember { mutableStateOf(false) }
    var useHubNativeWorktree by remember(isHubThread) { mutableStateOf(isHubThread) }
    var branchName by remember(sourceTitle) { mutableStateOf(suggestForkBranchName(sourceTitle)) }
    val palette = LocalKeyCodePalette.current

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = null) },
        title = { Text("分叉出新会话") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text =
                        when {
                            !upToMessagePreview.isNullOrBlank() && isHubThread ->
                                "将从以下节点分叉新会话（原会话不受影响，优先走 Hub 原生轨迹分叉，失败时回落克隆历史）：\n「${upToMessagePreview.take(64)}」"
                            !upToMessagePreview.isNullOrBlank() ->
                                "将保留截止此消息的历史上下文并创建新会话（原会话不受影响）：\n「${upToMessagePreview.take(64)}」"
                            isHubThread ->
                                "将从当前会话末尾创建分支（优先走 Hub 原生分叉以保留轨迹与缓存，原会话不受影响）。"
                            else ->
                                "将完整克隆当前会话历史并创建新会话（不重复计费，原会话不受影响）。"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("新会话标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "同时创建独立 Git Worktree",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = "隔离两套代码改动，适合做 A/B 方案对比",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Switch(checked = createWorktree, onCheckedChange = { createWorktree = it })
                }
                AnimatedVisibility(
                    visible = createWorktree,
                    enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
                    exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isHubThread) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Hub 原生 Worktree 分叉",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = "由 agy --hub 创建工作树；若未返回隔离目录则自动回退为本地 Git Worktree",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                                Switch(
                                    checked = useHubNativeWorktree,
                                    onCheckedChange = { useHubNativeWorktree = it },
                                )
                            }
                        }
                        if (!isHubThread || !useHubNativeWorktree) {
                            OutlinedTextField(
                                value = branchName,
                                onValueChange = { branchName = it },
                                label = { Text("新分支名") },
                                singleLine = true,
                                keyboardOptions =
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Ascii,
                                        autoCorrectEnabled = false,
                                    ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val hubNative = createWorktree && isHubThread && useHubNativeWorktree
                    onConfirm(
                        title.trim().ifBlank { "$sourceTitle (分叉)" },
                        createWorktree,
                        if (createWorktree && !hubNative) branchName.trim().ifBlank { null } else null,
                        hubNative,
                    )
                },
            ) {
                Text("创建分叉")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// --- P2-3: 全引擎与宿主机环境一键体检卡片 ---

@Composable
fun DoctorHealthCard(
    report: DoctorReport?,
    loading: Boolean,
    error: String?,
    onRunDoctor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val spinAngleState = if (loading && LocalRunningAnimationsActive.current) {
        val spinTransition = rememberInfiniteTransition(label = "doctor-spin")
        spinTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 900, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "doctor-spin-angle",
        )
    } else {
        null
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.card)
                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                .animateContentSize(animationSpec = MotionTokens.ExpandSpring)
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.HealthAndSafety,
                    contentDescription = null,
                    tint =
                        when (report?.overallStatus) {
                            "error" -> Color(0xFFEF4444)
                            "warn" -> Color(0xFFF59E0B)
                            "ok" -> Color(0xFF22C55E)
                            else -> MaterialTheme.colorScheme.primary
                        },
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        text = "全引擎与宿主机体检 (Doctor)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text =
                            if (report != null) {
                                "正常 ${report.okCount} · 警告 ${report.warnCount} · 异常 ${report.errorCount}"
                            } else {
                                "一键检测 agy / pi / claude / codex、工具链、代理与推送"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            }
            OutlinedButton(
                onClick = onRunDoctor,
                enabled = !loading,
                modifier = Modifier.springPress(0.95f),
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier =
                        Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = spinAngleState?.value ?: 0f },
                )
                Spacer(Modifier.width(4.dp))
                Text(if (loading) "体检中" else "一键体检", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = "体检失败：$error",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (report != null && report.checks.isNotEmpty()) {
            val grouped = report.checks.groupBy { it.category }
            val order = listOf("engine", "toolchain", "runtime", "network")
            var staggerIndex = 0
            order.forEach { cat ->
                val list = grouped[cat].orEmpty()
                if (list.isEmpty()) return@forEach
                Text(
                    text = formatDoctorCategoryLabel(cat),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { item ->
                        val rowReveal =
                            rememberRevealProgress(
                                key = "${report.checkedAt}:${item.id}",
                                delayMs = staggerIndex.coerceAtMost(7) * 24,
                            )
                        staggerIndex += 1
                        DoctorCheckRow(
                            item = item,
                            modifier = Modifier.revealProgress(rowReveal, riseDp = 6),
                            onCopyFix = { cmd ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("apsis-doctor-fix", cmd))
                                Toast.makeText(context, "已复制修复命令", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DoctorCheckRow(
    item: DoctorCheckItem,
    onCopyFix: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val (statusIcon, statusColor) =
        when (item.status) {
            "error" -> Icons.Rounded.ErrorOutline to Color(0xFFEF4444)
            "warn" -> Icons.Rounded.WarningAmber to Color(0xFFF59E0B)
            else -> Icons.Rounded.CheckCircle to Color(0xFF22C55E)
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.cardAlt)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = statusIcon,
                contentDescription = item.status,
                tint = statusColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!item.version.isNullOrBlank()) {
                Text(
                    text = item.version.take(28),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontFamily = LocalCodeFontFamily.current,
                            fontSize = 10.sp,
                        ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = item.summary,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
        )
        if (!item.detail.isNullOrBlank()) {
            Text(
                text = item.detail,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = palette.mutedText,
            )
        }
        if (!item.fixCommand.isNullOrBlank()) {
            Row(
                modifier =
                    Modifier
                        .springPress(0.95f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(statusColor.copy(alpha = 0.12f))
                        .clickable { onCopyFix(item.fixCommand) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = item.fixCommand,
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontFamily = LocalCodeFontFamily.current,
                            fontSize = 10.sp,
                        ),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// --- P2-4: Git 分支 / Pull / Push / Stash 操作条与弹窗 ---

@Composable
fun GitSyncActionStrip(
    branch: String?,
    ahead: Int,
    behind: Int,
    stashCount: Int,
    busyAction: String?,
    onOpenBranches: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onOpenStash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GitSyncPill(
            icon = Icons.AutoMirrored.Rounded.CallSplit,
            label = branch?.take(18)?.ifBlank { "分支" } ?: "分支",
            busy = busyAction == "checkout",
            accent = false,
            onClick = onOpenBranches,
        )
        GitSyncPill(
            icon = Icons.Rounded.CloudDownload,
            label = if (behind > 0) "Pull ↓$behind" else "Pull",
            busy = busyAction == "pull",
            accent = behind > 0,
            onClick = onPull,
        )
        GitSyncPill(
            icon = Icons.Rounded.CloudUpload,
            label = if (ahead > 0) "Push ↑$ahead" else "Push",
            busy = busyAction == "push",
            accent = ahead > 0,
            onClick = onPush,
        )
        GitSyncPill(
            icon = Icons.Rounded.Inventory2,
            label = if (stashCount > 0) "Stash ($stashCount)" else "Stash",
            busy = busyAction == "stash",
            accent = stashCount > 0,
            onClick = onOpenStash,
        )
    }
}

@Composable
private fun GitSyncPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    busy: Boolean,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val tint by animateColorAsState(
        targetValue = if (accent) palette.accent else palette.foreground,
        animationSpec = tween(durationMillis = 150),
        label = "git-pill-tint",
    )
    val bg by animateColorAsState(
        targetValue = if (accent) palette.accentSoft else palette.card,
        animationSpec = tween(durationMillis = 150),
        label = "git-pill-bg",
    )
    val border by animateColorAsState(
        targetValue = if (accent) palette.accent.copy(alpha = 0.35f) else palette.border,
        animationSpec = tween(durationMillis = 150),
        label = "git-pill-border",
    )
    Row(
        modifier =
            Modifier
                .springPress(0.93f)
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .border(width = 0.75.dp, color = border, shape = RoundedCornerShape(10.dp))
                .clickable(enabled = !busy) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = tint)
        } else {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1,
        )
    }
}

/**
 * Wave P9-2：按关键词筛选 Git 分支（命中时将当前分支置顶，大小写不敏感）。
 */
internal fun filterGitBranches(
    branches: List<String>,
    query: String,
    currentBranch: String?,
): List<String> {
    val q = query.trim().lowercase()
    val matched = if (q.isEmpty()) branches else branches.filter { it.lowercase().contains(q) }
    if (currentBranch.isNullOrBlank()) return matched
    return matched.sortedByDescending { it == currentBranch }
}

/**
 * Wave P9-2：判断是否为可安全删除的本地分支（排除当前分支、HEAD 及远端引用）。
 */
internal fun isDeletableLocalBranch(
    branch: String,
    currentBranch: String?,
): Boolean {
    val clean = branch.trim()
    if (clean.isEmpty() || clean == "HEAD") return false
    if (clean == currentBranch) return false
    if (clean.startsWith("origin/") || clean.startsWith("remotes/")) return false
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitBranchSheet(
    currentBranch: String?,
    branches: List<String>,
    busy: Boolean,
    onCheckout: (branch: String, create: Boolean) -> Unit,
    onDeleteBranch: ((branch: String, force: Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    var newBranch by remember { mutableStateOf("") }
    var filterQuery by remember { mutableStateOf("") }
    var pendingDeleteBranch by remember { mutableStateOf<String?>(null) }
    var forceDelete by remember { mutableStateOf(false) }
    val filteredBranches = remember(branches, filterQuery, currentBranch) {
        filterGitBranches(branches, filterQuery, currentBranch)
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "切换、新建或清理分支 (${branches.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newBranch,
                    onValueChange = { newBranch = it },
                    label = { Text("新建分支名") },
                    placeholder = { Text("例如 feat/p9-sync") },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                        ),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = !busy && newBranch.trim().isNotEmpty(),
                    onClick = { onCheckout(newBranch.trim(), true) },
                ) {
                    Text("新建")
                }
            }
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = { Text("筛选分支…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = if (filterQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { filterQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                        }
                    }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider(color = palette.border)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (filteredBranches.isEmpty()) {
                    item {
                        Text(
                            text = "未找到匹配「$filterQuery」的分支",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
                itemsIndexed(filteredBranches, key = { _, it -> it }) { idx, b ->
                    val isCurrent = b == currentBranch
                    val canDelete = onDeleteBranch != null && isDeletableLocalBranch(b, currentBranch)
                    val rowReveal = rememberRevealProgress(key = b, delayMs = idx.coerceAtMost(5) * 22)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .revealProgress(rowReveal, riseDp = 6)
                                .springPress(0.97f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCurrent) palette.accentSoft else palette.cardAlt)
                                .clickable(enabled = !busy && !isCurrent) { onCheckout(b, false) }
                                .padding(start = 12.dp, end = if (canDelete) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = b,
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = LocalCodeFontFamily.current,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                ),
                            color = if (isCurrent) palette.accent else palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isCurrent) {
                            Text(
                                text = "当前",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.accent,
                            )
                        } else if (canDelete) {
                            IconButton(
                                enabled = !busy,
                                onClick = {
                                    forceDelete = false
                                    pendingDeleteBranch = b
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除分支 $b",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteBranch?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteBranch = null },
            title = { Text("删除本地分支") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "确认删除本地分支「$target」？默认执行安全删除（git branch -d），仅允许删除已合并分支。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "强制删除未合并分支 (-D)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (forceDelete) palette.danger else palette.foreground,
                        )
                        Switch(checked = forceDelete, onCheckedChange = { forceDelete = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val isForce = forceDelete
                        pendingDeleteBranch = null
                        onDeleteBranch?.invoke(target, isForce)
                    },
                ) { Text(if (forceDelete) "强制删除" else "确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBranch = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitStashSheet(
    stashes: List<GitStashEntry>,
    hasChanges: Boolean,
    busy: Boolean,
    onPushStash: (message: String?) -> Unit,
    onPopStash: (stashRef: String) -> Unit,
    onApplyStash: ((stashRef: String) -> Unit)? = null,
    onDropStash: ((stashRef: String) -> Unit)? = null,
    onLoadStashDiff: (suspend (stashRef: String) -> List<GitDiffFile>)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val scope = rememberCoroutineScope()
    var memo by remember { mutableStateOf("") }
    var expandedRef by remember { mutableStateOf<String?>(null) }
    var diffCache by remember { mutableStateOf<Map<String, List<GitDiffFile>>>(emptyMap()) }
    var diffLoadingRef by remember { mutableStateOf<String?>(null) }
    var diffErrorByRef by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pendingDropEntry by remember { mutableStateOf<GitStashEntry?>(null) }

    fun toggleStashPreview(ref: String) {
        if (expandedRef == ref) {
            expandedRef = null
            return
        }
        expandedRef = ref
        if (onLoadStashDiff == null || diffCache.containsKey(ref) || diffLoadingRef == ref) return
        diffLoadingRef = ref
        diffErrorByRef = diffErrorByRef - ref
        scope.launch {
            runCatching { onLoadStashDiff(ref) }
                .onSuccess { files -> diffCache = diffCache + (ref to files) }
                .onFailure { err -> diffErrorByRef = diffErrorByRef + (ref to (err.message ?: "读取 Stash 差异失败")) }
            if (diffLoadingRef == ref) diffLoadingRef = null
        }
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Git Stash 暂存栈 (${stashes.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("暂存备注（可选）") },
                    placeholder = { Text("例如 切分支前临时保存") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = !busy && hasChanges,
                    onClick = {
                        onPushStash(memo.trim().ifBlank { null })
                        memo = ""
                    },
                ) {
                    Text("暂存")
                }
            }
            if (stashes.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardAlt)
                            .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前没有 Stash 暂存记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(stashes, key = { _, it -> it.ref }) { idx, entry ->
                        val rowReveal = rememberRevealProgress(key = entry.ref, delayMs = idx.coerceAtMost(5) * 24)
                        val isExpanded = expandedRef == entry.ref
                        val cachedFiles = diffCache[entry.ref]
                        val isDiffLoading = diffLoadingRef == entry.ref
                        val diffErr = diffErrorByRef[entry.ref]
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .revealProgress(rowReveal, riseDp = 6)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.cardAlt)
                                    .border(
                                        0.75.dp,
                                        if (isExpanded) palette.accent.copy(alpha = 0.45f) else palette.hairline,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = onLoadStashDiff != null) { toggleStashPreview(entry.ref) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${entry.ref} · ${entry.relativeTime}",
                                        style =
                                            MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = codeFont,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                        color = palette.accent,
                                    )
                                    Text(
                                        text = entry.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (onLoadStashDiff != null) {
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (isExpanded) "收起预览" else "预览改动",
                                        tint = palette.mutedText,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (onLoadStashDiff != null) {
                                    Text(
                                        text = if (isExpanded) "收起" else "预览",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isExpanded) palette.accent else palette.secondaryText,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isExpanded) palette.accentSoft else palette.well)
                                            .clickable { toggleStashPreview(entry.ref) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (onApplyStash != null) {
                                    Text(
                                        text = "应用",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.well)
                                            .border(0.75.dp, palette.hairline, CircleShape)
                                            .clickable(enabled = !busy) { onApplyStash(entry.ref) }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = "弹出",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.accentSoft)
                                        .clickable(enabled = !busy) { onPopStash(entry.ref) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                                if (onDropStash != null) {
                                    IconButton(
                                        enabled = !busy,
                                        onClick = { pendingDropEntry = entry },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除 ${entry.ref}",
                                            tint = palette.danger,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                            }
                            if (isExpanded) {
                                HorizontalDivider(color = palette.hairline, thickness = 0.6.dp)
                                when {
                                    isDiffLoading -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(vertical = 4.dp),
                                        ) {
                                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = palette.accent)
                                            Text("正在加载差异预览…", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                                        }
                                    }
                                    diffErr != null -> {
                                        Text(diffErr, style = MaterialTheme.typography.labelSmall, color = palette.danger)
                                    }
                                    cachedFiles.isNullOrEmpty() -> {
                                        Text("（该暂存记录无可展示文本差异）", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                                    }
                                    else -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            cachedFiles.take(8).forEach { file ->
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(palette.well.copy(alpha = 0.65f))
                                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Text(
                                                            text = file.path,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold),
                                                            color = palette.foreground,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        Text(
                                                            text = "+${file.insertions} -${file.deletions}",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                                            color = palette.secondaryText,
                                                        )
                                                    }
                                                    val previewSnippet = remember(file.patch) {
                                                        file.patch
                                                            .lineSequence()
                                                            .filter { it.startsWith("+") || it.startsWith("-") || it.startsWith("@@") }
                                                            .filterNot { it.startsWith("+++") || it.startsWith("---") }
                                                            .take(6)
                                                            .joinToString("\n")
                                                    }
                                                    if (previewSnippet.isNotBlank()) {
                                                        Text(
                                                            text = previewSnippet,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = codeFont,
                                                                fontSize = 10.sp,
                                                                lineHeight = 14.sp,
                                                            ),
                                                            color = palette.secondaryText,
                                                            maxLines = 6,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            if (cachedFiles.size > 8) {
                                                Text(
                                                    text = "…以及其余 ${cachedFiles.size - 8} 个变更文件",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.mutedText,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDropEntry?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDropEntry = null },
            title = { Text("删除暂存记录") },
            text = {
                Text(
                    text = "确认删除「${target.ref}」（${target.summary}）？删除后将无法通过 Stash 找回。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ref = target.ref
                        pendingDropEntry = null
                        if (expandedRef == ref) expandedRef = null
                        onDropStash?.invoke(ref)
                    },
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDropEntry = null }) {
                    Text("取消")
                }
            },
        )
    }
}
