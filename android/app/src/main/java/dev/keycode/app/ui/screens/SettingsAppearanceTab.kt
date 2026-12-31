package dev.keycode.app.ui.screens

import android.content.res.Configuration
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.ThemeModeSelector
import dev.keycode.app.ui.components.ThemePackWorkshopSection
import dev.keycode.app.ui.theme.CURATED_ACCENT_SWATCHES
import dev.keycode.app.ui.theme.CURATED_DARK_BG_SWATCHES
import dev.keycode.app.ui.theme.CURATED_FG_SWATCHES_DARK
import dev.keycode.app.ui.theme.CURATED_FG_SWATCHES_LIGHT
import dev.keycode.app.ui.theme.CURATED_LIGHT_BG_SWATCHES
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MinimalThemePreset
import dev.keycode.app.ui.theme.findMinimalThemePreset
import dev.keycode.app.ui.theme.formatHexColor
import dev.keycode.app.ui.theme.minimalPresetsFor
import dev.keycode.app.ui.theme.parseHexColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
    onOpenThemeWorkshop: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val activePack = dev.keycode.app.ui.theme.LocalActiveThemePack.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val peakHzBadge = remember(context) { DisplayFrameRateController.formatPeakHzBadge(context) }
    val packOwnsPalette = prefs.activeThemePackId.isNotBlank() && prefs.themePackApplyPalette
    val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val currentIsDark = when (prefs.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    var editingDark by remember(currentIsDark) { mutableStateOf(currentIsDark) }
    var showPresetSheet by remember { mutableStateOf(false) }
    var editingSeedSlot by remember { mutableStateOf<String?>(null) } // "bg" | "fg" | "primary"

    val activePreset = remember(editingDark, prefs.darkThemePresetId, prefs.lightThemePresetId) {
        findMinimalThemePreset(
            presetId = if (editingDark) prefs.darkThemePresetId else prefs.lightThemePresetId,
            isDark = editingDark,
        )
    }
    val effectiveBgArgb = (if (editingDark) prefs.darkSeedBgArgb else prefs.lightSeedBgArgb)
        ?: activePreset.backgroundArgb
    val effectiveFgArgb = (if (editingDark) prefs.darkSeedFgArgb else prefs.lightSeedFgArgb)
        ?: activePreset.foregroundArgb
    val effectivePrimaryArgb = (if (editingDark) prefs.darkSeedPrimaryArgb else prefs.lightSeedPrimaryArgb)
        ?: prefs.accentOverrideArgb
        ?: activePreset.primaryArgb
    val hasCustomSeeds = if (editingDark) {
        prefs.darkSeedBgArgb != null || prefs.darkSeedFgArgb != null || prefs.darkSeedPrimaryArgb != null
    } else {
        prefs.lightSeedBgArgb != null || prefs.lightSeedFgArgb != null || prefs.lightSeedPrimaryArgb != null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: 外观核心控制（对齐 agy web：单行图标主题模式 + 对比度分段 + 护眼开关）
        SectionCard("外观") {
            ThemeModeSelector(
                themeMode = prefs.themeMode,
                hasActivePack = prefs.activeThemePackId.isNotBlank(),
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
            )

            HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "对比度",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "强化发丝线描边与次级文字明度",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
                CompactBinaryPill(
                    leftLabel = "默认",
                    rightLabel = "增强",
                    rightSelected = prefs.contrastBoost >= 0.45f,
                    onSelectRight = { enhanced ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setContrastBoost(if (enhanced) 0.55f else 0f) }
                    },
                )
            }

            HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "深色 OLED 纯黑",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    val packPreservesDarkSurface = packOwnsPalette &&
                        activePack?.pack?.manifest?.darkPalette?.hasAnyColor == true
                    Text(
                        text = if (packPreservesDarkSurface) {
                            "当前主题包自带深色底色与壁纸层级，自动保留主题配色（关闭主题色板后生效）"
                        } else {
                            "夜间画布切换为真黑并顺滑压暗 7 阶表面"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
                Switch(
                    checked = prefs.oledPureBlack,
                    onCheckedChange = { enabled ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setOledPureBlack(enabled) }
                    },
                )
            }

            if (!packOwnsPalette && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "系统动态取色",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "关闭后使用下方预设与三色种子",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                    Switch(
                        checked = prefs.dynamicColors,
                        onCheckedChange = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDynamicColors(enabled) }
                        },
                    )
                }
            }
        }

        // Section 2: 昼夜独立预设 + 三色种子派生（背景 / 前景 / 强调色）
        if (!packOwnsPalette) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (editingDark) "深色主题" else "浅色主题",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.mutedText,
                    )
                    CompactBinaryPill(
                        leftLabel = "深色",
                        rightLabel = "浅色",
                        rightSelected = !editingDark,
                        onSelectRight = { light ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingDark = !light
                        },
                    )
                }

                val cardShape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, cardShape),
                ) {
                    // 预设行
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showPresetSheet = true
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "预设",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, CircleShape)
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (hasCustomSeeds) "${activePreset.name} · 自定义" else activePreset.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondaryText,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = palette.mutedText,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)

                    SeedColorRow(
                        label = "背景",
                        argb = effectiveBgArgb,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingSeedSlot = "bg"
                        },
                    )
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    SeedColorRow(
                        label = "前景",
                        argb = effectiveFgArgb,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingSeedSlot = "fg"
                        },
                    )
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    SeedColorRow(
                        label = "强调色",
                        argb = effectivePrimaryArgb,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingSeedSlot = "primary"
                        },
                    )

                    // 7 阶表面实时预览色条
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "7 阶表面预览",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                            if (hasCustomSeeds || prefs.accentOverrideArgb != null) {
                                Text(
                                    text = "恢复预设",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                store.prefs.resetMinimalThemeSeeds(editingDark)
                                                store.prefs.setAccentOverrideArgb(null)
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                        val previewPalette = remember(
                            effectiveBgArgb,
                            effectiveFgArgb,
                            effectivePrimaryArgb,
                            editingDark,
                            prefs.contrastBoost,
                        ) {
                            dev.keycode.app.ui.theme.deriveMinimalPalette(
                                background = Color(effectiveBgArgb),
                                foreground = Color(effectiveFgArgb),
                                primary = Color(effectivePrimaryArgb),
                                isDark = editingDark,
                                enhancedContrast = prefs.contrastBoost >= 0.45f,
                            )
                        }
                        val tiers = listOf(
                            previewPalette.canvas,
                            previewPalette.frame,
                            previewPalette.shell,
                            previewPalette.card,
                            previewPalette.raised,
                            previewPalette.selected,
                            previewPalette.keySurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            tiers.forEach { tierColor ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(tierColor)
                                        .border(0.5.dp, previewPalette.hairline, RoundedCornerShape(4.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 3: ThemePack 主题工坊快捷入口 + 已安装子主题包画廊（100% 保留兼容）
        if (onOpenThemeWorkshop != null) {
            SectionCard("ThemePack 主题工坊") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenThemeWorkshop()
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(19.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "浏览宿主机主题库 · 一键导入",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "Schema v4 骨架 · 壁纸、图标与昼夜配色，自动继承 7 阶表面",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        ThemePackWorkshopSection(
            prefs = prefs,
            scope = scope,
            store = store,
        )

        // Section 4: 显示与刷新率调度
        SectionCard(title = "显示与刷新率", trailingLabel = peakHzBadge) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val modes = listOf(FrameRateMode.Auto, FrameRateMode.System)
                val selectedIdx = if (prefs.frameRateMode == FrameRateMode.System.key) 1 else 0
                SettingsSegmentedBar(
                    items = listOf("智能高刷", "跟随系统"),
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { store.prefs.setFrameRateMode(modes[idx].key) }
                    },
                )
                Text(
                    text = "智能高刷在触摸、滚动与转场时拉升至面板峰值刷新率（$peakHzBadge），静置 1.2 秒或省电模式下自动回落省电。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        }
    }

    // ── 预设选择抽屉 ──
    if (showPresetSheet) {
        MinimalPresetPickerSheet(
            isDark = editingDark,
            selectedPresetId = activePreset.id,
            onPick = { preset ->
                showPresetSheet = false
                scope.launch {
                    store.prefs.setMinimalThemePreset(editingDark, preset.id)
                    store.prefs.setAccentOverrideArgb(null)
                }
            },
            onDismiss = { showPresetSheet = false },
        )
    }

    // ── 三色种子色盘 + Hex 编辑抽屉 ──
    editingSeedSlot?.let { slot ->
        val slotTitle = when (slot) {
            "bg" -> if (editingDark) "深色背景" else "浅色背景"
            "fg" -> if (editingDark) "深色前景" else "浅色前景"
            else -> if (editingDark) "深色强调色" else "浅色强调色"
        }
        val currentArgb = when (slot) {
            "bg" -> effectiveBgArgb
            "fg" -> effectiveFgArgb
            else -> effectivePrimaryArgb
        }
        val presetDefaultArgb = when (slot) {
            "bg" -> activePreset.backgroundArgb
            "fg" -> activePreset.foregroundArgb
            else -> activePreset.primaryArgb
        }
        val swatches = when (slot) {
            "bg" -> if (editingDark) CURATED_DARK_BG_SWATCHES else CURATED_LIGHT_BG_SWATCHES
            "fg" -> if (editingDark) CURATED_FG_SWATCHES_DARK else CURATED_FG_SWATCHES_LIGHT
            else -> CURATED_ACCENT_SWATCHES
        }
        SeedColorEditorSheet(
            title = slotTitle,
            currentArgb = currentArgb,
            defaultArgb = presetDefaultArgb,
            swatches = swatches,
            onApply = { argb ->
                editingSeedSlot = null
                scope.launch {
                    store.prefs.setMinimalThemeSeed(editingDark, slot, argb)
                    if (slot == "primary") store.prefs.setAccentOverrideArgb(null)
                }
            },
            onReset = {
                editingSeedSlot = null
                scope.launch {
                    store.prefs.setMinimalThemeSeed(editingDark, slot, null)
                    if (slot == "primary") store.prefs.setAccentOverrideArgb(null)
                }
            },
            onDismiss = { editingSeedSlot = null },
        )
    }
}

@Composable
private fun CompactBinaryPill(
    leftLabel: String,
    rightLabel: String,
    rightSelected: Boolean,
    onSelectRight: (Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.well)
            .border(0.75.dp, palette.hairline, CircleShape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(leftLabel to false, rightLabel to true).forEach { (label, isRight) ->
            val selected = rightSelected == isRight
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) palette.keySurface else Color.Transparent)
                    .then(
                        if (selected) {
                            Modifier.border(0.75.dp, palette.hairline, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelectRight(isRight) }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) palette.foreground else palette.mutedText,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SeedColorRow(
    label: String,
    argb: Long,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = palette.foreground,
        )
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.well)
                .border(0.75.dp, palette.hairline, CircleShape)
                .padding(start = 7.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(argb))
                    .border(0.75.dp, palette.foreground.copy(alpha = 0.22f), RoundedCornerShape(4.dp)),
            )
            Text(
                text = formatHexColor(argb),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 12.sp,
                ),
                color = palette.foreground,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinimalPresetPickerSheet(
    isDark: Boolean,
    selectedPresetId: String,
    onPick: (MinimalThemePreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val presets = remember(isDark) { minimalPresetsFor(isDark) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isDark) "深色主题预设" else "浅色主题预设",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(presets, key = { it.id }) { preset ->
                    val selected = preset.id == selectedPresetId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) palette.selected else Color.Transparent)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPick(preset)
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            // 双半圆预设色标（背景 + 强调色）
                            Row(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .border(0.75.dp, palette.foreground.copy(alpha = 0.24f), CircleShape),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .background(Color(preset.backgroundArgb)),
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .background(Color(preset.primaryArgb)),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${formatHexColor(preset.backgroundArgb)} · ${formatHexColor(preset.primaryArgb)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = palette.mutedText,
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已选",
                                tint = palette.foreground,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SeedColorEditorSheet(
    title: String,
    currentArgb: Long,
    defaultArgb: Long,
    swatches: List<Pair<String, Long>>,
    onApply: (Long) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var hexInput by remember(currentArgb) { mutableStateOf(formatHexColor(currentArgb)) }
    val parsedColor = remember(hexInput) { parseHexColor(hexInput) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                if (currentArgb != defaultArgb) {
                    TextButton(onClick = onReset) {
                        Text("恢复预设", color = palette.mutedText)
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                swatches.forEach { (name, argb) ->
                    val picked = (parsedColor ?: currentArgb) == argb
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (picked) palette.selected else palette.well)
                            .border(
                                width = if (picked) 1.dp else 0.75.dp,
                                color = if (picked) palette.foreground.copy(alpha = 0.55f) else palette.hairline,
                                shape = CircleShape,
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                hexInput = formatHexColor(argb)
                                onApply(argb)
                            }
                            .padding(start = 7.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(0.75.dp, palette.foreground.copy(alpha = 0.25f), CircleShape),
                        )
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.foreground,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(parsedColor ?: currentArgb))
                        .border(0.75.dp, palette.foreground.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                )
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { hexInput = it.take(9) },
                    singleLine = true,
                    placeholder = { Text("#070708") },
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (parsedColor != null) palette.prominentAction else palette.well)
                        .clickable {
                            val ok = parseHexColor(hexInput)
                            if (ok != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onApply(ok)
                            } else {
                                Toast.makeText(context, "请输入 6 位十六进制色值，如 #070708", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "应用",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = if (parsedColor != null) palette.onProminentAction else palette.mutedText,
                    )
                }
            }
        }
    }
}
