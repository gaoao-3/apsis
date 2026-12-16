package dev.keycode.app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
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
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private val SVG_COLOR_ATTR_REGEX = Regex("""\b(?:fill|stroke)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val SVG_CURRENT_COLOR_REGEX = Regex("""\bcurrentColor\b""", RegexOption.IGNORE_CASE)
private val SVG_MONOCHROME_INK_TOKENS = setOf(
    "#000", "#000000", "#111", "#111111", "#222", "#222222", "#333", "#333333",
    "#fff", "#ffffff", "#eee", "#eeeeee", "black", "white", "currentcolor",
)

/**
 * 纯 Kotlin 判断 SVG 图标是否为单色图标（供 AUTO 模式决定是否随界面字色/强调色自动染色）。
 * - 含 `currentColor`：必然为单色适配图标
 * - 含 2 种以上不同彩色 fill/stroke：判定为多色图标，保留原彩
 */
internal fun isMonochromeIconSvg(svgXml: String): Boolean {
    if (SVG_CURRENT_COLOR_REGEX.containsMatchIn(svgXml)) return true
    val distinctColors = linkedSetOf<String>()
    for (m in SVG_COLOR_ATTR_REGEX.findAll(svgXml)) {
        val raw = m.groupValues[1].trim().lowercase(Locale.US)
        if (raw.isEmpty() || raw == "none" || raw == "transparent") continue
        if (raw.startsWith("url(")) return false
        distinctColors.add(raw)
        if (distinctColors.size > 1) return false
    }
    if (distinctColors.isEmpty()) return true
    return distinctColors.first() in SVG_MONOCHROME_INK_TOKENS
}

/**
 * 将 SVG 图标中的 `currentColor` 或单色墨水替换为目标 `#RRGGBB` 颜色。
 */
internal fun applyTintToIconSvg(svgXml: String, tintHex: String, forceAllFills: Boolean): String {
    var out = SVG_CURRENT_COLOR_REGEX.replace(svgXml, tintHex)
    if (forceAllFills || isMonochromeIconSvg(svgXml)) {
        out = SVG_COLOR_ATTR_REGEX.replace(out) { m ->
            val raw = m.groupValues[1].trim().lowercase(Locale.US)
            if (raw.isEmpty() || raw == "none" || raw == "transparent" || raw.startsWith("url(")) {
                m.value
            } else {
                m.value.replace(m.groupValues[1], tintHex)
            }
        }
        // 处理未显式声明 fill/stroke 的纯 <path> 图形（默认黑色填充）
        if (!out.contains("fill=", ignoreCase = true) && !out.contains("stroke=", ignoreCase = true)) {
            out = out.replaceFirst(
                Regex("<svg\\b", RegexOption.IGNORE_CASE),
                "<svg fill=\"$tintHex\"",
            )
        }
    }
    return out
}

internal fun colorToRgbHex(color: Color): String {
    val rgb = color.toArgb() and 0x00FFFFFF
    return String.format(Locale.US, "#%06X", rgb)
}

/**
 * 进程级 SVG 图标光栅化内存缓存（最多 96 项，单张 48–96px 仅 ~16KB），保证 120Hz 滚动零重绘开销。
 */
internal object ThemePackSvgIconCache {
    private val cache = LruCache<String, ImageBitmap>(96)

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    fun put(key: String, bitmap: ImageBitmap) {
        synchronized(cache) { cache.put(key, bitmap) }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
    }
}

private const val MAX_ICON_READ_BYTES = 4 * 1024 * 1024

internal fun isSvgIconModel(model: Any?): Boolean = when (model) {
    is File -> model.name.endsWith(".svg", ignoreCase = true)
    is String -> model.endsWith(".svg", ignoreCase = true)
    else -> false
}

private fun readIconModelBytes(context: Context, model: Any): ByteArray? = runCatching {
    when (model) {
        is File -> if (model.isFile && model.length() in 1L..MAX_ICON_READ_BYTES.toLong()) model.readBytes() else null
        is String -> {
            val prefix = "file:///android_asset/"
            if (model.startsWith(prefix)) {
                context.assets.open(model.removePrefix(prefix)).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_ICON_READ_BYTES) return@runCatching null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            } else {
                val f = File(model)
                if (f.isFile && f.length() in 1L..MAX_ICON_READ_BYTES.toLong()) f.readBytes() else null
            }
        }
        else -> null
    }
}.getOrNull()

private fun ensureSvgViewBox(svg: SVG) {
    if (svg.documentViewBox == null) {
        val w = svg.documentWidth.takeIf { it > 0f } ?: 24f
        val h = svg.documentHeight.takeIf { it > 0f } ?: 24f
        svg.setDocumentViewBox(0f, 0f, w, h)
    }
}

private fun renderSvgIconBitmap(
    context: Context,
    model: Any,
    sizePx: Int,
    tint: Color,
    tintMode: ThemePackIconTintMode,
): ImageBitmap? = runCatching {
    val bytes = readIconModelBytes(context, model) ?: return null
    val rawXml = bytes.toString(Charsets.UTF_8)
    val shouldTint = tint != Color.Unspecified && when (tintMode) {
        ThemePackIconTintMode.TINT -> true
        ThemePackIconTintMode.ORIGINAL -> false
        ThemePackIconTintMode.AUTO -> isMonochromeIconSvg(rawXml)
    }
    val finalXml = if (shouldTint) {
        applyTintToIconSvg(
            svgXml = rawXml,
            tintHex = colorToRgbHex(tint),
            forceAllFills = tintMode == ThemePackIconTintMode.TINT,
        )
    } else {
        rawXml
    }
    val svg = SVG.getFromString(finalXml)
    ensureSvgViewBox(svg)
    val dim = sizePx.coerceIn(24, 256)
    svg.setDocumentWidth(dim.toFloat())
    svg.setDocumentHeight(dim.toFloat())
    svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)
    val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    svg.renderToCanvas(canvas)
    bmp.asImageBitmap()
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
        val tintKey = if (tintMode == ThemePackIconTintMode.ORIGINAL || tint == Color.Unspecified) {
            "orig"
        } else {
            "${tintMode.key}:${colorToRgbHex(tint)}"
        }
        val cacheKey = "$modelKey|$sizePx|$tintKey"
        var bitmap by remember(cacheKey) { mutableStateOf(ThemePackSvgIconCache.get(cacheKey)) }
        var failed by remember(cacheKey) { mutableStateOf(false) }
        LaunchedEffect(cacheKey) {
            if (bitmap == null) {
                val rendered = withContext(Dispatchers.IO) {
                    renderSvgIconBitmap(context.applicationContext, model, sizePx, tint, tintMode)
                }
                if (rendered != null) {
                    ThemePackSvgIconCache.put(cacheKey, rendered)
                    bitmap = rendered
                } else {
                    failed = true
                }
            }
        }
        val ready = bitmap
        if (ready != null) {
            Image(
                bitmap = ready,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                alpha = if (tint != Color.Unspecified) tint.alpha else 1f,
                modifier = modifier.size(size),
            )
        } else if (failed && fallback != null) {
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
            val svg = SVG.getFromString(rawBytes.toString(Charsets.UTF_8))
            ensureSvgViewBox(svg)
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
                svg.renderToCanvas(canvas)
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
