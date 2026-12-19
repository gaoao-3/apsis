package dev.keycode.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.DeviceDownloadManager
import dev.keycode.app.data.PreferencesStore
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.isThemePackArchiveName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** 与 daemon 侧 MAX_AGY_INLINE_MEDIA_ITEM_BYTES (15 MB) 对齐，避免超限。 */
internal const val MAX_CLIENT_ATTACHMENT_BYTES: Long = 15L * 1024L * 1024L

private const val MAX_TEXT_PREVIEW_BYTES = 256 * 1024
private const val MAX_IMAGE_DECODE_EDGE = 1600
private const val MAX_PDF_RENDER_WIDTH = 1440

enum class AttachmentMediaKind {
    IMAGE,
    AUDIO,
    VIDEO,
    PDF,
    TEXT,
    OTHER,
}

private val MIME_ALIAS_MAP = mapOf(
    "image/jpg" to "image/jpeg",
    "audio/mp3" to "audio/mpeg",
    "audio/x-wav" to "audio/wav",
    "audio/wave" to "audio/wav",
    "audio/m4a" to "audio/mp4",
    "audio/x-m4a" to "audio/mp4",
    "audio/x-flac" to "audio/flac",
    "audio/x-aac" to "audio/aac",
    "video/x-m4v" to "video/mp4",
)

private val EXT_TO_MIME = mapOf(
    "png" to "image/png",
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "webp" to "image/webp",
    "gif" to "image/gif",
    "heic" to "image/heic",
    "heif" to "image/heif",
    "wav" to "audio/wav",
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "aac" to "audio/aac",
    "ogg" to "audio/ogg",
    "oga" to "audio/ogg",
    "opus" to "audio/opus",
    "flac" to "audio/flac",
    "amr" to "audio/amr",
    "mp4" to "video/mp4",
    "m4v" to "video/mp4",
    "webm" to "video/webm",
    "mov" to "video/quicktime",
    "mkv" to "video/x-matroska",
    "avi" to "video/x-msvideo",
    "mpeg" to "video/mpeg",
    "mpg" to "video/mpeg",
    "ogv" to "video/ogg",
    "3gp" to "video/3gpp",
    "pdf" to "application/pdf",
    "txt" to "text/plain",
    "md" to "text/markdown",
    "json" to "application/json",
    "csv" to "text/csv",
    "log" to "text/plain",
)

/** 归一化附件 MIME（去参数、修正别名，在 octet-stream 或为空时按扩展名兜底）。 */
internal fun resolveAttachmentMimeType(name: String, mimeType: String?): String {
    val base = mimeType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase(Locale.ROOT)
        .orEmpty()
    if (base.isNotEmpty() && base != "application/octet-stream" && base != "binary/octet-stream") {
        return MIME_ALIAS_MAP[base] ?: base
    }
    val ext = name.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
    val inferred = EXT_TO_MIME[ext]
    return inferred ?: base.ifEmpty { "application/octet-stream" }
}

internal fun classifyAttachmentMedia(name: String, mimeType: String?): AttachmentMediaKind {
    val mime = resolveAttachmentMimeType(name, mimeType)
    return when {
        mime == "image/svg+xml" -> AttachmentMediaKind.TEXT
        mime.startsWith("image/") -> AttachmentMediaKind.IMAGE
        mime.startsWith("audio/") -> AttachmentMediaKind.AUDIO
        mime.startsWith("video/") -> AttachmentMediaKind.VIDEO
        mime == "application/pdf" -> AttachmentMediaKind.PDF
        mime.startsWith("text/") || mime == "application/json" -> AttachmentMediaKind.TEXT
        else -> AttachmentMediaKind.OTHER
    }
}

internal fun classifyAttachmentMedia(attachment: AttachmentRef): AttachmentMediaKind =
    classifyAttachmentMedia(attachment.name, attachment.mimeType)

internal fun attachmentMediaIcon(kind: AttachmentMediaKind): ImageVector = when (kind) {
    AttachmentMediaKind.IMAGE -> Icons.Rounded.Image
    AttachmentMediaKind.AUDIO -> Icons.Rounded.AudioFile
    AttachmentMediaKind.VIDEO -> Icons.Rounded.VideoFile
    AttachmentMediaKind.PDF -> Icons.Rounded.PictureAsPdf
    AttachmentMediaKind.TEXT -> Icons.Rounded.Description
    AttachmentMediaKind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

internal fun attachmentMediaBadgeLabel(kind: AttachmentMediaKind): String = when (kind) {
    AttachmentMediaKind.IMAGE -> "图片"
    AttachmentMediaKind.AUDIO -> "音频"
    AttachmentMediaKind.VIDEO -> "视频"
    AttachmentMediaKind.PDF -> "PDF"
    AttachmentMediaKind.TEXT -> "文档"
    AttachmentMediaKind.OTHER -> "文件"
}

internal fun formatMediaDurationMs(ms: Int): String {
    val safeSec = (ms.coerceAtLeast(0)) / 1000
    val minutes = safeSec / 60
    val seconds = safeSec % 60
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

/**
 * 附件预览弹窗：支持图片、音频、视频、PDF、小文本的站内原生预览，并提供系统应用打开与路径复制。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AttachmentPreviewSheet(
    attachment: AttachmentRef,
    onDismiss: () -> Unit,
    initialBytes: ByteArray? = null,
    onLoadBytes: (suspend (AttachmentRef) -> ByteArray?)? = null,
    onCopyPath: (() -> Unit)? = null,
    onActivateThemePack: ((ResolvedThemePack) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val resolvedMime = remember(attachment.name, attachment.mimeType) {
        resolveAttachmentMimeType(attachment.name, attachment.mimeType)
    }
    val kind = remember(attachment.name, attachment.mimeType) {
        classifyAttachmentMedia(attachment)
    }
    val icon = remember(kind) { attachmentMediaIcon(kind) }

    val supportsInlinePreview = kind != AttachmentMediaKind.OTHER
    val scope = rememberCoroutineScope()
    var cachedFile by remember(attachment.id) { mutableStateOf<File?>(null) }
    var loading by remember(attachment.id) { mutableStateOf(false) }
    var openingExternal by remember(attachment.id) { mutableStateOf(false) }
    var savingToDownloads by remember(attachment.id) { mutableStateOf(false) }
    var importingTheme by remember(attachment.id) { mutableStateOf(false) }
    var loadError by remember(attachment.id) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(attachment.id) { mutableIntStateOf(0) }

    suspend fun ensureCachedFile(): File? = withContext(Dispatchers.IO) {
        val previewDir = File(context.cacheDir, "attachment_preview").apply { mkdirs() }
        val safeName = attachment.name.replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_").ifBlank { "file" }
        val target = File(previewDir, "${attachment.id}-$safeName")
        if (target.exists() && target.length() > 0L) {
            return@withContext target
        }
        val bytes = initialBytes ?: onLoadBytes?.invoke(attachment)
        if (bytes == null || bytes.isEmpty()) {
            return@withContext null
        }
        val tmp = File(previewDir, "${attachment.id}-$safeName.${System.nanoTime()}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target
        } catch (err: Throwable) {
            runCatching { tmp.delete() }
            throw err
        }
    }

    fun openFileExternally(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            val msg = if (err is ActivityNotFoundException) {
                "未找到可打开此类型文件的系统应用"
            } else {
                err.message ?: "无法通过系统应用打开"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(attachment.id, reloadNonce) {
        if (!supportsInlinePreview) return@LaunchedEffect
        if (initialBytes == null && onLoadBytes == null) return@LaunchedEffect
        loading = true
        loadError = null
        val result = runCatching { ensureCachedFile() }
        result.onSuccess { file ->
            cachedFile = file
            if (file == null && onLoadBytes != null) {
                loadError = "未能读取附件内容"
            }
        }.onFailure { err ->
            loadError = err.message ?: "加载附件失败"
        }
        loading = false
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(reveal)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attachment.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(attachmentMediaBadgeLabel(kind))
                            append(" · ")
                            append(resolvedMime)
                            if (attachment.sizeBytes > 0) append(" · ${formatBytes(attachment.sizeBytes)}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            }

            if (supportsInlinePreview && (onLoadBytes != null || initialBytes != null || cachedFile != null)) {
                when {
                    loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.cardAlt.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.4.dp,
                                    color = palette.accent,
                                    modifier = Modifier.size(24.dp),
                                )
                                Text(
                                    text = "正在拉取${attachmentMediaBadgeLabel(kind)}预览…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                )
                            }
                        }
                    }

                    loadError != null -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.cardAlt.copy(alpha = 0.7f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = loadError ?: "加载失败",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.danger,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { reloadNonce++ }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("重试")
                            }
                        }
                    }

                    cachedFile != null -> {
                        val file = cachedFile!!
                        when (kind) {
                            AttachmentMediaKind.IMAGE -> InlineImagePreview(file = file)
                            AttachmentMediaKind.AUDIO -> InlineAudioPlayer(file = file)
                            AttachmentMediaKind.VIDEO -> InlineVideoPlayer(file = file)
                            AttachmentMediaKind.PDF -> InlinePdfPreview(file = file)
                            AttachmentMediaKind.TEXT -> {
                                if (resolvedMime == "image/svg+xml") {
                                    InlineSvgAttachmentPreview(file = file)
                                } else {
                                    InlineTextPreview(file = file)
                                }
                            }
                            AttachmentMediaKind.OTHER -> Unit
                        }
                    }
                }
            }

            if (attachment.path.isNotBlank()) {
                Text(
                    text = attachment.path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalCodeFontFamily.current),
                    color = palette.secondaryText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt.copy(alpha = 0.55f))
                        .padding(10.dp),
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val canOpenExternally = cachedFile != null || initialBytes != null || onLoadBytes != null
                val actionBusy = openingExternal || savingToDownloads || importingTheme || loading
                if (canOpenExternally && isThemePackArchiveName(attachment.name)) {
                    TextButton(
                        enabled = !actionBusy,
                        onClick = {
                            scope.launch {
                                importingTheme = true
                                runCatching {
                                    val file = cachedFile ?: ensureCachedFile()?.also { cachedFile = it }
                                        ?: error("未能读取附件内容")
                                    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                                    val pack = ThemePackRepository.importFromBytes(context, bytes).getOrThrow()
                                    if (onActivateThemePack != null) {
                                        onActivateThemePack(pack)
                                    } else {
                                        PreferencesStore(context.applicationContext).activateThemePack(
                                            packId = pack.id,
                                            suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                                            topSafeDp = pack.manifest.stage.topSafeDp,
                                            cardAlpha = pack.manifest.stage.cardAlpha,
                                            scrimAlpha = pack.manifest.stage.scrimAlpha,
                                            composerBgAlpha = pack.manifest.composer.bgAlpha,
                                            bubbleCornerDp = pack.manifest.bubble.cornerDp,
                                        )
                                    }
                                    pack
                                }.onSuccess { pack ->
                                    Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "导入主题包失败", Toast.LENGTH_SHORT).show()
                                }
                                importingTheme = false
                            }
                        },
                    ) {
                        if (importingTheme) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            if (importingTheme) "导入中…" else "导入主题包",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                if (canOpenExternally) {
                    TextButton(
                        enabled = !actionBusy,
                        onClick = {
                            scope.launch {
                                savingToDownloads = true
                                runCatching {
                                    val file = cachedFile ?: ensureCachedFile()?.also { cachedFile = it }
                                        ?: error("未能读取附件内容")
                                    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                                    DeviceDownloadManager.saveToDownloads(
                                        context = context,
                                        filename = attachment.name,
                                        bytes = bytes,
                                        mimeType = resolvedMime,
                                    ).getOrThrow()
                                }.onSuccess { saved ->
                                    Toast.makeText(context, "已保存到 ${saved.displayLocation}", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                }
                                savingToDownloads = false
                            }
                        },
                    ) {
                        if (savingToDownloads) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            if (savingToDownloads) "保存中…" else "保存到下载",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    TextButton(
                        enabled = !actionBusy,
                        onClick = {
                            val existing = cachedFile
                            if (existing != null) {
                                openFileExternally(existing)
                            } else {
                                scope.launch {
                                    openingExternal = true
                                    runCatching { ensureCachedFile() }
                                        .onSuccess { file ->
                                            if (file != null) {
                                                cachedFile = file
                                                openFileExternally(file)
                                            } else {
                                                Toast.makeText(context, "未能读取附件内容", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, err.message ?: "下载附件失败", Toast.LENGTH_SHORT).show()
                                        }
                                    openingExternal = false
                                }
                            }
                        },
                    ) {
                        if (openingExternal) {
                            CircularProgressIndicator(
                                strokeWidth = 1.8.dp,
                                color = palette.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            if (openingExternal) "下载中…" else "系统打开",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }

                TextButton(
                    onClick = {
                        val target = attachment.path.ifBlank { attachment.name }
                        clipboard.setText(AnnotatedString(target))
                        onCopyPath?.invoke()
                        onDismiss()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text("复制路径", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun InlineSvgAttachmentPreview(file: File) {
    var svgSource by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var fallbackText by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        val text = withContext(Dispatchers.IO) {
            runCatching {
                if (file.isFile && file.length() in 1L..(512L * 1024L)) {
                    file.readText(Charsets.UTF_8)
                } else {
                    null
                }
            }.getOrNull()
        }
        val clean = text?.takeIf { NativeSvgRenderer.sanitizeSvgXml(it) != null }
        if (clean != null) {
            svgSource = clean
            fallbackText = false
        } else {
            fallbackText = true
        }
    }

    when {
        svgSource != null -> DiagramCard(kind = DiagramKind.SVG, source = svgSource!!)
        fallbackText -> InlineTextPreview(file = file)
        else -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun InlineImagePreview(file: File) {
    val palette = LocalKeyCodePalette.current
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var decodeFailed by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        val decoded = withContext(Dispatchers.IO) { decodeSampledBitmap(file, MAX_IMAGE_DECODE_EDGE) }
        bitmap = decoded
        decodeFailed = decoded == null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 360.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = 0.6f))
            .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                )
            }
            decodeFailed -> {
                Text("图片格式暂无法在应用内解码，请点击「系统打开」", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
            }
            else -> {
                CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun InlineAudioPlayer(file: File) {
    val palette = LocalKeyCodePalette.current
    var ready by remember(file.absolutePath) { mutableStateOf(false) }
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var positionMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var errorText by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var playerRef by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(file.absolutePath) {
        val mp = MediaPlayer()
        playerRef = mp
        runCatching {
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener {
                durationMs = it.duration.coerceAtLeast(0)
                ready = true
            }
            mp.setOnCompletionListener {
                isPlaying = false
                positionMs = durationMs
            }
            mp.setOnErrorListener { _, _, _ ->
                isPlaying = false
                errorText = "音频解码失败，可尝试「系统打开」"
                true
            }
            mp.prepareAsync()
        }.onFailure {
            errorText = "无法初始化音频播放器：${it.message ?: "未知错误"}"
        }
        onDispose {
            playerRef = null
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }

    LaunchedEffect(isPlaying, playerRef) {
        while (isPlaying) {
            val mp = playerRef ?: break
            positionMs = runCatching { mp.currentPosition }.getOrDefault(positionMs)
            delay(200L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = 0.7f))
            .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (errorText != null) {
            Text(text = errorText!!, style = MaterialTheme.typography.bodySmall, color = palette.danger)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledIconButton(
                    onClick = {
                        val mp = playerRef ?: return@FilledIconButton
                        if (!ready) return@FilledIconButton
                        if (isPlaying) {
                            runCatching { mp.pause() }
                            isPlaying = false
                        } else {
                            if (durationMs > 0 && positionMs >= durationMs - 250) {
                                runCatching { mp.seekTo(0) }
                                positionMs = 0
                            }
                            runCatching { mp.start() }
                            isPlaying = true
                        }
                    },
                    enabled = ready,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Slider(
                        value = if (durationMs > 0) positionMs.coerceIn(0, durationMs).toFloat() else 0f,
                        onValueChange = { next ->
                            positionMs = next.toInt()
                            runCatching { playerRef?.seekTo(positionMs) }
                        },
                        valueRange = 0f..(durationMs.coerceAtLeast(1)).toFloat(),
                        enabled = ready && durationMs > 0,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatMediaDurationMs(positionMs),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                        )
                        Text(
                            text = if (ready) formatMediaDurationMs(durationMs) else "加载中…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineVideoPlayer(file: File) {
    val palette = LocalKeyCodePalette.current
    var videoViewRef by remember(file.absolutePath) { mutableStateOf<VideoView?>(null) }
    var ready by remember(file.absolutePath) { mutableStateOf(false) }
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var positionMs by remember(file.absolutePath) { mutableIntStateOf(0) }
    var videoAspectRatio by remember(file.absolutePath) { mutableFloatStateOf(16f / 9f) }
    var errorText by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    LaunchedEffect(isPlaying, videoViewRef) {
        while (isPlaying) {
            val view = videoViewRef ?: break
            positionMs = runCatching { view.currentPosition }.getOrDefault(positionMs)
            delay(250L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = 0.7f))
            .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (errorText != null) {
            Text(text = errorText!!, style = MaterialTheme.typography.bodySmall, color = palette.danger)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 360.dp)
                    .aspectRatio(videoAspectRatio, matchHeightConstraintsFirst = videoAspectRatio < 1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            videoViewRef = this
                            setVideoPath(file.absolutePath)
                            setOnPreparedListener { mp ->
                                durationMs = mp.duration.coerceAtLeast(0)
                                if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                                    videoAspectRatio = (mp.videoWidth.toFloat() / mp.videoHeight.toFloat()).coerceIn(0.75f, 2.0f)
                                }
                                ready = true
                                runCatching { seekTo(1) }
                            }
                            setOnCompletionListener {
                                isPlaying = false
                                positionMs = durationMs
                            }
                            setOnErrorListener { _, _, _ ->
                                isPlaying = false
                                errorText = "视频解码失败，请点击「系统打开」"
                                true
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledIconButton(
                    onClick = {
                        val view = videoViewRef ?: return@FilledIconButton
                        if (!ready) return@FilledIconButton
                        if (isPlaying) {
                            runCatching { view.pause() }
                            isPlaying = false
                        } else {
                            if (durationMs > 0 && positionMs >= durationMs - 300) {
                                runCatching { view.seekTo(0) }
                                positionMs = 0
                            }
                            runCatching { view.start() }
                            isPlaying = true
                        }
                    },
                    enabled = ready,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = palette.accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停视频" else "播放视频",
                        modifier = Modifier.size(18.dp),
                    )
                }

                Slider(
                    value = if (durationMs > 0) positionMs.coerceIn(0, durationMs).toFloat() else 0f,
                    onValueChange = { next ->
                        positionMs = next.toInt()
                        runCatching { videoViewRef?.seekTo(positionMs) }
                    },
                    valueRange = 0f..(durationMs.coerceAtLeast(1)).toFloat(),
                    enabled = ready && durationMs > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                    ),
                    modifier = Modifier.weight(1f),
                )

                Text(
                    text = "${formatMediaDurationMs(positionMs)} / ${formatMediaDurationMs(durationMs)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                    color = palette.mutedText,
                )
            }
        }
    }
}

private class SafePdfRendererSession(private val file: File) {
    private val lock = Any()
    @Volatile
    private var closed = false
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    fun ensureOpen(): Result<Int> = synchronized(lock) {
        if (closed) return Result.failure(IllegalStateException("PDF 预览已关闭"))
        renderer?.let { return Result.success(it.pageCount) }
        return runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val r = PdfRenderer(fd)
                pfd = fd
                renderer = r
                r.pageCount
            } catch (err: Throwable) {
                runCatching { fd.close() }
                throw err
            }
        }
    }

    fun renderPage(pageIndex: Int): Bitmap? = synchronized(lock) {
        if (closed) return null
        val r = renderer ?: return null
        if (r.pageCount <= 0) return null
        val safeIdx = pageIndex.coerceIn(0, r.pageCount - 1)
        return runCatching {
            r.openPage(safeIdx).use { page ->
                val scale = (MAX_PDF_RENDER_WIDTH.toFloat() / page.width.coerceAtLeast(1)).coerceIn(1f, 2.5f)
                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bmp).drawColor(AndroidColor.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }.getOrNull()
    }

    fun closeAsync() {
        closed = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            synchronized(lock) {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                renderer = null
                pfd = null
            }
        }
    }
}

@Composable
private fun InlinePdfPreview(file: File) {
    val palette = LocalKeyCodePalette.current
    val session = remember(file.absolutePath) { SafePdfRendererSession(file) }
    var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
    var currentPage by remember(file.absolutePath) { mutableIntStateOf(0) }
    var pageBitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    DisposableEffect(session) {
        onDispose { session.closeAsync() }
    }

    LaunchedEffect(session, currentPage) {
        val (count, bmp, err) = withContext(Dispatchers.IO) {
            val openRes = session.ensureOpen()
            if (openRes.isFailure) {
                val msg = openRes.exceptionOrNull()?.message ?: "文件可能已损坏或受密码保护"
                Triple(0, null as Bitmap?, "无法解析 PDF 文件：$msg")
            } else {
                val total = openRes.getOrDefault(0)
                if (total <= 0) {
                    Triple(0, null as Bitmap?, "PDF 没有可显示的页面")
                } else {
                    val rendered = session.renderPage(currentPage)
                    Triple(total, rendered, if (rendered == null) "PDF 页面渲染失败，请点击「系统打开」" else null)
                }
            }
        }
        pageCount = count
        if (bmp != null) {
            pageBitmap = bmp
            renderError = null
        } else if (err != null) {
            renderError = err
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.cardAlt.copy(alpha = 0.7f))
            .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            renderError != null -> {
                Text(text = renderError!!, style = MaterialTheme.typography.bodySmall, color = palette.danger)
            }
            pageBitmap != null -> {
                Image(
                    bitmap = pageBitmap!!.asImageBitmap(),
                    contentDescription = "PDF 第 ${currentPage + 1} 页",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White),
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = palette.accent, modifier = Modifier.size(22.dp))
                }
            }
        }

        if (pageCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (currentPage > 0) currentPage-- },
                    enabled = currentPage > 0,
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一页")
                }
                Text(
                    text = "第 ${currentPage + 1} / $pageCount 页",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                IconButton(
                    onClick = { if (currentPage < pageCount - 1) currentPage++ },
                    enabled = currentPage < pageCount - 1,
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "下一页")
                }
            }
        }
    }
}

@Composable
private fun InlineTextPreview(file: File) {
    val palette = LocalKeyCodePalette.current
    var previewText by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        previewText = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = file.inputStream().use { input ->
                    val buf = ByteArray(MAX_TEXT_PREVIEW_BYTES + 1)
                    val read = input.read(buf)
                    if (read <= 0) ByteArray(0) else buf.copyOf(read)
                }
                val truncated = bytes.size > MAX_TEXT_PREVIEW_BYTES
                val text = String(if (truncated) bytes.copyOf(MAX_TEXT_PREVIEW_BYTES) else bytes, Charsets.UTF_8)
                if (truncated) "$text\n\n…（文件较长，已截断预览）" else text
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp, max = 240.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.codeBackground)
            .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Text(
            text = previewText ?: "加载文本中…",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = LocalCodeFontFamily.current),
            color = palette.codeText,
        )
    }
}

private fun decodeSampledBitmap(file: File, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
}

internal fun formatBytes(bytes: Long): String =
    when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
