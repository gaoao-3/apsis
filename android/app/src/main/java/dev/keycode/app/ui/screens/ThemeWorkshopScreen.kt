package dev.keycode.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionPriority
import dev.keycode.app.ui.theme.MotionTokens
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.ThemePackStudioDialog
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.prefetchThemePackAssets
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.ThemePackSlot
import dev.keycode.app.ui.theme.ThemeWorkshopRepository
import dev.keycode.app.ui.theme.WorkshopSourceKind
import dev.keycode.app.ui.theme.WorkshopThemeItem
import kotlinx.coroutines.launch
import java.io.File

private enum class WorkshopFilter(val label: String) {
    ALL("全部"),
    DSL_V4("v4 骨架"),
    DUAL("昼夜双模"),
    FOLIO("画卷承托"),
    ORBIT("沉浸浮岛"),
    ATELIER("工作台"),
    ZEN("禅意流"),
    BENTO("模块舱"),
}

@Composable
fun ThemeWorkshopScreen(
    store: KeyCodeStore,
    onBack: () -> Unit,
) {
    val state by store.state.collectAsState()
    val prefs = state.preferences
    val creds = prefs.credentials
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.25f
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val installedPacks by ThemePackRepository.packs.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) } // 0: 工坊广场, 1: 一键导入, 2: 我的主题
    var hostDir by remember { mutableStateOf("") }
    var hostThemes by remember { mutableStateOf<List<WorkshopThemeItem>>(emptyList()) }
    var feedThemes by remember { mutableStateOf<List<WorkshopThemeItem>>(emptyList()) }
    var loadingCatalog by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(WorkshopFilter.ALL) }
    var installingKey by remember { mutableStateOf<String?>(null) }
    var installProgress by remember { mutableFloatStateOf(0f) }
    var uploadingPackId by remember { mutableStateOf<String?>(null) }

    // 一键链接导入状态
    var urlInput by remember { mutableStateOf("") }
    var clipboardThemeUrl by remember { mutableStateOf<String?>(null) }
    var urlImporting by remember { mutableStateOf(false) }

    // 订阅源管理对话框
    var showFeedsDialog by remember { mutableStateOf(false) }
    var newFeedUrl by remember { mutableStateOf("") }

    // 本地编辑 / 删除确认
    var editingPack by remember { mutableStateOf<ResolvedThemePack?>(null) }
    var deletingPack by remember { mutableStateOf<ResolvedThemePack?>(null) }

    fun activatePack(pack: ResolvedThemePack) {
        prefetchThemePackAssets(context, pack, isDark)
        scope.launch {
            store.prefs.activateThemePack(
                packId = pack.id,
                suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                topSafeDp = pack.manifest.stage.topSafeDp,
                cardAlpha = pack.manifest.stage.cardAlpha,
                scrimAlpha = pack.manifest.stage.scrimAlpha,
                bubbleCornerDp = pack.manifest.bubble.cornerDp,
                composerBgAlpha = pack.manifest.composer.bgAlpha,
            )
        }
    }

    fun refreshWorkshop() {
        scope.launch {
            loadingCatalog = true
            catalogError = null
            ThemePackRepository.refresh(context)
            val errors = mutableListOf<String>()

            if (creds != null) {
                ThemeWorkshopRepository.fetchHostThemes(creds, store.api.httpClient)
                    .onSuccess { res ->
                        hostDir = res.dir
                        hostThemes = res.themes
                    }
                    .onFailure { err ->
                        errors += "宿主机工坊：${err.message}"
                    }
            } else {
                hostDir = ""
                hostThemes = emptyList()
            }

            val remoteList = mutableListOf<WorkshopThemeItem>()
            for (feed in prefs.themeWorkshopFeedUrls) {
                ThemeWorkshopRepository.fetchOnlineCatalog(feed, store.api.httpClient)
                    .onSuccess { (_, list) -> remoteList += list }
                    .onFailure { err -> errors += "订阅源(${feed.take(28)}…)：${err.message}" }
            }
            feedThemes = remoteList
            catalogError = errors.firstOrNull()
            loadingCatalog = false
        }
    }

    LaunchedEffect(creds?.baseUrl, prefs.themeWorkshopFeedUrls) {
        refreshWorkshop()
    }

    // 打开工坊时自动检测剪贴板里的主题包直链
    LaunchedEffect(activeTab) {
        val clip = runCatching { clipboard.getText()?.text }.getOrNull()
        clipboardThemeUrl = ThemeWorkshopRepository.looksLikeThemeUrl(clip)
    }

    fun installRemoteItem(item: WorkshopThemeItem) {
        if (installingKey != null) return
        val key = "${item.sourceKind}:${item.fileName}:${item.id}"
        installingKey = key
        installProgress = 0.06f
        scope.launch {
            val token = if (item.requiresHostAuth) creds?.accessToken else null
            val res = ThemePackRepository.importFromUrl(
                context = context,
                url = item.downloadUrl,
                httpClient = store.api.httpClient,
                authToken = token,
                onProgress = { p -> installProgress = p },
            )
            installingKey = null
            installProgress = 0f
            res.onSuccess { pack ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                activatePack(pack)
                Toast.makeText(context, "已一键安装并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "安装主题包失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importDirectUrl(rawUrl: String) {
        val clean = rawUrl.trim()
        if (clean.isBlank() || urlImporting) return
        urlImporting = true
        installProgress = 0.08f
        scope.launch {
            val isHostUrl = creds != null && clean.startsWith(creds.baseUrl.trimEnd('/'), ignoreCase = true)
            val res = ThemePackRepository.importFromUrl(
                context = context,
                url = clean,
                httpClient = store.api.httpClient,
                authToken = if (isHostUrl) creds?.accessToken else null,
                onProgress = { p -> installProgress = p },
            )
            urlImporting = false
            installProgress = 0f
            res.onSuccess { pack ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                urlInput = ""
                activatePack(pack)
                Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "链接导入失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        urlImporting = true
        scope.launch {
            val res = ThemePackRepository.importFromUri(context, uri)
            urlImporting = false
            res.onSuccess { pack ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                activatePack(pack)
                Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入主题包失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun shareFile(file: File, mime: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, title))
    }

    fun uploadToHost(pack: ResolvedThemePack) {
        val activeCreds = creds
        if (activeCreds == null) {
            Toast.makeText(context, "请先配对并连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (uploadingPackId != null) return
        uploadingPackId = pack.id
        scope.launch {
            val built = ThemePackRepository.buildPackZipForUpload(context, pack)
            val result = built.fold(
                onSuccess = { (fileName, bytes) ->
                    ThemeWorkshopRepository.uploadThemeToHost(activeCreds, store.api.httpClient, fileName, bytes)
                },
                onFailure = { Result.failure(it) },
            )
            uploadingPackId = null
            result.onSuccess { uploaded ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                Toast.makeText(context, "已同步到宿主机工坊：${uploaded.name}", Toast.LENGTH_SHORT).show()
                refreshWorkshop()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "同步到宿主机失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val allRemoteThemes = remember(hostThemes, feedThemes) {
        hostThemes + feedThemes
    }
    val filteredThemes = remember(allRemoteThemes, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        allRemoteThemes.filter { item ->
            val matchFilter = when (selectedFilter) {
                WorkshopFilter.ALL -> true
                WorkshopFilter.DSL_V4 -> item.hasLayoutDsl
                WorkshopFilter.DUAL -> item.isDualMode
                WorkshopFilter.FOLIO -> item.resolvedLayout == ThemePackLayoutArchetype.FOLIO_STAGE
                WorkshopFilter.ORBIT -> item.resolvedLayout == ThemePackLayoutArchetype.ORBIT_FLOAT
                WorkshopFilter.ATELIER -> item.resolvedLayout == ThemePackLayoutArchetype.ATELIER_RAIL
                WorkshopFilter.ZEN -> item.resolvedLayout == ThemePackLayoutArchetype.ZEN_SCROLL
                WorkshopFilter.BENTO -> item.resolvedLayout == ThemePackLayoutArchetype.BENTO_STUDIO
            }
            val matchQuery = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.englishName.lowercase().contains(q) ||
                item.author.lowercase().contains(q) ||
                item.fileName.lowercase().contains(q)
            matchFilter && matchQuery
        }
    }
    val installedById = remember(installedPacks) { installedPacks.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette)
            .navigationBarsPadding(),
    ) {
        KeyCodeHeader(
            title = "主题工坊",
            onBack = onBack,
            actions = {
                IconButton(onClick = { showFeedsDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.RssFeed,
                        contentDescription = "订阅源管理",
                        tint = palette.foreground,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = { refreshWorkshop() }, enabled = !loadingCatalog) {
                    if (loadingCatalog) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新工坊",
                            tint = palette.foreground,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
        )

        // 顶部 3 段导航栏（绘制期流体弹簧滑块）
        val tabScheduler = LocalMotionScheduler.current
        val tabThumbIndexState = animateFloatAsState(
            targetValue = activeTab.toFloat(),
            animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
            label = "workshop-tab-thumb",
        )
        val tabItems = listOf(
            0 to "工坊广场 (${allRemoteThemes.size})",
            1 to "一键导入",
            2 to "我的主题 (${installedPacks.size})",
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.cardAlt)
                .border(0.75.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                .padding(3.dp),
        ) {
            val gap = 3.dp
            val slotWidth = ((maxWidth - gap * 2) / 3f).coerceAtLeast(1.dp)
            val stepPx = with(LocalDensity.current) { (slotWidth + gap).toPx() }
            Box(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .width(slotWidth)
                        .fillMaxHeight()
                        .graphicsLayer { translationX = tabThumbIndexState.value * stepPx }
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(9.dp)),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                tabItems.forEach { (idx, label) ->
                    val active = activeTab == idx
                    val labelColor by animateColorAsState(
                        targetValue = if (active) palette.foreground else palette.mutedText,
                        animationSpec = MotionTokens.ColorFadeTween,
                        label = "workshop-tab-color-$idx",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .springPress(0.96f)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                tabScheduler.pulseAutoAnimation(MotionPriority.INTERACTIVE, 260_000_000L)
                                activeTab = idx
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 剪贴板智能探测横幅（任何 Tab 下只要剪贴板有主题链接，即可一键直装）
        val detectedUrl = clipboardThemeUrl
        if (detectedUrl != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accentSoft.copy(alpha = 0.85f))
                    .border(0.8.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "检测到剪贴板中的主题包链接",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = detectedUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = { importDirectUrl(detectedUrl) },
                    enabled = !urlImporting && installingKey == null,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(if (urlImporting) "安装中" else "一键安装", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (installingKey != null || urlImporting) {
            LinearProgressIndicator(
                progress = { installProgress.coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(3.dp)
                    .clip(CircleShape),
                color = palette.accent,
                trackColor = palette.cardAlt,
            )
        }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = {
                val forward = targetState > initialState
                val slideIn = slideInHorizontally(animationSpec = MotionTokens.PlacementSpring) { w ->
                    if (forward) w / 10 else -w / 10
                }
                val slideOut = slideOutHorizontally(animationSpec = MotionTokens.PlacementSpring) { w ->
                    if (forward) -w / 10 else w / 10
                }
                (slideIn + fadeIn(MotionTokens.ContentEnterFadeTween)) togetherWith
                    (slideOut + fadeOut(MotionTokens.ContentExitFadeTween))
            },
            modifier = Modifier.weight(1f),
            label = "workshop-tab-content",
        ) { tab ->
        when (tab) {
            0 -> {
                // 工坊广场：宿主机主题库 + 在线订阅源
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "search-filter") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                placeholder = { Text("搜索主题名、作者或文件名…") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                WorkshopFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = selectedFilter == f,
                                        onClick = { selectedFilter = f },
                                        label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                            }
                        }
                    }

                    if (!catalogError.isNullOrBlank()) {
                        item(key = "catalog-error") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.dangerSoft)
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = catalogError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.danger,
                                )
                            }
                        }
                    }

                    if (hostDir.isNotBlank()) {
                        item(key = "host-dir-banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.border.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = palette.accent, modifier = Modifier.size(17.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "宿主机主题目录（放入 .apsis-theme.zip / 图种即同步）",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = hostDir,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (filteredThemes.isEmpty() && !loadingCatalog) {
                        item(key = "empty-workshop") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.border.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accent, modifier = Modifier.size(28.dp))
                                Text(
                                    text = if (allRemoteThemes.isEmpty()) "工坊货架还是空的" else "没有匹配的主题包",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.foreground,
                                )
                                Text(
                                    text = if (allRemoteThemes.isEmpty()) {
                                        "把 .apsis-theme.zip 或图种卡放入宿主机 ~/.keycode/themes/，或点右上角添加在线订阅源，也能切换到「一键导入」直接粘贴链接安装。"
                                    } else {
                                        "试试清空关键词或切换筛选标签。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.mutedText,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { activeTab = 1 }, shape = RoundedCornerShape(10.dp)) {
                                        Text("去一键导入")
                                    }
                                    Button(onClick = { showFeedsDialog = true }, shape = RoundedCornerShape(10.dp)) {
                                        Text("添加订阅源")
                                    }
                                }
                            }
                        }
                    } else {
                        val rows = filteredThemes.chunked(2)
                        items(rows, key = { pair -> pair.joinToString("|") { "${it.sourceKind}:${it.fileName}" } }) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { item ->
                                    val installedPack = installedById[item.id]
                                    val isCurrent = prefs.activeThemePackId == item.id
                                    val hasUpdate = installedPack != null &&
                                        !installedPack.isBuiltIn &&
                                        ThemeWorkshopRepository.isRemoteThemeNewer(item.updatedAt, installedPack.installedAtMillis)
                                    val key = "${item.sourceKind}:${item.fileName}:${item.id}"
                                    WorkshopThemeGridCard(
                                        item = item,
                                        isDark = isDark,
                                        authToken = if (item.requiresHostAuth) creds?.accessToken else null,
                                        isInstalled = installedPack != null,
                                        isActive = isCurrent,
                                        hasUpdate = hasUpdate,
                                        isInstalling = installingKey == key,
                                        onPrimaryClick = {
                                            if (hasUpdate) {
                                                installRemoteItem(item)
                                            } else if (installedPack != null && !isCurrent) {
                                                activatePack(installedPack)
                                                Toast.makeText(context, "已切换：${installedPack.manifest.name}", Toast.LENGTH_SHORT).show()
                                            } else {
                                                installRemoteItem(item)
                                            }
                                        },
                                        onReinstallClick = { installRemoteItem(item) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                // 一键导入页：URL 直链 + 本地文件/图种/相册 + 系统分享说明
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "url-import-card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Link, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                Text("链接一键安装", style = MaterialTheme.typography.titleSmall, color = palette.foreground)
                            }
                            Text(
                                text = "粘贴 GitHub Release、网盘直链、局域网地址或图种卡 PNG 链接，自动下载、安全校验并立即启用。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                            OutlinedTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                placeholder = { Text("https://.../my-theme.apsis-theme.zip") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            val clip = runCatching { clipboard.getText()?.text }.getOrNull().orEmpty()
                                            if (clip.isNotBlank()) urlInput = clip.trim()
                                        },
                                    ) {
                                        Icon(Icons.Rounded.ContentPaste, contentDescription = "粘贴", modifier = Modifier.size(18.dp))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = { importDirectUrl(urlInput) },
                                enabled = urlInput.isNotBlank() && !urlImporting && installingKey == null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (urlImporting) "正在下载并导入…" else "下载并一键启用")
                            }
                        }
                    }

                    item(key = "local-file-import-card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                Text("本地文件 / 图种卡 / 相册一键成包", style = MaterialTheme.typography.titleSmall, color = palette.foreground)
                            }
                            Text(
                                text = "自动识别 .apsis-theme.zip 压缩包、带隐藏载荷的「图种卡」PNG，或任意普通相册壁纸（自动取色生成个人主题包）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                            OutlinedButton(
                                onClick = {
                                    fileImportLauncher.launch(arrayOf("application/zip", "application/octet-stream", "image/*", "*/*"))
                                },
                                enabled = !urlImporting && installingKey == null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("选择本地主题包或图片")
                            }
                        }
                    }

                    item(key = "share-guide-card") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.cardAlt.copy(alpha = 0.72f))
                                .border(0.75.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "免翻文件夹：支持系统分享 & 深链一键导入",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                            )
                            Text(
                                text = "• 在 QQ、微信、浏览器或文件管理器里收到 .apsis-theme.zip 或「图种卡」PNG，点「分享 → Apsis」即可自动识别并一键导入。\n" +
                                    "• 支持 apsis://theme?url=直链 深链，点击即直达安装确认弹窗。",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedText,
                            )
                        }
                    }
                }
            }

            else -> {
                // 我的主题：管理、编辑、导出图种卡、一键同步上传到宿主机工坊
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(installedPacks, key = { it.id }) { pack ->
                        val isActive = prefs.activeThemePackId == pack.id
                        val isUploading = uploadingPackId == pack.id
                        MyWorkshopPackRow(
                            pack = pack,
                            isDark = isDark,
                            isActive = isActive,
                            isUploading = isUploading,
                            canUploadToHost = creds != null,
                            onActivate = { activatePack(pack) },
                            onEdit = { editingPack = pack },
                            onUploadHost = { uploadToHost(pack) },
                            onExportPng = {
                                scope.launch {
                                    ThemePackRepository.exportPackAsPolyglotPng(context, pack)
                                        .onSuccess { file -> shareFile(file, "image/png", "分享图种卡：${pack.manifest.name}") }
                                        .onFailure { Toast.makeText(context, it.message ?: "导出图种失败", Toast.LENGTH_SHORT).show() }
                                }
                            },
                            onDelete = if (!pack.isBuiltIn) {
                                { deletingPack = pack }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
        }
    }

    // 订阅源管理对话框
    if (showFeedsDialog) {
        AlertDialog(
            onDismissRequest = { showFeedsDialog = false },
            title = { Text("在线主题工坊订阅源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "添加返回标准 catalog.json（含 themes 数组）的 HTTPS 链接，工坊广场会自动合并展示并支持一键安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                    OutlinedTextField(
                        value = newFeedUrl,
                        onValueChange = { newFeedUrl = it },
                        singleLine = true,
                        placeholder = { Text("https://example.com/apsis-themes/catalog.json") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (prefs.themeWorkshopFeedUrls.isEmpty()) {
                        Text("尚未添加在线订阅源（当前默认展示宿主机 ~/.keycode/themes/）。", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                    } else {
                        prefs.themeWorkshopFeedUrls.forEach { feed ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.cardAlt)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = feed,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { scope.launch { store.prefs.removeThemeWorkshopFeedUrl(feed) } },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除", tint = palette.danger, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val clean = newFeedUrl.trim()
                        if (clean.startsWith("http://") || clean.startsWith("https://")) {
                            scope.launch {
                                store.prefs.addThemeWorkshopFeedUrl(clean)
                                newFeedUrl = ""
                            }
                        } else if (clean.isNotEmpty()) {
                            Toast.makeText(context, "请输入有效的 http/https 订阅源链接", Toast.LENGTH_SHORT).show()
                        } else {
                            showFeedsDialog = false
                        }
                    },
                ) {
                    Text(if (newFeedUrl.isNotBlank()) "添加并拉取" else "完成")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFeedsDialog = false }) { Text("关闭") }
            },
        )
    }

    editingPack?.let { target ->
        ThemePackStudioDialog(
            pack = target,
            scope = scope,
            onDismiss = { editingPack = null },
            onSaved = { updated ->
                editingPack = null
                activatePack(updated)
            },
            onExportZip = { pack ->
                scope.launch {
                    ThemePackRepository.exportPackAsZip(context, pack)
                        .onSuccess { file -> shareFile(file, "application/zip", "导出主题包：${pack.manifest.name}") }
                        .onFailure { Toast.makeText(context, it.message ?: "导出 ZIP 失败", Toast.LENGTH_SHORT).show() }
                }
            },
            onExportPng = { pack ->
                scope.launch {
                    ThemePackRepository.exportPackAsPolyglotPng(context, pack)
                        .onSuccess { file -> shareFile(file, "image/png", "分享图种卡：${pack.manifest.name}") }
                        .onFailure { Toast.makeText(context, it.message ?: "导出图种失败", Toast.LENGTH_SHORT).show() }
                }
            },
        )
    }

    deletingPack?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingPack = null },
            title = { Text("删除本地主题包") },
            text = { Text("确定删除「${target.manifest.name}」吗？此操作仅删除手机本地已安装副本。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        deletingPack = null
                        scope.launch {
                            ThemePackRepository.deleteLocalPack(context, id)
                            if (prefs.activeThemePackId == id) store.prefs.clearThemePack()
                            store.prefs.removeFavoriteThemePack(id)
                        }
                    },
                ) {
                    Text("删除", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingPack = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun WorkshopThemeGridCard(
    item: WorkshopThemeItem,
    isDark: Boolean,
    authToken: String?,
    isInstalled: Boolean,
    isActive: Boolean,
    hasUpdate: Boolean = false,
    isInstalling: Boolean,
    onPrimaryClick: () -> Unit,
    onReinstallClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var previewDark by remember(item.id, isDark) { mutableStateOf(isDark) }
    val effectiveDark = if (item.isDualMode) previewDark else isDark
    val coverUrl = if (effectiveDark) item.darkCoverUrl ?: item.coverUrl else item.coverUrl ?: item.darkCoverUrl
    val swatches = (if (effectiveDark && item.darkPaletteSwatches.isNotEmpty()) item.darkPaletteSwatches else item.paletteSwatches)
        .map(::Color)
    val fallbackBrush = remember(swatches, palette.cardAlt, palette.accent) {
        val c1 = swatches.getOrNull(0) ?: palette.cardAlt
        val c2 = swatches.getOrNull(1) ?: palette.accent.copy(alpha = 0.45f)
        Brush.linearGradient(listOf(c1, c2))
    }

    val imageReq = remember(coverUrl, authToken, item.updatedAt) {
        coverUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .apply {
                    if (!authToken.isNullOrBlank()) {
                        httpHeaders(
                            NetworkHeaders.Builder()
                                .set("Authorization", "Bearer $authToken")
                                .build(),
                        )
                    }
                }
                .crossfade(180)
                .build()
        }
    }

    val cardBorderColor by animateColorAsState(
        targetValue = when {
            hasUpdate -> palette.warning
            isActive -> palette.accent
            else -> palette.border.copy(alpha = 0.65f)
        },
        animationSpec = MotionTokens.ColorFadeTween,
        label = "workshop-card-border-${item.id}",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(
                width = if (isActive || hasUpdate) 1.3.dp else 0.75.dp,
                color = cardBorderColor,
                shape = RoundedCornerShape(16.dp),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.22f)
                .background(fallbackBrush),
        ) {
            if (imageReq != null) {
                AsyncImage(
                    model = imageReq,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 顶部左角标：有更新 / v4 骨架 / 角标
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (hasUpdate) {
                    BadgePill("有更新", Color(0xD9D97706), Color.White)
                } else if (item.hasLayoutDsl) {
                    BadgePill("v4", Color(0xCC3B6EF6), Color.White)
                } else if (item.isDualMode) {
                    BadgePill("昼夜", Color(0xBB10171A), Color(0xFFEAF7F3))
                }
                if (item.hasBubbleCrest && !hasUpdate) {
                    BadgePill("角标", Color(0xBB1F3A32), Color(0xFF9DF0D2))
                }
            }
            // 顶部右角标：双模主题支持安装前一键切换预览昼/夜封面与色板
            if (item.isDualMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .springPress(0.88f)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color(0xBB0F1418))
                        .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(99.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            previewDark = !previewDark
                        }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    AnimatedContent(
                        targetState = previewDark,
                        transitionSpec = {
                            (fadeIn(MotionTokens.FadeTween) + scaleIn(initialScale = 0.78f, animationSpec = MotionTokens.MicroSpring)) togetherWith
                                (fadeOut(MotionTokens.ExitFadeTween) + scaleOut(targetScale = 0.78f))
                        },
                        label = "workshop-daynight-pill-${item.id}",
                    ) { darkPreview ->
                        Text(
                            text = if (darkPreview) "夜" else "昼",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (darkPreview) Color(0xFF93C5FD) else Color(0xFFFDE68A),
                            maxLines = 1,
                        )
                    }
                }
            }
            BadgePill(
                text = if (item.hasLayoutDsl) "热插骨架" else item.resolvedLayout.label,
                bg = Color(0xB30F1418),
                fg = Color(0xFFE8EEF2),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
        }

        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = buildString {
                        append(item.sourceLabel)
                        if (item.fileSizeBytes > 0L) {
                            append(" · ")
                            append(formatThemeSize(item.fileSizeBytes))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (swatches.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        swatches.take(3).forEachIndexed { idx, c ->
                            val animSwatch by animateColorAsState(
                                targetValue = c,
                                animationSpec = MotionTokens.ColorFadeTween,
                                label = "workshop-swatch-${item.id}-$idx",
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(animSwatch)
                                    .border(0.5.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPrimaryClick,
                    enabled = !isInstalling,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(34.dp),
                ) {
                    if (isInstalling) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.onAccent)
                    } else {
                        if (isActive && !hasUpdate) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            text = when {
                                hasUpdate -> "更新"
                                isActive -> "使用中"
                                isInstalled -> "启用"
                                else -> "一键安装"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                if (isInstalled && !hasUpdate && !isInstalling) {
                    IconButton(
                        onClick = onReinstallClick,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardAlt),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重新拉取更新",
                            tint = palette.foreground,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MyWorkshopPackRow(
    pack: ResolvedThemePack,
    isDark: Boolean,
    isActive: Boolean,
    isUploading: Boolean,
    canUploadToHost: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onUploadHost: () -> Unit,
    onExportPng: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val coverModel = pack.modelFor(ThemePackSlot.HOME_BG, isDark = isDark)
        ?: pack.modelFor(ThemePackSlot.AI_AVATAR, isDark = isDark)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.card)
            .border(
                width = if (isActive) 1.25.dp else 0.75.dp,
                color = if (isActive) palette.accent else palette.border.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.cardAlt),
            ) {
                if (coverModel != null) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = pack.manifest.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pack.manifest.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(if (pack.isBuiltIn) "内置官方" else "本地主题")
                        append(" · ")
                        append(if (pack.layoutDsl != null) "v4 热插骨架" else pack.manifest.resolvedLayout.label)
                        if (pack.isDualMode) append(" · 昼夜双模")
                        val iconCnt = pack.customIconCountFor(isDark)
                        if (iconCnt > 0) append(" · ${iconCnt}图标")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isActive) {
                BadgePill("使用中", palette.accentSoft, palette.accent)
            } else {
                OutlinedButton(
                    onClick = onActivate,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("启用", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onEdit,
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(32.dp),
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("打包器", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onExportPng,
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(32.dp),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("图种卡", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onUploadHost,
                enabled = canUploadToHost && !isUploading,
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1.15f).height(32.dp),
            ) {
                if (isUploading) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                } else {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("存宿主机", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = palette.danger, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}

private fun formatThemeSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "${bytes} B"
}
