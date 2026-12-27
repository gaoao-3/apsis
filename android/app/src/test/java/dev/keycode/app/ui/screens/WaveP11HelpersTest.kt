package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaveP11HelpersTest {

    @Test
    fun validateWorkspaceRenameTarget_guardsInvalidSameOrSelfSubdirPaths() {
        assertNull(validateWorkspaceRenameTarget("a.md", ""))
        assertNull(validateWorkspaceRenameTarget("a.md", "a.md"))
        assertNull(validateWorkspaceRenameTarget("docs/a.md", "/docs/a.md/"))
        assertNull(validateWorkspaceRenameTarget("a.md", "../outside.md"))
        assertNull(validateWorkspaceRenameTarget("a.md", ".git/config"))
        assertNull(validateWorkspaceRenameTarget("docs", "docs/sub/docs"))

        assertEquals("b.md", validateWorkspaceRenameTarget("a.md", " b.md "))
        assertEquals("docs/archive/a.md", validateWorkspaceRenameTarget("a.md", "docs\\archive\\a.md"))
        assertEquals("docs-v2", validateWorkspaceRenameTarget("docs", "docs-v2"))
    }

    @Test
    fun findMatchingCodeLineIndices_findsCaseInsensitiveMatches() {
        val lines = listOf(
            "package dev.keycode.app",
            "fun helloApsis() {",
            "    println(\"Hello World\")",
            "    // APSIS wave p11",
            "}",
        )

        assertEquals(emptyList<Int>(), findMatchingCodeLineIndices(lines, ""))
        assertEquals(emptyList<Int>(), findMatchingCodeLineIndices(lines, "   "))
        assertEquals(emptyList<Int>(), findMatchingCodeLineIndices(lines, "missing"))
        assertEquals(listOf(1, 3), findMatchingCodeLineIndices(lines, "apsis"))
        assertEquals(listOf(1, 2), findMatchingCodeLineIndices(lines, "HELLO"))
    }
}
