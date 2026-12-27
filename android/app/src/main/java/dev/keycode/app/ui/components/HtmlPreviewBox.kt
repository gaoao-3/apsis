package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import java.io.File
import kotlin.math.abs

private enum class HtmlViewMode { PREVIEW, SOURCE, CONSOLE }

/**
 * Injected once per WebView load before any user script executes:
 * - Intercepts requestAnimationFrame / cancelAnimationFrame + CSS animations so chat list
 *   scrolling can pause GPU work without blanking or reloading the page.
 * - Reports rendered content height via ResizeObserver so inline cards fit tightly without
 *   leaving blank viewport space or triggering runaway 100vh feedback loops.
 */
private const val RUNTIME_SHIM_SCRIPT = """<script>
(function(){
  if (window.__kcInit) return;
  window.__kcInit = true;
  var origRaf = window.requestAnimationFrame ? window.requestAnimationFrame.bind(window) : null;
  var origCancel = window.cancelAnimationFrame ? window.cancelAnimationFrame.bind(window) : null;
  var paused = false;
  var nextId = 1;
  var queued = [];
  if (origRaf) {
    window.requestAnimationFrame = function(cb) {
      if (!paused) return origRaf(cb);
      var id = -(nextId++);
      queued.push({ id: id, cb: cb });
      return id;
    };
    window.cancelAnimationFrame = function(id) {
      if (id < 0) {
        for (var i = queued.length - 1; i >= 0; i--) {
          if (queued[i].id === id) queued.splice(i, 1);
        }
      } else if (origCancel) {
        origCancel(id);
      }
    };
  }
  var pausedAnims = [];
  var lastH = 0;
  var timer = null;
  var dirtyMeasure = false;
  var reportCount = 0;
  function canMeasure() {
    return !!(window.KeyCodePreview &&
      window.KeyCodePreview.shouldMeasure &&
      window.KeyCodePreview.shouldMeasure());
  }
  function measureNow() {
    try {
      if (paused || reportCount >= 16 || !canMeasure()) return;
      var doc = document.documentElement;
      var body = document.body;
      if (!doc || !body) return;
      var bodyRect = body.getBoundingClientRect();
      var cs = window.getComputedStyle ? window.getComputedStyle(body) : null;
      var mt = cs ? (parseFloat(cs.marginTop) || 0) : 0;
      var mb = cs ? (parseFloat(cs.marginBottom) || 0) : 0;
      var h = Math.max(
        (bodyRect ? bodyRect.height : 0) + mt + mb,
        body.scrollHeight || 0
      );
      if (doc.scrollHeight && doc.scrollHeight > (window.innerHeight || 0)) {
        h = Math.max(h, doc.scrollHeight);
      }
      var scale = (window.visualViewport && window.visualViewport.scale) ? window.visualViewport.scale : 1;
      if (scale > 0 && scale < 0.99) {
        h = h * scale;
      }
      var px = Math.ceil(h);
      if (px > 0 && Math.abs(px - lastH) >= 4) {
        lastH = px;
        reportCount++;
        window.KeyCodePreview.reportHeight(px);
      }
    } catch (e) {}
  }
  window.__kcMeasure = function() {
    if (!canMeasure()) return;
    if (paused) {
      dirtyMeasure = true;
      return;
    }
    if (timer) return;
    timer = setTimeout(function() {
      timer = null;
      measureNow();
    }, 48);
  };
  window.__kcSetPaused = function(p) {
    var next = !!p;
    if (paused === next) return;
    paused = next;
    try {
      if (document.getAnimations) {
        if (paused) {
          pausedAnims = [];
          var anims = document.getAnimations();
          for (var i = 0; i < anims.length; i++) {
            try {
              if (anims[i].playState === 'running') {
                anims[i].pause();
                pausedAnims.push(anims[i]);
              }
            } catch (e) {}
          }
        } else {
          for (var i = 0; i < pausedAnims.length; i++) {
            try { pausedAnims[i].play(); } catch (e) {}
          }
          pausedAnims = [];
        }
      }
    } catch (e) {}
    if (!paused && origRaf && queued.length > 0) {
      var batch = queued;
      queued = [];
      for (var j = 0; j < batch.length; j++) {
        origRaf(batch[j].cb);
      }
    }
    if (!paused && dirtyMeasure) {
      dirtyMeasure = false;
      window.__kcMeasure();
    }
  };
  function attachObservers() {
    if (!canMeasure()) return;
    measureNow();
    if (typeof ResizeObserver !== 'undefined') {
      var target = document.body || document.documentElement;
      if (target) {
        var ro = new ResizeObserver(window.__kcMeasure);
        ro.observe(target);
      }
    }
    if (document.fonts && document.fonts.ready) {
      document.fonts.ready.then(window.__kcMeasure);
    }
  }
  if (!window.apsis) {
    var kb = window.KeyCodePreview;
    var isDarkPref = !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    window.apsis = {
      theme: isDarkPref ? 'dark' : 'light',
      viewport: 'mobile',
      copyText: function(t) { try { return !!(kb && kb.copyText && t != null && kb.copyText(String(t))); } catch (_) { return false; } },
      toast: function(m) { try { if (kb && kb.toast && m) kb.toast(String(m)); } catch (_) {} },
      haptic: function(s) { try { if (kb && kb.haptic) kb.haptic(s ? String(s) : 'light'); } catch (_) {} }
    };
  }
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', attachObservers, { once: true });
  } else {
    attachObservers();
  }
  window.addEventListener('load', measureNow, { once: true });
})();
</script>"""

private const val VIEWPORT_META =
    "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes\">"

private data class HtmlCacheKey(
    val length: Int,
    val hash64: Long,
    val isDark: Boolean,
    val lang: String,
)

private fun buildHtmlCacheKey(
    code: String,
    isDark: Boolean,
    lang: String,
): HtmlCacheKey {
    // 64-bit FNV-1a gives compact keys without pinning large HTML strings in caches.
    var h = -0x340d631b7bdddcdbL
    for (i in 0 until code.length) {
        h = (h xor code[i].code.toLong()) * 0x100000001b3L
    }
    return HtmlCacheKey(
        length = code.length,
        hash64 = h,
        isDark = isDark,
        lang = lang.lowercase(),
    )
}

private fun findOpenTagEnd(
    html: String,
    tagName: String,
): Int {
    val needle = "<$tagName"
    var searchFrom = 0
    while (searchFrom < html.length) {
        val idx = html.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
        if (idx < 0) return -1
        val after = idx + needle.length
        if (after < html.length) {
            val next = html[after]
            if (next == '>' || next.isWhitespace() || next == '/') {
                val closeIdx = html.indexOf('>', startIndex = after)
                if (closeIdx >= 0) return closeIdx + 1
                return -1
            }
        }
        searchFrom = after
    }
    return -1
}

internal fun injectPreviewRuntimeShim(html: String): String {
    val headEnd = findOpenTagEnd(html, "head")
    if (headEnd > 0) {
        return html.substring(0, headEnd) + "\n" + RUNTIME_SHIM_SCRIPT + html.substring(headEnd)
    }
    val htmlEnd = findOpenTagEnd(html, "html")
    if (htmlEnd > 0) {
        return html.substring(0, htmlEnd) + "\n" + RUNTIME_SHIM_SCRIPT + html.substring(htmlEnd)
    }
    return "$RUNTIME_SHIM_SCRIPT\n$html"
}

private fun firstNonWhitespaceIndex(text: String): Int {
    var i = 0
    while (i < text.length && text[i].isWhitespace()) i++
    return i
}

private fun startsWithIgnoreCaseAtFirstNonWs(
    text: String,
    prefix: String,
): Boolean {
    val start = firstNonWhitespaceIndex(text)
    if (start + prefix.length > text.length) return false
    return text.regionMatches(start, prefix, 0, prefix.length, ignoreCase = true)
}

internal fun isHtmlOrSvgSnippet(
    lang: String,
    code: String,
): Boolean =
    lang.equals("html", ignoreCase = true) ||
        lang.equals("htm", ignoreCase = true) ||
        lang.equals("svg", ignoreCase = true) ||
        startsWithIgnoreCaseAtFirstNonWs(code, "<html") ||
        startsWithIgnoreCaseAtFirstNonWs(code, "<!DOCTYPE html") ||
        (startsWithIgnoreCaseAtFirstNonWs(code, "<svg") && code.indexOf("<html", ignoreCase = true) < 0)

internal fun preprocessHtmlDocument(
    code: String,
    isDark: Boolean,
    lang: String,
    includeRuntimeShim: Boolean = false,
): String {
    val isSvg =
        lang.equals("svg", ignoreCase = true) ||
            (startsWithIgnoreCaseAtFirstNonWs(code, "<svg") && code.indexOf("<html", ignoreCase = true) < 0)
    val hasFullDoc =
        startsWithIgnoreCaseAtFirstNonWs(code, "<!DOCTYPE") ||
            startsWithIgnoreCaseAtFirstNonWs(code, "<html")

    val bgHex = if (isDark) "#0F172A" else "#FFFFFF"
    val textHex = if (isDark) "#F8FAFC" else "#0F172A"
    val accentHex = "#3B82F6"
    val borderHex = if (isDark) "#334155" else "#E2E8F0"
    val shim = if (includeRuntimeShim) "\n$RUNTIME_SHIM_SCRIPT" else ""

    return if (isSvg) {
        """
        <!DOCTYPE html>
        <html>
        <head>$shim
          <meta charset="utf-8">
          $VIEWPORT_META
          <style>
            * { box-sizing: border-box; }
            html, body {
              margin: 0; padding: 12px;
              background: transparent;
              display: flex; justify-content: center; align-items: center;
            }
            svg { max-width: 100%; height: auto; display: block; }
          </style>
        </head>
        <body>$code</body>
        </html>
        """.trimIndent()
    } else if (!hasFullDoc) {
        """
        <!DOCTYPE html>
        <html>
        <head>$shim
          <meta charset="utf-8">
          $VIEWPORT_META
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
        val needsViewport = !code.contains("viewport", ignoreCase = true)
        val injection =
            buildString {
                if (includeRuntimeShim) {
                    append('\n')
                    append(RUNTIME_SHIM_SCRIPT)
                }
                if (needsViewport) {
                    append('\n')
                    append(VIEWPORT_META)
                }
            }
        if (injection.isEmpty()) {
            code
        } else {
            val headEnd = findOpenTagEnd(code, "head")
            if (headEnd > 0) {
                code.substring(0, headEnd) + injection + code.substring(headEnd)
            } else {
                val htmlEnd = findOpenTagEnd(code, "html")
                if (htmlEnd > 0) {
                    code.substring(0, htmlEnd) + injection + code.substring(htmlEnd)
                } else {
                    "$injection\n$code"
                }
            }
        }
    }
}

private object PreparedHtmlCache {
    private val cache =
        object : LruCache<HtmlCacheKey, String>(2_000_000) {
            override fun sizeOf(
                key: HtmlCacheKey,
                value: String,
            ): Int = value.length.coerceAtLeast(1)
        }

    fun getOrPrepare(
        key: HtmlCacheKey,
        code: String,
        isDark: Boolean,
        lang: String,
    ): String {
        cache.get(key)?.let { return it }
        val prepared = preprocessHtmlDocument(code, isDark, lang, includeRuntimeShim = true)
        if (prepared.length <= 512_000) {
            cache.put(key, prepared)
        }
        return prepared
    }

    fun evictAll(): Int {
        val count = cache.size()
        cache.evictAll()
        return if (count > 0) 1 else 0
    }
}

/**
 * Caches measured CSS heights per compact HTML key so LazyColumn recycling restores the exact
 * card height on frame 0 without layout jumps or retaining full HTML strings.
 */
private object HtmlMeasuredHeights {
    private val heights = LruCache<HtmlCacheKey, Int>(96)

    fun get(key: HtmlCacheKey): Int? = heights.get(key)

    fun put(
        key: HtmlCacheKey,
        dp: Int,
    ) {
        heights.put(key, dp)
    }
}

/**
 * Limits concurrent initial Chromium page loads so opening a thread with many HTML/Mermaid cards
 * stays smooth instead of saturating the main/renderer threads simultaneously.
 */
private object WebLoadGate {
    private val semaphore = Semaphore(permits = 2)

    fun tryAcquire(): Boolean = semaphore.tryAcquire()

    suspend fun acquire() {
        semaphore.acquire()
    }

    fun release() {
        semaphore.release()
    }
}

private class LoadPermitHolder(
    initiallyAcquired: Boolean,
) : RememberObserver {
    var held: Boolean = initiallyAcquired
        private set

    fun markAcquired() {
        held = true
    }

    fun releaseIfHeld() {
        if (held) {
            held = false
            WebLoadGate.release()
        }
    }

    override fun onRemembered() = Unit

    override fun onForgotten() {
        releaseIfHeld()
    }

    override fun onAbandoned() {
        releaseIfHeld()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewBox(
    code: String,
    lang: String = "html",
    modifier: Modifier = Modifier,
    wrapCode: Boolean = false,
    sourceCode: String = code,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.18f

    var viewMode by remember { mutableStateOf(HtmlViewMode.PREVIEW) }
    var showFullscreen by remember { mutableStateOf(false) }
    val consoleLogs = remember { mutableStateListOf<String>() }
    val cardBgColor = if (isDark) Color(0xFF0F172A) else Color.White
    val cardBgArgb = if (isDark) 0xFF0F172A.toInt() else android.graphics.Color.WHITE
    val onConsoleMsg: (String) -> Unit =
        remember(consoleLogs) {
            { msg: String ->
                if (consoleLogs.size >= 50) consoleLogs.removeAt(0)
                consoleLogs.add(msg)
                Unit
            }
        }

    val shape = RoundedCornerShape(14.dp)
    val isCompactDiagram =
        remember(code, lang) {
            lang.equals("mermaid", ignoreCase = true) ||
                lang.equals("svg", ignoreCase = true) ||
                (startsWithIgnoreCaseAtFirstNonWs(code, "<svg") && code.indexOf("<html", ignoreCase = true) < 0)
        }

    val cacheKey = remember(code, isDark, lang) { buildHtmlCacheKey(code, isDark, lang) }
    val runtimeHtml =
        remember(cacheKey) {
            PreparedHtmlCache.getOrPrepare(cacheKey, code, isDark, lang)
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.cardAlt)
                .border(1.dp, palette.separator, shape),
    ) {
        // Tab header: [ 预览 ] [ 源码 ] [ 日志 ] + Action buttons
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(palette.cardAlt)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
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
                        launchExternalBrowser(
                            context,
                            preprocessHtmlDocument(code, isDark, lang, includeRuntimeShim = false),
                        )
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
                        clipboard.setText(AnnotatedString(sourceCode))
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

        when (viewMode) {
            HtmlViewMode.PREVIEW -> {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(cardBgColor),
                ) {
                    ChromiumWebViewContainer(
                        runtimeHtml = runtimeHtml,
                        cacheKey = cacheKey,
                        onConsoleMessage = onConsoleMsg,
                        autoSize = true,
                        minHeightDp = if (isCompactDiagram) 88 else 120,
                        maxHeightDp = 420,
                        defaultHeightDp = if (isCompactDiagram) 136 else 200,
                        backgroundColorArgb = cardBgArgb,
                        enableZoom = false,
                    )
                }
            }

            HtmlViewMode.SOURCE -> {
                val codeScroll = rememberScrollState()
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(palette.codeBackground)
                            .then(if (wrapCode) Modifier else Modifier.horizontalScroll(codeScroll))
                            .padding(12.dp),
                ) {
                    Text(
                        text = sourceCode,
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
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
                    modifier =
                        Modifier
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
                                    style =
                                        MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                            lineHeight = 16.sp,
                                        ),
                                    color =
                                        if (log.contains("[ERROR]", ignoreCase = true)) {
                                            palette.danger
                                        } else {
                                            palette.foreground
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullscreen) {
        var fullscreenReloadNonce by remember { mutableIntStateOf(0) }
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(palette.canvas)
                        .statusBarsPadding()
                        .navigationBarsPadding(),
            ) {
                Row(
                    modifier =
                        Modifier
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

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                fullscreenReloadNonce++
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "重新加载页面",
                                tint = palette.foreground,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                launchExternalBrowser(
                                    context,
                                    preprocessHtmlDocument(code, isDark, lang, includeRuntimeShim = false),
                                )
                            },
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

                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(cardBgColor),
                ) {
                    ChromiumWebViewContainer(
                        runtimeHtml = runtimeHtml,
                        cacheKey = cacheKey,
                        onConsoleMessage = onConsoleMsg,
                        modifier = Modifier.fillMaxSize(),
                        autoSize = false,
                        backgroundColorArgb = cardBgArgb,
                        enableZoom = true,
                        reloadNonce = fullscreenReloadNonce,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.LoadingBarOverlay(
    loadProgress: IntState,
    pageLoaded: MutableState<Boolean>,
    accentColor: Color,
) {
    val loaded = pageLoaded.value
    val progress = loadProgress.intValue
    if (!loaded && progress in 1..99) {
        LinearProgressIndicator(
            progress = { progress / 100f },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.TopCenter),
            color = accentColor,
            trackColor = Color.Transparent,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChromiumWebViewContainer(
    runtimeHtml: String,
    cacheKey: HtmlCacheKey,
    onConsoleMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoSize: Boolean = true,
    minHeightDp: Int = 120,
    maxHeightDp: Int = 440,
    defaultHeightDp: Int = 200,
    backgroundColorArgb: Int = android.graphics.Color.TRANSPARENT,
    enableZoom: Boolean = true,
    reloadNonce: Int = 0,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current

    var webViewRef by remember { mutableStateOf<KeyCodePreviewWebView?>(null) }
    val loadProgress = remember(cacheKey) { mutableIntStateOf(0) }
    val pageLoaded = remember(cacheKey) { mutableStateOf(false) }

    val permitHolder =
        remember(cacheKey, autoSize) {
            LoadPermitHolder(autoSize && !ChatScrollingBus.isScrolling.value && WebLoadGate.tryAcquire())
        }
    var canMount by remember(cacheKey, autoSize) { mutableStateOf(!autoSize || permitHolder.held) }

    var measuredDp by remember(cacheKey, minHeightDp, maxHeightDp, defaultHeightDp) {
        mutableIntStateOf((HtmlMeasuredHeights.get(cacheKey) ?: defaultHeightDp).coerceIn(minHeightDp, maxHeightDp))
    }
    var pendingMeasuredDp by remember(cacheKey) { mutableIntStateOf(-1) }

    // Wait for list scroll to settle + acquire a load slot before mounting new inline WebViews.
    LaunchedEffect(cacheKey, autoSize) {
        if (!autoSize) return@LaunchedEffect
        try {
            if (!canMount) {
                while (true) {
                    if (ChatScrollingBus.isScrolling.value) {
                        snapshotFlow { ChatScrollingBus.isScrolling.value }.first { !it }
                        delay(40)
                    }
                    if (!ChatScrollingBus.isScrolling.value) {
                        WebLoadGate.acquire()
                        permitHolder.markAcquired()
                        canMount = true
                        break
                    }
                }
            }
            if (permitHolder.held) {
                // Safety timeout so an unreachable CDN never starves other cards.
                delay(1200)
                permitHolder.releaseIfHeld()
            }
        } finally {
            permitHolder.releaseIfHeld()
        }
    }

    // Observe scrolling via snapshotFlow so start/stop never recomposes the card or AndroidView.
    LaunchedEffect(webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        snapshotFlow { ChatScrollingBus.isScrolling.value }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling) {
                    view.evaluateJavascript("window.__kcSetPaused && window.__kcSetPaused(true);", null)
                } else {
                    view.evaluateJavascript("window.__kcSetPaused && window.__kcSetPaused(false);", null)
                    if (autoSize && pendingMeasuredDp > 0) {
                        val clamped = pendingMeasuredDp.coerceIn(minHeightDp, maxHeightDp)
                        pendingMeasuredDp = -1
                        if (abs(clamped - measuredDp) >= 2) {
                            measuredDp = clamped
                            HtmlMeasuredHeights.put(cacheKey, clamped)
                        }
                    }
                }
            }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer =
            LifecycleEventObserver { _, event ->
                val wv = webViewRef ?: return@LifecycleEventObserver
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        wv.evaluateJavascript("window.__kcSetPaused && window.__kcSetPaused(true);", null)
                        wv.onPause()
                    }

                    Lifecycle.Event.ON_START -> {
                        wv.onResume()
                        if (!ChatScrollingBus.isScrolling.value) {
                            wv.evaluateJavascript("window.__kcSetPaused && window.__kcSetPaused(false);", null)
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latestHapticEnabled by rememberUpdatedState(dev.keycode.app.ui.theme.LocalHapticFeedbackEnabled.current)
    val containerModifier =
        if (autoSize) {
            modifier
                .fillMaxWidth()
                .height(measuredDp.coerceIn(minHeightDp, maxHeightDp).dp)
        } else {
            modifier
        }

    Box(modifier = containerModifier) {
        if (canMount) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx -> EmbeddedWebWarmer.acquire(ctx) },
                update = { wv ->
                    val previewWv = wv as KeyCodePreviewWebView
                    previewWv.nestedScrollEnabled = autoSize
                    if (previewWv.lastBgArgb != backgroundColorArgb) {
                        previewWv.lastBgArgb = backgroundColorArgb
                        previewWv.setBackgroundColor(backgroundColorArgb)
                    }
                    if (previewWv.lastZoomEnabled != enableZoom) {
                        previewWv.lastZoomEnabled = enableZoom
                        previewWv.settings.setSupportZoom(enableZoom)
                        previewWv.settings.builtInZoomControls = enableZoom
                    }

                    val slot = previewWv.tag as? WebViewSlot
                    if (slot != null) {
                        slot.onConsoleMessage = onConsoleMessage
                        slot.onProgress = { progress -> loadProgress.intValue = progress }
                        slot.onPageFinished = { view ->
                            pageLoaded.value = true
                            loadProgress.intValue = 100
                            permitHolder.releaseIfHeld()
                            val scrollingNow = ChatScrollingBus.isScrolling.value
                            view.evaluateJavascript(
                                "window.__kcSetPaused && window.__kcSetPaused($scrollingNow);" +
                                    "window.__kcMeasure && window.__kcMeasure();",
                                null,
                            )
                        }
                        slot.bridge.onHeightPx =
                            if (autoSize) {
                                { cssPx ->
                                    if (cssPx > 0) {
                                        val clamped = cssPx.coerceIn(minHeightDp, maxHeightDp)
                                        if (ChatScrollingBus.isScrolling.value) {
                                            pendingMeasuredDp = clamped
                                        } else if (abs(clamped - measuredDp) >= 2) {
                                            measuredDp = clamped
                                            HtmlMeasuredHeights.put(cacheKey, clamped)
                                        }
                                    }
                                }
                            } else {
                                null
                            }

                        slot.bridge.onCopyText = { text ->
                            runCatching {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Apsis HTML", text))
                                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                                true
                            }.getOrDefault(false)
                        }
                        slot.bridge.onToast = { msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        slot.bridge.onHaptic = { style ->
                            if (latestHapticEnabled) {
                                val constant = when (style) {
                                    "long", "heavy" -> HapticFeedbackConstants.LONG_PRESS
                                    "confirm", "medium" -> HapticFeedbackConstants.CONTEXT_CLICK
                                    else -> HapticFeedbackConstants.CLOCK_TICK
                                }
                                previewWv.performHapticFeedback(constant)
                            }
                        }

                        if (slot.cacheKey != cacheKey || slot.reloadNonce != reloadNonce) {
                            slot.cacheKey = cacheKey
                            slot.reloadNonce = reloadNonce
                            pageLoaded.value = false
                            loadProgress.intValue = 5
                            previewWv.loadDataWithBaseURL("https://localhost/", runtimeHtml, "text/html", "utf-8", null)
                        }
                    }
                    if (webViewRef !== previewWv) webViewRef = previewWv
                },
                onRelease = { wv ->
                    if (webViewRef === wv) webViewRef = null
                    permitHolder.releaseIfHeld()
                    EmbeddedWebWarmer.release(wv as KeyCodePreviewWebView)
                },
            )

            LoadingBarOverlay(
                loadProgress = loadProgress,
                pageLoaded = pageLoaded,
                accentColor = palette.accent,
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "准备渲染…",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText.copy(alpha = 0.7f),
                )
            }
        }
    }
}

internal class KeyCodePreviewWebView(
    context: Context,
) : WebView(context) {
    var nestedScrollEnabled: Boolean = true
    var lastBgArgb: Int = Int.MIN_VALUE
    var lastZoomEnabled: Boolean? = null

    private var lastX = 0f
    private var lastY = 0f
    private var disallowing = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!nestedScrollEnabled) {
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                val canScrollAny =
                    canScrollVertically(-1) || canScrollVertically(1) ||
                        canScrollHorizontally(-1) || canScrollHorizontally(1)
                if (canScrollAny) {
                    disallowing = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else {
                    disallowing = false
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    val allowWebScroll =
                        if (abs(dy) >= abs(dx)) {
                            val dir = if (dy > 0f) -1 else 1
                            canScrollVertically(dir)
                        } else {
                            val dir = if (dx > 0f) -1 else 1
                            canScrollHorizontally(dir)
                        }
                    if (allowWebScroll != disallowing) {
                        disallowing = allowWebScroll
                        parent?.requestDisallowInterceptTouchEvent(allowWebScroll)
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (disallowing) {
                    disallowing = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        return super.onTouchEvent(event)
    }
}

private class PreviewBridge {
    @Volatile
    var onHeightPx: ((Int) -> Unit)? = null

    @Volatile
    var onCopyText: ((String) -> Boolean)? = null

    @Volatile
    var onToast: ((String) -> Unit)? = null

    @Volatile
    var onHaptic: ((String) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun shouldMeasure(): Boolean = onHeightPx != null

    @JavascriptInterface
    fun reportHeight(cssPx: Int) {
        if (cssPx <= 0 || onHeightPx == null) return
        mainHandler.post { onHeightPx?.invoke(cssPx) }
    }

    @JavascriptInterface
    fun copyText(text: String?): Boolean {
        val clean = text ?: return false
        mainHandler.post { onCopyText?.invoke(clean) }
        return true
    }

    @JavascriptInterface
    fun toast(message: String?) {
        val clean = message?.trim().orEmpty().take(160)
        if (clean.isNotEmpty()) {
            mainHandler.post { onToast?.invoke(clean) }
        }
    }

    @JavascriptInterface
    fun haptic(style: String?) {
        val clean = style?.trim().orEmpty().lowercase()
        mainHandler.post { onHaptic?.invoke(clean) }
    }
}

private class WebViewSlot(
    val bridge: PreviewBridge,
    val appContext: Context,
) {
    var cacheKey: HtmlCacheKey? = null
    var reloadNonce: Int = -1
    var onPageFinished: ((WebView) -> Unit)? = null
    var onConsoleMessage: ((String) -> Unit)? = null
    var onProgress: ((Int) -> Unit)? = null
}

/**
 * Maintains a bounded pool of pre-warmed WebViews so opening threads or scrolling past
 * HTML/Mermaid cards reuses existing renderer instances instead of paying Chromium startup
 * and teardown costs repeatedly.
 */
internal object EmbeddedWebWarmer {
    private const val MAX_POOL_SIZE = 4
    private val pool = ArrayDeque<KeyCodePreviewWebView>(MAX_POOL_SIZE)
    private var prepared = false
    private var callbacksRegistered = false
    private var idleWarmScheduled = false
    private var underMemoryPressure = false

    /**
     * 响应应用级 onTrimMemory：
     * - 退后台（BACKGROUND_IDLE）：彻底释放所有空闲池化 WebView（不再后台常驻 1 个空闲 Chromium 渲染实例）
     * - 中/重度压力（MODERATE / AGGRESSIVE）：额外清空预处理 HTML 字符串缓存并抑制空闲预热
     */
    fun trimForMemory(action: dev.keycode.app.data.MemoryTrimAction): Int {
        var released = 0
        when (action) {
            dev.keycode.app.data.MemoryTrimAction.NONE -> return 0
            dev.keycode.app.data.MemoryTrimAction.BACKGROUND_IDLE -> {
                underMemoryPressure = false
                while (pool.isNotEmpty()) {
                    runCatching { pool.removeLast().destroy() }
                    released++
                }
                prepared = false
            }
            dev.keycode.app.data.MemoryTrimAction.MODERATE,
            dev.keycode.app.data.MemoryTrimAction.AGGRESSIVE,
            -> {
                underMemoryPressure = true
                while (pool.isNotEmpty()) {
                    runCatching { pool.removeLast().destroy() }
                    released++
                }
                prepared = false
                released += PreparedHtmlCache.evictAll()
            }
        }
        return released
    }

    private fun ensureMemoryCallbacks(appCtx: Context) {
        if (callbacksRegistered) return
        callbacksRegistered = true
        // 内存回收统一由 KeyCodeApp.onTrimMemory -> AppMemoryTrimmer 调度，避免重复注册 ComponentCallbacks2
        dev.keycode.app.data.AppMemoryTrimmer.register("embedded-web-warmer") { action ->
            trimForMemory(action)
        }
    }

    private fun scheduleIdleReplenish(appCtx: Context) {
        if (idleWarmScheduled || underMemoryPressure || pool.isNotEmpty()) return
        idleWarmScheduled = true
        Looper.myQueue().addIdleHandler {
            idleWarmScheduled = false
            if (!underMemoryPressure && pool.isEmpty()) {
                runCatching {
                    createConfiguredWebView(appCtx).apply {
                        onPause()
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                    }
                }.getOrNull()?.let { pool.addLast(it) }
            }
            false
        }
    }

    fun prepare(context: Context) {
        val appCtx = context.applicationContext
        ensureMemoryCallbacks(appCtx)
        if (prepared || pool.isNotEmpty()) return
        prepared = true
        val startedAt = SystemClock.uptimeMillis()
        val webView =
            runCatching {
                createConfiguredWebView(appCtx).apply {
                    onPause()
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                }
            }.getOrNull()
        if (webView != null) {
            pool.addLast(webView)
        }
        android.util.Log.d(
            "ApsisPerf",
            "webview warm-up took " + (SystemClock.uptimeMillis() - startedAt) + "ms",
        )
    }

    fun acquire(context: Context): KeyCodePreviewWebView {
        val appCtx = context.applicationContext
        ensureMemoryCallbacks(appCtx)
        underMemoryPressure = false
        val pooled = pool.removeFirstOrNull()
        if (pooled != null) {
            (pooled.context as? MutableContextWrapper)?.baseContext = context
            pooled.onResume()
            pooled.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            if (pool.isEmpty()) {
                scheduleIdleReplenish(appCtx)
            }
            return pooled
        }
        val fresh =
            createConfiguredWebView(context).apply {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            }
        scheduleIdleReplenish(appCtx)
        return fresh
    }

    fun release(webView: KeyCodePreviewWebView) {
        webView.stopLoading()
        val slot = webView.tag as? WebViewSlot
        slot?.let {
            it.cacheKey = null
            it.reloadNonce = -1
            it.onPageFinished = null
            it.onConsoleMessage = null
            it.onProgress = null
            it.bridge.onHeightPx = null
            it.bridge.onCopyText = null
            it.bridge.onToast = null
            it.bridge.onHaptic = null
        }
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.loadUrl("about:blank")
        webView.clearHistory()
        webView.scrollTo(0, 0)
        webView.setInitialScale(0)
        (webView.context as? MutableContextWrapper)?.baseContext = slot?.appContext ?: webView.context.applicationContext
        if (!underMemoryPressure && pool.size < MAX_POOL_SIZE) {
            webView.onPause()
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
            pool.addLast(webView)
        } else {
            webView.destroy()
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(context: Context): KeyCodePreviewWebView {
    val appCtx = context.applicationContext
    val wrappedCtx = MutableContextWrapper(context)
    val slot = WebViewSlot(bridge = PreviewBridge(), appContext = appCtx)

    return KeyCodePreviewWebView(wrappedCtx).apply {
        // Default hardware-accelerated draw avoids allocating an extra offscreen FBO layer per card.
        setLayerType(View.LAYER_TYPE_NONE, null)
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
            // 禁止 HTTPS 上下文混载明文 HTTP 资源
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            offscreenPreRaster = false
            setNeedInitialFocus(false)
        }

        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = true

        tag = slot
        addJavascriptInterface(slot.bridge, "ApsisPreview")
        addJavascriptInterface(slot.bridge, "KeyCodePreview")

        webChromeClient =
            object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?,
                ): Boolean {
                    val wv = view ?: return false
                    return attachWebViewWindowOpenRouter(wv, resultMsg) { rawUrl ->
                        val lower = rawUrl.lowercase()
                        if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                            dispatchAppDeepLinkToMainActivity(slot.appContext, rawUrl)
                        } else {
                            openExternalUriSafely(slot.appContext, rawUrl)
                        }
                    }
                }

                override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                    cm?.message()?.let { message ->
                        slot.onConsoleMessage?.invoke("[${cm.messageLevel()}] $message")
                    }
                    return true
                }

                override fun onProgressChanged(
                    view: WebView?,
                    newProgress: Int,
                ) {
                    slot.onProgress?.invoke(newProgress)
                }
            }

        webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val uri = request?.url ?: return false
                    val url = uri.toString().trim()
                    val lower = url.lowercase()
                    if (lower.startsWith("about:") || lower.startsWith("data:")) {
                        return false
                    }
                    if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                        dispatchAppDeepLinkToMainActivity(slot.appContext, url)
                        return true
                    }
                    if (lower.startsWith("intent:") ||
                        lower.startsWith("http://") ||
                        lower.startsWith("https://") ||
                        lower.startsWith("mailto:") ||
                        lower.startsWith("tel:") ||
                        lower.startsWith("sms:") ||
                        lower.startsWith("geo:")
                    ) {
                        openExternalUriSafely(slot.appContext, url)
                        return true
                    }
                    return true
                }

                override fun onPageFinished(
                    view: WebView?,
                    url: String?,
                ) {
                    if (view == null || url == "about:blank") return
                    (view.tag as? WebViewSlot)?.onPageFinished?.invoke(view)
                }
            }
    }
}

private fun launchExternalBrowser(
    context: Context,
    html: String,
) {
    runCatching {
        val tempFile = File(context.cacheDir, "apsis_preview.html")
        tempFile.writeText(html)
        val uri =
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile,
            )
        val intent =
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/html")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        val chooser =
            Intent.createChooser(intent, "在外部浏览器中打开").apply {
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
        modifier =
            Modifier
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
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
            color = if (selected) palette.accent else palette.mutedText,
        )
    }
}
