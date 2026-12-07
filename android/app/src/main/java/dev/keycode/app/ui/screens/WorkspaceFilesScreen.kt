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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.CodeSearchMatch
import dev.keycode.app.data.CodeSearchResponse
import dev.keycode.app.data.FileEntry
import dev.keycode.app.data.FilePreviewResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.retroGridCanvas
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroInputWell
import dev.keycode.app.ui.components.retroLcdScreen
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class WorkspaceFilesMode(val label: String) {
    BROWSE("目录"),
    FIND_FILE("搜文件"),
    GREP_CODE("搜代码"),
}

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

    var mode by remember { mutableStateOf(WorkspaceFilesMode.BROWSE) }
    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var preview by remember { mutableStateOf<FilePreviewResponse?>(null) }
    var previewHighlightLine by remember { mutableStateOf<Int?>(null) }
    var editingPreviewFile by remember { mutableStateOf<FilePreviewResponse?>(null) }
    var loading by remember { mutableStateOf(false) }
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

    LaunchedEffect(threadId) {
        loadTree("")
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
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)
    val folderTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val fileTint = if (dark) Color(0xFF94A3B8) else Color(0xFF475569)

    @Composable
    fun RetroOrIconAction(
        pixelRes: Int,
        fallback: androidx.compose.ui.graphics.vector.ImageVector,
        desc: String,
        onClick: () -> Unit,
    ) {
        if (isRetro) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .size(34.dp)
                    .retroHardBox(
                        cornerRadius = 5.dp,
                        backgroundColor = retro.card,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 1.5.dp,
                        shadowOffsetY = 2.dp,
                        topBevelColor = retro.topBevel,
                    )
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(resId = pixelRes, contentDescription = desc, tint = retro.foreground, size = 15.dp)
            }
        } else {
            IconButton(onClick = onClick) {
                Icon(fallback, contentDescription = desc, tint = palette.foreground)
            }
        }
    }

    Scaffold(
        containerColor = if (isRetro) retro.canvas else palette.canvas,
        topBar = {
            KeyCodeHeader(
                title = preview?.name ?: "工作区文件",
                subtitle = preview?.relativePath ?: when (mode) {
                    WorkspaceFilesMode.BROWSE -> currentPath.ifEmpty { "/ (根目录)" }
                    WorkspaceFilesMode.FIND_FILE -> "全仓路径检索"
                    WorkspaceFilesMode.GREP_CODE -> "全仓代码内容搜索 (rg)"
                },
                onBack = {
                    when {
                        preview != null -> {
                            preview = null
                            previewHighlightLine = null
                        }
                        mode != WorkspaceFilesMode.BROWSE -> mode = WorkspaceFilesMode.BROWSE
                        currentPath.isNotEmpty() -> loadTree(currentPath.substringBeforeLast('/', ""))
                        else -> onBack()
                    }
                },
                actions = {
                    if (preview != null && !preview!!.isBinary && preview!!.content != null) {
                        if (!preview!!.truncated) {
                            RetroOrIconAction(R.drawable.ic_px_file_edit, Icons.Rounded.Edit, "编辑文件") {
                                editingPreviewFile = preview
                            }
                        }
                        if (!preview!!.content.isNullOrEmpty()) {
                            RetroOrIconAction(R.drawable.ic_px_copy, Icons.Rounded.ContentCopy, "复制文件内容") {
                                clipboard.setText(AnnotatedString(preview!!.content!!))
                                Toast.makeText(context, "文件内容已复制", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else if (mode == WorkspaceFilesMode.BROWSE) {
                        if (currentPath.isNotEmpty()) {
                            RetroOrIconAction(R.drawable.ic_px_folder_up, Icons.Rounded.ArrowUpward, "上一级") {
                                loadTree(currentPath.substringBeforeLast('/', ""))
                            }
                        }
                        RetroOrIconAction(R.drawable.ic_px_refresh, Icons.Rounded.Refresh, "刷新") {
                            loadTree(currentPath)
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isRetro) Modifier.retroGridCanvas(dark = dark) else Modifier)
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
                    FileCodePreviewPane(
                        file = preview!!,
                        highlightLine = previewHighlightLine,
                        dark = dark,
                        isRetro = isRetro,
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 3-Mode Mechanical Tab Switcher: 目录 | 搜文件 | 搜代码
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WorkspaceFilesMode.entries.forEach { tab ->
                                val selected = mode == tab
                                val tabBg = when {
                                    isRetro && selected -> retro.sendYellow
                                    isRetro -> retro.card
                                    selected -> palette.accent.copy(alpha = if (dark) 0.22f else 0.14f)
                                    else -> palette.card
                                }
                                val tabFg = when {
                                    isRetro && selected -> retro.sendYellowInk
                                    isRetro -> retro.foreground
                                    selected -> palette.accent
                                    else -> palette.secondaryText
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (isRetro) {
                                                Modifier.retroHardBox(
                                                    cornerRadius = 5.dp,
                                                    backgroundColor = tabBg,
                                                    borderColor = if (selected) retro.hardShadow else retro.border,
                                                    shadowColor = retro.hardShadow,
                                                    borderWidth = 1.5.dp,
                                                    shadowOffsetX = 1.5.dp,
                                                    shadowOffsetY = 2.dp,
                                                    topBevelColor = if (selected) retro.sendYellowHighlight else retro.topBevel,
                                                )
                                            } else {
                                                Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tabBg)
                                                    .border(
                                                        0.75.dp,
                                                        if (selected) palette.accent.copy(alpha = 0.4f) else palette.border,
                                                        RoundedCornerShape(10.dp),
                                                    )
                                            },
                                        )
                                        .clickable { mode = tab }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        val iconRes = when (tab) {
                                            WorkspaceFilesMode.BROWSE -> R.drawable.ic_px_folder
                                            WorkspaceFilesMode.FIND_FILE -> R.drawable.ic_px_search
                                            WorkspaceFilesMode.GREP_CODE -> R.drawable.ic_px_code
                                        }
                                        KcIcon(resId = iconRes, size = 13.dp, tint = tabFg)
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = if (isRetro) codeFont else FontFamily.Default,
                                            ),
                                            color = tabFg,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // Active Search / Filter Input Well
                        val activeQuery = when (mode) {
                            WorkspaceFilesMode.BROWSE -> dirFilterQuery
                            WorkspaceFilesMode.FIND_FILE -> fileSearchQuery
                            WorkspaceFilesMode.GREP_CODE -> codeSearchQuery
                        }
                        val placeholder = when (mode) {
                            WorkspaceFilesMode.BROWSE -> "筛选当前目录文件…"
                            WorkspaceFilesMode.FIND_FILE -> "全局搜索文件名或路径（如 ChatScreen）…"
                            WorkspaceFilesMode.GREP_CODE -> "全局搜索代码内容（支持多文件跳转行号）…"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isRetro) {
                                        Modifier.retroInputWell(dark = dark, cornerRadius = 5.dp)
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KcIcon(resId = R.drawable.ic_kc_search, size = 16.dp, tint = palette.mutedText)
                            Box(modifier = Modifier.weight(1f)) {
                                if (activeQuery.isEmpty()) {
                                    Text(placeholder, style = MaterialTheme.typography.bodySmall, color = palette.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                BasicTextField(
                                    value = activeQuery,
                                    onValueChange = { v ->
                                        when (mode) {
                                            WorkspaceFilesMode.BROWSE -> dirFilterQuery = v
                                            WorkspaceFilesMode.FIND_FILE -> fileSearchQuery = v
                                            WorkspaceFilesMode.GREP_CODE -> codeSearchQuery = v
                                        }
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                        color = palette.foreground,
                                        fontFamily = if (mode == WorkspaceFilesMode.GREP_CODE) codeFont else FontFamily.Default,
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
                                                when {
                                                    active && isRetro -> retro.lcdBg
                                                    active -> palette.accent.copy(alpha = 0.2f)
                                                    else -> palette.cardAlt
                                                },
                                            )
                                            .border(
                                                1.dp,
                                                if (active) (if (isRetro) retro.lcdInk.copy(alpha = 0.7f) else palette.accent) else palette.border,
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
                                            color = when {
                                                active && isRetro -> retro.lcdInk
                                                active -> palette.accent
                                                else -> palette.mutedText
                                            },
                                        )
                                    }
                                }
                                GrepToggle("Aa", caseSensitive) { caseSensitive = !caseSensitive }
                                GrepToggle(".*", useRegex) { useRegex = !useRegex }
                            }
                            if (activeQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(if (isRetro) RoundedCornerShape(4.dp) else CircleShape)
                                        .background(palette.mutedText.copy(alpha = 0.18f))
                                        .clickable {
                                            when (mode) {
                                                WorkspaceFilesMode.BROWSE -> dirFilterQuery = ""
                                                WorkspaceFilesMode.FIND_FILE -> fileSearchQuery = ""
                                                WorkspaceFilesMode.GREP_CODE -> codeSearchQuery = ""
                                            }
                                        },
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

                        // Mode-specific Body
                        when (mode) {
                            WorkspaceFilesMode.BROWSE -> {
                                val filteredEntries = remember(entries, dirFilterQuery) {
                                    val q = dirFilterQuery.trim().lowercase()
                                    if (q.isEmpty()) entries else entries.filter { it.name.lowercase().contains(q) }
                                }
                                val crumbs = remember(currentPath) {
                                    if (currentPath.isBlank()) emptyList() else currentPath.split('/').filter { it.isNotBlank() }
                                }

                                // Breadcrumb strip
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    @Composable
                                    fun CrumbChip(label: String, selected: Boolean, onClick: () -> Unit) {
                                        Box(
                                            modifier = Modifier
                                                .then(
                                                    when {
                                                        isRetro && selected -> Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp, borderWidth = 1.5.dp)
                                                        isRetro -> Modifier.retroHardBox(
                                                            cornerRadius = 5.dp,
                                                            backgroundColor = retro.card,
                                                            borderColor = retro.border,
                                                            shadowColor = retro.hardShadow,
                                                            borderWidth = 1.5.dp,
                                                            shadowOffsetX = 1.5.dp,
                                                            shadowOffsetY = 1.5.dp,
                                                        )
                                                        else -> Modifier
                                                            .clip(CircleShape)
                                                            .background(if (selected) palette.accent.copy(alpha = if (dark) 0.18f else 0.12f) else palette.card)
                                                            .border(
                                                                0.75.dp,
                                                                if (selected) palette.accent.copy(alpha = if (dark) 0.34f else 0.28f) else palette.border,
                                                                CircleShape,
                                                            )
                                                    },
                                                )
                                                .clickable(onClick = onClick)
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    fontFamily = if (isRetro) codeFont else FontFamily.Default,
                                                ),
                                                color = when {
                                                    isRetro && selected -> retro.lcdInk
                                                    isRetro -> palette.secondaryText
                                                    selected -> palette.accent
                                                    else -> palette.secondaryText
                                                },
                                            )
                                        }
                                    }
                                    CrumbChip("根目录", crumbs.isEmpty()) { loadTree("") }
                                    crumbs.forEachIndexed { idx, seg ->
                                        if (isRetro) {
                                            Text("/", style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont), color = palette.mutedText)
                                        }
                                        val targetPath = crumbs.take(idx + 1).joinToString("/")
                                        CrumbChip(seg, idx == crumbs.lastIndex) { loadTree(targetPath) }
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
                                            .then(
                                                if (isRetro) {
                                                    Modifier.retroHardBox(
                                                        cornerRadius = 8.dp,
                                                        backgroundColor = retro.card,
                                                        borderColor = retro.border,
                                                        shadowColor = retro.hardShadow,
                                                        borderWidth = 1.75.dp,
                                                        shadowOffsetX = 2.dp,
                                                        shadowOffsetY = 2.5.dp,
                                                        topBevelColor = retro.topBevel,
                                                    )
                                                } else {
                                                    Modifier
                                                        .clip(RoundedCornerShape(20.dp))
                                                        .background(palette.card)
                                                        .border(0.75.dp, palette.border, RoundedCornerShape(20.dp))
                                                },
                                            ),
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
                                                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 8.dp))
                                                        .background(badgeTint.copy(alpha = if (dark) 0.16f else 0.12f))
                                                        .then(
                                                            if (isRetro) Modifier.border(1.25.dp, retro.border, RoundedCornerShape(5.dp))
                                                            else Modifier,
                                                        ),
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
                                                        fontFamily = if (isRetro && !isDir) codeFont else FontFamily.Default,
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

                            WorkspaceFilesMode.FIND_FILE -> {
                                when {
                                    fileSearchQuery.isBlank() -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text("输入文件名片段（支持 12 层深目录全仓检索）", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                        }
                                    }
                                    fileSearchLoading -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        }
                                    }
                                    fileSearchError != null -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text(fileSearchError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    fileSearchResults.isEmpty() -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text("全仓未找到匹配文件", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                        }
                                    }
                                    else -> {
                                        Text(
                                            text = "■ 找到 ${fileSearchResults.size} 个文件",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                                            color = if (isRetro) retro.lcdInk else palette.accent,
                                        )
                                        LazyColumn(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .then(
                                                    if (isRetro) {
                                                        Modifier.retroHardBox(
                                                            cornerRadius = 8.dp,
                                                            backgroundColor = retro.card,
                                                            borderColor = retro.border,
                                                            shadowColor = retro.hardShadow,
                                                            borderWidth = 1.75.dp,
                                                            shadowOffsetX = 2.dp,
                                                            shadowOffsetY = 2.5.dp,
                                                        )
                                                    } else {
                                                        Modifier
                                                            .clip(RoundedCornerShape(16.dp))
                                                            .background(palette.card)
                                                            .border(0.75.dp, palette.border, RoundedCornerShape(16.dp))
                                                    },
                                                ),
                                            contentPadding = PaddingValues(vertical = 4.dp),
                                        ) {
                                            itemsIndexed(fileSearchResults, key = { _, p -> p }) { idx, relPath ->
                                                if (idx > 0) EditorialHairline(startIndent = 48.dp)
                                                val fileName = relPath.substringAfterLast('/')
                                                val dirPart = relPath.substringBeforeLast('/', "")
                                                val highlightBg = if (isRetro) retro.sendYellow.copy(alpha = 0.28f) else palette.accent.copy(alpha = 0.20f)
                                                val highlightFg = if (isRetro) retro.sendYellow else palette.accent
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { openFile(relPath) }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(fileTint.copy(alpha = 0.14f))
                                                            .then(if (isRetro) Modifier.border(1.dp, retro.border, RoundedCornerShape(5.dp)) else Modifier),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        KcIcon(resId = R.drawable.ic_px_file_code, size = 14.dp, tint = fileTint)
                                                    }
                                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            text = highlightNeedle(fileName, fileSearchQuery.trim(), highlightFg, highlightBg),
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold),
                                                            color = palette.foreground,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        if (dirPart.isNotEmpty()) {
                                                            Text(
                                                                text = highlightNeedle(dirPart, fileSearchQuery.trim(), highlightFg, highlightBg),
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

                            WorkspaceFilesMode.GREP_CODE -> {
                                when {
                                    codeSearchQuery.isBlank() -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text("输入关键字或正则，跨全仓检索代码并直达行号", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                        }
                                    }
                                    codeSearchLoading -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        }
                                    }
                                    codeSearchError != null -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text(codeSearchError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    codeSearchResp == null || codeSearchResp!!.matches.isEmpty() -> {
                                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text("未命中匹配的代码行", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                        }
                                    }
                                    else -> {
                                        val resp = codeSearchResp!!
                                        val grouped = remember(resp.matches) {
                                            resp.matches.groupBy { it.relativePath }.entries.toList()
                                        }
                                        // LCD Status Strip
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (isRetro) Modifier.retroLcdScreen(dark = dark, cornerRadius = 5.dp, borderWidth = 1.5.dp)
                                                    else Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(palette.card)
                                                        .border(0.75.dp, palette.border, RoundedCornerShape(10.dp)),
                                                )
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
                                                color = if (isRetro) retro.lcdInk else palette.accent,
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
                                                    dark = dark,
                                                    isRetro = isRetro,
                                                    onClickMatch = { hit -> openFile(hit.relativePath, highlightLine = hit.line) },
                                                )
                                            }
                                        }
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
}

@Composable
private fun GrepFileResultCard(
    relativePath: String,
    hits: List<CodeSearchMatch>,
    dark: Boolean,
    isRetro: Boolean,
    onClickMatch: (CodeSearchMatch) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val retro = retroLcdTokens(dark)
    val fileName = relativePath.substringAfterLast('/')
    val dirPath = relativePath.substringBeforeLast('/', "")
    val matchBg = if (isRetro) retro.sendYellow.copy(alpha = 0.28f) else palette.accent.copy(alpha = 0.20f)
    val matchFg = if (isRetro) retro.sendYellow else palette.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetro) {
                    Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retro.card,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 1.5.dp,
                        shadowOffsetY = 2.dp,
                        topBevelColor = retro.topBevel,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
                },
            ),
    ) {
        // File header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isRetro) palette.cardAlt else palette.groupedCard.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KcIcon(resId = R.drawable.ic_px_file_code, size = 14.dp, tint = palette.accent)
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
                    .background(if (isRetro) retro.lcdBg else palette.accentSoft)
                    .then(if (isRetro) Modifier.border(1.dp, retro.border, RoundedCornerShape(4.dp)) else Modifier)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "${hits.size}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.Bold, fontSize = 10.5.sp),
                    color = if (isRetro) retro.lcdInk else palette.accent,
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
                    color = if (isRetro) retro.lcdInkMuted else palette.accent,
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
            }
        }
    }
}

@Composable
private fun FileCodePreviewPane(
    file: FilePreviewResponse,
    highlightLine: Int?,
    dark: Boolean,
    isRetro: Boolean,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val retro = retroLcdTokens(dark)

    if (file.isBinary || file.content == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "二进制文件（${formatBytes(file.sizeBytes)}），暂不支持纯文本预览。",
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }

    val lines = remember(file.content) { file.content.split('\n') }
    val listState = rememberLazyListState()
    val sharedHScroll = rememberScrollState()
    val gutterChars = remember(lines.size) { maxOf(3, lines.size.toString().length) }

    LaunchedEffect(file.relativePath, highlightLine) {
        if (highlightLine != null && highlightLine in 1..lines.size) {
            listState.scrollToItem((highlightLine - 4).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isRetro) {
                    Modifier
                        .padding(12.dp)
                        .retroHardBox(
                            cornerRadius = 7.dp,
                            backgroundColor = palette.codeBackground,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.75.dp,
                            shadowOffsetX = 2.dp,
                            shadowOffsetY = 2.5.dp,
                        )
                } else {
                    Modifier
                },
            ),
    ) {
        if (isRetro || file.truncated || highlightLine != null) {
            Text(
                text = buildString {
                    append("■ ")
                    if (file.truncated) {
                        append("前 512 KB · ${lines.size} LINES")
                    } else {
                        append("${file.name} · ${lines.size} LINES · ${formatBytes(file.sizeBytes)}")
                    }
                    if (highlightLine != null) append(" · L$highlightLine")
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = codeFont,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (isRetro) retro.lcdInk else MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isRetro) {
                            Modifier
                                .background(retro.lcdBg)
                                .border(1.dp, retro.border)
                        } else {
                            Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            itemsIndexed(lines) { idx, line ->
                val lineNum = idx + 1
                val isTarget = highlightLine != null && lineNum == highlightLine
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isTarget) {
                                if (isRetro) retro.sendYellow.copy(alpha = if (dark) 0.18f else 0.24f)
                                else palette.accent.copy(alpha = 0.16f)
                            } else {
                                Color.Transparent
                            },
                        )
                        .padding(vertical = 1.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (isTarget) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(19.dp)
                                .background(if (isRetro) retro.sendYellow else palette.accent),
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
                            if (isRetro) retro.sendYellow else palette.accent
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
                        Text(
                            text = line.ifEmpty { " " },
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
