package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.util.LruCache
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import dev.keycode.app.R
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class DiagramKind {
    MERMAID,
    SVG,
}

data class RenderedDiagram(
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap,
    val cssWidth: Int,
    val cssHeight: Int,
    val title: String?,
    val usedNativeFastPath: Boolean = false,
)

/** 判断代码块是否为独立 SVG 矢量片段（区别于完整 HTML 网页）。 */
internal fun isStandaloneSvgSnippet(lang: String, code: String): Boolean {
    val normLang = lang.trim().lowercase()
    val trimmed = code.trim()
    if (trimmed.isEmpty()) return false
    if (normLang == "svg") return trimmed.contains("<svg", ignoreCase = true)
    if (normLang == "xml" || normLang == "html" || normLang.isEmpty()) {
        val lower = trimmed.lowercase()
        val startsSvg = lower.startsWith("<svg") || (lower.startsWith("<?xml") && lower.contains("<svg"))
        return startsSvg && lower.endsWith("</svg>") && !lower.contains("<html") && !lower.contains("<body")
    }
    return false
}

/**
 * 双层高性能离线矢量图渲染引擎（Native AndroidSVG 极速通道 + 无头 WebView 回退）：
 * - 标准 SVG 走 NativeSvgRenderer（3-12ms 直接 Canvas 绘制，零 WebView、零 Base64、可多图并行）
 * - Mermaid 与含 filter/foreignObject 的复杂 SVG 走离线无头 WebView + 复用 Canvas + WebP 快速传输
 * - 两级缓存（L1 24MB 预包装 ImageBitmap LRU + L2 32MB WebP 磁盘缓存）+ 单飞并发去重（Single-Flight）
 */
object DiagramRenderer {
    private const val DISK_CACHE_MAGIC = 0x41505332 // "APS2"
    private const val DISK_CACHE_DIR = "apsis_diagram_cache"
    private const val MAX_DISK_CACHE_BYTES = 32L * 1024L * 1024L
    const val INLINE_MAX_BITMAP_SIDE = 2200
    const val LIGHTBOX_HIRES_MAX_SIDE = 3600

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val webViewMutex = Mutex()
    private val reqSeq = AtomicInteger(0)
    private val pendingJs = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<RenderedDiagram>>>()
    private val json = Json { ignoreUnknownKeys = true }

    private var webView: WebView? = null
    private var pageReady: CompletableDeferred<Unit>? = null

    private val memoryCache: LruCache<String, RenderedDiagram> by lazy {
        object : LruCache<String, RenderedDiagram>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: RenderedDiagram): Int =
                value.bitmap.allocationByteCount.coerceAtLeast(1024)
        }
    }

    fun peekCache(cacheKey: String): RenderedDiagram? = memoryCache.get(cacheKey)

    /**
     * 响应 onTrimMemory：
     * - 仅当无进行中的图表 JS 渲染任务时安全销毁常驻无头 Mermaid WebView
     * - 后台（BACKGROUND_IDLE）收缩 L1 位图缓存至 4MB；中/重度压力直接清空 L1（由 L2 磁盘缓存 4~8ms 无损恢复）
     */
    fun trimMemory(action: dev.keycode.app.data.MemoryTrimAction): Int {
        var released = 0
        when (action) {
            dev.keycode.app.data.MemoryTrimAction.NONE -> return 0
            dev.keycode.app.data.MemoryTrimAction.BACKGROUND_IDLE -> {
                if (memoryCache.size() > 4 * 1024 * 1024) {
                    memoryCache.trimToSize(4 * 1024 * 1024)
                    released++
                }
            }
            dev.keycode.app.data.MemoryTrimAction.MODERATE,
            dev.keycode.app.data.MemoryTrimAction.AGGRESSIVE,
            -> {
                if (memoryCache.size() > 0) {
                    memoryCache.evictAll()
                    released++
                }
            }
        }
        val currentWv = webView
        if (currentWv != null && pendingJs.isEmpty() && inFlight.isEmpty()) {
            webView = null
            pageReady = null
            runCatching {
                currentWv.stopLoading()
                currentWv.removeJavascriptInterface("ApsisDiagram")
                currentWv.loadUrl("about:blank")
                currentWv.destroy()
            }
            released++
        }
        return released
    }

    fun buildCacheKey(
        kind: DiagramKind,
        source: String,
        isDark: Boolean,
        accentArgb: Int,
        maxBitmapSide: Int = INLINE_MAX_BITMAP_SIDE,
    ): String {
        val raw = "${kind.name}|v4|$isDark|$accentArgb|$maxBitmapSide|$source"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0xF])
            sb.append(HEX_CHARS[b.toInt() and 0xF])
        }
        return sb.toString()
    }

    suspend fun render(
        context: Context,
        kind: DiagramKind,
        source: String,
        palette: KeyCodePalette,
        dpr: Float,
        darkOverride: Boolean? = null,
        maxBitmapSide: Int = INLINE_MAX_BITMAP_SIDE,
    ): Result<RenderedDiagram> {
        val appCtx = context.applicationContext
        val paletteDark = palette.canvas.luminance() < 0.18f
        val effectiveDark = darkOverride ?: paletteDark
        val effectiveFgHex = when {
            darkOverride == null -> palette.foreground.toHexRgb()
            effectiveDark -> "#EEF1F6"
            else -> "#111827"
        }
        val cacheKey = buildCacheKey(kind, source, effectiveDark, palette.accent.toArgb(), maxBitmapSide)

        // L1 内存缓存（0ms）
        memoryCache.get(cacheKey)?.let { return Result.success(it) }

        // 单飞并发合并：同一张图同时被多个 composable 请求时仅渲染一次
        val newGate = CompletableDeferred<Result<RenderedDiagram>>()
        val existingGate = inFlight.putIfAbsent(cacheKey, newGate)
        if (existingGate != null) {
            return existingGate.await()
        }

        val result = try {
            // L2 磁盘缓存（~4-8ms，仅内联尺寸落盘，全屏 4K 走内存缓存避免占磁盘）
            val diskHit = if (maxBitmapSide <= INLINE_MAX_BITMAP_SIDE) readDiskCache(appCtx, cacheKey) else null
            if (diskHit != null) {
                memoryCache.put(cacheKey, diskHit)
                Result.success(diskHit)
            } else {
                val computed = computeDiagram(
                    appContext = appCtx,
                    kind = kind,
                    source = source,
                    palette = palette,
                    isDark = effectiveDark,
                    foregroundHex = effectiveFgHex,
                    dpr = dpr,
                    maxBitmapSide = maxBitmapSide,
                )
                computed.onSuccess { diagram ->
                    memoryCache.put(cacheKey, diagram)
                    if (maxBitmapSide <= INLINE_MAX_BITMAP_SIDE) {
                        ioScope.launch { writeDiskCache(appCtx, cacheKey, diagram) }
                    }
                }
                computed
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            inFlight.remove(cacheKey, newGate)
        }
        newGate.complete(result)
        return result
    }

    private suspend fun computeDiagram(
        appContext: Context,
        kind: DiagramKind,
        source: String,
        palette: KeyCodePalette,
        isDark: Boolean,
        foregroundHex: String,
        dpr: Float,
        maxBitmapSide: Int,
    ): Result<RenderedDiagram> {
        // Tier 1：纯 SVG 优先走原生 AndroidSVG 极速并行通道（3-12ms，自动深浅主题适配，不占 WebView 锁）
        if (kind == DiagramKind.SVG && NativeSvgRenderer.canUseNativeFastPath(source)) {
            val nativeRes = NativeSvgRenderer.renderToDiagram(
                rawSvg = source,
                isDark = isDark,
                foregroundHex = foregroundHex,
                dpr = dpr,
                maxBitmapSide = maxBitmapSide,
            )
            if (nativeRes.isSuccess) return nativeRes
        }
        // Tier 2：Mermaid 或含 filter/foreignObject 的复杂 SVG 走离屏无头 WebView（同样做 SVG 主题适配）
        val adaptedSource = if (kind == DiagramKind.SVG) {
            NativeSvgRenderer.adaptSvgForTheme(source, isDark = isDark, foregroundHex = foregroundHex)
        } else {
            source
        }
        return renderViaHeadlessWebView(
            appContext = appContext,
            kind = kind,
            source = adaptedSource,
            palette = palette,
            isDark = isDark,
            foregroundHex = foregroundHex,
            dpr = dpr,
            maxBitmapSide = maxBitmapSide,
        )
    }

    private suspend fun renderViaHeadlessWebView(
        appContext: Context,
        kind: DiagramKind,
        source: String,
        palette: KeyCodePalette,
        isDark: Boolean,
        foregroundHex: String,
        dpr: Float,
        maxBitmapSide: Int,
    ): Result<RenderedDiagram> = webViewMutex.withLock {
        runCatching {
            ensureWebViewReady(appContext)
            val reqId = "r${reqSeq.incrementAndGet()}"
            val deferred = CompletableDeferred<String>()
            pendingJs[reqId] = deferred

            val escapedReq = JsonPrimitive(reqId).toString()
            val escapedSource = JsonPrimitive(source).toString()
            val safeDpr = dpr.coerceIn(1.5f, if (maxBitmapSide > INLINE_MAX_BITMAP_SIDE) 3.5f else 2.75f)
            val jsCall = when (kind) {
                DiagramKind.MERMAID -> {
                    val themeJson = JsonPrimitive(buildMermaidThemeVarsJson(palette, isDark, foregroundHex)).toString()
                    "window.apsisRenderMermaid($escapedReq, $escapedSource, $themeJson, $safeDpr, $maxBitmapSide);"
                }
                DiagramKind.SVG -> {
                    "window.apsisRenderSvg($escapedReq, $escapedSource, $safeDpr, $maxBitmapSide);"
                }
            }

            mainHandler.post {
                val wv = webView
                if (wv == null) {
                    pendingJs.remove(reqId)?.completeExceptionally(IllegalStateException("渲染引擎未就绪"))
                } else {
                    wv.evaluateJavascript(jsCall, null)
                }
            }

            val rawJson = try {
                withTimeout(14_000L) { deferred.await() }
            } finally {
                pendingJs.remove(reqId)
            }

            withContext(Dispatchers.Default) {
                val obj = json.parseToJsonElement(rawJson).jsonObject
                val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull == true
                if (!ok) {
                    val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "图形渲染失败"
                    throw IllegalStateException(msg)
                }
                val b64 = obj["imgBase64"]?.jsonPrimitive?.contentOrNull
                    ?: obj["pngBase64"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalStateException("未生成位图数据")
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IllegalStateException("位图解码失败")
                bmp.prepareToDraw()
                RenderedDiagram(
                    bitmap = bmp,
                    imageBitmap = bmp.asImageBitmap(),
                    cssWidth = obj["width"]?.jsonPrimitive?.intOrNull ?: bmp.width,
                    cssHeight = obj["height"]?.jsonPrimitive?.intOrNull ?: bmp.height,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                    usedNativeFastPath = false,
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWebViewReady(appContext: Context) {
        val existing = pageReady
        if (existing != null && webView != null) {
            withTimeout(10_000L) { existing.await() }
            return
        }
        val ready = CompletableDeferred<Unit>()
        pageReady = ready
        mainHandler.post {
            try {
                if (webView == null) {
                    val wv = WebView(appContext).apply {
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = false
                        settings.allowFileAccess = true
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = true
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.blockNetworkLoads = true
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onResult(reqId: String, payloadJson: String) {
                                    pendingJs.remove(reqId)?.complete(payloadJson)
                                }
                            },
                            "ApsisDiagram",
                        )
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                ready.complete(Unit)
                            }
                        }
                        loadUrl("file:///android_asset/render/diagram.html")
                    }
                    webView = wv
                } else {
                    ready.complete(Unit)
                }
            } catch (e: Throwable) {
                pageReady = null
                ready.completeExceptionally(e)
            }
        }
        withTimeout(10_000L) { ready.await() }
    }

    private suspend fun readDiskCache(appContext: Context, cacheKey: String): RenderedDiagram? =
        withContext(Dispatchers.IO) {
            val file = File(File(appContext.cacheDir, DISK_CACHE_DIR), "$cacheKey.bin")
            if (!file.isFile || file.length() < 16L) return@withContext null
            runCatching {
                DataInputStream(file.inputStream().buffered()).use { dis ->
                    if (dis.readInt() != DISK_CACHE_MAGIC) return@runCatching null
                    val cssW = dis.readInt()
                    val cssH = dis.readInt()
                    val nativeFlag = dis.readByte().toInt() != 0
                    val titleLen = dis.readUnsignedShort()
                    val title = if (titleLen > 0) {
                        val tb = ByteArray(titleLen)
                        dis.readFully(tb)
                        String(tb, Charsets.UTF_8)
                    } else {
                        null
                    }
                    val imgBytes = dis.readBytes()
                    val bmp = BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size)
                        ?: return@runCatching null
                    bmp.prepareToDraw()
                    file.setLastModified(System.currentTimeMillis())
                    RenderedDiagram(
                        bitmap = bmp,
                        imageBitmap = bmp.asImageBitmap(),
                        cssWidth = cssW,
                        cssHeight = cssH,
                        title = title,
                        usedNativeFastPath = nativeFlag,
                    )
                }
            }.getOrNull()
        }

    private fun writeDiskCache(appContext: Context, cacheKey: String, diagram: RenderedDiagram) {
        runCatching {
            val dir = File(appContext.cacheDir, DISK_CACHE_DIR)
            if (!dir.exists()) dir.mkdirs()
            val encoded = ByteArrayOutputStream(32 * 1024)
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            if (!diagram.bitmap.compress(format, 92, encoded)) return
            val imgBytes = encoded.toByteArray()
            val titleBytes = diagram.title?.toByteArray(Charsets.UTF_8)?.take(4096)?.toByteArray() ?: ByteArray(0)

            val tmp = File(dir, "$cacheKey.tmp")
            val dest = File(dir, "$cacheKey.bin")
            DataOutputStream(tmp.outputStream().buffered()).use { dos ->
                dos.writeInt(DISK_CACHE_MAGIC)
                dos.writeInt(diagram.cssWidth)
                dos.writeInt(diagram.cssHeight)
                dos.writeByte(if (diagram.usedNativeFastPath) 1 else 0)
                dos.writeShort(titleBytes.size)
                if (titleBytes.isNotEmpty()) dos.write(titleBytes)
                dos.write(imgBytes)
            }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            pruneDiskCacheIfNeeded(dir)
        }
    }

    private fun pruneDiskCacheIfNeeded(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".bin") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_CACHE_BYTES) return
        val oldestFirst = files.sortedBy { it.lastModified() }
        for (f in oldestFirst) {
            if (total <= MAX_DISK_CACHE_BYTES * 3 / 4) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    internal fun buildMermaidThemeVarsJson(
        palette: KeyCodePalette,
        isDark: Boolean,
        fgHexOverride: String? = null,
    ): String {
        val accentHex = palette.accent.toHexRgb()
        val fgHex = fgHexOverride ?: palette.foreground.toHexRgb()
        val secondaryTextHex = if (fgHexOverride != null) {
            if (isDark) "#98A2B3" else "#475569"
        } else {
            palette.secondaryText.toHexRgb()
        }
        val primaryFill = if (isDark) "#1F2636" else "#EEF4FF"
        val secondaryFill = if (isDark) "#251F35" else "#F4EFFD"
        val secondaryBorder = if (isDark) "#B794F4" else "#7C3AED"
        val tertiaryFill = if (isDark) "#1A2B24" else "#ECFAF2"
        val clusterFill = if (isDark) "#171A21" else "#F7F8FB"
        val clusterBorder = if (isDark) "#3A4458" else "#CBD5E1"
        val edgeLabelBg = if (isDark) "#181B22" else "#FFFFFF"
        val seriesColors = if (isDark) {
            listOf("#60A5FA", "#34D399", "#FBBF24", "#A78BFA", "#F472B6", "#38BDF8", "#FB923C", "#94A3B8")
        } else {
            listOf("#2563EB", "#059669", "#D97706", "#7C3AED", "#DB2777", "#0284C7", "#EA580C", "#64748B")
        }

        return buildJsonObject {
            put("darkMode", isDark)
            put("background", "transparent")
            put("primaryColor", primaryFill)
            put("primaryBorderColor", accentHex)
            put("primaryTextColor", fgHex)
            put("secondaryColor", secondaryFill)
            put("secondaryBorderColor", secondaryBorder)
            put("secondaryTextColor", fgHex)
            put("tertiaryColor", tertiaryFill)
            put("tertiaryTextColor", fgHex)
            put("lineColor", secondaryTextHex)
            put("textColor", fgHex)
            put("mainBkg", primaryFill)
            put("nodeBorder", accentHex)
            put("clusterBkg", clusterFill)
            put("clusterBorder", clusterBorder)
            put("edgeLabelBackground", edgeLabelBg)

            // Sequence loops & activations
            put("actorBkg", primaryFill)
            put("actorBorder", accentHex)
            put("actorTextColor", fgHex)
            put("signalColor", secondaryTextHex)
            put("signalTextColor", fgHex)
            put("labelBoxBkgColor", clusterFill)
            put("labelBoxBorderColor", clusterBorder)
            put("labelTextColor", fgHex)
            put("loopTextColor", fgHex)
            put("activationBkgColor", secondaryFill)
            put("activationBorderColor", secondaryBorder)
            put("noteBkgColor", secondaryFill)
            put("noteBorderColor", secondaryBorder)
            put("noteTextColor", fgHex)

            // Pie chart
            seriesColors.forEachIndexed { idx, hex ->
                put("pie${idx + 1}", hex)
            }
            put("pieTitleTextColor", fgHex)
            put("pieSectionTextColor", "#FFFFFF")
            put("pieLegendTextColor", fgHex)
            put("pieStrokeColor", if (isDark) "#111622" else "#FFFFFF")
            put("pieOuterStrokeColor", clusterBorder)
            put("pieOpacity", "0.92")

            // XY Chart
            put(
                "xyChart",
                buildJsonObject {
                    put("backgroundColor", "transparent")
                    put("titleColor", fgHex)
                    put("xAxisLabelColor", secondaryTextHex)
                    put("xAxisTitleColor", fgHex)
                    put("xAxisTickColor", clusterBorder)
                    put("xAxisLineColor", clusterBorder)
                    put("yAxisLabelColor", secondaryTextHex)
                    put("yAxisTitleColor", fgHex)
                    put("yAxisTickColor", clusterBorder)
                    put("yAxisLineColor", clusterBorder)
                    put("plotColorPalette", seriesColors.take(6).joinToString(","))
                },
            )

            // Gantt chart
            put("gridColor", clusterBorder)
            put("todayLineColor", if (isDark) "#F87171" else "#DC2626")
            put("sectionBkgColor", clusterFill)
            put("altSectionBkgColor", if (isDark) "#1C212E" else "#EEF2F7")
            put("taskBkgColor", primaryFill)
            put("taskBorderColor", accentHex)
            put("taskTextColor", fgHex)
            put("taskTextDarkColor", fgHex)
            put("taskTextOutsideColor", fgHex)
            put("activeTaskBkgColor", secondaryFill)
            put("activeTaskBorderColor", secondaryBorder)
            put("doneTaskBkgColor", tertiaryFill)
            put("doneTaskBorderColor", if (isDark) "#34D399" else "#059669")
            put("critBkgColor", if (isDark) "#3B1D26" else "#FEE2E2")
            put("critBorderColor", if (isDark) "#F87171" else "#DC2626")

            // ER & Class diagrams
            put("attributeBackgroundColorOdd", primaryFill)
            put("attributeBackgroundColorEven", clusterFill)
            put("classText", fgHex)

            // Mindmap & Timeline
            seriesColors.take(6).forEachIndexed { idx, hex ->
                put("cScale$idx", hex)
                put("cScaleLabel$idx", "#FFFFFF")
                put("git$idx", hex)
            }

            // GitGraph labels
            put("commitLabelColor", fgHex)
            put("commitLabelBackground", edgeLabelBg)
            put("tagLabelColor", fgHex)
            put("tagLabelBackground", secondaryFill)

            // Quadrant Chart
            put("quadrant1Fill", if (isDark) "#172536" else "#EFF6FF")
            put("quadrant2Fill", if (isDark) "#1E1B33" else "#F5F3FF")
            put("quadrant3Fill", if (isDark) "#152620" else "#ECFDF5")
            put("quadrant4Fill", if (isDark) "#292017" else "#FFFBEB")
            put("quadrantTitleFill", fgHex)
            put("quadrantPointFill", seriesColors[0])
            put("quadrantPointTextFill", fgHex)
            put("quadrantXAxisTextFill", secondaryTextHex)
            put("quadrantYAxisTextFill", secondaryTextHex)
            put("quadrantInternalBorderStrokeFill", clusterBorder)
            put("quadrantExternalBorderStrokeFill", accentHex)

            put("fontFamily", "-apple-system, BlinkMacSystemFont, Roboto, Noto Sans SC, sans-serif")
            put("fontSize", "14px")
        }.toString()
    }

    private fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and toArgb())

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}

private enum class DiagramTab { PREVIEW, SOURCE }

internal data class MermaidDiagramMeta(
    val typeLabel: String,
    val title: String?,
)

internal enum class DiagramLayoutMode {
    COMPACT_ICON,
    PANORAMIC_SCROLL,
    TALL,
    STANDARD,
}

private val MERMAID_FRONTMATTER_TITLE_REGEX = Regex("""(?im)^\s*title\s*:\s*["']?([^"'\r\n]+?)["']?\s*$""")
private val MERMAID_INLINE_TITLE_REGEX = Regex("""(?im)^\s*(?:pie\b.*?\btitle|title|accTitle\s*:)\s+["']?([^"'\r\n]+?)["']?\s*$""")

/** 解析 Mermaid 图表类型标签与内嵌标题（兼容 YAML Frontmatter 与声明行内 title）。 */
internal fun extractMermaidMeta(source: String): MermaidDiagramMeta {
    val trimmed = source.trim()
    var body = trimmed
    var fmTitle: String? = null
    if (trimmed.startsWith("---")) {
        val endIdx = trimmed.indexOf("\n---", startIndex = 3)
        if (endIdx > 0) {
            val frontmatter = trimmed.substring(3, endIdx)
            fmTitle = MERMAID_FRONTMATTER_TITLE_REGEX.find(frontmatter)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            body = trimmed.substring(endIdx + 4)
        }
    }

    val lines = body.lines()
    var firstHeader = ""
    for (rawLine in lines) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("%%")) continue
        firstHeader = line
        break
    }

    val norm = firstHeader.lowercase()
    val typeLabel = when {
        norm.startsWith("flowchart") || norm.startsWith("graph") -> "流程图"
        norm.startsWith("sequencediagram") -> "时序图"
        norm.startsWith("classdiagram") -> "类图"
        norm.startsWith("statediagram") -> "状态图"
        norm.startsWith("erdiagram") -> "ER 关系图"
        norm.startsWith("gantt") -> "甘特图"
        norm.startsWith("pie") -> "饼图"
        norm.startsWith("xychart") -> "趋势图"
        norm.startsWith("mindmap") -> "思维导图"
        norm.startsWith("timeline") -> "时间线"
        norm.startsWith("gitgraph") -> "Git 分支图"
        norm.startsWith("quadrantchart") -> "四象限图"
        norm.startsWith("journey") -> "用户旅程"
        norm.startsWith("c4") -> "C4 架构图"
        else -> "Mermaid 图表"
    }

    val inlineTitle = lines.asSequence()
        .take(12)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("%%") }
        .mapNotNull { line ->
            MERMAID_INLINE_TITLE_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }
        .firstOrNull()

    return MermaidDiagramMeta(
        typeLabel = typeLabel,
        title = fmTitle ?: inlineTitle,
    )
}

/** 按渲染后 CSS 逻辑宽高智能选择内联布局形态：紧凑图标 / 全景横滚 / 竖长图 / 标准画幅。 */
internal fun classifyDiagramLayout(kind: DiagramKind, cssWidth: Int, cssHeight: Int): DiagramLayoutMode {
    val safeW = cssWidth.coerceAtLeast(1)
    val safeH = cssHeight.coerceAtLeast(1)
    if (kind == DiagramKind.SVG && maxOf(safeW, safeH) <= 152) {
        return DiagramLayoutMode.COMPACT_ICON
    }
    val rawAspect = safeW.toFloat() / safeH.toFloat()
    return when {
        rawAspect > 2.25f || (safeW >= 680 && rawAspect >= 1.55f) -> DiagramLayoutMode.PANORAMIC_SCROLL
        rawAspect < 0.68f -> DiagramLayoutMode.TALL
        else -> DiagramLayoutMode.STANDARD
    }
}

private fun clampLightboxPan(rawX: Float, rawY: Float, scale: Float, containerSize: IntSize): Pair<Float, Float> {
    if (scale <= 1.02f) return 0f to 0f
    val w = (containerSize.width.takeIf { it > 0 } ?: 1080).toFloat()
    val h = (containerSize.height.takeIf { it > 0 } ?: 1920).toFloat()
    val maxX = (w * (scale - 1f) * 0.65f).coerceAtLeast(180f)
    val maxY = (h * (scale - 1f) * 0.65f).coerceAtLeast(180f)
    return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
}

/**
 * 原生 Compose 矢量图表卡片（Mermaid 流程图 / SVG 矢量图）：
 * - SVG 优先走原生 AndroidSVG 极速并行绘制 + 预估算宽高比（零布局跳动）
 * - 滚动感知延迟加载（快速滑动不抢 120Hz 帧预算，命中 L1 缓存则 0ms 瞬出）
 * - 支持「图表 / 源码」切换、动效复制与全屏 1x–5x 双指缩放灯箱
 */
@Composable
fun DiagramCard(
    kind: DiagramKind,
    source: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val isDark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(14.dp)

    val cacheKey = remember(kind, source, isDark, palette.accent) {
        DiagramRenderer.buildCacheKey(kind, source, isDark, palette.accent.toArgb())
    }
    val mermaidMeta = remember(kind, source) {
        if (kind == DiagramKind.MERMAID) extractMermaidMeta(source) else null
    }
    val preMeasuredAspect = remember(kind, source) {
        if (kind == DiagramKind.SVG) NativeSvgRenderer.extractAspectRatio(source) else null
    }
    val preMeasuredTitle = remember(kind, source) {
        if (kind == DiagramKind.SVG) NativeSvgRenderer.extractTitle(source) else null
    }

    var rendered by remember(cacheKey) { mutableStateOf(DiagramRenderer.peekCache(cacheKey)) }
    var renderError by remember(cacheKey) { mutableStateOf<String?>(null) }
    var loading by remember(cacheKey) { mutableStateOf(rendered == null) }
    var activeTab by remember(cacheKey) { mutableStateOf(DiagramTab.PREVIEW) }
    var showFullscreen by remember(cacheKey) { mutableStateOf(false) }
    var copiedRecently by remember(source) { mutableStateOf(false) }
    var retryNonce by remember(cacheKey) { mutableIntStateOf(0) }

    LaunchedEffect(cacheKey, retryNonce) {
        if (rendered != null && retryNonce == 0) {
            loading = false
            return@LaunchedEffect
        }
        // 快速惯性滚动期间暂缓冷渲染，避免抢占 120Hz 帧预算；原生快速 SVG 仅在滑停后瞬间出图
        if (ChatScrollingBus.isScrolling.value) {
            snapshotFlow { ChatScrollingBus.isScrolling.value }.first { !it }
        }
        loading = true
        renderError = null
        val res = DiagramRenderer.render(
            context = context,
            kind = kind,
            source = source,
            palette = palette,
            dpr = density.density,
        )
        res.onSuccess {
            rendered = it
            renderError = null
        }.onFailure { err ->
            renderError = err.message ?: "渲染失败"
        }
        loading = false
    }

    val badgeTint = if (kind == DiagramKind.MERMAID) {
        if (isDark) Color(0xFFB794F4) else Color(0xFF7C3AED)
    } else {
        if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    }
    val headerTitle = rendered?.title?.takeIf { it.isNotBlank() }
        ?: mermaidMeta?.title
        ?: preMeasuredTitle
        ?: mermaidMeta?.typeLabel
        ?: "SVG 矢量图"
    val typeBadgeLabel = mermaidMeta?.typeLabel?.takeIf { it != headerTitle }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(0.75.dp, palette.border, shape)
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
    ) {
        // Editorial header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.cardAlt.copy(alpha = 0.78f))
                .padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeTint.copy(alpha = if (isDark) 0.18f else 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    KcIcon(
                        resId = if (kind == DiagramKind.MERMAID) R.drawable.ic_tree_graph else R.drawable.ic_tree_file_read,
                        size = 13.dp,
                        tint = badgeTint,
                    )
                }
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (typeBadgeLabel != null) {
                    Text(
                        text = typeBadgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = badgeTint,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(badgeTint.copy(alpha = if (isDark) 0.16f else 0.11f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(0.5.dp, palette.border, CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeTab = if (activeTab == DiagramTab.PREVIEW) DiagramTab.SOURCE else DiagramTab.PREVIEW
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (activeTab == DiagramTab.PREVIEW) Icons.Rounded.Code else Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (activeTab == DiagramTab.PREVIEW) "源码" else "图表",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.secondaryText,
                    )
                }

                if (rendered != null && activeTab == DiagramTab.PREVIEW) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showFullscreen = true
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "全屏缩放查看",
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            clipboard.setText(AnnotatedString(source))
                            copiedRecently = true
                            scope.launch {
                                delay(1600L)
                                copiedRecently = false
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = copiedRecently,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "diagram-copy-state",
                    ) { copied ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (copied) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已复制",
                                    tint = palette.success,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "已复制",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.success,
                                )
                            } else {
                                KcIcon(
                                    resId = R.drawable.ic_kc_copy,
                                    contentDescription = "复制源码",
                                    tint = palette.mutedText,
                                    size = 14.dp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Body: Diagram Canvas OR Highlighted Source
        val bodyStage = when {
            activeTab == DiagramTab.SOURCE -> "source"
            renderError != null -> "error"
            loading || rendered == null -> "loading"
            else -> "ready"
        }
        AnimatedContent(
            targetState = bodyStage,
            transitionSpec = {
                (
                    fadeIn(MotionTokens.ContentEnterFadeTween) +
                        scaleIn(initialScale = 0.985f, animationSpec = MotionTokens.PageDepthSpring)
                ) togetherWith fadeOut(MotionTokens.ContentExitFadeTween)
            },
            label = "diagram-card-body",
        ) { stage ->
            if (stage == "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .heightIn(min = 84.dp, max = 380.dp)
                        .then(
                            if (preMeasuredAspect != null) {
                                Modifier.aspectRatio(preMeasuredAspect, matchHeightConstraintsFirst = false)
                            } else {
                                Modifier.heightIn(min = 112.dp)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = badgeTint,
                        )
                        Text(
                            text = if (kind == DiagramKind.SVG) "正在渲染矢量图…" else "正在离线渲染图表…",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.mutedText,
                        )
                    }
                }
            } else if (stage == "ready" && rendered != null) {
                val diagram = rendered!!
                val rawAspect = (diagram.cssWidth.toFloat() / diagram.cssHeight.coerceAtLeast(1).toFloat())
                    .coerceIn(0.25f, 8.0f)
                val layoutMode = classifyDiagramLayout(kind, diagram.cssWidth, diagram.cssHeight)
                val stageShape = RoundedCornerShape(10.dp)
                val stageBg = palette.canvas.copy(alpha = if (isDark) 0.44f else 0.56f)
                val stageBorder = palette.border.copy(alpha = 0.65f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(stageShape)
                            .background(stageBg)
                            .border(0.5.dp, stageBorder, stageShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showFullscreen = true
                            },
                    ) {
                        when (layoutMode) {
                            DiagramLayoutMode.PANORAMIC_SCROLL -> {
                                val targetHeightDp = (if (rawAspect > 3.2f) 156f else 204f).dp
                                val targetWidthDp = (targetHeightDp.value * rawAspect).coerceIn(380f, 1800f).dp
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Image(
                                        bitmap = diagram.imageBitmap,
                                        contentDescription = headerTitle,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .width(targetWidthDp)
                                            .height(targetHeightDp),
                                    )
                                }
                            }
                            DiagramLayoutMode.COMPACT_ICON -> {
                                val targetWidthDp = (diagram.cssWidth * 2f).coerceIn(72f, 144f).dp
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = diagram.imageBitmap,
                                        contentDescription = headerTitle,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .width(targetWidthDp)
                                            .sizeIn(minWidth = 72.dp, minHeight = 48.dp, maxWidth = 148.dp, maxHeight = 148.dp)
                                            .aspectRatio(rawAspect.coerceIn(0.65f, 3.0f), matchHeightConstraintsFirst = false),
                                    )
                                }
                            }
                            DiagramLayoutMode.TALL -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = diagram.imageBitmap,
                                        contentDescription = headerTitle,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 140.dp, max = 440.dp)
                                            .aspectRatio(rawAspect.coerceIn(0.48f, 0.72f), matchHeightConstraintsFirst = false),
                                    )
                                }
                            }
                            DiagramLayoutMode.STANDARD -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = diagram.imageBitmap,
                                        contentDescription = headerTitle,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 110.dp, max = 380.dp)
                                            .aspectRatio(rawAspect.coerceIn(0.68f, 2.25f), matchHeightConstraintsFirst = false),
                                    )
                                }
                            }
                        }
                    }

                    val footerHint = when (layoutMode) {
                        DiagramLayoutMode.PANORAMIC_SCROLL -> "左右滑动浏览 · 点击全屏高清缩放"
                        DiagramLayoutMode.TALL -> "点击全屏高清查看"
                        DiagramLayoutMode.STANDARD ->
                            if (maxOf(diagram.cssWidth, diagram.cssHeight) > 200) "点击全屏 1x–5x 缩放" else null
                        DiagramLayoutMode.COMPACT_ICON -> null
                    }
                    if (footerHint != null) {
                        Text(
                            text = footerHint,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = palette.mutedText,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.codeBackground)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (renderError != null && activeTab == DiagramTab.PREVIEW) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "图表语法暂无法渲染：$renderError",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.danger,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.danger.copy(alpha = 0.14f))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        retryNonce++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "重试渲染",
                                    tint = palette.danger,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "重试渲染",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.danger,
                                )
                            }
                        }
                    }
                    val highlightColors = rememberHighlightColors(palette)
                    val lang = if (kind == DiagramKind.MERMAID) "mermaid" else "xml"
                    val highlighted = remember(lang, source, highlightColors) {
                        highlightCode(lang, source, highlightColors)
                    }
                    Text(
                        text = highlighted ?: AnnotatedString(source),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            lineHeight = 19.sp,
                        ),
                        color = palette.codeText,
                        softWrap = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }

    val fullDiagram = rendered
    if (showFullscreen && fullDiagram != null) {
        DiagramFullscreenLightbox(
            initialDiagram = fullDiagram,
            kind = kind,
            source = source,
            palette = palette,
            title = headerTitle,
            initialDarkBackdrop = isDark,
            onCopySource = {
                clipboard.setText(AnnotatedString(source))
            },
            onDismiss = { showFullscreen = false },
        )
    }
}

/** 将高清矢量图合成到干净底色画布并无权限保存到系统相册（Pictures/Apsis）。 */
private suspend fun saveDiagramToGallery(
    context: Context,
    bitmap: Bitmap,
    title: String,
    backgroundArgb: Int,
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val margin = 32
        val outW = bitmap.width + margin * 2
        val outH = bitmap.height + margin * 2
        val flattened = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flattened)
        canvas.drawColor(backgroundArgb)
        canvas.drawBitmap(bitmap, margin.toFloat(), margin.toFloat(), null)

        val safeTitle = title
            .replace(Regex("""[^\w\u4E00-\u9FFF-]+"""), "_")
            .trim('_')
            .take(36)
            .ifBlank { "apsis_diagram" }
        val fileName = "${safeTitle}_${System.currentTimeMillis() / 1000L}.png"

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Apsis")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("无法创建相册图片")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!flattened.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IllegalStateException("PNG 编码失败")
                        }
                    } ?: throw IllegalStateException("无法写入相册文件")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Pictures/Apsis/$fileName"
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Apsis",
                )
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.outputStream().use { out ->
                    if (!flattened.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IllegalStateException("PNG 编码失败")
                    }
                }
                file.absolutePath
            }
        } finally {
            flattened.recycle()
        }
    }
}

@Composable
private fun DiagramFullscreenLightbox(
    initialDiagram: RenderedDiagram,
    kind: DiagramKind,
    source: String,
    palette: KeyCodePalette,
    title: String,
    initialDarkBackdrop: Boolean,
    onCopySource: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scheduler = LocalMotionScheduler.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var darkCanvas by remember { mutableStateOf(initialDarkBackdrop) }
    var activeDiagram by remember(initialDiagram) { mutableStateOf(initialDiagram) }
    var isHiResReady by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var savedRecently by remember { mutableStateOf(false) }
    val scaleAnim = remember { Animatable(1f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }
    val lightboxReveal = remember { Animatable(0f) }
    var dismissing by remember { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(Unit) {
        scheduler.pulseAutoAnimation(
            level = MotionPriority.CRITICAL,
            durationNanos = 280_000_000L,
        )
        lightboxReveal.animateTo(1f, animationSpec = MotionTokens.DialogEnterSpring)
    }

    fun dismissWithAnimation() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            scheduler.pulseAutoAnimation(
                level = MotionPriority.INTERACTIVE,
                durationNanos = 160_000_000L,
            )
            lightboxReveal.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 130, easing = FastOutLinearInEasing),
            )
            onDismiss()
        }
    }

    // 打开全屏或切换深浅画布时，自动异步按 3600px 矢量高清重绘（放大到 500% 依然锐利）
    LaunchedEffect(kind, source, darkCanvas) {
        isHiResReady = false
        val hiRes = DiagramRenderer.render(
            context = context,
            kind = kind,
            source = source,
            palette = palette,
            dpr = 3.5f,
            darkOverride = darkCanvas,
            maxBitmapSide = DiagramRenderer.LIGHTBOX_HIRES_MAX_SIDE,
        )
        hiRes.onSuccess {
            activeDiagram = it
            isHiResReady = true
        }
    }

    val bg by animateColorAsState(
        targetValue = if (darkCanvas) Color(0xFF0E1015) else Color(0xFFF8FAFC),
        animationSpec = tween(durationMillis = 220),
        label = "lightbox-bg",
    )
    val fg by animateColorAsState(
        targetValue = if (darkCanvas) Color(0xFFF1F5F9) else Color(0xFF0F172A),
        animationSpec = tween(durationMillis = 220),
        label = "lightbox-fg",
    )

    Dialog(
        onDismissRequest = { dismissWithAnimation() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { containerSize = it }
                .graphicsLayer {
                    alpha = lightboxReveal.value.coerceIn(0f, 1f)
                }
                .background(bg)
                .pointerInput(activeDiagram, containerSize) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val prevScale = scaleAnim.value
                        val next = (prevScale * zoom).coerceIn(1f, 5f)
                        val factor = if (prevScale > 0f) next / prevScale else 1f
                        val cx = containerSize.width / 2f
                        val cy = containerSize.height / 2f
                        val rawX = (offsetXAnim.value + pan.x) * factor + (centroid.x - cx) * (1f - factor)
                        val rawY = (offsetYAnim.value + pan.y) * factor + (centroid.y - cy) * (1f - factor)
                        val (clampedX, clampedY) = clampLightboxPan(rawX, rawY, next, containerSize)
                        scope.launch {
                            scaleAnim.snapTo(next)
                            offsetXAnim.snapTo(clampedX)
                            offsetYAnim.snapTo(clampedY)
                        }
                    }
                }
                .pointerInput(activeDiagram) {
                    detectTapGestures(
                        onDoubleTap = {
                            scope.launch {
                                scheduler.pulseAutoAnimation(
                                    level = MotionPriority.INTERACTIVE,
                                    durationNanos = 260_000_000L,
                                )
                                if (scaleAnim.value > 1.25f) {
                                    launch { scaleAnim.animateTo(1f, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetXAnim.animateTo(0f, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetYAnim.animateTo(0f, MotionTokens.LightboxZoomSpring) }
                                } else {
                                    scaleAnim.animateTo(2.5f, MotionTokens.LightboxZoomSpring)
                                }
                            }
                        },
                    )
                },
        ) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 24.dp.toPx()
                val radius = 1.dp.toPx()
                val dotColor = fg.copy(alpha = 0.07f)
                var x = step * 0.5f
                while (x < size.width) {
                    var y = step * 0.5f
                    while (y < size.height) {
                        drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }

            Image(
                bitmap = activeDiagram.imageBitmap,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 72.dp)
                    .graphicsLayer {
                        val reveal = lightboxReveal.value.coerceIn(0f, 1f)
                        val revealScale = 0.92f + 0.08f * reveal
                        val s = scaleAnim.value * revealScale
                        scaleX = s
                        scaleY = s
                        translationX = offsetXAnim.value
                        translationY = offsetYAnim.value + (1f - reveal) * 14.dp.toPx()
                    },
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "$title · ${(scaleAnim.value * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(fg.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (isHiResReady) "HD" else "重绘…",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = fg.copy(alpha = 0.85f),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        enabled = !saving,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            saving = true
                            scope.launch {
                                val res = saveDiagramToGallery(
                                    context = context,
                                    bitmap = activeDiagram.bitmap,
                                    title = title,
                                    backgroundArgb = bg.toArgb(),
                                )
                                saving = false
                                res.onSuccess {
                                    savedRecently = true
                                    Toast.makeText(context, "已保存到相册 Pictures/Apsis", Toast.LENGTH_SHORT).show()
                                    delay(1600L)
                                    savedRecently = false
                                }.onFailure { err ->
                                    Toast.makeText(context, "保存失败：${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (savedRecently) Icons.Rounded.Check else Icons.Rounded.Download,
                            contentDescription = "保存到相册",
                            tint = if (savedRecently) Color(0xFF4ADE80) else fg,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            darkCanvas = !darkCanvas
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Contrast,
                            contentDescription = "切换深浅底色",
                            tint = fg,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCopySource()
                            Toast.makeText(context, "已复制源码", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        KcIcon(resId = R.drawable.ic_kc_copy, size = 18.dp, tint = fg)
                    }
                    IconButton(onClick = { dismissWithAnimation() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = fg,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .clip(CircleShape)
                    .background(bg.copy(alpha = 0.84f))
                    .border(0.75.dp, fg.copy(alpha = 0.14f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(1f to "1x", 2f to "2x", 3f to "3x").forEach { (targetScale, label) ->
                    val active = abs(scaleAnim.value - targetScale) < 0.2f
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) fg.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    scheduler.pulseAutoAnimation(
                                        level = MotionPriority.INTERACTIVE,
                                        durationNanos = 240_000_000L,
                                    )
                                    val (tx, ty) = clampLightboxPan(
                                        offsetXAnim.value,
                                        offsetYAnim.value,
                                        targetScale,
                                        containerSize,
                                    )
                                    launch { scaleAnim.animateTo(targetScale, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetXAnim.animateTo(tx, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetYAnim.animateTo(ty, MotionTokens.LightboxZoomSpring) }
                                }
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = if (active) fg else fg.copy(alpha = 0.68f),
                        )
                    }
                }
                if (scaleAnim.value > 1.05f) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.18f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    scheduler.pulseAutoAnimation(
                                        level = MotionPriority.INTERACTIVE,
                                        durationNanos = 240_000_000L,
                                    )
                                    launch { scaleAnim.animateTo(1f, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetXAnim.animateTo(0f, MotionTokens.LightboxZoomSpring) }
                                    launch { offsetYAnim.animateTo(0f, MotionTokens.LightboxZoomSpring) }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "复位",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                    }
                }
            }
        }
    }
}
