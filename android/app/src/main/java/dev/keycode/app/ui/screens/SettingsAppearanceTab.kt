package dev.keycode.app.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.ui.components.ThemeModeSelector
import dev.keycode.app.ui.components.ThemePackWorkshopSection
import dev.keycode.app.ui.theme.CURATED_ACCENT_SWATCHES
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun AppearanceTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
    onOpenThemeWorkshop: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val peakHzBadge = remember(context) { DisplayFrameRateController.formatPeakHzBadge(context) }
    val packOwnsPalette = prefs.activeThemePackId.isNotBlank() && prefs.themePackApplyPalette

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 0: Apsis 主题工坊快捷入口（宿主机主题库 / 链接直装 / 图种卡分享一键导入）
        if (onOpenThemeWorkshop != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.accentSoft.copy(alpha = 0.72f))
                    .border(0.9.dp, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenThemeWorkshop()
                    }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Apsis 主题工坊 · 一键导入",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.foreground,
                    )
                    Text(
                        text = "浏览宿主机主题库、在线订阅源，或粘贴直链与分享一键安装",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Section 1: 基础外观模式（跟随系统 / 浅色 / 深色）
        SectionCard("外观模式") {
            ThemeModeSelector(
                themeMode = prefs.themeMode,
                hasActivePack = prefs.activeThemePackId.isNotBlank(),
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
            )
        }

        // Section 2: 子主题包画廊 + 3 分区定制卡片（快捷联动 / 布局氛围 / 壁纸图标）
        ThemePackWorkshopSection(
            prefs = prefs,
            scope = scope,
            store = store,
        )

        // Section 3: 配色与护眼增强（无主题包色板时开放动态取色与强调色；深色 OLED 纯黑与高对比度全局生效）
        SectionCard(
            title = "配色与护眼增强",
            trailingLabel = if (packOwnsPalette) "全局护眼" else "基础配色",
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!packOwnsPalette) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("系统动态取色 (Material You)", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                                Text("跟随手机桌面壁纸自动生成基础色板", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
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

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("强调色覆盖", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                            if (prefs.accentOverrideArgb != null) {
                                Text(
                                    text = "恢复默认",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch { store.prefs.setAccentOverrideArgb(null) }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CURATED_ACCENT_SWATCHES.forEach { (_, argb) ->
                                val picked = prefs.accentOverrideArgb == argb
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (picked) 2.5.dp else 1.dp,
                                            color = if (picked) palette.foreground else palette.border,
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                store.prefs.setAccentOverrideArgb(if (picked) null else argb)
                                            }
                                        },
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = palette.separator.copy(alpha = 0.55f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深色 OLED 纯黑底色", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                        Text("夜间模式使用真黑画布，提升 AMOLED 省电与对比观感", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                    }
                    Switch(
                        checked = prefs.oledPureBlack,
                        onCheckedChange = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setOledPureBlack(enabled) }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("高对比度文字与边框", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                        Text("强化正文、次级说明与卡片描边锐度，强光下更易读", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                    }
                    Switch(
                        checked = prefs.contrastBoost > 0.1f,
                        onCheckedChange = { enabled ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setContrastBoost(if (enabled) 0.55f else 0f) }
                        },
                    )
                }
            }
        }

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
}
