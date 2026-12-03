package dev.keycode.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

object MotionTokens {
    val MicroSpring = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = 550f,
    )

    val ContainerSpring = spring<Float>(
        dampingRatio = 0.85f,
        stiffness = 400f,
    )

    val PlacementSpring = spring<IntOffset>(
        dampingRatio = 0.82f,
        stiffness = 450f,
    )

    /** 展开/收起内容用的弹簧：比 tween 更「有重量」，但不会弹得过头。 */
    val ExpandSpring = spring<IntSize>(
        dampingRatio = 0.86f,
        stiffness = 380f,
    )

    /** 悬浮抽屉（Todo / 子代理 / 队列）向上绽放弹簧：阻尼顺滑、零多余回弹。 */
    val SheetExpandSpring = spring<IntSize>(
        dampingRatio = 0.88f,
        stiffness = 360f,
    )

    /** 悬浮抽屉与树节点收起弹簧：比生硬的线性 tween 更跟手、收尾柔和。 */
    val SheetCollapseSpring = spring<IntSize>(
        dampingRatio = 0.94f,
        stiffness = 460f,
    )

    /** 轻微缩放绽放弹簧（0.95 -> 1.0），增强液态玻璃悬浮质感。 */
    val ScaleRevealSpring = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 400f,
    )

    /** 执行树分支展开弹簧：丝滑无抖动。 */
    val TreeNodeSpring = spring<IntSize>(
        dampingRatio = 0.90f,
        stiffness = 410f,
    )

    val BackSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 500f,
    )

    val NavigationTween = tween<Float>(
        durationMillis = 240,
        easing = FastOutSlowInEasing,
    )

    val FadeTween = tween<Float>(
        durationMillis = 150,
        easing = LinearOutSlowInEasing,
    )

    val ExitFadeTween = tween<Float>(durationMillis = 120)

    const val PageDurationMs = 240
    const val FadeDurationMs = 150
    const val ExitDurationMs = 120
    const val MicroDamping = Spring.DampingRatioMediumBouncy
}
