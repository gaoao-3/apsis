package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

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
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current

    val allThreads = remember(threads, archivedThreads) { threads + archivedThreads }

    val avgContextPercent = remember(allThreads) {
        if (allThreads.isEmpty()) 0.0 else allThreads.map { it.contextPercent }.average()
    }
    val avgCacheHitRate = remember(allThreads, activeContextStats) {
        val nonZero = allThreads.map { it.cacheHitRate }.filter { it > 0.0 }
        if (nonZero.isNotEmpty()) nonZero.average() else (activeContextStats?.cumulativeCacheHitRate ?: 0.0)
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Analytics,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "用量查询与统计",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                    }
                    val sub = buildString {
                        append("主机：${hostname.ifBlank { "hina-SER" }}")
                        if (latencyMs != null) append(" · 延迟 ${latencyMs}ms")
                        append(" · 共 ${allThreads.size} 个会话")
                    }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            }

            // Dual KPI Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                UsageKpiCard(
                    title = if (sumTokens > 0) "当前累计 Token" else "会话与空间",
                    value = if (sumTokens > 0) fmtTokenAbbr(sumTokens.toLong()) else "${allThreads.size} 个",
                    subtitle = if (sumTokens > 0) "输入 + 缓存 + 输出" else "活跃 ${threads.size} · 归档 ${archivedThreads.size}",
                    accent = palette.accent,
                    modifier = Modifier.weight(1f),
                )
                UsageKpiCard(
                    title = "整体缓存节省率",
                    value = String.format(Locale.US, "%.1f%%", avgCacheHitRate),
                    subtitle = "平均窗口占用 ${String.format(Locale.US, "%.1f%%", avgContextPercent)}",
                    accent = palette.success,
                    modifier = Modifier.weight(1f),
                )
            }

            // Distribution Stacked Progress Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.groupedCard)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Token 构成分布",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )

                if (sumTokens > 0) {
                    val inputFrac = (totalInput.toFloat() / sumTokens.toFloat()).coerceIn(0.01f, 1f)
                    val cachedFrac = (totalCached.toFloat() / sumTokens.toFloat()).coerceIn(0.01f, 1f)
                    val outputFrac = (totalOutput.toFloat() / sumTokens.toFloat()).coerceIn(0.01f, 1f)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                    ) {
                        Box(modifier = Modifier.weight(inputFrac).fillMaxWidth().background(Color(0xFF38BDF8)))
                        Box(modifier = Modifier.weight(cachedFrac).fillMaxWidth().background(Color(0xFF34D399)))
                        Box(modifier = Modifier.weight(outputFrac).fillMaxWidth().background(Color(0xFFA78BFA)))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LegendItem("输入", fmtTokenAbbr(totalInput.toLong()), Color(0xFF38BDF8))
                        LegendItem("缓存", fmtTokenAbbr(totalCached.toLong()), Color(0xFF34D399))
                        LegendItem("输出", fmtTokenAbbr(totalOutput.toLong()), Color(0xFFA78BFA))
                    }
                } else {
                    val occupiedFrac = (avgContextPercent / 100.0).toFloat().coerceIn(0.05f, 1f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                    ) {
                        Box(modifier = Modifier.weight(occupiedFrac).fillMaxWidth().background(palette.accent))
                        Box(modifier = Modifier.weight((1f - occupiedFrac).coerceAtLeast(0.01f)).fillMaxWidth().background(palette.separator))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LegendItem("已占用上下文", String.format(Locale.US, "%.1f%%", avgContextPercent), palette.accent)
                        LegendItem("可用余量", String.format(Locale.US, "%.1f%%", (100.0 - avgContextPercent).coerceAtLeast(0.0)), palette.mutedText)
                    }
                }
            }

            // Top Consuming Threads
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.groupedCard)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "会话窗口占用排行 (Top ${topThreads.size})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )

                if (topThreads.isEmpty()) {
                    Text("暂无会话数据", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                } else {
                    topThreads.forEachIndexed { index, thread ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenThread(thread.id)
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (index == 0) palette.accent else palette.mutedText,
                                modifier = Modifier.width(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = thread.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "状态: ${thread.status} · 缓存率 ${String.format(Locale.US, "%.1f%%", thread.cacheHitRate)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                )
                            }
                            Text(
                                text = String.format(Locale.US, "%.1f%%", thread.contextPercent),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = if (thread.contextPercent > 70.0) palette.danger else palette.foreground,
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = palette.mutedText,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("刷新数据")
                }
                Button(
                    onClick = {
                        val report = buildString {
                            appendLine("=== KeyCode 用量统计报告 ===")
                            appendLine("主机: $hostname")
                            appendLine("累计会话: ${allThreads.size} 个")
                            appendLine("活跃会话: ${threads.size} 个 · 归档会话: ${archivedThreads.size} 个")
                            if (sumTokens > 0) {
                                appendLine("总 Token: $sumTokens (${fmtTokenAbbr(sumTokens.toLong())})")
                                appendLine("输入 Token: $totalInput · 缓存: $totalCached · 输出: $totalOutput")
                            }
                            appendLine("平均窗口占用: ${String.format(Locale.US, "%.1f%%", avgContextPercent)}")
                            appendLine("整体缓存节省率: ${String.format(Locale.US, "%.1f%%", avgCacheHitRate)}")
                        }
                        clipboard.setText(AnnotatedString(report))
                        Toast.makeText(context, "用量报告已复制到剪贴板", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.prominentAction,
                        contentColor = palette.onProminentAction,
                    ),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制报告")
                }
            }
        }
    }
}

@Composable
private fun UsageKpiCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.groupedCard)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            ),
            color = accent,
        )
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
    }
}

@Composable
private fun LegendItem(label: String, value: String, color: Color) {
    val palette = LocalKeyCodePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(
            text = "$label: $value",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
        )
    }
}

private fun fmtTokenAbbr(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1000.0)
    else -> n.toString()
}
