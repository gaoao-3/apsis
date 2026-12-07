package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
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
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 消息长按菜单。
 *
 * 之前长按消息会弹出系统的「翻译 / 全选 / 朗读 / AI 写作」选择工具条，
 * 一大块浮层直接盖在正文上，很难看也不好用。现在长按先给一个自己的
 * 动作面板：复制全文 / 选择文字 / 复制代码块。选「选择文字」才临时打开
 * 系统的文本选择，用完关掉。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageActionSheet(
    subtitle: String,
    onCopyText: () -> Unit,
    onDismiss: () -> Unit,
    onSelectText: (() -> Unit)? = null,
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
                    hint = if (selecting) {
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
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .apsisSheetCard(glassCornerRadius = 13.dp)
                .springPress(targetScale = 0.97f)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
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
