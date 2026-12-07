package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 代码预览：聊天里代码块点「预览」打开的全屏阅读器。
 *
 * 气泡里受宽度限制只能折行，长代码读起来非常痛苦；这里给行号 +
 * 横向滚动（不折行、保持原始缩进），并允许整段复制。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodePreviewSheet(
    lang: String,
    code: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val lines = remember(code) { code.lines() }
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    val highlightColors = rememberHighlightColors(palette)
    val highlighted = remember(lang, code, highlightColors) { highlightCode(lang, code, highlightColors) }
    val codeStyle =
        MaterialTheme.typography.bodySmall.copy(
            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
        )

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(reveal)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${lang.ifEmpty { "代码" }.uppercase()} · ${lines.size} 行",
                    style =
                        MaterialTheme.typography.labelMedium.copy(
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    color = palette.mutedText,
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        onDismiss()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text("复制", modifier = Modifier.padding(start = 6.dp))
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.codeBackground),
            ) {
                val density = LocalDensity.current
                var codeLayout by remember(code) { mutableStateOf<TextLayoutResult?>(null) }
                val gutterHeightDp = with(density) {
                    val h = codeLayout?.size?.height ?: 0
                    if (h > 0) h.toDp() else (lines.size * 18).dp
                }
                val gutterWidth = when {
                    lines.size < 100 -> 32.dp
                    lines.size < 1000 -> 40.dp
                    else -> 48.dp
                }
                val gutterPaint = remember(palette, density) {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = android.graphics.Paint.Align.RIGHT
                        typeface = android.graphics.Typeface.MONOSPACE
                        textSize = with(density) { 11.sp.toPx() }
                        color = palette.mutedText.copy(alpha = 0.6f).toArgb()
                    }
                }
                Row(
                    modifier =
                        Modifier
                            .verticalScroll(vertical)
                            .padding(vertical = 10.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(gutterWidth)
                                .height(gutterHeightDp)
                                .drawBehind {
                                    val layout = codeLayout ?: return@drawBehind
                                    val rightX = size.width - 8.dp.toPx()
                                    val count = minOf(lines.size, layout.lineCount)
                                    for (i in 0 until count) {
                                        drawContext.canvas.nativeCanvas.drawText(
                                            "${i + 1}",
                                            rightX,
                                            layout.getLineBaseline(i),
                                            gutterPaint,
                                        )
                                    }
                                },
                    )
                    Box(
                        modifier =
                            Modifier
                                .width(1.dp)
                                .height(gutterHeightDp)
                                .background(palette.separator.copy(alpha = 0.45f)),
                    )
                    Box(modifier = Modifier.horizontalScroll(horizontal)) {
                        Text(
                            text = highlighted ?: AnnotatedString(code),
                            style = codeStyle,
                            color = palette.codeText,
                            softWrap = false,
                            onTextLayout = { codeLayout = it },
                            modifier = Modifier.padding(start = 10.dp, end = 14.dp),
                        )
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp))
        }
    }
}
