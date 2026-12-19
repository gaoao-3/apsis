package dev.keycode.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Scale
import coil3.size.isOriginal
import com.caverock.androidsvg.PreserveAspectRatio
import com.caverock.androidsvg.SVG
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_COIL_SVG_BYTES = 4 * 1024 * 1024
private const val MAX_COIL_SVG_SIDE_PX = 1680
private const val SMALL_BADGE_INTRINSIC_LIMIT = 140f

internal fun looksLikeSvgXml(head: String): Boolean {
    val clean = head
        .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        .lowercase()
    if (clean.isEmpty()) return false
    return clean.contains("<svg") &&
        (clean.startsWith("<svg") ||
            clean.startsWith("<?xml") ||
            clean.startsWith("<!--") ||
            clean.startsWith("<!doctype svg"))
}

internal fun computeSvgDecodeDimensions(
    intrinsicWidth: Float,
    intrinsicHeight: Float,
    requestedWidthPx: Int?,
    requestedHeightPx: Int?,
    scale: Scale,
    maxSidePx: Int = MAX_COIL_SVG_SIDE_PX,
): Pair<Int, Int> {
    val safeIw = intrinsicWidth.coerceIn(1f, maxSidePx.toFloat())
    val safeIh = intrinsicHeight.coerceIn(1f, maxSidePx.toFloat())
    val aspect = safeIw / safeIh
    val longestIntrinsic = max(safeIw, safeIh)

    fun clampMaxSide(w: Int, h: Int): Pair<Int, Int> {
        val cw = w.coerceAtLeast(1)
        val ch = h.coerceAtLeast(1)
        val longest = max(cw, ch)
        if (longest <= maxSidePx) return cw to ch
        val s = maxSidePx.toFloat() / longest.toFloat()
        return max(1, (cw * s).roundToInt()) to max(1, (ch * s).roundToInt())
    }

    if (requestedWidthPx == null && requestedHeightPx == null) {
        val upscale = if (longestIntrinsic <= SMALL_BADGE_INTRINSIC_LIMIT) {
            max(3.5f, 120f / longestIntrinsic)
        } else {
            1f
        }
        return clampMaxSide((safeIw * upscale).roundToInt(), (safeIh * upscale).roundToInt())
    }

    val dstW = requestedWidthPx?.coerceIn(24, maxSidePx)
    val dstH = requestedHeightPx?.coerceIn(24, maxSidePx)

    // Keep compact inline badges/icons sharp (3.5x) instead of blowing up 24px badges to 1080px
    if (dstW != null && dstH == null && longestIntrinsic <= SMALL_BADGE_INTRINSIC_LIMIT) {
        val crispCap = (max(3.5f, 120f / longestIntrinsic) * safeIw).roundToInt().coerceAtLeast(1)
        val w = min(dstW, crispCap)
        return clampMaxSide(w, max(1, (w / aspect).roundToInt()))
    }

    val (rawW, rawH) = when {
        dstW != null && dstH != null -> {
            val ratio = if (scale == Scale.FILL) {
                max(dstW / safeIw, dstH / safeIh)
            } else {
                min(dstW / safeIw, dstH / safeIh)
            }
            (safeIw * ratio).roundToInt() to (safeIh * ratio).roundToInt()
        }
        dstW != null -> dstW to (dstW / aspect).roundToInt()
        else -> (dstH!! * aspect).roundToInt() to dstH
    }

    val longestOut = max(rawW, rawH)
    val minSideBoost = if (longestOut in 1 until 48) 48f / longestOut.toFloat() else 1f
    return clampMaxSide(
        max(1, (rawW * minSideBoost).roundToInt()),
        max(1, (rawH * minSideBoost).roundToInt()),
    )
}

/**
 * Coil 3 SVG 解码器：让所有 `AsyncImage` / `SingletonImageLoader` 请求原生支持 `.svg` 与 `image/svg+xml`。
 */
class AndroidSvgCoilDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult? {
        val rawBytes = source.source().use { buffered ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = buffered.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_COIL_SVG_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        val rawText = rawBytes.toString(Charsets.UTF_8)
        val cleanXml = NativeSvgRenderer.sanitizeSvgXml(rawText) ?: return null
        val svg = runCatching { SVG.getFromString(cleanXml) }.getOrNull() ?: return null

        val parsedSize = NativeSvgRenderer.extractIntrinsicSize(cleanXml)
        val vb = svg.documentViewBox
        val intrinsicW = when {
            parsedSize != null -> parsedSize.first
            vb != null && vb.width() > 0f -> vb.width()
            svg.documentWidth > 0f -> svg.documentWidth
            else -> 256f
        }
        val intrinsicH = when {
            parsedSize != null -> parsedSize.second
            vb != null && vb.height() > 0f -> vb.height()
            svg.documentHeight > 0f -> svg.documentHeight
            else -> 256f
        }
        if (vb == null || vb.width() <= 0f || vb.height() <= 0f) {
            svg.setDocumentViewBox(0f, 0f, intrinsicW.coerceAtLeast(1f), intrinsicH.coerceAtLeast(1f))
        }

        val reqW = if (options.size.isOriginal) {
            null
        } else {
            (options.size.width as? Dimension.Pixels)?.px
        }
        val reqH = if (options.size.isOriginal) {
            null
        } else {
            (options.size.height as? Dimension.Pixels)?.px
        }
        val (bmpW, bmpH) = computeSvgDecodeDimensions(
            intrinsicWidth = intrinsicW,
            intrinsicHeight = intrinsicH,
            requestedWidthPx = reqW,
            requestedHeightPx = reqH,
            scale = options.scale,
        )

        svg.setDocumentWidth(bmpW.toFloat())
        svg.setDocumentHeight(bmpH.toFloat())
        svg.setDocumentPreserveAspectRatio(PreserveAspectRatio.LETTERBOX)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        svg.renderToCanvas(canvas, RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()))
        bitmap.prepareToDraw()

        return DecodeResult(
            image = bitmap.asImage(),
            isSampled = false,
        )
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            if (result.mimeType.equals("image/svg+xml", ignoreCase = true)) {
                return AndroidSvgCoilDecoder(result.source, options)
            }
            val peek = result.source.source().peek()
            runCatching { peek.request(512L) }
            val probeLen = minOf(512L, peek.buffer.size)
            if (probeLen <= 0L) return null
            val head = peek.buffer.clone().readString(probeLen, Charsets.UTF_8)
            return if (looksLikeSvgXml(head)) {
                AndroidSvgCoilDecoder(result.source, options)
            } else {
                null
            }
        }
    }
}
