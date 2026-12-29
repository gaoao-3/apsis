package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubTerminalInfo
import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.normalizePtyLines
import dev.keycode.app.ui.components.parseAnsiToAnnotatedString
import dev.keycode.app.ui.components.stripAnsiCodes
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal fun buildHubTerminalWsUrl(baseUrl: String, terminalId: String): String {
    val wsBase = baseUrl.trimEnd('/')
        .replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "wss://")
        .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "ws://")
    val encodedId = URLEncoder.encode(terminalId, "UTF-8").replace("+", "%20")
    return "$wsBase/api/hub/terminals/$encodedId/ws"
}

/**
 * Milestone 6.3 — Persistent Interactive Hub PTY Terminal Sheet.
 * Multi-tab PTY synced with Hub Web (`CreateTerminal` / `StreamTerminalOutput` / `SendTerminalInput` / `CloseTerminal`),
 * with mobile touch accessory bar (`Ctrl+C`, `Tab`, `Esc`, `↑`, `↓`, `Ctrl+D`) and quote-to-chat / side-question actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubTerminalSheet(
    store: KeyCodeStore,
    threadId: String,
    onQuoteToChat: (String) -> Unit,
    onAskSideQuestion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var terminals by remember(threadId) { mutableStateOf<List<HubTerminalInfo>>(emptyList()) }
    var activeTermId by remember(threadId) { mutableStateOf<String?>(null) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var outputBuffer by remember(activeTermId) { mutableStateOf("") }
    var connected by remember(activeTermId) { mutableStateOf(false) }
    var inputCmd by remember { mutableStateOf("") }
    var activeSocket by remember { mutableStateOf<WebSocket?>(null) }

    val wsClient = remember(store.api.httpClient) {
        store.api.httpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }
    DisposableEffect(wsClient) {
        onDispose {
            activeSocket?.close(1000, "Sheet closed")
            activeSocket = null
        }
    }

    fun sendPtyData(data: String) {
        val sock = activeSocket ?: return
        val payload = buildJsonObject {
            put("type", JsonPrimitive("input"))
            put("data", JsonPrimitive(data))
        }.toString()
        sock.send(payload)
    }

    // Load or auto-create a terminal on first open
    LaunchedEffect(threadId) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        loading = true
        runCatching { store.api.fetchHubTerminals(creds, threadId) }
            .onSuccess { res ->
                terminals = res.terminals
                if (res.terminals.isNotEmpty()) {
                    activeTermId = res.terminals.first().terminalId
                } else if (res.hubConnected) {
                    runCatching { store.api.createHubTerminal(creds, threadId) }
                        .onSuccess { created ->
                            terminals = listOf(created)
                            activeTermId = created.terminalId
                        }
                }
            }
        loading = false
    }

    // Stream selected terminal over WS
    DisposableEffect(activeTermId) {
        val tid = activeTermId
        val creds = store.currentCreds()
        if (tid == null || creds == null) {
            onDispose {}
        } else {
            val req = Request.Builder()
                .url(buildHubTerminalWsUrl(creds.baseUrl, tid))
                .header("Authorization", "Bearer ${creds.accessToken}")
                .build()
            var receivedFirstScrollback = false
            val sock = wsClient.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        scope.launch(Dispatchers.Main) {
                            if (activeSocket !== webSocket) return@launch
                            connected = true
                        }
                        webSocket.send(
                            buildJsonObject {
                                put("type", JsonPrimitive("resize"))
                                put("cols", JsonPrimitive(84))
                                put("rows", JsonPrimitive(24))
                            }.toString(),
                        )
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = runCatching { KeyCodeJson.instance.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return
                        scope.launch(Dispatchers.Main) {
                            if (activeSocket !== webSocket) return@launch
                            if (type == "output") {
                                val chunk = obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val isScrollback = obj["isScrollback"]?.jsonPrimitive?.contentOrNull == "true"
                                if (chunk.isNotEmpty()) {
                                    val base = if (isScrollback && !receivedFirstScrollback) "" else outputBuffer
                                    if (isScrollback) receivedFirstScrollback = true
                                    val next = base + chunk
                                    outputBuffer = if (next.length > 28_000) next.takeLast(24_000) else next
                                }
                                val title = obj["title"]?.jsonPrimitive?.contentOrNull
                                if (!title.isNullOrBlank()) {
                                    terminals = terminals.map { if (it.terminalId == tid) it.copy(title = title) else it }
                                }
                            } else if (type == "ended") {
                                connected = false
                            } else if (type == "error") {
                                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                                if (!msg.isNullOrBlank()) {
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        scope.launch(Dispatchers.Main) {
                            if (activeSocket === webSocket) connected = false
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        scope.launch(Dispatchers.Main) {
                            if (activeSocket === webSocket) {
                                connected = false
                                val hint = t.message?.takeIf { it.isNotBlank() }
                                if (hint != null) {
                                    Toast.makeText(context, "终端连接中断：$hint", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                },
            )
            activeSocket = sock
            onDispose {
                sock.close(1000, "Switched terminal")
                if (activeSocket === sock) activeSocket = null
                connected = false
            }
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(outputBuffer.length) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header with live status dot, cwd subtitle, and always-visible Quote / Side-Question actions
            val activeTerminal = terminals.firstOrNull { it.terminalId == activeTermId }
            val termCwdShort = activeTerminal?.cwd?.trimEnd('/')?.substringAfterLast('/')
            val isDark = palette.canvas.luminance() < 0.35f
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Hub PTY 终端",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (connected) palette.success.copy(alpha = 0.14f) else palette.well)
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (connected) palette.success else palette.mutedText),
                                )
                                Text(
                                    text = if (connected) "实时" else "离线",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (connected) palette.success else palette.mutedText,
                                )
                            }
                        }
                        if (!termCwdShort.isNullOrBlank()) {
                            Text(
                                text = termCwdShort,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.well)
                            .border(0.6.dp, palette.hairline, RoundedCornerShape(8.dp))
                            .clickable(enabled = outputBuffer.isNotBlank()) {
                                val tail = stripAnsiCodes(normalizePtyLines(outputBuffer).joinToString("\n")).takeLast(1200).trim()
                                onQuoteToChat("```\n$tail\n```")
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "引用",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (outputBuffer.isNotBlank()) palette.foreground else palette.mutedText,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.accentSoft)
                            .border(0.6.dp, palette.accent.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .clickable(enabled = outputBuffer.isNotBlank()) {
                                val tail = stripAnsiCodes(normalizePtyLines(outputBuffer).joinToString("\n")).takeLast(1000).trim()
                                onAskSideQuestion("请帮我分析这段终端输出：\n```\n$tail\n```")
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("追问", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = palette.accent)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Multi-Tab Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                terminals.forEachIndexed { idx, term ->
                    val picked = term.terminalId == activeTermId
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (picked) palette.selected else palette.well)
                            .border(0.75.dp, if (picked) palette.border else palette.hairline, RoundedCornerShape(9.dp))
                            .clickable { activeTermId = term.terminalId }
                            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "${term.title.ifBlank { "TTY" }} #${idx + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (picked) palette.foreground else palette.secondaryText,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭标签",
                            tint = palette.mutedText,
                            modifier = Modifier
                                .size(13.dp)
                                .clickable {
                                    val creds = store.currentCreds() ?: return@clickable
                                    scope.launch {
                                        runCatching { store.api.closeHubTerminal(creds, term.terminalId) }
                                        val remaining = terminals.filterNot { it.terminalId == term.terminalId }
                                        terminals = remaining
                                        if (activeTermId == term.terminalId) {
                                            activeTermId = remaining.firstOrNull()?.terminalId
                                        }
                                    }
                                },
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(9.dp))
                        .clickable(enabled = !creating) {
                            val creds = store.currentCreds() ?: return@clickable
                            creating = true
                            scope.launch {
                                runCatching { store.api.createHubTerminal(creds, threadId) }
                                    .onSuccess { created ->
                                        terminals = terminals + created
                                        activeTermId = created.terminalId
                                    }
                                    .onFailure { Toast.makeText(context, it.message ?: "新建终端失败", Toast.LENGTH_SHORT).show() }
                                creating = false
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(13.dp))
                    Text(if (creating) "创建中…" else "新建", style = MaterialTheme.typography.labelSmall, color = palette.foreground)
                }
            }

            // Terminal Output Viewport (deep OLED terminal canvas for crisp ANSI contrast)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (isDark) Color(0xFF0A0B0E) else palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(13.dp))
                    .padding(horizontal = 11.dp, vertical = 10.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp).align(Alignment.Center))
                } else {
                    val rendered = remember(outputBuffer, palette.foreground) {
                        val cleaned = normalizePtyLines(outputBuffer.ifEmpty { "等待 Hub PTY 输出…" }).joinToString("\n")
                        parseAnsiToAnnotatedString(cleaned, dark = isDark, defaultForeground = palette.foreground)
                    }
                    Text(
                        text = rendered,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = codeFont,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState),
                    )
                }
            }

            // Dedicated Mobile Touch Keycap Bar (pure terminal control keys, crisp spacing)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "Esc" to "\u001b",
                    "Tab" to "\t",
                    "Ctrl+C" to "\u0003",
                    "↑" to "\u001b[A",
                    "↓" to "\u001b[B",
                    "←" to "\u001b[D",
                    "→" to "\u001b[C",
                    "Ctrl+D" to "\u0004",
                    "清屏" to "\u000c",
                ).forEach { (label, seq) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .clickable(enabled = connected) { sendPtyData(seq) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = if (connected) palette.foreground else palette.mutedText,
                        )
                    }
                }
            }

            // Command Input Row
            val cmdShape = RoundedCornerShape(11.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(cmdShape)
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, cmdShape)
                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (inputCmd.isEmpty()) {
                        Text(
                            text = "输入命令回车发送至 PTY…",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = inputCmd,
                        onValueChange = { inputCmd = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = palette.foreground,
                            fontFamily = codeFont,
                        ),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                sendPtyData(inputCmd + "\r")
                                inputCmd = ""
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                IconButton(
                    enabled = connected,
                    onClick = {
                        sendPtyData(inputCmd + "\r")
                        inputCmd = ""
                    },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "执行",
                        tint = if (connected) palette.accent else palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
