package dev.keycode.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

/**
 * 渲染保真度档位：由调度器结合当前动效优先级与带滞回保护的帧耗时负载自动推导。
 * - [FULL]：空闲且流畅，开启完整折射（lens）、阴影与细腻弹簧。
 * - [BALANCED]：交互动画或中度负载，保持模糊与清晰层级，适度拉宽流式合帧窗口。
 * - [PERFORMANCE]：高优转场/手势或连续掉帧拥塞，自动跳过昂贵折射与阴影，最大化流式合帧以保帧率。
 */
enum class MotionFidelity {
    FULL,
    BALANCED,
    PERFORMANCE,
}

data class MotionSchedulerSnapshot(
    val priority: MotionPriority,
    val loadLevel: MotionLoadLevel,
    val fidelity: MotionFidelity,
    val activeCriticalLeases: Int,
    val activeInteractiveLeases: Int,
    val autoTrackedAnimationPulses: Long,
    val coalescedEventsCount: Long,
    val ambientSkippedFramesCount: Long,
    val ewmaFrameMs: Float,
    val totalJankFrames: Long,
    val consecutiveJankFrames: Int,
)

fun interface MotionLease : AutoCloseable {
    override fun close()
}

/**
 * 智能帧预算与动效优先级调度器：
 * - 引用计数租约 + 动画脉冲自动绑定，联动 [dev.keycode.app.service.DisplayFrameRateController] 拉高刷新率；
 * - 接收真实 `FrameMetrics` 帧耗时统计 EWMA 与连续掉帧，并带滞回冷静期（Hysteresis）防止档位抖动；
 * - 推导 [MotionFidelity] 供 LiquidGlass / 浮层菜单按帧预算动态降级昂贵渲染 pass；
 * - 通过 [KeyedAdaptiveCoalescer] / [SingleAdaptiveCoalescer] 将高优流式合帧接入数据层，并将低优任务调度到静默 VSync 窗口。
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
    private val coalescedEventCount = AtomicLong(0L)
    private val ambientSkippedFrameCount = AtomicLong(0L)

    @Volatile
    private var ewmaFrameDurationNs: Double = 0.0
    private val jankFrameCount = AtomicLong(0L)
    private val consecutiveJankCount = AtomicInteger(0)
    private val consecutiveHealthyCount = AtomicInteger(0)
    private val _loadLevel = MutableStateFlow(MotionLoadLevel.SMOOTH)
    private val _priority = MutableStateFlow(MotionPriority.IDLE)
    private val _fidelity = MutableStateFlow(MotionFidelity.FULL)

    val priority: StateFlow<MotionPriority> = _priority.asStateFlow()
    val loadLevel: StateFlow<MotionLoadLevel> = _loadLevel.asStateFlow()
    val fidelity: StateFlow<MotionFidelity> = _fidelity.asStateFlow()

    val currentPriority: MotionPriority
        get() = computeLivePriority(nanoClock())

    val currentLoadLevel: MotionLoadLevel
        get() = _loadLevel.value

    val currentFidelity: MotionFidelity
        get() = resolveFidelity(currentPriority, currentLoadLevel)

    val shouldDeferNonEssentialWork: Boolean
        get() = currentPriority == MotionPriority.CRITICAL || currentLoadLevel == MotionLoadLevel.CONGESTED

    @Volatile
    private var boostCallback: (() -> Unit)? = null

    private val idleSliceMutex = Mutex()
    private val expiryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val expiryLock = Any()
    private var expiryJob: Job? = null

    internal fun nowNanos(): Long = nanoClock()

    fun bindBoostCallback(callback: (() -> Unit)?) {
        boostCallback = callback
    }

    fun recordCoalescedEvent(count: Long = 1L) {
        if (count > 0L) coalescedEventCount.addAndGet(count)
    }

    fun recordAmbientFrameSkipped(count: Long = 1L) {
        if (count > 0L) ambientSkippedFrameCount.addAndGet(count)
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
        val isHealthy = !isJank && totalDurationNs <= (targetBudgetNs * HEALTHY_RECOVERY_RATIO).toLong()
        val streak = if (isJank) {
            jankFrameCount.incrementAndGet()
            consecutiveHealthyCount.set(0)
            consecutiveJankCount.incrementAndGet()
        } else {
            consecutiveJankCount.set(0)
            if (isHealthy) {
                consecutiveHealthyCount.incrementAndGet()
            } else {
                consecutiveHealthyCount.set(0)
            }
            0
        }

        val current = _loadLevel.value
        val rawNext = classifyLoadLevel(nextEwma, targetBudgetNs, streak)
        val nextLoad = when {
            // 负载恶化立即升档保护帧率
            rawNext.ordinal > current.ordinal -> {
                consecutiveHealthyCount.set(0)
                rawNext
            }
            // 负载恢复需满足连续健康帧冷静期，逐级回落避免画质/折射反复闪烁
            rawNext.ordinal < current.ordinal -> {
                if (consecutiveHealthyCount.get() >= CONSECUTIVE_HEALTHY_TO_RECOVER) {
                    consecutiveHealthyCount.set(0)
                    when (current) {
                        MotionLoadLevel.CONGESTED -> MotionLoadLevel.BUSY
                        MotionLoadLevel.BUSY -> MotionLoadLevel.SMOOTH
                        MotionLoadLevel.SMOOTH -> MotionLoadLevel.SMOOTH
                    }
                } else {
                    current
                }
            }
            else -> current
        }

        if (current != nextLoad) {
            _loadLevel.value = nextLoad
            recomputeFidelity()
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

    /**
     * 背景氛围粒子等装饰性全屏 Canvas 的建议帧间隔：
     * - [MotionFidelity.FULL]：维持 [baseFps]（默认 60Hz，120Hz 屏上可直降一半背景全屏绘制开销且肉眼无损）；
     * - [MotionFidelity.BALANCED]：降频至一半（30Hz），把渲染预算让给滚动/菜单交互；
     * - [MotionFidelity.PERFORMANCE]：降频至 15Hz，全力保障关键转场与拥塞恢复。
     */
    fun recommendedAmbientFrameIntervalNs(baseFps: Int = DEFAULT_AMBIENT_BASE_FPS): Long {
        val safeBase = baseFps.coerceIn(15, 120)
        val targetFps = when (currentFidelity) {
            MotionFidelity.FULL -> safeBase
            MotionFidelity.BALANCED -> (safeBase / 2).coerceAtLeast(24)
            MotionFidelity.PERFORMANCE -> 15
        }
        return 1_000_000_000L / targetFps.toLong()
    }

    /**
     * 流式 Markdown 后台 AST 重解析的建议防抖延迟（毫秒）：
     * - 非流式（已落库消息）始终 0ms 立即解析；
     * - 流式期间按保真度自适应节流（24ms / 64ms / 120ms），保留前缀块展示的同时避免每 token 全量重算 AST。
     */
    fun recommendedMarkdownParseDelayMs(isStreaming: Boolean): Long {
        if (!isStreaming) return 0L
        return when (currentFidelity) {
            MotionFidelity.FULL -> 24L
            MotionFidelity.BALANCED -> 64L
            MotionFidelity.PERFORMANCE -> 120L
        }
    }

    /** 玻璃模糊半径缩放系数：仅在拥塞/高优转场期间柔化至 0.65× 以减轻大面积像素采样开销。 */
    fun recommendedBlurScale(): Float = when (currentFidelity) {
        MotionFidelity.PERFORMANCE -> 0.65f
        MotionFidelity.BALANCED, MotionFidelity.FULL -> 1.0f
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

    fun telemetrySnapshot(): MotionSchedulerSnapshot {
        val prio = currentPriority
        val load = currentLoadLevel
        return MotionSchedulerSnapshot(
            priority = prio,
            loadLevel = load,
            fidelity = resolveFidelity(prio, load),
            activeCriticalLeases = criticalCount.get(),
            activeInteractiveLeases = interactiveCount.get(),
            autoTrackedAnimationPulses = autoAnimationPulseCount.get(),
            coalescedEventsCount = coalescedEventCount.get(),
            ambientSkippedFramesCount = ambientSkippedFrameCount.get(),
            ewmaFrameMs = (ewmaFrameDurationNs / 1_000_000.0).toFloat(),
            totalJankFrames = jankFrameCount.get(),
            consecutiveJankFrames = consecutiveJankCount.get(),
        )
    }

    internal fun resetForTest() {
        criticalCount.set(0)
        interactiveCount.set(0)
        criticalPulseUntilNanos.set(0L)
        interactivePulseUntilNanos.set(0L)
        lastBoostNanos.set(Long.MIN_VALUE)
        autoAnimationPulseCount.set(0L)
        coalescedEventCount.set(0L)
        ambientSkippedFrameCount.set(0L)
        ewmaFrameDurationNs = 0.0
        jankFrameCount.set(0L)
        consecutiveJankCount.set(0)
        consecutiveHealthyCount.set(0)
        _loadLevel.value = MotionLoadLevel.SMOOTH
        _priority.value = MotionPriority.IDLE
        _fidelity.value = MotionFidelity.FULL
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
        recomputeFidelity(next, _loadLevel.value)
        return next
    }

    private fun recomputeFidelity(
        priority: MotionPriority = _priority.value,
        loadLevel: MotionLoadLevel = _loadLevel.value,
    ) {
        val next = resolveFidelity(priority, loadLevel)
        if (_fidelity.value != next) _fidelity.value = next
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
        internal const val DEFAULT_AMBIENT_BASE_FPS = 60
        internal const val MIN_AUTO_PULSE_NANOS = 16_000_000L
        internal const val MAX_AUTO_PULSE_NANOS = 1_200_000_000L
        internal const val BOOST_THROTTLE_NANOS = 40_000_000L

        private const val FRAME_EWMA_ALPHA = 0.22
        private const val JANK_FRAME_RATIO = 1.35
        private const val HEALTHY_RECOVERY_RATIO = 1.10
        private const val BUSY_EWMA_RATIO = 1.15
        private const val CONGESTED_EWMA_RATIO = 1.65
        private const val CONGESTED_JANK_STREAK = 3
        internal const val CONSECUTIVE_HEALTHY_TO_RECOVER = 6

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

        internal fun resolveFidelity(
            priority: MotionPriority,
            loadLevel: MotionLoadLevel,
        ): MotionFidelity = when {
            priority == MotionPriority.CRITICAL || loadLevel == MotionLoadLevel.CONGESTED ->
                MotionFidelity.PERFORMANCE
            priority == MotionPriority.INTERACTIVE || loadLevel == MotionLoadLevel.BUSY ->
                MotionFidelity.BALANCED
            else -> MotionFidelity.FULL
        }
    }
}

/**
 * 按 key 隔离的自适应前沿+尾沿合帧器（Leading + Trailing Adaptive Coalescer）：
 * - 低频事件（距上次投递已超过当前自适应窗口）立即投递，保证首帧/单次操作 0ms 额外延迟；
 * - 高频突发（如 AI 流式 token 或密集快照）自动按 [KeyCodeMotionScheduler.recommendedPatchCoalesceMs] 合帧；
 * - 若等待期间调度器升级为 CRITICAL / CONGESTED，自动顺延一次至新窗口，为转场与手势让路；
 * - 支持 `immediate = true` 与 [cancel] 严格代次校验，防止过期的缓存帧覆盖终态或提交态。
 */
class KeyedAdaptiveCoalescer<K, V>(
    private val scheduler: KeyCodeMotionScheduler,
    private val scope: CoroutineScope,
    private val baseWindowMs: Long,
    private val onDeliver: (K, V) -> Unit,
) {
    private val lock = Any()
    private val pendingValues = HashMap<K, V>()
    private val scheduledJobs = HashMap<K, Job>()
    private val lastDeliverNanos = HashMap<K, Long>()
    private val generations = HashMap<K, Long>()

    fun submit(
        key: K,
        value: V,
        immediate: Boolean = false,
    ) {
        val now = scheduler.nowNanos()
        val windowMs = scheduler.recommendedPatchCoalesceMs(baseWindowMs)
        var deliverNowGen: Long? = null
        var coalescedDelta = 0L

        synchronized(lock) {
            val prevDeliver = lastDeliverNanos[key]
            val elapsedMs = if (prevDeliver != null) {
                ((now - prevDeliver) / 1_000_000L).coerceAtLeast(0L)
            } else {
                Long.MAX_VALUE
            }
            val hasScheduled = scheduledJobs[key]?.isActive == true

            if (immediate || windowMs <= 0L || (!hasScheduled && elapsedMs >= windowMs)) {
                scheduledJobs.remove(key)?.cancel()
                if (pendingValues.remove(key) != null) {
                    coalescedDelta = 1L
                }
                val gen = (generations[key] ?: 0L) + 1L
                generations[key] = gen
                lastDeliverNanos[key] = now
                deliverNowGen = gen
            } else {
                if (pendingValues.containsKey(key)) {
                    coalescedDelta = 1L
                }
                pendingValues[key] = value
                if (!hasScheduled) {
                    val remainingMs = (windowMs - elapsedMs).coerceIn(1L, windowMs)
                    val gen = (generations[key] ?: 0L) + 1L
                    generations[key] = gen
                    scheduledJobs[key] = scope.launch {
                        delay(remainingMs)
                        // 若等待期间动画优先级升高或帧负载恶化，顺延一次避开关键帧
                        val latestWindowMs = scheduler.recommendedPatchCoalesceMs(baseWindowMs)
                        if (latestWindowMs > windowMs) {
                            delay(latestWindowMs - windowMs)
                        }
                        var toDeliver: V? = null
                        var hasPayload = false
                        synchronized(lock) {
                            if (generations[key] == gen && pendingValues.containsKey(key)) {
                                toDeliver = pendingValues.remove(key)
                                hasPayload = true
                                scheduledJobs.remove(key)
                                lastDeliverNanos[key] = scheduler.nowNanos()
                            } else {
                                if (generations[key] == gen) {
                                    scheduledJobs.remove(key)
                                }
                            }
                        }
                        if (hasPayload) {
                            @Suppress("UNCHECKED_CAST")
                            onDeliver(key, toDeliver as V)
                        }
                    }
                }
            }
        }

        if (coalescedDelta > 0L) {
            scheduler.recordCoalescedEvent(coalescedDelta)
        }
        val genToDeliver = deliverNowGen
        if (genToDeliver != null) {
            scope.launch {
                val stillCurrent = synchronized(lock) { generations[key] == genToDeliver }
                if (stillCurrent) {
                    onDeliver(key, value)
                }
            }
        }
    }

    fun cancel(key: K) {
        synchronized(lock) {
            generations[key] = (generations[key] ?: 0L) + 1L
            scheduledJobs.remove(key)?.cancel()
            pendingValues.remove(key)
            lastDeliverNanos.remove(key)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            scheduledJobs.values.forEach { it.cancel() }
            scheduledJobs.clear()
            pendingValues.clear()
            lastDeliverNanos.clear()
            for (k in generations.keys.toList()) {
                generations[k] = (generations[k] ?: 0L) + 1L
            }
        }
    }
}

/** 单通道自适应合帧器（适合会话列表快照等全局单一流）。 */
class SingleAdaptiveCoalescer<T>(
    scheduler: KeyCodeMotionScheduler,
    scope: CoroutineScope,
    baseWindowMs: Long,
    onDeliver: (T) -> Unit,
) {
    private val delegate = KeyedAdaptiveCoalescer<Unit, T>(
        scheduler = scheduler,
        scope = scope,
        baseWindowMs = baseWindowMs,
        onDeliver = { _, value -> onDeliver(value) },
    )

    fun submit(value: T, immediate: Boolean = false) = delegate.submit(Unit, value, immediate)
    fun cancel() = delegate.cancel(Unit)
}

/**
 * 生命周期安全的动效优先级租约：在 [active] 为 true 时向调度器申请 [level] 租约，
 * 并在退出组合或 [active] 变 false 时自动释放，避免遗漏关闭导致刷新率锁死。
 */
@Composable
fun rememberMotionLease(
    active: Boolean,
    level: MotionPriority = MotionPriority.INTERACTIVE,
) {
    val scheduler = LocalMotionScheduler.current
    DisposableEffect(scheduler, active, level) {
        val lease = if (active) scheduler.beginMotion(level) else null
        onDispose { lease?.close() }
    }
}

private suspend fun measureNextComposeFrameDeltaNs(): Long {
    val first = withFrameNanos { it }
    val second = withFrameNanos { it }
    return (second - first).coerceAtLeast(0L)
}

val LocalMotionScheduler = staticCompositionLocalOf { KeyCodeMotionScheduler.Global }
