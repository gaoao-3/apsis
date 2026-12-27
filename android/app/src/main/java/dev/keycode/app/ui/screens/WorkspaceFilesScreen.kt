package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import java.util.Locale
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.CodeSearchMatch
import dev.keycode.app.data.CodeSearchResponse
import dev.keycode.app.data.DeviceDownloadManager
import dev.keycode.app.data.FileEntry
import dev.keycode.app.data.FilePreviewResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.formatDownloadSize
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.isThemePackArchiveName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class WorkspaceFilesMode(val label: String) {
    BROWSE("目录"),
    FIND_FILE("搜文件"),
    GREP_CODE("搜代码"),
}

/**
 * Wave P8-3：将工作区文件路径或 Grep 命中代码行无损拼接到当前会话输入框草稿中。
 */
internal fun buildFileReferenceDraft(
    existingDraft: String,
    relativePath: String,
    lineNumber: Int? = null,
    snippet: String? = null,
): String {
    val cleanPath = relativePath.trim().removePrefix("/")
    val ref = if (lineNumber != null && lineNumber > 0) "@$cleanPath:L$lineNumber" else "@$cleanPath"
    val cleanSnippet = snippet?.trim()?.takeIf { it.isNotEmpty() }?.take(140)
    val addition = if (cleanSnippet != null) "$ref (`$cleanSnippet`)" else ref
    val prev = existingDraft.trimEnd()
    return when {
        prev.isEmpty() -> "$addition "
        prev.endsWith("\n") -> "$prev$addition "
        else -> "$prev\n$addition "
    }
}

/**
 * Wave P9-3：解析跳转行号输入（兼容 "42"、"L42"、":42"），并校验在 1..totalLines 范围内。
 */
internal fun parseJumpLineNumber(raw: String, totalLines: Int): Int? {
    if (totalLines <= 0) return null
    val clean = raw.trim().removePrefix(":").removePrefix("L").removePrefix("l").trim()
    val parsed = clean.toIntOrNull() ?: return null
    return parsed.takeIf { it in 1..totalLines }
}

/**
 * Wave P10-2：校验新建文件/目录相对路径名（拦截空白、..、.git 与空字节）。
 */
internal fun validateWorkspaceEntryName(raw: String): String? {
    val clean = raw.replace('\\', '/').trim().trim('/')
    if (clean.isEmpty()) return null
    val segs = clean.split('/').filter { it.isNotEmpty() }
    if (segs.isEmpty()) return null
    if (segs.any { it == "." || it == ".." || it == ".git" || it.contains('\u0000') }) return null
    return segs.joinToString("/")
}

/**
 * Wave P10-2：将当前目录与新建条目名安全拼接为工作区相对路径。
 */
internal fun joinWorkspacePath(parentDir: String, entryName: String): String {
    val dir = parentDir.replace('\\', '/').trim().trim('/')
    val name = entryName.replace('\\', '/').trim().trim('/')
    return if (dir.isEmpty()) name else "$dir/$name"
}

/**
 * Wave P11-2：校验重命名/移动的目标相对路径（合法、非原路径、不将目录移入自身）。
 */
internal fun validateWorkspaceRenameTarget(fromPath: String, toRaw: String): String? {
    val cleanFrom = validateWorkspaceEntryName(fromPath) ?: return null
    val cleanTo = validateWorkspaceEntryName(toRaw) ?: return null
    if (cleanFrom == cleanTo) return null
    if (cleanTo.startsWith("$cleanFrom/")) return null
    return cleanTo
}

/**
 * Wave P11-3：在代码行列表中大小写无关检索匹配关键词的 0-based 行索引列表。
 */
internal fun findMatchingCodeLineIndices(lines: List<String>, query: String): List<Int> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    val result = ArrayList<Int>()
    lines.forEachIndexed { idx, line ->
        if (line.contains(needle, ignoreCase = true)) {
            result.add(idx)
        }
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceFilesScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
    embeddedInInspector: Boolean = false,
    requestedFilePath: String? = null,
    requestedFileSeq: Int = 0,
    modifiedPaths: Set<String> = emptySet(),
    onJumpToDiff: ((String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(WorkspaceFilesMode.BROWSE) }
    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var preview by remember { mutableStateOf<FilePreviewResponse?>(null) }
    var showCreateEntryDialog by remember { mutableStateOf(false) }
    var createEntryKind by remember { mutableStateOf("file") }
    var createEntryName by remember { mutableStateOf("") }
    var creatingEntry by remember { mutableStateOf(false) }
    var pendingDeletePath by remember { mutableStateOf<String?>(null) }
    var deletingEntry by remember { mutableStateOf(false) }
    var pendingRenameFromPath by remember { mutableStateOf<String?>(null) }
    var renameTargetInput by remember { mutableStateOf("") }
    var renamingEntry by remember { mutableStateOf(false) }

    fun quoteFileToChat(relativePath: String, lineNumber: Int? = null, snippet: String? = null) {
        val nextDraft = buildFileReferenceDraft(
            existingDraft = store.getThreadDraft(threadId),
            relativePath = relativePath,
            lineNumber = lineNumber,
            snippet = snippet,
        )
        store.injectThreadDraft(threadId, nextDraft)
        val badge = if (lineNumber != null && lineNumber > 0) "@$relativePath:L$lineNumber" else "@$relativePath"
        Toast.makeText(context, "已引用到对话输入框：$badge", Toast.LENGTH_SHORT).show()
        onBack()
    }
    var previewHighlightLine by remember { mutableStateOf<Int?>(null) }
    var editingPreviewFile by remember { mutableStateOf<FilePreviewResponse?>(null) }
    var loading by remember { mutableStateOf(false) }
    var downloadingFile by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // 目录筛选 & 全局搜文件 / 搜代码状态
    var dirFilterQuery by remember(currentPath) { mutableStateOf("") }
    var fileSearchQuery by remember { mutableStateOf("") }
    var fileSearchResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var fileSearchLoading by remember { mutableStateOf(false) }
    var fileSearchError by remember { mutableStateOf<String?>(null) }

    var codeSearchQuery by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(false) }
    var useRegex by remember { mutableStateOf(false) }
    var codeSearchResp by remember { mutableStateOf<CodeSearchResponse?>(null) }
    var codeSearchLoading by remember { mutableStateOf(false) }
    var codeSearchError by remember { mutableStateOf<String?>(null) }

    fun loadTree(relPath: String) {
        scope.launch {
            loading = true
            errorMsg = null
            preview = null
            previewHighlightLine = null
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

    fun openFile(relPath: String, highlightLine: Int? = null) {
        scope.launch {
            loading = true
            errorMsg = null
            val creds = store.currentCreds()
            if (creds == null) {
                loading = false
                return@launch
            }
            runCatching { store.api.readFilePreview(creds, threadId, relPath) }
                .onSuccess {
                    preview = it
                    previewHighlightLine = highlightLine
                }
                .onFailure { Toast.makeText(context, it.message ?: "无法读取文件", Toast.LENGTH_SHORT).show() }
            loading = false
        }
    }

    fun savePreviewFileToDownloads(file: FilePreviewResponse) {
        if (downloadingFile) return
        val creds = store.currentCreds()
        if (creds == null) {
            Toast.makeText(context, "未连接主机", Toast.LENGTH_SHORT).show()
            return
        }
        downloadingFile = true
        scope.launch {
            runCatching {
                val bytes = store.api.downloadWorkspaceFileBytes(creds, threadId, file.relativePath)
                DeviceDownloadManager.saveToDownloads(context, file.name, bytes, "").getOrThrow()
            }.onSuccess { saved ->
                Toast.makeText(context, "已保存到 ${saved.displayLocation}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "下载失败", Toast.LENGTH_SHORT).show()
            }
            downloadingFile = false
        }
    }

    fun sharePreviewFile(file: FilePreviewResponse) {
        if (downloadingFile) return
        val creds = store.currentCreds()
        if (creds == null) {
            Toast.makeText(context, "未连接主机", Toast.LENGTH_SHORT).show()
            return
        }
        downloadingFile = true
        scope.launch {
            runCatching {
                val bytes = store.api.downloadWorkspaceFileBytes(creds, threadId, file.relativePath)
                DeviceDownloadManager.shareFile(context, file.name, bytes, "")
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "分享失败", Toast.LENGTH_SHORT).show()
            }
            downloadingFile = false
        }
    }

    fun importPreviewThemePack(file: FilePreviewResponse) {
        if (downloadingFile) return
        val creds = store.currentCreds()
        if (creds == null) {
            Toast.makeText(context, "未连接主机", Toast.LENGTH_SHORT).show()
            return
        }
        downloadingFile = true
        scope.launch {
            runCatching {
                val bytes = store.api.downloadWorkspaceFileBytes(creds, threadId, file.relativePath)
                val pack = ThemePackRepository.importFromBytes(context, bytes).getOrThrow()
                store.prefs.activateThemePack(
                    packId = pack.id,
                    suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                )
                pack
            }.onSuccess { pack ->
                Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入主题包失败", Toast.LENGTH_SHORT).show()
            }
            downloadingFile = false
        }
    }

    LaunchedEffect(threadId) {
        loadTree("")
    }

    LaunchedEffect(requestedFilePath, requestedFileSeq) {
        val target = requestedFilePath?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        if (requestedFileSeq > 0) {
            openFile(target)
        }
    }

    val handleStepBack: () -> Unit = {
        when {
            preview != null -> {
                preview = null
                previewHighlightLine = null
            }
            mode != WorkspaceFilesMode.BROWSE -> mode = WorkspaceFilesMode.BROWSE
            currentPath.isNotEmpty() -> loadTree(currentPath.substringBeforeLast('/', ""))
            else -> onBack()
        }
    }

    if (embeddedInInspector) {
        BackHandler(enabled = preview != null || mode != WorkspaceFilesMode.BROWSE || currentPath.isNotEmpty()) {
            handleStepBack()
        }
    }

    // 全局搜文件（防抖 220ms）
    LaunchedEffect(mode, fileSearchQuery, threadId) {
        if (mode != WorkspaceFilesMode.FIND_FILE) return@LaunchedEffect
        val q = fileSearchQuery.trim()
        if (q.isEmpty()) {
            fileSearchResults = emptyList()
            fileSearchError = null
            fileSearchLoading = false
            return@LaunchedEffect
        }
        delay(220)
        val creds = store.currentCreds()
        if (creds == null) {
            fileSearchError = "未连接主机"
            return@LaunchedEffect
        }
        fileSearchLoading = true
        fileSearchError = null
        runCatching { store.api.searchWorkspaceFiles(creds, threadId, q) }
            .onSuccess { fileSearchResults = it }
            .onFailure { fileSearchError = it.message ?: "搜索文件失败" }
        fileSearchLoading = false
    }

    // 全局搜代码内容（防抖 300ms）
    LaunchedEffect(mode, codeSearchQuery, caseSensitive, useRegex, threadId) {
        if (mode != WorkspaceFilesMode.GREP_CODE) return@LaunchedEffect
        val q = codeSearchQuery.trim()
        if (q.isEmpty()) {
            codeSearchResp = null
            codeSearchError = null
            codeSearchLoading = false
            return@LaunchedEffect
        }
        delay(300)
        val creds = store.currentCreds()
        if (creds == null) {
            codeSearchError = "未连接主机"
            return@LaunchedEffect
        }
        codeSearchLoading = true
        codeSearchError = null
        runCatching {
            store.api.searchWorkspaceContent(
                creds = creds,
                threadId = threadId,
                query = q,
                caseSensitive = caseSensitive,
                regex = useRegex,
                limit = 80,
            )
        }
            .onSuccess { codeSearchResp = it }
            .onFailure { codeSearchError = it.message ?: "代码搜索失败" }
        codeSearchLoading = false
    }

    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val folderTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val fileTint = if (dark) Color(0xFF94A3B8) else Color(0xFF475569)

    Scaffold(
        containerColor = palette.canvas,
        topBar = {
            if (!embeddedInInspector) {
                KeyCodeHeader(
                    title = preview?.name ?: "工作区文件",
                    subtitle = preview?.relativePath ?: when (mode) {
                        WorkspaceFilesMode.BROWSE -> currentPath.ifEmpty { "/ (根目录)" }
                        WorkspaceFilesMode.FIND_FILE -> "全仓路径检索"
                        WorkspaceFilesMode.GREP_CODE -> "全仓代码内容搜索 (rg)"
                    },
                    onBack = handleStepBack,
                    actions = {
                        if (preview != null) {
                            val curPreview = preview!!
                            IconButton(
                                onClick = { quoteFileToChat(curPreview.relativePath, previewHighlightLine) },
                            ) {
                                Icon(Icons.Rounded.AddComment, contentDescription = "引用到对话", tint = palette.accent)
                            }
                            IconButton(
                                enabled = !downloadingFile,
                                onClick = { savePreviewFileToDownloads(curPreview) },
                            ) {
                                if (downloadingFile) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.accent,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = "保存到下载", tint = palette.foreground)
                                }
                            }
                            if (!curPreview.isBinary && curPreview.content != null) {
                                if (!curPreview.truncated) {
                                    IconButton(onClick = { editingPreviewFile = curPreview }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "编辑文件", tint = palette.foreground)
                                    }
                                }
                                if (!curPreview.content.isNullOrEmpty()) {
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(curPreview.content))
                                            Toast.makeText(context, "文件内容已复制", Toast.LENGTH_SHORT).show()
                                        },
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制文件内容", tint = palette.foreground)
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    pendingRenameFromPath = curPreview.relativePath
                                    renameTargetInput = curPreview.relativePath
                                },
                            ) {
                                Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "重命名或移动", tint = palette.foreground)
                            }
                            IconButton(
                                onClick = { pendingDeletePath = curPreview.relativePath },
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除文件", tint = palette.danger)
                            }
                        } else if (mode == WorkspaceFilesMode.BROWSE) {
                            if (currentPath.isNotEmpty()) {
                                IconButton(onClick = { loadTree(currentPath.substringBeforeLast('/', "")) }) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "上一级", tint = palette.foreground)
                                }
                            }
                            IconButton(onClick = { loadTree(currentPath) }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.foreground)
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            if (embeddedInInspector && (preview != null || (mode == WorkspaceFilesMode.BROWSE && currentPath.isNotEmpty()))) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(onClick = handleStepBack, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (preview != null) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.ArrowUpward,
                            contentDescription = if (preview != null) "返回文件列表" else "上一级目录",
                            tint = palette.foreground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = preview?.relativePath ?: "/$currentPath",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val curPreview = preview
                    if (curPreview != null) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.accentSoft)
                                .clickable { quoteFileToChat(curPreview.relativePath, previewHighlightLine) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddComment,
                                contentDescription = "引用到对话",
                                tint = palette.accent,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "引用",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                        if (onJumpToDiff != null && curPreview.relativePath in modifiedPaths) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.accentSoft)
                                    .clickable { onJumpToDiff(curPreview.relativePath) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Difference,
                                    contentDescription = "查看差异",
                                    tint = palette.accent,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "看 Diff",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
                                )
                            }
                        }
                        if (!curPreview.isBinary && curPreview.content != null && !curPreview.truncated) {
                            IconButton(onClick = { editingPreviewFile = curPreview }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = "编辑文件", tint = palette.foreground, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (!curPreview.content.isNullOrEmpty()) {
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(curPreview.content))
                                    Toast.makeText(context, "文件内容已复制", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "复制", tint = palette.foreground, modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(
                            onClick = {
                                pendingRenameFromPath = curPreview.relativePath
                                renameTargetInput = curPreview.relativePath
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "重命名或移动", tint = palette.foreground, modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { pendingDeletePath = curPreview.relativePath },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除文件", tint = palette.danger, modifier = Modifier.size(16.dp))
                        }
                    } else {
                        IconButton(onClick = { loadTree(currentPath) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.foreground, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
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
                    val curPreview = preview!!
                    FileCodePreviewPane(
                        file = curPreview,
                        highlightLine = previewHighlightLine,
                        downloading = downloadingFile,
                        onDownload = { savePreviewFileToDownloads(curPreview) },
                        onShare = { sharePreviewFile(curPreview) },
                        onQuoteLine = { lineNum, lineText ->
                            quoteFileToChat(curPreview.relativePath, lineNum, lineText)
                        },
                        onCopyLine = { lineNum, lineText ->
                            clipboard.setText(AnnotatedString(lineText))
                            Toast.makeText(context, "已复制第 $lineNum 行", Toast.LENGTH_SHORT).show()
                        },
                        onImportThemePack = if (isThemePackArchiveName(curPreview.name)) {
                            { importPreviewThemePack(curPreview) }
                        } else {
                            null
                        },
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 3-Mode Tab Switcher: 目录 | 搜文件 | 搜代码
                        WorkspaceFilesModeTabBar(
                            mode = mode,
                            onSelectMode = { mode = it },
                        )

                        // Active Search / Filter Input Well
                        val activeQuery = when (mode) {
                            WorkspaceFilesMode.BROWSE -> dirFilterQuery
                            WorkspaceFilesMode.FIND_FILE -> fileSearchQuery
                            WorkspaceFilesMode.GREP_CODE -> codeSearchQuery
                        }
                        WorkspaceFilesSearchWell(
                            mode = mode,
                            query = activeQuery,
                            onQueryChange = { v ->
                                when (mode) {
                                    WorkspaceFilesMode.BROWSE -> dirFilterQuery = v
                                    WorkspaceFilesMode.FIND_FILE -> fileSearchQuery = v
                                    WorkspaceFilesMode.GREP_CODE -> codeSearchQuery = v
                                }
                            },
                            caseSensitive = caseSensitive,
                            onToggleCaseSensitive = { caseSensitive = !caseSensitive },
                            useRegex = useRegex,
                            onToggleUseRegex = { useRegex = !useRegex },
                        )

                        // Mode-specific Body
                        val tabBodyMod = Modifier.weight(1f).fillMaxWidth()
                        when (mode) {
                            WorkspaceFilesMode.BROWSE -> {
                                WorkspaceBrowseTabContent(
                                    currentPath = currentPath,
                                    entries = entries,
                                    dirFilterQuery = dirFilterQuery,
                                    folderTint = folderTint,
                                    fileTint = fileTint,
                                    onLoadTree = ::loadTree,
                                    onOpenFile = { openFile(it) },
                                    onOpenCreateEntry = {
                                        createEntryKind = "file"
                                        createEntryName = ""
                                        showCreateEntryDialog = true
                                    },
                                    onRequestRenameEntry = { entry ->
                                        pendingRenameFromPath = entry.relativePath
                                        renameTargetInput = entry.relativePath
                                    },
                                    modifier = tabBodyMod,
                                )
                            }

                            WorkspaceFilesMode.FIND_FILE -> {
                                WorkspaceFindFileTabContent(
                                    query = fileSearchQuery,
                                    loading = fileSearchLoading,
                                    error = fileSearchError,
                                    results = fileSearchResults,
                                    fileTint = fileTint,
                                    onOpenFile = { openFile(it) },
                                    modifier = tabBodyMod,
                                )
                            }

                            WorkspaceFilesMode.GREP_CODE -> {
                                WorkspaceGrepCodeTabContent(
                                    query = codeSearchQuery,
                                    loading = codeSearchLoading,
                                    error = codeSearchError,
                                    resp = codeSearchResp,
                                    onOpenMatch = { hit -> openFile(hit.relativePath, highlightLine = hit.line) },
                                    onQuoteMatch = { hit -> quoteFileToChat(hit.relativePath, hit.line, hit.lineText) },
                                    modifier = tabBodyMod,
                                )
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                    }
                }
            }
            }
        }
    }

    editingPreviewFile?.let { targetFile ->
        dev.keycode.app.ui.components.QuickEditFileDialog(
            file = targetFile,
            onSave = { newContent, expectedSha256 ->
                val creds = store.currentCreds()
                    ?: return@QuickEditFileDialog Result.failure(IllegalStateException("未连接宿主机"))
                runCatching {
                    val saved = store.api.writeWorkspaceFile(
                        creds = creds,
                        threadId = threadId,
                        relPath = targetFile.relativePath,
                        content = newContent,
                        expectedSha256 = expectedSha256,
                    )
                    val refreshed = targetFile.copy(
                        content = newContent,
                        sizeBytes = saved.sizeBytes.toLong(),
                        sha256 = saved.sha256,
                    )
                    preview = refreshed
                    refreshed
                }
            },
            onDismiss = { editingPreviewFile = null },
        )
    }

    if (showCreateEntryDialog) {
        val validName = validateWorkspaceEntryName(createEntryName)
        AlertDialog(
            onDismissRequest = { if (!creatingEntry) showCreateEntryDialog = false },
            title = { Text(if (createEntryKind == "directory") "新建文件夹" else "新建文件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf("file" to "文件", "directory" to "文件夹").forEach { (k, lbl) ->
                            val selected = createEntryKind == k
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) palette.card else Color.Transparent)
                                    .clickable(enabled = !creatingEntry) { createEntryKind = k }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) palette.accent else palette.secondaryText,
                                )
                            }
                        }
                    }
                    Text(
                        text = "所在目录：/${currentPath.ifEmpty { "（根目录）" }}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                    )
                    OutlinedTextField(
                        value = createEntryName,
                        onValueChange = { createEntryName = it },
                        enabled = !creatingEntry,
                        singleLine = true,
                        label = { Text(if (createEntryKind == "directory") "目录名（支持多级）" else "文件名（支持子路径）") },
                        placeholder = { Text(if (createEntryKind == "directory") "例如 notes/drafts" else "例如 notes.md") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !creatingEntry && validName != null,
                    onClick = {
                        val safeName = validName ?: return@Button
                        val creds = store.currentCreds() ?: return@Button
                        val fullRel = joinWorkspacePath(currentPath, safeName)
                        creatingEntry = true
                        scope.launch {
                            runCatching {
                                store.api.createWorkspaceEntry(
                                    creds = creds,
                                    threadId = threadId,
                                    relPath = fullRel,
                                    kind = createEntryKind,
                                )
                            }.onSuccess { res ->
                                showCreateEntryDialog = false
                                Toast.makeText(
                                    context,
                                    if (res.kind == "directory") "已创建目录 ${res.relativePath}" else "已创建文件 ${res.relativePath}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                loadTree(currentPath)
                                if (res.kind == "file") {
                                    openFile(res.relativePath)
                                }
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "创建失败", Toast.LENGTH_LONG).show()
                            }
                            creatingEntry = false
                        }
                    },
                ) {
                    Text(if (creatingEntry) "创建中…" else "创建")
                }
            },
            dismissButton = {
                TextButton(enabled = !creatingEntry, onClick = { showCreateEntryDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    pendingDeletePath?.let { targetPath ->
        AlertDialog(
            onDismissRequest = { if (!deletingEntry) pendingDeletePath = null },
            title = { Text("删除工作区文件") },
            text = {
                Text(
                    text = "确认永久删除「$targetPath」？此操作会直接移除宿主机工作区内的该文件且不可撤销。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    enabled = !deletingEntry,
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        deletingEntry = true
                        scope.launch {
                            runCatching {
                                store.api.deleteWorkspaceEntry(creds, threadId, targetPath)
                            }.onSuccess {
                                pendingDeletePath = null
                                if (preview?.relativePath == targetPath) {
                                    preview = null
                                    previewHighlightLine = null
                                }
                                Toast.makeText(context, "已删除 $targetPath", Toast.LENGTH_SHORT).show()
                                loadTree(currentPath)
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "删除失败", Toast.LENGTH_LONG).show()
                            }
                            deletingEntry = false
                        }
                    },
                ) {
                    Text(if (deletingEntry) "删除中…" else "确认删除")
                }
            },
            dismissButton = {
                TextButton(enabled = !deletingEntry, onClick = { pendingDeletePath = null }) {
                    Text("取消")
                }
            },
        )
    }

    pendingRenameFromPath?.let { fromPath ->
        val validTarget = validateWorkspaceRenameTarget(fromPath, renameTargetInput)
        AlertDialog(
            onDismissRequest = { if (!renamingEntry) pendingRenameFromPath = null },
            title = { Text("重命名或移动") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "原路径：$fromPath",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                    )
                    OutlinedTextField(
                        value = renameTargetInput,
                        onValueChange = { renameTargetInput = it },
                        enabled = !renamingEntry,
                        singleLine = true,
                        label = { Text("新相对路径（可含目录）") },
                        placeholder = { Text("例如 docs/new-name.md") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !renamingEntry && validTarget != null,
                    onClick = {
                        val safeTo = validTarget ?: return@Button
                        val creds = store.currentCreds() ?: return@Button
                        renamingEntry = true
                        scope.launch {
                            runCatching {
                                store.api.renameWorkspaceEntry(creds, threadId, fromPath, safeTo)
                            }.onSuccess { res ->
                                pendingRenameFromPath = null
                                if (preview?.relativePath == fromPath) {
                                    preview = preview?.copy(
                                        relativePath = res.toPath,
                                        name = res.toPath.substringAfterLast('/'),
                                    )
                                }
                                Toast.makeText(context, "已重命名为 ${res.toPath}", Toast.LENGTH_SHORT).show()
                                loadTree(currentPath)
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "重命名失败", Toast.LENGTH_LONG).show()
                            }
                            renamingEntry = false
                        }
                    },
                ) {
                    Text(if (renamingEntry) "保存中…" else "确认重命名")
                }
            },
            dismissButton = {
                TextButton(enabled = !renamingEntry, onClick = { pendingRenameFromPath = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun WorkspaceFilesModeTabBar(
    mode: WorkspaceFilesMode,
    onSelectMode: (WorkspaceFilesMode) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WorkspaceFilesMode.entries.forEach { tab ->
            val selected = mode == tab
            val tabBg = if (selected) palette.accent.copy(alpha = if (dark) 0.22f else 0.14f) else palette.card
            val tabFg = if (selected) palette.accent else palette.secondaryText
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tabBg)
                    .border(
                        0.75.dp,
                        if (selected) palette.accent.copy(alpha = 0.4f) else palette.border,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onSelectMode(tab) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val iconRes = when (tab) {
                        WorkspaceFilesMode.BROWSE -> R.drawable.ic_kc_folder
                        WorkspaceFilesMode.FIND_FILE -> R.drawable.ic_kc_search
                        WorkspaceFilesMode.GREP_CODE -> R.drawable.ic_kc_file_code
                    }
                    KcIcon(resId = iconRes, size = 13.dp, tint = tabFg)
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = tabFg,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceFilesSearchWell(
    mode: WorkspaceFilesMode,
    query: String,
    onQueryChange: (String) -> Unit,
    caseSensitive: Boolean,
    onToggleCaseSensitive: () -> Unit,
    useRegex: Boolean,
    onToggleUseRegex: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val placeholder = when (mode) {
        WorkspaceFilesMode.BROWSE -> "筛选当前目录文件…"
        WorkspaceFilesMode.FIND_FILE -> "全局搜索文件名或路径（如 ChatScreen）…"
        WorkspaceFilesMode.GREP_CODE -> "全局搜索代码内容（支持多文件跳转行号）…"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KcIcon(resId = R.drawable.ic_kc_search, size = 16.dp, tint = palette.mutedText)
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodySmall, color = palette.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    color = palette.foreground,
                    fontFamily = if (mode == WorkspaceFilesMode.GREP_CODE) codeFont else MaterialTheme.typography.bodySmall.fontFamily,
                ),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (mode == WorkspaceFilesMode.GREP_CODE) {
            @Composable
            fun GrepToggle(label: String, active: Boolean, onToggle: () -> Unit) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (active) palette.accent.copy(alpha = 0.2f) else palette.cardAlt,
                        )
                        .border(
                            1.dp,
                            if (active) palette.accent else palette.border,
                            RoundedCornerShape(4.dp),
                        )
                        .clickable(onClick = onToggle)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        ),
                        color = if (active) palette.accent else palette.mutedText,
                    )
                }
            }
            GrepToggle("Aa", caseSensitive, onToggleCaseSensitive)
            GrepToggle(".*", useRegex, onToggleUseRegex)
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(palette.mutedText.copy(alpha = 0.18f))
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清除",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceBrowseTabContent(
    currentPath: String,
    entries: List<FileEntry>,
    dirFilterQuery: String,
    folderTint: Color,
    fileTint: Color,
    onLoadTree: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenCreateEntry: (() -> Unit)? = null,
    onRequestRenameEntry: ((FileEntry) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val dark = palette.canvas.luminance() < 0.18f
    val filteredEntries = remember(entries, dirFilterQuery) {
        val q = dirFilterQuery.trim().lowercase()
        if (q.isEmpty()) entries else entries.filter { it.name.lowercase().contains(q) }
    }
    val crumbs = remember(currentPath) {
        if (currentPath.isBlank()) emptyList() else currentPath.split('/').filter { it.isNotBlank() }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Breadcrumb strip + pinned "+ 新建" action
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                @Composable
                fun CrumbChip(label: String, selected: Boolean, onClick: () -> Unit) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.accent.copy(alpha = if (dark) 0.18f else 0.12f) else palette.card)
                            .border(
                                0.75.dp,
                                if (selected) palette.accent.copy(alpha = if (dark) 0.34f else 0.28f) else palette.border,
                                CircleShape,
                            )
                            .clickable(onClick = onClick)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) palette.accent else palette.secondaryText,
                        )
                    }
                }
                CrumbChip("根目录", crumbs.isEmpty()) { onLoadTree("") }
                crumbs.forEachIndexed { idx, seg ->
                    val targetPath = crumbs.take(idx + 1).joinToString("/")
                    CrumbChip(seg, idx == crumbs.lastIndex) { onLoadTree(targetPath) }
                }
            }
            if (onOpenCreateEntry != null) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .border(0.75.dp, palette.accent.copy(alpha = 0.45f), CircleShape)
                        .clickable(onClick = onOpenCreateEntry)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建文件或文件夹", tint = palette.accent, modifier = Modifier.size(13.dp))
                    Text(
                        text = "新建",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                        maxLines = 1,
                    )
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (entries.isEmpty()) "当前目录为空" else "无匹配项（可切到「搜文件」或「搜代码」查全仓）",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        } else {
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
                            .combinedClickable(
                                onClick = {
                                    if (isDir) onLoadTree(entry.relativePath) else onOpenFile(entry.relativePath)
                                },
                                onLongClick = { onRequestRenameEntry?.invoke(entry) },
                            )
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(badgeTint.copy(alpha = if (dark) 0.16f else 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            KcIcon(
                                resId = if (isDir) R.drawable.ic_kc_folder else R.drawable.ic_kc_file_code,
                                size = 15.dp,
                                tint = badgeTint,
                            )
                        }
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isDir) FontWeight.SemiBold else FontWeight.Normal,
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
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                color = palette.mutedText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceFindFileTabContent(
    query: String,
    loading: Boolean,
    error: String?,
    results: List<String>,
    fileTint: Color,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            query.isBlank() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("输入文件名片段（支持 12 层深目录全仓检索）", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            }
            loading -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
            error != null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            results.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("全仓未找到匹配文件", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            }
            else -> {
                Text(
                    text = "■ 找到 ${results.size} 个文件",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                    color = palette.accent,
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border, RoundedCornerShape(16.dp)),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    itemsIndexed(results, key = { _, p -> p }) { idx, relPath ->
                        if (idx > 0) EditorialHairline(startIndent = 48.dp)
                        val fileName = relPath.substringAfterLast('/')
                        val dirPart = relPath.substringBeforeLast('/', "")
                        val highlightBg = palette.accent.copy(alpha = 0.20f)
                        val highlightFg = palette.accent
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenFile(relPath) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(fileTint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(resId = R.drawable.ic_kc_file_code, size = 14.dp, tint = fileTint)
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = highlightNeedle(fileName, query.trim(), highlightFg, highlightBg),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (dirPart.isNotEmpty()) {
                                    Text(
                                        text = highlightNeedle(dirPart, query.trim(), highlightFg, highlightBg),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceGrepCodeTabContent(
    query: String,
    loading: Boolean,
    error: String?,
    resp: CodeSearchResponse?,
    onOpenMatch: (CodeSearchMatch) -> Unit,
    onQuoteMatch: (CodeSearchMatch) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            query.isBlank() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("输入关键字或正则，跨全仓检索代码并直达行号", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            }
            loading -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
            error != null -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            resp == null || resp.matches.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("未命中匹配的代码行", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            }
            else -> {
                val grouped = remember(resp.matches) {
                    resp.matches.groupBy { it.relativePath }.entries.toList()
                }
                // Status Strip
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = buildString {
                            append("■ 命中 ${resp.matches.size} 处")
                            if (resp.truncated) append("+")
                            append(" · ${grouped.size} 个文件 · ${resp.engine} · ${resp.durationMs}ms")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(grouped, key = { _, e -> e.key }) { _, (relPath, hits) ->
                        GrepFileResultCard(
                            relativePath = relPath,
                            hits = hits,
                            onClickMatch = onOpenMatch,
                            onQuoteMatch = onQuoteMatch,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GrepFileResultCard(
    relativePath: String,
    hits: List<CodeSearchMatch>,
    onClickMatch: (CodeSearchMatch) -> Unit,
    onQuoteMatch: (CodeSearchMatch) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val fileName = relativePath.substringAfterLast('/')
    val dirPath = relativePath.substringBeforeLast('/', "")
    val matchBg = palette.accent.copy(alpha = 0.20f)
    val matchFg = palette.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .border(0.75.dp, palette.border, RoundedCornerShape(14.dp)),
    ) {
        // File header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.groupedCard.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KcIcon(resId = R.drawable.ic_kc_file_code, size = 14.dp, tint = palette.accent)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dirPath.isNotEmpty()) {
                    Text(
                        text = dirPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "${hits.size}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold, fontSize = 10.5.sp),
                    color = palette.accent,
                )
            }
        }

        // Individual line matches
        hits.forEachIndexed { idx, hit ->
            if (idx > 0) EditorialHairline(startIndent = 12.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onClickMatch(hit) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "L${hit.line}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = codeFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                    ),
                    color = palette.accent,
                    modifier = Modifier.padding(top = 1.dp),
                )
                val trimmedLine = hit.lineText.trimStart()
                Text(
                    text = highlightNeedle(trimmedLine, hit.matchText, matchFg, matchBg),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = codeFont,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onQuoteMatch(hit) },
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = "引用该行到对话",
                        tint = palette.accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FileCodePreviewPane(
    file: FilePreviewResponse,
    highlightLine: Int?,
    downloading: Boolean,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onQuoteLine: ((lineNumber: Int, lineText: String) -> Unit)? = null,
    onCopyLine: ((lineNumber: Int, lineText: String) -> Unit)? = null,
    onImportThemePack: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current

    if (file.isBinary || file.content == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.card)
                    .border(0.75.dp, palette.border, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = codeFont,
                    ),
                    color = palette.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatDownloadSize(file.sizeBytes)} · 二进制文件，暂不支持纯文本预览",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (onImportThemePack != null) {
                    Button(
                        enabled = !downloading,
                        onClick = onImportThemePack,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (downloading) "处理中…" else "一键导入并启用主题包", fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        enabled = !downloading,
                        onClick = onDownload,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (downloading) "下载中…" else "保存到下载", color = palette.foreground)
                    }
                    TextButton(
                        enabled = !downloading,
                        onClick = onShare,
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("系统分享", color = palette.accent)
                    }
                }
            }
        }
        return
    }

    val lines = remember(file.content) { file.content.split('\n') }
    val listState = rememberLazyListState()
    val sharedHScroll = rememberScrollState()
    val gutterChars = remember(lines.size) { maxOf(3, lines.size.toString().length) }
    val previewScope = rememberCoroutineScope()
    var activeLine by remember(file.relativePath, highlightLine) { mutableStateOf(highlightLine) }
    var showJumpLineDialog by remember(file.relativePath) { mutableStateOf(false) }
    var showFindBar by remember(file.relativePath) { mutableStateOf(false) }
    var findQuery by remember(file.relativePath) { mutableStateOf("") }
    val matchLineIndices = remember(lines, findQuery) { findMatchingCodeLineIndices(lines, findQuery) }
    var activeMatchPos by remember(file.relativePath, findQuery) { mutableStateOf(0) }

    LaunchedEffect(file.relativePath, highlightLine) {
        if (highlightLine != null && highlightLine in 1..lines.size) {
            listState.scrollToItem((highlightLine - 4).coerceAtLeast(0))
        }
    }

    LaunchedEffect(matchLineIndices, activeMatchPos, showFindBar) {
        if (showFindBar && matchLineIndices.isNotEmpty()) {
            val clamped = activeMatchPos.coerceIn(0, matchLineIndices.lastIndex)
            val lineIdx = matchLineIndices[clamped]
            activeLine = lineIdx + 1
            listState.scrollToItem((lineIdx - 3).coerceAtLeast(0))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.well.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = buildString {
                    append(if (file.truncated) "前 512 KB · " else "")
                    append("${lines.size} 行 · ${formatBytes(file.sizeBytes)}")
                    if (activeLine != null) append(" · L$activeLine")
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = codeFont,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "查找",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = codeFont,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (showFindBar) palette.onAccent else palette.secondaryText,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (showFindBar) palette.accent else palette.card)
                    .border(0.75.dp, if (showFindBar) palette.accent else palette.hairline, CircleShape)
                    .clickable {
                        showFindBar = !showFindBar
                        if (!showFindBar) findQuery = ""
                    }
                    .padding(horizontal = 9.dp, vertical = 2.dp),
            )
            Text(
                text = "跳行",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = codeFont,
                    fontWeight = FontWeight.Bold,
                ),
                color = palette.accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.accentSoft)
                    .clickable { showJumpLineDialog = true }
                    .padding(horizontal = 9.dp, vertical = 2.dp),
            )
        }

        // Wave P11-3: 页内关键词查找与上下跳转栏
        if (showFindBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.card)
                    .border(0.6.dp, palette.hairline)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(15.dp))
                BasicTextField(
                    value = findQuery,
                    onValueChange = {
                        findQuery = it
                        activeMatchPos = 0
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground, fontFamily = codeFont),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (findQuery.isEmpty()) {
                            Text("页内查找关键词…", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        }
                        inner()
                    },
                )
                if (findQuery.isNotBlank()) {
                    val countText = if (matchLineIndices.isEmpty()) "0/0" else "${activeMatchPos.coerceIn(0, matchLineIndices.lastIndex) + 1}/${matchLineIndices.size}"
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold),
                        color = if (matchLineIndices.isEmpty()) palette.danger else palette.accent,
                    )
                    IconButton(
                        enabled = matchLineIndices.isNotEmpty(),
                        onClick = {
                            if (matchLineIndices.isNotEmpty()) {
                                activeMatchPos = if (activeMatchPos <= 0) matchLineIndices.lastIndex else activeMatchPos - 1
                            }
                        },
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上一处", tint = palette.foreground, modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        enabled = matchLineIndices.isNotEmpty(),
                        onClick = {
                            if (matchLineIndices.isNotEmpty()) {
                                activeMatchPos = (activeMatchPos + 1) % matchLineIndices.size
                            }
                        },
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下一处", tint = palette.foreground, modifier = Modifier.size(17.dp))
                    }
                }
                IconButton(
                    onClick = {
                        showFindBar = false
                        findQuery = ""
                    },
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭查找", tint = palette.mutedText, modifier = Modifier.size(15.dp))
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = if (activeLine != null) 72.dp else 12.dp),
        ) {
            itemsIndexed(lines) { idx, line ->
                val lineNum = idx + 1
                val isTarget = activeLine != null && lineNum == activeLine
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isTarget) palette.accent.copy(alpha = 0.16f) else Color.Transparent,
                        )
                        .clickable {
                            activeLine = if (activeLine == lineNum) null else lineNum
                        }
                        .padding(vertical = 1.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (isTarget) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(19.dp)
                                .background(palette.accent),
                        )
                    } else {
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        text = lineNum.toString().padStart(gutterChars, ' '),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = codeFont,
                            fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Normal,
                            lineHeight = 19.sp,
                        ),
                        color = if (isTarget) {
                            palette.accent
                        } else {
                            palette.mutedText.copy(alpha = 0.72f)
                        },
                        modifier = Modifier.padding(start = 8.dp, end = 10.dp),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(sharedHScroll)
                            .padding(end = 12.dp),
                    ) {
                        val renderedLine = if (showFindBar && findQuery.isNotBlank()) {
                            highlightNeedle(
                                text = line.ifEmpty { " " },
                                needle = findQuery.trim(),
                                fg = palette.accent,
                                bg = palette.accent.copy(alpha = 0.24f),
                            )
                        } else {
                            AnnotatedString(line.ifEmpty { " " })
                        }
                        Text(
                            text = renderedLine,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = codeFont,
                                lineHeight = 19.sp,
                                fontFeatureSettings = "calt, liga",
                            ),
                            color = palette.foreground,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    // Wave P9-3: 点击任意代码行后底部浮出快捷引用/复制栏
    val selectedNum = activeLine
    if (selectedNum != null && selectedNum in 1..lines.size && (onQuoteLine != null || onCopyLine != null)) {
        val selectedText = lines[selectedNum - 1]
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.card.copy(alpha = 0.96f))
                .border(0.75.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "L$selectedNum",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                color = palette.accent,
            )
            if (onQuoteLine != null) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .clickable { onQuoteLine(selectedNum, selectedText) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.AddComment, contentDescription = null, tint = palette.accent, modifier = Modifier.size(13.dp))
                    Text(
                        text = "引用此行",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                    )
                }
            }
            if (onCopyLine != null) {
                Text(
                    text = "复制",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.foreground,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.well)
                        .clickable { onCopyLine(selectedNum, selectedText) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "取消选中行",
                tint = palette.mutedText,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { activeLine = null },
            )
        }
    }
    } // end Box

    if (showJumpLineDialog) {
        var lineInput by remember(showJumpLineDialog) { mutableStateOf(activeLine?.toString().orEmpty()) }
        val parsedLine = parseJumpLineNumber(lineInput, lines.size)
        AlertDialog(
            onDismissRequest = { showJumpLineDialog = false },
            title = { Text("跳转到指定行") },
            text = {
                OutlinedTextField(
                    value = lineInput,
                    onValueChange = { lineInput = it },
                    singleLine = true,
                    label = { Text("行号 (1–${lines.size})") },
                    placeholder = { Text("例如 42 或 L42") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = parsedLine != null,
                    onClick = {
                        val target = parsedLine ?: return@Button
                        showJumpLineDialog = false
                        activeLine = target
                        previewScope.launch {
                            listState.animateScrollToItem((target - 4).coerceAtLeast(0))
                        }
                    },
                ) { Text("跳转") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpLineDialog = false }) { Text("取消") }
            },
        )
    }
}

private fun highlightNeedle(
    text: String,
    needle: String,
    fg: Color,
    bg: Color,
): AnnotatedString {
    if (needle.isBlank()) return AnnotatedString(text)
    val idx = text.lowercase().indexOf(needle.lowercase())
    if (idx < 0) return AnnotatedString(text)
    val end = (idx + needle.length).coerceAtMost(text.length)
    return buildAnnotatedString {
        append(text.substring(0, idx))
        pushStyle(SpanStyle(color = fg, background = bg, fontWeight = FontWeight.Bold))
        append(text.substring(idx, end))
        pop()
        if (end < text.length) append(text.substring(end))
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
