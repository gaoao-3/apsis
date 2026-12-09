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
import dev.keycode.app.data.BUILT_IN_THEME_BUNDLES
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeBundle
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.HakimiGeminiAvatar
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.SkeuoIndicatorLed
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiCatEarComposer
import dev.keycode.app.ui.components.hakimiInputWell
import dev.keycode.app.ui.components.hakimiPawButton
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroInputWell
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.skeuoRaisedPlate
import dev.keycode.app.ui.components.skeuoRecessedWell
import dev.keycode.app.ui.components.skeuoTactileButton
import dev.keycode.app.ui.components.skeuoTokens
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.staticPalette
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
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
        // Section 0: 实时主题预览舞台
        SectionCard("实时主题预览") {
            ThemeLivePreviewStage(
                materialStyle = prefs.uiMaterialStyle,
                palette = palette,
            )
        }

        // Section 0.5: 精选主题套装（一键切换「材质 + 色板」）
        SectionCard("主题系统 · 精选套装") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "一键应用成套「界面材质 + 配色方案」，应用后仍可在下方自由混搭材质与调色盘。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
                val dark = palette.canvas.luminance() < 0.18f
                BUILT_IN_THEME_BUNDLES.chunked(2).forEach { rowBundles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowBundles.forEach { bundle ->
                            val isActive = prefs.uiMaterialStyle == bundle.materialStyle &&
                                prefs.themePreset == bundle.themePreset &&
                                prefs.accentOverrideArgb == null &&
                                prefs.surfaceTintArgb == null
                            ThemeBundleCard(
                                bundle = bundle,
                                dark = dark,
                                selected = isActive,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.applyThemeBundle(bundle) }
                                },
                            )
                        }
                        if (rowBundles.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Section 0.8: 界面材质（哈基米二次元 / 精工拟物 / 掌机像素 LCD / 液态玻璃自由切换）
        SectionCard("界面材质") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    UiMaterialStyle.ANIME_HAKIMI to "哈基米二次元",
                    UiMaterialStyle.SKEUOMORPHIC to "精工拟物",
                    UiMaterialStyle.RETRO_LCD to "像素 LCD",
                    UiMaterialStyle.LIQUID_GLASS to "液态玻璃",
                ).chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { (style, label) ->
                            FilterChip(
                                selected = prefs.uiMaterialStyle == style,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setUiMaterialStyle(style) }
                                },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Text(
                    text = when (prefs.uiMaterialStyle) {
                        UiMaterialStyle.ANIME_HAKIMI ->
                            "哈基米 Gemini（ZipZipPipe 风格）：长春花蓝紫渐变猫耳、左玫红右琥珀金异色瞳点缀、深星夜靛蓝礼服香槟金镶边与全息棱镜四芒星（零实时模糊，120Hz 满帧）。"
                        UiMaterialStyle.SKEUOMORPHIC ->
                            "Braun × Teenage Engineering 精工硬件拟物：阳极氧化喷砂机身、倒角金属镜面高光、物理内凹输入槽与机械键帽发送键（零实时模糊，120Hz 满帧）。"
                        UiMaterialStyle.RETRO_LCD ->
                            "Playdate × Casio 复古掌机质感：反射式点阵 LCD 屏、2dp 硬像素描边与硬投影、明黄实体发送键（零实时模糊，120Hz 满帧）。"
                        UiMaterialStyle.LIQUID_GLASS ->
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

/**
 * 外观页顶部实时主题预览舞台：
 * 即时呈现当前「材质引擎 + 深浅模式 + 配色方案」在真实聊天界面中的画布纹理、对话气泡、内凹输入井与实体发送键。
 */
@Composable
private fun ThemeLivePreviewStage(
    materialStyle: UiMaterialStyle,
    palette: KeyCodePalette,
) {
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = materialStyle == UiMaterialStyle.RETRO_LCD
    val isSkeuo = materialStyle == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = materialStyle == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val skeuo = skeuoTokens(dark)
    val hakimi = hakimiTokens(dark)
    val stageShape = RoundedCornerShape(if (isRetro) 6.dp else 14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .clip(stageShape)
            .ambientCanvas(palette)
            .border(
                width = if (isRetro || isHakimi) 1.5.dp else 0.8.dp,
                color = if (isRetro) retro.border else if (isHakimi) hakimi.border else palette.border,
                shape = stageShape,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部迷你状态条（哈基米二次元下展示矢量猫耳星芒吉祥物）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    isHakimi -> HakimiGeminiAvatar(size = 24.dp, dark = dark)
                    isSkeuo -> SkeuoIndicatorLed(color = palette.success, size = 8.dp)
                    else -> StatusDot(palette.success)
                }
                Text(
                    text = if (isHakimi) "哈基米 Gemini ✦ 二次元" else "Apsis · ${materialStyle.label}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (isRetro) FontFamily.Monospace else FontFamily.Default,
                    ),
                    color = palette.foreground,
                )
            }
            Text(
                text = if (dark) "DARK · 120Hz" else "LIGHT · 120Hz",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                color = palette.mutedText,
            )
        }

        // 迷你用户气泡
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .then(
                        when {
                            isRetro -> Modifier.retroHardBox(
                                cornerRadius = 5.dp,
                                backgroundColor = palette.userBubble,
                                borderColor = retro.border,
                                shadowColor = retro.hardShadow,
                                borderWidth = 1.5.dp,
                                shadowOffsetX = 2.dp,
                                shadowOffsetY = 2.dp,
                                topBevelColor = retro.topBevel,
                            )
                            isSkeuo -> Modifier.skeuoRaisedPlate(
                                cornerRadius = 12.dp,
                                dark = dark,
                                surfaceTop = androidx.compose.ui.graphics.lerp(
                                    palette.userBubble,
                                    Color.White,
                                    if (dark) 0.06f else 0.42f,
                                ),
                                surfaceBottom = palette.userBubble,
                                shadowDepth = 2.dp,
                            )
                            isHakimi -> Modifier.hakimiAnimeCard(
                                cornerRadius = 14.dp,
                                dark = dark,
                                backgroundColor = hakimi.bubbleStart,
                                accentBorder = hakimi.border,
                                shadowOffsetY = 2.dp,
                            )
                            else -> Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.userBubble)
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (isHakimi) "哈基米帮我看看今天的代码构建喵～" else "帮我检查构建状态并运行单测",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.userBubbleText,
                )
            }
        }

        // 迷你助手回复行
        Text(
            text = if (isHakimi) "✦ 喵呜～147 项单测全部绿灯通过，星芒构建已就绪！" else "✓ 已完成检查：147 / 147 项测试通过，无编译警告。",
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryText,
        )

        if (isHakimi) {
            Spacer(Modifier.height(4.dp))
        }

        // 迷你输入控制台（内凹输入井 + 实体发送键帽 / 猫耳控制台）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        isRetro -> Modifier.retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = retro.consoleShell,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.5.dp,
                            shadowOffsetX = 0.dp,
                            shadowOffsetY = 2.5.dp,
                            topBevelColor = retro.topBevel,
                        )
                        isSkeuo -> Modifier.skeuoRaisedPlate(
                            cornerRadius = 14.dp,
                            dark = dark,
                            surfaceTop = skeuo.consoleTop,
                            surfaceBottom = skeuo.consoleBottom,
                            shadowDepth = 2.5.dp,
                        )
                        isHakimi -> Modifier.hakimiCatEarComposer(
                            cornerRadius = 16.dp,
                            dark = dark,
                            focused = true,
                        )
                        else -> Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.composer)
                            .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                    },
                )
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        when {
                            isRetro -> Modifier.retroInputWell(dark = dark, cornerRadius = 4.dp)
                            isSkeuo -> Modifier.skeuoRecessedWell(cornerRadius = 8.dp, dark = dark)
                            isHakimi -> Modifier.hakimiInputWell(cornerRadius = 11.dp, dark = dark)
                            else -> Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.canvas.copy(alpha = 0.65f))
                        },
                    )
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (isHakimi) "输入咒语或 / 召唤技能喵…" else "输入指令或 / 调起技能…",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(width = 34.dp, height = 28.dp)
                    .then(
                        when {
                            isRetro -> Modifier.retroHardBox(
                                cornerRadius = 4.dp,
                                backgroundColor = retro.sendYellow,
                                borderColor = retro.border,
                                shadowColor = retro.hardShadow,
                                borderWidth = 1.5.dp,
                                shadowOffsetX = 1.5.dp,
                                shadowOffsetY = 1.5.dp,
                                topBevelColor = retro.sendYellowHighlight,
                            )
                            isSkeuo -> Modifier.skeuoTactileButton(
                                cornerRadius = 8.dp,
                                topColor = skeuo.keyCapTop,
                                bottomColor = skeuo.keyCapBottom,
                                bevelColor = skeuo.keyCapBevel,
                                shadowColor = skeuo.contactShadow,
                                borderColor = skeuo.border,
                            )
                            isHakimi -> Modifier.hakimiPawButton(
                                cornerRadius = 11.dp,
                                startColor = hakimi.pawBtnStart,
                                endColor = hakimi.pawBtnEnd,
                                shadowColor = hakimi.popShadow,
                                glossColor = hakimi.glossHighlight,
                            )
                            else -> Modifier
                                .clip(CircleShape)
                                .background(palette.accent)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isHakimi) "✦" else "↑",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = when {
                        isRetro -> retro.sendYellowInk
                        isSkeuo -> skeuo.keyCapInk
                        isHakimi -> hakimi.pawBtnInk
                        else -> palette.onAccent
                    },
                )
            }
        }
    }
}

@Composable
private fun ThemeBundleCard(
    bundle: ThemeBundle,
    dark: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val preview = remember(bundle.themePreset, dark) {
        staticPalette(bundle.themePreset, dark)
    }
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (selected) palette.accent else palette.border.copy(alpha = 0.65f)

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft.copy(alpha = 0.72f) else palette.groupedCard)
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(preview.canvas, preview.card, preview.accent).forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(0.75.dp, palette.foreground.copy(alpha = 0.18f), CircleShape),
                    )
                }
            }
            Text(
                text = bundle.badge,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                ),
                color = if (selected) palette.accent else palette.mutedText,
                maxLines = 1,
            )
        }

        Text(
            text = bundle.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = if (selected) palette.accent else palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Text(
            text = bundle.subtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
            color = palette.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
