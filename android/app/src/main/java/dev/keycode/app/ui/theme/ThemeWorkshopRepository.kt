package dev.keycode.app.ui.theme

import androidx.compose.runtime.Immutable
import dev.keycode.app.data.ConnectionCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

enum class WorkshopSourceKind(val label: String) {
    HOST("宿主机工坊"),
    FEED("在线订阅源"),
}

@Immutable
data class WorkshopThemeItem(
    val id: String,
    val fileName: String,
    val name: String,
    val englishName: String = "",
    val author: String = "Local",
    val description: String = "",
    val layoutArchetype: String = "FOLIO_STAGE",
    val isDualMode: Boolean = false,
    val isPolyglotPng: Boolean = false,
    val hasBubbleCrest: Boolean = false,
    val hasLayoutDsl: Boolean = false,
    val hasWatermark: Boolean = false,
    val schemaVersion: Int = 3,
    val iconCount: Int = 0,
    val paletteSwatches: List<Long> = emptyList(),
    val darkPaletteSwatches: List<Long> = emptyList(),
    val fileSizeBytes: Long = 0L,
    val updatedAt: String = "",
    val coverUrl: String? = null,
    val darkCoverUrl: String? = null,
    val downloadUrl: String,
    val sourceKind: WorkshopSourceKind = WorkshopSourceKind.HOST,
    val sourceLabel: String = "宿主机",
    val requiresHostAuth: Boolean = false,
) {
    val resolvedLayout: ThemePackLayoutArchetype
        get() = ThemePackLayoutArchetype.fromKey(layoutArchetype)
}

@Immutable
data class HostThemeShelfResponse(
    val dir: String,
    val themes: List<WorkshopThemeItem>,
)

object ThemeWorkshopRepository {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 解析 `apsis://theme?url=...` 或 `keycode://theme?url=...` 一键导入深链。
     */
    fun extractDeepLinkThemeUrl(rawUri: String?): String? {
        val clean = rawUri?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val lower = clean.lowercase()
        if (!lower.startsWith("apsis://theme") && !lower.startsWith("keycode://theme")) {
            return null
        }
        val query = clean.substringAfter('?', "")
        if (query.isEmpty()) return null
        val target = query.split('&')
            .asSequence()
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = part.substring(0, idx)
                val v = part.substring(idx + 1)
                if (k.equals("url", ignoreCase = true)) {
                    runCatching { URLDecoder.decode(v, "UTF-8") }.getOrNull()?.trim()
                } else {
                    null
                }
            }
            .firstOrNull()
            .orEmpty()
        if (target.startsWith("http://", ignoreCase = true) ||
            target.startsWith("https://", ignoreCase = true)
        ) {
            return target
        }
        return null
    }

    /**
     * 判断剪贴板文本是否为可直接一键导入的 Apsis 主题包直链。
     */
    fun looksLikeThemeUrl(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean.contains('\n') || clean.contains(' ')) return null
        val lower = clean.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val matched = pathOnly.endsWith(".apsis-theme.zip") ||
            pathOnly.endsWith(".apsis-theme.png") ||
            pathOnly.endsWith(".zip") ||
            pathOnly.contains("/api/themes/") && pathOnly.endsWith("/download")
        return if (matched) clean else null
    }

    suspend fun fetchHostThemes(
        creds: ConnectionCredentials,
        httpClient: OkHttpClient,
    ): Result<HostThemeShelfResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val base = creds.baseUrl.trimEnd('/')
            val req = Request.Builder()
                .url("$base/api/themes")
                .header("Authorization", "Bearer ${creds.accessToken}")
                .get()
                .build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("拉取宿主机主题库失败（HTTP ${resp.code}）")
                }
                resp.body?.string().orEmpty()
            }
            parseHostThemeShelfJson(bodyStr, baseUrl = base)
        }
    }

    suspend fun uploadThemeToHost(
        creds: ConnectionCredentials,
        httpClient: OkHttpClient,
        fileName: String,
        bytes: ByteArray,
    ): Result<WorkshopThemeItem> = withContext(Dispatchers.IO) {
        runCatching {
            val base = creds.baseUrl.trimEnd('/')
            val req = Request.Builder()
                .url("$base/api/themes/upload")
                .header("Authorization", "Bearer ${creds.accessToken}")
                .header("X-Theme-Filename", fileName)
                .post(bytes.toRequestBody("application/zip".toMediaType()))
                .build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        (json.parseToJsonElement(text).jsonObject["error"] as? JsonPrimitive)?.contentOrNull
                    }.getOrNull()
                    error(errMsg ?: "上传主题包失败（HTTP ${resp.code}）")
                }
                text
            }
            val root = json.parseToJsonElement(bodyStr).jsonObject
            val themeObj = root["theme"]?.jsonObject ?: error("宿主机返回格式异常")
            parseWorkshopItemObject(
                obj = themeObj,
                baseUrl = base,
                sourceKind = WorkshopSourceKind.HOST,
                sourceLabel = "宿主机",
                requiresHostAuth = true,
            ) ?: error("解析上传结果失败")
        }
    }

    suspend fun deleteHostTheme(
        creds: ConnectionCredentials,
        httpClient: OkHttpClient,
        fileName: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = creds.baseUrl.trimEnd('/')
            val encoded = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
            val req = Request.Builder()
                .url("$base/api/themes/$encoded")
                .header("Authorization", "Bearer ${creds.accessToken}")
                .delete()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("删除宿主机主题失败（HTTP ${resp.code}）")
                }
            }
        }
    }

    suspend fun fetchOnlineCatalog(
        feedUrl: String,
        httpClient: OkHttpClient,
    ): Result<Pair<String, List<WorkshopThemeItem>>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = feedUrl.trim()
            val req = Request.Builder().url(clean).get().build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("订阅源拉取失败（HTTP ${resp.code}）")
                resp.body?.string().orEmpty()
            }
            parseOnlineCatalogJson(bodyStr, feedUrl = clean)
        }
    }

    internal fun parseHostThemeShelfJson(raw: String, baseUrl: String): HostThemeShelfResponse {
        val root = json.parseToJsonElement(raw).jsonObject
        val dir = (root["dir"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val arr = root["themes"] as? JsonArray ?: JsonArray(emptyList())
        val items = arr.mapNotNull { el ->
            (el as? JsonObject)?.let {
                parseWorkshopItemObject(
                    obj = it,
                    baseUrl = baseUrl.trimEnd('/'),
                    sourceKind = WorkshopSourceKind.HOST,
                    sourceLabel = "宿主机",
                    requiresHostAuth = true,
                )
            }
        }
        return HostThemeShelfResponse(dir = dir, themes = items)
    }

    internal fun parseOnlineCatalogJson(
        raw: String,
        feedUrl: String,
    ): Pair<String, List<WorkshopThemeItem>> {
        val el = json.parseToJsonElement(raw)
        val fallbackHost = runCatching { URI(feedUrl).host }.getOrNull().orEmpty().ifBlank { "在线工坊" }
        val baseUrl = feedUrl.substringBeforeLast('/', "")
        val (feedName, arr) = when (el) {
            is JsonObject -> {
                val title = (el["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallbackHost
                val list = (el["themes"] ?: el["packs"] ?: el["items"]) as? JsonArray ?: JsonArray(emptyList())
                title to list
            }
            is JsonArray -> fallbackHost to el
            else -> fallbackHost to JsonArray(emptyList())
        }
        val items = arr.mapNotNull { itemEl ->
            (itemEl as? JsonObject)?.let {
                parseWorkshopItemObject(
                    obj = it,
                    baseUrl = baseUrl,
                    sourceKind = WorkshopSourceKind.FEED,
                    sourceLabel = feedName,
                    requiresHostAuth = false,
                )
            }
        }
        return feedName to items
    }

    private fun parseWorkshopItemObject(
        obj: JsonObject,
        baseUrl: String,
        sourceKind: WorkshopSourceKind,
        sourceLabel: String,
        requiresHostAuth: Boolean,
    ): WorkshopThemeItem? {
        fun str(vararg keys: String): String = keys.firstNotNullOfOrNull { k ->
            (obj[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

        fun resolveUrl(raw: String): String? {
            if (raw.isBlank()) return null
            if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                return raw
            }
            if (baseUrl.isBlank()) return null
            return if (raw.startsWith("/")) "${baseUrl.trimEnd('/')}$raw" else "${baseUrl.trimEnd('/')}/$raw"
        }

        val downloadUrl = resolveUrl(str("downloadUrl", "url", "zipUrl")) ?: return null
        val fileName = str("fileName").ifBlank {
            downloadUrl.substringAfterLast('/').substringBefore('?').ifBlank { "theme.apsis-theme.zip" }
        }
        val id = str("id").ifBlank { fileName.removeSuffix(".apsis-theme.zip").removeSuffix(".zip").removeSuffix(".png") }
        val name = str("name", "title").ifBlank { id }

        fun parseSwatches(el: JsonElement?): List<Long> =
            (el as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::parseHexColor) }.orEmpty()

        return WorkshopThemeItem(
            id = id,
            fileName = fileName,
            name = name,
            englishName = str("englishName"),
            author = str("author").ifBlank { sourceLabel },
            description = str("description", "desc"),
            layoutArchetype = str("layoutArchetype", "layout").ifBlank { "FOLIO_STAGE" },
            isDualMode = (obj["isDualMode"] as? JsonPrimitive)?.booleanOrNull ?: false,
            isPolyglotPng = (obj["isPolyglotPng"] as? JsonPrimitive)?.booleanOrNull ?: false,
            hasBubbleCrest = (obj["hasBubbleCrest"] as? JsonPrimitive)?.booleanOrNull ?: false,
            hasLayoutDsl = (obj["hasLayoutDsl"] as? JsonPrimitive)?.booleanOrNull ?: false,
            hasWatermark = (obj["hasWatermark"] as? JsonPrimitive)?.booleanOrNull ?: false,
            schemaVersion = (obj["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: 3,
            iconCount = (obj["iconCount"] as? JsonPrimitive)?.intOrNull ?: 0,
            paletteSwatches = parseSwatches(obj["paletteSwatches"] ?: obj["colors"]),
            darkPaletteSwatches = parseSwatches(obj["darkPaletteSwatches"]),
            fileSizeBytes = (obj["fileSize"] as? JsonPrimitive)?.longOrNull
                ?: (obj["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
            updatedAt = str("updatedAt"),
            coverUrl = resolveUrl(str("coverUrl", "cover", "previewUrl")),
            darkCoverUrl = resolveUrl(str("darkCoverUrl", "darkCover")),
            downloadUrl = downloadUrl,
            sourceKind = sourceKind,
            sourceLabel = sourceLabel,
            requiresHostAuth = requiresHostAuth,
        )
    }

    /** 判断远端主题包更新时间是否显著新于手机端本地已安装副本（>3s 视为有新版可一键更新）。 */
    fun isRemoteThemeNewer(remoteUpdatedAtIso: String, localInstalledAtMillis: Long): Boolean {
        if (remoteUpdatedAtIso.isBlank() || localInstalledAtMillis <= 0L) return false
        val remoteMillis = runCatching { java.time.Instant.parse(remoteUpdatedAtIso.trim()).toEpochMilli() }.getOrNull()
            ?: return false
        return remoteMillis > localInstalledAtMillis + 3_000L
    }
}
