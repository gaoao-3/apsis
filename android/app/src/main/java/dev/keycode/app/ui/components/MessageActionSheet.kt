package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 消息长按菜单。
 *
 * 长按正文已经交给系统选择工具栏（选段 + 复制 / 全选 / 翻译），这个面板是
 * 「整条消息」级别的操作入口：复制全文、复制纯文本、分享到其他应用、
 * 引用追问、从此分叉、复制代码块。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionSheet(
    subtitle: String,
    onCopyText: () -> Unit,
    onDismiss: () -> Unit,
    onSelectText: (() -> Unit)? = null,
    onCopyPlainText: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onCopyCode: (() -> Unit)? = null,
    onQuoteText: (() -> Unit)? = null,
    onForkFromHere: (() -> Unit)? = null,
    selecting: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val reveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(reveal)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "消息操作",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            ActionRow(
                icon = Icons.Rounded.ContentCopy,
                label = "复制全文",
                hint = "Markdown 原样复制",
                onClick = {
                    onCopyText()
                    onDismiss()
                },
            )
            if (onCopyPlainText != null) {
                ActionRow(
                    icon = Icons.Rounded.Notes,
                    label = "复制纯文本",
                    hint = "去掉 Markdown 标记，直接贴进聊天软件",
                    onClick = {
                        onCopyPlainText()
                        onDismiss()
                    },
                )
            }
            if (onShare != null) {
                ActionRow(
                    icon = Icons.Rounded.Share,
                    label = "分享到其他应用",
                    hint = "走系统分享面板（微信 / QQ / 邮件…）",
                    onClick = {
                        onShare()
                        onDismiss()
                    },
                )
            }
            if (onQuoteText != null) {
                ActionRow(
                    icon = Icons.Rounded.FormatQuote,
                    label = "引用追问",
                    hint = "点选段落插入引用块继续追问",
                    onClick = {
                        onQuoteText()
                        onDismiss()
                    },
                )
            }
            if (onForkFromHere != null) {
                ActionRow(
                    icon = Icons.AutoMirrored.Rounded.CallSplit,
                    label = "从此分叉新会话",
                    hint = "保留到此条的上下文并可选创建隔离 Worktree",
                    onClick = {
                        onForkFromHere()
                        onDismiss()
                    },
                )
            }
            if (onSelectText != null) {
                ActionRow(
                    icon = Icons.Rounded.TextFields,
                    label = if (selecting) "关闭文字选择" else "选择文字",
                    hint =
                        if (selecting) {
                            "当前已开启：长按文字可挑选片段"
                        } else {
                            "临时开启系统选择，点一下消息即可退出"
                        },
                    onClick = {
                        onSelectText()
                        onDismiss()
                    },
                )
            }
            if (onCopyCode != null) {
                ActionRow(
                    icon = Icons.Rounded.DataObject,
                    label = "复制代码块",
                    hint = "复制本条消息里的第一段代码",
                    onClick = {
                        onCopyCode()
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    hint: String,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .apsisSheetCard(glassCornerRadius = 13.dp)
                .springPress(targetScale = 0.97f)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }
    }
}

/**
 * 走系统分享面板把纯文本发出去（微信 / QQ / 邮件 / 备忘录…）。
 *
 * 与「复制」互补：复制是给本机粘贴用，分享是直接送到别的 App，省一次切来切去。
 */
fun sharePlainText(
    context: android.content.Context,
    subject: String,
    text: String,
) {
    val body = text.trim()
    if (body.isEmpty()) return
    val intent =
        android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
            putExtra(android.content.Intent.EXTRA_TEXT, body)
        }
    context.startActivity(android.content.Intent.createChooser(intent, "分享到"))
}
