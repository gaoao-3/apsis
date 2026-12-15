package dev.keycode.app.ui.theme

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 进程内分级工作泳道：按任务紧迫度映射到独立 OS 线程优先级与并发配额，
 * 与 [KeyCodeMotionScheduler] 实时联动，防止后台重计算抢占 UI/RenderThread 大核。
 */
enum class KeyCodeWorkLane {
    /** 当前流式正文 Markdown、首屏交互即时计算（nice=0，中大核响应，低延迟）。 */
    INTERACTIVE_COMPUTE,

    /** 历史消息 Markdown、Git Diff、SVG 光栅化、图片压缩（nice=+10 归入小核集群，动效期自动限流/让帧）。 */
    BACKGROUND_COMPUTE,

    /** 后台元数据同步、用量/配额轮询、心跳等低优 IO（nice=+19，并发上限 2，拥塞/转场期自动退让）。 */
    BACKGROUND_IO,
}

data class ThreadLaneTopology(
    val availableProcessors: Int,
    val interactiveComputeThreads: Int,
    val backgroundComputeThreads: Int,
    val backgroundIoThreads: Int,
)

data class ThreadSchedulerSnapshot(
    val topology: ThreadLaneTopology,
    val interactiveTasksRun: Long,
    val backgroundComputeTasksRun: Long,
    val backgroundIoTasksRun: Long,
    val deferredBackgroundTasks: Long,
)

internal fun resolveThreadLaneTopology(availableProcessors: Int): ThreadLaneTopology {
    val safeCores = availableProcessors.coerceAtLeast(2)
    val interactive = (safeCores / 2).coerceIn(2, 4)
    val backgroundCompute = (safeCores / 3).coerceIn(1, 3)
    return ThreadLaneTopology(
        availableProcessors = safeCores,
        interactiveComputeThreads = interactive,
        backgroundComputeThreads = backgroundCompute,
        backgroundIoThreads = 2,
    )
}

private class PriorityThreadFactory(
    private val prefix: String,
    private val androidThreadPriority: Int,
) : ThreadFactory {
    private val seq = AtomicInteger(0)

    override fun newThread(r: Runnable): Thread {
        val name = "$prefix-${seq.incrementAndGet()}"
        return Thread({
            // JVM 单元测试环境下 android.os.Process 为 stub，捕获异常保持纯单测兼容
            runCatching { Process.setThreadPriority(androidThreadPriority) }
            r.run()
        }, name).apply {
            isDaemon = true
            priority = when {
                androidThreadPriority >= Process.THREAD_PRIORITY_LOWEST -> Thread.MIN_PRIORITY
                androidThreadPriority >= Process.THREAD_PRIORITY_BACKGROUND -> (Thread.NORM_PRIORITY - 2).coerceAtLeast(Thread.MIN_PRIORITY)
                else -> Thread.NORM_PRIORITY
            }
        }
    }
}

/**
 * 分级 OS 线程泳道与动效联动并发门控调度器：
 * - [INTERACTIVE_COMPUTE]：`THREAD_PRIORITY_DEFAULT`，保障流式 Markdown 等首屏计算低延迟；
 * - [BACKGROUND_COMPUTE]：`THREAD_PRIORITY_BACKGROUND`（Linux nice=+10，Android EAS 自动调度到小核集群），
 *   并在 `CRITICAL` 动效期间调用 `motionScheduler.awaitIdle()` 让帧、在 `BALANCED`/`PERFORMANCE` 下自动收紧至单并发；
 * - [BACKGROUND_IO]：`THREAD_PRIORITY_LOWEST`（nice=+19），限流 2 并发，避免轮询/元数据刷新抢占主线程与网络带宽。
 */
class KeyCodeThreadScheduler(
    private val motionScheduler: KeyCodeMotionScheduler = KeyCodeMotionScheduler.Global,
    availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
) {
    val topology: ThreadLaneTopology = resolveThreadLaneTopology(availableProcessors)

    private val interactiveExecutor = Executors.newFixedThreadPool(
        topology.interactiveComputeThreads,
        PriorityThreadFactory("kc-hi-cpu", Process.THREAD_PRIORITY_DEFAULT),
    )
    private val backgroundComputeExecutor = Executors.newFixedThreadPool(
        topology.backgroundComputeThreads,
        PriorityThreadFactory("kc-bg-cpu", Process.THREAD_PRIORITY_BACKGROUND),
    )
    private val backgroundIoExecutor = Executors.newFixedThreadPool(
        topology.backgroundIoThreads,
        PriorityThreadFactory("kc-bg-io", Process.THREAD_PRIORITY_LOWEST),
    )

    val interactiveComputeDispatcher: CoroutineDispatcher = interactiveExecutor.asCoroutineDispatcher()
    val backgroundComputeDispatcher: CoroutineDispatcher = backgroundComputeExecutor.asCoroutineDispatcher()
    val backgroundIoDispatcher: CoroutineDispatcher = backgroundIoExecutor.asCoroutineDispatcher()

    private val backgroundComputeFullGate = Semaphore(topology.backgroundComputeThreads)
    private val backgroundComputeThrottledGate = Semaphore(1)
    private val backgroundIoGate = Semaphore(topology.backgroundIoThreads)

    private val interactiveCount = AtomicLong(0L)
    private val backgroundComputeCount = AtomicLong(0L)
    private val backgroundIoCount = AtomicLong(0L)
    private val deferredCount = AtomicLong(0L)

    fun dispatcherFor(lane: KeyCodeWorkLane): CoroutineDispatcher = when (lane) {
        KeyCodeWorkLane.INTERACTIVE_COMPUTE -> interactiveComputeDispatcher
        KeyCodeWorkLane.BACKGROUND_COMPUTE -> backgroundComputeDispatcher
        KeyCodeWorkLane.BACKGROUND_IO -> backgroundIoDispatcher
    }

    /**
     * 在指定泳道内执行挂起任务，并自动遵守帧调度器的让帧与动态并发收紧策略。
     */
    suspend fun <T> withLane(
        lane: KeyCodeWorkLane,
        block: suspend () -> T,
    ): T = when (lane) {
        KeyCodeWorkLane.INTERACTIVE_COMPUTE -> {
            interactiveCount.incrementAndGet()
            withContext(interactiveComputeDispatcher) { block() }
        }

        KeyCodeWorkLane.BACKGROUND_COMPUTE -> {
            if (motionScheduler.currentPriority == MotionPriority.CRITICAL) {
                deferredCount.incrementAndGet()
                motionScheduler.awaitIdle()
            }
            val shouldThrottle = motionScheduler.currentFidelity != MotionFidelity.FULL
            backgroundComputeCount.incrementAndGet()
            if (shouldThrottle) {
                backgroundComputeThrottledGate.withPermit {
                    withContext(backgroundComputeDispatcher) { block() }
                }
            } else {
                backgroundComputeFullGate.withPermit {
                    withContext(backgroundComputeDispatcher) { block() }
                }
            }
        }

        KeyCodeWorkLane.BACKGROUND_IO -> {
            if (motionScheduler.shouldDeferNonEssentialWork) {
                deferredCount.incrementAndGet()
                motionScheduler.awaitIdle()
            }
            backgroundIoCount.incrementAndGet()
            backgroundIoGate.withPermit {
                withContext(backgroundIoDispatcher) { block() }
            }
        }
    }

    fun snapshot(): ThreadSchedulerSnapshot = ThreadSchedulerSnapshot(
        topology = topology,
        interactiveTasksRun = interactiveCount.get(),
        backgroundComputeTasksRun = backgroundComputeCount.get(),
        backgroundIoTasksRun = backgroundIoCount.get(),
        deferredBackgroundTasks = deferredCount.get(),
    )

    internal fun shutdownForTest() {
        interactiveExecutor.shutdownNow()
        backgroundComputeExecutor.shutdownNow()
        backgroundIoExecutor.shutdownNow()
    }

    companion object {
        val Global: KeyCodeThreadScheduler = KeyCodeThreadScheduler(KeyCodeMotionScheduler.Global)
    }
}
