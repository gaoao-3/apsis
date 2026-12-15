package dev.keycode.app.ui.components

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder

@Serializable
data class PreviewHistoryEntry(
    val url: String,
    val title: String = "",
    val visitedAtMs: Long = 0L,
)

data class PreviewConsoleEntry(
    val id: Long,
    val level: String, // "log" | "warn" | "error" | "network"
    val message: String,
    val source: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

data class PickedElementInfo(
    val tag: String,
    val id: String = "",
    val classes: String = "",
    val selector: String = "",
    val text: String = "",
    val rect: String = "",
    val styles: String = "",
    val htmlSnippet: String = "",
)

private val LOOPBACK_PREFIX_RE = Regex("^(?:localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0|\\[::1?])(?::|/|$)", RegexOption.IGNORE_CASE)
private val SCHEME_WITH_AUTHORITY_RE = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
private val EXPLICIT_SCHEME_RE = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
private val BARE_HOST_PORT_RE = Regex("^[^/?#:@]+:\\d+(?:[/?#]|$)")
private val BLOCKED_SCHEMES = setOf("javascript", "data", "file", "blob", "about", "chrome", "mailto", "tel", "sms", "ftp", "ssh", "view-source")
private val IPV4_PREFIX_RE = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?(?:/|\\?|#|$)")
private val BARE_DOMAIN_RE = Regex("^[^\\s/?#:@]+\\.[^\\s/?#:@]+(?::\\d+)?(?:/|\\?|#|$)")
private val PROXY_PATH_RE = Regex("^/api/preview/proxy/(\\d+)(/.*)?$")
private val LOCAL_PREVIEW_URL_RE = Regex(
    "https?://(?:localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0):(\\d{4,5})(?:/[^\\s\"'<>`\\)\\]）】，。；;]*)?",
    RegexOption.IGNORE_CASE,
)
/** 常见本机代理、数据库、LLM 中转与 KeyCode Daemon 自身端口：禁止被聊天自动预览小窗误抓取。 */
private val IGNORED_AUTO_PREVIEW_PORTS = setOf(
    1080, 1081, 1087, 1088, 1089, 2080,
    3425, 3888, // 本地 API 中转 / KeyCode Daemon 默认端口
    5432, 6379, // PostgreSQL / Redis
    7890, 7891, 7892, 7893, // Clash / Mihomo 代理端口
    9050, 9090, 10808, 10809, // Tor / Clash UI / v2ray
    11434, // Ollama
    20170, 20171, 20172, // v2rayA
    27017, // MongoDB
)
private val NON_PREVIEW_PATH_PREFIXES = listOf("/api/preview/proxy/", "/api/", "/v1/", "/mcp")

/**
 * 从 Agent 回复或终端输出中提取本机开发服务器 URL（`localhost:5173`、`127.0.0.1:3000` 等），
 * 供聊天页自动弹出迷你预览小窗或终端一键打开预览。
 * 自动过滤代理/基础设施/Daemon 自身端口以及 API/反代路径，避免误弹错误小窗。
 */
internal fun extractLocalPreviewUrls(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val seen = LinkedHashSet<String>()
    LOCAL_PREVIEW_URL_RE.findAll(text).forEach { m ->
        val port = m.groupValues[1].toIntOrNull() ?: return@forEach
        if (port !in 1024..65535 || port in IGNORED_AUTO_PREVIEW_PORTS) return@forEach
        val cleaned = m.value
            .trimEnd('.', ',', ';', ':', ')', ']', '>', '`', '"', '\'')
            .replace(Regex("^(https?://)(?:127\\.0\\.0\\.1|0\\.0\\.0\\.0):", RegexOption.IGNORE_CASE), "$1localhost:")
        val path = runCatching { URI(cleaned).rawPath.orEmpty().lowercase() }.getOrDefault("")
        if (NON_PREVIEW_PATH_PREFIXES.any { path.startsWith(it) }) return@forEach
        seen.add(cleaned)
    }
    return seen.toList()
}

/**
 * 智能解析浏览器地址栏输入（参考 t3code resolveAddressBarInput）：
 * - `localhost:5173` / `127.0.0.1:3000/app` → `http://...`
 * - `192.168.1.10:8080` → `http://...`
 * - `example.com/docs` → `https://...`
 * - 带空格或纯关键词 → 搜索引擎查询 URL
 */
internal fun resolvePreviewAddressInput(
    rawInput: String,
    searchUrlTemplate: String = "https://www.google.com/search?q=%s",
): String {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return ""
    // 兼容中文输入法在地址栏误键入的全角句号/冒号（如 localhost：5173、example。com）
    val urlCandidate = if (!trimmed.any { it.isWhitespace() }) {
        trimmed.replace('。', '.').replace('：', ':')
    } else {
        trimmed
    }
    if (SCHEME_WITH_AUTHORITY_RE.containsMatchIn(urlCandidate)) {
        val lower = urlCandidate.lowercase()
        return if (lower.startsWith("http://") || lower.startsWith("https://")) urlCandidate else ""
    }
    if (!urlCandidate.any { it.isWhitespace() }) {
        val scheme = EXPLICIT_SCHEME_RE.find(urlCandidate)?.groupValues?.get(1)?.lowercase()
        if (scheme != null && scheme in BLOCKED_SCHEMES && !BARE_HOST_PORT_RE.containsMatchIn(urlCandidate)) {
            return ""
        }
        if (LOOPBACK_PREFIX_RE.containsMatchIn(urlCandidate) || IPV4_PREFIX_RE.containsMatchIn(urlCandidate)) {
            return "http://$urlCandidate"
        }
        if (BARE_DOMAIN_RE.containsMatchIn(urlCandidate)) {
            return "https://$urlCandidate"
        }
    }
    val encoded = URLEncoder.encode(trimmed, "UTF-8")
    return searchUrlTemplate.replace("%s", encoded)
}

internal fun isLoopbackHostname(host: String?): Boolean {
    val h = host?.trim()?.lowercase()?.trim('[', ']') ?: return false
    return h == "localhost" || h == "127.0.0.1" || h == "0.0.0.0" || h == "::1"
}

/**
 * 将用户可见 URL 转为 WebView 实际加载 URL：
 * 若目标是宿主机本地回环端口（`http://localhost:5173/...`），自动经由 daemon 反向代理转发，
 * 使手机通过 Tailscale / 局域网也能零配置直接打开宿主机 Dev Server。
 */
internal fun toWebViewLoadUrl(
    displayUrl: String,
    daemonBaseUrl: String?,
    accessToken: String?,
): String {
    val base = daemonBaseUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return displayUrl
    val parsed = runCatching { URI(displayUrl) }.getOrNull() ?: return displayUrl
    val scheme = parsed.scheme?.lowercase() ?: return displayUrl
    if (scheme != "http" && scheme != "https") return displayUrl
    if (!isLoopbackHostname(parsed.host)) return displayUrl
    val port = parsed.port
    if (port !in 1024..65535) return displayUrl

    val rawPath = parsed.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
    // 防止反代自套娃：已经是 `/api/preview/proxy/...` 路径，或目标端口就是 daemon 自身端口（如 adb reverse 127.0.0.1:3888）时直接原样加载
    if (rawPath.startsWith("/api/preview/proxy/")) return displayUrl
    val baseUri = runCatching { URI(base) }.getOrNull()
    val daemonPort = baseUri?.port?.takeIf { it > 0 }
        ?: when (baseUri?.scheme?.lowercase()) {
            "https" -> 443
            "http" -> 80
            else -> -1
        }
    if (baseUri != null && isLoopbackHostname(baseUri.host) && port == daemonPort) {
        return displayUrl
    }

    val existingQuery = parsed.rawQuery?.takeIf { it.isNotEmpty() }
    val tokenParam = accessToken?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "token=${URLEncoder.encode(it, "UTF-8")}" }
    val query = listOfNotNull(existingQuery, tokenParam).joinToString("&")
    val fragment = parsed.rawFragment?.takeIf { it.isNotEmpty() }?.let { "#$it" } ?: ""
    return buildString {
        append(base)
        append("/api/preview/proxy/")
        append(port)
        append(rawPath)
        if (query.isNotEmpty()) {
            append('?')
            append(query)
        }
        append(fragment)
    }
}

/**
 * 将 WebView 实际 URL 还原为干净的地址栏显示 URL：
 * 把 `<daemon>/api/preview/proxy/5173/dashboard?a=1&token=xxx` 还原成 `http://localhost:5173/dashboard?a=1`，
 * 既直观又避免在界面暴露访问令牌。
 */
internal fun fromWebViewUrlToDisplayUrl(
    actualUrl: String,
    daemonBaseUrl: String?,
): String {
    val parsed = runCatching { URI(actualUrl) }.getOrNull() ?: return actualUrl
    val path = parsed.rawPath ?: return actualUrl
    val match = PROXY_PATH_RE.matchEntire(path) ?: return actualUrl
    if (!daemonBaseUrl.isNullOrBlank()) {
        val baseUri = runCatching { URI(daemonBaseUrl.trim()) }.getOrNull()
        if (baseUri != null && !baseUri.host.equals(parsed.host, ignoreCase = true)) {
            return actualUrl
        }
    }
    val port = match.groupValues[1]
    val subPath = match.groupValues[2].ifEmpty { "/" }
    val filteredQuery = parsed.rawQuery
        ?.split('&')
        ?.filter { part -> part.isNotEmpty() && !part.startsWith("token=") }
        ?.joinToString("&")
        .orEmpty()
    val fragment = parsed.rawFragment?.takeIf { it.isNotEmpty() }?.let { "#$it" } ?: ""
    return buildString {
        append("http://localhost:")
        append(port)
        append(subPath)
        if (filteredQuery.isNotEmpty()) {
            append('?')
            append(filteredQuery)
        }
        append(fragment)
    }
}

internal fun formatPickedElementPrompt(
    pageUrl: String,
    element: PickedElementInfo,
    userNote: String = "",
): String = buildString {
    if (userNote.isNotBlank()) {
        appendLine(userNote.trim())
        appendLine()
    }
    appendLine("我在内置浏览器中拾取了以下页面元素：")
    if (pageUrl.isNotBlank()) appendLine("- 页面：`$pageUrl`")
    appendLine("- 选择器：`${element.selector.ifBlank { element.tag }}`")
    if (element.rect.isNotBlank()) appendLine("- 位置尺寸：${element.rect}")
    if (element.text.isNotBlank()) appendLine("- 文本：\"${element.text.take(140)}\"")
    if (element.styles.isNotBlank()) appendLine("- 计算样式：`${element.styles}`")
    if (element.htmlSnippet.isNotBlank()) {
        appendLine("```html")
        appendLine(element.htmlSnippet.take(400))
        append("```")
    }
}.trimEnd()

internal fun formatConsoleLogsPrompt(
    pageUrl: String,
    entries: List<PreviewConsoleEntry>,
): String = buildString {
    appendLine("我在内置浏览器中捕获到以下控制台/网络日志，请帮我排查修复：")
    if (pageUrl.isNotBlank()) appendLine("- 页面：`$pageUrl`")
    appendLine("```text")
    entries.takeLast(20).forEach { e ->
        val lvl = e.level.uppercase()
        val src = if (e.source.isNotBlank()) " (${e.source})" else ""
        appendLine("[$lvl] ${e.message}$src")
    }
    append("```")
}

internal object PreviewBrowserHistoryStore {
    private const val PREFS_NAME = "apsis_preview_browser"
    private const val KEY_HISTORY = "recent_urls_v1"
    private const val MAX_ITEMS = 16
    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): List<PreviewHistoryEntry> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HISTORY, null)
            ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(PreviewHistoryEntry.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    fun record(context: Context, url: String, title: String): List<PreviewHistoryEntry> {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return load(context)
        val current = load(context).filterNot { it.url == cleanUrl }
        val next = (listOf(
            PreviewHistoryEntry(
                url = cleanUrl,
                title = title.trim().take(80),
                visitedAtMs = System.currentTimeMillis(),
            ),
        ) + current).take(MAX_ITEMS)
        save(context, next)
        return next
    }

    fun remove(context: Context, url: String): List<PreviewHistoryEntry> {
        val next = load(context).filterNot { it.url == url }
        save(context, next)
        return next
    }

    private fun save(context: Context, entries: List<PreviewHistoryEntry>) {
        val encoded = runCatching {
            json.encodeToString(ListSerializer(PreviewHistoryEntry.serializer()), entries)
        }.getOrNull() ?: return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, encoded)
            .apply()
    }
}
