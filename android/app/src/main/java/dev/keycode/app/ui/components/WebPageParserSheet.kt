package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.data.ParsedWebPage
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.util.Locale

private val FIRST_HTTP_URL_RE = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
private val SEARCH_FALLBACK_PREFIX = "https://www.google.com/search?q="
private val UNSAFE_FILE_CHARS_RE = Regex("""[^a-zA-Z0-9\u4e00-\u9fff._-]+""")

/**
 * 在 WebView 内抓取渲染后的 DOM HTML（克隆节点后再移除脚本/样式/拾取覆盖层，不破坏原页面）。
 */
internal const val WEBVIEW_CAPTURE_HTML_JS = """
(function() {
  try {
    var root = document.documentElement;
    if (!root) return '';
    var clone = root.cloneNode(true);
    var removeSel = 'script,style,noscript,iframe,svg,#__apsis_picker_box,#__apsis_picker_badge';
    clone.querySelectorAll(removeSel).forEach(function(el) { el.remove(); });
    return String(clone.outerHTML || '').slice(0, 600000);
  } catch (e) {
    return '';
  }
})();
"""

/** 解码 `WebView.evaluateJavascript` 返回的 JSON 编码字符串。 */
internal fun decodeEvaluateJavascriptString(raw: String?): String? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed == "null") return null
    return runCatching {
        val el = KeyCodeJson.instance.parseToJsonElement(trimmed)
        (el as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

/** 从任意文本中提取首个 `http://` 或 `https://` 链接并裁剪句末多余标点。 */
internal fun extractFirstHttpUrl(text: String): String? {
    if (text.isBlank()) return null
    val match = FIRST_HTTP_URL_RE.find(text) ?: return null
    val cleaned = trimBalancedUrlEnd(match.value).trim()
    val lower = cleaned.lowercase(Locale.ROOT)
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    val host = runCatching { URI(cleaned).host }.getOrNull()
    return cleaned.takeIf { !host.isNullOrBlank() }
}

/**
 * 归一化用户输入的待解析地址：接受 `http(s)://`、`localhost:端口`、`example.com/...`，
 * 拒绝纯关键词搜索回退结果。
 */
internal fun normalizeWebParseTargetUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val resolved = resolvePreviewAddressInput(trimmed)
    if (resolved.isEmpty() || resolved.startsWith(SEARCH_FALLBACK_PREFIX)) return null
    val lower = resolved.lowercase(Locale.ROOT)
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    val host = runCatching { URI(resolved).host }.getOrNull()
    return resolved.takeIf { !host.isNullOrBlank() }
}

/** 解析 `/parse <url>` 或 `／parse <url>` 指令中的网页地址。 */
internal fun parseSlashParseCommandUrl(raw: String): String? {
    val normalized = raw.trim().let { if (it.startsWith("／")) "/${it.drop(1)}" else it }
    if (!normalized.startsWith("/parse", ignoreCase = true)) return null
    val rest = normalized.substring("/parse".length)
    if (rest.isNotEmpty() && !rest.first().isWhitespace()) return null
    val arg = rest.trim()
    if (arg.isEmpty()) return null
    val firstToken = arg.split(Regex("\\s+")).firstOrNull().orEmpty()
    val cleaned = trimBalancedUrlEnd(firstToken)
    return normalizeWebParseTargetUrl(cleaned)
}

internal fun formatCompactUrlHostPath(url: String, maxLen: Int = 34): String {
    val parsed = runCatching { URI(url.trim()) }.getOrNull()
    val raw = if (parsed != null && !parsed.host.isNullOrBlank()) {
        val host = parsed.host.removePrefix("www.")
        val path = parsed.rawPath.orEmpty().takeUnless { it == "/" }.orEmpty()
        "$host$path"
    } else {
        url.trim().removePrefix("https://").removePrefix("http://").removePrefix("www.")
    }
    return if (raw.length > maxLen) "${raw.take(maxLen - 1)}…" else raw
}

internal fun buildParsedWebAttachmentFileName(page: ParsedWebPage): String {
    val sourceUrl = page.finalUrl.ifBlank { page.url }
    val host = runCatching { URI(sourceUrl).host?.removePrefix("www.") }.getOrNull()
        .orEmpty()
        .ifBlank { "page" }
        .lowercase(Locale.ROOT)
        .replace(UNSAFE_FILE_CHARS_RE, "-")
        .trim('-', '.')
        .take(28)
        .ifBlank { "page" }
    val slug = page.title
        .trim()
        .replace(UNSAFE_FILE_CHARS_RE, "-")
        .replace(Regex("-{2,}"), "-")
        .trim('-', '.')
        .take(36)
        .ifBlank { "article" }
    return "web-$host-$slug.md"
}

internal fun buildParsedWebMarkdownDocument(page: ParsedWebPage): String = buildString {
    val title = page.title.ifBlank { page.siteName.ifBlank { page.finalUrl.ifBlank { page.url } } }
    appendLine("# $title")
    appendLine()
    val sourceUrl = page.finalUrl.ifBlank { page.url }
    if (sourceUrl.isNotBlank()) appendLine("- 来源：$sourceUrl")
    if (page.siteName.isNotBlank()) appendLine("- 站点：${page.siteName}")
    if (page.author.isNotBlank()) appendLine("- 作者：${page.author}")
    if (page.publishedAt.isNotBlank()) appendLine("- 发布时间：${page.publishedAt}")
    if (page.wordCount > 0) appendLine("- 约 ${page.wordCount} 字 · 预计阅读 ${page.readingMinutes.coerceAtLeast(1)} 分钟")
    if (page.truncated) appendLine("- 注：正文超过长度上限，已按段落边界截断。")
    if (page.excerpt.isNotBlank() && !page.markdown.startsWith(page.excerpt.take(40))) {
        appendLine()
        appendLine("> ${page.excerpt}")
    }
    appendLine()
    appendLine("---")
    appendLine()
    append(page.markdown.trim())
    appendLine()
}

internal fun buildParsedWebInlinePrompt(page: ParsedWebPage, maxBodyChars: Int = 4000): String = buildString {
    val title = page.title.ifBlank { page.siteName.ifBlank { "网页内容" } }
    val sourceUrl = page.finalUrl.ifBlank { page.url }
    appendLine("我解析了以下网页正文，请结合内容帮我分析：")
    appendLine("- 标题：$title")
    if (sourceUrl.isNotBlank()) appendLine("- 链接：$sourceUrl")
    if (page.siteName.isNotBlank()) appendLine("- 站点：${page.siteName}")
    appendLine()
    val body = page.markdown.trim()
    if (body.length > maxBodyChars) {
        appendLine(body.take(maxBodyChars).trimEnd())
        appendLine()
        append("…（已截断，完整内容共 ${body.length} 字符）")
    } else {
        append(body)
    }
}

@Composable
fun WebParseUrlDialog(
    initialUrl: String = "",
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    var draft by remember(initialUrl) { mutableStateOf(initialUrl) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val clipboardUrl = remember {
        clipboard.getText()?.text?.let { extractFirstHttpUrl(it) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        titleContentColor = palette.foreground,
        textContentColor = palette.secondaryText,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Article,
                contentDescription = null,
                tint = palette.accent,
            )
        },
        title = {
            Text(
                text = "解析网页正文",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "输入网页链接，宿主机将自动提取正文并转换为结构化 Markdown，方便预览或发给 AI 分析。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        errorText = null
                    },
                    singleLine = true,
                    label = { Text("网页链接") },
                    placeholder = { Text("https://example.com/article") },
                    isError = errorText != null,
                    supportingText = errorText?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!clipboardUrl.isNullOrBlank() && clipboardUrl != draft.trim()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft)
                            .clickable {
                                draft = clipboardUrl
                                errorText = null
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "粘贴剪贴板：${formatCompactUrlHostPath(clipboardUrl, 28)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.onAccentSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = palette.secondaryText)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = normalizeWebParseTargetUrl(draft)
                    if (normalized == null) {
                        errorText = "请输入有效的 http://、https:// 或域名链接"
                    } else {
                        onSubmit(normalized)
                    }
                },
            ) {
                Text("开始解析")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebPageParserDialog(
    targetUrl: String,
    loading: Boolean,
    page: ParsedWebPage?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onOpenInBrowser: ((String) -> Unit)? = null,
    onAttachMarkdown: (suspend (ParsedWebPage) -> Result<Unit>)? = null,
    onInsertToComposer: ((ParsedWebPage) -> Unit)? = null,
) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val monoFont = LocalCodeFontFamily.current
    val scope = rememberCoroutineScope()

    var showHeadings by remember(page?.finalUrl) { mutableStateOf(false) }
    var showLinks by remember(page?.finalUrl) { mutableStateOf(false) }
    var attaching by remember { mutableStateOf(false) }

    val displayUrl = page?.finalUrl?.ifBlank { page.url }.orEmpty().ifBlank { targetUrl }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.card)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Article,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = page?.title?.ifBlank { null } ?: "网页解析阅读",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = page?.siteName?.ifBlank { null }
                            ?.let { "$it · ${formatCompactUrlHostPath(displayUrl, 28)}" }
                            ?: formatCompactUrlHostPath(displayUrl, 40),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.5.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onOpenInBrowser != null && displayUrl.isNotBlank()) {
                    IconButton(
                        onClick = {
                            onDismiss()
                            onOpenInBrowser(displayUrl)
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = "在浏览器打开",
                            tint = palette.foreground,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.foreground,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            HorizontalDivider(color = palette.separator.copy(alpha = 0.55f), thickness = 0.75.dp)

            // Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    loading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(color = palette.accent, strokeWidth = 3.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "正在解析网页正文…",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = formatCompactUrlHostPath(targetUrl, 48),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    !errorMessage.isNullOrBlank() && page == null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "网页解析失败",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = palette.danger,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                            Spacer(Modifier.height(18.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (onRetry != null) {
                                    Button(onClick = onRetry) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("重试")
                                    }
                                }
                                if (onOpenInBrowser != null && displayUrl.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            onDismiss()
                                            onOpenInBrowser(displayUrl)
                                        },
                                    ) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("浏览器打开")
                                    }
                                }
                            }
                        }
                    }

                    page != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Metadata chips
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (page.wordCount > 0) {
                                    ParserMetaChip("约 ${page.wordCount} 字", palette.accentSoft, palette.onAccentSoft)
                                }
                                ParserMetaChip(
                                    "约 ${page.readingMinutes.coerceAtLeast(1)} 分钟",
                                    palette.cardAlt,
                                    palette.secondaryText,
                                )
                                ParserMetaChip(
                                    if (page.source == "webview-dom") "实时 DOM" else "服务端抓取",
                                    palette.cardAlt,
                                    palette.success,
                                )
                                if (page.author.isNotBlank()) {
                                    ParserMetaChip(page.author.take(24), palette.cardAlt, palette.secondaryText)
                                }
                                if (page.publishedAt.isNotBlank()) {
                                    ParserMetaChip(page.publishedAt.take(10), palette.cardAlt, palette.mutedText)
                                }
                                if (page.truncated) {
                                    ParserMetaChip("已截断", palette.warning.copy(alpha = 0.16f), palette.warning)
                                }
                            }

                            // Collapsible headings outline
                            if (page.headings.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.border, RoundedCornerShape(12.dp)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showHeadings = !showHeadings }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "目录 (${page.headings.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        Icon(
                                            imageVector = if (showHeadings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    if (showHeadings) {
                                        HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            page.headings.forEachIndexed { idx, heading ->
                                                Text(
                                                    text = "${idx + 1}. $heading",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.secondaryText,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Collapsible extracted links
                            if (page.links.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.border, RoundedCornerShape(12.dp)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showLinks = !showLinks }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(Icons.Rounded.Link, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = "页面链接 (${page.links.size})",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                            )
                                        }
                                        Icon(
                                            imageVector = if (showLinks) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    if (showLinks) {
                                        HorizontalDivider(color = palette.separator.copy(alpha = 0.4f), thickness = 0.5.dp)
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            page.links.forEach { link ->
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable {
                                                            if (onOpenInBrowser != null) {
                                                                onDismiss()
                                                                onOpenInBrowser(link.url)
                                                            } else {
                                                                openExternalUriSafely(context, link.url)
                                                            }
                                                        }
                                                        .padding(vertical = 3.dp, horizontal = 4.dp),
                                                ) {
                                                    Text(
                                                        text = link.text.ifBlank { link.url },
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                        color = palette.accent,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = link.url,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.sp),
                                                        color = palette.mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Extracted Markdown body
                            MarkdownView(
                                text = page.markdown.ifBlank { "（未提取到正文内容）" },
                                wrapCode = true,
                                selectable = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
            }

            // Bottom action bar
            if (page != null && !loading) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.55f), thickness = 0.75.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.card)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onAttachMarkdown != null) {
                        Button(
                            enabled = !attaching,
                            onClick = {
                                attaching = true
                                scope.launch {
                                    val res = onAttachMarkdown(page)
                                    attaching = false
                                    res.onSuccess {
                                        onDismiss()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "附加文档失败", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        ) {
                            if (attaching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.onAccent,
                                )
                            } else {
                                Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(if (attaching) "上传中…" else "附为文档发 AI")
                        }
                    }
                    if (onInsertToComposer != null) {
                        OutlinedButton(
                            onClick = {
                                onInsertToComposer(page)
                                onDismiss()
                            },
                        ) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("填入输入框")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(buildParsedWebMarkdownDocument(page)))
                            Toast.makeText(context, "已复制解析后的 Markdown", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("复制")
                    }
                }
            }
        }
    }
}

@Composable
private fun ParserMetaChip(
    label: String,
    bgColor: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
        color = textColor,
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}
