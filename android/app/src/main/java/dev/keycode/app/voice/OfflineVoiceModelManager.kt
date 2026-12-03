package dev.keycode.app.voice

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class OfflineModelKind {
    SENSE_VOICE,
    WHISPER,
}

enum class VoiceDownloadMirror(val id: String, val label: String, val baseUrl: String) {
    HF_MIRROR("hf-mirror", "HF 国内镜像（推荐）", "https://hf-mirror.com"),
    HUGGINGFACE("huggingface", "HuggingFace 官方", "https://huggingface.co");

    companion object {
        fun fromId(id: String?): VoiceDownloadMirror =
            entries.firstOrNull { it.id == id } ?: HF_MIRROR
    }
}

data class OfflineModelFileSpec(
    val remotePath: String,
    val localName: String,
    val approxBytes: Long,
)

data class OfflineVoiceModelSpec(
    val id: String,
    val name: String,
    val shortBadge: String,
    val description: String,
    val sizeLabel: String,
    val recommended: Boolean,
    val kind: OfflineModelKind,
    val hfRepo: String,
    val files: List<OfflineModelFileSpec>,
) {
    val totalApproxBytes: Long get() = files.sumOf { it.approxBytes }

    fun fileUrl(file: OfflineModelFileSpec, mirror: VoiceDownloadMirror): String =
        "${mirror.baseUrl}/$hfRepo/resolve/main/${file.remotePath}"
}

sealed interface OfflineModelStatus {
    data object NotDownloaded : OfflineModelStatus
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val currentFile: String,
    ) : OfflineModelStatus

    data class Downloaded(val totalBytes: Long) : OfflineModelStatus
    data class Error(val message: String) : OfflineModelStatus
}

/**
 * 端侧离线语音模型目录与流式下载管理器：
 * - 支持 SenseVoice Small (int8)、Whisper Tiny (int8)、Whisper Base (int8)
 * - 支持 HF 国内镜像与 HuggingFace 官方源切换
 * - 使用原子 .part 临时文件落盘，支持实时字节进度、取消下载与一键删除
 */
object OfflineVoiceModelManager {
    const val DEFAULT_MODEL_ID = "sensevoice-small-int8"

    val CATALOG: List<OfflineVoiceModelSpec> = listOf(
        OfflineVoiceModelSpec(
            id = "sensevoice-small-int8",
            name = "SenseVoice Small (int8)",
            shortBadge = "SenseVoice",
            description = "中英日韩粤混排 · 自动标点与数字规范化 · 手机端毫秒级极速推理",
            sizeLabel = "226 MB",
            recommended = true,
            kind = OfflineModelKind.SENSE_VOICE,
            hfRepo = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09",
            files = listOf(
                OfflineModelFileSpec("tokens.txt", "tokens.txt", 315_000L),
                OfflineModelFileSpec("model.int8.onnx", "model.int8.onnx", 237_115_000L),
            ),
        ),
        OfflineVoiceModelSpec(
            id = "whisper-tiny-int8",
            name = "Whisper Tiny (int8)",
            shortBadge = "Whisper Tiny",
            description = "99 种语言通用 · 超轻省空间 · 适合快速试水离线转写",
            sizeLabel = "99 MB",
            recommended = false,
            kind = OfflineModelKind.WHISPER,
            hfRepo = "csukuangfj/sherpa-onnx-whisper-tiny",
            files = listOf(
                OfflineModelFileSpec("tiny-tokens.txt", "tokens.txt", 818_000L),
                OfflineModelFileSpec("tiny-encoder.int8.onnx", "encoder.onnx", 12_940_000L),
                OfflineModelFileSpec("tiny-decoder.int8.onnx", "decoder.onnx", 89_850_000L),
            ),
        ),
        OfflineVoiceModelSpec(
            id = "whisper-base-int8",
            name = "Whisper Base (int8)",
            shortBadge = "Whisper Base",
            description = "99 种语言均衡档 · 英文代码与长句准确度高于 Tiny",
            sizeLabel = "153 MB",
            recommended = false,
            kind = OfflineModelKind.WHISPER,
            hfRepo = "csukuangfj/sherpa-onnx-whisper-base",
            files = listOf(
                OfflineModelFileSpec("base-tokens.txt", "tokens.txt", 818_000L),
                OfflineModelFileSpec("base-encoder.int8.onnx", "encoder.onnx", 29_120_000L),
                OfflineModelFileSpec("base-decoder.int8.onnx", "decoder.onnx", 130_670_000L),
            ),
        ),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _statuses = MutableStateFlow<Map<String, OfflineModelStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, OfflineModelStatus>> = _statuses.asStateFlow()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun findSpec(modelId: String?): OfflineVoiceModelSpec =
        CATALOG.firstOrNull { it.id == modelId } ?: CATALOG.first()

    fun modelDir(context: Context, modelId: String): File =
        File(File(context.applicationContext.filesDir, "voice_models"), modelId)

    fun isModelDownloaded(context: Context, modelId: String): Boolean {
        val spec = CATALOG.firstOrNull { it.id == modelId } ?: return false
        val dir = modelDir(context, spec.id)
        if (!dir.isDirectory) return false
        return spec.files.all { f ->
            val target = File(dir, f.localName)
            target.isFile && target.length() > 1024L
        }
    }

    fun downloadedBytes(context: Context, modelId: String): Long {
        val spec = CATALOG.firstOrNull { it.id == modelId } ?: return 0L
        val dir = modelDir(context, spec.id)
        return spec.files.sumOf { File(dir, it.localName).takeIf { f -> f.isFile }?.length() ?: 0L }
    }

    fun refreshStates(context: Context) {
        val appCtx = context.applicationContext
        _statuses.update { existing ->
            val next = existing.toMutableMap()
            for (spec in CATALOG) {
                if (activeJobs.containsKey(spec.id)) continue
                next[spec.id] = if (isModelDownloaded(appCtx, spec.id)) {
                    OfflineModelStatus.Downloaded(downloadedBytes(appCtx, spec.id))
                } else {
                    OfflineModelStatus.NotDownloaded
                }
            }
            next
        }
    }

    fun startDownload(
        context: Context,
        modelId: String,
        mirror: VoiceDownloadMirror,
        onCompleted: (() -> Unit)? = null,
    ) {
        val spec = CATALOG.firstOrNull { it.id == modelId } ?: return
        if (activeJobs.containsKey(modelId)) return

        val appCtx = context.applicationContext
        val dir = modelDir(appCtx, spec.id)

        val job = scope.launch {
            try {
                if (!dir.exists() && !dir.mkdirs()) {
                    throw IOException("无法创建模型目录")
                }

                // First clean stale .part files
                dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }

                val totalEstimated = spec.totalApproxBytes.coerceAtLeast(1L)
                var completedBeforeCurrent = 0L

                _statuses.update {
                    it + (spec.id to OfflineModelStatus.Downloading(
                        progress = 0f,
                        downloadedBytes = 0L,
                        totalBytes = totalEstimated,
                        currentFile = spec.files.first().localName,
                    ))
                }

                for (fileSpec in spec.files) {
                    val destFile = File(dir, fileSpec.localName)
                    if (destFile.isFile && destFile.length() > 1024L) {
                        completedBeforeCurrent += destFile.length()
                        continue
                    }

                    val partFile = File(dir, "${fileSpec.localName}.part")
                    val url = spec.fileUrl(fileSpec, mirror)
                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Apsis-Android/1.0")
                        .build()

                    httpClient.newCall(request).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("下载 ${fileSpec.localName} 失败（HTTP ${resp.code}）")
                        }
                        val body = resp.body ?: throw IOException("服务器返回空响应")
                        val fileContentLen = body.contentLength().takeIf { it > 0L } ?: fileSpec.approxBytes
                        val dynamicTotal = maxOf(totalEstimated, completedBeforeCurrent + fileContentLen)

                        var writtenThisFile = 0L
                        var lastEmitMs = 0L
                        val buf = ByteArray(64 * 1024)

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                while (isActive) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    writtenThisFile += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitMs >= 120L) {
                                        lastEmitMs = now
                                        val overall = completedBeforeCurrent + writtenThisFile
                                        val pct = (overall.toFloat() / dynamicTotal.toFloat()).coerceIn(0f, 0.99f)
                                        _statuses.update {
                                            it + (spec.id to OfflineModelStatus.Downloading(
                                                progress = pct,
                                                downloadedBytes = overall,
                                                totalBytes = dynamicTotal,
                                                currentFile = fileSpec.localName,
                                            ))
                                        }
                                    }
                                }
                            }
                        }

                        if (!isActive) {
                            partFile.delete()
                            throw CancellationException("用户取消下载")
                        }
                        if (writtenThisFile < 1024L) {
                            partFile.delete()
                            throw IOException("文件 ${fileSpec.localName} 内容不完整")
                        }
                        if (destFile.exists()) destFile.delete()
                        if (!partFile.renameTo(destFile)) {
                            partFile.copyTo(destFile, overwrite = true)
                            partFile.delete()
                        }
                        completedBeforeCurrent += writtenThisFile
                    }
                }

                val finalBytes = downloadedBytes(appCtx, spec.id)
                _statuses.update { it + (spec.id to OfflineModelStatus.Downloaded(finalBytes)) }
                onCompleted?.invoke()
            } catch (_: CancellationException) {
                dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
                val ready = isModelDownloaded(appCtx, spec.id)
                _statuses.update {
                    it + (spec.id to if (ready) {
                        OfflineModelStatus.Downloaded(downloadedBytes(appCtx, spec.id))
                    } else {
                        OfflineModelStatus.NotDownloaded
                    })
                }
            } catch (e: Exception) {
                dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
                _statuses.update {
                    it + (spec.id to OfflineModelStatus.Error(e.message ?: "模型下载失败，可尝试切换镜像源"))
                }
            } finally {
                activeJobs.remove(spec.id)
            }
        }
        activeJobs[spec.id] = job
    }

    fun cancelDownload(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
    }

    fun deleteModel(context: Context, modelId: String) {
        cancelDownload(modelId)
        OfflineSherpaRecognizer.evict(modelId)
        val dir = modelDir(context.applicationContext, modelId)
        runCatching { dir.deleteRecursively() }
        _statuses.update { it + (modelId to OfflineModelStatus.NotDownloaded) }
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 10.0) String.format("%.0f MB", mb) else String.format("%.1f MB", mb)
    }
}
