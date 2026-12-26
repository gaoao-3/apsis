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
import androidx.compose.runtime.State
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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.ContextBreakdownCategory
import dev.keycode.app.data.ContextStats
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

private val BreakdownCyan = Color(0xFF4E9DE0)
private val BreakdownViolet = Color(0xFFA78BFA)
private val BreakdownRose = Color(0xFFF472B6)
private val BreakdownTeal = Color(0xFF2EC4B6)
private val BreakdownAmber = Color(0xFFD68C45)
private val BreakdownGold = Color(0xFFE0B84F)
private val BreakdownSky = Color(0xFF7EB8DA)
private val BreakdownCoral = Color(0xFFE07B53)
private val BreakdownFallbackPalette = listOf(
    BreakdownCyan,
    BreakdownViolet,
    BreakdownTeal,
    BreakdownAmber,
    BreakdownRose,
    BreakdownGold,
    BreakdownSky,
    BreakdownCoral,
)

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
        "runtime" -> "引擎实测"
        "catalog" -> "模型目录"
        "inferred" -> "模型族推断"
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
    val rawCached = if (stats.turnCachedTokens > 0) stats.turnCachedTokens else stats.totalCachedTokens
    if (rawCached <= 0) return null
    // 多步工具调用回合内 turnCachedTokens 是多次请求的累计缓存读；单次续聊实际重读的前缀不会超过当前窗口占用。
    val cachedTokens = if (stats.contextTokens > 0) {
        rawCached.coerceAtMost(stats.contextTokens)
    } else {
        rawCached
    }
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
            "${agoText}发起请求 · 过期前续聊省约 90% 输入开销"
        } else {
            "${agoText}发起请求 · 续聊将重读约 ${fmtTokens(cachedTokens)} tokens"
        },
    )
}

fun isPromptCacheWarm(stats: ContextStats, nowMs: Long = System.currentTimeMillis()): Boolean {
    val warmth = evaluatePromptCacheWarmth(stats, nowMs)
    if (warmth != null) return warmth.isWarm
    return stats.turnCacheHitRate > 0.5 || stats.cumulativeCacheHitRate > 0.5
}

/**
 * 覆盖传统 5 类及 Antigravity Hub 全部 10 类 TokenType 的互不碰撞语义色（对齐 agy web 官方图表色盘）。
 */
internal fun breakdownCategoryColor(id: String, palette: KeyCodePalette): Color =
    when (id.uppercase(Locale.US)) {
        "SYSTEM", "TOKEN_TYPE_SYSTEM_PROMPT" -> BreakdownCyan
        "TOOLS", "TOKEN_TYPE_TOOLS" -> BreakdownViolet
        "SKILLS", "TOKEN_TYPE_SKILLS" -> BreakdownTeal
        "CONVERSATION", "TOKEN_TYPE_CHAT_MESSAGES" -> palette.success
        "THINKING", "SUBAGENTS", "TOKEN_TYPE_SUBAGENTS" -> BreakdownRose
        "PLUGINS", "TOKEN_TYPE_PLUGINS" -> BreakdownAmber
        "RULES", "TOKEN_TYPE_RULES" -> BreakdownGold
        "TOOLS_MCP", "MCP_TOOLS", "TOKEN_TYPE_MCP_TOOLS" -> BreakdownSky
        "TOOL_OUTPUTS" -> palette.warning
        "WORKFLOWS", "TOKEN_TYPE_WORKFLOWS", "FLOWS", "TOKEN_TYPE_FLOWS" -> BreakdownCoral
        else -> {
            val h = (id.hashCode() and 0x7fffffff) % BreakdownFallbackPalette.size
            BreakdownFallbackPalette[h]
        }
    }

internal fun formatBreakdownCategoryLabel(id: String, rawLabel: String): String =
    when (id.uppercase(Locale.US)) {
        "TOKEN_TYPE_SYSTEM_PROMPT" -> "系统提示词"
        "TOKEN_TYPE_TOOLS" -> "内置工具"
        "TOKEN_TYPE_SKILLS" -> "技能"
        "TOKEN_TYPE_CHAT_MESSAGES" -> "对话消息"
        "TOKEN_TYPE_SUBAGENTS" -> "子代理"
        "TOKEN_TYPE_PLUGINS" -> "插件"
        "TOKEN_TYPE_RULES" -> "规则"
        "TOKEN_TYPE_MCP_TOOLS" -> "MCP 工具"
        "TOKEN_TYPE_WORKFLOWS" -> "工作流"
        "TOKEN_TYPE_FLOWS" -> "流程"
        else -> rawLabel.ifBlank { id }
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
    val palette = LocalKeyCodePalette.current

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
        !windowKnown -> palette.accent
        healthLevel == ContextHealthLevel.CRITICAL -> palette.danger
        healthLevel == ContextHealthLevel.HIGH -> palette.warning
        healthLevel == ContextHealthLevel.MODERATE -> palette.accent
        else -> palette.success
    }

    val breakdownItems = remember(stats.breakdown) {
        stats.breakdown.filter { it.tokens > 0 }.sortedByDescending { it.tokens }
    }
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
            ContextDetailsSheetHeader(
                hasCacheOrWarmth = hasCacheMetrics || cacheWarmth != null,
                modelLabel = modelLabel,
                windowSource = stats.contextWindowSource,
                healthText = healthText,
                healthBg = healthBg,
                healthFg = healthFg,
            )

            // ── Zone 1 · Hero Context Gauge Panel ──
            ContextHeroGaugeCard(
                stats = stats,
                safeWindow = safeWindow,
                windowKnown = windowKnown,
                safeUsed = safeUsed,
                remainingTokens = remainingTokens,
                safePercent = safePercent,
                isCompacting = isCompacting,
                canCompact = canCompact,
                heroPctColor = heroPctColor,
                breakdownItems = breakdownItems,
                breakdownTotal = breakdownTotal,
                breakdownExpanded = breakdownExpanded,
                onToggleBreakdown = { breakdownExpanded = !breakdownExpanded },
                gaugeAnimProgressState = gaugeAnimProgressState,
                chevronRotationState = chevronRotationState,
            )

            // ── Zone 2A · Compact Prompt Cache Warmth Card ──
            if (cacheWarmth != null) {
                ContextCacheWarmthCard(
                    cacheWarmth = cacheWarmth,
                    gaugeAnimProgressState = gaugeAnimProgressState,
                )
            }

            // ── Zone 2B · Unified Telemetry & Cumulative Token Instrument Card ──
            if (hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics || hasTokenSummary) {
                ContextTelemetryInstrumentCard(
                    stats = stats,
                    hasCacheMetrics = hasCacheMetrics,
                    hasSpeedOrTtft = hasSpeedOrTtft,
                    hasCostMetrics = hasCostMetrics,
                    hasTokenSummary = hasTokenSummary,
                )
            }

            // ── Zone 3 · Dual-Mode Tactile Action Footer ────────────────────
            ContextDetailsActionFooter(
                stats = stats,
                modelLabel = modelLabel,
                safeWindow = safeWindow,
                windowKnown = windowKnown,
                safeUsed = safeUsed,
                safePercent = safePercent,
                healthLevel = healthLevel,
                hasCacheMetrics = hasCacheMetrics,
                hasSpeedOrTtft = hasSpeedOrTtft,
                hasCostMetrics = hasCostMetrics,
                isCompacting = isCompacting,
                isBusy = isBusy,
                canCompact = canCompact,
                onCompact = onCompact,
                onClear = onClear,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun ContextDetailsSheetHeader(
    hasCacheOrWarmth: Boolean,
    modelLabel: String,
    windowSource: String?,
    healthText: String,
    healthBg: Color,
    healthFg: Color,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (hasCacheOrWarmth) "上下文与缓存" else "上下文窗口",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
            )
            val sourceLabel = formatWindowSourceLabel(windowSource)
            val subtitle = buildString {
                append(modelLabel.ifBlank { "当前会话模型" })
                if (sourceLabel.isNotEmpty()) append(" · $sourceLabel")
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        ContextStatusBadge(
            text = healthText,
            bg = healthBg,
            fg = healthFg,
        )
    }
}

@Composable
private fun ContextHeroGaugeCard(
    stats: ContextStats,
    safeWindow: Int,
    windowKnown: Boolean,
    safeUsed: Int,
    remainingTokens: Int,
    safePercent: Double,
    isCompacting: Boolean,
    canCompact: Boolean,
    heroPctColor: Color,
    breakdownItems: List<ContextBreakdownCategory>,
    breakdownTotal: Int,
    breakdownExpanded: Boolean,
    onToggleBreakdown: () -> Unit,
    gaugeAnimProgressState: State<Float>,
    chevronRotationState: State<Float>,
) {
    val palette = LocalKeyCodePalette.current
    val heroShape = RoundedCornerShape(16.dp)
    val heroModifier =
        Modifier
            .fillMaxWidth()
            .clip(heroShape)
            .background(palette.card)
            .border(0.75.dp, palette.separator.copy(alpha = 0.50f), heroShape)
            .padding(14.dp)
    val heroLabelColor = palette.mutedText
    val heroSecondaryColor = palette.secondaryText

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
                            fontSize = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = heroPctColor,
                    )
                    Text(
                        text = if (windowKnown) "${fmtTokens(safeUsed)} / ${fmtTokens(safeWindow)}" else "上限未知",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = heroSecondaryColor,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }

            if (windowKnown) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "剩余可用",
                        style = MaterialTheme.typography.labelSmall,
                        color = heroLabelColor,
                    )
                    Text(
                        text = fmtTokens(remainingTokens),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.foreground.copy(alpha = 0.88f),
                    )
                }
            }
        }

        // Proportional multi-segment pill bar (aligned with agy web Qkf: strict proportional widths inside filled capsule)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val trackColor = palette.foreground.copy(alpha = 0.08f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape),
            ) {
                val animFillRatio = ((safePercent / 100.0).toFloat().coerceIn(0f, 1f)) * gaugeAnimProgressState.value
                drawRect(color = trackColor, size = size)
                if (windowKnown && safeUsed > 0 && animFillRatio > 0f) {
                    val totalFillW = (size.width * animFillRatio)
                        .coerceAtLeast(6.dp.toPx())
                        .coerceAtMost(size.width)
                    val pillRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                    if (breakdownItems.isNotEmpty()) {
                        val fillClip = Path().apply {
                            addRoundRect(RoundRect(0f, 0f, totalFillW, size.height, pillRadius))
                        }
                        clipPath(fillClip) {
                            var cursorX = 0f
                            breakdownItems.forEachIndexed { idx, item ->
                                val segFrac = item.tokens.toFloat() / breakdownTotal.toFloat()
                                val segW = if (idx == breakdownItems.lastIndex) {
                                    (totalFillW - cursorX).coerceAtLeast(0f)
                                } else {
                                    (totalFillW * segFrac).coerceAtLeast(0f)
                                }
                                if (segW > 0f) {
                                    drawRect(
                                        color = breakdownCategoryColor(item.id, palette),
                                        topLeft = Offset(cursorX, 0f),
                                        size = Size(segW + 0.5f, size.height),
                                    )
                                    cursorX += segW
                                }
                            }
                        }
                    } else {
                        drawRoundRect(
                            color = heroPctColor,
                            topLeft = Offset.Zero,
                            size = Size(totalFillW, size.height),
                            cornerRadius = pillRadius,
                        )
                    }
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
                        else -> "上限 ${fmtTokens(safeWindow)}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = heroLabelColor,
                )
            }

            val compactionHintText = when {
                isCompacting -> "正在压缩上下文并保留关键脉络…"
                canCompact && windowKnown -> "需要时由引擎自动压缩早期上下文，也可随时手动压缩"
                !canCompact && windowKnown && safePercent >= 80.0 ->
                    "上下文已接近上限，可随时开启新会话"
                else -> null
            }
            if (compactionHintText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_t3_compact,
                        size = 12.5.dp,
                        tint = palette.mutedText.copy(alpha = 0.82f),
                    )
                    Text(
                        text = compactionHintText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = palette.mutedText,
                    )
                }
            }
        }

        if (breakdownItems.isNotEmpty()) {
            ContextBreakdownSection(
                breakdownItems = breakdownItems,
                safeWindow = safeWindow,
                windowKnown = windowKnown,
                breakdownExpanded = breakdownExpanded,
                chevronRotationState = chevronRotationState,
                onToggleBreakdown = onToggleBreakdown,
            )
        }
    }
}

@Composable
private fun ContextBreakdownSection(
    breakdownItems: List<ContextBreakdownCategory>,
    safeWindow: Int,
    windowKnown: Boolean,
    breakdownExpanded: Boolean,
    chevronRotationState: State<Float>,
    onToggleBreakdown: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val heroLabelColor = palette.mutedText
    val heroSecondaryColor = palette.secondaryText
    val heroPrimaryTextColor = palette.foreground
    HorizontalDivider(
        color = palette.separator.copy(alpha = 0.45f),
        thickness = 0.75.dp,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleBreakdown()
            }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "构成明细 · ${breakdownItems.size} 项",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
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
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(itemColor),
                        )
                        Text(
                            text = formatBreakdownCategoryLabel(item.id, item.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = heroPrimaryTextColor.copy(alpha = 0.90f),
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
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = heroPrimaryTextColor.copy(alpha = 0.92f),
                        )
                        if (windowKnown) {
                            Text(
                                text = if (pctOfWindow > 0.0 && pctOfWindow < 0.1) "<0.1%" else String.format(Locale.US, "%.1f%%", pctOfWindow),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = heroLabelColor,
                                textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(min = 38.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextCacheWarmthCard(
    cacheWarmth: PromptCacheWarmth,
    gaugeAnimProgressState: State<Float>,
) {
    val palette = LocalKeyCodePalette.current
    val warmthAccent = if (cacheWarmth.isWarm) palette.success else palette.warning
    // 克制细线缓存状态卡（去掉厚重侧边彩条，与上方灰字自动压缩提示和谐统一）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .border(0.75.dp, palette.separator.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
                        .clip(CircleShape)
                        .background(warmthAccent.copy(alpha = 0.85f)),
                )
                Text(
                    text = cacheWarmth.headline,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.foreground.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = fmtTokens(cacheWarmth.cachedTokens),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.mutedText,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = cacheWarmth.pillText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = warmthAccent.copy(alpha = 0.90f),
            )
        }

        // Slim decay bar
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        ) {
            val frac = (cacheWarmth.progressFraction * gaugeAnimProgressState.value).coerceIn(0f, 1f)
            val r = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
            drawRoundRect(color = palette.chrome, size = size, cornerRadius = r)
            if (frac > 0f) {
                drawRoundRect(
                    color = warmthAccent.copy(alpha = 0.82f),
                    size = Size(size.width * frac, size.height),
                    cornerRadius = r,
                )
            }
        }

        Text(
            text = cacheWarmth.detail,
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContextTelemetryInstrumentCard(
    stats: ContextStats,
    hasCacheMetrics: Boolean,
    hasSpeedOrTtft: Boolean,
    hasCostMetrics: Boolean,
    hasTokenSummary: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    val deckMod =
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(0.75.dp, palette.separator.copy(alpha = 0.50f), RoundedCornerShape(16.dp))
    val dividerColor = palette.separator.copy(alpha = 0.45f)

    Column(modifier = deckMod) {
        if (hasCacheMetrics || hasSpeedOrTtft || hasCostMetrics) {
            val cacheValue =
                if (hasCacheMetrics) String.format(Locale.US, "%.1f%%", stats.turnCacheHitRate.coerceIn(0.0, 100.0)) else "—"
            val cacheSub =
                if (hasCacheMetrics) String.format(Locale.US, "累计 %.1f%%", stats.cumulativeCacheHitRate.coerceIn(0.0, 100.0)) else "暂无缓存"
            val cacheColor = if (hasCacheMetrics) palette.success else palette.mutedText
            val speedValue =
                stats.lastTurnSpeedTps?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.0f t/s", it) } ?: "—"
            val speedSub = if ((stats.lastTurnSpeedTps ?: 0.0) > 0.0) "流式实测" else "等待回复"
            val ttftValue = stats.lastTurnTtftMs?.takeIf { it > 0L }?.let { ms ->
                if (ms >= 1000L) String.format(Locale.US, "%.1fs", ms / 1000.0) else "${ms}ms"
            } ?: "—"

            if (hasCostMetrics) {
                // 有费用数据时采用 2×2 仪表网格，确保「累计费用」与「首字延迟」同时清晰展示且不拥挤
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            val strokeW = 0.75.dp.toPx()
                            val padY = 13.dp.toPx()
                            val h = (size.height - padY * 2f).coerceAtLeast(0f)
                            drawRect(dividerColor, Offset(size.width / 2f, padY), Size(strokeW, h))
                        }
                        .padding(vertical = 11.dp),
                ) {
                    TelemetryCell(
                        label = "本轮缓存命中",
                        value = cacheValue,
                        sub = cacheSub,
                        valueColor = cacheColor,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "累计费用",
                        value = String.format(Locale.US, "$%.3f", stats.totalCostUsd),
                        sub = "按量估算",
                        valueColor = palette.warning,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(color = dividerColor, thickness = 0.75.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            val strokeW = 0.75.dp.toPx()
                            val padY = 13.dp.toPx()
                            val h = (size.height - padY * 2f).coerceAtLeast(0f)
                            drawRect(dividerColor, Offset(size.width / 2f, padY), Size(strokeW, h))
                        }
                        .padding(vertical = 11.dp),
                ) {
                    TelemetryCell(
                        label = "输出速率",
                        value = speedValue,
                        sub = speedSub,
                        valueColor = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "首字延迟",
                        value = ttftValue,
                        sub = "TTFT",
                        valueColor = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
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
                        value = cacheValue,
                        sub = cacheSub,
                        valueColor = cacheColor,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "输出速率",
                        value = speedValue,
                        sub = speedSub,
                        valueColor = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "首字延迟",
                        value = ttftValue,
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
                    .background(palette.cardAlt)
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

@Composable
private fun ContextDetailsActionFooter(
    stats: ContextStats,
    modelLabel: String,
    safeWindow: Int,
    windowKnown: Boolean,
    safeUsed: Int,
    safePercent: Double,
    healthLevel: ContextHealthLevel,
    hasCacheMetrics: Boolean,
    hasSpeedOrTtft: Boolean,
    hasCostMetrics: Boolean,
    isCompacting: Boolean,
    isBusy: Boolean,
    canCompact: Boolean,
    onCompact: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val palette = LocalKeyCodePalette.current
    val emphasizeCompact = healthLevel == ContextHealthLevel.HIGH || healthLevel == ContextHealthLevel.CRITICAL
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (canCompact) {
            ContextActionButton(
                label = if (isCompacting) "压缩中…" else "压缩",
                iconRes = R.drawable.ic_t3_compact,
                enabled = !isBusy && !isCompacting,
                bg = if (emphasizeCompact) palette.accent else palette.accent.copy(alpha = 0.13f),
                fg = if (emphasizeCompact) palette.onAccent else palette.accent,
                borderColor = if (emphasizeCompact) palette.accent else palette.accent.copy(alpha = 0.28f),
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
            iconRes = R.drawable.ic_kc_copy,
            enabled = true,
            bg = palette.foreground.copy(alpha = 0.05f),
            fg = palette.foreground.copy(alpha = 0.88f),
            borderColor = palette.separator.copy(alpha = 0.65f),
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
            bg = palette.danger.copy(alpha = 0.08f),
            fg = palette.danger.copy(alpha = 0.92f),
            borderColor = palette.danger.copy(alpha = 0.24f),
            modifier = Modifier.weight(1f),
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClear()
                onDismiss()
            },
        )
    }
}

@Composable
private fun ContextStatusBadge(
    text: String,
    bg: Color,
    fg: Color,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(0.5.dp, fg.copy(alpha = 0.22f), shape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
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
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
        )
        Text(sub, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = palette.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
        )
    }
}

@Composable
private fun ContextActionButton(
    label: String,
    icon: ImageVector? = null,
    iconRes: Int? = null,
    enabled: Boolean,
    bg: Color,
    fg: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val surfaceMod =
        Modifier
            .clip(shape)
            .background(bg)
            .border(0.75.dp, borderColor, shape)
    Row(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(surfaceMod)
            .springPress(targetScale = 0.96f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            KcIcon(resId = iconRes, tint = fg, size = 14.dp)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = fg,
            maxLines = 1,
        )
    }
}
