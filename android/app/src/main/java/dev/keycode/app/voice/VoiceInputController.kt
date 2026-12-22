package dev.keycode.app.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.Locale

enum class VoicePhase {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    ERROR,
}

data class VoiceSessionState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val isLocked: Boolean = false,
    val isCancelling: Boolean = false,
    val engineBadge: String = "端侧语音",
    val committedSegments: List<String> = emptyList(),
    val partialText: String = "",
    val amplitudes: List<Float> = List(WAVEFORM_BAR_COUNT) { 0f },
    val elapsedMs: Long = 0L,
    val errorMessage: String? = null,
    val hasRetryableAudio: Boolean = false,
) {
    val liveTranscript: String
        get() = VoiceTextMerger.joinSegments(committedSegments, partialText)

    val isActive: Boolean
        get() = phase != VoicePhase.IDLE

    companion object {
        const val WAVEFORM_BAR_COUNT = 28
    }
}

/**
 * 统一双引擎语音输入控制器：
 * - SYSTEM 模式：优先 Android 12+ 端侧 On-Device SpeechRecognizer，自动回退云端 RecognitionService，
 *   内置停顿续听循环、实时流式 partial 文本与 RMS 波形；
 * - WHISPER_API 模式：AudioRecord 16kHz PCM 原生采集 + 真实响度波形 + WAV 编码 + Whisper 兼容转写，
 *   失败时保留音频缓存支持一键重试。
 */
class VoiceInputController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val configProvider: () -> VoiceConfig,
    private val onCommitText: (text: String, autoSend: Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = _state.asStateFlow()

    private var activeConfig: VoiceConfig = configProvider()
    private var speechRecognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer: Boolean = false
    private var allowOnDevice: Boolean = true
    private var manuallyStopped: Boolean = false
    private var consecutiveSilentRestarts: Int = 0
    private var lastCommittedSegment: String = ""
    private var lastCommittedAtMs: Long = 0L
    private var pendingRestartRunnable: Runnable? = null

    private var timerJob: Job? = null
    private var recordJob: Job? = null
    private var transcribeJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var pcmBuffer: ByteArrayOutputStream? = null
    private var lastPcmBytes: ByteArray? = null
    private var lastWavBytes: ByteArray? = null
    private var lastDurationMs: Long = 0L
    private var startedAtMs: Long = 0L
    private var lastAmpPushMs: Long = 0L
    private var smoothedAmp: Float = 0f
    private var pendingForceSend: Boolean? = null

    fun isOnDeviceSupported(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    fun isSystemRecognitionSupported(): Boolean =
        isOnDeviceSupported() ||
            runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    fun start(locked: Boolean) {
        val cfg = configProvider()
        activeConfig = cfg
        manuallyStopped = false
        consecutiveSilentRestarts = 0
        lastCommittedSegment = ""
        lastCommittedAtMs = 0L
        pendingForceSend = null
        smoothedAmp = 0f
        lastPcmBytes = null
        lastWavBytes = null

        stopInternalResourcesOnly()

        when (cfg.engine) {
            VoiceEngineMode.LOCAL_MODEL -> {
                if (!OfflineVoiceModelManager.isModelDownloaded(context, cfg.localModelId)) {
                    val spec = OfflineVoiceModelManager.findSpec(cfg.localModelId)
                    _state.value = VoiceSessionState(
                        phase = VoicePhase.ERROR,
                        isLocked = true,
                        engineBadge = cfg.activeBadge(false),
                        errorMessage = "离线模型「${spec.name}」尚未下载，请先前往「设置 → 语音输入与转写」一键下载",
                    )
                    return
                }
                startPcmAudioCapture(cfg, locked)
            }
            VoiceEngineMode.WHISPER_API -> {
                if (!cfg.isWhisperReady) {
                    _state.value = VoiceSessionState(
                        phase = VoicePhase.ERROR,
                        isLocked = true,
                        engineBadge = cfg.activeBadge(false),
                        errorMessage = "请先在「设置 → 语音输入与转写」中配置 Whisper 接口与模型",
                    )
                    return
                }
                startPcmAudioCapture(cfg, locked)
            }
            VoiceEngineMode.SYSTEM -> {
                startSystemSpeech(cfg, locked)
            }
        }
    }

    fun lock() {
        _state.update { if (it.phase == VoicePhase.LISTENING) it.copy(isLocked = true, isCancelling = false) else it }
    }

    fun setCancelling(cancelling: Boolean) {
        _state.update { if (it.phase == VoicePhase.LISTENING && !it.isLocked) it.copy(isCancelling = cancelling) else it }
    }

    /** 结束当前录音并将结果填入（或按 forceSend / autoSend 自动发送）。 */
    fun finishAndCommit(forceSend: Boolean? = null) {
        val current = _state.value
        if (current.phase != VoicePhase.LISTENING) return
        manuallyStopped = true
        pendingForceSend = forceSend

        when (activeConfig.engine) {
            VoiceEngineMode.LOCAL_MODEL,
            VoiceEngineMode.WHISPER_API -> finishPcmCaptureAndTranscribe()
            VoiceEngineMode.SYSTEM -> {
                val captured = current.liveTranscript.trim()
                stopInternalResourcesOnly()
                _state.value = VoiceSessionState()
                if (captured.isNotEmpty()) {
                    val shouldSend = forceSend ?: activeConfig.autoSend
                    onCommitText(captured, shouldSend)
                }
            }
        }
    }

    fun retryTranscription() {
        val cfg = configProvider()
        activeConfig = cfg
        if (cfg.engine == VoiceEngineMode.LOCAL_MODEL) {
            val pcm = lastPcmBytes ?: return
            launchLocalSherpaTranscription(pcm, lastDurationMs, cfg)
        } else {
            val wav = lastWavBytes ?: return
            launchWhisperTranscription(wav, lastDurationMs, cfg)
        }
    }

    fun cancel() {
        manuallyStopped = true
        lastPcmBytes = null
        lastWavBytes = null
        stopInternalResourcesOnly()
        _state.value = VoiceSessionState()
    }

    fun release() {
        manuallyStopped = true
        lastPcmBytes = null
        lastWavBytes = null
        stopInternalResourcesOnly()
    }

    // =========================================================================
    // Engine 1: System SpeechRecognizer (On-Device preferred + Continuous Loop)
    // =========================================================================

    private fun startSystemSpeech(cfg: VoiceConfig, locked: Boolean) {
        val canOnDevice = allowOnDevice && isOnDeviceSupported()
        val canCloud = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        if (!canOnDevice && !canCloud) {
            _state.value = VoiceSessionState(
                phase = VoicePhase.ERROR,
                isLocked = true,
                engineBadge = "系统语音",
                errorMessage = "当前系统未安装语音识别服务，可在设置中改用 Whisper API",
            )
            return
        }

        usingOnDeviceRecognizer = canOnDevice
        startedAtMs = System.currentTimeMillis()
        _state.value = VoiceSessionState(
            phase = VoicePhase.LISTENING,
            isLocked = locked,
            engineBadge = cfg.activeBadge(onDeviceSystem = usingOnDeviceRecognizer),
        )
        startElapsedTimer()
        mainHandler.post { launchSpeechRecognizerSession(cfg) }
    }

    private fun launchSpeechRecognizerSession(cfg: VoiceConfig) {
        if (manuallyStopped) return
        destroySpeechRecognizerOnMain()

        val recognizer = runCatching {
            if (usingOnDeviceRecognizer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        }.getOrElse {
            usingOnDeviceRecognizer = false
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        }

        if (recognizer == null) {
            reportError("无法初始化系统语音识别服务")
            return
        }

        speechRecognizer = recognizer
        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() {
                    consecutiveSilentRestarts = 0
                }

                override fun onRmsChanged(rmsdB: Float) {
                    pushAmplitude(WavEncoder.normalizeSpeechRecognizerRms(rmsdB))
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    if (manuallyStopped) return
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) {
                        consecutiveSilentRestarts = 0
                        _state.update { it.copy(partialText = text) }
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (manuallyStopped) return
                    val segment = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    val now = System.currentTimeMillis()
                    if (segment.isNotEmpty() && !(segment == lastCommittedSegment && now - lastCommittedAtMs < 800)) {
                        lastCommittedSegment = segment
                        lastCommittedAtMs = now
                        consecutiveSilentRestarts = 0
                        _state.update {
                            it.copy(
                                committedSegments = it.committedSegments + segment,
                                partialText = "",
                            )
                        }
                    } else {
                        _state.update { it.copy(partialText = "") }
                    }

                    if (cfg.continuous && !manuallyStopped) {
                        scheduleRecognizerRestart(cfg, delayMs = 110L)
                    } else if (!manuallyStopped) {
                        finishAndCommit()
                    }
                }

                override fun onError(error: Int) {
                    if (manuallyStopped) return
                    // 端侧语言包未下载时，自动无缝切换至系统默认识别服务
                    if (usingOnDeviceRecognizer &&
                        (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                            error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
                    ) {
                        usingOnDeviceRecognizer = false
                        allowOnDevice = false
                        _state.update { it.copy(engineBadge = cfg.activeBadge(onDeviceSystem = false)) }
                        scheduleRecognizerRestart(cfg, delayMs = 120L)
                        return
                    }

                    // 停顿超时 / 暂无匹配：持续听写模式下无缝重启
                    if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_NO_MATCH
                    ) {
                        val pendingPartial = _state.value.partialText.trim()
                        if (pendingPartial.isNotEmpty()) {
                            _state.update {
                                it.copy(
                                    committedSegments = it.committedSegments + pendingPartial,
                                    partialText = "",
                                )
                            }
                            consecutiveSilentRestarts = 0
                        } else {
                            consecutiveSilentRestarts += 1
                        }
                        if (cfg.continuous && consecutiveSilentRestarts <= 6) {
                            scheduleRecognizerRestart(cfg, delayMs = 150L)
                        } else if (_state.value.liveTranscript.isNotBlank()) {
                            finishAndCommit()
                        } else {
                            reportError("未检测到语音，请再试一次")
                        }
                        return
                    }

                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        scheduleRecognizerRestart(cfg, delayMs = 260L)
                        return
                    }

                    val msg = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风录音权限"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络连接失败"
                        SpeechRecognizer.ERROR_AUDIO -> "麦克风采集异常，请检查是否被其他应用占用"
                        else -> "语音识别中断（错误码 $error）"
                    }
                    reportError(msg)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            val langTag = if (cfg.language == VoiceLanguageOption.AUTO) {
                Locale.getDefault().toLanguageTag()
            } else {
                cfg.language.code
            }
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
            }
        }

        runCatching { recognizer.startListening(intent) }.onFailure { err ->
            reportError(err.message ?: "无法启动系统语音识别")
        }
    }

    private fun scheduleRecognizerRestart(cfg: VoiceConfig, delayMs: Long) {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (!manuallyStopped && _state.value.phase == VoicePhase.LISTENING) {
                launchSpeechRecognizerSession(cfg)
            }
        }
        pendingRestartRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun destroySpeechRecognizerOnMain() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
        val rec = speechRecognizer
        speechRecognizer = null
        if (rec != null) {
            runCatching { rec.stopListening() }
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }

    // =========================================================================
    // Engine 2 & 3: AudioRecord 16kHz PCM -> Local sherpa-onnx OR Whisper API
    // =========================================================================

    @SuppressLint("MissingPermission")
    private fun startPcmAudioCapture(cfg: VoiceConfig, locked: Boolean) {
        val sampleRate = WavEncoder.SAMPLE_RATE_HZ
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            reportError("当前设备不支持 16kHz 音频采集")
            return
        }
        val bufferSize = maxOf(minBuf * 2, sampleRate / 2) // >= 0.25s ring buffer
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        }.getOrElse {
            reportError("无法打开麦克风：${it.message ?: "请检查录音权限"}")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            reportError("麦克风初始化失败，请确认未被其他应用占用")
            return
        }

        audioRecord = recorder
        val out = ByteArrayOutputStream(sampleRate * 2 * 10)
        pcmBuffer = out
        startedAtMs = System.currentTimeMillis()
        _state.value = VoiceSessionState(
            phase = VoicePhase.LISTENING,
            isLocked = locked,
            engineBadge = cfg.activeBadge(onDeviceSystem = false),
        )
        startElapsedTimer()

        recordJob = scope.launch(Dispatchers.IO) {
            val shortChunk = ShortArray(1024) // ~64ms at 16kHz
            val byteChunk = ByteArray(shortChunk.size * 2)
            val maxBytes = sampleRate * 2 * 120 // 120s safety cap (~3.8MB)
            try {
                recorder.startRecording()
                while (isActive && !manuallyStopped) {
                    val read = recorder.read(shortChunk, 0, shortChunk.size)
                    if (read > 0) {
                        var bIdx = 0
                        for (i in 0 until read) {
                            val s = shortChunk[i].toInt()
                            byteChunk[bIdx++] = (s and 0xFF).toByte()
                            byteChunk[bIdx++] = ((s ushr 8) and 0xFF).toByte()
                        }
                        synchronized(out) {
                            if (out.size() < maxBytes) {
                                out.write(byteChunk, 0, read * 2)
                            }
                        }
                        val amp = WavEncoder.computeNormalizedAmplitude(shortChunk, read)
                        pushAmplitude(amp)
                        if (synchronized(out) { out.size() >= maxBytes }) {
                            mainHandler.post { finishAndCommit() }
                            break
                        }
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (e: Exception) {
                if (!manuallyStopped) {
                    reportError("录音中断：${e.message ?: "未知错误"}")
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                if (audioRecord === recorder) audioRecord = null
            }
        }
    }

    private fun finishPcmCaptureAndTranscribe() {
        val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
        timerJob?.cancel()
        timerJob = null
        val rec = audioRecord
        audioRecord = null
        runCatching { rec?.stop() }
        recordJob?.cancel()
        recordJob = null

        val pcmBytes = pcmBuffer?.let { buf -> synchronized(buf) { buf.toByteArray() } } ?: ByteArray(0)
        pcmBuffer = null

        if (WavEncoder.isMostlySilent(pcmBytes)) {
            _state.value = VoiceSessionState(
                phase = VoicePhase.ERROR,
                isLocked = true,
                engineBadge = activeConfig.activeBadge(false),
                elapsedMs = elapsed,
                errorMessage = "说话时间过短或未检测到声音",
                hasRetryableAudio = false,
            )
            return
        }

        lastDurationMs = elapsed
        if (activeConfig.engine == VoiceEngineMode.LOCAL_MODEL) {
            lastPcmBytes = pcmBytes
            launchLocalSherpaTranscription(pcmBytes, elapsed, activeConfig)
        } else {
            val wav = WavEncoder.encodePcm16ToWav(pcmBytes)
            lastWavBytes = wav
            launchWhisperTranscription(wav, elapsed, activeConfig)
        }
    }

    private fun launchLocalSherpaTranscription(pcmBytes: ByteArray, durationMs: Long, cfg: VoiceConfig) {
        transcribeJob?.cancel()
        _state.update {
            it.copy(
                phase = VoicePhase.TRANSCRIBING,
                isLocked = true,
                isCancelling = false,
                elapsedMs = durationMs,
                errorMessage = null,
                hasRetryableAudio = true,
            )
        }
        transcribeJob = scope.launch {
            val result = OfflineSherpaRecognizer.transcribePcm16(
                context = context,
                pcmBytes = pcmBytes,
                modelId = cfg.localModelId,
                language = cfg.language,
            )
            result.onSuccess { text ->
                lastPcmBytes = null
                _state.value = VoiceSessionState()
                val shouldSend = pendingForceSend ?: cfg.autoSend
                onCommitText(text, shouldSend)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        isLocked = true,
                        errorMessage = err.message ?: "本地模型推理失败",
                        hasRetryableAudio = true,
                    )
                }
            }
        }
    }

    private fun launchWhisperTranscription(wav: ByteArray, durationMs: Long, cfg: VoiceConfig) {
        transcribeJob?.cancel()
        _state.update {
            it.copy(
                phase = VoicePhase.TRANSCRIBING,
                isLocked = true,
                isCancelling = false,
                elapsedMs = durationMs,
                errorMessage = null,
                hasRetryableAudio = true,
            )
        }
        transcribeJob = scope.launch {
            val result = WhisperApiClient.transcribe(wav, cfg, durationMs)
            result.onSuccess { text ->
                lastWavBytes = null
                _state.value = VoiceSessionState()
                val shouldSend = pendingForceSend ?: cfg.autoSend
                onCommitText(text, shouldSend)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        isLocked = true,
                        errorMessage = err.message ?: "转写请求失败",
                        hasRetryableAudio = true,
                    )
                }
            }
        }
    }

    // =========================================================================
    // Shared helpers
    // =========================================================================

    private fun startElapsedTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                _state.update { st ->
                    if (st.phase == VoicePhase.LISTENING) st.copy(elapsedMs = elapsed) else st
                }
                delay(120L)
            }
        }
    }

    private fun pushAmplitude(raw: Float) {
        val now = System.currentTimeMillis()
        // 平滑指数滤波 + 约 25fps 节流，避免高频重组掉帧
        smoothedAmp = smoothedAmp * 0.35f + raw.coerceIn(0f, 1f) * 0.65f
        if (now - lastAmpPushMs < 38L) return
        lastAmpPushMs = now
        val nextVal = smoothedAmp
        _state.update { st ->
            if (st.phase != VoicePhase.LISTENING) st
            else {
                val updated = ArrayList<Float>(VoiceSessionState.WAVEFORM_BAR_COUNT)
                val old = st.amplitudes
                val drop = (old.size + 1 - VoiceSessionState.WAVEFORM_BAR_COUNT).coerceAtLeast(0)
                for (i in drop until old.size) updated.add(old[i])
                while (updated.size < VoiceSessionState.WAVEFORM_BAR_COUNT - 1) updated.add(0f)
                updated.add(nextVal)
                st.copy(amplitudes = updated)
            }
        }
    }

    private fun reportError(message: String) {
        manuallyStopped = true
        stopInternalResourcesOnly()
        _state.update {
            it.copy(
                phase = VoicePhase.ERROR,
                isLocked = true,
                isCancelling = false,
                errorMessage = message,
            )
        }
    }

    private fun stopInternalResourcesOnly() {
        timerJob?.cancel()
        timerJob = null
        recordJob?.cancel()
        recordJob = null
        transcribeJob?.cancel()
        transcribeJob = null
        val rec = audioRecord
        audioRecord = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        pcmBuffer = null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            destroySpeechRecognizerOnMain()
        } else {
            mainHandler.post { destroySpeechRecognizerOnMain() }
        }
    }
}
