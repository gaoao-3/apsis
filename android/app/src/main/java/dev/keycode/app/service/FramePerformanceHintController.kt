package dev.keycode.app.service

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicLong

private const val MIN_ADPF_TARGET_NS = 4_000_000L
private const val MAX_ADPF_TARGET_NS = 33_333_333L
private const val MAX_ADPF_REPORT_NS = 100_000_000L

/**
 * 计算 ADPF 目标工作帧时长：保留 12% 合成器余量（88% 帧周期），
 * 让内核 EAS/UCLAMP 在真正超预算前就提前将 UI 线程调度到中大核。
 */
internal fun resolveAdpfTargetWorkDurationNs(
    refreshRateHz: Float,
    headroomFactor: Double = 0.88,
): Long {
    val safeHz = refreshRateHz.coerceIn(30f, 240f).toDouble()
    val rawNs = (1_000_000_000.0 / safeHz * headroomFactor).toLong()
    return rawNs.coerceIn(MIN_ADPF_TARGET_NS, MAX_ADPF_TARGET_NS)
}

/** 过滤异常长尾帧（如冷启或后台恢复首帧），避免 ADPF 误判并把大核锁死在最高频。 */
internal fun sanitizeAdpfActualWorkDurationNs(actualWorkNs: Long): Long? {
    if (actualWorkNs <= 0L) return null
    return actualWorkNs.coerceAtMost(MAX_ADPF_REPORT_NS)
}

/**
 * Android 12+（API 31+）ADPF（Android Dynamic Performance Framework）硬件大核提示控制器：
 * - 将 UI 主线程 TID 注册到 `PerformanceHintManager.Session`；
 * - 接收 `FrameMetrics` 真实帧工作耗时并上报给内核调度器，在 120Hz 动效与流式并发期间精准守护主线程算力；
 * - 低版本或不支持 ADPF HAL 的机型自动静默降级，零崩溃风险。
 */
class FramePerformanceHintController {
    private val lock = Any()
    private var session: Any? = null
    private val lastTargetNs = AtomicLong(0L)
    private val reportedFrames = AtomicLong(0L)

    val isActive: Boolean
        get() = synchronized(lock) { session != null }

    val reportedFrameCount: Long
        get() = reportedFrames.get()

    /** 必须在 UI 主线程（如 `MainActivity.onCreate`）调用，以便准确捕获主线程 TID。 */
    fun attachMainThread(
        context: Context,
        refreshRateHz: Float,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val targetNs = resolveAdpfTargetWorkDurationNs(refreshRateHz)
        return synchronized(lock) {
            closeLocked()
            val created = createSessionApi31(context, Process.myTid(), targetNs)
            if (created != null) {
                session = created
                lastTargetNs.set(targetNs)
                true
            } else {
                false
            }
        }
    }

    /** 刷新率档位切换（如 60Hz <-> 120Hz）时同步更新内核目标帧预算。 */
    fun updateRefreshRate(refreshRateHz: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val nextTargetNs = resolveAdpfTargetWorkDurationNs(refreshRateHz)
        if (lastTargetNs.get() == nextTargetNs) return
        synchronized(lock) {
            val activeSession = session ?: return
            if (updateTargetApi31(activeSession, nextTargetNs)) {
                lastTargetNs.set(nextTargetNs)
            }
        }
    }

    /** 由 `FrameMetrics` 后台回调线程上报本帧实际工作耗时（纳秒）。 */
    fun reportActualWorkDurationNs(actualWorkNs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val sanitized = sanitizeAdpfActualWorkDurationNs(actualWorkNs) ?: return
        val activeSession = synchronized(lock) { session } ?: return
        if (reportActualApi31(activeSession, sanitized)) {
            reportedFrames.incrementAndGet()
        }
    }

    fun close() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun closeLocked() {
        val current = session ?: return
        session = null
        lastTargetNs.set(0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            closeSessionApi31(current)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun createSessionApi31(
        context: Context,
        mainTid: Int,
        targetWorkDurationNs: Long,
    ): PerformanceHintManager.Session? = runCatching {
        val manager = context.getSystemService(PerformanceHintManager::class.java) ?: return@runCatching null
        manager.createHintSession(intArrayOf(mainTid), targetWorkDurationNs)
    }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.S)
    private fun updateTargetApi31(
        rawSession: Any,
        targetWorkDurationNs: Long,
    ): Boolean = runCatching {
        (rawSession as PerformanceHintManager.Session).updateTargetWorkDuration(targetWorkDurationNs)
        true
    }.getOrDefault(false)

    @RequiresApi(Build.VERSION_CODES.S)
    private fun reportActualApi31(
        rawSession: Any,
        actualWorkDurationNs: Long,
    ): Boolean = runCatching {
        (rawSession as PerformanceHintManager.Session).reportActualWorkDuration(actualWorkDurationNs)
        true
    }.getOrDefault(false)

    @RequiresApi(Build.VERSION_CODES.S)
    private fun closeSessionApi31(rawSession: Any) {
        runCatching {
            (rawSession as PerformanceHintManager.Session).close()
        }
    }
}
