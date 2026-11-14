package dev.keycode.app.ui.screens

import android.widget.Toast
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.FileEntry
import dev.keycode.app.data.FilePreviewResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceFilesScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var preview by remember { mutableStateOf<FilePreviewResponse?>(null) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun loadTree(relPath: String) {
        scope.launch {
            loading = true
            errorMsg = null
            preview = null
            val creds = store.currentCreds()
            if (creds == null) {
                loading = false
                errorMsg = "未连接主机"
                return@launch
            }
            runCatching { store.api.listFilesTree(creds, threadId, relPath) }
                .onSuccess {
                    currentPath = it.path
                    entries = it.entries
                }
                .onFailure { errorMsg = it.message ?: "读取目录失败" }
            loading = false
        }
    }

    fun openFile(relPath: String) {
        scope.launch {
            loading = true
            errorMsg = null
            val creds = store.currentCreds() ?: return@launch
            runCatching { store.api.readFilePreview(creds, threadId, relPath) }
                .onSuccess { preview = it }
                .onFailure { Toast.makeText(context, it.message ?: "无法读取文件", Toast.LENGTH_SHORT).show() }
            loading = false
        }
    }

    LaunchedEffect(threadId) {
        loadTree("")
    }

    Scaffold(
        topBar = {
            KeyCodeHeader(
                title = preview?.name ?: "工作区文件",
                subtitle = preview?.relativePath ?: currentPath.ifEmpty { "/ (根目录)" },
                onBack = {
                    when {
                        preview != null -> preview = null
                        currentPath.isNotEmpty() -> loadTree(currentPath.substringBeforeLast('/', ""))
                        else -> onBack()
                    }
                },
                actions = {
                    val tint = LocalKeyCodePalette.current.foreground
                    if (preview != null && !preview!!.content.isNullOrEmpty()) {
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(preview!!.content!!))
                            Toast.makeText(context, "文件内容已复制", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "复制文件内容", tint = tint)
                        }
                    } else {
                        if (currentPath.isNotEmpty()) {
                            IconButton(onClick = { loadTree(currentPath.substringBeforeLast('/', "")) }) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "上一级", tint = tint)
                            }
                        }
                        IconButton(onClick = { loadTree(currentPath) }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = tint)
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                errorMsg != null -> {
                    Text(
                        text = errorMsg!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                preview != null -> {
                    val file = preview!!
                    if (file.isBinary || file.content == null) {
                        Text(
                            text = "二进制文件（${formatBytes(file.sizeBytes)}），暂不支持纯文本预览。",
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (file.truncated) {
                                Text(
                                    text = "文件较大，仅展示前 512 KB 内容",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                            val lines = remember(file.content) { file.content.split('\n') }
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                Column(modifier = Modifier.padding(end = 12.dp)) {
                                    for (idx in lines.indices) {
                                        Text(
                                            text = (idx + 1).toString(),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                lineHeight = 19.sp,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    }
                                }
                                Column {
                                    for (line in lines) {
                                        Text(
                                            text = line.ifEmpty { " " },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                lineHeight = 19.sp,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                entries.isEmpty() -> {
                    Text(
                        text = "当前目录为空",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(entries, key = { it.relativePath }) { entry ->
                            val isDir = entry.kind == "directory"
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = entry.name,
                                        fontWeight = if (isDir) FontWeight.Medium else FontWeight.Normal,
                                    )
                                },
                                trailingContent = if (!isDir) {
                                    {
                                        Text(
                                            text = formatBytes(entry.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else null,
                                leadingContent = {
                                    Icon(
                                        imageVector = if (isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                modifier = Modifier.clickable {
                                    if (isDir) loadTree(entry.relativePath) else openFile(entry.relativePath)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        }
                    }
                }
            }
        }
    }
}


private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
