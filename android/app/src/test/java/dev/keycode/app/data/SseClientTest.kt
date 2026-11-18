package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseClientTest {
    @Test
    fun `parses multiline data event id retry and strips utf8 bom`() {
        val parser = SseLineParser()

        assertNull(parser.feedLine("\uFEFF: keepalive"))
        assertNull(parser.feedLine("id: 42"))
        assertNull(parser.feedLine("event: stream.delta"))
        assertNull(parser.feedLine("retry: 2500"))
        assertNull(parser.feedLine("data: {\"line\":1,"))
        assertNull(parser.feedLine("data: \"ok\":true}"))

        val frame = parser.feedLine("")!!
        assertEquals("42", frame.id)
        assertEquals("stream.delta", frame.event)
        assertEquals("{\"line\":1,\n\"ok\":true}", frame.data)
        assertEquals(2500L, frame.retryMs)
        assertEquals("42", parser.lastEventId)
    }

    @Test
    fun `defaults event name to message and ignores empty data or null id`() {
        val parser = SseLineParser(initialLastEventId = "9")

        assertNull(parser.feedLine("id: bad\u0000id"))
        assertEquals("9", parser.lastEventId)

        // Event without data should not emit a frame on blank line.
        assertNull(parser.feedLine("event: ping"))
        assertNull(parser.feedLine(""))

        // Plain data without event line defaults to "message".
        assertNull(parser.feedLine("data:hello"))
        val frame = parser.feedLine("")!!
        assertEquals("9", frame.id)
        assertEquals("message", frame.event)
        assertEquals("hello", frame.data)
        assertNull(frame.retryMs)
    }
}
