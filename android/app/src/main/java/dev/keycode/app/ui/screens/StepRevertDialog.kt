package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.RevertPreviewResponse
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@Composable
fun StepRevertDialog(
    store: KeyCodeStore,
    threadId: String,
    messageId: String,
    previewText: String,
    onPrefill: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    var conversationOnly by remember(messageId) { mutableStateOf(true) }
    var preview by remember(messageId) { mutableStateOf<RevertPreviewResponse?>(null) }
    var previewLoading by remember(messageId) { mutableStateOf(true) }
    var errorText by remember(messageId) { mutableStateOf<String?>(null) }
    var executing by remember(messageId) { mutableStateOf(false) }

    LaunchedEffect(messageId, conversationOnly) {
        previewLoading = true
        errorText = null
        val creds = store.currentCreds()
        if (creds == null) {
            errorText = "尚未连接到服务器"
            previewLoading = false
            return@LaunchedEffect
        }
        runCatching {
            store.api.previewThreadRevert(creds, threadId, messageId, conversationOnly)
        }.onSuccess {
            preview = it
            previewLoading = false
        }.onFailure { e ->
            errorText = e.message ?: "预览回退失败"
            previewLoading = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!executing) onDismiss() },
        title = {
            Text(
                text = "回退到此步？",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "回退后，此位置之后的对话将从 Antigravity Hub 上下文中移除。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )

                if (previewText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.cardAlt, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "起点：$previewText",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.foreground,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                RevertOptionRow(
                    title = "仅回退对话",
                    subtitle = "撤回之后的对话与工具结果，工作区文件保持原样（推荐）",
                    selected = conversationOnly,
                    enabled = !executing,
                    onSelect = { conversationOnly = true },
                )
                RevertOptionRow(
                    title = "回退对话和文件修改",
                    subtitle = "同时由 Antigravity Hub 还原或删除该步之后的文件改动",
                    selected = !conversationOnly,
                    enabled = !executing,
                    onSelect = { conversationOnly = false },
                )

                when {
                    previewLoading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("正在分析回退范围…", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                        }
                    }
                    errorText != null -> {
                        Text(
                            text = errorText ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    preview != null -> {
                        val p = preview!!
                        Text(
                            text = "将撤回 ${p.messagesToRemove} 条消息",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        if (!conversationOnly) {
                            if (p.affectedFiles.isEmpty()) {
                                Text(
                                    text = "此位置之后无检测到的文件改动",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                )
                            } else {
                                Text(
                                    text = "涉及 ${p.affectedFiles.size} 个文件：",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                                p.affectedFiles.take(8).forEach { f ->
                                    val tag = if (f.actionType == "CODE_REVERT_ACTION_TYPE_DELETE") "[删除]" else "[还原]"
                                    Text(
                                        text = "$tag ${f.path.substringAfterLast('/')}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (tag == "[删除]") MaterialTheme.colorScheme.error else palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (p.affectedFiles.size > 8) {
                                    Text("…以及其余 ${p.affectedFiles.size - 8} 个文件", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                                }
                            }
                        }
                        if (p.prefillText != null) {
                            Text(
                                text = "确认后原话会自动填回输入框，可直接修改重发。",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !executing && !previewLoading && errorText == null,
                onClick = {
                    executing = true
                    scope.launch {
                        val creds = store.currentCreds()
                        if (creds == null) {
                            errorText = "尚未连接到服务器"
                            executing = false
                            return@launch
                        }
                        runCatching {
                            store.api.revertThreadToStep(creds, threadId, messageId, conversationOnly)
                        }.onSuccess { res ->
                            res.prefillText?.takeIf { it.isNotBlank() }?.let { onPrefill(it) }
                            onDismiss()
                            store.refreshBootstrap()
                            store.openThread(threadId)
                        }.onFailure { e ->
                            errorText = e.message ?: "步骤回退失败"
                            executing = false
                        }
                    }
                },
            ) {
                Text(if (executing) "回退中…" else "确认回退")
            }
        },
        dismissButton = {
            TextButton(enabled = !executing, onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun RevertOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) palette.accentSoft else palette.cardAlt, shape)
            .border(1.dp, if (selected) palette.accent else palette.border, shape)
            .clickable(enabled = enabled) { onSelect() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .border(1.5.dp, if (selected) palette.accent else palette.mutedText, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(palette.accent, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
        }
    }
}
