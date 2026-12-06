package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyAccountQuota
import dev.keycode.app.data.AgyQuotaBucket
import dev.keycode.app.data.AgyQuotaGroup
import dev.keycode.app.data.ContextStats
import dev.keycode.app.ui.screens.splitTokenDisplay
import dev.keycode.app.ui.screens.splitUsdDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UsageAndContextFormatTest {
    @Test
    fun usageRangeKeyToDaysMaps24hToOneDay() {
        assertEquals(1, usageRangeKeyToDays("24h"))
        assertEquals(7, usageRangeKeyToDays("7d"))
        assertEquals(30, usageRangeKeyToDays("30d"))
        assertEquals(90, usageRangeKeyToDays("90d"))
    }

    @Test
    fun formatProviderDisplayNameNormalizesKnownProviders() {
        assertEquals("Antigravity", formatProviderDisplayName("agy"))
        assertEquals("Antigravity", formatProviderDisplayName("antigravity"))
        assertEquals("Pi 渠道", formatProviderDisplayName("pi"))
        assertEquals("DeepSeek", formatProviderDisplayName("deepseek"))
        assertEquals("其他渠道", formatProviderDisplayName(""))
    }

    @Test
    fun formatCompactContextPercentHandlesSubOnePercentAndUnknownWindow() {
        assertEquals("0%", formatCompactContextPercent(0, 0.0, 1_048_576))
        assertEquals("<1%", formatCompactContextPercent(4_000, 0.38, 1_048_576))
        assertEquals("1%", formatCompactContextPercent(12_000, 1.15, 1_048_576))
        assertEquals("86%", formatCompactContextPercent(900_000, 85.8, 1_048_576))
        // 容量未知时展示紧凑 token 数，避免误显示 100%
        assertEquals("190.0K", formatCompactContextPercent(190_000, 0.0, 0))
    }

    @Test
    fun classifyContextHealthThresholds() {
        assertEquals(ContextHealthLevel.AMPLED, classifyContextHealth(20.0))
        assertEquals(ContextHealthLevel.MODERATE, classifyContextHealth(55.0))
        assertEquals(ContextHealthLevel.HIGH, classifyContextHealth(80.0))
        assertEquals(ContextHealthLevel.CRITICAL, classifyContextHealth(95.0))
    }

    @Test
    fun evaluatePromptCacheWarmthTracksWarmAndExpiredStates() {
        val baseNow = Instant.parse("2026-12-04T04:00:00Z").toEpochMilli()
        val warmStats = ContextStats(
            turnCachedTokens = 152_400,
            lastRequestAt = "2026-12-04T03:58:20Z", // 100s ago (< 300s TTL)
            cacheTtlMs = 300_000L,
        )
        val warm = evaluatePromptCacheWarmth(warmStats, baseNow)
        assertNotNull(warm)
        assertTrue(warm!!.isWarm)
        assertEquals("提示词缓存温热", warm.headline)
        assertTrue(isPromptCacheWarm(warmStats, baseNow))

        val expiredStats = warmStats.copy(lastRequestAt = "2026-12-04T03:45:00Z") // 15m ago (> 5m TTL)
        val expired = evaluatePromptCacheWarmth(expiredStats, baseNow)
        assertNotNull(expired)
        assertFalse(expired!!.isWarm)
        assertEquals("提示词缓存可能已过期", expired.headline)
        assertFalse(isPromptCacheWarm(expiredStats, baseNow))
    }

    @Test
    fun agyQuotaBottleneckIncludesWeeklyBucket() {
        val quota = AgyAccountQuota(
            accountId = "acct-1",
            planTier = "Google AI Ultra",
            groups = listOf(
                AgyQuotaGroup(
                    displayName = "Gemini Models",
                    buckets = listOf(
                        AgyQuotaBucket(bucketId = "g-5h", displayName = "Five Hour Limit Remaining", window = "5h", remainingFraction = 0.97),
                        AgyQuotaBucket(bucketId = "g-w", displayName = "Weekly Limit Remaining", window = "weekly", remainingFraction = 0.66),
                    ),
                ),
                AgyQuotaGroup(
                    displayName = "Claude and GPT models",
                    buckets = listOf(
                        AgyQuotaBucket(bucketId = "c-5h", displayName = "Five Hour Limit Remaining", window = "5h", remainingFraction = 1.0),
                        AgyQuotaBucket(bucketId = "c-w", displayName = "Weekly Limit Remaining", window = "weekly", remainingFraction = 0.87),
                    ),
                ),
            ),
        )
        assertEquals(0.66, minAgyQuotaFraction(quota)!!, 0.0001)
        assertEquals("Ultra · Gemini 66%(周) · Claude/GPT 87%(周)", summarizeAgyAccountQuota(quota))
        assertNull(minAgyQuotaFraction(null))
    }

    @Test
    fun splitsUsdAndTokenDisplayForUsageHero() {
        assertEquals("31" to ".42", splitUsdDisplay(31.42))
        assertEquals("0" to ".0045", splitUsdDisplay(0.0045))
        assertEquals("0" to ".00", splitUsdDisplay(0.0))
        assertEquals("18.60" to "M", splitTokenDisplay(18_600_000L))
        assertEquals("1.25" to "B", splitTokenDisplay(1_250_000_000L))
        assertEquals("42.5" to "K", splitTokenDisplay(42_500L))
        assertEquals("800" to "", splitTokenDisplay(800L))
    }

    @Test
    fun resolvesActiveAgyQuotaGroupAndCompactTelemetry() {
        val quota = AgyAccountQuota(
            accountId = "acct-1",
            planTier = "Google AI Ultra",
            groups = listOf(
                AgyQuotaGroup(
                    displayName = "Gemini Models",
                    buckets = listOf(
                        AgyQuotaBucket(bucketId = "g-5h", displayName = "Five Hour", window = "5h", remainingFraction = 0.98),
                        AgyQuotaBucket(bucketId = "g-w", displayName = "Weekly", window = "weekly", remainingFraction = 0.66),
                    ),
                ),
                AgyQuotaGroup(
                    displayName = "Claude and GPT models",
                    buckets = listOf(
                        AgyQuotaBucket(bucketId = "c-5h", displayName = "Five Hour", window = "5h", remainingFraction = 1.0),
                        AgyQuotaBucket(bucketId = "c-w", displayName = "Weekly", window = "weekly", remainingFraction = 0.87),
                    ),
                ),
            ),
        )
        assertEquals("Gemini", formatShortQuotaGroupName(resolveActiveAgyQuotaGroup(quota, "gemini-3.1-pro-high")!!.displayName))
        assertEquals("Claude/GPT", formatShortQuotaGroupName(resolveActiveAgyQuotaGroup(quota, "claude-opus-4-6")!!.displayName))
        assertEquals("Claude/GPT", formatShortQuotaGroupName(resolveActiveAgyQuotaGroup(quota, "gpt-oss-120b")!!.displayName))
        // Unknown model falls back to the group with lowest remaining fraction (Gemini 66%)
        assertEquals("Gemini", formatShortQuotaGroupName(resolveActiveAgyQuotaGroup(quota, "custom-model")!!.displayName))

        val now = Instant.parse("2026-12-06T00:00:00Z").toEpochMilli()
        assertEquals("2天14h", formatCompactResetCountdown("2026-12-08T14:00:00Z", now))
        assertEquals("4h20m", formatCompactResetCountdown("2026-12-06T04:20:00Z", now))
        assertEquals("45m", formatCompactResetCountdown("2026-12-06T00:45:00Z", now))
        assertEquals("即将重置", formatCompactResetCountdown("2026-12-06T00:00:30Z", now))

        assertEquals("428K", formatTelemetryTokens(428_100))
        assertEquals("18.5K", formatTelemetryTokens(18_500))
        assertEquals("1.2M", formatTelemetryTokens(1_200_000))
        assertEquals("640", formatTelemetryTokens(640))
    }
}
