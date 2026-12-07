package dev.keycode.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.keycode.app.data.ConnectionCredentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P4WorkflowKitTest {

    @Test
    fun extractHunkPatchIsolatesTargetHunkFromMultiHunkDiff() {
        val fullPatch = """
            diff --git a/app.kt b/app.kt
            index 1111111..2222222 100644
            --- a/app.kt
            +++ b/app.kt
            @@ -1,3 +1,3 @@
             line 1
            -line 2
            +line 2 edited
             line 3
            @@ -18,3 +18,3 @@
             line 18
            -line 19
            +line 19 edited
             line 20
        """.trimIndent()

        val hunk2 = P4CodeEditHelper.extractHunkPatch(fullPatch, "@@ -18,3 +18,3 @@")
        assertNotNull(hunk2)
        assertTrue(hunk2!!.contains("--- a/app.kt"))
        assertTrue(hunk2.contains("+++ b/app.kt"))
        assertTrue(hunk2.contains("+line 19 edited"))
        assertTrue(!hunk2.contains("+line 2 edited"))

        assertNull(P4CodeEditHelper.extractHunkPatch(fullPatch, "@@ -99,1 +99,1 @@"))
    }

    @Test
    fun computeQuickDiffFocusesChangedRegionWithContext() {
        val original = "a\nb\nc\nd\ne\nf"
        val edited = "a\nb\nc\nD_NEW\nD_EXTRA\ne\nf"
        val diff = P4CodeEditHelper.computeQuickDiff(original, edited)
        assertEquals(2, diff.addedCount)
        assertEquals(1, diff.removedCount)
        assertTrue(diff.lines.any { it.prefix == '-' && it.text == "d" })
        assertTrue(diff.lines.any { it.prefix == '+' && it.text == "D_NEW" })
        assertTrue(diff.lines.any { it.prefix == '+' && it.text == "D_EXTRA" })
        assertTrue(diff.lines.any { it.prefix == ' ' && it.text == "c" })

        val same = P4CodeEditHelper.computeQuickDiff(original, original)
        assertEquals(0, same.addedCount)
        assertEquals(0, same.removedCount)
    }

    @Test
    fun insertSymbolAtSelectionReplacesRangeAndAdvancesCursor() {
        val cur = TextFieldValue("val x = 1", selection = TextRange(4, 5))
        val next = P4CodeEditHelper.insertSymbolAtSelection(cur, "=>")
        assertEquals("val => = 1", next.text)
        assertEquals(TextRange(6), next.selection)
    }

    @Test
    fun hostProfileHelpersResolveDisplayNameAndBadgeColor() {
        val host = ConnectionCredentials(
            baseUrl = "http://100.64.0.1:3888",
            accessToken = "tok",
            environmentId = "env-1",
            hostname = "hina-SER",
            label = "家里主力机",
            badgeColorHex = "#38BDF8",
        )
        assertEquals("家里主力机", hostDisplayName(host))
        assertEquals("hina-SER", hostDisplayName(host.copy(label = "")))
        assertEquals(Color(0xFF38BDF8), resolveHostBadgeColor(host.badgeColorHex, Color.Gray))
        assertEquals(Color.Gray, resolveHostBadgeColor("", Color.Gray))
    }
}
