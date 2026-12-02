package dev.keycode.app.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.CancellationException

private const val DEFAULT_BROWSER_URL = "http://127.0.0.1:3888"

@SuppressLint("SetJavaScriptEnabled")
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun BrowserScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    var webView by remember { mutableStateOf<WebView?>(null) }
    var urlInput by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var currentUrl by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var pendingUrl by remember { mutableStateOf(DEFAULT_BROWSER_URL) }
    var pageTitle by remember { mutableStateOf("内置浏览器") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }

    val backProgress = remember { Animatable(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val keyboard = LocalSoftwareKeyboardController.current

    fun navigate(raw: String) {
        keyboard?.hide()
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("localhost") || trimmed.startsWith("127.0.0.1") -> "http://$trimmed"
            trimmed.contains(' ') -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
            else -> "https://$trimmed"
        }
        pendingUrl = target
        urlInput = target
        currentUrl = target
    }

    LaunchedEffect(pendingUrl) {
        webView?.loadUrl(pendingUrl)
    }

    PredictiveBackHandler(enabled = canGoBack) { events ->
        try {
            events.collect { event ->
                backEdge = event.swipeEdge
                backProgress.snapTo(event.progress)
            }
            webView?.goBack()
        } catch (e: CancellationException) {
            backProgress.animateTo(0f, MotionTokens.BackSpring)
            throw e
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .graphicsLayer {
                val p = backProgress.value
                val direction = if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                scaleX = 1f - p * 0.06f
                scaleY = 1f - p * 0.06f
                translationX = direction * 20.dp.toPx() * p
                alpha = 1f - p * 0.10f
            },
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
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                            }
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
                            val scheme = request?.url?.scheme ?: return false
                            if (scheme == "http" || scheme == "https") return false
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                            }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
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
            GlassActionButton(
                icon = Icons.Rounded.Home,
                contentDescription = "浏览器主页",
                onClick = { navigate(DEFAULT_BROWSER_URL) },
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
}
