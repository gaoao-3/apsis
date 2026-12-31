package dev.keycode.app.ui.theme

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

object MotionTokens {
    /** ColorOS 17 极光流体贝塞尔曲线：极高初速响应 + 超长丝滑减速尾段。 */
    val ColorOsLuminousEasing = CubicBezierEasing(0.20f, 0.88f, 0.18f, 1.00f)

    /** ColorOS 17 退场收敛曲线：利落不拖泥带水。 */
    val ColorOsExitEasing = CubicBezierEasing(0.32f, 0.00f, 0.68f, 0.90f)

    /** ColorOS 17 并联页面横滑弹簧：高刚度初速 + 临界丝滑收敛，支持中途随时打断接力。 */
    val ColorOsPageSlideSpring = spring<IntOffset>(
        dampingRatio = 0.91f,
        stiffness = 410f,
    )

    /** ColorOS 17 页面景深缩放弹簧：后景轻沉、前景绽放，无生硬截止。 */
    val ColorOsPageDepthSpring = spring<Float>(
        dampingRatio = 0.89f,
        stiffness = 380f,
    )

    /** ColorOS 17 预测返回取消回弹弹簧：带极其克制的流体呼吸归位感。 */
    val ColorOsFluidBackSpring = spring<Float>(
        dampingRatio = 0.80f,
        stiffness = 460f,
    )

    /** ColorOS 17 浮层/菜单/胶囊流体绽放弹簧：轻快果冻微弹，零多余晃动。 */
    val ColorOsPopoverRevealSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 470f,
    )

    /** ColorOS 17 按钮弹性微压弹簧：按下干脆、松手清脆弹性回位。 */
    val ColorOsPressSpring = spring<Float>(
        dampingRatio = 0.68f,
        stiffness = 560f,
    )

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
    val ScaleRevealSpring = ColorOsPopoverRevealSpring

    /** 执行树分支展开弹簧：丝滑无抖动。 */
    val TreeNodeSpring = spring<IntSize>(
        dampingRatio = 0.90f,
        stiffness = 410f,
    )

    val BackSpring = ColorOsFluidBackSpring

    /** 全屏页面平移动画：沿用 ColorOS 17 极光并联曲线，临界阻尼零露缝。 */
    val PageSlideSpring = ColorOsPageSlideSpring

    /** 页面景深缩放与底栏弹层内容显影弹簧。 */
    val PageDepthSpring = ColorOsPageDepthSpring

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
        dampingRatio = 0.86f,
        stiffness = 410f,
    )

    /** 全屏灯箱双击缩放与复位的跟手弹簧。 */
    val LightboxZoomSpring = spring<Float>(
        dampingRatio = 0.84f,
        stiffness = 420f,
    )

    /** LookaheadScope + animateBounds 空间形变主弹簧：布局阶段平滑插值、可随时打断继承速度。 */
    val SpatialBoundsSpring = spring<Rect>(
        dampingRatio = 0.86f,
        stiffness = 420f,
    )

    /** 侧边耳标 / 紧凑浮层原地变形弹簧：更轻快紧致，零多余回弹。 */
    val CompactBoundsSpring = spring<Rect>(
        dampingRatio = 0.84f,
        stiffness = 480f,
    )

    /** 通用卡片 / 抽屉原地变形 BoundsTransform（LookaheadScope 专用）。 */
    @OptIn(ExperimentalSharedTransitionApi::class)
    val SpatialBoundsTransform = BoundsTransform { _, _ -> SpatialBoundsSpring }

    /** 紧凑边缘浮层原地变形 BoundsTransform（耳标 <-> 玻璃面板 / 侧栏折叠专用）。 */
    @OptIn(ExperimentalSharedTransitionApi::class)
    val CompactBoundsTransform = BoundsTransform { _, _ -> CompactBoundsSpring }

    /** 手势松手未达阈值时的带初速弹性复位弹簧（配合 initialVelocity 使用）。 */
    val GestureSnapBackSpring = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = 480f,
    )

    /** 手势快甩关闭 / 触发的带初速顺势滑出弹簧（临界阻尼、继承手指末速）。 */
    val GestureDismissSpring = spring<Float>(
        dampingRatio = 0.94f,
        stiffness = 520f,
    )

    /** 侧边耳标上下拖动停靠的惯性归位弹簧。 */
    val DockVerticalSettleSpring = spring<Float>(
        dampingRatio = 0.84f,
        stiffness = 460f,
    )

    val NavigationTween = tween<Float>(
        durationMillis = 260,
        easing = ColorOsLuminousEasing,
    )

    val FadeTween = tween<Float>(
        durationMillis = 160,
        easing = ColorOsLuminousEasing,
    )

    /** 颜色柔和过渡曲线（分段滑块文本、色板圆点与激活态描边专用）。 */
    val ColorFadeTween = tween<Color>(
        durationMillis = 160,
        easing = ColorOsLuminousEasing,
    )

    val ExitFadeTween = tween<Float>(
        durationMillis = 125,
        easing = ColorOsExitEasing,
    )

    /** 内容态切换（加载→内容 / 预览↔源码 / 欢迎↔对话）的柔和淡入曲线。 */
    val ContentEnterFadeTween = tween<Float>(
        durationMillis = 190,
        easing = ColorOsLuminousEasing,
    )

    /** 内容态切换的利落淡出曲线。 */
    val ContentExitFadeTween = tween<Float>(
        durationMillis = 135,
        easing = ColorOsExitEasing,
    )

    const val PageDurationMs = 260
    const val FadeDurationMs = 160
    const val ExitDurationMs = 125
    const val MicroDamping = Spring.DampingRatioMediumBouncy
}
