package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import dev.keycode.app.R
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/** 抽屉线程行密度偏好：`COMPACT` 单行紧凑 / `DETAILED` 双行元信息折叠。 */
enum class DrawerRowDensity(val key: String) {
    COMPACT("compact"),
    DETAILED("detailed"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DrawerRowDensity = COMPACT): DrawerRowDensity =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

/** 线程行第二行可定制的 5 枚元信息槽位（P1-2）。 */
enum class ThreadRowMetaSlot(
    val key: String,
    val label: String,
) {
    BRANCH("branch", "分支名"),
    WORKTREE("worktree", "WT 标记"),
    PR("pr", "PR 编号"),
    MODEL("model", "精简模型"),
    TODOS("todos", "待办进度"),
    CONTEXT("context", "上下文 %"),
    ;

    companion object {
        val ALL_KEYS: Set<String> = entries.mapTo(LinkedHashSet()) { it.key }
        val DEFAULT_KEYS: Set<String> = setOf(BRANCH.key, WORKTREE.key, PR.key, TODOS.key, CONTEXT.key)

        fun normalize(raw: Set<String>?): Set<String> =
            raw?.filterTo(LinkedHashSet()) { it in ALL_KEYS } ?: DEFAULT_KEYS
    }
}

/** 线程行外观完整展示配置（向下 100% 兼容原有 `drawerRowDensity`）。 */
data class ThreadRowDisplayConfig(
    val detailed: Boolean = false,
    val titleMaxLines: Int = 1,
    val visibleSlots: Set<String> = ThreadRowMetaSlot.DEFAULT_KEYS,
    val showElapsedTimer: Boolean = true,
) {
    val safeTitleMaxLines: Int get() = titleMaxLines.coerceIn(1, 2)
}

/** 线程行编辑器内置的 3 套一键预设。 */
enum class ThreadRowPreset(
    val key: String,
    val label: String,
    val subtitle: String,
    val density: DrawerRowDensity,
    val titleMaxLines: Int,
    val slots: Set<String>,
    val showElapsedTimer: Boolean,
) {
    COMPACT(
        key = "compact",
        label = "单行极简",
        subtitle = "标题单行 + 状态槽",
        density = DrawerRowDensity.COMPACT,
        titleMaxLines = 1,
        slots = setOf(ThreadRowMetaSlot.WORKTREE.key),
        showElapsedTimer = true,
    ),
    BALANCED(
        key = "balanced",
        label = "双行均衡",
        subtitle = "两行标题 + 分支/待办",
        density = DrawerRowDensity.DETAILED,
        titleMaxLines = 2,
        slots = ThreadRowMetaSlot.DEFAULT_KEYS,
        showElapsedTimer = true,
    ),
    ENGINEERING(
        key = "engineering",
        label = "工程全览",
        subtitle = "两行 + 全部 6 项元信息",
        density = DrawerRowDensity.DETAILED,
        titleMaxLines = 2,
        slots = ThreadRowMetaSlot.ALL_KEYS,
        showElapsedTimer = true,
    ),
}

fun detectMatchingThreadRowPreset(config: ThreadRowDisplayConfig): ThreadRowPreset? =
    ThreadRowPreset.entries.firstOrNull { preset ->
        val presetDetailed = preset.density == DrawerRowDensity.DETAILED
        presetDetailed == config.detailed &&
            preset.titleMaxLines == config.safeTitleMaxLines &&
            preset.showElapsedTimer == config.showElapsedTimer &&
            (!presetDetailed || preset.slots == config.visibleSlots)
    }

fun summarizeThreadRowConfig(config: ThreadRowDisplayConfig): String {
    val preset = detectMatchingThreadRowPreset(config)
    if (preset != null) return preset.label
    return if (!config.detailed) {
        if (config.safeTitleMaxLines > 1) "两行精简" else "单行自定义"
    } else {
        "自定义 · ${config.visibleSlots.size} 项"
    }
}

/** 抽屉线程行左右滑动动作判定结果。 */
enum class DrawerSwipeAction {
    NONE,
    PIN_TOGGLE,
    ARCHIVE,
    UNARCHIVE,
}

/**
 * 纯函数判定松手后触发的滑动动作（归档行仅允许右滑恢复，避免与侧栏左滑关闭冲突）。
 */
fun resolveDrawerSwipeAction(
    offsetPx: Float,
    thresholdPx: Float,
    isArchived: Boolean,
): DrawerSwipeAction {
    if (thresholdPx <= 0f) return DrawerSwipeAction.NONE
    return when {
        offsetPx >= thresholdPx -> if (isArchived) DrawerSwipeAction.UNARCHIVE else DrawerSwipeAction.PIN_TOGGLE
        !isArchived && offsetPx <= -thresholdPx -> DrawerSwipeAction.ARCHIVE
        else -> DrawerSwipeAction.NONE
    }
}

/**
 * 速度继承版抽屉线程行滑动判定：
 * - 支持短距快甩直接触发置顶/归档/恢复；
 * - 支持拉过阈值后反向甩回即时取消；
 * - 归档行同样禁止左滑，保持手势语义一致。
 */
fun resolveDrawerSwipeActionWithVelocity(
    offsetPx: Float,
    velocityPxPerSec: Float,
    thresholdPx: Float,
    isArchived: Boolean,
    velocityThresholdPxPerSec: Float = 840f,
): DrawerSwipeAction {
    if (thresholdPx <= 0f) return DrawerSwipeAction.NONE
    if (offsetPx > 0f) {
        val triggerStart = dev.keycode.app.ui.theme.MotionPhysics.shouldDismissWithVelocity(
            offsetPx = offsetPx,
            velocityPxPerSec = velocityPxPerSec,
            distanceThresholdPx = thresholdPx,
            velocityThresholdPxPerSec = velocityThresholdPxPerSec,
            minOffsetForFlingPx = (thresholdPx * 0.28f).coerceAtLeast(14f),
        )
        if (triggerStart) {
            return if (isArchived) DrawerSwipeAction.UNARCHIVE else DrawerSwipeAction.PIN_TOGGLE
        }
    } else if (!isArchived && offsetPx < 0f) {
        val triggerEnd = dev.keycode.app.ui.theme.MotionPhysics.shouldDismissWithVelocity(
            offsetPx = -offsetPx,
            velocityPxPerSec = -velocityPxPerSec,
            distanceThresholdPx = thresholdPx,
            velocityThresholdPxPerSec = velocityThresholdPxPerSec,
            minOffsetForFlingPx = (thresholdPx * 0.28f).coerceAtLeast(14f),
        )
        if (triggerEnd) {
            return DrawerSwipeAction.ARCHIVE
        }
    }
    return DrawerSwipeAction.NONE
}

/** 阻尼限位抽屉行水平拖拽偏移量（归档行禁止左滑）。 */
fun clampDrawerSwipeOffset(
    rawOffsetPx: Float,
    maxOffsetPx: Float,
    isArchived: Boolean,
): Float {
    val limit = maxOffsetPx.coerceAtLeast(0f)
    val minAllowed = if (isArchived) 0f else -limit
    return rawOffsetPx.coerceIn(minAllowed, limit)
}

/** 将运行毫秒数格式化为紧凑等宽耗时（如 `0:08`、`1:24`、`1:04:12`）。 */
fun formatElapsedDuration(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** 安全解析 ISO-8601 时间戳为毫秒值。 */
fun parseIsoTimestampMs(iso: String?): Long? {
    val clean = iso?.trim().orEmpty()
    if (clean.isEmpty()) return null
    return runCatching { Instant.parse(clean).toEpochMilli() }.getOrNull()
}

/** 优先使用 Daemon 下发的精准 runningStartedAt；旧版 Daemon 回退到 updatedAt。 */
fun resolveThreadTimerStartIso(
    runningStartedAt: String?,
    updatedAt: String?,
): String? = runningStartedAt?.takeIf { it.isNotBlank() } ?: updatedAt?.takeIf { it.isNotBlank() }

/** 线程行右侧统一状态槽（参考 T3 Code Status Slot 优先级阶梯）。 */
enum class ThreadRowStatusKind {
    APPROVAL,
    INPUT,
    AUTO_RESUME,
    FAILED,
    COMPACTING,
    RUNNING,
    INTERRUPTED,
    DONE,
}

data class ThreadRowStatusSpec(
    val kind: ThreadRowStatusKind,
    val label: String,
    val emphasizeTitle: Boolean,
    val pulse: Boolean = false,
)

/**
 * 纯函数解析线程行状态槽（高优先级直接抢占相对时间位，不堆叠角标）。
 * 优先级：审批 -> 输入/待处理 -> 失败 -> 压缩中 -> 运行中 -> 已中断 -> 已完成未读 -> null（回退时间）。
 */
fun resolveThreadRowStatus(
    status: String,
    isCompacting: Boolean,
    pendingRequestMethod: String?,
    hasUnseenCompletion: Boolean,
    isSelected: Boolean,
    isArchived: Boolean = false,
    autoResumeArmed: Boolean = false,
    swarmActive: Boolean = false,
    swarmWorkingCount: Int = 0,
    swarmErrorCount: Int = 0,
    swarmStuckCount: Int = 0,
    swarmQuotaCount: Int = 0,
    swarmStallAlert: Boolean = false,
    swarmNeedsYou: Boolean = false,
    swarmAttentionCount: Int = 0,
): ThreadRowStatusSpec? {
    if (isArchived) return null
    val normalizedStatus = status.trim().lowercase()
    return when {
        normalizedStatus == "waiting" -> {
            val method = pendingRequestMethod?.trim()?.lowercase()
            if (method == "confirm") {
                ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.APPROVAL,
                    label = "审批",
                    emphasizeTitle = true,
                )
            } else {
                ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.INPUT,
                    label = if (method.isNullOrEmpty()) "待处理" else "输入",
                    emphasizeTitle = true,
                )
            }
        }
        normalizedStatus == "error" && autoResumeArmed -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.AUTO_RESUME,
            label = "待续跑",
            emphasizeTitle = true,
        )
        normalizedStatus == "error" -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.FAILED,
            label = "失败",
            emphasizeTitle = true,
        )
        isCompacting -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.COMPACTING,
            label = "压缩中",
            emphasizeTitle = true,
            pulse = true,
        )
        normalizedStatus == "running" -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.RUNNING,
            label = if (swarmActive && swarmWorkingCount > 0) "蜂群 $swarmWorkingCount" else "运行中",
            emphasizeTitle = true,
            pulse = true,
        )
        swarmActive && swarmWorkingCount > 0 -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.RUNNING,
            label = "蜂群 $swarmWorkingCount",
            emphasizeTitle = true,
            pulse = true,
        )
        swarmQuotaCount > 0 -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.AUTO_RESUME,
            label = "蜂群限流",
            emphasizeTitle = true,
        )
        swarmErrorCount > 0 -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.FAILED,
            label = "蜂群异常",
            emphasizeTitle = true,
        )
        swarmStallAlert || swarmStuckCount > 0 -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.APPROVAL,
            label = "蜂群停滞",
            emphasizeTitle = true,
        )
        swarmNeedsYou || swarmAttentionCount > 0 -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.INPUT,
            label = "蜂群待处理",
            emphasizeTitle = true,
        )
        normalizedStatus == "interrupted" -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.INTERRUPTED,
            label = "已中断",
            emphasizeTitle = false,
        )
        hasUnseenCompletion && !isSelected -> ThreadRowStatusSpec(
            kind = ThreadRowStatusKind.DONE,
            label = "已完成",
            emphasizeTitle = true,
        )
        else -> null
    }
}

fun resolveThreadRowStatus(
    thread: ThreadSummary,
    hasUnseenCompletion: Boolean,
    isSelected: Boolean,
    isArchived: Boolean = false,
): ThreadRowStatusSpec? = resolveThreadRowStatus(
    status = thread.status,
    isCompacting = thread.isCompacting,
    pendingRequestMethod = thread.pendingRequest?.method,
    hasUnseenCompletion = hasUnseenCompletion,
    isSelected = isSelected,
    isArchived = isArchived,
    autoResumeArmed = thread.autoResume?.armed == true,
    swarmActive = thread.swarmSummary?.active == true,
    swarmWorkingCount = thread.swarmSummary?.workingCount ?: 0,
    swarmErrorCount = thread.swarmSummary?.errorCount ?: 0,
    swarmStuckCount = thread.swarmSummary?.stuckCount ?: 0,
    swarmQuotaCount = (thread.swarmSummary?.quotaCount ?: 0) + if (thread.swarmSummary?.quotaAlert == true && (thread.swarmSummary?.quotaCount ?: 0) == 0) 1 else 0,
    swarmStallAlert = thread.swarmSummary?.stallAlert == true,
    swarmNeedsYou = thread.swarmSummary?.needsYou == true,
    swarmAttentionCount = thread.swarmSummary?.attentionCount ?: 0,
)

/** 左侧引擎品牌图标透明度（对齐 T3 Code 克制降权策略）。 */
fun resolveThreadRowBrandAlpha(
    statusSpec: ThreadRowStatusSpec?,
    isSelected: Boolean,
    isArchived: Boolean,
): Float = when {
    isArchived -> 0.42f
    isSelected || statusSpec?.emphasizeTitle == true -> 1f
    statusSpec?.kind == ThreadRowStatusKind.INTERRUPTED -> 0.56f
    else -> 0.68f
}

/** 分支名中间截断，保留前缀与末尾差异片段。 */
fun formatMiddleTruncatedBranch(branch: String, maxChars: Int = 20): String {
    val clean = branch.trim()
    if (clean.length <= maxChars || maxChars < 7) return clean
    val head = (maxChars * 0.55f).toInt().coerceAtLeast(3)
    val tail = (maxChars - head - 1).coerceAtLeast(2)
    return "${clean.take(head)}…${clean.takeLast(tail)}"
}

/** 判断双行详情模式下的第二行是否有内容；全空或已关闭全部槽位时整行折叠不留空白。 */
fun hasThreadRowMeta(
    branch: String?,
    worktreePath: String?,
    todoTotal: Int,
    contextPercent: Double,
    channelLabel: String? = null,
    modelLabel: String? = null,
    prBadge: dev.keycode.app.data.ThreadPrBadge? = null,
    visibleSlots: Set<String> = ThreadRowMetaSlot.DEFAULT_KEYS,
): Boolean = !channelLabel.isNullOrBlank() ||
    (ThreadRowMetaSlot.BRANCH.key in visibleSlots && !branch.isNullOrBlank()) ||
    (ThreadRowMetaSlot.WORKTREE.key in visibleSlots && !worktreePath.isNullOrBlank()) ||
    (ThreadRowMetaSlot.PR.key in visibleSlots && prBadge != null && prBadge.number > 0) ||
    (ThreadRowMetaSlot.MODEL.key in visibleSlots && !modelLabel.isNullOrBlank()) ||
    (ThreadRowMetaSlot.TODOS.key in visibleSlots && todoTotal > 0) ||
    (ThreadRowMetaSlot.CONTEXT.key in visibleSlots && contextPercent > 0.0)

fun threadRowStatusColor(
    kind: ThreadRowStatusKind,
    palette: KeyCodePalette,
    isDark: Boolean,
): Color = when (kind) {
    ThreadRowStatusKind.APPROVAL -> palette.warning
    ThreadRowStatusKind.INPUT -> if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F46E5)
    ThreadRowStatusKind.AUTO_RESUME -> palette.warning
    ThreadRowStatusKind.FAILED -> palette.danger
    ThreadRowStatusKind.COMPACTING,
    ThreadRowStatusKind.RUNNING -> palette.accent
    ThreadRowStatusKind.INTERRUPTED -> palette.mutedText
    ThreadRowStatusKind.DONE -> palette.success
}

/** 统一右侧 Status Slot：存在高优先级状态时抢占相对时间位，空闲时以 tnum 展示相对时间。 */
@Composable
fun ThreadRowStatusSlot(
    statusSpec: ThreadRowStatusSpec?,
    fallbackTime: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    asPill: Boolean = false,
    startedAtIso: String? = null,
    showElapsedTimer: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f

    if (statusSpec == null) {
        if (fallbackTime.isNotBlank()) {
            Text(
                text = fallbackTime,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = if (isSelected) palette.secondaryText else palette.mutedText.copy(alpha = 0.78f),
                maxLines = 1,
                softWrap = false,
                modifier = modifier,
            )
        }
        return
    }

    val startMs = remember(statusSpec.pulse, startedAtIso, showElapsedTimer) {
        if (statusSpec.pulse && showElapsedTimer) parseIsoTimestampMs(startedAtIso) else null
    }
    var nowMs by remember(startMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startMs) {
        if (startMs == null) return@LaunchedEffect
        while (true) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val elapsedSuffix = if (startMs != null && nowMs >= startMs) {
        val elapsed = nowMs - startMs
        // 超过 24 小时的异常陈旧时间戳自动隐藏，避免误导
        if (elapsed < 24L * 3600L * 1000L) " ${formatElapsedDuration(elapsed)}" else ""
    } else {
        ""
    }

    val tone = threadRowStatusColor(statusSpec.kind, palette, isDark)
    val contentModifier = if (asPill) {
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tone.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    } else {
        modifier
    }

    Row(
        modifier = contentModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
    ) {
        when {
            statusSpec.pulse -> RunningPulse(color = tone, size = 7.dp)
            statusSpec.kind == ThreadRowStatusKind.APPROVAL -> Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(11.5.dp),
            )
            statusSpec.kind == ThreadRowStatusKind.INPUT -> Icon(
                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(12.dp),
            )
            statusSpec.kind == ThreadRowStatusKind.AUTO_RESUME -> Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(11.5.dp),
            )
            statusSpec.kind == ThreadRowStatusKind.FAILED -> Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(12.dp),
            )
            statusSpec.kind == ThreadRowStatusKind.INTERRUPTED -> Icon(
                imageVector = Icons.Rounded.PauseCircleOutline,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(11.5.dp),
            )
            statusSpec.kind == ThreadRowStatusKind.DONE -> Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = tone,
                modifier = Modifier.size(11.5.dp),
            )
        }
        Text(
            text = "${statusSpec.label}$elapsedSuffix",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (statusSpec.emphasizeTitle || asPill) FontWeight.SemiBold else FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = tone,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 线程行 #PR 轻徽标（Wave P2-B：编号 + CI/状态色点）。 */
@Composable
fun ThreadPrLightBadge(
    prBadge: dev.keycode.app.data.ThreadPrBadge,
    isArchived: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val stateUpper = prBadge.state.uppercase()
    val dotColor = when {
        stateUpper == "MERGED" -> if (isDark) Color(0xFFC084FC) else Color(0xFF7C3AED)
        stateUpper == "CLOSED" -> palette.mutedText
        prBadge.isDraft -> palette.mutedText
        prBadge.checksState == "failure" -> palette.danger
        prBadge.checksState == "pending" -> palette.warning
        prBadge.checksState == "success" -> palette.success
        else -> palette.accent
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(dotColor.copy(alpha = if (isDark) 0.16f else 0.11f))
            .padding(horizontal = 4.dp, vertical = 0.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = if (isArchived) 0.55f else 1f)),
        )
        Text(
            text = "#${prBadge.number}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = dotColor.copy(alpha = if (isArchived) 0.6f else 0.95f),
            maxLines = 1,
        )
    }
}

/** 折叠式第二行元信息（无内容自动折叠不占高，支持按 `visibleSlots` 动态定制）。 */
@Composable
fun ThreadRowMetaLine(
    branch: String?,
    worktreePath: String?,
    todoCompleted: Int,
    todoTotal: Int,
    contextPercent: Double,
    modifier: Modifier = Modifier,
    isArchived: Boolean = false,
    modelLabel: String? = null,
    prBadge: dev.keycode.app.data.ThreadPrBadge? = null,
    visibleSlots: Set<String> = ThreadRowMetaSlot.DEFAULT_KEYS,
) {
    if (
        !hasThreadRowMeta(
            branch = branch,
            worktreePath = worktreePath,
            todoTotal = todoTotal,
            contextPercent = contextPercent,
            modelLabel = modelLabel,
            prBadge = prBadge,
            visibleSlots = visibleSlots,
        )
    ) {
        return
    }
    val palette = LocalKeyCodePalette.current
    val metaColor = palette.mutedText.copy(alpha = if (isArchived) 0.56f else 0.85f)
    val showBranch = ThreadRowMetaSlot.BRANCH.key in visibleSlots
    val showWorktree = ThreadRowMetaSlot.WORKTREE.key in visibleSlots
    val showPr = ThreadRowMetaSlot.PR.key in visibleSlots
    val showModel = ThreadRowMetaSlot.MODEL.key in visibleSlots
    val showTodos = ThreadRowMetaSlot.TODOS.key in visibleSlots
    val showContext = ThreadRowMetaSlot.CONTEXT.key in visibleSlots

    val shortBranch = remember(branch, showBranch) {
        if (showBranch) branch?.takeIf { it.isNotBlank() }?.let { formatMiddleTruncatedBranch(it, maxChars = 18) } else null
    }
    val cleanModel = remember(modelLabel, showModel) {
        if (showModel) modelLabel?.trim()?.takeIf { it.isNotBlank() } else null
    }
    val ctxLabel = remember(contextPercent, showContext) {
        if (showContext && contextPercent > 0.0) {
            "窗口 ${formatCompactContextPercent(1, contextPercent)}"
        } else {
            null
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (shortBranch != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                KcIcon(
                    resId = R.drawable.ic_kc_git_branch,
                    contentDescription = null,
                    tint = metaColor,
                    size = 10.5.dp,
                )
                Text(
                    text = shortBranch,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = metaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showWorktree && !worktreePath.isNullOrBlank()) {
            Text(
                text = "WT",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.secondaryText.copy(alpha = if (isArchived) 0.56f else 0.9f),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.well)
                    .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
            )
        }
        if (showPr && prBadge != null && prBadge.number > 0) {
            ThreadPrLightBadge(prBadge = prBadge, isArchived = isArchived)
        }
        if (cleanModel != null) {
            Text(
                text = cleanModel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = metaColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (showTodos && todoTotal > 0) {
            Text(
                text = "待办 $todoCompleted/$todoTotal",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = metaColor,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (ctxLabel != null) {
            Text(
                text = ctxLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = metaColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
