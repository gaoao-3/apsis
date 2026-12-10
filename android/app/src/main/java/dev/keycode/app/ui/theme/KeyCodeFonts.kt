package dev.keycode.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import dev.keycode.app.R
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

enum class UiFontPreset(val key: String, val label: String) {
    APSIS_MONO_HYBRID("apsis_mono_hybrid", "Apsis Mono · 混排"),
    APSIS_DOT_HYBRID("apsis_dot_hybrid", "Apsis Dot · 圆点混排"),
    APSIS_MONO_FULL("apsis_mono_full", "Apsis Mono · 全像素"),
    APSIS_DOT_FULL("apsis_dot_full", "Apsis Dot · 全圆点"),
    SYSTEM("system", "系统默认"),
    SANS("sans", "无衬线 Sans"),
    SERIF("serif", "衬线 Serif"),
    MONO("mono", "系统等宽 Mono"),
    CUSTOM("custom", "自定义字体"),
    ;

    val isApsisMono: Boolean
        get() = this == APSIS_MONO_HYBRID || this == APSIS_MONO_FULL

    val isApsisDot: Boolean
        get() = this == APSIS_DOT_HYBRID || this == APSIS_DOT_FULL

    val isFullPixelUi: Boolean
        get() = this == APSIS_MONO_FULL || this == APSIS_DOT_FULL

    companion object {
        fun fromKey(key: String?): UiFontPreset =
            entries.firstOrNull { it.key == key } ?: APSIS_MONO_HYBRID
    }
}

enum class FontWeightStep(val offset: Int, val label: String) {
    LIGHT(-100, "纤细"),
    REGULAR(0, "标准"),
    MEDIUM(100, "微粗"),
    BOLD(200, "加粗"),
    HEAVY(300, "特粗"),
    ;

    companion object {
        fun fromOffset(offset: Int): FontWeightStep =
            entries.minByOrNull { kotlin.math.abs(it.offset - offset) } ?: REGULAR
    }
}

enum class FontSizeStep(val scale: Float, val label: String) {
    COMPACT(0.88f, "紧凑"),
    SMALL(0.94f, "偏小"),
    NORMAL(1.00f, "标准"),
    LARGE(1.08f, "偏大"),
    XLARGE(1.16f, "特大"),
    ;

    val percentText: String
        get() = "${kotlin.math.round(scale * 100f).toInt()}%"

    companion object {
        fun fromScale(scale: Float): FontSizeStep =
            entries.minByOrNull { kotlin.math.abs(it.scale - scale) } ?: NORMAL
    }
}

fun shiftFontWeight(base: FontWeight, offset: Int): FontWeight =
    if (offset == 0) base else FontWeight((base.weight + offset).coerceIn(100, 900))

@Immutable
data class KeyCodeFontConfig(
    val uiPreset: UiFontPreset = UiFontPreset.APSIS_MONO_HYBRID,
    val customUiFontPath: String = "",
    val customCodeFontPath: String = "",
    val fontWeightOffset: Int = 0,
    val fontSizeScale: Float = 1.0f,
)

val LocalCodeFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }
val LocalFontWeightOffset = staticCompositionLocalOf { 0 }

/**
 * 字体与内置像素终端字体管理器（SIL OFL 1.1 衍生）：
 * - Apsis Mono：基于 Departure Mono v1.500 注入 31 组严格等宽拆格编程连字（Regular/SemiBold/Bold 3 字重）+ Fusion Pixel 12px 中文 2:1 回退；
 * - Apsis Dot Mono：基于 Doto (ROND=100) 纯圆点实例化 Light/Regular/SemiBold/Bold 4 字重 + 31 组圆点连字/40 枚终端框线 + Fusion 12px 中文回退；
 * - 支持全局字重调节（-100..+300）与自定义 `.ttf` / `.otf` 导入缓存。
 */
object KeyCodeFontManager {
    private const val MAX_FONT_BYTES = 16L * 1024L * 1024L
    private val cache = ConcurrentHashMap<String, FontFamily>()
    private val builtinCache = ConcurrentHashMap<String, FontFamily>()

    fun resolveUiFontFamily(config: KeyCodeFontConfig, context: Context? = null): FontFamily = when (config.uiPreset) {
        UiFontPreset.APSIS_MONO_HYBRID,
        UiFontPreset.APSIS_DOT_HYBRID,
        UiFontPreset.SYSTEM,
        -> FontFamily.Default
        UiFontPreset.APSIS_MONO_FULL -> context?.let { apsisMonoFontFamily(it, config.fontWeightOffset) } ?: FontFamily.Monospace
        UiFontPreset.APSIS_DOT_FULL -> context?.let { apsisDotMonoFontFamily(it, config.fontWeightOffset) } ?: FontFamily.Monospace
        UiFontPreset.SANS -> FontFamily.SansSerif
        UiFontPreset.SERIF -> FontFamily.Serif
        UiFontPreset.MONO -> FontFamily.Monospace
        UiFontPreset.CUSTOM -> loadFontFamily(config.customUiFontPath, config.fontWeightOffset) ?: FontFamily.Default
    }

    fun resolveCodeFontFamily(config: KeyCodeFontConfig, context: Context? = null): FontFamily {
        loadFontFamily(config.customCodeFontPath, config.fontWeightOffset)?.let { return it }
        return when {
            config.uiPreset.isApsisMono && context != null -> apsisMonoFontFamily(context, config.fontWeightOffset)
            config.uiPreset.isApsisDot && context != null -> apsisDotMonoFontFamily(context, config.fontWeightOffset)
            config.fontWeightOffset != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                val target = (400 + config.fontWeightOffset).coerceIn(200, 900)
                builtinCache.getOrPut("sys_mono_$target") {
                    FontFamily(Typeface.create(Typeface.MONOSPACE, target, false))
                }
            }
            else -> FontFamily.Monospace
        }
    }

    fun apsisMonoFontFamily(context: Context, weightOffset: Int = 0): FontFamily {
        val bucket = when {
            weightOffset >= 300 -> 300
            weightOffset >= 200 -> 200
            weightOffset >= 100 -> 100
            weightOffset <= -100 -> -100
            else -> 0
        }
        return builtinCache.getOrPut("apsis_mono_$bucket") {
            val primaryRes = when {
                bucket >= 200 -> R.font.apsis_mono_bold
                bucket >= 100 -> R.font.apsis_mono_semibold
                else -> R.font.apsis_mono_regular
            }
            // +300 特粗时再叠加一次系统粗体合成以拉满 CJK 与像素笔画厚度
            val synthWeight = when {
                bucket >= 300 -> 800
                bucket >= 200 -> 600
                else -> null
            }
            buildBundledFallbackFamily(
                context = context.applicationContext,
                primaryRes = primaryRes,
                cjkFallbackRes = R.font.fusion_pixel_12_mono,
                synthWeight = synthWeight,
            )
        }
    }

    fun apsisDotMonoFontFamily(context: Context, weightOffset: Int = 0): FontFamily {
        val bucket = when {
            weightOffset >= 300 -> 300
            weightOffset >= 200 -> 200
            weightOffset >= 100 -> 100
            weightOffset <= -100 -> -100
            else -> 0
        }
        return builtinCache.getOrPut("apsis_dot_mono_$bucket") {
            val primaryRes = when {
                bucket <= -100 -> R.font.apsis_dot_mono_light
                bucket >= 200 -> R.font.apsis_dot_mono_bold
                bucket >= 100 -> R.font.apsis_dot_mono_semibold
                else -> R.font.apsis_dot_mono_regular
            }
            val synthWeight = if (bucket >= 300) 700 else null
            buildBundledFallbackFamily(
                context = context.applicationContext,
                primaryRes = primaryRes,
                cjkFallbackRes = R.font.fusion_pixel_12_mono,
                synthWeight = synthWeight,
            )
        }
    }

    private fun buildBundledFallbackFamily(
        context: Context,
        primaryRes: Int,
        cjkFallbackRes: Int,
        synthWeight: Int? = null,
    ): FontFamily = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val res = context.resources
            val latinFamily = PlatformFontFamily.Builder(
                PlatformFont.Builder(res, primaryRes)
                    .setWeight(FontStyle.FONT_WEIGHT_NORMAL)
                    .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                    .build(),
            ).build()
            val cjkFamily = PlatformFontFamily.Builder(
                PlatformFont.Builder(res, cjkFallbackRes)
                    .setWeight(FontStyle.FONT_WEIGHT_NORMAL)
                    .setSlant(FontStyle.FONT_SLANT_UPRIGHT)
                    .build(),
            ).build()
            val baseTf = Typeface.CustomFallbackBuilder(latinFamily)
                .addCustomFallback(cjkFamily)
                .setSystemFallback("monospace")
                .build()
            val finalTf = if (synthWeight != null) {
                Typeface.create(baseTf, synthWeight, false)
            } else {
                baseTf
            }
            FontFamily(finalTf)
        } else {
            val tf = ResourcesCompat.getFont(context, primaryRes)
            if (tf != null) {
                val finalTf = if (synthWeight != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Typeface.create(tf, synthWeight, false)
                } else {
                    tf
                }
                FontFamily(finalTf)
            } else {
                FontFamily.Monospace
            }
        }
    }.getOrElse { FontFamily.Monospace }

    fun loadFontFamily(path: String?, weightOffset: Int = 0): FontFamily? {
        if (path.isNullOrBlank()) return null
        val key = "$path|$weightOffset"
        cache[key]?.let { return it }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val loaded = runCatching {
            val base = Typeface.createFromFile(file)
            val tf = if (weightOffset != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(base, (400 + weightOffset).coerceIn(200, 900), false)
            } else {
                base
            }
            FontFamily(tf)
        }.getOrNull() ?: return null
        cache[key] = loaded
        return loaded
    }

    fun invalidatePath(path: String?) {
        if (path.isNullOrBlank()) return
        val prefix = "$path|"
        cache.keys.filter { it == path || it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun displayFontName(path: String?): String {
        if (path.isNullOrBlank()) return "未导入"
        return File(path).name
    }

    fun importFont(context: Context, uri: Uri, slot: String): Result<String> = runCatching {
        val rawName = resolveDisplayName(context, uri) ?: "${slot}.ttf"
        val ext = rawName.substringAfterLast('.', "").lowercase()
        require(ext in setOf("ttf", "otf", "ttc")) { "仅支持 .ttf / .otf / .ttc 字体文件" }

        val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
        val safeBase = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48)
        val target = File(fontsDir, "${slot}_$safeBase")
        val temp = File(fontsDir, "${slot}_${System.currentTimeMillis()}.tmp")

        var totalBytes = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(temp).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    totalBytes += n
                    if (totalBytes > MAX_FONT_BYTES) {
                        temp.delete()
                        throw IllegalArgumentException("字体文件超过 16 MB 限制")
                    }
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("无法读取所选字体文件")

        // 验证字体文件合法性
        runCatching { Typeface.createFromFile(temp) }.onFailure {
            temp.delete()
            throw IllegalArgumentException("无法解析该字体文件，请确认文件完整")
        }

        // 清理该槽位旧字体
        fontsDir.listFiles()?.forEach { old ->
            if (old.name.startsWith("${slot}_") && old != temp && old != target) {
                invalidatePath(old.absolutePath)
                old.delete()
            }
        }
        if (target.exists()) {
            invalidatePath(target.absolutePath)
            target.delete()
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        target.absolutePath
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}
