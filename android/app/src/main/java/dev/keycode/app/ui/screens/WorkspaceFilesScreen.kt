package dev.keycode.app.ui.screens

import android.widget.Toast
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import dev.keycode.app.R
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.KcIcon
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
                    val palette = LocalKeyCodePalette.current
                    val dark = palette.canvas.luminance() < 0.18f
                    var filterQuery by remember(currentPath) { mutableStateOf("") }
                    val filteredEntries = remember(entries, filterQuery) {
                        val q = filterQuery.trim().lowercase()
                        if (q.isEmpty()) entries else entries.filter { it.name.lowercase().contains(q) }
                    }
                    val crumbs = remember(currentPath) {
                        if (currentPath.isBlank()) emptyList() else currentPath.split('/').filter { it.isNotBlank() }
                    }
                    val folderTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
                    val fileTint = if (dark) Color(0xFF94A3B8) else Color(0xFF475569)

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.canvas)
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Search Filter Pill
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KcIcon(resId = R.drawable.ic_kc_search, size = 16.dp, tint = palette.mutedText)
                            Box(modifier = Modifier.weight(1f)) {
                                if (filterQuery.isEmpty()) {
                                    Text("筛选当前目录文件…", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                }
                                BasicTextField(
                                    value = filterQuery,
                                    onValueChange = { filterQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                                    cursorBrush = SolidColor(palette.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (filterQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(palette.mutedText.copy(alpha = 0.18f))
                                        .clickable { filterQuery = "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清除筛选",
                                        tint = palette.secondaryText,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }

                        // Clickable Breadcrumb Pills
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val rootSelected = crumbs.isEmpty()
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (rootSelected) palette.accent.copy(alpha = if (dark) 0.18f else 0.12f) else palette.card)
                                    .border(
                                        0.75.dp,
                                        if (rootSelected) palette.accent.copy(alpha = if (dark) 0.34f else 0.28f) else palette.border,
                                        CircleShape,
                                    )
                                    .clickable { loadTree("") }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "根目录",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (rootSelected) palette.accent else palette.secondaryText,
                                )
                            }
                            crumbs.forEachIndexed { idx, seg ->
                                val targetPath = crumbs.take(idx + 1).joinToString("/")
                                val isLast = idx == crumbs.lastIndex
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isLast) palette.accent.copy(alpha = if (dark) 0.18f else 0.12f) else palette.card)
                                        .border(
                                            0.75.dp,
                                            if (isLast) palette.accent.copy(alpha = if (dark) 0.34f else 0.28f) else palette.border,
                                            CircleShape,
                                        )
                                        .clickable { loadTree(targetPath) }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = seg,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = if (isLast) palette.accent else palette.secondaryText,
                                    )
                                }
                            }
                        }

                        // Grouped Tonal Card List with Semantic Duotone Badges
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border, RoundedCornerShape(20.dp)),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            itemsIndexed(filteredEntries, key = { _, it -> it.relativePath }) { idx, entry ->
                                if (idx > 0) EditorialHairline(startIndent = 54.dp)
                                val isDir = entry.kind == "directory"
                                val badgeTint = if (isDir) folderTint else fileTint
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (isDir) loadTree(entry.relativePath) else openFile(entry.relativePath)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(badgeTint.copy(alpha = if (dark) 0.15f else 0.11f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        KcIcon(
                                            resId = if (isDir) R.drawable.ic_kc_folder else R.drawable.ic_tree_file_read,
                                            size = 15.dp,
                                            tint = badgeTint,
                                        )
                                    }
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isDir) FontWeight.Medium else FontWeight.Normal,
                                        ),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isDir) {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = palette.mutedText.copy(alpha = 0.65f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    } else {
                                        Text(
                                            text = formatBytes(entry.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = palette.mutedText,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.size(8.dp))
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
