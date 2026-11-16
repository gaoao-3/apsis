package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 底部弹层内容的进出场动画。
 *
 * Material3 的 `ModalBottomSheet` 只负责容器滑动，内容本身是硬出现 / 硬消失的；
 * 这里读 [SheetState.targetValue]：
 *  - 展开时 200ms 淡入 + 8dp 上浮，和容器上滑叠在一起；
 *  - 收起时 150ms 淡出，内容先跟着容器一起走，不会「先消失再滑走」。
 *
 * 用法：
 * ```
 * val reveal = rememberSheetReveal(sheetState)
 * ModalBottomSheet(sheetState = sheetState) {
 *     Column(modifier = Modifier.fillMaxWidth().sheetReveal(reveal)) { ... }
 * }
 * ```
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetReveal(sheetState: SheetState): Float {
    val hidden = sheetState.targetValue == SheetValue.Hidden
    val reveal by animateFloatAsState(
        targetValue = if (hidden) 0f else 1f,
        animationSpec =
            tween(
                durationMillis = if (hidden) 150 else 200,
                easing = FastOutSlowInEasing,
            ),
        label = "sheet-content-reveal",
    )
    return reveal
}

fun Modifier.sheetReveal(reveal: Float): Modifier =
    this.graphicsLayer {
        alpha = reveal
        translationY = (1f - reveal) * 8.dp.toPx()
    }
