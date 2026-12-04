package dev.keycode.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.delay

/**
 * 一次性错峰显影（100% 延迟到 Draw 阶段，0 帧重组）。
 *
 * 返回 `State<Float>`（`Animatable.asState()`），仅在 [Modifier.revealProgress] 的
 * `graphicsLayer` Lambda 内读取进度，彻底避免卡片树在 120Hz 显影期间逐帧重组。
 *
 * @param key 变化时重播；传 null 表示不动画（直接可见）
 * @param delayMs 该条目的延迟，通常 = index × 26ms（建议封顶 6 条）
 */
@Composable
fun rememberRevealProgress(
    key: Any?,
    delayMs: Int,
): State<Float> {
    val scheduler = LocalMotionScheduler.current
    val progress = remember(key, delayMs) { Animatable(if (delayMs <= 0) 1f else 0f) }
    LaunchedEffect(key, delayMs) {
        if (delayMs > 0) {
            scheduler.pulseAutoAnimation(
                level = MotionPriority.INTERACTIVE,
                durationNanos = (delayMs + 280L) * 1_000_000L,
            )
            delay(delayMs.toLong())
            progress.animateTo(
                targetValue = 1f,
                animationSpec = MotionTokens.PageDepthSpring,
            )
        }
    }
    return progress.asState()
}

fun Modifier.revealProgress(
    progress: State<Float>,
    riseDp: Int = 8,
): Modifier =
    this.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * riseDp.dp.toPx()
        val s = 0.985f + 0.015f * p
        scaleX = s
        scaleY = s
    }
