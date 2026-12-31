package dev.keycode.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.keycode.app.R
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.DslBackdropKind
import dev.keycode.app.ui.theme.DslBackdropSpec
import dev.keycode.app.ui.theme.DslBezelTone
import dev.keycode.app.ui.theme.DslChatHeaderStageSpec
import dev.keycode.app.ui.theme.DslHeroStyle
import dev.keycode.app.ui.theme.DslHomeNode
import dev.keycode.app.ui.theme.DslRecentStyle
import dev.keycode.app.ui.theme.DslSurfaceKind
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackSlot

/**
 * 声明式 Schema v4 热插渲染器：
 * 所有积木仅消费真实业务数据与白名单动作回调，零角色硬编码，零动态脚本。
 */

fun resolveDslToneColor(
    tone: DslBezelTone,
    palette: KeyCodePalette,
    activePack: ActiveThemePackState?,
    isDark: Boolean,
): Color = when (tone) {
    DslBezelTone.WHITE_DARK -> bentoPrimaryBezelColor(isDark, palette.border)
    DslBezelTone.ACCENT -> palette.accent
    DslBezelTone.ACCENT2 -> activePack?.effectiveAccent2Color ?: palette.accent
    DslBezelTone.BORDER -> palette.border
}

fun Modifier.dslBackdropCanvas(
    spec: DslBackdropSpec,
    palette: KeyCodePalette,
    isDark: Boolean,
): Modifier = when (spec.kind) {
    DslBackdropKind.MICRO_DOT -> bentoMicroDotCanvas(
        canvasColor = palette.canvas,
        dotColor = palette.mutedText.copy(alpha = spec.dotAlpha.coerceIn(0.04f, 0.30f)),
        pitchDp = spec.pitchDp.dp,
    )

    DslBackdropKind.BLUEPRINT_GRID -> drawBehind {
        drawRect(color = palette.canvas)
        val pitchPx = spec.pitchDp.coerceAtLeast(12).dp.toPx()
        val lineColor = palette.mutedText.copy(alpha = spec.dotAlpha.coerceIn(0.04f, 0.22f) * if (isDark) 0.72f else 0.85f)
        val stroke = 0.7.dp.toPx()
        var x = pitchPx
        while (x < size.width) {
            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
            x += pitchPx
        }
        var y = pitchPx
        while (y < size.height) {
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
            y += pitchPx
        }
    }

    DslBackdropKind.SOLID_CANVAS,
    DslBackdropKind.FULL_WALLPAPER,
    DslBackdropKind.CLEAN_WALLPAPER,
    DslBackdropKind.FEATHERED_TOP,
    -> background(palette.canvas)
}

@Composable
fun Modifier.dslSurface(
    kind: DslSurfaceKind,
    cornerDp: Dp,
    bgColor: Color,
    borderColor: Color,
    innerBezelColor: Color,
    dark: Boolean,
    borderWidthDp: Dp = 1.5.dp,
    focused: Boolean = false,
    isComposer: Boolean = false,
): Modifier {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(cornerDp)
    return when (kind) {
        DslSurfaceKind.DOUBLE_BEZEL -> bentoDoubleBezelSurface(
            cornerDp = cornerDp,
            bgColor = bgColor,
            outerBorderColor = borderColor,
            innerBezelColor = innerBezelColor,
            borderWidthDp = borderWidthDp,
        )

        DslSurfaceKind.HARD_BEZEL -> bentoHardSurface(
            shape = shape,
            bgColor = bgColor,
            borderColor = borderColor,
            borderWidthDp = borderWidthDp,
        )

        DslSurfaceKind.SOLID_CARD -> this
            .clip(shape)
            .background(bgColor)
            .border(0.75.dp, borderColor.copy(alpha = if (dark) 0.55f else 0.72f), shape)

        DslSurfaceKind.TONAL_FLAT -> this
            .clip(shape)
            .background(bgColor)
            .border(0.75.dp, palette.hairline, shape)

        DslSurfaceKind.SOFT_TINT -> this
            .clip(shape)
            .background(bgColor.copy(alpha = if (dark) 0.90f else 0.94f))
            .border(0.6.dp, palette.hairline, shape)

        DslSurfaceKind.FROSTED -> this
            .clip(shape)
            .background(bgColor.copy(alpha = if (dark) 0.88f else 0.90f))
            .border(0.9.dp, borderColor.copy(alpha = 0.72f), shape)

        DslSurfaceKind.LIQUID_GLASS -> if (isComposer) {
            liquidGlassComposer(shape = shape, focused = focused, dark = dark, baseColor = bgColor)
        } else {
            liquidGlassPill(shape = shape, dark = dark, baseColor = bgColor)
        }

        DslSurfaceKind.BARE -> this.clip(shape)

        DslSurfaceKind.FRAMELESS_RAIL -> this
    }
}

@Immutable
data class DslRecentThreadItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val relTime: String,
    val hasWorktree: Boolean,
    val statusSpec: ThreadRowStatusSpec? = null,
    val timerStartIso: String? = null,
)

@Immutable
data class DslHomeRenderData(
    val usageHeadline: String,
    val usageSubtitle: String,
    val minQuotaPct: Int?,
    val hostLabel: String,
    val hostSubtitle: String,
    val hostOnline: Boolean,
    val hostBadgeColor: Color,
    val hostCount: Int,
    val projectCount: Int,
    val threadCount: Int,
    val latencyMs: Long?,
    val recentThreads: List<DslRecentThreadItem>,
)

@Immutable
data class DslHomeRenderActions(
    val onNewChat: () -> Unit,
    val onOpenScheduled: () -> Unit,
    val onOpenCapabilities: () -> Unit,
    val onOpenAppearance: () -> Unit,
    val onOpenUsage: () -> Unit,
    val onOpenBrowser: () -> Unit,
    val onOpenExternalSessions: () -> Unit,
    val onOpenHost: () -> Unit,
    val onSwitchHost: () -> Unit,
    val onOpenThread: (String) -> Unit,
    val onLaunchPrompt: (String) -> Unit,
)

@Composable
fun DslHomeTreeRenderer(
    nodes: List<DslHomeNode>,
    activePack: ActiveThemePackState,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    railDp: Dp,
    gapDp: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = railDp),
        verticalArrangement = Arrangement.spacedBy(gapDp),
    ) {
        nodes.forEach { node ->
            RenderHomeNode(
                node = node,
                activePack = activePack,
                data = data,
                actions = actions,
                inRow = false,
                parentHasFixedHeight = false,
            )
        }
    }
}

@Composable
private fun RenderHomeNode(
    node: DslHomeNode,
    activePack: ActiveThemePackState,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    inRow: Boolean,
    parentHasFixedHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current

    when (node) {
        is DslHomeNode.Row -> {
            val fixedH = node.heightDp != null
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .then(if (node.heightDp != null) Modifier.height(node.heightDp.dp) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(node.gapDp.dp),
            ) {
                node.children.forEach { child ->
                    val w = childWeight(child)
                    RenderHomeNode(
                        node = child,
                        activePack = activePack,
                        data = data,
                        actions = actions,
                        inRow = true,
                        parentHasFixedHeight = fixedH,
                        modifier = if (w != null) Modifier.weight(w) else Modifier.weight(1f),
                    )
                }
            }
        }

        is DslHomeNode.Column -> {
            Column(
                modifier = modifier
                    .then(if (inRow && parentHasFixedHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()),
                verticalArrangement = Arrangement.spacedBy(node.gapDp.dp),
            ) {
                node.children.forEach { child ->
                    val w = childWeight(child)
                    RenderHomeNode(
                        node = child,
                        activePack = activePack,
                        data = data,
                        actions = actions,
                        inRow = false,
                        parentHasFixedHeight = parentHasFixedHeight,
                        modifier = if (parentHasFixedHeight && w != null) Modifier.weight(w) else Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        is DslHomeNode.HeroCard -> {
            val heroModifier = modifier
                .then(
                    when {
                        inRow && parentHasFixedHeight -> Modifier.fillMaxHeight()
                        node.heightDp != null -> Modifier.height(node.heightDp.dp)
                        node.style == DslHeroStyle.CANOPY -> Modifier.height(176.dp)
                        node.style == DslHeroStyle.CINEMA -> Modifier.height(148.dp)
                        else -> Modifier.height(220.dp)
                    },
                )
            DslHomeHeroCard(
                node = node,
                activePack = activePack,
                modifier = heroModifier,
            )
        }

        is DslHomeNode.KpiCard -> DslHomeKpiCard(
            node = node,
            activePack = activePack,
            data = data,
            actions = actions,
            inRow = inRow,
            parentHasFixedHeight = parentHasFixedHeight,
            modifier = modifier,
        )

        is DslHomeNode.HostCard -> DslHomeHostCard(
            node = node,
            data = data,
            actions = actions,
            inRow = inRow,
            parentHasFixedHeight = parentHasFixedHeight,
            modifier = modifier,
        )

        is DslHomeNode.TelemetryStrip -> DslHomeTelemetryStrip(
            node = node,
            activePack = activePack,
            data = data,
            actions = actions,
            modifier = modifier,
        )

        is DslHomeNode.QuickDock -> DslHomeQuickDock(
            node = node,
            actions = actions,
            modifier = modifier,
        )

        is DslHomeNode.RecentThreads -> DslHomeRecentThreads(
            node = node,
            activePack = activePack,
            data = data,
            actions = actions,
            modifier = modifier,
        )

        is DslHomeNode.PromptChips -> DslHomePromptChips(
            node = node,
            activePack = activePack,
            actions = actions,
            modifier = modifier,
        )

        is DslHomeNode.Spacer -> Spacer(Modifier.height(node.heightDp.dp))
    }
}

@Composable
private fun DslHomeKpiCard(
    node: DslHomeNode.KpiCard,
    activePack: ActiveThemePackState,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    inRow: Boolean,
    parentHasFixedHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val valColor = resolveDslToneColor(node.valueTone, palette, activePack, dark)
    val dotColor = if (data.minQuotaPct != null && data.minQuotaPct < 25) palette.warning else valColor
    val cardBorder = if (dark && (node.surface == DslSurfaceKind.HARD_BEZEL || node.surface == DslSurfaceKind.DOUBLE_BEZEL)) {
        Color.White.copy(alpha = 0.28f)
    } else {
        palette.border
    }
    Column(
        modifier = modifier
            .then(if (inRow && parentHasFixedHeight) Modifier.fillMaxHeight() else Modifier)
            .springPress(0.97f)
            .dslSurface(
                kind = node.surface,
                cornerDp = node.cornerDp.dp,
                bgColor = palette.card,
                borderColor = cardBorder,
                innerBezelColor = palette.accent.copy(alpha = 0.40f),
                dark = dark,
            )
            .clickable(onClick = actions.onOpenUsage)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "用量与额度",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.mutedText,
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = data.usageHeadline,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = valColor,
            maxLines = 1,
        )
        Text(
            text = data.usageSubtitle,
            style = MaterialTheme.typography.labelSmall,
            color = if (data.minQuotaPct != null && data.minQuotaPct < 25) palette.warning else palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DslHomeHostCard(
    node: DslHomeNode.HostCard,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    inRow: Boolean,
    parentHasFixedHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val cardBorder = if (dark && (node.surface == DslSurfaceKind.HARD_BEZEL || node.surface == DslSurfaceKind.DOUBLE_BEZEL)) {
        Color.White.copy(alpha = 0.28f)
    } else {
        palette.border
    }
    Column(
        modifier = modifier
            .then(if (inRow && parentHasFixedHeight) Modifier.fillMaxHeight() else Modifier)
            .springPress(0.97f)
            .dslSurface(
                kind = node.surface,
                cornerDp = node.cornerDp.dp,
                bgColor = palette.card,
                borderColor = cardBorder,
                innerBezelColor = palette.accent.copy(alpha = 0.40f),
                dark = dark,
            )
            .clickable(onClick = actions.onOpenHost)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (data.hostOnline) data.hostBadgeColor else palette.warning),
                )
                Text(
                    text = "开发主机",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                )
            }
            Text(
                text = if (data.hostCount > 1) "切换(${data.hostCount})" else "切换",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.accentSoft)
                    .clickable(onClick = actions.onSwitchHost)
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
            )
        }
        Text(
            text = data.hostLabel,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = data.hostSubtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DslHomeTelemetryStrip(
    node: DslHomeNode.TelemetryStrip,
    activePack: ActiveThemePackState,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val kpiTone = activePack.effectiveAccent2Color ?: palette.accent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .springPress(0.98f)
            .dslSurface(
                kind = node.surface,
                cornerDp = node.cornerDp.dp,
                bgColor = palette.card,
                borderColor = palette.border,
                innerBezelColor = palette.accent.copy(alpha = 0.35f),
                dark = dark,
            )
            .clickable(onClick = actions.onOpenUsage)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (data.hostOnline) kpiTone else palette.warning),
            )
            Text(
                text = if (data.minQuotaPct != null) "额度 ${data.minQuotaPct}%" else data.usageHeadline,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCodeFontFamily.current,
                ),
                color = kpiTone,
                maxLines = 1,
            )
        }
        Text("·", color = palette.mutedText, style = MaterialTheme.typography.labelSmall)
        Text(
            text = buildString {
                append(data.hostLabel)
                data.latencyMs?.let { append(" ${it}ms") }
            },
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCodeFontFamily.current,
            ),
            color = palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("·", color = palette.mutedText, style = MaterialTheme.typography.labelSmall)
        Text(
            text = "${data.projectCount} 项目",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            maxLines = 1,
        )
    }
}

@Composable
private fun DslHomeQuickDock(
    node: DslHomeNode.QuickDock,
    actions: DslHomeRenderActions,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        node.actions.forEachIndexed { idx, actionId ->
            val (label, iconRes, vector, onClick) = resolveQuickAction(actionId, actions)
            val iconTint = if (node.accentIcons || idx == 0) palette.accent else palette.foreground
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(node.heightDp.dp)
                    .springPress(0.95f)
                    .dslSurface(
                        kind = node.surface,
                        cornerDp = node.cornerDp.dp,
                        bgColor = palette.card,
                        borderColor = if (idx == 0) palette.accent.copy(alpha = 0.55f) else palette.border,
                        innerBezelColor = palette.accent.copy(alpha = 0.35f),
                        dark = dark,
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                if (iconRes != null) {
                    KcIcon(resId = iconRes, size = 15.dp, tint = iconTint)
                } else if (vector != null) {
                    Icon(imageVector = vector, contentDescription = label, tint = iconTint, modifier = Modifier.size(15.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DslHomeRecentThreads(
    node: DslHomeNode.RecentThreads,
    activePack: ActiveThemePackState,
    data: DslHomeRenderData,
    actions: DslHomeRenderActions,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val items = data.recentThreads.take(node.limit)
    if (items.isNotEmpty()) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val heading = node.title ?: when (node.style) {
                DslRecentStyle.INDEX_LIST -> "最近会话"
                DslRecentStyle.QUIET_FLAT -> "近期"
                else -> "继续最近会话"
            }
            Text(
                text = heading,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.mutedText,
                modifier = Modifier.padding(start = 2.dp),
            )
            when (node.style) {
                DslRecentStyle.SPLIT_RAIL_CARDS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEach { item ->
                            BentoRecentThreadCard(
                                title = item.title,
                                subtitle = item.subtitle,
                                hasWorktree = item.hasWorktree,
                                onClick = { actions.onOpenThread(item.id) },
                            )
                        }
                    }
                }

                DslRecentStyle.SOFT_PILL_CARDS -> {
                    val pillShape = RoundedCornerShape(node.cornerDp.dp)
                    val isLuminousHome = activePack.layoutDsl?.topBar?.surface == DslSurfaceKind.LIQUID_GLASS ||
                        activePack.layoutDsl?.chat?.composer?.surface == DslSurfaceKind.LIQUID_GLASS
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items.forEachIndexed { idx, item ->
                            val tintBg = if (idx % 2 == 0) palette.card else palette.cardAlt
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .springPress(0.98f)
                                    .then(
                                        if (isLuminousHome) {
                                            Modifier.liquidGlass(
                                                shape = pillShape,
                                                baseColor = tintBg,
                                                dark = dark,
                                                shadowElevation = 1.5.dp,
                                                surfaceAlpha = if (dark) 0.76f else 0.86f,
                                                blurRadius = 18.dp,
                                            )
                                        } else {
                                            Modifier
                                                .clip(pillShape)
                                                .background(tintBg.copy(alpha = if (dark) 0.88f else 0.94f))
                                                .border(0.6.dp, palette.hairline, pillShape)
                                        },
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        actions.onOpenThread(item.id)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (idx == 0) palette.accent
                                            else (activePack.effectiveAccent2Color ?: palette.accent).copy(alpha = 0.72f),
                                        ),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp,
                                        ),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val displaySub = stripTrailingRelTime(item.subtitle, item.relTime)
                                    if (displaySub.isNotBlank()) {
                                        Text(
                                            text = displaySub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                ThreadRowStatusSlot(
                                    statusSpec = item.statusSpec,
                                    fallbackTime = item.relTime,
                                    isSelected = false,
                                    startedAtIso = item.timerStartIso,
                                )
                            }
                        }
                    }
                }

                DslRecentStyle.SINGLE_CARD -> {
                    val cardShape = RoundedCornerShape(node.cornerDp.dp)
                    val isLuminousHome = activePack.layoutDsl?.topBar?.surface == DslSurfaceKind.LIQUID_GLASS ||
                        activePack.layoutDsl?.chat?.composer?.surface == DslSurfaceKind.LIQUID_GLASS
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isLuminousHome) {
                                    Modifier.liquidGlass(
                                        shape = cardShape,
                                        baseColor = palette.card,
                                        dark = dark,
                                        shadowElevation = 2.dp,
                                        surfaceAlpha = if (dark) 0.78f else 0.88f,
                                        blurRadius = 20.dp,
                                    )
                                } else {
                                    Modifier
                                        .clip(cardShape)
                                        .background(palette.card.copy(alpha = if (dark) 0.90f else 0.94f))
                                        .border(0.75.dp, palette.hairline, cardShape)
                                },
                            ),
                    ) {
                        items.forEachIndexed { idx, item ->
                            if (idx > 0) EditorialHairline(startIndent = 14.dp, endIndent = 14.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.onOpenThread(item.id) }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp,
                                        ),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val displaySub = stripTrailingRelTime(item.subtitle, item.relTime)
                                    if (displaySub.isNotBlank()) {
                                        Text(
                                            text = displaySub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                ThreadRowStatusSlot(
                                    statusSpec = item.statusSpec,
                                    fallbackTime = item.relTime,
                                    isSelected = false,
                                    startedAtIso = item.timerStartIso,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = palette.mutedText.copy(alpha = 0.7f),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }

                DslRecentStyle.INDEX_LIST -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        items.forEachIndexed { idx, item ->
                            if (idx > 0) EditorialHairline()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.onOpenThread(item.id) }
                                    .padding(horizontal = 2.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = String.format(java.util.Locale.US, "%02d", idx + 1),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = palette.mutedText,
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Normal),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                ThreadRowStatusSlot(
                                    statusSpec = item.statusSpec,
                                    fallbackTime = item.relTime.ifBlank { "最近" },
                                    isSelected = false,
                                    startedAtIso = item.timerStartIso,
                                )
                            }
                        }
                    }
                }

                DslRecentStyle.QUIET_FLAT -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        items.forEachIndexed { idx, item ->
                            if (idx > 0) EditorialHairline()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.onOpenThread(item.id) }
                                    .padding(horizontal = 2.dp, vertical = 10.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 14.5.sp,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                ThreadRowStatusSlot(
                                    statusSpec = item.statusSpec,
                                    fallbackTime = item.relTime.ifBlank { "最近" },
                                    isSelected = false,
                                    startedAtIso = item.timerStartIso,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun stripTrailingRelTime(subtitle: String, relTime: String): String {
    if (relTime.isBlank()) return subtitle
    val suffix = " · $relTime"
    return when {
        subtitle == relTime -> ""
        subtitle.endsWith(suffix) -> subtitle.removeSuffix(suffix)
        else -> subtitle
    }
}

@Composable
private fun DslHomePromptChips(
    node: DslHomeNode.PromptChips,
    activePack: ActiveThemePackState,
    actions: DslHomeRenderActions,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val flushGrid = node.prompts.size in 2..3 && node.prompts.all { it.length <= 8 }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!node.title.isNullOrBlank()) {
            Text(
                text = node.title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.mutedText,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        Row(
            modifier = if (flushGrid) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            },
            horizontalArrangement = Arrangement.spacedBy(if (flushGrid) 8.dp else 7.dp),
        ) {
            node.prompts.forEach { prompt ->
                val shape = RoundedCornerShape(node.cornerDp.dp)
                val chipSurface = when (activePack.layoutDsl?.topBar?.surface) {
                    DslSurfaceKind.LIQUID_GLASS -> DslSurfaceKind.LIQUID_GLASS
                    DslSurfaceKind.SOFT_TINT -> DslSurfaceKind.SOFT_TINT
                    DslSurfaceKind.TONAL_FLAT, DslSurfaceKind.BARE -> DslSurfaceKind.TONAL_FLAT
                    else -> DslSurfaceKind.SOLID_CARD
                }
                Box(
                    modifier = Modifier
                        .then(if (flushGrid) Modifier.weight(1f).height(34.dp) else Modifier)
                        .springPress(0.95f)
                        .dslSurface(
                            kind = chipSurface,
                            cornerDp = node.cornerDp.dp,
                            bgColor = palette.card,
                            borderColor = palette.border,
                            innerBezelColor = palette.accent.copy(alpha = 0.30f),
                            dark = dark,
                            borderWidthDp = 1.dp,
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            actions.onLaunchPrompt(prompt)
                        }
                        .padding(horizontal = if (flushGrid) 8.dp else 11.dp, vertical = if (flushGrid) 0.dp else 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun childWeight(node: DslHomeNode): Float? = when (node) {
    is DslHomeNode.Row -> node.weight
    is DslHomeNode.Column -> node.weight
    is DslHomeNode.HeroCard -> node.weight
    is DslHomeNode.KpiCard -> node.weight
    is DslHomeNode.HostCard -> node.weight
    else -> null
}

private data class QuickActionDescriptor(
    val label: String,
    val iconRes: Int?,
    val vector: androidx.compose.ui.graphics.vector.ImageVector?,
    val onClick: () -> Unit,
)

private fun resolveQuickAction(id: String, actions: DslHomeRenderActions): QuickActionDescriptor = when (id) {
    "new_chat" -> QuickActionDescriptor("新对话", R.drawable.ic_kc_new_chat, null, actions.onNewChat)
    "scheduled" -> QuickActionDescriptor("巡检", null, Icons.Rounded.Schedule, actions.onOpenScheduled)
    "capabilities" -> QuickActionDescriptor("能力", null, Icons.Rounded.AutoAwesome, actions.onOpenCapabilities)
    "appearance" -> QuickActionDescriptor("外观", null, Icons.Rounded.Palette, actions.onOpenAppearance)
    "usage" -> QuickActionDescriptor("用量", R.drawable.ic_kc_usage, null, actions.onOpenUsage)
    "browser" -> QuickActionDescriptor("浏览", R.drawable.ic_kc_globe, null, actions.onOpenBrowser)
    "external_sessions" -> QuickActionDescriptor("接力", null, Icons.Rounded.MoveToInbox, actions.onOpenExternalSessions)
    else -> QuickActionDescriptor("新对话", R.drawable.ic_kc_new_chat, null, actions.onNewChat)
}

@Composable
private fun DslHomeHeroCard(
    node: DslHomeNode.HeroCard,
    activePack: ActiveThemePackState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = activePack.isDark
    val model = activePack.pack.modelFor(ThemePackSlot.HOME_BG, isDark = dark)
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200)
    val brandTag = (activePack.effectiveDrawerBrand ?: activePack.pack.manifest.name).ifBlank { "APSIS" }
    val greeting = activePack.effectiveHomeGreeting ?: "准备就绪"
    val subtitle = activePack.effectiveHomeSubtitle ?: "热插骨架已启用"
    val borderColor = resolveDslToneColor(node.bezelTone, palette, activePack, dark)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .dslSurface(
                kind = node.surface,
                cornerDp = node.cornerDp.dp,
                bgColor = palette.card,
                borderColor = borderColor,
                innerBezelColor = palette.accent.copy(alpha = 0.42f),
                dark = dark,
            ),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = brandTag,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.cardAlt),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(resId = R.drawable.ic_apsis_mark, size = 40.dp, tint = Color.Unspecified)
            }
        }
        val scrimStops = when (node.style) {
            DslHeroStyle.CINEMA -> arrayOf(
                0.0f to Color.Transparent,
                0.38f to Color.Transparent,
                1.0f to palette.canvas.copy(alpha = 0.94f),
            )

            DslHeroStyle.CANOPY -> arrayOf(
                0.0f to Color.Transparent,
                0.44f to palette.canvas.copy(alpha = 0.14f),
                1.0f to palette.canvas.copy(alpha = 0.92f),
            )

            DslHeroStyle.PORTRAIT -> arrayOf(
                0.0f to Color.Transparent,
                0.56f to Color.Transparent,
                1.0f to palette.canvas.copy(alpha = 0.92f),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(colorStops = scrimStops))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            if (node.style == DslHeroStyle.CINEMA) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (node.showSubtitle) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (node.showChip) {
                        Text(
                            text = if (dark) "NIGHT" else "DAY",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontFamily = LocalCodeFontFamily.current,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.card.copy(alpha = 0.88f))
                                .border(1.dp, palette.border, RoundedCornerShape(99.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (node.showChip) {
                        Text(
                            text = brandTag,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontFamily = LocalCodeFontFamily.current,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp,
                            ),
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (node.style == DslHeroStyle.CANOPY) {
                                Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(palette.card.copy(alpha = 0.86f))
                                    .border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            } else {
                                Modifier
                            },
                        )
                    }
                    Text(
                        text = greeting,
                        style = if (node.style == DslHeroStyle.CANOPY) {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                        } else {
                            MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, lineHeight = 16.sp)
                        },
                        color = palette.foreground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (node.showSubtitle && node.style == DslHeroStyle.CANOPY) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 聊天页热插顶部角色舞台：
 * - `COLLAPSIBLE_CANOPY`：列表顶部时展开为圆角画幅卡，滚动后平滑收起成 48dp 头像细条，零遮挡阅读。
 * - `SCROLL_AWAY_HERO`：作为列表第 0 项，上滑即自然滚出屏幕。
 */
@Composable
fun DslChatHeaderStage(
    spec: DslChatHeaderStageSpec,
    activePack: ActiveThemePackState,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = activePack.isDark
    val haptic = LocalHapticFeedback.current
    val model = activePack.pack.modelFor(ThemePackSlot.CHAT_BG, isDark = dark)
        ?: activePack.pack.modelFor(ThemePackSlot.HOME_BG, isDark = dark)
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200)
    val borderColor = resolveDslToneColor(spec.bezelTone, palette, activePack, dark)
    val targetH = if (collapsed) spec.collapsedHeightDp.dp else spec.expandedHeightDp.dp
    val animatedHeightState = animateDpAsState(
        targetValue = targetH,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "dsl-chat-canopy-height",
    )
    val corner = if (collapsed) 14.dp else spec.cornerDp.dp
    val brandTag = (activePack.effectiveDrawerBrand ?: activePack.pack.manifest.name).ifBlank { "APSIS" }
    val greeting = activePack.effectiveHomeGreeting ?: brandTag

    Box(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val h = animatedHeightState.value.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                layout(placeable.width, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
            .dslSurface(
                kind = spec.surface,
                cornerDp = corner,
                bgColor = palette.card,
                borderColor = borderColor,
                innerBezelColor = palette.accent.copy(alpha = 0.35f),
                dark = dark,
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleCollapse()
            },
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = brandTag,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val scrim = remember(collapsed, palette.card, palette.canvas) {
            if (collapsed) {
                Brush.horizontalGradient(
                    listOf(palette.card.copy(alpha = 0.94f), palette.card.copy(alpha = 0.86f)),
                )
            } else {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.46f to palette.canvas.copy(alpha = 0.16f),
                        1.0f to palette.canvas.copy(alpha = 0.93f),
                    ),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrim)
                .padding(horizontal = 12.dp, vertical = if (collapsed) 0.dp else 10.dp),
            contentAlignment = if (collapsed) Alignment.CenterStart else Alignment.BottomStart,
        ) {
            if (collapsed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemePackAvatarOrFallback(size = 28.dp) {
                        KcIcon(resId = R.drawable.ic_apsis_mark, size = 24.dp, tint = Color.Unspecified)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "已收起顶篷 · 轻点展开",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.mutedText,
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = "展开顶篷",
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = brandTag,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontFamily = LocalCodeFontFamily.current,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.card.copy(alpha = 0.86f))
                                .border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(99.dp))
                                .padding(horizontal = 7.dp, vertical = 1.5.dp),
                        )
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ExpandLess,
                        contentDescription = "收起顶篷",
                        tint = palette.accent,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(palette.card.copy(alpha = 0.82f))
                            .padding(2.dp),
                    )
                }
            }
        }
    }
}
