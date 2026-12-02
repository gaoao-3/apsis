package dev.keycode.app.share

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class SharedFileCopy(
    val name: String,
    val mimeType: String,
    val file: File,
) {
    fun readBase64(): String? = runCatching {
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }.getOrNull()

    fun discard() {
        runCatching { file.delete() }
    }
}

data class SharedCopies(
    val files: List<SharedFileCopy> = emptyList(),
    val tooLarge: List<String> = emptyList(),
    val unreadable: List<String> = emptyList(),
)

data class SharedDraftPayload(
    val text: String = "",
    val files: List<SharedFileCopy> = emptyList(),
)

private const val MAX_SHARED_FILE_BYTES = 20L * 1024L * 1024L

/** 在系统分享授权有效期内把外部 Uri 拷贝到应用缓存，避免页面关闭后权限失效。 */
fun copySharedFiles(context: Context, uris: List<Uri>): SharedCopies {
    if (uris.isEmpty()) return SharedCopies()
    val dir = File(context.cacheDir, "shared_drafts").apply { mkdirs() }
    val copied = mutableListOf<SharedFileCopy>()
    val tooLarge = mutableListOf<String>()
    val unreadable = mutableListOf<String>()

    for (uri in uris) {
        val name = resolveSharedName(context, uri) ?: "attachment_${UUID.randomUUID().toString().take(6)}"
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val outFile = File(dir, "${UUID.randomUUID()}_${name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40)}")
        try {
            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                unreadable += name
                continue
            }
            var total = 0L
            var exceeded = false
            input.use { ins ->
                FileOutputStream(outFile).use { outs ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_SHARED_FILE_BYTES) {
                            exceeded = true
                            break
                        }
                        outs.write(buf, 0, n)
                    }
                    outs.flush()
                }
            }
            if (exceeded) {
                outFile.delete()
                tooLarge += name
            } else {
                copied += SharedFileCopy(name = name, mimeType = mime, file = outFile)
            }
        } catch (_: Throwable) {
            outFile.delete()
            unreadable += name
        }
    }
    return SharedCopies(files = copied, tooLarge = tooLarge, unreadable = unreadable)
}

private fun resolveSharedName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
}
