package dev.keycode.app.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.isActive
import dev.keycode.app.service.AgentKeepAliveService
import dev.keycode.app.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.min

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

data class KeyCodeUiState(
    val preferences: AppPreferences = AppPreferences(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val connectionError: String? = null,
    val hostname: String = "",
    val homeDir: String = "",
    val latencyMs: Long? = null,
    val projects: List<ProjectRecord> = emptyList(),
    val threads: List<ThreadSummary> = emptyList(),
    val archivedThreads: List<ThreadSummary> = emptyList(),
    val models: List<ModelDescriptor> = emptyList(),
    val commands: List<SlashCommandDescriptor> = emptyList(),
    val activeThreadDetail: ThreadDetail? = null,
    val showArchived: Boolean = false,
    val hostStatus: HostStatusResponse? = null,
    val usageStats: UsageResponse? = null,
)

class KeyCodeStore(private val appContext: Context) {
    val api = KeyCodeApi()
    val prefs = PreferencesStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(KeyCodeUiState())
    val state: StateFlow<KeyCodeUiState> = _state.asStateFlow()

    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var subscribedThreadId: String? = null
    private var activeCredentials: ConnectionCredentials? = null
    private var retryAttempt = 0
    private var keepAlivePermissionGranted = NotificationHelper.hasNotificationPermission(appContext)
    private var pingJob: Job? = null

    init {
        startPingLoop()
        scope.launch {
            prefs.flow.collectLatest { pref ->
                _state.update { it.copy(preferences = pref) }
                val prevCreds = activeCredentials
                activeCredentials = pref.credentials
                if (pref.credentials == null) {
                    disconnectWs()
                    pingJob?.cancel()
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.DISCONNECTED,
                            connectionError = null,
                            projects = emptyList(),
                            threads = emptyList(),
                            models = emptyList(),
                            commands = emptyList(),
                            activeThreadDetail = null,
                        )
                    }
                } else if (prevCreds != pref.credentials) {
                    connectAndBootstrap(pref.credentials)
                }
                syncKeepAliveService()
            }
        }
    }

    fun onPermissionStatusChanged() {
        keepAlivePermissionGranted = NotificationHelper.hasNotificationPermission(appContext)
        syncKeepAliveService()
    }

    private fun syncKeepAliveService() {
        val pref = _state.value.preferences
        val shouldRun = pref.credentials != null && pref.backgroundNotificationsEnabled && keepAlivePermissionGranted
        val activeRuns = _state.value.threads.count {
            it.archivedAt == null && (it.status == "running" || it.status == "waiting")
        }
        AgentKeepAliveService.sync(appContext, shouldRun, activeRuns)
    }

    fun parsePairingInput(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("keycode://", ignoreCase = true)) {
            val uri = Uri.parse(trimmed)
            val url = uri.getQueryParameter("url")?.trim().orEmpty()
            val code = uri.getQueryParameter("code")?.trim().orEmpty()
            if (url.isNotEmpty() && code.isNotEmpty()) return url to code
        }
        return null
    }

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

    suspend fun refreshBootstrap(includeArchived: Boolean = _state.value.showArchived) {
        val creds = activeCredentials ?: return
        val start = SystemClock.elapsedRealtime()
        _state.update { it.copy(connectionState = ConnectionState.CONNECTING, connectionError = null) }
        try {
            val data = api.bootstrap(creds, archived = includeArchived)
            val rtt = SystemClock.elapsedRealtime() - start
            val active = data.threads.filter { it.archivedAt == null }
            val archived = data.threads.filter { it.archivedAt != null }
            val hostStatus = runCatching { api.getHostStatus(creds) }.getOrNull()
            val usageStats = runCatching { api.getUsage(creds, 30) }.getOrNull()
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
                    models = data.models,
                    commands = data.commands,
                    hostStatus = hostStatus,
                    usageStats = usageStats,
                )
            }
            syncKeepAliveService()
            openWebSocket(creds)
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

    fun fetchUsageStats(days: Int) {
        val creds = activeCredentials ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val stats = api.getUsage(creds, days)
                _state.update { it.copy(usageStats = stats) }
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(7000L)
                val creds = activeCredentials
                if (creds != null && _state.value.connectionState == ConnectionState.CONNECTED) {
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
                }
            }
        }
    }

    private fun connectAndBootstrap(creds: ConnectionCredentials) {
        disconnectWs()
        scope.launch {
            refreshBootstrap()
        }
    }

    private fun disconnectWs() {
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "client disconnect")
        webSocket = null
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
            if (activeCredentials == creds) {
                refreshBootstrap()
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
                scope.launch {
                    _state.update { st ->
                        val activeDetail = st.activeThreadDetail
                        val updatedThread = activeDetail?.let { d -> list.find { it.id == d.thread.id } }
                        st.copy(
                            threads = list.filter { it.archivedAt == null },
                            activeThreadDetail = if (activeDetail != null && updatedThread != null) {
                                activeDetail.copy(thread = updatedThread)
                            } else {
                                activeDetail
                            },
                        )
                    }
                    syncKeepAliveService()
                }
            }

            "stream.delta" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val liveEl = payload["liveStream"]
                val live = if (liveEl == null || liveEl.toString() == "null") {
                    null
                } else {
                    KeyCodeJson.instance.decodeFromJsonElement(LiveStreamState.serializer(), liveEl)
                }
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            st.copy(activeThreadDetail = cur.copy(liveStream = live))
                        } else {
                            st
                        }
                    }
                }
            }

            "message.committed" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val msgEl = payload["message"] ?: return
                val msg = KeyCodeJson.instance.decodeFromJsonElement(ThreadMessage.serializer(), msgEl)
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            val nextMsgs = cur.messages.filterNot { it.id == msg.id } + msg
                            st.copy(activeThreadDetail = cur.copy(messages = nextMsgs))
                        } else {
                            st
                        }
                    }
                }
            }

            "todos.updated" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val arr = payload["todos"]?.jsonArray ?: return
                val todos = arr.map { KeyCodeJson.instance.decodeFromJsonElement(TodoItem.serializer(), it) }
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            st.copy(activeThreadDetail = cur.copy(todos = todos))
                        } else {
                            st
                        }
                    }
                }
            }

            "context.updated" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                val csEl = payload["contextStats"] ?: return
                val stats = KeyCodeJson.instance.decodeFromJsonElement(ContextStats.serializer(), csEl)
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
                    KeyCodeJson.instance.decodeFromJsonElement(PendingUiRequest.serializer(), reqEl)
                }
                scope.launch {
                    _state.update { st ->
                        val cur = st.activeThreadDetail
                        if (cur?.thread?.id == tid) {
                            st.copy(
                                activeThreadDetail = cur.copy(
                                    thread = cur.thread.copy(pendingRequest = req),
                                ),
                            )
                        } else {
                            st
                        }
                    }
                }
            }

            "thread.reset" -> {
                val tid = payload["threadId"]?.jsonPrimitive?.content ?: return
                scope.launch {
                    if (_state.value.activeThreadDetail?.thread?.id == tid) {
                        openThread(tid)
                    }
                }
            }

            "thread.settled" -> {
                val alert = KeyCodeJson.instance.decodeFromJsonElement(SettledAlertEvent.serializer(), payload)
                val p = _state.value.preferences
                if (p.backgroundNotificationsEnabled) {
                    NotificationHelper.postAgentAlert(
                        context = appContext,
                        alert = alert,
                        notifyOnComplete = p.notifyOnComplete,
                        notifyOnError = p.notifyOnError,
                        notifyOnApproval = p.notifyOnApproval,
                        notifySound = p.notifySound,
                        notifyVibration = p.notifyVibration,
                    )
                }
            }
        }
    }

    suspend fun openThread(threadId: String): Result<ThreadDetail> = runCatching {
        val creds = activeCredentials ?: error("尚未连接主机")
        if (subscribedThreadId != null && subscribedThreadId != threadId) {
            webSocket?.send("""{"type":"unsubscribe","threadId":"$subscribedThreadId"}""")
        }
        subscribedThreadId = threadId
        NotificationHelper.visibleThreadId = threadId
        webSocket?.send("""{"type":"subscribe","threadId":"$threadId"}""")
        val detail = api.getThreadDetail(creds, threadId)
        _state.update { it.copy(activeThreadDetail = detail) }
        detail
    }

    fun leaveThread(threadId: String) {
        if (subscribedThreadId == threadId) {
            webSocket?.send("""{"type":"unsubscribe","threadId":"$threadId"}""")
            subscribedThreadId = null
        }
        if (NotificationHelper.visibleThreadId == threadId) {
            NotificationHelper.visibleThreadId = null
        }
        _state.update {
            if (it.activeThreadDetail?.thread?.id == threadId) it.copy(activeThreadDetail = null) else it
        }
    }

    fun currentCreds(): ConnectionCredentials? = activeCredentials
}
