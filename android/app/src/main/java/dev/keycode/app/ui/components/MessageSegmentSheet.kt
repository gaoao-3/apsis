package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 「部分选中」的自研选区面板。
 *
 * 不用系统选择工具栏的原因：Compose 的 SelectionContainer 不把选区文本交出来，
 * 于是复制只能走系统自带的那一条（拿不到我们剔除隐藏注释、降级纯文本的逻辑）。
 * 这里把消息切成段落/句子，点哪几块就复制哪几块，全程用我们自己的清洗管线。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageSegmentSheet(
    segments: List<String>,
    onDismiss: () -> Unit,
    onCopy: (List<String>) -> Unit,
    onCopyPlain: (List<String>) -> Unit,
    onQuote: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selected by remember(segments) { mutableStateOf<Set<Int>>(emptySet()) }

    val picked = segments.filterIndexed { index, _ -> selected.contains(index) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "选择片段 · ${picked.size}/${segments.size}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = if (selected.size == segments.size) "清除" else "全选",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        modifier =
                            Modifier.clickable {
                                selected = if (selected.size == segments.size) emptySet() else segments.indices.toSet()
                            },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(segments) { index, segment ->
                    val isOn = selected.contains(index)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isOn) palette.accent.copy(alpha = 0.14f) else palette.groupedCard)
                                .clickable {
                                    selected =
                                        if (isOn) {
                                            selected - index
                                        } else {
                                            selected + index
                                        }
                                }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = if (isOn) palette.accent else palette.mutedText.copy(alpha = 0.35f),
                            modifier = Modifier.size(18.dp).padding(top = 2.dp),
                        )
                        Text(
                            text = segment,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOn) palette.foreground else palette.mutedText,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SegmentButton("复制", enabled = picked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    onCopy(picked)
                }
                SegmentButton("纯文本", enabled = picked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    onCopyPlain(picked)
                }
                if (onQuote != null) {
                    SegmentButton("引用", enabled = picked.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        onQuote(MessageSegments.join(picked))
                    }
                }
            }
        }
    }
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
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (enabled) palette.accent.copy(alpha = 0.16f) else palette.groupedCard)
                .clickable(enabled = enabled) { onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) palette.accent else palette.mutedText.copy(alpha = 0.5f),
        )
    }
}
