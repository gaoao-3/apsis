package dev.keycode.app.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.isActive
import dev.keycode.app.ApsisDeepLinkParser
import dev.keycode.app.service.AgentKeepAliveService
import dev.keycode.app.service.AppUpdateController
import dev.keycode.app.service.ApsisPushManager
import dev.keycode.app.service.FluidCloudLiveUpdates
import dev.keycode.app.service.FluidCloudMarkdown
import dev.keycode.app.service.KeepAlivePolicy
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.share.SharedDraftPayload
import dev.keycode.app.ui.components.QueuedMessageItem
import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.KeyCodeThreadScheduler
import dev.keycode.app.ui.theme.KeyedAdaptiveCoalescer
import dev.keycode.app.ui.theme.SingleAdaptiveCoalescer
import dev.keycode.app.widget.WidgetQuotaEntry
import dev.keycode.app.widget.WidgetQuotaSnapshot
import dev.keycode.app.widget.WidgetSessionItem
import dev.keycode.app.widget.WidgetSessionsSnapshot
import dev.keycode.app.widget.WidgetSnapshotStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.coroutines.resume
import kotlin.math.min

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

data class KeyCodeUiState(
    val preferencesLoaded: Boolean = false,
    val preferences: AppPreferences = AppPreferences(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val connectionError: String? = null,
    val hostname: String = "",
    val homeDir: String = "",
    val latencyMs: Long? = null,
    /** 内置 Tailscale 隧道状态（未启用时为 STOPPED）。 */
    val tsnetStatus: TsnetTunnel.Status = TsnetTunnel.Status(),
    val projects: List<ProjectRecord> = emptyList(),
    val threads: List<ThreadSummary> = emptyList(),
    val archivedThreads: List<ThreadSummary> = emptyList(),
    val models: List<ModelDescriptor> = emptyList(),
    val commands: List<SlashCommandDescriptor> = emptyList(),
    val agyCommands: List<SlashCommandDescriptor> = emptyList(),
    /** Antigravity ACP 引擎可用的账号（每个影子 HOME 一个）。 */
    val agyAccounts: List<AgyAccountInfo> = emptyList(),
    val disabledAgyAccounts: List<AgyAccountInfo> = emptyList(),
    val defaultAgyAccountId: String? = null,
    /** 单实例 Antigravity 托管运行时状态与 ACP 认证状态。 */
    val antigravityRuntime: AntigravityRuntimeStatus? = null,
    val antigravityAuth: AntigravityAuthStatus? = null,
    val antigravityRuntimeBusy: Boolean = false,
    val agyQuotaRefreshingAll: Boolean = false,
    val agyQuotaRefreshingIds: Set<String> = emptySet(),
    val agyQuotaRefreshIntervalMinutes: Int = 30,
    val channels: List<AgentChannel> = emptyList(),
    val piProviders: List<PiModelProviderSummary> = emptyList(),
    val harnessModels: Map<String, List<ModelDescriptor>> = emptyMap(),
    val titleNaming: ThreadTitleNamingSettings = ThreadTitleNamingSettings(),
    val titleCandidateModels: List<ThreadTitleCandidateModel> = emptyList(),
    val piModelsFilePath: String = "",
    val activeThreadDetail: ThreadDetail? = null,
    val showArchived: Boolean = false,
    val hostStatus: HostStatusResponse? = null,
    val usageStats: UsageResponse? = null,
    val homeUsageStats30d: UsageResponse? = null,
    val usageDays: Int = 30,
    val usageScope: String = "all",
    val usageLoading: Boolean = false,
    /** FCM 离线推送状态与本机设备令牌。 */
    val fcmConfiguredInApp: Boolean = false,
    val fcmToken: String? = null,
    val pushStatus: PushStatusResponse? = null,
    /** 工作区页面产物缓存（最新在前，随 WS artifact.updated 实时刷新）。 */
    val artifacts: List<ArtifactSummary> = emptyList(),
    /** 按会话 ID 存储的客户端待发消息队列（运行中排队，回合结束后自动发送）。 */
    val queuedMessagesByThread: Map<String, List<QueuedMessageItem>> = emptyMap(),
    /** 从用量页 / 主机页 / 通知深链跳转到主壳层会话的待消费线程 ID，消除双 ChatScreen 分裂。 */
    val pendingShellThreadId: String? = null,
    /** P4-3 桌面小组件一键新会话深链标记。 */
    val pendingOpenNewSession: Boolean = false,
    /** P3-2 全局活动中心汇总（跨会话待审批、运行中、排队、巡检告警与刚完成回合）。 */
    val activityFeed: ActivityFeedResponse? = null,
    val activityLoading: Boolean = false,
    /** P3-2 本地持久化离线待发箱（断网时自动暂存，重连后按 FIFO 自动补发）。 */
    val offlineOutbox: List<OfflineOutboxItem> = emptyList(),
    /** 后台运行结束但用户尚未切入查看的会话 ID 集合（对齐 t3code 未读完成态）。 */
    val unseenCompletedThreadIds: Set<String> = emptySet(),
    /** 输入框内留有未发送草稿文字的会话 ID 集合（对齐 t3code 草稿笔标）。 */
    val unsentDraftThreadIds: Set<String> = emptySet(),
    /** Wave P12-3: 按会话 ID 持久化的关键回复书签（消息 ID 列表，按收藏顺序）。 */
    val bookmarkedMessageIdsByThread: Map<String, List<String>> = emptyMap(),
    /** Milestone 1: 多宿主机同时在线后台监听快照（key = environmentId，不含当前激活主机）。 */
    val peerHostSnapshots: Map<String, RemoteHostSnapshot> = emptyMap(),
    /** Milestone 3: 跨宿主机待审批入网设备请求（含当前激活主机与后台在线宿主机）。 */
    val pendingJoinRequests: List<PendingHostJoinRequest> = emptyList(),
)

internal fun computeUnseenCompletedThreads(
    prevThreads: List<ThreadSummary>,
    nextThreads: List<ThreadSummary>,
    activeThreadId: String?,
    currentUnseen: Set<String>,
): Set<String> {
    val prevById = prevThreads.associateBy { it.id }
    val aliveIds = nextThreads.map { it.id }.toSet()
    val updated = currentUnseen.filterTo(LinkedHashSet()) { it in aliveIds && it != activeThreadId }
    for (t in nextThreads) {
        if (t.id == activeThreadId) continue
        val nextSwarmActive = t.swarmSummary?.active == true
        if (t.status == "running" || t.isCompacting || nextSwarmActive) {
            updated.remove(t.id)
            continue
        }
        val prev = prevById[t.id]
        val prevWasActive = prev != null && (
            prev.status == "running" ||
                prev.status == "waiting" ||
                prev.swarmSummary?.active == true
            )
        if (prevWasActive && t.status == "idle") {
            updated.add(t.id)
        }
    }
    return updated
}

internal fun toggleBookmarkIdList(
    current: List<String>,
    messageId: String,
    maxPerThread: Int = 30,
): List<String> {
    val cleanId = messageId.trim()
    if (cleanId.isEmpty()) return current
    return if (cleanId in current) {
        current.filterNot { it == cleanId }
    } else {
        (current + cleanId).distinct().takeLast(maxPerThread)
    }
}

class KeyCodeStore(private val appContext: Context) {
    val api = KeyCodeApi()
    private val sseClient = ThreadSseClient(api.httpClient)
    val prefs = PreferencesStore(appContext)
    private val antigravityBusyOps = AtomicInteger(0)

    private inline fun <T> withAntigravityBusy(block: () -> T): T {
        val count = antigravityBusyOps.incrementAndGet()
        if (count == 1) {
            _state.update { it.copy(antigravityRuntimeBusy = true) }
        }
        return try {
            block()
        } finally {
            val remaining = antigravityBusyOps.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0) {
                _state.update { it.copy(antigravityRuntimeBusy = false) }
            }
        }
    }
    val fluidCloud = FluidCloudLiveUpdates(appContext)
    val appUpdater = AppUpdateController(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 全局唯一 Hub 实时语音通话控制器，跨页面切换/旋转屏幕保持通话不断线。 */
    val voiceCallController = dev.keycode.app.voice.HubVoiceCallController(
        appContext = appContext,
        scope = scope,
        baseClient = api.httpClient,
    )

    private val _state = MutableStateFlow(KeyCodeUiState())
    val state: StateFlow<KeyCodeUiState> = _state.asStateFlow()

    /** Real-time Swarm file/transcript update notifications pushed over WS/SSE (`swarm.updated`). */
    private val _swarmUpdates = MutableSharedFlow<SwarmUpdatedEvent>(extraBufferCapacity = 32)
    val swarmUpdates: SharedFlow<SwarmUpdatedEvent> = _swarmUpdates.asSharedFlow()

    /** 高频流式增量按调度器帧预算自适应合帧（首包/结束帧 0ms 直通，动画与拥塞期间自动拉宽合帧）。 */
    private val streamDeltaCoalescer = KeyedAdaptiveCoalescer<String, LiveStreamState?>(
        scheduler = KeyCodeMotionScheduler.Global,
        scope = scope,
        baseWindowMs = 16L,
    ) { tid, live ->
        var appliedLive: LiveStreamState? = live
        _state.update { st ->
            val cur = st.activeThreadDetail
            if (cur?.thread?.id == tid) {
                val safeLive = sanitizeLiveStreamForMessages(cur.messages, live)
                appliedLive = safeLive
                st.copy(activeThreadDetail = cur.copy(liveStream = safeLive))
            } else {
                st
            }
        }
        val liveChanged = fluidCloud.updateLiveStream(tid, appliedLive)
        if (liveChanged) {
            syncKeepAliveService()
        }
    }

    /** Per-thread sequence + in-flight override preventing WS snapshots or older RPCs from snapping thinking depth back. */
    private val thinkingUpdateSeq = ConcurrentHashMap<String, AtomicInteger>()
    private val inFlightThinkingOverride = ConcurrentHashMap<String, Pair<Int, String>>()

    /** 列表快照自适应合帧，避免流式心跳与侧栏/转场动画争抢主线程重组预算。 */
    private val shellSnapshotCoalescer = SingleAdaptiveCoalescer<List<ThreadSummary>>(
        scheduler = KeyCodeMotionScheduler.Global,
        scope = scope,
        baseWindowMs = 32L,
    ) { list ->
        var nextActiveDetail: ThreadDetail? = null
        var refreshLevelsForThreadId: String? = null
        val adjustedList = list.map { t ->
            val override = inFlightThinkingOverride[t.id]
            if (override != null && t.thinkingLevel != override.second) {
                t.copy(thinkingLevel = override.second)
            } else {
                t
            }
        }
        _state.update { st ->
            val activeDetail = st.activeThreadDetail
            val updatedThread = activeDetail?.let { d -> adjustedList.find { it.id == d.thread.id } }
            val nextDetail = if (activeDetail != null && updatedThread != null) {
                if (updatedThread.modelId != activeDetail.thread.modelId) {
                    refreshLevelsForThreadId = updatedThread.id
                }
                activeDetail.copy(thread = updatedThread).also { nextActiveDetail = it }
            } else {
                activeDetail
            }
            val nextActiveThreads = adjustedList.filter { it.archivedAt == null }
            st.copy(
                threads = nextActiveThreads,
                activeThreadDetail = nextDetail,
                unseenCompletedThreadIds = computeUnseenCompletedThreads(
                    prevThreads = st.threads,
                    nextThreads = nextActiveThreads,
                    activeThreadId = nextDetail?.thread?.id,
                    currentUnseen = st.unseenCompletedThreadIds,
                ),
            )
        }
        nextActiveDetail?.let { cacheThreadDetail(it) }
        refreshLevelsForThreadId?.let { tid ->
            if (!inFlightThinkingOverride.containsKey(tid)) {
                scope.launch { openThread(tid) }
            }
        }
        syncKeepAliveService()
    }

    /**
     * Race-proof thinking depth update: optimistically updates UI & cache at 0ms, shields against
     * intervening WS `shell.snapshot` bounce while in flight, drops stale out-of-order responses,
     * and rolls back cleanly if the latest request fails.
     */
    suspend fun updateThreadThinking(
        threadId: String,
        level: String,
    ): Result<KeyCodeApi.ModelThinkingUpdateResult> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("未连接宿主机"))
        val seq = thinkingUpdateSeq.computeIfAbsent(threadId) { AtomicInteger(0) }.incrementAndGet()
        val prevDetail = _state.value.activeThreadDetail?.takeIf { it.thread.id == threadId }
        val prevThread = prevDetail?.thread ?: _state.value.threads.find { it.id == threadId }
        val prevLevels = prevDetail?.availableThinkingLevels
        val token = seq to level
        inFlightThinkingOverride[threadId] = token
        applyLocalModelThinkingUpdate(threadId = threadId, thinkingLevel = level)

        val result = runCatching {
            api.updateModelAndThinking(
                creds = creds,
                threadId = threadId,
                thinkingLevel = level,
            )
        }

        val isLatest = thinkingUpdateSeq[threadId]?.get() == seq
        inFlightThinkingOverride.remove(threadId, token)
        if (!isLatest) {
            return result
        }

        result.onSuccess { res ->
            applyLocalModelThinkingUpdate(
                threadId = threadId,
                thinkingLevel = res.thread?.thinkingLevel ?: level,
                availableThinkingLevels = res.availableThinkingLevels,
                updatedThread = res.thread,
            )
        }.onFailure {
            if (prevThread != null) {
                applyLocalModelThinkingUpdate(
                    threadId = threadId,
                    availableThinkingLevels = prevLevels,
                    updatedThread = prevThread,
                )
            }
        }
        return result
    }

    /**
     * Immediately applies a model or thinking-level update to local state and the LRU detail cache
     * (optimistically before the HTTP call settles, and authoritatively from the response) so the
     * segmented thinking control responds at 0ms without depending on WS `shell.snapshot` latency.
     */
    fun applyLocalModelThinkingUpdate(
        threadId: String,
        thinkingLevel: String? = null,
        availableThinkingLevels: List<String>? = null,
        updatedThread: ThreadSummary? = null,
    ) {
        var nextActiveDetail: ThreadDetail? = null
        _state.update { st ->
            val patchThread: (ThreadSummary) -> ThreadSummary = { cur ->
                when {
                    updatedThread != null -> updatedThread
                    thinkingLevel != null -> cur.copy(thinkingLevel = thinkingLevel)
                    else -> cur
                }
            }
            val nextThreads = st.threads.map { t ->
                if (t.id == threadId) patchThread(t) else t
            }
            val curDetail = st.activeThreadDetail
            val nextDetail = if (curDetail != null && curDetail.thread.id == threadId) {
                curDetail.copy(
                    thread = patchThread(curDetail.thread),
                    availableThinkingLevels = availableThinkingLevels ?: curDetail.availableThinkingLevels,
                ).also { nextActiveDetail = it }
            } else {
                curDetail
            }
            st.copy(
                threads = nextThreads,
                activeThreadDetail = nextDetail,
            )
        }
        if (nextActiveDetail != null) {
            cacheThreadDetail(nextActiveDetail!!)
        } else {
            synchronized(detailCacheLock) {
                val cached = threadDetailCache[threadId]
                if (cached != null) {
                    val patched = updatedThread
                        ?: thinkingLevel?.let { cached.thread.copy(thinkingLevel = it) }
                        ?: cached.thread
                    threadDetailCache[threadId] = cached.copy(
                        thread = patched,
                        availableThinkingLevels = availableThinkingLevels ?: cached.availableThinkingLevels,
                    )
                }
            }
        }
    }

    /** Mode ("auto"/"steer"/"follow_up") used for each optimistic bubble, so a retry resends the same way. */
    private val localModes = mutableMapOf<String, String>()
    /** 系统分享页暂存到指定会话的草稿（文本 + 本地拷贝文件），打开 ChatScreen 时消费。 */
    private val stagedSharedDrafts = ConcurrentHashMap<String, SharedDraftPayload>()

    fun stageSharedDraft(threadId: String, payload: SharedDraftPayload) {
        stagedSharedDrafts[threadId] = payload
    }

    fun consumeSharedDraft(threadId: String): SharedDraftPayload? = stagedSharedDrafts.remove(threadId)

    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var connectJob: Job? = null
    private var tsnetJob: Job? = null
    private var tsnetAutoBootstrapped = false
    private var sseJob: Job? = null
    @Volatile private var sseActiveThreadId: String? = null
    @Volatile private var sseConnected: Boolean = false
    private var subscribedThreadId: String? = null
    private var activeCredentials: ConnectionCredentials? = null
    private var retryAttempt = 0
    private var keepAlivePermissionGranted = NotificationHelper.hasNotificationPermission(appContext)
    @Volatile
    private var lastSettledSeenAtMs: Long = System.currentTimeMillis()
    @Volatile
    private var prevActiveRunsForGrace: Int = 0
    @Volatile
    private var idleGraceUntilMs: Long = 0L
    private var idleGraceJob: Job? = null
    private var pingJob: Job? = null
    private var backgroundMetaJob: Job? = null
    private var usageFetchJob: Job? = null
    private var widgetSyncJob: Job? = null
    @Volatile private var lastBackgroundAtMs: Long = 0L

    /** Milestone 1: 非当前激活宿主机的轻量后台在线监听池（独立 WS + 引导快照）。 */
    private val peerHostLock = Any()
    private val peerHostSignatures = HashMap<String, String>()
    private val peerHostJobs = HashMap<String, Job>()
    private val peerHostSockets = HashMap<String, WebSocket>()
    /** 最近访问过的会话详情内存缓存（LRU 上限 10 条），切回会话或从后台恢复时 0ms 秒开再后台刷新。 */
    private val detailCacheLock = Any()
    private val threadDetailCache = object : LinkedHashMap<String, ThreadDetail>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ThreadDetail>?): Boolean = size > 10
    }

    private fun cacheThreadDetail(detail: ThreadDetail) {
        synchronized(detailCacheLock) {
            threadDetailCache[detail.thread.id] = detail
        }
    }

    fun peekCachedThreadDetail(threadId: String): ThreadDetail? =
        synchronized(detailCacheLock) { threadDetailCache[threadId] }

    private fun clearThreadDetailCache() {
        synchronized(detailCacheLock) { threadDetailCache.clear() }
    }

    init {
        startPingLoop()
        scope.launch {
            val savedOutbox = runCatching { prefs.loadOfflineOutbox() }.getOrDefault(emptyList())
            if (savedOutbox.isNotEmpty()) {
                _state.update { it.copy(offlineOutbox = savedOutbox) }
            }
        }
        scope.launch {
            val savedDrafts = runCatching { prefs.loadThreadDrafts() }.getOrDefault(emptyMap())
            if (savedDrafts.isNotEmpty()) {
                val mergedKeys = synchronized(threadDraftsLock) {
                    // 不覆盖冷启期间用户已经敲入的新草稿
                    for ((tid, txt) in savedDrafts) {
                        if (!threadDrafts.containsKey(tid) && txt.isNotBlank()) {
                            threadDrafts[tid] = txt
                        }
                    }
                    threadDrafts.keys.toSet()
                }
                _state.update { st ->
                    st.copy(unsentDraftThreadIds = st.unsentDraftThreadIds + mergedKeys)
                }
            }
        }
        scope.launch {
            val savedBookmarks = runCatching { prefs.loadThreadBookmarks() }.getOrDefault(emptyMap())
            if (savedBookmarks.isNotEmpty()) {
                _state.update { st ->
                    val merged = LinkedHashMap(savedBookmarks)
                    for ((tid, ids) in st.bookmarkedMessageIdsByThread) {
                        if (ids.isNotEmpty()) {
                            merged[tid] = ((merged[tid].orEmpty()) + ids).distinct().takeLast(30)
                        }
                    }
                    st.copy(bookmarkedMessageIdsByThread = merged)
                }
            }
        }
        scope.launch {
            TsnetTunnel.statusFlow.collect { tsStatus ->
                _state.update { it.copy(tsnetStatus = tsStatus) }
            }
        }
        scope.launch {
            prefs.flow.collectLatest { pref ->
                _state.update { it.copy(preferencesLoaded = true, preferences = pref) }
                if (!tsnetAutoBootstrapped) {
                    tsnetAutoBootstrapped = true
                    if (pref.tsnetEnabled && tsnetJob == null && TsnetTunnel.status().phase == TsnetTunnel.Phase.STOPPED) {
                        startTsnetTunnel()
                    }
                }
                val prevCreds = activeCredentials
                activeCredentials = pref.credentials
                if (pref.credentials == null) {
                    disconnectWs()
                    stopAllPeerWatchers(preserveSnapshots = false)
                    stopThreadSse()
                    pingJob?.cancel()
                    clearThreadDetailCache()
                    antigravityBusyOps.set(0)
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.DISCONNECTED,
                            connectionError = null,
                            projects = emptyList(),
                            threads = emptyList(),
                            models = emptyList(),
                            commands = emptyList(),
                            agyAccounts = emptyList(),
                            disabledAgyAccounts = emptyList(),
                            defaultAgyAccountId = null,
                            antigravityRuntime = null,
                            antigravityAuth = null,
                            antigravityRuntimeBusy = false,
                            agyQuotaRefreshingAll = false,
                            agyQuotaRefreshingIds = emptySet(),
                            channels = emptyList(),
                            piProviders = emptyList(),
                            harnessModels = emptyMap(),
                            titleNaming = ThreadTitleNamingSettings(),
                            titleCandidateModels = emptyList(),
                            piModelsFilePath = "",
                            activeThreadDetail = null,
                            peerHostSnapshots = emptyMap(),
                        )
                    }
                } else {
                    if (prevCreds != pref.credentials) {
                        antigravityBusyOps.set(0)
                        _state.update {
                            it.copy(
                                antigravityRuntime = null,
                                antigravityAuth = null,
                                antigravityRuntimeBusy = false,
                            )
                        }
                        connectAndBootstrap(pref.credentials)
                    }
                    syncPeerHostWatchers(pref.savedHosts, pref.credentials)
                }
                syncKeepAliveService()
            }
        }
    }

    fun onPermissionStatusChanged() {
        keepAlivePermissionGranted = NotificationHelper.hasNotificationPermission(appContext)
        syncKeepAliveService()
    }

    /** App 进入后台：记录时间、暂停前台心跳与伴随宿主机轻量监听，并立刻同步流体云，确保切到桌面/其他应用瞬间上岛。 */
    fun onAppBackground() {
        lastBackgroundAtMs = SystemClock.elapsedRealtime()
        pingJob?.cancel()
        pingJob = null
        stopAllPeerWatchers(preserveSnapshots = true)
        syncKeepAliveService()
    }

    /**
     * App 回到前台：
     * - 立刻同步流体云（若当前正停留在运行中会话则 0ms 收起状态栏胶囊）；
     * - 清理 Android Doze / 切网后残留的半开死连接，避免首包卡在 60s 超时上；
     * - 若离开较久或连接已断开，立刻跳过退避重新选路并重连，同时自动补拉当前停留的会话详情。
     */
    fun onAppForeground() {
        val now = SystemClock.elapsedRealtime()
        val awayMs = if (lastBackgroundAtMs > 0L) (now - lastBackgroundAtMs).coerceAtLeast(0L) else 0L
        lastBackgroundAtMs = 0L
        startPingLoop()
        syncKeepAliveService()

        val creds = activeCredentials ?: _state.value.preferences.credentials ?: return
        activeCredentials = creds
        syncPeerHostWatchers(_state.value.preferences.savedHosts, creds)

        val st = _state.value
        val needsFullReconnect =
            awayMs >= 15_000L ||
                st.connectionState != ConnectionState.CONNECTED ||
                webSocket == null
        val activeTid = subscribedThreadId
        val missingDetail = activeTid != null && st.activeThreadDetail?.thread?.id != activeTid

        if (needsFullReconnect || awayMs >= 5_000L || missingDetail) {
            api.evictIdleConnections()
            if (st.preferences.tsnetEnabled) {
                val tsPhase = TsnetTunnel.status().phase
                if (tsPhase == TsnetTunnel.Phase.STOPPED || tsPhase == TsnetTunnel.Phase.FAILED || api.currentSocksPort() == null) {
                    startTsnetTunnel()
                }
            }
            if (needsFullReconnect) {
                retryAttempt = 0
                reconnectJob?.cancel()
                reconnectJob = null
                connectAndBootstrap(creds)
            } else if (activeTid != null) {
                scope.launch { openThread(activeTid) }
            }
        }
    }

    /** 用户手动点击重连/重试时立即清池、跳过退避并恢复会话。 */
    fun reconnectNow(threadIdToReload: String? = subscribedThreadId) {
        val creds = activeCredentials ?: _state.value.preferences.credentials ?: return
        activeCredentials = creds
        api.evictIdleConnections()
        retryAttempt = 0
        reconnectJob?.cancel()
        reconnectJob = null
        if (_state.value.preferences.tsnetEnabled) {
            val tsPhase = TsnetTunnel.status().phase
            if (tsPhase == TsnetTunnel.Phase.STOPPED || tsPhase == TsnetTunnel.Phase.FAILED || api.currentSocksPort() == null) {
                startTsnetTunnel()
            }
        }
        connectAndBootstrap(creds)
        stopAllPeerWatchers(preserveSnapshots = true)
        syncPeerHostWatchers(_state.value.preferences.savedHosts, creds)
        if (!threadIdToReload.isNullOrBlank()) {
            scope.launch { openThread(threadIdToReload) }
        }
    }

    private fun closeWebSocketOnly() {
        runCatching { webSocket?.cancel() }
        webSocket = null
    }

    /** 轻量前台保活服务检测到系统网络切换（Wi-Fi/5G/VPN）时触发秒级重连与漏消息补拉。 */
    fun onBackgroundNetworkChanged() {
        voiceCallController.onNetworkChanged()
        val creds = activeCredentials ?: _state.value.preferences.credentials ?: return
        activeCredentials = creds
        if (NotificationHelper.isAppForeground) return
        api.evictIdleConnections()
        if (_state.value.preferences.tsnetEnabled) {
            val tsPhase = TsnetTunnel.status().phase
            if (tsPhase == TsnetTunnel.Phase.STOPPED || tsPhase == TsnetTunnel.Phase.FAILED || api.currentSocksPort() == null) {
                startTsnetTunnel()
            }
        }
        val ws = webSocket
        if (ws == null || _state.value.connectionState != ConnectionState.CONNECTED) {
            retryAttempt = 0
            reconnectJob?.cancel()
            reconnectJob = null
            connectAndBootstrap(creds)
        } else {
            val sent = runCatching { ws.send("""{"type":"ping"}""") }.getOrDefault(false)
            if (!sent) {
                closeWebSocketOnly()
                retryAttempt = 0
                connectAndBootstrap(creds)
            } else {
                scope.launch { catchUpMissedSettledAlerts(creds) }
            }
        }
    }

    /** 轻量前台保活服务的 45s 后台低频心跳：探活 WebSocket，若假死则立即自愈并补拉漏提醒。 */
    fun keepAliveHeartbeatTick() {
        val creds = activeCredentials ?: _state.value.preferences.credentials ?: return
        activeCredentials = creds
        val ws = webSocket
        if (ws == null || _state.value.connectionState != ConnectionState.CONNECTED) {
            onBackgroundNetworkChanged()
            return
        }
        val ok = runCatching { ws.send("""{"type":"ping"}""") }.getOrDefault(false)
        if (!ok) {
            closeWebSocketOnly()
            onBackgroundNetworkChanged()
        }
    }

    private suspend fun catchUpMissedSettledAlerts(creds: ConnectionCredentials) {
        val pref = _state.value.preferences
        if (!pref.backgroundNotificationsEnabled) return
        val since = lastSettledSeenAtMs
        val resp = runCatching { api.getMissedSettledEvents(creds, since) }.getOrNull() ?: return
        if (resp.nowMs > lastSettledSeenAtMs) {
            lastSettledSeenAtMs = resp.nowMs
        }
        resp.events.forEach { alert ->
            if (alert.occurredAtMs > lastSettledSeenAtMs) {
                lastSettledSeenAtMs = alert.occurredAtMs
            }
            NotificationHelper.postAgentAlert(
                context = appContext,
                alert = alert,
                notifyOnComplete = pref.notifyOnComplete,
                notifyOnError = pref.notifyOnError,
                notifyOnApproval = pref.notifyOnApproval,
                notifySound = pref.notifySound,
                showDetails = pref.liveUpdatesShowDetails,
            )
        }
    }

    fun setKeepAliveMode(mode: KeepAliveMode) {
        scope.launch {
            prefs.setKeepAliveMode(mode)
        }
    }

    private fun syncKeepAliveService() {
        val st = _state.value
        val pref = st.preferences
        val activeRuns = st.threads.count {
            it.archivedAt == null && (
                it.status == "running" ||
                    it.status == "waiting" ||
                    it.swarmSummary?.active == true
                )
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (activeRuns > 0) {
            idleGraceUntilMs = 0L
            idleGraceJob?.cancel()
            idleGraceJob = null
        } else if (prevActiveRunsForGrace > 0) {
            // 智能模式下任务刚结束时给 60s 缓冲，让完成态流体云和尾包平滑收尾后再退出前台服务
            idleGraceUntilMs = nowMs + 60_000L
            idleGraceJob?.cancel()
            idleGraceJob = scope.launch {
                delay(61_000L)
                syncKeepAliveService()
            }
        }
        prevActiveRunsForGrace = activeRuns
        val withinIdleGrace = idleGraceUntilMs > nowMs
        val hasRegisteredFcm =
            st.fcmConfiguredInApp &&
                !st.fcmToken.isNullOrBlank() &&
                (st.pushStatus?.configured == true && st.pushStatus.hasCurrentDeviceToken)

        val shouldRun = KeepAlivePolicy.shouldRun(
            mode = pref.keepAliveMode,
            hasCredentials = pref.credentials != null,
            backgroundNotificationsEnabled = pref.backgroundNotificationsEnabled,
            hasNotificationPermission = keepAlivePermissionGranted,
            hasRegisteredFcm = hasRegisteredFcm,
            activeRuns = activeRuns,
            withinIdleGrace = withinIdleGrace,
        )
        val willPromoteLiveIsland = shouldRun && AgentKeepAliveService.willPromoteLiveIslandOnNextSync()
        fluidCloud.sync(
            enabled = pref.credentials != null && pref.backgroundNotificationsEnabled,
            liveUpdatesEnabled = pref.liveUpdatesEnabled,
            hasPermission = keepAlivePermissionGranted,
            showDetails = pref.liveUpdatesShowDetails,
            threads = st.threads,
            hostname = st.hostname.ifBlank { pref.credentials?.hostname.orEmpty() },
            suppressedThreadId = if (NotificationHelper.isAppForeground) NotificationHelper.visibleThreadId else null,
            notifyOnComplete = pref.notifyOnComplete,
            notifyOnError = pref.notifyOnError,
            notifyOnApproval = pref.notifyOnApproval,
            // 结果通知由 NotificationHelper.postAgentAlert 统一承接，流体云完成/异常即收起，避免同消息双弹
            emitTerminalSnapshots = false,
            skipDirectNotifyIfForegroundWillPromote = willPromoteLiveIsland,
        )
        AgentKeepAliveService.sync(appContext, shouldRun, activeRuns)
        syncHomeScreenWidgets(st)
        drainQueuedMessagesForIdleThreads(st.threads)
    }

    private fun syncHomeScreenWidgets(st: KeyCodeUiState) {
        val creds = st.preferences.credentials
        val hostLabel = creds?.label?.takeIf { it.isNotBlank() }
            ?: st.hostname.ifBlank { creds?.hostname.orEmpty() }.ifBlank { "Apsis" }
        val activeThreads = st.threads.filter { it.archivedAt == null }
        val waitingCount = activeThreads.count { it.status == "waiting" || it.pendingRequest != null }
        val runningCount = activeThreads.count { it.status == "running" && it.pendingRequest == null }
        val clockLabel = dev.keycode.app.widget.WidgetFormatter.formatClockLabel()
        val top = activeThreads
            .sortedWith(
                compareByDescending<ThreadSummary> { it.status == "waiting" || it.pendingRequest != null }
                    .thenByDescending { it.status == "running" }
                    .thenByDescending { it.updatedAt },
            )
            .take(3)
            .map { t ->
                val req = t.pendingRequest
                WidgetSessionItem(
                    id = t.id,
                    title = t.title.ifBlank { "未命名会话" },
                    subtitle = listOfNotNull(
                        t.projectName?.takeIf { it.isNotBlank() },
                        req?.title?.takeIf { it.isNotBlank() }
                            ?: t.todoSummary.activeSubject?.takeIf { it.isNotBlank() }
                            ?: t.latestAssistantPreview?.take(30)?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { t.engine.uppercase() },
                    waiting = t.status == "waiting" || req != null,
                    running = t.status == "running",
                    pendingRequestId = req?.id,
                    pendingRequestMethod = req?.method,
                    pendingRequestTitle = req?.title,
                )
            }
        val isOnline = st.connectionState == ConnectionState.CONNECTED
        val sessionsSnapshot = WidgetSessionsSnapshot(
            hostname = hostLabel,
            connected = isOnline,
            waitingCount = waitingCount,
            runningCount = runningCount,
            updatedAtLabel = clockLabel,
            statusBanner = null,
            topSessions = top,
        )

        val quotaEntries = buildList {
            st.agyAccounts.forEach { acct ->
                val buckets = acct.quota?.groups.orEmpty().flatMap { it.buckets }
                val tightest = buckets.minByOrNull { it.remainingFraction }
                if (tightest != null) {
                    val pct = (tightest.remainingFraction * 100.0).toInt().coerceIn(0, 100)
                    add(
                        WidgetQuotaEntry(
                            name = acct.label?.takeIf { it.isNotBlank() } ?: acct.email.substringBefore('@'),
                            detail = tightest.displayName.ifBlank { tightest.window },
                            percentText = "$pct%",
                        ),
                    )
                }
            }
            val widgetUsage = st.homeUsageStats30d ?: st.usageStats
            if (isEmpty() && widgetUsage != null) {
                val u = widgetUsage
                val totalM = u.totalProcessed / 1_000_000.0
                val hitPct = String.format(java.util.Locale.US, "%.0f%%", u.overallCacheHitRate.coerceIn(0.0, 100.0))
                add(
                    WidgetQuotaEntry(
                        name = if (u.rangeDays == 1) "近 24h 用量" else "近 ${u.rangeDays} 天用量",
                        detail = "缓存命中 $hitPct",
                        percentText = String.format(java.util.Locale.US, "%.1fM", totalM),
                    ),
                )
            }
        }.take(3)
        val quotaSnapshot = WidgetQuotaSnapshot(
            hostname = hostLabel,
            connected = isOnline,
            updatedAt = clockLabel,
            entries = quotaEntries,
        )
        widgetSyncJob?.cancel()
        widgetSyncJob = scope.launch(Dispatchers.IO) {
            WidgetSnapshotStore.saveSessions(appContext, sessionsSnapshot)
            WidgetSnapshotStore.saveQuota(appContext, quotaSnapshot)
        }
    }

    fun enqueueMessage(
        threadId: String,
        text: String,
        attachments: List<AttachmentRef>,
    ) {
        if (text.isBlank() && attachments.isEmpty()) return
        val item = QueuedMessageItem(
            id = UUID.randomUUID().toString(),
            text = text,
            attachments = attachments,
        )
        _state.update { st ->
            val current = st.queuedMessagesByThread[threadId].orEmpty()
            st.copy(queuedMessagesByThread = st.queuedMessagesByThread + (threadId to (current + item)))
        }
    }

    private val threadDraftsLock = Any()
    private val threadDrafts = LinkedHashMap<String, String>()
    private var draftPersistJob: Job? = null
    private val _draftExternalRevision = MutableStateFlow(0L)
    val draftExternalRevision: StateFlow<Long> = _draftExternalRevision

    fun getThreadDraft(threadId: String): String =
        synchronized(threadDraftsLock) { threadDrafts[threadId].orEmpty() }

    /** Wave P8-3: 从外部页面（如工作区文件/Grep 引用）写入草稿并主动通知聊天输入框刷新。 */
    fun injectThreadDraft(threadId: String, text: String) {
        saveThreadDraft(threadId, text, immediatePersist = true)
        _draftExternalRevision.value = _draftExternalRevision.value + 1L
    }

    fun saveThreadDraft(threadId: String, text: String, immediatePersist: Boolean = false) {
        if (threadId.isBlank()) return
        val hasDraft = text.isNotBlank()
        val snapshot = synchronized(threadDraftsLock) {
            val prev = threadDrafts[threadId]
            if (!hasDraft) {
                if (prev == null) return@synchronized null
                threadDrafts.remove(threadId)
            } else {
                val capped = if (text.length > 16_000) text.take(16_000) else text
                if (prev == capped) return@synchronized null
                threadDrafts.remove(threadId) // LRU: 移到末尾
                threadDrafts[threadId] = capped
                while (threadDrafts.size > 50) {
                    val oldest = threadDrafts.keys.firstOrNull() ?: break
                    threadDrafts.remove(oldest)
                }
            }
            LinkedHashMap(threadDrafts)
        }
        setThreadHasDraft(threadId, hasDraft)
        if (snapshot != null) {
            draftPersistJob?.cancel()
            draftPersistJob = scope.launch(Dispatchers.IO) {
                if (!immediatePersist) kotlinx.coroutines.delay(250L)
                runCatching { prefs.saveThreadDrafts(snapshot) }
            }
        }
    }

    fun clearThreadDraft(threadId: String) {
        saveThreadDraft(threadId, "", immediatePersist = true)
    }

    /** Wave P12-3: 切换某条回复的书签状态（返回切换后是否已收藏）。 */
    fun toggleMessageBookmark(threadId: String, messageId: String): Boolean {
        val cleanThread = threadId.trim()
        val cleanMsg = messageId.trim()
        if (cleanThread.isEmpty() || cleanMsg.isEmpty()) return false
        var added = false
        var snapshot: Map<String, List<String>> = emptyMap()
        _state.update { st ->
            val current = st.bookmarkedMessageIdsByThread[cleanThread].orEmpty()
            val nextList = toggleBookmarkIdList(current, cleanMsg)
            added = cleanMsg in nextList
            val nextMap = LinkedHashMap(st.bookmarkedMessageIdsByThread)
            if (nextList.isEmpty()) {
                nextMap.remove(cleanThread)
            } else {
                nextMap.remove(cleanThread)
                nextMap[cleanThread] = nextList
            }
            snapshot = nextMap
            st.copy(bookmarkedMessageIdsByThread = nextMap)
        }
        scope.launch(Dispatchers.IO) {
            runCatching { prefs.saveThreadBookmarks(snapshot) }
        }
        return added
    }

    fun updateQueuedMessage(
        threadId: String,
        itemId: String,
        newText: String,
        newMode: String? = null,
    ) {
        val trimmed = newText.trim()
        _state.update { st ->
            val current = st.queuedMessagesByThread[threadId].orEmpty()
            val next = current.map { item ->
                if (item.id == itemId) {
                    item.copy(
                        text = trimmed.ifEmpty { item.text },
                        mode = newMode?.takeIf { it.isNotBlank() } ?: item.mode,
                    )
                } else {
                    item
                }
            }
            st.copy(queuedMessagesByThread = st.queuedMessagesByThread + (threadId to next))
        }
    }

    fun removeQueuedMessage(threadId: String, itemId: String) {
        _state.update { st ->
            val next = st.queuedMessagesByThread[threadId].orEmpty().filterNot { it.id == itemId }
            val nextMap = if (next.isEmpty()) st.queuedMessagesByThread - threadId else st.queuedMessagesByThread + (threadId to next)
            st.copy(queuedMessagesByThread = nextMap)
        }
    }

    fun clearQueuedMessages(threadId: String) {
        _state.update { st ->
            st.copy(queuedMessagesByThread = st.queuedMessagesByThread - threadId)
        }
    }

    fun markThreadVisited(threadId: String) {
        if (threadId !in _state.value.unseenCompletedThreadIds) return
        _state.update { st ->
            st.copy(unseenCompletedThreadIds = st.unseenCompletedThreadIds - threadId)
        }
    }

    fun setThreadHasDraft(threadId: String, hasDraft: Boolean) {
        val cur = threadId in _state.value.unsentDraftThreadIds
        if (cur == hasDraft) return
        _state.update { st ->
            val next = if (hasDraft) st.unsentDraftThreadIds + threadId else st.unsentDraftThreadIds - threadId
            st.copy(unsentDraftThreadIds = next)
        }
    }

    fun sendQueuedNow(
        threadId: String,
        itemId: String,
        isRunning: Boolean,
        onFailure: (String) -> Unit,
    ) {
        val item = _state.value.queuedMessagesByThread[threadId].orEmpty().firstOrNull { it.id == itemId } ?: return
        removeQueuedMessage(threadId, itemId)
        val mode = if (isRunning) "steer" else "auto"
        sendOptimistic(threadId, item.text, mode, item.attachments, onFailure)
    }

    private fun drainQueuedMessagesForIdleThreads(threads: List<ThreadSummary>) {
        val queueMap = _state.value.queuedMessagesByThread
        if (queueMap.isEmpty()) return
        for ((threadId, items) in queueMap) {
            if (items.isEmpty()) continue
            val summary = threads.firstOrNull { it.id == threadId } ?: continue
            val isIdle = summary.status == "idle" && summary.pendingRequest == null
            if (!isIdle) continue
            val head = items.first()
            removeQueuedMessage(threadId, head.id)
            sendOptimistic(threadId, head.text, "auto", head.attachments) {}
        }
    }

    suspend fun stopThreadFromNotification(threadId: String): Result<Unit> = runCatching {
        val creds = awaitCredentialsForOpen() ?: error("尚未配对宿主机")
        awaitTsnetIfNeeded(creds)
        api.abortThread(creds, threadId)
        refreshWidgetsFromBackground()
    }

    suspend fun quickReplyFromNotification(threadId: String, text: String, isRunning: Boolean): Result<Unit> = runCatching {
        val creds = awaitCredentialsForOpen() ?: error("尚未配对宿主机")
        awaitTsnetIfNeeded(creds)
        val mode = if (isRunning) "steer" else "auto"
        fluidCloud.recordQuickReply(threadId, text)
        api.sendMessage(creds, threadId, text, mode, emptyList())
        syncKeepAliveService()
        refreshWidgetsFromBackground()
    }

    suspend fun respondApprovalFromNotification(threadId: String, requestId: String, confirmed: Boolean): Result<Unit> = runCatching {
        val creds = awaitCredentialsForOpen() ?: error("尚未配对宿主机")
        awaitTsnetIfNeeded(creds)
        api.respondUiRequest(
            creds = creds,
            threadId = threadId,
            requestId = requestId,
            value = null,
            confirmed = confirmed,
            cancelled = !confirmed,
        )
        refreshWidgetsFromBackground()
    }

    suspend fun respondInputFromNotification(threadId: String, requestId: String, value: String): Result<Unit> = runCatching {
        val creds = awaitCredentialsForOpen() ?: error("尚未配对宿主机")
        awaitTsnetIfNeeded(creds)
        api.respondUiRequest(
            creds = creds,
            threadId = threadId,
            requestId = requestId,
            value = value,
            confirmed = null,
            cancelled = false,
        )
        refreshWidgetsFromBackground()
    }

    /** P4-3 桌面小组件 / 通知栏后台静默拉取最新 bootstrap 并即时刷新小组件快照。 */
    suspend fun refreshWidgetsFromBackground(): Result<Unit> = runCatching {
        val creds = awaitCredentialsForOpen() ?: error("尚未配对宿主机")
        awaitTsnetIfNeeded(creds)
        val boot = api.bootstrap(creds, archived = true)
        val active = boot.threads.filter { it.archivedAt == null }
        val archived = boot.threads.filter { it.archivedAt != null }
        _state.update { st ->
            st.copy(
                hostname = boot.hostname,
                connectionState = ConnectionState.CONNECTED,
                connectionError = null,
                projects = boot.projects,
                threads = active,
                archivedThreads = archived,
                agyAccounts = boot.agyAccounts,
            )
        }
        syncHomeScreenWidgets(_state.value)
    }

    fun parsePairingInput(raw: String): Pair<String, String>? = ApsisDeepLinkParser.parsePairingInput(raw)

    suspend fun pairWithHost(rawUrl: String, code: String): Result<ConnectionCredentials> = runCatching {
        val normalizedUrl = rawUrl.trim().trimEnd('/').let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
        }
        val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val resp = api.exchangePair(normalizedUrl, code.trim(), deviceLabel)
        val creds = ConnectionCredentials(
            baseUrl = normalizedUrl,
            accessToken = resp.accessToken,
            environmentId = resp.environmentId,
            hostname = resp.hostname,
        )
        prefs.saveCredentials(creds)
        creds
    }

    suspend fun disconnect() {
        prefs.clearCredentials()
    }

    /**
     * P4-2 + Milestone 1: 1 秒热切换宿主机：
     * - 若目标主机已在后台在线监听池（peerHostSnapshots），立刻复用已缓存项目与会话，消除空白闪烁；
     * - 将切出的旧主机当前快照平滑转入 peerHostSnapshots，隔离详情缓存并重建新主机 WebSocket。
     */
    suspend fun switchToHost(target: ConnectionCredentials) {
        val prevCreds = activeCredentials
        val curSnapshot = _state.value
        val cachedTarget = curSnapshot.peerHostSnapshots[target.environmentId]

        disconnectWs()
        synchronized(detailCacheLock) { threadDetailCache.clear() }
        activeCredentials = target

        _state.update { st ->
            val nextPeers = LinkedHashMap(st.peerHostSnapshots)
            nextPeers.remove(target.environmentId)
            if (prevCreds != null && prevCreds.environmentId != target.environmentId &&
                st.preferences.savedHosts.any { it.environmentId == prevCreds.environmentId }
            ) {
                nextPeers[prevCreds.environmentId] = RemoteHostSnapshot(
                    host = prevCreds,
                    online = st.connectionState == ConnectionState.CONNECTED,
                    connecting = false,
                    latencyMs = st.latencyMs,
                    hostname = st.hostname.ifBlank { prevCreds.hostname },
                    projects = st.projects,
                    threads = st.threads,
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            st.copy(
                connectionState = if (cachedTarget?.online == true) ConnectionState.CONNECTED else ConnectionState.CONNECTING,
                connectionError = null,
                hostname = target.label.ifBlank { cachedTarget?.hostname ?: target.hostname },
                latencyMs = cachedTarget?.latencyMs,
                projects = cachedTarget?.projects ?: emptyList(),
                threads = cachedTarget?.threads ?: emptyList(),
                archivedThreads = emptyList(),
                activeThreadDetail = null,
                activityFeed = null,
                peerHostSnapshots = nextPeers,
            )
        }
        prefs.switchHost(target)
        syncPeerHostWatchers(_state.value.preferences.savedHosts, target)
        openWebSocket(target)
        refreshBootstrap()
        refreshActivity()
    }

    /** Milestone 1: 跨宿主机一键打开指定会话（若为远端在线主机则先热切再直达该会话）。 */
    suspend fun openThreadOnHost(host: ConnectionCredentials, threadId: String) {
        if (threadId.isBlank()) return
        if (activeCredentials?.environmentId != host.environmentId) {
            switchToHost(host)
        }
        requestOpenThreadInShell(threadId)
    }

    /**
     * Milestone 2: Linked Environments 跨宿主机无缝移交：
     * 1. 从当前宿主机只读打包 Git 未推送提交、未提交补丁、新建文件、会话历史与待办；
     * 2. 直连导入目标宿主机并自动还原隔离 Worktree / 待办 / 交接上下文；
     * 3. 可选归档原宿主机旧会话，并立即热切直达目标宿主机的新会话。
     */
    suspend fun handoffThreadToHost(
        threadId: String,
        targetHost: ConnectionCredentials,
        targetProjectId: String?,
        workspaceMode: String = "new_worktree",
        archiveSource: Boolean = false,
        onPhaseChanged: (String) -> Unit = {},
    ): Result<ThreadHandoffImportResultDto> = runCatching {
        val sourceCreds = activeCredentials ?: error("尚未连接到源宿主机")
        val transferGit = workspaceMode != "context_only"
        onPhaseChanged("exporting")
        val bundle = api.exportThreadHandoff(
            creds = sourceCreds,
            threadId = threadId,
            includeGit = transferGit,
            includeUncommitted = transferGit,
        )
        onPhaseChanged("importing")
        val imported = api.importThreadHandoff(
            creds = targetHost,
            bundle = bundle,
            targetProjectId = targetProjectId,
            workspaceMode = workspaceMode,
            applyGitChanges = transferGit,
        )
        if (archiveSource) {
            runCatching { api.patchThread(sourceCreds, threadId, archived = true) }
        }
        openThreadOnHost(targetHost, imported.thread.id)
        imported
    }

    /** Milestone 1: 同步维护所有非当前激活宿主机的轻量后台在线监听（独立 bootstrap + shell WS）。 */
    private fun syncPeerHostWatchers(
        savedHosts: List<ConnectionCredentials>,
        activeHost: ConnectionCredentials?,
    ) {
        if (activeHost == null || !NotificationHelper.isAppForeground) {
            if (activeHost == null) stopAllPeerWatchers(preserveSnapshots = false)
            return
        }
        val peers = savedHosts.filter {
            it.environmentId != activeHost.environmentId &&
                it.baseUrl.isNotBlank() &&
                it.accessToken.isNotBlank()
        }
        val desiredIds = peers.mapTo(HashSet()) { it.environmentId }

        val toStop = ArrayList<Pair<Job?, WebSocket?>>()
        val toStart = ArrayList<ConnectionCredentials>()

        synchronized(peerHostLock) {
            val staleIds = peerHostJobs.keys.filter { it !in desiredIds }
            for (id in staleIds) {
                toStop.add(peerHostJobs.remove(id) to peerHostSockets.remove(id))
                peerHostSignatures.remove(id)
            }
            for (peer in peers) {
                val sig = "${peer.baseUrl}|${peer.accessToken}"
                val prevSig = peerHostSignatures[peer.environmentId]
                val existingJob = peerHostJobs[peer.environmentId]
                if (prevSig == sig && existingJob?.isActive == true) {
                    continue
                }
                toStop.add(peerHostJobs.remove(peer.environmentId) to peerHostSockets.remove(peer.environmentId))
                peerHostSignatures[peer.environmentId] = sig
                toStart.add(peer)
            }
        }

        for ((job, ws) in toStop) {
            runCatching { ws?.close(1000, "peer sync stop") }
            job?.cancel()
        }

        // 同步主机元数据（如别名/徽标色更新）并清理已移除或刚切换为当前主机的快照
        _state.update { st ->
            val next = LinkedHashMap<String, RemoteHostSnapshot>()
            for (peer in peers) {
                val existing = st.peerHostSnapshots[peer.environmentId]
                next[peer.environmentId] = existing?.copy(host = peer)
                    ?: RemoteHostSnapshot(host = peer, connecting = true)
            }
            if (next == st.peerHostSnapshots) st else st.copy(peerHostSnapshots = next)
        }

        for (peer in toStart) {
            val sig = "${peer.baseUrl}|${peer.accessToken}"
            val job = scope.launch(KeyCodeThreadScheduler.Global.backgroundIoDispatcher) {
                var attempt = 0
                while (isActive && NotificationHelper.isAppForeground) {
                    val stillMatched = synchronized(peerHostLock) { peerHostSignatures[peer.environmentId] == sig }
                    if (!stillMatched) break
                    refreshPeerHostSnapshot(peer)
                    val authRejected = awaitPeerWebSocketSession(peer, sig) {
                        attempt = 0
                    }
                    if (authRejected || !isActive) break
                    val backoffMs = min(20_000L, 2_000L * (attempt + 1))
                    attempt += 1
                    delay(backoffMs)
                }
            }
            synchronized(peerHostLock) {
                if (peerHostSignatures[peer.environmentId] == sig) {
                    peerHostJobs[peer.environmentId] = job
                } else {
                    job.cancel()
                }
            }
        }
    }

    private fun stopAllPeerWatchers(preserveSnapshots: Boolean) {
        val jobs: List<Job>
        val sockets: List<WebSocket>
        synchronized(peerHostLock) {
            jobs = peerHostJobs.values.toList()
            sockets = peerHostSockets.values.toList()
            peerHostJobs.clear()
            peerHostSockets.clear()
            peerHostSignatures.clear()
        }
        sockets.forEach { ws -> runCatching { ws.close(1000, "peer stop") } }
        jobs.forEach { it.cancel() }
        if (!preserveSnapshots) {
            _state.update { st ->
                val activeKey = activeCredentials?.let { it.environmentId.ifBlank { it.baseUrl } }
                val keptJoins = if (activeKey == null) {
                    emptyList()
                } else {
                    st.pendingJoinRequests.filter { (it.host.environmentId.ifBlank { it.host.baseUrl }) == activeKey }
                }
                if (st.peerHostSnapshots.isEmpty() && st.pendingJoinRequests.size == keptJoins.size) {
                    st
                } else {
                    st.copy(peerHostSnapshots = emptyMap(), pendingJoinRequests = keptJoins)
                }
            }
        }
    }

    private suspend fun refreshPeerHostSnapshot(peer: ConnectionCredentials) {
        val start = SystemClock.elapsedRealtime()
        runCatching { api.bootstrap(peer, archived = false) }
            .onSuccess { boot ->
                val rtt = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
                val activeList = boot.threads.filter { it.archivedAt.isNullOrBlank() }
                _state.update { st ->
                    val existing = st.peerHostSnapshots[peer.environmentId] ?: return@update st
                    val updated = existing.copy(
                        host = peer,
                        online = true,
                        connecting = false,
                        latencyMs = rtt,
                        hostname = boot.hostname.ifBlank { existing.hostname },
                        projects = boot.projects,
                        threads = activeList,
                        lastError = null,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    st.copy(peerHostSnapshots = st.peerHostSnapshots + (peer.environmentId to updated))
                }
                // Best-effort hydrate pending trusted-device join requests for peer host
                runCatching { api.listDevices(peer) }
                    .onSuccess { devRes ->
                        val name = peer.label.ifBlank { boot.hostname.ifBlank { peer.hostname } }
                        updatePendingJoinRequestsForHost(peer, name, devRes.pendingRequests)
                    }
            }
            .onFailure { err ->
                _state.update { st ->
                    val existing = st.peerHostSnapshots[peer.environmentId] ?: return@update st
                    val updated = existing.copy(
                        online = false,
                        connecting = false,
                        lastError = err.message ?: "连接失败",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    st.copy(peerHostSnapshots = st.peerHostSnapshots + (peer.environmentId to updated))
                }
            }
    }

    private suspend fun awaitPeerWebSocketSession(
        peer: ConnectionCredentials,
        expectedSig: String,
        onConnected: () -> Unit,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val wsUrl = peer.baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws?token=${Uri.encode(peer.accessToken)}"
        val req = Request.Builder().url(wsUrl).build()
        var resumed = false
        fun finish(authRejected: Boolean) {
            if (resumed) return
            resumed = true
            synchronized(peerHostLock) {
                if (peerHostSignatures[peer.environmentId] == expectedSig) {
                    peerHostSockets.remove(peer.environmentId)
                }
            }
            if (cont.isActive) cont.resume(authRejected)
        }

        val socket = api.httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onConnected()
                    _state.update { st ->
                        val cur = st.peerHostSnapshots[peer.environmentId] ?: return@update st
                        st.copy(
                            peerHostSnapshots = st.peerHostSnapshots + (
                                peer.environmentId to cur.copy(
                                    online = true,
                                    connecting = false,
                                    lastError = null,
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                            ),
                        )
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handlePeerWsMessage(peer, text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val authRejected = response?.code == 401
                    _state.update { st ->
                        val cur = st.peerHostSnapshots[peer.environmentId] ?: return@update st
                        st.copy(
                            peerHostSnapshots = st.peerHostSnapshots + (
                                peer.environmentId to cur.copy(
                                    online = false,
                                    connecting = false,
                                    lastError = if (authRejected) "访问令牌已失效" else (t.message ?: "连接断开"),
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                            ),
                        )
                    }
                    finish(authRejected)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    val authRejected = code == 4401
                    _state.update { st ->
                        val cur = st.peerHostSnapshots[peer.environmentId] ?: return@update st
                        st.copy(
                            peerHostSnapshots = st.peerHostSnapshots + (
                                peer.environmentId to cur.copy(
                                    online = false,
                                    connecting = false,
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                            ),
                        )
                    }
                    finish(authRejected || code == 1000)
                }
            },
        )
        synchronized(peerHostLock) {
            if (peerHostSignatures[peer.environmentId] == expectedSig) {
                peerHostSockets[peer.environmentId] = socket
            } else {
                socket.close(1000, "stale peer")
                finish(true)
            }
        }
        cont.invokeOnCancellation {
            runCatching { socket.close(1000, "cancelled") }
            synchronized(peerHostLock) {
                if (peerHostSockets[peer.environmentId] === socket) {
                    peerHostSockets.remove(peer.environmentId)
                }
            }
        }
    }

    private fun handlePeerWsMessage(peer: ConnectionCredentials, raw: String) {
        val root = runCatching { KeyCodeJson.instance.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = root["type"]?.jsonPrimitive?.content ?: return
        val payload = root["payload"]?.jsonObject ?: return
        val envId = peer.environmentId
        val nowMs = System.currentTimeMillis()

        when (type) {
            "shell.snapshot" -> {
                val arr = payload["threads"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), it) }.getOrNull()
                }
                _state.update { st ->
                    val cur = st.peerHostSnapshots[envId] ?: return@update st
                    st.copy(peerHostSnapshots = st.peerHostSnapshots + (envId to applyPeerShellSnapshot(cur, list, nowMs)))
                }
            }

            "thread.updated" -> {
                val threadEl = payload["thread"] ?: payload
                val updated = runCatching {
                    KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), threadEl)
                }.getOrNull() ?: return
                _state.update { st ->
                    val cur = st.peerHostSnapshots[envId] ?: return@update st
                    st.copy(peerHostSnapshots = st.peerHostSnapshots + (envId to applyPeerThreadUpdated(cur, updated, nowMs)))
                }
            }

            "projects.updated" -> {
                val arr = payload["projects"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(ProjectRecord.serializer(), it) }.getOrNull()
                }
                _state.update { st ->
                    val cur = st.peerHostSnapshots[envId] ?: return@update st
                    st.copy(
                        peerHostSnapshots = st.peerHostSnapshots + (
                            envId to cur.copy(projects = list, updatedAtMs = nowMs)
                        ),
                    )
                }
            }

            "ui.request" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val reqEl = payload["request"]
                val req = if (reqEl == null || reqEl.toString() == "null") {
                    null
                } else {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(PendingUiRequest.serializer(), reqEl) }.getOrNull()
                }
                _state.update { st ->
                    val cur = st.peerHostSnapshots[envId] ?: return@update st
                    st.copy(peerHostSnapshots = st.peerHostSnapshots + (envId to applyPeerUiRequest(cur, tid, req, nowMs)))
                }
            }

            "device.join.updated" -> {
                val arr = payload["pendingRequests"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(DeviceJoinRequestDto.serializer(), it) }.getOrNull()
                }
                val peerName = _state.value.peerHostSnapshots[envId]?.displayName ?: peer.label.ifBlank { peer.hostname }
                updatePendingJoinRequestsForHost(peer, peerName, list)
            }
        }
    }

    fun upsertProjectLocally(project: ProjectRecord) {
        _state.update { s ->
            val next = s.projects.filterNot { it.id == project.id || it.rootPath == project.rootPath } + project
            s.copy(projects = next)
        }
    }

    fun upsertThreadLocally(thread: ThreadSummary) {
        _state.update { s ->
            if (thread.archivedAt != null) {
                val nextArchived = listOf(thread) + s.archivedThreads.filterNot { it.id == thread.id }
                s.copy(
                    threads = s.threads.filterNot { it.id == thread.id },
                    archivedThreads = nextArchived,
                )
            } else {
                val nextActive = listOf(thread) + s.threads.filterNot { it.id == thread.id }
                s.copy(
                    threads = nextActive,
                    archivedThreads = s.archivedThreads.filterNot { it.id == thread.id },
                )
            }
        }
    }

    suspend fun refreshBootstrap(includeArchived: Boolean = true) {
        val creds = activeCredentials ?: return
        val start = SystemClock.elapsedRealtime()
        _state.update { it.copy(connectionState = ConnectionState.CONNECTING, connectionError = null) }
        try {
            val data = api.bootstrap(creds, archived = includeArchived)
            val rtt = SystemClock.elapsedRealtime() - start
            val active = data.threads.filter { it.archivedAt == null }
            val archived = data.threads.filter { it.archivedAt != null }
            _state.update {
                it.copy(
                    connectionState = ConnectionState.CONNECTED,
                    connectionError = null,
                    hostname = data.hostname,
                    homeDir = data.homeDir,
                    latencyMs = rtt,
                    projects = data.projects,
                    threads = active,
                    archivedThreads = archived,
                    unseenCompletedThreadIds = computeUnseenCompletedThreads(
                        prevThreads = it.threads,
                        nextThreads = active,
                        activeThreadId = it.activeThreadDetail?.thread?.id,
                        currentUnseen = it.unseenCompletedThreadIds,
                    ),
                    models = data.models,
                    commands = data.commands,
                    agyCommands = data.agyCommands,
                    agyAccounts = data.agyAccounts,
                    disabledAgyAccounts = data.disabledAgyAccounts,
                    defaultAgyAccountId = data.defaultAgyAccountId,
                    agyQuotaRefreshIntervalMinutes = data.agyQuotaRefreshIntervalMinutes,
                    channels = data.channels,
                    piProviders = data.piProviders,
                    titleNaming = data.titleNaming,
                    titleCandidateModels = data.titleCandidateModels,
                    harnessModels = data.harnessModels.mapValues { (driver, list) ->
                        list.map { m ->
                            ModelDescriptor(
                                provider = driver,
                                id = m.modelId,
                                name = m.name,
                                reasoning = true,
                                supportsImage = driver == "claude" || driver == "codex",
                                contextWindow = m.contextWindow.takeIf { it > 0 } ?: 200_000,
                                maxTokens = 16_384,
                            )
                        }
                    },
                )
            }
            syncKeepAliveService()
            openWebSocket(creds)
            drainOfflineOutbox()
            // 非关键状态数据放到最低优后台 IO 泳道拉取，不阻塞首屏、会话恢复与 UI 帧渲染。
            backgroundMetaJob?.cancel()
            backgroundMetaJob = scope.launch(KeyCodeThreadScheduler.Global.backgroundIoDispatcher) {
                val hostStatus = runCatching { api.getHostStatus(creds) }.getOrNull()
                val activityFeed = runCatching { api.getActivityFeed(creds) }.getOrNull()
                val currentScope = _state.value.usageScope
                val currentDays = _state.value.usageDays
                val home30d = runCatching { api.getUsage(creds, 30, currentScope) }.getOrNull()
                val activeUsage = if (currentDays == 30) {
                    home30d
                } else {
                    runCatching { api.getUsage(creds, currentDays, currentScope) }.getOrNull()
                }
                if (activeCredentials == creds && (hostStatus != null || activityFeed != null || home30d != null || activeUsage != null)) {
                    _state.update {
                        val scopeMatched = it.usageScope == currentScope
                        val daysMatched = it.usageDays == currentDays
                        it.copy(
                            hostStatus = hostStatus ?: it.hostStatus,
                            activityFeed = activityFeed ?: it.activityFeed,
                            homeUsageStats30d = if (scopeMatched) (home30d ?: it.homeUsageStats30d) else it.homeUsageStats30d,
                            usageStats = if (scopeMatched && daysMatched) (activeUsage ?: it.usageStats) else it.usageStats,
                        )
                    }
                }
                syncPushTokenAndStatusInternal(creds)
                runCatching { api.listDevices(creds) }
                    .onSuccess { devRes ->
                        val name = creds.label.ifBlank { _state.value.hostname.ifBlank { creds.hostname } }
                        updatePendingJoinRequestsForHost(creds, name, devRes.pendingRequests)
                    }
            }
            // 若用户当前停留在某个会话页（例如后台久了切回 App），连接恢复后立即自动刷新该会话。
            subscribedThreadId?.let { activeTid ->
                scope.launch { openThread(activeTid) }
            }
        } catch (err: Exception) {
            _state.update {
                it.copy(
                    connectionState = ConnectionState.ERROR,
                    connectionError = err.message ?: "连接主机失败",
                    latencyMs = null,
                )
            }
            scheduleReconnect()
        }
    }

    fun setShowArchived(show: Boolean) {
        _state.update { it.copy(showArchived = show) }
        scope.launch { refreshBootstrap(show) }
    }

    fun requestOpenThreadInShell(threadId: String) {
        if (threadId.isBlank()) return
        _state.update { it.copy(pendingShellThreadId = threadId, pendingOpenNewSession = false) }
    }

    fun consumePendingShellThreadId() {
        _state.update { if (it.pendingShellThreadId != null) it.copy(pendingShellThreadId = null) else it }
    }

    fun requestOpenNewSessionInShell() {
        _state.update { it.copy(pendingShellThreadId = null, pendingOpenNewSession = true) }
    }

    fun consumePendingOpenNewSession() {
        _state.update { if (it.pendingOpenNewSession) it.copy(pendingOpenNewSession = false) else it }
    }

    fun triggerManualPing() {
        val creds = activeCredentials ?: return
        scope.launch(Dispatchers.IO) {
            val start = SystemClock.elapsedRealtime()
            val ok = runCatching {
                val req = Request.Builder()
                    .url("${creds.baseUrl}/api/bootstrap")
                    .header("Authorization", "Bearer ${creds.accessToken}")
                    .build()
                api.httpClient.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (ok) {
                val rtt = SystemClock.elapsedRealtime() - start
                _state.update { it.copy(latencyMs = rtt) }
            }
            runCatching {
                val status = api.getHostStatus(creds)
                _state.update { it.copy(hostStatus = status) }
            }
        }
    }

    fun fetchUsageStats(
        days: Int,
        usageScope: String = _state.value.usageScope,
        forceSync: Boolean = false,
    ) {
        val clampedDays = days.coerceIn(1, 90)
        val normalizedScope = if (usageScope == "apsis") "apsis" else "all"
        val creds = activeCredentials
        if (creds == null) {
            _state.update { it.copy(usageDays = clampedDays, usageScope = normalizedScope, usageLoading = false) }
            return
        }
        _state.update { it.copy(usageDays = clampedDays, usageScope = normalizedScope, usageLoading = true) }
        usageFetchJob?.cancel()
        usageFetchJob = scope.launch(KeyCodeThreadScheduler.Global.backgroundIoDispatcher) {
            val stats = runCatching { api.getUsage(creds, clampedDays, normalizedScope, forceSync) }.getOrNull()
            val home30d = if (clampedDays == 30) stats else null
            _state.update { cur ->
                val isCurrentRequest = cur.usageDays == clampedDays && cur.usageScope == normalizedScope
                cur.copy(
                    usageStats = if (isCurrentRequest && stats != null) stats else cur.usageStats,
                    homeUsageStats30d = if (cur.usageScope == normalizedScope && home30d != null) home30d else cur.homeUsageStats30d,
                    usageLoading = if (isCurrentRequest) false else cur.usageLoading,
                )
            }
        }
    }

    suspend fun refreshUsageStats(
        days: Int,
        usageScope: String = _state.value.usageScope,
        forceSync: Boolean = true,
    ) {
        val clampedDays = days.coerceIn(1, 90)
        val normalizedScope = if (usageScope == "apsis") "apsis" else "all"
        val creds = activeCredentials ?: return
        usageFetchJob?.cancel()
        _state.update { it.copy(usageDays = clampedDays, usageScope = normalizedScope, usageLoading = true) }
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val stats = runCatching { api.getUsage(creds, clampedDays, normalizedScope, forceSync) }.getOrNull()
            val home30d = if (clampedDays == 30) {
                stats
            } else {
                runCatching { api.getUsage(creds, 30, normalizedScope, false) }.getOrNull()
            }
            _state.update { cur ->
                val isCurrentRequest = cur.usageDays == clampedDays && cur.usageScope == normalizedScope
                cur.copy(
                    usageStats = if (isCurrentRequest && stats != null) stats else cur.usageStats,
                    homeUsageStats30d = if (cur.usageScope == normalizedScope && home30d != null) home30d else cur.homeUsageStats30d,
                    usageLoading = if (isCurrentRequest) false else cur.usageLoading,
                )
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch(KeyCodeThreadScheduler.Global.backgroundIoDispatcher) {
            var consecutiveFailures = 0
            while (isActive) {
                delay(12_000L)
                if (!NotificationHelper.isAppForeground) continue
                val creds = activeCredentials ?: continue
                if (_state.value.connectionState != ConnectionState.CONNECTED) continue
                val start = SystemClock.elapsedRealtime()
                val ok = runCatching {
                    api.probeHealth(creds.baseUrl)
                    true
                }.getOrDefault(false)
                if (ok) {
                    consecutiveFailures = 0
                    val rtt = SystemClock.elapsedRealtime() - start
                    _state.update { it.copy(latencyMs = rtt) }
                } else {
                    consecutiveFailures += 1
                    if (consecutiveFailures >= 2 && activeCredentials == creds) {
                        consecutiveFailures = 0
                        api.evictIdleConnections()
                        connectAndBootstrap(creds)
                    }
                }
            }
        }
    }

    /** 启用/停用内置 Tailscale，并在启用时拉起节点。 */
    fun startTsnetTunnel(
        preferredProbe: String? = null,
        forceRestart: Boolean = false,
    ) {
        if (!forceRestart && tsnetJob?.isActive == true) return
        tsnetJob?.cancel()
        if (forceRestart) {
            api.setSocksPort(null)
            TsnetTunnel.stop()
        }
        tsnetJob =
            scope.launch {
                val prefsNow = prefs.flow.first()
                val key = prefsNow.tsnetAuthKey
                // 探测目标是 daemon：优先用已学到的候选，再补一条当前地址。
                val probeTargets =
                    (listOfNotNull(preferredProbe) +
                        prefsNow.endpointCandidatesFor(prefsNow.credentials?.environmentId) +
                        listOfNotNull(prefsNow.credentials?.baseUrl))
                        .let { EndpointProber.normalize(it) }
                val port = TsnetTunnel.ensureStarted(appContext, key, probeTargets)
                if (port != null) {
                    api.setSocksPort(port)
                    val creds = activeCredentials ?: prefs.flow.first().credentials
                    if (creds != null && _state.value.connectionState != ConnectionState.CONNECTED) {
                        connectAndBootstrap(creds)
                    }
                }
            }
    }

    fun stopTsnetTunnel() {
        tsnetJob?.cancel()
        tsnetJob = null
        api.setSocksPort(null)
        TsnetTunnel.stop()
    }

    private fun connectAndBootstrap(creds: ConnectionCredentials) {
        connectJob?.cancel()
        disconnectWs()
        stopThreadSse()
        connectJob =
            scope.launch {
                val socksPort = api.currentSocksPort()
                val selfAddress = TsnetTunnel.selfAddress()
                // 当前地址能用且 environmentId 匹配就直接连；否则仅在当前主机的候选池内并发探测并选路，
                // 避免多主机场景把 Host A 的候选误写到 Host B 上。
                val current = EndpointProber.probeWithUrls(creds.baseUrl, socksPort, accessToken = creds.accessToken)
                if (current != null && EndpointProber.matchesEnvironment(current.first, creds.environmentId)) {
                    val (_, advertised) = current
                    val filtered = advertised.filterNot { EndpointProber.isSameHost(it, selfAddress) }
                    if (filtered.isNotEmpty()) prefs.saveEndpointCandidates(creds.environmentId, filtered)
                    if (activeCredentials == creds) refreshBootstrap()
                    return@launch
                }
                val candidates =
                    EndpointProber
                        .normalize(prefs.flow.first().endpointCandidatesFor(creds.environmentId))
                        .filterNot { EndpointProber.isSameHost(it, selfAddress) }
                val best =
                    EndpointProber.pickFastestWithHealth(
                        candidates = candidates,
                        socksPort = socksPort,
                        excludeUrls = setOf(creds.baseUrl),
                        accessToken = creds.accessToken,
                        expectedEnvironmentId = creds.environmentId,
                    )
                if (best != null) {
                    val (bestUrl, bestHealth) = best
                    val filtered =
                        EndpointProber
                            .normalize(bestHealth.urls)
                            .filterNot { EndpointProber.isSameHost(it, selfAddress) }
                    if (filtered.isNotEmpty()) prefs.saveEndpointCandidates(creds.environmentId, filtered)
                    prefs.saveCredentials(creds.copy(baseUrl = bestUrl))
                    return@launch
                }
                // 全部不可达：照常走原流程，让界面显示真实错误。
                if (activeCredentials == creds) refreshBootstrap()
            }
    }

    private fun disconnectWs() {
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "client disconnect")
        webSocket = null
    }

    private fun stopThreadSse() {
        sseJob?.cancel()
        sseJob = null
        sseActiveThreadId = null
        sseConnected = false
    }

    private fun startThreadSse(
        creds: ConnectionCredentials,
        threadId: String,
        initialSeq: Long,
    ) {
        if (sseActiveThreadId == threadId && sseJob?.isActive == true) return
        stopThreadSse()
        sseActiveThreadId = threadId
        sseConnected = false
        sseJob =
            scope.launch {
                sseClient.streamThread(
                    creds = creds,
                    threadId = threadId,
                    initialLastEventId = initialSeq,
                    onOpen = {
                        if (sseActiveThreadId == threadId) {
                            sseConnected = true
                        }
                    },
                    onEvent = { frame ->
                        if (sseActiveThreadId == threadId) {
                            handleSseFrame(threadId, frame)
                        }
                    },
                    onTransportError = {
                        if (sseActiveThreadId == threadId) {
                            sseConnected = false
                        }
                    },
                )
            }
    }

    private fun handleSseFrame(
        threadId: String,
        frame: SseFrame,
    ) {
        if (frame.event == "ping") return
        val payload = runCatching { KeyCodeJson.instance.parseToJsonElement(frame.data).jsonObject }.getOrNull() ?: return
        when (frame.event) {
            "stream.ready" -> {
                val threadEl = payload["thread"]
                val liveEl = payload["liveStream"]
                val updatedThread =
                    threadEl?.takeUnless { it.toString() == "null" }?.let {
                        runCatching { KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), it) }.getOrNull()
                    }
                val live =
                    if (liveEl == null || liveEl.toString() == "null") {
                        null
                    } else {
                        runCatching { KeyCodeJson.instance.decodeFromJsonElement(LiveStreamState.serializer(), liveEl) }.getOrNull()
                    }
                scope.launch {
                    var appliedLive: LiveStreamState? = live
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        val nextThreads =
                            if (updatedThread != null) {
                                st.threads.map { if (it.id == updatedThread.id) updatedThread else it }
                            } else {
                                st.threads
                            }
                        val nextDetail =
                            if (cur?.thread?.id == threadId) {
                                val safeLive = sanitizeLiveStreamForMessages(cur.messages, live)
                                appliedLive = safeLive
                                cur.copy(
                                    thread = updatedThread ?: cur.thread,
                                    liveStream = safeLive,
                                )
                            } else {
                                cur
                            }
                        st.copy(
                            threads = nextThreads,
                            activeThreadDetail = nextDetail,
                            unseenCompletedThreadIds = computeUnseenCompletedThreads(
                                prevThreads = st.threads,
                                nextThreads = nextThreads,
                                activeThreadId = nextDetail?.thread?.id,
                                currentUnseen = st.unseenCompletedThreadIds,
                            ),
                        )
                    }
                    val liveChanged = fluidCloud.updateLiveStream(threadId, appliedLive)
                    if (liveChanged || updatedThread != null) {
                        syncKeepAliveService()
                    }
                }
            }

            "thread.snapshot" -> {
                val detail =
                    runCatching {
                        KeyCodeJson.instance.decodeFromJsonElement(ThreadDetail.serializer(), payload)
                    }.getOrNull() ?: return
                scope.launch {
                    applyThreadDetailSnapshot(threadId, detail)
                }
            }

            "thread.updated" -> {
                val threadEl = payload["thread"] ?: return
                val updated =
                    runCatching {
                        KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), threadEl)
                    }.getOrNull() ?: return
                scope.launch {
                    _state.update { st ->
                        val nextThreads =
                            if (updated.archivedAt == null) {
                                st.threads.map { if (it.id == updated.id) updated else it }
                            } else {
                                st.threads.filterNot { it.id == updated.id }
                            }
                        val cur = st.activeThreadDetail
                        val nextDetail =
                            if (cur?.thread?.id == threadId && updated.id == threadId) {
                                cur.copy(thread = updated)
                            } else {
                                cur
                            }
                        st.copy(
                            threads = nextThreads,
                            activeThreadDetail = nextDetail,
                            unseenCompletedThreadIds = computeUnseenCompletedThreads(
                                prevThreads = st.threads,
                                nextThreads = nextThreads,
                                activeThreadId = nextDetail?.thread?.id,
                                currentUnseen = st.unseenCompletedThreadIds,
                            ),
                        )
                    }
                    syncKeepAliveService()
                }
            }

            "thread.settled" -> {
                if (_state.value.connectionState != ConnectionState.CONNECTED) {
                    applyThreadEvent("thread.settled", payload)
                }
            }

            else -> applyThreadEvent(frame.event, payload)
        }
    }

    private fun openWebSocket(creds: ConnectionCredentials) {
        if (webSocket != null) return
        val wsUrl = creds.baseUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://") + "/ws?token=${Uri.encode(creds.accessToken)}"
        val req = Request.Builder().url(wsUrl).build()
        webSocket = api.httpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    retryAttempt = 0
                    _state.update { it.copy(connectionState = ConnectionState.CONNECTED, connectionError = null) }
                    subscribedThreadId?.let { tid ->
                        webSocket.send("""{"type":"subscribe","threadId":"$tid"}""")
                    }
                    scope.launch { catchUpMissedSettledAlerts(creds) }
                    scope.launch { refreshActivity() }
                    scope.launch { drainOfflineOutbox() }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleWsMessage(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    this@KeyCodeStore.webSocket = null
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.ERROR,
                            connectionError = t.message ?: "实时连接断开",
                        )
                    }
                    scheduleReconnect()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    this@KeyCodeStore.webSocket = null
                    if (activeCredentials != null && code != 1000) {
                        scheduleReconnect()
                    }
                }
            },
        )
    }

    private fun scheduleReconnect() {
        val creds = activeCredentials ?: return
        if (reconnectJob?.isActive == true) return
        val delayMs = min(15_000L, 1500L * (retryAttempt + 1))
        retryAttempt += 1
        reconnectJob = scope.launch {
            delay(delayMs)
            reconnectJob = null
            if (activeCredentials == creds) {
                val tsPhase = TsnetTunnel.status().phase
                if (
                    _state.value.preferences.tsnetEnabled &&
                    (tsPhase == TsnetTunnel.Phase.STOPPED || tsPhase == TsnetTunnel.Phase.FAILED)
                ) {
                    startTsnetTunnel()
                }
                connectAndBootstrap(creds)
            }
        }
    }

    private fun handleWsMessage(raw: String) {
        val root = runCatching { KeyCodeJson.instance.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val type = root["type"]?.jsonPrimitive?.content ?: return
        val payload = root["payload"]?.jsonObject ?: return

        when (type) {
            "shell.snapshot" -> {
                val threadsArr = payload["threads"]?.jsonArray ?: return
                val list = threadsArr.map {
                    KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), it)
                }
                shellSnapshotCoalescer.submit(
                    value = list,
                    immediate = _state.value.threads.isEmpty(),
                )
            }

            "stream.delta",
            "message.committed",
            "todos.updated",
            "context.updated",
            "ui.request",
            "thread.reset" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                if (sseConnected && sseActiveThreadId == tid) return
                applyThreadEvent(type, payload)
            }

            "thread.settled" -> applyThreadEvent(type, payload)

            "swarm.updated" -> applySwarmUpdatedPayload(payload)

            "channels.updated" -> {
                val arr = payload["channels"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(AgentChannel.serializer(), it) }.getOrNull()
                }
                scope.launch {
                    _state.update { it.copy(channels = list) }
                }
            }

            "projects.updated" -> {
                val arr = payload["projects"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(ProjectRecord.serializer(), it) }.getOrNull()
                }
                scope.launch {
                    _state.update { it.copy(projects = list) }
                }
            }

            "agy.accounts.updated" -> {
                val parsed =
                    runCatching {
                        KeyCodeJson.instance.decodeFromJsonElement(AgyAccountsResponse.serializer(), payload)
                    }.getOrNull() ?: return
                scope.launch {
                    applyAgyAccountInventory(parsed)
                }
            }

            "artifact.updated" -> {
                val action = payload["action"]?.jsonPrimitive?.content ?: ""
                if (action == "deleted") {
                    val deletedId = payload["id"]?.jsonPrimitive?.content ?: return
                    scope.launch {
                        _state.update { s ->
                            s.copy(artifacts = s.artifacts.filterNot { it.id == deletedId })
                        }
                    }
                    return
                }
                val artElem = payload["artifact"] ?: return
                val parsed =
                    runCatching {
                        KeyCodeJson.instance.decodeFromJsonElement(ArtifactSummary.serializer(), artElem)
                    }.getOrNull() ?: return
                scope.launch {
                    upsertArtifactSummary(parsed)
                }
            }

            "device.join.updated" -> {
                val arr = payload["pendingRequests"]?.jsonArray ?: return
                val list = arr.mapNotNull {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(DeviceJoinRequestDto.serializer(), it) }.getOrNull()
                }
                val creds = activeCredentials ?: return
                val name = creds.label.ifBlank { _state.value.hostname.ifBlank { creds.hostname } }
                scope.launch {
                    updatePendingJoinRequestsForHost(creds, name, list)
                }
            }
        }
    }

    private fun updatePendingJoinRequestsForHost(
        host: ConnectionCredentials,
        hostDisplayName: String,
        incoming: List<DeviceJoinRequestDto>,
    ) {
        _state.update { st ->
            st.copy(
                pendingJoinRequests = mergePendingJoinRequests(
                    current = st.pendingJoinRequests,
                    host = host,
                    hostDisplayName = hostDisplayName,
                    incoming = incoming,
                ),
            )
        }
    }

    suspend fun approveDeviceJoinRequest(
        host: ConnectionCredentials,
        requestId: String,
        label: String? = null,
    ): Result<DeviceJoinApproveResponse> = runCatching {
        val res = api.approveDeviceJoin(host, requestId, label)
        val hostName = host.label.ifBlank { host.hostname.ifBlank { _state.value.hostname } }
        updatePendingJoinRequestsForHost(host, hostName, res.pendingRequests)
        res
    }

    suspend fun denyDeviceJoinRequest(
        host: ConnectionCredentials,
        requestId: String,
    ): Result<DeviceJoinDenyResponse> = runCatching {
        val res = api.denyDeviceJoin(host, requestId)
        val hostName = host.label.ifBlank { host.hostname.ifBlank { _state.value.hostname } }
        updatePendingJoinRequestsForHost(host, hostName, res.pendingRequests)
        res
    }

    suspend fun completeApprovedHostJoin(
        baseUrl: String,
        poll: DeviceJoinPollResponse,
        customLabel: String? = null,
    ): ConnectionCredentials {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val token = poll.accessToken?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("宿主机未返回有效访问令牌")
        val envId = poll.environmentId?.takeIf { it.isNotBlank() } ?: cleanUrl
        val hostName = poll.hostname?.takeIf { it.isNotBlank() } ?: "Apsis Host"
        val creds = ConnectionCredentials(
            baseUrl = cleanUrl,
            accessToken = token,
            environmentId = envId,
            hostname = hostName,
            label = customLabel?.trim().orEmpty(),
        )
        prefs.saveCredentials(creds)
        if (!customLabel.isNullOrBlank()) {
            prefs.updateHostProfile(creds.environmentId, customLabel.trim(), creds.badgeColorHex)
        }
        return creds
    }

    private fun upsertArtifactSummary(item: ArtifactSummary) {
        _state.update { s ->
            val next = listOf(item) + s.artifacts.filterNot { it.id == item.id }
            s.copy(artifacts = next)
        }
    }

    suspend fun loadArtifacts(
        workspaceCwd: String? = null,
        threadId: String? = null,
        query: String? = null,
    ): Result<List<ArtifactSummary>> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val list = api.listArtifacts(creds, workspaceCwd = workspaceCwd, threadId = threadId, query = query)
            if (query.isNullOrBlank() && threadId.isNullOrBlank()) {
                _state.update { s ->
                    if (workspaceCwd.isNullOrBlank()) {
                        s.copy(artifacts = list)
                    } else {
                        val incomingIds = list.mapTo(HashSet()) { it.id }
                        val others = s.artifacts.filterNot { it.workspaceCwd == workspaceCwd || it.id in incomingIds }
                        s.copy(artifacts = list + others)
                    }
                }
            }
            list
        }
    }

    suspend fun fetchArtifact(id: String, version: Int? = null): Result<ArtifactDetail> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val detail = api.getArtifact(creds, id = id, version = version)
            upsertArtifactSummary(
                ArtifactSummary(
                    id = detail.id,
                    title = detail.title,
                    kind = detail.kind,
                    threadId = detail.threadId,
                    workspaceCwd = detail.workspaceCwd,
                    currentVersion = detail.currentVersion,
                    latestNote = detail.latestNote,
                    sizeBytes = detail.sizeBytes,
                    createdAt = detail.createdAt,
                    updatedAt = detail.updatedAt,
                ),
            )
            detail
        }
    }

    suspend fun createArtifact(
        title: String,
        kind: String = "html",
        content: String,
        note: String? = null,
        threadId: String? = null,
        workspaceCwd: String? = null,
    ): Result<ArtifactDetail> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val detail = api.createArtifact(
                creds = creds,
                title = title,
                kind = kind,
                content = content,
                note = note,
                threadId = threadId,
                workspaceCwd = workspaceCwd,
            )
            upsertArtifactSummary(
                ArtifactSummary(
                    id = detail.id,
                    title = detail.title,
                    kind = detail.kind,
                    threadId = detail.threadId,
                    workspaceCwd = detail.workspaceCwd,
                    currentVersion = detail.currentVersion,
                    latestNote = detail.latestNote,
                    sizeBytes = detail.sizeBytes,
                    createdAt = detail.createdAt,
                    updatedAt = detail.updatedAt,
                ),
            )
            detail
        }
    }

    suspend fun restoreArtifactVersion(id: String, version: Int): Result<ArtifactDetail> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val detail = api.restoreArtifactVersion(creds, id = id, version = version)
            upsertArtifactSummary(
                ArtifactSummary(
                    id = detail.id,
                    title = detail.title,
                    kind = detail.kind,
                    threadId = detail.threadId,
                    workspaceCwd = detail.workspaceCwd,
                    currentVersion = detail.currentVersion,
                    latestNote = detail.latestNote,
                    sizeBytes = detail.sizeBytes,
                    createdAt = detail.createdAt,
                    updatedAt = detail.updatedAt,
                ),
            )
            detail
        }
    }

    suspend fun deleteArtifact(id: String): Result<Unit> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            api.deleteArtifact(creds, id)
            _state.update { s -> s.copy(artifacts = s.artifacts.filterNot { it.id == id }) }
        }
    }

    // --- FCM Offline Push ---

    fun onFcmTokenRefreshed(token: String) {
        val clean = token.trim().takeIf { it.isNotEmpty() } ?: return
        _state.update { it.copy(fcmConfiguredInApp = true, fcmToken = clean) }
        val creds = activeCredentials ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { api.registerPushToken(creds, clean) }
            runCatching { api.getPushStatus(creds) }.onSuccess { st ->
                _state.update { it.copy(pushStatus = st) }
            }
        }
    }

    private suspend fun syncPushTokenAndStatusInternal(creds: ConnectionCredentials) {
        val configuredInApp = ApsisPushManager.isFirebaseConfigured(appContext)
        val token = if (configuredInApp) ApsisPushManager.fetchToken(appContext) else null
        _state.update {
            it.copy(
                fcmConfiguredInApp = configuredInApp,
                fcmToken = token ?: it.fcmToken,
            )
        }
        val activeToken = token ?: _state.value.fcmToken
        if (!activeToken.isNullOrBlank()) {
            runCatching { api.registerPushToken(creds, activeToken) }
        }
        runCatching { api.getPushStatus(creds) }.onSuccess { st ->
            _state.update { it.copy(pushStatus = st) }
        }
        syncKeepAliveService()
    }

    suspend fun refreshPushStatus(): Result<PushStatusResponse?> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            syncPushTokenAndStatusInternal(creds)
            _state.value.pushStatus
        }
    }

    suspend fun saveFcmServiceAccount(rawJson: String): Result<PushStatusResponse> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val st = api.savePushServiceAccount(creds, rawJson)
            _state.update { it.copy(pushStatus = st) }
            syncKeepAliveService()
            st
        }
    }

    suspend fun removeFcmServiceAccount(): Result<PushStatusResponse> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            val st = api.deletePushServiceAccount(creds)
            _state.update { it.copy(pushStatus = st) }
            syncKeepAliveService()
            st
        }
    }

    suspend fun sendTestPush(): Result<PushTestResponse> {
        val creds = currentCreds() ?: return Result.failure(IllegalStateException("未连接"))
        return runCatching {
            syncPushTokenAndStatusInternal(creds)
            val res = api.sendTestPush(creds)
            runCatching { api.getPushStatus(creds) }.onSuccess { st ->
                _state.update { it.copy(pushStatus = st) }
            }
            res
        }
    }

    private fun applyThreadEvent(
        type: String,
        payload: JsonObject,
    ) {
        when (type) {
            "stream.delta" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val liveEl = payload["liveStream"]
                val live = if (liveEl == null || liveEl.toString() == "null") {
                    null
                } else {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(LiveStreamState.serializer(), liveEl) }.getOrNull()
                }
                val activeDetail = _state.value.activeThreadDetail
                val isFirstToken = live != null && activeDetail?.thread?.id == tid && activeDetail.liveStream == null
                streamDeltaCoalescer.submit(
                    key = tid,
                    value = live,
                    immediate = (live == null) || isFirstToken,
                )
            }

            "message.committed" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val msgEl = payload["message"] ?: return
                val msg = runCatching { KeyCodeJson.instance.decodeFromJsonElement(ThreadMessage.serializer(), msgEl) }.getOrNull() ?: return
                streamDeltaCoalescer.cancel(tid)
                scope.launch {
                    reconcileOptimisticMessages(tid, msg)
                    if (msg.role == "user") {
                        fluidCloud.startNewTurn(tid, msg.text)
                    } else {
                        fluidCloud.updateDigest(tid) { prev ->
                            when (msg.role) {
                                "assistant" -> prev.copy(latestReply = FluidCloudMarkdown.stripMarkdownSummary(msg.text))
                                else -> prev
                            }
                        }
                    }
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            val nextMsgs = cur.messages.filterNot { it.id == msg.id } + msg
                            val nextLive =
                                if (msg.role == "assistant" && cur.liveStream?.activeMessageId == msg.id) {
                                    null
                                } else {
                                    sanitizeLiveStreamForMessages(nextMsgs, cur.liveStream)
                                }
                            st.copy(activeThreadDetail = cur.copy(messages = nextMsgs, liveStream = nextLive))
                        } else {
                            st
                        }
                    }
                    syncKeepAliveService()
                }
            }

            "todos.updated" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val arr = payload["todos"]?.jsonArray ?: return
                val todos = arr.mapNotNull { runCatching { KeyCodeJson.instance.decodeFromJsonElement(TodoItem.serializer(), it) }.getOrNull() }
                scope.launch {
                    fluidCloud.updateDigest(tid) { it.copy(todoItems = todos) }
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            st.copy(activeThreadDetail = cur.copy(todos = todos))
                        } else {
                            st
                        }
                    }
                    syncKeepAliveService()
                }
            }

            "context.updated" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val csEl = payload["contextStats"] ?: return
                val stats = runCatching { KeyCodeJson.instance.decodeFromJsonElement(ContextStats.serializer(), csEl) }.getOrNull() ?: return
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            st.copy(activeThreadDetail = cur.copy(contextStats = stats))
                        } else {
                            st
                        }
                    }
                }
            }

            "ui.request" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val reqEl = payload["request"]
                val req = if (reqEl == null || reqEl.toString() == "null") {
                    null
                } else {
                    runCatching { KeyCodeJson.instance.decodeFromJsonElement(PendingUiRequest.serializer(), reqEl) }.getOrNull()
                }
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        val nextDetail = if (cur?.thread?.id == tid) {
                            cur.copy(thread = cur.thread.copy(pendingRequest = req))
                        } else {
                            cur
                        }
                        val nextThreads = if (st.threads.any { it.id == tid }) {
                            st.threads.map { t -> if (t.id == tid) t.copy(pendingRequest = req) else t }
                        } else {
                            st.threads
                        }
                        st.copy(
                            activeThreadDetail = nextDetail,
                            threads = nextThreads,
                        )
                    }
                }
            }

            "thread.reset" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                streamDeltaCoalescer.cancel(tid)
                scope.launch {
                    if (_state.value.activeThreadDetail?.thread?.id == tid) {
                        openThread(tid)
                    }
                }
            }

            "thread.settled" -> {
                val alert = runCatching { KeyCodeJson.instance.decodeFromJsonElement(SettledAlertEvent.serializer(), payload) }.getOrNull() ?: return
                lastSettledSeenAtMs = maxOf(lastSettledSeenAtMs, System.currentTimeMillis())
                val p = _state.value.preferences
                if (p.backgroundNotificationsEnabled) {
                    NotificationHelper.postAgentAlert(
                        context = appContext,
                        alert = alert,
                        notifyOnComplete = p.notifyOnComplete,
                        notifyOnError = p.notifyOnError,
                        notifyOnApproval = p.notifyOnApproval,
                        notifySound = p.notifySound,
                        showDetails = p.liveUpdatesShowDetails,
                    )
                }
            }

            "swarm.updated" -> applySwarmUpdatedPayload(payload)
        }
    }

    private fun applySwarmUpdatedPayload(payload: JsonObject) {
        val event = runCatching {
            KeyCodeJson.instance.decodeFromJsonElement(SwarmUpdatedEvent.serializer(), payload)
        }.getOrNull() ?: return
        val tid = event.threadId.trim()
        if (tid.isEmpty()) return
        _swarmUpdates.tryEmit(event)
        val summary = event.summary ?: return
        scope.launch {
            _state.update { st ->
                val nextThreads = st.threads.map { t ->
                    if (t.id == tid) t.copy(swarmSummary = summary) else t
                }
                val cur = st.activeThreadDetail
                val nextDetail = if (cur?.thread?.id == tid) {
                    cur.copy(thread = cur.thread.copy(swarmSummary = summary))
                } else {
                    cur
                }
                st.copy(
                    threads = nextThreads,
                    activeThreadDetail = nextDetail,
                    unseenCompletedThreadIds = computeUnseenCompletedThreads(
                        prevThreads = st.threads,
                        nextThreads = nextThreads,
                        activeThreadId = nextDetail?.thread?.id,
                        currentUnseen = st.unseenCompletedThreadIds,
                    ),
                )
            }
            syncKeepAliveService()
        }
    }

    private fun applyThreadDetailSnapshot(
        threadId: String,
        detail: ThreadDetail,
    ) {
        streamDeltaCoalescer.cancel(threadId)
        // Keep bubbles the daemon hasn't acknowledged yet, so a reload doesn't lose them. A "sending"
        // bubble older than 5 minutes is a dead request, so it's dropped instead of lingering forever.
        val cutoff = java.time.Instant.now().minusSeconds(300).toString()
        val latestUserPrompt = detail.messages.lastOrNull { it.role == "user" }?.text
        val latestAssistantReply = detail.liveStream?.text?.takeIf { it.isNotBlank() }
            ?: detail.messages.lastOrNull { it.role == "assistant" }?.text
        fluidCloud.updateDigest(threadId) { prev ->
            prev.copy(
                latestPrompt = FluidCloudMarkdown.cleanPrompt(latestUserPrompt) ?: prev.latestPrompt,
                latestReply = FluidCloudMarkdown.stripMarkdownSummary(latestAssistantReply) ?: prev.latestReply,
                todoItems = detail.todos,
            )
        }
        fluidCloud.updateLiveStream(threadId, detail.liveStream)
        val previous = _state.value.activeThreadDetail?.takeIf { it.thread.id == threadId }
        val pending =
            previous?.messages?.filter { m ->
                m.status == "failed" || (m.status == "sending" && m.createdAt > cutoff)
            }.orEmpty()
        localModes.keys.retainAll(pending.map { it.id }.toSet())
        // 服务端快照只带最近一页：本地已经翻出来的更早历史不该因为一次重连就消失。
        val olderPrefix =
            if (detail.hasMoreHistory && previous != null) {
                val incomingIds = detail.messages.mapTo(HashSet()) { it.id }
                val firstIncoming = detail.messages.firstOrNull()
                if (firstIncoming == null) {
                    emptyList()
                } else {
                    previous.messages.filter { m -> m.id !in incomingIds && m.createdAt < firstIncoming.createdAt }
                }
            } else {
                emptyList()
            }
        val rawMergedMessages = olderPrefix + detail.messages + pending
        val lastIdxById = HashMap<String, Int>(rawMergedMessages.size)
        rawMergedMessages.forEachIndexed { idx, m ->
            if (m.id.isNotBlank()) lastIdxById[m.id] = idx
        }
        val dedupedMessages = rawMergedMessages.filterIndexed { idx, m ->
            m.id.isBlank() || lastIdxById[m.id] == idx
        }
        val merged =
            detail.copy(
                messages = dedupedMessages,
                liveStream = sanitizeLiveStreamForMessages(dedupedMessages, detail.liveStream),
                hasMoreHistory = detail.hasMoreHistory || olderPrefix.isNotEmpty(),
            )
        cacheThreadDetail(merged)
        _state.update {
            it.copy(activeThreadDetail = merged)
        }
    }

    /** 冷启/进程重建后短暂等待 prefs 凭证与内置 Tailscale SOCKS 就绪，避免立刻抛错或直连死路。 */
    private suspend fun awaitCredentialsForOpen(): ConnectionCredentials {
        activeCredentials?.let { return it }
        val loaded = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                prefs.flow.first { it.credentials != null }.credentials
            }
        }.getOrNull()
        if (loaded != null) {
            activeCredentials = loaded
            return loaded
        }
        error("尚未连接主机")
    }

    private suspend fun awaitTsnetIfNeeded(creds: ConnectionCredentials) {
        if (!_state.value.preferences.tsnetEnabled) return
        if (!EndpointProber.isTailnetUrl(creds.baseUrl)) return
        if (api.currentSocksPort() != null) return
        if (tsnetJob?.isActive != true) {
            startTsnetTunnel(preferredProbe = creds.baseUrl)
        }
        runCatching {
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                TsnetTunnel.statusFlow.first {
                    api.currentSocksPort() != null ||
                        it.phase == TsnetTunnel.Phase.READY ||
                        it.phase == TsnetTunnel.Phase.FAILED
                }
            }
        }
    }

    suspend fun openThread(threadId: String): Result<ThreadDetail> = runCatching {
        // 先用内存缓存瞬时展示（0ms），后台静默同步最新消息与流状态，避免切回或前台恢复时白屏卡骨架。
        if (_state.value.activeThreadDetail?.thread?.id != threadId) {
            peekCachedThreadDetail(threadId)?.let { cached ->
                _state.update { st ->
                    if (st.activeThreadDetail?.thread?.id == threadId) st else st.copy(activeThreadDetail = cached)
                }
            }
        }
        if (subscribedThreadId != null && subscribedThreadId != threadId) {
            webSocket?.send("""{"type":"unsubscribe","threadId":"$subscribedThreadId"}""")
        }
        subscribedThreadId = threadId
        NotificationHelper.visibleThreadId = threadId
        NotificationHelper.cancelThreadAlert(appContext, threadId)
        syncKeepAliveService()

        val creds = awaitCredentialsForOpen()
        awaitTsnetIfNeeded(creds)

        webSocket?.send("""{"type":"subscribe","threadId":"$threadId"}""")
        val detail = api.getThreadDetail(creds, threadId)
        applyThreadDetailSnapshot(threadId, detail)
        startThreadSse(creds, threadId, detail.sseSeq)
        detail
    }

    /**
     * 上滚翻历史：以当前最早一条为游标向服务端要更早的一页，拼到已加载消息前面。
     * 返回实际新增条数（0 表示没有更多历史或请求失败）。
     */
    suspend fun loadOlderMessages(threadId: String): Int {
        val creds = activeCredentials ?: return 0
        val current = _state.value.activeThreadDetail?.takeIf { it.thread.id == threadId } ?: return 0
        if (!current.hasMoreHistory) return 0
        val oldest = current.messages.firstOrNull() ?: return 0
        val page =
            runCatching {
                api.getOlderMessages(creds, threadId, oldest.createdAt, oldest.id)
            }.getOrNull() ?: return 0

        val existing = current.messages.mapTo(HashSet()) { it.id }
        val older = page.messages.filterNot { it.id in existing }
        _state.update { st ->
            val cur = st.activeThreadDetail?.takeIf { it.thread.id == threadId } ?: return@update st
            val knownIds = cur.messages.mapTo(HashSet()) { it.id }
            val prepend = older.filterNot { it.id in knownIds }
            st.copy(
                activeThreadDetail =
                    cur.copy(
                        messages = prepend + cur.messages,
                        hasMoreHistory = page.hasMoreHistory,
                        totalMessages = page.totalMessages,
                    ),
            )
        }
        return older.size
    }

    fun leaveThread(threadId: String) {
        // 离开前把当前最新详情存入内存 LRU 缓存，下次切回秒开。
        _state.value.activeThreadDetail?.takeIf { it.thread.id == threadId }?.let { cacheThreadDetail(it) }
        if (subscribedThreadId == threadId) {
            webSocket?.send("""{"type":"unsubscribe","threadId":"$threadId"}""")
            subscribedThreadId = null
        }
        if (sseActiveThreadId == threadId) {
            stopThreadSse()
        }
        if (NotificationHelper.visibleThreadId == threadId) {
            NotificationHelper.visibleThreadId = null
        }
        _state.update {
            if (it.activeThreadDetail?.thread?.id == threadId) it.copy(activeThreadDetail = null) else it
        }
        syncKeepAliveService()
    }

    /**
     * Send with an optimistic bubble: the user's message appears immediately, then the daemon's
     * broadcast reconciles it. Without this the bubble only shows up after the full round trip
     * (HTTP → daemon → pi → WS), which is what made sending feel unresponsive.
     */
    fun sendOptimistic(
        threadId: String,
        text: String,
        mode: String,
        attachments: List<AttachmentRef>,
        onFailure: (String) -> Unit,
    ) {
        val creds = activeCredentials ?: return
        if (attachments.isEmpty() && _state.value.connectionState != ConnectionState.CONNECTED) {
            enqueueOfflineOutbox(threadId, text, mode)
            onFailure("当前离线，已暂存本地待发队列，重连后自动发送")
            return
        }
        val localId = "local-${java.util.UUID.randomUUID()}"
        localModes[localId] = mode
        val local = ThreadMessage(
            id = localId,
            threadId = threadId,
            role = "user",
            text = text,
            attachments = attachments,
            createdAt = java.time.Instant.now().toString(),
            status = "sending",
        )
        _state.update { st ->
            val cur = st.activeThreadDetail
            if (cur?.thread?.id == threadId) {
                val nextMsgs = cur.messages + local
                val nextLive = sanitizeLiveStreamForMessages(nextMsgs, cur.liveStream)
                st.copy(activeThreadDetail = cur.copy(messages = nextMsgs, liveStream = nextLive))
            } else st
        }
        scope.launch {
            runCatching {
                api.sendMessage(creds, threadId, text, mode, attachments.map { it.id })
            }.onFailure { err ->
                if (attachments.isEmpty() && err is java.io.IOException) {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == threadId) {
                            st.copy(activeThreadDetail = cur.copy(messages = cur.messages.filterNot { it.id == localId }))
                        } else st
                    }
                    enqueueOfflineOutbox(threadId, text, mode)
                    onFailure("网络中断，已暂存离线待发箱，恢复后自动发送")
                } else {
                    markLocalMessage(threadId, localId, "failed")
                    onFailure(err.message ?: "发送失败")
                }
            }
        }
    }

    // --- P3-2: Global Activity Inbox & Offline Outbox ---

    fun refreshActivity() {
        val creds = activeCredentials ?: return
        scope.launch {
            _state.update { it.copy(activityLoading = true) }
            runCatching { api.getActivityFeed(creds) }
                .onSuccess { feed ->
                    _state.update { it.copy(activityFeed = feed, activityLoading = false) }
                }
                .onFailure {
                    _state.update { it.copy(activityLoading = false) }
                }
        }
    }

    fun enqueueOfflineOutbox(threadId: String, text: String, mode: String = "auto") {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val item = OfflineOutboxItem(
            id = "outbox-${java.util.UUID.randomUUID().toString().take(10)}",
            threadId = threadId,
            text = trimmed,
            mode = mode,
            createdAt = java.time.Instant.now().toString(),
        )
        val updated = (_state.value.offlineOutbox + item).takeLast(30)
        _state.update { it.copy(offlineOutbox = updated) }
        scope.launch { runCatching { prefs.saveOfflineOutbox(updated) } }
    }

    fun removeOfflineOutboxItem(itemId: String) {
        val updated = _state.value.offlineOutbox.filterNot { it.id == itemId }
        _state.update { it.copy(offlineOutbox = updated) }
        scope.launch { runCatching { prefs.saveOfflineOutbox(updated) } }
    }

    fun clearOfflineOutbox(threadId: String? = null) {
        val updated = if (threadId == null) {
            emptyList()
        } else {
            _state.value.offlineOutbox.filterNot { it.threadId == threadId }
        }
        _state.update { it.copy(offlineOutbox = updated) }
        scope.launch { runCatching { prefs.saveOfflineOutbox(updated) } }
    }

    @Volatile private var drainingOutbox = false

    fun drainOfflineOutbox() {
        val creds = activeCredentials ?: return
        if (drainingOutbox || _state.value.offlineOutbox.isEmpty()) return
        drainingOutbox = true
        scope.launch {
            try {
                val snapshot = _state.value.offlineOutbox.toList()
                val remaining = snapshot.toMutableList()
                val touchedThreads = mutableSetOf<String>()
                for (item in snapshot) {
                    val ok = runCatching {
                        api.sendMessage(creds, item.threadId, item.text, item.mode, emptyList())
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        remaining.removeAll { it.id == item.id }
                        touchedThreads += item.threadId
                    } else {
                        break // 网络仍未稳定，保留剩余 FIFO 顺序下次重连继续
                    }
                }
                _state.update { it.copy(offlineOutbox = remaining) }
                runCatching { prefs.saveOfflineOutbox(remaining) }
                val activeId = _state.value.activeThreadDetail?.thread?.id
                if (activeId != null && activeId in touchedThreads) {
                    openThread(activeId)
                }
                if (touchedThreads.isNotEmpty()) {
                    refreshActivity()
                }
            } finally {
                drainingOutbox = false
            }
        }
    }

    /** Retry a bubble that failed to send: same content, a fresh optimistic id. */
    fun retryLocalMessage(threadId: String, messageId: String, onFailure: (String) -> Unit) {
        val cur = _state.value.activeThreadDetail ?: return
        if (cur.thread.id != threadId) return
        val failed = cur.messages.firstOrNull { it.id == messageId && it.status == "failed" } ?: return
        _state.update { st ->
            val detail = st.activeThreadDetail
            if (detail?.thread?.id == threadId) {
                st.copy(activeThreadDetail = detail.copy(messages = detail.messages.filterNot { it.id == messageId }))
            } else st
        }
        sendOptimistic(threadId, failed.text, localModes.remove(messageId) ?: "auto", failed.attachments, onFailure)
    }

    private fun markLocalMessage(threadId: String, messageId: String, status: String?) {
        _state.update { st ->
            val cur = st.activeThreadDetail
            if (cur?.thread?.id != threadId) return@update st
            st.copy(
                activeThreadDetail = cur.copy(
                    messages = cur.messages.map { if (it.id == messageId) it.copy(status = status) else it },
                ),
            )
        }
    }

    /** Drop the optimistic bubble once the daemon has committed the real user message. */
    private fun reconcileOptimisticMessages(threadId: String, committed: ThreadMessage) {
        if (committed.role != "user") return
        var dropped: List<String> = emptyList()
        _state.update { st ->
            val cur = st.activeThreadDetail
            if (cur?.thread?.id != threadId) return@update st
            // The daemon never echoes our local id back, so text + attachment count is the only
            // handle. Drop the first match only, so a repeated identical message doesn't vanish twice.
            val drop = cur.messages.firstOrNull { local ->
                local.status != null && local.role == "user" &&
                    local.text == committed.text && local.attachments.size == committed.attachments.size
            }
            if (drop == null) return@update st
            dropped = listOf(drop.id)
            st.copy(activeThreadDetail = cur.copy(messages = cur.messages.filterNot { it.id == drop.id }))
        }
        dropped.forEach { localModes.remove(it) }
    }

    /** Ask the daemon to re-probe `pi` for updated models and slash commands, then sync UI state. */
    suspend fun refreshCatalog(): Result<CatalogResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val catalog = api.refreshCatalog(creds)
            _state.update {
                it.copy(
                    models = catalog.models,
                    commands = catalog.commands,
                )
            }
            catalog
        }
    }

    // --- Agent Channels & Pi API Model Providers ---

    suspend fun refreshChannels(): Result<List<AgentChannel>> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val list = api.fetchChannels(creds)
            _state.update { it.copy(channels = list) }
            list
        }
    }

    suspend fun probeAllChannels(): Result<List<AgentChannel>> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val list = api.probeAllChannels(creds)
            _state.update { it.copy(channels = list) }
            list
        }
    }

    suspend fun probeChannel(channelId: String): Result<ChannelProbeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.probeChannel(creds, channelId)
            _state.update { it.copy(channels = res.channels) }
            res
        }
    }

    suspend fun probeChannelDraft(driver: String, config: ChannelConfig? = null): Result<ChannelProbeResult> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            api.probeChannelDraft(creds, driver, config)
        }
    }

    suspend fun createChannel(
        driver: String,
        name: String,
        description: String = "",
        enabled: Boolean = true,
        isDefault: Boolean = false,
        config: ChannelConfig = ChannelConfig(),
    ): Result<ChannelActionResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.createChannel(creds, driver, name, description, enabled, isDefault, config)
            _state.update { it.copy(channels = res.channels) }
            res
        }
    }

    suspend fun updateChannel(
        channelId: String,
        name: String? = null,
        description: String? = null,
        enabled: Boolean? = null,
        isDefault: Boolean? = null,
        config: ChannelConfig? = null,
    ): Result<ChannelActionResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.updateChannel(creds, channelId, name, description, enabled, isDefault, config)
            _state.update { it.copy(channels = res.channels) }
            res
        }
    }

    suspend fun setDefaultChannel(channelId: String): Result<ChannelActionResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.setDefaultChannel(creds, channelId)
            _state.update { it.copy(channels = res.channels) }
            res
        }
    }

    suspend fun deleteChannel(channelId: String): Result<List<AgentChannel>> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val list = api.deleteChannel(creds, channelId)
            _state.update { it.copy(channels = list) }
            list
        }
    }

    suspend fun refreshPiProviders(): Result<PiProvidersResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.fetchPiProviders(creds)
            _state.update { it.copy(piProviders = res.providers, piModelsFilePath = res.modelsFilePath) }
            res
        }
    }

    suspend fun testPiProvider(
        id: String? = null,
        apiName: String? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        authHeader: Boolean? = null,
        headers: Map<String, String>? = null,
    ): Result<PiModelProviderTestResult> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            api.testPiProvider(creds, id, apiName, baseUrl, apiKey, authHeader, headers)
        }
    }

    suspend fun upsertPiProvider(
        id: String,
        apiProtocol: String,
        baseUrl: String,
        apiKey: String? = null,
        clearApiKey: Boolean = false,
        authHeader: Boolean? = null,
        headers: Map<String, String>? = null,
        models: List<PiModelEntry>? = null,
    ): Result<PiProviderActionResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.upsertPiProvider(creds, id, apiProtocol, baseUrl, apiKey, clearApiKey, authHeader, headers, models)
            _state.update { it.copy(piProviders = res.providers) }
            refreshCatalog()
            res
        }
    }

    suspend fun deletePiProvider(id: String): Result<List<PiModelProviderSummary>> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val list = api.deletePiProvider(creds, id)
            _state.update { it.copy(piProviders = list) }
            refreshCatalog()
            list
        }
    }

    suspend fun switchThreadChannel(
        threadId: String,
        channelId: String?,
        engine: String? = null,
        agyAccount: String? = null,
        carryHistory: Boolean = true,
    ): Result<ThreadSummary> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val updated = api.switchThreadChannel(
                creds = creds,
                threadId = threadId,
                channelId = channelId,
                engine = engine,
                agyAccount = agyAccount,
                carryHistory = carryHistory,
            )
            openThread(threadId)
            updated
        }
    }

    suspend fun loadAgyQuotas(
        accountId: String? = null,
        force: Boolean = false,
        silent: Boolean = false,
    ): Result<AgyQuotaResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        val normalizedId = accountId?.trim()?.takeIf { it.isNotEmpty() }
        if (!silent) {
            _state.update {
                if (normalizedId == null) {
                    it.copy(agyQuotaRefreshingAll = true)
                } else {
                    it.copy(agyQuotaRefreshingIds = it.agyQuotaRefreshingIds + normalizedId)
                }
            }
        }
        return try {
            runCatching {
                val res =
                    if (force) {
                        api.refreshAgyQuota(creds, normalizedId)
                    } else {
                        api.fetchAgyQuota(creds, accountId = normalizedId, force = false)
                    }
                if (res.accounts.isNotEmpty()) {
                    _state.update { cur ->
                        cur.copy(
                            agyAccounts = res.accounts,
                            defaultAgyAccountId = res.accounts.firstOrNull { it.isDefault }?.id ?: cur.defaultAgyAccountId,
                            agyQuotaRefreshIntervalMinutes = res.refreshIntervalMinutes ?: cur.agyQuotaRefreshIntervalMinutes,
                        )
                    }
                } else {
                    val patchById = buildMap {
                        res.quota?.let { put(it.accountId, it) }
                        res.quotas.forEach { put(it.accountId, it) }
                    }
                    if (patchById.isNotEmpty() || res.refreshIntervalMinutes != null) {
                        _state.update { cur ->
                            val updatedAccounts = if (cur.agyAccounts.isEmpty() && patchById.isNotEmpty()) {
                                patchById.values.map { q ->
                                    AgyAccountInfo(
                                        id = q.accountId,
                                        email = "Antigravity Hub",
                                        enabled = true,
                                        isDefault = true,
                                        label = "Hub 本机账号",
                                        healthStatus = "ok",
                                        quota = q,
                                    )
                                }
                            } else {
                                cur.agyAccounts.map { acc ->
                                    patchById[acc.id]?.let { acc.copy(quota = it) } ?: acc
                                }
                            }
                            cur.copy(
                                agyAccounts = updatedAccounts,
                                defaultAgyAccountId = cur.defaultAgyAccountId ?: updatedAccounts.firstOrNull()?.id,
                                agyQuotaRefreshIntervalMinutes = res.refreshIntervalMinutes ?: cur.agyQuotaRefreshIntervalMinutes,
                            )
                        }
                    }
                }
                res
            }
        } finally {
            if (!silent) {
                _state.update {
                    if (normalizedId == null) {
                        it.copy(agyQuotaRefreshingAll = false)
                    } else {
                        it.copy(agyQuotaRefreshingIds = it.agyQuotaRefreshingIds - normalizedId)
                    }
                }
            }
        }
    }

    suspend fun updateAgyQuotaRefreshInterval(minutes: Int): Result<Int> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        val normalized = if (minutes <= 0) 0 else minutes.coerceIn(5, 720)
        val previous = _state.value.agyQuotaRefreshIntervalMinutes
        _state.update { it.copy(agyQuotaRefreshIntervalMinutes = normalized) }
        return runCatching {
            val res = api.updateAgyQuotaSettings(creds, normalized)
            applyAgyAccountInventory(res)
            res.refreshIntervalMinutes ?: res.quotaRefreshIntervalMinutes ?: normalized
        }.onFailure {
            _state.update { cur -> cur.copy(agyQuotaRefreshIntervalMinutes = previous) }
        }
    }

    private fun applyAgyAccountInventory(res: AgyAccountsResponse) {
        _state.update { cur ->
            cur.copy(
                agyAccounts = res.accounts,
                disabledAgyAccounts = res.disabledAccounts,
                defaultAgyAccountId = res.defaultAccountId,
                agyQuotaRefreshIntervalMinutes = res.quotaRefreshIntervalMinutes
                    ?: res.refreshIntervalMinutes
                    ?: cur.agyQuotaRefreshIntervalMinutes,
                channels = res.channels ?: cur.channels,
            )
        }
    }

    // ── 单实例 Antigravity 托管运行时与 ACP 原生认证 ──

    suspend fun refreshAntigravityRuntime(): Result<AntigravityRuntimeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.getAntigravityRuntime(creds)
            _state.update {
                it.copy(
                    antigravityRuntime = res.runtime,
                    antigravityAuth = res.auth ?: it.antigravityAuth,
                )
            }
            res
        }
    }

    suspend fun checkAntigravityRuntimeUpdate(): Result<AntigravityRuntimeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res = api.checkAntigravityRuntimeUpdate(creds)
                _state.update {
                    it.copy(
                        antigravityRuntime = res.runtime,
                        antigravityAuth = res.auth ?: it.antigravityAuth,
                    )
                }
                res
            }
        }
    }

    suspend fun installAntigravityRuntime(forceUpdate: Boolean = false): Result<AntigravityRuntimeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res = api.installAntigravityRuntime(creds, forceUpdate = forceUpdate)
                _state.update { it.copy(antigravityRuntime = res.runtime) }
                res
            }
        }
    }

    suspend fun cancelAntigravityRuntimeInstall(): Result<AntigravityCancelInstallResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.cancelAntigravityRuntimeInstall(creds)
            _state.update { it.copy(antigravityRuntime = res.runtime) }
            res
        }
    }

    suspend fun uninstallAntigravityRuntime(): Result<AntigravityRuntimeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res = api.uninstallAntigravityRuntime(creds)
                _state.update {
                    it.copy(
                        antigravityRuntime = res.runtime,
                        antigravityAuth = res.auth ?: it.antigravityAuth,
                    )
                }
                res
            }
        }
    }

    suspend fun updateAntigravityRuntimeConfig(
        binaryPath: String? = null,
        authMethod: String? = null,
        apiKey: String? = null,
        clearApiKey: Boolean = false,
        gcpProject: String? = null,
        gcpLocation: String? = null,
    ): Result<AntigravityRuntimeResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res =
                    api.updateAntigravityRuntimeConfig(
                        creds = creds,
                        binaryPath = binaryPath,
                        authMethod = authMethod,
                        apiKey = apiKey,
                        clearApiKey = clearApiKey,
                        gcpProject = gcpProject,
                        gcpLocation = gcpLocation,
                    )
                _state.update {
                    it.copy(
                        antigravityRuntime = res.runtime,
                        antigravityAuth = res.auth ?: it.antigravityAuth,
                    )
                }
                res
            }
        }
    }

    suspend fun refreshAntigravityAuthStatus(): Result<AntigravityAuthResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.getAntigravityAuthStatus(creds)
            _state.update {
                it.copy(
                    antigravityAuth = res.auth,
                    antigravityRuntime = res.runtime ?: it.antigravityRuntime,
                )
            }
            res
        }
    }

    suspend fun startAntigravityAuth(forceRelogin: Boolean = false): Result<AntigravityAuthResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res = api.startAntigravityAuth(creds, forceRelogin = forceRelogin)
                _state.update { it.copy(antigravityAuth = res.auth) }
                res
            }
        }
    }

    suspend fun submitAntigravityAuthCallback(
        flowId: String?,
        callbackUrl: String,
    ): Result<AntigravityAuthResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.submitAntigravityAuthCallback(creds, flowId, callbackUrl)
            _state.update { it.copy(antigravityAuth = res.auth) }
            res
        }
    }

    suspend fun cancelAntigravityAuth(): Result<AntigravityAuthResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.cancelAntigravityAuth(creds)
            _state.update { it.copy(antigravityAuth = res.auth) }
            res
        }
    }

    suspend fun logoutAntigravityAuth(): Result<AntigravityAuthResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return withAntigravityBusy {
            runCatching {
                val res = api.logoutAntigravityAuth(creds)
                _state.update {
                    it.copy(
                        antigravityAuth = res.auth,
                        antigravityRuntime = res.runtime ?: it.antigravityRuntime,
                    )
                }
                res
            }
        }
    }

    suspend fun refreshTitleNamingSettings(
        refresh: Boolean = false,
        hydrate: Boolean = false,
    ): Result<TitleNamingSettingsResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching { api.getTitleNamingSettings(creds, refresh = refresh, hydrate = hydrate) }
            .onSuccess { res ->
                _state.update {
                    it.copy(
                        titleNaming = res.settings,
                        titleCandidateModels = res.candidates,
                    )
                }
            }
    }

    suspend fun updateTitleNamingSettings(
        settings: ThreadTitleNamingSettings,
    ): Result<TitleNamingSettingsResponse> {
        val creds = activeCredentials ?: return Result.failure(IllegalStateException("尚未连接主机"))
        return runCatching {
            val res = api.updateTitleNamingSettings(creds, settings)
            _state.update {
                it.copy(
                    titleNaming = res.settings,
                    titleCandidateModels = res.candidates,
                )
            }
            res
        }
    }

    fun currentCreds(): ConnectionCredentials? = activeCredentials
}

/**
 * 若 [liveStream] 的 `activeMessageId` 已落盘于 [messages] 中且其后已有更新的 user/system 边界消息
 * （例如用户刚发送新消息而旧回合的 liveStream 尚未清零），丢弃该过期 liveStream，
 * 避免与已提交的旧回合产生同 ID 冲突。
 */
internal fun sanitizeLiveStreamForMessages(
    messages: List<ThreadMessage>,
    liveStream: LiveStreamState?,
): LiveStreamState? {
    if (liveStream == null) return null
    val activeId = liveStream.activeMessageId?.takeIf { it.isNotBlank() } ?: return liveStream
    val existingIdx = messages.indexOfLast { it.id == activeId }
    if (existingIdx < 0) return liveStream
    val supersededByBoundary =
        (existingIdx + 1 until messages.size).any { idx ->
            val role = messages[idx].role
            role == "user" || role == "system"
        }
    return if (supersededByBoundary) null else liveStream
}
