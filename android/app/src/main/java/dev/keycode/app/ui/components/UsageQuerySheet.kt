package dev.keycode.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.data.UsageResponse
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.text.SimpleDateFormat
import java.util.Locale

private val UsageViolet = Color(0xFFA78BFA)
private val UsageCyan = Color(0xFF38BDF8)

internal fun usageRangeKeyToDays(rangeKey: String): Int =
    when (rangeKey) {
        "24h" -> 1
        "7d" -> 7
        "30d" -> 30
        "90d" -> 90
        else -> 30
    }

internal fun usageDaysToRangeKey(days: Int): String =
    when (days) {
        1 -> "24h"
        7 -> "7d"
        90 -> "90d"
        else -> "30d"
    }

internal fun formatProviderDisplayName(rawName: String): String =
    when (rawName.trim().lowercase()) {
        "agy", "antigravity" -> "Antigravity"
        "pi" -> "Pi 渠道"
        "openai" -> "OpenAI"
        "anthropic" -> "Anthropic"
        "google", "gemini" -> "Google Gemini"
        "deepseek" -> "DeepSeek"
        "openrouter" -> "OpenRouter"
        "workbuddy" -> "WorkBuddy"
        "" -> "其他渠道"
        else -> rawName.trim().replaceFirstChar { it.uppercase() }
    }

private fun providerSegmentColor(index: Int, rawName: String, palette: KeyCodePalette): Color {
    val lower = rawName.trim().lowercase()
    return when {
        lower == "agy" || lower == "antigravity" -> palette.accent
        lower == "pi" -> UsageViolet
        lower == "anthropic" -> palette.warning
        lower == "openai" || lower == "deepseek" -> palette.success
        else -> when (index % 4) {
            0 -> palette.accent
            1 -> UsageViolet
            2 -> palette.success
            else -> palette.warning
        }
    }
}

private data class BreakdownRowUi(
    val id: String?,
    val title: String,
    val subtitle: String,
    val rightValue: String,
    val shareFraction: Float,
    val color: Color,
    val clickable: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UsageQuerySheet(
    threads: List<ThreadSummary>,
    archivedThreads: List<ThreadSummary>,
    activeContextStats: ContextStats? = null,
    hostname: String,
    latencyMs: Long?,
    onOpenThread: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectDays: (Int) -> Unit,
    usageStats: UsageResponse? = null,
    agyAccounts: List<AgyAccountInfo> = emptyList(),
    agyQuotaRefreshingAll: Boolean = false,
    agyQuotaRefreshingIds: Set<String> = emptySet(),
    onLoadAgyQuotas: () -> Unit = {},
    onRefreshAgyQuotasAll: () -> Unit = {},
    onRefreshAgyQuotaAccount: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    val allThreads = remember(threads, archivedThreads) { threads + archivedThreads }
    val threadsById = remember(allThreads) { allThreads.associateBy { it.id } }

    var selectedMetricTab by remember {
        mutableStateOf(
            when {
                agyAccounts.isNotEmpty() -> "limit"
                (usageStats?.totalCostUsd ?: 0.0) > 0.0 -> "cost"
                else -> "token"
            },
        )
    }
    var selectedTimeRange by remember(usageStats?.rangeDays) {
        mutableStateOf(usageDaysToRangeKey(usageStats?.rangeDays ?: 30))
    }
    var selectedGroupBy by remember { mutableStateOf("model") } // "model" | "channel" | "thread"

    val orderedAgyAccounts =
        remember(agyAccounts) {
            agyAccounts.sortedWith(
                compareByDescending<AgyAccountInfo> { it.isDefault }
                    .thenBy { it.healthStatus == "disabled" }
                    .thenBy { it.displayName().lowercase() },
            )
        }

    LaunchedEffect(selectedMetricTab, agyAccounts.size) {
        if (selectedMetricTab == "limit" && agyAccounts.isNotEmpty() && agyAccounts.all { it.quota == null }) {
            onLoadAgyQuotas()
        }
    }

    val realCacheHitRate: Double? = remember(usageStats, allThreads, activeContextStats) {
        val u = usageStats
        when {
            u != null && (u.totalInput + u.totalCached) > 0L -> u.overallCacheHitRate.coerceIn(0.0, 100.0)
            else -> {
                val nonZero = allThreads.map { it.cacheHitRate }.filter { it > 0.0 }
                when {
                    nonZero.isNotEmpty() -> nonZero.average().coerceIn(0.0, 100.0)
                    activeContextStats != null && (activeContextStats.totalInputTokens + activeContextStats.totalCachedTokens) > 0 ->
                        activeContextStats.cumulativeCacheHitRate.coerceIn(0.0, 100.0)
                    else -> null
                }
            }
        }
    }

    val dailyStats = remember(usageStats) {
        dev.keycode.app.ui.screens.buildUsageChartSeries(usageStats?.daily.orEmpty()).first
    }
    val peakDailyValue = remember(dailyStats, selectedMetricTab) {
        if (selectedMetricTab == "cost") {
            dailyStats.maxOfOrNull { it.cost } ?: 0.0
        } else {
            (dailyStats.maxOfOrNull { it.total } ?: 0L).toDouble()
        }
    }

    val isCostTab = selectedMetricTab == "cost"

    val breakdownRows: List<BreakdownRowUi> = remember(usageStats, selectedGroupBy, isCostTab, allThreads, threadsById, palette) {
        when (selectedGroupBy) {
            "model" -> {
                val models = usageStats?.models.orEmpty().sortedByDescending { it.totalTokens }
                models.take(8).mapIndexed { idx, m ->
                    val pct = m.percentage.coerceIn(0.0, 100.0)
                    val color = providerSegmentColor(idx, m.provider, palette)
                    val sub = buildString {
                        append(formatProviderDisplayName(m.provider))
                        append(String.format(Locale.US, " · 占比 %.1f%%", pct))
                        if (m.cacheHitRate > 0.0) append(String.format(Locale.US, " · 缓存 %.1f%%", m.cacheHitRate))
                    }
                    BreakdownRowUi(
                        id = null,
                        title = m.modelId.substringAfterLast('/'),
                        subtitle = sub,
                        rightValue = if (isCostTab && m.costUsd > 0.0) formatCompactUsd(m.costUsd) else formatTokenAbbr(m.totalTokens),
                        shareFraction = (pct / 100.0).toFloat().coerceIn(0.02f, 1f),
                        color = color,
                        clickable = false,
                    )
                }
            }
            "channel" -> {
                val providers = usageStats?.providers.orEmpty().sortedByDescending { it.totalTokens }
                providers.mapIndexed { idx, p ->
                    val pct = p.percentage.coerceIn(0.0, 100.0)
                    val color = providerSegmentColor(idx, p.name, palette)
                    val sub = buildString {
                        append(String.format(Locale.US, "占比 %.1f%% · %s tokens", pct, formatTokenAbbr(p.totalTokens)))
                        if (p.cacheHitRate > 0.0) append(String.format(Locale.US, " · 缓存 %.1f%%", p.cacheHitRate))
                        if (p.costUsd > 0.0) append(" · ${formatCompactUsd(p.costUsd)}")
                    }
                    BreakdownRowUi(
                        id = null,
                        title = formatProviderDisplayName(p.name),
                        subtitle = sub,
                        rightValue = if (isCostTab && p.costUsd > 0.0) formatCompactUsd(p.costUsd) else formatTokenAbbr(p.totalTokens),
                        shareFraction = (pct / 100.0).toFloat().coerceIn(0.02f, 1f),
                        color = color,
                        clickable = false,
                    )
                }
            }
            else -> {
                val fromUsage = usageStats?.threads.orEmpty().sortedByDescending { it.totalTokens }.take(6)
                val maxTok = (fromUsage.maxOfOrNull { it.totalTokens } ?: 1L).coerceAtLeast(1L)
                if (fromUsage.isNotEmpty()) {
                    fromUsage.mapIndexed { idx, item ->
                        val live = threadsById[item.id]
                        val sub = buildList {
                            if (item.totalTokens > 0L) add("消耗 ${formatTokenAbbr(item.totalTokens)}")
                            val ctxPct = live?.contextPercent
                            if (ctxPct != null && ctxPct > 0.0) add("窗口 ${formatCompactContextPercent(1, ctxPct)}")
                            val cachePct = live?.cacheHitRate
                            if (cachePct != null && cachePct > 0.0) add(String.format(Locale.US, "缓存 %.0f%%", cachePct))
                            if (item.costUsd > 0.0) add(formatCompactUsd(item.costUsd))
                        }.ifEmpty { listOf("尚无消耗记录") }.joinToString(" · ")
                        BreakdownRowUi(
                            id = item.id,
                            title = item.title.ifBlank { live?.title ?: "未命名会话" },
                            subtitle = sub,
                            rightValue = if (isCostTab && item.costUsd > 0.0) formatCompactUsd(item.costUsd) else formatTokenAbbr(item.totalTokens),
                            shareFraction = (item.totalTokens.toFloat() / maxTok.toFloat()).coerceIn(0.04f, 1f),
                            color = providerSegmentColor(idx, "", palette),
                            clickable = true,
                        )
                    }
                } else {
                    allThreads.filter { it.contextPercent > 0.0 }.sortedByDescending { it.contextPercent }.take(6).mapIndexed { idx, t ->
                        BreakdownRowUi(
                            id = t.id,
                            title = t.title.ifBlank { "未命名会话" },
                            subtitle = "窗口 ${formatCompactContextPercent(1, t.contextPercent)}",
                            rightValue = formatCompactContextPercent(1, t.contextPercent),
                            shareFraction = (t.contextPercent / 100.0).toFloat().coerceIn(0.04f, 1f),
                            color = providerSegmentColor(idx, t.engine, palette),
                            clickable = true,
                        )
                    }
                }
            }
        }
    }

    val sheetReveal = rememberSheetReveal(sheetState)
    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Analytics,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(
                            text = "用量与额度",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        val hostLine = buildString {
                            if (hostname.isNotBlank()) append(hostname)
                            if (latencyMs != null) {
                                if (isNotEmpty()) append(" · ")
                                append("${latencyMs}ms")
                            }
                        }
                        if (hostLine.isNotBlank()) {
                            Text(
                                text = hostLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (selectedMetricTab == "limit") {
                            if (!agyQuotaRefreshingAll && orderedAgyAccounts.isNotEmpty()) {
                                onRefreshAgyQuotasAll()
                            }
                        } else {
                            onRefresh()
                        }
                    },
                    enabled = !(selectedMetricTab == "limit" && (agyQuotaRefreshingAll || orderedAgyAccounts.isEmpty())),
                ) {
                    if (selectedMetricTab == "limit" && agyQuotaRefreshingAll) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Primary Tabs: 限额 / Token / 费用
            val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .apsisSheetCard(glassCornerRadius = 14.dp)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("limit" to "限额", "token" to "Token", "cost" to "费用").forEach { (tabKey, label) ->
                    val selected = selectedMetricTab == tabKey
                    val tabShape = RoundedCornerShape(if (isRetro) 4.dp else 10.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(tabShape)
                            .background(if (selected) palette.accentSoft else Color.Transparent)
                            .then(
                                if (isRetro && selected) {
                                    Modifier.border(1.dp, palette.accent.copy(alpha = 0.65f), tabShape)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedMetricTab = tabKey
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) palette.accent else palette.mutedText,
                        )
                    }
                }
            }

            if (selectedMetricTab == "limit") {
                Text(
                    text = "默认仅读本地缓存（不自动刷号），点击刷新调用官方 agy /usage 串行更新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )

                OutlinedButton(
                    onClick = {
                        if (agyQuotaRefreshingAll) return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRefreshAgyQuotasAll()
                    },
                    enabled = !agyQuotaRefreshingAll && orderedAgyAccounts.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (agyQuotaRefreshingAll) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("刷新全部账号额度", maxLines = 1)
                }

                if (orderedAgyAccounts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.cardAlt.copy(alpha = 0.55f))
                            .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "宿主机暂未发现 Antigravity 账号登录态。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                } else {
                    orderedAgyAccounts.forEach { account ->
                        AgyAccountQuotaCard(
                            account = account,
                            isRefreshing = agyQuotaRefreshingAll || account.id in agyQuotaRefreshingIds,
                            onRefresh = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRefreshAgyQuotaAccount(account.id)
                            },
                        )
                    }
                }
            } else {
                // Time range pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("24h" to "24小时", "7d" to "7天", "30d" to "30天", "90d" to "90天").forEach { (rangeKey, label) ->
                        val selected = selectedTimeRange == rangeKey
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (selected) palette.accentSoft else palette.chrome)
                                .border(
                                    width = if (selected) 1.5.dp else 0.dp,
                                    color = if (selected) palette.accent else Color.Transparent,
                                    shape = RoundedCornerShape(20.dp),
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTimeRange = rangeKey
                                    onSelectDays(usageRangeKeyToDays(rangeKey))
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = if (selected) palette.accent else palette.foreground,
                            )
                        }
                    }
                }

                // 5-Part Overview + Stacked Histogram Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(palette.card)
                        .border(0.5.dp, palette.border, RoundedCornerShape(22.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isCostTab) "API 折算估算费用" else "周期处理 Token 总量",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondaryText,
                            )
                            Text(
                                text = if (isCostTab) {
                                    formatCompactUsd(usageStats?.totalCostUsd ?: 0.0)
                                } else {
                                    formatTokenAbbr(usageStats?.totalProcessed ?: 0L)
                                },
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = palette.foreground,
                            )
                            Text(
                                text = if (isCostTab) {
                                    "仅统计按量 API 费用（订阅会员渠道计为 $0）"
                                } else {
                                    val activeDays = usageStats?.activeDays ?: 0
                                    if (activeDays > 0) "共 $activeDays 个活跃天 · 日均 ${formatTokenAbbr(usageStats?.avgDailyTokens ?: 0L)}"
                                    else "所选时间范围内暂无用量记录"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        }

                        if (peakDailyValue > 0.0) {
                            val peakText = if (isCostTab) {
                                "峰值 ${formatCompactUsd(peakDailyValue)}"
                            } else {
                                "峰值 ${formatTokenAbbr(peakDailyValue.toLong())}"
                            }
                            QuotaPill(
                                text = peakText,
                                bg = palette.chrome,
                                fg = palette.secondaryText,
                            )
                        }
                    }

                    // 5-part stacked bar: 缓存读 / 缓存写 / 新输入 / 思考 / 正文输出
                    val totalCa = usageStats?.totalCached ?: 0L
                    val totalCw = usageStats?.totalCacheWrite ?: 0L
                    val totalIn = usageStats?.totalInput ?: 0L
                    val totalTh = usageStats?.totalThinking ?: 0L
                    val totalOut = usageStats?.totalOutput ?: 0L
                    val totalResp = (usageStats?.totalResponse?.takeIf { it > 0L } ?: (totalOut - totalTh)).coerceAtLeast(0L)
                    val totalAll = totalCa + totalCw + totalIn + totalTh + totalResp
                    if (totalAll > 0L) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.chrome),
                                horizontalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                if (totalCa > 0L) Box(Modifier.weight(totalCa.toFloat()).fillMaxHeight().background(palette.success))
                                if (totalCw > 0L) Box(Modifier.weight(totalCw.toFloat()).fillMaxHeight().background(UsageCyan))
                                if (totalIn > 0L) Box(Modifier.weight(totalIn.toFloat()).fillMaxHeight().background(palette.accent))
                                if (totalTh > 0L) Box(Modifier.weight(totalTh.toFloat()).fillMaxHeight().background(UsageViolet))
                                if (totalResp > 0L) Box(Modifier.weight(totalResp.toFloat()).fillMaxHeight().background(palette.warning))
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (totalCa > 0L || totalAll > 0L) CompositionDotLabel("缓存读 ${formatTokenAbbr(totalCa)}", palette.success, palette)
                                if (totalCw > 0L) CompositionDotLabel("缓存写 ${formatTokenAbbr(totalCw)}", UsageCyan, palette)
                                CompositionDotLabel("新输入 ${formatTokenAbbr(totalIn)}", palette.accent, palette)
                                if (totalTh > 0L) CompositionDotLabel("思考 ${formatTokenAbbr(totalTh)}", UsageViolet, palette)
                                CompositionDotLabel("输出 ${formatTokenAbbr(totalResp)}", palette.warning, palette)
                            }
                        }
                    }

                    // Stacked Multi-Day Histogram
                    val gridLineColor = palette.separator.copy(alpha = 0.55f)
                    if (dailyStats.isEmpty() || peakDailyValue <= 0.0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (isCostTab && (usageStats?.totalProcessed ?: 0L) > 0L) {
                                    "当前周期内均为订阅渠道（费用 $0），可切至「Token」查看每日消耗。"
                                } else {
                                    "暂无历史用量记录，开始对话后这里将展示每日趋势。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(116.dp),
                        ) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                            drawLine(
                                color = gridLineColor,
                                start = Offset(0f, size.height * 0.5f),
                                end = Offset(size.width, size.height * 0.5f),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = dash,
                            )
                            val count = dailyStats.size.coerceAtLeast(1)
                            val slotWidth = size.width / count
                            val barWidth = (slotWidth * 0.62f).coerceAtMost(20.dp.toPx()).coerceAtLeast(4.dp.toPx())
                            val maxHeight = size.height - 8.dp.toPx()

                            dailyStats.forEachIndexed { i, day ->
                                val v = if (isCostTab) day.cost else day.total.toDouble()
                                if (v <= 0.0) return@forEachIndexed
                                val ratio = (v / peakDailyValue).toFloat().coerceIn(0.06f, 1f)
                                val totalH = (maxHeight * ratio).coerceAtLeast(6.dp.toPx())
                                val x = i * slotWidth + (slotWidth - barWidth) / 2f
                                val topY = size.height - totalH

                                if (isCostTab) {
                                    drawRoundRect(
                                        color = palette.warning,
                                        topLeft = Offset(x, topY),
                                        size = Size(barWidth, totalH),
                                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                                    )
                                } else {
                                    val denom = day.total.coerceAtLeast(1L).toFloat()
                                    val cacheH = totalH * (day.cached.toFloat() / denom)
                                    val inH = totalH * ((day.input + day.cacheWrite).toFloat() / denom)
                                    val outH = (totalH - cacheH - inH).coerceAtLeast(0f)

                                    var y = size.height
                                    if (cacheH > 0.5f) {
                                        y -= cacheH
                                        drawRoundRect(
                                            color = palette.success,
                                            topLeft = Offset(x, y),
                                            size = Size(barWidth, cacheH),
                                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                        )
                                    }
                                    if (inH > 0.5f) {
                                        y -= inH
                                        drawRoundRect(
                                            color = palette.accent,
                                            topLeft = Offset(x, y),
                                            size = Size(barWidth, inH),
                                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                        )
                                    }
                                    if (outH > 0.5f) {
                                        y -= outH
                                        drawRoundRect(
                                            color = UsageViolet,
                                            topLeft = Offset(x, y),
                                            size = Size(barWidth, outH),
                                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (dailyStats.size <= 1) Arrangement.Center else Arrangement.SpaceBetween,
                        ) {
                            val fmt = SimpleDateFormat("MM-dd", Locale.CHINA)
                            val startDate = dailyStats.firstOrNull()?.date?.let {
                                runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(it)?.let(fmt::format) }.getOrNull()
                            } ?: selectedTimeRange
                            val endDate = dailyStats.lastOrNull()?.date?.let {
                                runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(it)?.let(fmt::format) }.getOrNull()
                            } ?: "今天"
                            Text(startDate, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                            if (dailyStats.size > 1) {
                                Text(endDate, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                            }
                        }
                    }
                }

                // 2-Column Cache & Savings KPI
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.card)
                            .border(0.5.dp, palette.border, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("综合缓存命中", style = MaterialTheme.typography.labelMedium, color = palette.mutedText)
                        Text(
                            text = realCacheHitRate?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = if (realCacheHitRate != null && realCacheHitRate > 0.0) palette.success else palette.mutedText,
                        )
                        Text(
                            text = if (realCacheHitRate != null) "全渠道输入缓存占比" else "本周期无缓存数据",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.card)
                            .border(0.5.dp, palette.border, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("缓存累计节省", style = MaterialTheme.typography.labelMedium, color = palette.mutedText)
                        val cachedSaved = usageStats?.totalCached ?: 0L
                        Text(
                            text = if (cachedSaved > 0L) formatTokenAbbr(cachedSaved) else "0",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = if (cachedSaved > 0L) palette.accent else palette.mutedText,
                        )
                        Text(
                            text = "免重复计算输入 token",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                    }
                }

                // Multi-Dimensional Breakdown Card: 按模型 / 按渠道 / 按会话
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.card)
                        .border(0.5.dp, palette.border, RoundedCornerShape(20.dp))
                        .padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "消耗分布",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.chrome)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            listOf("model" to "按模型", "channel" to "按渠道", "thread" to "按会话").forEach { (key, label) ->
                                val active = selectedGroupBy == key
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) palette.card else Color.Transparent)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedGroupBy = key
                                        }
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

                    if (breakdownRows.isEmpty()) {
                        Text(
                            text = "当前周期内暂无分布记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        breakdownRows.forEachIndexed { idx, row ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (row.clickable && row.id != null) {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onOpenThread(row.id)
                                                }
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
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(row.color),
                                        )
                                        Text(
                                            text = row.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = row.rightValue,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            ),
                                            color = palette.foreground,
                                        )
                                        if (row.clickable) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = palette.mutedText,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(palette.chrome),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(row.shareFraction)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(row.color),
                                    )
                                }
                                Text(
                                    text = row.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (idx < breakdownRows.lastIndex) {
                                HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompositionDotLabel(label: String, color: Color, palette: KeyCodePalette) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
            color = palette.secondaryText,
        )
    }
}

private fun formatCompactUsd(amount: Double): String {
    return when {
        amount <= 0.0 -> "$0.00"
        amount < 0.01 -> String.format(Locale.US, "$%.4f", amount)
        else -> String.format(Locale.US, "$%.2f", amount)
    }
}

private fun formatTokenAbbr(count: Long): String {
    return when {
        count >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", count / 1_000_000_000.0)
        count >= 1_000_000L -> String.format(Locale.US, "%.2fM", count / 1_000_000.0)
        count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
        else -> "$count"
    }
}
