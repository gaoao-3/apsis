package dev.keycode.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HubVoiceCallHelpersTest {

    @Test
    fun `buildHubVoiceWsUrl maps http and https to ws and wss with query params`() {
        val url = buildHubVoiceWsUrl(
            baseUrl = "https://host.local:3888/",
            threadId = "t-123",
            voiceName = "Cleo",
            sampleRate = 16000,
            playbackSpeed = 1.25f,
        )
        assertEquals(
            "wss://host.local:3888/api/hub/voice/ws?threadId=t-123&voice=Cleo&sampleRate=16000&playbackSpeed=1.25",
            url,
        )
    }

    @Test
    fun `computePcm16RmsLevel returns 0 for silence and positive for signal`() {
        assertEquals(0f, computePcm16RmsLevel(ByteArray(64)), 0.0001f)
        // Little-endian PCM16 full-ish sine/square samples (10000 = 0x2710)
        val signal = ByteArray(20)
        for (i in 0 until 10) {
            signal[i * 2] = 0x10
            signal[i * 2 + 1] = 0x27
        }
        val level = computePcm16RmsLevel(signal)
        assertTrue("Expected positive RMS level, got $level", level > 0.5f && level <= 1f)
    }

    @Test
    fun `buildLinearFadeOutPcm16 ramps smoothly to zero`() {
        val ramp = buildLinearFadeOutPcm16(lastSample = 10000, sampleCount = 100)
        assertEquals(200, ramp.size)
        val first = ((ramp[1].toInt() shl 8) or (ramp[0].toInt() and 0xFF)).toShort()
        val last = ((ramp[199].toInt() shl 8) or (ramp[198].toInt() and 0xFF)).toShort()
        assertEquals(10000.toShort(), first)
        assertTrue("Expected final sample near 0, got $last", kotlin.math.abs(last.toInt()) < 200)
    }

    @Test
    fun `upsertVoiceTranscriptLine updates interim user speech in place by seq`() {
        val s1 = upsertVoiceTranscriptLine(emptyList(), "user", 1, "帮我看看", interim = true)
        assertEquals(1, s1.size)
        assertTrue(s1[0].interim)

        val s2 = upsertVoiceTranscriptLine(s1, "user", 1, "帮我看看单元测试", interim = false)
        assertEquals(1, s2.size)
        assertEquals("帮我看看单元测试", s2[0].text)
        assertTrue(!s2[0].interim)

        val s3 = upsertVoiceTranscriptLine(s2, "agent", 1, "好的，正在查看", interim = false)
        assertEquals(2, s3.size)
        assertEquals("agent", s3[1].speaker)
    }

    @Test
    fun `shouldEmitVoiceLevel throttles tiny jitter while always allowing zero drop`() {
        assertEquals(false, shouldEmitVoiceLevel(previous = 0.4f, next = 0.45f, elapsedMs = 10L))
        assertEquals(false, shouldEmitVoiceLevel(previous = 0.4f, next = 0.41f, elapsedMs = 100L))
        assertEquals(true, shouldEmitVoiceLevel(previous = 0.4f, next = 0.55f, elapsedMs = 40L))
        assertEquals(true, shouldEmitVoiceLevel(previous = 0.2f, next = 0f, elapsedMs = 5L))
    }

    @Test
    fun `smoothVoiceEnergy attacks faster than it releases`() {
        val attacked = smoothVoiceEnergy(previous = 0f, raw = 1f)
        val released = smoothVoiceEnergy(previous = 1f, raw = 0f)
        assertTrue("Expected fast attack, got $attacked", attacked > 0.5f)
        assertTrue("Expected gentler release, got $released", released > 0.7f)
    }

    @Test
    fun `selectPreferredCommunicationDeviceType prefers headsets over earpiece when speaker is off`() {
        // Available: speaker(2), earpiece(1), bluetooth SCO(7), wired headset(3)
        assertEquals(
            7,
            selectPreferredCommunicationDeviceType(listOf(2, 1, 7, 3), speakerOn = false),
        )
        // BLE headset(26) wins over SCO(7)
        assertEquals(
            26,
            selectPreferredCommunicationDeviceType(listOf(2, 1, 7, 26), speakerOn = false),
        )
        // Speaker explicitly on chooses speaker(2)
        assertEquals(
            2,
            selectPreferredCommunicationDeviceType(listOf(2, 1, 7, 26), speakerOn = true),
        )
        // Fallback to earpiece(1) when no headset is connected
        assertEquals(
            1,
            selectPreferredCommunicationDeviceType(listOf(2, 1), speakerOn = false),
        )
    }

    @Test
    fun `shouldSendMutedKeepalive emits sparse silent frame every interval`() {
        assertEquals(false, shouldSendMutedKeepalive(0))
        assertEquals(false, shouldSendMutedKeepalive(5))
        assertEquals(true, shouldSendMutedKeepalive(10))
        assertEquals(true, shouldSendMutedKeepalive(20))
    }

    @Test
    fun `shouldAutoReconnectVoiceCall retries transient drops and stops on fatal or user hangup`() {
        assertEquals(true, shouldAutoReconnectVoiceCall(userStopped = false, closeCode = 1006, attempt = 0))
        assertEquals(true, shouldAutoReconnectVoiceCall(userStopped = false, closeCode = null, attempt = 2))
        assertEquals(false, shouldAutoReconnectVoiceCall(userStopped = false, closeCode = 1006, attempt = 3))
        assertEquals(false, shouldAutoReconnectVoiceCall(userStopped = true, closeCode = 1006, attempt = 0))
        assertEquals(false, shouldAutoReconnectVoiceCall(userStopped = false, closeCode = 1000, attempt = 0))
        assertEquals(false, shouldAutoReconnectVoiceCall(userStopped = false, closeCode = 4401, attempt = 0))
        assertEquals(1000L, voiceReconnectBackoffMs(0))
        assertEquals(2000L, voiceReconnectBackoffMs(1))
        assertEquals(4000L, voiceReconnectBackoffMs(2))
    }

    @Test
    fun `jitter prebuffer, rtt calculation, and audio focus mute rules behave accurately`() {
        assertEquals(false, shouldReleaseJitterPrebuffer(queuedFrames = 1, alreadyPrimed = false))
        assertEquals(true, shouldReleaseJitterPrebuffer(queuedFrames = 3, alreadyPrimed = false))
        assertEquals(true, shouldReleaseJitterPrebuffer(queuedFrames = 1, alreadyPrimed = true))

        assertEquals(42L, computeRttMs(sentAtMs = 1000L, receivedAtMs = 1042L))
        assertEquals(null, computeRttMs(sentAtMs = 0L, receivedAtMs = 100L))
        assertEquals(null, computeRttMs(sentAtMs = 2000L, receivedAtMs = 1000L))

        // Focus loss auto-mutes only if user had not already muted
        assertEquals(true to true, resolveMuteForAudioFocus(false, false, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertEquals(true to false, resolveMuteForAudioFocus(true, false, android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        // Focus gain restores unmute only if auto-muted by focus loss
        assertEquals(false to false, resolveMuteForAudioFocus(true, true, android.media.AudioManager.AUDIOFOCUS_GAIN))
        assertEquals(true to false, resolveMuteForAudioFocus(true, false, android.media.AudioManager.AUDIOFOCUS_GAIN))
    }

    @Test
    fun `network change reconnects only during RETRYING and never redials ENDED or ERROR calls`() {
        assertEquals(true, shouldReconnectOnNetworkChange(userStopped = false, phase = HubVoiceCallPhase.RETRYING, running = false))
        assertEquals(false, shouldReconnectOnNetworkChange(userStopped = true, phase = HubVoiceCallPhase.RETRYING, running = false))
        assertEquals(false, shouldReconnectOnNetworkChange(userStopped = false, phase = HubVoiceCallPhase.ENDED, running = false))
        assertEquals(false, shouldReconnectOnNetworkChange(userStopped = false, phase = HubVoiceCallPhase.ERROR, running = false))
        assertEquals(false, shouldReconnectOnNetworkChange(userStopped = false, phase = HubVoiceCallPhase.IDLE, running = false))
        assertEquals(false, shouldReconnectOnNetworkChange(userStopped = false, phase = HubVoiceCallPhase.LISTENING, running = true))
    }

    @Test
    fun `headset detection, route labels, retryable failure reasons, and Accept-Language header behave accurately`() {
        assertEquals(false, hasExternalCommunicationHeadset(listOf(1, 2)))
        assertEquals(true, hasExternalCommunicationHeadset(listOf(1, 2, 7)))
        assertEquals(true, hasExternalCommunicationHeadset(listOf(2, 26)))
        assertEquals(true, hasExternalCommunicationHeadset(listOf(2, 3)))

        assertEquals("扬声器", resolveAudioRouteLabel(activeDeviceType = 2, speakerOn = true))
        assertEquals("蓝牙耳机", resolveAudioRouteLabel(activeDeviceType = 7, speakerOn = false))
        assertEquals("蓝牙耳机", resolveAudioRouteLabel(activeDeviceType = 26, speakerOn = false))
        assertEquals("有线耳机", resolveAudioRouteLabel(activeDeviceType = 22, speakerOn = false))
        assertEquals("听筒", resolveAudioRouteLabel(activeDeviceType = 1, speakerOn = false))

        assertEquals(true, isRetryableVoiceFailureReason("connection_failed"))
        assertEquals(true, isRetryableVoiceFailureReason("voice_stalled"))
        assertEquals(false, isRetryableVoiceFailureReason("access_denied"))
        assertEquals(false, isRetryableVoiceFailureReason("conversation_gone"))

        assertTrue(buildAcceptLanguageHeader(java.util.Locale.SIMPLIFIED_CHINESE).startsWith("zh-CN"))
        assertTrue(buildAcceptLanguageHeader(java.util.Locale.US).contains("zh-CN"))
    }

    @Test
    fun `buildHubVoiceWsUrl appends codec=opus, opusBitrate, and dsp=1 when enabled`() {
        val opusUrl = buildHubVoiceWsUrl(
            baseUrl = "https://host.local:3888/",
            threadId = "t-456",
            voiceName = "Fola",
            sampleRate = 16000,
            playbackSpeed = 1.0f,
            codec = "opus",
            enableDsp = true,
            opusBitrate = 24_000,
        )
        assertEquals(
            "wss://host.local:3888/api/hub/voice/ws?threadId=t-456&voice=Fola&sampleRate=16000&playbackSpeed=1.0&codec=opus&opusBitrate=24000&dsp=1",
            opusUrl,
        )

        val pcmDspUrl = buildHubVoiceWsUrl(
            baseUrl = "http://10.0.0.2:3888",
            threadId = "t-789",
            voiceName = "Arlo",
            codec = "pcm",
            enableDsp = true,
        )
        assertEquals(
            "ws://10.0.0.2:3888/api/hub/voice/ws?threadId=t-789&voice=Arlo&sampleRate=16000&playbackSpeed=1.0&dsp=1",
            pcmDspUrl,
        )
    }

    @Test
    fun `OpusHead CSD header, header detection, and 48kHz to 24kHz anti-aliased decimation work accurately`() {
        val head = buildOpusHeadCsd(channels = 1, preSkipSamples = 312, inputSampleRate = 24_000)
        assertEquals(19, head.size)
        assertTrue(isOpusHeadPacket(head))
        assertEquals(1.toByte(), head[8]) // version
        assertEquals(1.toByte(), head[9]) // mono
        // 312 = 0x0138 LE
        assertEquals(0x38.toByte(), head[10])
        assertEquals(0x01.toByte(), head[11])
        // 24000 = 0x00005DC0 LE
        assertEquals(0xC0.toByte(), head[12])
        assertEquals(0x5D.toByte(), head[13])
        assertEquals(0x00.toByte(), head[14])
        assertEquals(0x00.toByte(), head[15])
        assertEquals(false, isOpusHeadPacket(byteArrayOf(0x78, 0x01, 0x02, 0x03)))

        val leLong = buildLongLeBytes(80_000_000L)
        assertEquals(8, leLong.size)

        // 48 kHz -> 24 kHz decimation: 960 samples (20ms) -> 480 samples (20ms), preserving DC/tone amplitude
        val pcm48 = ByteArray(960 * 2)
        for (i in 0 until 960) {
            val s = (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / 48_000.0) * 16000.0).toInt()
            pcm48[i * 2] = (s and 0xFF).toByte()
            pcm48[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        val pcm24 = resamplePcm16Mono(pcm48, fromRate = 48_000, toRate = 24_000)
        assertEquals(480 * 2, pcm24.size)
        val lvl48 = computePcm16RmsLevel(pcm48)
        val lvl24 = computePcm16RmsLevel(pcm24)
        assertTrue("Expected decimated level ($lvl24) close to source ($lvl48)", kotlin.math.abs(lvl48 - lvl24) < 0.08f)

        // Identity rate returns original without modifying length
        val same = resamplePcm16Mono(pcm24, fromRate = 24_000, toRate = 24_000)
        assertEquals(pcm24.size, same.size)
    }

    @Test
    fun `parseVoiceBridgeOpenNegotiation and formatVoiceTransportBadge handle opus, pcm, dsp, and legacy daemons`() {
        val opusJson = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("bridge_open"))
            put("codec", kotlinx.serialization.json.JsonPrimitive("opus"))
            put("nativeDsp", kotlinx.serialization.json.JsonPrimitive(true))
            put("opusBitrate", kotlinx.serialization.json.JsonPrimitive(24000))
            put("opusFrameMs", kotlinx.serialization.json.JsonPrimitive(20))
        }
        val n1 = parseVoiceBridgeOpenNegotiation(opusJson)
        assertEquals("opus", n1.codec)
        assertEquals(true, n1.nativeDsp)
        assertEquals(24000, n1.opusBitrate)
        assertEquals("Opus 24k · DSP", formatVoiceTransportBadge(n1.codec, n1.nativeDsp, n1.opusBitrate))

        // Legacy daemon omits codec & nativeDsp -> cleanly negotiates PCM
        val legacyJson = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("bridge_open"))
            put("voice", kotlinx.serialization.json.JsonPrimitive("Fola"))
        }
        val n2 = parseVoiceBridgeOpenNegotiation(legacyJson)
        assertEquals("pcm", n2.codec)
        assertEquals(false, n2.nativeDsp)
        assertEquals("PCM", formatVoiceTransportBadge(n2.codec, n2.nativeDsp))
        assertEquals("PCM · DSP", formatVoiceTransportBadge("pcm", true))
        assertEquals("Opus 16k", formatVoiceTransportBadge("opus", false, 16_000))
    }

    @Test
    fun `bitrate telemetry helpers compute smooth and format uplink downlink kbps`() {
        assertEquals(24.0f, computeVoiceBitrateKbps(3_000L, 1_000L), 0.01f)
        assertEquals(384.0f, computeVoiceBitrateKbps(48_000L, 1_000L), 0.01f)
        assertEquals(0f, computeVoiceBitrateKbps(0L, 1_000L), 0.001f)
        assertEquals(0f, computeVoiceBitrateKbps(1_000L, 0L), 0.001f)

        assertEquals(24.0f, smoothVoiceBitrateKbps(0f, 24.0f), 0.01f)
        assertEquals(27.9f, smoothVoiceBitrateKbps(24.0f, 30.0f), 0.05f)
        assertEquals(0f, smoothVoiceBitrateKbps(24.0f, 0f), 0.001f)

        assertEquals("0", formatVoiceBitrateKbps(0f))
        assertEquals("0", formatVoiceBitrateKbps(0.02f))
        assertEquals("24.2", formatVoiceBitrateKbps(24.16f))
        assertEquals("384", formatVoiceBitrateKbps(384.4f))
    }
}
