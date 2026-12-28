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
}
