package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 「部分选中 / 分段选择」面板：
 * - 「按段点选」：区分正文 / 标题 / 列表 / 引用 / 代码 / 表格，真正分离「复制 Markdown」与「复制纯文本」；
 * - 「自由选字」：原生 SelectionContainer 拖动选区，可精准复制任意词语、变量、URL 或局部片段。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageSegmentSheet(
    rawMarkdown: String,
    segments: List<MessageSegmentItem>,
    onDismiss: () -> Unit,
    onCopyMarkdown: (List<MessageSegmentItem>) -> Unit,
    onCopyPlain: (List<MessageSegmentItem>) -> Unit,
    onQuote: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember(rawMarkdown) { mutableIntStateOf(0) } // 0 = 按段点选, 1 = 自由选字
    var freeViewMode by remember(rawMarkdown) { mutableIntStateOf(0) } // 0 = 渲染视图, 1 = 纯文本
    var selected by remember(segments) { mutableStateOf<Set<Int>>(emptySet()) }

    val picked = segments.filterIndexed { index, _ -> selected.contains(index) }
    val plainFull = remember(rawMarkdown) { MarkdownPlainText.convert(rawMarkdown) }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + mode switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (mode == 0) "选择片段 · ${picked.size}/${segments.size}" else "自由选字复制",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                if (mode == 0) {
                    Text(
                        text = if (selected.size == segments.size && segments.isNotEmpty()) "清除" else "全选",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = segments.isNotEmpty()) {
                                    selected = if (selected.size == segments.size) emptySet() else segments.indices.toSet()
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            // 2-tab mode toggle: 按段点选 | 自由选字
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardAlt)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("按段点选", "自由选字").forEachIndexed { idx, label ->
                    val active = mode == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) palette.card else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { mode = idx }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (active) palette.accent else palette.secondaryText,
                        )
                    }
                }
            }

            if (mode == 0) {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(segments) { index, segment ->
                        val isOn = selected.contains(index)
                        val isMono = segment.kind == SegmentKind.CODE || segment.kind == SegmentKind.TABLE
                        val kindLabel = segmentKindLabel(segment.kind, segment.metaLabel)
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when {
                                            isOn -> palette.accent.copy(alpha = 0.14f)
                                            isMono -> palette.codeBackground
                                            else -> palette.groupedCard
                                        },
                                    )
                                    .border(
                                        width = if (isOn) 1.dp else 0.6.dp,
                                        color = if (isOn) palette.accent.copy(alpha = 0.65f) else palette.separator.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable {
                                        selected =
                                            if (isOn) selected - index else selected + index
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (isOn) palette.accent else palette.mutedText.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp).padding(top = 2.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = kindLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                    ),
                                    color = if (isOn || isMono) palette.accent else palette.mutedText,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (isOn) palette.accentSoft else palette.cardAlt,
                                        )
                                        .padding(horizontal = 7.dp, vertical = 1.dp),
                                )
                                Text(
                                    text = segment.displayText,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = if (isMono) codeFont else MaterialTheme.typography.bodySmall.fontFamily,
                                        lineHeight = 18.sp,
                                    ),
                                    color = if (isOn) palette.foreground else if (isMono) palette.codeText else palette.secondaryText,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SegmentButton("复制 Markdown", enabled = picked.isNotEmpty(), modifier = Modifier.weight(1.15f)) {
                        onCopyMarkdown(picked)
                    }
                    SegmentButton("复制纯文本", enabled = picked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        onCopyPlain(picked)
                    }
                    if (onQuote != null) {
                        SegmentButton("引用", enabled = picked.isNotEmpty(), modifier = Modifier.weight(0.72f)) {
                            onQuote(MessageSegments.joinMarkdown(picked))
                        }
                    }
                }
            } else {
                // Free character selection mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "长按文字拖动选区即可精准复制",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("渲染视图", "纯文本").forEachIndexed { idx, label ->
                            val active = freeViewMode == idx
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (active) palette.onAccentSoft else palette.secondaryText,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (active) palette.accentSoft else palette.cardAlt)
                                    .clickable { freeViewMode = idx }
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 440.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.groupedCard)
                        .border(0.75.dp, palette.separator.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    if (freeViewMode == 0) {
                        MarkdownView(
                            text = rawMarkdown,
                            wrapCode = true,
                            selectable = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                text = plainFull,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                color = palette.foreground,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SegmentButton("复制 Markdown", enabled = rawMarkdown.isNotBlank(), modifier = Modifier.weight(1.1f)) {
                        copyPlainTextToClipboard(context, rawMarkdown, toastMessage = "已复制 Markdown")
                        onDismiss()
                    }
                    SegmentButton("复制纯文本", enabled = plainFull.isNotBlank(), modifier = Modifier.weight(1f)) {
                        copyPlainTextToClipboard(context, plainFull, toastMessage = "纯文本已复制")
                        onDismiss()
                    }
                }
            }
        }
    }
}

private fun segmentKindLabel(kind: SegmentKind, metaLabel: String): String =
    when (kind) {
        SegmentKind.CODE -> if (metaLabel.isNotBlank()) "代码 · $metaLabel" else "代码"
        SegmentKind.TABLE -> metaLabel.ifBlank { "表格" }
        SegmentKind.HEADING -> "标题"
        SegmentKind.QUOTE -> "引用"
        SegmentKind.LIST -> "列表"
        SegmentKind.PROSE -> "正文"
    }

@Composable
private fun SegmentButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier =
            modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (enabled) palette.accent.copy(alpha = 0.16f) else palette.groupedCard)
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) palette.accent else palette.mutedText.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}
