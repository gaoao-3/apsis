package dev.keycode.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

enum class UiFontPreset(val key: String, val label: String) {
    SYSTEM("system", "系统默认"),
    SANS("sans", "无衬线 Sans"),
    SERIF("serif", "衬线 Serif"),
    MONO("mono", "等宽 Mono"),
    CUSTOM("custom", "自定义字体"),
    ;

    companion object {
        fun fromKey(key: String?): UiFontPreset =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

@Immutable
data class KeyCodeFontConfig(
    val uiPreset: UiFontPreset = UiFontPreset.SYSTEM,
    val customUiFontPath: String = "",
    val customCodeFontPath: String = "",
)

val LocalCodeFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Monospace }

/**
 * 自定义字体管理器（参考 KettuFonts）：
 * - 支持从系统文件选择器导入 `.ttf` / `.otf` 字体文件到应用私有目录；
 * - 校验字体文件合法性（大小 ≤ 16MB 且 Android `Typeface.createFromFile` 可解析）；
 * - 进程内缓存解析结果，避免重组时反复磁盘 I/O。
 */
object KeyCodeFontManager {
    private const val MAX_FONT_BYTES = 16L * 1024L * 1024L
    private val cache = ConcurrentHashMap<String, FontFamily>()

    fun resolveUiFontFamily(config: KeyCodeFontConfig): FontFamily = when (config.uiPreset) {
        UiFontPreset.SYSTEM -> FontFamily.Default
        UiFontPreset.SANS -> FontFamily.SansSerif
        UiFontPreset.SERIF -> FontFamily.Serif
        UiFontPreset.MONO -> FontFamily.Monospace
        UiFontPreset.CUSTOM -> loadFontFamily(config.customUiFontPath) ?: FontFamily.Default
    }

    fun resolveCodeFontFamily(config: KeyCodeFontConfig): FontFamily =
        loadFontFamily(config.customCodeFontPath) ?: FontFamily.Monospace

    fun loadFontFamily(path: String?): FontFamily? {
        if (path.isNullOrBlank()) return null
        cache[path]?.let { return it }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        val loaded = runCatching {
            val tf = Typeface.createFromFile(file)
            FontFamily(tf)
        }.getOrNull() ?: return null
        cache[path] = loaded
        return loaded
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
                cache.remove(old.absolutePath)
                old.delete()
            }
        }
        if (target.exists()) {
            cache.remove(target.absolutePath)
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
