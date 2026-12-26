package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyAccountQuota
import dev.keycode.app.data.AgyQuotaBucket
import dev.keycode.app.data.AgyQuotaGroup
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.SlashCommandDescriptor
import dev.keycode.app.data.UsageDailyStat
import dev.keycode.app.ui.screens.buildUsageChartSeries
import dev.keycode.app.ui.screens.computeUsageChartScale
import dev.keycode.app.ui.screens.formatQuotaRefreshIntervalLabel
import dev.keycode.app.ui.screens.formatUsageBucketLabel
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
    fun hubTokenTypesMapToDistinctColorsAndFriendlyLabels() {
        val palette = dev.keycode.app.ui.theme.defaultPalette(dark = true)
        val hubIds = listOf(
            "TOKEN_TYPE_SYSTEM_PROMPT",
            "TOKEN_TYPE_TOOLS",
            "TOKEN_TYPE_SKILLS",
            "TOKEN_TYPE_CHAT_MESSAGES",
            "TOKEN_TYPE_SUBAGENTS",
            "TOKEN_TYPE_PLUGINS",
            "TOKEN_TYPE_RULES",
            "TOKEN_TYPE_MCP_TOOLS",
        )
        val colors = hubIds.map { breakdownCategoryColor(it, palette) }
        assertEquals(hubIds.size, colors.toSet().size)
        assertTrue(colors.none { it == palette.mutedText })
        assertEquals("系统提示词", formatBreakdownCategoryLabel("TOKEN_TYPE_SYSTEM_PROMPT", "System Prompt"))
        assertEquals("内置工具", formatBreakdownCategoryLabel("TOKEN_TYPE_TOOLS", "Tools"))
        assertEquals("对话消息", formatBreakdownCategoryLabel("TOKEN_TYPE_CHAT_MESSAGES", "Chat Messages"))
        assertEquals("MCP 工具", formatBreakdownCategoryLabel("TOKEN_TYPE_MCP_TOOLS", "Mcp Tools"))
        assertEquals("Custom Cat", formatBreakdownCategoryLabel("custom_id", "Custom Cat"))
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

        // 多步工具回合内 turnCachedTokens 累加值可能大于当前窗口占用，续聊重读量应封顶到 contextTokens
        val multiStepStats = warmStats.copy(
            contextTokens = 22_924,
            turnCachedTokens = 39_310,
        )
        val clamped = evaluatePromptCacheWarmth(multiStepStats, baseNow)
        assertNotNull(clamped)
        assertEquals(22_924, clamped!!.cachedTokens)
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

    @Test
    fun usageDaysRoundTripAnd90DayChartAggregatesWithoutTruncation() {
        assertEquals("24h", usageDaysToRangeKey(1))
        assertEquals("7d", usageDaysToRangeKey(7))
        assertEquals("30d", usageDaysToRangeKey(30))
        assertEquals("90d", usageDaysToRangeKey(90))

        // 24h hourly series stays 24 bars with span=1
        val hourly = (0 until 24).map { h ->
            UsageDailyStat(
                date = String.format("2026-12-07 %02d:00", h),
                cost = 1.0,
                total = 1_000L,
            )
        }
        val (hourlyBars, hourlySpan) = buildUsageChartSeries(hourly)
        assertEquals(24, hourlyBars.size)
        assertEquals(1, hourlySpan)
        assertEquals("05:00", formatUsageBucketLabel("2026-12-07 05:00", isHourly = true, compactAxis = true))
        assertEquals("12-07 05:00", formatUsageBucketLabel("2026-12-07 05:00", isHourly = true, compactAxis = false))

        // 90d series aggregates into 30 three-day buckets covering full cost (zero truncation!)
        val ninetyDays = (1..90).map { idx ->
            UsageDailyStat(
                date = String.format("2026-10-%02d", ((idx - 1) % 30) + 1),
                cost = 2.0,
                total = 5_000L,
            )
        }
        val (aggBars, aggSpan) = buildUsageChartSeries(ninetyDays)
        assertEquals(30, aggBars.size)
        assertEquals(3, aggSpan)
        assertEquals(180.0, aggBars.sumOf { it.cost }, 0.001)
        assertEquals(450_000L, aggBars.sumOf { it.total })
        assertEquals("10-01", formatUsageBucketLabel("2026-10-01~2026-10-03", isHourly = false, compactAxis = true))
        assertEquals("10-01~10-03", formatUsageBucketLabel("2026-10-01~2026-10-03", isHourly = false, compactAxis = false))

        assertEquals("仅手动刷新", formatQuotaRefreshIntervalLabel(0))
        assertEquals("每 30 分钟自动同步", formatQuotaRefreshIntervalLabel(30))
        assertEquals("每 1 小时自动同步", formatQuotaRefreshIntervalLabel(60))
        assertEquals("每 2 小时自动同步", formatQuotaRefreshIntervalLabel(120))
        assertEquals("每 45 分钟自动同步", formatQuotaRefreshIntervalLabel(45))
    }

    @Test
    fun parseAgyUsageReportExtractsSessionAndQuotaGroups() {
        val sample = """
            ### Session
            - Context: 12400 / 1048576 tokens (1%)
            - Total tokens: 34500

            ### Quota
            - **Gemini Models**
              - Weekly Limit Remaining: 68% (resets 2026-12-20 11:23 CST)
              - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)
            - **Claude and GPT models**
              - Weekly Limit Remaining: 100%
              - Five Hour Limit Remaining: 100%
        """.trimIndent()
        val parsed = parseAgyUsageReport(sample)
        assertNotNull(parsed)
        assertEquals(12_400L, parsed!!.session?.contextUsedTokens)
        assertEquals(1_048_576L, parsed.session?.contextWindowTokens)
        assertEquals(1, parsed.session?.contextPercent)
        assertEquals(34_500L, parsed.session?.totalTokens)
        assertEquals(2, parsed.quotaGroups.size)
        assertEquals("Gemini Models", parsed.quotaGroups[0].name)
        assertTrue(parsed.quotaGroups[0].items[0].isFiveHour)
        assertEquals(99, parsed.quotaGroups[0].items[0].remainingPercent)
        assertEquals("2026-12-17 17:42 CST", parsed.quotaGroups[0].items[0].resetsAt)
        assertEquals("5 小时限额", formatQuotaBucketDisplayLabel(parsed.quotaGroups[0].items[0]))
        assertEquals("每周限额", formatQuotaBucketDisplayLabel(parsed.quotaGroups[0].items[1]))

        assertNull(parseAgyUsageReport("普通回答文本，不包含额度信息"))
        assertEquals("12.4K", formatCompactTokens(12_400L))
        assertEquals("1.05M", formatCompactTokens(1_048_576L))
        assertNull(parsed.session?.nominalWindowTokens)

        // 校准后的 /usage 报告包含有效上限（512K）与模型理论上限（1.05M）
        val calibratedSample = """
            ### Session
            - Context: 363000 / 512000 tokens (71%)
            - Model window: 1048576 tokens
            - Total tokens: 10581503

            ### Quota
            - **Gemini Models**
              - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)
        """.trimIndent()
        val calibrated = parseAgyUsageReport(calibratedSample)
        assertNotNull(calibrated)
        assertEquals(363_000L, calibrated!!.session?.contextUsedTokens)
        assertEquals(512_000L, calibrated.session?.contextWindowTokens)
        assertEquals(71, calibrated.session?.contextPercent)
        assertEquals(1_048_576L, calibrated.session?.nominalWindowTokens)
        assertEquals(10_581_503L, calibrated.session?.totalTokens)
    }

    @Test
    fun mergeComposerSlashCommandsDeduplicatesAndPutsUsageFirst() {
        val agy = listOf(
            SlashCommandDescriptor("a11y-debugging", "a11y helper", "agy"),
            SlashCommandDescriptor("compact", "Compact the conversation", "agy"),
            SlashCommandDescriptor("plan", "Plan carefully", "agy"),
            SlashCommandDescriptor("usage", "查看当前会话上下文、累计 Token 与账号实时额度", "agy"),
        )
        val merged = mergeComposerSlashCommands(commands = agy, canCompact = true, query = null)
        assertEquals(1, merged.count { it.name == "compact" })
        assertEquals("usage", merged.first().name)
        assertTrue(merged.any { it.name == "a11y-debugging" })
    }

    @Test
    fun mergeComposerSlashCommandsSupports60HubCommandsAndFiltersByPluginOrDescription() {
        val hubCommands = buildList {
            add(SlashCommandDescriptor("goal", "Run until finished", "agy"))
            add(SlashCommandDescriptor("workers-development", "Debug Cloudflare Workers locally", "plugin:cloudflare"))
            repeat(58) { i ->
                add(SlashCommandDescriptor("skill-$i", "Skill description $i", "plugin:demo"))
            }
        }
        val allMerged = mergeComposerSlashCommands(commands = hubCommands, canCompact = true, query = null)
        assertTrue("expected >= 60 commands, got ${allMerged.size}", allMerged.size >= 60)
        assertEquals("compact", allMerged.first().name)

        val byPlugin = mergeComposerSlashCommands(commands = hubCommands, canCompact = true, query = "cloudflare")
        assertEquals(listOf("workers-development"), byPlugin.map { it.name })

        val byDesc = mergeComposerSlashCommands(commands = hubCommands, canCompact = true, query = "workers")
        assertEquals(listOf("workers-development"), byDesc.map { it.name })
    }

    @Test
    fun computeUsageChartScaleHandlesZeroPeakAndNormalizesMidAndAverage() {
        val emptyScale = computeUsageChartScale(0.0, 0.0)
        assertEquals(0.0, emptyScale.peak, 0.0001)
        assertEquals(0.0, emptyScale.mid, 0.0001)
        assertNull(emptyScale.avgRatio)

        val activeScale = computeUsageChartScale(10.0, 3.5)
        assertEquals(10.0, activeScale.peak, 0.0001)
        assertEquals(5.0, activeScale.mid, 0.0001)
        assertEquals(0.35f, activeScale.avgRatio!!, 0.0001f)

        val extremeLowScale = computeUsageChartScale(1000.0, 1.0)
        assertEquals(0.06f, extremeLowScale.avgRatio!!, 0.0001f)
    }
}
