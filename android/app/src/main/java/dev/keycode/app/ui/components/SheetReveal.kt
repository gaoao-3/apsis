package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 底部弹层内容的入场动画。
 *
 * Material3 的 `ModalBottomSheet` 只负责容器上滑，内容本身是硬出现的；
 * 这里补 160ms 淡入 + 8dp 上浮，和容器滑动叠在一起会更「顺」。
 *
 * 用法：
 * ```
 * val reveal = rememberSheetReveal()
 * ModalBottomSheet(...) {
 *     Column(modifier = Modifier.fillMaxWidth().sheetReveal(reveal)) { ... }
 * }
 * ```
 */
@Composable
fun rememberSheetReveal(): Float {
    val reveal by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "sheet-content-reveal",
    )
    return reveal
}

fun Modifier.sheetReveal(reveal: Float): Modifier =
    this.graphicsLayer {
        alpha = reveal
        translationY = (1f - reveal) * 8.dp.toPx()
    }
