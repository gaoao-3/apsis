package dev.keycode.app.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import androidx.compose.ui.res.painterResource
import dev.keycode.app.R
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackComposerStyle
import dev.keycode.app.ui.theme.ThemePackAtmosphereKind
import dev.keycode.app.ui.theme.ThemePackEnvironmentLevel
import dev.keycode.app.ui.theme.ThemePackIconSlot
import dev.keycode.app.ui.theme.ThemePackIconTintMode
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.ThemePackSlot
import dev.keycode.app.ui.theme.pickNextRotatedThemePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/**
 * 外观设置页「子主题包工坊 v2」：
 * - 4 套内置原创包 + 本地导入包画廊，支持 ❤️ 收藏与冷启动随机轮换
 * - 8 大槽位相册换图与可选槽位一键清除
 * - 4 套原创布局骨架切换、气泡圆角/不透明度、底栏背景可见度、扒栏挂件与字体联动
 * - 一键「主题包打包器」弹窗编辑名称/问候语/占位语/配色/字体并导出 `.apsis-theme.png` 图种或 `.zip`
 */
@Composable
fun ThemePackWorkshopSection(
    prefs: AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val haptic = LocalHapticFeedback.current
    val packs by ThemePackRepository.packs.collectAsState()

    var busy by remember { mutableStateOf(false) }
    var pendingSlotReplace by rememberSaveable { mutableStateOf<ThemePackSlot?>(null) }
    var pendingIconSlotReplace by rememberSaveable { mutableStateOf<ThemePackIconSlot?>(null) }
    var pendingAppIconReplace by rememberSaveable { mutableStateOf(false) }
    var pendingDeletePack by remember { mutableStateOf<ResolvedThemePack?>(null) }
    var showStudioDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (packs.isEmpty()) {
            ThemePackRepository.refresh(context)
        }
    }

    val activePack = remember(packs, prefs.activeThemePackId) {
        if (prefs.activeThemePackId.isBlank()) null else packs.firstOrNull { it.id == prefs.activeThemePackId }
    }

    fun activatePack(pack: ResolvedThemePack) {
        prefetchThemePackAssets(context, pack, isDark = isDark)
        scope.launch {
            store.prefs.activateThemePack(
                packId = pack.id,
                suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                topSafeDp = pack.manifest.stage.topSafeDp,
                cardAlpha = pack.manifest.stage.cardAlpha,
                scrimAlpha = pack.manifest.stage.scrimAlpha,
                composerBgAlpha = pack.manifest.composer.bgAlpha,
                bubbleCornerDp = pack.manifest.bubble.cornerDp,
            )
        }
    }

    // 统一导入：支持 .apsis-theme.zip / .apsis-theme.png 图种 / 普通相册图片
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val res = ThemePackRepository.importFromUri(context, uri)
            busy = false
            res.onSuccess { pack ->
                activatePack(pack)
                Toast.makeText(context, "已导入并启用：${pack.manifest.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入主题包失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    // 8 槽位换图
    val slotImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        val slot = pendingSlotReplace
        pendingSlotReplace = null
        val targetPack = activePack
        if (uri == null || slot == null || targetPack == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val res = ThemePackRepository.replaceSlotImage(context, targetPack, slot, uri, forDark = isDark)
            busy = false
            res.onSuccess { updatedPack ->
                if (updatedPack.id != prefs.activeThemePackId) {
                    store.prefs.activateThemePack(
                        packId = updatedPack.id,
                        suggestedMode = null,
                        topSafeDp = prefs.themePackTopSafeDp,
                        cardAlpha = prefs.themePackCardAlpha,
                        scrimAlpha = prefs.themePackScrimAlpha,
                        composerBgAlpha = prefs.themePackComposerBgAlpha,
                        bubbleCornerDp = prefs.themePackBubbleCornerDp,
                    )
                }
                Toast.makeText(context, "已更新${slot.label}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "替换图片失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    // 12 槽位 UI 图标与桌面图标替换（支持 SVG / PNG / WebP / JPG）
    val iconFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val iconSlot = pendingIconSlotReplace
        val isAppIcon = pendingAppIconReplace
        pendingIconSlotReplace = null
        pendingAppIconReplace = false
        val targetPack = activePack
        if (uri == null || targetPack == null || (iconSlot == null && !isAppIcon)) {
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            val res = if (isAppIcon) {
                ThemePackRepository.replaceAppIcon(context, targetPack, uri, forDark = isDark)
            } else {
                ThemePackRepository.replaceIconImage(context, targetPack, iconSlot!!, uri, forDark = isDark)
            }
            busy = false
            res.onSuccess { updatedPack ->
                if (updatedPack.id != prefs.activeThemePackId) {
                    store.prefs.activateThemePack(
                        packId = updatedPack.id,
                        suggestedMode = null,
                        topSafeDp = prefs.themePackTopSafeDp,
                        cardAlpha = prefs.themePackCardAlpha,
                        scrimAlpha = prefs.themePackScrimAlpha,
                        composerBgAlpha = prefs.themePackComposerBgAlpha,
                        bubbleCornerDp = prefs.themePackBubbleCornerDp,
                    )
                }
                val targetName = if (isAppIcon) "桌面图标" else iconSlot!!.label
                Toast.makeText(context, "已更新$targetName", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "替换图标失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun shareExportedFile(file: File, mimeType: String, chooserTitle: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "无法拉起分享面板", Toast.LENGTH_SHORT).show()
        }
    }

    fun exportPng(pack: ResolvedThemePack) {
        busy = true
        scope.launch {
            val res = ThemePackRepository.exportPackAsPolyglotPng(context, pack)
            busy = false
            res.onSuccess { file ->
                shareExportedFile(file, "image/png", "分享 Apsis 图种主题卡")
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导出图种失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun exportZip(pack: ResolvedThemePack) {
        busy = true
        scope.launch {
            val res = ThemePackRepository.exportPackAsZip(context, pack)
            busy = false
            res.onSuccess { file ->
                shareExportedFile(file, "application/zip", "导出 Apsis 主题包 (.zip)")
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导出 ZIP 失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val modeBadge = if (activePack?.isDualMode == true) {
        if (isDark) "深色夜景" else "浅色昼景"
    } else {
        null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Card A: 子主题包画廊、导入/打包/导出与冷启动轮换
        WorkshopSectionCard(
            title = "子主题包",
            trailingLabel = if (packs.isNotEmpty()) "${packs.size} 套可用" else null,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "内置深浅二合一昼夜主题包，随系统自动切换昼夜壁纸、配色与图标；亦支持导入 .zip / .png 图种或相册图片。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )

                // 横向主题包画廊（本地导入包优先展示，方便直接看到刚导入与当前激活的包）
                val orderedPacks = remember(packs, prefs.activeThemePackId) {
                    packs.sortedWith(
                        compareByDescending<ResolvedThemePack> { it.id == prefs.activeThemePackId }
                            .thenBy { it.isBuiltIn },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThemePackDisableCard(
                        selected = prefs.activeThemePackId.isBlank(),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.clearThemePack() }
                        },
                    )

                    orderedPacks.forEach { pack ->
                        val isSelected = prefs.activeThemePackId == pack.id
                        val isFavorite = pack.id in prefs.favoriteThemePackIds
                        ThemePackGalleryCard(
                            pack = pack,
                            isDark = isDark,
                            selected = isSelected,
                            favorite = isFavorite,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activatePack(pack)
                            },
                            onToggleFavorite = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.toggleFavoriteThemePack(pack.id) }
                            },
                            onDelete = if (!pack.isBuiltIn) {
                                { pendingDeletePack = pack }
                            } else {
                                null
                            },
                        )
                    }
                }

                // 操作栏：导入主题 / 打包编辑 / 图种卡
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "image/*", "*/*"))
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1.15f),
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (busy) "处理中…" else if (activePack != null) "导入主题" else "导入主题包 / 相册",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (activePack != null) {
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showStudioDialog = true
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("打包器", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                exportPng(activePack)
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(0.95f),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("图种卡", maxLines = 1)
                        }
                    }
                }

                // 收藏夹随机轮换栏（Kmeer 经典玩法）
                val starredCount = remember(packs, prefs.favoriteThemePackIds) {
                    packs.count { it.id in prefs.favoriteThemePackIds }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.cardAlt.copy(alpha = 0.72f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "冷启动随机轮换收藏（已收藏 $starredCount 套）",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.foreground,
                        )
                        Text(
                            text = "点击卡片右上角 ♥ 收藏，重启 App 自动随机切换",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                    if (starredCount >= 1) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val next = pickNextRotatedThemePack(packs, prefs.favoriteThemePackIds, prefs.activeThemePackId)
                                if (next != null) {
                                    activatePack(next)
                                    Toast.makeText(context, "随机切换至：${next.manifest.name}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "立即随机换一套", tint = palette.accent, modifier = Modifier.size(19.dp))
                        }
                    }
                    Switch(
                        checked = prefs.themePackAutoRotateOnLaunch,
                        onCheckedChange = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (enabled && starredCount == 0 && activePack != null) {
                                scope.launch {
                                    store.prefs.toggleFavoriteThemePack(activePack.id)
                                    store.prefs.setThemePackAutoRotateOnLaunch(true)
                                }
                            } else {
                                scope.launch { store.prefs.setThemePackAutoRotateOnLaunch(enabled) }
                            }
                        },
                    )
                }
            }
        }

        // Card B: 仅在已激活子主题包时以紧凑 2 分区卡片展示「主题联动 / 壁纸图标」；
        // 布局骨架、顶部留白、护眼遮罩、气泡圆角、不透明度与底栏可见度均严格绑定于主题包 manifest。
        if (activePack != null) {
            var activeSubTab by rememberSaveable(activePack.id) { mutableIntStateOf(0) }
            val subTabs = remember { listOf("主题联动", "壁纸图标") }
            val boundLayout = activePack.manifest.resolvedLayout

            WorkshopSectionCard(
                title = "当前主题 · ${activePack.manifest.name}",
                trailingLabel = listOfNotNull(boundLayout.label, modeBadge).joinToString(" · "),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 紧凑 2 分区切换胶囊
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.cardAlt.copy(alpha = 0.72f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        subTabs.forEachIndexed { idx, label ->
                            val selected = activeSubTab == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) palette.card else Color.Transparent)
                                    .border(
                                        width = if (selected) 0.75.dp else 0.dp,
                                        color = if (selected) palette.border else Color.Transparent,
                                        shape = RoundedCornerShape(9.dp),
                                    )
                                    .clickable {
                                        if (!selected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            activeSubTab = idx
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) palette.accent else palette.secondaryText,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    when (activeSubTab) {
                        0 -> {
                            // Tab 0: 主题联动开关 + 互动氛围 + 绑定骨架与内置参数铭牌
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("同步主题包色板", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                    Text("关闭后恢复基础浅/深色或动态取色，保留当前壁纸与图标", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                }
                                Switch(
                                    checked = prefs.themePackApplyPalette,
                                    onCheckedChange = { enabled ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch { store.prefs.setThemePackApplyPalette(enabled) }
                                    },
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("同步主题包字体与排版", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                    Text(activePack.typographySummary(), style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                }
                                Switch(
                                    checked = prefs.themePackApplyTypography,
                                    onCheckedChange = { enabled ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch { store.prefs.setThemePackApplyTypography(enabled) }
                                    },
                                )
                            }

                            if (activePack.modelFor(ThemePackSlot.COMPOSER_PEEK, isDark = isDark) != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("显示底栏扒栏挂件", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                        Text("在输入框上沿展示主题包自带的透明角色/装饰挂件", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                    }
                                    Switch(
                                        checked = prefs.themePackShowComposerPeek,
                                        onCheckedChange = { enabled ->
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch { store.prefs.setThemePackShowComposerPeek(enabled) }
                                        },
                                    )
                                }
                            }

                            if (activePack.hasAltAvatar) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("切换备选头像", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                        Text("此主题包包含第二套头像（如 Q 版/彩蛋立绘）", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                    }
                                    Switch(
                                        checked = prefs.themePackUseAltAvatar,
                                        onCheckedChange = { enabled ->
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch { store.prefs.setThemePackUseAltAvatar(enabled) }
                                        },
                                    )
                                }
                            }

                            HorizontalDivider(color = palette.separator.copy(alpha = 0.65f))

                            val currentEnvLevel = ThemePackEnvironmentLevel.fromKey(prefs.themePackEnvironmentLevel)
                            val packAtmo = activePack.manifest.environment.atmosphereFor(isDark).let {
                                if (it != ThemePackAtmosphereKind.NONE) it
                                else if (isDark) ThemePackAtmosphereKind.FIREFLIES else ThemePackAtmosphereKind.GOLD_DUST
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "互动氛围 · ${packAtmo.label}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = "触控风场 + 彩蛋联动",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ThemePackEnvironmentLevel.entries.forEach { lvl ->
                                        FilterChip(
                                            selected = currentEnvLevel == lvl,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                scope.launch { store.prefs.setThemePackEnvironmentLevel(lvl.key) }
                                            },
                                            label = { Text(lvl.label, maxLines = 1) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("2.5D 陀螺仪视差", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                    Text("倾斜手机时壁纸与挂件产生立体景深微动（息屏自动停止）", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                }
                                Switch(
                                    checked = prefs.themePackParallaxEnabled,
                                    onCheckedChange = { enabled ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch { store.prefs.setThemePackParallaxEnabled(enabled) }
                                    },
                                )
                            }

                            HorizontalDivider(color = palette.separator.copy(alpha = 0.65f))

                            // 主题绑定骨架与内置参数铭牌（只读，由主题包 manifest 统一定义）
                            val stageSpec = activePack.manifest.stage
                            val bubbleSpec = activePack.manifest.bubble
                            val composerSpec = activePack.manifest.composer
                            val boundMaterial = dev.keycode.app.data.GlassMaterialMode.fromKeyOrNull(activePack.manifest.materialStyle)
                                ?: if (ThemePackComposerStyle.fromKeyOrNull(composerSpec.style) == ThemePackComposerStyle.Y2K_WINDOW) {
                                    dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW
                                } else {
                                    dev.keycode.app.data.GlassMaterialMode.LIQUID_GLASS
                                }
                            val boundComposer = ThemePackComposerStyle.fromKeyOrNull(composerSpec.style)
                                ?: if (boundMaterial == dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW) {
                                    ThemePackComposerStyle.Y2K_WINDOW
                                } else {
                                    ThemePackComposerStyle.DEFAULT
                                }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardAlt.copy(alpha = 0.62f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "绑定骨架：${boundLayout.label} · ${boundLayout.subtitle}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = "材质与输入框：${boundMaterial.label} · ${boundComposer.label}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent,
                                )
                                Text(
                                    text = buildString {
                                        append("内置参数：留白 ${stageSpec.topSafeDp}dp · 遮罩 ${(stageSpec.scrimAlpha * 100).roundToInt()}%")
                                        append(" · 卡片 ${(stageSpec.cardAlpha * 100).roundToInt()}% · 圆角 ${bubbleSpec.cornerDp}dp")
                                        if (activePack.modelFor(ThemePackSlot.COMPOSER_BG, isDark = isDark) != null) {
                                            append(" · 底栏 ${(composerSpec.bgAlpha * 100).roundToInt()}%")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    busy = true
                                    scope.launch {
                                        val res = ThemePackRepository.duplicatePack(context, activePack)
                                        busy = false
                                        res.onSuccess { copied ->
                                            activatePack(copied)
                                            Toast.makeText(context, "已创建副本：${copied.manifest.name}", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "复制主题包失败", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                },
                                enabled = !busy,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("复制当前主题为本地副本", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        else -> {
                            // Tab 1: 壁纸与图标定制
                            Text(
                                text = "壁纸与挂件槽位（点选换图）",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ThemePackSlot.entries.forEach { slot ->
                                    val hasSlotImage = activePack.modelFor(slot, isDark = isDark) != null
                                    FilterChip(
                                        selected = hasSlotImage && slot.optional,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            pendingSlotReplace = slot
                                            slotImageLauncher.launch("image/*")
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(15.dp))
                                        },
                                        trailingIcon = if (slot.optional && hasSlotImage) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "清除${slot.label}",
                                                    modifier = Modifier
                                                        .size(15.dp)
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            busy = true
                                                            scope.launch {
                                                                val res = ThemePackRepository.clearSlotImage(context, activePack, slot, forDark = isDark)
                                                                busy = false
                                                                res.onSuccess { updated ->
                                                                    if (updated.id != prefs.activeThemePackId) {
                                                                        store.prefs.activateThemePack(
                                                                            packId = updated.id,
                                                                            suggestedMode = null,
                                                                            topSafeDp = prefs.themePackTopSafeDp,
                                                                            cardAlpha = prefs.themePackCardAlpha,
                                                                            scrimAlpha = prefs.themePackScrimAlpha,
                                                                            composerBgAlpha = prefs.themePackComposerBgAlpha,
                                                                            bubbleCornerDp = prefs.themePackBubbleCornerDp,
                                                                        )
                                                                    }
                                                                    Toast.makeText(context, "已移除${slot.label}", Toast.LENGTH_SHORT).show()
                                                                }
                                                            }
                                                        },
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        label = {
                                            val shortLabel = when (slot) {
                                                ThemePackSlot.HOME_BG -> "主界面"
                                                ThemePackSlot.CHAT_BG -> "聊天"
                                                ThemePackSlot.CHAT_FG -> "水印"
                                                ThemePackSlot.DRAWER_BG -> "侧栏"
                                                ThemePackSlot.TOPBAR_BG -> "顶栏"
                                                ThemePackSlot.USER_BUBBLE_BG -> "气泡"
                                                ThemePackSlot.BUBBLE_CREST -> "角标"
                                                ThemePackSlot.COMPOSER_BG -> "底栏"
                                                ThemePackSlot.COMPOSER_PEEK -> "挂件"
                                                ThemePackSlot.AI_AVATAR -> "头像"
                                            }
                                            Text(shortLabel)
                                        },
                                    )
                                }
                            }

                            val customIconCount = activePack.customIconCountFor(isDark = isDark)
                            val effectiveTintMode = activePack.manifest.iconTintModeFor(isDark = isDark)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "界面图标定制（$customIconCount / ${ThemePackIconSlot.entries.size}）",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = "支持 SVG / PNG / WebP",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ThemePackIconSlot.entries.forEach { slot ->
                                        val customModel = activePack.iconModelFor(slot, isDark = isDark)
                                        val isCustomized = customModel != null
                                        ThemePackIconSlotTile(
                                            slot = slot,
                                            customModel = customModel,
                                            tintMode = effectiveTintMode,
                                            onPick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                pendingAppIconReplace = false
                                                pendingIconSlotReplace = slot
                                                iconFileLauncher.launch(arrayOf("image/svg+xml", "image/png", "image/webp", "image/*", "*/*"))
                                            },
                                            onClear = if (isCustomized) {
                                                {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    busy = true
                                                    scope.launch {
                                                        val res = ThemePackRepository.clearIconImage(context, activePack, slot, forDark = isDark)
                                                        busy = false
                                                        res.onSuccess { updated ->
                                                            if (updated.id != prefs.activeThemePackId) {
                                                                store.prefs.activateThemePack(
                                                                    packId = updated.id,
                                                                    suggestedMode = null,
                                                                    topSafeDp = prefs.themePackTopSafeDp,
                                                                    cardAlpha = prefs.themePackCardAlpha,
                                                                    scrimAlpha = prefs.themePackScrimAlpha,
                                                                    composerBgAlpha = prefs.themePackComposerBgAlpha,
                                                                    bubbleCornerDp = prefs.themePackBubbleCornerDp,
                                                                )
                                                            }
                                                            Toast.makeText(context, "已恢复默认${slot.label}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            } else {
                                                null
                                            },
                                        )
                                    }
                                }

                                if (customIconCount > 0) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ThemePackIconTintMode.entries.forEach { mode ->
                                            FilterChip(
                                                selected = effectiveTintMode == mode,
                                                onClick = {
                                                    if (effectiveTintMode == mode || busy) return@FilterChip
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    busy = true
                                                    scope.launch {
                                                        val res = ThemePackRepository.updateIconTintMode(context, activePack, mode, forDark = isDark)
                                                        busy = false
                                                        res.onSuccess { updated ->
                                                            if (updated.id != prefs.activeThemePackId) {
                                                                store.prefs.activateThemePack(
                                                                    packId = updated.id,
                                                                    suggestedMode = null,
                                                                    topSafeDp = prefs.themePackTopSafeDp,
                                                                    cardAlpha = prefs.themePackCardAlpha,
                                                                    scrimAlpha = prefs.themePackScrimAlpha,
                                                                    composerBgAlpha = prefs.themePackComposerBgAlpha,
                                                                    bubbleCornerDp = prefs.themePackBubbleCornerDp,
                                                                )
                                                            }
                                                        }
                                                    }
                                                },
                                                label = { Text(mode.label, maxLines = 1) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }

                                val appIconModel = activePack.appIconModelFor(isDark = isDark)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.cardAlt.copy(alpha = 0.65f))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.border, RoundedCornerShape(9.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (appIconModel != null) {
                                            if (isSvgIconModel(appIconModel)) {
                                                ThemePackIconModelView(
                                                    model = appIconModel,
                                                    size = 28.dp,
                                                    tint = palette.accent,
                                                    tintMode = ThemePackIconTintMode.ORIGINAL,
                                                    contentDescription = "桌面图标预览",
                                                )
                                            } else {
                                                AsyncImage(
                                                    model = rememberThemePackImageRequest(appIconModel, crossfadeMs = 140),
                                                    contentDescription = "桌面图标预览",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.AppShortcut,
                                                contentDescription = null,
                                                tint = palette.accent,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "主题桌面图标",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = palette.foreground,
                                        )
                                        Text(
                                            text = if (activePack.hasExplicitAppIcon(isDark)) "已配置专属图标，可一键固定至桌面" else "默认沿用包内头像，亦可单独替换",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            pendingIconSlotReplace = null
                                            pendingAppIconReplace = true
                                            iconFileLauncher.launch(arrayOf("image/*"))
                                        },
                                        enabled = !busy,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text("换图", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                val res = pinThemePackDesktopShortcut(context, activePack, isDark = isDark)
                                                res.onSuccess {
                                                    Toast.makeText(context, "已请求固定主题桌面图标", Toast.LENGTH_SHORT).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "固定桌面图标失败", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        },
                                        enabled = !busy && appIconModel != null,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("固定桌面", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStudioDialog && activePack != null) {
        ThemePackStudioDialog(
            pack = activePack,
            scope = scope,
            onDismiss = { showStudioDialog = false },
            onSaved = { updated ->
                scope.launch {
                    if (updated.id != prefs.activeThemePackId) {
                        store.prefs.activateThemePack(
                            packId = updated.id,
                            suggestedMode = if (updated.isDualMode) null else updated.manifest.suggestedMode,
                            topSafeDp = prefs.themePackTopSafeDp,
                            cardAlpha = prefs.themePackCardAlpha,
                            scrimAlpha = prefs.themePackScrimAlpha,
                            composerBgAlpha = prefs.themePackComposerBgAlpha,
                            bubbleCornerDp = updated.manifest.bubble.cornerDp,
                        )
                    } else {
                        store.prefs.setThemePackBubbleCornerDp(updated.manifest.bubble.cornerDp)
                        store.prefs.setThemePackLayoutOverride("")
                    }
                }
            },
            onExportPng = { updated ->
                showStudioDialog = false
                exportPng(updated)
            },
            onExportZip = { updated ->
                showStudioDialog = false
                exportZip(updated)
            },
        )
    }

    pendingDeletePack?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePack = null },
            title = { Text("删除本地主题包？") },
            text = { Text("将从本机移除「${target.manifest.name}」，不会影响原文件或内置官方包。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletePack = null
                        scope.launch {
                            if (prefs.activeThemePackId == target.id) {
                                store.prefs.clearThemePack()
                            }
                            store.prefs.removeFavoriteThemePack(target.id)
                            ThemePackRepository.deleteLocalPack(context, target.id)
                            Toast.makeText(context, "已删除 ${target.manifest.name}", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("删除", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePack = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun WorkshopSectionCard(
    title: String,
    trailingLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!trailingLabel.isNullOrBlank()) {
                Text(
                    text = trailingLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.accent,
                    maxLines = 1,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.card)
                .border(0.6.dp, palette.border.copy(alpha = 0.55f), shape),
            content = content,
        )
    }
}

@Composable
private fun ThemePackDisableCard(
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .width(104.dp)
            .height(164.dp)
            .clip(shape)
            .background(palette.cardAlt)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.border,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.Block,
                contentDescription = null,
                tint = if (selected) palette.accent else palette.mutedText,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "不使用\n主题包",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) palette.accent else palette.foreground,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun ThemePackGalleryCard(
    pack: ResolvedThemePack,
    isDark: Boolean,
    selected: Boolean,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    val bgModel = pack.modelFor(ThemePackSlot.HOME_BG, isDark = isDark)
    val avModel = pack.modelFor(ThemePackSlot.AI_AVATAR, isDark = isDark)

    val bgRequest = rememberThemePackImageRequest(model = bgModel, crossfadeMs = 160)
    val avRequest = rememberThemePackImageRequest(model = avModel, crossfadeMs = 160)

    Box(
        modifier = Modifier
            .width(126.dp)
            .height(164.dp)
            .clip(shape)
            .background(palette.cardAlt)
            .border(
                width = if (selected) 2.2.dp else 1.dp,
                color = if (selected) palette.accent else palette.border,
                shape = shape,
            )
            .clickable(onClick = onClick),
    ) {
        if (bgRequest != null) {
            AsyncImage(
                model = bgRequest,
                contentDescription = pack.manifest.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.14f),
                            0.55f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
                ),
        )

        // 左上角标签
        val badgeText = buildString {
            append(if (pack.isBuiltIn) "官方" else "本地")
            when {
                pack.isDualMode -> append("·昼夜")
                pack.manifest.suggestedMode == ThemeMode.DARK -> append("·深")
                pack.manifest.suggestedMode == ThemeMode.LIGHT -> append("·浅")
            }
        }
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.54f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )

        // 右上角：收藏 ♥ + 选中/删除标
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onToggleFavorite),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (favorite) "取消收藏" else "收藏主题包",
                    tint = if (favorite) Color(0xFFFF5E7E) else Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(14.dp),
                )
            }

            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已启用",
                    tint = palette.accent,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            } else if (onDelete != null) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除本地包",
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        // 底部头像 + 标题
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (avRequest != null) {
                AsyncImage(
                    model = avRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                )
            }
            Text(
                text = pack.manifest.name,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.5.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ThemePackIconSlotTile(
    slot: ThemePackIconSlot,
    customModel: Any?,
    tintMode: ThemePackIconTintMode,
    onPick: () -> Unit,
    onClear: (() -> Unit)?,
) {
    val palette = LocalKeyCodePalette.current
    val isCustomized = customModel != null
    val shape = RoundedCornerShape(13.dp)
    val bgColor = if (isCustomized) palette.accentSoft.copy(alpha = 0.72f) else palette.cardAlt.copy(alpha = 0.62f)
    val borderColor = if (isCustomized) palette.accent.copy(alpha = 0.72f) else palette.border
    val iconTint = if (isCustomized) palette.accent else palette.foreground

    Box(
        modifier = Modifier
            .width(58.dp)
            .clip(shape)
            .background(bgColor)
            .border(if (isCustomized) 1.dp else 0.75.dp, borderColor, shape)
            .clickable(onClick = onPick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        if (onClear != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(palette.card.copy(alpha = 0.92f))
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "恢复默认${slot.label}",
                    tint = palette.mutedText,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (customModel != null) {
                    ThemePackIconModelView(
                        model = customModel,
                        size = 20.dp,
                        tint = iconTint,
                        tintMode = tintMode,
                        contentDescription = slot.label,
                    )
                } else {
                    when (slot) {
                        ThemePackIconSlot.WORKSPACE -> Icon(
                            imageVector = Icons.Rounded.GridView,
                            contentDescription = slot.label,
                            tint = palette.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        ThemePackIconSlot.SETTINGS -> Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = slot.label,
                            tint = palette.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        else -> {
                            val defaultRes = when (slot) {
                                ThemePackIconSlot.MENU -> R.drawable.ic_kc_menu
                                ThemePackIconSlot.HOST -> R.drawable.ic_kc_host
                                ThemePackIconSlot.PLUS -> R.drawable.ic_kc_plus
                                ThemePackIconSlot.SEND -> R.drawable.ic_kc_send_up
                                ThemePackIconSlot.STOP -> R.drawable.ic_kc_stop
                                ThemePackIconSlot.MIC -> R.drawable.ic_kc_mic
                                ThemePackIconSlot.NEW_CHAT -> R.drawable.ic_kc_new_chat
                                ThemePackIconSlot.FOLDER -> R.drawable.ic_kc_folder
                                ThemePackIconSlot.SEARCH -> R.drawable.ic_kc_search
                                ThemePackIconSlot.TERMINAL -> R.drawable.ic_kc_terminal
                                ThemePackIconSlot.WORKSPACE, ThemePackIconSlot.SETTINGS -> R.drawable.ic_kc_menu
                            }
                            Icon(
                                painter = painterResource(id = defaultRes),
                                contentDescription = slot.label,
                                tint = palette.secondaryText,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            Text(
                text = slot.shortLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = if (isCustomized) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isCustomized) palette.foreground else palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 可视化布局骨架微缩线框预览卡：
 * 用实时主题色板绘制每种骨架的顶栏、安全窗、用户气泡、AI 承载面与底栏差异，一眼看懂排版结构。
 */
@Composable
private fun ThemePackLayoutWireframeCard(
    archetype: ThemePackLayoutArchetype,
    selected: Boolean,
    isPackDefault: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val tokens = remember(archetype) { archetype.layoutTokens() }
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (selected) palette.accent else palette.border.copy(alpha = 0.72f)
    val bgColor = if (selected) palette.accentSoft.copy(alpha = 0.42f) else palette.cardAlt.copy(alpha = 0.56f)

    Column(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(if (selected) 1.4.dp else 0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // 微缩手机视口示意画布
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.canvas)
                .border(0.6.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val padX = when (archetype) {
                    ThemePackLayoutArchetype.ATELIER_RAIL -> 6.dp.toPx()
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> 8.dp.toPx()
                    ThemePackLayoutArchetype.ZEN_SCROLL -> 9.dp.toPx()
                    ThemePackLayoutArchetype.FOLIO_STAGE -> 8.dp.toPx()
                    ThemePackLayoutArchetype.BENTO_STUDIO -> 7.dp.toPx()
                }
                val topSafeH = when (archetype) {
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> h * 0.22f
                    ThemePackLayoutArchetype.ATELIER_RAIL -> h * 0.16f
                    ThemePackLayoutArchetype.ZEN_SCROLL -> h * 0.20f
                    ThemePackLayoutArchetype.FOLIO_STAGE -> h * 0.26f
                    ThemePackLayoutArchetype.BENTO_STUDIO -> h * 0.18f
                }

                // 顶部壁纸安全窗柔光示意
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            palette.accent.copy(alpha = if (selected) 0.24f else 0.15f),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = topSafeH + 10.dp.toPx(),
                    ),
                    size = Size(w, topSafeH + 10.dp.toPx()),
                )

                // 1. 顶栏（右侧竖栏骨架隐藏顶栏右段，显得更短更轻）
                val topBarY = 5.dp.toPx()
                val topBarH = 6.5.dp.toPx()
                val topBarCorner = when (archetype) {
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> topBarH / 2f
                    ThemePackLayoutArchetype.ATELIER_RAIL -> 2.dp.toPx()
                    ThemePackLayoutArchetype.ZEN_SCROLL -> 3.5.dp.toPx()
                    ThemePackLayoutArchetype.FOLIO_STAGE -> 3.5.dp.toPx()
                    ThemePackLayoutArchetype.BENTO_STUDIO -> 2.5.dp.toPx()
                }
                val topBarInset = if (archetype == ThemePackLayoutArchetype.ORBIT_FLOAT) padX + 4.dp.toPx() else padX
                val topBarEndInset = if (archetype == ThemePackLayoutArchetype.ATELIER_RAIL) 18.dp.toPx() else topBarInset
                drawRoundRect(
                    color = palette.card.copy(alpha = 0.92f),
                    topLeft = Offset(topBarInset, topBarY),
                    size = Size((w - topBarInset - topBarEndInset).coerceAtLeast(16f), topBarH),
                    cornerRadius = CornerRadius(topBarCorner, topBarCorner),
                )
                drawRoundRect(
                    color = palette.border.copy(alpha = 0.55f),
                    topLeft = Offset(topBarInset, topBarY),
                    size = Size((w - topBarInset - topBarEndInset).coerceAtLeast(16f), topBarH),
                    cornerRadius = CornerRadius(topBarCorner, topBarCorner),
                    style = Stroke(width = 0.7.dp.toPx()),
                )

                // 画卷承托（FOLIO_STAGE）：在顶部露头之下画一整块圆角承托大卡片
                val stagePad = 5.dp.toPx()
                if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) {
                    val stageTop = topSafeH
                    val stageH = (h - stageTop - 2.dp.toPx()).coerceAtLeast(24f)
                    drawRoundRect(
                        color = palette.card.copy(alpha = 0.95f),
                        topLeft = Offset(stagePad, stageTop),
                        size = Size(w - stagePad * 2f, stageH),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    )
                    drawRoundRect(
                        color = if (selected) palette.accent.copy(alpha = 0.75f) else palette.border.copy(alpha = 0.75f),
                        topLeft = Offset(stagePad, stageTop),
                        size = Size(w - stagePad * 2f, stageH),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        style = Stroke(width = 0.9.dp.toPx()),
                    )
                    // 承托卡顶部小把手
                    drawLine(
                        color = palette.border,
                        start = Offset(w * 0.5f - 7.dp.toPx(), stageTop + 2.4.dp.toPx()),
                        end = Offset(w * 0.5f + 7.dp.toPx(), stageTop + 2.4.dp.toPx()),
                        strokeWidth = 1.2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 右侧竖栏（ATELIER_RAIL）：右缘悬浮拇指胶囊工具条
                val railReserve = if (archetype == ThemePackLayoutArchetype.ATELIER_RAIL) 13.dp.toPx() else 0f
                if (archetype == ThemePackLayoutArchetype.ATELIER_RAIL) {
                    val railW = 9.dp.toPx()
                    val railX = w - 4.dp.toPx() - railW
                    val railY = topSafeH + 1.dp.toPx()
                    val railH = (h - railY - 16.dp.toPx()).coerceAtLeast(22f)
                    drawRoundRect(
                        color = palette.card.copy(alpha = 0.96f),
                        topLeft = Offset(railX, railY),
                        size = Size(railW, railH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                    drawRoundRect(
                        color = palette.accent.copy(alpha = 0.78f),
                        topLeft = Offset(railX, railY),
                        size = Size(railW, railH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = 0.85.dp.toPx()),
                    )
                    for (k in 0 until 4) {
                        val dotY = railY + 4.dp.toPx() + k * ((railH - 8.dp.toPx()) / 3.2f)
                        drawRoundRect(
                            color = if (k == 0) palette.accent else palette.mutedText.copy(alpha = 0.65f),
                            topLeft = Offset(railX + 2.4.dp.toPx(), dotY),
                            size = Size(4.2.dp.toPx(), 4.2.dp.toPx()),
                            cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
                        )
                    }
                }

                // 2. 用户消息（ZEN_SCROLL 呈左竖线引文，其余为右侧气泡）
                val contentPadStart = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) stagePad + 5.dp.toPx() else padX
                val contentPadEnd = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) stagePad + 5.dp.toPx() else padX + railReserve
                val userY = topSafeH + if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) 6.dp.toPx() else 3.dp.toPx()
                val userH = 7.5.dp.toPx()
                if (archetype == ThemePackLayoutArchetype.ZEN_SCROLL) {
                    drawLine(
                        color = palette.accent,
                        start = Offset(contentPadStart + 1.dp.toPx(), userY),
                        end = Offset(contentPadStart + 1.dp.toPx(), userY + userH),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = palette.foreground.copy(alpha = 0.45f),
                        start = Offset(contentPadStart + 6.dp.toPx(), userY + userH * 0.5f),
                        end = Offset(contentPadStart + w * 0.48f, userY + userH * 0.5f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                } else {
                    val userW = (w - contentPadStart - contentPadEnd) * 0.48f
                    val userR = when (archetype) {
                        ThemePackLayoutArchetype.ORBIT_FLOAT -> userH / 2f
                        ThemePackLayoutArchetype.ATELIER_RAIL -> 2.dp.toPx()
                        else -> 3.5.dp.toPx()
                    }
                    val userX = w - contentPadEnd - userW
                    drawRoundRect(
                        color = palette.accent.copy(alpha = 0.48f),
                        topLeft = Offset(userX, userY),
                        size = Size(userW, userH),
                        cornerRadius = CornerRadius(userR, userR),
                    )
                    if (archetype == ThemePackLayoutArchetype.ATELIER_RAIL) {
                        drawRoundRect(
                            color = palette.accent,
                            topLeft = Offset(userX, userY),
                            size = Size(userW, userH),
                            cornerRadius = CornerRadius(userR, userR),
                            style = Stroke(width = 0.85.dp.toPx()),
                        )
                    }
                }

                // 3. AI 回复承载面
                val aiY = userY + userH + 4.dp.toPx()
                val availW = (w - contentPadStart - contentPadEnd).coerceAtLeast(24f)
                val aiW = if (archetype == ThemePackLayoutArchetype.ZEN_SCROLL) availW else availW * 0.86f
                val aiH = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) 18.dp.toPx() else 21.dp.toPx()
                val aiR = when (archetype) {
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> 7.dp.toPx()
                    ThemePackLayoutArchetype.ATELIER_RAIL -> 2.5.dp.toPx()
                    ThemePackLayoutArchetype.FOLIO_STAGE -> 4.dp.toPx()
                    ThemePackLayoutArchetype.BENTO_STUDIO -> 3.5.dp.toPx()
                    ThemePackLayoutArchetype.ZEN_SCROLL -> 0f
                }

                if (archetype == ThemePackLayoutArchetype.ZEN_SCROLL) {
                    drawLine(
                        color = palette.border.copy(alpha = 0.85f),
                        start = Offset(contentPadStart + 1.dp.toPx(), aiY + 1.dp.toPx()),
                        end = Offset(contentPadStart + 1.dp.toPx(), aiY + aiH),
                        strokeWidth = 1.2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    // 宽幅代码条示意
                    drawRoundRect(
                        color = palette.cardAlt,
                        topLeft = Offset(contentPadStart + 5.dp.toPx(), aiY + 11.dp.toPx()),
                        size = Size(aiW - 6.dp.toPx(), 8.5.dp.toPx()),
                        cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                    )
                } else {
                    drawRoundRect(
                        color = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) {
                            palette.cardAlt.copy(alpha = 0.92f)
                        } else {
                            palette.card.copy(alpha = if (archetype == ThemePackLayoutArchetype.ORBIT_FLOAT) 0.84f else 0.94f)
                        },
                        topLeft = Offset(contentPadStart, aiY),
                        size = Size(aiW, aiH),
                        cornerRadius = CornerRadius(aiR, aiR),
                    )
                    drawRoundRect(
                        color = if (archetype == ThemePackLayoutArchetype.ORBIT_FLOAT) {
                            palette.accent.copy(alpha = 0.48f)
                        } else {
                            palette.border.copy(alpha = 0.60f)
                        },
                        topLeft = Offset(contentPadStart, aiY),
                        size = Size(aiW, aiH),
                        cornerRadius = CornerRadius(aiR, aiR),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                    if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) {
                        drawLine(
                            color = palette.accent.copy(alpha = 0.85f),
                            start = Offset(contentPadStart + 4.dp.toPx(), aiY + 1.2.dp.toPx()),
                            end = Offset(contentPadStart + aiW * 0.44f, aiY + 1.2.dp.toPx()),
                            strokeWidth = 1.3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    } else if (archetype == ThemePackLayoutArchetype.ATELIER_RAIL || archetype == ThemePackLayoutArchetype.BENTO_STUDIO) {
                        drawRect(
                            color = palette.accent,
                            topLeft = Offset(contentPadStart, aiY + 1.dp.toPx()),
                            size = Size(2.2.dp.toPx(), aiH - 2.dp.toPx()),
                        )
                    } else if (archetype == ThemePackLayoutArchetype.ORBIT_FLOAT) {
                        // 右侧微型 3-拼图标提示（呼应三拼浮岛抽屉）
                        for (m in 0 until 3) {
                            val mx = w - contentPadEnd - 9.dp.toPx()
                            val my = aiY + m * 6.5.dp.toPx()
                            drawRoundRect(
                                color = if (m != 1) palette.accent.copy(alpha = 0.55f) else palette.card,
                                topLeft = Offset(mx, my),
                                size = Size(8.dp.toPx(), 4.5.dp.toPx()),
                                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                            )
                        }
                    }
                }

                // AI 文本微缩线
                val textStart = contentPadStart + if (archetype == ThemePackLayoutArchetype.ZEN_SCROLL) 5.5.dp.toPx() else 5.5.dp.toPx()
                val lineColor = palette.foreground.copy(alpha = 0.34f)
                val lineCount = 2
                for (i in 0 until lineCount) {
                    val ly = aiY + 5.dp.toPx() + i * 5.dp.toPx()
                    val lw = aiW * (if (i == 1) 0.56f else 0.74f)
                    drawLine(
                        color = lineColor,
                        start = Offset(textStart, ly),
                        end = Offset(textStart + lw, ly),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 4. 底栏输入框
                val compH = 8.5.dp.toPx()
                val compBottomPad = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) 5.dp.toPx() else 4.dp.toPx()
                val compInset = when (archetype) {
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> padX + 3.dp.toPx()
                    ThemePackLayoutArchetype.FOLIO_STAGE -> stagePad + 4.dp.toPx()
                    ThemePackLayoutArchetype.ATELIER_RAIL -> 4.dp.toPx()
                    else -> padX
                }
                val compY = h - compBottomPad - compH
                val compR = when (archetype) {
                    ThemePackLayoutArchetype.ORBIT_FLOAT -> compH / 2f
                    ThemePackLayoutArchetype.ATELIER_RAIL -> 2.5.dp.toPx()
                    ThemePackLayoutArchetype.ZEN_SCROLL -> 4.dp.toPx()
                    ThemePackLayoutArchetype.FOLIO_STAGE -> 4.dp.toPx()
                    ThemePackLayoutArchetype.BENTO_STUDIO -> 3.dp.toPx()
                }
                drawRoundRect(
                    color = if (archetype == ThemePackLayoutArchetype.FOLIO_STAGE) palette.cardAlt else palette.card.copy(alpha = 0.94f),
                    topLeft = Offset(compInset, compY),
                    size = Size(w - compInset * 2f, compH),
                    cornerRadius = CornerRadius(compR, compR),
                )
                drawRoundRect(
                    color = if (selected) palette.accent.copy(alpha = 0.65f) else palette.border.copy(alpha = 0.65f),
                    topLeft = Offset(compInset, compY),
                    size = Size(w - compInset * 2f, compH),
                    cornerRadius = CornerRadius(compR, compR),
                    style = Stroke(width = 0.75.dp.toPx()),
                )
            }
        }

        // 标题与特性说明
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = archetype.label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                ),
                color = if (selected) palette.accent else palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已选中",
                    tint = palette.accent,
                    modifier = Modifier.size(14.dp),
                )
            } else if (isPackDefault) {
                Text(
                    text = "包默认",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = palette.mutedText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.card.copy(alpha = 0.75f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            text = tokens.shortTrait,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = palette.mutedText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
