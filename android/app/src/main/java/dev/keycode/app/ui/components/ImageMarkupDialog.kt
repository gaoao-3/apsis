package dev.keycode.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ═════════════════════════════════════════════════════════════════════════════
// P3-3: 截图圈注编辑器 — 纯几何坐标映射与笔触模型（供单测与绘制共享）
// ═════════════════════════════════════════════════════════════════════════════

enum class MarkupTool(val label: String) {
    RECT("框选"),
    ARROW("箭头"),
    FREEHAND("画笔"),
    MOSAIC("马赛克"),
}

data class NormPoint(val x: Float, val y: Float)

data class MarkupStroke(
    val tool: MarkupTool,
    val colorArgb: Int,
    val strokeWidthRatio: Float = 0.008f,
    val points: List<NormPoint>,
)

data class ImageDisplayRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

object ImageMarkupGeometry {
    /** 将原图等比缩放居中放入画布矩形中，返回屏幕像素坐标。 */
    fun fitImageRect(
        canvasWidth: Float,
        canvasHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): ImageDisplayRect {
        if (canvasWidth <= 0f || canvasHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) {
            return ImageDisplayRect(0f, 0f, 0f, 0f)
        }
        val imgAspect = imageWidth.toFloat() / imageHeight.toFloat()
        val canvasAspect = canvasWidth / canvasHeight
        return if (imgAspect > canvasAspect) {
            val w = canvasWidth
            val h = w / imgAspect
            ImageDisplayRect(0f, (canvasHeight - h) / 2f, w, h)
        } else {
            val h = canvasHeight
            val w = h * imgAspect
            ImageDisplayRect((canvasWidth - w) / 2f, 0f, w, h)
        }
    }

    /** 屏幕坐标 -> 归一化图像坐标 [0..1]。 */
    fun screenToNormalized(px: Float, py: Float, rect: ImageDisplayRect): NormPoint {
        if (rect.width <= 0f || rect.height <= 0f) return NormPoint(0f, 0f)
        val nx = ((px - rect.left) / rect.width).coerceIn(0f, 1f)
        val ny = ((py - rect.top) / rect.height).coerceIn(0f, 1f)
        return NormPoint(nx, ny)
    }

    /** 归一化坐标 -> 图像像素坐标。 */
    fun normalizedToPixel(pt: NormPoint, imageWidth: Int, imageHeight: Int): Pair<Float, Float> {
        return (pt.x.coerceIn(0f, 1f) * imageWidth) to (pt.y.coerceIn(0f, 1f) * imageHeight)
    }

    /** 计算箭头两侧翅端坐标（30° 张角）。 */
    fun computeArrowHead(
        start: Pair<Float, Float>,
        end: Pair<Float, Float>,
        headLen: Float,
    ): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val dx = end.first - start.first
        val dy = end.second - start.second
        val angle = atan2(dy.toDouble(), dx.toDouble())
        val wingAngle = Math.toRadians(28.0)
        val leftX = end.first - headLen * cos(angle - wingAngle).toFloat()
        val leftY = end.second - headLen * sin(angle - wingAngle).toFloat()
        val rightX = end.first - headLen * cos(angle + wingAngle).toFloat()
        val rightY = end.second - headLen * sin(angle + wingAngle).toFloat()
        return (leftX to leftY) to (rightX to rightY)
    }

    /** 为标注后的图片生成规范文件名。 */
    fun annotatedFileName(originalName: String): String {
        val base = originalName.substringBeforeLast('.', originalName).removeSuffix("-annotated")
        return "${base.ifBlank { "screenshot" }}-annotated.png"
    }
}

/** 将所有笔触（红框 / 箭头 / 自由画笔 / 马赛克）烧录到新的 ARGB_8888 Bitmap。 */
fun renderAnnotatedBitmap(source: Bitmap, strokes: List<MarkupStroke>): Bitmap {
    val out = source.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = android.graphics.Canvas(out)
    val w = out.width
    val h = out.height
    val minDim = min(w, h).coerceAtLeast(1)

    for (stroke in strokes) {
        if (stroke.points.isEmpty()) continue
        val strokePx = max(4f, minDim * stroke.strokeWidthRatio)
        when (stroke.tool) {
            MarkupTool.MOSAIC -> {
                val p0 = ImageMarkupGeometry.normalizedToPixel(stroke.points.first(), w, h)
                val p1 = ImageMarkupGeometry.normalizedToPixel(stroke.points.last(), w, h)
                val left = min(p0.first, p1.first).roundToInt().coerceIn(0, w - 1)
                val top = min(p0.second, p1.second).roundToInt().coerceIn(0, h - 1)
                val right = max(p0.first, p1.first).roundToInt().coerceIn(left + 1, w)
                val bottom = max(p0.second, p1.second).roundToInt().coerceIn(top + 1, h)
                val block = max(12, minDim / 34)
                val fillPaint = Paint().apply { style = Paint.Style.FILL }
                var y = top
                while (y < bottom) {
                    var x = left
                    while (x < right) {
                        val sampleX = (x + block / 2).coerceIn(0, w - 1)
                        val sampleY = (y + block / 2).coerceIn(0, h - 1)
                        fillPaint.color = out.getPixel(sampleX, sampleY)
                        canvas.drawRect(
                            x.toFloat(),
                            y.toFloat(),
                            min(x + block, right).toFloat(),
                            min(y + block, bottom).toFloat(),
                            fillPaint,
                        )
                        x += block
                    }
                    y += block
                }
            }

            MarkupTool.RECT -> {
                val p0 = ImageMarkupGeometry.normalizedToPixel(stroke.points.first(), w, h)
                val p1 = ImageMarkupGeometry.normalizedToPixel(stroke.points.last(), w, h)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx
                    strokeJoin = Paint.Join.ROUND
                }
                val rect = RectF(
                    min(p0.first, p1.first),
                    min(p0.second, p1.second),
                    max(p0.first, p1.first),
                    max(p0.second, p1.second),
                )
                canvas.drawRoundRect(rect, strokePx * 0.6f, strokePx * 0.6f, paint)
            }

            MarkupTool.ARROW -> {
                val p0 = ImageMarkupGeometry.normalizedToPixel(stroke.points.first(), w, h)
                val p1 = ImageMarkupGeometry.normalizedToPixel(stroke.points.last(), w, h)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawLine(p0.first, p0.second, p1.first, p1.second, paint)
                val headLen = max(strokePx * 3.8f, minDim * 0.036f)
                val (wingL, wingR) = ImageMarkupGeometry.computeArrowHead(p0, p1, headLen)
                canvas.drawLine(p1.first, p1.second, wingL.first, wingL.second, paint)
                canvas.drawLine(p1.first, p1.second, wingR.first, wingR.second, paint)
            }

            MarkupTool.FREEHAND -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeWidth = strokePx
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val path = android.graphics.Path()
                val first = ImageMarkupGeometry.normalizedToPixel(stroke.points.first(), w, h)
                path.moveTo(first.first, first.second)
                if (stroke.points.size == 1) {
                    canvas.drawCircle(first.first, first.second, strokePx * 0.5f, paint)
                } else {
                    for (i in 1 until stroke.points.size) {
                        val pt = ImageMarkupGeometry.normalizedToPixel(stroke.points[i], w, h)
                        path.lineTo(pt.first, pt.second)
                    }
                    canvas.drawPath(path, paint)
                }
            }
        }
    }
    return out
}

private val MARKUP_SWATCHES = listOf(
    Color(0xFFEF4444), // Red
    Color(0xFFFACC15), // Yellow
    Color(0xFF38BDF8), // Cyan
    Color(0xFF22C55E), // Emerald
)

private val STROKE_PRESETS = listOf(
    "细" to 0.0055f,
    "中" to 0.009f,
    "粗" to 0.014f,
)

@Composable
fun ImageMarkupDialog(
    attachment: AttachmentRef,
    initialBytes: ByteArray?,
    loadAttachmentBytes: suspend () -> ByteArray?,
    onDismiss: () -> Unit,
    onSaveAnnotated: suspend (name: String, mime: String, base64: String, previewBytes: ByteArray) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val dark = palette.canvas.luminance() < 0.25f
    val retro = retroLcdTokens(dark)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember(attachment.id) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(attachment.id) { mutableStateOf(true) }
    var loadError by remember(attachment.id) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    var activeTool by remember { mutableStateOf(MarkupTool.RECT) }
    var selectedColorIndex by remember { mutableIntStateOf(0) }
    var strokeSizeIndex by remember { mutableIntStateOf(1) }

    val strokes = remember(attachment.id) { mutableStateListOf<MarkupStroke>() }
    var activeStroke by remember { mutableStateOf<MarkupStroke?>(null) }
    var canvasWidth by remember { mutableFloatStateOf(0f) }
    var canvasHeight by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(attachment.id, initialBytes) {
        loading = true
        loadError = null
        val bytes = initialBytes ?: runCatching { loadAttachmentBytes() }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            loadError = "无法加载图片内容，请重新选择图片"
            loading = false
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (bmp == null) {
            loadError = "图片格式不受支持"
        } else {
            sourceBitmap = bmp
        }
        loading = false
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !saving),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (isRetro) retro.canvas else Color(0xFF0E1117),
            contentColor = palette.foreground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // 顶部操作栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isRetro) retro.consoleShell else Color(0xFF161B22))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .background(if (isRetro) retro.card else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (isRetro) retro.border else Color.White.copy(alpha = 0.14f), RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .clickable(enabled = !saving) { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = if (isRetro) retro.foreground else Color.White, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "截图圈注",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isRetro) retro.foreground else Color.White,
                        )
                        Text(
                            text = attachment.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isRetro) retro.mutedText else Color.White.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // 撤销
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .background(if (isRetro) retro.card else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (isRetro) retro.border else Color.White.copy(alpha = 0.14f), RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .clickable(enabled = strokes.isNotEmpty() && !saving) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                strokes.removeAt(strokes.lastIndex)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "撤销",
                            tint = (if (isRetro) retro.foreground else Color.White).copy(alpha = if (strokes.isNotEmpty()) 1f else 0.35f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    // 清空
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .background(if (isRetro) retro.card else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (isRetro) retro.border else Color.White.copy(alpha = 0.14f), RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .clickable(enabled = strokes.isNotEmpty() && !saving) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                strokes.clear()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "清空",
                            tint = (if (isRetro) retro.foreground else Color.White).copy(alpha = if (strokes.isNotEmpty()) 1f else 0.35f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    // 完成保存
                    val canSave = sourceBitmap != null && !saving
                    Row(
                        modifier = Modifier
                            .then(
                                if (isRetro) {
                                    Modifier.retroHardBox(
                                        cornerRadius = 5.dp,
                                        backgroundColor = retro.sendYellow,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.5.dp,
                                        shadowOffsetX = 1.5.dp,
                                        shadowOffsetY = 2.dp,
                                        topBevelColor = retro.sendYellowHighlight,
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.accent)
                                },
                            )
                            .clickable(enabled = canSave) {
                                val bmp = sourceBitmap ?: return@clickable
                                saving = true
                                scope.launch {
                                    try {
                                        val encoded = withContext(Dispatchers.Default) {
                                            val merged = if (strokes.isEmpty()) bmp else renderAnnotatedBitmap(bmp, strokes.toList())
                                            val baos = ByteArrayOutputStream()
                                            merged.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                            var rawBytes = baos.toByteArray()
                                            var mime = "image/png"
                                            var name = ImageMarkupGeometry.annotatedFileName(attachment.name)
                                            if (rawBytes.size > 2_400_000) {
                                                val jpgOut = ByteArrayOutputStream()
                                                merged.compress(Bitmap.CompressFormat.JPEG, 92, jpgOut)
                                                rawBytes = jpgOut.toByteArray()
                                                mime = "image/jpeg"
                                                name = name.removeSuffix(".png") + ".jpg"
                                            }
                                            Triple(name, mime, rawBytes)
                                        }
                                        val b64 = Base64.encodeToString(encoded.third, Base64.NO_WRAP)
                                        onSaveAnnotated(encoded.first, encoded.second, b64, encoded.third)
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = if (isRetro) retro.sendYellowInk else palette.onAccent,
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (isRetro) retro.sendYellowInk else palette.onAccent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = if (saving) "合成中" else "应用",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isRetro) retro.sendYellowInk else palette.onAccent,
                        )
                    }
                }

                // 中央画布区
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        loading -> CircularProgressIndicator(color = palette.accent)
                        loadError != null -> Text(
                            text = loadError ?: "加载失败",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.danger,
                        )
                        sourceBitmap != null -> {
                            val bmp = sourceBitmap!!
                            val imgBitmap = remember(bmp) { bmp.asImageBitmap() }
                            val strokeColor = MARKUP_SWATCHES[selectedColorIndex]
                            val strokeRatio = STROKE_PRESETS[strokeSizeIndex].second

                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { size ->
                                        canvasWidth = size.width.toFloat()
                                        canvasHeight = size.height.toFloat()
                                    }
                                    .pointerInput(bmp, activeTool, selectedColorIndex, strokeSizeIndex) {
                                        detectDragGestures(
                                            onDragStart = { startOffset ->
                                                val rect = ImageMarkupGeometry.fitImageRect(
                                                    canvasWidth,
                                                    canvasHeight,
                                                    bmp.width,
                                                    bmp.height,
                                                )
                                                val pt = ImageMarkupGeometry.screenToNormalized(
                                                    startOffset.x,
                                                    startOffset.y,
                                                    rect,
                                                )
                                                activeStroke = MarkupStroke(
                                                    tool = activeTool,
                                                    colorArgb = strokeColor.toArgb(),
                                                    strokeWidthRatio = strokeRatio,
                                                    points = listOf(pt, pt),
                                                )
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val cur = activeStroke ?: return@detectDragGestures
                                                val rect = ImageMarkupGeometry.fitImageRect(
                                                    canvasWidth,
                                                    canvasHeight,
                                                    bmp.width,
                                                    bmp.height,
                                                )
                                                val pt = ImageMarkupGeometry.screenToNormalized(
                                                    change.position.x,
                                                    change.position.y,
                                                    rect,
                                                )
                                                activeStroke = when (cur.tool) {
                                                    MarkupTool.FREEHAND -> cur.copy(points = cur.points + pt)
                                                    else -> cur.copy(points = listOf(cur.points.first(), pt))
                                                }
                                            },
                                            onDragEnd = {
                                                activeStroke?.let { finished ->
                                                    if (finished.points.size >= 2) {
                                                        strokes.add(finished)
                                                    }
                                                }
                                                activeStroke = null
                                            },
                                            onDragCancel = { activeStroke = null },
                                        )
                                    },
                            ) {
                                val rect = ImageMarkupGeometry.fitImageRect(
                                    size.width,
                                    size.height,
                                    bmp.width,
                                    bmp.height,
                                )
                                drawImage(
                                    image = imgBitmap,
                                    dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                                    dstSize = IntSize(
                                        rect.width.roundToInt().coerceAtLeast(1),
                                        rect.height.roundToInt().coerceAtLeast(1),
                                    ),
                                )
                                val allStrokes = buildList {
                                    addAll(strokes)
                                    activeStroke?.let { add(it) }
                                }
                                val minDisplayDim = min(rect.width, rect.height).coerceAtLeast(1f)
                                fun toScreen(pt: NormPoint): Offset =
                                    Offset(rect.left + pt.x * rect.width, rect.top + pt.y * rect.height)

                                for (st in allStrokes) {
                                    if (st.points.isEmpty()) continue
                                    val c = Color(st.colorArgb)
                                    val sw = max(3f, minDisplayDim * st.strokeWidthRatio)
                                    when (st.tool) {
                                        MarkupTool.MOSAIC -> {
                                            val a = toScreen(st.points.first())
                                            val b = toScreen(st.points.last())
                                            val l = min(a.x, b.x)
                                            val t = min(a.y, b.y)
                                            val rw = max(1f, max(a.x, b.x) - l)
                                            val rh = max(1f, max(a.y, b.y) - t)
                                            // 实时马赛克预览格网
                                            val cell = max(10f, minDisplayDim / 30f)
                                            var yy = t
                                            var rowIdx = 0
                                            while (yy < t + rh) {
                                                var xx = l
                                                var colIdx = 0
                                                while (xx < l + rw) {
                                                    val shade = if ((rowIdx + colIdx) % 2 == 0) {
                                                        Color(0xD91F2937)
                                                    } else {
                                                        Color(0xD94B5563)
                                                    }
                                                    drawRect(
                                                        color = shade,
                                                        topLeft = Offset(xx, yy),
                                                        size = Size(min(cell, l + rw - xx), min(cell, t + rh - yy)),
                                                    )
                                                    xx += cell
                                                    colIdx++
                                                }
                                                yy += cell
                                                rowIdx++
                                            }
                                            drawRect(
                                                color = Color.White.copy(alpha = 0.65f),
                                                topLeft = Offset(l, t),
                                                size = Size(rw, rh),
                                                style = Stroke(width = 1.5f),
                                            )
                                        }

                                        MarkupTool.RECT -> {
                                            val a = toScreen(st.points.first())
                                            val b = toScreen(st.points.last())
                                            val l = min(a.x, b.x)
                                            val t = min(a.y, b.y)
                                            drawRect(
                                                color = c,
                                                topLeft = Offset(l, t),
                                                size = Size(max(1f, max(a.x, b.x) - l), max(1f, max(a.y, b.y) - t)),
                                                style = Stroke(width = sw, join = StrokeJoin.Round),
                                            )
                                        }

                                        MarkupTool.ARROW -> {
                                            val a = toScreen(st.points.first())
                                            val b = toScreen(st.points.last())
                                            drawLine(c, a, b, strokeWidth = sw, cap = StrokeCap.Round)
                                            val headLen = max(sw * 3.8f, minDisplayDim * 0.036f)
                                            val (wL, wR) = ImageMarkupGeometry.computeArrowHead(
                                                a.x to a.y,
                                                b.x to b.y,
                                                headLen,
                                            )
                                            drawLine(c, b, Offset(wL.first, wL.second), strokeWidth = sw, cap = StrokeCap.Round)
                                            drawLine(c, b, Offset(wR.first, wR.second), strokeWidth = sw, cap = StrokeCap.Round)
                                        }

                                        MarkupTool.FREEHAND -> {
                                            val path = Path()
                                            val first = toScreen(st.points.first())
                                            path.moveTo(first.x, first.y)
                                            for (i in 1 until st.points.size) {
                                                val p = toScreen(st.points[i])
                                                path.lineTo(p.x, p.y)
                                            }
                                            drawPath(
                                                path = path,
                                                color = c,
                                                style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部工具栏：4 工具 + 4 色板 + 线宽
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isRetro) retro.consoleShell else Color(0xFF161B22))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val tools = listOf(
                            MarkupTool.RECT to Icons.Rounded.CropSquare,
                            MarkupTool.ARROW to Icons.Rounded.NorthEast,
                            MarkupTool.FREEHAND to Icons.Rounded.Draw,
                            MarkupTool.MOSAIC to Icons.Rounded.GridOn,
                        )
                        tools.forEach { (tool, icon) ->
                            val selected = activeTool == tool
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                                    .background(
                                        when {
                                            selected -> palette.accentSoft
                                            isRetro -> retro.card
                                            else -> Color.White.copy(alpha = 0.06f)
                                        },
                                    )
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) palette.accent else (if (isRetro) retro.border else Color.White.copy(alpha = 0.12f)),
                                        shape = RoundedCornerShape(if (isRetro) 5.dp else 10.dp),
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        activeTool = tool
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tool.label,
                                    tint = if (selected) palette.accent else (if (isRetro) retro.foreground else Color.White.copy(alpha = 0.85f)),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.size(4.dp))
                                Text(
                                    text = tool.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) palette.accent else (if (isRetro) retro.foreground else Color.White.copy(alpha = 0.85f)),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // 颜色选择
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            MARKUP_SWATCHES.forEachIndexed { idx, swatch ->
                                val picked = idx == selectedColorIndex
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(
                                            width = if (picked) 2.5.dp else 1.dp,
                                            color = if (picked) Color.White else Color.Black.copy(alpha = 0.35f),
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedColorIndex = idx
                                        },
                                )
                            }
                        }
                        // 线宽选择
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            STROKE_PRESETS.forEachIndexed { idx, (label, _) ->
                                val picked = idx == strokeSizeIndex
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(if (isRetro) 4.dp else 8.dp))
                                        .background(if (picked) palette.accentSoft else Color.Transparent)
                                        .border(
                                            1.dp,
                                            if (picked) palette.accent else (if (isRetro) retro.border else Color.White.copy(alpha = 0.16f)),
                                            RoundedCornerShape(if (isRetro) 4.dp else 8.dp),
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            strokeSizeIndex = idx
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (picked) palette.accent else (if (isRetro) retro.mutedText else Color.White.copy(alpha = 0.7f)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
