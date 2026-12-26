package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThreadMarkdownExportResponse
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.io.File

/**
 * 静墨 · 纸影风格的会话 Markdown 导出弹窗。
 * Hub 渠道优先由 `ConvertTrajectoryToMarkdown` 生成官方完整轨迹 Markdown，其余渠道自动由 daemon 本地整理。
 */
@Composable
fun ThreadMarkdownExportDialog(
    store: KeyCodeStore,
    threadId: String,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val context = LocalContext.current

    var loading by remember(threadId) { mutableStateOf(true) }
    var exported by remember(threadId) { mutableStateOf<ThreadMarkdownExportResponse?>(null) }
    var errorText by remember(threadId) { mutableStateOf<String?>(null) }

    LaunchedEffect(threadId) {
        loading = true
        errorText = null
        val creds = store.currentCreds()
        if (creds == null) {
            errorText = "尚未连接到服务器"
            loading = false
            return@LaunchedEffect
        }
        runCatching {
            store.api.exportThreadMarkdown(creds, threadId)
        }.onSuccess {
            exported = it
            loading = false
        }.onFailure { e ->
            errorText = e.message ?: "导出 Markdown 失败"
            loading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "导出 Markdown",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                exported?.let { res ->
                    val badgeLabel = if (res.source == "hub") "Hub 原生" else "本地整理"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    loading -> {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.foreground,
                            )
                            Text(
                                text = "正在生成会话 Markdown…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                    }
                    errorText != null -> {
                        Text(
                            text = errorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.danger,
                        )
                    }
                    exported != null -> {
                        val res = exported!!
                        val linesCount = remember(res.markdown) {
                            if (res.markdown.isEmpty()) 0 else res.markdown.count { it == '\n' } + 1
                        }
                        val previewSnippet = remember(res.markdown) {
                            if (res.markdown.length > 2400) "${res.markdown.take(2400)}\n\n…（共 ${res.markdown.length} 字）"
                            else res.markdown
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = res.filename.ifBlank { "conversation.md" },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = mono,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$linesCount 行 · ${res.markdown.length} 字",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = mono,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.mutedText,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp, max = 260.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = previewSnippet.ifBlank { "（空内容）" },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = mono),
                                color = palette.secondaryText,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText(res.filename, res.markdown))
                                    Toast.makeText(
                                        context,
                                        "已复制 Markdown（${res.markdown.length} 字）",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("复制全文", style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = {
                                    shareMarkdownFile(context, res.filename.ifBlank { "conversation.md" }, res.markdown)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.foreground,
                                    contentColor = palette.canvas,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.IosShare,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("分享 .md", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = palette.secondaryText)
            }
        },
    )
}

private fun shareMarkdownFile(context: Context, filename: String, markdown: String) {
    runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = filename.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "-").ifBlank { "conversation.md" }
        val target = File(dir, if (safeName.endsWith(".md")) safeName else "$safeName.md")
        target.writeText(markdown, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/markdown"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, target.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 Markdown"))
    }.onFailure { e ->
        Toast.makeText(context, e.message ?: "分享文件失败", Toast.LENGTH_LONG).show()
    }
}
