package dev.keycode.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

data class SseFrame(
    val id: String?,
    val event: String,
    val data: String,
    val retryMs: Long?,
)

/**
 * WHATWG Server-Sent Events line-by-line parser.
 * Supports multi-line `data:`, custom `event:`, `id:`, `retry:`, and `:comment` keepalives.
 */
class SseLineParser(
    initialLastEventId: String? = null,
) {
    var lastEventId: String? = initialLastEventId
        private set

    private var eventType: String? = null
    private val dataBuffer = StringBuilder()
    private var hasData = false
    private var pendingRetryMs: Long? = null
    private var firstLine = true

    fun feedLine(rawLine: String): SseFrame? {
        val line =
            if (firstLine) {
                firstLine = false
                rawLine.removePrefix("\uFEFF")
            } else {
                rawLine
            }

        if (line.isEmpty()) {
            val dispatched =
                if (hasData) {
                    SseFrame(
                        id = lastEventId,
                        event = eventType ?: "message",
                        data = dataBuffer.toString(),
                        retryMs = pendingRetryMs,
                    )
                } else {
                    null
                }
            eventType = null
            dataBuffer.setLength(0)
            hasData = false
            pendingRetryMs = null
            return dispatched
        }

        if (line.startsWith(":")) {
            return null
        }

        val colon = line.indexOf(':')
        val field: String
        val value: String
        if (colon == -1) {
            field = line
            value = ""
        } else {
            field = line.substring(0, colon)
            val after = line.substring(colon + 1)
            value = if (after.startsWith(" ")) after.substring(1) else after
        }

        when (field) {
            "event" -> {
                eventType = value
            }

            "data" -> {
                if (hasData) dataBuffer.append('\n')
                dataBuffer.append(value)
                hasData = true
            }

            "id" -> {
                if (!value.contains('\u0000')) {
                    lastEventId = value
                }
            }

            "retry" -> {
                if (value.isNotEmpty() && value.all { it in '0'..'9' }) {
                    pendingRetryMs = value.toLongOrNull()
                }
            }
        }
        return null
    }
}

/**
 * OkHttp-backed SSE stream client for a single thread (`/api/threads/:id/stream`).
 * Automatically resumes with `Last-Event-ID` on transient drops and cancels the underlying call
 * immediately when the collecting coroutine is cancelled.
 */
class ThreadSseClient(
    baseClient: OkHttpClient,
) {
    private val sseClient: OkHttpClient =
        baseClient
            .newBuilder()
            // Daemon emits `ping` every 15s; 45s readTimeout reliably catches silent half-open sockets.
            .readTimeout(45, TimeUnit.SECONDS)
            .build()

    suspend fun streamThread(
        creds: ConnectionCredentials,
        threadId: String,
        initialLastEventId: Long,
        onOpen: () -> Unit,
        onEvent: (SseFrame) -> Unit,
        onTransportError: (Throwable?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        var lastSeq = if (initialLastEventId > 0L) initialLastEventId.toString() else null
        var retryDelayMs = 1_500L
        var consecutiveFailures = 0

        while (currentCoroutineContext().isActive) {
            val cleanBase = creds.baseUrl.trimEnd('/')
            val builder =
                Request
                    .Builder()
                    .url("$cleanBase/api/threads/$threadId/stream")
                    .header("Authorization", "Bearer ${creds.accessToken}")
                    .header("Accept", "text/event-stream")
                    .header("Cache-Control", "no-cache")
            if (!lastSeq.isNullOrBlank()) {
                builder.header("Last-Event-ID", lastSeq)
            }

            val call = sseClient.newCall(builder.build())
            try {
                val response = awaitCall(call)
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        throw ApiException(resp.code, "SSE 连接失败 (${resp.code})")
                    }
                    val body = resp.body ?: throw IOException("SSE 响应体为空")
                    consecutiveFailures = 0
                    onOpen()

                    val parser = SseLineParser(initialLastEventId = lastSeq)
                    val source = body.source()
                    while (currentCoroutineContext().isActive) {
                        val line = source.readUtf8Line() ?: break
                        val frame = parser.feedLine(line) ?: continue
                        if (!frame.id.isNullOrBlank()) {
                            lastSeq = frame.id
                        }
                        if (frame.retryMs != null && frame.retryMs >= 250L) {
                            retryDelayMs = min(15_000L, frame.retryMs)
                        }
                        onEvent(frame)
                    }
                }
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            } catch (err: Throwable) {
                if (!currentCoroutineContext().isActive) break
                consecutiveFailures += 1
                onTransportError(err)
            }

            if (!currentCoroutineContext().isActive) break
            val waitMs =
                if (consecutiveFailures == 0) {
                    retryDelayMs
                } else {
                    min(15_000L, retryDelayMs * consecutiveFailures.coerceAtMost(6))
                }
            delay(waitMs)
        }
    }

    private suspend fun awaitCall(call: Call): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : okhttp3.Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        if (cont.isActive) {
                            cont.resume(response)
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }
}
