package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.AgyQuotaBucket
import dev.keycode.app.data.AgyQuotaGroup
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.UsageDailyStat
import dev.keycode.app.data.UsageResponse
import dev.keycode.app.ui.components.QuotaPill
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.formatCompactContextPercent
import dev.keycode.app.ui.components.formatProviderDisplayName
import dev.keycode.app.ui.components.formatQuotaCheckedAgo
import dev.keycode.app.ui.components.formatQuotaPercent
import dev.keycode.app.ui.components.formatQuotaResetCountdown
import dev.keycode.app.ui.components.formatQuotaWindowLabel
import dev.keycode.app.ui.components.minAgyQuotaFraction
import dev.keycode.app.ui.components.quotaLevelColor
import dev.keycode.app.ui.components.summarizeAgyAccountQuota
import dev.keycode.app.ui.components.usageDaysToRangeKey
import dev.keycode.app.ui.components.usageRangeKeyToDays
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

private val UsageAccentViolet = Color(0xFF8B5CF6)
private val UsageAccentCyan = Color(0xFF06B6D4)
private val UsageDarkInputBlue = Color(0xFF38BDF8)
private val UsageDarkCacheWriteViolet = Color(0xFFA78BFA)
private val UsageAmberDeep = Color(0xFFEA580C)

private enum class UsageMainTab { COST, TOKENS, QUOTA }
private enum class UsageMetricMode { TOKEN, COST }
private enum class UsageGroupBy { MODEL, CHANNEL, THREAD }
private enum class UsageChartStyle { BAR, AREA }

internal data class UsagePeriodRecap(
    val rangeLabel: String,
    val activeDays: Int,
    val totalCostUsd: Double,
    val totalTokens: Long,
    val avgDailyCostUsd: Double,
    val avgDailyTokens: Long,
    val peakLabel: String?,
    val peakCostUsd: Double,
    val peakTokens: Long,
    val topModelName: String?,
    val topModelSharePercent: Int,
    val cacheSavedUsd: Double,
    val cacheHitRatePercent: Int,
)

internal fun computeUsagePeriodRecap(
    stats: UsageResponse?,
    daily: List<UsageDailyStat>,
    rangeLabel: String,
    isCostMode: Boolean,
): UsagePeriodRecap? {
    if (stats == null) return null
    val hasData = stats.totalProcessed > 0L || stats.totalCostUsd > 0.0 || daily.any { it.total > 0L || it.cost > 0.0 }
    if (!hasData) return null
    val activeDays = stats.activeDays.coerceAtLeast(daily.count { it.total > 0L || it.cost > 0.0 }).coerceAtLeast(1)
    val peakBucket = if (isCostMode) {
        daily.maxByOrNull { it.cost }
    } else {
        daily.maxByOrNull { it.total }
    }
    val topModel = if (isCostMode) {
        stats.models.maxByOrNull { it.costUsd }
    } else {
        stats.models.maxByOrNull { it.totalTokens }
    }
    val topSharePct = if (topModel != null) {
        val frac = if (isCostMode && stats.totalCostUsd > 0.0) {
            (topModel.costUsd / stats.totalCostUsd) * 100.0
        } else if (stats.totalProcessed > 0L) {
            (topModel.totalTokens.toDouble() / stats.totalProcessed.toDouble()) * 100.0
        } else {
            topModel.percentage
        }
        frac.roundToInt().coerceIn(0, 100)
    } else {
        0
    }
    val avgDailyCost = stats.totalCostUsd / activeDays.toDouble()
    val avgDailyTokens = if (stats.avgDailyTokens > 0L) stats.avgDailyTokens else (stats.totalProcessed / activeDays.toLong())
    return UsagePeriodRecap(
        rangeLabel = rangeLabel,
        activeDays = activeDays,
        totalCostUsd = stats.totalCostUsd,
        totalTokens = stats.totalProcessed,
        avgDailyCostUsd = avgDailyCost,
        avgDailyTokens = avgDailyTokens,
        peakLabel = peakBucket?.date?.takeIf { it.isNotBlank() }?.let { formatShortDayLabel(it) },
        peakCostUsd = peakBucket?.cost ?: 0.0,
        peakTokens = peakBucket?.total ?: 0L,
        topModelName = topModel?.modelId?.takeIf { it.isNotBlank() }
            ?.let { dev.keycode.app.ui.components.formatCleanModelName(null, it) },
        topModelSharePercent = topSharePct,
        cacheSavedUsd = stats.cacheSavedUsd,
        cacheHitRatePercent = stats.overallCacheHitRate.coerceIn(0.0, 100.0).roundToInt(),
    )
}

internal fun formatUsageRecapShareText(recap: UsagePeriodRecap): String = buildString {
    append("Apsis ")
    append(recap.rangeLabel)
    append("用量回顾：总计 ")
    append(formatUsageUsd(recap.totalCostUsd))
    append(" / ")
    append(formatUsageTokens(recap.totalTokens))
    append(" Tokens（活跃 ")
    append(recap.activeDays)
    append(" 天，日均 ")
    append(formatUsageUsd(recap.avgDailyCostUsd))
    append("）")
    if (!recap.topModelName.isNullOrBlank()) {
        append("；主力模型 ")
        append(recap.topModelName)
        if (recap.topModelSharePercent > 0) append(" (${recap.topModelSharePercent}%)")
    }
    if (recap.cacheSavedUsd >= 0.01) {
        append("；缓存命中率 ")
        append(recap.cacheHitRatePercent)
        append("%，节省约 ")
        append(formatUsageUsd(recap.cacheSavedUsd))
    }
}

internal data class UsageChartScale(
    val peak: Double,
    val mid: Double,
    val avgRatio: Float?,
)

internal fun computeUsageChartScale(peak: Double, avg: Double): UsageChartScale {
    val safePeak = peak.coerceAtLeast(0.0)
    val safeMid = safePeak * 0.5
    val avgRatio = if (safePeak > 0.0 && avg > 0.0) {
        (avg / safePeak).toFloat().coerceIn(0.06f, 0.96f)
    } else {
        null
    }
    return UsageChartScale(peak = safePeak, mid = safeMid, avgRatio = avgRatio)
}

private data class UsageBreakdownRow(
    val id: String?,
    val title: String,
    val leftMeta: String,
    val rightMeta: String,
    val rightValue: String,
    val shareFraction: Float,
    val startColor: Color,
    val endColor: Color,
    val clickable: Boolean,
)

@Composable
fun UsageScreen(
    store: KeyCodeStore,
    onOpenThread: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isDark = palette.canvas.luminance() < 0.18f

    var activeTab by remember { mutableStateOf(UsageMainTab.COST) }
    val metricMode = if (activeTab == UsageMainTab.TOKENS) UsageMetricMode.TOKEN else UsageMetricMode.COST
    val isOverviewTab = activeTab != UsageMainTab.QUOTA
    val selectedRangeKey = usageDaysToRangeKey(state.usageDays)
    var groupBy by remember { mutableStateOf(UsageGroupBy.MODEL) }
    var refreshingOverview by remember { mutableStateOf(false) }
    val usageScope = state.usageScope
    val usageLoading = state.usageLoading

    val allThreads = remember(state.threads, state.archivedThreads) { state.threads + state.archivedThreads }
    val threadsById = remember(allThreads) { allThreads.associateBy { it.id } }

    val orderedAgyAccounts = remember(state.agyAccounts) {
        state.agyAccounts.sortedWith(
            compareByDescending<AgyAccountInfo> { it.isDefault }
                .thenBy { !it.enabled }
                .thenBy { it.healthStatus == "disabled" }
                .thenBy { it.displayName().lowercase(Locale.ROOT) },
        )
    }

    var liveClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        store.fetchUsageStats(state.usageDays, usageScope)
        // 进页即静默同步一次：匹配本地 Hub 的账号在后台 ~15ms 实时刷新，其余影子池走缓存零扫号
        store.loadAgyQuotas(force = false, silent = true)
        liveClockMs = System.currentTimeMillis()
    }

    LaunchedEffect(activeTab) {
        if (activeTab == UsageMainTab.QUOTA) {
            store.loadAgyQuotas(force = false, silent = true)
            liveClockMs = System.currentTimeMillis()
            var tick = 0
            while (true) {
                delay(15_000L)
                tick++
                liveClockMs = System.currentTimeMillis()
                if (tick % 2 == 0) {
                    store.loadAgyQuotas(force = false, silent = true)
                    liveClockMs = System.currentTimeMillis()
                }
            }
        }
    }

    val usageStats = state.usageStats
    val (dailyStats, bucketSpanDays) = remember(usageStats) {
        buildUsageChartSeries(usageStats?.daily.orEmpty())
    }
    val isHourlySeries = usageStats?.bucketUnit == "hour" ||
        (usageStats?.rangeDays == 1 && dailyStats.any { it.date.contains(":") })
    var selectedBarIndex by remember(dailyStats, usageStats?.rangeDays, usageStats?.scope) {
        val lastActive = dailyStats.indexOfLast { it.total > 0L || it.cost > 0.0 }
        mutableIntStateOf(
            if (lastActive >= 0) lastActive else (dailyStats.lastIndex).coerceAtLeast(0),
        )
    }

    val cardBg = palette.card
    val cardBorder = palette.hairline

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Bar (Liquid Glass)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onBack()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = palette.foreground,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "用量与额度",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isOverviewTab) {
                                val isAllScope = usageScope != "apsis"
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isAllScope) palette.selected else palette.well)
                                        .border(0.75.dp, palette.hairline, CircleShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val nextScope = if (isAllScope) "apsis" else "all"
                                            store.fetchUsageStats(usageRangeKeyToDays(selectedRangeKey), nextScope)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (isAllScope) "本机全部 ⇄" else "仅 Apsis ⇄",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = if (isAllScope) palette.foreground else palette.secondaryText,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        val isAllScope = usageScope != "apsis"
                        val syncedFiles = usageStats?.syncedLogFiles ?: 0
                        val logSyncing = usageStats?.logSyncing == true
                        val isBusySync = usageLoading || logSyncing
                        val hostLine = buildString {
                            append(state.hostname.ifBlank { "开发主机" })
                            if (isOverviewTab) {
                                when {
                                    usageLoading -> append(" · 正在刷新统计…")
                                    !isAllScope -> append(" · 仅统计 Apsis 会话")
                                    logSyncing -> append(" · 正在同步本机 agy…")
                                    syncedFiles > 0 -> append(" · 已同步 $syncedFiles 个 agy 会话")
                                    else -> state.latencyMs?.let { append(" · ${it}ms") }
                                }
                            } else {
                                state.latencyMs?.let { append(" · ${it}ms") }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (isOverviewTab && isBusySync) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.5.dp,
                                    color = palette.accent,
                                    modifier = Modifier.size(9.dp),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(palette.success),
                                )
                            }
                            Text(
                                text = hostLine,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                val isSpinning = if (activeTab == UsageMainTab.QUOTA) state.agyQuotaRefreshingAll else (refreshingOverview || usageLoading)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(cardBg)
                        .border(0.75.dp, cardBorder, CircleShape)
                        .clickable(enabled = !isSpinning) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (activeTab == UsageMainTab.QUOTA) {
                                scope.launch {
                                    store.loadAgyQuotas(force = true)
                                    liveClockMs = System.currentTimeMillis()
                                }
                            } else {
                                scope.launch {
                                    refreshingOverview = true
                                    store.refreshUsageStats(
                                        days = state.usageDays,
                                        usageScope = usageScope,
                                        forceSync = true,
                                    )
                                    refreshingOverview = false
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSpinning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = palette.foreground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Sliding Segmented Control: 消耗总览 | 账号额度（带默认账号最小余量徽章）
            val defaultAccount = remember(orderedAgyAccounts) { orderedAgyAccounts.firstOrNull { it.enabled } }
            val defaultMinQuotaFraction = remember(defaultAccount) {
                minAgyQuotaFraction(defaultAccount?.quota)
            }
            UsageSlidingTabs(
                activeTab = activeTab,
                accountCount = orderedAgyAccounts.count { it.enabled },
                defaultMinQuotaFraction = defaultMinQuotaFraction,
                onSelect = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    activeTab = it
                },
                cardBorder = cardBorder,
                palette = palette,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            // Main scrollable body
            AnimatedContent(
                targetState = activeTab == UsageMainTab.QUOTA,
                transitionSpec = {
                    fadeIn(MotionTokens.ContentEnterFadeTween) togetherWith fadeOut(MotionTokens.ContentExitFadeTween)
                },
                label = "usage-main-tab",
                modifier = Modifier.weight(1f),
            ) { isQuotaTab ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!isQuotaTab) {
                        val rangeLabel = when (selectedRangeKey) {
                            "24h" -> "24h"
                            "7d" -> "7天"
                            "90d" -> "90天"
                            else -> "30天"
                        }
                        val periodRecap = remember(usageStats, dailyStats, rangeLabel, metricMode) {
                            computeUsagePeriodRecap(
                                stats = usageStats,
                                daily = dailyStats,
                                rangeLabel = rangeLabel,
                                isCostMode = metricMode == UsageMetricMode.COST,
                            )
                        }
                        // 1. 仅当默认账号余量告急 (<30%) 时亮出预警条；日常余量已内嵌于「配额」Tab 徽章中
                        if (defaultAccount != null && defaultMinQuotaFraction != null && defaultMinQuotaFraction < 0.30) {
                            DefaultAccountQuotaStrip(
                                account = defaultAccount,
                                cardBg = cardBg,
                                cardBorder = cardBorder,
                                palette = palette,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTab = UsageMainTab.QUOTA
                                },
                            )
                        }

                        // P2-1: 可折叠周期回顾卡（峰值日 / 主力模型 / 缓存省钱，支持一键复制）
                        if (periodRecap != null) {
                            UsagePeriodRecapCard(
                                recap = periodRecap,
                                isCostMode = metricMode == UsageMetricMode.COST,
                                cardBg = cardBg,
                                cardBorder = cardBorder,
                                palette = palette,
                            )
                        }

                        // 2. Time Range + Daily Average Pill (Unified Onyx Monochrome)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, CircleShape)
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                listOf("24h" to "24h", "7d" to "7天", "30d" to "30天", "90d" to "90天").forEach { (key, label) ->
                                    val selected = selectedRangeKey == key
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (selected) palette.selected else Color.Transparent)
                                            .then(
                                                if (selected) Modifier.border(0.75.dp, palette.hairline, CircleShape) else Modifier,
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                store.fetchUsageStats(usageRangeKeyToDays(key), usageScope)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) palette.foreground else palette.mutedText,
                                        )
                                    }
                                }
                            }

                            if (periodRecap != null) {
                                val avgText = if (metricMode == UsageMetricMode.COST) {
                                    "日均 ${formatUsageUsd(periodRecap.avgDailyCostUsd)}"
                                } else {
                                    "日均 ${formatUsageTokens(periodRecap.avgDailyTokens)}"
                                }
                                Text(
                                    text = avgText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                    ),
                                    color = palette.secondaryText,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.well)
                                        .border(0.75.dp, palette.hairline, CircleShape)
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }

                        // 3. Hero Card + Interactive Chart + 4-Part Composition
                        UsageHeroChartCard(
                            usageStats = usageStats,
                            dailyStats = dailyStats,
                            isHourly = isHourlySeries,
                            bucketSpanDays = bucketSpanDays,
                            selectedBarIndex = selectedBarIndex,
                            onSelectBar = { idx ->
                                if (idx != selectedBarIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedBarIndex = idx
                                }
                            },
                            metricMode = metricMode,
                            selectedRangeKey = selectedRangeKey,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            palette = palette,
                        )

                        // 4. Asymmetric Dual KPI Row (Gauge Ring + Value Card)
                        UsageAsymmetricKpiRow(
                            usageStats = usageStats,
                            allThreads = allThreads,
                            metricMode = metricMode,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            palette = palette,
                            onSwitchToCost = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeTab = UsageMainTab.COST
                            },
                        )

                        // 5. Breakdown Card (Model / Channel / Thread)
                        UsageBreakdownCard(
                            usageStats = usageStats,
                            allThreads = allThreads,
                            threadsById = threadsById,
                            groupBy = groupBy,
                            metricMode = metricMode,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            palette = palette,
                            onSelectGroupBy = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                groupBy = it
                            },
                            onOpenThread = { tid ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenThread(tid)
                            },
                        )
                    } else {
                        // QUOTA TAB: Onyx Live Status Strip + Account Quota Cards
                        var claimingResetId by remember { mutableStateOf<String?>(null) }
                        val context = androidx.compose.ui.platform.LocalContext.current
                        UsageQuotaTabContent(
                            accounts = orderedAgyAccounts,
                            refreshingAll = state.agyQuotaRefreshingAll,
                            refreshingIds = state.agyQuotaRefreshingIds,
                            refreshIntervalMinutes = state.agyQuotaRefreshIntervalMinutes,
                            claimingResetId = claimingResetId,
                            nowMs = liveClockMs,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            palette = palette,
                            onRefreshAccount = { id ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    store.loadAgyQuotas(accountId = id, force = true)
                                    liveClockMs = System.currentTimeMillis()
                                }
                            },
                            onClaimBankedReset = { reset ->
                                if (claimingResetId != null) return@UsageQuotaTabContent
                                claimingResetId = reset.resetId
                                scope.launch {
                                    val creds = store.currentCreds()
                                    if (creds == null) {
                                        claimingResetId = null
                                        return@launch
                                    }
                                    runCatching {
                                        store.api.claimAgyBankedQuotaReset(creds, reset.resetId)
                                    }.onSuccess {
                                        android.widget.Toast.makeText(
                                            context,
                                            "已使用「${reset.displayLabel}」刷新配额",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                        store.loadAgyQuotas(force = true)
                                        liveClockMs = System.currentTimeMillis()
                                    }.onFailure { err ->
                                        android.widget.Toast.makeText(
                                            context,
                                            err.message ?: "领取额度重置券失败",
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                    claimingResetId = null
                                }
                            },
                            onUpdateRefreshInterval = { minutes ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.updateAgyQuotaRefreshInterval(minutes) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageSlidingTabs(
    activeTab: UsageMainTab,
    accountCount: Int,
    defaultMinQuotaFraction: Double? = null,
    onSelect: (UsageMainTab) -> Unit,
    cardBorder: Color,
    palette: KeyCodePalette,
    modifier: Modifier = Modifier,
) {
    val activeIndex = when (activeTab) {
        UsageMainTab.COST -> 0
        UsageMainTab.TOKENS -> 1
        UsageMainTab.QUOTA -> 2
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.well)
            .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / 3
        val segmentWidthPx = with(LocalDensity.current) { segmentWidth.toPx() }
        val thumbIndexState = animateFloatAsState(
            targetValue = activeIndex.toFloat(),
            animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
            label = "usage-seg-offset",
        )
        Box(
            modifier = Modifier
                .width(segmentWidth)
                .height(36.dp)
                .graphicsLayer {
                    translationX = thumbIndexState.value * segmentWidthPx
                }
                .clip(RoundedCornerShape(11.dp))
                .background(palette.selected)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onSelect(UsageMainTab.COST) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "费用",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (activeTab == UsageMainTab.COST) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = if (activeTab == UsageMainTab.COST) palette.foreground else palette.mutedText,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onSelect(UsageMainTab.TOKENS) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Tokens",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (activeTab == UsageMainTab.TOKENS) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = if (activeTab == UsageMainTab.TOKENS) palette.foreground else palette.mutedText,
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onSelect(UsageMainTab.QUOTA) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "配额",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (activeTab == UsageMainTab.QUOTA) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = if (activeTab == UsageMainTab.QUOTA) palette.foreground else palette.mutedText,
                )
                if (defaultMinQuotaFraction != null) {
                    Spacer(Modifier.width(5.dp))
                    val qColor = quotaLevelColor(defaultMinQuotaFraction, palette)
                    Text(
                        text = formatQuotaPercent(defaultMinQuotaFraction),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = qColor,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(qColor.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                } else if (accountCount > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$accountCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        ),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accentSoft)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UsagePeriodRecapCard(
    recap: UsagePeriodRecap,
    isCostMode: Boolean,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
) {
    var expanded by remember(recap.rangeLabel) { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val codeFont = dev.keycode.app.ui.theme.LocalCodeFontFamily.current
    val shape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .border(0.75.dp, cardBorder, shape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                expanded = !expanded
            }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "${recap.rangeLabel}用量回顾",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                    color = palette.foreground,
                    maxLines = 1,
                )
                val summaryLine = buildString {
                    if (!recap.peakLabel.isNullOrBlank()) {
                        append("峰值 ${recap.peakLabel}")
                    }
                    if (!recap.topModelName.isNullOrBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append("主力 ${recap.topModelName}")
                        if (recap.topModelSharePercent > 0) append(" ${recap.topModelSharePercent}%")
                    }
                    if (recap.cacheSavedUsd >= 0.01) {
                        if (isNotEmpty()) append(" · ")
                        append("缓存省 ${formatUsageUsd(recap.cacheSavedUsd)}")
                    }
                }.ifBlank { "活跃 ${recap.activeDays} 天 · 点击查看周期摘要" }
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起回顾" else "展开回顾",
                tint = palette.mutedText,
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(thickness = 0.75.dp, color = palette.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.well)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("活跃天数 / 日均", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        Text(
                            text = "${recap.activeDays} 天 · " + if (isCostMode) {
                                formatUsageUsd(recap.avgDailyCostUsd)
                            } else {
                                formatUsageTokens(recap.avgDailyTokens)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontFamily = codeFont),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.well)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("峰值日", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        val peakVal = if (isCostMode) formatUsageUsd(recap.peakCostUsd) else formatUsageTokens(recap.peakTokens)
                        Text(
                            text = "${recap.peakLabel ?: "—"} · $peakVal",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontFamily = codeFont),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "缓存命中 ${recap.cacheHitRatePercent}% · 累计节省 ${formatUsageUsd(recap.cacheSavedUsd)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accentSoft)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                clipboard.setText(AnnotatedString(formatUsageRecapShareText(recap)))
                                Toast.makeText(context, "已复制周期用量摘要", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制摘要",
                            tint = palette.accent,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "复制摘要",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DefaultAccountQuotaStrip(
    account: AgyAccountInfo,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onClick: () -> Unit,
) {
    val minFrac = minAgyQuotaFraction(account.quota)
    val ringColor = minFrac?.let { quotaLevelColor(it, palette) } ?: palette.accent
    val summary = summarizeAgyAccountQuota(account.quota) ?: "点击查看多账号实时余量"
    val nextReset = remember(account.quota) {
        account.quota?.groups
            ?.flatMap { it.buckets }
            ?.minByOrNull { it.remainingFraction }
            ?.let { formatQuotaResetCountdown(it.resetTime) }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(cardBg)
            .border(0.75.dp, cardBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        MiniCircularGauge(
            fraction = (minFrac ?: 0.0).toFloat(),
            label = minFrac?.let { formatQuotaPercent(it) } ?: "—",
            color = ringColor,
            trackColor = palette.cardAlt,
            textColor = ringColor,
            size = 38.dp,
            strokeWidth = 3.5.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = account.displayName(),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                account.quota?.planTier?.takeIf { it.isNotBlank() }?.let { tier ->
                    TierBadge(tier = tier, palette = palette)
                }
            }
            Text(
                text = if (nextReset != null) "$summary · $nextReset" else summary,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "查看账号额度",
            tint = palette.mutedText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun UsageHeroChartCard(
    usageStats: UsageResponse?,
    dailyStats: List<UsageDailyStat>,
    isHourly: Boolean,
    bucketSpanDays: Int,
    selectedBarIndex: Int,
    onSelectBar: (Int) -> Unit,
    metricMode: UsageMetricMode,
    selectedRangeKey: String,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
) {
    val haptic = LocalHapticFeedback.current
    val isCost = metricMode == UsageMetricMode.COST
    val totalCost = usageStats?.totalCostUsd ?: 0.0
    val subCost = usageStats?.subscriptionCostUsd ?: 0.0
    val apiCost = usageStats?.apiPaidCostUsd ?: 0.0
    val cacheSavedUsd = usageStats?.cacheSavedUsd ?: 0.0
    val totalProcessed = usageStats?.totalProcessed ?: 0L
    val activeDays = usageStats?.activeDays ?: 0

    val peakDaily = remember(dailyStats, isCost) {
        if (isCost) {
            dailyStats.maxOfOrNull { it.cost } ?: 0.0
        } else {
            (dailyStats.maxOfOrNull { it.total } ?: 0L).toDouble()
        }
    }
    val avgDaily = remember(dailyStats, isCost) {
        val active = dailyStats.filter { if (isCost) it.cost > 0.0 else it.total > 0L }
        if (active.isEmpty()) 0.0
        else if (isCost) active.sumOf { it.cost } / active.size
        else active.sumOf { it.total }.toDouble() / active.size
    }

    val safeSelectedIdx = selectedBarIndex.coerceIn(0, (dailyStats.lastIndex).coerceAtLeast(0))
    val selectedDay = dailyStats.getOrNull(safeSelectedIdx)
    val darkHero = palette.canvas.luminance() < 0.18f
    val chartCacheReadColor = palette.success
    val chartInputColor = if (darkHero) UsageDarkInputBlue else palette.accent
    val chartCacheWriteColor = if (darkHero) UsageDarkCacheWriteViolet else UsageAccentCyan
    val chartOutputColor = palette.warning
    val chartThinkingColor = if (darkHero) UsageDarkCacheWriteViolet else UsageAccentViolet

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(cardBg)
            .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        UsageHeroHeaderRow(
            isCost = isCost,
            totalCost = totalCost,
            subCost = subCost,
            apiCost = apiCost,
            cacheSavedUsd = cacheSavedUsd,
            totalProcessed = totalProcessed,
            activeDays = activeDays,
            cardBorder = cardBorder,
            palette = palette,
        )

        // Interactive Selected-Day Readout Bar
        if (selectedDay != null && peakDaily > 0.0) {
            val shortDate = formatUsageBucketLabel(selectedDay.date, isHourly = isHourly, compactAxis = false)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = 0.78f))
                    .border(0.5.dp, cardBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = shortDate,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = if (isCost) palette.warning else palette.accent,
                )
                val detailText = if (isCost) {
                    if (selectedDay.cost <= 0.0) {
                        "无消耗"
                    } else {
                        buildString {
                            append("消耗 ${formatUsageUsd(selectedDay.cost)}")
                            if (selectedDay.outputCost > 0.0) append(" · 输出 ${formatUsageUsd(selectedDay.outputCost)}")
                            if (selectedDay.cacheSavedCost > 0.0) append(" · 省 ${formatUsageUsd(selectedDay.cacheSavedCost)}")
                        }
                    }
                } else {
                    if (selectedDay.total <= 0L) {
                        "无消耗"
                    } else {
                        val denom = selectedDay.input + selectedDay.cached
                        val dayCachePct = if (denom > 0L) (selectedDay.cached * 100.0 / denom) else 0.0
                        buildString {
                            append("总量 ${formatUsageTokens(selectedDay.total)}")
                            if (denom > 0L) append(String.format(Locale.US, " · 缓存 %.0f%%", dayCachePct))
                        }
                    }
                }
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        UsageHeroInteractivePlot(
            dailyStats = dailyStats,
            isCost = isCost,
            isHourly = isHourly,
            bucketSpanDays = bucketSpanDays,
            peakDaily = peakDaily,
            avgDaily = avgDaily,
            safeSelectedIdx = safeSelectedIdx,
            onSelectBar = onSelectBar,
            metricMode = metricMode,
            selectedRangeKey = selectedRangeKey,
            darkHero = darkHero,
            chartCacheReadColor = chartCacheReadColor,
            chartInputColor = chartInputColor,
            chartCacheWriteColor = chartCacheWriteColor,
            chartOutputColor = chartOutputColor,
            chartThinkingColor = chartThinkingColor,
            cardBorder = cardBorder,
            palette = palette,
        )

        UsageHeroCompositionFooter(
            usageStats = usageStats,
            isCost = isCost,
            chartCacheReadColor = chartCacheReadColor,
            chartInputColor = chartInputColor,
            chartCacheWriteColor = chartCacheWriteColor,
            chartOutputColor = chartOutputColor,
            chartThinkingColor = chartThinkingColor,
            palette = palette,
        )
    }
}

@Composable
private fun UsageHeroHeaderRow(
    isCost: Boolean,
    totalCost: Double,
    subCost: Double,
    apiCost: Double,
    cacheSavedUsd: Double,
    totalProcessed: Long,
    activeDays: Int,
    cardBorder: Color,
    palette: KeyCodePalette,
) {
    // Hero Header
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = if (isCost) "模型真实等价消耗（按官方单价）" else "周期处理 Token 总量",
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedText,
            )
            if (isCost) {
                val (intPart, decPart) = splitUsdDisplay(totalCost)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "$",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText,
                        modifier = Modifier.padding(bottom = 3.dp, end = 1.dp),
                    )
                    Text(
                        text = intPart,
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 34.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            letterSpacing = (-1).sp,
                        ),
                        color = palette.foreground,
                    )
                    Text(
                        text = decPart,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            } else {
                val (numPart, unitPart) = splitTokenDisplay(totalProcessed)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = numPart,
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 34.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            letterSpacing = (-1).sp,
                        ),
                        color = palette.foreground,
                    )
                    if (unitPart.isNotEmpty()) {
                        Text(
                            text = unitPart,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = palette.mutedText,
                            modifier = Modifier.padding(start = 3.dp, bottom = 4.dp),
                        )
                    }
                }
            }
        }

        // Right Delta / Savings Pill
        val badgeText = when {
            isCost && cacheSavedUsd > 0.0 -> "缓存省 ${formatUsageUsd(cacheSavedUsd)}"
            activeDays > 0 -> "$activeDays 活跃天"
            else -> "暂无记录"
        }
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
            ),
            color = if (isCost && cacheSavedUsd > 0.0) palette.success else palette.accent,
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (isCost && cacheSavedUsd > 0.0) palette.success.copy(alpha = 0.14f) else palette.accentSoft,
                )
                .padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }

    // Subscription vs Pay-As-You-Go split pills in Cost mode
    if (isCost && (subCost > 0.0 || apiCost > 0.0)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SplitDotChip(
                dotColor = palette.accent,
                label = "订阅等价 ${formatUsageUsd(subCost)}",
                palette = palette,
                borderColor = cardBorder,
            )
            SplitDotChip(
                dotColor = palette.success,
                label = "按量实付 ${formatUsageUsd(apiCost)}",
                palette = palette,
                borderColor = cardBorder,
            )
        }
    }

}

@Composable
private fun UsageHeroInteractivePlot(
    dailyStats: List<UsageDailyStat>,
    isCost: Boolean,
    isHourly: Boolean,
    bucketSpanDays: Int,
    peakDaily: Double,
    avgDaily: Double,
    safeSelectedIdx: Int,
    onSelectBar: (Int) -> Unit,
    metricMode: UsageMetricMode,
    selectedRangeKey: String,
    darkHero: Boolean,
    chartCacheReadColor: Color,
    chartInputColor: Color,
    chartCacheWriteColor: Color,
    chartOutputColor: Color,
    chartThinkingColor: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
) {
    val haptic = LocalHapticFeedback.current
    // Interactive Stacked Bar / Area Trend Chart with Average Line
    if (dailyStats.isEmpty() || peakDaily <= 0.0) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "当前时间范围内暂无历史用量记录，对话后自动生成趋势。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        }
    } else {
        var chartStyle by remember { mutableStateOf(UsageChartStyle.BAR) }
        val chartScale = remember(peakDaily, avgDaily) { computeUsageChartScale(peakDaily, avgDaily) }
        val avgColor = if (isCost) palette.warning else palette.accent
        val avgPrefix = when {
            isHourly -> "时均"
            bucketSpanDays > 1 -> "${bucketSpanDays}日均"
            else -> "日均"
        }
        val avgText = if (isCost) formatUsageUsd(avgDaily) else formatUsageTokens(avgDaily.toLong())
        val peakText = if (isCost) formatUsageUsd(chartScale.peak) else formatUsageTokens(chartScale.peak.toLong())
        val midText = if (isCost) formatUsageUsd(chartScale.mid) else formatUsageTokens(chartScale.mid.toLong())
        val chartReveal = remember { Animatable(1f) }
        LaunchedEffect(dailyStats, metricMode, chartStyle) {
            chartReveal.snapTo(0.08f)
            chartReveal.animateTo(1f, tween(durationMillis = 340, easing = FastOutSlowInEasing))
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Chart Toolbar: Style Toggle + Peak/Average Readouts
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.cardAlt.copy(alpha = 0.88f))
                        .border(0.5.dp, cardBorder, CircleShape)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(UsageChartStyle.BAR to "柱状", UsageChartStyle.AREA to "趋势").forEach { (style, label) ->
                        val selected = chartStyle == style
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) palette.card else Color.Transparent)
                                .clickable {
                                    if (chartStyle != style) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        chartStyle = style
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 3.5.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (selected) palette.foreground else palette.mutedText,
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "峰值 $peakText",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText,
                    )
                    if (avgDaily > 0.0) {
                        Text(
                            text = "$avgPrefix $avgText",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = avgColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(avgColor.copy(alpha = 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                // Left Y-axis ticks (aligned cleanly outside the plot width)
                Column(
                    modifier = Modifier
                        .width(44.dp)
                        .height(148.dp)
                        .padding(top = 6.dp, bottom = 2.dp, end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = peakText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                    Text(
                        text = midText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                    Text(
                        text = "0",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = palette.mutedText.copy(alpha = 0.65f),
                        maxLines = 1,
                    )
                }

                val gridColor = palette.separator.copy(alpha = 0.45f)
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(148.dp)
                        .pointerInput(dailyStats.size) {
                            detectTapGestures { offset ->
                                if (dailyStats.isNotEmpty() && size.width > 0) {
                                    val idx = ((offset.x / size.width) * dailyStats.size)
                                        .toInt()
                                        .coerceIn(0, dailyStats.lastIndex)
                                    onSelectBar(idx)
                                }
                            }
                        }
                        .pointerInput(dailyStats.size) {
                            detectHorizontalDragGestures { change, _ ->
                                if (dailyStats.isNotEmpty() && size.width > 0) {
                                    val idx = ((change.position.x / size.width) * dailyStats.size)
                                        .toInt()
                                        .coerceIn(0, dailyStats.lastIndex)
                                    onSelectBar(idx)
                                }
                            }
                        },
                ) {
                    val topPad = 14.dp.toPx()
                    val bottomPad = 4.dp.toPx()
                    val baselineY = size.height - bottomPad
                    val usableH = (baselineY - topPad).coerceAtLeast(1f)
                    val reveal = chartReveal.value.coerceIn(0f, 1f)

                    // Gridlines: 100%, 50%, 0%
                    val dashGrid = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    drawLine(gridColor.copy(alpha = 0.35f), Offset(0f, topPad), Offset(size.width, topPad), 0.65.dp.toPx(), pathEffect = dashGrid)
                    drawLine(gridColor, Offset(0f, topPad + usableH * 0.5f), Offset(size.width, topPad + usableH * 0.5f), 0.7.dp.toPx(), pathEffect = dashGrid)
                    drawLine(gridColor.copy(alpha = 0.8f), Offset(0f, baselineY), Offset(size.width, baselineY), 0.85.dp.toPx())

                    // Average dashed rule
                    chartScale.avgRatio?.let { ratio ->
                        val avgY = baselineY - usableH * ratio
                        drawLine(
                            color = avgColor.copy(alpha = 0.58f),
                            start = Offset(0f, avgY),
                            end = Offset(size.width, avgY),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f), 0f),
                        )
                    }

                    val count = dailyStats.size.coerceAtLeast(1)
                    val slotW = size.width / count

                    // Active selection highlight lane + hairline crosshair
                    val selCenterX = safeSelectedIdx * slotW + slotW / 2f
                    val laneW = slotW.coerceAtMost(28.dp.toPx())
                    drawRoundRect(
                        color = avgColor.copy(alpha = if (darkHero) 0.11f else 0.08f),
                        topLeft = Offset(selCenterX - laneW / 2f, topPad * 0.5f),
                        size = Size(laneW, baselineY - topPad * 0.5f),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                    drawLine(
                        color = avgColor.copy(alpha = 0.35f),
                        start = Offset(selCenterX, topPad * 0.5f),
                        end = Offset(selCenterX, baselineY),
                        strokeWidth = 0.8.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f),
                    )

                    if (chartStyle == UsageChartStyle.BAR) {
                        val barW = (slotW * 0.60f).coerceAtMost(22.dp.toPx()).coerceAtLeast(4.dp.toPx())
                        val segGap = 1.dp.toPx()
                        dailyStats.forEachIndexed { i, day ->
                            val value = if (isCost) day.cost else day.total.toDouble()
                            val isSelected = i == safeSelectedIdx
                            val x = i * slotW + (slotW - barW) / 2f
                            if (value <= 0.0) {
                                if (isSelected) {
                                    drawCircle(
                                        color = avgColor,
                                        radius = 2.6.dp.toPx(),
                                        center = Offset(x + barW / 2f, baselineY - 2.dp.toPx()),
                                    )
                                }
                                return@forEachIndexed
                            }
                            val alpha = if (isSelected) 1f else if (darkHero) 0.60f else 0.48f
                            val ratio = (value / peakDaily).toFloat().coerceIn(0.06f, 1f)
                            val totalH = (usableH * ratio * reveal).coerceAtLeast(4.dp.toPx())
                            val topY = baselineY - totalH

                            val barClip = Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        left = x,
                                        top = topY,
                                        right = x + barW,
                                        bottom = baselineY,
                                        topLeftCornerRadius = CornerRadius(5.dp.toPx()),
                                        topRightCornerRadius = CornerRadius(5.dp.toPx()),
                                        bottomLeftCornerRadius = CornerRadius(2.dp.toPx()),
                                        bottomRightCornerRadius = CornerRadius(2.dp.toPx()),
                                    ),
                                )
                            }

                            clipPath(barClip) {
                                if (isCost) {
                                    val sumParts = day.inputCost + day.cacheReadCost + day.cacheWriteCost + day.outputCost
                                    if (sumParts <= 0.0) {
                                        drawRect(chartOutputColor.copy(alpha = alpha), Offset(x, topY), Size(barW, totalH))
                                    } else {
                                        val cacheH = totalH * ((day.cacheReadCost + day.cacheWriteCost) / sumParts).toFloat()
                                        val inH = totalH * (day.inputCost / sumParts).toFloat()
                                        val outH = (totalH - cacheH - inH).coerceAtLeast(0f)
                                        var y = baselineY
                                        if (cacheH > 0.5f) {
                                            y -= cacheH
                                            val drawH = (cacheH - if (inH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                            drawRect(chartCacheReadColor.copy(alpha = alpha), Offset(x, y + (cacheH - drawH)), Size(barW, drawH))
                                        }
                                        if (inH > 0.5f) {
                                            y -= inH
                                            val drawH = (inH - if (outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                            drawRect(chartInputColor.copy(alpha = alpha), Offset(x, y + (inH - drawH)), Size(barW, drawH))
                                        }
                                        if (outH > 0.5f) {
                                            y -= outH
                                            drawRect(chartOutputColor.copy(alpha = alpha), Offset(x, y), Size(barW, outH))
                                        }
                                    }
                                } else {
                                    val denom = day.total.coerceAtLeast(1L).toFloat()
                                    val caH = totalH * (day.cached.toFloat() / denom)
                                    val inH = totalH * ((day.input + day.cacheWrite).toFloat() / denom)
                                    val thH = totalH * (day.thinking.toFloat() / denom)
                                    val outH = (totalH - caH - inH - thH).coerceAtLeast(0f)
                                    var y = baselineY
                                    if (caH > 0.5f) {
                                        y -= caH
                                        val drawH = (caH - if (inH > 0.5f || thH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                        drawRect(chartCacheReadColor.copy(alpha = alpha), Offset(x, y + (caH - drawH)), Size(barW, drawH))
                                    }
                                    if (inH > 0.5f) {
                                        y -= inH
                                        val drawH = (inH - if (thH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                        drawRect(chartInputColor.copy(alpha = alpha), Offset(x, y + (inH - drawH)), Size(barW, drawH))
                                    }
                                    if (thH > 0.5f) {
                                        y -= thH
                                        val drawH = (thH - if (outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                        drawRect(chartThinkingColor.copy(alpha = alpha), Offset(x, y + (thH - drawH)), Size(barW, drawH))
                                    }
                                    if (outH > 0.5f) {
                                        y -= outH
                                        drawRect(chartOutputColor.copy(alpha = alpha), Offset(x, y), Size(barW, outH))
                                    }
                                }
                            }

                            if (isSelected) {
                                drawCircle(
                                    color = avgColor,
                                    radius = 2.6.dp.toPx(),
                                    center = Offset(x + barW / 2f, (topY - 6.dp.toPx()).coerceAtLeast(3.dp.toPx())),
                                )
                            }
                        }
                    } else {
                        // Smooth Area Trend Curve
                        val points = dailyStats.mapIndexed { i, day ->
                            val value = if (isCost) day.cost else day.total.toDouble()
                            val ratio = if (value > 0.0) (value / peakDaily).toFloat().coerceIn(0f, 1f) else 0f
                            val py = baselineY - usableH * ratio * reveal
                            Offset(i * slotW + slotW / 2f, py)
                        }
                        if (points.size == 1) {
                            val p = points.first()
                            drawLine(
                                color = avgColor,
                                start = Offset((p.x - 18.dp.toPx()).coerceAtLeast(0f), p.y),
                                end = Offset((p.x + 18.dp.toPx()).coerceAtMost(size.width), p.y),
                                strokeWidth = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        } else if (points.size >= 2) {
                            val linePath = Path().apply {
                                moveTo(points.first().x, points.first().y)
                                for (i in 0 until points.lastIndex) {
                                    val p0 = points[i]
                                    val p1 = points[i + 1]
                                    val midX = (p0.x + p1.x) * 0.5f
                                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                                }
                            }
                            val fillPath = Path().apply {
                                addPath(linePath)
                                lineTo(points.last().x, baselineY)
                                lineTo(points.first().x, baselineY)
                                close()
                            }
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(avgColor.copy(alpha = 0.34f), avgColor.copy(alpha = 0.02f)),
                                    startY = topPad,
                                    endY = baselineY,
                                ),
                            )
                            drawPath(
                                path = linePath,
                                color = avgColor,
                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                        points.forEachIndexed { idx, pt ->
                            if (idx != safeSelectedIdx) {
                                drawCircle(
                                    color = avgColor.copy(alpha = 0.52f),
                                    radius = 2.dp.toPx(),
                                    center = pt,
                                )
                            }
                        }
                        points.getOrNull(safeSelectedIdx)?.let { activePt ->
                            drawCircle(color = avgColor.copy(alpha = 0.24f), radius = 7.dp.toPx(), center = activePt)
                            drawCircle(color = avgColor, radius = 4.2.dp.toPx(), center = activePt)
                            drawCircle(color = palette.card, radius = 2.dp.toPx(), center = activePt)
                        }
                    }
                }
            }

            // X-axis labels aligned directly under plot area
            if (dailyStats.size <= 7) {
                Row(modifier = Modifier.fillMaxWidth().padding(start = 44.dp)) {
                    dailyStats.forEachIndexed { idx, day ->
                        Text(
                            text = formatUsageBucketLabel(day.date, isHourly = isHourly, compactAxis = true),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                fontSize = 10.sp,
                                fontWeight = if (idx == safeSelectedIdx) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (idx == safeSelectedIdx) palette.foreground else palette.mutedText,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 44.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatUsageBucketLabel(dailyStats.firstOrNull()?.date ?: selectedRangeKey, isHourly = isHourly, compactAxis = true),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, fontSize = 10.sp),
                        color = palette.mutedText,
                    )
                    Text(
                        text = formatUsageBucketLabel(dailyStats[dailyStats.size / 2].date, isHourly = isHourly, compactAxis = true),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, fontSize = 10.sp),
                        color = palette.mutedText,
                    )
                    Text(
                        text = formatUsageBucketLabel(dailyStats.last().date, isHourly = isHourly, compactAxis = true),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, fontSize = 10.sp),
                        color = palette.mutedText,
                    )
                }
            }
        }
    }

}

@Composable
private fun UsageHeroCompositionFooter(
    usageStats: UsageResponse?,
    isCost: Boolean,
    chartCacheReadColor: Color,
    chartInputColor: Color,
    chartCacheWriteColor: Color,
    chartOutputColor: Color,
    chartThinkingColor: Color,
    palette: KeyCodePalette,
) {
    // 4-Part Composition Ribbon + 2x2 Legend
    if (isCost) {
        val cOut = usageStats?.totalOutputCostUsd ?: 0.0
        val cIn = usageStats?.totalInputCostUsd ?: 0.0
        val cCa = usageStats?.totalCacheReadCostUsd ?: 0.0
        val cCw = usageStats?.totalCacheWriteCostUsd ?: 0.0
        val cSum = cOut + cIn + cCa + cCw
        if (cSum > 0.0) {
            CompositionRibbon(
                parts = listOf(
                    cOut.toFloat() to chartOutputColor,
                    cIn.toFloat() to chartInputColor,
                    cCa.toFloat() to chartCacheReadColor,
                    cCw.toFloat() to chartCacheWriteColor,
                ),
                trackColor = palette.cardAlt,
            )
            LegendTwoByTwo(
                items = listOf(
                    Triple("输出与思考", formatUsageUsd(cOut), chartOutputColor),
                    Triple("新输入费", formatUsageUsd(cIn), chartInputColor),
                    Triple("缓存读费", formatUsageUsd(cCa), chartCacheReadColor),
                    Triple("缓存写费", formatUsageUsd(cCw), chartCacheWriteColor),
                ),
                palette = palette,
            )
        }
    } else {
        val tCa = usageStats?.totalCached ?: 0L
        val tIn = (usageStats?.totalInput ?: 0L) + (usageStats?.totalCacheWrite ?: 0L)
        val tTh = usageStats?.totalThinking ?: 0L
        val tOut = (usageStats?.totalResponse?.takeIf { it > 0L } ?: ((usageStats?.totalOutput ?: 0L) - tTh)).coerceAtLeast(0L)
        val tSum = tCa + tIn + tTh + tOut
        if (tSum > 0L) {
            CompositionRibbon(
                parts = listOf(
                    tCa.toFloat() to chartCacheReadColor,
                    tIn.toFloat() to chartInputColor,
                    tTh.toFloat() to chartThinkingColor,
                    tOut.toFloat() to chartOutputColor,
                ),
                trackColor = palette.cardAlt,
            )
            LegendTwoByTwo(
                items = listOf(
                    Triple("缓存读", formatUsageTokens(tCa), chartCacheReadColor),
                    Triple("新输入", formatUsageTokens(tIn), chartInputColor),
                    Triple("思考", formatUsageTokens(tTh), chartThinkingColor),
                    Triple("输出", formatUsageTokens(tOut), chartOutputColor),
                ),
                palette = palette,
            )
        }
    }
}

@Composable
private fun UsageAsymmetricKpiRow(
    usageStats: UsageResponse?,
    allThreads: List<ThreadSummary>,
    metricMode: UsageMetricMode,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onSwitchToCost: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isCost = metricMode == UsageMetricMode.COST
    val totalCost = usageStats?.totalCostUsd ?: 0.0
    val cacheSavedUsd = usageStats?.cacheSavedUsd ?: 0.0
    val noCacheUsd = totalCost + cacheSavedUsd
    val cacheSavePct = if (noCacheUsd > 0.0) ((cacheSavedUsd / noCacheUsd) * 100.0).coerceIn(0.0, 100.0) else 0.0

    val cacheHitRate = remember(usageStats, allThreads) {
        val u = usageStats
        when {
            u != null && (u.totalInput + u.totalCached) > 0L -> u.overallCacheHitRate.coerceIn(0.0, 100.0)
            else -> allThreads.map { it.cacheHitRate }.filter { it > 0.0 }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left (wider): Gauge Ring KPI
        Column(
            modifier = Modifier
                .weight(1.16f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(cardBg)
                .border(0.75.dp, cardBorder, RoundedCornerShape(20.dp))
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isCost) "Prompt 缓存省钱率" else "综合缓存命中",
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedText,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val ringPct = if (isCost) cacheSavePct else cacheHitRate
                MiniCircularGauge(
                    fraction = (ringPct / 100.0).toFloat(),
                    label = "${ringPct.roundToInt()}%",
                    color = palette.success,
                    trackColor = palette.cardAlt,
                    textColor = palette.foreground,
                    size = 46.dp,
                    strokeWidth = 4.2.dp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isCost) formatUsageUsd(cacheSavedUsd) else String.format(Locale.US, "%.1f%%", cacheHitRate),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            fontSize = 20.sp,
                        ),
                        color = palette.success,
                        maxLines = 1,
                    )
                    Text(
                        text = if (isCost) {
                            if (noCacheUsd > 0.0) "无缓存需 ${formatUsageUsd(noCacheUsd)}" else "暂无缓存节省"
                        } else {
                            "省 ${formatUsageTokens(usageStats?.totalCached ?: 0L)} 输入"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Right: Subscription Equivalent Value (Cost mode) OR Clickable Real Model Cost (Token mode)
        Column(
            modifier = Modifier
                .weight(0.84f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(cardBg)
                .border(0.75.dp, cardBorder, RoundedCornerShape(20.dp))
                .then(if (!isCost) Modifier.clickable(onClick = onSwitchToCost) else Modifier)
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isCost) "订阅抵扣价值" else "模型真实消耗 ›",
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedText,
                maxLines = 1,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isCost) {
                        formatUsageUsd(usageStats?.subscriptionCostUsd ?: 0.0)
                    } else {
                        formatUsageUsd(totalCost)
                    },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        fontSize = 21.sp,
                    ),
                    color = if (isCost) palette.foreground else palette.warning,
                    maxLines = 1,
                )
                Text(
                    text = if (isCost) {
                        "实付按量 ${formatUsageUsd(usageStats?.apiPaidCostUsd ?: 0.0)}"
                    } else {
                        if (cacheSavedUsd > 0.0) "缓存已省 ${formatUsageUsd(cacheSavedUsd)}" else "按官方单价折算"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun UsageBreakdownCard(
    usageStats: UsageResponse?,
    allThreads: List<ThreadSummary>,
    threadsById: Map<String, ThreadSummary>,
    groupBy: UsageGroupBy,
    metricMode: UsageMetricMode,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onSelectGroupBy: (UsageGroupBy) -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isCost = metricMode == UsageMetricMode.COST

    val rows = remember(usageStats, groupBy, isCost, allThreads, threadsById, palette) {
        val totalCost = (usageStats?.totalCostUsd ?: 0.0).coerceAtLeast(0.0001)
        when (groupBy) {
            UsageGroupBy.MODEL -> {
                val list = usageStats?.models.orEmpty()
                    .filter { it.totalTokens > 0L || it.costUsd > 0.0 }
                    .let { models ->
                        if (isCost) models.sortedWith(compareByDescending<dev.keycode.app.data.UsageModelStat> { it.costUsd }.thenByDescending { it.totalTokens })
                        else models.sortedByDescending { it.totalTokens }
                    }
                list.take(8).mapIndexed { idx, m ->
                    val (c1, c2) = segmentGradient(idx, m.provider, palette)
                    val pct = if (isCost && usageStats != null && usageStats.totalCostUsd > 0.0) {
                        (m.costUsd / totalCost * 100.0).coerceIn(0.0, 100.0)
                    } else {
                        m.percentage.coerceIn(0.0, 100.0)
                    }
                    val leftMeta = if (isCost) {
                        buildString {
                            if (m.pricingKnown && (m.inputPerMillion > 0.0 || m.outputPerMillion > 0.0)) {
                                append("单价 $${fmtRate(m.inputPerMillion)}/$${fmtRate(m.outputPerMillion)}")
                            } else {
                                append(formatProviderDisplayName(m.provider))
                            }
                            if (m.cacheSavedUsd > 0.0) append(" · 省 ${formatUsageUsd(m.cacheSavedUsd)}")
                        }
                    } else {
                        buildString {
                            append(formatProviderDisplayName(m.provider))
                            if (m.cacheHitRate > 0.0) append(String.format(Locale.US, " · 缓存 %.1f%%", m.cacheHitRate))
                        }
                    }
                    UsageBreakdownRow(
                        id = null,
                        title = m.modelId.substringAfterLast('/'),
                        leftMeta = leftMeta,
                        rightMeta = String.format(Locale.US, "%.1f%%", pct),
                        rightValue = if (isCost) formatUsageUsd(m.costUsd) else formatUsageTokens(m.totalTokens),
                        shareFraction = (pct / 100.0).toFloat().coerceIn(0.03f, 1f),
                        startColor = c1,
                        endColor = c2,
                        clickable = false,
                    )
                }
            }

            UsageGroupBy.CHANNEL -> {
                val list = usageStats?.providers.orEmpty()
                    .let { provs ->
                        if (isCost) provs.sortedByDescending { it.costUsd }
                        else provs.sortedByDescending { it.totalTokens }
                    }
                list.mapIndexed { idx, p ->
                    val (c1, c2) = segmentGradient(idx, p.name, palette)
                    val pct = if (isCost && usageStats != null && usageStats.totalCostUsd > 0.0) {
                        (p.costUsd / totalCost * 100.0).coerceIn(0.0, 100.0)
                    } else {
                        p.percentage.coerceIn(0.0, 100.0)
                    }
                    val labelSuffix = if (p.isSubscription) "（订阅等价）" else ""
                    val leftMeta = buildString {
                        append(if (p.isSubscription) "订阅额度抵扣" else "按量 API 计费")
                        if (isCost && p.cacheSavedUsd > 0.0) {
                            append(" · 缓存省 ${formatUsageUsd(p.cacheSavedUsd)}")
                        } else if (p.cacheHitRate > 0.0) {
                            append(String.format(Locale.US, " · 缓存 %.1f%%", p.cacheHitRate))
                        }
                    }
                    UsageBreakdownRow(
                        id = null,
                        title = formatProviderDisplayName(p.name) + labelSuffix,
                        leftMeta = leftMeta,
                        rightMeta = String.format(Locale.US, "%.1f%%", pct),
                        rightValue = if (isCost) formatUsageUsd(p.costUsd) else formatUsageTokens(p.totalTokens),
                        shareFraction = (pct / 100.0).toFloat().coerceIn(0.03f, 1f),
                        startColor = c1,
                        endColor = c2,
                        clickable = false,
                    )
                }
            }

            UsageGroupBy.THREAD -> {
                val fromUsage = usageStats?.threads.orEmpty()
                    .let { list ->
                        if (isCost) list.sortedByDescending { it.costUsd }
                        else list.sortedByDescending { it.totalTokens }
                    }
                    .take(8)
                val maxVal = if (isCost) {
                    (fromUsage.maxOfOrNull { it.costUsd } ?: 1.0).coerceAtLeast(0.0001)
                } else {
                    (fromUsage.maxOfOrNull { it.totalTokens } ?: 1L).coerceAtLeast(1L).toDouble()
                }
                if (fromUsage.isNotEmpty()) {
                    fromUsage.mapIndexed { idx, item ->
                        val live = threadsById[item.id]
                        val (c1, c2) = segmentGradient(idx, live?.engine ?: "", palette)
                        val share = if (isCost) (item.costUsd / maxVal) else (item.totalTokens.toDouble() / maxVal)
                        val leftMeta = buildList {
                            item.modelId.substringAfterLast('/').takeIf { it.isNotBlank() }?.let { add(it) }
                            if (isCost && item.cacheSavedUsd > 0.0) {
                                add("省 ${formatUsageUsd(item.cacheSavedUsd)}")
                            } else {
                                live?.contextPercent?.takeIf { it > 0.0 }?.let {
                                    add("窗口 ${formatCompactContextPercent(1, it)}")
                                }
                            }
                        }.ifEmpty { listOf("消耗 ${formatUsageTokens(item.totalTokens)}") }.joinToString(" · ")
                        val canOpen = !item.external && live != null
                        val rightActionLabel = when {
                            canOpen -> "打开 ›"
                            item.source == "agy_log" -> "本机日志"
                            else -> "已删除"
                        }
                        UsageBreakdownRow(
                            id = if (canOpen) item.id else null,
                            title = item.title.ifBlank { live?.title ?: "未命名会话" },
                            leftMeta = leftMeta,
                            rightMeta = rightActionLabel,
                            rightValue = if (isCost) formatUsageUsd(item.costUsd) else formatUsageTokens(item.totalTokens),
                            shareFraction = share.toFloat().coerceIn(0.04f, 1f),
                            startColor = c1,
                            endColor = c2,
                            clickable = canOpen,
                        )
                    }
                } else {
                    allThreads.filter { it.contextPercent > 0.0 }.sortedByDescending { it.contextPercent }.take(6).mapIndexed { idx, t ->
                        val (c1, c2) = segmentGradient(idx, t.engine, palette)
                        UsageBreakdownRow(
                            id = t.id,
                            title = t.title.ifBlank { "未命名会话" },
                            leftMeta = "窗口 ${formatCompactContextPercent(1, t.contextPercent)}",
                            rightMeta = "打开 ›",
                            rightValue = formatCompactContextPercent(1, t.contextPercent),
                            shareFraction = (t.contextPercent / 100.0).toFloat().coerceIn(0.04f, 1f),
                            startColor = c1,
                            endColor = c2,
                            clickable = true,
                        )
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(cardBg)
            .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isCost) "真实费用分布" else "Token 消耗分布",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
            )
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.cardAlt.copy(alpha = 0.85f))
                    .border(0.6.dp, cardBorder, CircleShape)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(
                    UsageGroupBy.MODEL to "模型",
                    UsageGroupBy.CHANNEL to "渠道",
                    UsageGroupBy.THREAD to "会话",
                ).forEach { (key, label) ->
                    val active = groupBy == key
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.card else Color.Transparent)
                            .clickable { onSelectGroupBy(key) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (active) palette.foreground else palette.mutedText,
                        )
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            Text(
                text = "当前周期内暂无分布记录。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEachIndexed { idx, row ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (row.clickable && row.id != null) {
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onOpenThread(row.id) }
                                        .padding(vertical = 2.dp)
                                } else {
                                    Modifier
                                },
                            ),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.cardAlt),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                        ),
                                        color = palette.mutedText,
                                    )
                                }
                                Text(
                                    text = row.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = row.rightValue,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = palette.foreground,
                            )
                        }
                        val animShareState = animateFloatAsState(
                            targetValue = row.shareFraction.coerceIn(0.03f, 1f),
                            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                            label = "usage-breakdown-bar",
                        )
                        val trackColor = palette.cardAlt
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .drawWithCache {
                                    val radius = size.height * 0.5f
                                    val cr = CornerRadius(radius, radius)
                                    val fillBrush = Brush.horizontalGradient(listOf(row.startColor, row.endColor))
                                    onDrawBehind {
                                        drawRoundRect(color = trackColor, cornerRadius = cr)
                                        val fillW = (size.width * animShareState.value.coerceIn(0f, 1f))
                                            .coerceAtLeast(size.height.coerceAtMost(size.width))
                                        if (fillW > 0f) {
                                            drawRoundRect(
                                                brush = fillBrush,
                                                size = Size(fillW, size.height),
                                                cornerRadius = cr,
                                            )
                                        }
                                    }
                                },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = row.leftMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = row.rightMeta,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                color = if (row.clickable) palette.accent else palette.mutedText,
                            )
                        }
                    }
                    if (idx < rows.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
                    }
                }
            }
        }

        if (isCost) {
            Text(
                text = "计价口径：订阅渠道按对应模型官方公开 API 单价（输入 / 缓存读 / 缓存写 / 思考+输出）核算真实等价消耗；按量 API 优先采用上游返回账单。",
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                color = palette.mutedText,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = 0.72f))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageQuotaTabContent(
    accounts: List<AgyAccountInfo>,
    refreshingAll: Boolean,
    refreshingIds: Set<String>,
    refreshIntervalMinutes: Int,
    claimingResetId: String?,
    nowMs: Long,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onRefreshAccount: (String) -> Unit,
    onClaimBankedReset: (dev.keycode.app.data.AgyBankedQuotaReset) -> Unit,
    onUpdateRefreshInterval: (Int) -> Unit,
) {
    var syncSettingsExpanded by remember { mutableStateOf(false) }
    var showCustomIntervalDialog by remember { mutableStateOf(false) }
    var customMinutesDraft by remember(refreshIntervalMinutes) {
        mutableStateOf(if (refreshIntervalMinutes > 0) refreshIntervalMinutes.toString() else "30")
    }
    if (accounts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(cardBg)
                .border(0.75.dp, cardBorder, RoundedCornerShape(18.dp))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "宿主机暂未发现 Antigravity 账号登录态。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        }
        return
    }

    val enabledAccounts = remember(accounts) { accounts.filter { it.enabled && it.healthStatus != "disabled" } }
    val hubLiveAccounts = remember(enabledAccounts) { enabledAccounts.filter { it.quota?.source == "hub" } }
    val hasHubLive = hubLiveAccounts.isNotEmpty()
    val hubLatencyMs = remember(hubLiveAccounts) {
        hubLiveAccounts.firstNotNullOfOrNull { it.quota?.latencyMs?.takeIf { ms -> ms > 0L } }
    }
    val cliAccountCount = (enabledAccounts.size - hubLiveAccounts.size).coerceAtLeast(0)
    val bestAccount = remember(enabledAccounts) {
        enabledAccounts
            .mapNotNull { acc -> minAgyQuotaFraction(acc.quota)?.let { acc to it } }
            .maxByOrNull { it.second }
    }

    // 1. 顶部精简实时状态条（单账号不重复堆叠总览卡片，后台同步频率折叠收纳）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .border(0.75.dp, cardBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (hasHubLive) palette.success else palette.mutedText),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val primaryStatus = buildString {
                    if (hasHubLive) {
                        append("Hub 实时直连")
                        if (hubLatencyMs != null) append(" · ${hubLatencyMs}ms")
                    } else {
                        append("本地缓存模式")
                    }
                }
                val secondaryStatus = when {
                    hasHubLive && cliAccountCount == 0 -> "进入即同步 · 停留页内每 30s 自动更新"
                    hasHubLive -> "本机 Hub 实时 · 其余 $cliAccountCount 个账号${formatQuotaRefreshIntervalLabel(refreshIntervalMinutes)}"
                    else -> "${enabledAccounts.size} 个账号 · ${formatQuotaRefreshIntervalLabel(refreshIntervalMinutes)}"
                }
                Text(
                    text = primaryStatus,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = secondaryStatus,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (syncSettingsExpanded) palette.selected else palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .clickable { syncSettingsExpanded = !syncSettingsExpanded }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "后台同步设置",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "同步",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                    ),
                    color = palette.secondaryText,
                )
                Icon(
                    imageVector = if (syncSettingsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        AnimatedVisibility(visible = syncSettingsExpanded) {
            val presets = listOf(0 to "关闭", 15 to "15分", 30 to "30分", 60 to "1时", 120 to "2时")
            val isCustomActive = refreshIntervalMinutes > 0 && presets.none { it.first == refreshIntervalMinutes }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "后台自动同步周期",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.secondaryText,
                    )
                    Text(
                        text = formatQuotaRefreshIntervalLabel(refreshIntervalMinutes),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.mutedText,
                    )
                }
                Text(
                    text = "匹配本地 Hub 的账号会在打开页面时毫秒级实时拉取；此周期仅控制宿主后台定时同步与多账号 CLI 影子池。",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
                    color = palette.mutedText,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { (mins, label) ->
                        val selected = refreshIntervalMinutes == mins
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) palette.selected else palette.well)
                                .border(
                                    0.75.dp,
                                    if (selected) palette.foreground.copy(alpha = 0.28f) else palette.hairline,
                                    RoundedCornerShape(9.dp),
                                )
                                .clickable { onUpdateRefreshInterval(mins) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 11.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (selected) palette.foreground else palette.secondaryText,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isCustomActive) palette.selected else palette.well)
                            .border(
                                0.75.dp,
                                if (isCustomActive) palette.foreground.copy(alpha = 0.28f) else palette.hairline,
                                RoundedCornerShape(9.dp),
                            )
                            .clickable {
                                customMinutesDraft = if (refreshIntervalMinutes > 0) refreshIntervalMinutes.toString() else "30"
                                showCustomIntervalDialog = true
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = if (isCustomActive) "自定义 ${refreshIntervalMinutes}分" else "自定义…",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isCustomActive) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (isCustomActive) palette.foreground else palette.secondaryText,
                        )
                    }
                }
            }
        }
    }

    // 2. 多账号对比条：仅在 2 个及以上可用账号时展示，避免单账号重复堆叠
    if (enabledAccounts.size > 1) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .border(0.75.dp, cardBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "账号池余量对比 (${enabledAccounts.size})",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.foreground,
                )
                if (bestAccount != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(palette.success),
                        )
                        Text(
                            text = "推荐 ${bestAccount.first.displayName().take(10)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.5.sp,
                            ),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                enabledAccounts.take(3).forEach { acc ->
                    val frac = minAgyQuotaFraction(acc.quota)
                    val col = frac?.let { quotaLevelColor(it, palette) } ?: palette.mutedText
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = acc.displayName(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = frac?.let { formatQuotaPercent(it) } ?: "—",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = col,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(palette.foreground.copy(alpha = 0.09f)),
                        ) {
                            if (frac != null && frac > 0.0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac.toFloat().coerceIn(0.04f, 1f))
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(col),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomIntervalDialog) {
        val parsedMinutes = customMinutesDraft.trim().toIntOrNull()
        val isValid = parsedMinutes != null && (parsedMinutes == 0 || parsedMinutes in 5..720)
        AlertDialog(
            onDismissRequest = { showCustomIntervalDialog = false },
            title = {
                Text(
                    text = "自定义后台刷新间隔",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "设置宿主机后台串行同步账号额度的周期（5 ~ 720 分钟，填 0 表示仅手动/进页同步）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                    OutlinedTextField(
                        value = customMinutesDraft,
                        onValueChange = { next ->
                            if (next.length <= 4 && next.all { it.isDigit() }) {
                                customMinutesDraft = next
                            }
                        },
                        singleLine = true,
                        label = { Text("刷新间隔（分钟）") },
                        placeholder = { Text("例如 30 / 45 / 90") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = customMinutesDraft.isNotEmpty() && !isValid,
                        supportingText = {
                            Text(
                                text = if (customMinutesDraft.isNotEmpty() && !isValid) {
                                    "请输入 0 或 5 ~ 720 之间的整数"
                                } else {
                                    "默认 30 分钟 · 仅刷活跃账号且严格串行"
                                },
                            )
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = isValid,
                    onClick = {
                        parsedMinutes?.let { onUpdateRefreshInterval(it) }
                        showCustomIntervalDialog = false
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomIntervalDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    // 3. Onyx 账号额度卡片
    accounts.forEachIndexed { idx, account ->
        RefinedAgyAccountCard(
            index = idx,
            account = account,
            isRefreshing = refreshingAll || account.id in refreshingIds,
            claimingResetId = claimingResetId,
            nowMs = nowMs,
            cardBg = cardBg,
            cardBorder = cardBorder,
            palette = palette,
            onRefresh = { onRefreshAccount(account.id) },
            onClaimBankedReset = onClaimBankedReset,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefinedAgyAccountCard(
    index: Int,
    account: AgyAccountInfo,
    isRefreshing: Boolean,
    claimingResetId: String?,
    nowMs: Long,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onRefresh: () -> Unit,
    onClaimBankedReset: (dev.keycode.app.data.AgyBankedQuotaReset) -> Unit,
) {
    val quota = account.quota
    val isArchived = !account.enabled
    val isHealthDisabled = account.healthStatus == "disabled"
    val isHubLive = quota?.source == "hub"
    val border = when {
        isHealthDisabled && !isArchived -> palette.danger.copy(alpha = 0.40f)
        else -> cardBorder
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(cardBg)
            .border(0.75.dp, border, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.selected)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = account.displayName().trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isArchived || isHealthDisabled) palette.mutedText else palette.foreground,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = account.displayName(),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                        ),
                        color = if (isArchived || isHealthDisabled) palette.mutedText else palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    quota?.planTier?.takeIf { it.isNotBlank() }?.let { TierBadge(it, palette) }
                    if (account.isDefault && !isArchived) {
                        QuotaPill("默认", palette.well, palette.secondaryText)
                    }
                    if (isArchived) {
                        QuotaPill("已停用", palette.well, palette.mutedText)
                    } else if (isHealthDisabled) {
                        QuotaPill("已受限", palette.dangerSoft, palette.danger)
                    }
                }
                val checkedLabel = formatQuotaCheckedAgo(quota?.checkedAt, nowMs)
                val sourceTag = when (quota?.source) {
                    "hub" -> if (quota.latencyMs != null && quota.latencyMs > 0L) "Hub 实时 · ${quota.latencyMs}ms" else "Hub 实时"
                    "cli" -> "CLI 同步"
                    else -> null
                }
                val sub = buildList {
                    account.email.takeIf { it.isNotBlank() && it != account.displayName() }?.let { add(it) }
                    if (sourceTag != null) add(sourceTag)
                    if (checkedLabel != null) add(checkedLabel)
                }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isHubLive) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(palette.success),
                            )
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (!isArchived) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, CircleShape)
                        .clickable(enabled = !isRefreshing, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(strokeWidth = 1.8.dp, color = palette.foreground, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新此账号额度",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        when {
            isArchived -> {
                Text(
                    text = "已移入停用备份目录，新会话不会选用此账号。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            quota == null -> {
                Text(
                    text = "尚未拉取额度，点击右侧刷新按钮即可同步。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            quota.groups.isEmpty() && !quota.error.isNullOrBlank() -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.dangerSoft)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = quota.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onDangerSoft,
                    )
                }
            }

            else -> {
                quota.groups.forEach { group ->
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    RefinedQuotaGroupSection(group = group, nowMs = nowMs, palette = palette)
                }
            }
        }

        if (!isArchived && quota != null && quota.modelQuotas.isNotEmpty()) {
            var modelsExpanded by remember(account.id) { mutableStateOf(false) }
            HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { modelsExpanded = !modelsExpanded }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "模型级余量 (${quota.modelQuotas.size})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.secondaryText,
                    )
                    Icon(
                        imageVector = if (modelsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (modelsExpanded) "收起模型余量" else "展开模型余量",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
                AnimatedVisibility(visible = modelsExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quota.modelQuotas.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { mq ->
                                    val mqColor = quotaLevelColor(mq.remainingFraction, palette)
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.well)
                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(mqColor),
                                        )
                                        Text(
                                            text = mq.label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = formatQuotaPercent(mq.remainingFraction),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = mqColor,
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        if (!isArchived && quota != null && quota.bankedResets.isNotEmpty()) {
            dev.keycode.app.ui.components.HubBankedQuotaResetsStrip(
                resets = quota.bankedResets,
                claimingResetId = claimingResetId,
                onConfirmClaim = onClaimBankedReset,
            )
        }

        // 仅展示有效积分与非冲突套餐项（过滤空的 creditAmount，且已有 planTier 时不重复显示冲突的内部 planName）
        val validCredits = remember(quota) {
            quota?.credits.orEmpty().filter { !it.creditAmount.isNullOrBlank() }
        }
        val extraQuota = if (!isArchived) quota else null
        val showPlanNameFallback = extraQuota != null && !extraQuota.planName.isNullOrBlank() && extraQuota.planTier.isNullOrBlank()
        val hasExtraCredits = extraQuota != null && (
            validCredits.isNotEmpty() ||
                extraQuota.availablePromptCredits != null ||
                extraQuota.availableFlowCredits != null ||
                showPlanNameFallback
        )
        if (hasExtraCredits) {
            HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (showPlanNameFallback) {
                    extraQuota.planName?.let { QuotaPill("方案 $it", palette.well, palette.secondaryText) }
                }
                extraQuota.availablePromptCredits?.let {
                    QuotaPill("Prompt $it", palette.well, palette.secondaryText)
                }
                extraQuota.availableFlowCredits?.let {
                    QuotaPill("Flow $it", palette.well, palette.secondaryText)
                }
                validCredits.forEach { credit ->
                    val label = if (credit.creditType.equals("GOOGLE_ONE_AI", ignoreCase = true)) "AI 积分" else credit.creditType
                    val amt = credit.creditAmount!!.trim()
                    QuotaPill("$label $amt", palette.well, palette.secondaryText)
                }
            }
        }
    }
}

internal fun cleanQuotaGroupDescription(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val withoutPrefix = trimmed
        .replace(Regex("^Models\\s+within\\s+this\\s+group\\s*:\\s*", RegexOption.IGNORE_CASE), "")
        .trim()
    if (withoutPrefix.isEmpty()) return null
    return withoutPrefix
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
}

@Composable
private fun RefinedQuotaGroupSection(
    group: AgyQuotaGroup,
    nowMs: Long,
    palette: KeyCodePalette,
) {
    val bottleneck = group.buckets.minOfOrNull { it.remainingFraction }
    val bottleneckColor = bottleneck?.let { quotaLevelColor(it, palette) } ?: palette.mutedText
    val cleanedDesc = remember(group.description) { cleanQuotaGroupDescription(group.description) }
    val sortedBuckets = remember(group.buckets) {
        group.buckets.sortedBy { b ->
            when (b.window.lowercase(Locale.US)) {
                "5h" -> 0
                "weekly" -> 1
                else -> 2
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = group.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bottleneck != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(bottleneckColor),
                        )
                        Text(
                            text = "可用 ${formatQuotaPercent(bottleneck)}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
            if (cleanedDesc != null) {
                Text(
                    text = cleanedDesc,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    ),
                    color = palette.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 2 列 Onyx 配额瓦片（左侧始终为更紧迫的 5 小时窗口，右侧为周额度）
        sortedBuckets.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                pair.forEach { bucket ->
                    RefinedBucketMeter(
                        bucket = bucket,
                        nowMs = nowMs,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RefinedBucketMeter(
    bucket: AgyQuotaBucket,
    nowMs: Long,
    palette: KeyCodePalette,
    modifier: Modifier = Modifier,
) {
    val fraction = bucket.remainingFraction.coerceIn(0.0, 1.0)
    val animFractionState = animateFloatAsState(
        targetValue = fraction.toFloat(),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "quota-bucket-fill",
    )
    val color = quotaLevelColor(fraction, palette)
    val label = formatQuotaWindowLabel(bucket.window)
    val reset = formatQuotaResetCountdown(bucket.resetTime, nowMs) ?: if (fraction >= 0.995) "满额待用" else "滚动计费"

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.well)
            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
                maxLines = 1,
            )
            Text(
                text = formatQuotaPercent(fraction),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = color,
            )
        }
        val trackColor = palette.foreground.copy(alpha = 0.09f)
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .drawBehind {
                    val radius = size.height * 0.5f
                    val cr = CornerRadius(radius, radius)
                    drawRoundRect(color = trackColor, cornerRadius = cr)
                    val f = animFractionState.value
                    if (f > 0f) {
                        val clamped = f.coerceIn(0.03f, 1f)
                        drawRoundRect(
                            color = color,
                            size = Size(size.width * clamped, size.height),
                            cornerRadius = cr,
                        )
                    }
                },
        )
        Text(
            text = reset,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontFeatureSettings = "tnum",
            ),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiniCircularGauge(
    fraction: Float,
    label: String,
    color: Color,
    trackColor: Color,
    textColor: Color,
    size: Dp,
    strokeWidth: Dp,
) {
    val animFractionState = animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "mini-gauge-sweep",
    )
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val strokePx = strokeWidth.toPx()
                    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                    val inset = strokePx / 2f
                    val topLeft = Offset(inset, inset)
                    val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
                    onDrawBehind {
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke,
                        )
                        val sweep = animFractionState.value * 360f
                        if (sweep > 0f) {
                            drawArc(
                                color = color,
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = stroke,
                            )
                        }
                    }
                },
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 10.sp,
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
            ),
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompositionRibbon(
    parts: List<Pair<Float, Color>>,
    trackColor: Color,
) {
    val active = parts.filter { it.first > 0f }
    if (active.isEmpty()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(trackColor),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        active.forEach { (w, color) ->
            Box(
                modifier = Modifier
                    .weight(w.coerceAtLeast(0.01f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun LegendTwoByTwo(
    items: List<Triple<String, String, Color>>,
    palette: KeyCodePalette,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                pair.forEach { (label, value, color) ->
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        }
                        Text(
                            text = value,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = palette.foreground,
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SplitDotChip(
    dotColor: Color,
    label: String,
    palette: KeyCodePalette,
    borderColor: Color,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.cardAlt.copy(alpha = 0.78f))
            .border(0.5.dp, borderColor, CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                fontSize = 10.5.sp,
            ),
            color = palette.foreground,
        )
    }
}

@Composable
private fun TierBadge(
    tier: String,
    palette: KeyCodePalette,
) {
    val isUltra = tier.contains("Ultra", ignoreCase = true)
    val short = when {
        isUltra -> "ULTRA"
        tier.contains("Pro", ignoreCase = true) -> "PRO"
        else -> tier.take(10).uppercase(Locale.ROOT)
    }
    Text(
        text = short,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 9.5.sp,
            letterSpacing = 0.5.sp,
        ),
        color = if (isUltra) palette.foreground else palette.secondaryText,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (isUltra) palette.selected else palette.well)
            .border(0.75.dp, palette.hairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
    )
}

private fun segmentGradient(index: Int, provider: String, palette: KeyCodePalette): Pair<Color, Color> {
    val lower = provider.trim().lowercase(Locale.ROOT)
    return when {
        lower == "agy" || lower == "antigravity" -> palette.accent to UsageAccentViolet
        lower == "anthropic" -> UsageAccentViolet to Color(0xFFC084FC)
        lower == "openai" || lower == "deepseek" || lower == "pi" -> palette.success to UsageAccentCyan
        else -> when (index % 3) {
            0 -> palette.accent to UsageAccentViolet
            1 -> UsageAccentViolet to Color(0xFFC084FC)
            else -> palette.success to UsageAccentCyan
        }
    }
}

internal fun splitUsdDisplay(amount: Double): Pair<String, String> {
    val safe = amount.coerceAtLeast(0.0)
    val formatted = if (safe > 0.0 && safe < 0.01) {
        String.format(Locale.US, "%.4f", safe)
    } else {
        String.format(Locale.US, "%.2f", safe)
    }
    val dot = formatted.indexOf('.')
    return if (dot >= 0) formatted.substring(0, dot) to formatted.substring(dot) else formatted to ""
}

internal fun splitTokenDisplay(count: Long): Pair<String, String> {
    val safe = count.coerceAtLeast(0L)
    return when {
        safe >= 1_000_000_000L -> String.format(Locale.US, "%.2f", safe / 1_000_000_000.0) to "B"
        safe >= 1_000_000L -> String.format(Locale.US, "%.2f", safe / 1_000_000.0) to "M"
        safe >= 1_000L -> String.format(Locale.US, "%.1f", safe / 1_000.0) to "K"
        else -> "$safe" to ""
    }
}

private fun formatUsageUsd(amount: Double): String {
    val safe = amount.coerceAtLeast(0.0)
    return when {
        safe <= 0.0 -> "$0.00"
        safe < 0.01 -> String.format(Locale.US, "$%.4f", safe)
        else -> String.format(Locale.US, "$%.2f", safe)
    }
}

private fun formatUsageTokens(count: Long): String {
    val (n, u) = splitTokenDisplay(count)
    return "$n$u"
}

private fun fmtRate(rate: Double): String =
    if (rate == rate.toLong().toDouble()) "${rate.toLong()}"
    else String.format(Locale.US, "%.2f", rate).trimEnd('0').trimEnd('.')

internal fun buildUsageChartSeries(raw: List<UsageDailyStat>): Pair<List<UsageDailyStat>, Int> {
    if (raw.size <= 35) return raw to 1
    val span = 3
    val aggregated = raw.chunked(span).map { chunk ->
        val first = chunk.first()
        val last = chunk.last()
        val dateLabel = if (chunk.size > 1) "${first.date}~${last.date}" else first.date
        UsageDailyStat(
            date = dateLabel,
            input = chunk.sumOf { it.input },
            cached = chunk.sumOf { it.cached },
            cacheWrite = chunk.sumOf { it.cacheWrite },
            thinking = chunk.sumOf { it.thinking },
            output = chunk.sumOf { it.output },
            cost = chunk.sumOf { it.cost },
            inputCost = chunk.sumOf { it.inputCost },
            cacheReadCost = chunk.sumOf { it.cacheReadCost },
            cacheWriteCost = chunk.sumOf { it.cacheWriteCost },
            outputCost = chunk.sumOf { it.outputCost },
            cacheSavedCost = chunk.sumOf { it.cacheSavedCost },
            total = chunk.sumOf { it.total },
        )
    }
    return aggregated to span
}

internal fun formatUsageBucketLabel(raw: String, isHourly: Boolean, compactAxis: Boolean): String {
    if (raw.contains("~")) {
        val parts = raw.split("~", limit = 2)
        val start = formatShortDayLabel(parts[0])
        val end = formatShortDayLabel(parts.getOrElse(1) { parts[0] })
        return if (compactAxis || start == end) start else "$start~$end"
    }
    if (isHourly || (raw.length >= 16 && raw[10] == ' ')) {
        val datePart = formatShortDayLabel(raw.take(10))
        val timePart = raw.substring(11, raw.length.coerceAtMost(16))
        return if (compactAxis) timePart else "$datePart $timePart"
    }
    return formatShortDayLabel(raw)
}

internal fun formatQuotaRefreshIntervalLabel(minutes: Int): String =
    when {
        minutes <= 0 -> "仅手动刷新"
        minutes % 60 == 0 -> "每 ${minutes / 60} 小时自动同步"
        else -> "每 $minutes 分钟自动同步"
    }

private fun formatShortDayLabel(raw: String): String {
    if (raw.length < 8) return raw
    return runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(raw.take(10))
        if (parsed != null) SimpleDateFormat("MM-dd", Locale.US).format(parsed) else raw
    }.getOrDefault(raw)
}
