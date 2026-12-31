package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.keycode.app.R
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.OfflineOutboxItem
import dev.keycode.app.data.QueuedMessageItem
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 贴合抽屉的固定分组顺序（对齐 t3code ComposerBannerStack）：
 * 环境/连接状态始终在上方，待发队列与交互审批/问答贴近输入框与拇指，动态增删时不互相乱跳。
 */
enum class ComposerDrawerGroup {
    ENVIRONMENT,
    ATTENTION,
}

enum class ComposerDrawerTone {
    DEFAULT,
    WARNING,
    DANGER,
}

data class ComposerDrawerEntry(
    val id: String,
    val group: ComposerDrawerGroup,
    val tone: ComposerDrawerTone = ComposerDrawerTone.DEFAULT,
    val content: @Composable () -> Unit,
)

internal fun orderComposerDrawerEntries(
    entries: List<ComposerDrawerEntry>,
): List<ComposerDrawerEntry> {
    if (entries.size <= 1) return entries
    val env = entries.filter { it.group == ComposerDrawerGroup.ENVIRONMENT }
    val attn = entries.filter { it.group == ComposerDrawerGroup.ATTENTION }
    return env + attn
}

internal fun resolveComposerDrawerStackTone(
    entries: List<ComposerDrawerEntry>,
): ComposerDrawerTone {
    if (entries.any { it.tone == ComposerDrawerTone.DANGER }) return ComposerDrawerTone.DANGER
    if (entries.any { it.tone == ComposerDrawerTone.WARNING }) return ComposerDrawerTone.WARNING
    return ComposerDrawerTone.DEFAULT
}

internal data class AttachedSurfaceMetrics(
    val overlayExtraPx: Int,
    val attachedExtraPx: Int,
    val baseHeightPx: Int,
    val totalHeightPx: Int,
)

internal fun computeAttachedSurfaceMetrics(
    overlayHeightPx: Int,
    attachedTopHeightPx: Int,
    bodyHeightPx: Int,
    tuckPx: Int,
): AttachedSurfaceMetrics {
    val safeTuck = tuckPx.coerceAtLeast(0)
    val safeOverlay = overlayHeightPx.coerceAtLeast(0)
    val safeAttached = attachedTopHeightPx.coerceAtLeast(0)
    val safeBody = bodyHeightPx.coerceAtLeast(0)

    val topOverlapPx = if (safeAttached > 0) safeTuck.coerceAtMost(safeAttached) else 0
    val attachedExtraPx = (safeAttached - topOverlapPx).coerceAtLeast(0)
    val baseHeightPx = attachedExtraPx + safeBody

    val overlayOverlapPx = if (safeOverlay > 0) safeTuck.coerceAtMost(safeOverlay) else 0
    val overlayExtraPx = (safeOverlay - overlayOverlapPx).coerceAtLeast(0)
    val totalHeightPx = overlayExtraPx + baseHeightPx

    return AttachedSurfaceMetrics(
        overlayExtraPx = overlayExtraPx,
        attachedExtraPx = attachedExtraPx,
        baseHeightPx = baseHeightPx,
        totalHeightPx = totalHeightPx,
    )
}

/**
 * t3code 风格贴合式顶部抽屉宿主：
 * - [attachedTop]（常驻连接/队列/审批）底缘向下延伸 [tuckOverlapDp] 藏进输入框圆角后，计入底部基础高度；
 * - [overlayTop]（临时弹出的附件面板）同样以 [tuckOverlapDp] 藏在 [attachedTop] 或输入框后，
 *   但所有子节点坐标均为非负（保证 Compose 触控命中与无障碍边界完全准确），
 *   并通过 [overlayExtraHeightOut] 精确上报自身额外高度，便于外层在测量底部 Dock 时扣除，
 *   避免临时弹出层抬高聊天窗口。
 */
@Composable
internal fun ComposerAttachedSurfaceHost(
    hasAttachedTop: Boolean,
    tuckOverlapDp: Dp = 14.dp,
    attachedTop: @Composable () -> Unit,
    composerBody: @Composable () -> Unit,
    overlayTop: (@Composable () -> Unit)? = null,
    overlayExtraHeightOut: IntArray? = null,
    modifier: Modifier = Modifier,
) {
    if (overlayExtraHeightOut != null) {
        DisposableEffect(overlayExtraHeightOut) {
            onDispose { overlayExtraHeightOut[0] = 0 }
        }
    }
    if (!hasAttachedTop && overlayTop == null) {
        overlayExtraHeightOut?.let { it[0] = 0 }
        composerBody()
        return
    }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box(modifier = Modifier.zIndex(0f)) {
                overlayTop?.invoke()
            }
            Box(modifier = Modifier.zIndex(0.5f)) {
                if (hasAttachedTop) attachedTop()
            }
            Box(modifier = Modifier.zIndex(1f)) {
                composerBody()
            }
        },
    ) { measurables, constraints ->
        val overlayMeasurable = measurables[0]
        val topMeasurable = measurables[1]
        val bodyMeasurable = measurables[2]
        val loose = constraints.copy(minHeight = 0)
        val overlayPlaceable = overlayMeasurable.measure(loose)
        val topPlaceable = topMeasurable.measure(loose)
        val bodyPlaceable = bodyMeasurable.measure(loose)
        val metrics = computeAttachedSurfaceMetrics(
            overlayHeightPx = overlayPlaceable.height,
            attachedTopHeightPx = topPlaceable.height,
            bodyHeightPx = bodyPlaceable.height,
            tuckPx = tuckOverlapDp.roundToPx(),
        )
        overlayExtraHeightOut?.let { it[0] = metrics.overlayExtraPx }
        val totalWidth = maxOf(overlayPlaceable.width, topPlaceable.width, bodyPlaceable.width)
        layout(totalWidth, metrics.totalHeightPx) {
            overlayPlaceable.placeRelative(0, 0)
            topPlaceable.placeRelative(0, metrics.overlayExtraPx)
            bodyPlaceable.placeRelative(0, metrics.overlayExtraPx + metrics.attachedExtraPx)
        }
    }
}

/**
 * 统一的贴合式顶部抽屉栈容器：
 * 相比输入框左右内缩 [horizontalInset]，顶部 16dp 圆角、底部平直藏入输入框圆角后，
 * 多条通知在同一个表面内由 0.65dp 细线共边分隔，不再各自悬浮。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ComposerAttachedDrawerStack(
    entries: List<ComposerDrawerEntry>,
    horizontalInset: Dp = 10.dp,
    tuckOverlapDp: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    val ordered = remember(entries) { orderComposerDrawerEntries(entries) }
    if (ordered.isEmpty()) return

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val activePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val dslComp = activePack?.layoutDsl?.chat?.composer
    val isBento = activePack?.layoutTokens?.useBentoStudio == true
    val isY2k = LocalComposerStyle.current == dev.keycode.app.ui.theme.ThemePackComposerStyle.Y2K_WINDOW
    val isSoftTint = dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.SOFT_TINT
    val tone = remember(ordered) { resolveComposerDrawerStackTone(ordered) }
    val topCornerDp = when {
        dslComp != null -> dslComp.cornerDp.coerceIn(10, 22).dp
        isBento -> 12.dp
        isY2k -> 16.dp
        else -> 16.dp
    }
    val shape = RoundedCornerShape(topStart = topCornerDp, topEnd = topCornerDp, bottomStart = 0.dp, bottomEnd = 0.dp)

    val baseSurface = when {
        isSoftTint && !dark -> palette.cardAlt.copy(alpha = 0.96f)
        isBento -> palette.card
        dark -> palette.card.copy(alpha = 0.94f)
        else -> palette.card.copy(alpha = 0.96f)
    }
    val tintColor = when (tone) {
        ComposerDrawerTone.DANGER -> palette.danger.copy(alpha = if (dark) 0.09f else 0.06f)
        ComposerDrawerTone.WARNING -> palette.warning.copy(alpha = if (dark) 0.08f else 0.06f)
        ComposerDrawerTone.DEFAULT -> Color.Transparent
    }
    val borderWidthDp = when {
        isBento || dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.HARD_BEZEL ||
            dslComp?.surface == dev.keycode.app.ui.theme.DslSurfaceKind.DOUBLE_BEZEL -> 1.15.dp
        isSoftTint -> 0.5.dp
        else -> 0.75.dp
    }
    val outlineColor = when (tone) {
        ComposerDrawerTone.DANGER -> palette.danger.copy(alpha = if (dark) 0.34f else 0.28f)
        ComposerDrawerTone.WARNING -> palette.warning.copy(alpha = if (dark) 0.30f else 0.26f)
        ComposerDrawerTone.DEFAULT -> when {
            isBento -> bentoPrimaryBezelColor(dark, palette.border)
            isY2k -> palette.accent.copy(alpha = if (dark) 0.44f else 0.36f)
            isSoftTint -> palette.separator.copy(alpha = if (dark) 0.28f else 0.24f)
            else -> palette.separator.copy(alpha = if (dark) 0.42f else 0.52f)
        }
    }
    val dividerColor = palette.separator.copy(alpha = if (dark) 0.38f else 0.46f)

    LookaheadScope {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalInset)
                .animateBounds(
                    lookaheadScope = this@LookaheadScope,
                    boundsTransform = MotionTokens.SpatialBoundsTransform,
                )
                .clip(shape)
                .background(baseSurface)
                .then(
                    if (tintColor.alpha > 0f) {
                        Modifier.background(
                            Brush.verticalGradient(listOf(tintColor, tintColor.copy(alpha = tintColor.alpha * 0.4f))),
                        )
                    } else {
                        Modifier
                    },
                )
                .border(borderWidthDp, outlineColor, shape),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = tuckOverlapDp),
            ) {
                ordered.forEachIndexed { idx, entry ->
                    key(entry.id) {
                        if (idx > 0) {
                            HorizontalDivider(
                                thickness = 0.65.dp,
                                color = dividerColor,
                            )
                        }
                        entry.content()
                    }
                }
            }
        }
    }
}

/**
 * 贴合抽屉内的精简连接状态行（环境组）：单行轻提示，断线时右侧直接提供「重试」入口。
 */
@Composable
fun ConnectionStatusDrawerRow(
    connectionState: ConnectionState,
    connectionError: String?,
    onRetry: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val isConnecting = connectionState == ConnectionState.CONNECTING
    val contentColor = if (isConnecting) palette.secondaryText else palette.danger
    val rotationState = if (isConnecting && LocalRunningAnimationsActive.current) {
        val infiniteTransition = rememberInfiniteTransition(label = "drawer-reconnect-spin")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "drawer-reconnect-rot",
        )
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .clickable(enabled = !isConnecting, onClick = onRetry)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer { rotationZ = rotationState?.value ?: 0f },
            contentAlignment = Alignment.Center,
        ) {
            KcIcon(
                resId = if (isConnecting) R.drawable.ic_t3_sync else R.drawable.ic_t3_offline,
                size = 14.dp,
                tint = contentColor,
            )
        }
        Text(
            text = if (isConnecting) {
                "正在重连宿主机…"
            } else {
                connectionError?.takeIf { it.isNotBlank() } ?: "与宿主机连接已断开"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!isConnecting) {
            Text(
                text = "重试",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.foreground,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * 贴合抽屉内的离线暂存行（环境组）：零外框卡片，可折叠展开查看并逐条清理。
 */
@Composable
fun OfflineOutboxDrawerRow(
    items: List<OfflineOutboxItem>,
    isConnected: Boolean,
    onRetryAll: () -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scheduler = LocalMotionScheduler.current
    var expanded by remember { mutableStateOf(false) }
    val chevronRotState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "outbox-drawer-chev",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                    expanded = !expanded
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            KcIcon(
                resId = R.drawable.ic_t3_offline,
                size = 14.dp,
                tint = palette.warning,
            )
            Text(
                text = if (isConnected) "待补发 · ${items.size} 条" else "离线暂存 · ${items.size} 条",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "立即补发",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRetryAll()
                    }
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = palette.mutedText,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClear()
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = palette.mutedText,
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer { rotationZ = chevronRotState.value },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(
                modifier = Modifier.padding(start = 21.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items.take(4).forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "移除",
                            tint = palette.mutedText,
                            modifier = Modifier
                                .size(15.dp)
                                .clip(CircleShape)
                                .clickable { onRemove(item.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 贴合抽屉内的待发消息队列行（交互组）：极简灰字头 + 单行队列预览，支持一键插队或移除。
 */
@Composable
fun QueuedMessagesDrawerRow(
    items: List<QueuedMessageItem>,
    onSendNow: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onEdit: ((QueuedMessageItem) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scheduler = LocalMotionScheduler.current
    val mono = LocalCodeFontFamily.current
    var expanded by remember { mutableStateOf(true) }
    val chevronRotState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "queue-drawer-chev",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 240_000_000L)
                    expanded = !expanded
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            KcIcon(
                resId = R.drawable.ic_t3_queue,
                size = 14.dp,
                tint = palette.mutedText,
            )
            Text(
                text = "待发队列 · ${items.size}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
                maxLines = 1,
            )
            if (!expanded && items.isNotEmpty()) {
                Text(
                    text = "· ${summarizeQueuePreview(items.first().text, items.first().attachmentIds.size)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(modifier = Modifier.weight(1f))
            }
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = palette.mutedText,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClearAll()
                    }
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = palette.mutedText,
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer { rotationZ = chevronRotState.value },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.TreeNodeSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(
                modifier = Modifier.padding(start = 20.dp, top = 1.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontFamily = mono,
                            ),
                            color = palette.mutedText,
                        )
                        if (item.mode.equals("steer", ignoreCase = true)) {
                            Text(
                                text = "插话",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        Text(
                            text = summarizeQueuePreview(item.text, item.attachmentIds.size),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = palette.foreground.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (onEdit != null) {
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onEdit(item)
                                            }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        if (onEdit != null) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "编辑排队消息",
                                tint = palette.secondaryText,
                                modifier = Modifier
                                    .springPress(0.88f)
                                    .size(17.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onEdit(item)
                                    }
                                    .padding(1.dp),
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "立即插队发送",
                            tint = palette.secondaryText,
                            modifier = Modifier
                                .springPress(0.88f)
                                .size(17.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSendNow(item.id)
                                }
                                .padding(1.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "移除",
                            tint = palette.mutedText,
                            modifier = Modifier
                                .springPress(0.88f)
                                .size(17.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRemove(item.id)
                                }
                                .padding(1.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 可撤销 `/clear` 新上下文武装行（对齐 t3code ComposerFreshSession）：
 * 防止手滑直接清空历史，下一条消息发送前自动清理，也可点右侧 `×` 立即撤销。
 */
@Composable
fun FreshSessionArmedDrawerRow(
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KcIcon(
            resId = R.drawable.ic_t3_compact,
            size = 14.dp,
            tint = palette.accent,
        )
        Text(
            text = "下一条消息将开启新上下文（不携带历史）",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = palette.foreground.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDismiss()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "保留当前上下文",
                tint = palette.mutedText,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * 429 / 配额限流「到点自动续跑」贴合抽屉行（Wave P1-B）：
 * - 展示上游解析出的重置时间或实时倒计时；
 * - 未武装时支持一键「到点自动续跑」（或自选 +2m / +5m / +15m）、「立即重试」与「换模型」；
 * - 已武装时展示等宽倒计时，支持「取消续跑」或提前「立即重试」。
 */
@Composable
fun AutoResumeDrawerRow(
    autoResume: dev.keycode.app.data.ThreadAutoResumeState,
    busy: Boolean = false,
    onArmWithReset: () -> Unit,
    onArmDelayMinutes: (Int) -> Unit,
    onCancelArm: () -> Unit,
    onDismiss: () -> Unit,
    onRetryNow: () -> Unit,
    onSwitchModel: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val mono = LocalCodeFontFamily.current

    val targetIso = if (autoResume.armed) autoResume.resumeAt else autoResume.resetAt
    var nowMs by remember(targetIso, autoResume.armed) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(targetIso, autoResume.armed) {
        if (targetIso.isNullOrBlank()) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val countdown = formatCountdownShort(targetIso, nowMs)
    val clockHm = formatLocalClockHm(targetIso)
    val hasFutureReset = !autoResume.armed && formatCountdownShort(autoResume.resetAt, nowMs) != null
    val accentTint = if (autoResume.armed) palette.accent else palette.warning

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(14.5.dp),
            )
            Text(
                text = when {
                    autoResume.armed && countdown != null -> "已武装自动续跑 · $countdown 后"
                    autoResume.armed -> "正在触发自动续跑…"
                    clockHm != null && countdown != null -> "配额受限 · $clockHm 重置（$countdown 后）"
                    else -> "配额暂时受限（429）"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (autoResume.armed) mono else MaterialTheme.typography.labelSmall.fontFamily,
                    fontFeatureSettings = "tnum",
                ),
                color = palette.foreground.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !busy) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "忽略限流提示",
                    tint = palette.mutedText,
                    modifier = Modifier.size(13.5.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (autoResume.armed) {
                AutoResumePillButton(
                    label = if (busy) "处理中…" else "取消续跑",
                    primary = false,
                    enabled = !busy,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCancelArm()
                    },
                )
                AutoResumePillButton(
                    label = "立即重试",
                    primary = true,
                    enabled = !busy,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRetryNow()
                    },
                )
            } else {
                if (hasFutureReset) {
                    AutoResumePillButton(
                        label = if (busy) "武装中…" else "到点自动续跑",
                        primary = true,
                        enabled = !busy,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onArmWithReset()
                        },
                    )
                } else {
                    listOf(2, 5, 15).forEach { mins ->
                        AutoResumePillButton(
                            label = "+${mins}m 续跑",
                            primary = mins == 2,
                            enabled = !busy,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onArmDelayMinutes(mins)
                            },
                        )
                    }
                }
                AutoResumePillButton(
                    label = "立即重试",
                    primary = false,
                    enabled = !busy,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRetryNow()
                    },
                )
                AutoResumePillButton(
                    label = "换模型",
                    primary = false,
                    enabled = !busy,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSwitchModel()
                    },
                )
            }
        }
    }
}

@Composable
private fun AutoResumePillButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .springPress(0.94f)
            .clip(RoundedCornerShape(8.dp))
            .background(if (primary) palette.accentSoft else palette.well)
            .border(
                width = 0.65.dp,
                color = if (primary) palette.accent.copy(alpha = 0.55f) else palette.hairline,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (primary) palette.accent else palette.secondaryText,
            maxLines = 1,
        )
    }
}
