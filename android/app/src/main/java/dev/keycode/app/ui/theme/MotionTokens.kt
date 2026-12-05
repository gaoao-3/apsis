package dev.keycode.app.ui.theme

import androidx.compose.animation.core.FastOutLinearInEasing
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

    /** 全屏页面平移动画：临界阻尼避免边缘回弹露缝，同时保持手势跟手感。 */
    val PageSlideSpring = spring<IntOffset>(
        dampingRatio = 0.94f,
        stiffness = 460f,
    )

    /** 页面景深缩放与底栏弹层内容显影弹簧。 */
    val PageDepthSpring = spring<Float>(
        dampingRatio = 0.92f,
        stiffness = 420f,
    )

    /** 发送 / 停止 / 语音主按钮形变切换弹簧：轻快利落。 */
    val SnappyOrbSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 580f,
    )

    /** 二次元 Q 弹微交互弹簧：带恰到好处的轻快过冲（用于星芒、徽章散开、连招切换）。 */
    val AnimePopSpring = spring<Float>(
        dampingRatio = 0.62f,
        stiffness = 480f,
    )

    /** 工具卡片与执行树展开弹簧：清脆有节奏感，像卡牌翻开般灵动。 */
    val AnimeCardSpring = spring<IntSize>(
        dampingRatio = 0.72f,
        stiffness = 420f,
    )

    /** 全屏弹窗 / 产物查看器 / 灯箱入场弹簧：轻盈上浮绽放、零多余回弹。 */
    val DialogEnterSpring = spring<Float>(
        dampingRatio = 0.88f,
        stiffness = 430f,
    )

    /** 全屏灯箱双击缩放与复位的跟手弹簧。 */
    val LightboxZoomSpring = spring<Float>(
        dampingRatio = 0.84f,
        stiffness = 420f,
    )

    val NavigationTween = tween<Float>(
        durationMillis = 240,
        easing = FastOutSlowInEasing,
    )

    val FadeTween = tween<Float>(
        durationMillis = 150,
        easing = LinearOutSlowInEasing,
    )

    val ExitFadeTween = tween<Float>(
        durationMillis = 120,
        easing = FastOutLinearInEasing,
    )

    /** 内容态切换（加载→内容 / 预览↔源码 / 欢迎↔对话）的柔和淡入曲线。 */
    val ContentEnterFadeTween = tween<Float>(
        durationMillis = 180,
        easing = LinearOutSlowInEasing,
    )

    /** 内容态切换的利落淡出曲线。 */
    val ContentExitFadeTween = tween<Float>(
        durationMillis = 130,
        easing = FastOutLinearInEasing,
    )

    const val PageDurationMs = 240
    const val FadeDurationMs = 150
    const val ExitDurationMs = 120
    const val MicroDamping = Spring.DampingRatioMediumBouncy
}
