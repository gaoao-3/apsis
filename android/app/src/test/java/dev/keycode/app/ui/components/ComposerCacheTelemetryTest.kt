package dev.keycode.app.ui.components

import dev.keycode.app.data.ContextStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ComposerCacheTelemetryTest {
    @Test
    fun `resolveCacheHitPillSpec returns null when no cache metrics exist`() {
        assertNull(resolveCacheHitPillSpec(ContextStats()))
    }

    @Test
    fun `resolveCacheHitPillSpec marks warm high and mid hit rates with ttl progress`() {
        val nowMs = Instant.parse("2026-12-22T00:00:00Z").toEpochMilli()
        val lastAt = "2026-12-21T23:58:00Z" // 2 min ago, 3 min remaining of 5 min TTL

        val high = resolveCacheHitPillSpec(
            ContextStats(
                turnCachedTokens = 40_000,
                turnCacheHitRate = 92.4,
                lastRequestAt = lastAt,
                cacheTtlMs = 300_000L,
            ),
            nowMs = nowMs,
        )
        assertNotNull(high)
        assertEquals(CachePillState.WARM_HIGH, high!!.state)
        assertEquals("92%", high.valueText)
        assertEquals("剩 3m", high.compactStatusText)
        assertTrue(high.ttlFraction in 0.59f..0.61f)
        assertTrue(high.isTurnScoped)

        val mid = resolveCacheHitPillSpec(
            ContextStats(
                turnCachedTokens = 10_000,
                turnCacheHitRate = 48.0,
                lastRequestAt = lastAt,
                cacheTtlMs = 300_000L,
            ),
            nowMs = nowMs,
        )
        assertNotNull(mid)
        assertEquals(CachePillState.WARM_MID, mid!!.state)
        assertEquals("48%", mid.valueText)
    }

    @Test
    fun `resolveCacheHitPillSpec marks expired cache as cooling and falls back to cumulative`() {
        val nowMs = Instant.parse("2026-12-22T00:20:00Z").toEpochMilli()
        val lastAt = "2026-12-22T00:00:00Z" // 20 min ago, expired 15 min

        val cooling = resolveCacheHitPillSpec(
            ContextStats(
                totalCachedTokens = 25_000,
                cumulativeCacheHitRate = 6.4,
                lastRequestAt = lastAt,
                cacheTtlMs = 300_000L,
            ),
            nowMs = nowMs,
        )
        assertNotNull(cooling)
        assertEquals(CachePillState.COOLING, cooling!!.state)
        assertEquals("6.4%", cooling.valueText)
        assertEquals("已冷 15m", cooling.compactStatusText)
        assertEquals(0f, cooling.ttlFraction)
        assertTrue(!cooling.isTurnScoped)

        val neutral = resolveCacheHitPillSpec(
            ContextStats(
                cumulativeCacheHitRate = 81.2,
                lastRequestAt = null,
            ),
            nowMs = nowMs,
        )
        assertNotNull(neutral)
        assertEquals(CachePillState.NEUTRAL, neutral!!.state)
        assertEquals("81%", neutral.valueText)
        assertNull(neutral.statusText)
    }

    @Test
    fun `formatCacheHitPercentCompact formats boundary values cleanly`() {
        assertEquals("0%", formatCacheHitPercentCompact(0.0))
        assertEquals("6%", formatCacheHitPercentCompact(6.0))
        assertEquals("6.4%", formatCacheHitPercentCompact(6.4))
        assertEquals("92%", formatCacheHitPercentCompact(92.4))
        assertEquals("100%", formatCacheHitPercentCompact(120.0))
    }
}
