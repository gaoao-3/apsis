package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.FilePreviewResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.RemoteHostSnapshot
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.prioritizePeerThreads
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// ═════════════════════════════════════════════════════════════════════════════
// P4-1: 轻量代码编辑 & 逐 Hunk 补丁提取纯逻辑（单测覆盖）
// ═════════════════════════════════════════════════════════════════════════════

data class QuickDiffLine(
    val prefix: Char, // '+', '-', ' '
    val lineNumber: Int?,
    val text: String,
)

data class QuickDiffSummary(
    val addedCount: Int,
    val removedCount: Int,
    val lines: List<QuickDiffLine>,
)

object P4CodeEditHelper {
    /**
     * 从完整文件 Unified Diff 中提取目标 `@@ ... @@` 所在的单个独立 Hunk 补丁，
     * 供服务端 `git apply --cached -` 精确暂存该片段而不影响同一文件的其他改动。
     */
    fun extractHunkPatch(fullPatch: String, targetHunkHeader: String): String? {
        val rawLines = fullPatch.replace("\r\n", "\n").split('\n')
        val firstHunkIdx = rawLines.indexOfFirst { it.startsWith("@@ ") }
        if (firstHunkIdx <= 0) return null

        val headerLines = rawLines.subList(0, firstHunkIdx)
        val hasStandardHeaders = headerLines.any { it.startsWith("--- ") } && headerLines.any { it.startsWith("+++ ") }
        if (!hasStandardHeaders) return null

        val startIdx = rawLines.indexOfFirst { it == targetHunkHeader }
        if (startIdx < firstHunkIdx) return null

        var endIdx = startIdx + 1
        while (endIdx < rawLines.size && !rawLines[endIdx].startsWith("@@ ") && !rawLines[endIdx].startsWith("diff --git ")) {
            endIdx++
        }
        // 去掉尾部多余空行，避免 git apply 误判多出的上下文空行
        while (endIdx > startIdx + 1 && rawLines[endIdx - 1].isEmpty()) {
            endIdx--
        }
        val body = rawLines.subList(startIdx, endIdx)
        if (body.size <= 1) return null
        return (headerLines + body).joinToString("\n") + "\n"
    }

    /** 轻量级保存前差异预览（按行比对并保留变更行上下 2 行上下文）。 */
    fun computeQuickDiff(original: String, edited: String): QuickDiffSummary {
        if (original == edited) return QuickDiffSummary(0, 0, emptyList())
        val a = original.replace("\r\n", "\n").split('\n')
        val b = edited.replace("\r\n", "\n").split('\n')

        // 找公共前后缀，精准聚焦局部编辑区域
        var prefix = 0
        val minLen = minOf(a.size, b.size)
        while (prefix < minLen && a[prefix] == b[prefix]) prefix++

        var suffix = 0
        while (suffix < (minLen - prefix) && a[a.size - 1 - suffix] == b[b.size - 1 - suffix]) suffix++

        val removed = a.subList(prefix, a.size - suffix)
        val added = b.subList(prefix, b.size - suffix)

        val preview = mutableListOf<QuickDiffLine>()
        val ctxBeforeStart = (prefix - 2).coerceAtLeast(0)
        for (i in ctxBeforeStart until prefix) {
            preview.add(QuickDiffLine(' ', i + 1, a[i]))
        }
        removed.forEachIndexed { idx, line ->
            preview.add(QuickDiffLine('-', prefix + idx + 1, line))
        }
        added.forEachIndexed { idx, line ->
            preview.add(QuickDiffLine('+', prefix + idx + 1, line))
        }
        val ctxAfterStart = b.size - suffix
        val ctxAfterEnd = (ctxAfterStart + 2).coerceAtMost(b.size)
        for (i in ctxAfterStart until ctxAfterEnd) {
            preview.add(QuickDiffLine(' ', i + 1, b[i]))
        }

        return QuickDiffSummary(
            addedCount = added.size,
            removedCount = removed.size,
            lines = preview,
        )
    }

    /** 在当前光标选区处插入编程符号并推进光标。 */
    fun insertSymbolAtSelection(current: TextFieldValue, symbol: String): TextFieldValue {
        val text = current.text
        val start = current.selection.min.coerceIn(0, text.length)
        val end = current.selection.max.coerceIn(start, text.length)
        val nextText = text.substring(0, start) + symbol + text.substring(end)
        val cursor = start + symbol.length
        return TextFieldValue(text = nextText, selection = TextRange(cursor))
    }
}

private val CODE_EDIT_SYMBOLS = listOf(
    "  " to "Tab",
    "{" to "{",
    "}" to "}",
    "(" to "(",
    ")" to ")",
    "[" to "[",
    "]" to "]",
    "=>" to "=>",
    ":" to ":",
    ";" to ";",
    "\"" to "\"",
    "'" to "'",
    "=" to "=",
    "/" to "/",
    "_" to "_",
    "-" to "-",
)

@Composable
fun QuickEditFileDialog(
    file: FilePreviewResponse,
    onSave: suspend (newContent: String, expectedSha256: String?) -> Result<FilePreviewResponse>,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val originalText = remember(file.relativePath, file.sha256, file.content) { file.content.orEmpty() }
    var fieldValue by remember(file.relativePath, file.sha256) {
        mutableStateOf(TextFieldValue(originalText))
    }
    var showDiffPreview by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val isDirty = fieldValue.text != originalText
    val diffSummary = remember(originalText, fieldValue.text, showDiffPreview) {
        if (showDiffPreview) P4CodeEditHelper.computeQuickDiff(originalText, fieldValue.text) else null
    }
    val lineCount = remember(fieldValue.text) { fieldValue.text.count { it == '\n' } + 1 }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !saving),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = palette.canvas,
            contentColor = palette.foreground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // 顶部编辑栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.chrome)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.card)
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .clickable(enabled = !saving) { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.foreground, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontFamily = mono),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isDirty) {
                                Text(
                                    text = "● 未保存",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.warning,
                                )
                            }
                        }
                        Text(
                            text = "${file.relativePath} · $lineCount 行",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // 对比切换
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showDiffPreview) palette.accentSoft else palette.card)
                            .border(1.dp, if (showDiffPreview) palette.accent else palette.border, RoundedCornerShape(10.dp))
                            .clickable(enabled = isDirty && !saving) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showDiffPreview = !showDiffPreview
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (showDiffPreview) Icons.Rounded.Edit else Icons.Rounded.Difference,
                            contentDescription = null,
                            tint = if (isDirty) palette.accent else palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (showDiffPreview) "编辑" else "对比",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isDirty) palette.accent else palette.mutedText,
                        )
                    }
                    // 保存按钮
                    val canSave = isDirty && !saving
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (canSave) palette.accent else palette.cardAlt)
                            .clickable(enabled = canSave) {
                                saving = true
                                errorText = null
                                scope.launch {
                                    val res = onSave(fieldValue.text, file.sha256)
                                    res.onSuccess {
                                        Toast.makeText(context, "已保存 ${file.name}", Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    }.onFailure { err ->
                                        errorText = err.message ?: "保存失败"
                                    }
                                    saving = false
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = palette.onAccent,
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (canSave) palette.onAccent else palette.mutedText,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = if (saving) "保存中" else "保存",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (canSave) palette.onAccent else palette.mutedText,
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.dangerSoft)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }

                // 主区域：编辑器或保存前 Diff 预览
                if (showDiffPreview && diffSummary != null) {
                    val emerald = if (dark) Color(0xFF4ADE80) else Color(0xFF15803D)
                    val coral = if (dark) Color(0xFFFB7185) else Color(0xFFDC2626)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(palette.codeBackground)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "保存前变更预览：+${diffSummary.addedCount} / -${diffSummary.removedCount} 行",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontFamily = mono),
                            color = palette.accent,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        diffSummary.lines.forEach { d ->
                            val rowBg = when (d.prefix) {
                                '+' -> emerald.copy(alpha = 0.14f)
                                '-' -> coral.copy(alpha = 0.14f)
                                else -> Color.Transparent
                            }
                            val fg = when (d.prefix) {
                                '+' -> emerald
                                '-' -> coral
                                else -> palette.codeText.copy(alpha = 0.78f)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "${d.prefix}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = mono, fontWeight = FontWeight.Bold),
                                    color = fg,
                                )
                                Text(
                                    text = d.text.ifEmpty { " " },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = mono, fontSize = 12.sp),
                                    color = fg,
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(palette.codeBackground)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        BasicTextField(
                            value = fieldValue,
                            onValueChange = { fieldValue = it },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = mono,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = palette.codeText,
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // 贴合输入法顶部的编程快捷符号栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.chrome)
                            .border(0.75.dp, palette.border)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CODE_EDIT_SYMBOLS.forEach { (insert, label) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.card)
                                    .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        fieldValue = P4CodeEditHelper.insertSymbolAtSelection(fieldValue, insert)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = mono,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = palette.foreground,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// P4-2: 多宿主机集群档案 & 1 秒热切换面板
// ═════════════════════════════════════════════════════════════════════════════

data class HostBadgePreset(
    val hex: String,
    val name: String,
    val color: Color,
)

val HOST_BADGE_PRESETS = listOf(
    HostBadgePreset("#22C55E", "家里", Color(0xFF22C55E)),
    HostBadgePreset("#38BDF8", "云端", Color(0xFF38BDF8)),
    HostBadgePreset("#F59E0B", "公司", Color(0xFFF59E0B)),
    HostBadgePreset("#A855F7", "算力", Color(0xFFA855F7)),
    HostBadgePreset("#F43F5E", "生产", Color(0xFFF43F5E)),
    HostBadgePreset("#64748B", "默认", Color(0xFF64748B)),
)

fun resolveHostBadgeColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return HOST_BADGE_PRESETS.firstOrNull { it.hex.equals(hex.trim(), ignoreCase = true) }?.color
        ?: runCatching { Color(android.graphics.Color.parseColor(hex.trim())) }.getOrDefault(fallback)
}

fun hostDisplayName(host: ConnectionCredentials): String =
    host.label.trim().ifBlank { host.hostname.ifBlank { host.baseUrl.removePrefix("http://").removePrefix("https://") } }

@Composable
fun HostSwitcherPill(
    hostLabel: String,
    badgeColor: Color,
    isConnected: Boolean,
    latencyMs: Long?,
    hostCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(999.dp)
    val dotColor = if (isConnected) badgeColor else palette.danger
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(0.75.dp, palette.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = buildString {
                append(hostLabel.ifBlank { "未命名主机" })
                if (isConnected && latencyMs != null) append(" · ${latencyMs}ms")
                else if (!isConnected) append(" · 离线")
                if (hostCount > 1) append(" ($hostCount)")
            },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = "切换宿主机",
            tint = palette.mutedText,
            modifier = Modifier.size(14.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostFleetSheet(
    store: KeyCodeStore,
    savedHosts: List<ConnectionCredentials>,
    activeHost: ConnectionCredentials?,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    // 每台主机并行探测延迟（ms，-1 表示离线/不可达）
    val latencies = remember { mutableStateMapOf<String, Long?>() }
    var probing by remember { mutableStateOf(false) }
    var switchingId by remember { mutableStateOf<String?>(null) }

    data class FleetSheetLiveSlice(
        val activeOnline: Boolean,
        val activeLatencyMs: Long?,
        val activeProjectsCount: Int,
        val activeThreads: List<ThreadSummary>,
        val peerSnapshots: Map<String, RemoteHostSnapshot>,
    )

    val liveSliceFlow = remember(store) {
        store.state
            .map { s ->
                FleetSheetLiveSlice(
                    activeOnline = s.connectionState == ConnectionState.CONNECTED,
                    activeLatencyMs = s.latencyMs,
                    activeProjectsCount = s.projects.size,
                    activeThreads = s.threads,
                    peerSnapshots = s.peerHostSnapshots,
                )
            }
            .distinctUntilChanged()
    }
    val initialLiveSlice = remember(store) {
        val s = store.state.value
        FleetSheetLiveSlice(
            activeOnline = s.connectionState == ConnectionState.CONNECTED,
            activeLatencyMs = s.latencyMs,
            activeProjectsCount = s.projects.size,
            activeThreads = s.threads,
            peerSnapshots = s.peerHostSnapshots,
        )
    }
    val liveSlice by liveSliceFlow.collectAsState(initial = initialLiveSlice)

    var editingHost by remember { mutableStateOf<ConnectionCredentials?>(null) }
    var removingHost by remember { mutableStateOf<ConnectionCredentials?>(null) }
    var showAddHostDialog by remember { mutableStateOf(false) }

    fun probeAll() {
        scope.launch {
            probing = true
            savedHosts.map { host ->
                async {
                    val ms = runCatching {
                        val t0 = System.nanoTime()
                        store.api.probeHealth(host.baseUrl)
                        ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                    }.getOrDefault(-1L)
                    latencies[host.environmentId] = ms
                }
            }.awaitAll()
            probing = false
        }
    }

    LaunchedEffect(savedHosts.size) { probeAll() }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 280.dp, max = 560.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val onlineCount = savedHosts.count { host ->
                        if (activeHost?.environmentId == host.environmentId) {
                            liveSlice.activeOnline
                        } else {
                            liveSlice.peerSnapshots[host.environmentId]?.online == true || (latencies[host.environmentId] ?: -1L) >= 0L
                        }
                    }
                    Text(
                        text = "多宿主机集群 ($onlineCount/${savedHosts.size} 在线)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "所有宿主机保持实时在线，点按主机秒切或直达任一活跃会话",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft)
                            .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .clickable { showAddHostDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                            Text("添加", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = palette.accent)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.card)
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .clickable(enabled = !probing) { probeAll() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (probing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp, color = palette.accent)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "探测延迟", tint = palette.foreground, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(savedHosts, key = { it.environmentId }) { host ->
                    val isActive = activeHost?.environmentId == host.environmentId
                    val peerSnap = if (isActive) null else liveSlice.peerSnapshots[host.environmentId]
                    val badgeCol = resolveHostBadgeColor(host.badgeColorHex, palette.success)
                    val ms = latencies[host.environmentId] ?: if (isActive) liveSlice.activeLatencyMs else peerSnap?.latencyMs
                    val isOnline = if (isActive) liveSlice.activeOnline else (peerSnap?.online == true || (ms != null && ms >= 0L))
                    val hostProjectsCount = if (isActive) liveSlice.activeProjectsCount else (peerSnap?.projects?.size ?: 0)
                    val hostThreads = if (isActive) liveSlice.activeThreads else (peerSnap?.threads ?: emptyList())
                    val runningCount = hostThreads.count { it.archivedAt.isNullOrBlank() && it.status == "running" }
                    val attentionCount = hostThreads.count {
                        it.archivedAt.isNullOrBlank() &&
                            (it.pendingRequest != null || it.status == "waiting" || it.status == "error")
                    }
                    val topThreads = remember(hostThreads) { prioritizePeerThreads(hostThreads, limit = 2) }
                    val busy = switchingId == host.environmentId

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .apsisSheetCard(
                                glassCornerRadius = 14.dp,
                                accentBorder = if (isActive) badgeCol else null,
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isActive && switchingId == null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    switchingId = host.environmentId
                                    scope.launch {
                                        store.switchToHost(host)
                                        Toast.makeText(context, "已切换至 ${hostDisplayName(host)}", Toast.LENGTH_SHORT).show()
                                        switchingId = null
                                        onDismiss()
                                    }
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(badgeCol.copy(alpha = if (isOnline) 0.16f else 0.08f))
                                    .border(1.dp, badgeCol.copy(alpha = if (isOnline) 0.55f else 0.25f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Dns, contentDescription = null, tint = badgeCol, modifier = Modifier.size(17.dp))
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = hostDisplayName(host),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isActive) {
                                        Text(
                                            text = "当前",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = badgeCol,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(badgeCol.copy(alpha = 0.14f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (ms != null) {
                                        val (latText, latCol) = if (ms < 0) "离线" to palette.danger else "${ms}ms" to (if (ms < 120) palette.success else palette.warning)
                                        Text(
                                            text = latText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontWeight = FontWeight.SemiBold),
                                            color = latCol,
                                        )
                                    } else if (peerSnap?.connecting == true) {
                                        Text(
                                            text = "连接中",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.warning,
                                        )
                                    }
                                }
                                Text(
                                    text = host.baseUrl,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$hostProjectsCount 项目 · ${hostThreads.size} 会话",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                    )
                                    if (runningCount > 0) {
                                        Text(
                                            text = "$runningCount 运行中",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.accentSoft)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (attentionCount > 0) {
                                        Text(
                                            text = "$attentionCount 待处理",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.warning,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.warning.copy(alpha = 0.14f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }

                            if (busy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.accent)
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { editingHost = host },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "编辑主机备注与徽标色", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                                    }
                                    if (savedHosts.size > 1) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { removingHost = host },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除主机", tint = palette.danger.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (topThreads.isNotEmpty() && (!isActive || runningCount > 0 || attentionCount > 0)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .height(0.6.dp)
                                    .background(palette.hairline),
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                topThreads.forEach { thread ->
                                    val dotColor = when {
                                        thread.pendingRequest != null -> palette.warning
                                        thread.status == "running" -> palette.accent
                                        thread.status == "error" -> palette.danger
                                        else -> palette.mutedText.copy(alpha = 0.55f)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = switchingId == null) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                switchingId = host.environmentId
                                                scope.launch {
                                                    store.openThreadOnHost(host, thread.id)
                                                    switchingId = null
                                                    onDismiss()
                                                }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(dotColor),
                                        )
                                        Text(
                                            text = thread.title.ifBlank { "未命名会话" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (thread.pendingRequest != null) {
                                            Text(
                                                text = "审批",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = palette.warning,
                                            )
                                        } else if (thread.status == "running") {
                                            Text(
                                                text = "运行中",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                color = palette.accent,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = palette.mutedText.copy(alpha = 0.6f),
                                            modifier = Modifier.size(14.dp),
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

    // 编辑主机备注名与徽标色
    editingHost?.let { target ->
        var labelInput by remember(target.environmentId) { mutableStateOf(target.label.ifBlank { target.hostname }) }
        var colorHex by remember(target.environmentId) { mutableStateOf(target.badgeColorHex.ifBlank { HOST_BADGE_PRESETS.first().hex }) }
        AlertDialog(
            onDismissRequest = { editingHost = null },
            title = { Text("编辑宿主机档案") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("自定义名称（如：家里主力机 / 云端 GPU）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("徽标识别色（防误触生产机）", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HOST_BADGE_PRESETS.forEach { preset ->
                            val picked = preset.hex.equals(colorHex, ignoreCase = true)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.clickable { colorHex = preset.hex },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(preset.color)
                                        .border(if (picked) 2.5.dp else 1.dp, if (picked) palette.foreground else Color.Transparent, CircleShape),
                                )
                                Text(preset.name, style = MaterialTheme.typography.labelSmall, color = if (picked) palette.foreground else palette.mutedText)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            store.prefs.updateHostProfile(
                                environmentId = target.environmentId,
                                label = labelInput.trim(),
                                badgeColorHex = colorHex,
                            )
                            editingHost = null
                            Toast.makeText(context, "已更新主机档案", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingHost = null }) { Text("取消") }
            },
        )
    }

    // 删除主机确认
    removingHost?.let { target ->
        AlertDialog(
            onDismissRequest = { removingHost = null },
            title = { Text("移除宿主机") },
            text = { Text("确定移除「${hostDisplayName(target)}」(${target.baseUrl}) 的本地配对凭据？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            store.prefs.removeHost(target.environmentId)
                            removingHost = null
                            Toast.makeText(context, "已移除宿主机", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("确认移除", color = palette.danger) }
            },
            dismissButton = {
                TextButton(onClick = { removingHost = null }) { Text("取消") }
            },
        )
    }

    // 快速配对新增宿主机（配对码 / 深链 或 免密审批入网）
    if (showAddHostDialog) {
        var joinMode by remember { mutableStateOf(0) } // 0 = 配对码/深链, 1 = 免密审批入网
        var rawInput by remember { mutableStateOf("") }
        var manualUrl by remember { mutableStateOf("") }
        var manualCode by remember { mutableStateOf("") }
        var customLabel by remember { mutableStateOf("") }
        var pairingBusy by remember { mutableStateOf(false) }
        var pairError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!pairingBusy) showAddHostDialog = false },
            title = { Text("添加新宿主机") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorialSegmentedControl(
                        items = listOf("配对码 / 深链", "免密审批入网"),
                        selectedIndex = joinMode,
                        onSelect = { joinMode = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (joinMode == 1) {
                        PasswordlessJoinSection(
                            store = store,
                            initialUrl = manualUrl,
                            showHostAliasField = true,
                            onUrlChange = { manualUrl = it },
                            onJoined = { creds ->
                                showAddHostDialog = false
                                Toast.makeText(
                                    context,
                                    "已通过审批接入 ${creds.label.ifBlank { creds.hostname }}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onDismiss()
                            },
                        )
                    } else {
                        OutlinedTextField(
                            value = rawInput,
                            onValueChange = { next ->
                                rawInput = next
                                store.parsePairingInput(next)?.let { (u, c) ->
                                    manualUrl = u
                                    manualCode = c
                                }
                            },
                            label = { Text("粘贴配对链接（apsis://...，可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = manualUrl,
                            onValueChange = { manualUrl = it },
                            label = { Text("宿主机地址（如 http://100.x.x.x:3888）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = manualCode,
                            onValueChange = { manualCode = it },
                            label = { Text("配对码") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = customLabel,
                            onValueChange = { customLabel = it },
                            label = { Text("主机备注名（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!pairError.isNullOrBlank()) {
                            Text(pairError!!, style = MaterialTheme.typography.labelSmall, color = palette.danger)
                        }
                    }
                }
            },
            confirmButton = {
                if (joinMode == 0) {
                    TextButton(
                        enabled = !pairingBusy && manualUrl.isNotBlank() && manualCode.isNotBlank(),
                        onClick = {
                            pairingBusy = true
                            pairError = null
                            scope.launch {
                                store.pairWithHost(manualUrl.trim(), manualCode.trim())
                                    .onSuccess { creds ->
                                        if (customLabel.isNotBlank()) {
                                            store.prefs.updateHostProfile(creds.environmentId, customLabel.trim(), creds.badgeColorHex)
                                        }
                                        showAddHostDialog = false
                                        Toast.makeText(context, "已添加并切换至 ${customLabel.ifBlank { creds.hostname }}", Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    }
                                    .onFailure { err ->
                                        pairError = err.message ?: "配对失败"
                                    }
                                pairingBusy = false
                            }
                        },
                    ) { Text(if (pairingBusy) "配对中…" else "配对并切换") }
                }
            },
            dismissButton = {
                TextButton(enabled = !pairingBusy, onClick = { showAddHostDialog = false }) { Text("关闭") }
            },
        )
    }
}
