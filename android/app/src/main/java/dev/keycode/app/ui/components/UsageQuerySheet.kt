package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.UsageResponse
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale
import java.text.SimpleDateFormat

@OptIn(ExperimentalMaterial3Api::class)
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
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    val allThreads = remember(threads, archivedThreads) { threads + archivedThreads }

    var selectedMetricTab by remember { mutableStateOf("cost") } // "cost", "token", "limit"
    var selectedTimeRange by remember { mutableStateOf("30d") } // "24h", "7d", "30d", "90d"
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

    val avgContextPercent = remember(allThreads) {
        if (allThreads.isEmpty()) 0.0 else allThreads.map { it.contextPercent }.average()
    }
    val avgCacheHitRate = remember(allThreads, activeContextStats) {
        val nonZero = allThreads.map { it.cacheHitRate }.filter { it > 0.0 }
        if (nonZero.isNotEmpty()) nonZero.average() else (activeContextStats?.cumulativeCacheHitRate ?: 99.2)
    }

    val topThreads = remember(allThreads) {
        allThreads
            .sortedByDescending { it.contextPercent }
            .take(6)
    }

    val totalInput = activeContextStats?.totalInputTokens ?: 0
    val totalCached = activeContextStats?.totalCachedTokens ?: 0
    val totalOutput = activeContextStats?.totalOutputTokens ?: 0
    val sumTokens = totalInput + totalCached + totalOutput

    val barRatios = remember(usageStats) {
        val stats = usageStats?.daily.orEmpty()
        val maxVal = stats.maxOfOrNull { it.total }?.toFloat() ?: 1f
        if (stats.isNotEmpty()) {
            stats.takeLast(30).map { (it.total.toFloat() / maxVal).coerceIn(0.05f, 1f) }
        } else {
            emptyList()
        }
    }
    val sheetReveal = rememberSheetReveal(sheetState)
    ModalBottomSheet(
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
                    Text(
                        text = "用量",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FilterList,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Tabs capsule: 费用 / Token / 限额 (matching 120169.jpg)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.groupedCard)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("cost" to "费用", "token" to "Token", "limit" to "限额").forEach { (tabKey, label) ->
                    val selected = selectedMetricTab == tabKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) palette.accentSoft else Color.Transparent)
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
                    text = "Antigravity 账号窗口限额与积分（按 5 小时 / 周窗口统计，点击可实时刷新）。",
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
            // Time range pills: 24小时 / 7天 / 30天 / 90天 (matching 120169.jpg)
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
                                onSelectDays(rangeKey.removeSuffix("d").removeSuffix("h").toInt())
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

            // Big Card: Raw token cost + Histogram (matching 120169.jpg)
            val cardShape = RoundedCornerShape(20.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(palette.cardAlt.copy(alpha = 0.55f))
                    .border(1.dp, palette.separator.copy(alpha = 0.5f), cardShape)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (selectedMetricTab == "cost") "原始 Token 折算成本" else "总处理 Token 数量",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryText,
                    )
                    Text(
                        text = if (selectedMetricTab == "cost") {
                            String.format(Locale.US, "$%.2f*", usageStats?.totalCostUsd ?: 0.0)
                        } else {
                            formatTokenAbbr(usageStats?.totalProcessed ?: 0L) + "*"
                        },
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "* 按标准 API 费率折算的预估金额",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }

                // Compose Canvas Histogram Bar Chart
                val barColor = palette.accent
                if (barRatios.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无历史用量记录，开始一段对话后，此处将展示实时的每日 Token 消耗直方图。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp),
                    ) {
                    val count = barRatios.size
                    val totalWidth = size.width
                    val barWidth = (totalWidth / count) * 0.72f
                    val spacing = (totalWidth / count) * 0.28f
                    val maxHeight = size.height - 10.dp.toPx()

                    barRatios.forEachIndexed { i, ratio ->
                        if (ratio > 0f) {
                            val h = (maxHeight * ratio).coerceAtLeast(4.dp.toPx())
                            val x = i * (barWidth + spacing)
                            val y = size.height - h
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(x, y),
                                size = Size(barWidth, h),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                            )
                        }
                    }
                }

                // Date axis
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val fmt = SimpleDateFormat("MM-dd", Locale.CHINA)
                    val startDate = usageStats?.daily?.firstOrNull()?.date?.let {
                        runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(it)?.let { d -> fmt.format(d) } }.getOrNull()
                    } ?: "30天前"
                    val endDate = usageStats?.daily?.lastOrNull()?.date?.let {
                        runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(it)?.let { d -> fmt.format(d) } }.getOrNull()
                    } ?: "今天"
                    Text(startDate, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                    Text(endDate, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.accent),
                    )
                    Text("Pi", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
                }
            }

            // Section: 按供应商 (matching 120169.jpg)
            Text(
                text = "按供应商",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.mutedText,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.cardAlt.copy(alpha = 0.55f))
                    .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(palette.accent))
                        Text("Pi 渠道", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                    }
                    }
                    Text(String.format(Locale.US, "$%.2f", usageStats?.totalCostUsd ?: 0.0), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                }

                // Progress bar (100%)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.chrome),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(palette.accent),
                    )
                }

                Text(
                    text = String.format(Locale.US, "占比 100.0%% · 共 %s tokens", formatTokenAbbr(usageStats?.totalProcessed ?: 0L)),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }

            // Section: 总计 (Summary 2-column KPI cards matching 120169.jpg)
            Text(
                text = "总计",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.mutedText,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardAlt.copy(alpha = 0.55f))
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("已处理 Token", style = MaterialTheme.typography.bodyMedium, color = palette.mutedText)
                    Text(formatTokenAbbr(usageStats?.totalProcessed ?: 0L), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                    Text("每个活跃天平均 ${formatTokenAbbr(usageStats?.avgDailyTokens ?: 0L)}", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardAlt.copy(alpha = 0.55f))
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("缓存节省", style = MaterialTheme.typography.bodyMedium, color = palette.mutedText)
                    Text(
                        String.format(Locale.US, "%.1f%%", avgCacheHitRate),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.success,
                    )
                    Text("缓存命中节省算力成本", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                }
            }

            // Section: 会话占用排行
            if (topThreads.isNotEmpty()) {
                Text(
                    text = "会话占用排行 (${topThreads.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.mutedText,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.cardAlt.copy(alpha = 0.55f))
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(vertical = 4.dp),
                ) {
                    topThreads.forEachIndexed { index, thread ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenThread(thread.id)
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = thread.title.ifBlank { "未命名会话" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "窗口占用 ${String.format(Locale.US, "%.1f%%", thread.contextPercent)} · 缓存率 ${String.format(Locale.US, "%.1f%%", thread.cacheHitRate)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                            }
                            Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.mutedText)
                        }
                        if (index < topThreads.lastIndex) {
                            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }
                }
            }
            }
        }
    }
}

private fun formatTokenAbbr(count: Long): String {
    return when {
        count >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", count / 1_000_000_000.0)
        count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
        else -> "$count"
    }
}

