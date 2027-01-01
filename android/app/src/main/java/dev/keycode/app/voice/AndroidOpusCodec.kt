package dev.keycode.app.voice

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure Kotlin RFC 7845 / PCM16 helpers (fully JVM unit-testable without Android framework mocks).
 */

/**
 * Builds the 19-byte RFC 7845 `OpusHead` identification header required as `csd-0` by Android's
 * `MediaCodec` `audio/opus` decoder (`C2SoftOpusDec`).
 */
internal fun buildOpusHeadCsd(
    channels: Int = 1,
    preSkipSamples: Int = 0,
    inputSampleRate: Int = 24_000,
    outputGainQ8: Int = 0,
): ByteArray {
    val buf = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
    buf.put('O'.code.toByte())
    buf.put('p'.code.toByte())
    buf.put('u'.code.toByte())
    buf.put('s'.code.toByte())
    buf.put('H'.code.toByte())
    buf.put('e'.code.toByte())
    buf.put('a'.code.toByte())
    buf.put('d'.code.toByte())
    buf.put(1.toByte()) // RFC 7845 version
    buf.put(channels.coerceIn(1, 2).toByte())
    buf.putShort(preSkipSamples.coerceIn(0, 65535).toShort())
    buf.putInt(inputSampleRate.coerceAtLeast(8_000))
    buf.putShort(outputGainQ8.toShort())
    buf.put(0.toByte()) // Channel mapping family 0 (mono/stereo)
    return buf.array()
}

internal fun buildLongLeBytes(value: Long): ByteArray {
    return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array()
}

/**
 * Guards against forwarding an `OpusHead` codec-config header over WebSocket as an audio frame
 * (AOSP `C2SoftOpusEnc` emits `OpusHead` on its initial output buffer).
 */
internal fun isOpusHeadPacket(
    data: ByteArray,
    offset: Int = 0,
    length: Int = data.size - offset,
): Boolean {
    if (offset < 0 || length < 8 || offset + length > data.size) return false
    return data[offset] == 'O'.code.toByte() &&
        data[offset + 1] == 'p'.code.toByte() &&
        data[offset + 2] == 'u'.code.toByte() &&
        data[offset + 3] == 's'.code.toByte() &&
        data[offset + 4] == 'H'.code.toByte() &&
        data[offset + 5] == 'e'.code.toByte() &&
        data[offset + 6] == 'a'.code.toByte() &&
        data[offset + 7] == 'd'.code.toByte()
}

/**
 * Resamples mono 16-bit little-endian PCM from [fromRate] to [toRate].
 *
 * Android's AOSP `C2SoftOpusDec` decodes Opus streams at 48 kHz internally regardless of the
 * source rate; when [fromRate] == 48_000 and [toRate] == 24_000, this applies a clean 3-tap
 * `[0.25, 0.5, 0.25]` anti-aliased 2:1 low-pass decimation to match our 24 kHz `AudioTrack`.
 */
internal fun resamplePcm16Mono(
    input: ByteArray,
    fromRate: Int,
    toRate: Int,
    length: Int = input.size,
): ByteArray {
    val safeLen = min(length, input.size) and 0x7FFFFFFE
    if (safeLen < 2) return ByteArray(0)
    if (fromRate <= 0 || toRate <= 0 || fromRate == toRate) {
        return if (safeLen == input.size) input else input.copyOf(safeLen)
    }

    val inSamples = safeLen / 2
    fun readSample(idx: Int): Int {
        val clamped = idx.coerceIn(0, inSamples - 1)
        val byteIdx = clamped * 2
        val lo = input[byteIdx].toInt() and 0xFF
        val hi = input[byteIdx + 1].toInt()
        return (hi shl 8) or lo
    }

    // Fast path: 48 kHz -> 24 kHz exact 2:1 decimation with 3-tap [0.25, 0.5, 0.25] low-pass filter
    if (fromRate == 48_000 && toRate == 24_000) {
        val outSamples = inSamples / 2
        val out = ByteArray(outSamples * 2)
        for (i in 0 until outSamples) {
            val center = i * 2
            val sPrev = readSample(center - 1)
            val sCurr = readSample(center)
            val sNext = readSample(center + 1)
            val filtered = ((sPrev + (sCurr shl 1) + sNext + 2) shr 2)
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (filtered and 0xFF).toByte()
            out[i * 2 + 1] = ((filtered shr 8) and 0xFF).toByte()
        }
        return out
    }

    // General linear resampler for any other OEM decoder output rate
    val outSamples = ((inSamples.toLong() * toRate.toLong()) / fromRate.toLong()).toInt().coerceAtLeast(1)
    val out = ByteArray(outSamples * 2)
    val step = fromRate.toDouble() / toRate.toDouble()
    for (i in 0 until outSamples) {
        val pos = i * step
        val idx = pos.toInt()
        val frac = pos - idx
        val s0 = readSample(idx)
        val s1 = readSample(idx + 1)
        val interp = (s0 + (s1 - s0) * frac).toInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        out[i * 2] = (interp and 0xFF).toByte()
        out[i * 2 + 1] = ((interp shr 8) and 0xFF).toByte()
    }
    return out
}

internal object AndroidOpusSupport {
    @Volatile
    private var cachedAvailable: Boolean? = null

    /**
     * Returns true when this device provides both an Opus encoder (Android 10+ / API 29+)
     * and an Opus decoder via Android `MediaCodec`.
     */
    fun isAvailable(): Boolean {
        cachedAvailable?.let { return it }
        val result = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            false
        } else {
            runCatching {
                val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                var hasEnc = false
                var hasDec = false
                for (info in infos) {
                    val types = info.supportedTypes
                    if (types.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, ignoreCase = true) }) {
                        if (info.isEncoder) hasEnc = true else hasDec = true
                    }
                    if (hasEnc && hasDec) break
                }
                hasEnc && hasDec
            }.getOrDefault(false)
        }
        cachedAvailable = result
        return result
    }
}

/**
 * Low-latency synchronous wrapper around Android 10+ `MediaCodec` `audio/opus` encoder.
 * Encodes 16 kHz mono 16-bit LE PCM frames (20 ms = 640 bytes) into raw RFC 6716 Opus packets
 * directly compatible with Daemon's Rust `rusty-opus` decoder.
 */
internal class AndroidOpusEncoder private constructor(
    private val codec: MediaCodec,
    private val sampleRate: Int,
) {
    private val lock = Any()
    private val bufferInfo = MediaCodec.BufferInfo()
    private var totalSamplesFed: Long = 0L
    @Volatile
    private var released = false

    fun encodePcm16(pcm: ByteArray, length: Int = pcm.size): List<ByteArray> = synchronized(lock) {
        if (released) return emptyList()
        val safeLen = min(length, pcm.size) and 0x7FFFFFFE
        if (safeLen < 2) return emptyList()

        val packets = ArrayList<ByteArray>(2)
        val inIdx = codec.dequeueInputBuffer(8_000L)
        if (inIdx >= 0) {
            val inBuf = codec.getInputBuffer(inIdx)
            if (inBuf != null) {
                inBuf.clear()
                val toCopy = min(safeLen, inBuf.remaining()) and 0x7FFFFFFE
                inBuf.put(pcm, 0, toCopy)
                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                totalSamplesFed += (toCopy / 2).toLong()
                codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
            } else {
                codec.queueInputBuffer(inIdx, 0, 0, 0L, 0)
            }
        }

        // Drain all ready Opus packets (brief 4ms wait on first dequeue for synchronous 20ms latency)
        var timeoutUs = 4_000L
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            timeoutUs = 0L
            when {
                outIdx >= 0 -> {
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val size = bufferInfo.size
                    if (!isConfig && size > 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + size)
                            val pkt = ByteArray(size)
                            outBuf.get(pkt)
                            if (!isOpusHeadPacket(pkt)) {
                                packets.add(pkt)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    // Continue draining output packets
                }
                else -> break
            }
        }
        return packets
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    companion object {
        fun create(
            sampleRate: Int = 16_000,
            bitrateBps: Int = 20_000,
        ): AndroidOpusEncoder? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            var codec: MediaCodec? = null
            return runCatching {
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_OPUS,
                    sampleRate,
                    1,
                ).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps.coerceIn(8_000, 64_000))
                    setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
                    setInteger(MediaFormat.KEY_COMPLEXITY, 5)
                }
                codec!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec!!.start()
                AndroidOpusEncoder(codec!!, sampleRate)
            }.onFailure {
                runCatching { codec?.release() }
            }.getOrNull()
        }
    }
}

/**
 * Low-latency synchronous wrapper around Android's `MediaCodec` `audio/opus` decoder.
 * Decodes incoming 20 ms raw RFC 6716 Opus packets from Daemon's Rust `rusty-opus` encoder
 * and outputs 24 kHz mono 16-bit LE PCM ready for `AudioTrack`.
 */
internal class AndroidOpusDecoder private constructor(
    private val codec: MediaCodec,
    private val targetSampleRate: Int,
    initialOutputRate: Int,
) {
    private val lock = Any()
    private val bufferInfo = MediaCodec.BufferInfo()
    private var outputSampleRate: Int = initialOutputRate
    private var frameCounter: Long = 0L
    @Volatile
    private var released = false

    fun decodeOpusPacket(packet: ByteArray): ByteArray? = synchronized(lock) {
        if (released || packet.isEmpty()) return null

        val inIdx = codec.dequeueInputBuffer(8_000L)
        if (inIdx >= 0) {
            val inBuf = codec.getInputBuffer(inIdx)
            if (inBuf != null) {
                inBuf.clear()
                val toCopy = min(packet.size, inBuf.remaining())
                inBuf.put(packet, 0, toCopy)
                val ptsUs = frameCounter * 20_000L
                frameCounter += 1L
                codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
            } else {
                codec.queueInputBuffer(inIdx, 0, 0, 0L, 0)
            }
        }

        val chunks = ArrayList<ByteArray>(2)
        var totalBytes = 0
        var timeoutUs = 8_000L
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            timeoutUs = 0L
            when {
                outIdx >= 0 -> {
                    val size = bufferInfo.size
                    if (size > 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + size)
                            val raw = ByteArray(size)
                            outBuf.get(raw)
                            chunks.add(raw)
                            totalBytes += size
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    runCatching {
                        val fmt = codec.outputFormat
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outputSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                    }
                    timeoutUs = 6_000L
                }
                else -> break
            }
        }

        if (totalBytes < 2) return null
        val combined = if (chunks.size == 1) {
            chunks[0]
        } else {
            ByteArray(totalBytes).also { dst ->
                var off = 0
                for (c in chunks) {
                    System.arraycopy(c, 0, dst, off, c.size)
                    off += c.size
                }
            }
        }
        return resamplePcm16Mono(combined, outputSampleRate, targetSampleRate)
    }

    fun reset() {
        synchronized(lock) {
            if (released) return
            frameCounter = 0L
            runCatching { codec.flush() }
        }
    }

    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    companion object {
        private const val OPUS_INTERNAL_RATE = 48_000
        private const val OPUS_SEEK_PREROLL_NS = 80_000_000L

        fun create(targetSampleRate: Int = 24_000): AndroidOpusDecoder? {
            var codec: MediaCodec? = null
            return runCatching {
                codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
                // RFC 6716 Opus internal timebase is 48 kHz; configuring 48 kHz + OpusHead CSD
                // is universally accepted across all AOSP/OEM MediaCodec implementations.
                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_OPUS,
                    OPUS_INTERNAL_RATE,
                    1,
                ).apply {
                    setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    setByteBuffer(
                        "csd-0",
                        ByteBuffer.wrap(
                            buildOpusHeadCsd(
                                channels = 1,
                                preSkipSamples = 0,
                                inputSampleRate = targetSampleRate,
                            ),
                        ),
                    )
                    setByteBuffer("csd-1", ByteBuffer.wrap(buildLongLeBytes(0L)))
                    setByteBuffer("csd-2", ByteBuffer.wrap(buildLongLeBytes(OPUS_SEEK_PREROLL_NS)))
                }
                codec!!.configure(format, null, null, 0)
                codec!!.start()
                val detectedRate = runCatching {
                    val outFmt = codec!!.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else {
                        OPUS_INTERNAL_RATE
                    }
                }.getOrDefault(OPUS_INTERNAL_RATE)
                AndroidOpusDecoder(codec!!, targetSampleRate, detectedRate)
            }.onFailure {
                runCatching { codec?.release() }
            }.getOrNull()
        }
    }
}
