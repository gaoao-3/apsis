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
}
