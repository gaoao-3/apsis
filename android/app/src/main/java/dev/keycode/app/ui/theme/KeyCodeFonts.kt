package dev.keycode.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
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
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: APSIS_MONO_HYBRID
    }
}

enum class CodeFontPreset(val key: String, val label: String) {
    FOLLOW_UI("", "跟随正文字体"),
    APSIS_MONO("apsis_mono", "Apsis Mono 像素"),
    APSIS_DOT("apsis_dot", "Apsis Dot 圆点"),
    SYSTEM_MONO("system_mono", "系统等宽 Mono"),
    CUSTOM("custom", "自定义代码字体"),
    ;

    companion object {
        fun fromKeyOrNull(key: String?): CodeFontPreset? {
            val normalized = key?.trim() ?: return null
            return entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) }
        }

        fun fromKey(key: String?): CodeFontPreset =
            fromKeyOrNull(key) ?: FOLLOW_UI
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
    val codePreset: CodeFontPreset = CodeFontPreset.FOLLOW_UI,
    val customUiFontPath: String = "",
    val customCodeFontPath: String = "",
    val fontWeightOffset: Int = 0,
    val fontSizeScale: Float = 1.0f,
    val lineHeightMultiplier: Float = 1.0f,
    val letterSpacingEm: Float = 0f,
)

/**
 * 合并用户全局字体配置与当前激活子主题包附带的字体排版属性：
 * - 当子主题包未开启字体同步或未附带某项属性时，自动沿用用户全局配置；
 * - 子主题包仅覆盖正文字体预设（例如和纸主题包的 `serif`）且未指定代码字体时，
 *   保留用户原有的 Apsis Mono / Apsis Dot / 自定义代码字体，避免误伤像素编程连字。
 */
fun resolveEffectiveFontConfig(
    base: KeyCodeFontConfig,
    activeThemePack: ActiveThemePackState?,
): KeyCodeFontConfig {
    if (activeThemePack == null || !activeThemePack.overrides.applyTypography) {
        return base
    }
    val pack = activeThemePack.pack
    val typo = pack.manifest.typography
    val packUiFont = pack.uiFontFile
    val packCodeFont = pack.codeFontFile
    val packUiPresetKey = typo.uiFontPreset.trim()
    val packCodePresetKey = typo.codeFontPreset.trim()

    val resolvedUiPreset = when {
        packUiFont != null -> UiFontPreset.CUSTOM
        packUiPresetKey.isNotBlank() && !packUiPresetKey.equals("custom", ignoreCase = true) ->
            UiFontPreset.fromKey(packUiPresetKey)
        else -> base.uiPreset
    }

    val resolvedCodePreset = when {
        packCodeFont != null -> CodeFontPreset.CUSTOM
        packCodePresetKey.isNotBlank() && !packCodePresetKey.equals("custom", ignoreCase = true) ->
            CodeFontPreset.fromKey(packCodePresetKey)
        base.customCodeFontPath.isNotBlank() -> CodeFontPreset.CUSTOM
        base.codePreset != CodeFontPreset.FOLLOW_UI -> base.codePreset
        // 主题包只替换了正文字体但未指定代码字体时，保留用户选中的 Apsis Mono / Apsis Dot 代码字体
        base.uiPreset.isApsisMono -> CodeFontPreset.APSIS_MONO
        base.uiPreset.isApsisDot -> CodeFontPreset.APSIS_DOT
        else -> CodeFontPreset.FOLLOW_UI
    }

    return KeyCodeFontConfig(
        uiPreset = resolvedUiPreset,
        codePreset = resolvedCodePreset,
        customUiFontPath = packUiFont?.absolutePath ?: base.customUiFontPath,
        customCodeFontPath = packCodeFont?.absolutePath ?: base.customCodeFontPath,
        fontWeightOffset = (typo.fontWeightOffset ?: base.fontWeightOffset).coerceIn(-100, 300),
        fontSizeScale = (typo.fontSizeScale ?: base.fontSizeScale).coerceIn(0.85f, 1.20f),
        lineHeightMultiplier = (typo.lineHeightMultiplier ?: base.lineHeightMultiplier).coerceIn(0.90f, 1.25f),
        letterSpacingEm = (typo.letterSpacingEm ?: base.letterSpacingEm).coerceIn(-0.02f, 0.08f),
    )
}

val LocalCodeFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }
val LocalFontWeightOffset = staticCompositionLocalOf { 0 }

/**
 * 字体与内置像素终端字体管理器（SIL OFL 1.1 衍生）：
 * - Apsis Mono：Departure Mono v1.500（Regular/SemiBold/Bold 多档原生字重 + 31 组等宽连字）+ Fusion 12px 中文 2:1 回退；
 * - Apsis Dot Mono：Doto 纯圆点（Light/Regular/SemiBold/Bold 4 档原生字重 + 31 组连字）+ Fusion 12px 中文回退；
 * - 通过官方 [AndroidFont] + [FontListFontFamily] 保持粗细/斜体层级，不再被单静态 LoadedFontFamily 吞掉 Bold/Italic；
 * - 修正 Android 系统 `FontFamily.Serif` 在 500/600 字重下中文回落到黑体导致中英宋黑混排的问题。
 */
object KeyCodeFontManager {
    private const val MAX_FONT_BYTES = 16L * 1024L * 1024L
    private val cache = ConcurrentHashMap<String, FontFamily>()
    private val builtinCache = ConcurrentHashMap<String, FontFamily>()

    private val consistentSerifFamily: FontFamily by lazy {
        val normal = Typeface.SERIF
        val bold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val italic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        val boldItalic = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        FontFamily(
            NativeTypefaceFont(normal, FontWeight.Thin, FontStyle.Normal),
            NativeTypefaceFont(normal, FontWeight.ExtraLight, FontStyle.Normal),
            NativeTypefaceFont(normal, FontWeight.Light, FontStyle.Normal),
            NativeTypefaceFont(normal, FontWeight.Normal, FontStyle.Normal),
            NativeTypefaceFont(normal, FontWeight.Medium, FontStyle.Normal),
            NativeTypefaceFont(bold, FontWeight.SemiBold, FontStyle.Normal),
            NativeTypefaceFont(bold, FontWeight.Bold, FontStyle.Normal),
            NativeTypefaceFont(bold, FontWeight.ExtraBold, FontStyle.Normal),
            NativeTypefaceFont(bold, FontWeight.Black, FontStyle.Normal),
            NativeTypefaceFont(italic, FontWeight.Light, FontStyle.Italic),
            NativeTypefaceFont(italic, FontWeight.Normal, FontStyle.Italic),
            NativeTypefaceFont(italic, FontWeight.Medium, FontStyle.Italic),
            NativeTypefaceFont(boldItalic, FontWeight.SemiBold, FontStyle.Italic),
            NativeTypefaceFont(boldItalic, FontWeight.Bold, FontStyle.Italic),
            NativeTypefaceFont(boldItalic, FontWeight.ExtraBold, FontStyle.Italic),
        )
    }

    fun resolveUiFontFamily(config: KeyCodeFontConfig, context: Context? = null): FontFamily = when (config.uiPreset) {
        UiFontPreset.APSIS_MONO_HYBRID,
        UiFontPreset.APSIS_DOT_HYBRID,
        UiFontPreset.SYSTEM,
        -> FontFamily.Default
        UiFontPreset.APSIS_MONO_FULL -> context?.let { apsisMonoFontFamily(it) } ?: FontFamily.Monospace
        UiFontPreset.APSIS_DOT_FULL -> context?.let { apsisDotMonoFontFamily(it) } ?: FontFamily.Monospace
        UiFontPreset.SANS -> FontFamily.SansSerif
        UiFontPreset.SERIF -> consistentSerifFamily
        UiFontPreset.MONO -> FontFamily.Monospace
        UiFontPreset.CUSTOM -> loadFontFamily(config.customUiFontPath) ?: FontFamily.Default
    }

    fun resolveCodeFontFamily(config: KeyCodeFontConfig, context: Context? = null): FontFamily {
        when (config.codePreset) {
            CodeFontPreset.CUSTOM -> {
                loadFontFamily(config.customCodeFontPath)?.let { return it }
            }
            CodeFontPreset.APSIS_MONO -> {
                if (context != null) return apsisMonoFontFamily(context)
            }
            CodeFontPreset.APSIS_DOT -> {
                if (context != null) return apsisDotMonoFontFamily(context)
            }
            CodeFontPreset.SYSTEM_MONO -> {
                return FontFamily.Monospace
            }
            CodeFontPreset.FOLLOW_UI -> {
                loadFontFamily(config.customCodeFontPath)?.let { return it }
            }
        }
        return when {
            config.uiPreset.isApsisMono && context != null -> apsisMonoFontFamily(context)
            config.uiPreset.isApsisDot && context != null -> apsisDotMonoFontFamily(context)
            else -> FontFamily.Monospace
        }
    }

    fun apsisMonoFontFamily(context: Context, weightOffset: Int = 0): FontFamily {
        val bucket = normalizeWeightBucket(weightOffset)
        return builtinCache.getOrPut("apsis_mono_mw_$bucket") {
            val appCtx = context.applicationContext
            val reg = buildBundledNativeTypeface(appCtx, R.font.apsis_mono_regular, R.font.fusion_pixel_12_mono)
            val semi = buildBundledNativeTypeface(appCtx, R.font.apsis_mono_semibold, R.font.fusion_pixel_12_mono)
            val bold = buildBundledNativeTypeface(appCtx, R.font.apsis_mono_bold, R.font.fusion_pixel_12_mono)
            val heavy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(bold, 800, false)
            } else {
                Typeface.create(bold, Typeface.BOLD)
            }
            buildMultiWeightPixelFamily(
                light = reg,
                regular = reg,
                semiBold = semi,
                bold = bold,
                heavy = heavy,
                baseOffset = bucket,
            )
        }
    }

    fun apsisDotMonoFontFamily(context: Context, weightOffset: Int = 0): FontFamily {
        val bucket = normalizeWeightBucket(weightOffset)
        return builtinCache.getOrPut("apsis_dot_mono_mw_$bucket") {
            val appCtx = context.applicationContext
            val light = buildBundledNativeTypeface(appCtx, R.font.apsis_dot_mono_light, R.font.fusion_pixel_12_mono)
            val reg = buildBundledNativeTypeface(appCtx, R.font.apsis_dot_mono_regular, R.font.fusion_pixel_12_mono)
            val semi = buildBundledNativeTypeface(appCtx, R.font.apsis_dot_mono_semibold, R.font.fusion_pixel_12_mono)
            val bold = buildBundledNativeTypeface(appCtx, R.font.apsis_dot_mono_bold, R.font.fusion_pixel_12_mono)
            val heavy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(bold, 750, false)
            } else {
                Typeface.create(bold, Typeface.BOLD)
            }
            buildMultiWeightPixelFamily(
                light = light,
                regular = reg,
                semiBold = semi,
                bold = bold,
                heavy = heavy,
                baseOffset = bucket,
            )
        }
    }

    private fun buildMultiWeightPixelFamily(
        light: Typeface,
        regular: Typeface,
        semiBold: Typeface,
        bold: Typeface,
        heavy: Typeface,
        baseOffset: Int,
    ): FontFamily {
        fun pickFor(w: FontWeight): Typeface {
            val effective = (w.weight + baseOffset).coerceIn(100, 900)
            return when {
                effective >= 800 -> heavy
                effective >= 650 -> bold
                effective >= 500 -> semiBold
                effective <= 350 -> light
                else -> regular
            }
        }
        return FontFamily(
            NativeTypefaceFont(pickFor(FontWeight.Light), FontWeight.Light, FontStyle.Normal),
            NativeTypefaceFont(pickFor(FontWeight.Normal), FontWeight.Normal, FontStyle.Normal),
            NativeTypefaceFont(pickFor(FontWeight.Medium), FontWeight.Medium, FontStyle.Normal),
            NativeTypefaceFont(pickFor(FontWeight.SemiBold), FontWeight.SemiBold, FontStyle.Normal),
            NativeTypefaceFont(pickFor(FontWeight.Bold), FontWeight.Bold, FontStyle.Normal),
            NativeTypefaceFont(pickFor(FontWeight.ExtraBold), FontWeight.ExtraBold, FontStyle.Normal),
        )
    }

    private fun normalizeWeightBucket(weightOffset: Int): Int = when {
        weightOffset >= 300 -> 300
        weightOffset >= 200 -> 200
        weightOffset >= 100 -> 100
        weightOffset <= -100 -> -100
        else -> 0
    }

    private fun buildBundledNativeTypeface(
        context: Context,
        primaryRes: Int,
        cjkFallbackRes: Int,
    ): Typeface = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val res = context.resources
            val latinFamily = PlatformFontFamily.Builder(
                PlatformFont.Builder(res, primaryRes)
                    .setWeight(PlatformFontStyle.FONT_WEIGHT_NORMAL)
                    .setSlant(PlatformFontStyle.FONT_SLANT_UPRIGHT)
                    .build(),
            ).build()
            val cjkFamily = PlatformFontFamily.Builder(
                PlatformFont.Builder(res, cjkFallbackRes)
                    .setWeight(PlatformFontStyle.FONT_WEIGHT_NORMAL)
                    .setSlant(PlatformFontStyle.FONT_SLANT_UPRIGHT)
                    .build(),
            ).build()
            Typeface.CustomFallbackBuilder(latinFamily)
                .addCustomFallback(cjkFamily)
                .setSystemFallback("monospace")
                .build()
        } else {
            ResourcesCompat.getFont(context, primaryRes) ?: Typeface.MONOSPACE
        }
    }.getOrElse { Typeface.MONOSPACE }

    fun loadFontFamily(path: String?, weightOffset: Int = 0): FontFamily? {
        if (path.isNullOrBlank()) return null
        val bucket = normalizeWeightBucket(weightOffset)
        val key = "$path|$bucket"
        cache[key]?.let { return it }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val loaded = runCatching {
            // 使用 Font(file) / 多字重 AndroidFont 保留 Compose Bold/SemiBold/Italic 粗细与斜体合成
            if (bucket == 0 && !file.name.endsWith(".ttc", ignoreCase = true)) {
                FontFamily(Font(file = file, weight = FontWeight.Normal, style = FontStyle.Normal))
            } else {
                val base = Typeface.createFromFile(file)
                fun synth(w: FontWeight, italic: Boolean): Typeface {
                    val target = (w.weight + bucket).coerceIn(100, 900)
                    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Typeface.create(base, target, italic)
                    } else {
                        val style = when {
                            target >= 600 && italic -> Typeface.BOLD_ITALIC
                            target >= 600 -> Typeface.BOLD
                            italic -> Typeface.ITALIC
                            else -> Typeface.NORMAL
                        }
                        if (style == Typeface.NORMAL) base else Typeface.create(base, style)
                    }
                }
                FontFamily(
                    NativeTypefaceFont(synth(FontWeight.Light, false), FontWeight.Light, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.Normal, false), FontWeight.Normal, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.Medium, false), FontWeight.Medium, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.SemiBold, false), FontWeight.SemiBold, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.Bold, false), FontWeight.Bold, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.ExtraBold, false), FontWeight.ExtraBold, FontStyle.Normal),
                    NativeTypefaceFont(synth(FontWeight.Normal, true), FontWeight.Normal, FontStyle.Italic),
                    NativeTypefaceFont(synth(FontWeight.Bold, true), FontWeight.Bold, FontStyle.Italic),
                )
            }
        }.getOrNull() ?: return null
        cache[key] = loaded
        return loaded
    }

    fun invalidatePath(path: String?) {
        if (path.isNullOrBlank()) return
        val prefix = "$path|"
        cache.keys.filter { it == path || it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    /** 清理应用私有 `fonts/` 目录下已不再使用的自定义字体文件并失效缓存。 */
    fun deleteManagedFontFile(context: Context, path: String?) {
        if (path.isNullOrBlank()) return
        invalidatePath(path)
        runCatching {
            val fontsDir = File(context.filesDir, "fonts").canonicalFile
            val target = File(path).canonicalFile
            if (target.path.startsWith(fontsDir.path + File.separator) && target.isFile) {
                target.delete()
            }
        }
    }

    fun displayFontName(path: String?): String {
        if (path.isNullOrBlank()) return "未导入"
        return File(path).name
    }

    /** 基于文件头魔数识别字体格式，拦截伪装扩展名的损坏文件。 */
    fun detectFontExtension(bytes: ByteArray): String? {
        if (bytes.size < 4) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        return when {
            b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code -> "otf"
            b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code -> "ttc"
            (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) ||
                (b0 == 't'.code && b1 == 'r'.code && b2 == 'u'.code && b3 == 'e'.code) ||
                (b0 == 't'.code && b1 == 'y'.code && b2 == 'p'.code && b3 == '1'.code) -> "ttf"
            else -> null
        }
    }

    fun importFont(context: Context, uri: Uri, slot: String): Result<String> = runCatching {
        val rawName = resolveDisplayName(context, uri) ?: "$slot.ttf"
        val ext = rawName.substringAfterLast('.', "").lowercase()
        require(ext in setOf("ttf", "otf", "ttc")) { "仅支持 .ttf / .otf / .ttc 字体文件" }

        val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
        val safeBase = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48)
        val target = File(fontsDir, "${slot}_$safeBase")
        val temp = File(fontsDir, "${slot}_${System.currentTimeMillis()}.tmp")

        var totalBytes = 0L
        val header = ByteArray(4)
        var headerFilled = 0
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(temp).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (headerFilled < 4) {
                        val copy = minOf(4 - headerFilled, n)
                        System.arraycopy(buf, 0, header, headerFilled, copy)
                        headerFilled += copy
                    }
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

        if (headerFilled < 4 || detectFontExtension(header) == null) {
            temp.delete()
            throw IllegalArgumentException("文件头校验失败，请确认选择的是有效的 .ttf / .otf / .ttc 字体")
        }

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

private object NativeTypefaceLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? =
        (font as? NativeTypefaceFont)?.nativeTypeface

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? =
        (font as? NativeTypefaceFont)?.nativeTypeface
}

/**
 * 基于官方 [AndroidFont] 包装预构建的原生 [Typeface]（支持 CustomFallbackBuilder / 系统衬线规整 / 多字重映射）。
 */
private class NativeTypefaceFont(
    val nativeTypeface: Typeface,
    override val weight: FontWeight,
    override val style: FontStyle,
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = NativeTypefaceLoader,
    variationSettings = FontVariation.Settings(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NativeTypefaceFont) return false
        return nativeTypeface == other.nativeTypeface && weight == other.weight && style == other.style
    }

    override fun hashCode(): Int {
        var result = nativeTypeface.hashCode()
        result = 31 * result + weight.hashCode()
        result = 31 * result + style.hashCode()
        return result
    }
}
