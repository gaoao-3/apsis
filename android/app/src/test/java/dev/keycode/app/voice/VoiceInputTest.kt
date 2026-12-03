package dev.keycode.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoiceInputTest {

    @Test
    fun wavEncoderProducesValid16kMonoRiffHeader() {
        val pcm = ByteArray(3200) { (it % 127).toByte() } // 0.1s at 16kHz 16-bit mono
        val wav = WavEncoder.encodePcm16ToWav(pcm)

        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("fmt ", String(wav, 12, 4))
        assertEquals("data", String(wav, 36, 4))

        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + pcm.size, buf.getInt(4)) // ChunkSize
        assertEquals(16, buf.getInt(16)) // Subchunk1Size
        assertEquals(1.toShort(), buf.getShort(20)) // AudioFormat = PCM
        assertEquals(1.toShort(), buf.getShort(22)) // NumChannels = 1
        assertEquals(16_000, buf.getInt(24)) // SampleRate
        assertEquals(32_000, buf.getInt(28)) // ByteRate
        assertEquals(2.toShort(), buf.getShort(32)) // BlockAlign
        assertEquals(16.toShort(), buf.getShort(34)) // BitsPerSample
        assertEquals(pcm.size, buf.getInt(40)) // DataSize
        assertEquals(pcm[0], wav[44])
        assertEquals(pcm.last(), wav.last())
    }

    @Test
    fun amplitudeCalculationHandlesSilenceAndSpeechMonotonically() {
        val silence = ShortArray(512) { 0 }
        val soft = ShortArray(512) { if (it % 2 == 0) 600 else -600 }
        val loud = ShortArray(512) { if (it % 2 == 0) 14_000 else -14_000 }

        val aSilence = WavEncoder.computeNormalizedAmplitude(silence, silence.size)
        val aSoft = WavEncoder.computeNormalizedAmplitude(soft, soft.size)
        val aLoud = WavEncoder.computeNormalizedAmplitude(loud, loud.size)

        assertEquals(0f, aSilence, 0.001f)
        assertTrue(aSoft > 0.1f && aSoft < aLoud)
        assertTrue(aLoud <= 1f && aLoud > 0.7f)

        assertEquals(0f, WavEncoder.normalizeSpeechRecognizerRms(-5f), 0.001f)
        assertEquals(1f, WavEncoder.normalizeSpeechRecognizerRms(12f), 0.001f)
    }

    @Test
    fun silenceDetectorRejectsEmptyAndLowNoiseAcceptsSpeech() {
        assertTrue(WavEncoder.isMostlySilent(ByteArray(100))) // too short
        assertTrue(WavEncoder.isMostlySilent(ByteArray(6400) { 0 })) // pure silence

        val speech = ByteArray(6400)
        // Put a 2000-amplitude sample at byte 100..101 (little-endian)
        speech[100] = (2000 and 0xFF).toByte()
        speech[101] = ((2000 ushr 8) and 0xFF).toByte()
        assertFalse(WavEncoder.isMostlySilent(speech))
    }

    @Test
    fun voiceTextMergerHandlesCjkEnglishAndPunctuationCleanly() {
        assertEquals("帮我重构一下", VoiceTextMerger.merge("帮我", "重构一下"))
        assertEquals("fix the build", VoiceTextMerger.merge("fix", "the build"))
        assertEquals("帮我改 ChatScreen", VoiceTextMerger.merge("帮我改", "ChatScreen"))
        assertEquals("你好，世界", VoiceTextMerger.merge("你好，", "世界"))
        assertEquals("hello", VoiceTextMerger.merge("", "  hello  "))
        assertEquals("hello", VoiceTextMerger.merge("hello", "   "))
        assertEquals(
            "检查一下 git status 然后提交",
            VoiceTextMerger.joinSegments(listOf("检查一下", "git status"), "然后提交"),
        )
    }

    @Test
    fun whisperParserExtractsTextErrorsAndFiltersShortHallucinations() {
        assertEquals(
            "帮我修复 ChatScreen 里的语音波形。",
            WhisperApiClient.parseTranscriptResponse("""{"text":" 帮我修复 ChatScreen 里的语音波形。 "}""", 4200L),
        )
        assertEquals(
            "plain text response",
            WhisperApiClient.parseTranscriptResponse("plain text response", 3000L),
        )
        // Short silent clip hallucination filtered
        assertEquals("", WhisperApiClient.parseTranscriptResponse("""{"text":"Thank you."}""", 800L))
        // Longer clip keeps legitimate "Thank you."
        assertEquals("Thank you.", WhisperApiClient.parseTranscriptResponse("""{"text":"Thank you."}""", 4000L))

        assertEquals(
            "Invalid API key",
            WhisperApiClient.extractErrorMessage("""{"error":{"message":"Invalid API key","type":"auth"}}"""),
        )
    }

    @Test
    fun whisperPresetDetectionMatchesKnownAndCustomEndpoints() {
        assertEquals(VoiceWhisperPreset.GROQ, VoiceWhisperPreset.detect("https://api.groq.com/openai/v1/audio/transcriptions"))
        assertEquals(VoiceWhisperPreset.SILICONFLOW, VoiceWhisperPreset.detect("https://api.siliconflow.cn/v1/audio/transcriptions"))
        assertEquals(VoiceWhisperPreset.OPENAI, VoiceWhisperPreset.detect("https://api.openai.com/v1/audio/transcriptions"))
        assertEquals(VoiceWhisperPreset.CUSTOM, VoiceWhisperPreset.detect("http://100.64.0.2:8000/v1/audio/transcriptions"))
    }

    @Test
    fun offlineSherpaHelpersNormalizePcmAndCleanMetaTags() {
        // 0, +16384 (+0.5f), -32768 (-1.0f)
        val pcm = byteArrayOf(
            0x00, 0x00,
            0x00, 0x40,
            0x00, 0x80.toByte(),
        )
        val samples = OfflineSherpaRecognizer.pcm16LeToFloatSamples(pcm)
        assertEquals(3, samples.size)
        assertEquals(0f, samples[0], 0.001f)
        assertEquals(0.5f, samples[1], 0.001f)
        assertEquals(-1.0f, samples[2], 0.001f)

        assertEquals(
            "帮我把 ChatScreen 里的语音模块测试一下。",
            OfflineSherpaRecognizer.cleanOfflineOutput("<|zh|><|NEUTRAL|><|Speech|> 帮我把 ChatScreen 里的语音模块测试一下。 "),
        )
    }

    @Test
    fun offlineCatalogBuildsMirrorAndOfficialUrls() {
        val senseVoice = OfflineVoiceModelManager.findSpec("sensevoice-small-int8")
        assertEquals(OfflineModelKind.SENSE_VOICE, senseVoice.kind)
        assertEquals(2, senseVoice.files.size)
        assertEquals(
            "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09/resolve/main/model.int8.onnx",
            senseVoice.fileUrl(senseVoice.files[1], VoiceDownloadMirror.HF_MIRROR),
        )
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09/resolve/main/tokens.txt",
            senseVoice.fileUrl(senseVoice.files[0], VoiceDownloadMirror.HUGGINGFACE),
        )
    }
}
