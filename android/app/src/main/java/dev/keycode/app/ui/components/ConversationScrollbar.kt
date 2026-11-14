package dev.keycode.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette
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

    if (animate) animateScrollToItem(total - 1) else scrollToItem(total - 1)
    // Wait for lazy measurement, then consume any remaining pixels below the viewport.
    withFrameNanos { }
    val layout = layoutInfo
    val last = layout.visibleItemsInfo.lastOrNull { it.index == total - 1 } ?: return
    val viewportContentEnd = layout.viewportEndOffset - layout.afterContentPadding
    val remaining = last.offset + last.size - viewportContentEnd
    if (remaining > 0) scrollBy(remaining.toFloat())
}

@Composable
internal fun ConversationScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
) {
    val layout = state.layoutInfo
    val total = layout.totalItemsCount
    val visible = layout.visibleItemsInfo
    if (total < 2 || visible.isEmpty()) return

    val density = LocalDensity.current
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val viewportHeight = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
    val averageItemHeight = visible.map { it.size }.average().toFloat().coerceAtLeast(1f)
    val estimatedContentHeight = max(
        viewportHeight.toFloat(),
        total * averageItemHeight + (total - 1) * with(density) { 12.dp.toPx() },
    )
    val canScroll = estimatedContentHeight > viewportHeight * 1.08f ||
        state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 ||
        visible.last().index < total - 1
    if (!canScroll) return

    val minThumbHeight = with(density) { 44.dp.toPx() }
    val thumbHeight = max(minThumbHeight, viewportHeight * viewportHeight / estimatedContentHeight)
        .coerceAtMost(viewportHeight * 0.72f)
    val maxThumbTravel = (viewportHeight - thumbHeight).coerceAtLeast(1f)
    val estimatedScrollPosition = state.firstVisibleItemIndex * averageItemHeight + state.firstVisibleItemScrollOffset
    val scrollRange = (estimatedContentHeight - viewportHeight).coerceAtLeast(1f)
    val thumbFraction = when {
        state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 -> 0f
        state.isConversationAtBottom(tolerancePx = 8) -> 1f
        else -> (estimatedScrollPosition / scrollRange).coerceIn(0f, 1f)
    }
    val thumbOffset = thumbFraction * maxThumbTravel

    var dragging by remember { mutableStateOf(false) }
    val thumbAlpha by animateFloatAsState(if (dragging) 0.95f else 0.62f, label = "scrollbar-alpha")
    val currentViewportHeight by rememberUpdatedState(viewportHeight)
    val currentThumbHeight by rememberUpdatedState(thumbHeight)
    val currentMaxThumbTravel by rememberUpdatedState(maxThumbTravel)
    val currentAverageItemHeight by rememberUpdatedState(averageItemHeight)

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(18.dp)
            .padding(vertical = 8.dp)
            .pointerInput(total) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val localY = change.position.y.coerceIn(0f, currentViewportHeight.toFloat())
                        val fraction = ((localY - currentThumbHeight / 2f) / currentMaxThumbTravel).coerceIn(0f, 1f)
                        val exactIndex = fraction * (total - 1)
                        val targetIndex = exactIndex.toInt().coerceIn(0, total - 1)
                        val itemOffset = ((exactIndex - targetIndex) * currentAverageItemHeight)
                            .roundToInt().coerceAtLeast(0)
                        scope.launch {
                            when {
                                fraction >= 0.985f -> state.scrollToConversationBottom()
                                fraction <= 0.015f -> state.scrollToItem(0, 0)
                                else -> state.scrollToItem(targetIndex, itemOffset)
                            }
                        }
                    },
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.separator.copy(alpha = 0.22f)),
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(0, thumbOffset.roundToInt()) }
                .width(if (dragging) 6.dp else 4.dp)
                .height(with(density) { thumbHeight.toDp() })
                .clip(RoundedCornerShape(6.dp))
                .background(palette.accent.copy(alpha = thumbAlpha)),
        )
    }
}
