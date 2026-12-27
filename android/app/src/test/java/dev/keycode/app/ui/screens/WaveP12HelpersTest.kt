package dev.keycode.app.ui.screens

import dev.keycode.app.data.normalizeThreadBookmarksMap
import dev.keycode.app.data.toggleBookmarkIdList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP12HelpersTest {
    @Test
    fun formatPrLineNoteTarget_handlesAddedDeletedAndWholeFile() {
        assertEquals("src/Main.kt:L42", formatPrLineNoteTarget("src/Main.kt", 42, DiffLineKind.ADD))
        assertEquals("src/Main.kt:旧L18", formatPrLineNoteTarget("src/Main.kt", 18, DiffLineKind.DEL))
        assertEquals("src/Main.kt:L7", formatPrLineNoteTarget("src/Main.kt", 7, DiffLineKind.CONTEXT))
        assertEquals("src/Main.kt", formatPrLineNoteTarget("src/Main.kt", null, DiffLineKind.HUNK))

        assertTrue(doesPrNoteBelongToFile("src/Main.kt", "src/Main.kt"))
        assertTrue(doesPrNoteBelongToFile("src/Main.kt:L42", "src/Main.kt"))
        assertFalse(doesPrNoteBelongToFile("src/Main.kt.bak:L1", "src/Main.kt"))
        assertEquals("L42", extractPrNoteLineTag("src/Main.kt:L42", "src/Main.kt"))
        assertEquals("旧L18", extractPrNoteLineTag("src/Main.kt:旧L18", "src/Main.kt"))
        assertNull(extractPrNoteLineTag("src/Main.kt", "src/Main.kt"))
    }

    @Test
    fun extractTerminalErrorExcerpt_stripsAnsiAndFocusesErrorCluster() {
        val noise = (1..40).joinToString("\n") { "building step $it ..." }
        val errBlock = "\u001B[31mTypeError: Cannot read properties of undefined\u001B[0m\n    at run (/app/src/index.ts:88:12)\nnpm ERR! code 1"
        val raw = "$noise\n$errBlock\n"

        val excerpt = extractTerminalErrorExcerpt(raw, maxLines = 10, maxChars = 800)
        assertFalse(excerpt.contains("\u001B["))
        assertTrue(excerpt.contains("TypeError: Cannot read properties of undefined"))
        assertTrue(excerpt.contains("at run (/app/src/index.ts:88:12)"))
        assertFalse(excerpt.contains("building step 1 ..."))

        val prompt = buildTerminalAgentHandoffPrompt(raw, exitCode = 1)
        assertTrue(prompt.contains("退出码 1"))
        assertTrue(prompt.contains("TypeError"))
    }

    @Test
    fun extractTerminalErrorExcerpt_fallsBackToCleanTailWhenNoError() {
        val clean = (1..20).joinToString("\n") { "ok line $it" }
        val excerpt = extractTerminalErrorExcerpt(clean, maxLines = 5, maxChars = 500)
        assertEquals("ok line 16\nok line 17\nok line 18\nok line 19\nok line 20", excerpt)

        val prompt = buildTerminalAgentHandoffPrompt(clean, exitCode = 0)
        assertTrue(prompt.contains("最新输出"))
        assertFalse(prompt.contains("退出码"))
    }

    @Test
    fun bookmarkListToggleAndNormalization_deduplicateAndCap() {
        var ids = emptyList<String>()
        ids = toggleBookmarkIdList(ids, "m1")
        ids = toggleBookmarkIdList(ids, "m2")
        assertEquals(listOf("m1", "m2"), ids)
        ids = toggleBookmarkIdList(ids, "m1")
        assertEquals(listOf("m2"), ids)

        val capped = (1..40).fold(emptyList<String>()) { acc, i ->
            toggleBookmarkIdList(acc, "m$i", maxPerThread = 5)
        }
        assertEquals(listOf("m36", "m37", "m38", "m39", "m40"), capped)

        val normalized = normalizeThreadBookmarksMap(
            mapOf(
                " " to listOf("x"),
                "t1" to listOf("m1", "m1", " ", "m2"),
                "t2" to listOf("m3"),
                "t3" to listOf("m4"),
            ),
            maxThreads = 2,
            maxPerThread = 10,
        )
        assertEquals(listOf("t2", "t3"), normalized.keys.toList())
        assertEquals(listOf("m3"), normalized["t2"])
    }
}
