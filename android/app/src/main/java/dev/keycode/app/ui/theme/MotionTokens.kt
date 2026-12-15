package dev.keycode.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.pow

/**
 * ColorOS 17 极光流体预测返回变换快照（纯数值模型，仅在 GPU graphicsLayer 阶段消费，0 重组）。
 */
data class ColorOsPredictiveTransform(
    val easedProgress: Float,
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
    val rotationY: Float,
    val cornerRadiusDp: Float,
    val contentAlpha: Float,
    val scrimAlpha: Float,
    val shadowElevationDp: Float,
)

/**
 * ColorOS 17 极光物理预测返回曲线计算器：
 * - 非线性丝滑阻尼（前段灵敏跟手、后段自然软阻尼，拒绝线性僵硬感）；
 * - 连续圆角形变（0dp → 36dp 无缝生长）；
 * - 跟随指尖纵向位移的 `touchY` 柔和浮移 + 轻微 3D 景深倾角（±2.2°）。
 */
object ColorOsPredictivePhysics {
    const val MAX_CORNER_RADIUS_DP = 36f
    const val CORNER_STEP_DP = 2

    /** ColorOS 17 丝滑阻尼曲线：前段轻快跟手、后段渐进拉丝减速。 */
    fun silkProgress(rawProgress: Float): Float {
        val p = rawProgress.coerceIn(0f, 1f)
        if (p <= 0f) return 0f
        if (p >= 1f) return 1f
        // 1 - (1 - p)^1.85：在 p=0.2 时即达 0.34（极高初速跟手），临近 1.0 柔和收敛
        return (1.0 - (1.0 - p.toDouble()).pow(1.85)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 计算预测返回手势当前帧的纯 GPU 变换参数。
     * @param rawProgress 系统 BackEventCompat.progress ∈ [0, 1]
     * @param fromLeftEdge true 表示从左侧边滑入，false 表示从右侧边滑入
     * @param touchDeltaYFraction 指尖相对按下时的纵向偏移占屏幕高度比例 ∈ [-1, 1]
     * @param viewportWidthPx 视口宽（像素）
     * @param viewportHeightPx 视口高（像素）
     */
    fun evaluate(
        rawProgress: Float,
        fromLeftEdge: Boolean,
        touchDeltaYFraction: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
    ): ColorOsPredictiveTransform {
        val p = silkProgress(rawProgress)
        if (p <= 0.001f) {
            return ColorOsPredictiveTransform(
                easedProgress = 0f,
                scale = 1f,
                translationX = 0f,
                translationY = 0f,
                rotationY = 0f,
                cornerRadiusDp = 0f,
                contentAlpha = 1f,
                scrimAlpha = 0f,
                shadowElevationDp = 0f,
            )
        }
        val dir = if (fromLeftEdge) 1f else -1f
        // 缩放从 1.0 → 0.875，模拟把页面卡片从玻璃画布轻轻揭起
        val scale = 1f - 0.125f * p
        // 水平顺势位移最大约 7.5% 屏宽（外加对称中心偏移）
        val maxShiftX = (viewportWidthPx * 0.075f).coerceIn(20f, 110f)
        val translationX = dir * maxShiftX * p
        // 指尖上下微动带来的柔和 Y 轴跟随（最大 ±4.5% 屏高，带软夹紧）
        val clampedYFrac = touchDeltaYFraction.coerceIn(-0.45f, 0.45f)
        val maxShiftY = (viewportHeightPx * 0.085f).coerceIn(24f, 160f)
        val translationY = clampedYFrac * maxShiftY * (0.35f + 0.65f * p)
        // 极微小的 3D 玻璃景深倾角（±2.2°），左滑右倾、右滑左倾
        val rotationY = dir * 2.2f * p
        // 连续圆角从 0dp 丝滑生长到 36dp
        val cornerRadiusDp = MAX_CORNER_RADIUS_DP * p
        val contentAlpha = 1f - 0.08f * p
        // 底层景深暗幕随揭起进度透出并逐步清亮
        val scrimAlpha = (0.36f * (1f - p * 0.65f)).coerceIn(0f, 0.36f)
        val shadowElevationDp = 18f * p
        return ColorOsPredictiveTransform(
            easedProgress = p,
            scale = scale,
            translationX = translationX,
            translationY = translationY,
            rotationY = rotationY,
            cornerRadiusDp = cornerRadiusDp,
            contentAlpha = contentAlpha,
            scrimAlpha = scrimAlpha,
            shadowElevationDp = shadowElevationDp,
        )
    }

    /** 将连续圆角 dp 映射到预分配形状数组下标，确保 120Hz 手势零对象分配。 */
    fun resolveCornerShapeIndex(cornerRadiusDp: Float, shapeCount: Int): Int {
        if (shapeCount <= 1) return 0
        val normalized = (cornerRadiusDp / MAX_CORNER_RADIUS_DP).coerceIn(0f, 1f)
        return (normalized * (shapeCount - 1)).toInt().coerceIn(0, shapeCount - 1)
    }
}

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

    val NavigationTween = tween<Float>(
        durationMillis = 260,
        easing = ColorOsLuminousEasing,
    )

    val FadeTween = tween<Float>(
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
