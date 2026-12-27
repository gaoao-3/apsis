package dev.keycode.app.ui.components

import dev.keycode.app.data.ThreadSummary
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

/** 判定会话是否处于有效 Snooze 稍后提醒期内（运行中或待审批会话自动视为已唤醒）。 */
fun isThreadSnoozed(
    thread: ThreadSummary,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    if (thread.archivedAt != null) return false
    if (thread.status == "running" || thread.status == "waiting" || thread.pendingRequest != null) return false
    val untilMs = parseIsoTimestampMs(thread.snoozedUntil) ?: return false
    return untilMs > nowMs
}

/** 格式化 Snooze 剩余唤醒时长（如 `即将唤醒`、`28m 后`、`2h 后`、`1d 后`）。 */
fun formatSnoozeRemaining(
    snoozedUntilIso: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    val untilMs = parseIsoTimestampMs(snoozedUntilIso) ?: return null
    val diffMs = untilMs - nowMs
    if (diffMs <= 0L) return null
    val minutes = (diffMs / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1L -> "即将唤醒"
        minutes < 60L -> "${minutes}m 后"
        minutes < 24L * 60L -> "${(minutes + 29L) / 60L}h 后"
        else -> "${(minutes + 719L) / (24L * 60L)}d 后"
    }
}

/** 格式化自动续跑倒计时（小于 1 小时显示 `mm:ss`，大于等于 1 小时显示 `Xh Ym`）。 */
fun formatCountdownShort(
    targetIso: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    val targetMs = parseIsoTimestampMs(targetIso) ?: return null
    val remainingMs = targetMs - nowMs
    if (remainingMs <= 0L) return null
    val totalSec = (remainingMs + 999L) / 1_000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        "${hours}h ${minutes}m"
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** 格式化 ISO 时间戳为本地 `HH:mm`（如 `04:15`）。 */
fun formatLocalClockHm(
    iso: String?,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String? {
    val ms = parseIsoTimestampMs(iso) ?: return null
    val local = Instant.ofEpochMilli(ms).atZone(zoneId)
    return local.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
}

/** Snooze 稍后提醒快捷档位（P1-4）。 */
enum class SnoozePreset(
    val key: String,
    val label: String,
) {
    MIN_30("30m", "30 分钟后"),
    HOUR_2("2h", "2 小时后"),
    TONIGHT("tonight", "今晚 20:00"),
    TOMORROW("tomorrow", "明早 09:00"),
}

/** 计算 Snooze 目标 ISO 时间戳与本地可读时钟提示（避免选择今晚 20:00 时落在过去）。 */
fun computeSnoozeTarget(
    preset: SnoozePreset,
    nowMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): Pair<String, String> {
    val nowInstant = Instant.ofEpochMilli(nowMs)
    val zonedNow = nowInstant.atZone(zoneId)
    val hmFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    val targetZoned = when (preset) {
        SnoozePreset.MIN_30 -> zonedNow.plusMinutes(30)
        SnoozePreset.HOUR_2 -> zonedNow.plusHours(2)
        SnoozePreset.TONIGHT -> {
            val todayEvening = zonedNow.toLocalDate().atTime(LocalTime.of(20, 0)).atZone(zoneId)
            if (todayEvening.toInstant().toEpochMilli() > nowMs + 15 * 60_000L) {
                todayEvening
            } else {
                zonedNow.toLocalDate().plusDays(1).atTime(LocalTime.of(20, 0)).atZone(zoneId)
            }
        }
        SnoozePreset.TOMORROW -> {
            zonedNow.toLocalDate().plusDays(1).atTime(LocalTime.of(9, 0)).atZone(zoneId)
        }
    }
    val clockHint = when {
        targetZoned.toLocalDate() == zonedNow.toLocalDate() -> targetZoned.format(hmFmt)
        targetZoned.toLocalDate() == zonedNow.toLocalDate().plusDays(1) -> "明天 ${targetZoned.format(hmFmt)}"
        else -> "${targetZoned.monthValue}/${targetZoned.dayOfMonth} ${targetZoned.format(hmFmt)}"
    }
    return targetZoned.toInstant().toString() to clockHint
}

/** 判定会话是否需要人工关注（待审批/提问、出错、或有未查看完成结果；运行中会话不再计入未读完成）。 */
fun isThreadAttention(
    thread: ThreadSummary,
    unseenCompletedIds: Set<String>,
): Boolean = thread.status == "waiting" ||
    thread.status == "error" ||
    thread.pendingRequest != null ||
    (!isThreadRunning(thread) && thread.id in unseenCompletedIds)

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
