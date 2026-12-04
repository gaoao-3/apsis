package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** True only when the real pixel end of the final item is visible. */
internal fun LazyListState.isConversationAtBottom(tolerancePx: Int = 32): Boolean {
    val layout = layoutInfo
    val total = layout.totalItemsCount
    if (total == 0) return true
    val last = layout.visibleItemsInfo.lastOrNull { it.index == total - 1 } ?: return false
    val viewportContentEnd = layout.viewportEndOffset - layout.afterContentPadding
    return last.offset + last.size <= viewportContentEnd + tolerancePx
}

/**
 * Aligns the pixel bottom of the final item, not merely the top of its list cell.
 * This distinction matters for long Markdown, HTML, and multi-phase reasoning cards.
 */
internal suspend fun LazyListState.scrollToConversationBottom(animate: Boolean = false) {
    val total = layoutInfo.totalItemsCount
    if (total == 0) return
    if (!animate && isConversationAtBottom(tolerancePx = 1)) return

    if (animate) animateScrollToItem(total - 1) else scrollToItem(total - 1)
    // Wait for lazy measurement, then consume any remaining pixels below the viewport.
    withFrameNanos { }
    val layout = layoutInfo
    val last = layout.visibleItemsInfo.lastOrNull { it.index == total - 1 } ?: return
    val viewportContentEnd = layout.viewportEndOffset - layout.afterContentPadding
    val remaining = last.offset + last.size - viewportContentEnd
    if (remaining > 0) scrollBy(remaining.toFloat())
}

private class BarMetrics(
    val trackTop: Float,
    val trackHeight: Float,
    val thumbHeight: Float,
    val maxTravel: Float,
    val fraction: Float,
    val total: Int,
    val averageItemHeight: Float,
)

/**
 * Measured on demand. Kept out of composition so scrolling never invalidates composables.
 */
private fun measureScrollbar(
    state: LazyListState,
    heightPx: Float,
    density: Density,
): BarMetrics? {
    val layout = state.layoutInfo
    val total = layout.totalItemsCount
    if (total < 2) return null
    val visible = layout.visibleItemsInfo
    if (visible.isEmpty()) return null

    val viewport = (layout.viewportEndOffset - layout.viewportStartOffset).toFloat()
    if (viewport <= 0f) return null

    var sum = 0f
    for (index in visible.indices) sum += visible[index].size
    val average = (sum / visible.size).coerceAtLeast(1f)

    val spacing = with(density) { 12.dp.toPx() }
    val content = max(viewport, total * average + (total - 1) * spacing)
    val estimateSaysScrollable = content > viewport * 1.02f
    val scrolled = state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0
    if (!estimateSaysScrollable && !scrolled) return null

    val inset = with(density) { 10.dp.toPx() }
    val trackHeight = (heightPx - inset * 2f).coerceAtLeast(1f)
    val minThumb = with(density) { 44.dp.toPx() }
    val upperBound = max(minThumb, trackHeight * 0.72f)
    val thumbHeight = (trackHeight * trackHeight / content).coerceIn(minThumb, upperBound)
    val maxTravel = (trackHeight - thumbHeight).coerceAtLeast(1f)

    val scrollPosition = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
    val range = (content - viewport).coerceAtLeast(1f)
    val fraction = (scrollPosition / range).coerceIn(0f, 1f)

    return BarMetrics(inset, trackHeight, thumbHeight, maxTravel, fraction, total, average)
}

@Composable
internal fun ConversationScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val motionScheduler = LocalMotionScheduler.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    val active = state.isScrollInProgress || dragging
    LaunchedEffect(active) {
        if (active) {
            visible = true
        } else {
            delay(1_150L)
            visible = false
        }
    }
    DisposableEffect(dragging) {
        if (!dragging) {
            onDispose {}
        } else {
            val lease = motionScheduler.beginMotion(MotionPriority.CRITICAL)
            onDispose { lease.close() }
        }
    }

    val visibilityState = animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (visible) 140 else 360,
            easing = FastOutSlowInEasing,
        ),
        label = "scrollbar-visibility",
    )
    val dragProgressState = animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "scrollbar-drag-width",
    )

    val trackColor = palette.separator
    val thumbColor = palette.accent

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(16.dp)
            .padding(vertical = 4.dp)
            // Drag handling reads geometry on demand; no composition-time layout reads.
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    val metrics = measureScrollbar(state, size.height.toFloat(), this)
                        ?: return@detectVerticalDragGestures
                    val localY = change.position.y.coerceIn(0f, size.height.toFloat())
                    val fraction = ((localY - metrics.thumbHeight / 2f) / metrics.maxTravel)
                        .coerceIn(0f, 1f)
                    scope.launch {
                        when {
                            fraction >= 0.985f -> state.scrollToConversationBottom()
                            fraction <= 0.015f -> state.scrollToItem(0, 0)
                            else -> {
                                val exact = fraction * (metrics.total - 1)
                                val index = exact.toInt().coerceIn(0, metrics.total - 1)
                                val offset = ((exact - index) * metrics.averageItemHeight)
                                    .roundToInt().coerceAtLeast(0)
                                state.scrollToItem(index, offset)
                            }
                        }
                    }
                }
            }
            // Everything is read inside the draw phase: scrolling & fading invalidate drawing only.
            .drawBehind {
                val vis = visibilityState.value
                if (vis <= 0.01f) return@drawBehind
                val metrics = measureScrollbar(state, size.height, this) ?: return@drawBehind
                val drag = dragProgressState.value.coerceIn(0f, 1f)
                val centerX = size.width / 2f

                val trackWidth = (2.dp + 0.5.dp * drag).toPx()
                drawRoundRect(
                    color = trackColor.copy(alpha = (0.20f + 0.10f * drag) * vis),
                    topLeft = Offset(centerX - trackWidth / 2f, metrics.trackTop),
                    size = Size(trackWidth, metrics.trackHeight),
                    cornerRadius = CornerRadius(trackWidth / 2f),
                )

                val thumbWidth = (3.8.dp + 2.6.dp * drag).toPx()
                val thumbTop = metrics.trackTop + metrics.fraction * metrics.maxTravel
                drawRoundRect(
                    color = thumbColor.copy(alpha = (0.58f + 0.37f * drag) * vis),
                    topLeft = Offset(centerX - thumbWidth / 2f, thumbTop),
                    size = Size(thumbWidth, metrics.thumbHeight),
                    cornerRadius = CornerRadius(thumbWidth / 2f),
                )
            },
    )
}
