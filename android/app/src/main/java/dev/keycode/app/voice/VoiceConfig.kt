package dev.keycode.app.voice

import dev.keycode.app.data.AppPreferences

enum class VoiceEngineMode(val id: String, val label: String, val shortLabel: String) {
    LOCAL_MODEL("local", "本地离线模型（可下载）", "离线模型"),
    SYSTEM("system", "系统语音（端侧优先）", "端侧语音"),
    WHISPER_API("whisper", "Whisper 兼容 API", "Whisper");

    companion object {
        fun fromId(id: String?): VoiceEngineMode =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class VoiceWhisperPreset(
    val id: String,
    val label: String,
    val shortBadge: String,
    val endpoint: String,
    val defaultModel: String,
    val hint: String,
) {
    GROQ(
        id = "groq",
        label = "Groq",
        shortBadge = "Groq",
        endpoint = "https://api.groq.com/openai/v1/audio/transcriptions",
        defaultModel = "whisper-large-v3-turbo",
        hint = "极速毫秒级响应 · Whisper v3 Turbo",
    ),
    SILICONFLOW(
        id = "siliconflow",
        label = "硅基流动",
        shortBadge = "SenseVoice",
        endpoint = "https://api.siliconflow.cn/v1/audio/transcriptions",
        defaultModel = "FunAudioLLM/SenseVoiceSmall",
        hint = "国内直连 · 中英混排极快且准",
    ),
    OPENAI(
        id = "openai",
        label = "OpenAI",
        shortBadge = "OpenAI",
        endpoint = "https://api.openai.com/v1/audio/transcriptions",
        defaultModel = "gpt-4o-mini-transcribe",
        hint = "官方转写 · 高精度标点与专业词",
    ),
    CUSTOM(
        id = "custom",
        label = "自托管 / 自定义",
        shortBadge = "自定义",
        endpoint = "http://127.0.0.1:8000/v1/audio/transcriptions",
        defaultModel = "whisper-1",
        hint = "支持 faster-whisper / whisper.cpp / Tailscale 内网服务",
    );

    companion object {
        fun detect(endpoint: String): VoiceWhisperPreset {
            val lower = endpoint.trim().lowercase()
            return when {
                lower.contains("api.groq.com") -> GROQ
                lower.contains("siliconflow.cn") -> SILICONFLOW
                lower.contains("api.openai.com") -> OPENAI
                else -> CUSTOM
            }
        }
    }
}

enum class VoiceLanguageOption(
    val code: String,
    val label: String,
    val shortLabel: String,
    val whisperIso: String?,
) {
    ZH_CN("zh-CN", "中文（普通话）", "中文", "zh"),
    EN_US("en-US", "English", "EN", "en"),
    JA_JP("ja-JP", "日本語", "日本語", "ja"),
    AUTO("auto", "自动识别", "自动", null);

    companion object {
        fun fromCode(code: String?): VoiceLanguageOption =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ZH_CN
    }
}

data class VoiceConfig(
    val engine: VoiceEngineMode = VoiceEngineMode.SYSTEM,
    val localModelId: String = OfflineVoiceModelManager.DEFAULT_MODEL_ID,
    val downloadMirror: VoiceDownloadMirror = VoiceDownloadMirror.HF_MIRROR,
    val language: VoiceLanguageOption = VoiceLanguageOption.ZH_CN,
    val continuous: Boolean = true,
    val autoSend: Boolean = false,
    val whisperEndpoint: String = VoiceWhisperPreset.GROQ.endpoint,
    val whisperApiKey: String = "",
    val whisperModel: String = VoiceWhisperPreset.GROQ.defaultModel,
    val whisperPrompt: String = "中英文编程对话：Git, Worktree, Kotlin, Compose, TypeScript, API, Daemon, Bug, PR",
) {
    val isWhisperReady: Boolean
        get() = whisperEndpoint.isNotBlank() && whisperModel.isNotBlank()

    fun activeBadge(onDeviceSystem: Boolean): String = when (engine) {
        VoiceEngineMode.LOCAL_MODEL -> {
            val spec = OfflineVoiceModelManager.findSpec(localModelId)
            "${spec.shortBadge} · 离线"
        }
        VoiceEngineMode.SYSTEM -> if (onDeviceSystem) "端侧 · ${language.shortLabel}" else "系统 · ${language.shortLabel}"
        VoiceEngineMode.WHISPER_API -> {
            val preset = VoiceWhisperPreset.detect(whisperEndpoint)
            "${preset.shortBadge} · ${language.shortLabel}"
        }
    }
}

fun AppPreferences.toVoiceConfig(): VoiceConfig = VoiceConfig(
    engine = VoiceEngineMode.fromId(voiceEngine),
    localModelId = voiceLocalModelId,
    downloadMirror = VoiceDownloadMirror.fromId(voiceDownloadMirror),
    language = VoiceLanguageOption.fromCode(voiceLanguage),
    continuous = voiceContinuous,
    autoSend = voiceAutoSend,
    whisperEndpoint = voiceWhisperEndpoint,
    whisperApiKey = voiceWhisperApiKey,
    whisperModel = voiceWhisperModel,
    whisperPrompt = voiceWhisperPrompt,
)

/**
 * 智能拼接多段语音结果与现有草稿：
 * - CJK 之间不额外插空格
 * - 英文/数字单词衔接自动补单空格，避免粘连
 */
object VoiceTextMerger {
    fun merge(existing: String, spoken: String): String {
        val cleanSpoken = spoken.trim()
        if (cleanSpoken.isEmpty()) return existing
        val cleanExisting = existing.trimEnd()
        if (cleanExisting.isEmpty()) return cleanSpoken

        val lastChar = cleanExisting.last()
        val firstChar = cleanSpoken.first()
        val needSpace = when {
            lastChar.isWhitespace() || firstChar.isWhitespace() -> false
            isCjk(lastChar) && isCjk(firstChar) -> false
            isClosingOrOpeningPunct(lastChar) || isClosingPunct(firstChar) -> false
            else -> true
        }
        return if (needSpace) "$cleanExisting $cleanSpoken" else "$cleanExisting$cleanSpoken"
    }

    fun joinSegments(segments: List<String>, partial: String = ""): String {
        var acc = ""
        for (seg in segments) {
            acc = merge(acc, seg)
        }
        if (partial.isNotBlank()) {
            acc = merge(acc, partial)
        }
        return acc
    }

    private fun isCjk(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0x3040..0x30FF ||
            code in 0xAC00..0xD7AF
    }

    private fun isClosingPunct(c: Char): Boolean =
        c in ",.!?;:，。！？；：、)]】」》"

    private fun isClosingOrOpeningPunct(c: Char): Boolean =
        c in "([【「《，。！？；：、"
}
