package dev.keycode.app.ui.screens

import dev.keycode.app.ui.components.filterGitBranches
import dev.keycode.app.ui.components.isDeletableLocalBranch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP9HelpersTest {
    @Test
    fun `filterGitBranches filters case insensitively and pins current branch on top`() {
        val branches = listOf("feat/auth", "fix/ui", "main", "origin/main")
        assertEquals(
            listOf("main", "feat/auth", "fix/ui", "origin/main"),
            filterGitBranches(branches, "", "main"),
        )
        assertEquals(
            listOf("main", "origin/main"),
            filterGitBranches(branches, "MAIN", "main"),
        )
        assertEquals(
            listOf("feat/auth"),
            filterGitBranches(branches, "auth", "main"),
        )
    }

    @Test
    fun `isDeletableLocalBranch blocks current branch HEAD and remote refs`() {
        assertTrue(isDeletableLocalBranch("feat/old", "main"))
        assertFalse(isDeletableLocalBranch("main", "main"))
        assertFalse(isDeletableLocalBranch("HEAD", "main"))
        assertFalse(isDeletableLocalBranch("origin/feat/old", "main"))
        assertFalse(isDeletableLocalBranch("remotes/upstream/main", "main"))
        assertFalse(isDeletableLocalBranch("   ", "main"))
    }

    @Test
    fun `parseJumpLineNumber accepts plain L and colon prefixed valid line numbers`() {
        assertEquals(42, parseJumpLineNumber("42", 120))
        assertEquals(42, parseJumpLineNumber("L42", 120))
        assertEquals(42, parseJumpLineNumber(":l42", 120))
        assertEquals(1, parseJumpLineNumber("1", 1))
        assertNull(parseJumpLineNumber("0", 120))
        assertNull(parseJumpLineNumber("121", 120))
        assertNull(parseJumpLineNumber("abc", 120))
        assertNull(parseJumpLineNumber("5", 0))
    }
}
