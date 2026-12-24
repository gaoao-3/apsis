package dev.keycode.app.ui.components

import dev.keycode.app.data.ContextStats
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ResumeCompactPolicyTest {
    private val baseNowMs = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()

    private fun stats(
        contextTokens: Int = 245_000,
        lastRequestAgoMs: Long? = 10 * 60_000L,
        cacheTtlMs: Long = 5 * 60_000L,
        turnCachedTokens: Int = 180_000,
    ) = ContextStats(
        contextTokens = contextTokens,
        contextWindow = 512_000,
        contextPercent = contextTokens * 100.0 / 512_000.0,
        turnCachedTokens = turnCachedTokens,
        lastRequestAt = lastRequestAgoMs?.let { Instant.ofEpochMilli(baseNowMs - it).toString() },
        cacheTtlMs = cacheTtlMs,
    )

    @Test
    fun `shows toggle when at least 200k and cache expired`() {
        assertTrue(
            shouldShowResumeCompactToggle(
                canCompact = true,
                isRunning = false,
                isCompacting = false,
                stats = stats(contextTokens = 200_000, lastRequestAgoMs = 5 * 60_000L),
                nowMs = baseNowMs,
            ),
        )
    }

    @Test
    fun `shows toggle even if previous turn had zero cache read once ttl elapsed`() {
        assertTrue(
            shouldShowResumeCompactToggle(
                canCompact = true,
                isRunning = false,
                isCompacting = false,
                stats = stats(contextTokens = 260_000, lastRequestAgoMs = 6 * 60_000L, turnCachedTokens = 0),
                nowMs = baseNowMs,
            ),
        )
    }

    @Test
    fun `hides toggle when below 200k or cache still warm or timestamp missing`() {
        assertFalse(
            shouldShowResumeCompactToggle(
                canCompact = true,
                isRunning = false,
                isCompacting = false,
                stats = stats(contextTokens = 199_999, lastRequestAgoMs = 15 * 60_000L),
                nowMs = baseNowMs,
            ),
        )
        assertFalse(
            shouldShowResumeCompactToggle(
                canCompact = true,
                isRunning = false,
                isCompacting = false,
                stats = stats(contextTokens = 320_000, lastRequestAgoMs = 4 * 60_000L + 59_000L),
                nowMs = baseNowMs,
            ),
        )
        assertFalse(
            shouldShowResumeCompactToggle(
                canCompact = true,
                isRunning = false,
                isCompacting = false,
                stats = stats(contextTokens = 320_000, lastRequestAgoMs = null),
                nowMs = baseNowMs,
            ),
        )
    }

    @Test
    fun `hides toggle when unsupported or busy or compacting`() {
        val expiredHigh = stats(contextTokens = 320_000, lastRequestAgoMs = 15 * 60_000L)
        assertFalse(shouldShowResumeCompactToggle(false, false, false, expiredHigh, baseNowMs))
        assertFalse(shouldShowResumeCompactToggle(true, true, false, expiredHigh, baseNowMs))
        assertFalse(shouldShowResumeCompactToggle(true, false, true, expiredHigh, baseNowMs))
    }
}
