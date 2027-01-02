package dev.keycode.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(
    val code: Int,
    override val message: String,
) : IOException(message)

/** 打开会话时先要的最近消息条数（服务端默认一页的上限是 200）。 */
const val DEFAULT_DETAIL_MESSAGE_LIMIT = 60

/** 上滚翻历史时每次补的条数。 */
const val OLDER_MESSAGES_PAGE_SIZE = 40

object KeyCodeJson {
    val instance =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            isLenient = true
        }
}

private val SWARM_CONV_ID_RE = Regex("""^(?:[0-9a-fA-F-]{8,}|v[12]/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+){1,2})$""")

/**
 * Resolves the conversation UUID/qualified ID to use when falling back to legacy
 * `GET /api/threads/:id/subagent/:childId` on daemons that don't expose
 * `/hub/swarm/members/:memberKey/transcript`. Never sends a bare roster name like `"verifier"`.
 */
internal fun resolveSwarmTranscriptFallbackId(
    memberKey: String,
    fallbackConversationId: String?,
): String? {
    val explicit = fallbackConversationId?.trim()?.takeIf { it.isNotEmpty() }
    if (explicit != null) return explicit
    val key = memberKey.trim()
    return if (SWARM_CONV_ID_RE.matches(key)) key else null
}

class KeyCodeApi {
    /**
     * 内置 Tailscale 的 SOCKS 端口。非空时所有请求（含 WebSocket）走代理，
     * 从 tailnet 内部发起；用 ProxySelector 而不是重建 client，是因为
     * WebSocket / SSE 都复用了同一个 [httpClient] 实例。
     */
    @Volatile
    private var socksPort: Int? = null

    private val proxySelector =
        object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                val port = socksPort ?: return listOf(Proxy.NO_PROXY)
                // 只把 Tailscale 目标地址导流到内置 SOCKS5，局域网与 127.0.0.1（adb reverse）保持直连。
                if (!EndpointProber.isTailnetHost(uri.host)) return listOf(Proxy.NO_PROXY)
                return listOf(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
            }

            override fun connectFailed(
                uri: URI?,
                sa: SocketAddress?,
                ioe: IOException?,
            ) = Unit
        }

    fun setSocksPort(port: Int?) {
        socksPort = port
    }

    fun currentSocksPort(): Int? = socksPort

    /** 清理休眠/切网后可能已半开失效的空闲 TCP 连接，避免回前台后首包卡死在死 socket 上。 */
    fun evictIdleConnections() {
        runCatching { httpClient.connectionPool.evictAll() }
    }

    val httpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .proxySelector(proxySelector)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    /**
     * 用于会话加载、bootstrap、健康探测等读路径的短超时客户端（与 httpClient 共享连接池与线程池），
     * 防止后台休眠后的死连接把界面卡住 60 秒。
     */
    private val fastReadClient: OkHttpClient by lazy {
        httpClient
            .newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** 用于宿主机 Agent CLI 升级/安装等可能耗时 1~3 分钟的长操作。 */
    private val longOperationClient: OkHttpClient by lazy {
        httpClient
            .newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(260, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun probeHealth(baseUrl: String): HealthResponse =
        request(baseUrl, null, "GET", "/health", fastRead = true)

    suspend fun exchangePair(
        baseUrl: String,
        code: String,
        deviceLabel: String,
    ): PairExchangeResponse {
        val body =
            buildJsonObject {
                put("code", JsonPrimitive(code))
                put("deviceLabel", JsonPrimitive(deviceLabel))
            }
        return request(baseUrl, null, "POST", "/api/pair/exchange", body.toString())
    }

    suspend fun bootstrap(
        creds: ConnectionCredentials,
        archived: Boolean = false,
    ): BootstrapResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/bootstrap${if (archived) "?archived=1" else ""}",
            fastRead = true,
        )

    suspend fun refreshCatalog(creds: ConnectionCredentials): CatalogResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/catalog/refresh", "{}")

    suspend fun browseHostFolders(
        creds: ConnectionCredentials,
        path: String?,
    ): BrowseFoldersResponse {
        val q = if (path.isNullOrBlank()) "" else "?path=${enc(path)}"
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/fs/browse$q")
    }

    suspend fun createProject(
        creds: ConnectionCredentials,
        rootPath: String,
        name: String? = null,
    ): ProjectRecord {
        val body =
            buildJsonObject {
                put("rootPath", JsonPrimitive(rootPath))
                if (!name.isNullOrBlank()) put("name", JsonPrimitive(name))
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/projects", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ProjectRecord.serializer(), obj["project"]!!)
    }

    suspend fun cloneProject(
        creds: ConnectionCredentials,
        repoUrl: String,
        parentDir: String? = null,
        folderName: String? = null,
        branch: String? = null,
        shallow: Boolean = false,
        name: String? = null,
    ): CloneProjectResponse {
        val body = buildJsonObject {
            put("repoUrl", JsonPrimitive(repoUrl.trim()))
            if (!parentDir.isNullOrBlank()) put("parentDir", JsonPrimitive(parentDir.trim()))
            if (!folderName.isNullOrBlank()) put("folderName", JsonPrimitive(folderName.trim()))
            if (!branch.isNullOrBlank()) put("branch", JsonPrimitive(branch.trim()))
            put("shallow", JsonPrimitive(shallow))
            if (!name.isNullOrBlank()) put("name", JsonPrimitive(name.trim()))
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/projects/clone", body.toString())
    }

    suspend fun updateProject(
        creds: ConnectionCredentials,
        projectId: String,
        name: String,
    ): ProjectRecord {
        val body = buildJsonObject {
            put("name", JsonPrimitive(name.trim()))
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "PATCH", "/api/projects/${enc(projectId)}", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ProjectRecord.serializer(), obj["project"]!!)
    }

    suspend fun deleteProject(
        creds: ConnectionCredentials,
        projectId: String,
    ) {
        requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/projects/$projectId")
    }

    suspend fun getHostStatus(creds: ConnectionCredentials): HostStatusResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/host/status")

    suspend fun getUsage(
        creds: ConnectionCredentials,
        days: Int = 30,
        scope: String = "all",
        forceSync: Boolean = false,
    ): UsageResponse {
        val syncParam = if (forceSync) "&sync=1" else ""
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/usage?days=$days&scope=$scope$syncParam")
    }

    suspend fun getProjectWorktreeOptions(
        creds: ConnectionCredentials,
        projectId: String,
    ): ProjectWorktreeOptionsResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/projects/$projectId/git/worktree-options")

    suspend fun createThread(
        creds: ConnectionCredentials,
        projectId: String? = null,
        title: String? = null,
        cwd: String? = null,
        createWorktree: Boolean = false,
        createWorktreeBranch: String? = null,
        baseRef: String? = null,
        worktreeOptions: WorktreeCreateOptions? = null,
        attachWorktreePath: String? = null,
        provider: String? = null,
        modelId: String? = null,
        thinkingLevel: String? = null,
        engine: String = "pi",
        channelId: String? = null,
        agyAccount: String? = null,
    ): ThreadSummary =
        createThreadWithMeta(
            creds = creds,
            projectId = projectId,
            title = title,
            cwd = cwd,
            createWorktree = createWorktree,
            createWorktreeBranch = createWorktreeBranch,
            baseRef = baseRef,
            worktreeOptions = worktreeOptions,
            attachWorktreePath = attachWorktreePath,
            provider = provider,
            modelId = modelId,
            thinkingLevel = thinkingLevel,
            engine = engine,
            channelId = channelId,
            agyAccount = agyAccount,
        ).thread

    suspend fun createThreadWithMeta(
        creds: ConnectionCredentials,
        projectId: String? = null,
        title: String? = null,
        cwd: String? = null,
        createWorktree: Boolean = false,
        createWorktreeBranch: String? = null,
        baseRef: String? = null,
        worktreeOptions: WorktreeCreateOptions? = null,
        attachWorktreePath: String? = null,
        provider: String? = null,
        modelId: String? = null,
        thinkingLevel: String? = null,
        engine: String = "pi",
        channelId: String? = null,
        agyAccount: String? = null,
    ): WorktreeThreadResult {
        val body =
            buildJsonObject {
                if (!projectId.isNullOrBlank()) put("projectId", JsonPrimitive(projectId))
                if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
                if (!cwd.isNullOrBlank()) put("cwd", JsonPrimitive(cwd))
                if (createWorktree) put("createWorktree", JsonPrimitive(true))
                if (!createWorktreeBranch.isNullOrBlank()) {
                    put("createWorktreeBranch", JsonPrimitive(createWorktreeBranch))
                }
                val effectiveBase = baseRef?.trim()?.takeIf { it.isNotEmpty() } ?: worktreeOptions?.baseRef
                if (!effectiveBase.isNullOrBlank()) put("baseRef", JsonPrimitive(effectiveBase))
                if (worktreeOptions != null) {
                    worktreeOptions.startFromOrigin?.let { put("startFromOrigin", JsonPrimitive(it)) }
                    put("submodulePolicy", JsonPrimitive(worktreeOptions.submodulePolicy))
                    put("branchNamingStrategy", JsonPrimitive(worktreeOptions.branchNamingStrategy))
                    put("branchPrefix", JsonPrimitive(worktreeOptions.branchPrefix))
                    put("runSetupScript", JsonPrimitive(worktreeOptions.runSetupScript))
                }
                if (!attachWorktreePath.isNullOrBlank()) {
                    put("attachWorktreePath", JsonPrimitive(attachWorktreePath.trim()))
                }
                if (!provider.isNullOrBlank()) put("provider", JsonPrimitive(provider))
                if (!modelId.isNullOrBlank()) put("modelId", JsonPrimitive(modelId))
                if (!thinkingLevel.isNullOrBlank()) put("thinkingLevel", JsonPrimitive(thinkingLevel))
                if (!channelId.isNullOrBlank()) {
                    put("channelId", JsonPrimitive(channelId))
                } else if (engine != "pi") {
                    put("engine", JsonPrimitive(engine))
                }
                if (!agyAccount.isNullOrBlank()) put("agyAccount", JsonPrimitive(agyAccount))
            }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads",
            body.toString(),
            longOp = createWorktree || !createWorktreeBranch.isNullOrBlank(),
        )
    }

    suspend fun getThreadDetail(
        creds: ConnectionCredentials,
        threadId: String,
        messageLimit: Int = DEFAULT_DETAIL_MESSAGE_LIMIT,
    ): ThreadDetail =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId?limit=$messageLimit",
            fastRead = true,
        )

    /** 按 (before, beforeId) 游标向前翻页，拿到当前已加载历史之前的一页。 */
    suspend fun getOlderMessages(
        creds: ConnectionCredentials,
        threadId: String,
        beforeCreatedAt: String,
        beforeId: String,
        limit: Int = OLDER_MESSAGES_PAGE_SIZE,
    ): ThreadMessagesPage =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/messages?before=${enc(beforeCreatedAt)}&beforeId=${enc(beforeId)}&limit=$limit",
        )

    suspend fun patchThread(
        creds: ConnectionCredentials,
        threadId: String,
        title: String? = null,
        pinned: Boolean? = null,
        archived: Boolean? = null,
        snoozedUntil: String? = null,
        clearSnooze: Boolean = false,
    ): ThreadSummary {
        val body =
            buildJsonObject {
                if (title != null) put("title", JsonPrimitive(title))
                if (pinned != null) put("pinned", JsonPrimitive(pinned))
                if (archived != null) put("archived", JsonPrimitive(archived))
                when {
                    clearSnooze -> put("snoozedUntil", kotlinx.serialization.json.JsonNull)
                    snoozedUntil != null -> put("snoozedUntil", JsonPrimitive(snoozedUntil))
                }
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "PATCH", "/api/threads/$threadId", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
    }

    suspend fun armThreadAutoResume(
        creds: ConnectionCredentials,
        threadId: String,
        resumeAt: String? = null,
        delayMinutes: Int? = null,
        prompt: String? = null,
    ): ThreadSummary {
        val body =
            buildJsonObject {
                if (!resumeAt.isNullOrBlank()) put("resumeAt", JsonPrimitive(resumeAt))
                if (delayMinutes != null && delayMinutes > 0) put("delayMinutes", JsonPrimitive(delayMinutes))
                if (!prompt.isNullOrBlank()) put("prompt", JsonPrimitive(prompt))
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/auto-resume", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
    }

    suspend fun cancelThreadAutoResume(
        creds: ConnectionCredentials,
        threadId: String,
        dismiss: Boolean = false,
    ): ThreadSummary {
        val path = if (dismiss) "/api/threads/$threadId/auto-resume?dismiss=1" else "/api/threads/$threadId/auto-resume"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "DELETE", path)
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
    }

    suspend fun deleteThread(
        creds: ConnectionCredentials,
        threadId: String,
        removeWorktree: Boolean = false,
        force: Boolean = false,
        deleteBranch: Boolean = false,
    ): DeleteThreadResponse {
        val query =
            if (removeWorktree) {
                "?removeWorktree=1&force=${if (force) "1" else "0"}&deleteBranch=${if (deleteBranch) "1" else "0"}"
            } else {
                ""
            }
        return request(creds.baseUrl, creds.accessToken, "DELETE", "/api/threads/$threadId$query")
    }

    suspend fun sendMessage(
        creds: ConnectionCredentials,
        threadId: String,
        text: String,
        mode: String = "auto",
        attachmentIds: List<String> = emptyList(),
    ) {
        val body =
            buildJsonObject {
                put("text", JsonPrimitive(text))
                put("mode", JsonPrimitive(mode))
                if (attachmentIds.isNotEmpty()) {
                    put("attachmentIds", buildJsonArray { attachmentIds.forEach { add(JsonPrimitive(it)) } })
                }
            }
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/messages", body.toString())
    }

    suspend fun abortThread(
        creds: ConnectionCredentials,
        threadId: String,
    ) {
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/abort", "{}")
    }

    suspend fun compactThread(
        creds: ConnectionCredentials,
        threadId: String,
    ): String? {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/compact", "{}")
        return runCatching {
            KeyCodeJson.instance
                .parseToJsonElement(raw)
                .jsonObject["message"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun previewThreadRevert(
        creds: ConnectionCredentials,
        threadId: String,
        messageId: String,
        conversationOnly: Boolean,
    ): RevertPreviewResponse {
        val tid = java.net.URLEncoder.encode(threadId, "UTF-8")
        val body = buildJsonObject {
            put("messageId", JsonPrimitive(messageId))
            put("conversationOnly", JsonPrimitive(conversationOnly))
        }.toString()
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$tid/revert-preview", body, false, true)
        return KeyCodeJson.instance.decodeFromString(RevertPreviewResponse.serializer(), raw)
    }

    suspend fun revertThreadToStep(
        creds: ConnectionCredentials,
        threadId: String,
        messageId: String,
        conversationOnly: Boolean,
    ): RevertResultResponse {
        val tid = java.net.URLEncoder.encode(threadId, "UTF-8")
        val body = buildJsonObject {
            put("messageId", JsonPrimitive(messageId))
            put("conversationOnly", JsonPrimitive(conversationOnly))
        }.toString()
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$tid/revert", body, false, true)
        return KeyCodeJson.instance.decodeFromString(RevertResultResponse.serializer(), raw)
    }

    suspend fun clearThreadContext(
        creds: ConnectionCredentials,
        threadId: String,
    ) {
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/clear", "{}")
    }

    // ── 单实例 Antigravity 托管运行时与 ACP 原生认证 ──

    suspend fun getAntigravityRuntime(creds: ConnectionCredentials): AntigravityRuntimeResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/runtime")
        return KeyCodeJson.instance.decodeFromString(AntigravityRuntimeResponse.serializer(), raw)
    }

    suspend fun checkAntigravityRuntimeUpdate(creds: ConnectionCredentials): AntigravityRuntimeResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/runtime/check-update", "{}")
        return KeyCodeJson.instance.decodeFromString(AntigravityRuntimeResponse.serializer(), raw)
    }

    suspend fun installAntigravityRuntime(
        creds: ConnectionCredentials,
        forceUpdate: Boolean = false,
    ): AntigravityRuntimeResponse {
        val body = if (forceUpdate) """{"forceUpdate":true}""" else "{}"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/runtime/install", body)
        return KeyCodeJson.instance.decodeFromString(AntigravityRuntimeResponse.serializer(), raw)
    }

    suspend fun cancelAntigravityRuntimeInstall(creds: ConnectionCredentials): AntigravityCancelInstallResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/runtime/install/cancel", "{}")
        return KeyCodeJson.instance.decodeFromString(AntigravityCancelInstallResponse.serializer(), raw)
    }

    suspend fun uninstallAntigravityRuntime(creds: ConnectionCredentials): AntigravityRuntimeResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/antigravity/runtime")
        return KeyCodeJson.instance.decodeFromString(AntigravityRuntimeResponse.serializer(), raw)
    }

    suspend fun updateAntigravityRuntimeConfig(
        creds: ConnectionCredentials,
        binaryPath: String? = null,
        authMethod: String? = null,
        apiKey: String? = null,
        clearApiKey: Boolean = false,
        gcpProject: String? = null,
        gcpLocation: String? = null,
    ): AntigravityRuntimeResponse {
        val body =
            buildJsonObject {
                if (binaryPath != null) put("binaryPath", JsonPrimitive(binaryPath))
                if (authMethod != null) put("authMethod", JsonPrimitive(authMethod))
                if (clearApiKey) {
                    put("apiKey", JsonPrimitive(""))
                } else if (apiKey != null) {
                    put("apiKey", JsonPrimitive(apiKey))
                }
                if (gcpProject != null) put("gcpProject", JsonPrimitive(gcpProject))
                if (gcpLocation != null) put("gcpLocation", JsonPrimitive(gcpLocation))
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "PUT", "/api/antigravity/runtime/config", body.toString())
        return KeyCodeJson.instance.decodeFromString(AntigravityRuntimeResponse.serializer(), raw)
    }

    suspend fun getAntigravityAuthStatus(creds: ConnectionCredentials): AntigravityAuthResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/auth")
        return KeyCodeJson.instance.decodeFromString(AntigravityAuthResponse.serializer(), raw)
    }

    suspend fun startAntigravityAuth(
        creds: ConnectionCredentials,
        forceRelogin: Boolean = false,
    ): AntigravityAuthResponse {
        val body = if (forceRelogin) """{"forceRelogin":true}""" else "{}"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/auth/start", body)
        return KeyCodeJson.instance.decodeFromString(AntigravityAuthResponse.serializer(), raw)
    }

    suspend fun submitAntigravityAuthCallback(
        creds: ConnectionCredentials,
        flowId: String?,
        callbackUrl: String,
    ): AntigravityAuthResponse {
        val body =
            buildJsonObject {
                if (!flowId.isNullOrBlank()) put("flowId", JsonPrimitive(flowId))
                put("callbackUrl", JsonPrimitive(callbackUrl))
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/auth/callback", body.toString())
        return KeyCodeJson.instance.decodeFromString(AntigravityAuthResponse.serializer(), raw)
    }

    suspend fun cancelAntigravityAuth(creds: ConnectionCredentials): AntigravityAuthResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/auth/cancel", "{}")
        return KeyCodeJson.instance.decodeFromString(AntigravityAuthResponse.serializer(), raw)
    }

    suspend fun logoutAntigravityAuth(creds: ConnectionCredentials): AntigravityAuthResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/antigravity/auth/logout", "{}")
        return KeyCodeJson.instance.decodeFromString(AntigravityAuthResponse.serializer(), raw)
    }

    suspend fun fetchAgyQuota(
        creds: ConnectionCredentials,
        accountId: String? = null,
        force: Boolean = false,
        cachedOnly: Boolean = false,
    ): AgyQuotaResponse {
        val params =
            buildList {
                if (!accountId.isNullOrBlank()) {
                    add("accountId=${URLEncoder.encode(accountId, "UTF-8")}")
                }
                if (force) add("force=1")
                if (cachedOnly) add("cached=1")
            }
        val query = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/quota$query")
        return KeyCodeJson.instance.decodeFromString(AgyQuotaResponse.serializer(), raw)
    }

    suspend fun refreshAgyQuota(
        creds: ConnectionCredentials,
        accountId: String? = null,
    ): AgyQuotaResponse {
        val body =
            buildJsonObject {
                if (!accountId.isNullOrBlank()) put("accountId", JsonPrimitive(accountId))
            }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "POST",
                "/api/antigravity/quota/refresh",
                body.toString(),
            )
        return KeyCodeJson.instance.decodeFromString(AgyQuotaResponse.serializer(), raw)
    }

    suspend fun updateAgyQuotaSettings(
        creds: ConnectionCredentials,
        refreshIntervalMinutes: Int,
    ): AgyAccountsResponse {
        val body =
            buildJsonObject {
                put("refreshIntervalMinutes", JsonPrimitive(refreshIntervalMinutes))
            }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "PUT",
                "/api/antigravity/quota/settings",
                body.toString(),
            )
        return KeyCodeJson.instance.decodeFromString(AgyAccountsResponse.serializer(), raw)
    }

    suspend fun fetchAgyModels(
        creds: ConnectionCredentials,
        force: Boolean = false,
    ): List<AgyModelInfo> {
        val path = if (force) "/api/antigravity/models?force=1" else "/api/antigravity/models"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance
            .decodeFromString(AgyModelsResponse.serializer(), raw)
            .models
    }

    suspend fun fetchAgyModes(
        creds: ConnectionCredentials,
        threadId: String? = null,
    ): AgyModesResponse {
        val path =
            if (!threadId.isNullOrBlank()) {
                "/api/antigravity/modes?threadId=${URLEncoder.encode(threadId, "UTF-8")}"
            } else {
                "/api/antigravity/modes"
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance.decodeFromString(AgyModesResponse.serializer(), raw)
    }

    /** 列出当前 agy 会话下全部子代理（含嵌套子孙、swarm/workflow 与实时运行态）。 */
    suspend fun fetchAgySubagents(
        creds: ConnectionCredentials,
        threadId: String,
    ): AgySubagentListResponse {
        val path = "/api/threads/${URLEncoder.encode(threadId, "UTF-8")}/subagents"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance.decodeFromString(AgySubagentListResponse.serializer(), raw)
    }

    /** 查询宿主机当前托管的所有代理与子代理进程树（存活数与 RSS 内存）。 */
    suspend fun fetchProcessReport(
        creds: ConnectionCredentials,
    ): ProcessReportResponse {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/processes")
        return KeyCodeJson.instance.decodeFromString(ProcessReportResponse.serializer(), raw)
    }

    /** 一键回收宿主机空闲代理/子代理进程树，或指定 threadId 回收单线程进程。 */
    suspend fun recycleProcesses(
        creds: ConnectionCredentials,
        threadId: String? = null,
    ): ProcessRecycleResponse {
        val body = if (!threadId.isNullOrBlank()) {
            buildJsonObject { put("threadId", JsonPrimitive(threadId)) }.toString()
        } else {
            "{}"
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/processes/recycle", body)
        return KeyCodeJson.instance.decodeFromString(ProcessRecycleResponse.serializer(), raw)
    }

    /** 读取子代理的完整原生对话；404 表示 agy 还没写出记录，full=true 时优先读 transcript_full.jsonl。 */
    suspend fun fetchAgySubagentTranscript(
        creds: ConnectionCredentials,
        threadId: String,
        childId: String,
        full: Boolean = false,
    ): AgySubagentTranscript {
        val basePath =
            "/api/threads/${URLEncoder.encode(threadId, "UTF-8")}" +
                "/subagent/${URLEncoder.encode(childId, "UTF-8")}"
        val path = if (full) "$basePath?full=1" else basePath
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance.decodeFromString(AgySubagentTranscript.serializer(), raw)
    }
    /** 直接向 Hub 子代理会话发送追问消息（对应 Web 子代理标签页底部输入框）。 */
    suspend fun sendAgySubagentMessage(
        creds: ConnectionCredentials,
        threadId: String,
        childId: String,
        text: String,
    ) {
        val path =
            "/api/threads/${URLEncoder.encode(threadId, "UTF-8")}" +
                "/subagent/${URLEncoder.encode(childId, "UTF-8")}/message"
        val body = buildJsonObject { put("text", JsonPrimitive(text)) }.toString()
        requestRaw(creds.baseUrl, creds.accessToken, "POST", path, body)
    }

    /** 读取 Hub 单步代码变更的统一 diff（对应 Web 行内 `+N -M` 点击预览）。 */
    suspend fun getHubCodeActionDiff(
        creds: ConnectionCredentials,
        threadId: String,
        stepIndex: Int,
    ): dev.keycode.app.ui.components.HubCodeActionDiffResponse {
        val path = "/api/threads/${URLEncoder.encode(threadId, "UTF-8")}/hub/code-action-diff?stepIndex=$stepIndex"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance.decodeFromString(
            dev.keycode.app.ui.components.HubCodeActionDiffResponse.serializer(),
            raw,
        )
    }

    /** 读取 Hub 轮次文件变更汇总与 diff 内容（对应 Web `changed-files-card` 与审查面板）。 */
    suspend fun getHubTurnDiff(
        creds: ConnectionCredentials,
        threadId: String,
        stepIndex: Int,
        statsOnly: Boolean = false,
    ): dev.keycode.app.ui.components.HubTurnDiffResponse {
        val flag = if (statsOnly) "&statsOnly=1" else ""
        val path = "/api/threads/${URLEncoder.encode(threadId, "UTF-8")}/hub/turn-diff?stepIndex=$stepIndex$flag"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance.decodeFromString(
            dev.keycode.app.ui.components.HubTurnDiffResponse.serializer(),
            raw,
        )
    }

    /** 读取子代理在父/子 brain 目录内生成的图片字节（用于内嵌缩略图与点击放大预览）。 */
    suspend fun downloadAgySubagentAssetBytes(
        creds: ConnectionCredentials,
        threadId: String,
        childId: String,
        assetPath: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        val url =
            "${creds.baseUrl.trimEnd('/')}/api/threads/${enc(threadId)}" +
                "/subagent/${enc(childId)}/asset?path=${enc(assetPath)}"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${creds.accessToken}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("读取子代理图片失败 (${resp.code})")
            }
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun updateAgyMode(
        creds: ConnectionCredentials,
        threadId: String,
        modeId: String,
    ): String {
        val body = buildJsonObject { put("modeId", JsonPrimitive(modeId)) }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "POST",
                "/api/threads/$threadId/mode",
                body.toString(),
            )
        return KeyCodeJson.instance
            .parseToJsonElement(raw)
            .jsonObject["modeId"]
            ?.jsonPrimitive
            ?.content ?: modeId
    }

    suspend fun switchThreadChannel(
        creds: ConnectionCredentials,
        threadId: String,
        channelId: String? = null,
        engine: String? = null,
        agyAccount: String? = null,
        carryHistory: Boolean = true,
    ): ThreadSummary {
        val body =
            buildJsonObject {
                if (!channelId.isNullOrBlank()) put("channelId", JsonPrimitive(channelId))
                if (!engine.isNullOrBlank()) put("engine", JsonPrimitive(engine))
                if (agyAccount != null) put("agyAccount", JsonPrimitive(agyAccount))
                put("carryHistory", JsonPrimitive(carryHistory))
            }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "POST",
                "/api/threads/$threadId/channel",
                body.toString(),
            )
        return KeyCodeJson.instance
            .decodeFromString(ThreadSwitchResponse.serializer(), raw)
            .thread
    }

    suspend fun updateAgyPermission(
        creds: ConnectionCredentials,
        threadId: String,
        policy: String,
    ): String {
        val body = buildJsonObject { put("policy", JsonPrimitive(policy)) }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "POST",
                "/api/threads/$threadId/permission",
                body.toString(),
            )
        return KeyCodeJson.instance
            .parseToJsonElement(raw)
            .jsonObject["policy"]
            ?.jsonPrimitive
            ?.content ?: policy
    }

    data class ModelThinkingUpdateResult(
        val availableThinkingLevels: List<String>,
        val thread: ThreadSummary? = null,
    )

    suspend fun updateModelAndThinking(
        creds: ConnectionCredentials,
        threadId: String,
        provider: String? = null,
        modelId: String? = null,
        thinkingLevel: String? = null,
    ): ModelThinkingUpdateResult {
        val body =
            buildJsonObject {
                if (provider != null && modelId != null) {
                    put("provider", JsonPrimitive(provider))
                    put("modelId", JsonPrimitive(modelId))
                }
                if (thinkingLevel != null) {
                    put("thinkingLevel", JsonPrimitive(thinkingLevel))
                }
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/model", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        val levels = (obj["availableThinkingLevels"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            .orEmpty()
        val updatedThread = obj["thread"]
            ?.takeUnless { it is JsonNull }
            ?.let { runCatching { KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), it) }.getOrNull() }
        return ModelThinkingUpdateResult(
            availableThinkingLevels = levels,
            thread = updatedThread,
        )
    }

    suspend fun respondUiRequest(
        creds: ConnectionCredentials,
        threadId: String,
        requestId: String,
        value: String? = null,
        confirmed: Boolean? = null,
        cancelled: Boolean = false,
    ) {
        val body =
            buildJsonObject {
                put("requestId", JsonPrimitive(requestId))
                if (cancelled) put("cancelled", JsonPrimitive(true))
                if (confirmed != null) put("confirmed", JsonPrimitive(confirmed))
                if (value != null) put("value", JsonPrimitive(value))
            }
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/ui-response", body.toString())
    }

    suspend fun runBash(
        creds: ConnectionCredentials,
        threadId: String,
        command: String,
    ): BashResponse {
        val body = buildJsonObject { put("command", JsonPrimitive(command)) }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/bash", body.toString())
    }

    suspend fun fetchPreviewPorts(creds: ConnectionCredentials): List<DiscoveredLocalServer> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/preview/ports")
        return KeyCodeJson.instance.decodeFromString(PreviewPortsResponse.serializer(), raw).servers
    }

    /**
     * Mint a short-lived, preview-scoped token (`pv_...`) so WebView URLs / cookies never hold
     * the main device access token (`kc_...`). Falls back to `null` on older daemons.
     */
    suspend fun mintPreviewSessionToken(creds: ConnectionCredentials): String? {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/preview/session", "{}")
        return runCatching {
            KeyCodeJson.instance.parseToJsonElement(raw)
                .jsonObject["previewToken"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.startsWith("pv_") }
        }.getOrNull()
    }

    suspend fun parseWebPage(
        creds: ConnectionCredentials,
        url: String,
        html: String? = null,
        maxChars: Int = 24_000,
    ): ParsedWebPage {
        val body = buildJsonObject {
            put("url", JsonPrimitive(url))
            put("maxChars", JsonPrimitive(maxChars))
            if (!html.isNullOrBlank()) {
                put("html", JsonPrimitive(html))
            }
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/web/parse", body.toString())
        return KeyCodeJson.instance.decodeFromString(ParsedWebPage.serializer(), raw)
    }

    suspend fun getGitStatus(
        creds: ConnectionCredentials,
        threadId: String,
    ): GitStatusResponse = request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/status")

    suspend fun getGitDiff(
        creds: ConnectionCredentials,
        threadId: String,
    ): GitDiffResponse = request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/diff")

    suspend fun getGitCommitLog(
        creds: ConnectionCredentials,
        threadId: String,
        limit: Int = 40,
    ): GitCommitLogResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/log?limit=$limit")

    suspend fun getGitCommitDiff(
        creds: ConnectionCredentials,
        threadId: String,
        sha: String,
    ): GitCommitDiffResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/commits/${enc(sha)}/diff")

    suspend fun createWorktree(
        creds: ConnectionCredentials,
        threadId: String,
        branchName: String,
        baseRef: String? = null,
    ): ThreadSummary =
        createOrAttachWorktree(
            creds = creds,
            threadId = threadId,
            branchName = branchName,
            worktreeOptions = WorktreeCreateOptions(baseRef = baseRef),
        ).thread

    suspend fun createOrAttachWorktree(
        creds: ConnectionCredentials,
        threadId: String,
        branchName: String? = null,
        worktreeOptions: WorktreeCreateOptions? = null,
        attachWorktreePath: String? = null,
    ): WorktreeThreadResult {
        val body =
            buildJsonObject {
                if (!attachWorktreePath.isNullOrBlank()) {
                    put("attachWorktreePath", JsonPrimitive(attachWorktreePath.trim()))
                } else {
                    if (!branchName.isNullOrBlank()) put("branchName", JsonPrimitive(branchName.trim()))
                    if (worktreeOptions != null) {
                        if (!worktreeOptions.baseRef.isNullOrBlank()) {
                            put("baseRef", JsonPrimitive(worktreeOptions.baseRef.trim()))
                        }
                        worktreeOptions.startFromOrigin?.let { put("startFromOrigin", JsonPrimitive(it)) }
                        put("submodulePolicy", JsonPrimitive(worktreeOptions.submodulePolicy))
                        put("branchNamingStrategy", JsonPrimitive(worktreeOptions.branchNamingStrategy))
                        put("branchPrefix", JsonPrimitive(worktreeOptions.branchPrefix))
                        put("runSetupScript", JsonPrimitive(worktreeOptions.runSetupScript))
                        if (worktreeOptions.carryUncommittedChanges) {
                            put("carryUncommittedChanges", JsonPrimitive(true))
                        }
                    }
                }
            }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/worktree",
            body.toString(),
            longOp = attachWorktreePath.isNullOrBlank(),
        )
    }

    suspend fun commitGitChanges(
        creds: ConnectionCredentials,
        threadId: String,
        message: String,
        files: List<String> = emptyList(),
        stagedOnly: Boolean = false,
        amend: Boolean = false,
    ): GitCommitResponse {
        val body =
            buildJsonObject {
                put("message", JsonPrimitive(message))
                if (stagedOnly) put("stagedOnly", JsonPrimitive(true))
                if (amend) put("amend", JsonPrimitive(true))
                if (files.isNotEmpty()) {
                    put("files", buildJsonArray { files.forEach { add(JsonPrimitive(it)) } })
                }
            }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/commit", body.toString())
    }

    suspend fun gitUndoLastCommit(
        creds: ConnectionCredentials,
        threadId: String,
    ): GitUndoCommitResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/undo-last-commit", "{}")

    suspend fun gitRevertCommit(
        creds: ConnectionCredentials,
        threadId: String,
        sha: String,
    ): GitCommitResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/commits/${enc(sha)}/revert", "{}")

    suspend fun gitCherryPickCommit(
        creds: ConnectionCredentials,
        threadId: String,
        sha: String,
    ): GitCommitResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/commits/${enc(sha)}/cherry-pick", "{}")

    suspend fun gitStageFile(
        creds: ConnectionCredentials,
        threadId: String,
        filePath: String,
        unstage: Boolean = false,
    ): GitStageResponse {
        val body = buildJsonObject {
            put("path", JsonPrimitive(filePath))
            put("unstage", JsonPrimitive(unstage))
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/stage", body.toString())
    }

    suspend fun gitStageHunk(
        creds: ConnectionCredentials,
        threadId: String,
        patch: String,
        unstage: Boolean = false,
    ): GitStageResponse {
        val body = buildJsonObject {
            put("patch", JsonPrimitive(patch))
            put("unstage", JsonPrimitive(unstage))
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/stage", body.toString())
    }

    suspend fun listFilesTree(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String = "",
    ): FileTreeResponse {
        val q = if (relPath.isEmpty()) "" else "?path=${enc(relPath)}"
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/tree$q")
    }

    suspend fun readFilePreview(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String,
    ): FilePreviewResponse = request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/content?path=${enc(relPath)}")

    suspend fun downloadWorkspaceFileBytes(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String,
        maxBytes: Long = 64L * 1024L * 1024L,
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "${creds.baseUrl.trimEnd('/')}/api/threads/$threadId/files/raw?path=${enc(relPath)}"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${creds.accessToken}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    val raw = resp.body?.string().orEmpty()
                    KeyCodeJson.instance.parseToJsonElement(raw).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                throw IOException(errMsg?.takeIf { it.isNotBlank() } ?: "下载文件失败 (${resp.code})")
            }
            val body = resp.body ?: throw IOException("下载响应体为空")
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) {
                throw IOException("文件体积超过 ${maxBytes / (1024 * 1024)} MB 下载上限")
            }
            val out = java.io.ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        throw IOException("文件体积超过 ${maxBytes / (1024 * 1024)} MB 下载上限")
                    }
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        }
    }

    suspend fun writeWorkspaceFile(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String,
        content: String,
        expectedSha256: String? = null,
    ): FileWriteResponse {
        val body = buildJsonObject {
            put("path", JsonPrimitive(relPath))
            put("content", JsonPrimitive(content))
            if (!expectedSha256.isNullOrBlank()) {
                put("expectedSha256", JsonPrimitive(expectedSha256))
            }
        }
        return request(creds.baseUrl, creds.accessToken, "PUT", "/api/threads/$threadId/files/content", body.toString())
    }

    suspend fun createWorkspaceEntry(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String,
        kind: String = "file",
        content: String = "",
    ): WorkspaceEntryActionResponse {
        val body = buildJsonObject {
            put("path", JsonPrimitive(relPath))
            put("kind", JsonPrimitive(kind))
            if (kind == "file" && content.isNotEmpty()) {
                put("content", JsonPrimitive(content))
            }
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/files/entry", body.toString())
    }

    suspend fun deleteWorkspaceEntry(
        creds: ConnectionCredentials,
        threadId: String,
        relPath: String,
    ): WorkspaceEntryActionResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/threads/$threadId/files/entry?path=${enc(relPath)}",
        )

    suspend fun renameWorkspaceEntry(
        creds: ConnectionCredentials,
        threadId: String,
        fromPath: String,
        toPath: String,
    ): WorkspaceRenameResponse {
        val body = buildJsonObject {
            put("fromPath", JsonPrimitive(fromPath))
            put("toPath", JsonPrimitive(toPath))
        }
        return request(creds.baseUrl, creds.accessToken, "PATCH", "/api/threads/$threadId/files/entry", body.toString())
    }

    suspend fun searchWorkspaceFiles(
        creds: ConnectionCredentials,
        threadId: String,
        query: String,
    ): List<String> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/search?q=${enc(query)}&limit=60")
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        val arr = obj["files"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    suspend fun searchWorkspaceContent(
        creds: ConnectionCredentials,
        threadId: String,
        query: String,
        caseSensitive: Boolean = false,
        regex: Boolean = false,
        limit: Int = 80,
    ): CodeSearchResponse {
        val qs = buildString {
            append("?q=").append(enc(query))
            if (caseSensitive) append("&caseSensitive=1")
            if (regex) append("&regex=1")
            append("&limit=").append(limit)
        }
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/grep$qs")
    }

    suspend fun uploadAttachment(
        creds: ConnectionCredentials,
        name: String,
        mimeType: String,
        dataBase64: String,
    ): AttachmentRef {
        val body =
            buildJsonObject {
                put("name", JsonPrimitive(name))
                put("mimeType", JsonPrimitive(mimeType))
                put("dataBase64", JsonPrimitive(dataBase64))
            }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/attachments", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(AttachmentRef.serializer(), obj["attachment"]!!)
    }

    private suspend inline fun <reified T> request(
        baseUrl: String,
        token: String?,
        method: String,
        path: String,
        jsonBody: String? = null,
        fastRead: Boolean = false,
        longOp: Boolean = false,
    ): T {
        val raw = requestRaw(baseUrl, token, method, path, jsonBody, fastRead = fastRead, longOp = longOp)
        return KeyCodeJson.instance.decodeFromString(raw)
    }

    private suspend fun executeCancellable(
        client: OkHttpClient,
        req: Request,
    ): String =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { resp ->
                            try {
                                val bodyStr = resp.body?.string().orEmpty()
                                if (!resp.isSuccessful) {
                                    val errMsg =
                                        runCatching {
                                            KeyCodeJson.instance
                                                .parseToJsonElement(bodyStr)
                                                .jsonObject["error"]
                                                ?.jsonPrimitive
                                                ?.contentOrNull
                                        }.getOrNull() ?: "请求失败 (${resp.code})"
                                    if (cont.isActive) cont.resumeWithException(ApiException(resp.code, errMsg))
                                    return
                                }
                                if (cont.isActive) cont.resume(bodyStr)
                            } catch (t: Throwable) {
                                if (cont.isActive) cont.resumeWithException(t)
                            }
                        }
                    }
                },
            )
        }

    private suspend fun requestRaw(
        baseUrl: String,
        token: String?,
        method: String,
        path: String,
        jsonBody: String? = null,
        fastRead: Boolean = false,
        longOp: Boolean = false,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val builder = Request.Builder().url("$cleanBase$path")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> if (jsonBody != null) builder.delete(jsonBody.toRequestBody(jsonMedia)) else builder.delete()
            "POST" -> builder.post((jsonBody ?: "{}").toRequestBody(jsonMedia))
            "PATCH" -> builder.patch((jsonBody ?: "{}").toRequestBody(jsonMedia))
            else -> builder.method(method, jsonBody?.toRequestBody(jsonMedia))
        }
        val req = builder.build()
        val client = when {
            longOp -> longOperationClient
            fastRead -> fastReadClient
            else -> httpClient
        }
        return try {
            executeCancellable(client, req)
        } catch (io: IOException) {
            // 幂等 GET 碰到后台休眠残留的半开死连接时：立即清空空闲连接池并换新连接重试一次。
            if (method == "GET" && io !is ApiException) {
                evictIdleConnections()
                executeCancellable(client, req)
            } else {
                throw io
            }
        }
    }

    // --- Agent Channels & Pi API Model Providers ---

    suspend fun fetchChannels(creds: ConnectionCredentials): List<AgentChannel> =
        request<ChannelsResponse>(creds.baseUrl, creds.accessToken, "GET", "/api/channels").channels

    suspend fun probeAllChannels(creds: ConnectionCredentials): List<AgentChannel> =
        request<ChannelsResponse>(creds.baseUrl, creds.accessToken, "POST", "/api/channels/probe-all", "{}").channels

    suspend fun probeChannel(
        creds: ConnectionCredentials,
        channelId: String,
    ): ChannelProbeResponse = request(creds.baseUrl, creds.accessToken, "POST", "/api/channels/$channelId/probe", "{}")

    suspend fun probeChannelDraft(
        creds: ConnectionCredentials,
        driver: String,
        config: ChannelConfig? = null,
    ): ChannelProbeResult {
        val body =
            buildJsonObject {
                put("driver", JsonPrimitive(driver))
                if (config != null) {
                    put("config", KeyCodeJson.instance.encodeToJsonElement(ChannelConfig.serializer(), config))
                }
            }
        return request<ChannelDraftProbeResponse>(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/channels/probe-draft",
            body.toString(),
        ).probe
    }

    suspend fun createChannel(
        creds: ConnectionCredentials,
        driver: String,
        name: String,
        description: String = "",
        enabled: Boolean = true,
        isDefault: Boolean = false,
        config: ChannelConfig = ChannelConfig(),
    ): ChannelActionResponse {
        val body =
            buildJsonObject {
                put("driver", JsonPrimitive(driver))
                put("name", JsonPrimitive(name))
                put("description", JsonPrimitive(description))
                put("enabled", JsonPrimitive(enabled))
                put("isDefault", JsonPrimitive(isDefault))
                put("config", KeyCodeJson.instance.encodeToJsonElement(ChannelConfig.serializer(), config))
            }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/channels", body.toString())
    }

    suspend fun updateChannel(
        creds: ConnectionCredentials,
        channelId: String,
        name: String? = null,
        description: String? = null,
        enabled: Boolean? = null,
        isDefault: Boolean? = null,
        config: ChannelConfig? = null,
    ): ChannelActionResponse {
        val body =
            buildJsonObject {
                if (name != null) put("name", JsonPrimitive(name))
                if (description != null) put("description", JsonPrimitive(description))
                if (enabled != null) put("enabled", JsonPrimitive(enabled))
                if (isDefault != null) put("isDefault", JsonPrimitive(isDefault))
                if (config != null) {
                    put("config", KeyCodeJson.instance.encodeToJsonElement(ChannelConfig.serializer(), config))
                }
            }
        return request(creds.baseUrl, creds.accessToken, "PATCH", "/api/channels/$channelId", body.toString())
    }

    suspend fun setDefaultChannel(
        creds: ConnectionCredentials,
        channelId: String,
    ): ChannelActionResponse = request(creds.baseUrl, creds.accessToken, "POST", "/api/channels/$channelId/default", "{}")

    suspend fun deleteChannel(
        creds: ConnectionCredentials,
        channelId: String,
    ): List<AgentChannel> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/channels/$channelId")
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(AgentChannel.serializer()),
            obj["channels"] ?: JsonArray(emptyList()),
        )
    }

    suspend fun fetchPiProviders(creds: ConnectionCredentials): PiProvidersResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/pi/providers")

    suspend fun testPiProvider(
        creds: ConnectionCredentials,
        id: String? = null,
        api: String? = null,
        baseUrl: String? = null,
        apiKey: String? = null,
        authHeader: Boolean? = null,
        headers: Map<String, String>? = null,
    ): PiModelProviderTestResult {
        val body =
            buildJsonObject {
                if (!id.isNullOrBlank()) put("id", JsonPrimitive(id))
                if (!api.isNullOrBlank()) put("api", JsonPrimitive(api))
                if (!baseUrl.isNullOrBlank()) put("baseUrl", JsonPrimitive(baseUrl))
                if (apiKey != null) put("apiKey", JsonPrimitive(apiKey))
                if (authHeader != null) put("authHeader", JsonPrimitive(authHeader))
                if (headers != null) {
                    put(
                        "headers",
                        buildJsonObject {
                            headers.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                        },
                    )
                }
            }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/pi/providers/test", body.toString())
    }

    suspend fun upsertPiProvider(
        creds: ConnectionCredentials,
        id: String,
        api: String,
        baseUrl: String,
        apiKey: String? = null,
        clearApiKey: Boolean = false,
        authHeader: Boolean? = null,
        headers: Map<String, String>? = null,
        models: List<PiModelEntry>? = null,
    ): PiProviderActionResponse {
        val body =
            buildJsonObject {
                put("id", JsonPrimitive(id))
                put("api", JsonPrimitive(api))
                put("baseUrl", JsonPrimitive(baseUrl))
                when {
                    clearApiKey -> put("apiKey", JsonNull)
                    !apiKey.isNullOrBlank() -> put("apiKey", JsonPrimitive(apiKey.trim()))
                }
                if (authHeader != null) put("authHeader", JsonPrimitive(authHeader))
                if (headers != null) {
                    put(
                        "headers",
                        buildJsonObject {
                            headers.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                        },
                    )
                }
                if (models != null) {
                    put(
                        "models",
                        buildJsonArray {
                            models.forEach { entry ->
                                add(KeyCodeJson.instance.encodeToJsonElement(PiModelEntry.serializer(), entry))
                            }
                        },
                    )
                }
            }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/pi/providers", body.toString())
    }

    suspend fun deletePiProvider(
        creds: ConnectionCredentials,
        id: String,
    ): List<PiModelProviderSummary> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/pi/providers/$id")
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(PiModelProviderSummary.serializer()),
            obj["providers"] ?: JsonArray(emptyList()),
        )
    }

    // --- Pi Plugins / Extensions Management ---

    suspend fun fetchPiPackages(
        creds: ConnectionCredentials,
        refresh: Boolean = false,
    ): PiPackagesOverview {
        val qs = if (refresh) "?refresh=1" else ""
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/pi/packages$qs")
    }

    suspend fun updateAllPiPackages(
        creds: ConnectionCredentials,
        force: Boolean = false,
    ): PiPackageActionResponse {
        val payload = buildJsonObject {
            put("force", JsonPrimitive(force))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/pi/packages/update-all",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun updatePiPackage(
        creds: ConnectionCredentials,
        source: String,
        force: Boolean = false,
    ): PiPackageActionResponse {
        val payload = buildJsonObject {
            put("source", JsonPrimitive(source))
            put("force", JsonPrimitive(force))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/pi/packages/update",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun installPiPackage(
        creds: ConnectionCredentials,
        source: String,
    ): PiPackageActionResponse {
        val payload = buildJsonObject {
            put("source", JsonPrimitive(source))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/pi/packages/install",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun removePiPackage(
        creds: ConnectionCredentials,
        source: String,
        force: Boolean = false,
    ): PiPackageActionResponse {
        val payload = buildJsonObject {
            put("source", JsonPrimitive(source))
            put("force", JsonPrimitive(force))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/pi/packages/remove",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun checkDaemonUpdate(creds: ConnectionCredentials): DaemonUpdateCheckResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/system/update/check")

    suspend fun applyDaemonUpdate(creds: ConnectionCredentials): DaemonUpdateApplyResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/system/update/apply", "{}", longOp = true)

    // --- Agent CLI Updates Management (agy / pi / claude / codex) ---

    suspend fun fetchAgentUpdates(
        creds: ConnectionCredentials,
        refresh: Boolean = false,
    ): AgentUpdatesOverview {
        val qs = if (refresh) "?refresh=1" else ""
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/agents/updates$qs")
    }

    suspend fun applyAgentUpdate(
        creds: ConnectionCredentials,
        driver: String,
        force: Boolean = false,
    ): AgentUpdateApplyResponse {
        val payload = buildJsonObject {
            put("force", JsonPrimitive(force))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/agents/updates/${enc(driver)}/apply",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun applyAllAgentUpdates(
        creds: ConnectionCredentials,
        drivers: List<String> = emptyList(),
        force: Boolean = false,
    ): AgentUpdateAllResponse {
        val payload = buildJsonObject {
            if (drivers.isNotEmpty()) {
                put("drivers", JsonArray(drivers.map { JsonPrimitive(it) }))
            }
            put("force", JsonPrimitive(force))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/agents/updates/apply-all",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun listArtifacts(
        creds: ConnectionCredentials,
        workspaceCwd: String? = null,
        threadId: String? = null,
        query: String? = null,
        limit: Int = 100,
    ): List<ArtifactSummary> {
        val params = mutableListOf("limit=$limit")
        if (!workspaceCwd.isNullOrBlank()) params += "cwd=${enc(workspaceCwd)}"
        if (!threadId.isNullOrBlank()) params += "threadId=${enc(threadId)}"
        if (!query.isNullOrBlank()) params += "q=${enc(query)}"
        val path = "/api/artifacts?${params.joinToString("&")}"
        return request<ArtifactListResponse>(creds.baseUrl, creds.accessToken, "GET", path).artifacts
    }

    suspend fun getArtifact(
        creds: ConnectionCredentials,
        id: String,
        version: Int? = null,
    ): ArtifactDetail {
        val suffix = if (version != null && version > 0) "?version=$version" else ""
        return request<ArtifactDetailResponse>(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/artifacts/${enc(id)}$suffix",
        ).artifact
    }

    suspend fun createArtifact(
        creds: ConnectionCredentials,
        title: String,
        kind: String = "html",
        content: String,
        note: String? = null,
        threadId: String? = null,
        workspaceCwd: String? = null,
    ): ArtifactDetail {
        val body =
            buildJsonObject {
                put("title", JsonPrimitive(title))
                put("kind", JsonPrimitive(kind))
                put("content", JsonPrimitive(content))
                if (!note.isNullOrBlank()) put("note", JsonPrimitive(note))
                if (!threadId.isNullOrBlank()) put("threadId", JsonPrimitive(threadId))
                if (!workspaceCwd.isNullOrBlank()) put("workspaceCwd", JsonPrimitive(workspaceCwd))
            }
        return request<ArtifactDetailResponse>(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/artifacts",
            body.toString(),
        ).artifact
    }

    suspend fun restoreArtifactVersion(
        creds: ConnectionCredentials,
        id: String,
        version: Int,
    ): ArtifactDetail =
        request<ArtifactDetailResponse>(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/artifacts/${enc(id)}/versions/$version/restore",
            "{}",
        ).artifact

    suspend fun deleteArtifact(
        creds: ConnectionCredentials,
        id: String,
    ) {
        requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/artifacts/${enc(id)}")
    }

    suspend fun registerPushToken(
        creds: ConnectionCredentials,
        token: String,
    ) {
        val body = buildJsonObject { put("token", JsonPrimitive(token)) }
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/devices/push-token", body.toString())
    }

    suspend fun getPushStatus(creds: ConnectionCredentials): PushStatusResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/push/status", fastRead = true)

    suspend fun getMissedSettledEvents(
        creds: ConnectionCredentials,
        sinceMs: Long,
    ): MissedSettledResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/push/missed?since=$sinceMs", fastRead = true)

    suspend fun savePushServiceAccount(
        creds: ConnectionCredentials,
        serviceAccountJson: String,
    ): PushStatusResponse {
        val body = buildJsonObject { put("serviceAccountJson", JsonPrimitive(serviceAccountJson)) }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/push/service-account", body.toString())
    }

    suspend fun deletePushServiceAccount(creds: ConnectionCredentials): PushStatusResponse =
        request(creds.baseUrl, creds.accessToken, "DELETE", "/api/push/service-account")

    suspend fun sendTestPush(creds: ConnectionCredentials): PushTestResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/push/test", "{}")

    // --- P1-1: 交互式 PTY 流式终端 ---

    suspend fun openTerminal(
        creds: ConnectionCredentials,
        threadId: String,
        cols: Int = 88,
        rows: Int = 26,
        restart: Boolean = false,
    ): TerminalSnapshotResponse {
        val body = buildJsonObject {
            put("cols", JsonPrimitive(cols))
            put("rows", JsonPrimitive(rows))
            put("restart", JsonPrimitive(restart))
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/terminal/open", body.toString())
    }

    suspend fun pollTerminal(
        creds: ConnectionCredentials,
        threadId: String,
        sinceSeq: Int? = null,
    ): TerminalSnapshotResponse {
        val q = if (sinceSeq != null) "?since=$sinceSeq" else ""
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/terminal$q", fastRead = true)
    }

    suspend fun writeTerminalInput(
        creds: ConnectionCredentials,
        threadId: String,
        data: String,
    ) {
        val body = buildJsonObject { put("data", JsonPrimitive(data)) }
        request<JsonObject>(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/terminal/input", body.toString())
    }

    suspend fun sendTerminalSignal(
        creds: ConnectionCredentials,
        threadId: String,
        signal: String = "SIGINT",
    ) {
        val body = buildJsonObject { put("signal", JsonPrimitive(signal)) }
        request<JsonObject>(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/terminal/signal", body.toString())
    }

    suspend fun clearTerminal(
        creds: ConnectionCredentials,
        threadId: String,
    ) {
        request<JsonObject>(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/terminal/clear", "{}")
    }

    // --- P1-2: 电脑端会话接力导入 ---

    suspend fun listExternalSessions(
        creds: ConnectionCredentials,
        source: String = "all",
        limit: Int = 40,
    ): List<ExternalSessionItem> {
        val res: ExternalSessionsResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/external-sessions?source=${enc(source)}&limit=$limit",
        )
        return res.sessions
    }

    suspend fun importExternalSession(
        creds: ConnectionCredentials,
        source: String,
        externalId: String,
        preferHub: Boolean = false,
        title: String? = null,
        workspaceName: String? = null,
    ): ExternalSessionImportResponse {
        val body = buildJsonObject {
            put("source", JsonPrimitive(source))
            put("externalId", JsonPrimitive(externalId))
            if (preferHub) put("preferHub", JsonPrimitive(true))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
            if (!workspaceName.isNullOrBlank()) put("workspaceName", JsonPrimitive(workspaceName))
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/external-sessions/import", body.toString())
    }

    // --- P1-3: 定时巡检任务 ---

    suspend fun listScheduledTasks(creds: ConnectionCredentials): List<ScheduledTaskItem> {
        val res: ScheduledTasksResponse = request(creds.baseUrl, creds.accessToken, "GET", "/api/scheduled-tasks")
        return res.tasks
    }

    suspend fun createScheduledTask(
        creds: ConnectionCredentials,
        name: String,
        projectId: String?,
        cwd: String,
        cronExpr: String,
        actionType: String,
        payload: String,
        notifyMode: String,
    ): ScheduledTaskItem {
        val body = buildJsonObject {
            put("name", JsonPrimitive(name))
            if (!projectId.isNullOrBlank()) put("projectId", JsonPrimitive(projectId))
            put("cwd", JsonPrimitive(cwd))
            put("cronExpr", JsonPrimitive(cronExpr))
            put("actionType", JsonPrimitive(actionType))
            put("payload", JsonPrimitive(payload))
            put("notifyMode", JsonPrimitive(notifyMode))
        }
        val res: ScheduledTaskMutationResponse = request(creds.baseUrl, creds.accessToken, "POST", "/api/scheduled-tasks", body.toString())
        return res.task
    }

    suspend fun toggleScheduledTask(
        creds: ConnectionCredentials,
        taskId: String,
        enabled: Boolean,
    ): ScheduledTaskItem {
        val body = buildJsonObject { put("enabled", JsonPrimitive(enabled)) }
        val res: ScheduledTaskMutationResponse = request(creds.baseUrl, creds.accessToken, "PATCH", "/api/scheduled-tasks/$taskId", body.toString())
        return res.task
    }

    suspend fun deleteScheduledTask(
        creds: ConnectionCredentials,
        taskId: String,
    ) {
        request<JsonObject>(creds.baseUrl, creds.accessToken, "DELETE", "/api/scheduled-tasks/$taskId")
    }

    suspend fun runScheduledTaskNow(
        creds: ConnectionCredentials,
        taskId: String,
    ): ScheduledTaskRunItem {
        val res: ScheduledTaskRunNowResponse = request(creds.baseUrl, creds.accessToken, "POST", "/api/scheduled-tasks/$taskId/run", "{}")
        return res.run
    }

    suspend fun listScheduledTaskRuns(
        creds: ConnectionCredentials,
        taskId: String,
        limit: Int = 15,
    ): List<ScheduledTaskRunItem> {
        val res: ScheduledTaskRunsResponse = request(creds.baseUrl, creds.accessToken, "GET", "/api/scheduled-tasks/$taskId/runs?limit=$limit")
        return res.runs
    }

    // --- P2-1: 回合代码检查点 & 回滚 ---

    suspend fun listCheckpoints(
        creds: ConnectionCredentials,
        threadId: String,
        limit: Int = 50,
    ): List<TurnCheckpointItem> {
        val res: TurnCheckpointsResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/checkpoints?limit=$limit",
        )
        return res.checkpoints
    }

    suspend fun createCheckpoint(
        creds: ConnectionCredentials,
        threadId: String,
        label: String? = null,
    ): TurnCheckpointCreateResponse {
        val body = buildJsonObject {
            if (!label.isNullOrBlank()) put("label", JsonPrimitive(label.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/checkpoints",
            body.toString(),
        )
    }

    suspend fun getCheckpointDiff(
        creds: ConnectionCredentials,
        threadId: String,
        checkpointId: String,
    ): CheckpointDiffSummary = request(
        creds.baseUrl,
        creds.accessToken,
        "GET",
        "/api/threads/$threadId/checkpoints/$checkpointId/diff",
    )

    suspend fun restoreCheckpoint(
        creds: ConnectionCredentials,
        threadId: String,
        checkpointId: String,
    ): CheckpointRestoreResponse = request(
        creds.baseUrl,
        creds.accessToken,
        "POST",
        "/api/threads/$threadId/checkpoints/$checkpointId/restore",
        "{}",
    )

    // --- P2-2: 消息排队 & 会话分叉 ---

    suspend fun listQueuedMessages(
        creds: ConnectionCredentials,
        threadId: String,
    ): List<QueuedMessageItem> {
        val res: QueuedMessagesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/queue",
        )
        return res.items
    }

    suspend fun enqueueMessage(
        creds: ConnectionCredentials,
        threadId: String,
        text: String,
        mode: String = "follow_up",
        attachmentIds: List<String> = emptyList(),
    ): EnqueueMessageResponse {
        val body = buildJsonObject {
            put("text", JsonPrimitive(text))
            put("mode", JsonPrimitive(mode))
            if (attachmentIds.isNotEmpty()) {
                put(
                    "attachmentIds",
                    buildJsonArray { attachmentIds.forEach { add(JsonPrimitive(it)) } },
                )
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/queue",
            body.toString(),
        )
    }

    suspend fun updateQueuedMessage(
        creds: ConnectionCredentials,
        threadId: String,
        itemId: String,
        text: String,
        mode: String? = null,
    ): List<QueuedMessageItem> {
        val body = buildJsonObject {
            put("text", JsonPrimitive(text))
            if (!mode.isNullOrBlank()) {
                put("mode", JsonPrimitive(mode))
            }
        }
        val res: QueuedMessagesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "PATCH",
            "/api/threads/$threadId/queue/$itemId",
            body.toString(),
        )
        return res.items
    }

    suspend fun removeQueuedMessage(
        creds: ConnectionCredentials,
        threadId: String,
        itemId: String,
    ): List<QueuedMessageItem> {
        val res: QueuedMessagesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/threads/$threadId/queue/$itemId",
        )
        return res.items
    }

    suspend fun clearQueuedMessages(
        creds: ConnectionCredentials,
        threadId: String,
    ): List<QueuedMessageItem> {
        val res: QueuedMessagesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/threads/$threadId/queue",
        )
        return res.items
    }

    suspend fun sendQueuedMessageNow(
        creds: ConnectionCredentials,
        threadId: String,
        itemId: String,
    ): List<QueuedMessageItem> {
        val res: QueuedMessagesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/queue/$itemId/send-now",
            "{}",
        )
        return res.items
    }

    suspend fun forkThread(
        creds: ConnectionCredentials,
        threadId: String,
        upToMessageId: String? = null,
        title: String? = null,
        createWorktree: Boolean = false,
        hubNewWorktree: Boolean = false,
        branchName: String? = null,
        worktreeOptions: WorktreeCreateOptions? = null,
    ): ForkThreadResponse {
        val body = buildJsonObject {
            if (!upToMessageId.isNullOrBlank()) put("upToMessageId", JsonPrimitive(upToMessageId))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title.trim()))
            if (createWorktree) put("createWorktree", JsonPrimitive(true))
            if (hubNewWorktree) put("hubNewWorktree", JsonPrimitive(true))
            if (!branchName.isNullOrBlank()) put("branchName", JsonPrimitive(branchName.trim()))
            if (createWorktree && !hubNewWorktree && worktreeOptions != null) {
                if (!worktreeOptions.baseRef.isNullOrBlank()) {
                    put("baseRef", JsonPrimitive(worktreeOptions.baseRef.trim()))
                }
                worktreeOptions.startFromOrigin?.let { put("startFromOrigin", JsonPrimitive(it)) }
                put("submodulePolicy", JsonPrimitive(worktreeOptions.submodulePolicy))
                put("branchNamingStrategy", JsonPrimitive(worktreeOptions.branchNamingStrategy))
                put("branchPrefix", JsonPrimitive(worktreeOptions.branchPrefix))
                put("runSetupScript", JsonPrimitive(worktreeOptions.runSetupScript))
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/fork",
            body.toString(),
            longOp = createWorktree || hubNewWorktree,
        )
    }

    suspend fun exportThreadMarkdown(
        creds: ConnectionCredentials,
        threadId: String,
    ): ThreadMarkdownExportResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/export",
        )

    // --- P2-3: 全引擎与宿主机环境体检 ---

    suspend fun runDoctorReport(creds: ConnectionCredentials): DoctorReport =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/doctor")

    // --- Wave 3: SQLite 数据库存储统计与一键瘦身 ---

    suspend fun getDatabaseStats(creds: ConnectionCredentials): DatabaseStatsResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/system/database/stats", fastRead = true)

    suspend fun compactDatabase(
        creds: ConnectionCredentials,
        vacuum: Boolean = false,
        deletedArtifactRetentionDays: Int = 7,
        purgePairingTokens: Boolean = true,
        purgeStaleRecords: Boolean = true,
        rebuildFts: Boolean = false,
    ): DatabaseCompactResponse {
        val body = buildJsonObject {
            put("vacuum", JsonPrimitive(vacuum))
            put("deletedArtifactRetentionDays", JsonPrimitive(deletedArtifactRetentionDays.coerceIn(0, 365)))
            put("purgePairingTokens", JsonPrimitive(purgePairingTokens))
            put("purgeStaleRecords", JsonPrimitive(purgeStaleRecords))
            if (rebuildFts) put("rebuildFts", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/system/database/compact",
            body.toString(),
            longOp = vacuum,
        )
    }

    // --- P2-4: 项目脚本发现 & Git 分支/同步/Stash/单文件撤销 ---

    suspend fun listProjectActions(
        creds: ConnectionCredentials,
        threadId: String,
    ): List<ProjectActionItem> {
        val res: ProjectActionsResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/project-actions",
        )
        return res.actions
    }

    suspend fun gitCheckoutBranch(
        creds: ConnectionCredentials,
        threadId: String,
        branch: String,
        create: Boolean = false,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("branch", JsonPrimitive(branch.trim()))
            if (create) put("create", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/checkout",
            body.toString(),
        )
    }

    suspend fun gitDeleteBranch(
        creds: ConnectionCredentials,
        threadId: String,
        branch: String,
        force: Boolean = false,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("branch", JsonPrimitive(branch.trim()))
            if (force) put("force", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/threads/$threadId/git/branches",
            body.toString(),
        )
    }

    suspend fun gitPull(
        creds: ConnectionCredentials,
        threadId: String,
        rebase: Boolean = true,
    ): GitSyncActionResponse {
        val body = buildJsonObject { put("rebase", JsonPrimitive(rebase)) }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/pull",
            body.toString(),
        )
    }

    suspend fun gitPush(
        creds: ConnectionCredentials,
        threadId: String,
        setUpstream: Boolean = false,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            if (setUpstream) put("setUpstream", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/push",
            body.toString(),
        )
    }

    suspend fun listGitStashes(
        creds: ConnectionCredentials,
        threadId: String,
    ): List<GitStashEntry> {
        val res: GitStashesResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/git/stashes",
        )
        return res.stashes
    }

    suspend fun gitStashPush(
        creds: ConnectionCredentials,
        threadId: String,
        message: String? = null,
        includeUntracked: Boolean = true,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("action", JsonPrimitive("push"))
            put("includeUntracked", JsonPrimitive(includeUntracked))
            if (!message.isNullOrBlank()) put("message", JsonPrimitive(message.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/stash",
            body.toString(),
        )
    }

    suspend fun gitStashPop(
        creds: ConnectionCredentials,
        threadId: String,
        stashRef: String? = null,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("action", JsonPrimitive("pop"))
            if (!stashRef.isNullOrBlank()) put("stashRef", JsonPrimitive(stashRef.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/stash",
            body.toString(),
        )
    }

    suspend fun gitStashApply(
        creds: ConnectionCredentials,
        threadId: String,
        stashRef: String? = null,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("action", JsonPrimitive("apply"))
            if (!stashRef.isNullOrBlank()) put("stashRef", JsonPrimitive(stashRef.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/stash",
            body.toString(),
        )
    }

    suspend fun gitStashDrop(
        creds: ConnectionCredentials,
        threadId: String,
        stashRef: String,
    ): GitSyncActionResponse {
        val body = buildJsonObject {
            put("action", JsonPrimitive("drop"))
            put("stashRef", JsonPrimitive(stashRef.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/stash",
            body.toString(),
        )
    }

    suspend fun getGitStashDiff(
        creds: ConnectionCredentials,
        threadId: String,
        stashRef: String,
    ): GitStashDiffResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/$threadId/git/stashes/diff?ref=${enc(stashRef.trim())}",
        )

    suspend fun gitDiscardFile(
        creds: ConnectionCredentials,
        threadId: String,
        path: String,
    ): GitDiscardResponse {
        val body = buildJsonObject { put("path", JsonPrimitive(path)) }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/discard",
            body.toString(),
        )
    }

    // --- P3-1: GitHub PR & CI Loop ---

    suspend fun getGitHubOverview(
        creds: ConnectionCredentials,
        threadId: String,
    ): GitHubOverviewResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/github/overview")

    suspend fun getGitHubRunFailedLog(
        creds: ConnectionCredentials,
        threadId: String,
        runId: Long,
    ): GitHubRunFailedLogResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/github/runs/$runId/logs")

    /** Wave P12-1: 一键重跑失败的 CI Workflow Run / GitLab Pipeline。 */
    suspend fun rerunGitHubRun(
        creds: ConnectionCredentials,
        threadId: String,
        runId: Long,
    ): WorkflowRerunResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/github/runs/$runId/rerun", "{}")

    suspend fun createGitHubPr(
        creds: ConnectionCredentials,
        threadId: String,
        title: String,
        body: String,
        base: String? = null,
        draft: Boolean = false,
    ): GitHubCreatePrResult {
        val payload = buildJsonObject {
            put("title", JsonPrimitive(title.trim()))
            put("body", JsonPrimitive(body.trim()))
            if (!base.isNullOrBlank()) put("base", JsonPrimitive(base.trim()))
            put("draft", JsonPrimitive(draft))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/github/prs",
            payload.toString(),
        )
    }

    suspend fun mergeGitHubPr(
        creds: ConnectionCredentials,
        threadId: String,
        prNumber: Int,
        method: String = "squash",
    ): GitHubMergePrResult {
        val payload = buildJsonObject {
            put("method", JsonPrimitive(method))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/github/prs/$prNumber/merge",
            payload.toString(),
        )
    }

    // --- Wave P2-B: Cross-Project PR Inbox & File-Level Viewed Tracking ---

    suspend fun getPullRequestInbox(
        creds: ConnectionCredentials,
        state: String = "open",
        refresh: Boolean = false,
    ): PullRequestInboxResponse {
        val qs = "state=${enc(state)}&refresh=${if (refresh) "1" else "0"}"
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/vcs/pulls?$qs")
    }

    suspend fun getPullRequestFiles(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
    ): PullRequestFilesDetailResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/vcs/pulls/${enc(projectId)}/$prNumber/files")

    suspend fun setPullRequestFilesViewed(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
        repo: String,
        files: List<Pair<String, String>>,
        viewed: Boolean,
    ): PullRequestViewedUpdateResponse {
        val payload = buildJsonObject {
            put("repo", JsonPrimitive(repo))
            put("viewed", JsonPrimitive(viewed))
            put(
                "files",
                buildJsonArray {
                    files.forEach { (filePath, headSha) ->
                        add(
                            buildJsonObject {
                                put("filePath", JsonPrimitive(filePath))
                                put("headSha", JsonPrimitive(headSha))
                            },
                        )
                    }
                },
            )
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/vcs/pulls/${enc(projectId)}/$prNumber/files/viewed",
            payload.toString(),
        )
    }

    suspend fun mergeProjectPullRequest(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
        method: String = "squash",
    ): GitHubMergePrResult {
        val payload = buildJsonObject {
            put("method", JsonPrimitive(method))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/vcs/pulls/${enc(projectId)}/$prNumber/merge",
            payload.toString(),
        )
    }

    // --- Wave P3: Cross-Platform Issue Inbox & Comment Loop ---

    suspend fun getIssueInbox(
        creds: ConnectionCredentials,
        state: String = "open",
        refresh: Boolean = false,
    ): IssueInboxResponse {
        val qs = "state=${enc(state)}&refresh=${if (refresh) "1" else "0"}"
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/vcs/issues?$qs")
    }

    suspend fun getIssueDetail(
        creds: ConnectionCredentials,
        projectId: String,
        issueNumber: Int,
    ): IssueDetailResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/vcs/issues/${enc(projectId)}/$issueNumber")

    suspend fun postIssueComment(
        creds: ConnectionCredentials,
        projectId: String,
        issueNumber: Int,
        body: String,
    ): IssuePostCommentResponse {
        val payload = buildJsonObject {
            put("body", JsonPrimitive(body.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/vcs/issues/${enc(projectId)}/$issueNumber/comments",
            payload.toString(),
        )
    }

    suspend fun createProjectIssue(
        creds: ConnectionCredentials,
        projectId: String,
        title: String,
        body: String = "",
        labels: List<String> = emptyList(),
    ): CreateIssueResponse {
        val payload = buildJsonObject {
            put("title", JsonPrimitive(title.trim()))
            if (body.isNotBlank()) put("body", JsonPrimitive(body.trim()))
            if (labels.isNotEmpty()) {
                put("labels", JsonArray(labels.map { JsonPrimitive(it) }))
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/vcs/issues/${enc(projectId)}",
            payload.toString(),
        )
    }

    suspend fun updateProjectIssueState(
        creds: ConnectionCredentials,
        projectId: String,
        issueNumber: Int,
        state: String,
    ): IssueStateUpdateResponse {
        val payload = buildJsonObject {
            put("state", JsonPrimitive(state.trim().lowercase()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PATCH",
            "/api/vcs/issues/${enc(projectId)}/$issueNumber",
            payload.toString(),
        )
    }

    suspend fun submitPullRequestReview(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
        event: String,
        body: String = "",
    ): PrReviewSubmitResponse {
        val payload = buildJsonObject {
            put("event", JsonPrimitive(event.trim().lowercase()))
            if (body.isNotBlank()) put("body", JsonPrimitive(body.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/vcs/pulls/${enc(projectId)}/$prNumber/review",
            payload.toString(),
        )
    }

    suspend fun postPullRequestComment(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
        body: String,
    ): IssuePostCommentResponse {
        val payload = buildJsonObject {
            put("body", JsonPrimitive(body.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/vcs/pulls/${enc(projectId)}/$prNumber/comments",
            payload.toString(),
        )
    }

    /** Wave P12-1: 切换 PR / MR 草稿与就绪状态。 */
    suspend fun updatePullRequestDraft(
        creds: ConnectionCredentials,
        projectId: String,
        prNumber: Int,
        draft: Boolean,
    ): PullRequestDraftUpdateResponse {
        val payload = buildJsonObject {
            put("draft", JsonPrimitive(draft))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PATCH",
            "/api/vcs/pulls/${enc(projectId)}/$prNumber/draft",
            payload.toString(),
        )
    }

    // --- P3-2: Global Activity Inbox ---

    suspend fun getActivityFeed(creds: ConnectionCredentials): ActivityFeedResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/activity")

    // --- P3-3: Attachment Binary Read (for Screenshot Markup) ---

    suspend fun downloadAttachmentBytes(
        creds: ConnectionCredentials,
        attachmentId: String,
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "${creds.baseUrl.trimEnd('/')}/api/attachments/${enc(attachmentId)}"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${creds.accessToken}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("读取附件失败 (${resp.code})")
            }
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    // --- P3-4: Git Worktree Manager & Global Full-Text Search ---

    suspend fun listGitWorktrees(
        creds: ConnectionCredentials,
        threadId: String,
    ): GitWorktreesResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/worktrees")

    suspend fun mergeGitWorktree(
        creds: ConnectionCredentials,
        threadId: String,
        sourceBranch: String,
        targetBranch: String? = null,
    ): GitWorktreeMergeResponse {
        val payload = buildJsonObject {
            put("sourceBranch", JsonPrimitive(sourceBranch.trim()))
            if (!targetBranch.isNullOrBlank()) put("targetBranch", JsonPrimitive(targetBranch.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/worktrees/merge",
            payload.toString(),
        )
    }

    suspend fun removeGitWorktree(
        creds: ConnectionCredentials,
        threadId: String,
        worktreePath: String,
        force: Boolean = false,
        deleteBranch: Boolean = false,
        branchName: String? = null,
    ): GitWorktreeRemoveResponse {
        val payload = buildJsonObject {
            put("worktreePath", JsonPrimitive(worktreePath))
            put("force", JsonPrimitive(force))
            put("deleteBranch", JsonPrimitive(deleteBranch))
            if (!branchName.isNullOrBlank()) put("branchName", JsonPrimitive(branchName))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/$threadId/git/worktrees/remove",
            payload.toString(),
        )
    }

    suspend fun globalSearch(
        creds: ConnectionCredentials,
        query: String,
        limit: Int = 30,
    ): GlobalSearchResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/search?q=${enc(query.trim())}&limit=$limit",
        )

    // --- Antigravity 能力中心 ---

    suspend fun fetchAgyCapabilities(
        creds: ConnectionCredentials,
        threadId: String? = null,
        cwd: String? = null,
        accountId: String? = null,
        force: Boolean = false,
    ): AgyCapabilitiesOverview {
        val params = buildList {
            if (!threadId.isNullOrBlank()) add("threadId=${enc(threadId)}")
            if (!cwd.isNullOrBlank()) add("cwd=${enc(cwd)}")
            if (!accountId.isNullOrBlank()) add("accountId=${enc(accountId)}")
            if (force) add("force=1")
        }
        val qs = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/capabilities$qs")
    }

    suspend fun readAgyCustomization(
        creds: ConnectionCredentials,
        filePath: String,
        threadId: String? = null,
        cwd: String? = null,
    ): AgyCustomizationContentResponse {
        val params = buildList {
            add("path=${enc(filePath)}")
            if (!threadId.isNullOrBlank()) add("threadId=${enc(threadId)}")
            if (!cwd.isNullOrBlank()) add("cwd=${enc(cwd)}")
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/customization?${params.joinToString("&")}",
        )
    }

    suspend fun writeAgyCustomization(
        creds: ConnectionCredentials,
        filePath: String,
        content: String,
        threadId: String? = null,
        cwd: String? = null,
    ): AgyCustomizationWriteResponse {
        val payload = buildJsonObject {
            put("path", JsonPrimitive(filePath))
            put("content", JsonPrimitive(content))
            if (!threadId.isNullOrBlank()) put("threadId", JsonPrimitive(threadId))
            if (!cwd.isNullOrBlank()) put("cwd", JsonPrimitive(cwd))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/antigravity/customization",
            payload.toString(),
        )
    }

    suspend fun addAgyMcpServer(
        creds: ConnectionCredentials,
        name: String,
        transport: String = "stdio",
        commandOrUrl: String,
        args: List<String> = emptyList(),
        env: Map<String, String> = emptyMap(),
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("name", JsonPrimitive(name.trim()))
            put("transport", JsonPrimitive(transport))
            put("commandOrUrl", JsonPrimitive(commandOrUrl.trim()))
            if (args.isNotEmpty()) {
                put("args", JsonArray(args.map { JsonPrimitive(it) }))
            }
            if (env.isNotEmpty()) {
                put(
                    "env",
                    buildJsonObject {
                        env.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/mcp",
            payload.toString(),
        )
    }

    suspend fun toggleAgyMcpServer(
        creds: ConnectionCredentials,
        name: String,
        enabled: Boolean,
        hubServerName: String? = null,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("enabled", JsonPrimitive(enabled))
            if (!hubServerName.isNullOrBlank()) {
                put("hubServerName", JsonPrimitive(hubServerName))
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/mcp/${enc(name)}/toggle",
            payload.toString(),
        )
    }

    suspend fun removeAgyMcpServer(
        creds: ConnectionCredentials,
        name: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/antigravity/mcp/${enc(name)}",
        )

    suspend fun toggleAgyPlugin(
        creds: ConnectionCredentials,
        name: String,
        enabled: Boolean,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("enabled", JsonPrimitive(enabled))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/plugins/${enc(name)}/toggle",
            payload.toString(),
        )
    }

    suspend fun fetchHubMarketplace(
        creds: ConnectionCredentials,
        query: String = "",
        force: Boolean = false,
    ): HubMarketplaceCatalog {
        val qs = buildList {
            if (query.isNotBlank()) add("query=${enc(query.trim())}")
            if (force) add("force=1")
        }.joinToString("&")
        val path = if (qs.isEmpty()) "/api/antigravity/marketplace" else "/api/antigravity/marketplace?$qs"
        return request(creds.baseUrl, creds.accessToken, "GET", path)
    }

    suspend fun fetchHubMarketplaceItem(
        creds: ConnectionCredentials,
        id: String,
    ): HubMarketplaceItemDetail =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/marketplace/item?id=${enc(id)}")

    suspend fun installHubMarketplacePlugin(
        creds: ConnectionCredentials,
        id: String,
        isUpgrade: Boolean = false,
    ): HubMarketplaceInstallResponse {
        val payload = buildJsonObject {
            put("id", JsonPrimitive(id))
            put("isUpgrade", JsonPrimitive(isUpgrade))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/marketplace/install",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun uninstallHubPlugin(
        creds: ConnectionCredentials,
        pluginId: String,
    ): HubPluginUninstallResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/antigravity/plugins/${enc(pluginId)}",
            longOp = true,
        )

    suspend fun addHubCustomMarketplace(
        creds: ConnectionCredentials,
        source: String,
        gitRef: String = "",
        autoSync: Boolean = true,
    ): HubAddCustomMarketplaceResponse {
        val payload = buildJsonObject {
            put("source", JsonPrimitive(source.trim()))
            if (gitRef.isNotBlank()) put("gitRef", JsonPrimitive(gitRef.trim()))
            put("autoSync", JsonPrimitive(autoSync))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/marketplaces",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun syncHubCustomMarketplace(
        creds: ConnectionCredentials,
        name: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/marketplaces/${enc(name)}/sync",
            "{}",
            longOp = true,
        )

    suspend fun removeHubCustomMarketplace(
        creds: ConnectionCredentials,
        name: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/antigravity/marketplaces/${enc(name)}",
        )

    suspend fun fetchHubPermissions(
        creds: ConnectionCredentials,
    ): HubPermissionsState =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/permissions")

    suspend fun updateHubGlobalPermissionPreset(
        creds: ConnectionCredentials,
        globalPreset: String,
    ): HubPermissionsState = updateHubPermissions(creds = creds, globalPreset = globalPreset)

    suspend fun updateHubPermissions(
        creds: ConnectionCredentials,
        globalPreset: String? = null,
        artifactReviewMode: String? = null,
        grants: HubPermissionGrantsConfig? = null,
    ): HubPermissionsState {
        val payload = buildJsonObject {
            if (!globalPreset.isNullOrBlank()) put("globalPreset", JsonPrimitive(globalPreset))
            if (!artifactReviewMode.isNullOrBlank()) put("artifactReviewMode", JsonPrimitive(artifactReviewMode))
            if (grants != null) {
                put(
                    "grants",
                    buildJsonObject {
                        put("allow", buildJsonArray { grants.allow.forEach { add(JsonPrimitive(it)) } })
                        put("deny", buildJsonArray { grants.deny.forEach { add(JsonPrimitive(it)) } })
                        put("ask", buildJsonArray { grants.ask.forEach { add(JsonPrimitive(it)) } })
                    },
                )
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/antigravity/permissions",
            payload.toString(),
        )
    }

    suspend fun revokeHubPluginGrant(
        creds: ConnectionCredentials,
        grantId: String,
        pluginName: String,
    ): HubPermissionsState {
        val payload = buildJsonObject {
            put("grantId", JsonPrimitive(grantId))
            put("pluginName", JsonPrimitive(pluginName))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/antigravity/plugins/grants",
            payload.toString(),
        )
    }

    suspend fun startHubMcpOAuth(
        creds: ConnectionCredentials,
        serverName: String,
    ): HubOAuthStartResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/mcp/${enc(serverName)}/start",
            "{}",
        )

    suspend fun completeHubMcpOAuth(
        creds: ConnectionCredentials,
        serverName: String,
        authorizationCode: String,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("authorizationCode", JsonPrimitive(authorizationCode))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/mcp/${enc(serverName)}/complete",
            payload.toString(),
        )
    }

    suspend fun disconnectHubMcpOAuth(
        creds: ConnectionCredentials,
        serverName: String,
        account: String? = null,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            if (!account.isNullOrBlank()) put("account", JsonPrimitive(account))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/mcp/${enc(serverName)}/disconnect",
            payload.toString(),
        )
    }

    suspend fun startHubPluginAuth(
        creds: ConnectionCredentials,
        plugin: String,
        provider: String,
        accountId: String? = null,
        addAccount: Boolean = false,
    ): HubOAuthStartResponse {
        val payload = buildJsonObject {
            put("plugin", JsonPrimitive(plugin))
            put("provider", JsonPrimitive(provider))
            if (!accountId.isNullOrBlank()) put("accountId", JsonPrimitive(accountId))
            if (addAccount) put("addAccount", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/plugin/start",
            payload.toString(),
        )
    }

    suspend fun completeHubPluginAuth(
        creds: ConnectionCredentials,
        plugin: String,
        provider: String,
        secret: String,
        accountId: String? = null,
        addAccount: Boolean = false,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("plugin", JsonPrimitive(plugin))
            put("provider", JsonPrimitive(provider))
            put("secret", JsonPrimitive(secret))
            if (!accountId.isNullOrBlank()) put("accountId", JsonPrimitive(accountId))
            if (addAccount) put("addAccount", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/plugin/complete",
            payload.toString(),
        )
    }

    suspend fun signOutHubPluginAuth(
        creds: ConnectionCredentials,
        plugin: String,
        provider: String,
        accountId: String? = null,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("plugin", JsonPrimitive(plugin))
            put("provider", JsonPrimitive(provider))
            if (!accountId.isNullOrBlank()) put("accountId", JsonPrimitive(accountId))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/plugin/sign-out",
            payload.toString(),
        )
    }

    suspend fun setDefaultHubPluginAuthAccount(
        creds: ConnectionCredentials,
        plugin: String,
        provider: String,
        accountId: String,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("plugin", JsonPrimitive(plugin))
            put("provider", JsonPrimitive(provider))
            put("accountId", JsonPrimitive(accountId))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/auth/plugin/default-account",
            payload.toString(),
        )
    }

    suspend fun fetchHubBackgroundTasks(
        creds: ConnectionCredentials,
    ): HubBackgroundTasksResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/background-tasks", fastRead = true)

    suspend fun claimAgyBankedQuotaReset(
        creds: ConnectionCredentials,
        resetId: String,
    ): AgyQuotaResponse {
        val payload = buildJsonObject {
            put("resetId", JsonPrimitive(resetId))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/quota/claim-reset",
            payload.toString(),
        )
    }

    suspend fun compactAgyConversations(
        creds: ConnectionCredentials,
        threadId: String? = null,
        accountId: String? = null,
        scope: String? = null,
        sessionIds: List<String> = emptyList(),
        dryRun: Boolean = false,
        undo: Boolean = false,
    ): CompactAgyConversationsResult {
        val payload = buildJsonObject {
            if (!threadId.isNullOrBlank()) put("threadId", JsonPrimitive(threadId))
            if (!accountId.isNullOrBlank()) put("accountId", JsonPrimitive(accountId))
            if (!scope.isNullOrBlank()) put("scope", JsonPrimitive(scope))
            if (sessionIds.isNotEmpty()) {
                put("sessionIds", JsonArray(sessionIds.map { JsonPrimitive(it) }))
            }
            put("dryRun", JsonPrimitive(dryRun))
            put("undo", JsonPrimitive(undo))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/conversations/compact",
            payload.toString(),
        )
    }

    suspend fun fetchAgyStorageReclaimPolicy(
        creds: ConnectionCredentials,
    ): AgyStorageReclaimPolicy =
        request<AgyStorageReclaimPolicyResponse>(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/storage/reclaim",
            fastRead = true,
        ).policy

    suspend fun updateAgyStorageReclaimPolicy(
        creds: ConnectionCredentials,
        policy: AgyStorageReclaimPolicy,
    ): AgyStorageReclaimPolicy {
        val payload = buildJsonObject {
            put("enabled", JsonPrimitive(policy.enabled))
            put("mode", JsonPrimitive(policy.mode))
            put("maxAgeDays", JsonPrimitive(policy.maxAgeDays))
            put("keepRecentCount", JsonPrimitive(policy.keepRecentCount))
            put("minSizeMb", JsonPrimitive(policy.minSizeMb))
            put("intervalHours", JsonPrimitive(policy.intervalHours))
            put("protectPinned", JsonPrimitive(policy.protectPinned))
        }
        return request<AgyStorageReclaimPolicyResponse>(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/antigravity/storage/reclaim",
            payload.toString(),
        ).policy
    }

    suspend fun runAgyStorageReclaim(
        creds: ConnectionCredentials,
        dryRun: Boolean = true,
    ): AgyStorageReclaimRunResult {
        val payload = buildJsonObject {
            put("dryRun", JsonPrimitive(dryRun))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/storage/reclaim/run",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchAgyChangelog(
        creds: ConnectionCredentials,
    ): AgyChangelogResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/changelog")

    suspend fun getTitleNamingSettings(
        creds: ConnectionCredentials,
        refresh: Boolean = false,
        hydrate: Boolean = false,
    ): TitleNamingSettingsResponse {
        val path = when {
            refresh -> "/api/settings/title-naming?refresh=1"
            hydrate -> "/api/settings/title-naming?hydrate=1"
            else -> "/api/settings/title-naming"
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            path,
            longOp = refresh || hydrate,
        )
    }

    suspend fun updateTitleNamingSettings(
        creds: ConnectionCredentials,
        settings: ThreadTitleNamingSettings,
    ): TitleNamingSettingsResponse {
        val payload = buildJsonObject {
            put("mode", JsonPrimitive(settings.mode))
            put("channelId", settings.channelId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("provider", settings.provider?.let { JsonPrimitive(it) } ?: JsonNull)
            put("modelId", settings.modelId?.let { JsonPrimitive(it) } ?: JsonNull)
            put("customPrompt", settings.customPrompt?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/settings/title-naming",
            payload.toString(),
        )
    }

    suspend fun summarizeThreadTitle(
        creds: ConnectionCredentials,
        threadId: String,
        channelId: String? = null,
        provider: String? = null,
        modelId: String? = null,
        mode: String? = null,
        dryRun: Boolean = false,
    ): SummarizeThreadTitleResponse {
        val payload = buildJsonObject {
            if (!channelId.isNullOrBlank()) put("channelId", JsonPrimitive(channelId))
            if (!provider.isNullOrBlank()) put("provider", JsonPrimitive(provider))
            if (!modelId.isNullOrBlank()) put("modelId", JsonPrimitive(modelId))
            if (!mode.isNullOrBlank()) put("mode", JsonPrimitive(mode))
            if (dryRun) put("dryRun", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/title/summarize",
            payload.toString(),
            longOp = true,
        )
    }

    // --- Milestone 3: Hub Battle Mode (Best of N), Cloud MCP Catalog & Live MCP Resources ---

    suspend fun startHubBattle(
        creds: ConnectionCredentials,
        threadId: String,
        prompt: String,
        models: List<String>,
        cloneStrategy: String = "overlay",
    ): HubBattleState {
        val payload = buildJsonObject {
            put("prompt", JsonPrimitive(prompt))
            put(
                "models",
                buildJsonArray {
                    models.forEach { add(JsonPrimitive(it)) }
                },
            )
            put("cloneStrategy", JsonPrimitive(cloneStrategy))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/battle/start",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubBattleState(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubBattleState =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/battle",
            fastRead = true,
        )

    suspend fun fetchHubBattleArmDiff(
        creds: ConnectionCredentials,
        threadId: String,
        armId: String,
    ): dev.keycode.app.ui.components.HubTurnDiffResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/battle/${enc(armId)}/diff",
            longOp = true,
        )

    suspend fun eliminateHubBattleArm(
        creds: ConnectionCredentials,
        threadId: String,
        armId: String,
    ): HubBattleState =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/battle/${enc(armId)}/eliminate",
            "{}",
        )

    suspend fun endHubBattle(
        creds: ConnectionCredentials,
        threadId: String,
        winnerConversationId: String? = null,
        endType: String = "winner",
        mergeStrategy: String = "safe_merge",
        forceStopRunning: Boolean = true,
    ): HubBattleEndResponse {
        val payload = buildJsonObject {
            if (!winnerConversationId.isNullOrBlank()) {
                put("winnerConversationId", JsonPrimitive(winnerConversationId))
            }
            put("endType", JsonPrimitive(endType))
            put("mergeStrategy", JsonPrimitive(mergeStrategy))
            put("forceStopRunning", JsonPrimitive(forceStopRunning))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/battle/end",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubCloudMcpCatalog(
        creds: ConnectionCredentials,
        query: String = "",
        force: Boolean = false,
    ): HubCloudMcpCatalog {
        val params = buildList {
            if (query.isNotBlank()) add("q=${enc(query)}")
            if (force) add("force=1")
        }
        val suffix = if (params.isEmpty()) "" else "?${params.joinToString("&")}"
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/cloud-mcp$suffix",
            longOp = force,
        )
    }

    suspend fun installHubCloudMcpTemplate(
        creds: ConnectionCredentials,
        id: String,
        variables: Map<String, String> = emptyMap(),
    ): HubCloudMcpInstallResponse {
        val payload = buildJsonObject {
            put("id", JsonPrimitive(id))
            if (variables.isNotEmpty()) {
                put(
                    "variables",
                    buildJsonObject {
                        variables.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                    },
                )
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/cloud-mcp/install",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubMcpResources(
        creds: ConnectionCredentials,
        serverName: String? = null,
    ): HubMcpResourcesResponse {
        val suffix = if (!serverName.isNullOrBlank()) "?serverName=${enc(serverName)}" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/mcp/resources$suffix",
            fastRead = true,
        )
    }

    suspend fun previewHubMcpResource(
        creds: ConnectionCredentials,
        serverName: String,
        uri: String,
        name: String? = null,
        cwd: String? = null,
    ): HubMcpResourcePreview {
        val params = buildList {
            add("serverName=${enc(serverName)}")
            add("uri=${enc(uri)}")
            if (!name.isNullOrBlank()) add("name=${enc(name)}")
            if (!cwd.isNullOrBlank()) add("cwd=${enc(cwd)}")
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/mcp/resource-preview?${params.joinToString("&")}",
            fastRead = true,
        )
    }

    suspend fun fetchHubOrchestratorSettings(
        creds: ConnectionCredentials,
        force: Boolean = false,
    ): HubOrchestratorSettingsState {
        val suffix = if (force) "?force=1" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/orchestrator-settings$suffix",
            fastRead = !force,
        )
    }

    suspend fun fetchVcsProviders(
        creds: ConnectionCredentials,
        force: Boolean = false,
    ): VcsProvidersResponse {
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/vcs/providers",
            fastRead = !force,
        )
    }

    suspend fun updateVcsProvider(
        creds: ConnectionCredentials,
        providerId: String,
        enabled: Boolean? = null,
        host: String? = null,
        includeHost: Boolean = false,
        token: String? = null,
        clearToken: Boolean = false,
    ): VcsProvidersResponse {
        val payload = buildJsonObject {
            if (enabled != null) put("enabled", JsonPrimitive(enabled))
            if (includeHost) put("host", host?.let { JsonPrimitive(it) } ?: JsonNull)
            if (token != null) put("token", JsonPrimitive(token))
            if (clearToken) put("clearToken", JsonPrimitive(true))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/vcs/providers/${URLEncoder.encode(providerId, "UTF-8")}",
            payload.toString(),
        )
    }

    suspend fun updateHubOrchestratorSettings(
        creds: ConnectionCredentials,
        mode: String? = null,
        plannerModelId: String? = null,
        executorModelId: String? = null,
        includePlanner: Boolean = false,
        includeExecutor: Boolean = false,
    ): HubOrchestratorSettingsState {
        val payload = buildJsonObject {
            if (mode != null) put("mode", JsonPrimitive(mode))
            if (includePlanner) {
                put("plannerModelId", plannerModelId?.let { JsonPrimitive(it) } ?: JsonNull)
            }
            if (includeExecutor) {
                put("executorModelId", executorModelId?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/antigravity/orchestrator-settings",
            payload.toString(),
        )
    }

    // --- Milestone 4: Hub Control Plane, 20K Token Base, Build-with-Google, Diagnostics, AI Feed & Commit ---

    suspend fun fetchHubControlPlaneSettings(
        creds: ConnectionCredentials,
    ): HubControlPlaneSettingsState =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/control-plane",
            fastRead = true,
        )

    suspend fun updateHubControlPlaneSettings(
        creds: ConnectionCredentials,
        useAiCredits: Boolean? = null,
        responseLanguage: String? = null,
        queuedMessageDeliveryStrategy: String? = null,
    ): HubControlPlaneSettingsState {
        val payload = buildJsonObject {
            if (useAiCredits != null) put("useAiCredits", JsonPrimitive(useAiCredits))
            if (responseLanguage != null) put("responseLanguage", JsonPrimitive(responseLanguage))
            if (queuedMessageDeliveryStrategy != null) {
                put("queuedMessageDeliveryStrategy", JsonPrimitive(queuedMessageDeliveryStrategy))
            }
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/antigravity/hub/control-plane",
            payload.toString(),
        )
    }

    suspend fun fetchHubTokenBase(
        creds: ConnectionCredentials,
        cwd: String? = null,
    ): HubTokenBaseAudit {
        val suffix = if (!cwd.isNullOrBlank()) "?cwd=${enc(cwd)}" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/token-base$suffix",
            fastRead = true,
        )
    }

    suspend fun fetchHubBuildWithGoogle(
        creds: ConnectionCredentials,
    ): HubBuildWithGoogleCatalog =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/build-with-google",
            fastRead = true,
        )

    suspend fun installHubBuildWithGoogle(
        creds: ConnectionCredentials,
        uid: String,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("uid", JsonPrimitive(uid))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/antigravity/build-with-google/install",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubDiagnostics(
        creds: ConnectionCredentials,
    ): HubDiagnosticsSnapshot =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/diagnostics",
            fastRead = true,
        )

    suspend fun fetchHubFeedPost(
        creds: ConnectionCredentials,
        threadId: String,
        force: Boolean = false,
    ): HubFeedPost? {
        val suffix = if (force) "?force=1" else ""
        return request<HubFeedPostResponse>(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/feed-post$suffix",
            fastRead = !force,
        ).post
    }

    suspend fun markHubFeedDone(
        creds: ConnectionCredentials,
        threadId: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/feed-done",
            "{}",
        )

    suspend fun fetchHubFeedBatch(
        creds: ConnectionCredentials,
        limit: Int = 8,
    ): HubFeedBatchResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/feed?limit=$limit",
            fastRead = true,
        )

    suspend fun generateGitCommitMessage(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubGeneratedCommitMessage =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/git/generate-commit-message",
            "{}",
            longOp = true,
        )

    // --- Milestone 5: Hub Full-Duplex Live Voice Call ---

    suspend fun fetchHubVoiceHealth(
        creds: ConnectionCredentials,
    ): HubVoiceHealthResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/voice/health",
            fastRead = true,
        )

    // --- Milestone 6: Swarm, Side Questions, PTY Terminals, MCP Apps, Native Memory, Chapters, Snapshots & Discard ---

    suspend fun fetchHubSwarmSnapshot(
        creds: ConnectionCredentials,
        threadId: String,
        channel: String? = null,
        since: Int? = null,
        before: Int? = null,
        limit: Int? = null,
    ): SwarmSnapshot {
        val qs = buildList {
            if (!channel.isNullOrBlank()) add("channel=${enc(channel)}")
            if (since != null && since >= 0) add("since=$since")
            if (before != null && before > 0) add("before=$before")
            if (limit != null && limit > 0) add("limit=$limit")
        }.joinToString("&")
        val path = "/api/threads/${enc(threadId)}/hub/swarm" + if (qs.isNotEmpty()) "?$qs" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            path,
            fastRead = true,
        )
    }

    suspend fun fetchHubSwarmSnapshotByConvId(
        creds: ConnectionCredentials,
        coordinatorConvId: String,
        channel: String? = null,
        since: Int? = null,
        before: Int? = null,
        limit: Int? = null,
    ): SwarmSnapshot {
        val qs = buildList {
            if (!channel.isNullOrBlank()) add("channel=${enc(channel)}")
            if (since != null && since >= 0) add("since=$since")
            if (before != null && before > 0) add("before=$before")
            if (limit != null && limit > 0) add("limit=$limit")
        }.joinToString("&")
        val path = "/api/antigravity/hub/swarms/${enc(coordinatorConvId)}" + if (qs.isNotEmpty()) "?$qs" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            path,
            fastRead = true,
        )
    }

    suspend fun downloadHubSwarmScreenshotBytes(
        creds: ConnectionCredentials,
        threadId: String,
        screenshotId: String,
        assetUrl: String? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        val base = creds.baseUrl.trimEnd('/')
        val resolvedUrl = when {
            !assetUrl.isNullOrBlank() && (assetUrl.startsWith("http://") || assetUrl.startsWith("https://")) -> assetUrl
            !assetUrl.isNullOrBlank() && assetUrl.startsWith("/") -> "$base$assetUrl"
            else -> "$base/api/threads/${enc(threadId)}/hub/swarm/screenshots/${enc(screenshotId)}"
        }
        val req = Request.Builder()
            .url(resolvedUrl)
            .header("Authorization", "Bearer ${creds.accessToken}")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("读取蜂群截图失败 (${resp.code})")
            }
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun fetchHubSwarmMemberTranscript(
        creds: ConnectionCredentials,
        threadId: String,
        memberKey: String,
        full: Boolean = false,
        limit: Int = 200,
        fallbackConversationId: String? = null,
    ): AgySubagentTranscript {
        val path =
            "/api/threads/${enc(threadId)}/hub/swarm/members/${enc(memberKey)}/transcript" +
                "?full=${if (full) 1 else 0}&limit=${limit.coerceIn(1, 2000)}"
        return try {
            val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path, fastRead = true)
            KeyCodeJson.instance.decodeFromString(AgySubagentTranscript.serializer(), raw)
        } catch (err: Exception) {
            // Backward-compatible fallback for older daemons without `/hub/swarm/members/:memberKey/transcript`
            val msg = err.message.orEmpty()
            val fallbackId = resolveSwarmTranscriptFallbackId(memberKey, fallbackConversationId)
            if (fallbackId != null && (msg.contains("404") || msg.contains("Not Found", ignoreCase = true))) {
                fetchAgySubagentTranscript(creds, threadId, fallbackId, full = full)
            } else {
                throw err
            }
        }
    }

    suspend fun fetchHubSwarmMemberTranscriptByConvId(
        creds: ConnectionCredentials,
        coordinatorConvId: String,
        memberKey: String,
        full: Boolean = false,
        limit: Int = 200,
    ): AgySubagentTranscript {
        val path =
            "/api/antigravity/hub/swarms/${enc(coordinatorConvId)}/members/${enc(memberKey)}/transcript" +
                "?full=${if (full) 1 else 0}&limit=${limit.coerceIn(1, 2000)}"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path, fastRead = true)
        return KeyCodeJson.instance.decodeFromString(AgySubagentTranscript.serializer(), raw)
    }

    suspend fun sendHubSwarmMessage(
        creds: ConnectionCredentials,
        threadId: String,
        text: String,
        target: String? = null,
        mode: String = "auto",
    ): SwarmMessageResponse {
        val body = buildJsonObject {
            put("text", JsonPrimitive(text))
            if (!target.isNullOrBlank()) put("target", JsonPrimitive(target))
            if (mode.isNotBlank()) put("mode", JsonPrimitive(mode))
        }.toString()
        val raw = requestRaw(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/swarm/message",
            body,
        )
        return runCatching {
            KeyCodeJson.instance.decodeFromString(SwarmMessageResponse.serializer(), raw)
        }.getOrDefault(SwarmMessageResponse(ok = true))
    }

    suspend fun resolveHubSwarmUri(
        creds: ConnectionCredentials,
        uri: String,
    ): SwarmResolveResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/swarms/resolve?uri=${enc(uri)}",
            fastRead = true,
        )

    suspend fun fetchHubRecentSwarms(
        creds: ConnectionCredentials,
        limit: Int = 10,
    ): List<SwarmSummaryBrief> =
        request<SwarmsListResponse>(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/antigravity/hub/swarms?limit=$limit",
            fastRead = true,
        ).swarms

    suspend fun fetchHubSideQuestions(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubSideQuestionsListResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/side-questions",
            fastRead = true,
        )

    suspend fun createHubSideQuestion(
        creds: ConnectionCredentials,
        threadId: String,
        question: String,
        title: String? = null,
    ): HubSideQuestionDetailResponse {
        val payload = buildJsonObject {
            put("question", JsonPrimitive(question))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/side-questions",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubSideQuestionDetail(
        creds: ConnectionCredentials,
        threadId: String,
        sideId: String,
    ): HubSideQuestionDetailResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/side-questions/${enc(sideId)}",
            fastRead = true,
        )

    suspend fun sendHubSideQuestionMessage(
        creds: ConnectionCredentials,
        threadId: String,
        sideId: String,
        text: String,
    ): HubSideQuestionDetailResponse {
        val payload = buildJsonObject { put("text", JsonPrimitive(text)) }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/side-questions/${enc(sideId)}/messages",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun deleteHubSideQuestion(
        creds: ConnectionCredentials,
        threadId: String,
        sideId: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/threads/${enc(threadId)}/hub/side-questions/${enc(sideId)}",
        )

    suspend fun fetchHubTerminals(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubTerminalsListResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/terminals",
            fastRead = true,
        )

    suspend fun createHubTerminal(
        creds: ConnectionCredentials,
        threadId: String,
        splitFromTerminalId: String? = null,
    ): HubTerminalInfo {
        val payload = buildJsonObject {
            if (!splitFromTerminalId.isNullOrBlank()) {
                put("splitFromTerminalId", JsonPrimitive(splitFromTerminalId))
            }
        }
        return request<HubTerminalCreateResponse>(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/terminals",
            payload.toString(),
        ).terminal
    }

    suspend fun closeHubTerminal(
        creds: ConnectionCredentials,
        terminalId: String,
    ): AgyActionOkResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/hub/terminals/${enc(terminalId)}",
        )

    suspend fun fetchHubMcpAppResourceHtml(
        creds: ConnectionCredentials,
        serverName: String,
        uri: String,
    ): HubMcpAppResourceHtml =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/hub/mcp-apps/resource?serverName=${enc(serverName)}&uri=${enc(uri)}",
        )

    suspend fun callHubMcpAppTool(
        creds: ConnectionCredentials,
        serverName: String,
        toolName: String,
        argumentsJson: String = "{}",
        cascadeId: String? = null,
        appResourceUri: String? = null,
    ): HubMcpAppToolResult {
        val payload = buildJsonObject {
            put("serverName", JsonPrimitive(serverName))
            put("toolName", JsonPrimitive(toolName))
            put("argumentsJson", JsonPrimitive(argumentsJson))
            if (!cascadeId.isNullOrBlank()) put("cascadeId", JsonPrimitive(cascadeId))
            if (!appResourceUri.isNullOrBlank()) put("appResourceUri", JsonPrimitive(appResourceUri))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/mcp-apps/call-tool",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun fetchHubNativeMemories(
        creds: ConnectionCredentials,
        scope: String? = null,
    ): HubNativeMemoriesListResponse {
        val suffix = if (!scope.isNullOrBlank()) "?scope=${enc(scope)}" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/hub/native-memories$suffix",
            fastRead = true,
        )
    }

    suspend fun fetchHubNativeMemoryDetail(
        creds: ConnectionCredentials,
        scope: String,
        path: String,
    ): HubNativeMemoryDetail =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/hub/native-memories/item?scope=${enc(scope)}&path=${enc(path)}",
        )

    suspend fun putHubNativeMemory(
        creds: ConnectionCredentials,
        scope: String,
        path: String,
        content: String,
        expectedEtag: String? = null,
    ): HubNativeMemoryPutResponse {
        val payload = buildJsonObject {
            put("scope", JsonPrimitive(scope))
            put("path", JsonPrimitive(path))
            put("content", JsonPrimitive(content))
            if (!expectedEtag.isNullOrBlank()) put("expectedEtag", JsonPrimitive(expectedEtag))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "PUT",
            "/api/hub/native-memories/item",
            payload.toString(),
        )
    }

    suspend fun deleteHubNativeMemory(
        creds: ConnectionCredentials,
        scope: String,
        path: String,
        expectedEtag: String? = null,
    ): AgyActionOkResponse {
        val payload = buildJsonObject {
            put("scope", JsonPrimitive(scope))
            put("path", JsonPrimitive(path))
            if (!expectedEtag.isNullOrBlank()) put("expectedEtag", JsonPrimitive(expectedEtag))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/hub/native-memories/item",
            payload.toString(),
        )
    }

    suspend fun clearHubNativeMemories(
        creds: ConnectionCredentials,
        scope: String? = null,
    ): AgyActionOkResponse {
        val suffix = if (!scope.isNullOrBlank()) "?scope=${enc(scope)}" else ""
        return request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/hub/native-memories$suffix",
        )
    }

    suspend fun fetchHubChapters(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubChaptersResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/chapters",
            longOp = true,
        )

    suspend fun fetchHubArtifactSnapshots(
        creds: ConnectionCredentials,
        threadId: String,
    ): HubArtifactSnapshotsResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/threads/${enc(threadId)}/hub/artifact-snapshots",
            fastRead = true,
        )

    suspend fun discardHubFileChanges(
        creds: ConnectionCredentials,
        threadId: String,
        paths: List<String>,
    ): HubDiscardFilesResponse {
        val payload = buildJsonObject {
            put("paths", buildJsonArray { paths.forEach { add(JsonPrimitive(it)) } })
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/hub/discard-files",
            payload.toString(),
        )
    }

    suspend fun fetchHubAccounts(creds: ConnectionCredentials): HubAccountsStateResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "GET",
            "/api/hub/accounts",
            fastRead = true,
        )

    suspend fun switchHubAccount(
        creds: ConnectionCredentials,
        account: String,
    ): HubAccountsStateResponse {
        val payload = buildJsonObject {
            put("account", JsonPrimitive(account))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/switch",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun startHubAccountLogin(
        creds: ConnectionCredentials,
        label: String? = null,
    ): HubAccountsStateResponse {
        val payload = buildJsonObject {
            if (!label.isNullOrBlank()) put("label", JsonPrimitive(label.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/login/start",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun submitHubAccountLoginCode(
        creds: ConnectionCredentials,
        code: String,
    ): HubAccountsStateResponse {
        val payload = buildJsonObject {
            put("code", JsonPrimitive(code.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/login/submit",
            payload.toString(),
            longOp = true,
        )
    }

    suspend fun cancelHubAccountLogin(creds: ConnectionCredentials): HubAccountsStateResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/login/cancel",
            "{}",
            longOp = true,
        )

    suspend fun updateHubAccountLabel(
        creds: ConnectionCredentials,
        account: String,
        label: String?,
    ): HubAccountsStateResponse {
        val payload = buildJsonObject {
            put("account", JsonPrimitive(account))
            if (label != null) put("label", JsonPrimitive(label))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/label",
            payload.toString(),
        )
    }

    suspend fun removeHubAccount(
        creds: ConnectionCredentials,
        account: String,
    ): HubAccountsStateResponse {
        val payload = buildJsonObject {
            put("account", JsonPrimitive(account))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/hub/accounts/remove",
            payload.toString(),
        )
    }

    // --- Milestone 2: Linked Environments Cross-Host Handoff ---

    suspend fun exportThreadHandoff(
        creds: ConnectionCredentials,
        threadId: String,
        includeGit: Boolean = true,
        includeUncommitted: Boolean = true,
    ): ThreadHandoffBundleDto {
        val payload = buildJsonObject {
            put("includeGit", JsonPrimitive(includeGit))
            put("includeUncommitted", JsonPrimitive(includeUncommitted))
        }
        val resp: ThreadHandoffExportResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/threads/${enc(threadId)}/handoff/export",
            payload.toString(),
            longOp = true,
        )
        return resp.bundle
    }

    suspend fun matchHandoffProjects(
        creds: ConnectionCredentials,
        remoteOriginUrl: String? = null,
        repoFingerprint: String? = null,
        projectName: String? = null,
    ): List<HandoffProjectMatchCandidateDto> {
        val payload = buildJsonObject {
            if (!remoteOriginUrl.isNullOrBlank()) put("remoteOriginUrl", JsonPrimitive(remoteOriginUrl))
            if (!repoFingerprint.isNullOrBlank()) put("repoFingerprint", JsonPrimitive(repoFingerprint))
            if (!projectName.isNullOrBlank()) put("projectName", JsonPrimitive(projectName))
        }
        val resp: HandoffProjectMatchResponse = request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/handoff/match",
            payload.toString(),
        )
        return resp.candidates
    }

    suspend fun importThreadHandoff(
        creds: ConnectionCredentials,
        bundle: ThreadHandoffBundleDto,
        targetProjectId: String? = null,
        workspaceMode: String = "new_worktree",
        channelId: String? = null,
        title: String? = null,
        applyGitChanges: Boolean = true,
    ): ThreadHandoffImportResultDto {
        val bundleElem = KeyCodeJson.instance.encodeToJsonElement(ThreadHandoffBundleDto.serializer(), bundle)
        val payload = buildJsonObject {
            put("bundle", bundleElem)
            if (!targetProjectId.isNullOrBlank()) put("targetProjectId", JsonPrimitive(targetProjectId))
            put("workspaceMode", JsonPrimitive(workspaceMode))
            if (!channelId.isNullOrBlank()) put("channelId", JsonPrimitive(channelId))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
            put("applyGitChanges", JsonPrimitive(applyGitChanges))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/handoff/import",
            payload.toString(),
            longOp = true,
        )
    }

    // --- Milestone 3: Trusted Device Approval Join & Device Management ---

    suspend fun requestDeviceJoin(
        baseUrl: String,
        deviceLabel: String,
        clientPlatform: String = "Android",
    ): DeviceJoinCreateResponse {
        val body = buildJsonObject {
            put("deviceLabel", JsonPrimitive(deviceLabel.trim().ifBlank { "Android" }))
            put("clientPlatform", JsonPrimitive(clientPlatform.trim().ifBlank { "Android" }))
        }
        return request(baseUrl, null, "POST", "/api/pair/request", body.toString())
    }

    suspend fun pollDeviceJoin(
        baseUrl: String,
        requestId: String,
        pollSecret: String,
    ): DeviceJoinPollResponse {
        val body = buildJsonObject {
            put("pollSecret", JsonPrimitive(pollSecret))
        }
        return request(baseUrl, null, "POST", "/api/pair/request/${enc(requestId)}/poll", body.toString(), fastRead = true)
    }

    suspend fun listDevices(creds: ConnectionCredentials): DevicesListResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/devices", fastRead = true)

    suspend fun approveDeviceJoin(
        creds: ConnectionCredentials,
        requestId: String,
        label: String? = null,
    ): DeviceJoinApproveResponse {
        val body = buildJsonObject {
            if (!label.isNullOrBlank()) put("label", JsonPrimitive(label.trim()))
        }
        return request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/devices/join-requests/${enc(requestId)}/approve",
            body.toString(),
        )
    }

    suspend fun denyDeviceJoin(
        creds: ConnectionCredentials,
        requestId: String,
    ): DeviceJoinDenyResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "POST",
            "/api/devices/join-requests/${enc(requestId)}/deny",
            "{}",
        )

    suspend fun revokeDevice(
        creds: ConnectionCredentials,
        deviceId: String,
    ): DeviceRevokeResponse =
        request(
            creds.baseUrl,
            creds.accessToken,
            "DELETE",
            "/api/devices/${enc(deviceId)}",
        )

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
