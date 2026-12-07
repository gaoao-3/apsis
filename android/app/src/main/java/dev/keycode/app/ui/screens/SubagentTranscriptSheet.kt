package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgySubagentStep
import dev.keycode.app.data.AgySubagentTranscript
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay

/**
 * 子代理的完整对话（只读）。
 *
 * daemon 从 agy 的原生 transcript 里还原步骤；运行中的子代理每 2 秒刷新一次，
 * 结束后自动停止轮询。取不到记录属于常见状态（刚 spawn 或已被清理），不弹错误弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubagentTranscriptSheet(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    title: String?,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var transcript by remember(childId) { mutableStateOf<AgySubagentTranscript?>(null) }
    var error by remember(childId) { mutableStateOf<String?>(null) }
    var loading by remember(childId) { mutableStateOf(true) }

    LaunchedEffect(threadId, childId) {
        while (true) {
            val creds = store.currentCreds()
            if (creds == null) {
                error = "连接已断开"
                loading = false
                break
            }
            runCatching { store.api.fetchAgySubagentTranscript(creds, threadId, childId) }
                .onSuccess {
                    transcript = it
                    error = null
                }.onFailure { error = it.message ?: "读取子代理对话失败" }
            loading = false
            if (transcript?.status == "running" && error == null) {
                delay(2_000)
            } else {
                break
            }
        }
    }

    val listState = rememberLazyListState()
    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🤖 ${title?.takeIf { it.isNotBlank() } ?: "子代理"}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = statusLabel(transcript?.status) + " · " + childId.take(8),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
                if (transcript?.status == "running") {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.mutedText)
                }
            }

            if (loading && transcript == null) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (error != null && transcript == null) {
                EmptyHint(error ?: "")
            } else if (transcript?.steps.isNullOrEmpty()) {
                EmptyHint("子代理还没有输出内容")
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(transcript?.steps.orEmpty()) { step -> SubagentStepRow(step) }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    val palette = LocalKeyCodePalette.current
    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
    }
}

@Composable
private fun SubagentStepRow(step: AgySubagentStep) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(8.dp)
    val (label, tint) =
        when (step.kind) {
            "user" -> "🙋 指令" to palette.accent
            "thinking" -> "💭 思考" to palette.mutedText
            "tool" -> "🛠️ ${toolDisplayName(step.toolName)}" to palette.secondaryText
            else -> "🤖 回复" to palette.foreground
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.groupedCard)
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = tint,
        )
        Text(
            text = step.text,
            style =
                MaterialTheme.typography.bodySmall.copy(
                    fontFamily = if (step.kind == "tool") dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    lineHeight = 18.sp,
                ),
            color = if (step.status == "error") palette.danger else palette.codeText,
        )
    }
}

private fun statusLabel(status: String?): String =
    when (status) {
        "running" -> "运行中"
        "completed" -> "已完成"
        "failed" -> "失败"
        else -> "状态未知"
    }
