package dev.keycode.app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import coil3.compose.AsyncImage
import com.caverock.androidsvg.PreserveAspectRatio
import com.caverock.androidsvg.SVG
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackIconSlot
import dev.keycode.app.ui.theme.ThemePackIconTintMode
import dev.keycode.app.ui.theme.themePackModelCacheKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.roundToInt

private val SVG_COLOR_ATTR_REGEX = Regex("""\b(?:fill|stroke)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val SVG_CSS_COLOR_REGEX = Regex("""(?:^|[;{\s"'])(?:fill|stroke)\s*:\s*([^;}"'\r\n]+)""", RegexOption.IGNORE_CASE)
private val SVG_CURRENT_COLOR_REGEX = Regex("""\bcurrentColor\b""", RegexOption.IGNORE_CASE)
private val SVG_SCRIPT_REGEX = Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE)
private val SVG_OPEN_TAG_REGEX = Regex("<svg\\b([^>]*)>", RegexOption.IGNORE_CASE)
private val SVG_MONOCHROME_INK_TOKENS = setOf(
    "#000", "#0000", "#000000", "#000000ff",
    "#111", "#111111", "#222", "#222222", "#333", "#333333",
    "#444", "#444444", "#555", "#555555", "#666", "#666666",
    "#777", "#777777", "#888", "#888888", "#999", "#999999",
    "#aaa", "#aaaaaa", "#bbb", "#bbbbbb", "#ccc", "#cccccc",
    "#ddd", "#dddddd", "#eee", "#eeeeee",
    "#fff", "#ffff", "#ffffff", "#ffffffff",
    "black", "white", "currentcolor", "rgb(0,0,0)", "rgb(255,255,255)",
)

internal fun sanitizeIconSvgForRender(rawXml: String): String {
    val cleaned = rawXml
        .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        .replace(SVG_SCRIPT_REGEX, "")
    val start = cleaned.indexOf("<svg", ignoreCase = true)
    val end = cleaned.lastIndexOf("</svg>", ignoreCase = true)
    if (start < 0 || end < start) return cleaned.trim()
    val slice = cleaned.substring(start, end + 6).trim()
    val openMatch = SVG_OPEN_TAG_REGEX.find(slice) ?: return slice
    val attrs = openMatch.groupValues[1]
    return if (Regex("""\bxmlns\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)) {
        slice
    } else {
        slice.replaceRange(openMatch.range, "<svg xmlns=\"http://www.w3.org/2000/svg\"$attrs>")
    }
}

private fun isMonochromeInkToken(rawColor: String): Boolean {
    val norm = rawColor.trim().lowercase(Locale.US).replace(Regex("\\s+"), "")
    if (norm in SVG_MONOCHROME_INK_TOKENS) return true
    if (norm.startsWith("rgba(0,0,0,") || norm.startsWith("rgba(255,255,255,")) return true
    if (norm.startsWith("#")) {
        val hex = norm.substring(1)
        when (hex.length) {
            3, 4 -> return hex[0] == hex[1] && hex[1] == hex[2]
            6, 8 -> return hex.substring(0, 2) == hex.substring(2, 4) &&
                hex.substring(2, 4) == hex.substring(4, 6)
        }
    }
    return false
}

/**
 * 纯 Kotlin 判断 SVG 图标是否为单色图标（供 AUTO 模式决定是否随界面字色/强调色自动染色）。
 * 兼容 XML 属性 (`fill="..."`) 与 CSS/内联样式 (`style="fill:#000"`)：
 * - 含 `currentColor` 或全部为黑白灰中性色：判定为单色适配图标
 * - 含彩色调或 `url(...)` 渐变：保留原彩
 */
internal fun isMonochromeIconSvg(svgXml: String): Boolean {
    if (SVG_CURRENT_COLOR_REGEX.containsMatchIn(svgXml)) return true
    val distinctColors = linkedSetOf<String>()
    fun collect(raw: String): Boolean {
        val norm = raw.trim().lowercase(Locale.US).replace(Regex("\\s+"), "")
        if (norm.isEmpty() || norm == "none" || norm == "transparent" || norm == "inherit") return true
        if (norm.startsWith("url(")) return false
        distinctColors.add(norm)
        return true
    }
    for (m in SVG_COLOR_ATTR_REGEX.findAll(svgXml)) {
        if (!collect(m.groupValues[1])) return false
    }
    for (m in SVG_CSS_COLOR_REGEX.findAll(svgXml)) {
        if (!collect(m.groupValues[1])) return false
    }
    if (distinctColors.isEmpty()) return true
    return distinctColors.all { isMonochromeInkToken(it) }
}

/**
 * 将 SVG 图标中的 `currentColor`、XML 属性色及 CSS 内联样式色替换为目标 `#RRGGBB` 颜色。
 */
internal fun applyTintToIconSvg(svgXml: String, tintHex: String, forceAllFills: Boolean): String {
    var out = SVG_CURRENT_COLOR_REGEX.replace(svgXml, tintHex)
    if (forceAllFills || isMonochromeIconSvg(svgXml)) {
        fun shouldReplaceColor(raw: String): Boolean {
            val norm = raw.trim().lowercase(Locale.US)
            return norm.isNotEmpty() &&
                norm != "none" &&
                norm != "transparent" &&
                norm != "inherit" &&
                !norm.startsWith("url(")
        }
        out = SVG_COLOR_ATTR_REGEX.replace(out) { m ->
            val raw = m.groupValues[1]
            if (shouldReplaceColor(raw)) {
                m.value.replace(raw, tintHex)
            } else {
                m.value
            }
        }
        out = SVG_CSS_COLOR_REGEX.replace(out) { m ->
            val raw = m.groupValues[1]
            if (shouldReplaceColor(raw)) {
                val idx = m.value.lastIndexOf(raw)
                if (idx >= 0) {
                    m.value.substring(0, idx) + tintHex + m.value.substring(idx + raw.length)
                } else {
                    m.value
                }
            } else {
                m.value
            }
        }
        // 处理根节点未显式声明 fill 的纯填充图标（默认黑色 fill，如 <svg><path d="..."/></svg> 或含 stroke="none" 的图标）
        val openMatch = SVG_OPEN_TAG_REGEX.find(out)
        if (openMatch != null) {
            val attrs = openMatch.groupValues[1]
            val hasRootFill = Regex("""\bfill\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(attrs) ||
                Regex("""(?:^|[;\s"'])fill\s*:""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
            if (!hasRootFill) {
                out = out.replaceRange(
                    openMatch.range,
                    "<svg fill=\"$tintHex\"$attrs>",
                )
            }
        }
    }
    return out
}

internal fun colorToRgbHex(color: Color): String {
    val rgb = color.toArgb() and 0x00FFFFFF
    return String.format(Locale.US, "#%06X", rgb)
}

internal data class CachedSvgIcon(
    val bitmap: ImageBitmap,
    val applyGpuTint: Boolean,
)

/**
 * 进程级 SVG 图标光栅化内存缓存（以白模底稿缓存，着色切换走零耗时 GPU ColorFilter），保证 120Hz 滚动零重绘开销。
 */
internal object ThemePackSvgIconCache {
    private val cache = LruCache<String, CachedSvgIcon>(96)

    fun get(key: String): CachedSvgIcon? = synchronized(cache) { cache.get(key) }

    fun put(key: String, item: CachedSvgIcon) {
        synchronized(cache) { cache.put(key, item) }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
    }
}

private const val MAX_ICON_READ_BYTES = 4 * 1024 * 1024

internal fun isSvgIconModel(model: Any?): Boolean = when (model) {
    is File -> model.name.endsWith(".svg", ignoreCase = true)
    is Uri -> {
        val raw = model.toString()
        val noQuery = raw.substringBefore('?').substringBefore('#')
        noQuery.endsWith(".svg", ignoreCase = true) ||
            raw.startsWith("data:image/svg+xml", ignoreCase = true)
    }
    is String -> {
        val raw = model.trim()
        val noQuery = raw.substringBefore('?').substringBefore('#')
        noQuery.endsWith(".svg", ignoreCase = true) ||
            raw.startsWith("data:image/svg+xml", ignoreCase = true)
    }
    else -> false
}

private fun decodeDataSvgUri(uriStr: String): ByteArray? = runCatching {
    val commaIdx = uriStr.indexOf(',')
    if (commaIdx <= 0 || commaIdx >= uriStr.length - 1) return@runCatching null
    val meta = uriStr.substring(0, commaIdx).lowercase(Locale.US)
    val payload = uriStr.substring(commaIdx + 1)
    if (!meta.startsWith("data:image/svg+xml")) return@runCatching null
    if (meta.contains(";base64")) {
        Base64.decode(payload, Base64.DEFAULT)
    } else {
        runCatching { URLDecoder.decode(payload, "UTF-8") }.getOrElse { payload }.toByteArray(Charsets.UTF_8)
    }
}.getOrNull()

private fun readBoundedStream(input: java.io.InputStream): ByteArray? = input.use { stream ->
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16384)
    var total = 0
    while (true) {
        val n = stream.read(buf)
        if (n <= 0) break
        total += n
        if (total > MAX_ICON_READ_BYTES) return null
        out.write(buf, 0, n)
    }
    out.toByteArray()
}

private fun readIconModelBytes(context: Context, model: Any): ByteArray? = runCatching {
    when (model) {
        is File -> if (model.isFile && model.length() in 1L..MAX_ICON_READ_BYTES.toLong()) model.readBytes() else null
        is Uri -> when {
            model.toString().startsWith("file:///android_asset/") -> {
                val assetRel = model.toString().removePrefix("file:///android_asset/").substringBefore('?').substringBefore('#')
                readBoundedStream(context.assets.open(assetRel))
            }
            model.scheme == "file" -> {
                val p = model.path?.let { File(it) }
                if (p != null && p.isFile && p.length() in 1L..MAX_ICON_READ_BYTES.toLong()) p.readBytes() else null
            }
            model.scheme == "content" -> context.contentResolver.openInputStream(model)?.let(::readBoundedStream)
            model.scheme == "data" -> decodeDataSvgUri(model.toString())
            else -> null
        }
        is String -> {
            val trimmed = model.trim()
            val assetPrefix = "file:///android_asset/"
            when {
                trimmed.startsWith("data:image/svg+xml", ignoreCase = true) -> decodeDataSvgUri(trimmed)
                trimmed.startsWith(assetPrefix) -> {
                    val assetRel = trimmed.removePrefix(assetPrefix).substringBefore('?').substringBefore('#')
                    readBoundedStream(context.assets.open(assetRel))
                }
                trimmed.startsWith("file://") -> {
                    val path = Uri.parse(trimmed).path ?: trimmed.removePrefix("file://").substringBefore('?').substringBefore('#')
                    val f = File(path)
                    if (f.isFile && f.length() in 1L..MAX_ICON_READ_BYTES.toLong()) f.readBytes() else null
                }
                trimmed.startsWith("content://") -> {
                    context.contentResolver.openInputStream(Uri.parse(trimmed))?.let(::readBoundedStream)
                }
                else -> {
                    val cleanPath = trimmed.substringBefore('?').substringBefore('#')
                    val f = File(cleanPath)
                    if (f.isFile && f.length() in 1L..MAX_ICON_READ_BYTES.toLong()) f.readBytes() else null
                }
            }
        }
        else -> null
    }
}.getOrNull()

private fun ensureSvgViewBox(svg: SVG, rawXml: String = "") {
    val vb = svg.documentViewBox
    if (vb == null || vb.width() <= 0f || vb.height() <= 0f) {
        val parsed = if (rawXml.isNotEmpty()) NativeSvgRenderer.extractIntrinsicSize(rawXml) else null
        val w = parsed?.first ?: svg.documentWidth.takeIf { it > 0f } ?: 24f
        val h = parsed?.second ?: svg.documentHeight.takeIf { it > 0f } ?: 24f
        svg.setDocumentViewBox(0f, 0f, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
    }
}

private fun renderSvgIconBitmap(
    context: Context,
    model: Any,
    sizePx: Int,
    tintMode: ThemePackIconTintMode,
): CachedSvgIcon? = runCatching {
    val bytes = readIconModelBytes(context, model) ?: return null
    val cleanXml = sanitizeIconSvgForRender(bytes.toString(Charsets.UTF_8))
    val applyGpuTint = when (tintMode) {
        ThemePackIconTintMode.TINT -> true
        ThemePackIconTintMode.ORIGINAL -> false
        ThemePackIconTintMode.AUTO -> isMonochromeIconSvg(cleanXml)
    }
    val finalXml = if (applyGpuTint) {
        // 统一烘培为纯白矢量底稿，后续任意主题切换/按压态颜色变化均走零成本 GPU ColorFilter
        applyTintToIconSvg(
            svgXml = cleanXml,
            tintHex = "#FFFFFF",
            forceAllFills = true,
        )
    } else {
        cleanXml
    }
    val svg = SVG.getFromString(finalXml)
    ensureSvgViewBox(svg, cleanXml)
    val dim = sizePx.coerceIn(24, 256)
    svg.setDocumentWidth(dim.toFloat())
    svg.setDocumentHeight(dim.toFloat())
    svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)
    val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    svg.renderToCanvas(canvas, RectF(0f, 0f, dim.toFloat(), dim.toFloat()))
    bmp.prepareToDraw()
    CachedSvgIcon(
        bitmap = bmp.asImageBitmap(),
        applyGpuTint = applyGpuTint,
    )
}.getOrNull()

/**
 * 将 `KcIcon` 使用的内置矢量资源 ID 映射为子主题包可替换图标槽位。
 */
internal fun drawableResToThemePackIconSlot(@DrawableRes resId: Int): ThemePackIconSlot? = when (resId) {
    R.drawable.ic_kc_menu -> ThemePackIconSlot.MENU
    R.drawable.ic_kc_host -> ThemePackIconSlot.HOST
    R.drawable.ic_kc_plus -> ThemePackIconSlot.PLUS
    R.drawable.ic_kc_send_up -> ThemePackIconSlot.SEND
    R.drawable.ic_kc_stop -> ThemePackIconSlot.STOP
    R.drawable.ic_kc_mic -> ThemePackIconSlot.MIC
    R.drawable.ic_kc_new_chat -> ThemePackIconSlot.NEW_CHAT
    R.drawable.ic_kc_folder -> ThemePackIconSlot.FOLDER
    R.drawable.ic_kc_search -> ThemePackIconSlot.SEARCH
    R.drawable.ic_kc_terminal -> ThemePackIconSlot.TERMINAL
    else -> null
}

/**
 * 渲染任意子主题包图标模型（支持 SVG 矢量按需着色与 PNG/WebP 透明贴纸图标）。
 */
@Composable
fun ThemePackIconModelView(
    model: Any,
    size: Dp,
    tint: Color,
    tintMode: ThemePackIconTintMode,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    fallback: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = with(density) { (size.toPx() * 2f).roundToInt().coerceIn(48, 256) }
    val modelKey = themePackModelCacheKey(model) ?: model.toString()

    if (isSvgIconModel(model)) {
        val cacheKey = "$modelKey|$sizePx|${tintMode.key}"
        var cached by remember(cacheKey) { mutableStateOf(ThemePackSvgIconCache.get(cacheKey)) }
        LaunchedEffect(cacheKey) {
            if (cached == null) {
                val rendered = withContext(Dispatchers.IO) {
                    renderSvgIconBitmap(context.applicationContext, model, sizePx, tintMode)
                }
                if (rendered != null) {
                    ThemePackSvgIconCache.put(cacheKey, rendered)
                    cached = rendered
                }
            }
        }
        val ready = cached
        if (ready != null) {
            Image(
                bitmap = ready.bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                colorFilter = if (ready.applyGpuTint && tint != Color.Unspecified) ColorFilter.tint(tint) else null,
                alpha = if (!ready.applyGpuTint && tint != Color.Unspecified) tint.alpha else 1f,
                modifier = modifier.size(size),
            )
        } else if (fallback != null) {
            fallback()
        } else {
            Box(modifier = modifier.size(size))
        }
    } else {
        val request = rememberThemePackImageRequest(model = model, crossfadeMs = 120)
        val colorFilter = if (tintMode == ThemePackIconTintMode.TINT && tint != Color.Unspecified) {
            ColorFilter.tint(tint)
        } else {
            null
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            colorFilter = colorFilter,
            alpha = if (tint != Color.Unspecified && tintMode != ThemePackIconTintMode.TINT) tint.alpha else 1f,
            modifier = modifier.size(size),
        )
    }
}

/**
 * 若当前激活子主题包配置了对应槽位的自定义图标，则渲染自定义图标；否则无缝回退至默认图标。
 */
@Composable
fun ThemePackIconOrFallback(
    slot: ThemePackIconSlot,
    size: Dp,
    tint: Color,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit,
) {
    val active = LocalActiveThemePack.current
    val model = active?.effectiveIconModel(slot)
    if (active == null || model == null) {
        fallback()
        return
    }
    ThemePackIconModelView(
        model = model,
        size = size,
        tint = tint,
        tintMode = active.effectiveIconTintMode,
        contentDescription = contentDescription,
        modifier = modifier,
        fallback = fallback,
    )
}

/**
 * 一键为当前子主题包在系统桌面固定专属快捷图标（使用包内 appIcon，缺省时回退 aiAvatar）。
 * 无需重启进程，支持任意本地导入主题包。
 */
suspend fun pinThemePackDesktopShortcut(
    context: Context,
    pack: ResolvedThemePack,
    isDark: Boolean,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val appCtx = context.applicationContext
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(appCtx)) {
            error("当前桌面启动器不支持固定快捷图标")
        }
        val iconModel = pack.appIconModelFor(isDark)
            ?: error("该主题包未包含桌面图标或头像素材")
        val rawBytes = readIconModelBytes(appCtx, iconModel)
            ?: error("无法读取主题包图标文件")

        val paletteSpec = pack.manifest.paletteFor(isDark)
        val backdropColor = (paletteSpec.canvasArgb ?: if (isDark) 0xFF141820L else 0xFFF7F4EEL).toInt()
        val iconBitmap: Bitmap = if (isSvgIconModel(iconModel)) {
            val cleanXml = sanitizeIconSvgForRender(rawBytes.toString(Charsets.UTF_8))
            val svg = SVG.getFromString(cleanXml)
            ensureSvgViewBox(svg, cleanXml)
            // 自适应图标外圈约 16.7% 会被启动器裁切，将矢量绘制在 72% 安全区并铺上主题底色
            val safeDim = 184f
            svg.setDocumentWidth(safeDim)
            svg.setDocumentHeight(safeDim)
            svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)
            Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                canvas.drawColor(backdropColor)
                canvas.save()
                canvas.translate((256f - safeDim) * 0.5f, (256f - safeDim) * 0.5f)
                svg.renderToCanvas(canvas, RectF(0f, 0f, safeDim, safeDim))
                canvas.restore()
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > 512) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: error("无法解码桌面图标图片")
            try {
                val side = minOf(decoded.width, decoded.height).coerceAtLeast(1)
                val crop = Bitmap.createBitmap(
                    decoded,
                    (decoded.width - side) / 2,
                    (decoded.height - side) / 2,
                    side,
                    side,
                )
                try {
                    Bitmap.createScaledBitmap(crop, 256, 256, true)
                } finally {
                    if (crop !== decoded) crop.recycle()
                }
            } finally {
                decoded.recycle()
            }
        }

        val launchIntent = Intent(appCtx, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val shortLabel = pack.manifest.name.substringBefore(" ·").substringBefore("·").trim().take(12).ifEmpty { "Apsis" }
        val shortcutId = "apsis-theme-${pack.id}-${System.currentTimeMillis() % 10000}"
        val shortcut = ShortcutInfoCompat.Builder(appCtx, shortcutId)
            .setShortLabel(shortLabel)
            .setLongLabel("Apsis · ${pack.manifest.name}")
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap))
            .setIntent(launchIntent)
            .build()

        val requested = withContext(Dispatchers.Main) {
            ShortcutManagerCompat.requestPinShortcut(appCtx, shortcut, null)
        }
        if (!requested) {
            error("系统未接受固定快捷图标请求")
        }
    }
}
