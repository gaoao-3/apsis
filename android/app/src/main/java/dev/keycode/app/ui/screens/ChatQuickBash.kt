package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.BashResponse
import dev.keycode.app.data.TerminalSnapshotResponse
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.extractLocalPreviewUrls
import dev.keycode.app.ui.components.normalizePtyLines
import dev.keycode.app.ui.components.parseAnsiToAnnotatedString
import dev.keycode.app.ui.components.rememberSheetReveal
import dev.keycode.app.ui.components.retroGridCanvas
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroInputWell
import dev.keycode.app.ui.components.retroLcdScreen
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.sheetReveal
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.components.stripAnsiCodes
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class PtyTerminalCallbacks(
    val onOpen: suspend (restart: Boolean) -> TerminalSnapshotResponse,
    val onPoll: suspend (sinceSeq: Int?) -> TerminalSnapshotResponse,
    val onWrite: suspend (String) -> Unit,
    val onSignal: suspend (String) -> Unit,
    val onClear: suspend () -> Unit,
)

private data class QuickBashEntry(
    val id: Long,
    val command: String,
    val output: String,
    val exitCode: Int,
    val durationMs: Long?,
)

private val QUICK_PRESETS = listOf(
    "git status -sb" to "git -c color.status=always status -sb",
    "git log" to "git --no-pager log -n 8 --oneline --decorate --color=always",
    "ls -la" to "ls -la --color=always",
    "pwd" to "pwd",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun QuickBashSheet(
    workspaceLabel: String = "",
    onDismiss: () -> Unit,
    onRun: suspend (String) -> BashResponse,
    onSendToAgent: ((String) -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    pty: PtyTerminalCallbacks? = null,
    onLoadProjectActions: (suspend () -> List<dev.keycode.app.data.ProjectActionItem>)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)

    var ptyMode by remember { mutableStateOf(pty != null) }
    var ptyBuffer by remember { mutableStateOf("") }
    var ptySeq by remember { mutableStateOf<Int?>(null) }
    var ptyRunning by remember { mutableStateOf(false) }
    var ptyExitCode by remember { mutableStateOf<Int?>(null) }
    var ptyError by remember { mutableStateOf<String?>(null) }
    var autoPopPreview by remember { mutableStateOf(true) }
    var selectionMode by remember { mutableStateOf(false) }
    var fontSizeStep by remember { mutableStateOf(1) } // 0=10.5sp, 1=11.5sp, 2=13sp
    val termFontSize = when (fontSizeStep) {
        0 -> 10.5.sp
        2 -> 13.sp
        else -> 11.5.sp
    }
    val termLineHeight = when (fontSizeStep) {
        0 -> 14.5.sp
        2 -> 18.sp
        else -> 16.sp
    }
    val seenPtyUrls = remember { LinkedHashSet<String>() }
    var seededPtyUrls by remember { mutableStateOf(false) }
    val ptyScrollState = rememberLazyListState()

    var cmd by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var runningCommand by remember { mutableStateOf<String?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    var wrapLines by remember { mutableStateOf(false) }
    var activeCwd by remember { mutableStateOf(workspaceLabel) }
    val entries = remember { mutableStateListOf<QuickBashEntry>() }
    val history = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()
    var projectActions by remember { mutableStateOf<List<dev.keycode.app.data.ProjectActionItem>>(emptyList()) }

    LaunchedEffect(onLoadProjectActions) {
        if (onLoadProjectActions != null) {
            runCatching { onLoadProjectActions() }
                .onSuccess { projectActions = it }
        }
    }

    // 流式 PTY 挂载与增量拉取（每 260ms 同步增量输出，同时识别新建 localhost:xxxx 自动弹小窗）
    LaunchedEffect(ptyMode, pty) {
        if (!ptyMode || pty == null) return@LaunchedEffect
        ptyError = null
        runCatching { pty.onOpen(false) }
            .onSuccess { snap ->
                ptyBuffer = snap.buffer
                ptySeq = snap.seq
                ptyRunning = snap.running
                ptyExitCode = snap.exitCode
                if (snap.cwd.isNotBlank()) activeCwd = snap.cwd
                if (!seededPtyUrls) {
                    extractLocalPreviewUrls(stripAnsiCodes(snap.buffer)).forEach { seenPtyUrls.add(it) }
                    seededPtyUrls = true
                }
            }
            .onFailure { err ->
                ptyError = err.message ?: "PTY 连接失败（可切回「单次 Bash」模式）"
            }

        while (isActive && ptyMode) {
            delay(260L)
            val snap = runCatching { pty.onPoll(ptySeq) }.getOrNull() ?: continue
            ptyRunning = snap.running
            ptyExitCode = snap.exitCode
            if (snap.cwd.isNotBlank()) activeCwd = snap.cwd
            val chunk = if (snap.fullReset) {
                ptyBuffer = snap.buffer
                snap.buffer
            } else if (snap.delta.isNotEmpty()) {
                val merged = ptyBuffer + snap.delta
                ptyBuffer = if (merged.length > 48_000) merged.takeLast(48_000) else merged
                snap.delta
            } else {
                ""
            }
            ptySeq = snap.seq
            if (chunk.isNotEmpty() && onOpenUrl != null) {
                val fresh = extractLocalPreviewUrls(stripAnsiCodes(chunk)).firstOrNull { it !in seenPtyUrls }
                if (fresh != null) {
                    seenPtyUrls.add(fresh)
                    if (autoPopPreview) {
                        onOpenUrl(fresh)
                    }
                }
            }
        }
    }

    val ptyLines = remember(ptyBuffer) {
        normalizePtyLines(ptyBuffer, maxLines = 360)
    }
    val ptyDetectedUrls = remember(ptyBuffer) {
        extractLocalPreviewUrls(stripAnsiCodes(ptyBuffer)).takeLast(3).reversed()
    }

    LaunchedEffect(ptyLines.size, ptyMode) {
        if (ptyMode && ptyLines.isNotEmpty()) {
            ptyScrollState.scrollToItem(ptyLines.lastIndex)
        }
    }

    fun sendPtyRaw(raw: String) {
        if (pty == null) return
        scope.launch {
            runCatching { pty.onWrite(raw) }
                .onFailure { Toast.makeText(context, it.message ?: "发送失败", Toast.LENGTH_SHORT).show() }
        }
    }

    fun sendPtySignal(sig: String) {
        if (pty == null) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            runCatching { pty.onSignal(sig) }
                .onFailure { Toast.makeText(context, it.message ?: "中断失败", Toast.LENGTH_SHORT).show() }
        }
    }

    fun restartPty() {
        if (pty == null) return
        scope.launch {
            ptyError = null
            runCatching { pty.onOpen(true) }
                .onSuccess { snap ->
                    ptyBuffer = snap.buffer
                    ptySeq = snap.seq
                    ptyRunning = snap.running
                    ptyExitCode = snap.exitCode
                    Toast.makeText(context, "PTY Shell 已重启", Toast.LENGTH_SHORT).show()
                }
                .onFailure { ptyError = it.message ?: "重启失败" }
        }
    }

    fun executeCommand(rawCmd: String) {
        val trimmed = rawCmd.trim()
        if (ptyMode && pty != null) {
            if (trimmed.isEmpty()) {
                sendPtyRaw("\r")
                return
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            history.remove(trimmed)
            history.add(0, trimmed)
            if (history.size > 12) history.removeAt(history.lastIndex)
            cmd = ""
            sendPtyRaw("$trimmed\r")
            return
        }
        if (trimmed.isEmpty() || running) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        history.remove(trimmed)
        history.add(0, trimmed)
        if (history.size > 12) history.removeAt(history.lastIndex)
        cmd = ""
        running = true
        runningCommand = trimmed
        scope.launch {
            val started = System.currentTimeMillis()
            runCatching { onRun(trimmed) }
                .onSuccess { res ->
                    if (!res.cwd.isNullOrBlank()) {
                        activeCwd = res.cwd
                    }
                    entries.add(
                        QuickBashEntry(
                            id = System.nanoTime(),
                            command = trimmed,
                            output = res.output.ifBlank { "(无输出)" },
                            exitCode = res.exitCode,
                            durationMs = res.durationMs ?: (System.currentTimeMillis() - started),
                        ),
                    )
                }
                .onFailure { err ->
                    entries.add(
                        QuickBashEntry(
                            id = System.nanoTime(),
                            command = trimmed,
                            output = "\u001B[31m${err.message ?: "执行失败"}\u001B[0m",
                            exitCode = -1,
                            durationMs = System.currentTimeMillis() - started,
                        ),
                    )
                }
            running = false
            runningCommand = null
        }
    }

    LaunchedEffect(entries.size, running) {
        val target = entries.size + (if (running) 1 else 0)
        if (target > 0) {
            listState.animateScrollToItem((target - 1).coerceAtLeast(0))
        }
    }

    // 终端内部统一使用高对比度暗屏（磷光黑绿）以确保 ANSI 16/256/RGB 彩色清晰
    val termBg = if (isRetro) Color(0xFF0E130E) else Color(0xFF111418)
    val termFg = if (isRetro) Color(0xFFDDF3D7) else Color(0xFFE6EDF3)
    val termPrompt = if (isRetro) retro.sendYellow else Color(0xFFF5B400)
    val termOkBg = Color(0xFF1A3A20)
    val termOkFg = Color(0xFF82F27A)
    val termErrBg = Color(0xFF3E1919)
    val termErrFg = Color(0xFFFF8A80)

    val sheetReveal = rememberSheetReveal(sheetState)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isRetro) retro.canvas else palette.chrome,
        shape = RoundedCornerShape(topStart = if (isRetro) 10.dp else 22.dp, topEnd = if (isRetro) 10.dp else 22.dp),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fullScreen) Modifier.fillMaxHeight(0.95f) else Modifier.heightIn(min = 430.dp, max = 640.dp))
                .then(if (isRetro) Modifier.retroGridCanvas(dark = dark) else Modifier)
                .sheetReveal(sheetReveal)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top Console Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .then(
                            if (isRetro) Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp, borderWidth = 1.5.dp)
                            else Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.accentSoft),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    KcIcon(
                        resId = R.drawable.ic_px_terminal,
                        size = 16.dp,
                        tint = if (isRetro) retro.lcdInk else palette.accent,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (ptyMode) "LIVE PTY · ANSI" else "QUICK TERMINAL · ANSI",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                    )
                    Text(
                        text = activeCwd.ifBlank { "当前工作区" }.let { p ->
                            if (p.length > 34) "…${p.takeLast(33)}" else p
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontSize = 10.5.sp,
                        ),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                @Composable
                fun ConsoleKey(
                    label: String? = null,
                    iconRes: Int? = null,
                    active: Boolean = false,
                    onClick: () -> Unit,
                ) {
                    Box(
                        modifier = Modifier
                            .then(
                                if (isRetro) {
                                    Modifier.retroHardBox(
                                        cornerRadius = 5.dp,
                                        backgroundColor = if (active) retro.lcdBg else retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.5.dp,
                                        shadowOffsetX = 1.5.dp,
                                        shadowOffsetY = 1.5.dp,
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) palette.accentSoft else palette.card)
                                        .border(0.75.dp, palette.border, RoundedCornerShape(8.dp))
                                },
                            )
                            .clickable(onClick = onClick)
                            .padding(horizontal = if (label != null) 8.dp else 7.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (iconRes != null) {
                            KcIcon(
                                resId = iconRes,
                                size = 14.dp,
                                tint = if (active && isRetro) retro.lcdInk else palette.foreground,
                            )
                        } else if (label != null) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = codeFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                ),
                                color = if (active && isRetro) retro.lcdInk else palette.foreground,
                            )
                        }
                    }
                }

                if (pty != null) {
                    ConsoleKey(label = if (ptyMode) "PTY" else "单次", active = ptyMode) {
                        ptyMode = !ptyMode
                    }
                }
                ConsoleKey(
                    label = when (fontSizeStep) {
                        0 -> "A-"
                        2 -> "A+"
                        else -> "A"
                    },
                    active = fontSizeStep != 1,
                ) {
                    fontSizeStep = (fontSizeStep + 1) % 3
                }
                ConsoleKey(label = if (wrapLines) "折行" else "横滚", active = wrapLines) {
                    wrapLines = !wrapLines
                }
                ConsoleKey(iconRes = R.drawable.ic_px_fullscreen, active = fullScreen) {
                    fullScreen = !fullScreen
                }
                if (ptyMode && pty != null) {
                    ConsoleKey(iconRes = R.drawable.ic_px_trash) {
                        ptyBuffer = ""
                        scope.launch { runCatching { pty.onClear() } }
                    }
                } else if (entries.isNotEmpty()) {
                    ConsoleKey(iconRes = R.drawable.ic_px_trash) {
                        entries.clear()
                    }
                }
            }

            if (ptyMode && pty != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val liveColor = if (ptyRunning) Color(0xFF82F27A) else Color(0xFFFF8A80)
                    Text(
                        text = if (ptyRunning) "● LIVE" else "■ EXIT ${ptyExitCode ?: 0}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp,
                        ),
                        color = liveColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(liveColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                    // 红色 Ctrl+C 物理中断键
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF471B1B))
                            .border(1.dp, Color(0xFFFF6B6B), RoundedCornerShape(4.dp))
                            .clickable { sendPtySignal("SIGINT") }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "Ctrl+C",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 10.5.sp,
                            ),
                            color = Color(0xFFFF9B9B),
                        )
                    }
                    listOf(
                        "Ctrl+Z" to "\u001A",
                        "Ctrl+D" to "\u0004",
                        "Ctrl+L" to "\u000C",
                        "ESC" to "\u001B",
                        "Tab" to "\t",
                        "↑" to "\u001B[A",
                        "↓" to "\u001B[B",
                        "←" to "\u001B[D",
                        "→" to "\u001B[C",
                    ).forEach { (lbl, seq) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(4.dp))
                                .clickable { sendPtyRaw(seq) }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = lbl,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                color = palette.foreground,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selectionMode) palette.accentSoft else palette.card)
                            .border(0.75.dp, if (selectionMode) palette.accent else palette.border, RoundedCornerShape(4.dp))
                            .clickable {
                                selectionMode = !selectionMode
                                Toast.makeText(
                                    context,
                                    if (selectionMode) "选区模式已开：可拖选多行复制" else "已回到长按单行复制模式",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (selectionMode) "选区:开" else "选区",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                            color = if (selectionMode) palette.accent else palette.foreground,
                        )
                    }
                    if (ptyBuffer.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(4.dp))
                                .clickable {
                                    val cleanAll = ptyLines.joinToString("\n") { stripAnsiCodes(it) }.trim()
                                    clipboard.setText(AnnotatedString(cleanAll))
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    Toast.makeText(context, "已复制全部终端输出", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "复制全部",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                color = palette.foreground,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (autoPopPreview) Color(0xFF1A3420) else palette.card)
                            .border(0.75.dp, if (autoPopPreview) Color(0xFF5FE664) else palette.border, RoundedCornerShape(4.dp))
                            .clickable { autoPopPreview = !autoPopPreview }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (autoPopPreview) "自动弹小窗:开" else "自动弹小窗:关",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                            color = if (autoPopPreview) Color(0xFF82F27A) else palette.mutedText,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.border, RoundedCornerShape(4.dp))
                            .clickable { restartPty() }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "重启Shell",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                            color = palette.secondaryText,
                        )
                    }
                    if (onSendToAgent != null && ptyBuffer.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF282616))
                                .border(1.dp, termPrompt.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .clickable {
                                    val plain = stripAnsiCodes(ptyBuffer).takeLast(2400)
                                    onSendToAgent("以下是我在流式 PTY 终端中的最新输出：\n```\n$plain\n```\n")
                                    onDismiss()
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "发给 Agent",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = codeFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                ),
                                color = termPrompt,
                            )
                        }
                    }
                }
                if (ptyDetectedUrls.isNotEmpty() && onOpenUrl != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ptyDetectedUrls.forEach { localUrl ->
                            val shortPort = localUrl.removePrefix("http://").removePrefix("https://").trimEnd('/')
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF1A3420))
                                    .border(1.dp, Color(0xFF5FE664), RoundedCornerShape(4.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenUrl(localUrl)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                KcIcon(resId = R.drawable.ic_px_web, size = 11.dp, tint = Color(0xFF82F27A))
                                Text(
                                    text = "悬浮小窗预览 $shortPort ›",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = codeFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp,
                                    ),
                                    color = Color(0xFF82F27A),
                                )
                            }
                        }
                    }
                }
            }

            // ANSI Phosphor Terminal Screen
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (isRetro) {
                            Modifier.retroHardBox(
                                cornerRadius = 7.dp,
                                backgroundColor = termBg,
                                borderColor = retro.border,
                                shadowColor = retro.hardShadow,
                                borderWidth = 1.75.dp,
                                shadowOffsetX = 2.dp,
                                shadowOffsetY = 2.5.dp,
                            )
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(termBg)
                                .border(0.75.dp, palette.border, RoundedCornerShape(12.dp))
                        },
                    ),
            ) {
                if (ptyMode && pty != null) {
                    if (ptyError != null) {
                        Box(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(
                                text = ptyError ?: "PTY 连接失败",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont),
                                color = Color(0xFFFF8A80),
                            )
                        }
                    } else if (ptyLines.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "APSIS LIVE PTY · 正在连接交互式 Shell…",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont),
                                color = Color(0xFF82F27A),
                            )
                            Text(
                                text = "支持 npm run dev、tail -f、流式构建与 Ctrl+C 实时中断；检测到 localhost:xxxx 自动弹悬浮小窗。",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                color = Color(0xFF8EA18A),
                            )
                        }
                    } else {
                        val hScroll = rememberScrollState()
                        val listContent: @Composable () -> Unit = {
                            LazyColumn(
                                state = ptyScrollState,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                itemsIndexed(ptyLines) { _, rawLine ->
                                    val plainLine = remember(rawLine) { stripAnsiCodes(rawLine) }
                                    val lineModifier = (if (wrapLines) Modifier.fillMaxWidth() else Modifier.horizontalScroll(hScroll))
                                        .then(
                                            if (selectionMode) {
                                                Modifier
                                            } else {
                                                Modifier.combinedClickable(
                                                    onClick = {},
                                                    onLongClick = {
                                                        if (plainLine.isNotBlank()) {
                                                            clipboard.setText(AnnotatedString(plainLine))
                                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            Toast.makeText(context, "已复制该行", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                )
                                            },
                                        )
                                    Text(
                                        text = parseAnsiToAnnotatedString(raw = rawLine, dark = true, defaultForeground = termFg),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = codeFont,
                                            fontSize = termFontSize,
                                            lineHeight = termLineHeight,
                                        ),
                                        color = termFg,
                                        softWrap = wrapLines,
                                        modifier = lineModifier,
                                    )
                                }
                            }
                        }
                        if (selectionMode) {
                            SelectionContainer { listContent() }
                        } else {
                            listContent()
                        }
                    }
                } else if (entries.isEmpty() && !running) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = buildString {
                                appendLine("┌─────────────────────────────┐")
                                appendLine("│  APSIS PIXEL TERMINAL v1.0  │")
                                appendLine("│  ANSI 256/RGB · 2:1 MONO    │")
                                append("└─────────────────────────────┘")
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = codeFont,
                                lineHeight = 17.sp,
                                fontSize = 11.5.sp,
                            ),
                            color = Color(0xFF82F27A),
                        )
                        Text(
                            text = "点下方快捷命令立即运行，或在底部输入任意 Bash 命令；支持 ANSI 彩色、2:1 框线与像素连字。",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                lineHeight = 16.sp,
                            ),
                            color = Color(0xFF8EA18A),
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(entries, key = { _, e -> e.id }) { idx, entry ->
                            val parsedOutput = remember(entry.id, entry.output) {
                                parseAnsiToAnnotatedString(
                                    raw = entry.output,
                                    dark = true,
                                    defaultForeground = termFg,
                                )
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (idx > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(Color(0xFF263125)),
                                    )
                                    Spacer(Modifier.height(2.dp))
                                }
                                // Command prompt + status bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = codeFont,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = termPrompt,
                                    )
                                    Text(
                                        text = entry.command,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = codeFont,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "calt, liga",
                                        ),
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    // Exit code badge
                                    val ok = entry.exitCode == 0
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (ok) termOkBg else termErrBg)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = if (ok) "OK" else "E:${entry.exitCode}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = codeFont,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                            ),
                                            color = if (ok) termOkFg else termErrFg,
                                        )
                                    }
                                    entry.durationMs?.let { ms ->
                                        Text(
                                            text = if (ms >= 1000) "${ms / 1000}.${(ms % 1000) / 100}s" else "${ms}ms",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = codeFont,
                                                fontSize = 10.sp,
                                            ),
                                            color = Color(0xFF7D917A),
                                        )
                                    }
                                }

                                // ANSI output body
                                val bodyMod = if (wrapLines) {
                                    Modifier.fillMaxWidth()
                                } else {
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                }
                                Box(modifier = bodyMod) {
                                    Text(
                                        text = parsedOutput,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = codeFont,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                            fontFeatureSettings = "calt, liga",
                                        ),
                                        color = termFg,
                                        softWrap = wrapLines,
                                    )
                                }

                                // Per-command quick action footer
                                val detectedUrls = remember(entry.id) {
                                    extractLocalPreviewUrls(stripAnsiCodes(entry.output))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (onOpenUrl != null) {
                                        detectedUrls.take(2).forEach { localUrl ->
                                            val shortPort = localUrl.removePrefix("http://").removePrefix("https://").trimEnd('/')
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color(0xFF1A3420))
                                                    .border(1.dp, Color(0xFF5FE664), RoundedCornerShape(4.dp))
                                                    .clickable {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onOpenUrl(localUrl)
                                                        onDismiss()
                                                    }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                KcIcon(resId = R.drawable.ic_px_web, size = 11.dp, tint = Color(0xFF82F27A))
                                                Text(
                                                    text = "预览 $shortPort ›",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = codeFont,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 10.5.sp,
                                                    ),
                                                    color = Color(0xFF82F27A),
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF1C241C))
                                            .border(1.dp, Color(0xFF334232), RoundedCornerShape(4.dp))
                                            .clickable {
                                                clipboard.setText(AnnotatedString(stripAnsiCodes(entry.output)))
                                                Toast.makeText(context, "已复制终端输出", Toast.LENGTH_SHORT).show()
                                            }
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        KcIcon(resId = R.drawable.ic_px_copy, size = 11.dp, tint = Color(0xFFA7BAA4))
                                        Text(
                                            text = "复制",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                            color = Color(0xFFA7BAA4),
                                        )
                                    }
                                    if (onSendToAgent != null) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF282616))
                                                .border(1.dp, termPrompt.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                                .clickable {
                                                    val plain = stripAnsiCodes(entry.output).take(2400)
                                                    val snippet = "我在终端执行了 `${entry.command}`（退出码 ${entry.exitCode}），输出如下：\n```\n$plain\n```\n"
                                                    onSendToAgent(snippet)
                                                    onDismiss()
                                                }
                                                .padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            KcIcon(resId = R.drawable.ic_px_send, size = 11.dp, tint = termPrompt)
                                            Text(
                                                text = "发给 Agent",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                                color = termPrompt,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (running && runningCommand != null) {
                            item(key = "running_indicator") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = termPrompt,
                                    )
                                    Text(
                                        text = "$ $runningCommand …",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                        color = termPrompt,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Preset + Mobile Shell Symbol Keys + Recent History Capsules
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ptyMode && pty != null) {
                    listOf("|", "~", "/", ">", "-", "&&").forEach { sym ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.cardAlt)
                                .border(0.75.dp, palette.border, RoundedCornerShape(5.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    cmd = if (sym == "|" || sym == "&&") "$cmd $sym " else "$cmd$sym"
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = sym,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = codeFont,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp,
                                ),
                                color = palette.foreground,
                            )
                        }
                    }
                }
                // P2-4: 工作区自动发现的项目脚本一键胶囊（点击立即跑，长按填入输入框微调）
                projectActions.forEach { action ->
                    Box(
                        modifier = Modifier
                            .springPress(0.93f)
                            .then(
                                if (isRetro) {
                                    Modifier.retroLcdScreen(
                                        dark = dark,
                                        cornerRadius = 5.dp,
                                        borderWidth = 1.25.dp,
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.accentSoft)
                                        .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                },
                            )
                            .combinedClickable(
                                enabled = !running,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    executeCommand(action.command)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    cmd = action.command
                                    Toast.makeText(context, "已填入输入框：${action.command}", Toast.LENGTH_SHORT).show()
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "▶ ${action.label}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                            color = if (isRetro) retro.lcdInk else palette.accent,
                        )
                    }
                }
                QUICK_PRESETS.forEach { (label, actualCmd) ->
                    Box(
                        modifier = Modifier
                            .springPress(0.93f)
                            .then(
                                if (isRetro) {
                                    Modifier.retroHardBox(
                                        cornerRadius = 5.dp,
                                        backgroundColor = retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.25.dp,
                                        shadowOffsetX = 1.dp,
                                        shadowOffsetY = 1.5.dp,
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.border, RoundedCornerShape(8.dp))
                                },
                            )
                            .clickable(enabled = !running) { executeCommand(actualCmd) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                            color = if (isRetro) retro.lcdInk else palette.accent,
                        )
                    }
                }
                history.filterNot { h -> QUICK_PRESETS.any { it.second == h } }.take(4).forEach { histCmd ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.cardAlt)
                            .border(1.dp, palette.border, RoundedCornerShape(5.dp))
                            .clickable { cmd = histCmd }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = histCmd.take(22),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                            color = palette.secondaryText,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Bottom Command Input Dock
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isRetro) Modifier.retroInputWell(dark = dark, cornerRadius = 5.dp)
                            else Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(12.dp)),
                        )
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "$",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (isRetro) retro.sendYellow else palette.accent,
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (cmd.isEmpty()) {
                            Text(
                                text = "输入 Bash 命令（如 rg / git / test）…",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = cmd,
                            onValueChange = { cmd = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = palette.foreground,
                                fontFamily = codeFont,
                                fontFeatureSettings = "calt, liga",
                            ),
                            cursorBrush = SolidColor(palette.accent),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Send,
                            ),
                            keyboardActions = KeyboardActions(onSend = { executeCommand(cmd) }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val canRun = if (ptyMode && pty != null) true else (!running && cmd.isNotBlank())
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .then(
                            if (isRetro) {
                                Modifier.retroHardBox(
                                    cornerRadius = 5.dp,
                                    backgroundColor = if (canRun) retro.sendYellow else retro.card,
                                    borderColor = if (canRun) retro.hardShadow else retro.border,
                                    shadowColor = retro.hardShadow,
                                    borderWidth = 1.5.dp,
                                    shadowOffsetX = 1.5.dp,
                                    shadowOffsetY = 2.dp,
                                    topBevelColor = if (canRun) retro.sendYellowHighlight else retro.topBevel,
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (canRun) palette.accent else palette.cardAlt)
                            },
                        )
                        .clickable(enabled = canRun) { executeCommand(cmd) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = if (isRetro) retro.foreground else palette.foreground,
                        )
                    } else {
                        Text(
                            text = "执行",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = codeFont,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = when {
                                isRetro && canRun -> retro.sendYellowInk
                                isRetro -> retro.mutedText
                                canRun -> palette.onAccent
                                else -> palette.mutedText
                            },
                        )
                    }
                }
            }
        }
    }
}
