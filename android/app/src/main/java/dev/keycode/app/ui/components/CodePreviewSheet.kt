package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay

/**
 * 代码预览：聊天里代码块点「预览」打开的全屏阅读器。
 * 支持自动折行切换、行号（仅不折行时显示）、原生选区自由划选与无关闭复制反馈。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodePreviewSheet(
    lang: String,
    code: String,
    initialWrapLines: Boolean = false,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val codeFont = LocalCodeFontFamily.current

    var wrapLines by remember(code, initialWrapLines) { mutableStateOf(initialWrapLines) }
    var copiedRecently by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1600L)
            copiedRecently = false
        }
    }

    val lines = remember(code) { code.lines() }
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    val highlightColors = rememberHighlightColors(palette)
    val highlighted = remember(lang, code, highlightColors) { highlightCode(lang, code, highlightColors) }
    val codeStyle =
        MaterialTheme.typography.bodySmall.copy(
            fontFamily = codeFont,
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
                            fontFamily = codeFont,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    color = palette.mutedText,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            wrapLines = !wrapLines
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.WrapText,
                            contentDescription = if (wrapLines) "取消自动折行" else "自动折行",
                            tint = if (wrapLines) palette.accent else palette.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            copyPlainTextToClipboard(
                                context = context,
                                text = code,
                                label = lang.ifEmpty { "Code" },
                                toastMessage = "代码已复制",
                            )
                            copiedRecently = true
                        },
                    ) {
                        AnimatedContent(
                            targetState = copiedRecently,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "preview-code-copy",
                        ) { copied ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = if (copied) palette.success else palette.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (copied) "已复制" else "复制",
                                    color = if (copied) palette.success else palette.accent,
                                )
                            }
                        }
                    }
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
                var codeLayout by remember(code, wrapLines) { mutableStateOf<TextLayoutResult?>(null) }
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
                            .fillMaxWidth()
                            .verticalScroll(vertical)
                            .padding(vertical = 10.dp),
                ) {
                    if (!wrapLines) {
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
                    }
                    Box(
                        modifier =
                            if (wrapLines) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.horizontalScroll(horizontal)
                            },
                    ) {
                        SelectionContainer {
                            Text(
                                text = highlighted ?: AnnotatedString(code),
                                style = codeStyle,
                                color = palette.codeText,
                                softWrap = wrapLines,
                                onTextLayout = { codeLayout = it },
                                modifier = Modifier.padding(start = if (wrapLines) 12.dp else 10.dp, end = 14.dp),
                            )
                        }
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp))
        }
    }
}
