package dev.keycode.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveP8HelpersTest {
    @Test
    fun `canSubmitPrReview allows empty body only for APPROVE`() {
        assertTrue(canSubmitPrReview(PrReviewDecision.APPROVE, ""))
        assertTrue(canSubmitPrReview(PrReviewDecision.APPROVE, "LGTM"))
        assertFalse(canSubmitPrReview(PrReviewDecision.COMMENT, "   "))
        assertTrue(canSubmitPrReview(PrReviewDecision.COMMENT, "Looks nice"))
        assertFalse(canSubmitPrReview(PrReviewDecision.REQUEST_CHANGES, ""))
        assertTrue(canSubmitPrReview(PrReviewDecision.REQUEST_CHANGES, "Please add tests"))
    }

    @Test
    fun `buildFileReferenceDraft formats file and line references preserving existing draft`() {
        assertEquals(
            "@daemon/src/routes.ts ",
            buildFileReferenceDraft("", "/daemon/src/routes.ts"),
        )
        assertEquals(
            "@android/App.kt:L42 (`val x = 1`) ",
            buildFileReferenceDraft("", "android/App.kt", 42, "   val x = 1  "),
        )
        assertEquals(
            "帮我看看这段\n@src/index.ts:L18 ",
            buildFileReferenceDraft("帮我看看这段  ", "src/index.ts", 18, "   "),
        )
    }
}
