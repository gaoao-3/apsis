package dev.keycode.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AttachmentRef
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

/**
 * 附件预览：点附件 chip 打开，展示类型 / 大小 / 远端路径。
 *
 * 文件本体在主机上，手机端没法直接渲染图片缩略图，所以这里给的是
 * 「这份附件是什么、多大、在哪」 + 一键复制路径，够用来核对。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentPreviewSheet(
    attachment: AttachmentRef,
    onDismiss: () -> Unit,
    onCopyPath: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current

    val isImage = attachment.mimeType.startsWith("image/", ignoreCase = true)
    val icon =
        when {
            isImage -> Icons.Rounded.Image
            attachment.mimeType.contains("pdf", ignoreCase = true) -> Icons.Rounded.Description
            attachment.mimeType.startsWith("text/", ignoreCase = true) -> Icons.Rounded.Description
            else -> Icons.Rounded.InsertDriveFile
        }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(reveal)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    )
                    Text(
                        text =
                            buildString {
                                append(attachment.mimeType.ifBlank { "未知类型" })
                                if (attachment.sizeBytes > 0) append(" · ${formatBytes(attachment.sizeBytes)}")
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            }

            if (attachment.path.isNotBlank()) {
                Text(
                    text = attachment.path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                    color = palette.secondaryText,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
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

internal fun formatBytes(bytes: Long): String =
    when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
