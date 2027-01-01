package dev.keycode.app.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPhysics
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.ui.theme.ThemePackIconSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 聊天页右上角 38dp 工作区拓展按钮（单行极简顶栏的对称右球）。
 * 当存在产物时显示微光提示点。
 */
@Composable
fun ChatTopRightExtensionOrb(
    expanded: Boolean,
    dark: Boolean,
    hasArtifacts: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    useBentoHardBezel: Boolean = false,
    dslTopBar: dev.keycode.app.ui.theme.DslTopBarSpec? = null,
    dslBezelColor: androidx.compose.ui.graphics.Color? = null,
    forceBare: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val showBadgeDot = !expanded && hasArtifacts
    val badgeColor = palette.accent
    val effectiveSize = when {
        dslTopBar != null -> dslTopBar.heightDp.dp
        useBentoHardBezel -> 38.dp
        forceBare -> 40.dp
        else -> 44.dp
    }
    val effectiveShape = if (dslTopBar != null) {
        if (dslTopBar.cornerDp >= 50) CircleShape else RoundedCornerShape(dslTopBar.cornerDp.dp)
    } else {
        shape
    }

    val bareBtn = dslTopBar?.bareButtons == true || forceBare
    val bareIconSize = when {
        dslTopBar?.bareButtons == true -> 28.dp
        forceBare -> 19.dp
        else -> 18.dp
    }
    Box(
        modifier = modifier
            .size(effectiveSize)
            .springPress(0.90f)
            .then(
                when {
                    bareBtn -> Modifier.clip(CircleShape)
                    dslTopBar != null -> Modifier.dslSurface(
                        kind = dslTopBar.surface,
                        cornerDp = dslTopBar.cornerDp.dp,
                        bgColor = palette.card,
                        borderColor = dslBezelColor ?: bentoPrimaryBezelColor(dark, palette.border),
                        innerBezelColor = palette.accent.copy(alpha = 0.36f),
                        dark = dark,
                    )
                    useBentoHardBezel -> Modifier.bentoHardSurface(
                        shape = effectiveShape,
                        bgColor = palette.card,
                        borderColor = bentoPrimaryBezelColor(dark, palette.border),
                        borderWidthDp = 1.5.dp,
                    )
                    else -> Modifier.liquidGlassPill(shape = effectiveShape, dark = dark, baseColor = palette.card)
                },
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (expanded) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "收起工作区拓展",
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
        } else {
            val useAccentTint = (dslTopBar?.accentRightIcon ?: useBentoHardBezel)
            val iconTint = if (useAccentTint) palette.accent else palette.foreground
            ThemePackIconOrFallback(
                slot = ThemePackIconSlot.WORKSPACE,
                size = bareIconSize,
                tint = iconTint,
                contentDescription = "打开工作区拓展",
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = "打开工作区拓展",
                    tint = iconTint,
                    modifier = Modifier.size(if (forceBare) 19.dp else 18.dp),
                )
            }
        }
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (forceBare) 7.dp else 9.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
        }
    }
}

private data class WorkspaceMenuTileSpec(
    val title: String,
    val badge: String? = null,
    val highlighted: Boolean = false,
    val highlightColor: Color? = null,
    val iconRes: Int? = null,
    val iconVector: ImageVector? = null,
    val onClick: () -> Unit,
)

/**
 * 锚定在聊天页右上角的悬浮拓展面板：
 * 承接原第二行工作区工具条（产物 / 文件 / Git / 终端 / 浏览器 / 快照 / 分叉 / 能力）与「返回主页」。
 */
@Composable
fun ChatWorkspaceExtensionOverlay(
    visible: Boolean,
    topOffsetDp: Dp,
    dark: Boolean,
    artifactCount: Int,
    shortBranch: String?,
    isAgyThread: Boolean,
    isWorktreeThread: Boolean = false,
    onWorktreeAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onOpenArtifacts: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenGit: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenCheckpoints: () -> Unit,
    onForkThread: () -> Unit,
    onHandoffToHost: (() -> Unit)? = null,
    onOpenSearchInThread: (() -> Unit)? = null,
    bookmarkCount: Int = 0,
    onOpenBookmarks: (() -> Unit)? = null,
    onExportMarkdown: (() -> Unit)? = null,
    onOpenBattleMode: (() -> Unit)? = null,
    onOpenVoiceCall: (() -> Unit)? = null,
    voiceCallActive: Boolean = false,
    onOpenSwarmBoard: (() -> Unit)? = null,
    swarmBadge: String? = null,
    swarmActive: Boolean = false,
    swarmHasAlert: Boolean = false,
    onOpenSideQuestions: (() -> Unit)? = null,
    onOpenHubTerminal: (() -> Unit)? = null,
    onOpenChapters: (() -> Unit)? = null,
    onOpenArtifactSnapshots: (() -> Unit)? = null,
    onOpenAgyCapabilities: () -> Unit,
    onReturnHome: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionScheduler = LocalMotionScheduler.current
    val predictiveBackProgress = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 46.dp.toPx() }
    val downwardRubberLimitPx = with(density) { 20.dp.toPx() }

    LaunchedEffect(visible) {
        if (!visible) {
            predictiveBackProgress.snapTo(0f)
            dragOffsetY.snapTo(0f)
        } else {
            motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
        }
    }

    PredictiveBackHandler(enabled = visible) { backEvents: Flow<BackEventCompat> ->
        var hadEvents = false
        try {
            backEvents.collect { event ->
                hadEvents = true
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onDismiss()
        } catch (ce: CancellationException) {
            if (hadEvents && visible) {
                scope.launch {
                    predictiveBackProgress.animateTo(0f, animationSpec = MotionTokens.ColorOsFluidBackSpring)
                }
            }
            throw ce
        }
    }

    Box(modifier = Modifier.fillMaxSize().zIndex(7f)) {
        // 透明点击关闭遮罩（轻触面板外部即收起）
        if (visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topOffsetDp, end = 12.dp),
            enter = fadeIn(MotionTokens.FadeTween) + scaleIn(
                animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
            exit = fadeOut(MotionTokens.ExitFadeTween) + scaleOut(
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 540f),
                targetScale = 0.90f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
        ) {
            val sectionReveal0 = remember { Animatable(0f) }
            val sectionReveal1 = remember { Animatable(0f) }
            val sectionReveal2 = remember { Animatable(0f) }
            val cascadeLiftPx = with(density) { 8.dp.toPx() }
            LaunchedEffect(Unit) {
                launch { sectionReveal0.animateTo(1f, animationSpec = MotionTokens.ColorOsPopoverRevealSpring) }
                launch {
                    delay(18L)
                    sectionReveal1.animateTo(1f, animationSpec = MotionTokens.ColorOsPopoverRevealSpring)
                }
                launch {
                    delay(36L)
                    sectionReveal2.animateTo(1f, animationSpec = MotionTokens.ColorOsPopoverRevealSpring)
                }
            }
            val panelModifier = Modifier
                .pointerInput(onDismiss) {
                    var rawDragY = 0f
                    var seededStart = false
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            rawDragY = dragOffsetY.value
                            seededStart = false
                            velocityTracker.resetTracking()
                            GlassMotion.beginGesture()
                            motionScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 280_000_000L)
                        },
                        onDragEnd = {
                            val vy = MotionPhysics.clampInitialVelocity(velocityTracker.calculateVelocity().y)
                            val shouldClose = MotionPhysics.shouldDismissWithVelocity(
                                offsetPx = -dragOffsetY.value,
                                velocityPxPerSec = -vy,
                                distanceThresholdPx = dismissThresholdPx,
                                velocityThresholdPxPerSec = 780f,
                            )
                            if (shouldClose) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    try {
                                        dragOffsetY.animateTo(
                                            targetValue = -dismissThresholdPx * 1.6f,
                                            animationSpec = MotionTokens.GestureDismissSpring,
                                            initialVelocity = vy.coerceAtMost(0f),
                                        )
                                        onDismiss()
                                    } finally {
                                        GlassMotion.endGesture()
                                    }
                                }
                            } else {
                                scope.launch {
                                    try {
                                        dragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = MotionTokens.GestureSnapBackSpring,
                                            initialVelocity = vy,
                                        )
                                    } finally {
                                        GlassMotion.endGesture()
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                try {
                                    dragOffsetY.animateTo(0f, animationSpec = MotionTokens.GestureSnapBackSpring)
                                } finally {
                                    GlassMotion.endGesture()
                                }
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (!seededStart) {
                                seededStart = true
                                velocityTracker.addPosition(change.previousUptimeMillis, Offset(0f, rawDragY))
                            }
                            rawDragY += dragAmount
                            velocityTracker.addPosition(change.uptimeMillis, Offset(0f, rawDragY))
                            val mapped = if (rawDragY <= 0f) {
                                rawDragY
                            } else {
                                MotionPhysics.rubberBandOffset(
                                    rawOffsetPx = rawDragY,
                                    limitPx = downwardRubberLimitPx,
                                    coefficient = 0.36f,
                                )
                            }
                            scope.launch { dragOffsetY.snapTo(mapped) }
                        },
                    )
                }
                .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                .graphicsLayer {
                    val bp = predictiveBackProgress.value.coerceIn(0f, 1f)
                    val upDragFrac = (-dragOffsetY.value / (dismissThresholdPx * 2.2f)).coerceIn(0f, 1f)
                    val combined = maxOf(bp, upDragFrac)
                    if (combined > 0.001f) {
                        transformOrigin = TransformOrigin(0.92f, 0f)
                        val s = 1f - 0.12f * combined
                        scaleX = s
                        scaleY = s
                        alpha = (1f - 0.55f * combined).coerceIn(0.35f, 1f)
                    }
                }
                .liquidGlass(
                    shape = RoundedCornerShape(20.dp),
                    dark = dark,
                    baseColor = palette.card,
                    surfaceAlpha = if (dark) 0.74f else 0.86f,
                )

            val hasArtifacts = artifactCount > 0
            val isHubMenu = onOpenVoiceCall != null || onOpenSideQuestions != null || onOpenHubTerminal != null

            // Tier 1: Core Workspace (exact 6 tiles = 2 balanced 3-col rows)
            val workspaceTiles = listOf(
                WorkspaceMenuTileSpec(
                    title = "文件",
                    iconRes = R.drawable.ic_kc_folder,
                    onClick = { onDismiss(); onOpenFiles() },
                ),
                WorkspaceMenuTileSpec(
                    title = "Git",
                    iconRes = R.drawable.ic_kc_git_branch,
                    onClick = { onDismiss(); onOpenGit() },
                ),
                WorkspaceMenuTileSpec(
                    title = if (onOpenHubTerminal != null) "PTY 终端" else "终端",
                    iconRes = if (onOpenHubTerminal != null) null else R.drawable.ic_kc_terminal,
                    iconVector = if (onOpenHubTerminal != null) Icons.Rounded.Terminal else null,
                    onClick = {
                        onDismiss()
                        if (onOpenHubTerminal != null) onOpenHubTerminal() else onOpenTerminal()
                    },
                ),
                WorkspaceMenuTileSpec(
                    title = "产物",
                    badge = if (hasArtifacts) "$artifactCount" else null,
                    highlighted = hasArtifacts,
                    highlightColor = palette.accent,
                    iconVector = Icons.Rounded.Layers,
                    onClick = { onDismiss(); onOpenArtifacts() },
                ),
                WorkspaceMenuTileSpec(
                    title = "浏览器",
                    iconRes = R.drawable.ic_kc_globe,
                    onClick = { onDismiss(); onOpenBrowser() },
                ),
                WorkspaceMenuTileSpec(
                    title = "检查点",
                    iconVector = Icons.Rounded.History,
                    onClick = { onDismiss(); onOpenCheckpoints() },
                ),
            )

            // Tier 2: Session & Hub Collaboration (exact 6 tiles on Hub = 2 balanced 3-col rows)
            val sessionTiles = buildList {
                if (onOpenSwarmBoard != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "蜂群",
                            badge = swarmBadge,
                            highlighted = swarmActive || swarmHasAlert || !swarmBadge.isNullOrBlank(),
                            highlightColor = when {
                                swarmHasAlert -> palette.warning
                                swarmActive -> palette.success
                                else -> palette.accent
                            },
                            iconVector = Icons.Rounded.Groups,
                            onClick = { onDismiss(); onOpenSwarmBoard() },
                        ),
                    )
                }
                if (onOpenChapters != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "目录",
                            iconVector = Icons.AutoMirrored.Rounded.MenuBook,
                            onClick = { onDismiss(); onOpenChapters() },
                        ),
                    )
                }
                if (onOpenBattleMode != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "对比",
                            iconVector = Icons.AutoMirrored.Rounded.CompareArrows,
                            onClick = { onDismiss(); onOpenBattleMode() },
                        ),
                    )
                }
                add(
                    WorkspaceMenuTileSpec(
                        title = "分叉",
                        iconVector = Icons.AutoMirrored.Rounded.CallSplit,
                        onClick = { onDismiss(); onForkThread() },
                    ),
                )
                if (onHandoffToHost != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "跨机移交",
                            iconVector = Icons.Rounded.SwapHoriz,
                            onClick = { onDismiss(); onHandoffToHost() },
                        ),
                    )
                }
                if (onWorktreeAction != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = if (isWorktreeThread) "Worktree" else "工作树",
                            highlighted = isWorktreeThread,
                            highlightColor = palette.accent,
                            iconVector = Icons.Rounded.AccountTree,
                            onClick = { onDismiss(); onWorktreeAction() },
                        ),
                    )
                }
                if (isAgyThread) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "能力",
                            highlighted = true,
                            highlightColor = palette.accent,
                            iconVector = Icons.Rounded.AutoAwesome,
                            onClick = { onDismiss(); onOpenAgyCapabilities() },
                        ),
                    )
                } else if (onExportMarkdown != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "导出",
                            iconVector = Icons.Rounded.IosShare,
                            onClick = { onDismiss(); onExportMarkdown() },
                        ),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .width(288.dp)
                    .then(panelModifier)
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isHubMenu) "Hub 工作台" else "工作区拓展",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp,
                        ),
                        color = palette.mutedText,
                    )
                    if (shortBranch != null) {
                        Text(
                            text = shortBranch,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = LocalCodeFontFamily.current,
                            ),
                            color = palette.mutedText.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Hero Interactive Strip (Hub Live Voice + Side Question)
                if (onOpenVoiceCall != null || onOpenSideQuestions != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val r = sectionReveal0.value
                                alpha = r.coerceIn(0f, 1f)
                                translationY = (1f - r) * cascadeLiftPx
                            },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onOpenVoiceCall != null) {
                            WorkspaceHeroPill(
                                title = if (voiceCallActive) "通话中" else "语音通话",
                                subtitle = if (voiceCallActive) "点击展开" else "全双工直连",
                                icon = Icons.Rounded.GraphicEq,
                                accent = if (voiceCallActive) palette.success else palette.accent,
                                emphasized = voiceCallActive,
                                dark = dark,
                                onClick = { onDismiss(); onOpenVoiceCall() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (onOpenSideQuestions != null) {
                            WorkspaceHeroPill(
                                title = "侧聊",
                                subtitle = "共享上下文旁支",
                                icon = Icons.Rounded.Forum,
                                accent = palette.accent,
                                emphasized = false,
                                dark = dark,
                                onClick = { onDismiss(); onOpenSideQuestions() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Section 1: Workspace (3-column compact vertical icon tiles)
                Column(
                    modifier = Modifier.graphicsLayer {
                        val r = sectionReveal1.value
                        alpha = r.coerceIn(0f, 1f)
                        translationY = (1f - r) * cascadeLiftPx
                    },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "工作区",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.mutedText.copy(alpha = 0.72f),
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                    workspaceTiles.chunked(3).forEach { rowSpecs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowSpecs.forEach { spec ->
                                WorkspaceCompactTile(
                                    spec = spec,
                                    dark = dark,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(3 - rowSpecs.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }

                // Section 2: Session & Hub Collaboration
                if (sessionTiles.isNotEmpty()) {
                    Column(
                        modifier = Modifier.graphicsLayer {
                            val r = sectionReveal2.value
                            alpha = r.coerceIn(0f, 1f)
                            translationY = (1f - r) * cascadeLiftPx
                        },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (isHubMenu) "会话与协作" else "会话工具",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.mutedText.copy(alpha = 0.72f),
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                        sessionTiles.chunked(3).forEach { rowSpecs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                rowSpecs.forEach { spec ->
                                    WorkspaceCompactTile(
                                        spec = spec,
                                        dark = dark,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - rowSpecs.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }

                // Secondary Utility Strip (In-Thread Search + Bookmarks + Artifact Snapshots + Export + QuickBash fallback when on Hub)
                val utilityActions = buildList<Triple<String, ImageVector, () -> Unit>> {
                    if (onOpenSearchInThread != null) {
                        add(Triple("搜消息", Icons.Rounded.Search) { onDismiss(); onOpenSearchInThread() })
                    }
                    if (onOpenBookmarks != null) {
                        val bmLabel = if (bookmarkCount > 0) "书签 ($bookmarkCount)" else "书签"
                        add(Triple(bmLabel, Icons.Rounded.Bookmarks) { onDismiss(); onOpenBookmarks() })
                    }
                    if (onOpenArtifactSnapshots != null) {
                        add(Triple("产物快照", Icons.Rounded.History) { onDismiss(); onOpenArtifactSnapshots() })
                    }
                    if (isAgyThread && onExportMarkdown != null) {
                        add(Triple("导出", Icons.Rounded.IosShare) { onDismiss(); onExportMarkdown() })
                    }
                    if (onOpenHubTerminal != null) {
                        add(Triple("快捷命令", Icons.Rounded.Terminal) { onDismiss(); onOpenTerminal() })
                    }
                }
                if (utilityActions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        utilityActions.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowItems.forEach { (label, icon, action) ->
                                    val isHighlightedBookmark = bookmarkCount > 0 && label.startsWith("书签")
                                    val chipShape = RoundedCornerShape(10.dp)
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(chipShape)
                                            .background(
                                                if (isHighlightedBookmark) palette.warning.copy(alpha = if (dark) 0.16f else 0.12f)
                                                else palette.well.copy(alpha = if (dark) 0.72f else 0.85f),
                                            )
                                            .border(
                                                0.5.dp,
                                                if (isHighlightedBookmark) palette.warning.copy(alpha = 0.5f) else palette.hairline,
                                                chipShape,
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                action()
                                            }
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            icon,
                                            contentDescription = null,
                                            tint = if (isHighlightedBookmark) palette.warning else palette.mutedText,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = if (isHighlightedBookmark) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (isHighlightedBookmark) palette.warning else palette.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = palette.separator.copy(alpha = 0.55f),
                    thickness = 0.5.dp,
                )

                // 底部快捷动作：返回主页
                val homeShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .springPress(0.96f)
                        .clip(homeShape)
                        .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.85f))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDismiss()
                            onReturnHome()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "返回主页",
                        tint = palette.foreground,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "返回主页",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = palette.foreground,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceHeroPill(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    emphasized: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .springPress(0.95f)
            .clip(shape)
            .background(
                if (emphasized) accent.copy(alpha = if (dark) 0.22f else 0.14f)
                else palette.cardAlt.copy(alpha = if (dark) 0.78f else 0.90f),
            )
            .border(
                width = if (emphasized) 0.9.dp else 0.6.dp,
                color = if (emphasized) accent.copy(alpha = 0.48f) else palette.border.copy(alpha = 0.5f),
                shape = shape,
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = if (dark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
                color = if (emphasized) accent else palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WorkspaceCompactTile(
    spec: WorkspaceMenuTileSpec,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val accent = spec.highlightColor ?: palette.accent
    val tileShape = RoundedCornerShape(13.dp)
    val iconTint = if (spec.highlighted) accent else palette.secondaryText
    val textColor = if (spec.highlighted) accent else palette.foreground

    Box(
        modifier = modifier
            .height(54.dp)
            .springPress(0.94f)
            .clip(tileShape)
            .background(
                if (spec.highlighted) {
                    accent.copy(alpha = if (dark) 0.15f else 0.11f)
                } else {
                    palette.cardAlt.copy(alpha = if (dark) 0.62f else 0.78f)
                },
            )
            .border(
                width = 0.6.dp,
                color = if (spec.highlighted) accent.copy(alpha = 0.34f) else palette.border.copy(alpha = 0.42f),
                shape = tileShape,
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                spec.onClick()
            }
            .padding(horizontal = 6.dp, vertical = 7.dp),
    ) {
        if (!spec.badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (spec.highlighted) accent.copy(alpha = 0.22f) else palette.chrome)
                    .padding(horizontal = 4.dp, vertical = 0.5.dp),
            ) {
                Text(
                    text = spec.badge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = if (spec.highlighted) accent else palette.mutedText,
                    maxLines = 1,
                )
            }
        }
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (spec.iconRes != null) {
                KcIcon(resId = spec.iconRes, contentDescription = spec.title, tint = iconTint, size = 16.dp)
            } else if (spec.iconVector != null) {
                Icon(imageVector = spec.iconVector, contentDescription = spec.title, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Text(
                text = spec.title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (spec.highlighted) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 11.sp,
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
