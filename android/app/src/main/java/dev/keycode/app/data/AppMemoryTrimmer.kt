package dev.keycode.app.data

import android.content.ComponentCallbacks2
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 分级内存回收动作：
 * - [BACKGROUND_IDLE]：App 退到后台或 UI 隐藏（UI_HIDDEN / BACKGROUND），释放全部隐藏态/空闲 WebView 与非核心位图缓存
 * - [MODERATE]：系统中等内存压力（RUNNING_LOW / MODERATE），追加清空图表面板 L1 缓存与隐藏态非活跃标签页
 * - [AGGRESSIVE]：重度/紧急内存压力（RUNNING_CRITICAL / COMPLETE / onLowMemory），追加清理离屏纹理瓦片缓存
 */
enum class MemoryTrimAction {
    NONE,
    BACKGROUND_IDLE,
    MODERATE,
    AGGRESSIVE,
}

data class MemoryTrimReport(
    val level: Int,
    val action: MemoryTrimAction,
    val releasedUnits: Int,
)

/**
 * 统一的应用级内存回收调度器：集中响应 [android.app.Application.onTrimMemory] / [android.app.Application.onLowMemory]，
 * 在主线程安全回收空闲/隐藏态 WebView 与可重建缓存，降低后台常驻 Graphics/Native PSS。
 */
object AppMemoryTrimmer {
    private const val TAG = "ApsisMemory"

    private data class Entry(
        val key: String,
        val onTrim: (MemoryTrimAction) -> Int,
    )

    private val listeners = CopyOnWriteArrayList<Entry>()

    /** 纯策略映射，供单测直接验证各 Android Trim 级别。 */
    @Suppress("DEPRECATION")
    fun classifyTrimAction(level: Int): MemoryTrimAction =
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> MemoryTrimAction.AGGRESSIVE
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> MemoryTrimAction.AGGRESSIVE
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> MemoryTrimAction.MODERATE
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> MemoryTrimAction.MODERATE
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> MemoryTrimAction.BACKGROUND_IDLE
            else -> MemoryTrimAction.NONE
        }

    fun register(key: String, onTrim: (MemoryTrimAction) -> Int) {
        listeners.removeAll { it.key == key }
        listeners.add(Entry(key, onTrim))
    }

    fun unregister(key: String) {
        listeners.removeAll { it.key == key }
    }

    fun dispatchTrim(level: Int): MemoryTrimReport {
        val action = classifyTrimAction(level)
        if (action == MemoryTrimAction.NONE) {
            return MemoryTrimReport(level = level, action = action, releasedUnits = 0)
        }
        val counter = AtomicInteger(0)
        val runAll = {
            for (entry in listeners) {
                val freed = runCatching { entry.onTrim(action) }.getOrDefault(0)
                if (freed > 0) counter.addAndGet(freed)
            }
            runCatching {
                Log.i(
                    TAG,
                    "onTrimMemory(level=$level, action=$action) released ${counter.get()} cached webview/cache units",
                )
            }
            Unit
        }
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper != null && Looper.myLooper() != mainLooper) {
            Handler(mainLooper).post(runAll)
        } else {
            runAll()
        }
        return MemoryTrimReport(level = level, action = action, releasedUnits = counter.get())
    }
}
