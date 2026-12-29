package dev.keycode.app.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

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
    initialMode: Int = 0,
    onDismiss: () -> Unit,
    onCopyMarkdown: (List<MessageSegmentItem>) -> Unit,
    onCopyPlain: (List<MessageSegmentItem>) -> Unit,
    onQuote: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val codeFont = LocalCodeFontFamily.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember(rawMarkdown, initialMode) { mutableIntStateOf(initialMode.coerceIn(0, 1)) } // 0 = 按段点选, 1 = 自由选字
    var freeViewMode by remember(rawMarkdown) { mutableIntStateOf(0) } // 0 = 渲染视图, 1 = 纯文本
    var selected by remember(segments) { mutableStateOf<Set<Int>>(emptySet()) }
    var copiedSegmentIndex by remember(segments) { mutableStateOf<Int?>(null) }

    LaunchedEffect(copiedSegmentIndex) {
        if (copiedSegmentIndex != null) {
            delay(1400L)
            copiedSegmentIndex = null
        }
    }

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
                            val justCopied = copiedSegmentIndex == index
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (justCopied) palette.success.copy(alpha = 0.16f) else palette.cardAlt.copy(alpha = 0.72f))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val copyText = if (segment.kind == SegmentKind.CODE) segment.displayText else segment.rawMarkdown
                                        val copyLabel = if (segment.kind == SegmentKind.CODE) "已复制代码" else "已复制该段"
                                        copyPlainTextToClipboard(
                                            context,
                                            copyText,
                                            label = if (segment.kind == SegmentKind.CODE) "Code" else "Segment",
                                            toastMessage = copyLabel,
                                        )
                                        copiedSegmentIndex = index
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (justCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = if (justCopied) "已复制" else "一键复制此段",
                                    tint = if (justCopied) palette.success else palette.mutedText,
                                    modifier = Modifier.size(14.dp),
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

                var selectionToolbarState by remember(rawMarkdown, freeViewMode) {
                    mutableStateOf<SelectionToolbarRequest?>(null)
                }
                val customToolbar = remember(context) {
                    object : TextToolbar {
                        override var status: TextToolbarStatus = TextToolbarStatus.Hidden
                            private set

                        override fun showMenu(
                            rect: Rect,
                            onCopyRequested: (() -> Unit)?,
                            onPasteRequested: (() -> Unit)?,
                            onCutRequested: (() -> Unit)?,
                            onSelectAllRequested: (() -> Unit)?,
                        ) {
                            if (onCopyRequested == null && onSelectAllRequested == null) {
                                hide()
                                return
                            }
                            status = TextToolbarStatus.Shown
                            selectionToolbarState = SelectionToolbarRequest(
                                rect = rect,
                                onCopyRequested = onCopyRequested,
                                onSelectAllRequested = onSelectAllRequested,
                            )
                        }

                        override fun hide() {
                            status = TextToolbarStatus.Hidden
                            selectionToolbarState = null
                        }
                    }
                }
                DisposableEffect(customToolbar) {
                    onDispose { customToolbar.hide() }
                }

                // Compose 1.9+ 默认走新版 LocalTextContextMenuToolbarProvider，旧版走 LocalTextToolbar；
                // 使用公开 TextContextMenuProvider 接口双路径统一接入清爽的 CompactSelectionToolbarPopup（复制 | 引用 | 全选）。
                // 必须在 ApsisModalBottomSheet 内部获取 LocalFocusManager，才能清掉底部抽屉 Dialog 窗口里的 SelectionContainer 焦点。
                val sheetFocusManager = LocalFocusManager.current
                val anchorCoordsHolder = remember { arrayOfNulls<LayoutCoordinates>(1) }
                var activeContextMenu by remember(rawMarkdown, freeViewMode) {
                    mutableStateOf<ActiveContextMenuSession?>(null)
                }
                val toolbarProvider = remember(rawMarkdown, freeViewMode) {
                    object : TextContextMenuProvider {
                        override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                            suspendCancellableCoroutine<Unit> { cont ->
                                val session = object : TextContextMenuSession {
                                    override fun close() {
                                        if (activeContextMenu?.session === this) {
                                            activeContextMenu = null
                                        }
                                        if (cont.isActive) cont.resume(Unit)
                                    }
                                }
                                activeContextMenu = ActiveContextMenuSession(
                                    dataProvider = dataProvider,
                                    session = session,
                                )
                                cont.invokeOnCancellation {
                                    if (activeContextMenu?.session === session) {
                                        activeContextMenu = null
                                    }
                                }
                            }
                        }
                    }
                }
                DisposableEffect(toolbarProvider) {
                    onDispose { activeContextMenu?.session?.close() }
                }

                // Free character selection mode: 加宽四周留白，避免首尾水滴手柄贴边裁切或压住相邻行文字
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 440.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.groupedCard)
                        .border(0.75.dp, palette.separator.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .onGloballyPositioned { anchorCoordsHolder[0] = it }
                        .verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 28.dp),
                ) {
                    CompositionLocalProvider(
                        LocalTextContextMenuToolbarProvider provides toolbarProvider,
                        LocalTextToolbar provides customToolbar,
                    ) {
                        if (freeViewMode == 0) {
                            MarkdownView(
                                text = rawMarkdown,
                                wrapCode = true,
                                fontSize = 15.5.sp,
                                selectable = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            SelectionContainer {
                                Text(
                                    text = plainFull,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 26.sp,
                                    ),
                                    color = palette.foreground,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                activeContextMenu?.let { active ->
                    val coords = anchorCoordsHolder[0]
                    if (coords != null && coords.isAttached) {
                        val items = active.dataProvider.data().components.filterIsInstance<TextContextMenuItem>()
                        val copyItem = items.firstOrNull { it.key == TextContextMenuKeys.CopyKey }
                        val selectAllItem = items.firstOrNull { it.key == TextContextMenuKeys.SelectAllKey }
                        val rectInWindow = active.dataProvider.contentBounds(coords).translate(coords.positionInWindow())
                        CompactSelectionToolbarPopup(
                            request = SelectionToolbarRequest(
                                rect = rectInWindow,
                                onCopyRequested = copyItem?.let { item -> { item.onClick(active.session) } },
                                onSelectAllRequested = selectAllItem?.let { item -> { item.onClick(active.session) } },
                            ),
                            onCopySelected = {
                                val item = copyItem ?: return@CompactSelectionToolbarPopup
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                item.onClick(active.session)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val rawCopied = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (rawCopied.isNotEmpty()) {
                                    copyPlainTextToClipboard(
                                        context,
                                        rawCopied,
                                        label = "Selection",
                                        toastMessage = "已复制选中文字",
                                    )
                                } else {
                                    Toast.makeText(context, "已复制选中文字", Toast.LENGTH_SHORT).show()
                                }
                                activeContextMenu = null
                                active.session.close()
                                sheetFocusManager.clearFocus()
                            },
                            onQuoteSelected = onQuote?.let { quoteCb ->
                                copyItem?.let { item ->
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        item.onClick(active.session)
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val snippet = normalizeCopiedText(
                                            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty(),
                                        ).trim()
                                        activeContextMenu = null
                                        active.session.close()
                                        sheetFocusManager.clearFocus()
                                        if (snippet.isNotEmpty()) {
                                            quoteCb(snippet)
                                            Toast.makeText(context, "已引用选中文字", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            onSelectAll = selectAllItem?.let { item ->
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    item.onClick(active.session)
                                }
                            },
                            onDismiss = { active.session.close() },
                        )
                    }
                }

                selectionToolbarState?.let { req ->
                    CompactSelectionToolbarPopup(
                        request = req,
                        onCopySelected = {
                            val cb = req.onCopyRequested ?: return@CompactSelectionToolbarPopup
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            cb()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val rawCopied = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (rawCopied.isNotEmpty()) {
                                copyPlainTextToClipboard(
                                    context,
                                    rawCopied,
                                    label = "Selection",
                                    toastMessage = "已复制选中文字",
                                )
                            } else {
                                Toast.makeText(context, "已复制选中文字", Toast.LENGTH_SHORT).show()
                            }
                            customToolbar.hide()
                        },
                        onQuoteSelected = onQuote?.let { quoteCb ->
                            req.onCopyRequested?.let { copyCb ->
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copyCb()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val snippet = normalizeCopiedText(
                                        cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty(),
                                    ).trim()
                                    customToolbar.hide()
                                    if (snippet.isNotEmpty()) {
                                        quoteCb(snippet)
                                        Toast.makeText(context, "已引用选中文字", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        },
                        onSelectAll = req.onSelectAllRequested?.let { selectAllCb ->
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectAllCb()
                            }
                        },
                        onDismiss = { customToolbar.hide() },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SegmentButton("复制纯文本", enabled = plainFull.isNotBlank(), modifier = Modifier.weight(1f)) {
                        copyPlainTextToClipboard(context, plainFull, toastMessage = "已复制纯文本")
                        onDismiss()
                    }
                    SegmentButton("复制 Markdown", enabled = rawMarkdown.isNotBlank(), modifier = Modifier.weight(1.1f)) {
                        copyPlainTextToClipboard(context, rawMarkdown, toastMessage = "已复制 Markdown")
                        onDismiss()
                    }
                    if (onQuote != null) {
                        SegmentButton("引用", enabled = rawMarkdown.isNotBlank(), modifier = Modifier.weight(0.72f)) {
                            onQuote(rawMarkdown)
                        }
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

private data class ActiveContextMenuSession(
    val dataProvider: TextContextMenuDataProvider,
    val session: TextContextMenuSession,
)

private data class SelectionToolbarRequest(
    val rect: Rect,
    val onCopyRequested: (() -> Unit)?,
    val onSelectAllRequested: (() -> Unit)?,
)

/**
 * 自由选字专用的清爽悬浮工具条（替换臃肿的系统黑条），
 * `focusable = false` 保证弹出时绝不抢焦点清除选区。
 */
@Composable
private fun CompactSelectionToolbarPopup(
    request: SelectionToolbarRequest,
    onCopySelected: () -> Unit,
    onQuoteSelected: (() -> Unit)?,
    onSelectAll: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(12.dp)
    val topSafePx = WindowInsets.statusBars.getTop(density) + with(density) { 48.dp.roundToPx() }
    val bottomSafePx = with(density) { 80.dp.roundToPx() }
    val edgeGapPx = with(density) { 12.dp.roundToPx() }
    val verticalGapPx = with(density) { 12.dp.roundToPx() }
    val anchorCenter = Offset(
        x = (request.rect.left + request.rect.right) / 2f,
        y = request.rect.top,
    )
    val positionProvider = remember(anchorCenter, request.rect.bottom, topSafePx, bottomSafePx, edgeGapPx, verticalGapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val base = computeQuickMenuPopupPosition(
                    anchorBounds = IntRect.Zero,
                    localAnchor = anchorCenter,
                    windowSize = windowSize,
                    popupSize = popupContentSize,
                    topSafePx = topSafePx,
                    bottomSafePx = bottomSafePx,
                    edgeGapPx = edgeGapPx,
                    verticalGapPx = verticalGapPx,
                    useWindowCoordinates = true,
                )
                val aboveWouldFlip = (anchorCenter.y - popupContentSize.height - verticalGapPx) < topSafePx
                return if (aboveWouldFlip) {
                    val belowY = (request.rect.bottom + verticalGapPx)
                        .toInt()
                        .coerceAtMost((windowSize.height - bottomSafePx - popupContentSize.height).coerceAtLeast(topSafePx))
                    IntOffset(base.x, belowY)
                } else {
                    base
                }
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false),
    ) {
        Row(
            modifier = Modifier
                .shadow(12.dp, shape, clip = false)
                .clip(shape)
                .background(palette.groupedCard.copy(alpha = 0.98f))
                .border(0.75.dp, palette.border.copy(alpha = 0.7f), shape)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (request.onCopyRequested != null) {
                SelectionToolbarAction(
                    icon = Icons.Rounded.ContentCopy,
                    label = "复制",
                    emphasized = true,
                    onClick = onCopySelected,
                )
            }
            if (onQuoteSelected != null) {
                VerticalDivider(
                    modifier = Modifier.size(width = 1.dp, height = 18.dp),
                    color = palette.separator.copy(alpha = 0.5f),
                )
                SelectionToolbarAction(
                    icon = Icons.Rounded.FormatQuote,
                    label = "引用",
                    emphasized = false,
                    onClick = onQuoteSelected,
                )
            }
            if (onSelectAll != null) {
                VerticalDivider(
                    modifier = Modifier.size(width = 1.dp, height = 18.dp),
                    color = palette.separator.copy(alpha = 0.5f),
                )
                SelectionToolbarAction(
                    icon = Icons.Rounded.SelectAll,
                    label = "全选",
                    emphasized = false,
                    onClick = onSelectAll,
                )
            }
        }
    }
}

@Composable
private fun SelectionToolbarAction(
    icon: ImageVector,
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (emphasized) palette.accent else palette.foreground,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (emphasized) palette.accent else palette.foreground,
            maxLines = 1,
        )
    }
}
