package dev.keycode.app.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.HubVoicePresetDto
import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.service.VoiceCallForegroundService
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.net.URLEncoder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

enum class HubVoiceCallPhase {
    IDLE,
    CONNECTING,
    LISTENING,
    SPEAKING,
    RETRYING,
    ENDED,
    ERROR,
}

@Immutable
data class HubVoiceTranscriptLine(
    val id: String,
    val speaker: String, // "user" | "agent" | "system"
    val seq: Int,
    val text: String,
    val interim: Boolean = false,
)

@Immutable
data class HubVoiceAskQuestionAnswerState(
    val selectedOptionIds: List<String> = emptyList(),
    val writeInResponse: String = "",
    val skipped: Boolean = false,
)

@Immutable
data class HubVoiceAskQuestionProgressState(
    val cascadeStepIndex: Int = 0,
    val answers: List<HubVoiceAskQuestionAnswerState> = emptyList(),
)

@Immutable
data class HubVoiceCallUiState(
    val phase: HubVoiceCallPhase = HubVoiceCallPhase.IDLE,
    val voiceName: String = "Fola",
    val playbackSpeed: Float = 1.0f,
    val muted: Boolean = false,
    val speakerOn: Boolean = true,
    val elapsedSeconds: Long = 0L,
    val micLevel: Float = 0f,
    val agentLevel: Float = 0f,
    val lines: List<HubVoiceTranscriptLine> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val activeAskQuestion: HubVoiceAskQuestionProgressState? = null,
    val hasMicPermission: Boolean = true,
    val activeThreadId: String? = null,
    val activeThreadTitle: String = "",
    val rttMs: Long? = null,
) {
    val isLive: Boolean
        get() = phase == HubVoiceCallPhase.CONNECTING ||
            phase == HubVoiceCallPhase.LISTENING ||
            phase == HubVoiceCallPhase.SPEAKING ||
            phase == HubVoiceCallPhase.RETRYING
}

val DEFAULT_HUB_VOICE_PRESETS: List<HubVoicePresetDto> = listOf(
    HubVoicePresetDto("Fola", "清亮沉稳", listOf(30, 46, 108), listOf(104, 142, 228), listOf(206, 222, 250)),
    HubVoicePresetDto("Arlo", "温暖醇厚", listOf(92, 60, 28), listOf(228, 180, 104), listOf(248, 228, 188)),
    HubVoicePresetDto("Cleo", "轻快灵动", listOf(80, 36, 78), listOf(200, 126, 192), listOf(240, 208, 236)),
    HubVoicePresetDto("Finn", "明朗自然", listOf(28, 72, 68), listOf(104, 176, 162), listOf(200, 236, 226)),
    HubVoicePresetDto("Gero", "干练低沉", listOf(94, 48, 46), listOf(226, 146, 128), listOf(248, 212, 200)),
    HubVoicePresetDto("Lora", "柔和知性", listOf(26, 68, 94), listOf(114, 182, 220), listOf(208, 236, 248)),
    HubVoicePresetDto("Neno", "松弛温和", listOf(42, 64, 38), listOf(140, 178, 116), listOf(216, 234, 200)),
    HubVoicePresetDto("Olin", "理性通透", listOf(58, 48, 104), listOf(158, 142, 226), listOf(224, 218, 250)),
    HubVoicePresetDto("Tari", "从容明晰", listOf(76, 72, 28), listOf(196, 190, 96), listOf(238, 236, 196)),
)

// ── Pure Helper Functions (Unit Tested) ──

internal fun buildHubVoiceWsUrl(
    baseUrl: String,
    threadId: String,
    voiceName: String,
    sampleRate: Int = 16000,
    playbackSpeed: Float = 1.0f,
): String {
    val wsBase = baseUrl.trimEnd('/')
        .replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "wss://")
        .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "ws://")
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    return "$wsBase/api/hub/voice/ws?threadId=${enc(threadId)}&voice=${enc(voiceName)}&sampleRate=$sampleRate&playbackSpeed=$playbackSpeed"
}

internal fun computePcm16RmsLevel(bytes: ByteArray, length: Int = bytes.size): Float {
    val safeLen = min(length, bytes.size) and 0x7FFFFFFE
    if (safeLen < 2) return 0f
    var sumSq = 0.0
    var count = 0
    var i = 0
    while (i < safeLen) {
        val lo = bytes[i].toInt() and 0xFF
        val hi = bytes[i + 1].toInt()
        val sample = (hi shl 8) or lo
        val norm = sample / 32768.0
        sumSq += norm * norm
        count++
        i += 2
    }
    if (count == 0) return 0f
    val rms = sqrt(sumSq / count).toFloat()
    return (rms * 3.8f).coerceIn(0f, 1f)
}

internal fun buildLinearFadeOutPcm16(lastSample: Short, sampleCount: Int = 360): ByteArray {
    if (sampleCount <= 0) return ByteArray(0)
    val out = ByteArray(sampleCount * 2)
    val start = lastSample.toFloat()
    for (i in 0 until sampleCount) {
        val factor = 1f - (i.toFloat() / sampleCount.toFloat())
        val s = (start * factor).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        out[i * 2] = (s and 0xFF).toByte()
        out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
    }
    return out
}

internal fun shouldEmitVoiceLevel(
    previous: Float,
    next: Float,
    elapsedMs: Long,
    minIntervalMs: Long = 33L,
    minDelta: Float = 0.035f,
): Boolean {
    if (next == 0f && previous > 0f) return true
    if (elapsedMs < minIntervalMs) return false
    return abs(next - previous) >= minDelta
}

internal fun smoothVoiceEnergy(previous: Float, raw: Float): Float {
    val clamped = raw.coerceIn(0f, 1f)
    // Fast attack, gentler release for natural orb motion without jitter
    val alpha = if (clamped >= previous) 0.55f else 0.25f
    return (previous + (clamped - previous) * alpha).coerceIn(0f, 1f)
}

internal fun selectPreferredCommunicationDeviceType(
    availableTypes: List<Int>,
    speakerOn: Boolean,
    bleHeadsetType: Int = 26, // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31+)
    btScoType: Int = 7,       // AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    wiredHeadsetType: Int = 3,// AudioDeviceInfo.TYPE_WIRED_HEADSET
    wiredHeadphonesType: Int = 4, // AudioDeviceInfo.TYPE_WIRED_HEADPHONES
    usbHeadsetType: Int = 22, // AudioDeviceInfo.TYPE_USB_HEADSET
    speakerType: Int = 2,     // AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    earpieceType: Int = 1,    // AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
): Int? {
    if (speakerOn) {
        return availableTypes.firstOrNull { it == speakerType }
    }
    val preferredOrder = listOf(
        bleHeadsetType,
        btScoType,
        usbHeadsetType,
        wiredHeadsetType,
        wiredHeadphonesType,
        earpieceType,
    )
    return preferredOrder.firstOrNull { it in availableTypes }
}

internal fun shouldSendMutedKeepalive(skippedFrames: Int, intervalFrames: Int = 10): Boolean {
    return intervalFrames > 0 && skippedFrames > 0 && skippedFrames % intervalFrames == 0
}

internal fun shouldAutoReconnectVoiceCall(
    userStopped: Boolean,
    closeCode: Int?,
    attempt: Int,
    maxAttempts: Int = 3,
): Boolean {
    if (userStopped) return false
    if (attempt >= maxAttempts) return false
    // Clean user/server hangup or auth/bad-request errors should not auto-reconnect
    if (closeCode == 1000 || closeCode == 1001 || closeCode == 4400 || closeCode == 4401 || closeCode == 4403) {
        return false
    }
    return true
}

internal fun voiceReconnectBackoffMs(attemptIndex: Int): Long {
    val safe = attemptIndex.coerceIn(0, 4)
    return 1000L shl safe
}

internal fun shouldReleaseJitterPrebuffer(
    queuedFrames: Int,
    alreadyPrimed: Boolean,
    minFrames: Int = 3,
): Boolean {
    return alreadyPrimed || queuedFrames >= minFrames
}

internal fun computeRttMs(sentAtMs: Long, receivedAtMs: Long): Long? {
    if (sentAtMs <= 0L || receivedAtMs < sentAtMs) return null
    val rtt = receivedAtMs - sentAtMs
    return if (rtt in 0L..60_000L) rtt else null
}

/**
 * Pure audio focus transition rule:
 * - On focus loss, auto-mute only if not already muted by user (remembering `autoMutedByFocus = true`).
 * - On focus gain, unmute only if we were the ones who auto-muted it.
 */
internal fun resolveMuteForAudioFocus(
    currentMuted: Boolean,
    autoMutedByFocus: Boolean,
    focusChange: Int,
): Pair<Boolean, Boolean> {
    return when (focusChange) {
        AudioManager.AUDIOFOCUS_LOSS,
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
            if (!currentMuted) true to true else currentMuted to autoMutedByFocus
        }
        AudioManager.AUDIOFOCUS_GAIN -> {
            if (autoMutedByFocus) false to false else currentMuted to false
        }
        else -> currentMuted to autoMutedByFocus
    }
}

internal fun upsertVoiceTranscriptLine(
    existing: List<HubVoiceTranscriptLine>,
    speaker: String,
    seq: Int,
    text: String,
    interim: Boolean = false,
): List<HubVoiceTranscriptLine> {
    val clean = text.trim()
    if (clean.isEmpty()) return existing
    val id = "$speaker:$seq"
    val idx = existing.indexOfLast { it.id == id }
    return if (idx >= 0) {
        existing.toMutableList().apply {
            this[idx] = this[idx].copy(text = clean, interim = interim)
        }
    } else {
        (existing + HubVoiceTranscriptLine(id = id, speaker = speaker, seq = seq, text = clean, interim = interim))
            .takeLast(80)
    }
}

/**
 * Full-duplex Voice Call controller for Antigravity Hub (`/api/hub/voice/ws`).
 * - Captures 16kHz mono PCM16 via `VOICE_COMMUNICATION` + hardware `AcousticEchoCanceler` + `NoiseSuppressor`
 * - Plays 24kHz mono PCM16 via low-latency `AudioTrack` with 15ms fade-out ramp on `clear_audio` barge-in
 * - Streams raw PCM binary frames + JSON control events over OkHttp WebSocket
 */
class HubVoiceCallController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    baseClient: OkHttpClient? = null,
) {
    private val _state = MutableStateFlow(HubVoiceCallUiState())
    val state: StateFlow<HubVoiceCallUiState> = _state.asStateFlow()

    private val ownsWsClient = baseClient == null
    private val wsClient: OkHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val running = AtomicBoolean(false)
    private val userStopped = AtomicBoolean(true)
    private val mutedFlag = AtomicBoolean(false)
    private val autoMutedByFocus = AtomicBoolean(false)
    private val playbackPrimed = AtomicBoolean(false)
    private val timerStarted = AtomicBoolean(false)
    private val activeWs = AtomicReference<WebSocket?>(null)
    private val playbackQueue = LinkedBlockingQueue<ByteArray>(96)
    private val playbackLock = Any()
    private val playbackEpoch = AtomicInteger(0)
    private val syntheticSeqCounter = AtomicInteger(0)
    private val reconnectAttempt = AtomicInteger(0)
    @Volatile private var lastPlayedSample: Short = 0
    @Volatile private var lastAgentAudioAtMs: Long = 0L
    @Volatile private var lastMicEmitAtMs: Long = 0L
    @Volatile private var lastAgentEmitAtMs: Long = 0L
    @Volatile private var lastAppPingAtMs: Long = 0L
    @Volatile private var smoothedMicLevel: Float = 0f
    @Volatile private var smoothedAgentLevel: Float = 0f
    @Volatile private var audioTrackRef: AudioTrack? = null
    @Volatile private var audioRecordRef: AudioRecord? = null
    @Volatile private var aecRef: AcousticEchoCanceler? = null
    @Volatile private var nsRef: NoiseSuppressor? = null
    @Volatile private var agcRef: AutomaticGainControl? = null
    @Volatile private var focusRequest: AudioFocusRequest? = null
    @Volatile private var deviceCallback: AudioDeviceCallback? = null

    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private var timerJob: Job? = null
    private var reconnectJob: Job? = null

    private var activeCreds: ConnectionCredentials? = null
    private var activeThreadId: String? = null
    private var activeThreadTitle: String = ""
    private var activeHasMicPermission: Boolean = true

    private val maxReconnectAttempts = 3
    private val silentKeepaliveFrame = ByteArray(640)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (!running.get()) return@OnAudioFocusChangeListener
        val (nextMuted, nextAuto) = resolveMuteForAudioFocus(
            currentMuted = mutedFlag.get(),
            autoMutedByFocus = autoMutedByFocus.get(),
            focusChange = change,
        )
        if (nextMuted != mutedFlag.get() || nextAuto != autoMutedByFocus.get()) {
            mutedFlag.set(nextMuted)
            autoMutedByFocus.set(nextAuto)
            _state.update {
                it.copy(
                    muted = nextMuted,
                    micLevel = if (nextMuted) 0f else it.micLevel,
                    statusMessage = when {
                        nextAuto && nextMuted -> "其他应用占用音频，已自动静音"
                        !nextMuted && !nextAuto -> "已恢复通话"
                        else -> it.statusMessage
                    },
                )
            }
            syncForegroundNotification()
        }
    }

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    private fun syncForegroundNotification() {
        val st = _state.value
        if (running.get() && st.isLive) {
            VoiceCallForegroundService.startOrUpdate(
                context = appContext,
                voiceName = st.voiceName,
                threadTitle = activeThreadTitle.ifBlank { "实时语音通话" },
                muted = st.muted,
            )
        } else {
            VoiceCallForegroundService.stop(appContext)
        }
    }

    fun onNetworkChanged() {
        if (userStopped.get()) return
        val creds = activeCreds ?: return
        val tid = activeThreadId ?: return
        if (_state.value.phase == HubVoiceCallPhase.RETRYING || !running.get()) {
            reconnectJob?.cancel()
            reconnectJob = null
            startCall(
                creds = creds,
                threadId = tid,
                threadTitle = activeThreadTitle,
                hasMicPermission = activeHasMicPermission,
                keepTranscript = true,
                resetElapsed = false,
                isReconnect = true,
            )
        } else {
            sendControlJson(
                buildJsonObject {
                    put("type", JsonPrimitive("ping"))
                    put("ts", JsonPrimitive(System.currentTimeMillis()))
                },
            )
        }
    }

    fun selectVoice(name: String) {
        val prev = _state.value
        if (prev.voiceName == name) return
        _state.update { it.copy(voiceName = name) }
        // If already in a live call, reconnect seamlessly while preserving the transcript
        val creds = activeCreds
        val tid = activeThreadId
        if (prev.isLive && creds != null && tid != null) {
            val perm = prev.hasMicPermission
            startCall(
                creds = creds,
                threadId = tid,
                threadTitle = activeThreadTitle,
                hasMicPermission = perm,
                keepTranscript = true,
                resetElapsed = false,
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 2.0f)
        _state.update { it.copy(playbackSpeed = clamped) }
        sendControlJson(
            buildJsonObject {
                put("type", JsonPrimitive("settings_update"))
                put("playbackSpeed", JsonPrimitive(clamped.toDouble()))
            },
        )
    }

    fun toggleMute() {
        val next = !mutedFlag.get()
        mutedFlag.set(next)
        autoMutedByFocus.set(false)
        _state.update { it.copy(muted = next, micLevel = if (next) 0f else it.micLevel) }
        syncForegroundNotification()
    }

    fun toggleSpeaker() {
        val next = !_state.value.speakerOn
        _state.update { it.copy(speakerOn = next) }
        if (running.get()) {
            applyAudioRouting(speakerOn = next)
        }
    }

    fun sendTextTranscript(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        sendControlJson(
            buildJsonObject {
                put("type", JsonPrimitive("user_transcript"))
                put("text", JsonPrimitive(clean))
                put("isFinal", JsonPrimitive(true))
            },
        )
        val syntheticSeq = syntheticSeqCounter.decrementAndGet()
        _state.update { st ->
            st.copy(lines = upsertVoiceTranscriptLine(st.lines, "user", syntheticSeq, clean, interim = false))
        }
    }

    fun sendAskQuestionProgress(stepIndex: Int, answers: List<HubVoiceAskQuestionAnswerState>) {
        sendControlJson(
            buildJsonObject {
                put("type", JsonPrimitive("ask_question_progress"))
                put("cascadeStepIndex", JsonPrimitive(stepIndex))
                put(
                    "answers",
                    buildJsonArray {
                        answers.forEach { a ->
                            add(
                                buildJsonObject {
                                    put(
                                        "selectedOptionIds",
                                        buildJsonArray { a.selectedOptionIds.forEach { add(JsonPrimitive(it)) } },
                                    )
                                    put("writeInResponse", JsonPrimitive(a.writeInResponse))
                                    put("skipped", JsonPrimitive(a.skipped))
                                },
                            )
                        }
                    },
                )
            },
        )
    }

    fun startCall(
        creds: ConnectionCredentials,
        threadId: String,
        hasMicPermission: Boolean,
        threadTitle: String = "",
        keepTranscript: Boolean = false,
        resetElapsed: Boolean = true,
        isReconnect: Boolean = false,
    ) {
        reconnectJob?.cancel()
        reconnectJob = null
        teardownAudioAndWs(clearPhase = false, keepTranscript = keepTranscript)
        activeCreds = creds
        activeThreadId = threadId
        if (threadTitle.isNotBlank()) activeThreadTitle = threadTitle
        activeHasMicPermission = hasMicPermission
        userStopped.set(false)
        running.set(true)
        playbackPrimed.set(false)
        if (!isReconnect) {
            reconnectAttempt.set(0)
            autoMutedByFocus.set(false)
        }
        timerStarted.set(false)
        if (!isReconnect) {
            mutedFlag.set(!hasMicPermission)
        }
        lastAgentAudioAtMs = 0L
        lastMicEmitAtMs = 0L
        lastAgentEmitAtMs = 0L
        lastAppPingAtMs = monotonicNowMs()
        smoothedMicLevel = 0f
        smoothedAgentLevel = 0f
        playbackEpoch.incrementAndGet()

        val current = _state.value
        _state.update {
            it.copy(
                phase = if (isReconnect) HubVoiceCallPhase.RETRYING else HubVoiceCallPhase.CONNECTING,
                muted = if (isReconnect) it.muted else !hasMicPermission,
                hasMicPermission = hasMicPermission,
                activeThreadId = threadId,
                activeThreadTitle = activeThreadTitle,
                elapsedSeconds = if (resetElapsed) 0L else it.elapsedSeconds,
                rttMs = if (isReconnect) it.rttMs else null,
                micLevel = 0f,
                agentLevel = 0f,
                statusMessage = if (isReconnect) {
                    "网络波动，正在自动重连 (${reconnectAttempt.get()}/$maxReconnectAttempts)…"
                } else {
                    "正在连接 Hub 语音通道…"
                },
                errorMessage = null,
                activeAskQuestion = if (isReconnect) it.activeAskQuestion else null,
                lines = if (keepTranscript) it.lines else emptyList(),
            )
        }

        syncForegroundNotification()
        acquireAudioFocusAndRouting(speakerOn = current.speakerOn)
        startPlaybackPipeline()

        val wsUrl = buildHubVoiceWsUrl(
            baseUrl = creds.baseUrl,
            threadId = threadId,
            voiceName = current.voiceName,
            sampleRate = 16000,
            playbackSpeed = current.playbackSpeed,
        )
        val req = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer ${creds.accessToken}")
            .build()

        lateinit var wsRef: WebSocket
        wsRef = wsClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!running.get() || activeWs.get() !== webSocket) {
                        webSocket.close(1000, "Stale")
                        return
                    }
                    if (hasMicPermission) {
                        startMicCapturePipeline()
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (!running.get() || activeWs.get() !== webSocket) return
                    val pcm = bytes.toByteArray()
                    if (pcm.isEmpty()) return
                    val nowMs = monotonicNowMs()
                    lastAgentAudioAtMs = nowMs
                    val rawLevel = computePcm16RmsLevel(pcm)
                    val prevSmooth = smoothedAgentLevel
                    val nextSmooth = smoothVoiceEnergy(prevSmooth, rawLevel)
                    smoothedAgentLevel = nextSmooth
                    val curPhase = _state.value.phase
                    val shouldFlipSpeaking =
                        curPhase == HubVoiceCallPhase.CONNECTING || curPhase == HubVoiceCallPhase.LISTENING
                    if (shouldFlipSpeaking || shouldEmitVoiceLevel(prevSmooth, nextSmooth, nowMs - lastAgentEmitAtMs)) {
                        lastAgentEmitAtMs = nowMs
                        _state.update { st ->
                            st.copy(
                                phase = if (st.phase == HubVoiceCallPhase.CONNECTING || st.phase == HubVoiceCallPhase.LISTENING || st.phase == HubVoiceCallPhase.SPEAKING) {
                                    HubVoiceCallPhase.SPEAKING
                                } else {
                                    st.phase
                                },
                                agentLevel = nextSmooth,
                            )
                        }
                    }
                    if (!playbackQueue.offer(pcm)) {
                        playbackQueue.poll()
                        playbackQueue.offer(pcm)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (!running.get() || activeWs.get() !== webSocket) return
                    handleServerJson(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!running.get() || activeWs.get() !== webSocket) return
                    val statusCode = response?.code
                    val closeLikeCode = when (statusCode) {
                        401 -> 4401
                        403 -> 4403
                        else -> null
                    }
                    handleDisconnect(
                        reason = t.message ?: "语音连接中断",
                        closeCode = closeLikeCode,
                    )
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!running.get() || activeWs.get() !== webSocket) return
                    if (code == 1000 || code == 1001) {
                        _state.update { st ->
                            st.copy(
                                phase = if (st.phase == HubVoiceCallPhase.ERROR) HubVoiceCallPhase.ERROR else HubVoiceCallPhase.ENDED,
                                statusMessage = reason.ifBlank { "通话已结束" },
                                micLevel = 0f,
                                agentLevel = 0f,
                            )
                        }
                        teardownAudioAndWs(clearPhase = false)
                    } else {
                        handleDisconnect(
                            reason = reason.ifBlank { "语音连接异常断开 (code=$code)" },
                            closeCode = code,
                        )
                    }
                }
            },
        )
        activeWs.set(wsRef)
    }

    private fun handleDisconnect(reason: String, closeCode: Int?) {
        val creds = activeCreds
        val tid = activeThreadId
        val attempt = reconnectAttempt.get()
        if (
            creds != null &&
            tid != null &&
            shouldAutoReconnectVoiceCall(
                userStopped = userStopped.get(),
                closeCode = closeCode,
                attempt = attempt,
                maxAttempts = maxReconnectAttempts,
            )
        ) {
            val nextAttempt = reconnectAttempt.incrementAndGet()
            val delayMs = voiceReconnectBackoffMs(nextAttempt - 1)
            teardownAudioAndWs(clearPhase = false)
            _state.update {
                it.copy(
                    phase = HubVoiceCallPhase.RETRYING,
                    statusMessage = "连接波动，${delayMs / 1000}s 后自动重连 ($nextAttempt/$maxReconnectAttempts)…",
                    micLevel = 0f,
                    agentLevel = 0f,
                )
            }
            reconnectJob?.cancel()
            reconnectJob = scope.launch(Dispatchers.Default) {
                delay(delayMs)
                if (!userStopped.get()) {
                    startCall(
                        creds = creds,
                        threadId = tid,
                        threadTitle = activeThreadTitle,
                        hasMicPermission = activeHasMicPermission,
                        keepTranscript = true,
                        resetElapsed = false,
                        isReconnect = true,
                    )
                }
            }
            return
        }

        _state.update {
            it.copy(
                phase = HubVoiceCallPhase.ERROR,
                errorMessage = reason,
                statusMessage = reason,
                micLevel = 0f,
                agentLevel = 0f,
            )
        }
        teardownAudioAndWs(clearPhase = false)
    }

    fun stopCall(keepTranscript: Boolean = true) {
        userStopped.set(true)
        reconnectAttempt.set(0)
        reconnectJob?.cancel()
        reconnectJob = null
        teardownAudioAndWs(clearPhase = true, keepTranscript = keepTranscript)
    }

    fun dispose() {
        stopCall(keepTranscript = false)
        if (ownsWsClient) {
            wsClient.dispatcher.executorService.shutdown()
        }
    }

    private fun teardownAudioAndWs(clearPhase: Boolean, keepTranscript: Boolean = true) {
        running.set(false)
        timerStarted.set(false)
        timerJob?.cancel()
        timerJob = null
        lastAgentAudioAtMs = 0L
        smoothedMicLevel = 0f
        smoothedAgentLevel = 0f
        playbackEpoch.incrementAndGet()

        activeWs.getAndSet(null)?.let { ws ->
            runCatching { ws.close(1000, "Hangup") }
        }

        // Stop mic capture thread before releasing native AudioRecord
        val recThread = recordThread
        recordThread = null
        val rec = audioRecordRef
        audioRecordRef = null
        runCatching { rec?.stop() }
        recThread?.interrupt()
        if (recThread != null && recThread !== Thread.currentThread()) {
            runCatching { recThread.join(180L) }
        }
        runCatching { aecRef?.release() }
        runCatching { nsRef?.release() }
        runCatching { agcRef?.release() }
        runCatching { rec?.release() }
        aecRef = null
        nsRef = null
        agcRef = null

        // Stop playback thread before releasing native AudioTrack
        playbackQueue.clear()
        val pThread = playThread
        playThread = null
        pThread?.interrupt()
        synchronized(playbackLock) {
            runCatching { audioTrackRef?.pause() }
            runCatching { audioTrackRef?.flush() }
            runCatching { audioTrackRef?.stop() }
        }
        if (pThread != null && pThread !== Thread.currentThread()) {
            runCatching { pThread.join(180L) }
        }
        synchronized(playbackLock) {
            runCatching { audioTrackRef?.release() }
            audioTrackRef = null
        }

        releaseAudioFocusAndRouting()
        if (clearPhase || userStopped.get()) {
            VoiceCallForegroundService.stop(appContext)
        }

        if (clearPhase) {
            _state.update { st ->
                st.copy(
                    phase = HubVoiceCallPhase.IDLE,
                    micLevel = 0f,
                    agentLevel = 0f,
                    rttMs = null,
                    statusMessage = null,
                    errorMessage = null,
                    activeAskQuestion = null,
                    lines = if (keepTranscript) st.lines else emptyList(),
                )
            }
        }
    }

    private fun handleServerJson(raw: String) {
        val obj: JsonObject = runCatching {
            KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        }.getOrNull() ?: return
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return

        when (type) {
            "bridge_connecting" -> {
                _state.update { it.copy(phase = HubVoiceCallPhase.CONNECTING, statusMessage = "正在接入 Hub 语音…") }
            }
            "bridge_open" -> {
                reconnectAttempt.set(0)
                startElapsedTimerIfNeeded()
                _state.update { it.copy(phase = HubVoiceCallPhase.LISTENING, statusMessage = "已连接，请直接开口说话") }
                sendControlJson(
                    buildJsonObject {
                        put("type", JsonPrimitive("ping"))
                        put("ts", JsonPrimitive(System.currentTimeMillis()))
                    },
                )
            }
            "pong" -> {
                val sentTs = obj["ts"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val rtt = computeRttMs(sentTs, System.currentTimeMillis())
                if (rtt != null) {
                    _state.update { it.copy(rttMs = rtt) }
                }
            }
            "bridge_closed" -> {
                val abnormal = obj["abnormal"]?.jsonPrimitive?.booleanOrNull == true
                val code = obj["code"]?.jsonPrimitive?.intOrNull
                val reason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (abnormal) {
                    handleDisconnect(
                        reason = reason.ifBlank { "Hub 语音连接异常断开" },
                        closeCode = code,
                    )
                }
            }
            "status" -> {
                val stName = obj["state"]?.jsonPrimitive?.contentOrNull ?: ""
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val reason = obj["failureReason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (stName == "listening") {
                    reconnectAttempt.set(0)
                    startElapsedTimerIfNeeded()
                }
                val nextPhase = when (stName) {
                    "starting" -> HubVoiceCallPhase.CONNECTING
                    "listening" -> HubVoiceCallPhase.LISTENING
                    "retrying" -> HubVoiceCallPhase.RETRYING
                    "stopping" -> HubVoiceCallPhase.ENDED
                    "failed" -> HubVoiceCallPhase.ERROR
                    else -> _state.value.phase
                }
                val label = when (stName) {
                    "starting" -> "正在建立语音会话…"
                    "listening" -> "正在聆听…"
                    "retrying" -> msg.ifBlank { "网络波动，正在重连…" }
                    "failed" -> msg.ifBlank { "语音通话失败 ($reason)" }
                    else -> msg.ifBlank { _state.value.statusMessage }
                }
                _state.update {
                    it.copy(
                        phase = nextPhase,
                        statusMessage = label,
                        errorMessage = if (nextPhase == HubVoiceCallPhase.ERROR) label else it.errorMessage,
                    )
                }
            }
            "user_speech" -> {
                val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val seq = obj["seq"]?.jsonPrimitive?.intOrNull ?: 0
                val interim = obj["interim"]?.jsonPrimitive?.booleanOrNull ?: false
                _state.update { st ->
                    st.copy(lines = upsertVoiceTranscriptLine(st.lines, "user", seq, text, interim = interim))
                }
            }
            "voice_transcript" -> {
                val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val seq = obj["seq"]?.jsonPrimitive?.intOrNull ?: 0
                _state.update { st ->
                    st.copy(lines = upsertVoiceTranscriptLine(st.lines, "agent", seq, text, interim = false))
                }
            }
            "clear_audio" -> {
                // Instant barge-in with smooth 15ms fade-out ramp (zero audio click)
                bargeInClearAudio()
                _state.update { st ->
                    st.copy(
                        phase = if (st.phase == HubVoiceCallPhase.SPEAKING) HubVoiceCallPhase.LISTENING else st.phase,
                        agentLevel = 0f,
                        statusMessage = "已打断，正在聆听…",
                    )
                }
            }
            "ask_question_progress" -> {
                val stepIndex = obj["cascadeStepIndex"]?.jsonPrimitive?.intOrNull ?: 0
                val rawAnswers = obj["answers"] as? JsonArray
                val answers = rawAnswers?.mapNotNull { el ->
                    val ao = el as? JsonObject ?: return@mapNotNull null
                    val opts = (ao["selectedOptionIds"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                    val writeIn = ao["writeInResponse"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val skipped = ao["skipped"]?.jsonPrimitive?.booleanOrNull ?: false
                    HubVoiceAskQuestionAnswerState(opts, writeIn, skipped)
                } ?: emptyList()
                _state.update {
                    it.copy(activeAskQuestion = HubVoiceAskQuestionProgressState(stepIndex, answers))
                }
            }
            "error" -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "语音通道错误"
                _state.update {
                    it.copy(
                        phase = HubVoiceCallPhase.ERROR,
                        errorMessage = msg,
                        statusMessage = msg,
                    )
                }
            }
        }
    }

    private fun bargeInClearAudio() {
        playbackEpoch.incrementAndGet()
        playbackPrimed.set(false)
        playbackQueue.clear()
        lastAgentAudioAtMs = 0L
        smoothedAgentLevel = 0f
        synchronized(playbackLock) {
            val track = audioTrackRef ?: return
            runCatching {
                val ramp = buildLinearFadeOutPcm16(lastPlayedSample, 360)
                if (ramp.isNotEmpty() && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.write(ramp, 0, ramp.size, AudioTrack.WRITE_NON_BLOCKING)
                }
                track.pause()
                track.flush()
                track.play()
            }
            lastPlayedSample = 0
        }
    }

    private fun sendControlJson(obj: JsonObject) {
        activeWs.get()?.send(obj.toString())
    }

    private fun startElapsedTimerIfNeeded() {
        if (!timerStarted.compareAndSet(false, true)) return
        timerJob?.cancel()
        timerJob = scope.launch(Dispatchers.Default) {
            var lastTickAtMs = monotonicNowMs()
            while (isActive && running.get()) {
                delay(120L)
                if (!running.get()) break
                val nowMs = monotonicNowMs()
                // Single lightweight monitor replaces per-packet speakingDecay coroutines
                val lastAudio = lastAgentAudioAtMs
                if (lastAudio > 0L && nowMs - lastAudio >= 420L) {
                    lastAgentAudioAtMs = 0L
                    smoothedAgentLevel = 0f
                    _state.update { st ->
                        st.copy(
                            phase = if (st.phase == HubVoiceCallPhase.SPEAKING) HubVoiceCallPhase.LISTENING else st.phase,
                            agentLevel = 0f,
                        )
                    }
                }
                if (nowMs - lastAppPingAtMs >= 20_000L) {
                    lastAppPingAtMs = nowMs
                    sendControlJson(
                        buildJsonObject {
                            put("type", JsonPrimitive("ping"))
                            put("ts", JsonPrimitive(System.currentTimeMillis()))
                        },
                    )
                }
                if (nowMs - lastTickAtMs >= 1000L) {
                    lastTickAtMs += 1000L
                    _state.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1L) }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapturePipeline() {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3200)
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.getOrNull() ?: return

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            return
        }
        audioRecordRef = record

        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                aecRef = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                nsRef = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
            }
            if (AutomaticGainControl.isAvailable()) {
                agcRef = AutomaticGainControl.create(record.audioSessionId)?.apply { enabled = true }
            }
        }

        record.startRecording()
        recordThread = Thread({
            // 20ms @ 16kHz mono 16-bit PCM = 640 bytes
            val frame = ByteArray(640)
            var mutedSkippedFrames = 0
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val read = runCatching { record.read(frame, 0, frame.size) }.getOrDefault(-1)
                if (read <= 0) continue
                if (mutedFlag.get()) {
                    if (smoothedMicLevel > 0f) {
                        smoothedMicLevel = 0f
                        lastMicEmitAtMs = monotonicNowMs()
                        _state.update { if (it.micLevel > 0f) it.copy(micLevel = 0f) else it }
                    }
                    // Send sparse silent PCM frames while muted to prevent upstream VOICE_STALLED idle timeouts
                    mutedSkippedFrames += 1
                    if (shouldSendMutedKeepalive(mutedSkippedFrames)) {
                        activeWs.get()?.send(silentKeepaliveFrame.toByteString(0, silentKeepaliveFrame.size))
                    }
                    continue
                }
                mutedSkippedFrames = 0
                val nowMs = monotonicNowMs()
                val rawLevel = computePcm16RmsLevel(frame, read)
                val prevSmooth = smoothedMicLevel
                val nextSmooth = smoothVoiceEnergy(prevSmooth, rawLevel)
                smoothedMicLevel = nextSmooth
                if (shouldEmitVoiceLevel(prevSmooth, nextSmooth, nowMs - lastMicEmitAtMs)) {
                    lastMicEmitAtMs = nowMs
                    _state.update { it.copy(micLevel = nextSmooth) }
                }
                activeWs.get()?.send(frame.toByteString(0, read))
            }
        }, "HubVoiceMicCapture").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    private fun startPlaybackPipeline() {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4800)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrNull() ?: return

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        audioTrackRef = track
        track.play()

        playThread = Thread({
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val epochBeforePoll = playbackEpoch.get()
                if (!playbackPrimed.get()) {
                    // Lightweight ~60ms jitter prebuffer reduces choppiness over cellular / Tailscale
                    if (!shouldReleaseJitterPrebuffer(playbackQueue.size, false, minFrames = 3)) {
                        try {
                            Thread.sleep(15L)
                        } catch (_: InterruptedException) {
                            break
                        }
                        if (playbackQueue.isEmpty()) continue
                        if (!shouldReleaseJitterPrebuffer(playbackQueue.size, false, minFrames = 3)) {
                            // Avoid delaying single short prompts beyond ~60ms
                            val waitedMs = monotonicNowMs() - lastAgentAudioAtMs
                            if (lastAgentAudioAtMs == 0L || waitedMs < 60L) continue
                        }
                    }
                    playbackPrimed.set(true)
                }
                val chunk = try {
                    playbackQueue.poll(120, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: run {
                    playbackPrimed.set(false)
                    continue
                }
                if (epochBeforePoll != playbackEpoch.get()) continue
                synchronized(playbackLock) {
                    if (!running.get() || epochBeforePoll != playbackEpoch.get()) return@synchronized
                    val activeTrack = audioTrackRef ?: return@synchronized
                    if (chunk.size >= 2) {
                        val lastLo = chunk[chunk.size - 2].toInt() and 0xFF
                        val lastHi = chunk[chunk.size - 1].toInt()
                        lastPlayedSample = ((lastHi shl 8) or lastLo).toShort()
                    }
                    runCatching {
                        activeTrack.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                    }
                }
            }
        }, "HubVoicePlayback").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    private fun acquireAudioFocusAndRouting(speakerOn: Boolean) {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(audioFocusListener, mainHandler)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            registerDeviceHotplugCallback(am)
            applyAudioRouting(speakerOn)
        }
    }

    private fun registerDeviceHotplugCallback(am: AudioManager) {
        if (deviceCallback != null) return
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                if (running.get()) {
                    applyAudioRouting(_state.value.speakerOn)
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                if (running.get()) {
                    applyAudioRouting(_state.value.speakerOn)
                }
            }
        }
        runCatching {
            am.registerAudioDeviceCallback(cb, mainHandler)
            deviceCallback = cb
        }
    }

    @Suppress("DEPRECATION")
    private fun applyAudioRouting(speakerOn: Boolean) {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            deviceCallback?.let { am.unregisterAudioDeviceCallback(it) }
            deviceCallback = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = am.availableCommunicationDevices
                val chosenType = selectPreferredCommunicationDeviceType(
                    availableTypes = devices.map { it.type },
                    speakerOn = speakerOn,
                )
                val device = chosenType?.let { target -> devices.firstOrNull { it.type == target } }
                if (device != null) {
                    am.setCommunicationDevice(device)
                } else if (!speakerOn) {
                    am.clearCommunicationDevice()
                }
            } else {
                am.isSpeakerphoneOn = speakerOn
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun releaseAudioFocusAndRouting() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            deviceCallback?.let { am.unregisterAudioDeviceCallback(it) }
            deviceCallback = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                am.isSpeakerphoneOn = false
            }
            am.mode = AudioManager.MODE_NORMAL
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        }
    }
}
