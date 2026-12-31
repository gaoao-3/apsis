package dev.keycode.app.ui.theme

import kotlin.math.abs
import kotlin.math.sign

/**
 * 纯物理手势动力学辅助函数（零 Android 依赖，便于单元测试）：
 * - 橡皮筋阻尼回拉（C1 连续渐近限位，接近边界时阻尼平滑递增）
 * - 速度继承的松手判定（短距快甩直达 + 惯性落点预测 + 反向甩回取消）
 * - 侧边停靠条惯性落点投影
 */
object MotionPhysics {
    /**
     * 经典 iOS / ColorOS 渐近橡皮筋公式：`|d| * c * limit / (|d| * c + limit)`。
     * - 当 `rawOffsetPx == 0f` 时返回 `0f`，且在原点处一阶导数等于 `coefficient`，手感平滑无折角；
     * - 绝对值严格单调递增且始终受限于 `limitPx`。
     */
    fun rubberBandOffset(
        rawOffsetPx: Float,
        limitPx: Float,
        coefficient: Float = 0.55f,
    ): Float {
        if (!rawOffsetPx.isFinite() || !limitPx.isFinite() || !coefficient.isFinite()) return 0f
        if (rawOffsetPx == 0f || limitPx <= 0f || coefficient <= 0f) return 0f
        val d = abs(rawOffsetPx)
        val scaled = d * coefficient
        val damped = (scaled * limitPx) / (scaled + limitPx)
        return damped * sign(rawOffsetPx)
    }

    /**
     * 带速度继承与反向甩回取消的滑动触发/关闭判定（正向为触发/关闭方向）。
     *
     * 判定优先级：
     * 1. **反向甩回取消**：即使已经拖过距离阈值，只要松手时以显著反方向速度回甩，即取消触发并带初速弹回；
     * 2. **快甩捷径**：轻拉超过 [minOffsetForFlingPx] 且正向速度达到 [velocityThresholdPxPerSec]，直接触发；
     * 3. **惯性落点预测**：正向慢甩结合 [projectionSeconds] 惯性滑行后越过 [distanceThresholdPx]，顺势触发；
     * 4. **稳态距离阈值**：位移本身达到 [distanceThresholdPx] 即触发。
     */
    fun shouldDismissWithVelocity(
        offsetPx: Float,
        velocityPxPerSec: Float,
        distanceThresholdPx: Float,
        velocityThresholdPxPerSec: Float = 860f,
        minOffsetForFlingPx: Float = 16f,
        projectionSeconds: Float = 0.12f,
    ): Boolean {
        if (!offsetPx.isFinite() || !velocityPxPerSec.isFinite() || !distanceThresholdPx.isFinite()) return false
        if (distanceThresholdPx <= 0f) return false
        val safeVelocityThreshold = velocityThresholdPxPerSec.coerceAtLeast(1f)
        // 1) 强反向回甩直接取消，赋予用户中途反悔的绝对掌控感
        if (velocityPxPerSec <= -safeVelocityThreshold * 0.60f) {
            return false
        }
        // 2) 短距离快甩直达
        if (offsetPx >= minOffsetForFlingPx && velocityPxPerSec >= safeVelocityThreshold) {
            return true
        }
        // 3) 惯性滑行落点越过阈值
        if (offsetPx > 0f && velocityPxPerSec > 0f) {
            val projected = offsetPx + velocityPxPerSec * projectionSeconds.coerceAtLeast(0f)
            if (projected >= distanceThresholdPx) return true
        }
        // 4) 纯位移越过阈值
        return offsetPx >= distanceThresholdPx
    }

    /**
     * 侧边停靠耳标松手后的竖向惯性落点投影，并安全限位到 `[minBias, maxBias]`。
     */
    fun projectFlingBias(
        currentBias: Float,
        velocityBiasPerSec: Float,
        minBias: Float,
        maxBias: Float,
        projectionSeconds: Float = 0.14f,
    ): Float {
        val low = minOf(minBias, maxBias)
        val high = maxOf(minBias, maxBias)
        if (!currentBias.isFinite()) return low
        val safeVel = if (velocityBiasPerSec.isFinite()) velocityBiasPerSec else 0f
        val projected = currentBias + safeVel * projectionSeconds.coerceAtLeast(0f)
        return projected.coerceIn(low, high)
    }

    /**
     * 对异常单帧指针抖动导致的极大瞬时速度做物理限幅，避免弹簧数值过冲。
     */
    fun clampInitialVelocity(
        velocityPxPerSec: Float,
        maxAbsVelocity: Float = 6_000f,
    ): Float {
        if (!velocityPxPerSec.isFinite()) return 0f
        val cap = abs(maxAbsVelocity)
        return velocityPxPerSec.coerceIn(-cap, cap)
    }

    /**
     * 主页 <-> 会话 120Hz 预测性返回（Predictive Back）纯 GPU 图层变换参数。
     * - 拖拽阶段（`commitProgress == 0f`）：前景会话随手指边缘方向剥离、轻缩并浮现圆角，背景主页从景深浮现；
     * - 松手提交阶段（`commitProgress: 0f -> 1f`）：从松手瞬间精确状态连续承接位移、缩放、圆角与淡出，零 1 帧跳变。
     */
    data class PredictiveBackLayerSpec(
        val chatScale: Float,
        val chatTranslationX: Float,
        val chatTranslationY: Float,
        val chatAlpha: Float,
        val chatCornerDp: Int,
        val homeScale: Float,
        val homeTranslationX: Float,
        val homeAlpha: Float,
        val homeScrimAlpha: Float,
    )

    fun resolvePredictiveBackLayerSpec(
        backProgress: Float,
        commitProgress: Float,
        isRightEdge: Boolean,
        touchDeltaYPx: Float,
        viewportWidthPx: Float,
        maxVerticalDriftPx: Float,
        originYFraction: Float = 0.5f,
    ): PredictiveBackLayerSpec {
        val p = if (backProgress.isFinite()) backProgress.coerceIn(0f, 1f) else 0f
        val c = if (commitProgress.isFinite()) commitProgress.coerceIn(0f, 1f) else 0f
        val safeWidth = if (viewportWidthPx.isFinite()) viewportWidthPx.coerceAtLeast(1f) else 1f
        val safeMaxDrift = if (maxVerticalDriftPx.isFinite()) maxVerticalDriftPx.coerceAtLeast(0f) else 0f
        val safeOriginY = if (originYFraction.isFinite()) originYFraction.coerceIn(0.14f, 0.86f) else 0.5f
        val edgeSign = if (isRightEdge) -1f else 1f
        // 前段灵敏、后段渐阻的跟手曲线，与 ColorOS 17 / Android 16 预测返回阻尼一致
        val eased = p * 0.52f + (1f - (1f - p) * (1f - p)) * 0.48f

        val baseChatScale = 1f - 0.115f * eased
        val baseChatTx = edgeSign * safeWidth * 0.095f * eased
        val baseChatTy = rubberBandOffset(
            rawOffsetPx = touchDeltaYPx,
            limitPx = safeMaxDrift,
            coefficient = 0.24f,
        )
        val baseCornerDp = (28f * (eased * 1.45f).coerceIn(0f, 1f))
        val baseHomeScale = 0.945f + 0.055f * eased
        val baseHomeTx = -edgeSign * safeWidth * 0.045f * (1f - eased)
        val baseHomeAlpha = (0.58f + 0.42f * eased).coerceIn(0f, 1f)
        val baseScrimAlpha = (0.24f * (1f - eased)).coerceIn(0f, 0.24f)

        if (c <= 0.0001f) {
            return PredictiveBackLayerSpec(
                chatScale = baseChatScale,
                chatTranslationX = baseChatTx,
                chatTranslationY = baseChatTy,
                chatAlpha = 1f,
                chatCornerDp = baseCornerDp.toInt().coerceIn(0, 28),
                homeScale = baseHomeScale,
                homeTranslationX = baseHomeTx,
                homeAlpha = baseHomeAlpha,
                homeScrimAlpha = baseScrimAlpha,
            )
        }

        val targetCommitScale = (baseChatScale - 0.075f).coerceAtLeast(0.80f)
        val chatScale = baseChatScale + (targetCommitScale - baseChatScale) * c
        val chatTx = baseChatTx + edgeSign * safeWidth * 0.11f * c
        val originPullY = (safeOriginY - 0.5f) * safeMaxDrift * 1.6f
        val chatTy = baseChatTy + (originPullY - baseChatTy) * c
        val chatAlpha = (1f - c / 0.78f).coerceIn(0f, 1f)
        val cornerDp = (baseCornerDp + (28f - baseCornerDp) * c).toInt().coerceIn(0, 28)

        val homeScale = baseHomeScale + (1f - baseHomeScale) * c
        val homeTx = baseHomeTx * (1f - c)
        val homeAlpha = (baseHomeAlpha + (1f - baseHomeAlpha) * c).coerceIn(0f, 1f)
        val scrimAlpha = (baseScrimAlpha * (1f - c)).coerceIn(0f, 0.24f)

        return PredictiveBackLayerSpec(
            chatScale = chatScale,
            chatTranslationX = chatTx,
            chatTranslationY = chatTy,
            chatAlpha = chatAlpha,
            chatCornerDp = cornerDp,
            homeScale = homeScale,
            homeTranslationX = homeTx,
            homeAlpha = homeAlpha,
            homeScrimAlpha = scrimAlpha,
        )
    }

    /**
     * 主页卡片点击进入会话 / 常规返回折叠的原点空间转场参数（纯 GPU 图层，零重排零重组）。
     */
    data class ShellOriginLayerSpec(
        val chatScale: Float,
        val chatTranslationX: Float,
        val chatTranslationY: Float,
        val chatAlpha: Float,
        val chatCornerDp: Int,
        val homeScale: Float,
        val homeTranslationX: Float,
        val homeAlpha: Float,
        val homeScrimAlpha: Float,
    )

    fun resolveShellOriginLayerSpec(
        chatProgress: Float,
        hasCardOrigin: Boolean,
        originYFraction: Float,
        viewportWidthPx: Float,
        maxOriginShiftYPx: Float,
        useSharedShellBackdrop: Boolean,
    ): ShellOriginLayerSpec {
        val p = if (chatProgress.isFinite()) chatProgress.coerceIn(0f, 1f) else 0f
        val inv = 1f - p
        val safeWidth = if (viewportWidthPx.isFinite()) viewportWidthPx.coerceAtLeast(1f) else 1f
        val clampedOriginY = if (originYFraction.isFinite()) originYFraction.coerceIn(0.14f, 0.86f) else 0.5f
        val safeMaxShiftY = if (maxOriginShiftYPx.isFinite()) maxOriginShiftYPx.coerceAtLeast(0f) else 0f

        if (hasCardOrigin) {
            val chatScale = 0.90f + 0.10f * p
            val chatTx = safeWidth * 0.08f * inv
            val chatTy = (clampedOriginY - 0.5f) * safeMaxShiftY * inv
            val chatAlpha = (p * 1.45f).coerceIn(0f, 1f)
            val cornerDp = if (p in 0.005f..0.992f) (24f * inv).toInt().coerceIn(0, 28) else 0
            val homeScale = 1f - 0.045f * p
            val homeTx = -safeWidth * (if (useSharedShellBackdrop) 0.06f else 0.045f) * p
            val homeAlpha = (1f - p * 1.15f).coerceIn(0f, 1f)
            val scrimAlpha = (0.16f * p * inv * 4f).coerceIn(0f, 0.18f)
            return ShellOriginLayerSpec(
                chatScale = chatScale,
                chatTranslationX = chatTx,
                chatTranslationY = chatTy,
                chatAlpha = chatAlpha,
                chatCornerDp = cornerDp,
                homeScale = homeScale,
                homeTranslationX = homeTx,
                homeAlpha = homeAlpha,
                homeScrimAlpha = scrimAlpha,
            )
        }

        val chatSlideFactor = if (useSharedShellBackdrop) 0.22f else 0.16f
        val homeSlideFactor = if (useSharedShellBackdrop) 0.13f else 0.06f
        return ShellOriginLayerSpec(
            chatScale = if (useSharedShellBackdrop) 0.965f + 0.035f * p else 0.955f + 0.045f * p,
            chatTranslationX = safeWidth * chatSlideFactor * inv,
            chatTranslationY = 0f,
            chatAlpha = (p * 1.35f).coerceIn(0f, 1f),
            chatCornerDp = 0,
            homeScale = if (useSharedShellBackdrop) 1f - 0.03f * p else 1f - 0.065f * p,
            homeTranslationX = -safeWidth * homeSlideFactor * p,
            homeAlpha = (1f - p * 1.15f).coerceIn(0f, 1f),
            homeScrimAlpha = 0f,
        )
    }

    /**
     * 侧边抽屉展开/拖拽期间主舞台（主页/会话）的纯 GPU 景深视差参数：
     * 抽屉滑出时主内容轻推右移、微缩沉入景深并浮现圆角，稳态闭合时零缩放零裁剪。
     */
    data class DrawerParallaxSpec(
        val scale: Float,
        val translationX: Float,
        val cornerDp: Int,
    )

    fun resolveDrawerParallaxSpec(
        openFraction: Float,
        viewportWidthPx: Float,
    ): DrawerParallaxSpec {
        val f = if (openFraction.isFinite()) openFraction.coerceIn(0f, 1f) else 0f
        if (f <= 0.001f) {
            return DrawerParallaxSpec(scale = 1f, translationX = 0f, cornerDp = 0)
        }
        val safeWidth = if (viewportWidthPx.isFinite()) viewportWidthPx.coerceAtLeast(1f) else 1f
        val eased = f * 0.65f + (1f - (1f - f) * (1f - f)) * 0.35f
        return DrawerParallaxSpec(
            scale = 1f - 0.038f * eased,
            translationX = safeWidth * 0.048f * eased,
            cornerDp = (22f * eased).toInt().coerceIn(0, 28),
        )
    }
}
