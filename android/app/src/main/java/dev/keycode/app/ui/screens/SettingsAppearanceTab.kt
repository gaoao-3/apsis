package dev.keycode.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: Apsis 子主题包工坊（内置 4 套原创包 + 本地导入/微调/图种导出）
        SectionCard("子主题包工坊 · Theme Packs") {
            dev.keycode.app.ui.components.ThemePackWorkshopSection(
                prefs = prefs,
                scope = scope,
                store = store,
            )
        }

        // Section 2: 深浅模式与基础配色
        SectionCard("深浅模式与基础配色") {
            dev.keycode.app.ui.components.ThemePresetSettings(
                preferences = prefs,
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
                onPresetChange = { preset ->
                    scope.launch {
                        if (prefs.activeThemePackId.isNotBlank() && prefs.themePackApplyPalette) {
                            store.prefs.setThemePackApplyPalette(false)
                        }
                        store.prefs.setThemePreset(preset)
                    }
                },
                onDynamicChange = { enabled -> scope.launch { store.prefs.setDynamicColors(enabled) } },
            )
        }

        // Section 3: 自定义调色盘与 OLED 纯黑
        SectionCard("自定义调色盘") {
            dev.keycode.app.ui.components.ThemeCustomizationPanel(
                prefs = prefs,
                scope = scope,
                store = store,
            )
        }

        // Section 4: 屏幕刷新率与高刷调度 (参考 Kettu 120Hz LTPO ARR)
        val context = LocalContext.current
        val peakHzBadge = remember(context) { DisplayFrameRateController.formatPeakHzBadge(context) }
        SectionCard("屏幕刷新率与动效调度 ($peakHzBadge)") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        FrameRateMode.Auto to "自动（智能高刷）",
                        FrameRateMode.System to "跟随系统",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.frameRateMode == mode.key,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setFrameRateMode(mode.key) }
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = "自动模式在触摸、滚动与页面转场时动态拉升至面板峰值刷新率（$peakHzBadge），静置 1.2 秒或开启省电模式时自动回落以节省电量。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }
        }
    }
}
