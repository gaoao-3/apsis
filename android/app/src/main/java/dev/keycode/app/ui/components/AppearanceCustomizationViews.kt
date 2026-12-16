package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.FontSizeStep
import dev.keycode.app.ui.theme.FontWeightStep
import dev.keycode.app.ui.theme.KeyCodeFontConfig
import dev.keycode.app.ui.theme.KeyCodeFontManager
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalFontWeightOffset
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.UiFontPreset
import dev.keycode.app.ui.theme.shiftFontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FontCustomizationPanel(
    prefs: AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current
    val activeWeightOffset = LocalFontWeightOffset.current
    val activeThemePack = LocalActiveThemePack.current
    val packTypoTakingOver = activeThemePack != null &&
        activeThemePack.overrides.applyTypography &&
        activeThemePack.pack.hasTypographyOverrides

    val customUiPreviewFamily = remember(prefs.customUiFontPath) {
        KeyCodeFontManager.loadFontFamily(prefs.customUiFontPath)
    }

    val uiFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) { KeyCodeFontManager.importFont(context, uri, "ui") }
            res.onSuccess { path ->
                store.prefs.setCustomUiFontPath(path)
                store.prefs.setUiFontPreset(UiFontPreset.CUSTOM.key)
                if (packTypoTakingOver) {
                    store.prefs.setThemePackApplyTypography(false)
                    Toast.makeText(context, "已导入正文字体，并关闭主题包字体接管", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "已导入正文字体", Toast.LENGTH_SHORT).show()
                }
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
                if (packTypoTakingOver && (activeThemePack?.pack?.codeFontFile != null ||
                        activeThemePack?.pack?.manifest?.typography?.codeFontPreset?.isNotBlank() == true)
                ) {
                    store.prefs.setThemePackApplyTypography(false)
                    Toast.makeText(context, "已导入代码字体，并关闭主题包字体接管", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "已导入代码字体", Toast.LENGTH_SHORT).show()
                }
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
        if (packTypoTakingOver && activeThemePack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft.copy(alpha = 0.55f))
                    .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "当前由子主题「${activeThemePack.pack.manifest.name}」附带字体接管",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = shiftFontWeight(FontWeight.SemiBold, activeWeightOffset),
                        ),
                        color = palette.foreground,
                    )
                    Text(
                        text = activeThemePack.pack.typographySummary(),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
                TextButton(
                    onClick = { scope.launch { store.prefs.setThemePackApplyTypography(false) } },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("切回全局", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Text(
            text = "界面与终端像素字体",
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = shiftFontWeight(FontWeight.SemiBold, activeWeightOffset),
            ),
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
                    onClick = {
                        scope.launch {
                            store.prefs.setUiFontPreset(preset.key)
                            if (packTypoTakingOver) {
                                store.prefs.setThemePackApplyTypography(false)
                                Toast.makeText(context, "已切回全局字体设置", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    label = {
                        Text(
                            text = preset.label,
                            fontFamily = when (preset) {
                                UiFontPreset.APSIS_MONO_HYBRID,
                                UiFontPreset.APSIS_MONO_FULL,
                                -> KeyCodeFontManager.apsisMonoFontFamily(context)
                                UiFontPreset.APSIS_DOT_HYBRID,
                                UiFontPreset.APSIS_DOT_FULL,
                                -> KeyCodeFontManager.apsisDotMonoFontFamily(context)
                                UiFontPreset.SANS -> FontFamily.SansSerif
                                UiFontPreset.SERIF -> KeyCodeFontManager.resolveUiFontFamily(
                                    KeyCodeFontConfig(uiPreset = UiFontPreset.SERIF),
                                    context,
                                )
                                UiFontPreset.MONO -> FontFamily.Monospace
                                UiFontPreset.CUSTOM -> customUiPreviewFamily
                                UiFontPreset.SYSTEM -> FontFamily.Default
                            },
                        )
                    },
                )
            }
        }

        // 全局字体粗细调节（联动正文、Markdown 标题/加粗、Apsis Mono 3 字重、Apsis Dot 4 级圆点直径）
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
                        onClick = {
                            scope.launch {
                                store.prefs.setFontWeightOffset(step.offset)
                                if (packTypoTakingOver && activeThemePack?.pack?.manifest?.typography?.fontWeightOffset != null) {
                                    store.prefs.setThemePackApplyTypography(false)
                                }
                            }
                        },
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
                        onClick = {
                            scope.launch {
                                store.prefs.setFontSizeScale(step.scale)
                                if (packTypoTakingOver && activeThemePack?.pack?.manifest?.typography?.fontSizeScale != null) {
                                    store.prefs.setThemePackApplyTypography(false)
                                }
                            }
                        },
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
                        val oldPath = prefs.customUiFontPath
                        scope.launch {
                            withContext(Dispatchers.IO) { KeyCodeFontManager.deleteManagedFontFile(context, oldPath) }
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
                IconButton(
                    onClick = {
                        val oldPath = prefs.customCodeFontPath
                        scope.launch {
                            withContext(Dispatchers.IO) { KeyCodeFontManager.deleteManagedFontFile(context, oldPath) }
                            store.prefs.setCustomCodeFontPath("")
                        }
                    },
                ) {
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
                    text = "加粗标题 · Bold Heading 粗细层级对照",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = shiftFontWeight(FontWeight.SemiBold, activeWeightOffset),
                    ),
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
