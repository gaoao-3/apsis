package dev.keycode.app.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import dev.keycode.app.data.ParsedWebPage
import dev.keycode.app.ui.components.WEBVIEW_CAPTURE_HTML_JS
import dev.keycode.app.ui.components.WebPageParserDialog
import dev.keycode.app.ui.components.decodeEvaluateJavascriptString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.keycode.app.R
import dev.keycode.app.ui.components.GlassActionButton
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalKeyCodePalette

private const val DEFAULT_BROWSER_URL = "http://127.0.0.1:3888"

@SuppressLint("SetJavaScriptEnabled")
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun BrowserScreen(
    onBack: () -> Unit,
    onParseWebPage: (suspend (url: String, renderedHtml: String?) -> Result<ParsedWebPage>)? = null,
) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val dark = palette.canvas.luminance() < 0.18f
    var webView by remember { mutableStateOf<WebView?>(null) }
    var urlInput by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var currentUrl by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var pendingUrl by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var navigateSeq by remember { mutableIntStateOf(0) }
    var pageTitle by remember { mutableStateOf("内置浏览器") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showWebParser by remember { mutableStateOf(false) }
    var parsingPage by remember { mutableStateOf(false) }
    var parsedPage by remember { mutableStateOf<ParsedWebPage?>(null) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var parseTargetUrl by remember { mutableStateOf("") }

    fun triggerParseCurrentPage() {
        val parser = onParseWebPage ?: return
        val url = currentUrl.trim()
        if (url.isBlank()) return
        parseTargetUrl = url
        showWebParser = true
        parsingPage = true
        parsedPage = null
        parseError = null
        scope.launch {
            val renderedHtml = withContext(Dispatchers.Main.immediate) {
                val wv = webView ?: return@withContext null
                suspendCancellableCoroutine<String?> { cont ->
                    wv.evaluateJavascript(WEBVIEW_CAPTURE_HTML_JS) { raw ->
                        if (cont.isActive) cont.resume(decodeEvaluateJavascriptString(raw))
                    }
                }
            }
            parser(url, renderedHtml)
                .onSuccess { res ->
                    parsedPage = res
                    parseError = null
                }
                .onFailure { err ->
                    parsedPage = null
                    parseError = err.message ?: "网页解析失败"
                }
            parsingPage = false
        }
    }

    val keyboard = LocalSoftwareKeyboardController.current

    fun navigate(raw: String) {
        keyboard?.hide()
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val lower = trimmed.lowercase()
        if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
            dev.keycode.app.ui.components.dispatchAppDeepLinkToMainActivity(context, trimmed)
            return
        }
        val target = dev.keycode.app.ui.components.resolvePreviewAddressInput(trimmed)
        if (target.isEmpty()) return
        pendingUrl = target
        urlInput = target
        currentUrl = target
        navigateSeq += 1
        webView?.loadUrl(target)
    }

    LaunchedEffect(pendingUrl, navigateSeq) {
        if (navigateSeq > 0) {
            webView?.loadUrl(pendingUrl)
        }
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        // Top Floating Liquid Glass URL Bar + Back Orb + External Open Orb
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .springPress(0.90f)
                        .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card, enableLens = false)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "退出浏览器",
                        tint = palette.foreground,
                        modifier = Modifier.size(19.dp),
                    )
                }

                // Liquid Glass Address Pill
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card, enableLens = false)
                        .padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    KcIcon(resId = R.drawable.ic_kc_globe, size = 16.dp, tint = palette.accent)
                    BasicTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigate(urlInput) }),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (urlInput.isEmpty()) {
                                Text("输入网址、localhost:端口 或搜索…", color = palette.mutedText, style = MaterialTheme.typography.bodySmall)
                            }
                            inner()
                        },
                    )
                    if (urlInput.isNotEmpty()) {
                        IconButton(onClick = { urlInput = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空地址", tint = palette.mutedText, modifier = Modifier.size(15.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(palette.accentSoft)
                            .clickable { navigate(urlInput) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "前往",
                            tint = palette.onAccentSoft,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .springPress(0.90f)
                        .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card, enableLens = false)
                        .clickable {
                            dev.keycode.app.ui.components.openExternalUriSafely(context, currentUrl, "无法唤起外部浏览器")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = "外部浏览器打开",
                        tint = palette.foreground,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Local Dev Port Quick-Launch Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    ":3000" to "http://127.0.0.1:3000",
                    ":5173" to "http://127.0.0.1:5173",
                    ":8080" to "http://127.0.0.1:8080",
                    "Daemon :3888" to "http://127.0.0.1:3888",
                    "GitHub" to "https://github.com",
                ).forEach { (label, target) ->
                    val active = currentUrl.startsWith(target)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) palette.accentSoft else palette.card)
                            .clickable { navigate(target) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = if (active) palette.onAccentSoft else palette.secondaryText,
                        )
                    }
                }
            }
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = palette.accent,
                trackColor = palette.cardAlt,
            )
        }

        val webBgArgb = palette.canvas.toArgb()
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(webBgArgb)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.setSupportMultipleWindows(true)
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.safeBrowsingEnabled = true
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    WebView.setWebContentsDebuggingEnabled(false)

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (url != null) {
                                currentUrl = url
                                urlInput = url
                            }
                            canGoBack = view?.canGoBack() == true
                            canGoForward = view?.canGoForward() == true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.title?.takeIf { it.isNotBlank() }?.let { pageTitle = it }
                            if (url != null) {
                                currentUrl = url
                                urlInput = url
                            }
                            canGoBack = view?.canGoBack() == true
                            canGoForward = view?.canGoForward() == true
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val rawUrl = request?.url?.toString()?.trim() ?: return false
                            val lower = rawUrl.lowercase()
                            if (lower == "about:blank" || lower.startsWith("http://") || lower.startsWith("https://")) {
                                return false
                            }
                            if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                                dev.keycode.app.ui.components.dispatchAppDeepLinkToMainActivity(context, rawUrl)
                                return true
                            }
                            if (lower.startsWith("intent:")) {
                                val fallback = dev.keycode.app.ui.components.parseAndroidIntentFallbackUrl(rawUrl)
                                if (fallback != null) {
                                    navigate(fallback)
                                } else {
                                    dev.keycode.app.ui.components.openExternalUriSafely(context, rawUrl)
                                }
                                return true
                            }
                            if (lower.startsWith("mailto:") || lower.startsWith("tel:") ||
                                lower.startsWith("sms:") || lower.startsWith("geo:")
                            ) {
                                dev.keycode.app.ui.components.openExternalUriSafely(context, rawUrl)
                                return true
                            }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?,
                        ): Boolean {
                            val wv = view ?: return false
                            return dev.keycode.app.ui.components.attachWebViewWindowOpenRouter(wv, resultMsg) { rawUrl ->
                                val lower = rawUrl.lowercase()
                                when {
                                    lower.startsWith("http://") || lower.startsWith("https://") -> navigate(rawUrl)
                                    lower.startsWith("apsis://") || lower.startsWith("keycode://") ->
                                        dev.keycode.app.ui.components.dispatchAppDeepLinkToMainActivity(context, rawUrl)
                                    lower.startsWith("intent:") -> {
                                        val fallback = dev.keycode.app.ui.components.parseAndroidIntentFallbackUrl(rawUrl)
                                        if (fallback != null) navigate(fallback)
                                        else dev.keycode.app.ui.components.openExternalUriSafely(context, rawUrl)
                                    }
                                    lower.startsWith("mailto:") || lower.startsWith("tel:") ||
                                        lower.startsWith("sms:") || lower.startsWith("geo:") ->
                                        dev.keycode.app.ui.components.openExternalUriSafely(context, rawUrl)
                                }
                            }
                        }

                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            if (!title.isNullOrBlank()) pageTitle = title
                        }
                    }
                    loadUrl(pendingUrl)
                    webView = this
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )

        // Bottom Floating Liquid Glass Navigation Island
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .liquidGlassPill(shape = RoundedCornerShape(24.dp), dark = dark, baseColor = palette.card, enableLens = false)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassActionButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "网页后退",
                onClick = { webView?.goBack() },
                enabled = canGoBack,
            )
            GlassActionButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "网页前进",
                onClick = { webView?.goForward() },
                enabled = canGoForward,
            )
            GlassActionButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = "刷新网页",
                onClick = { webView?.reload() },
            )
            if (onParseWebPage != null) {
                GlassActionButton(
                    icon = Icons.Rounded.Article,
                    contentDescription = "解析网页",
                    onClick = { triggerParseCurrentPage() },
                    enabled = currentUrl.isNotBlank(),
                )
            }
            GlassActionButton(
                icon = Icons.Rounded.Home,
                contentDescription = "浏览器主页",
                onClick = { navigate(DEFAULT_BROWSER_URL) },
            )
        }
    }

    if (showWebParser) {
        WebPageParserDialog(
            targetUrl = parseTargetUrl,
            loading = parsingPage,
            page = parsedPage,
            errorMessage = parseError,
            onDismiss = { showWebParser = false },
            onRetry = { triggerParseCurrentPage() },
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
}
