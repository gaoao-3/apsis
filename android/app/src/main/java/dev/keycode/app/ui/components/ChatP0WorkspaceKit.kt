package dev.keycode.app.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.R
import dev.keycode.app.data.FilePreviewResponse
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder
import java.util.UUID

// =========================================================================
// P0-1: 聊天气泡 file:// 链接直跳代码预览 & 本轮变更文件树
// =========================================================================

data class HostFileLinkTarget(
    val relativePath: String,
    val startLine: Int? = null,
    val endLine: Int? = null,
)

data class TurnChangedFile(
    val relativePath: String,
    val displayName: String,
    val kind: String, // "EDIT" | "NEW"
)

private val HASH_LINE_RANGE_RE = Regex("^L?(\\d+)(?:-L?(\\d+))?$", RegexOption.IGNORE_CASE)
private val COLON_LINE_RANGE_RE = Regex("^(.*):(\\d+)(?:-(\\d+))?$")
private val FILE_EDIT_TOOL_NAMES = setOf(
    "edit_file",
    "write_file",
    "replace_file_content",
    "multi_replace_file_content",
    "write_to_file",
    "edit",
    "write",
    "create_file",
    "replace",
    "multi_replace",
    "apply_patch",
)
private val FILE_NEW_TOOL_NAMES = setOf("write_file", "write_to_file", "write", "create_file")
private val TOOL_PATH_KEYS = listOf("Path", "path", "TargetFile", "target_file", "file_path", "filePath")
private val TRUNCATED_JSON_PATH_RE = Regex(
    """\"(?:Path|path|TargetFile|target_file|file_path|filePath)\"\s*:\s*\"((?:\\.|[^\"\\])+)\"""",
)
private val RESULT_HEADER_PATH_RE = Regex(
    """^(?:编辑文件|写入文件|新建文件|Wrote|Created|Updated|Edited|Modified)\s*[:：]\s*(\S.+)$""",
    RegexOption.IGNORE_CASE,
)
private val p0Json = Json { ignoreUnknownKeys = true }

/**
 * 解析聊天气泡里的 `file:///abs/path/to/file.kt#L120-L145` 或相对 `src/foo.ts:42` 链接，
 * 归一化为相对于当前工作区的 `relativePath` + 行号区间。
 */
internal fun parseHostFileLink(
    rawUri: String,
    workspaceRoot: String?,
): HostFileLinkTarget? {
    val trimmed = rawUri.trim()
    if (trimmed.isEmpty()) return null
    val lower = trimmed.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://") ||
        lower.startsWith("mailto:") || lower.startsWith("tel:") ||
        lower.startsWith("apsis://") || lower.startsWith("keycode://")
    ) {
        return null
    }

    var body = trimmed
    var startLine: Int? = null
    var endLine: Int? = null

    val isFileScheme = lower.startsWith("file://")
    if (isFileScheme) {
        body = body.substring(7)
    }

    val hashIdx = body.indexOf('#')
    if (hashIdx >= 0) {
        val frag = body.substring(hashIdx + 1).trim()
        body = body.substring(0, hashIdx)
        HASH_LINE_RANGE_RE.matchEntire(frag)?.let { m ->
            startLine = m.groupValues[1].toIntOrNull()?.coerceAtLeast(1)
            endLine = m.groupValues[2].toIntOrNull()?.coerceAtLeast(startLine ?: 1) ?: startLine
        }
    }

    val decoded = runCatching { URLDecoder.decode(body, "UTF-8") }.getOrDefault(body)
    var cleanPath = decoded
    if (startLine == null) {
        COLON_LINE_RANGE_RE.matchEntire(cleanPath)?.let { m ->
            cleanPath = m.groupValues[1]
            startLine = m.groupValues[2].toIntOrNull()?.coerceAtLeast(1)
            endLine = m.groupValues[3].toIntOrNull()?.coerceAtLeast(startLine ?: 1) ?: startLine
        }
    }

    cleanPath = cleanPath.replace('\\', '/').trim()
    if (cleanPath.isEmpty()) return null

    val normalizedRoot = workspaceRoot?.replace('\\', '/')?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val relPath = when {
        normalizedRoot != null && cleanPath.startsWith("$normalizedRoot/") ->
            cleanPath.removePrefix("$normalizedRoot/").trimStart('/')
        cleanPath.startsWith("/") -> {
            // 非当前工作区绝对路径不尝试强行读（防目录穿越）
            return null
        }
        else -> cleanPath.removePrefix("./").trimStart('/')
    }
    if (relPath.isEmpty() || relPath.contains("..")) return null
    return HostFileLinkTarget(relativePath = relPath, startLine = startLine, endLine = endLine)
}

/**
 * 从单轮工具调用列表提取本轮修改/新建的工作区文件（参考 t3code ChangedFilesTree）。
 */
internal fun extractTurnChangedFiles(
    toolCalls: List<ToolCallRecord>,
    workspaceRoot: String?,
): List<TurnChangedFile> {
    if (toolCalls.isEmpty()) return emptyList()
    val normalizedRoot = workspaceRoot?.replace('\\', '/')?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val byPath = LinkedHashMap<String, TurnChangedFile>()

    for (tc in toolCalls) {
        val toolName = tc.toolName.trim().lowercase().substringAfterLast(':')
        if (toolName !in FILE_EDIT_TOOL_NAMES) continue
        val rawPath = extractToolTargetPath(tc, normalizedRoot) ?: continue

        val clean = rawPath.replace('\\', '/')
        val rel = when {
            normalizedRoot != null && clean.startsWith("$normalizedRoot/") ->
                clean.removePrefix("$normalizedRoot/").trimStart('/')
            clean.startsWith("/") -> continue
            else -> clean.removePrefix("./").trimStart('/')
        }
        if (rel.isEmpty() || rel.contains("..")) continue

        val isNew = toolName in FILE_NEW_TOOL_NAMES && !byPath.containsKey(rel)
        val existing = byPath[rel]
        val kind = if (existing?.kind == "NEW" || isNew) "NEW" else "EDIT"
        byPath[rel] = TurnChangedFile(
            relativePath = rel,
            displayName = rel.substringAfterLast('/'),
            kind = kind,
        )
    }
    return byPath.values.toList()
}

private fun extractToolTargetPath(
    tc: ToolCallRecord,
    normalizedRoot: String?,
): String? {
    // 1. 完整 JSON 参数解析
    if (tc.argsJson.isNotBlank()) {
        runCatching {
            val obj = p0Json.parseToJsonElement(tc.argsJson).jsonObject
            TOOL_PATH_KEYS.firstNotNullOfOrNull { k ->
                obj[k]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()?.let { return it }

        // 2. daemon 会按 TOOL_ARGS_LIMIT(2000) 截断长 argsJson，正则兜底提取未截断的 Path 字段
        TRUNCATED_JSON_PATH_RE.find(tc.argsJson)?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/")
            ?.replace("\\\\", "\\")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
    }

    // 3. 当 Edits/Content 在前导致 Path 被截断掉时，回退到 argsSummary（AgySessionManager 会把 Path 放进 summary）
    val summary = tc.argsSummary.trim()
    if (summary.isNotEmpty() && !summary.contains('\n')) {
        val cleanSummary = summary.replace('\\', '/')
        if ((normalizedRoot != null && cleanSummary.startsWith("$normalizedRoot/")) ||
            (!cleanSummary.contains(' ') && cleanSummary.contains('/') && !cleanSummary.startsWith("http"))
        ) {
            return summary
        }
    }

    // 4. write_file 的 argsSummary 可能是代码正文首行，兜底读 resultText 首行（如 "编辑文件: /abs/path"）
    val firstResultLine = tc.resultText?.lineSequence()?.firstOrNull()?.trim().orEmpty()
    if (firstResultLine.isNotEmpty()) {
        RESULT_HEADER_PATH_RE.matchEntire(firstResultLine)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
    }
    return null
}

@Composable
internal fun TurnChangedFilesStrip(
    files: List<TurnChangedFile>,
    onOpenFile: (HostFileLinkTarget) -> Unit,
    onOpenGitDiff: (() -> Unit)? = null,
    onOpenCheckpoints: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (files.isEmpty()) return
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current
    var expanded by remember(files) { mutableStateOf(files.size <= 3) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "changed-files-chevron",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isRetro) {
                    Modifier.retroHardBox(
                        cornerRadius = 6.dp,
                        backgroundColor = retro.card,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 2.dp,
                        shadowOffsetY = 2.dp,
                        topBevelColor = retro.topBevel,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardAlt.copy(alpha = 0.72f))
                        .border(0.75.dp, palette.border, RoundedCornerShape(14.dp))
                },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                KcIcon(resId = R.drawable.ic_kc_file_code, size = 14.dp, tint = palette.success)
                Text(
                    text = "本轮变更 ${files.size} 个文件",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = monoFont,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = chevronRotation },
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (onOpenCheckpoints != null) {
                    Row(
                        modifier = Modifier
                            .springPress(0.94f)
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 99.dp))
                            .background(if (isRetro) retro.card else palette.card)
                            .border(
                                if (isRetro) 1.dp else 0.5.dp,
                                if (isRetro) retro.border else palette.border,
                                RoundedCornerShape(if (isRetro) 4.dp else 99.dp),
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenCheckpoints()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "快照",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                            ),
                            color = palette.secondaryText,
                        )
                    }
                }
                if (onOpenGitDiff != null) {
                    Row(
                        modifier = Modifier
                            .springPress(0.94f)
                            .clip(RoundedCornerShape(if (isRetro) 4.dp else 99.dp))
                            .background(if (isRetro) retro.lcdBg else palette.accentSoft)
                            .border(
                                if (isRetro) 1.dp else 0.5.dp,
                                if (isRetro) retro.border else palette.accent.copy(alpha = 0.35f),
                            RoundedCornerShape(if (isRetro) 4.dp else 99.dp),
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenGitDiff()
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Difference,
                        contentDescription = null,
                        tint = if (isRetro) retro.lcdInk else palette.accent,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "审查 Diff ›",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = monoFont,
                            fontSize = 10.5.sp,
                        ),
                        color = if (isRetro) retro.lcdInk else palette.accent,
                    )
                }
            }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(animationSpec = MotionTokens.AnimeCardSpring) + fadeIn(MotionTokens.FadeTween),
            exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(MotionTokens.ExitFadeTween),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                files.forEach { file ->
                    val isNew = file.kind == "NEW"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.card.copy(alpha = if (isRetro) 0.5f else 0.72f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenFile(HostFileLinkTarget(file.relativePath))
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = file.kind,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = monoFont,
                                    fontSize = 9.5.sp,
                                ),
                                color = if (isNew) palette.success else palette.warning,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background((if (isNew) palette.success else palette.warning).copy(alpha = 0.16f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                            val parentDir = file.relativePath.substringBeforeLast('/', "")
                            val compactParent = if (parentDir.length > 26) {
                                "…/" + parentDir.split('/').takeLast(2).joinToString("/")
                            } else {
                                parentDir
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Text(
                                    text = file.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = monoFont,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (compactParent.isNotEmpty()) {
                                    Text(
                                        text = compactParent,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = monoFont,
                                            fontSize = 9.5.sp,
                                        ),
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Text(
                            text = "预览 ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.sp),
                            color = palette.mutedText,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkspaceFileQuickPreviewDialog(
    target: HostFileLinkTarget,
    onReadFile: suspend (String) -> FilePreviewResponse,
    onQuoteCodeToAgent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current
    val highlightColors = rememberHighlightColors(palette)

    var loading by remember(target.relativePath) { mutableStateOf(true) }
    var preview by remember(target.relativePath) { mutableStateOf<FilePreviewResponse?>(null) }
    var errorText by remember(target.relativePath) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(target.relativePath) {
        loading = true
        errorText = null
        runCatching { onReadFile(target.relativePath) }
            .onSuccess { preview = it }
            .onFailure { errorText = it.message ?: "无法读取文件" }
        loading = false
    }

    val lines = remember(preview?.content) {
        preview?.content?.split('\n').orEmpty()
    }
    val hlStart = target.startLine
    val hlEnd = target.endLine ?: target.startLine

    LaunchedEffect(lines.size, hlStart) {
        if (hlStart != null && lines.isNotEmpty()) {
            val idx = (hlStart - 3).coerceIn(0, lines.lastIndex)
            listState.scrollToItem(idx)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isRetro) retro.consoleShell else palette.card)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = target.relativePath.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = monoFont,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hlStart != null) {
                            val badge = if (hlEnd != null && hlEnd > hlStart) "L$hlStart-$hlEnd" else "L$hlStart"
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = monoFont,
                                    fontSize = 10.sp,
                                ),
                                color = if (isRetro) retro.sendYellowInk else palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isRetro) retro.sendYellow else palette.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Text(
                        text = target.relativePath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont, fontSize = 10.5.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (lines.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                                .background(if (isRetro) retro.lcdBg else palette.accentSoft)
                                .border(
                                    if (isRetro) 1.25.dp else 0.6.dp,
                                    if (isRetro) retro.border else palette.accent.copy(alpha = 0.4f),
                                    RoundedCornerShape(if (isRetro) 5.dp else 99.dp),
                                )
                                .clickable {
                                    val s = (hlStart ?: 1).coerceIn(1, lines.size)
                                    val e = (hlEnd ?: (s + 14)).coerceIn(s, lines.size).coerceAtMost(s + 30)
                                    val snippet = lines.subList(s - 1, e).joinToString("\n")
                                    val ext = target.relativePath.substringAfterLast('.', "")
                                    val loc = if (e > s) "${target.relativePath}#L$s-L$e" else "${target.relativePath}#L$s"
                                    val prompt = "关于 `$loc` 这段代码：\n```$ext\n$snippet\n```\n"
                                    onQuoteCodeToAgent(prompt)
                                    Toast.makeText(context, "已引用代码段到输入框", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "引用追问",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = monoFont,
                                ),
                                color = if (isRetro) retro.lcdInk else palette.accent,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.cardAlt)
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.foreground, modifier = Modifier.size(16.dp))
                    }
                }
            }
            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.75.dp)

            when {
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                }
                errorText != null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(errorText ?: "读取失败", color = palette.danger, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                preview?.isBinary == true -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("二进制文件不支持文本预览", color = palette.mutedText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                else -> {
                    val lang = target.relativePath.substringAfterLast('.', "")
                    val hScroll = rememberScrollState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (isDark) Color(0xFF0E120D) else Color(0xFFFAF8F0))
                            .padding(vertical = 8.dp),
                    ) {
                        itemsIndexed(lines) { idx, rawLine ->
                            val lineNo = idx + 1
                            val isHighlighted = hlStart != null && hlEnd != null && lineNo in hlStart..hlEnd
                            val rowBg = if (isHighlighted) {
                                if (isDark) Color(0xFF2B341C) else Color(0xFFFFF3BF)
                            } else {
                                Color.Transparent
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg)
                                    .padding(horizontal = 10.dp, vertical = 1.5.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = "$lineNo",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = monoFont,
                                        fontSize = 11.sp,
                                        fontWeight = if (isHighlighted) FontWeight.ExtraBold else FontWeight.Normal,
                                    ),
                                    color = if (isHighlighted) palette.warning else palette.mutedText.copy(alpha = 0.65f),
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(38.dp).padding(end = 10.dp),
                                )
                                Text(
                                    text = highlightCode(rawLine, lang, highlightColors) ?: AnnotatedString(rawLine),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = monoFont,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                    ),
                                    color = if (isDark) Color(0xFFE4ECE0) else Color(0xFF1D241B),
                                    softWrap = false,
                                    modifier = Modifier.horizontalScroll(hScroll),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// P0-3: Prompt 草稿箱（Stash）+ 发送历史召回 + 段落引用追问
// =========================================================================

@Serializable
data class PromptStashItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

internal object PromptStashStore {
    private const val PREFS_NAME = "apsis_prompt_stash"
    private const val KEY_STASH = "stashed_drafts_v1"
    private const val KEY_HISTORY = "sent_history_v1"
    private const val MAX_STASH = 12
    private const val MAX_HISTORY = 20

    fun loadStashed(context: Context): List<PromptStashItem> = loadList(context, KEY_STASH)

    fun loadHistory(context: Context): List<PromptStashItem> = loadList(context, KEY_HISTORY)

    fun stashDraft(context: Context, text: String): List<PromptStashItem> {
        val clean = text.trim()
        if (clean.isEmpty()) return loadStashed(context)
        val prev = loadStashed(context).filterNot { it.text == clean }
        val next = (listOf(PromptStashItem(text = clean)) + prev).take(MAX_STASH)
        saveList(context, KEY_STASH, next)
        return next
    }

    fun removeStashed(context: Context, id: String): List<PromptStashItem> {
        val next = loadStashed(context).filterNot { it.id == id }
        saveList(context, KEY_STASH, next)
        return next
    }

    fun recordHistory(context: Context, text: String): List<PromptStashItem> {
        val clean = text.trim()
        if (clean.isEmpty()) return loadHistory(context)
        val prev = loadHistory(context).filterNot { it.text == clean }
        val next = (listOf(PromptStashItem(text = clean)) + prev).take(MAX_HISTORY)
        saveList(context, KEY_HISTORY, next)
        return next
    }

    fun clearHistory(context: Context): List<PromptStashItem> {
        saveList(context, KEY_HISTORY, emptyList())
        return emptyList()
    }

    private fun loadList(context: Context, key: String): List<PromptStashItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(key, null) ?: return emptyList()
        return runCatching {
            p0Json.decodeFromString(ListSerializer(PromptStashItem.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun saveList(context: Context, key: String, items: List<PromptStashItem>) {
        val raw = runCatching {
            p0Json.encodeToString(ListSerializer(PromptStashItem.serializer()), items)
        }.getOrNull() ?: return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(key, raw).apply()
    }
}

internal fun extractQuoteParagraphs(markdown: String): List<String> {
    val stripped = NextStepExtractor.stripNextStepComments(markdown)
        .replace(Regex("<!--apsis-artifact:[^>]+-->"), "")
        .trim()
    if (stripped.isEmpty()) return emptyList()
    val chunks = stripped
        .split(Regex("\\n\\s*\\n+"))
        .map { it.trim() }
        .filter { it.length >= 4 && !it.startsWith("---") }
    return if (chunks.isNotEmpty()) chunks.take(18) else listOf(stripped)
}

internal fun formatCitedFollowUp(excerpt: String): String {
    val clean = excerpt.trim()
    if (clean.isEmpty()) return ""
    val quoted = clean.lines().joinToString("\n") { line -> "> $line" }
    return "$quoted\n\n"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PromptStashSheet(
    stashedDrafts: List<PromptStashItem>,
    sentHistory: List<PromptStashItem>,
    onPickItem: (PromptStashItem, fromStash: Boolean) -> Unit,
    onDeleteStash: (String) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current
    var tab by remember { mutableIntStateOf(if (stashedDrafts.isNotEmpty()) 0 else 1) }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 280.dp, max = 540.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "草稿箱 (${stashedDrafts.size})", 1 to "发送历史 (${sentHistory.size})").forEach { (idx, label) ->
                        val active = tab == idx
                        Row(
                            modifier = Modifier
                                .springPress(0.95f)
                                .then(
                                    if (isRetro && active) {
                                        Modifier.retroLcdScreen(dark = isDark, cornerRadius = 5.dp, borderWidth = 1.25.dp)
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(if (isRetro) 5.dp else 99.dp))
                                            .background(if (active) palette.accentSoft else palette.cardAlt)
                                    },
                                )
                                .clickable { tab = idx }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = if (idx == 0) Icons.Rounded.Bookmarks else Icons.Rounded.History,
                                contentDescription = null,
                                tint = if (isRetro && active) retro.lcdInk else if (active) palette.accent else palette.mutedText,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = monoFont,
                                ),
                                color = if (isRetro && active) retro.lcdInk else if (active) palette.accent else palette.mutedText,
                            )
                        }
                    }
                }
                if (tab == 1 && sentHistory.isNotEmpty()) {
                    Text(
                        text = "清空历史",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = monoFont),
                        color = palette.mutedText,
                        modifier = Modifier.clickable(onClick = onClearHistory),
                    )
                }
            }

            val list = if (tab == 0) stashedDrafts else sentHistory
            if (list.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (tab == 0) "暂无暂存草稿。在输入框写字后点「暂存」即可收进这里。" else "暂无历史 Prompt 记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(list, key = { _, it -> it.id }) { _, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                .background(palette.cardAlt.copy(alpha = 0.8f))
                                .border(0.75.dp, palette.border, RoundedCornerShape(if (isRetro) 6.dp else 12.dp))
                                .clickable {
                                    onPickItem(item, tab == 0)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.foreground,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (tab == 0) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除草稿",
                                    tint = palette.mutedText,
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .size(18.dp)
                                        .clickable { onDeleteStash(item.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantQuotePickerSheet(
    sourceMarkdown: String,
    onConfirmQuote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(isDark)
    val monoFont = LocalCodeFontFamily.current

    val paragraphs = remember(sourceMarkdown) { extractQuoteParagraphs(sourceMarkdown) }
    var selectedText by remember(sourceMarkdown) { mutableStateOf(paragraphs.firstOrNull().orEmpty()) }

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .heightIn(min = 300.dp, max = 560.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text(
                    text = "点选要引用的段落并追问",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(paragraphs) { idx, para ->
                    val isSelected = selectedText == para
                    val rowReveal = rememberRevealProgress(key = "$idx:${para.hashCode()}", delayMs = idx.coerceAtMost(5) * 20)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .revealProgress(rowReveal, riseDp = 5)
                            .springPress(0.98f)
                            .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                            .background(if (isSelected) (if (isRetro) retro.lcdBg else palette.accentSoft) else palette.cardAlt.copy(alpha = 0.72f))
                            .border(
                                if (isSelected) 1.5.dp else 0.6.dp,
                                if (isSelected) (if (isRetro) retro.border else palette.accent) else palette.border,
                                RoundedCornerShape(if (isRetro) 5.dp else 10.dp),
                            )
                            .clickable { selectedText = para }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = para,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected && isRetro) retro.lcdInk else palette.foreground,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = selectedText,
                onValueChange = { selectedText = it },
                maxLines = 3,
                label = { Text("引用片段（可微调裁剪）", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(if (isRetro) 5.dp else 10.dp))
                        .background(if (isRetro) retro.sendYellow else palette.accent)
                        .border(
                            if (isRetro) 1.5.dp else 0.dp,
                            if (isRetro) retro.border else Color.Transparent,
                            RoundedCornerShape(if (isRetro) 5.dp else 10.dp),
                        )
                        .clickable(enabled = selectedText.isNotBlank()) {
                            onConfirmQuote(formatCitedFollowUp(selectedText))
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            tint = if (isRetro) retro.sendYellowInk else Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "插入引用并追问",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = monoFont,
                            ),
                            color = if (isRetro) retro.sendYellowInk else Color.White,
                        )
                    }
                }
            }
        }
    }
}
