package dev.keycode.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ContextStats
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import java.util.Locale

internal enum class CachePillState {
    /** 缓存温热且命中率高（≥70%）。 */
    WARM_HIGH,

    /** 缓存温热且命中率一般（<70%）。 */
    WARM_MID,

    /** 已有缓存记录但已超过 TTL，下轮续聊预计需重读。 */
    COOLING,

    /** 有命中率统计，但暂无可用 TTL 时间戳。 */
    NEUTRAL,
}

internal data class CacheHitPillSpec(
    val ratePercent: Double,
    val valueText: String,
    val statusText: String?,
    val compactStatusText: String?,
    val state: CachePillState,
    val ttlFraction: Float,
    val isTurnScoped: Boolean,
)

internal fun formatCacheHitPercentCompact(ratePercent: Double): String {
    val clamped = ratePercent.coerceIn(0.0, 100.0)
    if (clamped <= 0.0) return "0%"
    return if (clamped < 10.0) {
        val oneDec = String.format(Locale.US, "%.1f", clamped)
        val trimmed = if (oneDec.endsWith(".0")) oneDec.dropLast(2) else oneDec
        "$trimmed%"
    } else {
        String.format(Locale.US, "%.0f%%", clamped)
    }
}

private fun formatCompactWarmthLabel(warmth: PromptCacheWarmth): String =
    if (warmth.isWarm) {
        val remSec = (warmth.remainingMs / 1000L).coerceAtLeast(1L)
        val m = remSec / 60L
        if (m > 0L) "剩 ${m}m" else "剩 ${remSec}s"
    } else {
        val overMin = ((warmth.elapsedMs - warmth.ttlMs) / 60_000L).coerceAtLeast(1L)
        if (overMin >= 60L) "已冷 ${overMin / 60L}h" else "已冷 ${overMin}m"
    }

internal fun resolveCacheHitPillSpec(
    stats: ContextStats,
    nowMs: Long = System.currentTimeMillis(),
): CacheHitPillSpec? {
    val hasTurn = stats.turnCachedTokens > 0 || stats.turnCacheHitRate > 0.0
    val hasCumulative = stats.totalCachedTokens > 0 || stats.cumulativeCacheHitRate > 0.0
    if (!hasTurn && !hasCumulative) return null

    val isTurnScoped = hasTurn
    val rate = (if (isTurnScoped) stats.turnCacheHitRate else stats.cumulativeCacheHitRate).coerceIn(0.0, 100.0)
    val warmth = evaluatePromptCacheWarmth(stats, nowMs)
    val state = when {
        warmth != null && warmth.isWarm -> if (rate >= 70.0) CachePillState.WARM_HIGH else CachePillState.WARM_MID
        warmth != null -> CachePillState.COOLING
        else -> CachePillState.NEUTRAL
    }
    return CacheHitPillSpec(
        ratePercent = rate,
        valueText = formatCacheHitPercentCompact(rate),
        statusText = warmth?.pillText,
        compactStatusText = warmth?.let(::formatCompactWarmthLabel),
        state = state,
        ttlFraction = if (warmth?.isWarm == true) warmth.progressFraction else 0f,
        isTurnScoped = isTurnScoped,
    )
}

/**
 * 输入框底部紧凑缓存命中率微章：
 * - 四态语义（温热高命中 / 温热中命中 / 已冷却 / 仅累计），与上下文明细面板共享 TTL 计算；
 * - 温热态底部内嵌 1.5dp 实时 TTL 倒计时细条（仅在 Draw 阶段读取动画进度，零额外重组）；
 * - 冷却态改为镂空暗灰点 + 透明描边，一眼区分「上次高命中但已过 TTL」。
 */
@Composable
internal fun CacheHitRatePill(
    contextStats: ContextStats,
    isBento: Boolean = false,
    isY2k: Boolean = false,
    showStatusText: Boolean = false,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val mono = LocalCodeFontFamily.current

    var nowMs by remember(contextStats.lastRequestAt, contextStats.turnCachedTokens, contextStats.totalCachedTokens) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    val spec = remember(contextStats, nowMs) { resolveCacheHitPillSpec(contextStats, nowMs) } ?: return

    val animationsActive = LocalRunningAnimationsActive.current
    LaunchedEffect(
        contextStats.lastRequestAt,
        contextStats.cacheTtlMs,
        animationsActive,
        spec.state == CachePillState.WARM_HIGH || spec.state == CachePillState.WARM_MID,
    ) {
        if (animationsActive && (spec.state == CachePillState.WARM_HIGH || spec.state == CachePillState.WARM_MID)) {
            while (true) {
                delay(15_000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val cornerDp = when {
        isBento -> 4.dp
        isY2k -> 5.dp
        else -> 6.dp
    }
    val shape = remember(cornerDp) { RoundedCornerShape(cornerDp) }

    val targetBg = when (spec.state) {
        CachePillState.WARM_HIGH -> palette.success.copy(alpha = if (dark) 0.14f else 0.10f)
        CachePillState.WARM_MID -> palette.accent.copy(alpha = if (dark) 0.13f else 0.09f)
        CachePillState.COOLING -> Color.Transparent
        CachePillState.NEUTRAL -> palette.cardAlt.copy(alpha = if (dark) 0.42f else 0.52f)
    }
    val targetBorder = when (spec.state) {
        CachePillState.WARM_HIGH -> palette.success.copy(alpha = if (isBento || isY2k) 0.46f else if (dark) 0.28f else 0.22f)
        CachePillState.WARM_MID -> palette.accent.copy(alpha = if (isBento || isY2k) 0.46f else if (dark) 0.28f else 0.22f)
        CachePillState.COOLING -> palette.separator.copy(alpha = if (dark) 0.46f else 0.56f)
        CachePillState.NEUTRAL -> palette.separator.copy(alpha = if (dark) 0.34f else 0.40f)
    }
    val targetValueColor = when (spec.state) {
        CachePillState.WARM_HIGH -> palette.success
        CachePillState.WARM_MID -> palette.accent
        CachePillState.COOLING -> palette.mutedText
        CachePillState.NEUTRAL -> palette.secondaryText
    }
    val targetLabelColor = when (spec.state) {
        CachePillState.WARM_HIGH -> palette.success.copy(alpha = if (dark) 0.80f else 0.76f)
        CachePillState.WARM_MID -> palette.accent.copy(alpha = if (dark) 0.80f else 0.76f)
        CachePillState.COOLING -> palette.mutedText.copy(alpha = 0.82f)
        CachePillState.NEUTRAL -> palette.mutedText
    }

    val bgColorState = animateColorAsState(targetBg, MotionTokens.ColorFadeTween, label = "cache-pill-bg")
    val borderColorState = animateColorAsState(targetBorder, MotionTokens.ColorFadeTween, label = "cache-pill-border")
    val valueColorState = animateColorAsState(targetValueColor, MotionTokens.ColorFadeTween, label = "cache-pill-val")
    val labelColorState = animateColorAsState(targetLabelColor, MotionTokens.ColorFadeTween, label = "cache-pill-lbl")
    val ttlProgressState = animateFloatAsState(
        targetValue = spec.ttlFraction.coerceIn(0f, 1f),
        animationSpec = MotionTokens.ContainerSpring,
        label = "cache-pill-ttl",
    )
    val isWarm = spec.state == CachePillState.WARM_HIGH || spec.state == CachePillState.WARM_MID
    val dotIsHollow = spec.state == CachePillState.COOLING
    val accessibilityDesc = buildString {
        append(if (spec.isTurnScoped) "本轮提示词缓存命中率 " else "累计提示词缓存命中率 ")
        append(spec.valueText)
        spec.statusText?.let {
            append("，")
            append(it)
        }
    }
    val borderWidth = if (isBento || isY2k) 0.85.dp else 0.5.dp

    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.springPress(0.94f) else Modifier)
            .clip(shape)
            .drawWithContent {
                val radiusPx = cornerDp.toPx()
                val cr = CornerRadius(radiusPx, radiusPx)
                val bg = bgColorState.value
                if (bg.alpha > 0.005f) {
                    drawRoundRect(color = bg, cornerRadius = cr)
                }
                drawContent()
                val border = borderColorState.value
                if (border.alpha > 0.005f) {
                    val strokePx = borderWidth.toPx()
                    val half = strokePx * 0.5f
                    drawRoundRect(
                        color = border,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = cr,
                        style = Stroke(width = strokePx),
                    )
                }
                // 在 Draw 阶段直接绘制底边 1.75dp TTL 进度细条，避免 Box 子节点 fillMaxWidth() 撑满整行
                if (isWarm) {
                    val barH = 1.75.dp.toPx()
                    val topY = (size.height - barH).coerceAtLeast(0f)
                    val p = ttlProgressState.value.coerceIn(0f, 1f)
                    val valColor = valueColorState.value
                    drawRect(
                        color = valColor.copy(alpha = 0.14f),
                        topLeft = Offset(0f, topY),
                        size = Size(size.width, barH),
                    )
                    if (p > 0f) {
                        val fillW = (size.width * p).coerceAtLeast(2.dp.toPx().coerceAtMost(size.width))
                        drawRoundRect(
                            color = valColor.copy(alpha = 0.78f),
                            topLeft = Offset(0f, topY),
                            size = Size(fillW, barH),
                            cornerRadius = CornerRadius(barH * 0.5f, barH * 0.5f),
                        )
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityDesc
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .padding(
                    start = 5.dp,
                    end = 5.5.dp,
                    top = 2.dp,
                    bottom = if (isWarm) 3.dp else 2.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // 语义圆点：单节点 drawBehind 直绘，温热态实心亮色，冷却态镂空暗灰
            Spacer(
                modifier = Modifier
                    .size(5.dp)
                    .drawBehind {
                        val r = size.minDimension * 0.5f
                        val valColor = valueColorState.value
                        if (dotIsHollow) {
                            val strokeW = 1.15.dp.toPx()
                            drawCircle(
                                color = valColor.copy(alpha = 0.72f),
                                radius = (r - strokeW * 0.5f).coerceAtLeast(1f),
                                style = Stroke(width = strokeW),
                            )
                        } else {
                            drawCircle(
                                color = valColor,
                                radius = r,
                            )
                        }
                    },
            )
            CachePillLabels(
                valueText = spec.valueText,
                compactStatusText = if (showStatusText) spec.compactStatusText else null,
                valueColorState = valueColorState,
                labelColorState = labelColorState,
            )
        }
    }
}

@Composable
private fun CachePillLabels(
    valueText: String,
    compactStatusText: String?,
    valueColorState: androidx.compose.runtime.State<Color>,
    labelColorState: androidx.compose.runtime.State<Color>,
) {
    val mono = LocalCodeFontFamily.current
    val labelColor = labelColorState.value
    val valueColor = valueColorState.value
    Text(
        text = "缓存",
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.5.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Medium,
        ),
        color = labelColor,
        maxLines = 1,
    )
    Text(
        text = valueText,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = mono,
            fontFeatureSettings = "tnum",
        ),
        color = valueColor,
        maxLines = 1,
    )
    if (!compactStatusText.isNullOrBlank()) {
        Text(
            text = "· $compactStatusText",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = mono,
                fontFeatureSettings = "tnum",
            ),
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
