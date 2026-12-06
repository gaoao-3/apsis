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
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ContextStats
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private val BreakdownCyan = Color(0xFF38BDF8)
private val BreakdownViolet = Color(0xFFA78BFA)

internal fun fmtTokens(n: Int): String {
    return when {
        n >= 1_000_000 -> String.format(Locale.US, "%.2fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000.0)
        else -> n.toString()
    }
}

/**
 * 紧凑上下文占用百分比：
 * - 真正 0 tokens 时显示 "0%"
 * - 若模型容量未知（contextWindow <= 0）且有 token，直接显示紧凑 token 数（如 "190K"），绝不显示假 100%
 * - 有 token 但不足 1%（如 1M 窗口里的 4K tokens）显示 "<1%"
 * - 其余四舍五入整数百分比
 */
fun formatCompactContextPercent(
    contextTokens: Int,
    contextPercent: Double,
    contextWindow: Int = 128_000,
): String {
    if (contextWindow <= 0 && contextTokens > 0) return fmtTokens(contextTokens)
    val clamped = contextPercent.coerceIn(0.0, 100.0)
    if (contextTokens <= 0 && clamped <= 0.0) return "0%"
    if (clamped < 1.0) return "<1%"
    return "${clamped.roundToInt()}%"
}

internal enum class ContextHealthLevel {
    AMPLED,
    MODERATE,
    HIGH,
    CRITICAL,
}

internal fun classifyContextHealth(contextPercent: Double): ContextHealthLevel =
    when {
        contextPercent >= 90.0 -> ContextHealthLevel.CRITICAL
        contextPercent >= 75.0 -> ContextHealthLevel.HIGH
        contextPercent >= 50.0 -> ContextHealthLevel.MODERATE
        else -> ContextHealthLevel.AMPLED
    }

internal fun formatWindowSourceLabel(source: String?): String =
    when (source) {
        "runtime" -> "引擎实测容量"
        "catalog" -> "模型目录容量"
        "inferred" -> "模型族容量"
        "unknown" -> "容量未声明"
        else -> ""
    }

internal data class PromptCacheWarmth(
    val isWarm: Boolean,
    val remainingMs: Long,
    val elapsedMs: Long,
    val ttlMs: Long,
    val progressFraction: Float,
    val cachedTokens: Int,
    val pillText: String,
    val headline: String,
    val detail: String,
)

internal fun evaluatePromptCacheWarmth(
    stats: ContextStats,
    nowMs: Long = System.currentTimeMillis(),
): PromptCacheWarmth? {
    val cachedTokens = if (stats.turnCachedTokens > 0) stats.turnCachedTokens else stats.totalCachedTokens
    if (cachedTokens <= 0) return null
    val lastIso = stats.lastRequestAt?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
    val lastMs = runCatching { Instant.parse(lastIso).toEpochMilli() }.getOrNull() ?: return null
    val ttlMs = stats.cacheTtlMs.coerceAtLeast(60_000L)
    val elapsedMs = (nowMs - lastMs).coerceAtLeast(0L)
    val remainingMs = (ttlMs - elapsedMs).coerceAtLeast(0L)
    val isWarm = remainingMs > 0L
    val fraction = if (isWarm) (remainingMs.toFloat() / ttlMs.toFloat()).coerceIn(0f, 1f) else 0f

    val pillText = if (isWarm) {
        val remSec = (remainingMs / 1000L).coerceAtLeast(1L)
        val m = remSec / 60L
        val s = remSec % 60L
        if (m > 0L) "约剩 ${m}m ${s}s" else "约剩 ${s}s"
    } else {
        val overMin = ((elapsedMs - ttlMs) / 60_000L).coerceAtLeast(1L)
        if (overMin >= 60L) "已过期 ${overMin / 60L}h" else "已过期 ${overMin}m"
    }

    val elapsedMin = elapsedMs / 60_000L
    val agoText = when {
        elapsedMs < 60_000L -> "${(elapsedMs / 1000L).coerceAtLeast(1L)}秒前"
        elapsedMin < 60L -> "${elapsedMin}分钟前"
        else -> "${elapsedMin / 60L}小时前"
    }

    return PromptCacheWarmth(
        isWarm = isWarm,
        remainingMs = remainingMs,
        elapsedMs = elapsedMs,
        ttlMs = ttlMs,
        progressFraction = fraction,
        cachedTokens = cachedTokens,
        pillText = pillText,
        headline = if (isWarm) "提示词缓存温热" else "提示词缓存可能已过期",
        detail = if (isWarm) {
            "已缓存 ${fmtTokens(cachedTokens)} tokens（上次回复 $agoText）。过期前续聊可节省约 90% 输入开销。"
        } else {
            "上次回复距今 $agoText。下条消息将重新读取约 ${fmtTokens(cachedTokens)} tokens，不续上下文可直接新开会话。"
        },
    )
}

fun isPromptCacheWarm(stats: ContextStats, nowMs: Long = System.currentTimeMillis()): Boolean {
    val warmth = evaluatePromptCacheWarmth(stats, nowMs)
    if (warmth != null) return warmth.isWarm
    return stats.turnCacheHitRate > 0.5 || stats.cumulativeCacheHitRate > 0.5
}

private fun breakdownCategoryColor(id: String, palette: KeyCodePalette): Color =
    when (id) {
        "system" -> BreakdownCyan
        "tools_mcp" -> palette.accent
        "conversation" -> palette.success
        "tool_outputs" -> palette.warning
        "thinking" -> BreakdownViolet
        else -> palette.mutedText
    }

private fun healthBadgeSpec(
    level: ContextHealthLevel,
    canCompact: Boolean,
    palette: KeyCodePalette,
): Triple<String, Color, Color> =
    when (level) {
        ContextHealthLevel.AMPLED -> Triple("充裕", palette.success.copy(alpha = 0.14f), palette.success)
        ContextHealthLevel.MODERATE -> Triple("适中", palette.accentSoft, palette.accent)
        ContextHealthLevel.HIGH -> Triple(
            if (canCompact) "偏高 · 建议压缩" else "偏高",
            palette.warning.copy(alpha = 0.16f),
            palette.warning,
        )
        ContextHealthLevel.CRITICAL -> Triple(
            if (canCompact) "即将满载 · 请压缩" else "即将满载 · 建议新开",
            palette.dangerSoft,
            palette.danger,
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextDetailsSheet(
    stats: ContextStats,
    modelLabel: String,
    isCompacting: Boolean,
    isBusy: Boolean,
    canCompact: Boolean = true,
    onDismiss: () -> Unit,
    onCompact: () -> Unit,
    onClear: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(stats.lastRequestAt) {
        while (true) {
            delay(10_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    var breakdownExpanded by remember { mutableStateOf(true) }

    val safeWindow = stats.contextWindow.coerceAtLeast(0)
    val windowKnown = safeWindow > 0
    val safeUsed = stats.contextTokens.coerceAtLeast(0)
    val remainingTokens = if (windowKnown) (safeWindow - safeUsed).coerceAtLeast(0) else 0
    val safePercent = if (windowKnown) stats.contextPercent.coerceIn(0.0, 100.0) else 0.0

    val cacheWarmth = remember(stats, nowMs) { evaluatePromptCacheWarmth(stats, nowMs) }
    val hasCacheMetrics = stats.turnCachedTokens > 0 || stats.totalCachedTokens > 0 || stats.cumulativeCacheHitRate > 0.0
    val hasCostMetrics = stats.totalCostUsd > 0.0
    val hasSpeedOrTtft = (stats.lastTurnSpeedTps ?: 0.0) > 0.0 || (stats.lastTurnTtftMs ?: 0L) > 0L
    val hasTokenSummary =
        stats.totalInputTokens > 0 || stats.totalCachedTokens > 0 || stats.totalOutputTokens > 0 || stats.totalThinkingTokens > 0

    val healthLevel = classifyContextHealth(safePercent)
    val (healthText, healthBg, healthFg) = if (windowKnown) {
        healthBadgeSpec(healthLevel, canCompact, palette)
    } else {
        Triple("容量未知", palette.chrome, palette.secondaryText)
    }
    val accentPctColor = when {
        !windowKnown -> palette.accent
        healthLevel == ContextHealthLevel.CRITICAL -> palette.danger
        healthLevel == ContextHealthLevel.HIGH -> palette.warning
        else -> palette.accent
    }

    val breakdownItems = remember(stats.breakdown) { stats.breakdown.filter { it.tokens > 0 } }
    val breakdownTotal = remember(breakdownItems, safeUsed) {
        breakdownItems.sumOf { it.tokens }.coerceAtLeast(safeUsed).coerceAtLeast(1)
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + Health Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (hasCacheMetrics || cacheWarmth != null) "上下文与缓存详情" else "上下文窗口详情",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    val sourceLabel = formatWindowSourceLabel(stats.contextWindowSource)
                    val subtitle = buildString {
                        append(modelLabel.ifBlank { "当前会话模型" })
                        if (sourceLabel.isNotEmpty()) append(" · $sourceLabel")
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                QuotaPill(text = healthText, bg = healthBg, fg = healthFg)
            }

            // Main Context Window & Multi-Segment Breakdown Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.card)
                    .border(0.5.dp, palette.border, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "上下文窗口已用",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.mutedText,
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = when {
                                    !windowKnown -> fmtTokens(safeUsed)
                                    safeUsed > 0 && safePercent < 0.1 -> "<0.1%"
                                    else -> String.format(Locale.US, "%.1f%%", safePercent)
                                },
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = accentPctColor,
                            )
                            Text(
                                text = if (windowKnown) "${fmtTokens(safeUsed)} / ${fmtTokens(safeWindow)}" else "上限未知",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                color = palette.secondaryText,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }

                    if (windowKnown) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "剩余可用",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                            Text(
                                text = fmtTokens(remainingTokens),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                ),
                                color = palette.success,
                            )
                        }
                    }
                }

                // Multi-segment bar (or single fill bar when breakdown unavailable) + 85% auto-compact marker
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val trackColor = palette.separator.copy(alpha = 0.65f)
                    val thresholdColor = palette.warning.copy(alpha = 0.85f)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(11.dp),
                    ) {
                        val radius = CornerRadius(5.5.dp.toPx(), 5.5.dp.toPx())
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = radius,
                        )
                        if (windowKnown && safeUsed > 0) {
                            val totalFillRatio = (safePercent / 100.0).toFloat().coerceIn(0f, 1f)
                            val totalFillW = (size.width * totalFillRatio).coerceAtLeast(8.dp.toPx()).coerceAtMost(size.width)
                            if (breakdownItems.isNotEmpty()) {
                                var cursorX = 0f
                                val gap = 1.5.dp.toPx()
                                breakdownItems.forEachIndexed { index, item ->
                                    val segFrac = item.tokens.toFloat() / breakdownTotal.toFloat()
                                    val segW = (totalFillW * segFrac).coerceAtLeast(3.dp.toPx())
                                    val drawW = (segW - if (index < breakdownItems.lastIndex) gap else 0f)
                                        .coerceAtLeast(2.dp.toPx())
                                        .coerceAtMost((size.width - cursorX).coerceAtLeast(0f))
                                    if (drawW > 0f) {
                                        drawRoundRect(
                                            color = breakdownCategoryColor(item.id, palette),
                                            topLeft = Offset(cursorX, 0f),
                                            size = Size(drawW, size.height),
                                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                        )
                                        cursorX += drawW + gap
                                    }
                                }
                            } else {
                                drawRoundRect(
                                    color = accentPctColor,
                                    topLeft = Offset.Zero,
                                    size = Size(totalFillW, size.height),
                                    cornerRadius = radius,
                                )
                            }
                        }
                        if (canCompact && windowKnown) {
                            val markerX = size.width * 0.85f
                            drawLine(
                                color = thresholdColor,
                                start = Offset(markerX, 0f),
                                end = Offset(markerX, size.height),
                                strokeWidth = 1.5.dp.toPx(),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val leftCaption = when {
                            isCompacting -> "正在压缩上下文…"
                            stats.breakdownSource == "measured" -> "本地实测构成（零外网）"
                            stats.breakdownSource == "estimated" -> "按消息与工具输出估算"
                            windowKnown -> "已用 ${fmtTokens(safeUsed)} · 剩 ${fmtTokens(remainingTokens)}"
                            else -> "已用 ${fmtTokens(safeUsed)} tokens"
                        }
                        Text(
                            text = leftCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                        Text(
                            text = when {
                                !windowKnown -> "模型未上报窗口上限"
                                canCompact -> "自动压缩线 85%"
                                else -> "窗口上限 ${fmtTokens(safeWindow)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }

                // Collapsible Context Breakdown Category List
                if (breakdownItems.isNotEmpty()) {
                    HorizontalDivider(color = palette.separator.copy(alpha = 0.55f), thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { breakdownExpanded = !breakdownExpanded }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "窗口构成明细（${breakdownItems.size} 项）",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.secondaryText,
                        )
                        Icon(
                            imageVector = if (breakdownExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (breakdownExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            breakdownItems.forEach { item ->
                                val itemColor = breakdownCategoryColor(item.id, palette)
                                val pctOfWindow = if (windowKnown) (item.tokens.toDouble() / safeWindow) * 100.0 else 0.0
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
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(itemColor),
                                        )
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = fmtTokens(item.tokens),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = palette.secondaryText,
                                        )
                                        if (windowKnown) {
                                            Text(
                                                text = if (pctOfWindow > 0.0 && pctOfWindow < 0.1) "<0.1%" else String.format(Locale.US, "%.1f%%", pctOfWindow),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                                                color = palette.mutedText,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Prompt Cache Warmth Card
            if (cacheWarmth != null) {
                val warmthAccent = if (cacheWarmth.isWarm) palette.success else palette.warning
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(warmthAccent.copy(alpha = 0.09f))
                        .border(0.8.dp, warmthAccent.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
                        .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(warmthAccent),
                            )
                            Text(
                                text = cacheWarmth.headline,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = warmthAccent,
                            )
                        }
                        QuotaPill(
                            text = cacheWarmth.pillText,
                            bg = warmthAccent.copy(alpha = 0.16f),
                            fg = warmthAccent,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(palette.chrome),
                    ) {
                        if (cacheWarmth.progressFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(cacheWarmth.progressFraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(warmthAccent),
                            )
                        }
                    }
                    Text(
                        text = cacheWarmth.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
            }

            // 3-Column Performance & Cache Strip
            if (hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TelemetryMiniCard(
                        label = "本轮缓存命中",
                        value = if (hasCacheMetrics) String.format(Locale.US, "%.1f%%", stats.turnCacheHitRate.coerceIn(0.0, 100.0)) else "—",
                        sub = if (hasCacheMetrics) String.format(Locale.US, "累计 %.1f%%", stats.cumulativeCacheHitRate.coerceIn(0.0, 100.0)) else "暂无缓存",
                        valueColor = if (hasCacheMetrics) palette.success else palette.mutedText,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryMiniCard(
                        label = "输出速率",
                        value = stats.lastTurnSpeedTps?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.0f t/s", it) } ?: "—",
                        sub = if ((stats.lastTurnSpeedTps ?: 0.0) > 0.0) "流式实测" else "等待回复",
                        valueColor = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasCostMetrics) {
                        TelemetryMiniCard(
                            label = "累计费用",
                            value = String.format(Locale.US, "$%.3f", stats.totalCostUsd),
                            sub = "按量估算",
                            valueColor = palette.warning,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        TelemetryMiniCard(
                            label = "首字延迟",
                            value = stats.lastTurnTtftMs?.takeIf { it > 0L }?.let { ms ->
                                if (ms >= 1000L) String.format(Locale.US, "%.1fs", ms / 1000.0) else "${ms}ms"
                            } ?: "—",
                            sub = "TTFT",
                            valueColor = palette.foreground,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // 4-Part Session Cumulative Token Strip
            if (hasTokenSummary) {
                val totalResponse = (stats.totalOutputTokens - stats.totalThinkingTokens).coerceAtLeast(0)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardAlt)
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    MiniStat("新输入", fmtTokens(stats.totalInputTokens), palette.accent)
                    MiniStat("缓存读", fmtTokens(stats.totalCachedTokens), palette.success)
                    MiniStat("思考", fmtTokens(stats.totalThinkingTokens), BreakdownViolet)
                    MiniStat("正文输出", fmtTokens(totalResponse), palette.foreground)
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canCompact) {
                    FilledTonalButton(
                        onClick = {
                            onCompact()
                            onDismiss()
                        },
                        enabled = !isBusy && !isCompacting,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("压缩")
                    }
                }

                OutlinedButton(
                    onClick = {
                        val summary = buildString {
                            appendLine("模型: $modelLabel")
                            if (windowKnown) {
                                appendLine(
                                    "上下文: ${fmtTokens(safeUsed)} / ${fmtTokens(safeWindow)} (${String.format(Locale.US, "%.1f%%", safePercent)})",
                                )
                            } else {
                                appendLine("上下文: ${fmtTokens(safeUsed)} tokens (容量未知)")
                            }
                            if (hasCacheMetrics) {
                                appendLine(
                                    "缓存命中率: 本轮 ${String.format(Locale.US, "%.1f%%", stats.turnCacheHitRate)} · 累计 ${String.format(Locale.US, "%.1f%%", stats.cumulativeCacheHitRate)}",
                                )
                            }
                            if (hasSpeedOrTtft) {
                                appendLine(
                                    "性能: 速率 ${stats.lastTurnSpeedTps?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—"} · 首字 ${stats.lastTurnTtftMs?.let { "${it}ms" } ?: "—"}",
                                )
                            }
                            appendLine(
                                "累计: 新输入 ${fmtTokens(stats.totalInputTokens)} | 缓存读 ${fmtTokens(stats.totalCachedTokens)} | 思考 ${fmtTokens(stats.totalThinkingTokens)} | 输出 ${fmtTokens(stats.totalOutputTokens)}",
                            )
                            if (hasCostMetrics) {
                                appendLine("估算费用: ${String.format(Locale.US, "$%.4f", stats.totalCostUsd)}")
                            }
                        }
                        clipboard.setText(AnnotatedString(summary))
                        Toast.makeText(context, "上下文统计已复制", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制")
                }

                OutlinedButton(
                    onClick = {
                        onClear()
                        onDismiss()
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("清空")
                }
            }
        }
    }
}

@Composable
private fun TelemetryMiniCard(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(0.5.dp, palette.border, RoundedCornerShape(15.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.mutedText, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
            ),
            color = valueColor,
            maxLines = 1,
        )
        Text(sub, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText, maxLines = 1)
    }
}

@Composable
private fun MiniStat(label: String, value: String, valueColor: Color) {
    val palette = LocalKeyCodePalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
            ),
            color = valueColor,
        )
    }
}
