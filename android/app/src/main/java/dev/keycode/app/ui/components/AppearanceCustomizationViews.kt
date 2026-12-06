package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemePreset
import dev.keycode.app.ui.theme.CURATED_ACCENT_SWATCHES
import dev.keycode.app.ui.theme.CURATED_SURFACE_TINTS
import dev.keycode.app.ui.theme.FontSizeStep
import dev.keycode.app.ui.theme.FontWeightStep
import dev.keycode.app.ui.theme.KeyCodeFontManager
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.UiFontPreset
import dev.keycode.app.ui.theme.formatHexColor
import dev.keycode.app.ui.theme.parseHexColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 高级自定义调色盘（强调色、表面染色、对比度增强、OLED 纯黑）。 */
@Composable
fun ThemeCustomizationPanel(
    prefs: AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val activeAccentArgb = if (prefs.themePreset == ThemePreset.CUSTOM) {
        prefs.customAccentArgb
    } else {
        prefs.accentOverrideArgb ?: prefs.customAccentArgb
    }
    var hexInput by remember(activeAccentArgb) { mutableStateOf(formatHexColor(activeAccentArgb)) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (prefs.themePreset == ThemePreset.CUSTOM) "自定义主题种子色" else "强调色覆盖（可选）",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.foreground,
            )
            TextButton(
                onClick = {
                    scope.launch { store.prefs.resetThemeCustomization() }
                    Toast.makeText(context, "已恢复默认色彩参数", Toast.LENGTH_SHORT).show()
                },
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("重置", style = MaterialTheme.typography.labelMedium)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (prefs.themePreset != ThemePreset.CUSTOM) {
                FilterChip(
                    selected = prefs.accentOverrideArgb == null,
                    onClick = { scope.launch { store.prefs.setAccentOverrideArgb(null) } },
                    label = { Text("沿用预设") },
                )
            }
            CURATED_ACCENT_SWATCHES.forEach { (name, argb) ->
                val color = Color(argb)
                val selected = if (prefs.themePreset == ThemePreset.CUSTOM) {
                    prefs.customAccentArgb == argb
                } else {
                    prefs.accentOverrideArgb == argb
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) palette.foreground else palette.border,
                            shape = CircleShape,
                        )
                        .clickable {
                            scope.launch {
                                if (prefs.themePreset == ThemePreset.CUSTOM) {
                                    store.prefs.setCustomAccentArgb(argb)
                                } else {
                                    store.prefs.setAccentOverrideArgb(argb)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = name,
                            tint = if (color.luminance() > 0.55f) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = hexInput,
                onValueChange = { hexInput = it.take(9) },
                label = { Text("自定义 Hex 色值") },
                placeholder = { Text("#346BF1") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val parsed = parseHexColor(hexInput)
                    if (parsed == null) {
                        Toast.makeText(context, "请输入 6 位十六进制色值，如 #E86A2C", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            if (prefs.themePreset == ThemePreset.CUSTOM) {
                                store.prefs.setCustomAccentArgb(parsed)
                            } else {
                                store.prefs.setAccentOverrideArgb(parsed)
                            }
                        }
                    }
                },
            ) {
                Text("应用")
            }
        }

        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

        // 表面染色
        Text(
            text = "背景表面染色",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.foreground,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CURATED_SURFACE_TINTS.forEach { (label, argb) ->
                FilterChip(
                    selected = prefs.surfaceTintArgb == argb,
                    onClick = { scope.launch { store.prefs.setSurfaceTintArgb(argb) } },
                    label = { Text(label) },
                )
            }
        }
        if (prefs.surfaceTintArgb != null) {
            Column {
                Text(
                    text = "染色强度：${(prefs.surfaceTintStrength * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Slider(
                    value = prefs.surfaceTintStrength,
                    onValueChange = { scope.launch { store.prefs.setSurfaceTintStrength(it) } },
                    valueRange = 0f..1f,
                )
            }
        }

        // 对比度增强
        Column {
            Text(
                text = "文本与边框对比度增强：${(prefs.contrastBoost * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
            Slider(
                value = prefs.contrastBoost,
                onValueChange = { scope.launch { store.prefs.setContrastBoost(it) } },
                valueRange = 0f..1f,
            )
        }

        // OLED 纯黑模式
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("OLED 纯黑深色背景", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                Text("深色模式下将画布与底栏拉至纯黑 #000000", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
            }
            Switch(
                checked = prefs.oledPureBlack,
                onCheckedChange = { scope.launch { store.prefs.setOledPureBlack(it) } },
            )
        }
    }
}

/** 自定义字体选择与 TTF/OTF 导入面板。 */
@Composable
fun FontCustomizationPanel(
    prefs: AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current

    val uiFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) { KeyCodeFontManager.importFont(context, uri, "ui") }
            res.onSuccess { path ->
                store.prefs.setCustomUiFontPath(path)
                store.prefs.setUiFontPreset(UiFontPreset.CUSTOM.key)
                Toast.makeText(context, "已导入正文字体", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入字体失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val codeFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) { KeyCodeFontManager.importFont(context, uri, "code") }
            res.onSuccess { path ->
                store.prefs.setCustomCodeFontPath(path)
                Toast.makeText(context, "已导入代码字体", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入字体失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "界面与终端像素字体",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.foreground,
        )
        Text(
            text = "内置 Apsis Mono（掌机像素连字）与 Apsis Dot（Nothing 圆点连字），中文自动 2:1 回退 Fusion 12px。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UiFontPreset.entries.forEach { preset ->
                val enabled = preset != UiFontPreset.CUSTOM || prefs.customUiFontPath.isNotBlank()
                FilterChip(
                    selected = prefs.uiFontPreset == preset.key,
                    enabled = enabled,
                    onClick = { scope.launch { store.prefs.setUiFontPreset(preset.key) } },
                    label = {
                        Text(
                            text = preset.label,
                            fontFamily = when {
                                preset.isApsisMono -> KeyCodeFontManager.apsisMonoFontFamily(context, prefs.fontWeightOffset)
                                preset.isApsisDot -> KeyCodeFontManager.apsisDotMonoFontFamily(context, prefs.fontWeightOffset)
                                else -> null
                            },
                        )
                    },
                )
            }
        }

        // 全局字体粗细调节（联动正文、Apsis Mono 3 字重、Apsis Dot 4 级圆点直径）
        val activeWeightStep = FontWeightStep.fromOffset(prefs.fontWeightOffset)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "字体粗细",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.foreground,
                )
                Text(
                    text = "${activeWeightStep.label} (${400 + activeWeightStep.offset})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                    color = palette.accent,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FontWeightStep.entries.forEach { step ->
                    FilterChip(
                        selected = activeWeightStep == step,
                        onClick = { scope.launch { store.prefs.setFontWeightOffset(step.offset) } },
                        label = {
                            Text(
                                text = step.label,
                                fontWeight = FontWeight((400 + step.offset).coerceIn(200, 800)),
                            )
                        },
                    )
                }
            }
        }

        // 全局字号缩放调节（同步缩放界面正文、HUD 遥测、像素代码与终端输出）
        val activeSizeStep = FontSizeStep.fromScale(prefs.fontSizeScale)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "字体大小",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.foreground,
                )
                Text(
                    text = "${activeSizeStep.label} (${activeSizeStep.percentText})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                    color = palette.accent,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FontSizeStep.entries.forEach { step ->
                    FilterChip(
                        selected = activeSizeStep == step,
                        onClick = { scope.launch { store.prefs.setFontSizeScale(step.scale) } },
                        label = { Text(text = step.label) },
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
                Text("自定义正文字体 (.ttf / .otf)", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                Text(
                    text = KeyCodeFontManager.displayFontName(prefs.customUiFontPath),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
            if (prefs.customUiFontPath.isNotBlank()) {
                IconButton(
                    onClick = {
                        scope.launch {
                            store.prefs.setCustomUiFontPath("")
                            if (prefs.uiFontPreset == UiFontPreset.CUSTOM.key) {
                                store.prefs.setUiFontPreset(UiFontPreset.APSIS_MONO_HYBRID.key)
                            }
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "清除字体", tint = palette.mutedText)
                }
            }
            OutlinedButton(onClick = { uiFontPicker.launch(arrayOf("font/*", "application/octet-stream", "*/*")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("导入")
            }
        }

        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("自定义代码等宽字体 (.ttf / .otf)", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                Text(
                    text = if (prefs.customCodeFontPath.isBlank()) {
                        val activePreset = UiFontPreset.fromKey(prefs.uiFontPreset)
                        when {
                            activePreset.isApsisMono -> "跟随预设 · Apsis Mono + Fusion 12px"
                            activePreset.isApsisDot -> "跟随预设 · Apsis Dot Mono + Fusion 12px"
                            else -> "默认系统等宽"
                        }
                    } else {
                        KeyCodeFontManager.displayFontName(prefs.customCodeFontPath)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
            if (prefs.customCodeFontPath.isNotBlank()) {
                IconButton(onClick = { scope.launch { store.prefs.setCustomCodeFontPath("") } }) {
                    Icon(Icons.Rounded.Close, contentDescription = "恢复默认代码字体", tint = palette.mutedText)
                }
            }
            OutlinedButton(onClick = { codeFontPicker.launch(arrayOf("font/*", "application/octet-stream", "*/*")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("导入")
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.chrome)
                .padding(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "今天想构建什么？这是一段界面正文粗细预览。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.foreground,
                )
                Text(
                    text = "GEMINI 4 NEON · 5H:87% WK:94% · 100ms",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = codeFont,
                        fontFeatureSettings = "calt, liga",
                    ),
                    color = palette.accent,
                )
                Text(
                    text = "fn(a) => a !== b && c <= d |> ok // 中文2:1对齐",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = codeFont,
                        fontFeatureSettings = "calt, liga",
                    ),
                    color = palette.foreground,
                )
            }
        }
    }
}
