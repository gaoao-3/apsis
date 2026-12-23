package dev.keycode.app.ui.screens

import dev.keycode.app.ApsisDeepLinkParser

internal enum class PairingParseSource {
    DEEP_LINK,
    TERMINAL_OUTPUT,
    URL_ONLY,
    CODE_ONLY,
    NONE,
}

internal data class ParsedPairingSnippet(
    val url: String? = null,
    val code: String? = null,
    val candidateUrls: List<String> = emptyList(),
    val source: PairingParseSource = PairingParseSource.NONE,
)

internal enum class PairingHintAction {
    NONE,
    ENABLE_TSNET,
    COPY_ADB_REVERSE,
}

internal data class PairingErrorHint(
    val title: String,
    val detail: String,
    val action: PairingHintAction = PairingHintAction.NONE,
)

internal object PairingInputHelper {
    const val DEFAULT_LOCAL_URL = "http://127.0.0.1:3888"
    const val CLI_SERVE_COMMAND = "node src/index.ts serve"
    const val CLI_PAIR_COMMAND = "node src/index.ts pair"
    const val CLI_PAIR_LABELED_COMMAND = "node src/index.ts pair --label \"我的手机\""
    const val CLI_ADB_REVERSE_COMMAND = "adb reverse tcp:3888 tcp:3888"

    private val DEEP_LINK_REGEX = Regex("""(?:apsis|keycode)://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val HTTP_URL_REGEX = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val TERMINAL_CODE_REGEX = Regex(
        """(?:配对码|pair(?:ing)?\s*code)\s*[:：]\s*([A-Za-z0-9_-]{6,32})""",
        RegexOption.IGNORE_CASE,
    )
    private val HOST_PORT_REGEX = Regex(
        """^((?:\d{1,3}\.){3}\d{1,3}|localhost|\[[0-9a-fA-F:]+\]|[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?):(\d{1,5})(/.*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val STANDALONE_CODE_REGEX = Regex("""^[A-Za-z0-9_-]{6,32}$""")
    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun normalizeHostUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("http://", ignoreCase = true) -> "http://${trimmed.substring(7)}"
            trimmed.startsWith("https://", ignoreCase = true) -> "https://${trimmed.substring(8)}"
            else -> "http://$trimmed"
        }
    }

    fun extractFromRawInput(raw: String): ParsedPairingSnippet {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ParsedPairingSnippet()

        val foundUrls = HTTP_URL_REGEX.findAll(trimmed)
            .map { cleanUrlCandidate(it.value) }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

        // 1. 优先识别任意位置包含的 apsis:// 或 keycode:// 配对深链
        for (match in DEEP_LINK_REGEX.findAll(trimmed)) {
            val candidateLink = match.value.trimEnd(',', ';', ')', ']', '。', '，', '；')
            val parsed = ApsisDeepLinkParser.parsePairingInput(candidateLink)
            if (parsed != null) {
                val primaryUrl = normalizeHostUrl(parsed.first)
                val candidates = (listOf(primaryUrl) + foundUrls)
                    .filter { it.isNotEmpty() }
                    .distinct()
                return ParsedPairingSnippet(
                    url = primaryUrl,
                    code = parsed.second.trim().uppercase(),
                    candidateUrls = candidates,
                    source = PairingParseSource.DEEP_LINK,
                )
            }
        }

        // 2. 识别 `node src/index.ts pair` 打印的多行终端输出
        val codeMatch = TERMINAL_CODE_REGEX.find(trimmed)
        if (codeMatch != null && foundUrls.isNotEmpty()) {
            val code = codeMatch.groupValues[1].trim().uppercase()
            return ParsedPairingSnippet(
                url = foundUrls.first(),
                code = code,
                candidateUrls = foundUrls,
                source = PairingParseSource.TERMINAL_OUTPUT,
            )
        }

        // 3. 单行裸 URL 或 host:port
        if (!trimmed.contains('\n') && !trimmed.contains('\r') && !trimmed.any { it.isWhitespace() }) {
            if (
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                val normalized = cleanUrlCandidate(trimmed)
                return if (normalized.isNotEmpty()) {
                    ParsedPairingSnippet(
                        url = normalized,
                        candidateUrls = listOf(normalized),
                        source = PairingParseSource.URL_ONLY,
                    )
                } else {
                    ParsedPairingSnippet()
                }
            }
            val hostPortMatch = HOST_PORT_REGEX.matchEntire(trimmed)
            if (hostPortMatch != null) {
                val port = hostPortMatch.groupValues[2].toIntOrNull()
                if (port != null && port in 1..65535) {
                    val normalized = normalizeHostUrl(trimmed)
                    return ParsedPairingSnippet(
                        url = normalized,
                        candidateUrls = listOf(normalized),
                        source = PairingParseSource.URL_ONLY,
                    )
                }
            }
            // 4. 单独的 6~32 位配对码（不含 . 与 :）
            if (STANDALONE_CODE_REGEX.matches(trimmed)) {
                return ParsedPairingSnippet(
                    code = trimmed.uppercase(),
                    source = PairingParseSource.CODE_ONLY,
                )
            }
        }

        return ParsedPairingSnippet()
    }

    fun extractHost(url: String): String {
        val normalized = normalizeHostUrl(url)
        if (normalized.isEmpty()) return ""
        val afterScheme = normalized.substringAfter("://", normalized)
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        if (authority.isEmpty()) return ""
        return if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx > 0) authority.substring(0, closeIdx + 1).lowercase() else authority.lowercase()
        } else {
            authority.substringBefore(':').lowercase()
        }
    }

    fun isTailscaleAddress(url: String): Boolean {
        val host = extractHost(url)
        if (host.isEmpty()) return false
        if (host.endsWith(".ts.net")) return true
        val octets = parseIpv4Octets(host) ?: return false
        return octets[0] == 100 && octets[1] in 64..127
    }

    fun isLoopbackAddress(url: String): Boolean {
        val host = extractHost(url)
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }

    fun detectChannelBadge(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        if (isTailscaleAddress(trimmed)) return "Tailscale"
        if (isLoopbackAddress(trimmed)) return "USB / 本机"
        if (trimmed.startsWith("https://", ignoreCase = true)) return "HTTPS"
        val host = extractHost(trimmed)
        val octets = parseIpv4Octets(host)
        if (octets != null) {
            val isPrivateLan =
                octets[0] == 10 ||
                    (octets[0] == 172 && octets[1] in 16..31) ||
                    (octets[0] == 192 && octets[1] == 168)
            if (isPrivateLan) return "局域网"
        }
        return null
    }

    fun buildErrorHint(
        url: String,
        errorMessage: String?,
        tsnetEnabled: Boolean,
        tsnetReady: Boolean,
    ): PairingErrorHint? {
        val msg = errorMessage?.trim().orEmpty()
        if (msg.isEmpty()) return null
        val lower = msg.lowercase()

        if (
            lower.contains("401") ||
            lower.contains("400") ||
            lower.contains("invalid") ||
            lower.contains("expired") ||
            msg.contains("过期") ||
            msg.contains("无效")
        ) {
            return PairingErrorHint(
                title = "配对码可能已失效",
                detail = "一次性配对码 30 分钟内有效且仅可使用一次，请在电脑端重新运行 node src/index.ts pair。",
            )
        }

        if (url.isNotBlank() && isTailscaleAddress(url) && !tsnetReady) {
            return if (tsnetEnabled) {
                PairingErrorHint(
                    title = "内置 Tailscale 尚未就绪",
                    detail = "已开启内置隧道，请等待下方状态变为「已就绪」（或完成浏览器授权）后再重试连接。",
                )
            } else {
                PairingErrorHint(
                    title = "检测到 Tailscale 地址",
                    detail = "若手机未安装官方 Tailscale App，可开启下方「内置 Tailscale」直连主机（不占 VPN 槽）。",
                    action = PairingHintAction.ENABLE_TSNET,
                )
            }
        }

        if (url.isNotBlank() && isLoopbackAddress(url)) {
            return PairingErrorHint(
                title = "需要 USB 端口转发",
                detail = "使用 127.0.0.1 直连电脑前，请先通过 USB 连接并在电脑终端执行 adb reverse tcp:3888 tcp:3888。",
                action = PairingHintAction.COPY_ADB_REVERSE,
            )
        }

        return PairingErrorHint(
            title = "网络排查建议",
            detail = "请确认电脑端 Daemon 正在运行、防火墙已放行对应端口，且手机与主机处于同一局域网或 Tailnet。",
        )
    }

    private fun cleanUrlCandidate(raw: String): String {
        val stripped = raw.trim().trimEnd(',', ';', ')', ']', '。', '，', '；', '/')
        return if (stripped.equals("http://", ignoreCase = true) || stripped.equals("https://", ignoreCase = true)) {
            ""
        } else {
            normalizeHostUrl(stripped)
        }
    }

    private fun parseIpv4Octets(host: String): IntArray? {
        val m = IPV4_REGEX.matchEntire(host) ?: return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val v = m.groupValues[i + 1].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v
        }
        return out
    }
}
