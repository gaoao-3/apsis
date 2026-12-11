package dev.keycode.app.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class SavedDeviceFile(
    val fileName: String,
    val displayLocation: String,
    val sizeBytes: Int,
    val mimeType: String,
    val shareFile: File?,
)

private val COMPOUND_DOWNLOAD_EXTENSIONS = listOf(
    ".apsis-theme.zip",
    ".apsis-theme.png",
    ".cmo.png",
    ".tar.gz",
    ".tar.bz2",
    ".tar.xz",
)

fun inferDownloadExtensionForMime(mimeType: String): String {
    val clean = mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
    return when (clean) {
        "application/zip", "application/x-zip-compressed" -> "zip"
        "application/vnd.android.package-archive" -> "apk"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/jpeg" -> "jpg"
        "image/gif" -> "gif"
        "image/svg+xml" -> "svg"
        "text/csv" -> "csv"
        "application/json" -> "json"
        "text/html" -> "html"
        "text/markdown" -> "md"
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        else -> if (clean.startsWith("text/")) "txt" else "bin"
    }
}

fun resolveDownloadMimeType(filename: String, fallbackMime: String): String {
    val lower = filename.trim().lowercase(Locale.ROOT)
    return when {
        lower.endsWith(".apsis-theme.zip") || lower.endsWith(".zip") -> "application/zip"
        lower.endsWith(".apsis-theme.png") || lower.endsWith(".cmo.png") || lower.endsWith(".png") -> "image/png"
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
        lower.endsWith(".webp") -> "image/webp"
        lower.endsWith(".gif") -> "image/gif"
        lower.endsWith(".svg") -> "image/svg+xml"
        lower.endsWith(".pdf") -> "application/pdf"
        lower.endsWith(".apk") -> "application/vnd.android.package-archive"
        lower.endsWith(".json") -> "application/json"
        lower.endsWith(".csv") -> "text/csv"
        lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
        lower.endsWith(".md") || lower.endsWith(".markdown") -> "text/markdown"
        lower.endsWith(".txt") ||
            lower.endsWith(".log") ||
            lower.endsWith(".kt") ||
            lower.endsWith(".java") ||
            lower.endsWith(".ts") ||
            lower.endsWith(".tsx") ||
            lower.endsWith(".js") ||
            lower.endsWith(".py") ||
            lower.endsWith(".sh") ||
            lower.endsWith(".yml") ||
            lower.endsWith(".yaml") ||
            lower.endsWith(".xml") -> "text/plain"
        else -> fallbackMime.trim().substringBefore(';').ifEmpty { "application/octet-stream" }
    }
}

fun sanitizeDownloadFileName(rawFilename: String, mimeType: String): String {
    val leaf = rawFilename
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("""[^\w.\u4e00-\u9fa5-]+"""), "_")
        .trim('.', '_')
        .ifEmpty { "apsis_download" }

    val withExt = if (leaf.contains('.')) {
        leaf
    } else {
        "$leaf.${inferDownloadExtensionForMime(mimeType)}"
    }

    val maxLen = 80
    if (withExt.length <= maxLen) return withExt

    val lower = withExt.lowercase(Locale.ROOT)
    val compoundExt = COMPOUND_DOWNLOAD_EXTENSIONS.firstOrNull { lower.endsWith(it) }
    val ext = compoundExt ?: run {
        val dot = withExt.lastIndexOf('.')
        if (dot > 0) withExt.substring(dot) else ""
    }
    if (ext.isNotEmpty() && ext.length < maxLen - 1) {
        val stemLimit = maxLen - ext.length
        val stem = withExt.substring(0, withExt.length - ext.length)
            .take(stemLimit)
            .trimEnd('.', '_')
            .ifEmpty { "apsis" }
        return "$stem$ext"
    }
    return withExt.take(maxLen)
}

fun formatDownloadSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
    }
}

object DeviceDownloadManager {
    suspend fun saveToDownloads(
        context: Context,
        filename: String,
        bytes: ByteArray,
        mimeType: String,
    ): Result<SavedDeviceFile> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val finalName = sanitizeDownloadFileName(filename, mimeType)
            val resolvedMime = resolveDownloadMimeType(finalName, mimeType)
            val shareDir = File(appCtx.cacheDir, "shared_artifacts").apply { mkdirs() }
            val shareCopy = File(shareDir, finalName).apply { writeBytes(bytes) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appCtx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                    put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Apsis")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建下载目录文件")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("无法打开下载输出流")
                    val readyValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, readyValues, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }

                val actualName = runCatching {
                    resolver.query(
                        uri,
                        arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: finalName

                SavedDeviceFile(
                    fileName = actualName,
                    displayLocation = "Download/Apsis/$actualName",
                    sizeBytes = bytes.size,
                    mimeType = resolvedMime,
                    shareFile = shareCopy,
                )
            } else {
                val baseDir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(appCtx.cacheDir, "downloads")
                val targetDir = File(baseDir, "Apsis").apply { mkdirs() }
                val targetFile = File(targetDir, finalName).apply { writeBytes(bytes) }
                SavedDeviceFile(
                    fileName = finalName,
                    displayLocation = targetFile.absolutePath,
                    sizeBytes = bytes.size,
                    mimeType = resolvedMime,
                    shareFile = targetFile,
                )
            }
        }
    }

    fun shareFile(
        context: Context,
        filename: String,
        bytes: ByteArray,
        mimeType: String,
    ): Boolean = runCatching {
        val finalName = sanitizeDownloadFileName(filename, mimeType)
        val resolvedMime = resolveDownloadMimeType(finalName, mimeType)
        val dir = File(context.cacheDir, "shared_artifacts").apply { mkdirs() }
        val file = File(dir, finalName).apply { writeBytes(bytes) }
        shareExistingFile(context, file, resolvedMime, "导出文件：$finalName")
    }.onFailure { err ->
        Toast.makeText(context, "分享失败: ${err.message}", Toast.LENGTH_SHORT).show()
    }.getOrDefault(false)

    fun shareExistingFile(
        context: Context,
        file: File,
        mimeType: String,
        title: String = "分享文件：${file.name}",
    ): Boolean = runCatching {
        val resolvedMime = resolveDownloadMimeType(file.name, mimeType)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        true
    }.onFailure { err ->
        Toast.makeText(context, "分享失败: ${err.message}", Toast.LENGTH_SHORT).show()
    }.getOrDefault(false)
}
