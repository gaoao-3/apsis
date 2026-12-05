package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.keycode.app.data.ArtifactDetail
import dev.keycode.app.data.ArtifactSummary
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

data class ArtifactHostCallbacks(
    val artifactsById: Map<String, ArtifactSummary> = emptyMap(),
    val onOpenArtifact: (String) -> Unit = {},
    val onFetchSummary: suspend (String) -> ArtifactSummary? = { null },
    val onSaveHtmlAsArtifact: ((title: String, html: String) -> Unit)? = null,
)

val LocalArtifactHost = staticCompositionLocalOf { ArtifactHostCallbacks() }

private val ARTIFACT_COMMENT_REGEX = Regex("""^<!--\s*apsis-artifact\s*:\s*(art_[a-zA-Z0-9_-]+)\s*-->$""")
private val ARTIFACT_URI_REGEX = Regex("""^apsis://artifact/(art_[a-zA-Z0-9_-]+)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
private val ARTIFACT_ATTR_REGEX = Regex("""([a-zA-Z_][a-zA-Z0-9_-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s]+))""")

internal data class ArtifactFenceMeta(
    val id: String? = null,
    val title: String? = null,
    val kind: String = "html",
    val note: String? = null,
)

internal fun parseArtifactCommentId(raw: String): String? =
    ARTIFACT_COMMENT_REGEX.matchEntire(raw.trim())?.groupValues?.getOrNull(1)

internal fun parseArtifactSchemeId(url: String): String? =
    ARTIFACT_URI_REGEX.matchEntire(url.trim())?.groupValues?.getOrNull(1)

internal fun parseArtifactFenceMeta(info: String): ArtifactFenceMeta {
    val map = mutableMapOf<String, String>()
    for (m in ARTIFACT_ATTR_REGEX.findAll(info)) {
        val key = m.groupValues[1].lowercase(Locale.ROOT)
        val value = m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } }.trim()
        if (value.isNotEmpty()) map[key] = value
    }
    val kindRaw = (map["kind"] ?: map["type"] ?: "html").lowercase(Locale.ROOT)
    val kind = when (kindRaw) {
        "md", "markdown", "doc" -> "markdown"
        "svg" -> "svg"
        "mermaid", "mmd" -> "mermaid"
        else -> "html"
    }
    return ArtifactFenceMeta(
        id = map["id"],
        title = map["title"],
        kind = kind,
        note = map["note"],
    )
}

internal fun formatArtifactSize(bytes: Int): String = when {
    bytes <= 0 -> ""
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

internal fun artifactKindLabel(kind: String): String = when (kind.lowercase(Locale.ROOT)) {
    "markdown" -> "Markdown 文档"
    "svg" -> "SVG 矢量页"
    "mermaid" -> "Mermaid 图表"
    else -> "HTML 交互页"
}

private fun artifactKindIcon(kind: String): ImageVector = when (kind.lowercase(Locale.ROOT)) {
    "markdown" -> Icons.Rounded.Description
    "svg", "mermaid" -> Icons.Rounded.AccountTree
    else -> Icons.Rounded.Web
}

private fun artifactKindTint(kind: String, isDark: Boolean): Color = when (kind.lowercase(Locale.ROOT)) {
    "markdown" -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    "svg" -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    "mermaid" -> if (isDark) Color(0xFFB794F4) else Color(0xFF7C3AED)
    else -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
}

/** 聊天流中的内联页面产物卡片（类 Kettu Artifact Card）。 */
@Composable
fun ArtifactRefCard(
    artifactId: String,
    fallbackTitle: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val host = LocalArtifactHost.current
    val isDark = palette.canvas.luminance() < 0.18f

    var fetched by remember(artifactId) { mutableStateOf<ArtifactSummary?>(null) }
    val summary = host.artifactsById[artifactId] ?: fetched

    LaunchedEffect(artifactId, summary == null) {
        if (summary == null) {
            fetched = runCatching { host.onFetchSummary(artifactId) }.getOrNull()
        }
    }

    val kind = summary?.kind ?: "html"
    val tint = artifactKindTint(kind, isDark)
    val title = summary?.title?.takeIf { it.isNotBlank() }
        ?: fallbackTitle?.takeIf { it.isNotBlank() }
        ?: "页面产物"
    val subtitleParts = buildList {
        add(artifactKindLabel(kind))
        if (summary != null) {
            add("v${summary.currentVersion}")
            formatArtifactSize(summary.sizeBytes).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
    }
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(0.8.dp, palette.border, shape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                host.onOpenArtifact(artifactId)
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = if (isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = artifactKindIcon(kind),
                contentDescription = artifactKindLabel(kind),
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(
                text = summary?.latestNote?.takeIf { it.isNotBlank() }
                    ?.let { "${subtitleParts.joinToString(" · ")} · $it" }
                    ?: subtitleParts.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.accentSoft)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "查看",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "打开页面产物",
                tint = palette.accent,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

private enum class ArtifactViewerTab { PREVIEW, SOURCE }

/** 全屏交互式页面产物查看器：支持多版本切换、版本恢复、手机/桌面视口切换、源码查看、导出分享与改稿直发。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactViewerDialog(
    artifactId: String,
    fetchArtifact: suspend (id: String, version: Int?) -> Result<ArtifactDetail>,
    onRestoreVersion: suspend (id: String, version: Int) -> Result<ArtifactDetail>,
    onSendFeedback: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scheduler = LocalMotionScheduler.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isDark = palette.canvas.luminance() < 0.18f

    val dialogReveal = remember { Animatable(0f) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        scheduler.pulseAutoAnimation(
            level = MotionPriority.CRITICAL,
            durationNanos = 300_000_000L,
        )
        dialogReveal.animateTo(1f, animationSpec = MotionTokens.DialogEnterSpring)
    }

    fun dismissWithAnimation(afterDismiss: (() -> Unit)? = null) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            scheduler.pulseAutoAnimation(
                level = MotionPriority.INTERACTIVE,
                durationNanos = 180_000_000L,
            )
            dialogReveal.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 140, easing = FastOutLinearInEasing),
            )
            afterDismiss?.invoke()
            onDismiss()
        }
    }

    var detail by remember(artifactId) { mutableStateOf<ArtifactDetail?>(null) }
    var selectedVersion by remember(artifactId) { mutableStateOf<Int?>(null) }
    var loading by remember(artifactId) { mutableStateOf(true) }
    var loadError by remember(artifactId) { mutableStateOf<String?>(null) }
    var activeTab by remember(artifactId) { mutableStateOf(ArtifactViewerTab.PREVIEW) }
    var desktopViewport by remember(artifactId) { mutableStateOf(false) }
    var showVersionSheet by remember(artifactId) { mutableStateOf(false) }
    var feedbackText by remember(artifactId) { mutableStateOf("") }
    var reloadNonce by remember(artifactId) { mutableIntStateOf(0) }

    LaunchedEffect(artifactId, selectedVersion, reloadNonce) {
        loading = true
        loadError = null
        fetchArtifact(artifactId, selectedVersion)
            .onSuccess {
                detail = it
                loadError = null
            }
            .onFailure {
                loadError = it.message ?: "加载产物失败"
            }
        loading = false
    }

    Dialog(
        onDismissRequest = { dismissWithAnimation() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = dialogReveal.value.coerceIn(0f, 1f)
                    alpha = p
                    translationY = (1f - p) * 24.dp.toPx()
                    val s = 0.96f + 0.04f * p
                    scaleX = s
                    scaleY = s
                },
            color = palette.canvas,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.card)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = { dismissWithAnimation() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.foreground,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = detail?.title ?: "页面产物",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val cur = detail
                        if (cur != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.accentSoft)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showVersionSheet = true
                                        }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = "版本历史",
                                        tint = palette.accent,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = if (cur.versions.size > 1) {
                                            "v${cur.version} / 共${cur.versions.size}版"
                                        } else {
                                            "v${cur.version}"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.accent,
                                    )
                                }
                                Text(
                                    text = artifactKindLabel(cur.kind),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // HTML viewport toggle (Mobile vs Desktop 1024px)
                    if (detail?.kind == "html" && activeTab == ArtifactViewerTab.PREVIEW) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                desktopViewport = !desktopViewport
                            },
                        ) {
                            Icon(
                                imageVector = if (desktopViewport) Icons.Rounded.Smartphone else Icons.Rounded.DesktopWindows,
                                contentDescription = if (desktopViewport) "切回手机视口" else "切换桌面视口",
                                tint = if (desktopViewport) palette.accent else palette.mutedText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    // Preview / Source toggle
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeTab = if (activeTab == ArtifactViewerTab.PREVIEW) ArtifactViewerTab.SOURCE else ArtifactViewerTab.PREVIEW
                        },
                    ) {
                        Icon(
                            imageVector = if (activeTab == ArtifactViewerTab.PREVIEW) Icons.Rounded.Code else Icons.Rounded.Visibility,
                            contentDescription = if (activeTab == ArtifactViewerTab.PREVIEW) "查看源码" else "返回预览",
                            tint = if (activeTab == ArtifactViewerTab.SOURCE) palette.accent else palette.foreground,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    // Share / Export file
                    IconButton(
                        onClick = {
                            val cur = detail ?: return@IconButton
                            shareArtifactFile(context, cur)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "导出分享",
                            tint = palette.foreground,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                HorizontalDivider(thickness = 0.75.dp, color = palette.border)

                // Main Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val cur = detail
                    val contentStage = when {
                        loading && cur == null -> "loading"
                        loadError != null && cur == null -> "error"
                        cur != null && activeTab == ArtifactViewerTab.SOURCE -> "source:${cur.version}"
                        cur != null -> "preview:${cur.kind}:${cur.version}"
                        else -> "empty"
                    }
                    AnimatedContent(
                        targetState = contentStage,
                        transitionSpec = {
                            (
                                fadeIn(MotionTokens.ContentEnterFadeTween) +
                                    scaleIn(initialScale = 0.985f, animationSpec = MotionTokens.PageDepthSpring)
                            ) togetherWith fadeOut(MotionTokens.ContentExitFadeTween)
                        },
                        label = "artifact-viewer-content",
                    ) { stage ->
                        when {
                            stage == "loading" -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.4.dp)
                                }
                            }

                            stage == "error" -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = loadError ?: "加载失败",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.danger,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.accentSoft)
                                                .clickable { reloadNonce++ }
                                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                        ) {
                                            Text(
                                                text = "重试",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                            )
                                        }
                                    }
                                }
                            }

                            stage.startsWith("source:") && cur != null -> {
                                ArtifactSourceView(
                                    kind = cur.kind,
                                    content = cur.content,
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(cur.content))
                                        Toast.makeText(context, "已复制源码", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }

                            cur != null -> {
                                when (cur.kind) {
                                    "html" -> ArtifactHtmlWebView(
                                        html = cur.content,
                                        isDark = isDark,
                                        desktopViewport = desktopViewport,
                                        onBridgeAction = { actionText ->
                                            if (onSendFeedback != null && actionText.isNotBlank()) {
                                                dismissWithAnimation { onSendFeedback(actionText) }
                                            }
                                        },
                                    )

                                    "mermaid" -> Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(14.dp),
                                    ) {
                                        DiagramCard(kind = DiagramKind.MERMAID, source = cur.content)
                                    }

                                    "svg" -> Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(14.dp),
                                    ) {
                                        DiagramCard(kind = DiagramKind.SVG, source = cur.content)
                                    }

                                    else -> Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                    ) {
                                        MarkdownView(text = cur.content, selectable = true)
                                    }
                                }
                            }
                        }
                    }
                }

                // Quick Revision / Feedback Bar (sends directly back to Agent session)
                if (onSendFeedback != null && detail != null) {
                    val cur = detail!!
                    HorizontalDivider(thickness = 0.75.dp, color = palette.border)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.card)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.cardAlt)
                                .border(0.75.dp, palette.border, RoundedCornerShape(20.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        ) {
                            if (feedbackText.isEmpty()) {
                                Text(
                                    text = "对 v${cur.version} 提修改意见，直接发给助手迭代…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = feedbackText,
                                onValueChange = { feedbackText = it },
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                                cursorBrush = SolidColor(palette.accent),
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        val canSend = feedbackText.trim().isNotEmpty()
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (canSend) palette.accent else palette.cardAlt)
                                .clickable(enabled = canSend) {
                                    val body = feedbackText.trim()
                                    if (body.isNotEmpty()) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val prompt =
                                            "针对页面产物「${cur.title}」（ID: ${cur.id}，当前查看 v${cur.version}）的修改意见：\n$body\n\n请用 apsis-artifact update ${cur.id} 迭代生成新版本。"
                                        feedbackText = ""
                                        dismissWithAnimation { onSendFeedback(prompt) }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送修改意见",
                                tint = if (canSend) Color.White else palette.mutedText,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showVersionSheet && detail != null) {
        val cur = detail!!
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetReveal = rememberSheetReveal(sheetState)
        ModalBottomSheet(
            onDismissRequest = { showVersionSheet = false },
            sheetState = sheetState,
            containerColor = palette.card,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "版本历史（共 ${cur.versions.size} 版）",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(cur.versions, key = { it.version }) { ver ->
                        val isViewing = ver.version == cur.version
                        val isLatest = ver.version == cur.currentVersion
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isViewing) palette.accentSoft else palette.cardAlt)
                                .border(
                                    0.75.dp,
                                    if (isViewing) palette.accent.copy(alpha = 0.45f) else palette.border,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    selectedVersion = ver.version
                                    showVersionSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "v${ver.version}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isViewing) palette.accent else palette.foreground,
                                    )
                                    if (isLatest) {
                                        Text(
                                            text = "最新",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.success,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.success.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                    formatArtifactSize(ver.sizeBytes).takeIf { it.isNotEmpty() }?.let { sz ->
                                        Text(
                                            text = sz,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                        )
                                    }
                                }
                                if (!ver.note.isNullOrBlank()) {
                                    Text(
                                        text = ver.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.foreground.copy(alpha = 0.85f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!isLatest) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(palette.card)
                                        .border(0.6.dp, palette.border, CircleShape)
                                        .clickable {
                                            scope.launch {
                                                onRestoreVersion(cur.id, ver.version)
                                                    .onSuccess { restored ->
                                                        detail = restored
                                                        selectedVersion = restored.currentVersion
                                                        showVersionSheet = false
                                                        Toast.makeText(
                                                            context,
                                                            "已恢复为 v${restored.currentVersion}",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                    .onFailure {
                                                        Toast.makeText(
                                                            context,
                                                            it.message ?: "恢复失败",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                            }
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Restore,
                                        contentDescription = "恢复此版本",
                                        tint = palette.foreground,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = "恢复",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.foreground,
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
private fun ArtifactSourceView(
    kind: String,
    content: String,
    onCopy: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val highlightColors = rememberHighlightColors(palette)
    val lang = when (kind) {
        "markdown" -> "markdown"
        "mermaid" -> "mermaid"
        "svg" -> "xml"
        else -> "html"
    }
    val highlighted = remember(lang, content, highlightColors) {
        if (content.length <= 40_000) highlightCode(lang, content, highlightColors) else null
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.codeBackground),
    ) {
        Text(
            text = highlighted ?: AnnotatedString(content),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 19.sp,
            ),
            color = palette.codeText,
            softWrap = false,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(14.dp),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .clip(CircleShape)
                .background(palette.card.copy(alpha = 0.92f))
                .border(0.75.dp, palette.border, CircleShape)
                .clickable(onClick = onCopy)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "复制源码",
                tint = palette.foreground,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "复制",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.foreground,
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ArtifactHtmlWebView(
    html: String,
    isDark: Boolean,
    desktopViewport: Boolean,
    onBridgeAction: (String) -> Unit,
) {
    val context = LocalContext.current
    val preparedHtml = remember(html, isDark, desktopViewport) {
        injectApsisArtifactShim(html, isDark = isDark, desktopViewport = desktopViewport)
    }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.apply {
                stopLoading()
                removeJavascriptInterface("ApsisArtifactBridge")
                destroy()
            }
            webViewRef.value = null
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(if (isDark) AndroidColor.parseColor("#0D1117") else AndroidColor.WHITE)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    databaseEnabled = false
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    useWideViewPort = desktopViewport
                    loadWithOverviewMode = desktopViewport
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun sendAction(text: String?) {
                            val clean = text?.trim().orEmpty()
                            if (clean.isNotEmpty()) {
                                post { onBridgeAction(clean) }
                            }
                        }
                    },
                    "ApsisArtifactBridge",
                )
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        if (url.startsWith("https://apsis-artifact.local/") || url.startsWith("about:") || url.startsWith("data:")) {
                            return false
                        }
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, request?.url))
                            }.onFailure {
                                Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
                            }
                            return true
                        }
                        return true
                    }
                }
                loadDataWithBaseURL("https://apsis-artifact.local/", preparedHtml, "text/html", "utf-8", null)
                tag = preparedHtml
                webViewRef.value = this
            }
        },
        update = { wv ->
            wv.settings.useWideViewPort = desktopViewport
            wv.settings.loadWithOverviewMode = desktopViewport
            if (wv.tag != preparedHtml) {
                wv.tag = preparedHtml
                wv.loadDataWithBaseURL("https://apsis-artifact.local/", preparedHtml, "text/html", "utf-8", null)
            }
        },
    )
}

internal fun injectApsisArtifactShim(
    rawHtml: String,
    isDark: Boolean,
    desktopViewport: Boolean,
): String {
    val themeName = if (isDark) "dark" else "light"
    val viewportContent = if (desktopViewport) {
        "width=1024, initial-scale=0.38, maximum-scale=3.0, user-scalable=yes"
    } else {
        "width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes"
    }
    val shim = buildString {
        append("<meta name=\"viewport\" content=\"$viewportContent\" />")
        append("<meta name=\"color-scheme\" content=\"$themeName\" />")
        append("<script>(function(){window.apsis={theme:'$themeName',sendAction:function(t){try{if(window.ApsisArtifactBridge&&t){window.ApsisArtifactBridge.sendAction(String(t));}}catch(_){}}};})();</script>")
    }
    val trimmed = rawHtml.trim()
    val hasDoc = trimmed.contains("<html", ignoreCase = true) || trimmed.contains("<!doctype", ignoreCase = true)
    if (!hasDoc) {
        val bg = if (isDark) "#0D1117" else "#FFFFFF"
        val fg = if (isDark) "#E6EDF3" else "#1F2328"
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\" />$shim<style>body{margin:0;padding:16px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:$bg;color:$fg;}</style></head><body>$trimmed</body></html>"
    }
    val headRegex = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    val match = headRegex.find(trimmed)
    return if (match != null) {
        trimmed.substring(0, match.range.last + 1) + shim + trimmed.substring(match.range.last + 1)
    } else {
        shim + trimmed
    }
}

private fun shareArtifactFile(context: android.content.Context, detail: ArtifactDetail) {
    val ext = when (detail.kind) {
        "markdown" -> "md"
        "svg" -> "svg"
        "mermaid" -> "mmd"
        else -> "html"
    }
    val mime = when (detail.kind) {
        "markdown" -> "text/markdown"
        "svg" -> "image/svg+xml"
        "mermaid" -> "text/plain"
        else -> "text/html"
    }
    val safeName = detail.title
        .replace(Regex("""[^\w\u4e00-\u9fa5-]+"""), "_")
        .trim('_')
        .ifEmpty { detail.id }
        .take(40)
    runCatching {
        val dir = File(context.cacheDir, "shared_artifacts").apply { mkdirs() }
        val file = File(dir, "${safeName}_v${detail.version}.$ext")
        file.writeText(detail.content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${detail.title} (v${detail.version})")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享页面产物"))
    }.onFailure {
        // Fallback: plain text share
        runCatching {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, detail.title)
                putExtra(Intent.EXTRA_TEXT, detail.content)
            }
            context.startActivity(Intent.createChooser(fallback, "分享产物源码"))
        }.onFailure {
            Toast.makeText(context, "分享失败", Toast.LENGTH_SHORT).show()
        }
    }
}

/** 工作区页面产物库（ModalBottomSheet）：按项目浏览、搜索、过滤、打开或删除历史产物。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactLibrarySheet(
    artifacts: List<ArtifactSummary>,
    workspaceLabel: String,
    loading: Boolean,
    onRefresh: () -> Unit,
    onOpenArtifact: (String) -> Unit,
    onDeleteArtifact: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDark = palette.canvas.luminance() < 0.18f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    var searchQuery by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf("all") }

    val filtered = remember(artifacts, searchQuery, kindFilter) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        artifacts.filter { item ->
            val kindOk = when (kindFilter) {
                "html" -> item.kind == "html"
                "diagram" -> item.kind == "svg" || item.kind == "mermaid"
                "markdown" -> item.kind == "markdown"
                else -> true
            }
            val queryOk = q.isEmpty() ||
                item.title.lowercase(Locale.ROOT).contains(q) ||
                (item.latestNote?.lowercase(Locale.ROOT)?.contains(q) == true)
            kindOk && queryOk
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetReveal(sheetReveal)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "页面产物",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "$workspaceLabel · 共 ${artifacts.size} 项",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "刷新",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRefresh()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            // Search box
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt)
                    .border(0.75.dp, palette.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索产物标题或版本说明…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Kind filter chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tabs = listOf(
                    "all" to "全部",
                    "html" to "交互页",
                    "diagram" to "图表",
                    "markdown" to "文档",
                )
                for ((key, label) in tabs) {
                    val selected = kindFilter == key
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (selected) palette.accent else palette.mutedText,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.accentSoft else palette.cardAlt)
                            .border(
                                0.75.dp,
                                if (selected) palette.accent.copy(alpha = 0.45f) else palette.border,
                                CircleShape,
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                kindFilter = key
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            if (loading && artifacts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp)
                }
            } else if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = palette.mutedText.copy(alpha = 0.6f),
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = if (artifacts.isEmpty()) "当前工作区还没有页面产物" else "没有匹配的页面产物",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "在对话里让助手生成设计稿、交互原型或可视化报告，会自动存档到这里并支持多版本迭代",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val tint = artifactKindTint(item.kind, isDark)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(placementSpec = MotionTokens.PlacementSpring)
                                .clip(RoundedCornerShape(13.dp))
                                .background(palette.cardAlt)
                                .border(0.75.dp, palette.border, RoundedCornerShape(13.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDismiss()
                                    onOpenArtifact(item.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(tint.copy(alpha = if (isDark) 0.18f else 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = artifactKindIcon(item.kind),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = buildList {
                                    add(artifactKindLabel(item.kind))
                                    add("v${item.currentVersion}")
                                    formatArtifactSize(item.sizeBytes).takeIf { it.isNotEmpty() }?.let { add(it) }
                                    item.latestNote?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" · ")
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDeleteArtifact(item.id)
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除产物",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
