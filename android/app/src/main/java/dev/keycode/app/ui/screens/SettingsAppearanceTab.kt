package dev.keycode.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.ui.components.ThemeModeSelector
import dev.keycode.app.ui.components.ThemePackWorkshopSection
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun AppearanceTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val peakHzBadge = remember(context) { DisplayFrameRateController.formatPeakHzBadge(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: 基础外观模式（仅保留 跟随系统 / 浅色 / 深色）
        SectionCard("外观模式") {
            ThemeModeSelector(
                themeMode = prefs.themeMode,
                hasActivePack = prefs.activeThemePackId.isNotBlank(),
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
            )
        }

        // Section 2~4: 子主题包画廊 + 素材与图标定制 + 布局与观感微调（内部按模块分卡展示）
        ThemePackWorkshopSection(
            prefs = prefs,
            scope = scope,
            store = store,
        )

        // Section 5: 显示与刷新率调度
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
