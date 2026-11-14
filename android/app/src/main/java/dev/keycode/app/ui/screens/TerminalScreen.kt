package dev.keycode.app.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.TerminalClient
import dev.keycode.app.ui.components.ComposerSendButton
import dev.keycode.app.ui.components.GlassActionButton
import dev.keycode.app.ui.components.GlassPanel
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val ANSI_PATTERN = Regex("\\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\][^\\u0007]*(?:\\u0007|\\u001B\\\\)|[@-~])")

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun TerminalScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember { ArrayList<String>(2048) }
    val pendingLine = remember { StringBuilder() }
    var revision by remember { mutableIntStateOf(0) }
    var redrawJob by remember { mutableStateOf<Job?>(null) }
    var connectionStatus by remember { mutableStateOf("正在连接 PTY…") }
    var connected by remember { mutableStateOf(false) }
    var cwd by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<TerminalClient?>(null) }
    val history = remember { ArrayList<String>() }
    var historyIndex by remember { mutableIntStateOf(-1) }

    fun redrawSoon() {
        if (redrawJob?.isActive == true) return
        redrawJob = scope.launch {
            delay(32)
            revision += 1
        }
    }

    fun appendOutput(raw: String) {
        val clean = raw.replace(ANSI_PATTERN, "").replace("\r\n", "\n").replace("\r", "\n")
        for (ch in clean) {
            when (ch) {

                '\n' -> {
                    lines += pendingLine.toString()
                    pendingLine.setLength(0)
                    if (lines.size > 2000) lines.removeAt(0)
                }
                '\b' -> if (pendingLine.isNotEmpty()) pendingLine.setLength(pendingLine.length - 1)
                '\u0007' -> Unit
                else -> pendingLine.append(ch)
            }
        }
        redrawSoon()
    }

    fun sendRaw(data: String) {
        client?.sendInput(data)
    }

    fun sendCommand() {
        val outgoing = command
        if (outgoing.isNotBlank()) {
            history += outgoing
            if (history.size > 60) history.removeAt(0)
        }
        historyIndex = -1
        command = ""
        sendRaw("$outgoing\n")
    }

    LaunchedEffect(threadId) {
        val creds = store.currentCreds()
        if (creds == null) {
            connectionStatus = "尚未连接主机"
            return@LaunchedEffect
        }
        client = TerminalClient(
            api = store.api,
            creds = creds,
            threadId = threadId,
            scope = scope,
            onReady = { path ->
                cwd = path
                connected = true
                connectionStatus = "PTY 已连接"
            },
            onOutput = { appendOutput(it) },
            onExit = { code ->
                connected = false
                connectionStatus = "终端已退出${code?.let { " (code $it)" } ?: ""}"
            },
            onDisconnected = { message ->
                connected = false
                connectionStatus = message ?: "终端连接断开"
            },
        ).also { it.connect() }
    }

    DisposableEffect(threadId) {
        onDispose {
            client?.close()
            client = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        KeyCodeHeader(
            title = "交互终端",
            subtitle = cwd.ifBlank { connectionStatus },
            onBack = onBack,
            actions = {
                GlassActionButton(
                    icon = Icons.Rounded.CleaningServices,
                    contentDescription = "清空终端显示",
                    onClick = {
                        lines.clear()
                        pendingLine.setLength(0)
                        revision += 1
                    },
                    size = 36.dp,
                )
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            StatusDot(if (connected) palette.success else palette.warning)
            Text(
                text = connectionStatus,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }

        TerminalCanvas(
            lines = lines,
            currentLine = pendingLine.toString(),
            revision = revision,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            TerminalKey("Esc") { sendRaw("\u001b") }
            TerminalKey("Tab") { sendRaw("\t") }
            TerminalKey("Ctrl+C") { sendRaw("\u0003") }
            TerminalKey("Ctrl+D") { sendRaw("\u0004") }
            TerminalKey("Ctrl+L") { sendRaw("\u000c") }
            TerminalKey("↑") {
                if (history.isNotEmpty()) {
                    historyIndex = if (historyIndex == -1) history.lastIndex else max(0, historyIndex - 1)
                    command = history[historyIndex]
                } else {
                    sendRaw("\u001b[A")
                }
            }
            TerminalKey("↓") {
                if (historyIndex >= 0) {
                    if (historyIndex < history.lastIndex) {
                        historyIndex += 1
                        command = history[historyIndex]
                    } else {
                        historyIndex = -1
                        command = ""
                    }
                } else {
                    sendRaw("\u001b[B")
                }
            }
            TerminalKey("clear") { sendRaw("clear\n") }
            TerminalKey("exit") { sendRaw("exit\n") }
        }

        GlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("❯", color = palette.accent, style = MaterialTheme.typography.titleMedium)
                BasicTextField(
                    value = command,
                    onValueChange = { command = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendCommand() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = palette.foreground,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (command.isEmpty()) {
                            Text(
                                "输入 shell 命令，回车执行…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        }
                        inner()
                    },
                )
                ComposerSendButton(
                    icon = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "执行命令",
                    onClick = { sendCommand() },
                    containerColor = palette.prominentAction,
                    contentColor = palette.onProminentAction,
                )
            }
        }
    }
}

@Composable
private fun TerminalKey(label: String, onClick: () -> Unit) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(palette.cardAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryText,
            maxLines = 1,
        )
    }
}

@Composable
private fun TerminalCanvas(
    lines: List<String>,
    currentLine: String,
    revision: Int,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val density = LocalDensity.current
    var scrollLines by remember { mutableIntStateOf(0) }
    val renderLines = remember(revision) {
        ArrayList(lines).apply { add(currentLine) }
    }
    val paint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = with(density) { 12.sp.toPx() }
        }
    }
    paint.color = Color(0xFFD1E7DD).toArgb()

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF080D12))
            .pointerInput(renderLines.size) {
                val lineHeight = paint.fontMetrics.let { it.descent - it.ascent } * 1.28f
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val maxScroll = (renderLines.size - 4).coerceAtLeast(0)
                    scrollLines = (scrollLines - (dragAmount / lineHeight).roundToInt())
                        .coerceIn(0, maxScroll)
                }
            },
    ) {
        val lineHeight = paint.fontMetrics.let { it.descent - it.ascent } * 1.28f
        val visibleCount = ((size.height - 20.dp.toPx()) / lineHeight).toInt().coerceAtLeast(1)
        val maxStart = (renderLines.size - visibleCount).coerceAtLeast(0)
        scrollLines = scrollLines.coerceIn(0, renderLines.size.coerceAtLeast(1) - 1)
        val end = (renderLines.size - scrollLines).coerceIn(0, renderLines.size)
        val start = (end - visibleCount).coerceAtLeast(0).coerceAtMost(maxStart)

        drawRect(Color(0xFF080D12))
        val left = 12.dp.toPx()
        var baseline = 12.dp.toPx() - paint.fontMetrics.ascent
        for (index in start until end) {
            val text = renderLines[index].ifEmpty { " " }
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(text, left, baseline, paint)
            }
            baseline += lineHeight
        }
    }
}

