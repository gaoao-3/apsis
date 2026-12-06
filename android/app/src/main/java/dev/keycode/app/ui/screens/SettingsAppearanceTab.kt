package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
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
        // Section 0: 界面材质（掌机像素 LCD / 液态玻璃自由切换）
        SectionCard("界面材质") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        UiMaterialStyle.RETRO_LCD to "掌机像素 LCD",
                        UiMaterialStyle.LIQUID_GLASS to "液态玻璃",
                    ).forEach { (style, label) ->
                        FilterChip(
                            selected = prefs.uiMaterialStyle == style,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setUiMaterialStyle(style) }
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = if (prefs.uiMaterialStyle == UiMaterialStyle.RETRO_LCD) {
                        "Playdate × Casio 复古掌机质感：反射式点阵 LCD 屏、2dp 硬像素描边与硬投影、明黄实体发送键（零实时模糊，120Hz 满帧）。"
                    } else {
                        "实时折射液态玻璃材质，悬浮胶囊与通透羽化边界。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        }

        // Section 1: 主题与配色 (Color scheme & Themes matching 120168.jpg)
        SectionCard("主题与配色") {
            dev.keycode.app.ui.components.ThemePresetSettings(
                preferences = prefs,
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
                onPresetChange = { preset -> scope.launch { store.prefs.setThemePreset(preset) } },
                onDynamicChange = { enabled -> scope.launch { store.prefs.setDynamicColors(enabled) } },
            )
        }

        // Section 1.2: 自定义调色盘与 OLED 纯黑
        SectionCard("自定义调色盘") {
            dev.keycode.app.ui.components.ThemeCustomizationPanel(
                prefs = prefs,
                scope = scope,
                store = store,
            )
        }

        // Section 1.3: 自定义字体
        SectionCard("自定义字体") {
            dev.keycode.app.ui.components.FontCustomizationPanel(
                prefs = prefs,
                scope = scope,
                store = store,
            )
        }

        // Section 1.5: 屏幕刷新率与高刷调度 (参考 Kettu 120Hz LTPO ARR)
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

        // Section 2: Text (matching 120168.jpg)
        SectionCard("文本排版 (Text)") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Preview Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .padding(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "The quick brown fox jumps over the lazy dog.",
                            style = when (prefs.chatFontSize) {
                                "small" -> MaterialTheme.typography.bodySmall
                                "large" -> MaterialTheme.typography.bodyLarge
                                else -> MaterialTheme.typography.bodyMedium
                            }.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "Messages, labels, and headings scale with this size.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }

                // Text size dots
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("文本字号大小", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("small" to "小", "medium" to "标准", "large" to "大").forEach { (key, label) ->
                            FilterChip(
                                selected = prefs.chatFontSize == key,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setChatFontSize(key) }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Render math switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("渲染数学公式 (Render math)", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text("使用 KaTeX 离线排版数学公式与矩阵", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    Switch(
                        checked = prefs.renderMath,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setRenderMath(it) }
                        },
                    )
                }
            }
        }

        // Section 3: Code & Diffs (matching 120168.jpg)
        SectionCard("代码与差异 (Code & Diffs)") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Code preview
                // Code preview with active wrapCode reflection
                val codeScrollState = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .then(if (prefs.codeBlockWrap) Modifier else Modifier.horizontalScroll(codeScrollState))
                        .padding(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "1  const clientProfile = await api.users.fetchFullUserProfileWithPreferences(userId, tenantId);",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                lineHeight = 18.sp,
                            ),
                            color = palette.accent,
                            softWrap = prefs.codeBlockWrap,
                        )
                        Text(
                            text = if (prefs.codeBlockWrap) "↳ [当前状态：已自动折行显示]" else "↳ [当前状态：不换行，横向滑动查看 ➔]",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("代码自动换行 (Word break)", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text("代码与差异过长时自动换行，关闭则横向平滑滚动", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    Switch(
                        checked = prefs.codeBlockWrap,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setCodeBlockWrap(it) }
                        },
                    )
                }
            }
        }

        // Section 4: Tool calls in chat (matching 120168.jpg)
        SectionCard("工具调用显示 (Tool calls)") {
            val toolModes = listOf(
                Pair(ToolDisplayMode.ALL, "全部展示"),
                Pair(ToolDisplayMode.HIDE_SUCCESS, "隐藏成功调用"),
                Pair(ToolDisplayMode.MINIMAL, "极简折叠"),
                Pair(ToolDisplayMode.ZEN, "禅模式 (Zen)"),
            )
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                toolModes.forEachIndexed { index, (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (prefs.toolDisplayMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = palette.foreground,
                        )
                        RadioButton(
                            selected = prefs.toolDisplayMode == mode,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                        )
                    }
                    if (index < toolModes.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }
            }
        }
        Text(
            text = "隐藏智能体执行的命令、编辑和搜索过程。「隐藏成功」仅保留报错，「禅模式」仅展示最终回答。审批请求与错误信息始终正常显示。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}
