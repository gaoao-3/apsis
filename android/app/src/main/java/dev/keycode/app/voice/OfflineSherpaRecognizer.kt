package dev.keycode.app.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 基于 sherpa-onnx (ARM64 静态链接 ONNX Runtime) 的手机端离线语音推理引擎：
 * - 单例常驻缓存已加载的 OfflineRecognizer，首次加载后二次识别仅需 ~70-200ms
 * - 支持 SenseVoice Small (自动标点/ITN/中英混排) 与 Whisper Tiny/Base
 */
object OfflineSherpaRecognizer {
    private val mutex = Mutex()
    private var cachedKey: String? = null
    private var cachedRecognizer: OfflineRecognizer? = null

    private val META_TAG_REGEX = Regex("<\\|[^|]+\\|>")

    suspend fun transcribePcm16(
        context: Context,
        pcmBytes: ByteArray,
        modelId: String,
        language: VoiceLanguageOption,
    ): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val spec = OfflineVoiceModelManager.findSpec(modelId)
            val appCtx = context.applicationContext
            if (!OfflineVoiceModelManager.isModelDownloaded(appCtx, spec.id)) {
                throw IllegalStateException("离线模型「${spec.name}」尚未下载，请先前往设置下载")
            }

            val samples = pcm16LeToFloatSamples(pcmBytes)
            if (samples.isEmpty()) {
                throw IllegalStateException("未采集到有效语音波形")
            }

            val langCode = when (spec.kind) {
                OfflineModelKind.SENSE_VOICE -> language.whisperIso ?: "auto"
                OfflineModelKind.WHISPER -> language.whisperIso ?: ""
            }
            val key = "${spec.id}|$langCode"

            mutex.withLock {
                val recognizer = ensureRecognizerLocked(appCtx, spec, langCode, key)
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(samples, WavEncoder.SAMPLE_RATE_HZ)
                    recognizer.decode(stream)
                    val raw = recognizer.getResult(stream).text
                    val cleaned = cleanOfflineOutput(raw)
                    if (cleaned.isEmpty()) {
                        throw IllegalStateException("未识别到有效语音内容")
                    }
                    cleaned
                } finally {
                    stream.release()
                }
            }
        }
    }

    fun evict(modelId: String? = null) {
        val shouldClear = modelId == null || cachedKey?.startsWith("$modelId|") == true
        if (!shouldClear) return
        val old = cachedRecognizer
        cachedRecognizer = null
        cachedKey = null
        runCatching { old?.release() }
    }

    private fun ensureRecognizerLocked(
        appContext: Context,
        spec: OfflineVoiceModelSpec,
        langCode: String,
        key: String,
    ): OfflineRecognizer {
        val existing = cachedRecognizer
        if (existing != null && cachedKey == key) return existing

        runCatching { existing?.release() }
        cachedRecognizer = null
        cachedKey = null

        val dir = OfflineVoiceModelManager.modelDir(appContext, spec.id)
        val tokensPath = File(dir, "tokens.txt").absolutePath
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        val modelConfig = when (spec.kind) {
            OfflineModelKind.SENSE_VOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = File(dir, "model.int8.onnx").absolutePath,
                    language = langCode,
                    useInverseTextNormalization = true,
                ),
                tokens = tokensPath,
                numThreads = threads,
                provider = "cpu",
                debug = false,
            )
            OfflineModelKind.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(dir, "encoder.onnx").absolutePath,
                    decoder = File(dir, "decoder.onnx").absolutePath,
                    language = langCode,
                    task = "transcribe",
                ),
                tokens = tokensPath,
                numThreads = threads,
                provider = "cpu",
                debug = false,
            )
        }

        val recognizer = OfflineRecognizer(
            assetManager = null,
            config = OfflineRecognizerConfig(
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            ),
        )
        cachedRecognizer = recognizer
        cachedKey = key
        return recognizer
    }

    /** 将 16-bit Little-Endian PCM 字节数组归一化为 sherpa-onnx 所需的 [-1f, 1f] FloatArray。 */
    internal fun pcm16LeToFloatSamples(pcmBytes: ByteArray): FloatArray {
        val sampleCount = pcmBytes.size / 2
        val out = FloatArray(sampleCount)
        var bIdx = 0
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[bIdx++].toInt() and 0xFF
            val hi = pcmBytes[bIdx++].toInt()
            val sample = (hi shl 8) or lo
            out[i] = sample / 32768.0f
        }
        return out
    }

    /** 清理 SenseVoice / Whisper 可能附带的元信息标记（如 <|zh|>、<|NEUTRAL|>）与首尾空白。 */
    internal fun cleanOfflineOutput(raw: String?): String =
        raw.orEmpty()
            .replace(META_TAG_REGEX, "")
            .trim()
}
