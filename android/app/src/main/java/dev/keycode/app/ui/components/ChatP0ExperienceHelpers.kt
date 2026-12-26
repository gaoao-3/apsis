package dev.keycode.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.keycode.app.ui.screens.ChatTimelineItem
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** 运行中发送消息时的默认行为：`steer`（实时引导）或 `queue`（排队发送）。 */
enum class RunningFollowUpBehavior(val key: String) {
    STEER("steer"),
    QUEUE("queue"),
    ;

    companion object {
        fun fromKey(raw: String?, default: RunningFollowUpBehavior = STEER): RunningFollowUpBehavior =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

/** 运行中发送按钮的主/长按反转行为解析结果。 */
data class RunningSendModes(
    val primaryAction: String, // "steer" | "queue"
    val primarySendMode: String, // "steer" | "follow_up"
    val alternateSendMode: String?, // "follow_up" | "steer" | null
    val alternateLabel: String?,
)

fun resolveRunningSendModes(
    supportsSteering: Boolean,
    followUpBehavior: String,
): RunningSendModes {
    if (!supportsSteering) {
        return RunningSendModes(
            primaryAction = "queue",
            primarySendMode = "follow_up",
            alternateSendMode = null,
            alternateLabel = null,
        )
    }
    return when (RunningFollowUpBehavior.fromKey(followUpBehavior)) {
        RunningFollowUpBehavior.QUEUE -> RunningSendModes(
            primaryAction = "queue",
            primarySendMode = "follow_up",
            alternateSendMode = "steer",
            alternateLabel = "实时引导",
        )
        RunningFollowUpBehavior.STEER -> RunningSendModes(
            primaryAction = "steer",
            primarySendMode = "steer",
            alternateSendMode = "follow_up",
            alternateLabel = "排队发送",
        )
    }
}

/**
 * 查找最后一条用户消息在 LazyColumn 中的索引，用于「打开会话定位到我的最后一条消息」：
 * - 若存在历史加载头部（`hasHistoryHeader = true`），索引顺延 +1；
 * - 无用户消息时返回 null（调用方回退到滚动至底部）。
 */
internal fun findLastUserMessageListIndex(
    timelineItems: List<ChatTimelineItem>,
    hasHistoryHeader: Boolean,
): Int? {
    val idx = timelineItems.indexOfLast { it is ChatTimelineItem.UserMessage }
    if (idx < 0) return null
    return idx + if (hasHistoryHeader) 1 else 0
}

/** 对齐 T3 Code `threadStreamHaptics.ts`：流式回复节流微触感窗口（320ms）。 */
const val STREAM_HAPTIC_THROTTLE_MS = 320L

data class StreamingMessageMark(
    val id: String,
    val textLength: Int,
)

/**
 * 纯函数判定本次流式更新是否应触发轻触感：
 * - 新消息首次流式输出立即触发一次；
 * - 同一消息文本增长时，每 320ms 至多触发一次，保持细腻刻度感而非连续嗡鸣。
 */
fun shouldTickStreamHaptic(
    previous: StreamingMessageMark?,
    latest: StreamingMessageMark?,
    lastTickAtMs: Long,
    nowMs: Long,
    throttleMs: Long = STREAM_HAPTIC_THROTTLE_MS,
): Boolean {
    if (latest == null) return false
    if (previous?.id != latest.id) return true
    if (latest.textLength <= previous.textLength) return false
    return (nowMs - lastTickAtMs) >= throttleMs
}

const val DEFAULT_ATTACHMENT_IMAGE_MAX_EDGE_PX = 2000

/** 仅对静态位图图片执行自动缩放（跳过 GIF 动图与 SVG 矢量图）。 */
fun shouldResizeAttachmentImage(
    mimeType: String,
    resizeEnabled: Boolean,
): Boolean {
    if (!resizeEnabled) return false
    val norm = mimeType.trim().lowercase()
    if (!norm.startsWith("image/")) return false
    return norm != "image/gif" && norm != "image/svg+xml"
}

/**
 * 计算按最长边等比缩放后的目标尺寸；未超限或尺寸非法时返回 null（保持原图）。
 */
fun computeScaledImageDimensions(
    width: Int,
    height: Int,
    maxEdgePx: Int = DEFAULT_ATTACHMENT_IMAGE_MAX_EDGE_PX,
): Pair<Int, Int>? {
    if (width <= 0 || height <= 0 || maxEdgePx <= 0) return null
    val longest = max(width, height)
    if (longest <= maxEdgePx) return null
    val scale = maxEdgePx.toDouble() / longest.toDouble()
    val targetW = (width * scale).roundToInt().coerceAtLeast(1)
    val targetH = (height * scale).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}

data class ResizedAttachmentPayload(
    val bytes: ByteArray,
    val mimeType: String,
    val resized: Boolean,
)

/**
 * 对超大图附件执行端侧等比缩放（最长边 ≤2000px）；
 * 若原图未超限、解码失败或压缩后体积未缩小，自动安全回退原字节。
 */
fun maybeResizeImageAttachmentBytes(
    bytes: ByteArray,
    mimeType: String,
    resizeEnabled: Boolean,
    maxEdgePx: Int = DEFAULT_ATTACHMENT_IMAGE_MAX_EDGE_PX,
): ResizedAttachmentPayload {
    if (!shouldResizeAttachmentImage(mimeType, resizeEnabled)) {
        return ResizedAttachmentPayload(bytes = bytes, mimeType = mimeType, resized = false)
    }
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        val srcW = boundsOpts.outWidth
        val srcH = boundsOpts.outHeight
        val target = computeScaledImageDimensions(srcW, srcH, maxEdgePx)
            ?: return@runCatching ResizedAttachmentPayload(bytes, mimeType, false)

        var sampleSize = 1
        while ((srcW / (sampleSize * 2)) >= target.first && (srcH / (sampleSize * 2)) >= target.second) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: return@runCatching ResizedAttachmentPayload(bytes, mimeType, false)
        val scaled = try {
            if (decoded.width == target.first && decoded.height == target.second) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, target.first, target.second, true)
            }
        } finally {
            // Decoded bitmap is recycled below if distinct from scaled
        }
        try {
            val out = ByteArrayOutputStream()
            val normMime = mimeType.trim().lowercase()
            val (format, outMime) = when {
                normMime == "image/png" && scaled.hasAlpha() -> Bitmap.CompressFormat.PNG to "image/png"
                normMime == "image/webp" -> Bitmap.CompressFormat.WEBP to "image/webp"
                else -> Bitmap.CompressFormat.JPEG to "image/jpeg"
            }
            val quality = if (format == Bitmap.CompressFormat.PNG) 100 else 88
            scaled.compress(format, quality, out)
            val compressed = out.toByteArray()
            if (compressed.isNotEmpty() && compressed.size < bytes.size) {
                ResizedAttachmentPayload(bytes = compressed, mimeType = outMime, resized = true)
            } else {
                ResizedAttachmentPayload(bytes = bytes, mimeType = mimeType, resized = false)
            }
        } finally {
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
        }
    }.getOrElse {
        ResizedAttachmentPayload(bytes = bytes, mimeType = mimeType, resized = false)
    }
}

/** 将 Hub 步骤计划列表格式化为标准 Markdown 清单，便于一键保存到工作区。 */
fun formatHubStepPlanAsMarkdown(
    items: List<HubPlanStepItem>,
    heading: String = "执行方案",
): String {
    val cleanHeading = heading.trim().ifBlank { "执行方案" }
    val lines = buildList {
        add("# $cleanHeading")
        add("")
        items.forEach { item ->
            val mark = when (item.status) {
                "done" -> "x"
                "in_progress" -> ">"
                "skipped" -> "-"
                "failed" -> "!"
                else -> " "
            }
            add("- [$mark] ${item.title.trim()}")
        }
        add("")
    }
    return lines.joinToString("\n")
}

/** 校验并规范保存到工作区的相对路径（拦截 `..` 越界与空路径）。 */
fun sanitizePlanRelativePath(rawPath: String): String? {
    val cleaned = rawPath.trim().replace('\\', '/').trimStart('/')
    if (cleaned.isEmpty()) return null
    val segments = cleaned.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty() || segments.any { it == "." || it == ".." }) return null
    return segments.joinToString("/")
}
