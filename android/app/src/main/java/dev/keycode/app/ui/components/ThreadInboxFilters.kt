package dev.keycode.app.ui.components

import dev.keycode.app.data.ThreadSummary

/** 侧边栏多并行收件箱状态筛选器（P1-1）。 */
enum class DrawerInboxFilter(
    val key: String,
    val label: String,
) {
    ALL("all", "全部"),
    ATTENTION("attention", "待处理"),
    RUNNING("running", "运行中"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DrawerInboxFilter = ALL): DrawerInboxFilter =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

data class DrawerInboxFilterCounts(
    val all: Int,
    val attention: Int,
    val running: Int,
)

/** 判定会话是否需要人工关注（待审批/提问、出错、或有未查看完成结果）。 */
fun isThreadAttention(
    thread: ThreadSummary,
    unseenCompletedIds: Set<String>,
): Boolean = thread.status == "waiting" ||
    thread.status == "error" ||
    thread.pendingRequest != null ||
    thread.id in unseenCompletedIds

/** 判定会话是否正处于活跃执行态（运行中或压缩中）。 */
fun isThreadRunning(thread: ThreadSummary): Boolean =
    thread.status == "running" || thread.isCompacting

fun computeDrawerInboxFilterCounts(
    threads: List<ThreadSummary>,
    unseenCompletedIds: Set<String>,
): DrawerInboxFilterCounts {
    var attention = 0
    var running = 0
    for (t in threads) {
        if (isThreadAttention(t, unseenCompletedIds)) attention++
        if (isThreadRunning(t)) running++
    }
    return DrawerInboxFilterCounts(
        all = threads.size,
        attention = attention,
        running = running,
    )
}

fun filterDrawerInboxThreads(
    threads: List<ThreadSummary>,
    filter: DrawerInboxFilter,
    unseenCompletedIds: Set<String>,
): List<ThreadSummary> = when (filter) {
    DrawerInboxFilter.ALL -> threads
    DrawerInboxFilter.ATTENTION -> threads.filter { isThreadAttention(it, unseenCompletedIds) }
    DrawerInboxFilter.RUNNING -> threads.filter { isThreadRunning(it) }
}
