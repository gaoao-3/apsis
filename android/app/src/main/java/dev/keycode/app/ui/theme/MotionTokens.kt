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
        dampingRatio = 0.84f,
        stiffness = 420f,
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
