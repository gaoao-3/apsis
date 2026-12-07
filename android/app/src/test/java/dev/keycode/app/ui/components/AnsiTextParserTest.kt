package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiTextParserTest {

    @Test
    fun parsesBasicSgrColorsBoldUnderlineAndReset() {
        val raw = "\u001B[1;32mPASS\u001B[0m \u001B[4;31mFAIL\u001B[0m plain"
        val out = parseAnsiToAnnotatedString(raw, dark = true)
        assertEquals("PASS FAIL plain", out.text)
        assertEquals(2, out.spanStyles.size)

        val passSpan = out.spanStyles[0]
        assertEquals(0, passSpan.start)
        assertEquals(4, passSpan.end)
        assertEquals(FontWeight.Bold, passSpan.item.fontWeight)
        assertTrue(passSpan.item.color != Color.Unspecified)

        val failSpan = out.spanStyles[1]
        assertEquals(5, failSpan.start)
        assertEquals(9, failSpan.end)
        assertEquals(TextDecoration.Underline, failSpan.item.textDecoration)
    }

    @Test
    fun parses256ColorAndTrueColorRgb() {
        val raw = "\u001B[38;5;214mamber\u001B[0m \u001B[38;2;245;180;0myellow\u001B[0m"
        val out = parseAnsiToAnnotatedString(raw, dark = true)
        assertEquals("amber yellow", out.text)
        assertEquals(2, out.spanStyles.size)
        assertEquals(Color(245, 180, 0), out.spanStyles[1].item.color)
    }

    @Test
    fun stripsOscAndNonSgrCsiSequencesCleanly() {
        val raw = "\u001B]0;WindowTitle\u0007\u001B[2K\u001B[36mhello\u001B[0m"
        assertEquals("hello", stripAnsiCodes(raw))
        val out = parseAnsiToAnnotatedString(raw, dark = true)
        assertEquals("hello", out.text)
        assertEquals(1, out.spanStyles.size)
    }

    @Test
    fun normalizesPtyCarriageReturnRedrawsAndPreservesSgrColors() {
        val raw = "Loading 10%\rLoading 50%\r\u001B[32mDone 100%\u001B[0m\r\n\u001B[?2004h\u001B]0;bash\u0007prompt> \rprompt> ls\r\nab\bc"
        val lines = normalizePtyLines(raw)
        assertEquals(3, lines.size)
        assertEquals("\u001B[32mDone 100%\u001B[0m", lines[0])
        assertEquals("prompt> ls", lines[1])
        assertEquals("ac", lines[2])
    }
}
