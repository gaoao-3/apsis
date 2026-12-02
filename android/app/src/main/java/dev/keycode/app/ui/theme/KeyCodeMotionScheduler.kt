package dev.keycode.app.ui.theme

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class MotionPriority {
    IDLE,
    INTERACTIVE,
    CRITICAL,
}

enum class MotionLoadLevel {
    SMOOTH,
    BUSY,
    CONGESTED,
}

data class MotionSchedulerSnapshot(
    val priority: MotionPriority,
    val loadLevel: MotionLoadLevel,
    val activeCriticalLeases: Int,
    val activeInteractiveLeases: Int,
    val autoTrackedAnimationPulses: Long,
    val ewmaFrameMs: Float,
    val totalJankFrames: Long,
    val consecutiveJankFrames: Int,
)

fun interface MotionLease : AutoCloseable {
    override fun close()
}

/**
 * 智能帧预算与动效优先级调度器（参考 KettuMotionScheduler）：
 * - 引用计数租约 + 动画脉冲自动绑定，联动 [dev.keycode.app.service.DisplayFrameRateController] 拉高刷新率；
 * - 接收真实 `FrameMetrics` 帧耗时统计 EWMA 与连续掉帧，实时判定负载等级；
 * - 为流式更新提供自适应合帧窗口，并将 WebView 预热等低优任务调度到静默 VSync 窗口执行。
 */
@Stable
class KeyCodeMotionScheduler(
    private val quietWindowMs: Long = DEFAULT_QUIET_WINDOW_MS,
    private val slotGapMs: Long = DEFAULT_SLOT_GAP_MS,
    private val healthyFrameThresholdNs: Long = DEFAULT_HEALTHY_FRAME_THRESHOLD_NS,
    private val maxFrameWaitAttempts: Int = DEFAULT_MAX_FRAME_WAIT_ATTEMPTS,
    private val framePacingProbe: suspend () -> Long = ::measureNextComposeFrameDeltaNs,
    private val nanoClock: () -> Long = System::nanoTime,
) {
    private val criticalCount = AtomicInteger(0)
    private val interactiveCount = AtomicInteger(0)
    private val criticalPulseUntilNanos = AtomicLong(0L)
    private val interactivePulseUntilNanos = AtomicLong(0L)
    private val lastBoostNanos = AtomicLong(Long.MIN_VALUE)
    private val autoAnimationPulseCount = AtomicLong(0L)

    @Volatile
    private var ewmaFrameDurationNs: Double = 0.0
    private val jankFrameCount = AtomicLong(0L)
    private val consecutiveJankCount = AtomicInteger(0)
    private val _loadLevel = MutableStateFlow(MotionLoadLevel.SMOOTH)
    private val _priority = MutableStateFlow(MotionPriority.IDLE)

    val priority: StateFlow<MotionPriority> = _priority.asStateFlow()
    val loadLevel: StateFlow<MotionLoadLevel> = _loadLevel.asStateFlow()

    val currentPriority: MotionPriority
        get() = computeLivePriority(nanoClock())

    val currentLoadLevel: MotionLoadLevel
        get() = _loadLevel.value

    val shouldDeferNonEssentialWork: Boolean
        get() = currentPriority == MotionPriority.CRITICAL || currentLoadLevel == MotionLoadLevel.CONGESTED

    @Volatile
    private var boostCallback: (() -> Unit)? = null

    private val idleSliceMutex = Mutex()
    private val expiryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val expiryLock = Any()
    private var expiryJob: Job? = null

    fun bindBoostCallback(callback: (() -> Unit)?) {
        boostCallback = callback
    }

    fun beginMotion(level: MotionPriority): MotionLease {
        if (level == MotionPriority.IDLE) return MotionLease {}
        when (level) {
            MotionPriority.CRITICAL -> criticalCount.incrementAndGet()
            MotionPriority.INTERACTIVE -> interactiveCount.incrementAndGet()
            MotionPriority.IDLE -> Unit
        }
        recomputePriority()
        notifyBoostThrottled(force = true)

        val released = AtomicBoolean(false)
        return MotionLease {
            if (!released.compareAndSet(false, true)) return@MotionLease
            when (level) {
                MotionPriority.CRITICAL -> criticalCount.updateAndGet { (it - 1).coerceAtLeast(0) }
                MotionPriority.INTERACTIVE -> interactiveCount.updateAndGet { (it - 1).coerceAtLeast(0) }
                MotionPriority.IDLE -> Unit
            }
            recomputePriority()
        }
    }

    fun pulseAutoAnimation(
        level: MotionPriority,
        durationNanos: Long,
    ) {
        if (level == MotionPriority.IDLE) return
        val clampedDurationNs = durationNanos.coerceIn(MIN_AUTO_PULSE_NANOS, MAX_AUTO_PULSE_NANOS)
        val now = nanoClock()
        val deadline = now + clampedDurationNs
        when (level) {
            MotionPriority.CRITICAL -> criticalPulseUntilNanos.accumulateAndGet(deadline, ::maxOf)
            MotionPriority.INTERACTIVE -> interactivePulseUntilNanos.accumulateAndGet(deadline, ::maxOf)
            MotionPriority.IDLE -> return
        }
        autoAnimationPulseCount.incrementAndGet()
        recomputePriority(now)
        notifyBoostThrottled(force = false, nowNanos = now)
        scheduleAutoPulseExpiry(deadline, now)
    }

    fun recordFrameDurationNs(
        totalDurationNs: Long,
        targetBudgetNs: Long = DEFAULT_FRAME_BUDGET_120HZ_NS,
    ) {
        if (totalDurationNs <= 0L || targetBudgetNs <= 0L) return
        val prevEwma = ewmaFrameDurationNs
        val nextEwma = if (prevEwma <= 0.0) {
            totalDurationNs.toDouble()
        } else {
            prevEwma * (1.0 - FRAME_EWMA_ALPHA) + totalDurationNs * FRAME_EWMA_ALPHA
        }
        ewmaFrameDurationNs = nextEwma

        val isJank = totalDurationNs > (targetBudgetNs * JANK_FRAME_RATIO).toLong()
        val streak = if (isJank) {
            jankFrameCount.incrementAndGet()
            consecutiveJankCount.incrementAndGet()
        } else {
            consecutiveJankCount.set(0)
            0
        }

        val nextLoad = classifyLoadLevel(nextEwma, targetBudgetNs, streak)
        if (_loadLevel.value != nextLoad) {
            _loadLevel.value = nextLoad
        }
    }

    fun recommendedPatchCoalesceMs(baseMs: Long): Long {
        if (baseMs <= 0L) return baseMs
        return when (currentPriority) {
            MotionPriority.IDLE -> when (currentLoadLevel) {
                MotionLoadLevel.SMOOTH -> baseMs
                MotionLoadLevel.BUSY -> maxOf(baseMs * 2L, 32L)
                MotionLoadLevel.CONGESTED -> maxOf(baseMs * 4L, 64L)
            }
            MotionPriority.INTERACTIVE -> when (currentLoadLevel) {
                MotionLoadLevel.CONGESTED -> maxOf(baseMs * 5L, 80L)
                else -> maxOf(baseMs * 3L, 48L)
            }
            MotionPriority.CRITICAL -> when (currentLoadLevel) {
                MotionLoadLevel.CONGESTED -> maxOf(baseMs * 8L, 128L)
                else -> maxOf(baseMs * 6L, 96L)
            }
        }
    }

    suspend fun awaitIdle() {
        while (true) {
            val now = nanoClock()
            if (computeLivePriority(now) == MotionPriority.IDLE) {
                recomputePriority(now)
                return
            }
            val remainingMs = remainingPulseMs(now)
            if (remainingMs > 0L && criticalCount.get() == 0 && interactiveCount.get() == 0) {
                delay(remainingMs)
            } else {
                priority.first { computeLivePriority() == MotionPriority.IDLE }
            }
        }
    }

    suspend fun runInIdleSlice(
        initialDelayMs: Long = 0L,
        work: suspend () -> Unit,
    ) {
        if (initialDelayMs > 0L) delay(initialDelayMs)
        idleSliceMutex.withLock {
            awaitQuietHealthyWindow()
            work()
            if (slotGapMs > 0L) delay(slotGapMs)
        }
    }

    fun telemetrySnapshot(): MotionSchedulerSnapshot = MotionSchedulerSnapshot(
        priority = currentPriority,
        loadLevel = currentLoadLevel,
        activeCriticalLeases = criticalCount.get(),
        activeInteractiveLeases = interactiveCount.get(),
        autoTrackedAnimationPulses = autoAnimationPulseCount.get(),
        ewmaFrameMs = (ewmaFrameDurationNs / 1_000_000.0).toFloat(),
        totalJankFrames = jankFrameCount.get(),
        consecutiveJankFrames = consecutiveJankCount.get(),
    )

    internal fun resetForTest() {
        criticalCount.set(0)
        interactiveCount.set(0)
        criticalPulseUntilNanos.set(0L)
        interactivePulseUntilNanos.set(0L)
        lastBoostNanos.set(Long.MIN_VALUE)
        autoAnimationPulseCount.set(0L)
        ewmaFrameDurationNs = 0.0
        jankFrameCount.set(0L)
        consecutiveJankCount.set(0)
        _loadLevel.value = MotionLoadLevel.SMOOTH
        _priority.value = MotionPriority.IDLE
        boostCallback = null
        synchronized(expiryLock) {
            expiryJob?.cancel()
            expiryJob = null
        }
    }

    private suspend fun awaitQuietHealthyWindow() {
        while (true) {
            awaitIdle()
            val quietMs = when (currentLoadLevel) {
                MotionLoadLevel.SMOOTH -> quietWindowMs
                MotionLoadLevel.BUSY -> quietWindowMs * 2L
                MotionLoadLevel.CONGESTED -> quietWindowMs * 3L
            }
            if (quietMs > 0L) delay(quietMs)
            if (currentPriority != MotionPriority.IDLE) continue

            var attempts = 0
            var healthy = false
            while (attempts < maxFrameWaitAttempts) {
                if (currentPriority != MotionPriority.IDLE) break
                val deltaNs = try {
                    framePacingProbe()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    0L
                }
                if (deltaNs <= healthyFrameThresholdNs) {
                    healthy = true
                    break
                }
                attempts++
            }
            if (healthy && currentPriority == MotionPriority.IDLE) return
        }
    }

    private fun computeLivePriority(nowNanos: Long = nanoClock()): MotionPriority = when {
        criticalCount.get() > 0 || nowNanos < criticalPulseUntilNanos.get() -> MotionPriority.CRITICAL
        interactiveCount.get() > 0 || nowNanos < interactivePulseUntilNanos.get() -> MotionPriority.INTERACTIVE
        else -> MotionPriority.IDLE
    }

    private fun remainingPulseMs(nowNanos: Long): Long {
        val diffNs = maxOf(criticalPulseUntilNanos.get(), interactivePulseUntilNanos.get()) - nowNanos
        return if (diffNs > 0L) (diffNs / 1_000_000L).coerceAtLeast(1L) else 0L
    }

    private fun recomputePriority(nowNanos: Long = nanoClock()): MotionPriority {
        val next = computeLivePriority(nowNanos)
        if (_priority.value != next) _priority.value = next
        return next
    }

    private fun notifyBoostThrottled(force: Boolean, nowNanos: Long = nanoClock()) {
        val cb = boostCallback ?: return
        if (force) {
            lastBoostNanos.set(nowNanos)
            cb()
            return
        }
        val prev = lastBoostNanos.get()
        if ((prev == Long.MIN_VALUE || nowNanos - prev >= BOOST_THROTTLE_NANOS) &&
            lastBoostNanos.compareAndSet(prev, nowNanos)
        ) {
            cb()
        }
    }

    private fun scheduleAutoPulseExpiry(deadlineNanos: Long, nowNanos: Long) {
        val waitMs = ((deadlineNanos - nowNanos) / 1_000_000L).coerceAtLeast(1L) + 4L
        synchronized(expiryLock) {
            if (expiryJob?.isActive == true) return
            expiryJob = expiryScope.launch {
                var nextWaitMs = waitMs
                while (nextWaitMs > 0L) {
                    delay(nextWaitMs)
                    val now = nanoClock()
                    val next = recomputePriority(now)
                    if (next == MotionPriority.IDLE) break
                    val remaining = remainingPulseMs(now)
                    if (remaining <= 0L) break
                    nextWaitMs = remaining + 4L
                }
            }
        }
    }

    companion object {
        val Global: KeyCodeMotionScheduler = KeyCodeMotionScheduler()

        internal const val DEFAULT_QUIET_WINDOW_MS = 180L
        internal const val DEFAULT_SLOT_GAP_MS = 220L
        internal const val DEFAULT_HEALTHY_FRAME_THRESHOLD_NS = 14_000_000L
        internal const val DEFAULT_MAX_FRAME_WAIT_ATTEMPTS = 4
        internal const val DEFAULT_FRAME_BUDGET_120HZ_NS = 8_333_333L
        internal const val MIN_AUTO_PULSE_NANOS = 16_000_000L
        internal const val MAX_AUTO_PULSE_NANOS = 1_200_000_000L
        internal const val BOOST_THROTTLE_NANOS = 40_000_000L

        private const val FRAME_EWMA_ALPHA = 0.22
        private const val JANK_FRAME_RATIO = 1.35
        private const val BUSY_EWMA_RATIO = 1.15
        private const val CONGESTED_EWMA_RATIO = 1.65
        private const val CONGESTED_JANK_STREAK = 3

        internal fun classifyLoadLevel(
            ewmaDurationNs: Double,
            targetBudgetNs: Long,
            consecutiveJank: Int,
        ): MotionLoadLevel {
            if (targetBudgetNs <= 0L) return MotionLoadLevel.SMOOTH
            val ratio = ewmaDurationNs / targetBudgetNs.toDouble()
            return when {
                consecutiveJank >= CONGESTED_JANK_STREAK || ratio >= CONGESTED_EWMA_RATIO ->
                    MotionLoadLevel.CONGESTED
                consecutiveJank >= 1 || ratio >= BUSY_EWMA_RATIO ->
                    MotionLoadLevel.BUSY
                else -> MotionLoadLevel.SMOOTH
            }
        }
    }
}

private suspend fun measureNextComposeFrameDeltaNs(): Long {
    val first = withFrameNanos { it }
    val second = withFrameNanos { it }
    return (second - first).coerceAtLeast(0L)
}

val LocalMotionScheduler = staticCompositionLocalOf { KeyCodeMotionScheduler.Global }
