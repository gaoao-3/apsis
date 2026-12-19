package dev.keycode.app.share

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.keycode.app.KeyCodeApp
import dev.keycode.app.MainActivity
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ParsedWebPage
import dev.keycode.app.ui.components.WebPageParserDialog
import dev.keycode.app.ui.components.buildParsedWebAttachmentFileName
import dev.keycode.app.ui.components.buildParsedWebMarkdownDocument
import dev.keycode.app.ui.components.extractFirstHttpUrl
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.KeyCodeFontConfig
import dev.keycode.app.ui.theme.KeyCodeTheme
import dev.keycode.app.ui.theme.KeyCodeThemeOptions
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackImportPreview
import dev.keycode.app.ui.theme.ThemePackOverrides
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.ThemeWorkshopRepository
import dev.keycode.app.ui.theme.UiFontPreset
import dev.keycode.app.ui.theme.resolveEffectiveFontConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 系统分享入口（参考 Kettu ShareActivity）：
 * 从任意 App 分享文本、链接、图片或文件到 Apsis，可选择写入最近会话草稿或直接新建会话。
 */
class ShareActivity : ComponentActivity() {
    private val copiesModel: SharedCopiesModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = (application as KeyCodeApp).store
        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val sharedUris = extractSharedUris(intent)
        copiesModel.start(sharedUris)

        setContent {
            val ui by store.state.collectAsState()
            val copies by copiesModel.copies.collectAsState()
            val prefs = ui.preferences
            val installedPacks by ThemePackRepository.packs.collectAsState()
            LaunchedEffect(Unit) {
                ThemePackRepository.refresh(applicationContext)
            }
            val activeThemePack = remember(
                installedPacks,
                prefs.activeThemePackId,
                prefs.themePackApplyPalette,
                prefs.themePackApplyTypography,
            ) {
                val id = prefs.activeThemePackId
                val pack = if (id.isNotBlank()) installedPacks.firstOrNull { it.id == id } else null
                pack?.let {
                    ActiveThemePackState(
                        pack = it,
                        overrides = ThemePackOverrides(
                            activePackId = id,
                            applyPalette = prefs.themePackApplyPalette,
                            applyTypography = prefs.themePackApplyTypography,
                        ),
                    )
                }
            }
            val effectiveFontConfig = remember(
                prefs.uiFontPreset,
                prefs.customUiFontPath,
                prefs.customCodeFontPath,
                prefs.fontWeightOffset,
                prefs.fontSizeScale,
                activeThemePack,
            ) {
                resolveEffectiveFontConfig(
                    base = KeyCodeFontConfig(
                        uiPreset = UiFontPreset.fromKey(prefs.uiFontPreset),
                        customUiFontPath = prefs.customUiFontPath,
                        customCodeFontPath = prefs.customCodeFontPath,
                        fontWeightOffset = prefs.fontWeightOffset,
                        fontSizeScale = prefs.fontSizeScale,
                    ),
                    activeThemePack = activeThemePack,
                )
            }
            KeyCodeTheme(
                themeMode = prefs.themeMode,
                themePreset = prefs.themePreset,
                dynamicColors = prefs.dynamicColors,
                themeOptions = KeyCodeThemeOptions(
                    customAccentArgb = prefs.customAccentArgb,
                    accentOverrideArgb = prefs.accentOverrideArgb,
                    surfaceTintArgb = prefs.surfaceTintArgb,
                    surfaceTintStrength = prefs.surfaceTintStrength,
                    contrastBoost = prefs.contrastBoost,
                    oledPureBlack = prefs.oledPureBlack,
                ),
                fontConfig = effectiveFontConfig,
                activeThemePack = activeThemePack,
            ) {
                ShareSheetScreen(
                    store = store,
                    initialText = sharedText,
                    sharedUris = sharedUris,
                    hasSharedFiles = sharedUris.isNotEmpty(),
                    copies = copies,
                    onCancel = { finish() },
                    onThemeImported = {
                        copiesModel.handedOff = false
                        startActivity(
                            Intent(this, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                        )
                        finish()
                    },
                    onHandoffToThread = { threadId ->
                        copiesModel.handedOff = true
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("apsis://threads/${Uri.encode(threadId)}"),
                                this,
                                MainActivity::class.java,
                            ).apply {
                                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                        )
                        finish()
                    },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list.orEmpty()
            }
            else -> emptyList()
        }
    }
}

class SharedCopiesModel(application: Application) : AndroidViewModel(application) {
    private val _copies = MutableStateFlow<SharedCopies?>(null)
    val copies: StateFlow<SharedCopies?> = _copies.asStateFlow()
    var handedOff = false
    private var started = false

    fun start(uris: List<Uri>) {
        if (started) return
        started = true
        if (uris.isEmpty()) {
            _copies.value = SharedCopies()
            return
        }
        viewModelScope.launch {
            _copies.value = withContext(Dispatchers.IO) { copySharedFiles(getApplication(), uris) }
        }
    }

    override fun onCleared() {
        if (handedOff) return
        _copies.value?.files?.forEach { it.discard() }
    }
}

@Composable
private fun ShareSheetScreen(
    store: KeyCodeStore,
    initialText: String,
    sharedUris: List<Uri>,
    hasSharedFiles: Boolean,
    copies: SharedCopies?,
    onCancel: () -> Unit,
    onThemeImported: () -> Unit,
    onHandoffToThread: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val state by store.state.collectAsState()
    val context = LocalContext.current
    var detectedThemeUri by remember { mutableStateOf<Uri?>(null) }
    var detectedThemePreview by remember { mutableStateOf<ThemePackImportPreview?>(null) }
    val detectedThemeUrl = remember(initialText) { ThemeWorkshopRepository.looksLikeThemeUrl(initialText) }
    var importingTheme by remember { mutableStateOf(false) }
    val detectedShareUrl = remember(initialText) { extractFirstHttpUrl(initialText) }
    var parsingShareWeb by remember { mutableStateOf(false) }
    var parsedSharePage by remember { mutableStateOf<ParsedWebPage?>(null) }
    var parsedShareError by remember { mutableStateOf<String?>(null) }
    var showParsedSharePreview by remember { mutableStateOf(false) }

    LaunchedEffect(sharedUris) {
        for (uri in sharedUris) {
            val preview = ThemePackRepository.inspectCandidateUri(context, uri)
            if (preview != null) {
                detectedThemeUri = uri
                detectedThemePreview = preview
                break
            }
        }
    }
    val scope = rememberCoroutineScope()

    val recentThreads = remember(state.threads) {
        state.threads.filter { it.archivedAt == null }.sortedByDescending { it.updatedAt }.take(12)
    }
    var targetMode by remember { mutableIntStateOf(0) } // 0 = 最近会话, 1 = 新建会话
    var selectedThreadId by remember(recentThreads) { mutableStateOf(recentThreads.firstOrNull()?.id) }
    var selectedProjectId by remember(state.projects) { mutableStateOf(state.projects.firstOrNull()?.id) }
    var note by remember { mutableStateOf(initialText) }
    var submitting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) {
                Text("取消", color = palette.secondaryText)
            }
            Text(
                text = "分享到 Apsis",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 智能探测：分享进来的 .apsis-theme.zip / 图种卡 PNG 或主题直链 -> 一键导入并启用
            if (detectedThemePreview != null || detectedThemeUrl != null) {
                val preview = detectedThemePreview
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.accentSoft.copy(alpha = 0.88f))
                        .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (preview?.isPolyglotPng == true) "检测到 Apsis 图种主题卡" else "检测到 Apsis 主题包",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    }
                    Text(
                        text = if (preview != null) {
                            buildString {
                                append(preview.manifest.name)
                                append(" · ")
                                append(preview.manifest.resolvedLayout.label)
                                if (preview.manifest.isDualMode) append(" · 昼夜双模")
                                if (preview.manifest.author.isNotBlank()) append("\n作者：${preview.manifest.author}")
                            }
                        } else {
                            "直链：$detectedThemeUrl"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Button(
                        enabled = !importingTheme,
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            importingTheme = true
                            scope.launch {
                                val res = when {
                                    detectedThemeUri != null -> ThemePackRepository.importFromUri(context, detectedThemeUri!!)
                                    detectedThemeUrl != null -> ThemePackRepository.importFromUrl(
                                        context = context,
                                        url = detectedThemeUrl,
                                        httpClient = store.api.httpClient,
                                    )
                                    else -> Result.failure(IllegalStateException("未找到主题包"))
                                }
                                importingTheme = false
                                res.onSuccess { pack ->
                                    store.prefs.activateThemePack(
                                        packId = pack.id,
                                        suggestedMode = pack.manifest.suggestedMode,
                                        topSafeDp = pack.manifest.stage.topSafeDp,
                                        cardAlpha = pack.manifest.stage.cardAlpha,
                                        scrimAlpha = pack.manifest.stage.scrimAlpha,
                                        bubbleCornerDp = pack.manifest.bubble.cornerDp,
                                        composerBgAlpha = pack.manifest.composer.bgAlpha,
                                    )
                                    Toast.makeText(context, "已一键导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
                                    onThemeImported()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "导入主题包失败", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    ) {
                        Text(if (importingTheme) "正在导入并应用…" else "一键导入并启用主题")
                    }
                }
            }

            if (detectedShareUrl != null &&
                detectedThemeUrl == null &&
                detectedThemePreview == null &&
                state.preferences.credentials != null
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.card)
                        .border(1.dp, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (parsedSharePage != null) "已解析网页正文" else "检测到网页链接",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = parsedSharePage?.let { p ->
                            "${p.title.ifBlank { p.siteName }} · 约 ${p.wordCount} 字"
                        } ?: detectedShareUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!parsedShareError.isNullOrBlank()) {
                        Text(
                            text = parsedShareError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.danger,
                        )
                    }
                    if (parsedSharePage == null) {
                        Button(
                            enabled = !parsingShareWeb,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val creds = store.currentCreds() ?: return@Button
                                parsingShareWeb = true
                                parsedShareError = null
                                scope.launch {
                                    runCatching { store.api.parseWebPage(creds, detectedShareUrl) }
                                        .onSuccess { page ->
                                            parsedSharePage = page
                                            Toast.makeText(context, "已解析正文：${page.title}", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            parsedShareError = err.message ?: "网页解析失败"
                                        }
                                    parsingShareWeb = false
                                }
                            },
                        ) {
                            Text(if (parsingShareWeb) "正在解析网页正文…" else "先解析网页正文（附为 Markdown）")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = { showParsedSharePreview = true }) {
                                Text("预览")
                            }
                            TextButton(
                                onClick = {
                                    parsedSharePage = null
                                    parsedShareError = null
                                },
                            ) {
                                Text("移除", color = palette.secondaryText)
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = targetMode == 0,
                    onClick = { targetMode = 0 },
                    label = { Text("最近会话") },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = targetMode == 1,
                    onClick = { targetMode = 1 },
                    label = { Text("新建会话") },
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("附言或提示词") },
                placeholder = { Text("补充说明…") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            if (hasSharedFiles) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.card)
                        .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (copies == null) {
                        Text("正在读取分享的文件…", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    } else {
                        if (copies.files.isNotEmpty()) {
                            Text(
                                text = "已准备 ${copies.files.size} 个附件：${copies.files.joinToString(", ") { it.name }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.foreground,
                            )
                        }
                        copies.tooLarge.forEach { name ->
                            Text("已跳过 $name（超过 20 MB 限制）", style = MaterialTheme.typography.labelSmall, color = palette.warning)
                        }
                        copies.unreadable.forEach { name ->
                            Text("无法读取 $name", style = MaterialTheme.typography.labelSmall, color = palette.danger)
                        }
                    }
                }
            }

            if (state.preferences.credentials == null) {
                Text(
                    text = "Apsis 尚未配对宿主机，请先打开主应用完成配对。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger,
                )
            } else if (targetMode == 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(1.dp, palette.border, RoundedCornerShape(14.dp)),
                ) {
                    if (recentThreads.isEmpty()) {
                        Text(
                            text = "暂无最近会话，可切换到「新建会话」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(14.dp),
                        )
                    } else {
                        recentThreads.forEachIndexed { idx, thread ->
                            if (idx > 0) HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                            val picked = selectedThreadId == thread.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (picked) palette.accentSoft else palette.card)
                                    .clickable { selectedThreadId = thread.id }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = thread.title.ifBlank { "未命名会话" },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOfNotNull(thread.projectName, thread.engine.uppercase()).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                    )
                                }
                                if (picked) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(1.dp, palette.border, RoundedCornerShape(14.dp)),
                ) {
                    if (state.projects.isEmpty()) {
                        Text(
                            text = "暂无已注册项目，请先在主应用添加项目。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            modifier = Modifier.padding(14.dp),
                        )
                    } else {
                        state.projects.forEachIndexed { idx, proj ->
                            if (idx > 0) HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                            val picked = selectedProjectId == proj.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (picked) palette.accentSoft else palette.card)
                                    .clickable { selectedProjectId = proj.id }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(proj.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
                                    Text(proj.rootPath, style = MaterialTheme.typography.labelSmall, color = palette.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (picked) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        val canSubmit = !submitting &&
            copies != null &&
            state.preferences.credentials != null &&
            ((targetMode == 0 && selectedThreadId != null) || (targetMode == 1 && selectedProjectId != null))

        Button(
            enabled = canSubmit,
            onClick = {
                val baseFiles = copies?.files.orEmpty()
                val pageToAttach = parsedSharePage
                val finalizeWithFiles: (List<SharedFileCopy>) -> Unit = { allFiles ->
                    if (targetMode == 0 && selectedThreadId != null) {
                        val tid = selectedThreadId!!
                        store.stageSharedDraft(tid, SharedDraftPayload(text = note, files = allFiles))
                        onHandoffToThread(tid)
                    } else if (targetMode == 1 && selectedProjectId != null) {
                        val proj = state.projects.firstOrNull { it.id == selectedProjectId }
                        if (proj != null) {
                            submitting = true
                            scope.launch {
                                val creds = store.currentCreds()
                                if (creds == null) {
                                    submitting = false
                                    return@launch
                                }
                                runCatching {
                                    store.api.createThread(
                                        creds = creds,
                                        projectId = proj.id,
                                        cwd = proj.rootPath,
                                        title = note.trim().lineSequence().firstOrNull()?.take(24)?.ifBlank { "分享任务" } ?: "分享任务",
                                    )
                                }.onSuccess { created ->
                                    store.stageSharedDraft(created.id, SharedDraftPayload(text = note, files = allFiles))
                                    onHandoffToThread(created.id)
                                }.onFailure { err ->
                                    submitting = false
                                    Toast.makeText(context, err.message ?: "新建会话失败", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
                if (pageToAttach != null) {
                    submitting = true
                    scope.launch {
                        val mdFile = withContext(Dispatchers.IO) {
                            runCatching {
                                val dir = java.io.File(context.cacheDir, "shared_drafts").apply { mkdirs() }
                                val fileName = buildParsedWebAttachmentFileName(pageToAttach)
                                val tempFile = java.io.File(dir, "${java.util.UUID.randomUUID()}-$fileName")
                                tempFile.writeText(buildParsedWebMarkdownDocument(pageToAttach), Charsets.UTF_8)
                                SharedFileCopy(name = fileName, mimeType = "text/markdown", file = tempFile)
                            }.getOrNull()
                        }
                        submitting = false
                        val allFiles = if (mdFile != null) baseFiles + mdFile else baseFiles
                        finalizeWithFiles(allFiles)
                    }
                } else {
                    finalizeWithFiles(baseFiles)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(if (submitting) "正在准备会话…" else "添加到草稿并打开")
        }
    }

    if (showParsedSharePreview && parsedSharePage != null) {
        WebPageParserDialog(
            targetUrl = detectedShareUrl.orEmpty(),
            loading = false,
            page = parsedSharePage,
            errorMessage = null,
            onDismiss = { showParsedSharePreview = false },
        )
    }
}
