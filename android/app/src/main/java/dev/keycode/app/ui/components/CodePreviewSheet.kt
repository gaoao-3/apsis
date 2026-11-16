package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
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
                            fontFamily = FontFamily.Monospace,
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
                Row(
                    modifier =
                        Modifier
                            .verticalScroll(vertical)
                            .padding(vertical = 10.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp)) {
                        for (index in lines.indices) {
                            Text(
                                text = "${index + 1}",
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                    ),
                                color = palette.mutedText,
                            )
                        }
                    }
                    Box(modifier = Modifier.horizontalScroll(horizontal)) {
                        Column(modifier = Modifier.padding(end = 12.dp)) {
                            for (line in lines) {
                                Text(
                                    text = line.ifEmpty { " " },
                                    style =
                                        MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.5.sp,
                                            lineHeight = 17.sp,
                                        ),
                                    color = palette.codeText,
                                )
                            }
                        }
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp))
        }
    }
}
