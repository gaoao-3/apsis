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
import android.os.SystemClock
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.data.LiveStreamState
import dev.keycode.app.data.PendingUiRequest
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.TodoItem
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 流体云实时执行阶段（来源于当前会话的 liveStream 工具调用 / 思考 / 流式文本）。 */
enum class FluidLivePhase {
    IDLE,
    THINKING,
    TOOL,
    REPLYING,
}

/** 单个会话在流体云 / 实况通知里的摘要上下文（由 KeyCodeStore 异步填充）。 */
data class FluidThreadDigest(
    val latestPrompt: String? = null,
    val latestReply: String? = null,
    val todoItems: List<TodoItem> = emptyList(),
    val livePhase: FluidLivePhase = FluidLivePhase.IDLE,
    val liveChip: String? = null,
    val liveActionText: String? = null,
    val liveToolTotal: Int = 0,
    val liveToolCompleted: Int = 0,
    val liveThinkingPreview: String? = null,
)

/** 从 LiveStreamState 提炼简洁、人类可读的流体云实时动作与胶囊短标签。 */
internal object FluidCloudLiveAnalyzer {
    data class LiveSummary(
        val phase: FluidLivePhase,
        val chip: String?,
        val actionText: String?,
        val toolTotal: Int,
        val toolCompleted: Int,
        val thinkingPreview: String?,
        val replyPreview: String?,
    )

    fun analyze(live: LiveStreamState?): LiveSummary {
        if (live == null) {
            return LiveSummary(
                phase = FluidLivePhase.IDLE,
                chip = null,
                actionText = null,
                toolTotal = 0,
                toolCompleted = 0,
                thinkingPreview = null,
                replyPreview = null,
            )
        }
        val tools = live.toolCalls
        val total = tools.size
        val completed = tools.count { it.status != "running" }
        val activeTool = tools.lastOrNull { it.status == "running" }
        val replyPreview = FluidCloudMarkdown.stripMarkdownSummary(live.text, maxChars = 96)
        val thinkingPreview = extractLatestThinkingLine(live.thinking)

        if (activeTool != null) {
            val (chip, verb) = classifyTool(activeTool.toolName, activeTool.argsSummary, activeTool.taskKind, activeTool.taskLabel)
            val detail = activeTool.taskLabel?.takeIf { it.isNotBlank() }
                ?: simplifyToolArgs(activeTool.toolName, activeTool.argsSummary)
            val action = if (!detail.isNullOrBlank()) "$verb · $detail" else verb
            return LiveSummary(
                phase = FluidLivePhase.TOOL,
                chip = chip,
                actionText = action,
                toolTotal = total,
                toolCompleted = completed,
                thinkingPreview = thinkingPreview,
                replyPreview = replyPreview,
            )
        }

        if (!replyPreview.isNullOrBlank()) {
            return LiveSummary(
                phase = FluidLivePhase.REPLYING,
                chip = "回复中",
                actionText = null,
                toolTotal = total,
                toolCompleted = completed,
                thinkingPreview = thinkingPreview,
                replyPreview = replyPreview,
            )
        }

        if (!thinkingPreview.isNullOrBlank()) {
            return LiveSummary(
                phase = FluidLivePhase.THINKING,
                chip = "思考中",
                actionText = "思考 · $thinkingPreview",
                toolTotal = total,
                toolCompleted = completed,
                thinkingPreview = thinkingPreview,
                replyPreview = null,
            )
        }

        return LiveSummary(
            phase = FluidLivePhase.IDLE,
            chip = null,
            actionText = null,
            toolTotal = total,
            toolCompleted = completed,
            thinkingPreview = null,
            replyPreview = null,
        )
    }

    internal fun classifyTool(
        toolName: String,
        argsSummary: String,
        taskKind: String?,
        taskLabel: String?,
    ): Pair<String, String> {
        if (!taskKind.isNullOrBlank()) {
            return if (taskKind == "subagent") "子代理" to "子代理" else "后台中" to "后台任务"
        }
        val name = toolName.trim().lowercase(Locale.US)
        val args = argsSummary.lowercase(Locale.US)
        return when {
            name.contains("run_command") || name == "bash" || name == "shell" || name.contains("exec") -> {
                when {
                    args.contains("test") || args.contains("pytest") || args.contains("vitest") || args.contains("junit") ->
                        "测试中" to "测试"
                    args.contains("gradlew") || args.contains("build") || args.contains("compile") || args.contains("assemble") ->
                        "构建中" to "构建"
                    args.contains("adb ") -> "真机中" to "真机"
                    args.contains("git ") -> "Git中" to "Git"
                    else -> "跑命令" to "命令"
                }
            }
            name.contains("edit") || name.contains("patch") || name.contains("replace") -> "改代码" to "编辑"
            name.contains("write") || name.contains("create") -> "写文件" to "写入"
            name.contains("read") || name.contains("view") -> "读代码" to "阅读"
            name.contains("grep") || name.contains("find") || name.contains("search_web") ->
                if (name.contains("web")) "查资料" to "搜索" else "查代码" to "检索"
            name.contains("subagent") -> "子代理" to "子代理"
            name.contains("mcp") || name.contains("ctx_") -> "查记忆" to "记忆"
            name.contains("update_steps") || name.contains("todo") -> "规划中" to "更新计划"
            !taskLabel.isNullOrBlank() -> "执行中" to taskLabel.take(6)
            else -> "执行中" to toolName.substringAfterLast(':').take(12).ifBlank { "工具" }
        }
    }

    private fun simplifyToolArgs(toolName: String, argsSummary: String): String? {
        val clean = argsSummary.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return null
        val name = toolName.lowercase(Locale.US)
        if (name.contains("read") || name.contains("edit") || name.contains("write")) {
            // 优先提取文件名而非冗长绝对路径，流体云小卡片里更清爽
            val token = clean.split(' ').firstOrNull { it.contains('/') } ?: clean
            val base = token.substringAfterLast('/').trim('"', '\'', ',', ')')
            if (base.isNotEmpty() && base.length <= 36) return base
        }
        return if (clean.length > 44) clean.take(43).trimEnd() + "…" else clean
    }

    private fun extractLatestThinkingLine(thinking: String): String? {
        if (thinking.isBlank()) return null
        val lastLine = thinking
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .lastOrNull() ?: return null
        return FluidCloudMarkdown.stripMarkdownSummary(lastLine, maxChars = 48)
    }
}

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
        val livePhase: FluidLivePhase = FluidLivePhase.IDLE,
        val liveToolCompleted: Int = 0,
        val liveToolTotal: Int = 0,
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
    private var hasInitializedOnce = false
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
        hasInitializedOnce = false
        stickyLeadId = null
        recentEvent = null
    }

    private fun planSignature(thread: ThreadSummary, todos: List<TodoItem>): String? {
        if (todos.isNotEmpty()) {
            return todos.joinToString("|") { "${it.status}:${it.subject}" }
        }
        val summary = thread.todoSummary
        if (summary.total > 0) {
            return "${summary.completed}/${summary.skipped}/${summary.failed}/${summary.total}|${summary.activeSubject.orEmpty()}"
        }
        return null
    }

    private fun isAllCompleted(thread: ThreadSummary, todos: List<TodoItem>): Boolean {
        if (todos.isNotEmpty()) return todos.all { it.isResolved }
        return thread.todoSummary.isAllResolved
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
        emitTerminalSnapshots: Boolean = true,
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
                // 新进入运行态的回合用当前时刻作为精确计时起点；仅冷启动时发现早已在跑的任务才回退 updatedAt
                val defaultStart = if (!hasInitializedOnce) {
                    parseIsoMillis(t.updatedAt)?.takeIf { it <= nowMs && nowMs - it < 6 * 3600_000L } ?: nowMs
                } else {
                    nowMs
                }
                activeStartedAtById.putIfAbsent(t.id, defaultStart)
            } else if (previouslyActiveIds.contains(t.id)) {
                activeStartedAtById.remove(t.id)
                val hadIncomplete = incompletePlanSeenInTurn.remove(t.id)
                if (sig != null && allDone) completedPlanAlreadyShown[t.id] = sig
                val isErr = t.status == "error" || !t.lastError.isNullOrBlank()
                val allowed = emitTerminalSnapshots && (if (isErr) notifyOnError else notifyOnComplete)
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
        hasInitializedOnce = true
        previouslyActiveIds.clear()
        previouslyActiveIds.addAll(currentActive)

        if (!emitTerminalSnapshots) {
            recentEvent = null
        }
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
                val done = if (sup) null else (visibleTodos.count { it.isResolved }.takeIf { visibleTodos.isNotEmpty() } ?: t.todoSummary.resolved.takeIf { t.todoSummary.total > 0 })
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
            val doneCount = if (suppress) null else (visibleTodos.count { it.isResolved }.takeIf { visibleTodos.isNotEmpty() } ?: lead.todoSummary.resolved.takeIf { lead.todoSummary.total > 0 })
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
                val reqTitle = lead.pendingRequest?.title?.takeIf { it.isNotBlank() }
                val reqMsg = lead.pendingRequest?.message?.takeIf { it.isNotBlank() }
                when {
                    reqTitle != null && reqMsg != null -> "$reqTitle · ${reqMsg.take(48)}"
                    reqTitle != null -> reqTitle
                    reqMsg != null -> reqMsg.take(64)
                    else -> "$hostLabel · 等待你确认授权"
                }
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
            val doneCount = if (suppress) null else (visibleTodos.count { it.isResolved }.takeIf { visibleTodos.isNotEmpty() } ?: lead.todoSummary.resolved.takeIf { lead.todoSummary.total > 0 })
            val totalCount = if (suppress) null else (visibleTodos.size.takeIf { it > 0 } ?: lead.todoSummary.total.takeIf { it > 0 })
            val activeStep = lead.todoSummary.activeSubject?.takeIf { it.isNotBlank() }
                ?: visibleTodos.firstOrNull { it.isInProgress }?.let { it.activeForm.ifBlank { it.subject } }
            val engineLabel = displayEngine(lead.engine)
            val title = lead.title.ifBlank { "运行中会话" }
            val slices = if (running.size > 1) buildSlices(emptyList(), running, lead.id) else emptyList()
            val liveAction = digest?.liveActionText?.takeIf { it.isNotBlank() }
            val liveChip = digest?.liveChip?.takeIf { it.isNotBlank() }
            val chip = when {
                running.size > 1 -> "${running.size}进行"
                doneCount != null && totalCount != null -> "$doneCount/$totalCount"
                liveChip != null -> liveChip
                else -> inferRunningShortChip(activeStep, digest?.latestReply ?: lead.latestAssistantPreview)
            }.take(7)
            val finalTitle = if (running.size > 1) "${running.size} 个任务运行中" else "$engineLabel · $title"
            val liveReply = FluidCloudMarkdown.stripMarkdownSummary(digest?.latestReply, maxChars = 72)
            val sub = if (running.size > 1) {
                formatMultiSubtitle(slices, running.size)
            } else {
                when {
                    !liveAction.isNullOrBlank() && doneCount != null && totalCount != null ->
                        "Todo $doneCount/$totalCount · ▸ $liveAction"
                    !liveAction.isNullOrBlank() -> "▸ $liveAction"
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
                currentStepText = liveAction ?: activeStep,
                todoItems = visibleTodos,
                userPrompt = digest?.latestPrompt,
                replySummary = liveReply,
                lastReplyEcho = lastRepliesById[lead.id],
                concurrentThreads = slices,
                livePhase = digest?.livePhase ?: FluidLivePhase.IDLE,
                liveToolCompleted = digest?.liveToolCompleted ?: 0,
                liveToolTotal = digest?.liveToolTotal ?: 0,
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
            val doneCount = if (suppress) null else (visibleTodos.count { it.isResolved }.takeIf { visibleTodos.isNotEmpty() } ?: t.todoSummary.resolved.takeIf { t.todoSummary.total > 0 })
            val totalCount = if (suppress) null else (visibleTodos.size.takeIf { it > 0 } ?: t.todoSummary.total.takeIf { it > 0 })
            val failedCount = if (suppress) 0 else (visibleTodos.count { it.isFailed }.takeIf { visibleTodos.isNotEmpty() } ?: t.todoSummary.failed)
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
                    failedCount > 0 && totalCount != null ->
                        "$failedCount 项步骤失败 · 共 $totalCount 项"
                    doneCount != null && totalCount != null && doneCount >= totalCount ->
                        "全部 $totalCount 项 Todo 已完成 · 可快捷回复"
                    !digest?.latestPrompt.isNullOrBlank() -> "已完成「${digest!!.latestPrompt!!.take(36)}」"
                    else -> "本轮已完成 · 点击打开或快捷回复"
                }
                return Snapshot(
                    kind = Kind.DONE,
                    shortChip = when {
                        failedCount > 0 -> "${failedCount}失败"
                        doneCount != null && totalCount != null -> "$doneCount/${totalCount}完"
                        else -> "已完成"
                    },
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
        private const val COLOR_SKIPPED = 0xFF94A3B8.toInt()
        private const val COLOR_PENDING = 0xFFCBD5E1.toInt()
        private const val COLOR_WAITING = 0xFFF59E0B.toInt()
        private const val COLOR_ERROR = 0xFFEF4444.toInt()
        private const val STREAM_NOTIFY_THROTTLE_MS = 1_200L
    }

    private data class RenderKey(
        val snapshot: FluidCloudReducer.Snapshot,
        val showDetails: Boolean,
    )

    /** 结构性状态键：只要发生变化就 0ms 立即刷岛；仅正文流小幅刷新则走 1.2s 节流防系统频控。 */
    private data class StructuralKey(
        val kind: FluidCloudReducer.Kind,
        val threadId: String?,
        val activeCount: Int,
        val waitingCount: Int,
        val shortChip: String,
        val progressDone: Int?,
        val progressTotal: Int?,
        val livePhase: FluidLivePhase,
        val liveToolCompleted: Int,
        val liveToolTotal: Int,
        val showDetails: Boolean,
        val pendingRequestId: String?,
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
    private var lastStructuralKey: StructuralKey? = null
    private var lastNotifyElapsedMs: Long = 0L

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

    /** 将流式工具调用 / 思考 / 文本增量写入流体云上下文，返回是否有实质变化。 */
    fun updateLiveStream(threadId: String, live: LiveStreamState?): Boolean {
        val summary = FluidCloudLiveAnalyzer.analyze(live)
        val prev = digestsById[threadId] ?: FluidThreadDigest()
        val next = prev.copy(
            latestReply = summary.replyPreview ?: if (live == null) prev.latestReply else null,
            livePhase = summary.phase,
            liveChip = summary.chip,
            liveActionText = summary.actionText,
            liveToolTotal = summary.toolTotal,
            liveToolCompleted = summary.toolCompleted,
            liveThinkingPreview = summary.thinkingPreview,
        )
        if (next == prev) return false
        digestsById[threadId] = next
        return true
    }

    /** 新回合开始时清空上一轮残留的回复摘要与快捷回复回显，避免流体云串场。 */
    fun startNewTurn(threadId: String, userPrompt: String? = null) {
        lastRepliesById.remove(threadId)
        updateDigest(threadId) { prev ->
            prev.copy(
                latestPrompt = FluidCloudMarkdown.cleanPrompt(userPrompt) ?: prev.latestPrompt,
                latestReply = null,
                livePhase = FluidLivePhase.IDLE,
                liveChip = null,
                liveActionText = null,
                liveToolTotal = 0,
                liveToolCompleted = 0,
                liveThinkingPreview = null,
            )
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
        lastStructuralKey = null
        lastNotifyElapsedMs = 0L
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
        emitTerminalSnapshots: Boolean = false,
        skipDirectNotifyIfForegroundWillPromote: Boolean = false,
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
            emitTerminalSnapshots = emitTerminalSnapshots,
        )
        if (snapshot == null || snapshot.kind == FluidCloudReducer.Kind.IDLE) {
            cancel()
            return
        }
        val renderKey = RenderKey(snapshot, showDetails)
        if (lastRenderKey == renderKey) return

        val structuralKey = StructuralKey(
            kind = snapshot.kind,
            threadId = snapshot.threadId,
            activeCount = snapshot.activeCount,
            waitingCount = snapshot.waitingCount,
            shortChip = snapshot.shortChip,
            progressDone = snapshot.progressDone,
            progressTotal = snapshot.progressTotal,
            livePhase = snapshot.livePhase,
            liveToolCompleted = snapshot.liveToolCompleted,
            liveToolTotal = snapshot.liveToolTotal,
            showDetails = showDetails,
            pendingRequestId = snapshot.pendingRequest?.id,
        )
        val nowElapsed = SystemClock.elapsedRealtime()
        val isStructuralChange = structuralKey != lastStructuralKey
        if (!isStructuralChange && lastNotifyElapsedMs > 0L && nowElapsed - lastNotifyElapsedMs < STREAM_NOTIFY_THROTTLE_MS) {
            return
        }

        ensureChannel()
        val notification = buildNotification(snapshot, showDetails)
        val isOngoing = snapshot.kind == FluidCloudReducer.Kind.RUNNING || snapshot.kind == FluidCloudReducer.Kind.WAITING
        lastRenderKey = renderKey
        lastStructuralKey = structuralKey
        lastNotifyElapsedMs = nowElapsed
        lastPostedNotification = notification
        lastPostedIsOngoing = isOngoing
        if (!isOngoing) {
            AgentKeepAliveService.detachIfUsing(LIVE_ISLAND_NOTIFICATION_ID)
        }
        // 当保活服务紧接着就要用 startForeground(19268) 接管时跳过本次直发，消除 15ms 内重复 enqueue 导致的胶囊闪烁
        if (isOngoing && skipDirectNotifyIfForegroundWillPromote) {
            return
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
                Uri.parse("apsis://threads/${Uri.encode(snap.threadId)}"),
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
        // setSemanticAction 需要 API 28，项目 minSdk=26，Android 8.0/8.1 必须做版本守卫
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            actionBuilder.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            actionBuilder.setAuthenticationRequired(true)
        }
        return actionBuilder.build()
    }

    @androidx.annotation.RequiresApi(36)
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
                    snap.kind == FluidCloudReducer.Kind.DONE && !item.isFailed -> COLOR_COMPLETED
                    item.isFailed -> COLOR_ERROR
                    item.isCompleted -> COLOR_COMPLETED
                    item.isSkipped -> COLOR_SKIPPED
                    item.isInProgress && snap.kind == FluidCloudReducer.Kind.WAITING -> COLOR_WAITING
                    item.isInProgress -> COLOR_RUNNING
                    else -> COLOR_PENDING
                }
                style.addProgressSegment(Notification.ProgressStyle.Segment(segLen).setColor(color))
                cursor += segLen
            }
            val done = todos.count { it.isResolved }
            val inProgress = todos.count { it.isInProgress }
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
        } else if (snap.kind == FluidCloudReducer.Kind.WAITING) {
            style.setStyledByProgress(false)
            style.addProgressSegment(Notification.ProgressStyle.Segment(75).setColor(COLOR_WAITING))
            style.addProgressSegment(Notification.ProgressStyle.Segment(25).setColor(COLOR_PENDING))
            style.setProgress(75)
        } else if (snap.livePhase != FluidLivePhase.IDLE || snap.liveToolTotal > 0) {
            // 无 Todo 时按真实执行阶段（思考 -> 工具推进 -> 流式回复）合成确定性彩色分段进度条，告别单调无限转圈
            style.setStyledByProgress(false)
            val pct = computePhaseProgress(snap.livePhase, snap.liveToolCompleted, snap.liveToolTotal)
            val doneSeg = when (snap.livePhase) {
                FluidLivePhase.REPLYING -> 72
                FluidLivePhase.TOOL -> ((snap.liveToolCompleted.toFloat() / (snap.liveToolTotal + 1).coerceAtLeast(2)) * 75f).toInt().coerceIn(0, 72)
                else -> 0
            }
            val activeSeg = (pct - doneSeg).coerceAtLeast(12).coerceAtMost(100 - doneSeg)
            val remainSeg = (100 - doneSeg - activeSeg).coerceAtLeast(0)
            if (doneSeg > 0) {
                style.addProgressSegment(Notification.ProgressStyle.Segment(doneSeg).setColor(COLOR_COMPLETED))
            }
            if (activeSeg > 0) {
                style.addProgressSegment(Notification.ProgressStyle.Segment(activeSeg).setColor(COLOR_RUNNING))
            }
            if (remainSeg > 0) {
                style.addProgressSegment(Notification.ProgressStyle.Segment(remainSeg).setColor(COLOR_PENDING))
            }
            style.setProgress(pct)
        } else {
            style.setProgressIndeterminate(true)
        }
        return style
    }

    internal fun computePhaseProgress(
        phase: FluidLivePhase,
        toolCompleted: Int,
        toolTotal: Int,
    ): Int = when (phase) {
        FluidLivePhase.REPLYING -> 88
        FluidLivePhase.TOOL -> {
            val denom = (toolTotal + 1).coerceAtLeast(2).toFloat()
            val ratio = (toolCompleted + 0.5f) / denom
            (25 + (ratio * 55f).toInt()).coerceIn(28, 82)
        }
        FluidLivePhase.THINKING -> if (toolCompleted > 0) 64 else 18
        FluidLivePhase.IDLE -> if (toolTotal > 0) 45 else 15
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
                    "skipped" -> "–"
                    "failed" -> "✕"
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
