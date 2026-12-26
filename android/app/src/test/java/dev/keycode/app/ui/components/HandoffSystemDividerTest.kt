package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffSystemDividerTest {

    @Test
    fun `parses cross-engine context handoff with carried summary`() {
        val notice = parseHandoffSystemNotice(
            "上下文交接：Antigravity Hub · Gemini Helium → Pi · Claude Sonnet 4（已携带历史摘要）",
        )
        assertNotNull(notice)
        assertEquals(HandoffNoticeKind.CONTEXT_HANDOFF, notice!!.kind)
        assertEquals("上下文交接", notice.title)
        assertEquals("Antigravity Hub · Gemini Helium", notice.fromLabel)
        assertEquals("Pi · Claude Sonnet 4", notice.toLabel)
        assertEquals("已携带历史摘要", notice.detailTag)
        assertTrue(notice.carriesSummary)
    }

    @Test
    fun `parses model switch and channel switch notices`() {
        val model = parseHandoffSystemNotice("已切换模型：Gemini Helium → Gemini Neon")
        assertNotNull(model)
        assertEquals(HandoffNoticeKind.MODEL_SWITCH, model!!.kind)
        assertEquals("Gemini Helium", model.fromLabel)
        assertEquals("Gemini Neon", model.toLabel)
        assertNull(model.detailTag)
        assertFalse(model.carriesSummary)

        val channel = parseHandoffSystemNotice("已切换渠道：Pi 默认 → Pi 代理线路")
        assertNotNull(channel)
        assertEquals(HandoffNoticeKind.CHANNEL_SWITCH, channel!!.kind)
        assertEquals("Pi 默认", channel.fromLabel)
        assertEquals("Pi 代理线路", channel.toLabel)
    }

    @Test
    fun `ignores non-handoff system messages and malformed arrows`() {
        assertNull(parseHandoffSystemNotice(null))
        assertNull(parseHandoffSystemNotice(""))
        assertNull(parseHandoffSystemNotice("上下文已压缩（32K → 12K）"))
        assertNull(parseHandoffSystemNotice("已回退对话到此位置"))
        assertNull(parseHandoffSystemNotice("已切换模型：只有单边文案"))
    }

    @Test
    fun `infers provider brand icon from endpoint labels`() {
        assertEquals(ModelProviderBrand.GEMINI, inferHandoffBrand("Antigravity Hub · Gemini Neon"))
        assertEquals(ModelProviderBrand.ANTHROPIC, inferHandoffBrand("Claude Code · Claude Sonnet 4"))
        assertEquals(ModelProviderBrand.OPENAI, inferHandoffBrand("OpenAI Codex · gpt-5"))
        assertEquals(ModelProviderBrand.DEEPSEEK, inferHandoffBrand("Pi · DeepSeek V3"))
        assertEquals(ModelProviderBrand.ANTIGRAVITY, inferHandoffBrand("Antigravity Hub"))
    }
}
