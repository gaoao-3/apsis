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
        val projected = currentBias + velocityBiasPerSec * projectionSeconds.coerceAtLeast(0f)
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
}
