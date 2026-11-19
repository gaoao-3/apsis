package dev.keycode.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
import java.net.Proxy
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, override val message: String) : IOException(message)


/** 打开会话时先要的最近消息条数（服务端默认一页的上限是 200）。 */
const val DEFAULT_DETAIL_MESSAGE_LIMIT = 60
/** 上滚翻历史时每次补的条数。 */
const val OLDER_MESSAGES_PAGE_SIZE = 40
object KeyCodeJson {
    val instance = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
}

class KeyCodeApi {
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun probeHealth(baseUrl: String): HealthResponse =
        request(baseUrl, null, "GET", "/health")

    suspend fun exchangePair(
        baseUrl: String,
        code: String,
        deviceLabel: String,
    ): PairExchangeResponse {
        val body = buildJsonObject {
            put("code", JsonPrimitive(code))
            put("deviceLabel", JsonPrimitive(deviceLabel))
        }
        return request(baseUrl, null, "POST", "/api/pair/exchange", body.toString())
    }

    suspend fun bootstrap(creds: ConnectionCredentials, archived: Boolean = false): BootstrapResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/bootstrap${if (archived) "?archived=1" else ""}")

    suspend fun refreshCatalog(creds: ConnectionCredentials): CatalogResponse =
        request(creds.baseUrl, creds.accessToken, "POST", "/api/catalog/refresh", "{}")

    suspend fun browseHostFolders(creds: ConnectionCredentials, path: String?): BrowseFoldersResponse {
        val q = if (path.isNullOrBlank()) "" else "?path=${enc(path)}"
        return request(creds.baseUrl, creds.accessToken, "GET", "/api/fs/browse$q")
    }

    suspend fun createProject(creds: ConnectionCredentials, rootPath: String, name: String? = null): ProjectRecord {
        val body = buildJsonObject {
            put("rootPath", JsonPrimitive(rootPath))
            if (!name.isNullOrBlank()) put("name", JsonPrimitive(name))
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/projects", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ProjectRecord.serializer(), obj["project"]!!)
    }

    suspend fun deleteProject(creds: ConnectionCredentials, projectId: String) {
        requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/projects/$projectId")
    }

    suspend fun getHostStatus(creds: ConnectionCredentials): HostStatusResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/host/status")

    suspend fun getUsage(creds: ConnectionCredentials, days: Int = 30): UsageResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/usage?days=$days")

    suspend fun createThread(
        creds: ConnectionCredentials,
        projectId: String? = null,
        title: String? = null,
        cwd: String? = null,
        createWorktreeBranch: String? = null,
        provider: String? = null,
        modelId: String? = null,
        thinkingLevel: String = "medium",
        engine: String = "pi",
        agyAccount: String? = null,
    ): ThreadSummary {
        val body = buildJsonObject {
            if (!projectId.isNullOrBlank()) put("projectId", JsonPrimitive(projectId))
            if (!title.isNullOrBlank()) put("title", JsonPrimitive(title))
            if (!cwd.isNullOrBlank()) put("cwd", JsonPrimitive(cwd))
            if (!createWorktreeBranch.isNullOrBlank()) {
                put("createWorktreeBranch", JsonPrimitive(createWorktreeBranch))
            }
            if (!provider.isNullOrBlank()) put("provider", JsonPrimitive(provider))
            if (!modelId.isNullOrBlank()) put("modelId", JsonPrimitive(modelId))
            put("thinkingLevel", JsonPrimitive(thinkingLevel))
            if (engine != "pi") put("engine", JsonPrimitive(engine))
            if (!agyAccount.isNullOrBlank()) put("agyAccount", JsonPrimitive(agyAccount))
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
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
    ): ThreadSummary {
        val body = buildJsonObject {
            if (title != null) put("title", JsonPrimitive(title))
            if (pinned != null) put("pinned", JsonPrimitive(pinned))
            if (archived != null) put("archived", JsonPrimitive(archived))
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "PATCH", "/api/threads/$threadId", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
    }

    suspend fun deleteThread(creds: ConnectionCredentials, threadId: String) {
        requestRaw(creds.baseUrl, creds.accessToken, "DELETE", "/api/threads/$threadId")
    }

    suspend fun sendMessage(
        creds: ConnectionCredentials,
        threadId: String,
        text: String,
        mode: String = "auto",
        attachmentIds: List<String> = emptyList(),
    ) {
        val body = buildJsonObject {
            put("text", JsonPrimitive(text))
            put("mode", JsonPrimitive(mode))
            if (attachmentIds.isNotEmpty()) {
                put("attachmentIds", buildJsonArray { attachmentIds.forEach { add(JsonPrimitive(it)) } })
            }
        }
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/messages", body.toString())
    }

    suspend fun abortThread(creds: ConnectionCredentials, threadId: String) {
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/abort", "{}")
    }

    suspend fun compactThread(creds: ConnectionCredentials, threadId: String) {
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/compact", "{}")
    }

    suspend fun clearThreadContext(creds: ConnectionCredentials, threadId: String) {
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/clear", "{}")
    }

    suspend fun fetchAgyAccounts(creds: ConnectionCredentials): List<AgyAccountInfo> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/accounts")
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(AgyAccountInfo.serializer()),
            obj["accounts"] ?: JsonArray(emptyList()),
        )
    }

    suspend fun fetchAgyModels(creds: ConnectionCredentials, force: Boolean = false): List<AgyModelInfo> {
        val path = if (force) "/api/antigravity/models?force=1" else "/api/antigravity/models"
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", path)
        return KeyCodeJson.instance
            .decodeFromString(AgyModelsResponse.serializer(), raw)
            .models
    }

    suspend fun fetchAgyModes(creds: ConnectionCredentials): List<AgyModeInfo> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/antigravity/modes")
        return KeyCodeJson.instance
            .decodeFromString(AgyModesResponse.serializer(), raw)
            .modes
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
        return KeyCodeJson.instance.parseToJsonElement(raw).jsonObject["modeId"]
            ?.jsonPrimitive?.content ?: modeId
    }

    suspend fun switchEngine(
        creds: ConnectionCredentials,
        threadId: String,
        engine: String,
        agyAccount: String?,
        carryHistory: Boolean = true,
    ): ThreadSummary {
        val body =
            buildJsonObject {
                put("engine", JsonPrimitive(engine))
                if (agyAccount != null) put("agyAccount", JsonPrimitive(agyAccount))
                put("carryHistory", JsonPrimitive(carryHistory))
            }
        val raw =
            requestRaw(
                creds.baseUrl,
                creds.accessToken,
                "POST",
                "/api/threads/$threadId/engine",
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
        return KeyCodeJson.instance.parseToJsonElement(raw).jsonObject["policy"]
            ?.jsonPrimitive?.content ?: policy
    }

    suspend fun updateModelAndThinking(
        creds: ConnectionCredentials,
        threadId: String,
        provider: String? = null,
        modelId: String? = null,
        thinkingLevel: String? = null,
    ): List<String> {
        val body = buildJsonObject {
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
        val arr = obj["availableThinkingLevels"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    suspend fun respondUiRequest(
        creds: ConnectionCredentials,
        threadId: String,
        requestId: String,
        value: String? = null,
        confirmed: Boolean? = null,
        cancelled: Boolean = false,
    ) {
        val body = buildJsonObject {
            put("requestId", JsonPrimitive(requestId))
            if (cancelled) put("cancelled", JsonPrimitive(true))
            if (confirmed != null) put("confirmed", JsonPrimitive(confirmed))
            if (value != null) put("value", JsonPrimitive(value))
        }
        requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/ui-response", body.toString())
    }

    suspend fun runBash(creds: ConnectionCredentials, threadId: String, command: String): BashResponse {
        val body = buildJsonObject { put("command", JsonPrimitive(command)) }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/bash", body.toString())
    }

    suspend fun getGitStatus(creds: ConnectionCredentials, threadId: String): GitStatusResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/status")

    suspend fun getGitDiff(creds: ConnectionCredentials, threadId: String): GitDiffResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/git/diff")

    suspend fun createWorktree(
        creds: ConnectionCredentials,
        threadId: String,
        branchName: String,
        baseRef: String? = null,
    ): ThreadSummary {
        val body = buildJsonObject {
            put("branchName", JsonPrimitive(branchName))
            if (!baseRef.isNullOrBlank()) put("baseRef", JsonPrimitive(baseRef))
        }
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/worktree", body.toString())
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        return KeyCodeJson.instance.decodeFromJsonElement(ThreadSummary.serializer(), obj["thread"]!!)
    }

    suspend fun commitGitChanges(
        creds: ConnectionCredentials,
        threadId: String,
        message: String,
        files: List<String> = emptyList(),
    ): GitCommitResponse {
        val body = buildJsonObject {
            put("message", JsonPrimitive(message))
            if (files.isNotEmpty()) {
                put("files", buildJsonArray { files.forEach { add(JsonPrimitive(it)) } })
            }
        }
        return request(creds.baseUrl, creds.accessToken, "POST", "/api/threads/$threadId/git/commit", body.toString())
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
    ): FilePreviewResponse =
        request(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/content?path=${enc(relPath)}")

    suspend fun searchWorkspaceFiles(
        creds: ConnectionCredentials,
        threadId: String,
        query: String,
    ): List<String> {
        val raw = requestRaw(creds.baseUrl, creds.accessToken, "GET", "/api/threads/$threadId/files/search?q=${enc(query)}")
        val obj = KeyCodeJson.instance.parseToJsonElement(raw).jsonObject
        val arr = obj["files"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    suspend fun uploadAttachment(
        creds: ConnectionCredentials,
        name: String,
        mimeType: String,
        dataBase64: String,
    ): AttachmentRef {
        val body = buildJsonObject {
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
    ): T {
        val raw = requestRaw(baseUrl, token, method, path, jsonBody)
        return KeyCodeJson.instance.decodeFromString(raw)
    }

    private suspend fun requestRaw(
        baseUrl: String,
        token: String?,
        method: String,
        path: String,
        jsonBody: String? = null,
    ): String = withContext(Dispatchers.IO) {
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
        val response = httpClient.newCall(builder.build()).execute()
        response.use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    KeyCodeJson.instance.parseToJsonElement(bodyStr)
                        .jsonObject["error"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: "请求失败 (${resp.code})"
                throw ApiException(resp.code, errMsg)
            }
            bodyStr
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
