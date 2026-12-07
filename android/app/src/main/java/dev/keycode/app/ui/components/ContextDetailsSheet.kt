package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ContextStats
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private val BreakdownCyan = Color(0xFF38BDF8)
private val BreakdownViolet = Color(0xFFA78BFA)
private val BreakdownRose = Color(0xFFF472B6)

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
            "${agoText}缓存 · 过期前续聊省约 90% 输入开销"
        } else {
            "${agoText}回复 · 续聊将重读约 ${fmtTokens(cachedTokens)} tokens"
        },
    )
}

fun isPromptCacheWarm(stats: ContextStats, nowMs: Long = System.currentTimeMillis()): Boolean {
    val warmth = evaluatePromptCacheWarmth(stats, nowMs)
    if (warmth != null) return warmth.isWarm
    return stats.turnCacheHitRate > 0.5 || stats.cumulativeCacheHitRate > 0.5
}

/**
 * 5 类上下文明细采用互不碰撞的语义色，彻底消除复古深色主题下工具定义与工具输出撞色问题。
 */
private fun breakdownCategoryColor(id: String, palette: KeyCodePalette): Color =
    when (id) {
        "system" -> BreakdownCyan
        "tools_mcp" -> BreakdownViolet
        "conversation" -> palette.success
        "tool_outputs" -> palette.warning
        "thinking" -> BreakdownRose
        else -> palette.mutedText
    }

private fun healthBadgeSpec(
    level: ContextHealthLevel,
    canCompact: Boolean,
    palette: KeyCodePalette,
): Triple<String, Color, Color> =
    when (level) {
        ContextHealthLevel.AMPLED -> Triple("充裕", palette.success.copy(alpha = 0.16f), palette.success)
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
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(stats.lastRequestAt) {
        while (true) {
            delay(10_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    var breakdownExpanded by remember { mutableStateOf(true) }
    var gaugeEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // 等 ModalBottomSheet 首帧 DialogWindow 挂载并滑入后再启动 420ms 进度条动画，避免首帧叠加长组合
        delay(48L)
        gaugeEntered = true
    }

    val safeWindow = stats.contextWindow.coerceAtLeast(0)
    val windowKnown = safeWindow > 0
    val safeUsed = stats.contextTokens.coerceAtLeast(0)
    val remainingTokens = if (windowKnown) (safeWindow - safeUsed).coerceAtLeast(0) else 0
    val safePercent = if (windowKnown) stats.contextPercent.coerceIn(0.0, 100.0) else 0.0

    // 保留 State<Float> 仅在 Canvas draw 阶段读取 .value，动画全程 0 次触发整页重组
    val gaugeAnimProgressState = animateFloatAsState(
        targetValue = if (gaugeEntered) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "context-gauge-reveal",
    )
    val chevronRotationState = animateFloatAsState(
        targetValue = if (breakdownExpanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "context-breakdown-chevron",
    )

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
    // 百分比主色调与健康度徽章完全对齐，避免“充裕(绿)”配“黄色百分比”的视觉割裂
    val heroPctColor = when {
        !windowKnown -> if (isRetro) retro.lcdInk else palette.accent
        healthLevel == ContextHealthLevel.CRITICAL -> palette.danger
        healthLevel == ContextHealthLevel.HIGH -> palette.warning
        healthLevel == ContextHealthLevel.MODERATE -> palette.accent
        else -> if (isRetro) retro.lcdInk else palette.success
    }

    val breakdownItems = remember(stats.breakdown) { stats.breakdown.filter { it.tokens > 0 } }
    val breakdownTotal = remember(breakdownItems, safeUsed) {
        breakdownItems.sumOf { it.tokens }.coerceAtLeast(safeUsed).coerceAtLeast(1)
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
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── Header + Status Badge ───────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (hasCacheMetrics || cacheWarmth != null) "上下文与缓存" else "上下文窗口",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    val sourceLabel = formatWindowSourceLabel(stats.contextWindowSource)
                    val subtitle = buildString {
                        append(modelLabel.ifBlank { "当前会话模型" })
                        if (sourceLabel.isNotEmpty()) append(" · $sourceLabel")
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                ContextStatusBadge(
                    text = healthText,
                    bg = healthBg,
                    fg = healthFg,
                    isRetro = isRetro,
                )
            }

            // ── Zone 1 · Hero Context Gauge Panel (Retro LCD Screen / Glass Card) ──
            val heroModifier = if (isRetro) {
                Modifier
                    .fillMaxWidth()
                    .retroLcdScreen(dark = dark, cornerRadius = 6.dp, hardShadowOffset = 2.dp)
                    .padding(13.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.card)
                    .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                    .padding(14.dp)
            }
            val heroLabelColor = if (isRetro) retro.lcdInkMuted else palette.mutedText
            val heroSecondaryColor = if (isRetro) retro.lcdInkMuted else palette.secondaryText
            val heroPrimaryTextColor = if (isRetro) retro.lcdInk else palette.foreground

            Column(
                modifier = heroModifier,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "上下文已用",
                            style = MaterialTheme.typography.labelSmall,
                            color = heroLabelColor,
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
                                    fontFamily = mono,
                                ),
                                color = heroPctColor,
                            )
                            Text(
                                text = if (windowKnown) "${fmtTokens(safeUsed)} / ${fmtTokens(safeWindow)}" else "上限未知",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = mono),
                                color = heroSecondaryColor,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }

                    if (windowKnown) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "剩余可用",
                                style = MaterialTheme.typography.labelSmall,
                                color = heroLabelColor,
                            )
                            Text(
                                text = fmtTokens(remainingTokens),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = mono,
                                ),
                                color = if (isRetro) retro.lcdInk else palette.success,
                            )
                        }
                    }
                }

                // Multi-segment telemetry bar (28-cell pixel LCD matrix in RETRO_LCD / sleek segmented bar in GLASS)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val trackColor = if (isRetro) retro.lcdBarOff else palette.separator.copy(alpha = 0.55f)
                    val thresholdColor = palette.warning.copy(alpha = 0.90f)
                    // 预计算最终满格状态下的 28 格配色表，draw 阶段零排序、零集合分配
                    val precomputedRetroCells = remember(isRetro, windowKnown, safeUsed, safePercent, breakdownItems, heroPctColor, palette) {
                        if (!isRetro || !windowKnown || safeUsed <= 0) {
                            emptyList()
                        } else {
                            val cellCount = 28
                            val targetCells = ((safePercent / 100.0).toFloat().coerceIn(0f, 1f) * cellCount)
                                .roundToInt()
                                .coerceIn(1, cellCount)
                            if (breakdownItems.isEmpty()) {
                                List(targetCells) { heroPctColor }
                            } else {
                                val itemSum = breakdownItems.sumOf { it.tokens }.coerceAtLeast(1).toDouble()
                                val counts = IntArray(breakdownItems.size)
                                if (targetCells >= breakdownItems.size) {
                                    counts.fill(1)
                                    var remain = targetCells - breakdownItems.size
                                    val exactExtra = breakdownItems.map { (it.tokens / itemSum) * remain }
                                    exactExtra.forEachIndexed { idx, v ->
                                        val whole = v.toInt()
                                        counts[idx] += whole
                                        remain -= whole
                                    }
                                    if (remain > 0) {
                                        exactExtra.indices
                                            .sortedByDescending { exactExtra[it] - exactExtra[it].toInt() }
                                            .take(remain)
                                            .forEach { counts[it] += 1 }
                                    }
                                } else {
                                    var remain = targetCells
                                    val exact = breakdownItems.map { (it.tokens / itemSum) * targetCells }
                                    exact.forEachIndexed { idx, v ->
                                        val whole = v.toInt()
                                        counts[idx] = whole
                                        remain -= whole
                                    }
                                    if (remain > 0) {
                                        exact.indices
                                            .sortedByDescending { exact[it] - exact[it].toInt() }
                                            .take(remain)
                                            .forEach { counts[it] += 1 }
                                    }
                                }
                                buildList(targetCells) {
                                    breakdownItems.forEachIndexed { idx, item ->
                                        val c = breakdownCategoryColor(item.id, palette)
                                        repeat(counts[idx]) { add(c) }
                                    }
                                }
                            }
                        }
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isRetro) 12.dp else 9.dp),
                    ) {
                        val animFillRatio = ((safePercent / 100.0).toFloat().coerceIn(0f, 1f)) * gaugeAnimProgressState.value
                        if (isRetro) {
                            val cellCount = 28
                            val gap = 2.dp.toPx()
                            val cellW = ((size.width - gap * (cellCount - 1)) / cellCount).coerceAtLeast(3f)
                            val activeCells = if (windowKnown && safeUsed > 0 && gaugeAnimProgressState.value > 0f) {
                                (precomputedRetroCells.size * gaugeAnimProgressState.value).roundToInt()
                                    .coerceIn(1, precomputedRetroCells.size.coerceAtLeast(1))
                            } else {
                                0
                            }
                            val cellRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                            for (i in 0 until cellCount) {
                                val cellColor = if (i < activeCells) {
                                    precomputedRetroCells.getOrElse(i) { heroPctColor }
                                } else {
                                    trackColor
                                }
                                drawRoundRect(
                                    color = cellColor,
                                    topLeft = Offset(i * (cellW + gap), 0f),
                                    size = Size(cellW, size.height),
                                    cornerRadius = cellRadius,
                                )
                            }
                        } else {
                            val radius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx())
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = radius,
                            )
                            if (windowKnown && safeUsed > 0 && animFillRatio > 0f) {
                                val totalFillW = (size.width * animFillRatio).coerceAtLeast(6.dp.toPx()).coerceAtMost(size.width)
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
                                        color = heroPctColor,
                                        topLeft = Offset.Zero,
                                        size = Size(totalFillW, size.height),
                                        cornerRadius = radius,
                                    )
                                }
                            }
                        }
                        if (canCompact && windowKnown) {
                            val markerX = size.width * 0.85f
                            drawLine(
                                color = thresholdColor,
                                start = Offset(markerX, 0f),
                                end = Offset(markerX, size.height),
                                strokeWidth = 1.75.dp.toPx(),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val leftCaption = when {
                            isCompacting -> "正在压缩上下文…"
                            stats.breakdownSource == "measured" -> "实测窗口构成"
                            stats.breakdownSource == "estimated" -> "按消息与工具输出估算"
                            windowKnown -> "已用 ${fmtTokens(safeUsed)} · 剩 ${fmtTokens(remainingTokens)}"
                            else -> "已用 ${fmtTokens(safeUsed)} tokens"
                        }
                        Text(
                            text = leftCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = heroSecondaryColor,
                        )
                        Text(
                            text = when {
                                !windowKnown -> "窗口上限未上报"
                                canCompact -> "自动压缩线 85%"
                                else -> "上限 ${fmtTokens(safeWindow)}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                            color = heroLabelColor,
                        )
                    }
                }

                // Collapsible Breakdown List with rotating chevron + inline proportional indicator
                if (breakdownItems.isNotEmpty()) {
                    HorizontalDivider(
                        color = if (isRetro) retro.border.copy(alpha = 0.55f) else palette.separator.copy(alpha = 0.5f),
                        thickness = 0.75.dp,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                breakdownExpanded = !breakdownExpanded
                            }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "构成明细 · ${breakdownItems.size} 项",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = heroSecondaryColor,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = heroLabelColor,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = chevronRotationState.value },
                        )
                    }
                    AnimatedVisibility(
                        visible = breakdownExpanded,
                        enter = expandVertically(MotionTokens.ExpandSpring) + fadeIn(MotionTokens.FadeTween),
                        exit = shrinkVertically(MotionTokens.ExpandSpring) + fadeOut(MotionTokens.FadeTween),
                    ) {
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
                                                .clip(if (isRetro) RoundedCornerShape(1.5.dp) else CircleShape)
                                                .background(itemColor),
                                        )
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = heroPrimaryTextColor,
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
                                                fontFamily = mono,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = heroPrimaryTextColor,
                                        )
                                        if (windowKnown) {
                                            Text(
                                                text = if (pctOfWindow > 0.0 && pctOfWindow < 0.1) "<0.1%" else String.format(Locale.US, "%.1f%%", pctOfWindow),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                                color = heroLabelColor,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.widthIn(min = 42.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Zone 2A · Compact Prompt Cache Warmth Card (Left Accent Strip) ──
            if (cacheWarmth != null) {
                val warmthAccent = if (cacheWarmth.isWarm) palette.success else palette.warning
                val cacheCardMod = if (isRetro) {
                    Modifier
                        .fillMaxWidth()
                        .retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = retro.card,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.5.dp,
                            shadowOffsetX = 1.5.dp,
                            shadowOffsetY = 2.dp,
                            topBevelColor = retro.topBevel,
                        )
                } else {
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(0.75.dp, warmthAccent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                }
                // 用 drawWithContent 绘制左侧 3.5dp 强调条，消除 IntrinsicSize.Min 二次测量开销
                Column(
                    modifier = cacheCardMod
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                color = warmthAccent,
                                topLeft = Offset.Zero,
                                size = Size(3.5.dp.toPx(), size.height),
                            )
                        }
                        .padding(start = 15.5.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(if (isRetro) RoundedCornerShape(1.dp) else CircleShape)
                                        .background(warmthAccent),
                                )
                                Text(
                                    text = cacheWarmth.headline,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = warmthAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = fmtTokens(cacheWarmth.cachedTokens),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = mono,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.secondaryText,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            ContextStatusBadge(
                                text = cacheWarmth.pillText,
                                bg = warmthAccent.copy(alpha = 0.14f),
                                fg = warmthAccent,
                                isRetro = isRetro,
                            )
                        }

                        // Slim decay bar
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isRetro) 5.dp else 4.dp),
                        ) {
                            val frac = (cacheWarmth.progressFraction * gaugeAnimProgressState.value).coerceIn(0f, 1f)
                            if (isRetro) {
                                val segs = 20
                                val gap = 2.dp.toPx()
                                val segW = ((size.width - gap * (segs - 1)) / segs).coerceAtLeast(3f)
                                val lit = (frac * segs).roundToInt().coerceIn(0, segs)
                                for (i in 0 until segs) {
                                    drawRect(
                                        color = if (i < lit) warmthAccent else retro.lcdBarOff,
                                        topLeft = Offset(i * (segW + gap), 0f),
                                        size = Size(segW, size.height),
                                    )
                                }
                            } else {
                                val r = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                drawRoundRect(color = palette.chrome, size = size, cornerRadius = r)
                                if (frac > 0f) {
                                    drawRoundRect(
                                        color = warmthAccent,
                                        size = Size(size.width * frac, size.height),
                                        cornerRadius = r,
                                    )
                                }
                            }
                        }

                        Text(
                            text = cacheWarmth.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }

            // ── Zone 2B · Unified Telemetry & Cumulative Token Instrument Card ──
            if (hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics || hasTokenSummary) {
                val deckMod = if (isRetro) {
                    Modifier
                        .fillMaxWidth()
                        .retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = retro.card,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.5.dp,
                            shadowOffsetX = 1.5.dp,
                            shadowOffsetY = 2.dp,
                            topBevelColor = retro.topBevel,
                        )
                } else {
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border, RoundedCornerShape(16.dp))
                }
                val dividerColor = if (isRetro) retro.border.copy(alpha = 0.55f) else palette.separator.copy(alpha = 0.55f)

                Column(modifier = deckMod) {
                    if (hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawWithContent {
                                    drawContent()
                                    val strokeW = 0.75.dp.toPx()
                                    val padY = 13.dp.toPx()
                                    val h = (size.height - padY * 2f).coerceAtLeast(0f)
                                    val x1 = size.width / 3f
                                    val x2 = size.width * 2f / 3f
                                    drawRect(dividerColor, Offset(x1, padY), Size(strokeW, h))
                                    drawRect(dividerColor, Offset(x2, padY), Size(strokeW, h))
                                }
                                .padding(vertical = 11.dp),
                        ) {
                            TelemetryCell(
                                label = "本轮缓存命中",
                                value = if (hasCacheMetrics) String.format(Locale.US, "%.1f%%", stats.turnCacheHitRate.coerceIn(0.0, 100.0)) else "—",
                                sub = if (hasCacheMetrics) String.format(Locale.US, "累计 %.1f%%", stats.cumulativeCacheHitRate.coerceIn(0.0, 100.0)) else "暂无缓存",
                                valueColor = if (hasCacheMetrics) palette.success else palette.mutedText,
                                modifier = Modifier.weight(1f),
                            )
                            TelemetryCell(
                                label = "输出速率",
                                value = stats.lastTurnSpeedTps?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.0f t/s", it) } ?: "—",
                                sub = if ((stats.lastTurnSpeedTps ?: 0.0) > 0.0) "流式实测" else "等待回复",
                                valueColor = palette.foreground,
                                modifier = Modifier.weight(1f),
                            )
                            if (hasCostMetrics) {
                                TelemetryCell(
                                    label = "累计费用",
                                    value = String.format(Locale.US, "$%.3f", stats.totalCostUsd),
                                    sub = "按量估算",
                                    valueColor = palette.warning,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                TelemetryCell(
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

                    if ((hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics) && hasTokenSummary) {
                        HorizontalDivider(color = dividerColor, thickness = 0.75.dp)
                    }

                    if (hasTokenSummary) {
                        val totalResponse = (stats.totalOutputTokens - stats.totalThinkingTokens).coerceAtLeast(0)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isRetro) retro.inputWell.copy(alpha = 0.72f) else palette.cardAlt)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            MiniStat("新输入", fmtTokens(stats.totalInputTokens), BreakdownCyan)
                            MiniStat("缓存读", fmtTokens(stats.totalCachedTokens), palette.success)
                            MiniStat("思考", fmtTokens(stats.totalThinkingTokens), BreakdownViolet)
                            MiniStat("正文", fmtTokens(totalResponse), palette.foreground)
                        }
                    }
                }
            }

            // ── Zone 3 · Dual-Mode Tactile Action Footer ────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canCompact) {
                    ContextActionButton(
                        label = if (isCompacting) "压缩中…" else "压缩",
                        icon = Icons.Rounded.Compress,
                        enabled = !isBusy && !isCompacting,
                        bg = if (isRetro) retro.sendYellow else palette.accent,
                        fg = if (isRetro) retro.sendYellowInk else palette.onAccent,
                        borderColor = if (isRetro) retro.border else palette.accent,
                        isRetro = isRetro,
                        retroShadow = retro.hardShadow,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCompact()
                            onDismiss()
                        },
                    )
                }

                ContextActionButton(
                    label = "复制",
                    icon = Icons.Rounded.ContentCopy,
                    enabled = true,
                    bg = if (isRetro) retro.card else palette.card,
                    fg = palette.foreground,
                    borderColor = if (isRetro) retro.border else palette.border,
                    isRetro = isRetro,
                    retroShadow = retro.hardShadow,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                )

                ContextActionButton(
                    label = "清空",
                    icon = Icons.Rounded.DeleteSweep,
                    enabled = !isBusy,
                    bg = palette.danger.copy(alpha = if (isRetro) 0.14f else 0.10f),
                    fg = palette.danger,
                    borderColor = palette.danger.copy(alpha = if (isRetro) 0.72f else 0.35f),
                    isRetro = isRetro,
                    retroShadow = retro.hardShadow,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClear()
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun ContextStatusBadge(
    text: String,
    bg: Color,
    fg: Color,
    isRetro: Boolean,
) {
    val shape = RoundedCornerShape(if (isRetro) 4.dp else 999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(if (isRetro) 1.dp else 0.5.dp, fg.copy(alpha = if (isRetro) 0.55f else 0.22f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = modifier.padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = valueColor,
            maxLines = 1,
        )
        Text(sub, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MiniStat(label: String, value: String, valueColor: Color) {
    val palette = LocalKeyCodePalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = valueColor,
        )
    }
}

@Composable
private fun ContextActionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    bg: Color,
    fg: Color,
    borderColor: Color,
    isRetro: Boolean,
    retroShadow: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(if (isRetro) 6.dp else 12.dp)
    val surfaceMod = if (isRetro) {
        Modifier.retroHardBox(
            cornerRadius = 6.dp,
            backgroundColor = bg,
            borderColor = borderColor,
            shadowColor = retroShadow,
            borderWidth = 1.5.dp,
            shadowOffsetX = 1.5.dp,
            shadowOffsetY = 2.dp,
        )
    } else {
        Modifier
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderColor, shape)
    }
    Row(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(surfaceMod)
            .springPress(targetScale = 0.95f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = fg,
            maxLines = 1,
        )
    }
}
