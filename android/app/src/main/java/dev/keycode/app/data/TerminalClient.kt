package dev.keycode.app.data

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class TerminalClient(
    private val api: KeyCodeApi,
    private val creds: ConnectionCredentials,
    private val threadId: String,
    private val scope: CoroutineScope,
    private val onReady: (cwd: String) -> Unit,
    private val onOutput: (data: String) -> Unit,
    private val onExit: (code: Int?) -> Unit,
    private val onDisconnected: (message: String?) -> Unit,
) {
    private var webSocket: WebSocket? = null

    fun connect() {
        val url = creds.baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") +
            "/ws/terminal?threadId=${Uri.encode(threadId)}&token=${Uri.encode(creds.accessToken)}"
        webSocket = api.httpClient.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val root = runCatching {
                        KeyCodeJson.instance.parseToJsonElement(text) as? JsonObject
                    }.getOrNull() ?: return
                    when (root["type"]?.jsonPrimitive?.contentOrNull) {
                        "terminal.ready" -> {
                            val cwd = root["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            scope.launch(Dispatchers.Main.immediate) { onReady(cwd) }
                        }
                        "terminal.output" -> {
                            val data = root["data"]?.jsonPrimitive?.contentOrNull ?: return
                            scope.launch(Dispatchers.Main.immediate) { onOutput(data) }
                        }
                        "terminal.exit" -> {
                            val code = root["code"]?.jsonPrimitive?.intOrNull
                            scope.launch(Dispatchers.Main.immediate) { onExit(code) }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    scope.launch(Dispatchers.Main.immediate) {
                        onDisconnected(t.message ?: "终端连接断开")
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (code != 1000) {
                        scope.launch(Dispatchers.Main.immediate) {
                            onDisconnected(reason.ifBlank { "终端连接已关闭" })
                        }
                    }
                }
            },
        )
    }

    fun sendInput(data: String) {
        val payload = buildString {
            append("{\"type\":\"input\",\"data\":")
            append(JsonPrimitive(data).toString())
            append("}")
        }
        webSocket?.send(payload)
    }

    fun close() {
        webSocket?.close(1000, "leave terminal")
        webSocket = null
    }
}
