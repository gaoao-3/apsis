package dev.keycode.app.ui.components

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 底部弹层内容的进出场动画（100% 延迟到 Draw 阶段，0 帧重组）。
 *
 * 返回 `State<Float>` 而不是裸 `Float`，调用方将状态直接传入 [Modifier.sheetReveal]，
 * 从而在弹层展开/收起的 120Hz 动画全程跳过整棵 Sheet 子树的 Composition 与 Layout。
 *  - 展开时采用 [MotionTokens.PageDepthSpring] 淡入 + 10dp 上浮 + 轻微缩放（0.985 -> 1.0）；
 *  - 收起时 140ms 柔和淡出并下沉，避免内容硬消失。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetReveal(sheetState: SheetState): State<Float> {
    val scheduler = LocalMotionScheduler.current
    val hidden = sheetState.targetValue == SheetValue.Hidden
    LaunchedEffect(hidden) {
        scheduler.pulseAutoAnimation(
            level = MotionPriority.INTERACTIVE,
            durationNanos = if (hidden) 180_000_000L else 280_000_000L,
        )
    }
    return animateFloatAsState(
        targetValue = if (hidden) 0f else 1f,
        animationSpec = if (hidden) {
            tween(durationMillis = 140, easing = FastOutLinearInEasing)
        } else {
            MotionTokens.PageDepthSpring
        },
        label = "sheet-content-reveal",
    )
}

fun Modifier.sheetReveal(reveal: State<Float>): Modifier =
    this.graphicsLayer {
        val p = reveal.value.coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * 10.dp.toPx()
        val s = 0.985f + 0.015f * p
        scaleX = s
        scaleY = s
    }
