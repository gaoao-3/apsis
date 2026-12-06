package dev.keycode.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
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
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.PixelSegmentBar
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdScreen
import dev.keycode.app.ui.components.retroLcdTokens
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

private val UsageAccentViolet = Color(0xFF8B5CF6)
private val UsageAccentCyan = Color(0xFF06B6D4)
private val UsageDarkInputBlue = Color(0xFF38BDF8)
private val UsageDarkCacheWriteViolet = Color(0xFFA78BFA)
private val UsageAmberDeep = Color(0xFFEA580C)

private enum class UsageMainTab { OVERVIEW, QUOTA }
private enum class UsageMetricMode { TOKEN, COST }
private enum class UsageGroupBy { MODEL, CHANNEL, THREAD }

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

    var activeTab by remember { mutableStateOf(UsageMainTab.OVERVIEW) }
    var metricMode by remember { mutableStateOf(UsageMetricMode.COST) }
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

    LaunchedEffect(Unit) {
        store.fetchUsageStats(state.usageDays, usageScope)
        if (state.agyAccounts.isNotEmpty() && state.agyAccounts.all { it.quota == null }) {
            store.loadAgyQuotas(force = false)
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

    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val cardBg = if (isDark) palette.card.copy(alpha = 0.84f) else palette.card.copy(alpha = 0.92f)
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette)
            .then(
                if (isRetro) {
                    Modifier
                } else {
                    Modifier.background(
                        Brush.radialGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = if (isDark) 0.16f else 0.11f),
                                Color.Transparent,
                            ),
                            center = Offset(220f, 0f),
                            radius = 900f,
                        ),
                    )
                },
            ),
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
                            .then(
                                if (isRetro) {
                                    Modifier.retroHardBox(
                                        cornerRadius = 6.dp,
                                        backgroundColor = retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.75.dp,
                                        shadowOffsetX = 2.dp,
                                        shadowOffsetY = 2.dp,
                                        topBevelColor = retro.topBevel,
                                    )
                                } else {
                                    Modifier
                                        .clip(CircleShape)
                                        .background(cardBg)
                                        .border(0.75.dp, cardBorder, CircleShape)
                                },
                            )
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
                            if (activeTab == UsageMainTab.OVERVIEW) {
                                val isAllScope = usageScope != "apsis"
                                Row(
                                    modifier = Modifier
                                        .then(
                                            if (isRetro) {
                                                Modifier.retroLcdScreen(
                                                    dark = isDark,
                                                    cornerRadius = 4.dp,
                                                    borderWidth = 1.25.dp,
                                                )
                                            } else {
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isAllScope) palette.accentSoft else palette.cardAlt.copy(alpha = 0.88f),
                                                    )
                                                    .border(
                                                        0.65.dp,
                                                        if (isAllScope) palette.accent.copy(alpha = 0.35f) else cardBorder,
                                                        CircleShape,
                                                    )
                                            },
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val nextScope = if (isAllScope) "apsis" else "all"
                                            store.fetchUsageStats(usageRangeKeyToDays(selectedRangeKey), nextScope)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 2.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (isAllScope) "本机全部 ⇄" else "仅 Apsis ⇄",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                                        ),
                                        color = if (isRetro) retro.lcdInk else if (isAllScope) palette.accent else palette.foreground,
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
                            if (activeTab == UsageMainTab.OVERVIEW) {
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
                            if (activeTab == UsageMainTab.OVERVIEW && isBusySync) {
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
                        .then(
                            if (isRetro) {
                                Modifier.retroHardBox(
                                    cornerRadius = 6.dp,
                                    backgroundColor = retro.card,
                                    borderColor = retro.border,
                                    shadowColor = retro.hardShadow,
                                    borderWidth = 1.75.dp,
                                    shadowOffsetX = 2.dp,
                                    shadowOffsetY = 2.dp,
                                    topBevelColor = retro.topBevel,
                                )
                            } else {
                                Modifier
                                    .clip(CircleShape)
                                    .background(cardBg)
                                    .border(0.75.dp, cardBorder, CircleShape)
                            },
                        )
                        .clickable(enabled = !isSpinning) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (activeTab == UsageMainTab.QUOTA) {
                                if (orderedAgyAccounts.isNotEmpty()) {
                                    scope.launch { store.loadAgyQuotas(force = true) }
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
                    if (it == UsageMainTab.QUOTA && orderedAgyAccounts.isNotEmpty() && orderedAgyAccounts.all { a -> a.quota == null }) {
                        scope.launch { store.loadAgyQuotas(force = false) }
                    }
                },
                cardBorder = cardBorder,
                palette = palette,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            // Main scrollable body
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(MotionTokens.ContentEnterFadeTween) togetherWith fadeOut(MotionTokens.ContentExitFadeTween)
                },
                label = "usage-main-tab",
                modifier = Modifier.weight(1f),
            ) { tab ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (tab == UsageMainTab.OVERVIEW) {
                        // 1. 仅当默认账号余量告急 (<30%) 时亮出预警条；日常余量已内嵌于「账号额度」Tab 徽章中，释放 110dp+ 首屏空间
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

                        // 2. Time Range + Metric Toggle Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .then(
                                        if (isRetro) {
                                            Modifier.retroHardBox(
                                                cornerRadius = 6.dp,
                                                backgroundColor = retro.consoleShell,
                                                borderColor = retro.border,
                                                shadowColor = retro.hardShadow,
                                                borderWidth = 1.5.dp,
                                                shadowOffsetX = 1.5.dp,
                                                shadowOffsetY = 2.dp,
                                            )
                                        } else {
                                            Modifier
                                                .clip(CircleShape)
                                                .background(palette.cardAlt.copy(alpha = 0.85f))
                                                .border(0.6.dp, cardBorder, CircleShape)
                                        },
                                    )
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                listOf("24h" to "24h", "7d" to "7天", "30d" to "30天", "90d" to "90天").forEach { (key, label) ->
                                    val selected = selectedRangeKey == key
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (isRetro && selected) {
                                                    Modifier.retroLcdScreen(dark = isDark, cornerRadius = 4.dp, borderWidth = 1.25.dp)
                                                } else {
                                                    Modifier
                                                        .clip(if (isRetro) RoundedCornerShape(4.dp) else CircleShape)
                                                        .background(if (selected) palette.card else Color.Transparent)
                                                },
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                store.fetchUsageStats(usageRangeKeyToDays(key), usageScope)
                                            }
                                            .padding(horizontal = if (isRetro) 8.dp else 10.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                                            ),
                                            color = if (isRetro && selected) retro.lcdInk else if (selected) palette.foreground else palette.mutedText,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .then(
                                        if (isRetro) {
                                            Modifier.retroHardBox(
                                                cornerRadius = 6.dp,
                                                backgroundColor = retro.consoleShell,
                                                borderColor = retro.border,
                                                shadowColor = retro.hardShadow,
                                                borderWidth = 1.5.dp,
                                                shadowOffsetX = 1.5.dp,
                                                shadowOffsetY = 2.dp,
                                            )
                                        } else {
                                            Modifier
                                                .clip(CircleShape)
                                                .background(palette.cardAlt.copy(alpha = 0.85f))
                                                .border(0.6.dp, cardBorder, CircleShape)
                                        },
                                    )
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val isCost = metricMode == UsageMetricMode.COST
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (isRetro && !isCost) {
                                                Modifier.retroLcdScreen(dark = isDark, cornerRadius = 4.dp, borderWidth = 1.25.dp)
                                            } else {
                                                Modifier
                                                    .clip(if (isRetro) RoundedCornerShape(4.dp) else CircleShape)
                                                    .background(if (!isCost) palette.accent else Color.Transparent)
                                            },
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            metricMode = UsageMetricMode.TOKEN
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "Token",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isRetro) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                                        ),
                                        color = if (isRetro && !isCost) retro.lcdInk else if (!isCost) Color.White else palette.mutedText,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(if (isRetro) RoundedCornerShape(4.dp) else CircleShape)
                                        .then(
                                            if (isCost) {
                                                if (isRetro) {
                                                    Modifier
                                                        .background(retro.sendYellow)
                                                        .border(1.25.dp, retro.border, RoundedCornerShape(4.dp))
                                                } else {
                                                    Modifier.background(Brush.horizontalGradient(listOf(palette.warning, UsageAmberDeep)))
                                                }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            metricMode = UsageMetricMode.COST
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "真实费用",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isRetro) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                                        ),
                                        color = if (isCost) (if (isRetro) retro.sendYellowInk else Color.White) else palette.mutedText,
                                    )
                                }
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
                                metricMode = UsageMetricMode.COST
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
                        // QUOTA TAB: Fleet Summary Hero + Refined Account Cards
                        UsageQuotaTabContent(
                            accounts = orderedAgyAccounts,
                            refreshingAll = state.agyQuotaRefreshingAll,
                            refreshingIds = state.agyQuotaRefreshingIds,
                            refreshIntervalMinutes = state.agyQuotaRefreshIntervalMinutes,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            palette = palette,
                            onRefreshAccount = { id ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.loadAgyQuotas(accountId = id, force = true) }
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
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val dark = palette.canvas.luminance() < 0.18f
    val retro = retroLcdTokens(dark)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isRetro) {
                    Modifier.retroHardBox(
                        cornerRadius = 6.dp,
                        backgroundColor = retro.consoleShell,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.75.dp,
                        shadowOffsetX = 2.dp,
                        shadowOffsetY = 2.dp,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(15.dp))
                        .background(palette.cardAlt.copy(alpha = 0.85f))
                        .border(0.75.dp, cardBorder, RoundedCornerShape(15.dp))
                },
            )
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / 2
        val thumbOffset by animateDpAsState(
            targetValue = if (activeTab == UsageMainTab.OVERVIEW) 0.dp else segmentWidth,
            animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
            label = "usage-seg-offset",
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .height(36.dp)
                .then(
                    if (isRetro) {
                        Modifier.retroLcdScreen(dark = dark, cornerRadius = 4.dp, borderWidth = 1.25.dp)
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.card)
                    },
                ),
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
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(UsageMainTab.OVERVIEW) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "消耗总览",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (activeTab == UsageMainTab.OVERVIEW) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = if (activeTab == UsageMainTab.OVERVIEW) palette.foreground else palette.mutedText,
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(UsageMainTab.QUOTA) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "账号额度",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (activeTab == UsageMainTab.QUOTA) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = if (activeTab == UsageMainTab.QUOTA) palette.foreground else palette.mutedText,
                )
                if (defaultMinQuotaFraction != null) {
                    Spacer(Modifier.width(6.dp))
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
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                } else if (accountCount > 0) {
                    Spacer(Modifier.width(5.dp))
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
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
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
    val isRetroHero = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val darkHero = palette.canvas.luminance() < 0.18f
    val retroHero = retroLcdTokens(darkHero)
    val chartCacheReadColor = palette.success
    val chartInputColor = if (darkHero) UsageDarkInputBlue else palette.accent
    val chartCacheWriteColor = if (darkHero) UsageDarkCacheWriteViolet else UsageAccentCyan
    val chartOutputColor = palette.warning
    val chartThinkingColor = if (darkHero) UsageDarkCacheWriteViolet else UsageAccentViolet

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetroHero) {
                    Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retroHero.card,
                        borderColor = retroHero.border,
                        shadowColor = retroHero.hardShadow,
                        borderWidth = 1.75.dp,
                        shadowOffsetX = 2.5.dp,
                        shadowOffsetY = 2.5.dp,
                        topBevelColor = retroHero.topBevel,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(cardBg)
                        .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp))
                },
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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

        // Interactive Stacked Bar Chart with Average Line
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    val gridColor = palette.separator.copy(alpha = 0.45f)
                    val avgColor = if (isCost) palette.warning else palette.accent
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(138.dp)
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
                        val topPad = 26.dp.toPx()
                        val usableH = (size.height - topPad).coerceAtLeast(1f)

                        // Hairline reference grids
                        drawLine(gridColor, Offset(0f, topPad + usableH * 0.34f), Offset(size.width, topPad + usableH * 0.34f), 0.75.dp.toPx())
                        drawLine(gridColor, Offset(0f, topPad + usableH * 0.67f), Offset(size.width, topPad + usableH * 0.67f), 0.75.dp.toPx())

                        // Average dashed rule
                        if (avgDaily > 0.0 && peakDaily > 0.0) {
                            val avgRatio = (avgDaily / peakDaily).toFloat().coerceIn(0.08f, 0.96f)
                            val avgY = size.height - usableH * avgRatio
                            drawLine(
                                color = avgColor.copy(alpha = 0.55f),
                                start = Offset(0f, avgY),
                                end = Offset(size.width, avgY),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                            )
                        }

                        val count = dailyStats.size.coerceAtLeast(1)
                        val slotW = size.width / count
                        val barW = (slotW * 0.60f).coerceAtMost(22.dp.toPx()).coerceAtLeast(4.dp.toPx())

                        dailyStats.forEachIndexed { i, day ->
                            val value = if (isCost) day.cost else day.total.toDouble()
                            val isSelected = i == safeSelectedIdx
                            val x = i * slotW + (slotW - barW) / 2f
                            if (value <= 0.0) {
                                if (isSelected) {
                                    drawCircle(
                                        color = avgColor,
                                        radius = 2.6.dp.toPx(),
                                        center = Offset(x + barW / 2f, size.height - 4.dp.toPx()),
                                    )
                                }
                                return@forEachIndexed
                            }
                            val alpha = if (isSelected) 1f else if (darkHero) 0.56f else 0.44f
                            val ratio = (value / peakDaily).toFloat().coerceIn(0.08f, 1f)
                            val totalH = (usableH * ratio).coerceAtLeast(6.dp.toPx())
                            val topY = size.height - totalH

                            if (isSelected) {
                                drawCircle(
                                    color = avgColor,
                                    radius = 2.6.dp.toPx(),
                                    center = Offset(x + barW / 2f, (topY - 6.dp.toPx()).coerceAtLeast(3.dp.toPx())),
                                )
                            }

                            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            val segGap = 1.dp.toPx()
                            if (isCost) {
                                val denom = (day.inputCost + day.cacheReadCost + day.cacheWriteCost + day.outputCost).coerceAtLeast(0.0001)
                                if (day.inputCost + day.cacheReadCost + day.cacheWriteCost + day.outputCost <= 0.0) {
                                    drawRoundRect(
                                        color = chartOutputColor.copy(alpha = alpha),
                                        topLeft = Offset(x, topY),
                                        size = Size(barW, totalH),
                                        cornerRadius = corner,
                                    )
                                } else {
                                    val cacheH = totalH * ((day.cacheReadCost + day.cacheWriteCost) / denom).toFloat()
                                    val inH = totalH * (day.inputCost / denom).toFloat()
                                    val outH = (totalH - cacheH - inH).coerceAtLeast(0f)
                                    var y = size.height
                                    if (cacheH > 0.5f) {
                                        y -= cacheH
                                        val drawH = (cacheH - if (inH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                        drawRoundRect(chartCacheReadColor.copy(alpha = alpha), Offset(x, y + (cacheH - drawH)), Size(barW, drawH), corner)
                                    }
                                    if (inH > 0.5f) {
                                        y -= inH
                                        val drawH = (inH - if (outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                        drawRoundRect(chartInputColor.copy(alpha = alpha), Offset(x, y + (inH - drawH)), Size(barW, drawH), corner)
                                    }
                                    if (outH > 0.5f) {
                                        y -= outH
                                        drawRoundRect(chartOutputColor.copy(alpha = alpha), Offset(x, y), Size(barW, outH), corner)
                                    }
                                }
                            } else {
                                val denom = day.total.coerceAtLeast(1L).toFloat()
                                val caH = totalH * (day.cached.toFloat() / denom)
                                val inH = totalH * ((day.input + day.cacheWrite).toFloat() / denom)
                                val thH = totalH * (day.thinking.toFloat() / denom)
                                val outH = (totalH - caH - inH - thH).coerceAtLeast(0f)
                                var y = size.height
                                if (caH > 0.5f) {
                                    y -= caH
                                    val drawH = (caH - if (inH > 0.5f || thH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                    drawRoundRect(chartCacheReadColor.copy(alpha = alpha), Offset(x, y + (caH - drawH)), Size(barW, drawH), corner)
                                }
                                if (inH > 0.5f) {
                                    y -= inH
                                    val drawH = (inH - if (thH > 0.5f || outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                    drawRoundRect(chartInputColor.copy(alpha = alpha), Offset(x, y + (inH - drawH)), Size(barW, drawH), corner)
                                }
                                if (thH > 0.5f) {
                                    y -= thH
                                    val drawH = (thH - if (outH > 0.5f) segGap else 0f).coerceAtLeast(1f)
                                    drawRoundRect(chartThinkingColor.copy(alpha = alpha), Offset(x, y + (thH - drawH)), Size(barW, drawH), corner)
                                }
                                if (outH > 0.5f) {
                                    y -= outH
                                    drawRoundRect(chartOutputColor.copy(alpha = alpha), Offset(x, y), Size(barW, outH), corner)
                                }
                            }
                        }
                    }

                    if (avgDaily > 0.0) {
                        val avgPrefix = when {
                            isHourly -> "时均"
                            bucketSpanDays > 1 -> "${bucketSpanDays}日均"
                            else -> "日均"
                        }
                        val avgLabel = if (isCost) "$avgPrefix ${formatUsageUsd(avgDaily)}" else "$avgPrefix ${formatUsageTokens(avgDaily.toLong())}"
                        Text(
                            text = avgLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = if (isCost) palette.warning else palette.accent,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.card.copy(alpha = 0.85f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }

                // X-axis labels aligned directly under bars for compact series, or start / mid / end for dense series
                if (dailyStats.size <= 7) {
                    Row(modifier = Modifier.fillMaxWidth()) {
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
                        modifier = Modifier.fillMaxWidth(),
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

    val isRetroKpi = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val darkKpi = palette.canvas.luminance() < 0.18f
    val retroKpi = retroLcdTokens(darkKpi)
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
                .then(
                    if (isRetroKpi) {
                        Modifier.retroHardBox(
                            cornerRadius = 7.dp,
                            backgroundColor = retroKpi.card,
                            borderColor = retroKpi.border,
                            shadowColor = retroKpi.hardShadow,
                            borderWidth = 1.75.dp,
                            shadowOffsetX = 2.5.dp,
                            shadowOffsetY = 2.5.dp,
                            topBevelColor = retroKpi.topBevel,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(20.dp))
                    },
                )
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
                .then(
                    if (isRetroKpi) {
                        Modifier.retroLcdScreen(
                            dark = darkKpi,
                            cornerRadius = 7.dp,
                            borderWidth = 1.75.dp,
                            hardShadowOffset = 2.5.dp,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(20.dp))
                    },
                )
                .then(if (!isCost) Modifier.clickable(onClick = onSwitchToCost) else Modifier)
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isCost) "订阅抵扣价值" else "模型真实消耗 ›",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = if (isRetroKpi) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                ),
                color = if (isRetroKpi) retroKpi.lcdInkMuted else palette.mutedText,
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
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        fontSize = 20.sp,
                    ),
                    color = if (isRetroKpi) retroKpi.lcdInk else if (isCost) palette.accent else palette.warning,
                    maxLines = 1,
                )
                Text(
                    text = if (isCost) {
                        "实付按量 ${formatUsageUsd(usageStats?.apiPaidCostUsd ?: 0.0)}"
                    } else {
                        if (cacheSavedUsd > 0.0) "缓存已省 ${formatUsageUsd(cacheSavedUsd)}" else "按官方单价折算"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = if (isRetroKpi) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroKpi) retroKpi.lcdInkMuted else palette.mutedText,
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

    val isRetroBreakdown = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val darkBreakdown = palette.canvas.luminance() < 0.18f
    val retroBreakdown = retroLcdTokens(darkBreakdown)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetroBreakdown) {
                    Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retroBreakdown.card,
                        borderColor = retroBreakdown.border,
                        shadowColor = retroBreakdown.hardShadow,
                        borderWidth = 1.75.dp,
                        shadowOffsetX = 2.5.dp,
                        shadowOffsetY = 2.5.dp,
                        topBevelColor = retroBreakdown.topBevel,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(cardBg)
                        .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp))
                },
            )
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
                    .then(
                        if (isRetroBreakdown) {
                            Modifier.retroHardBox(
                                cornerRadius = 5.dp,
                                backgroundColor = retroBreakdown.consoleShell,
                                borderColor = retroBreakdown.border,
                                shadowColor = retroBreakdown.hardShadow,
                                borderWidth = 1.25.dp,
                                shadowOffsetX = 1.dp,
                                shadowOffsetY = 1.5.dp,
                            )
                        } else {
                            Modifier
                                .clip(CircleShape)
                                .background(palette.cardAlt.copy(alpha = 0.85f))
                                .border(0.6.dp, cardBorder, CircleShape)
                        },
                    )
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
                            .then(
                                if (isRetroBreakdown && active) {
                                    Modifier.retroLcdScreen(dark = darkBreakdown, cornerRadius = 3.dp, borderWidth = 1.dp)
                                } else {
                                    Modifier
                                        .clip(if (isRetroBreakdown) RoundedCornerShape(3.dp) else CircleShape)
                                        .background(if (active) palette.card else Color.Transparent)
                                },
                            )
                            .clickable { onSelectGroupBy(key) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = if (isRetroBreakdown) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                            ),
                            color = if (isRetroBreakdown && active) retroBreakdown.lcdInk else if (active) palette.foreground else palette.mutedText,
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
                        if (isRetroBreakdown) {
                            PixelSegmentBar(
                                fraction = row.shareFraction.toDouble(),
                                onColor = if (darkBreakdown) retroBreakdown.lcdBarOn else retroBreakdown.border,
                                offColor = palette.cardAlt,
                                segments = 16,
                                height = 6.dp,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(palette.cardAlt),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(row.shareFraction)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(row.startColor, row.endColor))),
                                )
                            }
                        }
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
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onRefreshAccount: (String) -> Unit,
    onUpdateRefreshInterval: (Int) -> Unit,
) {
    var showCustomIntervalDialog by remember { mutableStateOf(false) }
    var customMinutesDraft by remember(refreshIntervalMinutes) {
        mutableStateOf(if (refreshIntervalMinutes > 0) refreshIntervalMinutes.toString() else "30")
    }
    if (accounts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(cardBg)
                .border(0.75.dp, cardBorder, RoundedCornerShape(20.dp))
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
    val bestAccount = remember(enabledAccounts) {
        enabledAccounts
            .mapNotNull { acc -> minAgyQuotaFraction(acc.quota)?.let { acc to it } }
            .maxByOrNull { it.second }
    }

    // Account Pool Fleet Summary Hero
    val isRetroQuota = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val darkQuota = palette.canvas.luminance() < 0.18f
    val retroQuota = retroLcdTokens(darkQuota)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetroQuota) {
                    Modifier.retroLcdScreen(
                        dark = darkQuota,
                        cornerRadius = 7.dp,
                        borderWidth = 1.75.dp,
                        hardShadowOffset = 2.5.dp,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(palette.accentSoft, cardBg),
                            ),
                        )
                        .border(0.9.dp, palette.accent.copy(alpha = 0.30f), RoundedCornerShape(22.dp))
                },
            )
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "账号池余量总览",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroQuota) retroQuota.lcdInkMuted else palette.mutedText,
                )
                Text(
                    text = "${enabledAccounts.size} 个可用账号 · ${formatQuotaRefreshIntervalLabel(refreshIntervalMinutes)}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroQuota) retroQuota.lcdInk else palette.foreground,
                )
            }
            if (bestAccount != null) {
                Text(
                    text = "推荐 ${bestAccount.first.displayName().take(8)}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroQuota) retroQuota.lcdBg else palette.success,
                    modifier = Modifier
                        .clip(if (isRetroQuota) RoundedCornerShape(4.dp) else CircleShape)
                        .background(if (isRetroQuota) retroQuota.lcdInk else palette.success.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.5.dp),
                )
            }
        }

        val previewAccounts = enabledAccounts.take(3)
        if (previewAccounts.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                previewAccounts.forEach { acc ->
                    val frac = minAgyQuotaFraction(acc.quota)
                    val col = if (isRetroQuota) retroQuota.lcdInk else (frac?.let { quotaLevelColor(it, palette) } ?: palette.mutedText)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(if (isRetroQuota) 5.dp else 13.dp))
                            .background(
                                if (isRetroQuota) {
                                    if (darkQuota) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.30f)
                                } else {
                                    palette.card.copy(alpha = 0.9f)
                                },
                            )
                            .border(
                                if (isRetroQuota) 1.25.dp else 0.6.dp,
                                if (isRetroQuota) retroQuota.lcdInk.copy(alpha = 0.7f) else cardBorder,
                                RoundedCornerShape(if (isRetroQuota) 5.dp else 13.dp),
                            )
                            .padding(horizontal = 9.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = acc.displayName(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                            ),
                            color = if (isRetroQuota) retroQuota.lcdInk else palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = frac?.let { formatQuotaPercent(it) } ?: "未查",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = col,
                        )
                        if (isRetroQuota) {
                            PixelSegmentBar(
                                fraction = frac ?: 0.0,
                                onColor = retroQuota.lcdBarOn,
                                offColor = retroQuota.lcdBarOff,
                                segments = 8,
                                height = 5.dp,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(palette.cardAlt),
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
        // Auto-Refresh Interval Control Strip (default 30 min, customizable 5~720 min or off)
        val presets = listOf(0 to "关闭", 15 to "15分", 30 to "30分", 60 to "1时", 120 to "2时")
        val isCustomActive = refreshIntervalMinutes > 0 && presets.none { it.first == refreshIntervalMinutes }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "自动刷新频率",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroQuota) retroQuota.lcdInkMuted else palette.mutedText,
                )
                Text(
                    text = if (refreshIntervalMinutes > 0) "宿主后台串行同步" else "点击右上角手动同步",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFamily = if (isRetroQuota) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = if (isRetroQuota) retroQuota.lcdInkMuted else palette.mutedText,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { (mins, label) ->
                    val selected = refreshIntervalMinutes == mins
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(if (isRetroQuota) 4.dp else 99.dp))
                            .background(
                                when {
                                    isRetroQuota && selected -> retroQuota.lcdInk
                                    isRetroQuota -> if (darkQuota) Color.Black.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.34f)
                                    selected -> palette.accent
                                    else -> palette.card.copy(alpha = 0.85f)
                                },
                            )
                            .border(
                                if (isRetroQuota) 1.25.dp else 0.6.dp,
                                if (isRetroQuota) retroQuota.lcdInk.copy(alpha = if (selected) 1f else 0.6f) else if (selected) palette.accent else cardBorder,
                                RoundedCornerShape(if (isRetroQuota) 4.dp else 99.dp),
                            )
                            .clickable { onUpdateRefreshInterval(mins) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 11.sp,
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            ),
                            color = when {
                                isRetroQuota && selected -> retroQuota.lcdBg
                                isRetroQuota -> retroQuota.lcdInk
                                selected -> Color.White
                                else -> palette.foreground
                            },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(if (isRetroQuota) 4.dp else 99.dp))
                        .background(
                            when {
                                isRetroQuota && isCustomActive -> retroQuota.lcdInk
                                isRetroQuota -> if (darkQuota) Color.Black.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.34f)
                                isCustomActive -> palette.accent
                                else -> palette.card.copy(alpha = 0.85f)
                            },
                        )
                        .border(
                            if (isRetroQuota) 1.25.dp else 0.6.dp,
                            if (isRetroQuota) retroQuota.lcdInk.copy(alpha = if (isCustomActive) 1f else 0.6f) else if (isCustomActive) palette.accent else cardBorder,
                            RoundedCornerShape(if (isRetroQuota) 4.dp else 99.dp),
                        )
                        .clickable {
                            customMinutesDraft = if (refreshIntervalMinutes > 0) refreshIntervalMinutes.toString() else "30"
                            showCustomIntervalDialog = true
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (isCustomActive) "自定义 ${refreshIntervalMinutes}分" else "自定义…",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isCustomActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 11.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        ),
                        color = when {
                            isRetroQuota && isCustomActive -> retroQuota.lcdBg
                            isRetroQuota -> retroQuota.lcdInk
                            isCustomActive -> Color.White
                            else -> palette.foreground
                        },
                    )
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
                    text = "自定义额度刷新间隔",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "设置宿主机后台串行同步账号额度的周期（5 ~ 720 分钟，填 0 表示关闭自动刷新）。",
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

    // Refined Account Cards (no nested grey boxes)
    accounts.forEachIndexed { idx, account ->
        RefinedAgyAccountCard(
            index = idx,
            account = account,
            isRefreshing = refreshingAll || account.id in refreshingIds,
            cardBg = cardBg,
            cardBorder = cardBorder,
            palette = palette,
            onRefresh = { onRefreshAccount(account.id) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RefinedAgyAccountCard(
    index: Int,
    account: AgyAccountInfo,
    isRefreshing: Boolean,
    cardBg: Color,
    cardBorder: Color,
    palette: KeyCodePalette,
    onRefresh: () -> Unit,
) {
    val quota = account.quota
    val isArchived = !account.enabled
    val isHealthDisabled = account.healthStatus == "disabled"
    val avatarColors = when (index % 3) {
        0 -> listOf(palette.accent, UsageAccentViolet)
        1 -> listOf(palette.success, UsageAccentCyan)
        else -> listOf(palette.warning, UsageAmberDeep)
    }
    val border = when {
        account.isDefault && !isArchived -> palette.accent.copy(alpha = 0.42f)
        isHealthDisabled && !isArchived -> palette.danger.copy(alpha = 0.42f)
        else -> cardBorder
    }

    val isRetroAcct = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val darkAcct = palette.canvas.luminance() < 0.18f
    val retroAcct = retroLcdTokens(darkAcct)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetroAcct) {
                    Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retroAcct.card,
                        borderColor = if (isHealthDisabled && !isArchived) retroAcct.stopRed else retroAcct.border,
                        shadowColor = retroAcct.hardShadow,
                        borderWidth = 1.75.dp,
                        shadowOffsetX = 2.5.dp,
                        shadowOffsetY = 2.5.dp,
                        topBevelColor = retroAcct.topBevel,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(cardBg)
                        .border(if (account.isDefault && !isArchived) 1.dp else 0.75.dp, border, RoundedCornerShape(22.dp))
                },
            )
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(avatarColors)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = account.displayName().trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = Color.White,
                )
            }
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
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isArchived || isHealthDisabled) palette.mutedText else palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    quota?.planTier?.takeIf { it.isNotBlank() }?.let { TierBadge(it, palette) }
                    if (account.isDefault && !isArchived) {
                        QuotaPill("默认", palette.accentSoft, palette.accent)
                    }
                    if (isArchived) {
                        QuotaPill("已停用", palette.cardAlt, palette.mutedText)
                    } else if (isHealthDisabled) {
                        QuotaPill("Google 停用", palette.dangerSoft, palette.danger)
                    }
                }
                val checkedLabel = formatQuotaCheckedAgo(quota?.checkedAt)
                val sub = buildList {
                    account.email.takeIf { it.isNotBlank() && it != account.displayName() }?.let { add(it) }
                    if (checkedLabel != null) add(checkedLabel)
                }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!isArchived) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .then(
                            if (isRetroAcct) {
                                Modifier.retroHardBox(
                                    cornerRadius = 5.dp,
                                    backgroundColor = retroAcct.consoleShell,
                                    borderColor = retroAcct.border,
                                    shadowColor = retroAcct.hardShadow,
                                    borderWidth = 1.5.dp,
                                    shadowOffsetX = 1.5.dp,
                                    shadowOffsetY = 1.5.dp,
                                )
                            } else {
                                Modifier
                                    .clip(CircleShape)
                                    .background(palette.cardAlt.copy(alpha = 0.85f))
                                    .border(0.6.dp, cardBorder, CircleShape)
                            },
                        )
                        .clickable(enabled = !isRefreshing, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新此账号额度",
                            tint = palette.foreground,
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
                    HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
                    RefinedQuotaGroupSection(group = group, palette = palette)
                }
            }
        }

        if (!isArchived && quota != null && quota.credits.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                quota.credits.forEach { credit ->
                    val label = if (credit.creditType.equals("GOOGLE_ONE_AI", ignoreCase = true)) "AI 积分" else credit.creditType
                    val amt = credit.creditAmount?.trim().takeUnless { it.isNullOrEmpty() } ?: "0"
                    QuotaPill("$label: $amt", palette.cardAlt, palette.secondaryText)
                }
            }
        }
    }
}

@Composable
private fun RefinedQuotaGroupSection(
    group: AgyQuotaGroup,
    palette: KeyCodePalette,
) {
    val bottleneck = group.buckets.minOfOrNull { it.remainingFraction }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = group.displayName,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bottleneck != null) {
                Text(
                    text = "瓶颈 ${formatQuotaPercent(bottleneck)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                    color = palette.mutedText,
                )
            }
        }

        // Render buckets in clean 2-column rows (e.g. 5小时 | 周额度 side by side)
        group.buckets.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { bucket ->
                    RefinedBucketMeter(
                        bucket = bucket,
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
    palette: KeyCodePalette,
    modifier: Modifier = Modifier,
) {
    val fraction = bucket.remainingFraction.coerceIn(0.0, 1.0)
    val color = quotaLevelColor(fraction, palette)
    val label = formatQuotaWindowLabel(bucket.window)
    val reset = formatQuotaResetCountdown(bucket.resetTime) ?: if (fraction >= 0.995) "满额待用" else ""

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                maxLines = 1,
            )
            Text(
                text = formatQuotaPercent(fraction),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                ),
                color = color,
            )
        }
        val isRetroMeter = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
        if (isRetroMeter) {
            PixelSegmentBar(
                fraction = fraction,
                onColor = color,
                offColor = palette.cardAlt,
                segments = 12,
                height = 7.dp,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(palette.cardAlt),
            ) {
                if (fraction > 0.0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.toFloat().coerceIn(0.03f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(color),
                    )
                }
            }
        }
        if (reset.isNotEmpty()) {
            Text(
                text = reset,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            val inset = strokeWidth.toPx() / 2f
            val arcSize = Size(this.size.width - strokeWidth.toPx(), this.size.height - strokeWidth.toPx())
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke,
            )
            val sweep = (fraction.coerceIn(0f, 1f) * 360f)
            if (sweep > 0f) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = stroke,
                )
            }
        }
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
            fontWeight = FontWeight.ExtraBold,
            fontSize = 9.5.sp,
            letterSpacing = 0.4.sp,
        ),
        color = if (isUltra) Color.White else palette.accent,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (isUltra) {
                    Modifier.background(Brush.horizontalGradient(listOf(UsageAccentViolet, palette.accent)))
                } else {
                    Modifier.background(palette.accentSoft)
                },
            )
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
