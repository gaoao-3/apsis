package dev.keycode.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import dev.keycode.app.ApsisDeepLinkParser
import dev.keycode.app.MainActivity
import dev.keycode.app.ui.theme.ThemeWorkshopRepository
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

internal sealed interface InAppLinkAction {
    data class OpenArtifact(val artifactId: String) : InAppLinkAction
    data class OpenSwarmBoard(val rawUri: String) : InAppLinkAction
    data class OpenThread(val threadId: String) : InAppLinkAction
    data object OpenNewSession : InAppLinkAction
    data class OpenThemeDeepLink(val rawUri: String) : InAppLinkAction
    data class OpenAppDeepLink(val rawUri: String) : InAppLinkAction
    data class OpenHostFile(val target: HostFileLinkTarget) : InAppLinkAction
    data class OpenWebUrl(val url: String) : InAppLinkAction
    data class OpenExternalSystem(val uri: String) : InAppLinkAction
    data class Blocked(val reason: String) : InAppLinkAction
}

private val SAFE_EXTERNAL_SCHEMES = setOf("http", "https", "mailto", "tel", "sms", "geo", "apsis", "keycode")
private val SWARM_SIDECAR_URI_RE = Regex("^sidecar://swarm(?:/|$|\\?)", RegexOption.IGNORE_CASE)
private val SYSTEM_EXTERNAL_PREFIXES = listOf("mailto:", "tel:", "sms:", "geo:")
private val GENERIC_SCHEME_RE = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
private val WINDOWS_ABS_DRIVE_RE = Regex("^[A-Za-z]:[/\\\\]")
private val TRAILING_SENTENCE_PUNCT = setOf('.', ',', ';', ':', '!', '?', '。', '，', '；', '！', '？', '\'', '"', '、', '”', '’', '>')
private val USER_BUBBLE_URL_RE = Regex("""(?:https?|apsis|keycode|file)://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

internal fun isSafeExternalScheme(scheme: String?): Boolean {
    val clean = scheme?.trim()?.lowercase(Locale.ROOT) ?: return false
    return clean in SAFE_EXTERNAL_SCHEMES
}

internal fun parseAndroidIntentFallbackUrl(rawUri: String): String? {
    val trimmed = rawUri.trim()
    if (!trimmed.startsWith("intent:", ignoreCase = true)) return null
    val markerIdx = trimmed.indexOf("#Intent;", ignoreCase = true)
    if (markerIdx < 0) return null
    val body = trimmed.substring(markerIdx + "#Intent;".length)
    for (part in body.split(';')) {
        if (part.equals("end", ignoreCase = true)) break
        if (!part.startsWith("S.browser_fallback_url=", ignoreCase = true)) continue
        val encoded = part.substringAfter('=')
        if (encoded.isEmpty()) continue
        val decoded = runCatching {
            URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8")
        }.getOrNull()?.trim() ?: continue
        val lower = decoded.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) continue
        val host = runCatching { URI(decoded).host }.getOrNull()
        if (!host.isNullOrBlank()) return decoded
    }
    return null
}

/**
 * 裁剪裸链接末尾的句末标点，同时保留成对括号（如 Wikipedia/MDN 文档链接）。
 */
internal fun trimBalancedUrlEnd(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        when {
            ch in TRAILING_SENTENCE_PUNCT -> end--
            ch == ')' -> {
                val slice = raw.substring(0, end)
                val opens = slice.count { it == '(' }
                val closes = slice.count { it == ')' }
                if (closes > opens) end-- else break
            }
            ch == ']' -> {
                val slice = raw.substring(0, end)
                val opens = slice.count { it == '[' }
                val closes = slice.count { it == ']' }
                if (closes > opens) end-- else break
            }
            else -> break
        }
    }
    return raw.substring(0, end)
}

internal fun classifyInAppLink(
    rawUri: String,
    workspaceRoot: String?,
): InAppLinkAction {
    val trimmed = rawUri.trim()
    if (trimmed.isEmpty()) return InAppLinkAction.Blocked("无效链接")
    if (trimmed.startsWith("#")) return InAppLinkAction.Blocked("暂不支持页内锚点跳转")

    parseArtifactSchemeId(trimmed)?.let { return InAppLinkAction.OpenArtifact(it) }
    if (SWARM_SIDECAR_URI_RE.containsMatchIn(trimmed)) {
        return InAppLinkAction.OpenSwarmBoard(trimmed)
    }
    ApsisDeepLinkParser.parseThreadId(trimmed)?.let { return InAppLinkAction.OpenThread(it) }
    if (ApsisDeepLinkParser.isNewSession(trimmed)) return InAppLinkAction.OpenNewSession
    if (ThemeWorkshopRepository.extractDeepLinkThemeUrl(trimmed) != null) {
        return InAppLinkAction.OpenThemeDeepLink(trimmed)
    }

    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
        return InAppLinkAction.OpenAppDeepLink(trimmed)
    }
    if (lower.startsWith("intent://") || lower.startsWith("intent:")) {
        val fallback = parseAndroidIntentFallbackUrl(trimmed)
        return if (fallback != null) {
            InAppLinkAction.OpenWebUrl(fallback)
        } else {
            InAppLinkAction.Blocked("无法打开该外部应用链接")
        }
    }
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
        return InAppLinkAction.OpenWebUrl(trimmed)
    }
    if (lower.startsWith("www.") && trimmed.none { it.isWhitespace() }) {
        return InAppLinkAction.OpenWebUrl("https://$trimmed")
    }
    if (SYSTEM_EXTERNAL_PREFIXES.any { lower.startsWith(it) }) {
        return InAppLinkAction.OpenExternalSystem(trimmed)
    }
    if (lower.startsWith("conversation://")) {
        return InAppLinkAction.Blocked("暂不支持在移动端直接打开此内部会话引用")
    }

    parseHostFileLink(trimmed, workspaceRoot)?.let { return InAppLinkAction.OpenHostFile(it) }

    if (lower.startsWith("file://") || trimmed.startsWith("/") || WINDOWS_ABS_DRIVE_RE.containsMatchIn(trimmed)) {
        return InAppLinkAction.Blocked("该文件位于当前工作区外，无法直接预览")
    }
    val explicitScheme = GENERIC_SCHEME_RE.find(trimmed)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
    if (explicitScheme != null) {
        return InAppLinkAction.Blocked("暂不支持打开此类链接")
    }
    return InAppLinkAction.Blocked("无法识别该链接")
}

internal fun buildUserBubbleAnnotatedString(
    text: String,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (m in USER_BUBBLE_URL_RE.findAll(text)) {
        if (m.range.first > last) append(text.substring(last, m.range.first))
        val url = trimBalancedUrlEnd(m.value)
        if (url.isNotEmpty()) {
            withLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                ),
            ) {
                append(url)
            }
            val consumed = m.range.first + url.length
            if (consumed < m.range.last + 1) append(text.substring(consumed, m.range.last + 1))
        } else {
            append(m.value)
        }
        last = m.range.last + 1
    }
    if (last < text.length) append(text.substring(last))
}

internal fun openExternalUriSafely(
    context: Context,
    rawUri: String,
    failureMessage: String = "无法打开链接",
): Boolean {
    val trimmed = rawUri.trim()
    if (trimmed.isEmpty()) {
        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
        return false
    }
    val effectiveUri = if (trimmed.startsWith("intent:", ignoreCase = true)) {
        parseAndroidIntentFallbackUrl(trimmed)
    } else {
        trimmed
    }
    if (effectiveUri == null) {
        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
        return false
    }
    val parsed = runCatching { Uri.parse(effectiveUri) }.getOrNull()
    if (parsed == null || !isSafeExternalScheme(parsed.scheme)) {
        Toast.makeText(context, "已拦截不安全的链接协议", Toast.LENGTH_SHORT).show()
        return false
    }
    val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrElse {
        Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
        false
    }
}

internal fun dispatchAppDeepLinkToMainActivity(
    context: Context,
    rawUri: String,
): Boolean {
    val trimmed = rawUri.trim()
    if (trimmed.isEmpty()) return false
    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
    val scheme = parsed.scheme?.lowercase(Locale.ROOT)
    if (scheme != "apsis" && scheme != "keycode") return false
    val intent = Intent(Intent.ACTION_VIEW, parsed, context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrElse {
        Toast.makeText(context, "无法打开应用内链接", Toast.LENGTH_SHORT).show()
        false
    }
}

/**
 * 统一处理 WebView 的 `target="_blank"` 与 `window.open(...)` 请求，
 * 拦截首个目标 URL 后交给业务回调处理并立即销毁临时 WebView。
 */
internal fun attachWebViewWindowOpenRouter(
    webView: WebView,
    resultMsg: Message?,
    onOpenUrl: (String) -> Unit,
): Boolean {
    if (resultMsg == null) {
        val hit = webView.hitTestResult
        val extra = hit?.extra?.trim().orEmpty()
        if (extra.isNotEmpty() &&
            (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        ) {
            onOpenUrl(extra)
            return true
        }
        return false
    }
    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
    val tempWebView = WebView(webView.context)
    var dispatched = false
    tempWebView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?,
        ): Boolean {
            val targetUrl = request?.url?.toString()?.trim().orEmpty()
            if (!dispatched && targetUrl.isNotEmpty() && targetUrl != "about:blank") {
                dispatched = true
                onOpenUrl(targetUrl)
            }
            view?.post { runCatching { view.destroy() } }
            return true
        }

        @Deprecated("Deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            val targetUrl = url?.trim().orEmpty()
            if (!dispatched && targetUrl.isNotEmpty() && targetUrl != "about:blank") {
                dispatched = true
                onOpenUrl(targetUrl)
            }
            view?.post { runCatching { view.destroy() } }
            return true
        }
    }
    transport.webView = tempWebView
    resultMsg.sendToTarget()
    return true
}
