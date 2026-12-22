package dev.keycode.app.voice

import dev.keycode.app.data.EndpointProber
import dev.keycode.app.data.TsnetTunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * OpenAI `/v1/audio/transcriptions` 兼容转写客户端：
 * 支持 Groq、硅基流动 SenseVoice、OpenAI 官方，以及自托管 faster-whisper / whisper.cpp 服务。
 */
object WhisperApiClient {
    private val json = Json { ignoreUnknownKeys = true }

    private val tailnetProxySelector =
        object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                val port = TsnetTunnel.status().proxyPort ?: return listOf(Proxy.NO_PROXY)
                if (!EndpointProber.isTailnetHost(uri.host)) return listOf(Proxy.NO_PROXY)
                return listOf(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
            }

            override fun connectFailed(
                uri: URI?,
                sa: SocketAddress?,
                ioe: IOException?,
            ) {}
        }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxySelector(tailnetProxySelector)
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val KNOWN_SILENCE_HALLUCINATIONS = setOf(
        "thank you.",
        "thank you",
        "thanks for watching.",
        "thanks for watching!",
        "you",
        "[blank_audio]",
        "[空白音频]",
        "字幕由",
        "请不吝点赞 订阅 转发 打赏支持明镜与点点栏目",
    )

    suspend fun transcribe(
        wavBytes: ByteArray,
        config: VoiceConfig,
        durationMs: Long = 0L,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = config.whisperEndpoint.trim()
            require(endpoint.startsWith("http://") || endpoint.startsWith("https://")) {
                "请先在「设置 → 语音输入与转写」中配置有效的 Whisper 接口地址"
            }
            val model = config.whisperModel.trim()
            require(model.isNotEmpty()) { "请填写 Whisper 模型名称" }

            val bodyBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "voice.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType()),
                )
                .addFormDataPart("model", model)
                .addFormDataPart("response_format", "json")

            config.language.whisperIso?.let { iso ->
                bodyBuilder.addFormDataPart("language", iso)
            }
            val prompt = config.whisperPrompt.trim()
            if (prompt.isNotEmpty()) {
                bodyBuilder.addFormDataPart("prompt", prompt)
            }

            val reqBuilder = Request.Builder()
                .url(endpoint)
                .post(bodyBuilder.build())
                .header("Accept", "application/json")

            val key = config.whisperApiKey.trim()
            if (key.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $key")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = extractErrorMessage(raw) ?: "HTTP ${resp.code}"
                    throw IOException("转写失败：$detail")
                }
                val parsed = parseTranscriptResponse(raw, durationMs)
                if (parsed.isBlank()) {
                    throw IOException("未识别到有效语音内容")
                }
                parsed
            }
        }
    }

    internal fun parseTranscriptResponse(raw: String, durationMs: Long = 2000L): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val extracted = if (trimmed.startsWith("{")) {
            runCatching {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                obj["text"]?.jsonPrimitive?.contentOrNull
                    ?: obj["transcript"]?.jsonPrimitive?.contentOrNull
                    ?: ""
            }.getOrDefault(trimmed)
        } else {
            trimmed
        }
        val cleaned = extracted.trim()
        if (durationMs in 1..2500 && KNOWN_SILENCE_HALLUCINATIONS.contains(cleaned.lowercase())) {
            return ""
        }
        return cleaned
    }

    internal fun extractErrorMessage(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return trimmed.take(120).ifBlank { null }
        return runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val errObj = obj["error"] as? JsonObject
            errObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
                ?: obj["detail"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.take(140)
    }
}
