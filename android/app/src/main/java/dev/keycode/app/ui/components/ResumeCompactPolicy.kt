package dev.keycode.app.ui.components

import dev.keycode.app.data.ContextStats
import java.time.Instant

/**
 * 参考 t3code 的 `COMPACTION_SUGGESTION_MIN_TOKENS = 200_000` 与 `shouldOfferResumeCompaction`：
 * - 当会话支持压缩（含 agy / pi）、当前空闲且非压缩中；
 * - 上下文占用达到 200,000 tokens 且提示词缓存已过期（续聊需全量冷读）时，
 *   在发送按钮旁显示可切换的「压缩 X / 先压缩 X」开关；
 * - 若缺失有效的 `lastRequestAt` 时间戳（如首轮或未上报），保守返回 false 避免误提示。
 */
const val RESUME_COMPACT_MIN_TOKENS = 200_000

fun shouldShowResumeCompactToggle(
    canCompact: Boolean,
    isRunning: Boolean,
    isCompacting: Boolean,
    stats: ContextStats,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    if (!canCompact || isRunning || isCompacting) return false
    if (stats.contextTokens < RESUME_COMPACT_MIN_TOKENS) return false
    val lastIso = stats.lastRequestAt?.trim()?.takeUnless { it.isEmpty() } ?: return false
    val lastMs = runCatching { Instant.parse(lastIso).toEpochMilli() }.getOrNull() ?: return false
    val ttlMs = stats.cacheTtlMs.coerceAtLeast(60_000L)
    return (nowMs - lastMs) >= ttlMs
}
