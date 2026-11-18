package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.os.Handler
import android.graphics.Rect
import android.view.View
import android.view.Window
import android.view.PixelCopy
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private enum class HtmlViewMode { PREVIEW, SOURCE, CONSOLE }

/**
 * Stops CSS animations and rAF loops without pausing the WebView itself, which would
 * blank the view. The last painted frame stays on screen.
 */
private const val FREEZE_PAGE_JS = """
(function() {
  try {
    if (!window.__kcRaf) { window.__kcRaf = window.requestAnimationFrame; }
    window.requestAnimationFrame = function() { return 0; };
    document.getAnimations().forEach(function(a) { try { a.pause(); } catch (e) {} });
  } catch (e) {}
  return 'frozen';
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewBox(
    code: String,
    lang: String = "html",
    modifier: Modifier = Modifier,
    wrapCode: Boolean = false,
    /** How long the page gets before its still frame is captured; JS-heavy pages need longer. */
    settleDelayMs: Long = 2600L,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.18f

    var viewMode by remember { mutableStateOf(HtmlViewMode.PREVIEW) }
    var showFullscreen by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<String>() }

    val shape = RoundedCornerShape(14.dp)

    // Preprocess HTML/SVG to guarantee mobile responsive viewport, dark/light theme vars, and system typography
    val renderedHtml = remember(code, isDark, lang) {
        val trimmed = code.trim()
        val isSvg = lang.equals("svg", ignoreCase = true) || (trimmed.startsWith("<svg", ignoreCase = true) && !trimmed.contains("<html", ignoreCase = true))
        val hasFullDoc = trimmed.startsWith("<!DOCTYPE", ignoreCase = true) || trimmed.startsWith("<html", ignoreCase = true)

        val bgHex = if (isDark) "#0F172A" else "#FFFFFF"
        val textHex = if (isDark) "#F8FAFC" else "#0F172A"
        val accentHex = "#3B82F6"
        val borderHex = if (isDark) "#334155" else "#E2E8F0"

        if (isSvg) {
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes">
              <style>
                * { box-sizing: border-box; }
                html, body {
                  margin: 0; padding: 16px;
                  background: transparent;
                  display: flex; justify-content: center; align-items: center;
                  min-height: 100vh;
                }
                svg { max-width: 100%; height: auto; }
              </style>
            </head>
            <body>$code</body>
            </html>
            """.trimIndent()
        } else if (!hasFullDoc) {
            // HTML fragment: inject mobile viewport, CSS variables, and modern system font stack
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes">
              <style>
                :root {
                  --bg: $bgHex;
                  --text: $textHex;
                  --accent: $accentHex;
                  --border: $borderHex;
                  color-scheme: ${if (isDark) "dark" else "light"};
                }
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
                  background-color: var(--bg);
                  color: var(--text);
                  padding: 12px;
                  line-height: 1.5;
                  -webkit-font-smoothing: antialiased;
                }
                img, svg, video, canvas { max-width: 100%; height: auto; }
              </style>
            </head>
            <body>$code</body>
            </html>
            """.trimIndent()
        } else {
            // Full HTML doc: ensure mobile viewport meta is present so it does not degrade to 980px desktop view
            if (!code.contains("viewport", ignoreCase = true) && code.contains("<head", ignoreCase = true)) {
                code.replaceFirst(
                    Regex("(?i)<head[^>]*>"),
                    "$0\n<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes\">",
                )
            } else if (!code.contains("viewport", ignoreCase = true)) {
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes\">\n$code"
            } else {
                code
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt)
            .border(1.dp, palette.separator, shape),
    ) {
        // Tab header: [ 网页预览 ] [ 源码 ] [ 控制台 ] + Action buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.cardAlt)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Mode switcher tabs
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HtmlTabChip(
                    label = "预览",
                    icon = Icons.Rounded.Visibility,
                    selected = viewMode == HtmlViewMode.PREVIEW,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewMode = HtmlViewMode.PREVIEW
                    },
                )
                HtmlTabChip(
                    label = "源码",
                    icon = Icons.Rounded.Code,
                    selected = viewMode == HtmlViewMode.SOURCE,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewMode = HtmlViewMode.SOURCE
                    },
                )
                HtmlTabChip(
                    label = if (consoleLogs.isEmpty()) "日志" else "日志 (${consoleLogs.size})",
                    icon = Icons.Rounded.Terminal,
                    selected = viewMode == HtmlViewMode.CONSOLE,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewMode = HtmlViewMode.CONSOLE
                    },
                )
            }

            // Quick Actions: Fullscreen + Open in Browser + Copy code
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showFullscreen = true
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = "全屏沉浸预览",
                        tint = palette.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        launchExternalBrowser(context, renderedHtml)
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = "在外部浏览器中打开",
                        tint = palette.mutedText,
                        modifier = Modifier.size(17.dp),
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制代码",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Content Area with smooth transition
        AnimatedContent(
            targetState = viewMode,
            transitionSpec = {
                fadeIn(tween(MotionTokens.FadeDurationMs)) togetherWith fadeOut(tween(MotionTokens.ExitDurationMs))
            },
            label = "html-preview-toggle",
        ) { mode ->
            when (mode) {
                HtmlViewMode.PREVIEW -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 400.dp)
                            .background(if (isDark) Color(0xFF0F172A) else Color.White),
                    ) {
                        ChromiumWebViewContainer(
                            html = renderedHtml,
                            onConsoleMessage = { msg ->
                                if (consoleLogs.size >= 50) consoleLogs.removeAt(0)
                                consoleLogs.add(msg)
                            },
                            settleDelayMs = settleDelayMs,
                        )
                    }
                }
                HtmlViewMode.SOURCE -> {
                    val codeScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.codeBackground)
                            .then(if (wrapCode) Modifier else Modifier.horizontalScroll(codeScroll))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 19.sp,
                            ),
                            color = palette.codeText,
                            softWrap = wrapCode,
                        )
                    }
                }
                HtmlViewMode.CONSOLE -> {
                    val logScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 240.dp)
                            .background(palette.chrome)
                            .verticalScroll(logScroll)
                            .padding(12.dp),
                    ) {
                        if (consoleLogs.isEmpty()) {
                            Text(
                                text = "暂无 JS 控制台输出或错误信息",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                consoleLogs.forEach { log ->
                                    Text(
                                        text = log,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            lineHeight = 16.sp,
                                        ),
                                        color = if (log.contains("[ERROR]", ignoreCase = true)) palette.danger else palette.foreground,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // In-app Fullscreen Immersive Preview Dialog
    if (showFullscreen) {
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.canvas),
            ) {
                // Fullscreen Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.chrome)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { showFullscreen = false },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FullscreenExit,
                                contentDescription = "退出全屏",
                                tint = palette.foreground,
                            )
                        }
                        Text(
                            text = "全屏沉浸预览",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = { launchExternalBrowser(context, renderedHtml) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = "在外部浏览器中打开",
                                tint = palette.foreground,
                            )
                        }
                    }
                }

                // Fullscreen WebView Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(if (isDark) Color(0xFF0F172A) else Color.White),
                ) {
                    ChromiumWebViewContainer(
                        html = renderedHtml,
                        onConsoleMessage = { msg ->
                            if (consoleLogs.size >= 50) consoleLogs.removeAt(0)
                            consoleLogs.add(msg)
                        },
                        modifier = Modifier.fillMaxSize(),
                        settleDelayMs = settleDelayMs,
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Rendered still frames keep the list scrollable without a live page in the hierarchy. */
private object HtmlStillFrames {
    private val frames = android.util.LruCache<String, Bitmap>(2)

    fun get(html: String): Bitmap? = frames.get(html)

    fun put(html: String, frame: Bitmap) {
        frames.put(html, frame)
    }
}

private fun isMostlyTransparent(bitmap: Bitmap): Boolean {
    val stepX = (bitmap.width / 8).coerceAtLeast(1)
    val stepY = (bitmap.height / 8).coerceAtLeast(1)
    var opaque = 0
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            if (android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 16) opaque++
            x += stepX
        }
        y += stepY
    }
    return opaque < 4
}

/** Hardware-accelerated pages usually refuse View.draw, so fall back to a window copy. */
private suspend fun captureStillFrame(view: WebView): Bitmap? {
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) return null

    val window = view.context.findActivity()?.window
    if (window != null) {
        val copied = runCatching { copyFromWindow(view, window) }.getOrNull()
        if (copied != null) return copied
    }

    // Software fallback: renders the whole page on the CPU, so it stays last.
    val drawn = runCatching {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            view.draw(android.graphics.Canvas(bitmap))
        }
    }.getOrNull()
    if (drawn != null && !isMostlyTransparent(drawn)) return drawn
    drawn?.recycle()
    return null
}

private suspend fun copyFromWindow(view: WebView, window: Window): Bitmap? =
    suspendCancellableCoroutine { continuation ->
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val rect = Rect(
            location[0],
            location[1],
            location[0] + view.width,
            location[1] + view.height,
        )
        val windowRect = Rect(0, 0, window.decorView.width, window.decorView.height)
        if (!rect.intersect(windowRect) || rect.isEmpty) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        // 0.75x keeps text legible while cutting alloc, copy and upload by ~45%.
        val scale = 0.75f
        val bitmap = Bitmap.createBitmap(
            (rect.width() * scale).toInt().coerceAtLeast(1),
            (rect.height() * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        runCatching {
            PixelCopy.request(
                window,
                rect,
                bitmap,
                { result ->
                    if (continuation.isActive) {
                        continuation.resume(if (result == PixelCopy.SUCCESS) bitmap else null)
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure {
            if (continuation.isActive) continuation.resume(null)
        }
    }

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChromiumWebViewContainer(
    html: String,
    onConsoleMessage: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 400.dp),
    settleDelayMs: Long = 2600L,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    // Nothing mounts until asked: a live page costs a few hundred milliseconds to lay out.
    var running by remember(html) { mutableStateOf(false) }
    var frozen by remember(html) { mutableStateOf(false) }
    var stillFrame by remember(html) { mutableStateOf(HtmlStillFrames.get(html)) }
    val scrolling = ChatScrollingBus.isScrolling.value

    LaunchedEffect(scrolling) { if (scrolling) running = false }

    LaunchedEffect(webViewRef, running) {
        val view = webViewRef ?: return@LaunchedEffect
        if (!running) {
            if (!frozen) {
                view.evaluateJavascript(FREEZE_PAGE_JS, null)
                frozen = true
            }
            return@LaunchedEffect
        }
        if (frozen) {
            frozen = false
            view.reload()
        }
        // Let the page settle, then keep a still frame and drop the live view again.
        kotlinx.coroutines.delay(settleDelayMs)
        while (ChatScrollingBus.isScrolling.value) kotlinx.coroutines.delay(200)
        if (webViewRef !== view || !running) return@LaunchedEffect
        val captured = runCatching { captureStillFrame(view) }.getOrNull()
        if (captured != null) {
            HtmlStillFrames.put(html, captured)
            stillFrame = captured
        }
        running = false
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                webViewRef?.evaluateJavascript(FREEZE_PAGE_JS, null)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier) {
        val frame = stillFrame
        when {
            running -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> createEmbeddedPage(ctx, html) },
                update = { wv ->
                    if ((wv.tag as? PageTag)?.html != html) {
                        wv.tag = PageTag(html)
                        wv.loadDataWithBaseURL("https://localhost/", html, "text/html", "utf-8", null)
                    }
                    wv.webChromeClient = createConsoleClient(onConsoleMessage)
                    if (webViewRef !== wv) webViewRef = wv
                },
                onRelease = { wv ->
                    wv.stopLoading()
                    wv.destroy()
                    if (webViewRef === wv) webViewRef = null
                    frozen = false
                },
            )

            frame != null -> androidx.compose.foundation.Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = "HTML 预览快照",
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )

            else -> RunPreviewPlaceholder(onRun = { running = true })
        }

        if (!running && frame != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { running = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "播放动效",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "播放动效",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun RunPreviewPlaceholder(onRun: () -> Unit) {
    val palette = LocalKeyCodePalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.cardAlt.copy(alpha = 0.6f))
            .clickable { onRun() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = "点击运行交互预览",
                color = palette.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "运行后会自动生成静态快照，保持列表流畅",
                color = palette.mutedText,
                fontSize = 10.sp,
            )
        }
    }
}

private fun createConsoleClient(onConsoleMessage: (String) -> Unit) = object : WebChromeClient() {
    override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
        cm?.message()?.let { message -> onConsoleMessage("[${cm.messageLevel()}] $message") }
        return true
    }
}

/**
 * Chromium initialisation costs a few hundred milliseconds and happens on the main thread.
 * Preparing one instance right after app start keeps that cost out of the first thread opened.
 */
internal object EmbeddedWebWarmer {
    private var warm: WebView? = null
    private var started = false

    fun prepare(context: Context) {
        if (started || warm != null) return
        started = true
        val startedAt = android.os.SystemClock.uptimeMillis()
        warm = runCatching { WebView(context.applicationContext) }.getOrNull()
        android.util.Log.d(
            "KeyCodePerf",
            "webview warm-up took " + (android.os.SystemClock.uptimeMillis() - startedAt) + "ms",
        )
    }

    fun take(): WebView? = warm.also { warm = null }
}

private class PageTag(val html: String) {
    var loaded = false
}

private fun createEmbeddedPage(context: Context, html: String): WebView {
    val page = EmbeddedWebWarmer.take() ?: WebView(context)
    return page.apply {
    setLayerType(View.LAYER_TYPE_HARDWARE, null)
    setBackgroundColor(android.graphics.Color.TRANSPARENT)

    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        useWideViewPort = true
        loadWithOverviewMode = true
        cacheMode = WebSettings.LOAD_DEFAULT
        // CDN libraries (Tailwind, Chart.js, Lucide, FontAwesome) load over https from a local origin
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        builtInZoomControls = true
        displayZoomControls = false
        setSupportZoom(true)
        mediaPlaybackRequiresUserGesture = false
    }

    isVerticalScrollBarEnabled = true
    isHorizontalScrollBarEnabled = true

    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            if (uri.scheme == "http" || uri.scheme == "https") {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
                return true
            }
            return false
        }
    }

    tag = PageTag(html)
    loadDataWithBaseURL("https://localhost/", html, "text/html", "utf-8", null)
    }
}

private fun launchExternalBrowser(context: Context, html: String) {
    runCatching {
        val tempFile = File(context.cacheDir, "keycode_preview.html")
        tempFile.writeText(html)
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            tempFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/html")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "在外部浏览器中打开").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }.onFailure { err ->
        Toast.makeText(context, "无法唤起浏览器: ${err.message}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun HtmlTabChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(8.dp)

    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) palette.accent else palette.mutedText,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) palette.accent else palette.mutedText,
        )
    }
}
