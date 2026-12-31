package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keycode.app.data.ArtifactDetail
import dev.keycode.app.data.ArtifactSummary
import dev.keycode.app.data.DeviceDownloadManager
import dev.keycode.app.data.PreferencesStore
import dev.keycode.app.data.SavedDeviceFile
import dev.keycode.app.data.formatDownloadSize
import dev.keycode.app.data.resolveDownloadMimeType
import dev.keycode.app.data.sanitizeDownloadFileName
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.isThemePackArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

data class ArtifactHostCallbacks(
    val artifactsById: Map<String, ArtifactSummary> = emptyMap(),
    val onOpenArtifact: (String) -> Unit = {},
    val onFetchSummary: suspend (String) -> ArtifactSummary? = { null },
    val onSaveHtmlAsArtifact: ((title: String, html: String) -> Unit)? = null,
)

val LocalArtifactHost = staticCompositionLocalOf { ArtifactHostCallbacks() }

private val ARTIFACT_COMMENT_REGEX = Regex("""^<!--\s*apsis-artifact\s*:\s*(art_[a-zA-Z0-9_-]+)\s*-->$""")
private val ARTIFACT_URI_REGEX = Regex("""^(?:apsis|keycode)://artifact/(art_[a-zA-Z0-9_-]+)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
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

private enum class ArtifactViewerTab { PREVIEW, SOURCE, CONSOLE }

internal enum class ArtifactConsoleLevel { LOG, WARN, ERROR }

internal data class ArtifactConsoleEntry(
    val level: ArtifactConsoleLevel,
    val message: String,
    val line: Int = 0,
)

private data class PendingThemePackDownload(
    val fileName: String,
    val bytes: ByteArray,
    val mimeType: String,
)

/** 全屏交互式页面产物查看器：支持多版本切换、版本恢复、手机/桌面视口切换、JS 控制台诊断、源码查看、导出分享与改稿直发。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactViewerDialog(
    artifactId: String,
    fetchArtifact: suspend (id: String, version: Int?) -> Result<ArtifactDetail>,
    onRestoreVersion: suspend (id: String, version: Int) -> Result<ArtifactDetail>,
    onSendFeedback: ((String) -> Unit)? = null,
    onOpenArtifact: ((String) -> Unit)? = null,
    onActivateThemePack: ((ResolvedThemePack) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scheduler = LocalMotionScheduler.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val appIsDark = palette.canvas.luminance() < 0.18f
    val artifactHost = LocalArtifactHost.current
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0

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

    var currentArtifactId by remember(artifactId) { mutableStateOf(artifactId) }
    val artifactBackStack = remember(artifactId) { mutableStateListOf<String>() }

    fun navigateToArtifact(targetId: String) {
        if (targetId.isBlank() || targetId == currentArtifactId) return
        if (artifactBackStack.size >= 20) {
            artifactBackStack.removeAt(0)
        }
        artifactBackStack.add(currentArtifactId)
        currentArtifactId = targetId
    }

    fun popArtifactBackStack(): Boolean {
        val prev = artifactBackStack.removeLastOrNull() ?: return false
        currentArtifactId = prev
        return true
    }

    var detail by remember(currentArtifactId) { mutableStateOf<ArtifactDetail?>(null) }
    var selectedVersion by remember(currentArtifactId) { mutableStateOf<Int?>(null) }
    var loading by remember(currentArtifactId) { mutableStateOf(true) }
    var loadError by remember(currentArtifactId) { mutableStateOf<String?>(null) }
    var activeTab by remember(currentArtifactId) { mutableStateOf(ArtifactViewerTab.PREVIEW) }
    var desktopViewport by remember(currentArtifactId) { mutableStateOf(false) }
    var previewDarkOverride by remember(currentArtifactId) { mutableStateOf<Boolean?>(null) }
    var immersiveMode by remember(currentArtifactId) { mutableStateOf(false) }
    var feedbackExpanded by remember(currentArtifactId) { mutableStateOf(false) }
    var showVersionSheet by remember(currentArtifactId) { mutableStateOf(false) }
    var showMoreMenu by remember(currentArtifactId) { mutableStateOf(false) }
    var feedbackText by remember(currentArtifactId) { mutableStateOf("") }
    var reloadNonce by remember(currentArtifactId) { mutableIntStateOf(0) }
    var webReloadNonce by remember(currentArtifactId) { mutableIntStateOf(0) }
    var webCanGoBack by remember(currentArtifactId) { mutableStateOf(false) }
    var pendingThemePackDownload by remember { mutableStateOf<PendingThemePackDownload?>(null) }
    var themePackBusy by remember { mutableStateOf(false) }
    var completedDownload by remember { mutableStateOf<SavedDeviceFile?>(null) }

    fun handleArtifactDownload(filename: String, content: String, mimeType: String) {
        scope.launch {
            val decodedRes = runCatching {
                withContext(Dispatchers.IO) {
                    val (bytes, resolvedMimeRaw) = decodeDownloadPayload(content, mimeType)
                    val finalName = sanitizeDownloadFileName(filename, resolvedMimeRaw)
                    val resolvedMime = resolveDownloadMimeType(finalName, resolvedMimeRaw)
                    Triple(finalName, bytes, resolvedMime)
                }
            }
            val (finalName, bytes, resolvedMime) = decodedRes.getOrElse { err ->
                Toast.makeText(context, "保存失败: ${err.message}", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (isThemePackArchive(finalName, bytes)) {
                pendingThemePackDownload = PendingThemePackDownload(finalName, bytes, resolvedMime)
            } else {
                DeviceDownloadManager.saveToDownloads(context, finalName, bytes, resolvedMime)
                    .onSuccess { saved ->
                        completedDownload = saved
                        Toast.makeText(context, "已保存到 ${saved.displayLocation}", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(context, "保存失败: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
            }
        }
    }
    var webGoBackTrigger by remember(currentArtifactId) { mutableStateOf<(() -> Unit)?>(null) }
    var webScreenshotTrigger by remember(currentArtifactId) { mutableStateOf<(() -> Unit)?>(null) }
    val consoleLogs = remember(currentArtifactId) { mutableStateListOf<ArtifactConsoleEntry>() }
    val feedbackFocusRequester = remember { FocusRequester() }
    val errorCount = consoleLogs.count { it.level == ArtifactConsoleLevel.ERROR }
    val effectiveHtmlDark = previewDarkOverride ?: appIsDark
    val liveSummary = artifactHost.artifactsById[currentArtifactId]
    val newerVersionAvailable = detail != null && liveSummary != null && liveSummary.currentVersion > detail!!.currentVersion

    LaunchedEffect(feedbackExpanded) {
        if (feedbackExpanded) {
            runCatching { feedbackFocusRequester.requestFocus() }
        }
    }

    fun appendConsoleEntry(entry: ArtifactConsoleEntry) {
        val last = consoleLogs.lastOrNull()
        if (last != null && last.level == entry.level &&
            (last.message == entry.message || last.message.contains(entry.message) || entry.message.contains(last.message))
        ) {
            return
        }
        if (consoleLogs.size >= 80) {
            consoleLogs.removeAt(0)
        }
        consoleLogs.add(entry)
    }

    LaunchedEffect(currentArtifactId, selectedVersion, reloadNonce) {
        loading = true
        loadError = null
        fetchArtifact(currentArtifactId, selectedVersion)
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
        onDismissRequest = {
            when {
                immersiveMode -> immersiveMode = false
                feedbackExpanded -> feedbackExpanded = false
                activeTab != ArtifactViewerTab.PREVIEW -> activeTab = ArtifactViewerTab.PREVIEW
                detail?.kind == "html" && webCanGoBack -> webGoBackTrigger?.invoke()
                popArtifactBackStack() -> Unit
                else -> dismissWithAnimation()
            }
        },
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
                // Top Bar (collapsible in immersive fullscreen mode)
                androidx.compose.animation.AnimatedVisibility(
                    visible = !immersiveMode,
                    enter = expandVertically() + fadeIn(MotionTokens.ContentEnterFadeTween),
                    exit = shrinkVertically() + fadeOut(MotionTokens.ContentExitFadeTween),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.card)
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (artifactBackStack.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        popArtifactBackStack()
                                    },
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "返回上一个产物",
                                        tint = palette.foreground,
                                    )
                                }
                            }

                            IconButton(
                                onClick = { dismissWithAnimation() },
                                modifier = Modifier.size(38.dp),
                            ) {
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
                                        val modeHint = buildList {
                                            if (cur.kind == "html" && desktopViewport) {
                                                add("1024px")
                                            } else {
                                                add(artifactKindLabel(cur.kind))
                                            }
                                            if (cur.kind == "html" && previewDarkOverride != null) {
                                                add(if (previewDarkOverride == true) "深色预览" else "浅色预览")
                                            }
                                        }.joinToString(" · ")
                                        val highlightedHint = cur.kind == "html" && (desktopViewport || previewDarkOverride != null)
                                        Text(
                                            text = modeHint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (highlightedHint) palette.accent else palette.mutedText,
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
                                    modifier = Modifier.size(36.dp).springPress(0.90f),
                                ) {
                                    Icon(
                                        imageVector = if (desktopViewport) Icons.Rounded.Smartphone else Icons.Rounded.DesktopWindows,
                                        contentDescription = if (desktopViewport) "切回手机视口" else "切换桌面视口",
                                        tint = if (desktopViewport) palette.accent else palette.mutedText,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            // HTML JS Console / Diagnostics toggle (with error badge)
                            if (detail?.kind == "html") {
                                Box(contentAlignment = Alignment.Center) {
                                    IconButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            activeTab = if (activeTab == ArtifactViewerTab.CONSOLE) {
                                                ArtifactViewerTab.PREVIEW
                                            } else {
                                                ArtifactViewerTab.CONSOLE
                                            }
                                        },
                                        modifier = Modifier.size(36.dp).springPress(0.90f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = "JS 控制台",
                                            tint = when {
                                                activeTab == ArtifactViewerTab.CONSOLE -> palette.accent
                                                errorCount > 0 -> palette.danger
                                                else -> palette.mutedText
                                            },
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                    if (errorCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = (-3).dp, y = 4.dp)
                                                .clip(CircleShape)
                                                .background(palette.danger)
                                                .padding(horizontal = 4.dp, vertical = 0.5.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (errorCount > 9) "9+" else "$errorCount",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    lineHeight = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = Color.White,
                                            )
                                        }
                                    }
                                }
                            }

                            // Preview / Source toggle
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTab = if (activeTab == ArtifactViewerTab.SOURCE) {
                                        ArtifactViewerTab.PREVIEW
                                    } else {
                                        ArtifactViewerTab.SOURCE
                                    }
                                },
                                modifier = Modifier.size(36.dp).springPress(0.90f),
                            ) {
                                Icon(
                                    imageVector = if (activeTab == ArtifactViewerTab.SOURCE) Icons.Rounded.Visibility else Icons.Rounded.Code,
                                    contentDescription = if (activeTab == ArtifactViewerTab.SOURCE) "返回预览" else "查看源码",
                                    tint = if (activeTab == ArtifactViewerTab.SOURCE) palette.accent else palette.foreground,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            // More actions menu (Immersive / Preview Theme / Reload / Open in Browser / Share / Version History)
                            Box {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        showMoreMenu = true
                                    },
                                    modifier = Modifier.size(36.dp).springPress(0.90f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "更多操作",
                                        tint = palette.foreground,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    containerColor = palette.card,
                                ) {
                                    val cur = detail
                                    if (cur?.kind == "html") {
                                        DropdownMenuItem(
                                            text = { Text("沉浸全屏画布", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Fullscreen,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                activeTab = ArtifactViewerTab.PREVIEW
                                                feedbackExpanded = false
                                                immersiveMode = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (effectiveHtmlDark) "切换浅色预览" else "切换深色预览",
                                                    color = palette.foreground,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (effectiveHtmlDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                val target = !effectiveHtmlDark
                                                previewDarkOverride = if (target == appIsDark) null else target
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("重新加载页面", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                activeTab = ArtifactViewerTab.PREVIEW
                                                webReloadNonce++
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("分享当前画面截图", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Image,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                activeTab = ArtifactViewerTab.PREVIEW
                                                webScreenshotTrigger?.invoke()
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("在外部浏览器打开", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.OpenInBrowser,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                openArtifactInBrowser(context, cur)
                                            },
                                        )
                                    }
                                    if (cur != null) {
                                        DropdownMenuItem(
                                            text = { Text("导出 / 分享文件", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Share,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                shareArtifactFile(context, cur)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("版本历史 (${cur.versions.size})", color = palette.foreground) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.History,
                                                    contentDescription = null,
                                                    tint = palette.foreground,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                showMoreMenu = false
                                                showVersionSheet = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.75.dp, color = palette.border)
                    }
                }

                // Live SSE new-version banner when Agent updates this artifact while viewer is open
                androidx.compose.animation.AnimatedVisibility(
                    visible = newerVersionAvailable && !immersiveMode,
                    enter = expandVertically() + fadeIn(MotionTokens.ContentEnterFadeTween),
                    exit = shrinkVertically() + fadeOut(MotionTokens.ContentExitFadeTween),
                ) {
                    val nextVer = liveSummary?.currentVersion ?: return@AnimatedVisibility
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.accentSoft)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedVersion = null
                                    reloadNonce++
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NewReleases,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "检测到助手已生成新版本 v$nextVer",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "立即更新",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                        HorizontalDivider(thickness = 0.75.dp, color = palette.accent.copy(alpha = 0.22f))
                    }
                }

                // Main Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val cur = detail
                    if (cur != null && cur.kind == "html") {
                        // Keep WebView persistently mounted across Preview <-> Source <-> Console
                        // so interactive DOM state, tabs, form inputs, and scroll offset are never lost.
                        key(cur.id) {
                            ArtifactHtmlWebView(
                                artifactId = cur.id,
                                title = cur.title,
                                version = cur.version,
                                html = cur.content,
                                isDark = effectiveHtmlDark,
                                desktopViewport = desktopViewport,
                                reloadNonce = webReloadNonce,
                                pausedByOverlay = activeTab != ArtifactViewerTab.PREVIEW,
                                onBridgeAction = { actionText ->
                                    if (onSendFeedback != null && actionText.isNotBlank()) {
                                        dismissWithAnimation { onSendFeedback(actionText) }
                                    }
                                },
                                onOpenArtifact = { targetId ->
                                    navigateToArtifact(targetId)
                                },
                                onConsoleEntry = ::appendConsoleEntry,
                                onClearConsole = { consoleLogs.clear() },
                                onCanGoBackChanged = { canBack, goBackFn ->
                                    webCanGoBack = canBack
                                    webGoBackTrigger = goBackFn
                                },
                                onBindScreenshotAction = { fn ->
                                    webScreenshotTrigger = fn
                                },
                                onRequestDownload = ::handleArtifactDownload,
                            )
                        }
                        ArtifactTelemetryBar(
                            active = loading,
                            progress = null,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )

                        androidx.compose.animation.AnimatedVisibility(
                            visible = activeTab == ArtifactViewerTab.SOURCE,
                            enter = fadeIn(MotionTokens.ContentEnterFadeTween) +
                                slideInVertically(initialOffsetY = { it / 28 }, animationSpec = MotionTokens.PageSlideSpring),
                            exit = fadeOut(MotionTokens.ContentExitFadeTween),
                        ) {
                            ArtifactSourceView(
                                kind = cur.kind,
                                content = cur.content,
                                onCopy = {
                                    clipboard.setText(AnnotatedString(cur.content))
                                    Toast.makeText(context, "已复制源码", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = activeTab == ArtifactViewerTab.CONSOLE,
                            enter = fadeIn(MotionTokens.ContentEnterFadeTween) +
                                slideInVertically(initialOffsetY = { it / 28 }, animationSpec = MotionTokens.PageSlideSpring),
                            exit = fadeOut(MotionTokens.ContentExitFadeTween),
                        ) {
                            ArtifactConsoleView(
                                entries = consoleLogs,
                                onClear = { consoleLogs.clear() },
                                onCopyAll = {
                                    val text = consoleLogs.joinToString("\n") { formatConsoleLine(it) }
                                    clipboard.setText(AnnotatedString(text))
                                    Toast.makeText(context, "已复制控制台日志", Toast.LENGTH_SHORT).show()
                                },
                                onSendErrorsToAgent = if (onSendFeedback != null && errorCount > 0) {
                                    {
                                        val errLines = consoleLogs
                                            .filter { it.level == ArtifactConsoleLevel.ERROR }
                                            .takeLast(12)
                                            .joinToString("\n") { formatConsoleLine(it) }
                                        val prompt =
                                            "页面产物「${cur.title}」（ID: ${cur.id}，v${cur.version}）运行时出现以下 JS 报错，请修复后用 apsis-artifact update ${cur.id} 更新：\n```\n$errLines\n```"
                                        dismissWithAnimation { onSendFeedback(prompt) }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    } else {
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

                                        else -> {
                                            val parentUriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                            val safeArtifactUriHandler = remember(parentUriHandler, context, onOpenArtifact) {
                                                object : androidx.compose.ui.platform.UriHandler {
                                                    override fun openUri(uri: String) {
                                                        val trimmed = uri.trim()
                                                        parseArtifactSchemeId(trimmed)?.let { targetId ->
                                                            (onOpenArtifact ?: artifactHost.onOpenArtifact)?.invoke(targetId)
                                                            return
                                                        }
                                                        val lower = trimmed.lowercase(Locale.ROOT)
                                                        if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                                                            dispatchAppDeepLinkToMainActivity(context, trimmed)
                                                            return
                                                        }
                                                        if (lower.startsWith("intent:") || lower.startsWith("file://") ||
                                                            lower.startsWith("javascript:") || lower.startsWith("data:") ||
                                                            lower.startsWith("content:")
                                                        ) {
                                                            openExternalUriSafely(context, trimmed)
                                                            return
                                                        }
                                                        runCatching { parentUriHandler.openUri(trimmed) }.onFailure {
                                                            openExternalUriSafely(context, trimmed)
                                                        }
                                                    }
                                                }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                            ) {
                                                androidx.compose.runtime.CompositionLocalProvider(
                                                    androidx.compose.ui.platform.LocalUriHandler provides safeArtifactUriHandler,
                                                ) {
                                                    MarkdownView(text = cur.content, selectable = true)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Immersive exit pill (top-end)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = immersiveMode,
                        enter = fadeIn(MotionTokens.ContentEnterFadeTween),
                        exit = fadeOut(MotionTokens.ContentExitFadeTween),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.card.copy(alpha = 0.88f))
                                .border(0.75.dp, palette.border, CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    immersiveMode = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FullscreenExit,
                                contentDescription = "退出沉浸全屏",
                                tint = palette.foreground,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "退出沉浸",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                            )
                        }
                    }

                    // Compact floating "改稿" pill when feedback bar is collapsed (hides automatically when WebView keyboard is active)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = onSendFeedback != null && cur != null && !feedbackExpanded && !immersiveMode && !imeVisible && activeTab == ArtifactViewerTab.PREVIEW,
                        enter = fadeIn(MotionTokens.ContentEnterFadeTween) + scaleIn(initialScale = 0.92f),
                        exit = fadeOut(MotionTokens.ContentExitFadeTween),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.card.copy(alpha = 0.94f))
                                .border(0.8.dp, palette.accent.copy(alpha = 0.35f), CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    feedbackExpanded = true
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "提修改意见",
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "改稿",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                    }
                }

                // Quick Revision / Feedback Bar (expandable on demand so it never steals vertical space from WebView inputs)
                androidx.compose.animation.AnimatedVisibility(
                    visible = onSendFeedback != null && detail != null && feedbackExpanded && !immersiveMode,
                    enter = expandVertically() + fadeIn(MotionTokens.ContentEnterFadeTween),
                    exit = shrinkVertically() + fadeOut(MotionTokens.ContentExitFadeTween),
                ) {
                    val cur = detail ?: return@AnimatedVisibility
                    Column {
                        HorizontalDivider(thickness = 0.75.dp, color = palette.border)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.card)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    feedbackExpanded = false
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "收起改稿栏",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(feedbackFocusRequester),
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
                                        if (body.isNotEmpty() && onSendFeedback != null) {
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
    }

    if (showVersionSheet && detail != null) {
        val cur = detail!!
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetReveal = rememberSheetReveal(sheetState)
        ApsisModalBottomSheet(
            onDismissRequest = { showVersionSheet = false },
            sheetState = sheetState,
            glassContainerColor = palette.card,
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

    pendingThemePackDownload?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!themePackBusy) pendingThemePackDownload = null },
            containerColor = palette.card,
            title = {
                Text(
                    text = "检测到 Apsis 主题包",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "大小：${formatDownloadSize(item.bytes.size.toLong())}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.mutedText,
                    )
                    Text(
                        text = "可直接导入并应用此主题包，或保存到手机下载目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.foreground.copy(alpha = 0.85f),
                    )
                    if (themePackBusy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            color = palette.accent,
                        )
                    }
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        enabled = !themePackBusy,
                        onClick = {
                            themePackBusy = true
                            scope.launch {
                                val res = ThemePackRepository.importFromBytes(context, item.bytes)
                                res.onSuccess { pack ->
                                    if (onActivateThemePack != null) {
                                        onActivateThemePack(pack)
                                    } else {
                                        PreferencesStore(context.applicationContext).activateThemePack(
                                            packId = pack.id,
                                            suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                                        )
                                    }
                                    themePackBusy = false
                                    pendingThemePackDownload = null
                                    Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    themePackBusy = false
                                    Toast.makeText(context, "导入失败: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("一键导入并启用", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        enabled = !themePackBusy,
                        onClick = {
                            themePackBusy = true
                            scope.launch {
                                DeviceDownloadManager.saveToDownloads(context, item.fileName, item.bytes, item.mimeType)
                                    .onSuccess { saved ->
                                        themePackBusy = false
                                        pendingThemePackDownload = null
                                        Toast.makeText(context, "已保存到 ${saved.displayLocation}", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure { err ->
                                        themePackBusy = false
                                        Toast.makeText(context, "保存失败: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("保存到下载目录", color = palette.foreground)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            enabled = !themePackBusy,
                            onClick = {
                                DeviceDownloadManager.shareFile(context, item.fileName, item.bytes, item.mimeType)
                                pendingThemePackDownload = null
                            },
                        ) {
                            Text("系统分享", color = palette.accent)
                        }
                        TextButton(
                            enabled = !themePackBusy,
                            onClick = { pendingThemePackDownload = null },
                        ) {
                            Text("取消", color = palette.mutedText)
                        }
                    }
                }
            },
        )
    }

    completedDownload?.let { saved ->
        AlertDialog(
            onDismissRequest = { completedDownload = null },
            containerColor = palette.card,
            title = {
                Text(
                    text = "文件已保存",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = saved.fileName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "保存位置：${saved.displayLocation}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.foreground.copy(alpha = 0.85f),
                    )
                    Text(
                        text = "大小：${formatDownloadSize(saved.sizeBytes.toLong())}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.mutedText,
                    )
                }
            },
            dismissButton = if (saved.shareFile != null) {
                {
                    TextButton(
                        onClick = {
                            DeviceDownloadManager.shareExistingFile(context, saved.shareFile, saved.mimeType)
                            completedDownload = null
                        },
                    ) {
                        Text("系统分享", color = palette.accent)
                    }
                }
            } else {
                null
            },
            confirmButton = {
                TextButton(onClick = { completedDownload = null }) {
                    Text("完成", color = palette.accent, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

@Composable
private fun ArtifactSourceView(
    kind: String,
    content: String,
    onCopy: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val highlightColors = rememberHighlightColors(palette)
    var softWrap by remember { mutableStateOf(false) }
    val lang = when (kind) {
        "markdown" -> "markdown"
        "mermaid" -> "mermaid"
        "svg" -> "xml"
        else -> "html"
    }
    val lineCount = remember(content) { content.count { it == '\n' } + 1 }
    val sizeLabel = remember(content) { formatArtifactSize(content.toByteArray(Charsets.UTF_8).size) }
    val highlighted = remember(lang, content, highlightColors) {
        if (content.length <= 40_000) highlightCode(lang, content, highlightColors) else null
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.codeBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.card)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (sizeLabel.isNotEmpty()) "$lineCount 行 · $sizeLabel" else "$lineCount 行",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (softWrap) "已换行" else "自动换行",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (softWrap) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (softWrap) palette.accent else palette.mutedText,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (softWrap) palette.accentSoft else palette.cardAlt)
                        .border(
                            0.6.dp,
                            if (softWrap) palette.accent.copy(alpha = 0.45f) else palette.border,
                            CircleShape,
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            softWrap = !softWrap
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.cardAlt)
                        .border(0.6.dp, palette.border, CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCopy()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制源码",
                        tint = palette.foreground,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "复制",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = palette.border)

        val hScroll = rememberScrollState()
        Text(
            text = highlighted ?: AnnotatedString(content),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                lineHeight = 19.sp,
            ),
            color = palette.codeText,
            softWrap = softWrap,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .then(if (softWrap) Modifier else Modifier.horizontalScroll(hScroll))
                .padding(14.dp),
        )
    }
}

private fun formatConsoleLine(entry: ArtifactConsoleEntry): String {
    val prefix = when (entry.level) {
        ArtifactConsoleLevel.ERROR -> "[ERROR]"
        ArtifactConsoleLevel.WARN -> "[WARN]"
        ArtifactConsoleLevel.LOG -> "[LOG]"
    }
    return if (entry.line > 0) "$prefix (L${entry.line}) ${entry.message}" else "$prefix ${entry.message}"
}

@Composable
private fun ArtifactConsoleView(
    entries: List<ArtifactConsoleEntry>,
    onClear: () -> Unit,
    onCopyAll: () -> Unit,
    onSendErrorsToAgent: (() -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val errorCount = entries.count { it.level == ArtifactConsoleLevel.ERROR }
    var errorsOnly by remember { mutableStateOf(false) }
    val visibleEntries = remember(entries.size, errorsOnly, errorCount) {
        if (errorsOnly && errorCount > 0) {
            entries.filter { it.level == ArtifactConsoleLevel.ERROR }
        } else {
            entries
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.codeBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.card)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "JS 控制台",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                if (errorCount > 0) {
                    Text(
                        text = "$errorCount 个错误",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.danger,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.danger.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (errorCount > 0 && entries.size > errorCount) {
                    Text(
                        text = if (errorsOnly) "看全部" else "仅看报错",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (errorsOnly) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (errorsOnly) palette.danger else palette.mutedText,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (errorsOnly) palette.danger.copy(alpha = 0.14f) else palette.cardAlt)
                            .border(
                                0.6.dp,
                                if (errorsOnly) palette.danger.copy(alpha = 0.4f) else palette.border,
                                CircleShape,
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                errorsOnly = !errorsOnly
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
                if (entries.isNotEmpty()) {
                    Text(
                        text = "复制",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.cardAlt)
                            .border(0.6.dp, palette.border, CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCopyAll()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.mutedText,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.cardAlt)
                            .border(0.6.dp, palette.border, CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onClear()
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = palette.border)

        if (onSendErrorsToAgent != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.danger.copy(alpha = 0.10f))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSendErrorsToAgent()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = palette.danger,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "把这 $errorCount 条报错发给助手自动修复",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.danger,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = null,
                    tint = palette.danger,
                    modifier = Modifier.size(14.dp),
                )
            }
            HorizontalDivider(thickness = 0.75.dp, color = palette.danger.copy(alpha = 0.25f))
        }

        if (visibleEntries.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无 JS 控制台输出或运行时报错",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(visibleEntries.size) { index ->
                    val entry = visibleEntries[index]
                    val accent = when (entry.level) {
                        ArtifactConsoleLevel.ERROR -> palette.danger
                        ArtifactConsoleLevel.WARN -> Color(0xFFF59E0B)
                        ArtifactConsoleLevel.LOG -> palette.codeText
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when (entry.level) {
                                    ArtifactConsoleLevel.ERROR -> palette.danger.copy(alpha = 0.10f)
                                    ArtifactConsoleLevel.WARN -> Color(0xFFF59E0B).copy(alpha = 0.10f)
                                    ArtifactConsoleLevel.LOG -> Color.Transparent
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = formatConsoleLine(entry),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                lineHeight = 17.sp,
                            ),
                            color = accent,
                        )
                    }
                }
            }
        }
    }
}

private class ApsisArtifactJsBridge(
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    @Volatile var onAction: (String) -> Unit = {},
    @Volatile var onCopyText: (String) -> Boolean = { false },
    @Volatile var onToast: (String) -> Unit = {},
    @Volatile var onHaptic: (String) -> Unit = {},
    @Volatile var onOpenArtifact: (String) -> Unit = {},
    @Volatile var onDownloadFile: (String, String, String) -> Boolean = { _, _, _ -> false },
    @Volatile var onRuntimeError: (String, Int) -> Unit = { _, _ -> },
) {
    @JavascriptInterface
    fun sendAction(text: String?) {
        val clean = text?.trim().orEmpty()
        if (clean.isNotEmpty()) {
            mainHandler.post { onAction(clean) }
        }
    }

    @JavascriptInterface
    fun copyText(text: String?): Boolean {
        val clean = text ?: return false
        mainHandler.post { onCopyText(clean) }
        return true
    }

    @JavascriptInterface
    fun toast(message: String?) {
        val clean = message?.trim().orEmpty().take(160)
        if (clean.isNotEmpty()) {
            mainHandler.post { onToast(clean) }
        }
    }

    @JavascriptInterface
    fun haptic(style: String?) {
        val clean = style?.trim().orEmpty().lowercase(Locale.ROOT)
        mainHandler.post { onHaptic(clean) }
    }

    @JavascriptInterface
    fun openArtifact(id: String?) {
        val clean = id?.trim().orEmpty()
        val parsed = parseArtifactSchemeId(clean) ?: clean.takeIf { it.startsWith("art_") }
        if (!parsed.isNullOrBlank()) {
            mainHandler.post { onOpenArtifact(parsed) }
        }
    }

    @JavascriptInterface
    fun downloadFile(filename: String?, content: String?, mimeType: String?): Boolean {
        val name = filename?.trim().orEmpty().ifEmpty { "export.txt" }
        val payload = content ?: return false
        if (payload.length > 12 * 1024 * 1024) return false
        val mime = mimeType?.trim().orEmpty().ifEmpty { "application/octet-stream" }
        mainHandler.post { onDownloadFile(name, payload, mime) }
        return true
    }

    @JavascriptInterface
    fun reportError(message: String?, line: Int) {
        val clean = message?.trim().orEmpty().take(500)
        if (clean.isNotEmpty()) {
            mainHandler.post { onRuntimeError(clean, line) }
        }
    }
}

private sealed interface PendingWebJsDialog {
    fun cancelSafely()

    data class Alert(val message: String, val result: JsResult) : PendingWebJsDialog {
        override fun cancelSafely() = runCatching { result.cancel() }.let {}
    }

    data class Confirm(val message: String, val result: JsResult) : PendingWebJsDialog {
        override fun cancelSafely() = runCatching { result.cancel() }.let {}
    }

    data class Prompt(
        val message: String,
        val defaultValue: String,
        val result: JsPromptResult,
    ) : PendingWebJsDialog {
        override fun cancelSafely() = runCatching { result.cancel() }.let {}
    }
}

// 桥接方法已全部标注 @JavascriptInterface 且 proguard 已 keep；private class 在 Lint 静态类型解析下会误报 T 无注解方法
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun ArtifactHtmlWebView(
    artifactId: String,
    title: String,
    version: Int,
    html: String,
    isDark: Boolean,
    desktopViewport: Boolean,
    reloadNonce: Int,
    pausedByOverlay: Boolean,
    onBridgeAction: (String) -> Unit,
    onOpenArtifact: (String) -> Unit,
    onConsoleEntry: (ArtifactConsoleEntry) -> Unit,
    onClearConsole: () -> Unit,
    onCanGoBackChanged: (Boolean, (() -> Unit)?) -> Unit,
    onBindScreenshotAction: ((() -> Unit)?) -> Unit,
    onRequestDownload: (String, String, String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val styleName = "glass"
    val accentHex = remember(palette.accent) {
        String.format(Locale.ROOT, "#%06X", palette.accent.toArgb() and 0xFFFFFF)
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestBridgeAction by rememberUpdatedState(onBridgeAction)
    val latestOpenArtifact by rememberUpdatedState(onOpenArtifact)
    val latestConsoleEntry by rememberUpdatedState(onConsoleEntry)
    val latestClearConsole by rememberUpdatedState(onClearConsole)
    val latestCanGoBackChanged by rememberUpdatedState(onCanGoBackChanged)
    val latestBindScreenshot by rememberUpdatedState(onBindScreenshotAction)
    val latestRequestDownload by rememberUpdatedState(onRequestDownload)
    val latestTitle by rememberUpdatedState(title)
    val latestVersion by rememberUpdatedState(version)

    val safeArtifactSlug = remember(artifactId) {
        artifactId.replace(Regex("[^a-zA-Z0-9_-]"), "").ifEmpty { "default" }
    }
    val baseUrl = remember(safeArtifactSlug) { "https://apsis-artifact.local/$safeArtifactSlug/" }
    val preparedHtml = remember(html, isDark, desktopViewport, artifactId, version, styleName, accentHex) {
        injectApsisArtifactShim(
            rawHtml = html,
            isDark = isDark,
            desktopViewport = desktopViewport,
            artifactId = artifactId,
            version = version,
            uiStyle = styleName,
            accentHex = accentHex,
        )
    }
    val loadKey = "$artifactId:v$version:d$desktopViewport:dark$isDark:s$styleName:r$reloadNonce:${preparedHtml.hashCode()}"
    val bgColor = if (isDark) Color(0xFF0D1117) else Color.White
    val bgArgb = if (isDark) AndroidColor.parseColor("#0D1117") else AndroidColor.WHITE

    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var pageLoaded by remember { mutableStateOf(false) }
    var lifecyclePaused by remember { mutableStateOf(false) }
    var pendingJsDialog by remember { mutableStateOf<PendingWebJsDialog?>(null) }
    var pendingFileChooser by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val bridge: ApsisArtifactJsBridge = remember { ApsisArtifactJsBridge() }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        val callback = pendingFileChooser
        pendingFileChooser = null
        if (callback == null) return@rememberLauncherForActivityResult
        val uris = if (activityResult.resultCode == Activity.RESULT_OK) {
            val data = activityResult.data
            val clipData = data?.clipData
            when {
                clipData != null && clipData.itemCount > 0 ->
                    Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> WebChromeClient.FileChooserParams.parseResult(activityResult.resultCode, data)
            }
        } else {
            null
        }
        runCatching { callback.onReceiveValue(uris) }
    }

    val webAlphaState = animateFloatAsState(
        targetValue = if (pageLoaded || loadProgress >= 90) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "artifact-web-reveal",
    )

    // Keep bridge callbacks fresh without recreating the WebView.
    SideEffectBridgeBinder(
        bridge = bridge,
        webViewProvider = { webViewRef.value },
        context = context,
        onAction = { latestBridgeAction(it) },
        onOpenArtifact = { latestOpenArtifact(it) },
        onRuntimeError = { msg, line ->
            latestConsoleEntry(ArtifactConsoleEntry(ArtifactConsoleLevel.ERROR, msg, line))
        },
        onDownloadFile = { filename, content, mimeType ->
            latestRequestDownload(filename, content, mimeType)
        },
    )

    SideEffect {
        val wv = webViewRef.value
        latestBindScreenshot(
            if (wv != null) {
                { captureAndShareWebViewScreenshot(context, wv, latestTitle, latestVersion) }
            } else {
                null
            },
        )
    }

    // Pause WebView when either app goes to background or Source/Console overlay covers Preview.
    LaunchedEffect(pausedByOverlay, lifecyclePaused, webViewRef.value) {
        val wv = webViewRef.value ?: return@LaunchedEffect
        if (pausedByOverlay || lifecyclePaused) {
            wv.onPause()
        } else {
            wv.onResume()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> lifecyclePaused = true
                Lifecycle.Event.ON_START -> lifecyclePaused = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingJsDialog?.cancelSafely()
            pendingJsDialog = null
            runCatching { pendingFileChooser?.onReceiveValue(null) }
            pendingFileChooser = null
            latestBindScreenshot(null)
            latestCanGoBackChanged(false, null)
            webViewRef.value?.apply {
                stopLoading()
                removeJavascriptInterface("ApsisArtifactBridge")
                destroy()
            }
            webViewRef.value = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = webAlphaState.value },
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setLayerType(View.LAYER_TYPE_NONE, null)
                    setBackgroundColor(bgArgb)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = true
                        // Always enable wide viewport so <meta name="viewport"> is honored in both Mobile & Desktop modes.
                        useWideViewPort = true
                        loadWithOverviewMode = desktopViewport
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        mediaPlaybackRequiresUserGesture = false
                        offscreenPreRaster = false
                    }
                    addJavascriptInterface(bridge, "ApsisArtifactBridge")
                    setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                        val rawUrl = url.orEmpty()
                        val guessedName = runCatching {
                            URLUtil.guessFileName(rawUrl, contentDisposition, mimeType)
                        }.getOrNull().orEmpty().ifEmpty { "artifact_export" }
                        when {
                            rawUrl.startsWith("data:", ignoreCase = true) -> {
                                latestRequestDownload(
                                    guessedName,
                                    rawUrl,
                                    mimeType.orEmpty(),
                                )
                            }

                            rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> {
                                openExternalUriSafely(ctx, rawUrl, "无法打开下载链接")
                            }
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress.coerceIn(0, 100)
                        }

                        override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                            val msg = cm?.message()?.trim().orEmpty()
                            if (msg.isNotEmpty()) {
                                val level = when (cm?.messageLevel()) {
                                    ConsoleMessage.MessageLevel.ERROR -> ArtifactConsoleLevel.ERROR
                                    ConsoleMessage.MessageLevel.WARNING -> ArtifactConsoleLevel.WARN
                                    else -> ArtifactConsoleLevel.LOG
                                }
                                latestConsoleEntry(ArtifactConsoleEntry(level, msg, cm?.lineNumber() ?: 0))
                            }
                            return true
                        }

                        override fun onJsAlert(
                            view: WebView?,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            if (result == null) return false
                            pendingJsDialog?.cancelSafely()
                            pendingJsDialog = PendingWebJsDialog.Alert(message.orEmpty(), result)
                            return true
                        }

                        override fun onJsConfirm(
                            view: WebView?,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            if (result == null) return false
                            pendingJsDialog?.cancelSafely()
                            pendingJsDialog = PendingWebJsDialog.Confirm(message.orEmpty(), result)
                            return true
                        }

                        override fun onJsPrompt(
                            view: WebView?,
                            url: String?,
                            message: String?,
                            defaultValue: String?,
                            result: JsPromptResult?,
                        ): Boolean {
                            if (result == null) return false
                            pendingJsDialog?.cancelSafely()
                            pendingJsDialog = PendingWebJsDialog.Prompt(
                                message = message.orEmpty(),
                                defaultValue = defaultValue.orEmpty(),
                                result = result,
                            )
                            return true
                        }

                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?,
                        ): Boolean {
                            val wv = view ?: return false
                            return attachWebViewWindowOpenRouter(wv, resultMsg) { rawUrl ->
                                parseArtifactSchemeId(rawUrl)?.let { targetId ->
                                    latestOpenArtifact(targetId)
                                    return@attachWebViewWindowOpenRouter
                                }
                                val lower = rawUrl.lowercase(Locale.ROOT)
                                if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                                    dispatchAppDeepLinkToMainActivity(ctx, rawUrl)
                                } else {
                                    openExternalUriSafely(ctx, rawUrl)
                                }
                            }
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?,
                        ): Boolean {
                            if (filePathCallback == null) return false
                            runCatching { pendingFileChooser?.onReceiveValue(null) }
                            pendingFileChooser = filePathCallback
                            val intent = runCatching { fileChooserParams?.createIntent() }.getOrNull()
                                ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "*/*"
                                }
                            return runCatching {
                                fileChooserLauncher.launch(intent)
                                true
                            }.getOrElse {
                                pendingFileChooser = null
                                runCatching { filePathCallback.onReceiveValue(null) }
                                Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
                                false
                            }
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val uri = request?.url ?: return false
                            val url = uri.toString()
                            parseArtifactSchemeId(url)?.let { targetId ->
                                latestOpenArtifact(targetId)
                                return true
                            }
                            if (url.startsWith("https://apsis-artifact.local/") ||
                                url.startsWith("about:") ||
                                url.startsWith("data:")
                            ) {
                                return false
                            }
                            val lower = url.lowercase(Locale.ROOT)
                            if (lower.startsWith("apsis://") || lower.startsWith("keycode://")) {
                                dispatchAppDeepLinkToMainActivity(ctx, url)
                                return true
                            }
                            if (lower.startsWith("intent:") ||
                                lower.startsWith("http://") ||
                                lower.startsWith("https://") ||
                                lower.startsWith("mailto:") ||
                                lower.startsWith("tel:") ||
                                lower.startsWith("sms:") ||
                                lower.startsWith("geo:")
                            ) {
                                openExternalUriSafely(ctx, url)
                                return true
                            }
                            return true
                        }

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean,
                        ) {
                            val wv = view ?: return
                            latestCanGoBackChanged(wv.canGoBack()) {
                                if (wv.canGoBack()) wv.goBack()
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (view == null || url == "about:blank") return
                            pageLoaded = true
                            loadProgress = 100
                            latestCanGoBackChanged(view.canGoBack()) {
                                if (view.canGoBack()) view.goBack()
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            val failedUrl = request?.url?.toString().orEmpty()
                            if (failedUrl.isNotEmpty() && !failedUrl.startsWith("https://apsis-artifact.local/")) {
                                val desc = error?.description?.toString().orEmpty().ifEmpty { "加载失败" }
                                latestConsoleEntry(
                                    ArtifactConsoleEntry(
                                        level = ArtifactConsoleLevel.WARN,
                                        message = "外部资源加载失败 ($desc): $failedUrl",
                                    ),
                                )
                            }
                        }
                    }
                    latestClearConsole()
                    loadProgress = 10
                    pageLoaded = false
                    loadDataWithBaseURL(baseUrl, preparedHtml, "text/html", "utf-8", null)
                    tag = loadKey
                    webViewRef.value = this
                }
            },
            update = { wv ->
                wv.setBackgroundColor(bgArgb)
                wv.settings.useWideViewPort = true
                wv.settings.loadWithOverviewMode = desktopViewport
                if (wv.tag != loadKey) {
                    wv.tag = loadKey
                    latestClearConsole()
                    loadProgress = 10
                    pageLoaded = false
                    wv.stopLoading()
                    wv.setInitialScale(0)
                    wv.scrollTo(0, 0)
                    wv.clearHistory()
                    latestCanGoBackChanged(false, null)
                    wv.loadDataWithBaseURL(baseUrl, preparedHtml, "text/html", "utf-8", null)
                }
            },
        )

        ArtifactTelemetryBar(
            active = !pageLoaded && loadProgress in 1..99,
            progress = if (loadProgress in 1..99) loadProgress / 100f else null,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }

    pendingJsDialog?.let { dlg ->
        when (dlg) {
            is PendingWebJsDialog.Alert -> {
                AlertDialog(
                    onDismissRequest = {
                        dlg.result.confirm()
                        pendingJsDialog = null
                    },
                    containerColor = palette.card,
                    title = {
                        Text(
                            text = "页面提示",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    },
                    text = {
                        Text(
                            text = dlg.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.foreground.copy(alpha = 0.88f),
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                dlg.result.confirm()
                                pendingJsDialog = null
                            },
                        ) {
                            Text("知道了", color = palette.accent, fontWeight = FontWeight.SemiBold)
                        }
                    },
                )
            }

            is PendingWebJsDialog.Confirm -> {
                AlertDialog(
                    onDismissRequest = {
                        dlg.result.cancel()
                        pendingJsDialog = null
                    },
                    containerColor = palette.card,
                    title = {
                        Text(
                            text = "确认操作",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    },
                    text = {
                        Text(
                            text = dlg.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.foreground.copy(alpha = 0.88f),
                        )
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                dlg.result.cancel()
                                pendingJsDialog = null
                            },
                        ) {
                            Text("取消", color = palette.mutedText)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                dlg.result.confirm()
                                pendingJsDialog = null
                            },
                        ) {
                            Text("确定", color = palette.accent, fontWeight = FontWeight.SemiBold)
                        }
                    },
                )
            }

            is PendingWebJsDialog.Prompt -> {
                var promptInput by remember(dlg) { mutableStateOf(dlg.defaultValue) }
                AlertDialog(
                    onDismissRequest = {
                        dlg.result.cancel()
                        pendingJsDialog = null
                    },
                    containerColor = palette.card,
                    title = {
                        Text(
                            text = "页面输入",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (dlg.message.isNotEmpty()) {
                                Text(
                                    text = dlg.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.foreground.copy(alpha = 0.88f),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardAlt)
                                    .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                BasicTextField(
                                    value = promptInput,
                                    onValueChange = { promptInput = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.foreground),
                                    cursorBrush = SolidColor(palette.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                dlg.result.cancel()
                                pendingJsDialog = null
                            },
                        ) {
                            Text("取消", color = palette.mutedText)
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                dlg.result.confirm(promptInput)
                                pendingJsDialog = null
                            },
                        ) {
                            Text("确定", color = palette.accent, fontWeight = FontWeight.SemiBold)
                        }
                    },
                )
            }
        }
    }
}

private fun captureAndShareWebViewScreenshot(
    context: Context,
    webView: WebView,
    title: String,
    version: Int,
) {
    val w = webView.width
    val h = webView.height
    if (w <= 0 || h <= 0) {
        Toast.makeText(context, "页面尚未绘制完成", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        webView.draw(canvas)
        val dir = File(context.cacheDir, "shared_artifacts").apply { mkdirs() }
        val safeName = title
            .replace(Regex("""[^\w\u4e00-\u9fa5-]+"""), "_")
            .trim('_')
            .ifEmpty { "artifact" }
            .take(40)
        val file = File(dir, "${safeName}_v${version}_preview.png")
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$title (v$version)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享页面截图").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }.onFailure { err ->
        Toast.makeText(context, "截图分享失败: ${err.message}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun SideEffectBridgeBinder(
    bridge: ApsisArtifactJsBridge,
    webViewProvider: () -> WebView?,
    context: Context,
    onAction: (String) -> Unit,
    onOpenArtifact: (String) -> Unit,
    onRuntimeError: (String, Int) -> Unit,
    onDownloadFile: (String, String, String) -> Unit,
) {
    val latestHapticEnabled by rememberUpdatedState(dev.keycode.app.ui.theme.LocalHapticFeedbackEnabled.current)
    SideEffect {
        bridge.onAction = onAction
        bridge.onOpenArtifact = onOpenArtifact
        bridge.onRuntimeError = onRuntimeError
        bridge.onCopyText = { text ->
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Apsis Artifact", text))
                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                true
            }.getOrDefault(false)
        }
        bridge.onToast = { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
        bridge.onHaptic = { style ->
            if (latestHapticEnabled) {
                val wv = webViewProvider()
                val constant = when (style) {
                    "long", "heavy" -> HapticFeedbackConstants.LONG_PRESS
                    "confirm", "medium" -> HapticFeedbackConstants.CONTEXT_CLICK
                    else -> HapticFeedbackConstants.CLOCK_TICK
                }
                wv?.performHapticFeedback(constant)
            }
        }
        bridge.onDownloadFile = { filename, content, mimeType ->
            onDownloadFile(filename, content, mimeType)
            true
        }
    }
}

private val VIEWPORT_META_TAG_REGEX = Regex(
    """<meta\b[^>]*\bname\s*=\s*(?:"viewport"|'viewport'|viewport\b)[^>]*>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)

internal fun stripViewportMetaTags(html: String): String =
    VIEWPORT_META_TAG_REGEX.replace(html, "")

internal fun findHtmlOpenTagEnd(html: String, tagName: String): Int {
    val needle = "<$tagName"
    var searchFrom = 0
    while (searchFrom < html.length) {
        val idx = html.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
        if (idx < 0) return -1
        val afterName = idx + needle.length
        if (afterName < html.length) {
            val next = html[afterName]
            if (next != '>' && next != '/' && !next.isWhitespace()) {
                searchFrom = afterName
                continue
            }
        }
        var quote = '\u0000'
        var pos = afterName
        while (pos < html.length) {
            val ch = html[pos]
            if (quote != '\u0000') {
                if (ch == quote) quote = '\u0000'
            } else if (ch == '"' || ch == '\'') {
                quote = ch
            } else if (ch == '>') {
                return pos + 1
            }
            pos++
        }
        return -1
    }
    return -1
}

private val STYLE_BLOCK_REGEX = Regex(
    """(<style\b[^>]*>)([\s\S]*?)(</style>)""",
    RegexOption.IGNORE_CASE,
)

private val PREFERS_COLOR_SCHEME_MEDIA_REGEX = Regex(
    """\(\s*prefers-color-scheme\s*:\s*(dark|light)\s*\)""",
    RegexOption.IGNORE_CASE,
)

/**
 * Rewrites `@media (prefers-color-scheme: dark|light)` conditions inside `<style>` blocks
 * so the viewer's effective light/dark theme (including user preview overrides and in-app
 * theme settings that differ from Android OS night mode) applies reliably to any HTML page.
 */
internal fun rewritePrefersColorSchemeCss(html: String, isDark: Boolean): String {
    if (!html.contains("prefers-color-scheme", ignoreCase = true)) return html
    return STYLE_BLOCK_REGEX.replace(html) { styleMatch ->
        val openTag = styleMatch.groupValues[1]
        val cssBody = styleMatch.groupValues[2]
        val closeTag = styleMatch.groupValues[3]
        if (!cssBody.contains("prefers-color-scheme", ignoreCase = true)) {
            styleMatch.value
        } else {
            val rewritten = PREFERS_COLOR_SCHEME_MEDIA_REGEX.replace(cssBody) { mq ->
                val targetIsDark = mq.groupValues[1].equals("dark", ignoreCase = true)
                if (targetIsDark == isDark) "(min-width: 0px)" else "(max-width: 0px)"
            }
            openTag + rewritten + closeTag
        }
    }
}

/**
 * 交互页顶部精密遥测进度轨（100% Draw 阶段，0 重组）：
 * - 加载/切版中：渲染语义色流光束；
 * - 加载完成瞬间：自动触发 420ms 翡翠绿确认横扫后柔和淡出。
 */
@Composable
private fun ArtifactTelemetryBar(
    active: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current

    var wasActive by remember { mutableStateOf(active) }
    val completionSweep = remember { Animatable(0f) }
    val sweepState = completionSweep.asState()

    LaunchedEffect(active) {
        if (wasActive && !active) {
            completionSweep.snapTo(0.01f)
            completionSweep.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            )
            completionSweep.snapTo(0f)
        }
        wasActive = active
    }

    val animationsActive = LocalRunningAnimationsActive.current
    val flowState = if (active && animationsActive) {
        val inf = rememberInfiniteTransition(label = "artifact-telemetry-bar")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "artifact-telemetry-flow",
        )
    } else {
        null
    }

    if (!active && sweepState.value <= 0.001f) return

    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .drawWithCache {
                val trackColor = palette.accent.copy(alpha = 0.14f)
                val progressColor = palette.accent.copy(alpha = 0.45f)
                val cometW = (size.width * 0.34f).coerceAtLeast(1f)
                val cometBrush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        palette.accent.copy(alpha = 0.92f),
                        palette.accent.copy(alpha = 0.35f),
                        Color.Transparent,
                    ),
                    startX = 0f,
                    endX = cometW,
                )
                onDrawBehind {
                    val flow = flowState?.value
                    val sweep = sweepState.value
                    if (active) {
                        drawRect(color = trackColor)
                        if (progress != null && progress > 0f) {
                            drawRect(
                                color = progressColor,
                                size = Size(size.width * progress.coerceIn(0f, 1f), size.height),
                            )
                        }
                        if (flow != null) {
                            val cx = -cometW + flow * (size.width + cometW * 1.4f)
                            clipRect {
                                withTransform({ translate(left = cx) }) {
                                    drawRect(
                                        brush = cometBrush,
                                        size = Size(cometW, size.height),
                                    )
                                }
                            }
                        }
                    } else if (sweep > 0.001f && sweep < 0.999f) {
                        val fade = (1f - sweep).coerceIn(0f, 1f)
                        drawRect(
                            color = palette.success.copy(alpha = 0.85f * fade),
                            size = Size(size.width * sweep, size.height),
                        )
                    }
                }
            },
    )
}

internal fun injectApsisArtifactShim(
    rawHtml: String,
    isDark: Boolean,
    desktopViewport: Boolean,
    artifactId: String = "",
    version: Int = 1,
    uiStyle: String = "glass",
    accentHex: String = "",
): String {
    val themeName = if (isDark) "dark" else "light"
    val viewportName = if (desktopViewport) "desktop" else "mobile"
    val styleName = if (uiStyle == "retro") "retro" else "glass"
    val safeAccent = accentHex.takeIf { Regex("^#[0-9A-Fa-f]{6}$").matches(it) }
        ?: if (isDark) "#4ADE80" else "#16A34A"
    val safeId = artifactId.replace(Regex("[^a-zA-Z0-9_-]"), "")
    val viewportContent = if (desktopViewport) {
        "width=1024, initial-scale=0.38, minimum-scale=0.25, maximum-scale=3.0, user-scalable=yes"
    } else {
        "width=device-width, initial-scale=1.0, maximum-scale=4.0, user-scalable=yes"
    }
    val motionCss = buildString {
        append("<style id=\"apsis-motion-kit\">")
        append(":root{--apsis-accent:$safeAccent;--apsis-success:#22c55e;--apsis-danger:#ef4444;")
        append("--apsis-speed:1;--apsis-amp:1;--apsis-sweep-color:rgba(34,197,94,.30);--apsis-shake-color:rgba(239,68,68,.55);")
        append("--apsis-spring:cubic-bezier(0.22,1,0.36,1);--apsis-pop:cubic-bezier(0.34,1.56,0.64,1);}")
        append("button:not([data-apsis-no-press]),.apsis-press{transition:transform calc(.18s / var(--apsis-speed)) var(--apsis-spring),opacity .15s ease;will-change:transform;}")
        append("button:not([data-apsis-no-press]):active,.apsis-press:active{transform:scale(calc(1 - .038 * var(--apsis-amp)));}")
        append(".apsis-reveal,[data-apsis-reveal]{opacity:0;transform:translate3d(0,calc(10px * var(--apsis-amp)),0) scale(0.985);transition:opacity calc(.32s / var(--apsis-speed)) var(--apsis-spring),transform calc(.38s / var(--apsis-speed)) var(--apsis-spring);}")
        append(".apsis-reveal[data-apsis-from='left']{transform:translate3d(calc(-14px * var(--apsis-amp)),0,0);}")
        append(".apsis-reveal[data-apsis-from='scale']{transform:scale(0.94);}")
        append(".apsis-reveal.apsis-in,[data-apsis-reveal].apsis-in{opacity:1;transform:none;}")
        append(".apsis-eq{display:inline-flex;align-items:center;gap:2.5px;height:13px;vertical-align:middle;}")
        append(".apsis-eq i{display:block;width:3px;height:100%;border-radius:99px;background:var(--apsis-accent);transform-origin:center;animation:apsisEq calc(1.05s / var(--apsis-speed)) ease-in-out infinite;}")
        append(".apsis-eq i:nth-child(2){animation-delay:-.34s;}.apsis-eq i:nth-child(3){animation-delay:-.68s;}")
        append("html[data-apsis-style='retro'] .apsis-eq i{border-radius:1px;animation-timing-function:steps(4,end);}")
        append("@keyframes apsisEq{0%,100%{transform:scaleY(.28);opacity:.65}50%{transform:scaleY(1);opacity:1}}")
        append(".apsis-rail{position:relative;overflow:hidden;height:3px;border-radius:99px;background:color-mix(in srgb,var(--apsis-accent) 16%,transparent);}")
        append(".apsis-rail::after{content:'';position:absolute;inset:0;width:38%;background:linear-gradient(90deg,transparent,var(--apsis-accent),transparent);animation:apsisRail calc(1.35s / var(--apsis-speed)) var(--apsis-spring) infinite;}")
        append("html[data-apsis-style='retro'] .apsis-rail{border-radius:1px;background-image:repeating-linear-gradient(90deg,color-mix(in srgb,var(--apsis-accent) 18%,transparent) 0 8px,transparent 8px 10px);}")
        append("html[data-apsis-style='retro'] .apsis-rail::after{width:28%;background:repeating-linear-gradient(90deg,var(--apsis-accent) 0 8px,transparent 8px 10px);animation:apsisRail calc(1.2s / var(--apsis-speed)) steps(10,end) infinite;}")
        append("@keyframes apsisRail{0%{transform:translateX(-110%)}100%{transform:translateX(340%)}}")
        append(".apsis-sweep-host{position:relative;overflow:hidden;}")
        append(".apsis-sweep-host::after{content:'';position:absolute;inset:0;pointer-events:none;background:linear-gradient(90deg,transparent,var(--apsis-sweep-color),transparent);transform:translateX(-120%);animation:apsisSweep var(--apsis-sweep-dur,calc(.46s / var(--apsis-speed))) var(--apsis-spring) forwards;}")
        append(".apsis-sweep-pop{animation:apsisPop calc(.34s / var(--apsis-speed)) var(--apsis-spring);}")
        append("@keyframes apsisSweep{0%{transform:translateX(-120%);opacity:1}100%{transform:translateX(140%);opacity:0}}")
        append("@keyframes apsisPop{0%{transform:scale(1)}45%{transform:scale(calc(1 + .018 * var(--apsis-amp)))}100%{transform:scale(1)}}")
        append(".apsis-shake{animation:apsisShake var(--apsis-shake-dur,calc(.36s / var(--apsis-speed))) linear;box-shadow:0 0 0 1.5px var(--apsis-shake-color)!important;}")
        append("@keyframes apsisShake{0%,100%{transform:translateX(0)}20%{transform:translateX(calc(-5px * var(--apsis-amp)))}40%{transform:translateX(calc(4.5px * var(--apsis-amp)))}60%{transform:translateX(calc(-3px * var(--apsis-amp)))}80%{transform:translateX(calc(2px * var(--apsis-amp)))}}")
        // 数字卡片跳动（flipNumber / countUp 结束轻弹）
        append(".apsis-num-hop{animation:apsisNumHop var(--apsis-hop-dur,calc(.32s / var(--apsis-speed))) var(--apsis-pop);}")
        append(".apsis-num-up{animation:apsisNumUp var(--apsis-hop-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring);}")
        append(".apsis-num-down{animation:apsisNumDown var(--apsis-hop-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring);}")
        append("@keyframes apsisNumHop{0%{transform:translateY(0) scale(1)}38%{transform:translateY(calc(-5px * var(--apsis-amp))) scale(calc(1 + .05 * var(--apsis-amp)))}100%{transform:translateY(0) scale(1)}}")
        append("@keyframes apsisNumUp{0%{opacity:0;transform:translateY(calc(10px * var(--apsis-amp))) scale(.94)}100%{opacity:1;transform:none}}")
        append("@keyframes apsisNumDown{0%{opacity:0;transform:translateY(calc(-10px * var(--apsis-amp))) scale(.94)}100%{opacity:1;transform:none}}")
        // 页面 / Tab 切换转场预设（slide-left / slide-right / depth / fade-up / pixel-wipe）
        append(".apsis-tx-slide-left{animation:apsisTxSL var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}")
        append(".apsis-tx-slide-right{animation:apsisTxSR var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}")
        append(".apsis-tx-depth{animation:apsisTxDepth var(--apsis-tx-dur,calc(.30s / var(--apsis-speed))) var(--apsis-spring) both;}")
        append(".apsis-tx-fade-up{animation:apsisTxFU var(--apsis-tx-dur,calc(.28s / var(--apsis-speed))) var(--apsis-spring) both;}")
        append(".apsis-tx-pixel-wipe{animation:apsisTxWipe var(--apsis-tx-dur,calc(.26s / var(--apsis-speed))) steps(6,end) both;}")
        append("@keyframes apsisTxSL{0%{opacity:0;transform:translate3d(var(--apsis-tx-dist,24px),0,0)}100%{opacity:1;transform:none}}")
        append("@keyframes apsisTxSR{0%{opacity:0;transform:translate3d(calc(-1 * var(--apsis-tx-dist,24px)),0,0)}100%{opacity:1;transform:none}}")
        append("@keyframes apsisTxDepth{0%{opacity:0;transform:scale(.955) translate3d(0,8px,0)}100%{opacity:1;transform:none}}")
        append("@keyframes apsisTxFU{0%{opacity:0;transform:translate3d(0,var(--apsis-tx-dist,16px),0)}100%{opacity:1;transform:none}}")
        append("@keyframes apsisTxWipe{0%{opacity:0;clip-path:inset(0 100% 0 0)}100%{opacity:1;clip-path:inset(0 0 0 0)}}")
        // 拖拽排序（sortable）与横向看板泳道（kanban）
        append("[data-apsis-handle],.apsis-handle{touch-action:none;cursor:grab;user-select:none;-webkit-user-select:none;}")
        append("[data-apsis-handle]:active,.apsis-handle:active{cursor:grabbing;}")
        append(".apsis-drag-item{position:relative;user-select:none;-webkit-user-select:none;will-change:transform;}")
        append(".apsis-drag-active{position:relative;z-index:40;box-shadow:0 14px 30px rgba(0,0,0,.30),0 0 0 1.5px var(--apsis-accent)!important;cursor:grabbing;}")
        append("html[data-apsis-style='retro'] .apsis-drag-active{box-shadow:3px 3px 0 var(--apsis-accent),0 0 0 1.5px var(--apsis-accent)!important;}")
        append(".apsis-board,[data-apsis-kanban]{display:flex;gap:10px;overflow-x:auto;overflow-y:visible;-webkit-overflow-scrolling:touch;padding-bottom:6px;}")
        append(".apsis-lane,[data-apsis-lane]{overflow:visible;transition:border-color calc(.18s / var(--apsis-speed)) ease,background-color calc(.18s / var(--apsis-speed)) ease,box-shadow calc(.18s / var(--apsis-speed)) ease;}")
        append(".apsis-lane-list,[data-apsis-list]{min-height:56px;}")
        append(".apsis-lane-over{border-color:var(--apsis-accent)!important;box-shadow:inset 0 0 0 1.5px color-mix(in srgb,var(--apsis-accent) 45%,transparent)!important;background-color:color-mix(in srgb,var(--apsis-accent) 7%,transparent)!important;}")
        // 图表入场动效（柱状图 / 折线面积 / 环形进度 / 节点）
        append(".apsis-bar,.apsis-bar-v,[data-apsis-bar]{transform-origin:bottom center;will-change:transform,opacity;}")
        append(".apsis-bar-h,[data-apsis-bar='h']{transform-origin:left center;}")
        append(".apsis-chart-idle .apsis-bar,.apsis-chart-idle .apsis-bar-v,.apsis-chart-idle [data-apsis-bar]:not([data-apsis-bar='h']){transform:scaleY(0);opacity:.2;}")
        append(".apsis-chart-idle .apsis-bar-h,.apsis-chart-idle [data-apsis-bar='h']{transform:scaleX(0);opacity:.2;}")
        append(".apsis-chart-idle .apsis-area,.apsis-chart-idle [data-apsis-area]{opacity:0;clip-path:inset(0 100% 0 0);}")
        append(".apsis-chart-idle .apsis-dot,.apsis-chart-idle [data-apsis-dot]{transform:scale(0);opacity:0;transform-box:fill-box;transform-origin:center;}")
        append(".apsis-badge-run{position:relative;display:inline-flex;align-items:center;justify-content:center;}")
        append(".apsis-badge-run::before{content:'';position:absolute;inset:-3px;border-radius:inherit;border:1.5px solid transparent;border-top-color:var(--apsis-accent);border-right-color:color-mix(in srgb,var(--apsis-accent) 40%,transparent);animation:apsisSpin calc(1.15s / var(--apsis-speed)) linear infinite;}")
        append("html[data-apsis-style='retro'] .apsis-badge-run::before{border-style:dashed;animation-timing-function:steps(8,end);}")
        append("@keyframes apsisSpin{to{transform:rotate(360deg)}}")
        append("@media (prefers-reduced-motion:reduce){.apsis-reveal,[data-apsis-reveal]{opacity:1!important;transform:none!important;transition:none!important;}.apsis-eq i,.apsis-rail::after,.apsis-badge-run::before,.apsis-num-hop,.apsis-num-up,.apsis-num-down,.apsis-tx-slide-left,.apsis-tx-slide-right,.apsis-tx-depth,.apsis-tx-fade-up,.apsis-tx-pixel-wipe{animation:none!important;}}")
        append("</style>")
    }
    val shim = buildString {
        append("<meta name=\"viewport\" content=\"$viewportContent\" />")
        append("<meta name=\"color-scheme\" content=\"$themeName\" />")
        append(motionCss)
        append("<script>(function(){")
        append("var b=window.ApsisArtifactBridge;")
        append("var aid='$safeId';")
        append("var ver=$version;")
        append("var dark=${if (isDark) "true" else "false"};")
        append("var styleName='$styleName';")
        append("var pfx='apsis_state_'+(aid||'default')+'_';")
        append("var cfg={speed:1,intensity:'normal',haptics:true};")
        append("try{document.documentElement.dataset.apsisTheme='$themeName';document.documentElement.dataset.apsisStyle=styleName;document.documentElement.style.colorScheme='$themeName';}catch(_){}")
        append("try{var origMM=window.matchMedia?window.matchMedia.bind(window):null;if(origMM){window.matchMedia=function(q){var s=String(q||'');var m=origMM(s);if(/prefers-color-scheme\\s*:\\s*dark/i.test(s)||/prefers-color-scheme\\s*:\\s*light/i.test(s)){var wantDark=/prefers-color-scheme\\s*:\\s*dark/i.test(s);var hit=wantDark?dark:!dark;return {matches:hit,media:s,onchange:null,addListener:function(){},removeListener:function(){},addEventListener:function(){},removeEventListener:function(){},dispatchEvent:function(){return false;}};}return m;};}}catch(_){}")
        append("function resolveEl(x){return typeof x==='string'?document.querySelector(x):x;}")
        append("function fireHaptic(kind){if(!cfg.haptics||kind===false)return;try{if(b)b.haptic(typeof kind==='string'?kind:'light');}catch(_){}}")
        append("var TX_CLS=['apsis-tx-slide-left','apsis-tx-slide-right','apsis-tx-depth','apsis-tx-fade-up','apsis-tx-pixel-wipe'];")
        append("var GROUPS={};var kbSeq=0;")
        append("function findScrollHost(el){var p=el?el.parentElement:null;while(p&&p!==document.documentElement){try{var cs=getComputedStyle(p);if((cs.overflowX==='auto'||cs.overflowX==='scroll')&&p.scrollWidth>p.clientWidth+4)return p;}catch(_){}p=p.parentElement;}return null;}")
        append("function groupState(grp){var st={};var arr=GROUPS[grp]||[];arr.forEach(function(e){st[e.laneId]=e.getOrder();});return st;}")
        append("var motion={")
        append("configure:function(opts){opts=opts||{};var root=document.documentElement;if(typeof opts.speed==='number'&&opts.speed>=0.3&&opts.speed<=3){cfg.speed=opts.speed;root.style.setProperty('--apsis-speed',String(opts.speed));}if(opts.intensity){cfg.intensity=opts.intensity;var amp=opts.intensity==='subtle'?0.55:(opts.intensity==='vivid'?1.45:1);root.style.setProperty('--apsis-amp',String(amp));}if(typeof opts.haptics==='boolean'){cfg.haptics=opts.haptics;}if(opts.style==='retro'||opts.style==='glass'){styleName=opts.style;root.dataset.apsisStyle=opts.style;if(window.apsis)window.apsis.style=opts.style;}return Object.assign({style:styleName},cfg);},")
        append("sweep:function(target,opts){var el=resolveEl(target);if(!el)return;var o=typeof opts==='boolean'?{haptic:opts?'confirm':false}:(opts||{});if(o.color)el.style.setProperty('--apsis-sweep-color',String(o.color));else el.style.removeProperty('--apsis-sweep-color');if(o.duration)el.style.setProperty('--apsis-sweep-dur',o.duration+'ms');else el.style.removeProperty('--apsis-sweep-dur');el.classList.remove('apsis-sweep-host','apsis-sweep-pop');void el.offsetWidth;el.classList.add('apsis-sweep-host');if(o.pop!==false)el.classList.add('apsis-sweep-pop');fireHaptic(o.haptic===undefined?'confirm':o.haptic);setTimeout(function(){el.classList.remove('apsis-sweep-host','apsis-sweep-pop');},(o.duration||480)+80);},")
        append("shake:function(target,opts){var el=resolveEl(target);if(!el)return;var o=typeof opts==='boolean'?{haptic:opts?'heavy':false}:(opts||{});if(o.color)el.style.setProperty('--apsis-shake-color',String(o.color));else el.style.removeProperty('--apsis-shake-color');if(o.duration)el.style.setProperty('--apsis-shake-dur',o.duration+'ms');else el.style.removeProperty('--apsis-shake-dur');el.classList.remove('apsis-shake');void el.offsetWidth;el.classList.add('apsis-shake');fireHaptic(o.haptic===undefined?'heavy':o.haptic);setTimeout(function(){el.classList.remove('apsis-shake');},(o.duration||380)+80);},")
        append("stagger:function(sel,opts){var o=typeof opts==='number'?{step:opts}:(opts||{});var nodes=document.querySelectorAll(sel||'.apsis-reveal,[data-apsis-reveal]');var s=typeof o.step==='number'?o.step:34;nodes.forEach(function(n,i){if(o.from)n.setAttribute('data-apsis-from',o.from);n.classList.remove('apsis-in');n.style.transitionDelay=(Math.min(i,8)*s)+'ms';requestAnimationFrame(function(){requestAnimationFrame(function(){n.classList.add('apsis-in');});});});},")
        append("flipNumber:function(target,value,opts){var el=resolveEl(target);if(!el)return;opts=opts||{};var dir=opts.direction||'up';var cls=dir==='down'?'apsis-num-down':(dir==='pop'?'apsis-num-hop':'apsis-num-up');if(opts.duration)el.style.setProperty('--apsis-hop-dur',opts.duration+'ms');else el.style.removeProperty('--apsis-hop-dur');el.textContent=String(value);el.classList.remove('apsis-num-up','apsis-num-down','apsis-num-hop');void el.offsetWidth;el.classList.add(cls);if(opts.bounce!==false&&opts.card){var card=resolveEl(opts.card);if(card){card.classList.remove('apsis-num-hop');void card.offsetWidth;card.classList.add('apsis-num-hop');setTimeout(function(){card.classList.remove('apsis-num-hop');},380);}}fireHaptic(opts.haptic===undefined?'light':opts.haptic);setTimeout(function(){el.classList.remove(cls);},(opts.duration||320)+80);},")
        append("countUp:function(target,to,opts){var el=resolveEl(target);if(!el)return;opts=opts||{};var from=typeof opts.from==='number'?opts.from:0;var dur=Math.round((opts.duration||480)/cfg.speed);var dec=opts.decimals||0;var pre=opts.prefix||'';var suf=opts.suffix||'';var ease=opts.easing||'outCubic';var t0=performance.now();function tick(now){var p=Math.min(1,(now-t0)/Math.max(60,dur));var e=ease==='linear'?p:(ease==='outBack'?(1+1.70158*Math.pow(p-1,3)+1.70158*Math.pow(p-1,2)):(1-Math.pow(1-p,3)));var v=from+(to-from)*e;el.textContent=typeof opts.format==='function'?opts.format(v):(pre+v.toFixed(dec)+suf);if(p<1){requestAnimationFrame(tick);}else if(opts.cardBounce){var host=resolveEl(opts.cardBounce===true?el.parentElement:opts.cardBounce);if(host){host.classList.remove('apsis-num-hop');void host.offsetWidth;host.classList.add('apsis-num-hop');setTimeout(function(){host.classList.remove('apsis-num-hop');},380);}}}requestAnimationFrame(tick);},")
        append("transition:function(target,nextOrFn,opts){var el=resolveEl(target);if(!el)return;opts=opts||{};var preset=opts.preset||'depth';var cls='apsis-tx-'+(preset==='slide-left'||preset==='slide-right'||preset==='depth'||preset==='fade-up'||preset==='pixel-wipe'?preset:'depth');var dur=opts.duration?opts.duration+'ms':'';var dist=typeof opts.distance==='number'?opts.distance+'px':'';function applyAnim(node){if(dur)node.style.setProperty('--apsis-tx-dur',dur);else node.style.removeProperty('--apsis-tx-dur');if(dist)node.style.setProperty('--apsis-tx-dist',dist);else node.style.removeProperty('--apsis-tx-dist');TX_CLS.forEach(function(c){node.classList.remove(c);});void node.offsetWidth;node.classList.add(cls);setTimeout(function(){node.classList.remove(cls);},(opts.duration||320)+100);}if(typeof nextOrFn==='function'){nextOrFn(el);applyAnim(el);}else{var nextEl=resolveEl(nextOrFn);if(nextEl){el.hidden=true;nextEl.hidden=false;applyAnim(nextEl);}}fireHaptic(opts.haptic===undefined?'light':opts.haptic);},")
        append("sortable:function(target,opts){var box=resolveEl(target);if(!box)return null;opts=opts||{};if(box._apsisSortable&&box._apsisSortable.destroy){box._apsisSortable.destroy();}var handleSel=opts.handle||'[data-apsis-handle],.apsis-handle';var itemSel=opts.itemSelector||null;var holdMs=typeof opts.longPress==='number'?opts.longPress:140;var grp=opts.group?String(opts.group):'';var laneEl=opts.laneEl||(box.closest?box.closest('[data-apsis-lane],.apsis-lane'):null)||box;var laneId=opts.laneId||(laneEl.dataset&&(laneEl.dataset.lane||laneEl.dataset.id))||laneEl.id||'lane';var active=null,timer=null,pid=null,startX=0,startY=0,lastX=0,lastY=0,startIdx=-1,downX=0,downY=0,pendingItem=null,curEntry=null,originEntry=null,scrollHost=null,prevSnap='',scrollRaf=0;")
        append("function itemsOf(el,sel){var arr=Array.prototype.slice.call(el.children);return sel?arr.filter(function(n){return n.matches&&n.matches(sel);}):arr;}")
        append("function getItems(){return itemsOf(box,itemSel);}")
        append("function getOrder(){return getItems().map(function(n,i){return (n.dataset&&n.dataset.id)||n.id||String(i);});}")
        append("var entry={box:box,laneEl:laneEl,laneId:laneId,itemSel:itemSel,getOrder:getOrder};")
        append("if(grp){if(!GROUPS[grp])GROUPS[grp]=[];GROUPS[grp].push(entry);}")
        append("function clearHold(){if(timer){clearTimeout(timer);timer=null;}pendingItem=null;}")
        append("function stopAutoScroll(){if(scrollRaf){cancelAnimationFrame(scrollRaf);scrollRaf=0;}if(scrollHost){scrollHost.style.scrollSnapType=prevSnap;scrollHost=null;}}")
        append("function clearLaneOver(){if(!grp)return;(GROUPS[grp]||[]).forEach(function(g){if(g.laneEl)g.laneEl.classList.remove('apsis-lane-over');});}")
        append("function flipNodes(nodes,prevMap,skip){nodes.forEach(function(n){if(n===skip)return;var oldR=prevMap.get(n);if(!oldR)return;var nr=n.getBoundingClientRect();var dx=oldR.left-nr.left;var dy=oldR.top-nr.top;if(Math.abs(dx)>0.5||Math.abs(dy)>0.5){n.style.transition='none';n.style.transform='translate3d('+dx+'px,'+dy+'px,0)';void n.offsetWidth;n.style.transition='transform calc(.24s / var(--apsis-speed)) var(--apsis-spring)';n.style.transform='';}});}")
        append("function findTargetEntry(cx,cy){if(!grp)return curEntry;var arr=GROUPS[grp]||[];var hit=null,best=null,bestD=1e9;for(var i=0;i<arr.length;i++){var g=arr[i];var r=g.laneEl.getBoundingClientRect();if(cx>=r.left-8&&cx<=r.right+8&&cy>=r.top-48&&cy<=r.bottom+48){hit=g;break;}var d=Math.abs(cx-(r.left+r.right)/2);if(cy>=r.top-80&&cy<=r.bottom+80&&d<bestD){bestD=d;best=g;}}return hit||best||curEntry;}")
        append("function applyDragPos(cx,cy){if(!active)return;var sc=styleName==='retro'?1.01:1.022;var dx=grp?(cx-startX):0;var dy=cy-startY;active.style.transform='translate3d('+dx+'px,'+dy+'px,0) scale('+sc+')';var curRect=active.getBoundingClientRect();var midY=curRect.top+curRect.height/2;var targetE=findTargetEntry(cx,cy);")
        append("if(grp&&targetE&&targetE!==curEntry){var oldList=itemsOf(curEntry.box,curEntry.itemSel);var newList=itemsOf(targetE.box,targetE.itemSel);var prev=new Map();oldList.concat(newList).forEach(function(n){var rr=n.getBoundingClientRect();prev.set(n,{left:rr.left,top:rr.top});});var beforeR=curRect;var insertBeforeNode=null;for(var j=0;j<newList.length;j++){var nr=newList[j].getBoundingClientRect();if(midY<nr.top+nr.height*0.5){insertBeforeNode=newList[j];break;}}if(insertBeforeNode){targetE.box.insertBefore(active,insertBeforeNode);}else{targetE.box.appendChild(active);}var oldE=curEntry;curEntry=targetE;clearLaneOver();if(targetE.laneEl)targetE.laneEl.classList.add('apsis-lane-over');var afterR=active.getBoundingClientRect();startX+=(afterR.left-beforeR.left);startY+=(afterR.top-beforeR.top);dx=cx-startX;dy=cy-startY;active.style.transform='translate3d('+dx+'px,'+dy+'px,0) scale('+sc+')';flipNodes(oldList.concat(newList),prev,active);fireHaptic(opts.haptic===false?false:'confirm');if(typeof opts.onLaneChange==='function'){try{opts.onLaneChange(oldE.laneId,targetE.laneId,active);}catch(_){}}return;}")
        append("var list=itemsOf(curEntry.box,curEntry.itemSel);var curIdx=list.indexOf(active);var swapIdx=-1;for(var i=0;i<list.length;i++){if(i===curIdx)continue;var r=list[i].getBoundingClientRect();var smid=r.top+r.height/2;if(curIdx<i&&midY>smid){swapIdx=i;}else if(curIdx>i&&midY<smid){swapIdx=i;break;}}if(swapIdx>=0){var prev2=new Map();list.forEach(function(n){var rr=n.getBoundingClientRect();prev2.set(n,{left:rr.left,top:rr.top});});var beforeR2=curRect;var sib=list[swapIdx];if(curIdx<swapIdx){curEntry.box.insertBefore(active,sib.nextSibling);}else{curEntry.box.insertBefore(active,sib);}var afterR2=active.getBoundingClientRect();startX+=(afterR2.left-beforeR2.left);startY+=(afterR2.top-beforeR2.top);dx=grp?(cx-startX):0;dy=cy-startY;active.style.transform='translate3d('+dx+'px,'+dy+'px,0) scale('+sc+')';flipNodes(list,prev2,active);fireHaptic(opts.haptic===false?false:'light');if(typeof opts.onSwap==='function'){try{opts.onSwap(curIdx,swapIdx,active,curEntry.laneId);}catch(_){}}}}")
        append("function autoScrollTick(){if(!active||!scrollHost){scrollRaf=0;return;}var sr=scrollHost.getBoundingClientRect();var zone=Math.min(54,sr.width*0.18);var vx=0;if(lastX>sr.right-zone){vx=Math.ceil(((lastX-(sr.right-zone))/Math.max(1,zone))*11);}else if(lastX<sr.left+zone){vx=-Math.ceil((((sr.left+zone)-lastX)/Math.max(1,zone))*11);}if(vx!==0){var psl=scrollHost.scrollLeft;scrollHost.scrollLeft+=vx;var ds=scrollHost.scrollLeft-psl;if(ds!==0){startX-=ds;applyDragPos(lastX,lastY);}}scrollRaf=requestAnimationFrame(autoScrollTick);}")
        append("function beginDrag(item,e){var list=getItems();startIdx=list.indexOf(item);if(startIdx<0)return;active=item;originEntry=curEntry=entry;startX=lastX=e.clientX;startY=lastY=e.clientY;pid=e.pointerId;try{box.setPointerCapture(pid);}catch(_){}item.classList.add('apsis-drag-item','apsis-drag-active');item.style.transition='none';var sc=styleName==='retro'?1.01:1.022;item.style.transform='translate3d(0,0,0) scale('+sc+')';if(grp){clearLaneOver();if(laneEl)laneEl.classList.add('apsis-lane-over');scrollHost=findScrollHost(laneEl);if(scrollHost){prevSnap=scrollHost.style.scrollSnapType||'';scrollHost.style.scrollSnapType='none';scrollRaf=requestAnimationFrame(autoScrollTick);}}fireHaptic(opts.haptic===false?false:'medium');if(typeof opts.onStart==='function'){try{opts.onStart(item,startIdx,laneId);}catch(_){}}}")
        append("function onDown(e){if(e.button!==undefined&&e.button!==0)return;var list=getItems();var item=list.find(function(n){return n===e.target||n.contains(e.target);});if(!item)return;var hasHandles=!!item.querySelector(handleSel);var hitHandle=e.target&&e.target.closest?e.target.closest(handleSel):null;if(hasHandles&&!hitHandle)return;if(hitHandle||opts.immediate===true||holdMs<=0){e.preventDefault();beginDrag(item,e);}else{pendingItem=item;downX=e.clientX;downY=e.clientY;pid=e.pointerId;timer=setTimeout(function(){var it=pendingItem;clearHold();if(it)beginDrag(it,{clientX:downX,clientY:downY,pointerId:pid});},holdMs);}}")
        append("function onMove(e){if(pendingItem&&!active){if(Math.abs(e.clientX-downX)>8||Math.abs(e.clientY-downY)>8){clearHold();}return;}if(!active||(pid!=null&&e.pointerId!==pid))return;e.preventDefault();lastX=e.clientX;lastY=e.clientY;applyDragPos(lastX,lastY);}")
        append("function onUp(e){clearHold();if(!active)return;var item=active;var endE=curEntry||entry;var origE=originEntry||entry;active=null;stopAutoScroll();clearLaneOver();try{if(pid!=null)box.releasePointerCapture(pid);}catch(_){}pid=null;item.style.transition='transform calc(.22s / var(--apsis-speed)) var(--apsis-spring)';item.style.transform='';setTimeout(function(){item.classList.remove('apsis-drag-active');item.style.transition='';},Math.round(240/cfg.speed));var endList=itemsOf(endE.box,endE.itemSel);var endIdx=endList.indexOf(item);var changed=(endE!==origE)||(endIdx!==startIdx&&endIdx>=0);if(changed){fireHaptic(opts.haptic===false?false:'confirm');var itemId=(item.dataset&&item.dataset.id)||item.id||'';var payload={item:item,moved:item,itemId:itemId,from:startIdx,to:endIdx,fromIndex:startIdx,toIndex:endIdx,fromLane:origE.laneId,toLane:endE.laneId,order:endE.getOrder(),items:endList,state:grp?groupState(grp):null};if(typeof opts.onMove==='function'){try{opts.onMove(payload);}catch(_){}}if(typeof opts.onReorder==='function'){try{opts.onReorder(payload);}catch(_){}}}}")
        append("function onTouchMove(e){if(active&&e.cancelable)e.preventDefault();}")
        append("box.addEventListener('pointerdown',onDown);box.addEventListener('pointermove',onMove);box.addEventListener('pointerup',onUp);box.addEventListener('pointercancel',onUp);box.addEventListener('touchmove',onTouchMove,{passive:false});")
        append("var ctrl={laneId:laneId,getOrder:getOrder,destroy:function(){clearHold();stopAutoScroll();clearLaneOver();box.removeEventListener('pointerdown',onDown);box.removeEventListener('pointermove',onMove);box.removeEventListener('pointerup',onUp);box.removeEventListener('pointercancel',onUp);box.removeEventListener('touchmove',onTouchMove);if(grp&&GROUPS[grp]){GROUPS[grp]=GROUPS[grp].filter(function(g){return g!==entry;});if(!GROUPS[grp].length)delete GROUPS[grp];}delete box._apsisSortable;}};box._apsisSortable=ctrl;return ctrl;},")
        append("kanban:function(target,opts){var board=resolveEl(target);if(!board)return null;opts=opts||{};if(board._apsisKanban&&board._apsisKanban.destroy){board._apsisKanban.destroy();}var grp=opts.group||('kb_'+(++kbSeq));var laneSel=opts.laneSelector||'[data-apsis-lane],.apsis-lane';var listSel=opts.listSelector||'[data-apsis-list],.apsis-lane-list';var laneEls=Array.prototype.slice.call(board.querySelectorAll(laneSel));var ctrls=laneEls.map(function(lane,idx){var listEl=lane.querySelector(listSel)||lane;var lid=(lane.dataset&&(lane.dataset.lane||lane.dataset.id))||lane.id||('lane_'+idx);return motion.sortable(listEl,{group:grp,laneEl:lane,laneId:lid,handle:opts.handle,itemSelector:opts.itemSelector,longPress:opts.longPress,immediate:opts.immediate,haptic:opts.haptic,onStart:opts.onStart,onSwap:opts.onSwap,onLaneChange:opts.onLaneChange,onMove:opts.onMove,onReorder:opts.onReorder});}).filter(Boolean);var api={group:grp,lanes:ctrls,getState:function(){return groupState(grp);},destroy:function(){ctrls.forEach(function(c){c.destroy();});delete board._apsisKanban;}};board._apsisKanban=api;return api;},")
        append("animateChart:function(target,opts){var root=target?resolveEl(target):document;if(!root)return;opts=opts||{};var dur=Math.round((opts.duration||620)/cfg.speed);var lineDur=Math.round((opts.duration||780)/cfg.speed);var step=Math.round((typeof opts.step==='number'?opts.step:46)/cfg.speed);var easeOpt=opts.easing||(styleName==='retro'?'steps':'spring');var easeCss=easeOpt==='outBack'?'cubic-bezier(0.34,1.42,0.64,1)':(easeOpt==='steps'?'steps(6,end)':(easeOpt==='linear'?'linear':'cubic-bezier(0.22,1,0.36,1)'));if(root.classList)root.classList.remove('apsis-chart-idle');")
        append("var bars=root.querySelectorAll('.apsis-bar,.apsis-bar-v,.apsis-bar-h,[data-apsis-bar]');bars.forEach(function(el,i){var isH=el.classList.contains('apsis-bar-h')||el.getAttribute('data-apsis-bar')==='h';var val=el.getAttribute('data-apsis-value');if(val){el.style[isH?'width':'height']=val;}el.style.transition='none';el.style.transform=isH?'scaleX(0)':'scaleY(0)';el.style.opacity='0.2';requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=Math.min(i,14)*step;el.style.transition='transform '+dur+'ms '+easeCss+' '+dl+'ms, opacity '+Math.round(dur*0.55)+'ms ease '+dl+'ms';el.style.transform=isH?'scaleX(1)':'scaleY(1)';el.style.opacity='1';});});});")
        append("var lines=root.querySelectorAll('.apsis-line,[data-apsis-line]');lines.forEach(function(el,i){var len=320;try{if(el.getTotalLength)len=Math.ceil(el.getTotalLength());}catch(_){}el.style.transition='none';el.style.strokeDasharray=String(len);el.style.strokeDashoffset=String(len);requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=i*step;el.style.transition='stroke-dashoffset '+lineDur+'ms '+easeCss+' '+dl+'ms';el.style.strokeDashoffset='0';});});});")
        append("var areas=root.querySelectorAll('.apsis-area,[data-apsis-area]');areas.forEach(function(el,i){el.style.transition='none';el.style.opacity='0';el.style.clipPath='inset(0 100% 0 0)';requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=i*step;el.style.transition='clip-path '+lineDur+'ms '+easeCss+' '+dl+'ms, opacity '+Math.round(lineDur*0.7)+'ms ease '+dl+'ms';el.style.opacity='1';el.style.clipPath='inset(0 0 0 0)';});});});")
        append("var dots=root.querySelectorAll('.apsis-dot,[data-apsis-dot]');dots.forEach(function(el,i){el.style.transition='none';el.style.transformBox='fill-box';el.style.transformOrigin='center';el.style.transform='scale(0)';el.style.opacity='0';requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=Math.round(lineDur*0.25)+Math.min(i,16)*step;el.style.transition='transform '+Math.round(dur*0.52)+'ms var(--apsis-pop) '+dl+'ms, opacity 180ms ease '+dl+'ms';el.style.transform='scale(1)';el.style.opacity='1';});});});")
        append("var rings=root.querySelectorAll('.apsis-ring,[data-apsis-ring]');rings.forEach(function(el,i){var c=251.3;try{if(el.getTotalLength&&el.getTotalLength()>0)c=el.getTotalLength();else if(el.getAttribute('r'))c=2*Math.PI*parseFloat(el.getAttribute('r'));}catch(_){}var pct=parseFloat(el.getAttribute('data-apsis-pct')||el.getAttribute('data-apsis-ring')||'75');if(isNaN(pct))pct=75;pct=Math.max(0,Math.min(100,pct));var off=c*(1-pct/100);el.style.transition='none';el.style.strokeDasharray=c.toFixed(2);el.style.strokeDashoffset=c.toFixed(2);requestAnimationFrame(function(){requestAnimationFrame(function(){var dl=i*step;el.style.transition='stroke-dashoffset '+dur+'ms '+easeCss+' '+dl+'ms';el.style.strokeDashoffset=off.toFixed(2);});});});")
        append("fireHaptic(opts.haptic===undefined?'light':opts.haptic);}")
        append("};")
        append("window.apsis={theme:'$themeName',style:styleName,viewport:'$viewportName',artifactId:aid,version:ver,motion:motion,")
        append("sendAction:function(t){try{if(b&&t){b.sendAction(String(t));}}catch(_){}},")
        append("copyText:function(t){try{return !!(b&&t!=null&&b.copyText(String(t)));}catch(_){return false;}},")
        append("toast:function(m){try{if(b&&m){b.toast(String(m));}}catch(_){}},")
        append("haptic:function(s){try{if(b){b.haptic(s?String(s):'light');}}catch(_){}},")
        append("openArtifact:function(id){try{if(b&&id){b.openArtifact(String(id));}}catch(_){}},")
        append("downloadFile:function(n,c,m){try{return !!(b&&n&&c!=null&&b.downloadFile(String(n),String(c),m?String(m):'text/plain'));}catch(_){return false;}},")
        append("setState:function(k,v){try{localStorage.setItem(pfx+String(k),JSON.stringify(v));return true;}catch(_){return false;}},")
        append("getState:function(k,d){try{var r=localStorage.getItem(pfx+String(k));return r==null?d:JSON.parse(r);}catch(_){return d;}}")
        append("};")
        append("function bootMotion(){try{document.querySelectorAll('.apsis-eq').forEach(function(e){if(!e.children.length){e.innerHTML='<i></i><i></i><i></i>';}});var rv=document.querySelectorAll('.apsis-reveal,[data-apsis-reveal]');if(rv.length){if('IntersectionObserver' in window){var io=new IntersectionObserver(function(es){var c=0;es.forEach(function(en){if(en.isIntersecting){en.target.style.transitionDelay=(Math.min(c++,7)*32)+'ms';en.target.classList.add('apsis-in');io.unobserve(en.target);}});},{threshold:0.06});rv.forEach(function(n){io.observe(n);});}else{motion.stagger();}}var ch=document.querySelectorAll('.apsis-chart,[data-apsis-chart]');if(ch.length){if('IntersectionObserver' in window){var cio=new IntersectionObserver(function(es){es.forEach(function(en){if(en.isIntersecting){motion.animateChart(en.target,{haptic:false});cio.unobserve(en.target);}});},{threshold:0.15});ch.forEach(function(n){n.classList.add('apsis-chart-idle');cio.observe(n);});}else{ch.forEach(function(n){motion.animateChart(n,{haptic:false});});}}document.querySelectorAll('[data-apsis-sortable]').forEach(function(el){if(!el._apsisSortable)motion.sortable(el);});document.querySelectorAll('[data-apsis-kanban]').forEach(function(el){if(!el._apsisKanban)motion.kanban(el);});}catch(_){}}")
        append("if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',bootMotion,{once:true});}else{bootMotion();}")
        append("document.addEventListener('pointerdown',function(ev){try{if(!cfg.haptics)return;var el=ev.target&&ev.target.closest?ev.target.closest('button,.apsis-press,[data-apsis-haptic]'):null;if(!el||el.disabled||el.hasAttribute('data-apsis-no-haptic'))return;var hs=el.getAttribute('data-apsis-haptic')||'light';if(b)b.haptic(hs);}catch(_){}},true);")
        append("document.addEventListener('click',function(ev){try{var el=ev.target&&ev.target.closest?ev.target.closest('a[download]'):null;if(!el)return;var href=el.getAttribute('href')||'';var name=el.getAttribute('download')||'download';if(/^data:/i.test(href)){ev.preventDefault();window.apsis.downloadFile(name,href,'');}else if(/^blob:/i.test(href)){ev.preventDefault();fetch(href).then(function(r){return r.blob();}).then(function(bl){var fr=new FileReader();fr.onload=function(){window.apsis.downloadFile(name,String(fr.result||''),bl.type||'');};fr.readAsDataURL(bl);}).catch(function(){});}}catch(_){}},true);")
        append("window.addEventListener('error',function(e){try{if(b){var m=(e&&e.message)?e.message:'Script error';b.reportError(String(m),(e&&e.lineno)|0);}}catch(_){}});")
        append("window.addEventListener('unhandledrejection',function(e){try{if(b){var r=e&&e.reason;var m=r?(r.message||String(r)):'Unhandled rejection';b.reportError('UnhandledRejection: '+m,0);}}catch(_){}});")
        append("})();</script>")
    }
    val cleaned = rewritePrefersColorSchemeCss(stripViewportMetaTags(rawHtml.trim()), isDark = isDark)
    val hasDoc = cleaned.contains("<html", ignoreCase = true) || cleaned.contains("<!doctype", ignoreCase = true)
    if (!hasDoc) {
        val bg = if (isDark) "#0D1117" else "#FFFFFF"
        val fg = if (isDark) "#E6EDF3" else "#1F2328"
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\" />$shim<style>body{margin:0;padding:16px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;background:$bg;color:$fg;}</style></head><body>$cleaned</body></html>"
    }
    val headEnd = findHtmlOpenTagEnd(cleaned, "head")
    if (headEnd > 0) {
        return cleaned.substring(0, headEnd) + shim + cleaned.substring(headEnd)
    }
    val htmlEnd = findHtmlOpenTagEnd(cleaned, "html")
    if (htmlEnd > 0) {
        return cleaned.substring(0, htmlEnd) + "<head>$shim</head>" + cleaned.substring(htmlEnd)
    }
    return shim + cleaned
}

private fun inferExtensionForMime(mime: String): String = when (mime.lowercase(Locale.ROOT).substringBefore(';').trim()) {
    "application/zip", "application/x-zip-compressed" -> "zip"
    "application/vnd.android.package-archive" -> "apk"
    "text/csv" -> "csv"
    "application/json" -> "json"
    "image/png" -> "png"
    "image/jpeg" -> "jpg"
    "image/webp" -> "webp"
    "image/svg+xml" -> "svg"
    "text/html" -> "html"
    "text/markdown" -> "md"
    "application/pdf" -> "pdf"
    else -> "txt"
}

internal fun decodeDownloadPayload(
    content: String,
    fallbackMime: String,
): Pair<ByteArray, String> {
    if (content.startsWith("data:", ignoreCase = true)) {
        val commaIdx = content.indexOf(',')
        if (commaIdx > 5) {
            val header = content.substring(5, commaIdx)
            val body = content.substring(commaIdx + 1)
            val isBase64 = header.endsWith(";base64", ignoreCase = true)
            val mime = header.substringBefore(';').trim().ifEmpty { fallbackMime.ifEmpty { "application/octet-stream" } }
            val bytes = if (isBase64) {
                Base64.getMimeDecoder().decode(body)
            } else {
                URLDecoder.decode(body, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            return bytes to mime
        }
    }
    val mime = fallbackMime.ifEmpty { "text/plain" }
    return content.toByteArray(Charsets.UTF_8) to mime
}

private fun openArtifactInBrowser(context: Context, detail: ArtifactDetail) {
    runCatching {
        val dir = File(context.cacheDir, "shared_artifacts").apply { mkdirs() }
        val file = File(dir, "${detail.id}_v${detail.version}.html")
        file.writeText(detail.content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/html")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "在外部浏览器中打开").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.onFailure { err ->
        Toast.makeText(context, "无法唤起浏览器: ${err.message}", Toast.LENGTH_SHORT).show()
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

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        glassContainerColor = palette.card,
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
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRefresh()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "刷新",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = palette.accent,
                    )
                }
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
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
                                .padding(horizontal = 11.dp, vertical = 10.dp),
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
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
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
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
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
