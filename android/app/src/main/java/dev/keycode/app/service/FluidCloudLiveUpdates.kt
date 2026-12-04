package dev.keycode.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.TodoItem
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 单个会话在流体云 / 实况通知里的摘要上下文（由 KeyCodeStore 异步填充）。 */
data class FluidThreadDigest(
    val latestPrompt: String? = null,
    val latestReply: String? = null,
    val todoItems: List<TodoItem> = emptyList(),
)

object FluidCloudMarkdown {
    private val FENCE_REGEX = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE_REGEX = Regex("`([^`]+)`")
    private val IMAGE_REGEX = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val HEADING_OR_QUOTE_REGEX = Regex("(?m)^\\s*(#{1,6}\\s+|>+\\s*|[-*+]\\s+|\\d+\\.\\s+)")
    private val EMPHASIS_REGEX = Regex("(\\*\\*|__|~~|\\*|_)")
    private val TABLE_SEP_REGEX = Regex("(?m)^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun stripMarkdownSummary(raw: String?, maxChars: Int = 200): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(FENCE_REGEX, " ")
            .replace(TABLE_SEP_REGEX, " ")
            .replace(IMAGE_REGEX, "$1")
            .replace(LINK_REGEX, "$1")
            .replace(INLINE_CODE_REGEX, "$1")
            .replace(HEADING_OR_QUOTE_REGEX, "")
            .replace(EMPHASIS_REGEX, "")
            .replace("|", " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length > maxChars) cleaned.take(maxChars - 1).trimEnd() + "…" else cleaned
    }

    fun cleanPrompt(raw: String?, maxChars: Int = 100): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace(WHITESPACE_REGEX, " ").trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length > maxChars) cleaned.take(maxChars - 1).trimEnd() + "…" else cleaned
    }
}

/**
 * 流体云 / Android 16 实况通知的纯状态归约器（可在 JVM 单测中直接验证）。
 */
internal class FluidCloudReducer {

    companion object {
        const val DONE_KEEP_MS = 45_000L
        const val ERROR_KEEP_MS = 120_000L

        internal fun inferRunningShortChip(
            activeStep: String?,
            preview: String?,
        ): String {
            val probe = listOfNotNull(activeStep, preview)
                .joinToString(" ")
                .lowercase(Locale.US)
            if (probe.isBlank()) return "运行中"
            return when {
                probe.containsAny("test", "pytest", "vitest", "junit", "测试", "校验", "验证") -> "测试中"
                probe.containsAny("gradlew", "build", "compile", "bash", "shell", "command", "npm ", "pnpm ", "cargo ", "构建", "编译", "命令", "执行") -> "跑命令"
                probe.containsAny("edit", "write", "patch", "refactor", "fix", "implement", "修改", "编辑", "写入", "重构", "修复", "实现") -> "改代码"
                probe.containsAny("read", "search", "grep", "inspect", "browse", "fetch", "阅读", "搜索", "查找", "检查", "读取") -> "查代码"
                probe.containsAny("think", "plan", "analy", "design", "思考", "分析", "规划", "设计") -> "思考中"
                else -> "运行中"
            }.take(7)
        }

        private fun String.containsAny(vararg needles: String): Boolean =
            needles.any { this.contains(it) }

        internal fun parseIsoMillis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
        }
    }

    enum class Kind { IDLE, RUNNING, WAITING, DONE, ERROR }

    data class ConcurrentThreadSlice(
        val threadId: String,
        val engineLabel: String,
        val title: String,
        val isWaiting: Boolean,
        val progressDone: Int? = null,
        val progressTotal: Int? = null,
    )

    data class Snapshot(
        val kind: Kind,
        val shortChip: String,
        val title: String,
        val subtitle: String,
        val hostname: String,
        val threadId: String?,
        val engineLabel: String,
        val startedAtMs: Long?,
        val activeCount: Int = 0,
        val waitingCount: Int = 0,
        val progressDone: Int? = null,
        val progressTotal: Int? = null,
        val currentStepText: String? = null,
        val todoItems: List<TodoItem> = emptyList(),
        val userPrompt: String? = null,
        val replySummary: String? = null,
        val lastReplyEcho: String? = null,
        val pendingRequest: PendingUiRequest? = null,
        val concurrentThreads: List<ConcurrentThreadSlice> = emptyList(),
    ) {
        val isMultiSession: Boolean get() = concurrentThreads.size > 1
    }

    private data class RecentEvent(
        val thread: ThreadSummary,
        val observedAtMs: Long,
        val isError: Boolean,
        val showCompletedPlan: Boolean,
    )

    private val previouslyActiveIds = mutableSetOf<String>()
    private val activeStartedAtById = mutableMapOf<String, Long>()
    private val incompletePlanSeenInTurn = mutableSetOf<String>()
    private val completedPlanAlreadyShown = mutableMapOf<String, String>()
    private var stickyLeadId: String? = null
    private var recentEvent: RecentEvent? = null
    private var dismissedAtMs: Long = 0L

    fun dismissTransient(nowMs: Long = System.currentTimeMillis()) {
        dismissedAtMs = nowMs
        recentEvent = null
    }

    fun clear() {
        previouslyActiveIds.clear()
        activeStartedAtById.clear()
        incompletePlanSeenInTurn.clear()
        completedPlanAlreadyShown.clear()
        stickyLeadId = null
        recentEvent = null
    }

    private fun planSignature(thread: ThreadSummary, todos: List<TodoItem>): String? {
        if (todos.isNotEmpty()) {
            return todos.joinToString("|") { "${it.status}:${it.subject}" }
        }
        val summary = thread.todoSummary
        if (summary.total > 0) {
            return "${summary.completed}/${summary.total}|${summary.activeSubject.orEmpty()}"
        }
        return null
    }

    private fun isAllCompleted(thread: ThreadSummary, todos: List<TodoItem>): Boolean {
        if (todos.isNotEmpty()) return todos.all { it.status == "completed" }
        return thread.todoSummary.total > 0 && thread.todoSummary.completed >= thread.todoSummary.total
    }

    private fun shouldSuppressPlan(
        threadId: String,
        thread: ThreadSummary,
        todos: List<TodoItem>,
        allowJustCompleted: Boolean = false,
    ): Boolean {
        val sig = planSignature(thread, todos) ?: return true
        if (!isAllCompleted(thread, todos)) return false
        if (allowJustCompleted) return false
        if (completedPlanAlreadyShown[threadId] == sig) return true
        return !incompletePlanSeenInTurn.contains(threadId)
    }

    fun reduce(
        threads: List<ThreadSummary>,
        hostname: String,
        digestsById: Map<String, FluidThreadDigest> = emptyMap(),
        lastRepliesById: Map<String, String> = emptyMap(),
        suppressedThreadId: String? = null,
        notifyOnComplete: Boolean = true,
        notifyOnError: Boolean = true,
        notifyOnApproval: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): Snapshot? {
        val eligible = threads.filter { it.archivedAt == null }
        val knownIds = eligible.mapTo(mutableSetOf()) { it.id }
        previouslyActiveIds.retainAll(knownIds)
        activeStartedAtById.keys.retainAll(knownIds)
        incompletePlanSeenInTurn.retainAll(knownIds)
        completedPlanAlreadyShown.keys.retainAll(knownIds)
        if (stickyLeadId != null && stickyLeadId !in knownIds) stickyLeadId = null
        if (recentEvent?.thread?.id !in knownIds) recentEvent = null

        val currentActive = mutableSetOf<String>()
        for (t in eligible) {
            val digest = digestsById[t.id]
            val todos = digest?.todoItems.orEmpty()
            val sig = planSignature(t, todos)
            val allDone = isAllCompleted(t, todos)
            val isWaiting = t.status == "waiting" || t.pendingRequest != null
            val isRunning = t.status == "running"

            if (sig == null) {
                incompletePlanSeenInTurn.remove(t.id)
                completedPlanAlreadyShown.remove(t.id)
            } else if (!allDone) {
                incompletePlanSeenInTurn.add(t.id)
                completedPlanAlreadyShown.remove(t.id)
            } else if ((isWaiting || isRunning) && !incompletePlanSeenInTurn.contains(t.id)) {
                completedPlanAlreadyShown[t.id] = sig
            }

            if (isWaiting || isRunning) {
                currentActive.add(t.id)
                activeStartedAtById.putIfAbsent(t.id, parseIsoMillis(t.updatedAt) ?: nowMs)
            } else if (previouslyActiveIds.contains(t.id)) {
                activeStartedAtById.remove(t.id)
                val hadIncomplete = incompletePlanSeenInTurn.remove(t.id)
                if (sig != null && allDone) completedPlanAlreadyShown[t.id] = sig
                val isErr = t.status == "error" || !t.lastError.isNullOrBlank()
                val allowed = if (isErr) notifyOnError else notifyOnComplete
                if (allowed && t.id != suppressedThreadId) {
                    recentEvent = RecentEvent(
                        thread = t,
                        observedAtMs = nowMs,
                        isError = isErr,
                        showCompletedPlan = !isErr && hadIncomplete,
                    )
                }
            }
        }
        previouslyActiveIds.clear()
        previouslyActiveIds.addAll(currentActive)

        recentEvent?.let { ev ->
            val keepMs = if (ev.isError) ERROR_KEEP_MS else DONE_KEEP_MS
            if (ev.thread.id == suppressedThreadId || nowMs - ev.observedAtMs > keepMs) {
                recentEvent = null
            }
        }

        val order = compareByDescending<ThreadSummary> { activeStartedAtById[it.id] ?: parseIsoMillis(it.updatedAt) ?: 0L }
            .thenBy { it.id }

        val waiting = eligible
            .filter {
                it.id != suppressedThreadId &&
                    notifyOnApproval &&
                    (it.status == "waiting" || it.pendingRequest != null)
            }
            .sortedWith(order)

        val running = eligible
            .filter {
                it.id != suppressedThreadId &&
                    it.status == "running" &&
                    it.pendingRequest == null
            }
            .sortedWith(order)

        fun pickStickyLead(candidates: List<ThreadSummary>): ThreadSummary {
            val existing = stickyLeadId?.let { id -> candidates.firstOrNull { it.id == id } }
            val chosen = existing ?: candidates.first()
            stickyLeadId = chosen.id
            return chosen
        }

        fun buildSlices(
            waitingList: List<ThreadSummary>,
            runningList: List<ThreadSummary>,
            leadId: String,
        ): List<ConcurrentThreadSlice> {
            val combined = (
                waitingList.sortedByDescending { it.id == leadId }.map { it to true } +
                    runningList.sortedByDescending { it.id == leadId }.map { it to false }
                ).take(6)
            return combined.map { (t, isWait) ->
                val todos = digestsById[t.id]?.todoItems.orEmpty()
                val sup = shouldSuppressPlan(t.id, t, todos)
                val visibleTodos = if (sup) emptyList() else todos
                val done = if (sup) null else (visibleTodos.count { it.status == "completed" }.takeIf { visibleTodos.isNotEmpty() } ?: t.todoSummary.completed.takeIf { t.todoSummary.total > 0 })
                val total = if (sup) null else (visibleTodos.size.takeIf { it > 0 } ?: t.todoSummary.total.takeIf { it > 0 })
                ConcurrentThreadSlice(
                    threadId = t.id,
                    engineLabel = displayEngine(t.engine),
                    title = t.title.ifBlank { if (isWait) "待确认" else "运行中" },
                    isWaiting = isWait,
                    progressDone = done,
                    progressTotal = total,
                )
            }
        }

        fun formatMultiSubtitle(slices: List<ConcurrentThreadSlice>, totalCount: Int): String {
            val head = slices.take(3).joinToString(" · ") { sl ->
                val glyph = if (sl.isWaiting) "⚠" else "▸"
                val prog = if (!sl.isWaiting && sl.progressDone != null && sl.progressTotal != null) {
                    "(${sl.progressDone}/${sl.progressTotal})"
                } else {
                    ""
                }
                "$glyph ${sl.engineLabel} ${sl.title.take(10)}$prog"
            }
            return if (totalCount > 3) "$head +${totalCount - 3}" else head
        }

        val hostLabel = hostname.ifBlank { "Apsis" }
        val totalActive = waiting.size + running.size

        if (waiting.isNotEmpty()) {
            val lead = pickStickyLead(waiting)
            val digest = digestsById[lead.id]
            val rawTodos = digest?.todoItems.orEmpty()
            val suppress = shouldSuppressPlan(lead.id, lead, rawTodos)
            val visibleTodos = if (suppress) emptyList() else rawTodos
            val doneCount = if (suppress) null else (visibleTodos.count { it.status == "completed" }.takeIf { visibleTodos.isNotEmpty() } ?: lead.todoSummary.completed.takeIf { lead.todoSummary.total > 0 })
            val totalCount = if (suppress) null else (visibleTodos.size.takeIf { it > 0 } ?: lead.todoSummary.total.takeIf { it > 0 })
            val engineLabel = displayEngine(lead.engine)
            val title = lead.title.ifBlank { "待确认会话" }
            val slices = if (totalActive > 1) buildSlices(waiting, running, lead.id) else emptyList()
            val chip = when {
                running.isNotEmpty() -> "${waiting.size}批·${running.size}跑"
                waiting.size > 1 -> "${waiting.size}待批"
                else -> "待审批"
            }.take(7)
            val finalTitle = when {
                totalActive > 1 && running.isNotEmpty() -> "${waiting.size} 项待审批 · ${running.size} 个运行中"
                totalActive > 1 -> "${waiting.size} 个会话待审批"
                else -> "$engineLabel · $title"
            }
            val sub = if (totalActive > 1) {
                formatMultiSubtitle(slices, totalActive)
            } else {
                lead.pendingRequest?.title?.takeIf { it.isNotBlank() }
                    ?: "$hostLabel · 等待你确认授权"
            }
            return Snapshot(
                kind = Kind.WAITING,
                shortChip = chip,
                title = finalTitle,
                subtitle = sub,
                hostname = hostLabel,
                threadId = lead.id,
                engineLabel = engineLabel,
                startedAtMs = activeStartedAtById[lead.id] ?: nowMs,
                activeCount = running.size,
                waitingCount = waiting.size,
                progressDone = doneCount,
                progressTotal = totalCount,
                currentStepText = lead.todoSummary.activeSubject
                    ?: visibleTodos.firstOrNull { it.status == "in_progress" }?.subject,
                todoItems = visibleTodos,
                userPrompt = digest?.latestPrompt,
                replySummary = FluidCloudMarkdown.stripMarkdownSummary(digest?.latestReply ?: lead.latestAssistantPreview),
                lastReplyEcho = lastRepliesById[lead.id],
                pendingRequest = if (totalActive == 1) lead.pendingRequest else null,
                concurrentThreads = slices,
            )
        }

        if (running.isNotEmpty()) {
            val lead = pickStickyLead(running)
            val digest = digestsById[lead.id]
            val rawTodos = digest?.todoItems.orEmpty()
            val suppress = shouldSuppressPlan(lead.id, lead, rawTodos)
            val visibleTodos = if (suppress) emptyList() else rawTodos
            val doneCount = if (suppress) null else (visibleTodos.count { it.status == "completed" }.takeIf { visibleTodos.isNotEmpty() } ?: lead.todoSummary.completed.takeIf { lead.todoSummary.total > 0 })
            val totalCount = if (suppress) null else (visibleTodos.size.takeIf { it > 0 } ?: lead.todoSummary.total.takeIf { it > 0 })
            val activeStep = lead.todoSummary.activeSubject?.takeIf { it.isNotBlank() }
                ?: visibleTodos.firstOrNull { it.status == "in_progress" }?.let { it.activeForm.ifBlank { it.subject } }
            val engineLabel = displayEngine(lead.engine)
            val title = lead.title.ifBlank { "运行中会话" }
            val slices = if (running.size > 1) buildSlices(emptyList(), running, lead.id) else emptyList()
            val chip = when {
                running.size > 1 -> "${running.size}运行中"
                doneCount != null && totalCount != null -> "$doneCount/$totalCount 运行"
                else -> inferRunningShortChip(activeStep, digest?.latestReply ?: lead.latestAssistantPreview)
            }.take(7)
            val finalTitle = if (running.size > 1) "${running.size} 个任务运行中" else "$engineLabel · $title"
            val liveReply = FluidCloudMarkdown.stripMarkdownSummary(digest?.latestReply, maxChars = 72)
            val sub = if (running.size > 1) {
                formatMultiSubtitle(slices, running.size)
            } else {
                when {
                    !activeStep.isNullOrBlank() && doneCount != null && totalCount != null ->
                        "Todo $doneCount/$totalCount · ▸ $activeStep"
                    !activeStep.isNullOrBlank() -> "▸ $activeStep"
                    liveReply != null -> "答: $liveReply"
                    !digest?.latestPrompt.isNullOrBlank() -> "问: ${digest!!.latestPrompt!!.take(44)}"
                    else -> buildString {
                        append(hostLabel)
                        lead.branch?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    }
                }
            }
            return Snapshot(
                kind = Kind.RUNNING,
                shortChip = chip,
                title = finalTitle,
                subtitle = sub,
                hostname = hostLabel,
                threadId = lead.id,
                engineLabel = engineLabel,
                startedAtMs = activeStartedAtById[lead.id] ?: nowMs,
                activeCount = running.size,
                waitingCount = 0,
                progressDone = doneCount,
                progressTotal = totalCount,
                currentStepText = activeStep,
                todoItems = visibleTodos,
                userPrompt = digest?.latestPrompt,
                replySummary = liveReply,
                lastReplyEcho = lastRepliesById[lead.id],
                concurrentThreads = slices,
            )
        }

        stickyLeadId = null

        recentEvent?.takeIf { it.observedAtMs > dismissedAtMs }?.let { ev ->
            val t = ev.thread
            val digest = digestsById[t.id]
            val engineLabel = displayEngine(t.engine)
            val title = t.title.ifBlank { hostLabel }
            val rawTodos = digest?.todoItems.orEmpty()
            val suppress = shouldSuppressPlan(t.id, t, rawTodos, allowJustCompleted = ev.showCompletedPlan)
            val visibleTodos = if (suppress) emptyList() else rawTodos
            val doneCount = if (suppress) null else (visibleTodos.count { it.status == "completed" }.takeIf { visibleTodos.isNotEmpty() } ?: t.todoSummary.completed.takeIf { t.todoSummary.total > 0 })
            val totalCount = if (suppress) null else (visibleTodos.size.takeIf { it > 0 } ?: t.todoSummary.total.takeIf { it > 0 })
            val replySummary = FluidCloudMarkdown.stripMarkdownSummary(digest?.latestReply ?: t.latestAssistantPreview)

            if (ev.isError) {
                return Snapshot(
                    kind = Kind.ERROR,
                    shortChip = "出错",
                    title = "$engineLabel · $title",
                    subtitle = t.lastError?.takeIf { it.isNotBlank() }?.take(72) ?: "任务执行异常，点击查看详情",
                    hostname = hostLabel,
                    threadId = t.id,
                    engineLabel = engineLabel,
                    startedAtMs = null,
                    progressDone = doneCount,
                    progressTotal = totalCount,
                    todoItems = visibleTodos,
                    userPrompt = digest?.latestPrompt,
                    replySummary = replySummary,
                    lastReplyEcho = lastRepliesById[t.id],
                )
            } else {
                val sub = when {
                    replySummary != null -> "答: ${replySummary.take(72)}"
                    doneCount != null && totalCount != null && doneCount >= totalCount ->
                        "全部 $totalCount 项 Todo 已完成 · 可快捷回复"
                    !digest?.latestPrompt.isNullOrBlank() -> "已完成「${digest!!.latestPrompt!!.take(36)}」"
                    else -> "本轮已完成 · 点击打开或快捷回复"
                }
                return Snapshot(
                    kind = Kind.DONE,
                    shortChip = if (doneCount != null && totalCount != null) "$doneCount/${totalCount}完" else "已完成",
                    title = "$engineLabel · $title",
                    subtitle = sub,
                    hostname = hostLabel,
                    threadId = t.id,
                    engineLabel = engineLabel,
                    startedAtMs = null,
                    progressDone = doneCount,
                    progressTotal = totalCount,
                    todoItems = visibleTodos,
                    userPrompt = digest?.latestPrompt,
                    replySummary = replySummary,
                    lastReplyEcho = lastRepliesById[t.id],
                )
            }
        }
        return null
    }

    fun displayEngine(engine: String): String = when (engine.lowercase(Locale.US)) {
        "agy", "antigravity" -> "Antigravity"
        "pi" -> "Pi"
        else -> engine.replaceFirstChar { it.uppercase() }
    }
}

/**
 * 原生 Android 16+ Promoted Ongoing（流体云 / 实况通知 / Now Bar）引擎：
 * - 无需任何 OEM 私有 SDK，在支持 Android 16 实况通知的系统上自动上岛（状态栏胶囊 + 锁屏实况卡）
 * - 运行/等待态使用 Notification.ProgressStyle（按 Todo 分段或按多会话并行分段着色）
 * - 完成/异常态使用 BigTextStyle（展示问答摘要与 Todo 勾选清单，并自动定时淡出）
 * - 支持直接从实况通知卡片发起快捷回复（RemoteInput）、停止会话、批准/拒绝待确认请求与收起
 */
class FluidCloudLiveUpdates(private val context: Context) {

    companion object {
        const val CHANNEL_LIVE_ISLAND = "keycode_live_island_v1"
        const val LIVE_ISLAND_NOTIFICATION_ID = 0x4B44
        const val ACTION_STOP_THREAD = "dev.keycode.app.action.FLUID_STOP_THREAD"
        const val ACTION_DISMISS_ISLAND = "dev.keycode.app.action.FLUID_DISMISS_ISLAND"
        const val ACTION_QUICK_REPLY = "dev.keycode.app.action.FLUID_QUICK_REPLY"
        const val ACTION_APPROVE_REQUEST = "dev.keycode.app.action.FLUID_APPROVE_REQUEST"
        const val ACTION_DENY_REQUEST = "dev.keycode.app.action.FLUID_DENY_REQUEST"
        const val EXTRA_THREAD_ID = "extra_thread_id"
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_IS_RUNNING = "extra_is_running"
        const val KEY_QUICK_REPLY_TEXT = "key_fluid_quick_reply_text"

        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
        private const val COLOR_RUNNING = 0xFF2563EB.toInt()
        private const val COLOR_COMPLETED = 0xFF10B981.toInt()
        private const val COLOR_PENDING = 0xFFCBD5E1.toInt()
        private const val COLOR_WAITING = 0xFFF59E0B.toInt()
        private const val COLOR_ERROR = 0xFFEF4444.toInt()
    }

    private data class RenderKey(
        val snapshot: FluidCloudReducer.Snapshot,
        val showDetails: Boolean,
    )

    private val nm: NotificationManager? = context.getSystemService(NotificationManager::class.java)
    private val reducer = FluidCloudReducer()
    private val digestsById = ConcurrentHashMap<String, FluidThreadDigest>()
    private val lastRepliesById = ConcurrentHashMap<String, String>()

    @Volatile
    private var lastPostedNotification: Notification? = null
    @Volatile
    private var lastPostedIsOngoing: Boolean = false
    private var lastRenderKey: RenderKey? = null

    fun currentForegroundNotificationPair(): Pair<Int, Notification>? {
        if (!lastPostedIsOngoing) return null
        val notif = lastPostedNotification ?: return null
        return LIVE_ISLAND_NOTIFICATION_ID to notif
    }

    fun ensureChannel() {
        val manager = nm ?: return
        NotificationHelper.ensureChannelGroups(manager)
        val existing = manager.getNotificationChannel(CHANNEL_LIVE_ISLAND)
        if (existing != null) {
            val updated = NotificationChannel(
                CHANNEL_LIVE_ISLAND,
                "流体云 / 实况通知",
                existing.importance,
            ).apply {
                description = "在状态栏胶囊与锁屏实时展示智能体运行进度、待审批与完成状态"
                group = NotificationHelper.CHANNEL_GROUP_REALTIME
            }
            manager.createNotificationChannel(updated)
            return
        }
        val channel = NotificationChannel(
            CHANNEL_LIVE_ISLAND,
            "流体云 / 实况通知",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "在状态栏胶囊与锁屏实时展示智能体运行进度、待审批与完成状态"
            group = NotificationHelper.CHANNEL_GROUP_REALTIME
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostPromoted(): Boolean {
        val manager = nm ?: return false
        return if (Build.VERSION.SDK_INT >= 36) {
            runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
        } else {
            false
        }
    }

    fun updateDigest(threadId: String, updater: (FluidThreadDigest) -> FluidThreadDigest) {
        val prev = digestsById[threadId] ?: FluidThreadDigest()
        val next = updater(prev)
        if (next != prev) {
            digestsById[threadId] = next
        }
    }

    fun recordQuickReply(threadId: String, text: String) {
        lastRepliesById[threadId] = text
    }

    @Synchronized
    fun dismissTransient() {
        reducer.dismissTransient()
        cancel()
    }

    @Synchronized
    fun cancel() {
        lastRenderKey = null
        lastPostedNotification = null
        lastPostedIsOngoing = false
        AgentKeepAliveService.detachIfUsing(LIVE_ISLAND_NOTIFICATION_ID)
        nm?.cancel(LIVE_ISLAND_NOTIFICATION_ID)
    }

    @Synchronized
    fun sync(
        enabled: Boolean,
        liveUpdatesEnabled: Boolean,
        hasPermission: Boolean,
        showDetails: Boolean,
        threads: List<ThreadSummary>,
        hostname: String,
        suppressedThreadId: String? = null,
        notifyOnComplete: Boolean = true,
        notifyOnError: Boolean = true,
        notifyOnApproval: Boolean = true,
    ) {
        if (!enabled || !liveUpdatesEnabled || !hasPermission) {
            cancel()
            return
        }
        val snapshot = reducer.reduce(
            threads = threads,
            hostname = hostname,
            digestsById = digestsById,
            lastRepliesById = lastRepliesById,
            suppressedThreadId = suppressedThreadId,
            notifyOnComplete = notifyOnComplete,
            notifyOnError = notifyOnError,
            notifyOnApproval = notifyOnApproval,
        )
        if (snapshot == null || snapshot.kind == FluidCloudReducer.Kind.IDLE) {
            cancel()
            return
        }
        val renderKey = RenderKey(snapshot, showDetails)
        if (lastRenderKey == renderKey) return

        ensureChannel()
        val notification = buildNotification(snapshot, showDetails)
        val isOngoing = snapshot.kind == FluidCloudReducer.Kind.RUNNING || snapshot.kind == FluidCloudReducer.Kind.WAITING
        lastRenderKey = renderKey
        lastPostedNotification = notification
        lastPostedIsOngoing = isOngoing
        if (!isOngoing) {
            AgentKeepAliveService.detachIfUsing(LIVE_ISLAND_NOTIFICATION_ID)
        }
        runCatching { nm?.notify(LIVE_ISLAND_NOTIFICATION_ID, notification) }
    }

    private fun buildNotification(
        snap: FluidCloudReducer.Snapshot,
        showDetails: Boolean,
    ): Notification {
        val accent = when (snap.kind) {
            FluidCloudReducer.Kind.RUNNING -> COLOR_RUNNING
            FluidCloudReducer.Kind.WAITING -> COLOR_WAITING
            FluidCloudReducer.Kind.DONE -> COLOR_COMPLETED
            FluidCloudReducer.Kind.ERROR -> COLOR_ERROR
            FluidCloudReducer.Kind.IDLE -> COLOR_RUNNING
        }

        val openIntent = if (!snap.threadId.isNullOrBlank() && !snap.isMultiSession) {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("keycode://threads/${Uri.encode(snap.threadId)}"),
                context,
                MainActivity::class.java,
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        val contentPi = PendingIntent.getActivity(
            context,
            LIVE_ISLAND_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissPi = PendingIntent.getBroadcast(
            context,
            LIVE_ISLAND_NOTIFICATION_ID + 2,
            Intent(context, NotificationActionReceiver::class.java).apply { action = ACTION_DISMISS_ISLAND },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val redactedBody = when (snap.kind) {
            FluidCloudReducer.Kind.WAITING -> "有 ${maxOf(1, snap.waitingCount)} 项请求等待处理"
            FluidCloudReducer.Kind.RUNNING -> "${maxOf(1, snap.activeCount)} 个任务运行中"
            FluidCloudReducer.Kind.DONE -> "任务已完成，解锁查看详情"
            FluidCloudReducer.Kind.ERROR -> "任务异常，解锁查看详情"
            FluidCloudReducer.Kind.IDLE -> "实时动态"
        }

        val isActiveJourney = snap.kind == FluidCloudReducer.Kind.RUNNING || snap.kind == FluidCloudReducer.Kind.WAITING
        val contentTitle = if (showDetails) snap.title else snap.hostname
        val contentText = if (showDetails) snap.subtitle else redactedBody
        val subText = if (showDetails) snap.hostname else "实时动态"

        val publicVersion = Notification.Builder(context, CHANNEL_LIVE_ISLAND)
            .setSmallIcon(Icon.createWithResource(context, R.drawable.ic_notification))
            .setContentTitle(snap.hostname)
            .setContentText(redactedBody)
            .setColor(accent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()

        val builder = Notification.Builder(context, CHANNEL_LIVE_ISLAND)
            .setSmallIcon(Icon.createWithResource(context, R.drawable.ic_notification))
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSubText(subText)
            .setColor(accent)
            .setColorized(false)
            .setOngoing(isActiveJourney)
            .setAutoCancel(!isActiveJourney)
            .setOnlyAlertOnce(true)
            .setGroup(NotificationHelper.GROUP_LIVE_STATUS)
            .setVisibility(if (showDetails) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setCategory(if (snap.kind == FluidCloudReducer.Kind.RUNNING) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setContentIntent(contentPi)
            .setDeleteIntent(dismissPi)

        if (showDetails && !snap.lastReplyEcho.isNullOrBlank()) {
            builder.setRemoteInputHistory(arrayOf(snap.lastReplyEcho))
        }

        when (snap.kind) {
            FluidCloudReducer.Kind.DONE -> builder.setTimeoutAfter(FluidCloudReducer.DONE_KEEP_MS)
            FluidCloudReducer.Kind.ERROR -> builder.setTimeoutAfter(FluidCloudReducer.ERROR_KEEP_MS)
            else -> Unit
        }

        if (snap.startedAtMs != null &&
            (snap.kind == FluidCloudReducer.Kind.RUNNING || snap.kind == FluidCloudReducer.Kind.WAITING)
        ) {
            builder.setWhen(snap.startedAtMs).setShowWhen(true).setUsesChronometer(true)
        } else {
            builder.setShowWhen(true)
        }

        if (Build.VERSION.SDK_INT >= 36) {
            if (isActiveJourney) {
                if (snap.shortChip.isNotBlank()) {
                    builder.setShortCriticalText(snap.shortChip)
                }
                val extras = Bundle().apply {
                    putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                }
                builder.addExtras(extras)
                builder.setStyle(buildProgressStyle(snap, showDetails))
            } else {
                builder.setStyle(
                    Notification.BigTextStyle()
                        .setBigContentTitle(contentTitle)
                        .setSummaryText(subText)
                        .bigText(if (showDetails) buildDetailBigText(snap) else redactedBody),
                )
            }
        } else {
            builder.setStyle(
                Notification.BigTextStyle()
                    .setBigContentTitle(contentTitle)
                    .bigText(if (showDetails) buildDetailBigText(snap) else redactedBody),
            )
        }

        if (showDetails && !snap.isMultiSession && !snap.threadId.isNullOrBlank()) {
            when (snap.kind) {
                FluidCloudReducer.Kind.RUNNING -> {
                    builder.addAction(buildQuickReplyAction(snap.threadId, isRunning = true, label = "追问/插话"))
                    val stopPi = PendingIntent.getBroadcast(
                        context,
                        LIVE_ISLAND_NOTIFICATION_ID + 1,
                        Intent(context, NotificationActionReceiver::class.java).apply {
                            action = ACTION_STOP_THREAD
                            putExtra(EXTRA_THREAD_ID, snap.threadId)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    val stopAction = Notification.Action.Builder(null, "■ 停止", stopPi)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        stopAction.setAuthenticationRequired(true)
                    }
                    builder.addAction(stopAction.build())
                }

                FluidCloudReducer.Kind.WAITING -> {
                    val req = snap.pendingRequest
                    if (req != null && req.method == "confirm") {
                        val approvePi = PendingIntent.getBroadcast(
                            context,
                            LIVE_ISLAND_NOTIFICATION_ID + 4,
                            Intent(context, NotificationActionReceiver::class.java).apply {
                                action = ACTION_APPROVE_REQUEST
                                putExtra(EXTRA_THREAD_ID, snap.threadId)
                                putExtra(EXTRA_REQUEST_ID, req.id)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        val approveAction = Notification.Action.Builder(null, "批准", approvePi)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            approveAction.setAuthenticationRequired(true)
                        }
                        builder.addAction(approveAction.build())

                        val denyPi = PendingIntent.getBroadcast(
                            context,
                            LIVE_ISLAND_NOTIFICATION_ID + 5,
                            Intent(context, NotificationActionReceiver::class.java).apply {
                                action = ACTION_DENY_REQUEST
                                putExtra(EXTRA_THREAD_ID, snap.threadId)
                                putExtra(EXTRA_REQUEST_ID, req.id)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        val denyAction = Notification.Action.Builder(null, "拒绝", denyPi)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            denyAction.setAuthenticationRequired(true)
                        }
                        builder.addAction(denyAction.build())
                    }
                }

                FluidCloudReducer.Kind.DONE -> {
                    builder.addAction(buildQuickReplyAction(snap.threadId, isRunning = false, label = "快捷回复"))
                    builder.addAction(Notification.Action.Builder(null, "收起", dismissPi).build())
                }

                FluidCloudReducer.Kind.ERROR -> {
                    builder.addAction(Notification.Action.Builder(null, "收起", dismissPi).build())
                }

                else -> Unit
            }
        }

        return builder.build()
    }

    private fun buildQuickReplyAction(
        threadId: String,
        isRunning: Boolean,
        label: String,
    ): Notification.Action {
        val remoteInput = RemoteInput.Builder(KEY_QUICK_REPLY_TEXT)
            .setLabel("发送消息到当前会话…")
            .build()
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_QUICK_REPLY
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_IS_RUNNING, isRunning)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context, LIVE_ISLAND_NOTIFICATION_ID + 3, intent, flags)
        val actionBuilder = Notification.Action.Builder(null, label, pi)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            actionBuilder.setAuthenticationRequired(true)
        }
        return actionBuilder.build()
    }

    private fun buildProgressStyle(
        snap: FluidCloudReducer.Snapshot,
        showDetails: Boolean,
    ): Notification.ProgressStyle {
        val style = Notification.ProgressStyle()
            .setProgressStartIcon(Icon.createWithResource(context, R.drawable.ic_notification))
        if (!showDetails) {
            style.setStyledByProgress(true)
            style.setProgressIndeterminate(true)
            return style
        }
        if (snap.isMultiSession && snap.concurrentThreads.size in 2..6) {
            style.setStyledByProgress(false)
            val slices = snap.concurrentThreads
            val total = slices.size
            val baseLen = 100 / total
            var cursor = 0
            slices.forEachIndexed { idx, slice ->
                val segLen = if (idx == total - 1) 100 - cursor else baseLen
                val color = if (slice.isWaiting) COLOR_WAITING else COLOR_RUNNING
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
                if (idx < total - 1 && cursor in 1..99) {
                    style.addProgressPoint(Notification.ProgressStyle.Point(cursor).setColor(color))
                }
            }
            style.setProgress(100)
            return style
        }

        style.setStyledByProgress(true)
        val todos = snap.todoItems
        if (todos.size in 2..12) {
            val total = todos.size
            val baseLen = 100 / total
            var cursor = 0
            todos.forEachIndexed { idx, item ->
                val segLen = if (idx == total - 1) 100 - cursor else baseLen
                val color = when {
                    snap.kind == FluidCloudReducer.Kind.DONE -> COLOR_COMPLETED
                    item.status == "completed" -> COLOR_COMPLETED
                    item.status == "in_progress" && snap.kind == FluidCloudReducer.Kind.WAITING -> COLOR_WAITING
                    item.status == "in_progress" -> COLOR_RUNNING
                    else -> COLOR_PENDING
                }
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
            }
            val done = todos.count { it.status == "completed" }
            val inProgress = todos.count { it.status == "in_progress" }
            val pct = (((done + inProgress * 0.5f) / total.toFloat()) * 100f).toInt().coerceIn(5, 100)
            style.setProgress(pct)
            return style
        }

        val done = snap.progressDone
        val total = snap.progressTotal
        if (done != null && total != null && total > 0) {
            val pct = ((done.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(5, 100)
            style.addProgressSegment(
                Notification.ProgressStyle.Segment(100).setColor(
                    if (snap.kind == FluidCloudReducer.Kind.WAITING) COLOR_WAITING else COLOR_RUNNING,
                ),
            )
            style.setProgress(pct)
        } else {
            style.setProgressIndeterminate(true)
        }
        return style
    }

    private fun buildDetailBigText(snap: FluidCloudReducer.Snapshot): String = buildString {
        append(snap.subtitle)
        if (!snap.userPrompt.isNullOrBlank() && !snap.subtitle.contains(snap.userPrompt.take(12))) {
            append("\n问：").append(snap.userPrompt)
        }
        if (!snap.replySummary.isNullOrBlank() && !snap.subtitle.contains(snap.replySummary.take(16))) {
            append("\n答：").append(snap.replySummary)
        }
        if (snap.todoItems.isNotEmpty()) {
            append("\n")
            snap.todoItems.take(5).forEachIndexed { idx, item ->
                if (idx > 0) append("\n")
                val mark = when (item.status) {
                    "completed" -> "✓"
                    "in_progress" -> "▸"
                    else -> "○"
                }
                append("$mark ${item.subject}")
            }
            if (snap.todoItems.size > 5) {
                append("\n… 共 ${snap.todoItems.size} 项任务")
            }
        }
    }
}
