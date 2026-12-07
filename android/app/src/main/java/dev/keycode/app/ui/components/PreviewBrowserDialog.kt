package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.DiscoveredLocalServer
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.roundToInt

enum class PreviewBrowserDisplayMode { HIDDEN, MINI_PIP, FULLSCREEN }

internal enum class BrowserViewportPreset(val label: String, val desktopUa: Boolean, val zoomScale: Int) {
    MOBILE("自适应移动端", false, 100),
    TABLET("平板视口", false, 85),
    DESKTOP("桌面模式", true, 70),
}

internal data class BrowserTabState(
    val id: String = UUID.randomUUID().toString().take(8),
    val displayUrl: String = "",
    val title: String = "起始页",
    val loading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val errorText: String? = null,
    val consoleLogs: List<PreviewConsoleEntry> = emptyList(),
)

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val BRIDGE_INJECT_SCRIPT = """
(function() {
  if (window.__apsisBrowserHooked) return;
  window.__apsisBrowserHooked = true;
  function sendConsole(level, args, source) {
    try {
      var text = Array.prototype.slice.call(args || []).map(function(a) {
        if (typeof a === 'string') return a;
        try { return JSON.stringify(a); } catch (e) { return String(a); }
      }).join(' ');
      if (window.ApsisBrowser && window.ApsisBrowser.onConsole) {
        window.ApsisBrowser.onConsole(String(level), String(text).slice(0, 600), String(source || ''));
      }
    } catch (e) {}
  }
  ['log','warn','error'].forEach(function(lv) {
    var orig = console[lv];
    if (typeof orig === 'function') {
      console[lv] = function() {
        sendConsole(lv, arguments, '');
        return orig.apply(this, arguments);
      };
    }
  });
  window.addEventListener('error', function(ev) {
    var src = ev.filename ? (ev.filename.split('/').pop() + ':' + ev.lineno) : '';
    sendConsole('error', [ev.message || 'Script error'], src);
  });
  window.addEventListener('unhandledrejection', function(ev) {
    var reason = ev.reason && ev.reason.message ? ev.reason.message : String(ev.reason || 'Unhandled rejection');
    sendConsole('error', ['UnhandledPromiseRejection: ' + reason], '');
  });
  var origFetch = window.fetch;
  if (typeof origFetch === 'function') {
    window.fetch = function(input, init) {
      var method = (init && init.method) ? String(init.method).toUpperCase() : 'GET';
      var reqUrl = typeof input === 'string' ? input : (input && input.url ? input.url : '');
      return origFetch.apply(this, arguments).then(function(res) {
        if (res && res.status >= 400) {
          sendConsole('network', [method + ' ' + reqUrl + ' -> ' + res.status], '');
        }
        return res;
      }, function(err) {
        sendConsole('network', [method + ' ' + reqUrl + ' -> FAILED: ' + (err && err.message ? err.message : String(err))], '');
        throw err;
      });
    };
  }

  // Interactive DOM element picker (t3code style)
  var pickerActive = false;
  var overlay = null;
  var badge = null;

  function ensureOverlay() {
    if (!overlay) {
      overlay = document.createElement('div');
      overlay.id = '__apsis_picker_box';
      overlay.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483646;border:2px solid #5fe664;background:rgba(95,230,100,0.16);border-radius:4px;display:none;box-sizing:border-box;transition:all 60ms ease;';
      document.documentElement.appendChild(overlay);
    }
    if (!badge) {
      badge = document.createElement('div');
      badge.id = '__apsis_picker_badge';
      badge.style.cssText = 'position:fixed;pointer-events:none;z-index:2147483647;background:#121511;color:#5fe664;border:1.5px solid #5fe664;font:bold 11px monospace;padding:2px 6px;border-radius:4px;display:none;max-width:85vw;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;';
      document.documentElement.appendChild(badge);
    }
  }

  function buildSelector(el) {
    if (!el || el.nodeType !== 1) return '';
    if (el.id) return '#' + el.id;
    var parts = [];
    var cur = el;
    var depth = 0;
    while (cur && cur.nodeType === 1 && depth < 4) {
      var seg = cur.tagName.toLowerCase();
      if (cur.id) {
        parts.unshift('#' + cur.id);
        break;
      }
      var cls = (typeof cur.className === 'string' ? cur.className : '')
        .trim().split(/\s+/).filter(Boolean).slice(0, 2);
      if (cls.length) seg += '.' + cls.join('.');
      parts.unshift(seg);
      cur = cur.parentElement;
      depth++;
    }
    return parts.join(' > ');
  }

  function highlightEl(el) {
    ensureOverlay();
    if (!el || el === overlay || el === badge) return;
    var r = el.getBoundingClientRect();
    overlay.style.left = r.left + 'px';
    overlay.style.top = r.top + 'px';
    overlay.style.width = r.width + 'px';
    overlay.style.height = r.height + 'px';
    overlay.style.display = 'block';
    badge.textContent = buildSelector(el) + ' (' + Math.round(r.width) + 'x' + Math.round(r.height) + ')';
    badge.style.left = Math.max(6, Math.min(window.innerWidth - 160, r.left)) + 'px';
    badge.style.top = Math.max(6, r.top > 28 ? r.top - 24 : r.bottom + 4) + 'px';
    badge.style.display = 'block';
  }

  function onPickClick(ev) {
    if (!pickerActive) return;
    ev.preventDefault();
    ev.stopPropagation();
    ev.stopImmediatePropagation();
    var el = ev.target;
    if (!el || el === overlay || el === badge) return;
    highlightEl(el);
    var r = el.getBoundingClientRect();
    var cs = window.getComputedStyle(el);
    var styles = 'display:' + cs.display + '; color:' + cs.color + '; bg:' + cs.backgroundColor + '; font:' + cs.fontSize + '; pad:' + cs.padding;
    var classes = (typeof el.className === 'string' ? el.className : '').trim();
    var text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 160);
    var snippet = (el.outerHTML || '').slice(0, 420);
    window.__apsisSetPicker(false);
    try {
      if (window.ApsisBrowser && window.ApsisBrowser.onElementPicked) {
        window.ApsisBrowser.onElementPicked(
          el.tagName.toLowerCase(),
          el.id || '',
          classes,
          buildSelector(el),
          text,
          Math.round(r.width) + 'x' + Math.round(r.height) + ' @ (' + Math.round(r.left) + ', ' + Math.round(r.top) + ')',
          styles,
          snippet
        );
      }
    } catch (e) {}
  }

  function onPickMove(ev) {
    if (!pickerActive) return;
    var t = ev.touches && ev.touches[0];
    var target = t ? document.elementFromPoint(t.clientX, t.clientY) : ev.target;
    if (target) highlightEl(target);
  }

  window.__apsisSetPicker = function(enabled) {
    pickerActive = !!enabled;
    if (pickerActive) {
      ensureOverlay();
      document.addEventListener('click', onPickClick, true);
      document.addEventListener('touchmove', onPickMove, true);
    } else {
      document.removeEventListener('click', onPickClick, true);
      document.removeEventListener('touchmove', onPickMove, true);
      if (overlay) overlay.style.display = 'none';
      if (badge) badge.style.display = 'none';
    }
  };
})();
"""

private class ApsisBrowserJsBridge(
    private val mainHandler: Handler,
    private val onConsoleCallback: (String, String, String) -> Unit,
    private val onPickedCallback: (PickedElementInfo) -> Unit,
) {
    @JavascriptInterface
    fun onConsole(level: String, message: String, source: String) {
        mainHandler.post { onConsoleCallback(level, message, source) }
    }

    @JavascriptInterface
    fun onElementPicked(
        tag: String,
        id: String,
        classes: String,
        selector: String,
        text: String,
        rect: String,
        styles: String,
        htmlSnippet: String,
    ) {
        val info = PickedElementInfo(
            tag = tag,
            id = id,
            classes = classes,
            selector = selector,
            text = text,
            rect = rect,
            styles = styles,
            htmlSnippet = htmlSnippet,
        )
        mainHandler.post { onPickedCallback(info) }
    }
}

/**
 * 线程级共享内置浏览器会话：在全屏工作台与可拖拽 PiP 悬浮小窗之间无缝共享同一个活 WebView，
 * 切换形态零重载，保留页面滚动、表单状态与 Console 捕获。
 */
@Stable
class PreviewBrowserSessionState(
    private val appContext: Context,
    private val daemonBaseUrlProvider: () -> String?,
    private val accessTokenProvider: () -> String?,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var consoleSeq = 1L

    var displayMode by mutableStateOf(PreviewBrowserDisplayMode.HIDDEN)
        internal set

    internal val tabs = mutableStateListOf(BrowserTabState())
    internal var activeTabId by mutableStateOf(tabs.first().id)
    internal val webViews = mutableMapOf<String, WebView>()
    private val trimmedTabIds = mutableSetOf<String>()
    private val trimmerKey = "preview-browser-${System.identityHashCode(this)}"

    init {
        dev.keycode.app.data.AppMemoryTrimmer.register(trimmerKey) { action ->
            trimHiddenWebViews(action)
        }
    }

    internal var viewportPreset by mutableStateOf(BrowserViewportPreset.MOBILE)
    internal var textZoomPercent by mutableIntStateOf(100)
    internal var pickerActive by mutableStateOf(false)
    internal var pickedElement by mutableStateOf<PickedElementInfo?>(null)
    internal var pickedNote by mutableStateOf("")
    internal var historyEntries by mutableStateOf(PreviewBrowserHistoryStore.load(appContext))

    internal val activeTab: BrowserTabState
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    internal fun updateTab(tabId: String, transform: (BrowserTabState) -> BrowserTabState) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) tabs[idx] = transform(tabs[idx])
    }

    internal fun appendConsole(tabId: String, level: String, message: String, source: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val nextId = consoleSeq++
        updateTab(tabId) { tab ->
            val next = (tab.consoleLogs + PreviewConsoleEntry(nextId, level, clean, source)).takeLast(120)
            tab.copy(consoleLogs = next)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun applyViewportAndZoom(wv: WebView, preset: BrowserViewportPreset, zoomPct: Int) {
        val s = wv.settings
        s.userAgentString = if (preset.desktopUa) DESKTOP_USER_AGENT else WebSettings.getDefaultUserAgent(appContext)
        s.useWideViewPort = true
        s.loadWithOverviewMode = preset != BrowserViewportPreset.MOBILE || displayMode == PreviewBrowserDisplayMode.MINI_PIP
        s.textZoom = (zoomPct * preset.zoomScale / 100).coerceIn(55, 160)
    }

    @SuppressLint("SetJavaScriptEnabled")
    internal fun obtainWebView(tabId: String, autoRestore: Boolean = true): WebView {
        webViews[tabId]?.let { return it }
        val wasTrimmed = trimmedTabIds.remove(tabId)
        val wv = WebView(appContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            applyViewportAndZoom(this, viewportPreset, textZoomPercent)

            addJavascriptInterface(
                ApsisBrowserJsBridge(
                    mainHandler = mainHandler,
                    onConsoleCallback = { lv, msg, src -> appendConsole(tabId, lv, msg, src) },
                    onPickedCallback = { el ->
                        // 仅在用户主动开启元素拾取模式时接收回调，防止恶意外部网页伪造弹窗诱导 Prompt 注入
                        if (!pickerActive) return@ApsisBrowserJsBridge
                        pickerActive = false
                        pickedElement = el
                        pickedNote = ""
                    },
                ),
                "ApsisBrowser",
            )

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    updateTab(tabId) { it.copy(progress = newProgress, loading = newProgress < 100) }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val clean = title?.trim().orEmpty()
                    if (clean.isNotEmpty() && !clean.startsWith("http")) {
                        updateTab(tabId) { it.copy(title = clean) }
                    }
                }

                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        val msg = consoleMessage.message().orEmpty()
                        val src = consoleMessage.sourceId()?.substringAfterLast('/').orEmpty() +
                            if (consoleMessage.lineNumber() > 0) ":${consoleMessage.lineNumber()}" else ""
                        if (msg.isNotBlank() && !tabs.firstOrNull { it.id == tabId }?.consoleLogs.orEmpty().any { it.message == msg }) {
                            appendConsole(tabId, "error", msg, src)
                        }
                    }
                    return false
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        val mapped = toWebViewLoadUrl(url, daemonBaseUrlProvider(), accessTokenProvider())
                        if (mapped != url) {
                            view?.loadUrl(mapped)
                            return true
                        }
                        return false
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    val display = url?.let { fromWebViewUrlToDisplayUrl(it, daemonBaseUrlProvider()) }.orEmpty()
                    updateTab(tabId) {
                        it.copy(
                            displayUrl = display.ifEmpty { it.displayUrl },
                            loading = true,
                            errorText = null,
                            canGoBack = view?.canGoBack() == true,
                            canGoForward = view?.canGoForward() == true,
                        )
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val display = url?.let { fromWebViewUrlToDisplayUrl(it, daemonBaseUrlProvider()) }.orEmpty()
                    val title = view?.title?.trim().orEmpty()
                    updateTab(tabId) {
                        it.copy(
                            displayUrl = display.ifEmpty { it.displayUrl },
                            title = title.ifBlank { display.removePrefix("https://").removePrefix("http://").take(24).ifBlank { "页面" } },
                            loading = false,
                            progress = 100,
                            canGoBack = view?.canGoBack() == true,
                            canGoForward = view?.canGoForward() == true,
                        )
                    }
                    if (display.startsWith("http://") || display.startsWith("https://")) {
                        historyEntries = PreviewBrowserHistoryStore.record(appContext, display, title)
                    }
                    view?.evaluateJavascript(BRIDGE_INJECT_SCRIPT, null)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        updateTab(tabId) {
                            it.copy(
                                loading = false,
                                errorText = error?.description?.toString() ?: "页面加载失败",
                            )
                        }
                    }
                }
            }
        }
        webViews[tabId] = wv
        if (wasTrimmed && autoRestore) {
            val savedUrl = tabs.firstOrNull { it.id == tabId }?.displayUrl.orEmpty()
            if (savedUrl.isNotBlank()) {
                val loadUrl = toWebViewLoadUrl(savedUrl, daemonBaseUrlProvider(), accessTokenProvider())
                wv.loadUrl(loadUrl)
            }
        }
        return wv
    }

    fun openStartPage() {
        displayMode = PreviewBrowserDisplayMode.FULLSCREEN
    }

    fun openUrl(rawInput: String, targetMode: PreviewBrowserDisplayMode = PreviewBrowserDisplayMode.FULLSCREEN) {
        val resolved = resolvePreviewAddressInput(rawInput)
        if (resolved.isEmpty()) return
        // 若已有相同 URL 的标签则直接切过去，否则在空标签或当前标签加载
        val existing = tabs.firstOrNull { it.displayUrl.equals(resolved, ignoreCase = true) }
        val targetTabId = if (existing != null) {
            activeTabId = existing.id
            existing.id
        } else {
            val blank = tabs.firstOrNull { it.displayUrl.isBlank() }
            if (blank != null) {
                activeTabId = blank.id
                blank.id
            } else if (tabs.size < 6 && activeTab.displayUrl.isNotBlank() && activeTab.displayUrl != resolved) {
                val created = BrowserTabState()
                tabs.add(created)
                activeTabId = created.id
                created.id
            } else {
                activeTab.id
            }
        }
        displayMode = targetMode
        navigateTab(targetTabId, resolved)
    }

    internal fun navigateTab(tabId: String, rawInput: String) {
        val resolved = resolvePreviewAddressInput(rawInput)
        if (resolved.isEmpty()) return
        pickerActive = false
        pickedElement = null
        updateTab(tabId) {
            it.copy(
                displayUrl = resolved,
                title = resolved.removePrefix("https://").removePrefix("http://").take(24),
                loading = true,
                errorText = null,
            )
        }
        val wv = obtainWebView(tabId, autoRestore = false)
        val loadUrl = toWebViewLoadUrl(resolved, daemonBaseUrlProvider(), accessTokenProvider())
        wv.loadUrl(loadUrl)
    }

    fun minimizeToMiniPlayer() {
        pickerActive = false
        pickedElement = null
        displayMode = if (activeTab.displayUrl.isNotBlank()) {
            PreviewBrowserDisplayMode.MINI_PIP
        } else {
            PreviewBrowserDisplayMode.HIDDEN
        }
        webViews[activeTab.id]?.let { applyViewportAndZoom(it, viewportPreset, textZoomPercent) }
    }

    fun expandToFullscreen() {
        displayMode = PreviewBrowserDisplayMode.FULLSCREEN
        webViews[activeTab.id]?.let { applyViewportAndZoom(it, viewportPreset, textZoomPercent) }
    }

    fun hideAndPause() {
        pickerActive = false
        pickedElement = null
        webViews[activeTab.id]?.stopLoading()
        displayMode = PreviewBrowserDisplayMode.HIDDEN
    }

    fun closeMiniPlayer() {
        pickerActive = false
        pickedElement = null
        webViews[activeTab.id]?.stopLoading()
        displayMode = PreviewBrowserDisplayMode.HIDDEN
    }

    fun reloadActive() {
        webViews[activeTab.id]?.reload()
    }

    fun removeHistory(url: String) {
        historyEntries = PreviewBrowserHistoryStore.remove(appContext, url)
    }

    fun togglePicker(enable: Boolean): Boolean {
        val wv = webViews[activeTab.id]
        if (activeTab.displayUrl.isBlank() || wv == null) return false
        pickerActive = enable
        wv.evaluateJavascript(BRIDGE_INJECT_SCRIPT, null)
        wv.evaluateJavascript("window.__apsisSetPicker && window.__apsisSetPicker(${if (enable) "true" else "false"});", null)
        return true
    }

    fun trimHiddenWebViews(action: dev.keycode.app.data.MemoryTrimAction): Int {
        if (action == dev.keycode.app.data.MemoryTrimAction.NONE || webViews.isEmpty()) return 0
        val toRelease = when {
            displayMode == PreviewBrowserDisplayMode.HIDDEN -> webViews.keys.toList()
            action >= dev.keycode.app.data.MemoryTrimAction.MODERATE ->
                webViews.keys.filter { it != activeTabId }
            else -> emptyList()
        }
        var released = 0
        for (tabId in toRelease) {
            val wv = webViews.remove(tabId) ?: continue
            val tab = tabs.firstOrNull { it.id == tabId }
            if (tab != null && tab.displayUrl.isNotBlank()) {
                trimmedTabIds.add(tabId)
            }
            runCatching {
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.removeJavascriptInterface("ApsisBrowser")
                wv.loadUrl("about:blank")
                wv.destroy()
            }
            released++
        }
        return released
    }

    fun dispose() {
        dev.keycode.app.data.AppMemoryTrimmer.unregister(trimmerKey)
        trimmedTabIds.clear()
        webViews.values.forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.removeJavascriptInterface("ApsisBrowser")
                wv.destroy()
            }
        }
        webViews.clear()
    }
}

@Composable
fun rememberPreviewBrowserSession(
    threadId: String,
    daemonBaseUrlProvider: () -> String?,
    accessTokenProvider: () -> String?,
): PreviewBrowserSessionState {
    val context = LocalContext.current
    val session = remember(threadId) {
        PreviewBrowserSessionState(
            appContext = context.applicationContext,
            daemonBaseUrlProvider = daemonBaseUrlProvider,
            accessTokenProvider = accessTokenProvider,
        )
    }
    DisposableEffect(session) {
        onDispose { session.dispose() }
    }
    return session
}

/**
 * 参考 t3code ThreadPreviewMiniPlayer：贴在聊天页角落的可拖拽悬浮预览小窗（PiP）。
 * 与全屏浏览器共享同一个活 WebView，边聊天边实时观察页面热更新，点一下即展开全屏。
 */
@Composable
fun PreviewMiniPlayerOverlay(
    session: PreviewBrowserSessionState,
    modifier: Modifier = Modifier,
) {
    if (session.displayMode != PreviewBrowserDisplayMode.MINI_PIP) return
    val activeTab = session.activeTab
    if (activeTab.displayUrl.isBlank()) return

    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current

    val pipWidthDp = 196.dp
    val pipHeightDp = 252.dp

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxWpx = with(density) { maxWidth.toPx() }
        val maxHpx = with(density) { maxHeight.toPx() }
        val pipWpx = with(density) { pipWidthDp.toPx() }
        val pipHpx = with(density) { pipHeightDp.toPx() }
        val marginPx = with(density) { 10.dp.toPx() }
        val topBoundPx = with(density) { 96.dp.toPx() }
        val bottomReservePx = with(density) { 164.dp.toPx() }

        var offsetX by remember(maxWpx) {
            mutableFloatStateOf((maxWpx - pipWpx - marginPx).coerceAtLeast(marginPx))
        }
        var offsetY by remember(maxHpx) {
            mutableFloatStateOf((maxHpx - pipHpx - bottomReservePx).coerceAtLeast(topBoundPx))
        }

        val headerLabel = remember(activeTab.displayUrl, activeTab.title) {
            val shortUrl = activeTab.displayUrl
                .removePrefix("https://")
                .removePrefix("http://")
                .trimEnd('/')
            if (shortUrl.startsWith("localhost:")) shortUrl else activeTab.title.ifBlank { shortUrl }
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .width(pipWidthDp)
                .height(pipHeightDp)
                .then(
                    if (isRetro) {
                        Modifier.retroHardBox(
                            cornerRadius = 7.dp,
                            backgroundColor = retro.card,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 2.dp,
                            shadowOffsetX = 3.dp,
                            shadowOffsetY = 3.5.dp,
                            topBevelColor = retro.topBevel,
                        )
                    } else {
                        Modifier
                            .shadow(12.dp, RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.card)
                            .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    },
                ),
        ) {
            // Draggable PiP Titlebar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .background(if (isRetro) retro.lcdBg else palette.cardAlt)
                    .pointerInput(maxWpx, maxHpx) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val maxX = (maxWpx - pipWpx - marginPx).coerceAtLeast(marginPx)
                            val maxY = (maxHpx - pipHpx - marginPx).coerceAtLeast(topBoundPx)
                            offsetX = (offsetX + dragAmount.x).coerceIn(marginPx, maxX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(topBoundPx, maxY)
                        }
                    }
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (activeTab.loading) palette.warning else palette.success),
                )
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = monoFont,
                        fontSize = 10.sp,
                    ),
                    color = if (isRetro) retro.lcdInk else palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            session.expandToFullscreen()
                        },
                )
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新小窗",
                    tint = if (isRetro) retro.lcdInk else palette.foreground,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            session.reloadActive()
                        },
                )
                Icon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = "展开全屏",
                    tint = if (isRetro) retro.lcdInk else palette.foreground,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            session.expandToFullscreen()
                        },
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭小窗",
                    tint = if (isRetro) retro.lcdInkMuted else palette.mutedText,
                    modifier = Modifier
                        .size(15.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            session.closeMiniPlayer()
                        },
                )
            }

            if (activeTab.loading && activeTab.progress in 1..99) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(palette.separator.copy(alpha = 0.3f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeTab.progress / 100f)
                            .fillMaxHeight()
                            .background(if (isRetro) retro.lcdBarOn else palette.accent),
                    )
                }
            }

            // Live shared WebView viewport inside PiP
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    update = { container ->
                        val targetWv = session.obtainWebView(activeTab.id)
                        if (container.childCount != 1 || container.getChildAt(0) !== targetWv) {
                            container.removeAllViews()
                            (targetWv.parent as? ViewGroup)?.removeView(targetWv)
                            container.addView(targetWv)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreviewBrowserDialog(
    session: PreviewBrowserSessionState,
    daemonBaseUrl: String?,
    accessToken: String?,
    onFetchLocalServers: suspend () -> List<DiscoveredLocalServer>,
    onSendToAgent: (String) -> Unit,
    onAttachScreenshot: suspend (fileName: String, base64Png: String, pageUrl: String) -> Result<Unit>,
) {
    if (session.displayMode != PreviewBrowserDisplayMode.FULLSCREEN) return

    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current

    val activeTab = session.activeTab
    var addressDraft by remember(session.activeTabId, activeTab.displayUrl) {
        mutableStateOf(activeTab.displayUrl)
    }
    var addressFocused by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showConsoleDrawer by remember { mutableStateOf(false) }
    var consoleErrorsOnly by remember { mutableStateOf(false) }
    var capturingScreenshot by remember { mutableStateOf(false) }

    var localServers by remember { mutableStateOf<List<DiscoveredLocalServer>>(emptyList()) }
    var loadingServers by remember { mutableStateOf(false) }

    fun refreshLocalServers() {
        scope.launch {
            loadingServers = true
            localServers = runCatching { onFetchLocalServers() }.getOrDefault(emptyList())
            loadingServers = false
        }
    }

    LaunchedEffect(session.displayMode) {
        if (session.displayMode == PreviewBrowserDisplayMode.FULLSCREEN) {
            refreshLocalServers()
        }
    }

    fun submitAddress(raw: String) {
        val resolved = resolvePreviewAddressInput(raw)
        if (resolved.isEmpty()) return
        focusManager.clearFocus()
        keyboardController?.hide()
        addressFocused = false
        addressDraft = resolved
        session.navigateTab(activeTab.id, resolved)
    }

    fun captureAndAttach() {
        val wv = session.webViews[activeTab.id]
        if (activeTab.displayUrl.isBlank() || wv == null || wv.width <= 0 || wv.height <= 0) {
            Toast.makeText(context, "当前无网页画面可截图", Toast.LENGTH_SHORT).show()
            return
        }
        if (capturingScreenshot) return
        capturingScreenshot = true
        scope.launch {
            try {
                val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                val canvas = AndroidCanvas(bmp)
                canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
                wv.draw(canvas)
                val b64 = withContext(Dispatchers.IO) {
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 92, out)
                    bmp.recycle()
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
                val ts = System.currentTimeMillis() % 100_000
                val fileName = "browser-$ts.png"
                onAttachScreenshot(fileName, b64, activeTab.displayUrl)
                    .onSuccess {
                        Toast.makeText(context, "已附加网页截图到聊天输入框", Toast.LENGTH_SHORT).show()
                        session.minimizeToMiniPlayer()
                    }
                    .onFailure { err ->
                        Toast.makeText(context, err.message ?: "截图上传失败", Toast.LENGTH_SHORT).show()
                    }
            } catch (err: Exception) {
                Toast.makeText(context, err.message ?: "截屏失败", Toast.LENGTH_SHORT).show()
            } finally {
                capturingScreenshot = false
            }
        }
    }

    val errorCount = activeTab.consoleLogs.count { it.level == "error" || it.level == "network" }
    val warnCount = activeTab.consoleLogs.count { it.level == "warn" }

    Dialog(
        onDismissRequest = { session.hideAndPause() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
        ),
    ) {
        BackHandler {
            when {
                session.pickedElement != null -> session.pickedElement = null
                showConsoleDrawer -> showConsoleDrawer = false
                session.pickerActive -> session.togglePicker(false)
                activeTab.displayUrl.isNotBlank() && session.webViews[activeTab.id]?.canGoBack() == true -> {
                    session.webViews[activeTab.id]?.goBack()
                }
                else -> session.hideAndPause()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 1. Multi-tab strip + PiP MiniPlayer button + Close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isRetro) retro.consoleShell else palette.cardAlt)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    session.tabs.forEach { tab ->
                        val isCurrent = tab.id == activeTab.id
                        Row(
                            modifier = Modifier
                                .then(
                                    if (isRetro && isCurrent) {
                                        Modifier.retroLcdScreen(dark = isDark, cornerRadius = 4.dp, borderWidth = 1.25.dp)
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 10.dp))
                                            .background(if (isCurrent) palette.card else Color.Transparent)
                                            .border(
                                                if (isRetro) 1.dp else 0.6.dp,
                                                if (isCurrent) palette.border else palette.border.copy(alpha = 0.45f),
                                                RoundedCornerShape(if (isRetro) 4.dp else 10.dp),
                                            )
                                    },
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    session.pickerActive = false
                                    session.pickedElement = null
                                    session.activeTabId = tab.id
                                    addressDraft = tab.displayUrl
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = tab.title.ifBlank { "起始页" },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = monoFont,
                                    fontSize = 11.sp,
                                ),
                                color = if (isRetro && isCurrent) retro.lcdInk else if (isCurrent) palette.foreground else palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(82.dp),
                            )
                            if (session.tabs.size > 1) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "关闭标签",
                                    tint = if (isRetro && isCurrent) retro.lcdInkMuted else palette.mutedText,
                                    modifier = Modifier
                                        .size(13.dp)
                                        .clickable {
                                            session.webViews.remove(tab.id)?.destroy()
                                            val idx = session.tabs.indexOfFirst { it.id == tab.id }
                                            session.tabs.removeAll { it.id == tab.id }
                                            if (session.activeTabId == tab.id && session.tabs.isNotEmpty()) {
                                                val next = session.tabs[(idx - 1).coerceAtLeast(0)]
                                                session.activeTabId = next.id
                                                addressDraft = next.displayUrl
                                            }
                                        },
                                )
                            }
                        }
                    }

                    if (session.tabs.size < 6) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                                .background(palette.card)
                                .border(if (isRetro) 1.25.dp else 0.6.dp, if (isRetro) retro.border else palette.border, RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val created = BrowserTabState()
                                    session.tabs.add(created)
                                    session.activeTabId = created.id
                                    addressDraft = ""
                                    session.pickerActive = false
                                    session.pickedElement = null
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "新建标签",
                                tint = palette.foreground,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }

                // Minimize to Draggable PiP MiniPlayer (t3code style)
                if (activeTab.displayUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                            .background(if (isRetro) retro.lcdBg else palette.accentSoft)
                            .border(
                                if (isRetro) 1.25.dp else 0.6.dp,
                                if (isRetro) retro.border else palette.accent.copy(alpha = 0.45f),
                                RoundedCornerShape(if (isRetro) 4.dp else 8.dp),
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                keyboardController?.hide()
                                session.minimizeToMiniPlayer()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "缩为悬浮小窗",
                            tint = if (isRetro) retro.lcdInk else palette.accent,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                        .background(palette.card)
                        .border(if (isRetro) 1.25.dp else 0.6.dp, if (isRetro) retro.border else palette.border, RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                        .clickable {
                            keyboardController?.hide()
                            session.hideAndPause()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭浏览器",
                        tint = palette.foreground,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // 2. Chrome navigation + smart address bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.card)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BrowserIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "后退",
                    enabled = activeTab.canGoBack,
                    palette = palette,
                    onClick = { session.webViews[activeTab.id]?.goBack() },
                )
                BrowserIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "前进",
                    enabled = activeTab.canGoForward,
                    palette = palette,
                    onClick = { session.webViews[activeTab.id]?.goForward() },
                )
                BrowserIconButton(
                    icon = if (activeTab.loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (activeTab.loading) "停止" else "刷新",
                    enabled = activeTab.displayUrl.isNotBlank(),
                    palette = palette,
                    onClick = {
                        val wv = session.webViews[activeTab.id]
                        if (activeTab.loading) wv?.stopLoading() else wv?.reload()
                    },
                )

                // Address Bar
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .then(
                            if (isRetro) {
                                Modifier.retroLcdScreen(dark = isDark, cornerRadius = 5.dp, borderWidth = 1.25.dp)
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardAlt)
                                    .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                            },
                        )
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val shownText = if (addressFocused) addressDraft else activeTab.displayUrl
                    BasicTextField(
                        value = shownText,
                        onValueChange = { addressDraft = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = if (isRetro) retro.lcdInk else palette.foreground,
                            fontFamily = monoFont,
                            fontSize = 12.sp,
                        ),
                        cursorBrush = SolidColor(if (isRetro) retro.lcdInk else palette.accent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { submitAddress(addressDraft) },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { st ->
                                if (st.isFocused && !addressFocused) {
                                    addressDraft = activeTab.displayUrl
                                }
                                addressFocused = st.isFocused
                            },
                        decorationBox = { inner ->
                            if (shownText.isEmpty()) {
                                Text(
                                    text = "输入 localhost:5173 / 网址或关键词…",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = monoFont,
                                        fontSize = 11.5.sp,
                                    ),
                                    color = if (isRetro) retro.lcdInkMuted else palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        },
                    )
                }

                // Overflow More Menu
                Box {
                    BrowserIconButton(
                        icon = Icons.Rounded.MoreVert,
                        contentDescription = "更多选项",
                        enabled = true,
                        palette = palette,
                        onClick = { showMoreMenu = true },
                    )
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("强制刷新（清缓存）") },
                            enabled = activeTab.displayUrl.isNotBlank(),
                            onClick = {
                                showMoreMenu = false
                                session.webViews[activeTab.id]?.let { wv ->
                                    wv.clearCache(true)
                                    wv.reload()
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("缩为悬浮小窗（PiP）") },
                            enabled = activeTab.displayUrl.isNotBlank(),
                            leadingIcon = {
                                Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMoreMenu = false
                                keyboardController?.hide()
                                session.minimizeToMiniPlayer()
                            },
                        )
                        HorizontalDivider()
                        BrowserViewportPreset.entries.forEach { preset ->
                            DropdownMenuItem(
                                text = {
                                    Text(if (session.viewportPreset == preset) "✓ 视口：${preset.label}" else "视口：${preset.label}")
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (preset) {
                                            BrowserViewportPreset.MOBILE -> Icons.Rounded.PhoneAndroid
                                            BrowserViewportPreset.TABLET -> Icons.Rounded.TabletAndroid
                                            BrowserViewportPreset.DESKTOP -> Icons.Rounded.DesktopWindows
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    session.viewportPreset = preset
                                    session.webViews[activeTab.id]?.let { wv ->
                                        session.applyViewportAndZoom(wv, preset, session.textZoomPercent)
                                        if (activeTab.displayUrl.isNotBlank()) wv.reload()
                                    }
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("文字缩放：${session.textZoomPercent}%（点此循环）") },
                            onClick = {
                                val steps = listOf(75, 90, 100, 115, 125)
                                val next = steps[(steps.indexOf(session.textZoomPercent) + 1) % steps.size]
                                session.textZoomPercent = next
                                session.webViews[activeTab.id]?.let { session.applyViewportAndZoom(it, session.viewportPreset, next) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("清除 Cookie 与缓存") },
                            onClick = {
                                showMoreMenu = false
                                CookieManager.getInstance().removeAllCookies(null)
                                session.webViews.values.forEach { it.clearCache(true) }
                                Toast.makeText(context, "已清理浏览器 Cookie 与缓存", Toast.LENGTH_SHORT).show()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("在系统浏览器打开") },
                            enabled = activeTab.displayUrl.isNotBlank(),
                            leadingIcon = {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMoreMenu = false
                                val target = toWebViewLoadUrl(activeTab.displayUrl, daemonBaseUrl, accessToken)
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                }
                            },
                        )
                    }
                }
            }

            // Loading progress hairline
            if (activeTab.loading && activeTab.progress in 1..99) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(palette.separator.copy(alpha = 0.3f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeTab.progress / 100f)
                            .fillMaxHeight()
                            .background(if (isRetro) retro.lcdBarOn else palette.accent),
                    )
                }
            } else {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.75.dp)
            }

            // Active picker banner
            if (session.pickerActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isRetro) retro.sendYellow else palette.accent)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "元素拾取已开启：点击网页中任意元素即可抓取选择器与样式",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = monoFont,
                        ),
                        color = if (isRetro) retro.sendYellowInk else Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = if (isRetro) retro.sendYellowInk else Color.White,
                        modifier = Modifier
                            .clickable { session.togglePicker(false) }
                            .padding(start = 10.dp),
                    )
                }
            }

            // 3. Main Viewport (Start Page OR WebView)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (activeTab.displayUrl.isBlank()) {
                    PreviewStartPage(
                        localServers = localServers,
                        loadingServers = loadingServers,
                        historyEntries = session.historyEntries,
                        palette = palette,
                        onRefreshServers = { refreshLocalServers() },
                        onOpenUrl = { url -> submitAddress(url) },
                        onRemoveHistory = { url -> session.removeHistory(url) },
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                        },
                        update = { container ->
                            val targetWv = session.obtainWebView(activeTab.id)
                            if (container.childCount != 1 || container.getChildAt(0) !== targetWv) {
                                container.removeAllViews()
                                (targetWv.parent as? ViewGroup)?.removeView(targetWv)
                                container.addView(targetWv)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Picked Element Confirmation Overlay Card
                session.pickedElement?.let { el ->
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(10.dp)
                            .then(
                                if (isRetro) {
                                    Modifier.retroHardBox(
                                        cornerRadius = 7.dp,
                                        backgroundColor = retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.75.dp,
                                        shadowOffsetX = 2.5.dp,
                                        shadowOffsetY = 2.5.dp,
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(palette.card)
                                        .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                },
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "已拾取元素 · ${el.selector.ifBlank { el.tag }}",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = monoFont,
                                ),
                                color = palette.success,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭",
                                tint = palette.mutedText,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { session.pickedElement = null },
                            )
                        }
                        if (el.rect.isNotBlank() || el.text.isNotBlank()) {
                            Text(
                                text = listOfNotNull(
                                    el.rect.takeIf { it.isNotBlank() },
                                    el.text.takeIf { it.isNotBlank() }?.let { "“${it.take(60)}”" },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                                color = palette.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedTextField(
                            value = session.pickedNote,
                            onValueChange = { session.pickedNote = it },
                            singleLine = true,
                            placeholder = { Text("附言给 Agent（可选，如：调大这个按钮间距）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                                    .background(if (isRetro) retro.sendYellow else palette.accent)
                                    .border(
                                        if (isRetro) 1.5.dp else 0.dp,
                                        if (isRetro) retro.border else Color.Transparent,
                                        RoundedCornerShape(if (isRetro) 5.dp else 10.dp),
                                    )
                                    .clickable {
                                        val prompt = formatPickedElementPrompt(activeTab.displayUrl, el, session.pickedNote)
                                        session.pickedElement = null
                                        onSendToAgent(prompt)
                                        Toast.makeText(context, "已填入元素上下文到输入框", Toast.LENGTH_SHORT).show()
                                        session.minimizeToMiniPlayer()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = null,
                                        tint = if (isRetro) retro.sendYellowInk else Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "发给 Agent",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = monoFont,
                                        ),
                                        color = if (isRetro) retro.sendYellowInk else Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Optional Live Console Drawer
            if (showConsoleDrawer) {
                val filteredLogs = if (consoleErrorsOnly) {
                    activeTab.consoleLogs.filter { it.level == "error" || it.level == "network" || it.level == "warn" }
                } else {
                    activeTab.consoleLogs
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 150.dp, max = 250.dp)
                        .background(Color(0xFF10140F))
                        .border(1.dp, palette.border),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF181E16))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "CONSOLE (${filteredLogs.size})",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = monoFont,
                                ),
                                color = Color(0xFF72EF6A),
                            )
                            Text(
                                text = if (consoleErrorsOnly) "仅告警/错误" else "全部",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.5.sp),
                                color = Color(0xFFEAB308),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF262D23))
                                    .clickable { consoleErrorsOnly = !consoleErrorsOnly }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (filteredLogs.isNotEmpty()) {
                                Text(
                                    text = "发给 Agent",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = monoFont,
                                    ),
                                    color = Color(0xFFF7C924),
                                    modifier = Modifier.clickable {
                                        val prompt = formatConsoleLogsPrompt(activeTab.displayUrl, filteredLogs)
                                        showConsoleDrawer = false
                                        onSendToAgent(prompt)
                                        Toast.makeText(context, "已填入控制台日志到输入框", Toast.LENGTH_SHORT).show()
                                        session.minimizeToMiniPlayer()
                                    },
                                )
                            }
                            Text(
                                text = "清空",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                                color = Color(0xFF8F9C88),
                                modifier = Modifier.clickable {
                                    session.updateTab(activeTab.id) { it.copy(consoleLogs = emptyList()) }
                                },
                            )
                        }
                    }
                    if (filteredLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "暂无控制台输出或网络错误",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                                color = Color(0xFF6E7A69),
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(filteredLogs.reversed(), key = { it.id }) { entry ->
                                val levelColor = when (entry.level) {
                                    "error", "network" -> Color(0xFFF87171)
                                    "warn" -> Color(0xFFFBBF24)
                                    else -> Color(0xFFD6E2D0)
                                }
                                Text(
                                    text = buildString {
                                        append("[${entry.level.uppercase()}] ")
                                        append(entry.message)
                                        if (entry.source.isNotBlank()) append(" (${entry.source})")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = monoFont,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                    ),
                                    color = levelColor,
                                )
                            }
                        }
                    }
                }
            }

            // 5. Bottom AI Collaboration Dock
            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.75.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isRetro) retro.consoleShell else palette.card)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserDockAction(
                    icon = Icons.Rounded.Home,
                    label = "端口页",
                    active = activeTab.displayUrl.isBlank(),
                    palette = palette,
                    onClick = {
                        session.pickerActive = false
                        session.pickedElement = null
                        session.updateTab(activeTab.id) { it.copy(displayUrl = "", title = "起始页", loading = false) }
                        addressDraft = ""
                        refreshLocalServers()
                    },
                )
                BrowserDockAction(
                    icon = Icons.Rounded.TouchApp,
                    label = if (session.pickerActive) "拾取中" else "拾取元素",
                    active = session.pickerActive,
                    palette = palette,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (!session.togglePicker(!session.pickerActive)) {
                            Toast.makeText(context, "请先打开一个网页再拾取元素", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                BrowserDockAction(
                    icon = Icons.Rounded.CameraAlt,
                    label = if (capturingScreenshot) "截图中…" else "截图发AI",
                    active = capturingScreenshot,
                    palette = palette,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        captureAndAttach()
                    },
                )
                BrowserDockAction(
                    icon = Icons.Rounded.Terminal,
                    label = when {
                        errorCount > 0 -> "控制台($errorCount)"
                        warnCount > 0 -> "控制台($warnCount)"
                        else -> "控制台"
                    },
                    active = showConsoleDrawer,
                    alertDot = errorCount > 0,
                    palette = palette,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showConsoleDrawer = !showConsoleDrawer
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewStartPage(
    localServers: List<DiscoveredLocalServer>,
    loadingServers: Boolean,
    historyEntries: List<PreviewHistoryEntry>,
    palette: KeyCodePalette,
    onRefreshServers: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
) {
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: Discovered Local Servers (t3code PortScanner style)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isRetro) {
                        Modifier.retroHardBox(
                            cornerRadius = 7.dp,
                            backgroundColor = retro.card,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.75.dp,
                            shadowOffsetX = 2.5.dp,
                            shadowOffsetY = 2.5.dp,
                            topBevelColor = retro.topBevel,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                    },
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = palette.success,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "宿主机本地服务 (${localServers.size})",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = monoFont,
                        ),
                        color = palette.foreground,
                    )
                }
                if (loadingServers) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRefreshServers)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "扫描端口",
                            tint = palette.mutedText,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "扫描",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                            color = palette.mutedText,
                        )
                    }
                }
            }

            if (localServers.isEmpty()) {
                Text(
                    text = "暂未探测到运行中的本机 Web 开发服务。在终端启动 Vite / Next / FastAPI 等服务后点「扫描」，即可免配置直连预览。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    localServers.forEach { server ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isRetro) {
                                        Modifier.retroLcdScreen(dark = isDark, cornerRadius = 5.dp, borderWidth = 1.25.dp)
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.cardAlt)
                                            .border(0.6.dp, palette.border, RoundedCornerShape(12.dp))
                                    },
                                )
                                .clickable { onOpenUrl(server.url.ifBlank { "http://localhost:${server.port}" }) }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = server.title?.takeIf { it.isNotBlank() }
                                        ?: server.projectName?.takeIf { it.isNotBlank() }
                                        ?: server.processName.ifBlank { "本地服务" },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = monoFont,
                                    ),
                                    color = if (isRetro) retro.lcdInk else palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    "localhost:${server.port}",
                                    server.processName.takeIf { it.isNotBlank() },
                                    server.projectName?.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                                    color = if (isRetro) retro.lcdInkMuted else palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = ":${server.port} ›",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = monoFont,
                                ),
                                color = if (isRetro) retro.lcdInk else palette.success,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }

            // Quick common dev ports
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("localhost:5173", "localhost:3000", "localhost:8080", "localhost:4173").forEach { quick ->
                    Text(
                        text = quick,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = monoFont,
                            fontSize = 11.sp,
                        ),
                        color = palette.foreground,
                        modifier = Modifier
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 99.dp))
                            .background(palette.cardAlt)
                            .border(if (isRetro) 1.dp else 0.6.dp, palette.border, RoundedCornerShape(if (isRetro) 4.dp else 99.dp))
                            .clickable { onOpenUrl(quick) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Section 2: Recently Used
        if (historyEntries.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isRetro) {
                            Modifier.retroHardBox(
                                cornerRadius = 7.dp,
                                backgroundColor = retro.card,
                                borderColor = retro.border,
                                shadowColor = retro.hardShadow,
                                borderWidth = 1.75.dp,
                                shadowOffsetX = 2.5.dp,
                                shadowOffsetY = 2.5.dp,
                                topBevelColor = retro.topBevel,
                            )
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                        },
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "最近访问",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = monoFont,
                        ),
                        color = palette.foreground,
                    )
                }
                historyEntries.take(8).forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenUrl(item.url) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = item.title.ifBlank { item.url.removePrefix("https://").removePrefix("http://") },
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.url,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.5.sp),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除历史",
                            tint = palette.mutedText,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onRemoveHistory(item.url) },
                        )
                    }
                    if (idx < historyEntries.take(8).lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.35f), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    palette: KeyCodePalette,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) palette.foreground else palette.mutedText.copy(alpha = 0.38f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun BrowserDockAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    alertDot: Boolean = false,
    palette: KeyCodePalette,
    onClick: () -> Unit,
) {
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current

    Row(
        modifier = Modifier
            .then(
                if (isRetro && active) {
                    Modifier.retroLcdScreen(dark = isDark, cornerRadius = 5.dp, borderWidth = 1.25.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                        .background(if (active) palette.accentSoft else Color.Transparent)
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    isRetro && active -> retro.lcdInk
                    active -> palette.accent
                    else -> palette.foreground
                },
                modifier = Modifier.size(16.dp),
            )
            if (alertDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .align(Alignment.TopEnd)
                        .clip(CircleShape)
                        .background(palette.danger),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                fontFamily = monoFont,
                fontSize = 11.sp,
            ),
            color = when {
                isRetro && active -> retro.lcdInk
                active -> palette.accent
                alertDot -> palette.danger
                else -> palette.foreground
            },
            maxLines = 1,
        )
    }
}
