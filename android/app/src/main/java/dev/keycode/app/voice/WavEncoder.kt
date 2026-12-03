package dev.keycode.app.voice

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 轻量 PCM -> 标准 RIFF WAV 编码器与感知响度计算工具（参考 whisper-to-input / WhisperInput）。
 * 默认输出 16kHz / 16-bit / Mono，30 秒语音仅约 960KB，兼容全部 OpenAI / Groq / SenseVoice / whisper.cpp 接口。
 */
object WavEncoder {
    const val SAMPLE_RATE_HZ = 16_000
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16

    fun encodePcm16ToWav(
        pcmBytes: ByteArray,
        sampleRate: Int = SAMPLE_RATE_HZ,
        channels: Int = CHANNELS,
        bitsPerSample: Int = BITS_PER_SAMPLE,
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcmBytes.size
        val chunkSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        // RIFF header
        out.write(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()))
        writeIntLE(out, chunkSize)
        out.write(byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte()))
        // fmt sub-chunk
        out.write(byteArrayOf('f'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte(), ' '.code.toByte()))
        writeIntLE(out, 16) // PCM sub-chunk size
        writeShortLE(out, 1) // AudioFormat = 1 (PCM)
        writeShortLE(out, channels)
        writeIntLE(out, sampleRate)
        writeIntLE(out, byteRate)
        writeShortLE(out, blockAlign)
        writeShortLE(out, bitsPerSample)
        // data sub-chunk
        out.write(byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte()))
        writeIntLE(out, dataSize)
        out.write(pcmBytes)
        return out.toByteArray()
    }

    /** 将 16-bit PCM 短整型数组转换为平滑的 [0f, 1f] 波形幅度（人耳对数响度曲线）。 */
    fun computeNormalizedAmplitude(buffer: ShortArray, readCount: Int): Float {
        if (readCount <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until readCount) {
            val v = buffer[i].toDouble()
            sumSq += v * v
        }
        val rms = sqrt(sumSq / readCount)
        if (rms <= 1.0) return 0f
        val dbfs = 20.0 * log10(rms / 32768.0) // -90..0 dBFS
        // 人声对话通常落在 -50dBFS 到 -8dBFS 之间
        val linear = ((dbfs + 50.0) / 42.0).coerceIn(0.0, 1.0)
        return linear.pow(0.85).toFloat()
    }

    /** 将 Android SpeechRecognizer.onRmsChanged (约 -2..10 dB) 归一化到 [0f, 1f]。 */
    fun normalizeSpeechRecognizerRms(rmsdB: Float): Float {
        val linear = ((rmsdB + 2f) / 11.5f).coerceIn(0f, 1f)
        return linear.toDouble().pow(0.85).toFloat()
    }

    /** 检测 PCM 是否几乎全为静音（防止向 Whisper 发送静音触发幻觉文本）。 */
    fun isMostlySilent(pcmBytes: ByteArray, peakThreshold: Int = 420): Boolean {
        if (pcmBytes.size < 3200) return true // < 0.1s at 16kHz 16-bit
        var peak = 0
        var i = 0
        while (i + 1 < pcmBytes.size) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val absSample = abs(sample)
            if (absSample > peak) peak = absSample
            if (peak >= peakThreshold) return false
            i += 2
        }
        return peak < peakThreshold
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    private fun writeShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
