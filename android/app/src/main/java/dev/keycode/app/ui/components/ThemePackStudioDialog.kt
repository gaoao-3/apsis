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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.keycode.app.ui.theme.CURATED_ACCENT_SWATCHES
import dev.keycode.app.ui.theme.FontSizeStep
import dev.keycode.app.ui.theme.FontWeightStep
import dev.keycode.app.ui.theme.KeyCodeFontConfig
import dev.keycode.app.ui.theme.KeyCodeFontManager
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ResolvedThemePack
import dev.keycode.app.ui.theme.ThemePackLayoutArchetype
import dev.keycode.app.ui.theme.ThemePackRepository
import dev.keycode.app.ui.theme.UiFontPreset
import dev.keycode.app.ui.theme.pickReadableInk
import dev.keycode.app.ui.theme.shiftFontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val PACK_FONT_PRESETS: List<Pair<String, String>> = listOf(
    "" to "跟随全局",
    "apsis_mono_hybrid" to "等宽混排",
    "apsis_dot_hybrid" to "点阵混排",
    "apsis_mono_full" to "全像素",
    "apsis_dot_full" to "全圆点",
    "sans" to "现代无衬线",
    "serif" to "雅致衬线",
    "system" to "系统默认",
)

private val PACK_CODE_FONT_PRESETS: List<Pair<String, String>> = listOf(
    "" to "跟随全局",
    "apsis_mono" to "Apsis Mono",
    "apsis_dot" to "Apsis Dot",
    "system_mono" to "系统等宽",
)

private val PACK_LINE_HEIGHT_OPTIONS: List<Pair<Float?, String>> = listOf(
    null to "默认",
    0.94f to "紧凑",
    1.00f to "标准",
    1.08f to "舒展",
    1.16f to "宽松",
)

private val PACK_LETTER_SPACING_OPTIONS: List<Pair<Float?, String>> = listOf(
    null to "默认",
    -0.01f to "紧致",
    0.00f to "标准",
    0.02f to "微疏",
    0.04f to "宽舒",
)

/**
 * 一键「主题包打包器」弹窗：
 * 可视化编辑主题包名称、主页问候语/副标题、侧栏标题、底栏占位语、布局骨架、强调色、
 * 气泡圆角、完整字体排版属性（正文/代码字体预设、自定义 .ttf/.otf/.ttc 字体文件、
 * 字重、字号、行高、字间距），保存后可一键导出 `.apsis-theme.png` 图种或 `.zip`。
 */
@Composable
fun ThemePackStudioDialog(
    pack: ResolvedThemePack,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onSaved: (ResolvedThemePack) -> Unit,
    onExportPng: (ResolvedThemePack) -> Unit,
    onExportZip: (ResolvedThemePack) -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current

    var name by remember(pack.id) { mutableStateOf(pack.manifest.name) }
    var homeGreeting by remember(pack.id) { mutableStateOf(pack.manifest.copy.homeGreeting) }
    var homeSubtitle by remember(pack.id) { mutableStateOf(pack.manifest.copy.homeSubtitle) }
    var drawerBrand by remember(pack.id) { mutableStateOf(pack.manifest.copy.drawerBrand) }
    var composerHint by remember(pack.id) { mutableStateOf(pack.manifest.composer.hintText) }
    var layout by remember(pack.id) { mutableStateOf(pack.manifest.resolvedLayout) }
    var fontPreset by remember(pack.id) {
        mutableStateOf(if (pack.uiFontFile != null) "custom" else pack.manifest.typography.uiFontPreset)
    }
    var codeFontPreset by remember(pack.id) {
        mutableStateOf(if (pack.codeFontFile != null) "custom" else pack.manifest.typography.codeFontPreset)
    }
    var weightOffset by remember(pack.id) { mutableStateOf(pack.manifest.typography.fontWeightOffset) }
    var fontSizeScale by remember(pack.id) { mutableStateOf(pack.manifest.typography.fontSizeScale) }
    var lineHeightMultiplier by remember(pack.id) { mutableStateOf(pack.manifest.typography.lineHeightMultiplier) }
    var letterSpacingEm by remember(pack.id) { mutableStateOf(pack.manifest.typography.letterSpacingEm) }
    var accentArgb by remember(pack.id) { mutableStateOf(pack.manifest.palette.accentArgb) }
    var darkAccentArgb by remember(pack.id) { mutableStateOf(pack.manifest.darkPalette.accentArgb) }
    var bubbleCorner by remember(pack.id) { mutableFloatStateOf(pack.manifest.bubble.cornerDp.toFloat()) }
    var currentPack by remember(pack.id) { mutableStateOf(pack) }
    var busy by remember { mutableStateOf(false) }
    val isDarkPreview = palette.canvas.luminance() < 0.25f

    val uiFontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val res = ThemePackRepository.importPackUiFont(context, currentPack, uri)
            busy = false
            res.onSuccess { updated ->
                currentPack = updated
                fontPreset = "custom"
                onSaved(updated)
                Toast.makeText(context, "已封入包内正文字体", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入正文字体失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val codeFontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val res = ThemePackRepository.importPackCodeFont(context, currentPack, uri)
            busy = false
            res.onSuccess { updated ->
                currentPack = updated
                codeFontPreset = "custom"
                onSaved(updated)
                Toast.makeText(context, "已封入包内代码字体", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "导入代码字体失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun persist(after: ((ResolvedThemePack) -> Unit)? = null) {
        busy = true
        scope.launch {
            val res = ThemePackRepository.updatePackMetadata(
                context = context,
                pack = currentPack,
                name = name,
                homeGreeting = homeGreeting,
                homeSubtitle = homeSubtitle,
                drawerBrand = drawerBrand,
                composerHint = composerHint,
                layoutArchetype = layout,
                uiFontPreset = fontPreset,
                accentArgb = accentArgb,
                bubbleCornerDp = bubbleCorner.roundToInt(),
                clearBundledFont = fontPreset != "custom" && currentPack.uiFontFile != null,
                codeFontPreset = codeFontPreset,
                fontWeightOffset = weightOffset,
                fontSizeScale = fontSizeScale,
                lineHeightMultiplier = lineHeightMultiplier,
                letterSpacingEm = letterSpacingEm,
                clearBundledCodeFont = codeFontPreset != "custom" && currentPack.codeFontFile != null,
                darkAccentArgb = darkAccentArgb,
            )
            busy = false
            res.onSuccess { updated ->
                currentPack = updated
                onSaved(updated)
                if (after != null) {
                    after(updated)
                } else {
                    Toast.makeText(context, "已保存主题包配置", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("主题包打包器 · Studio", fontWeight = FontWeight.Bold)
                Text(
                    text = if (currentPack.isBuiltIn) "编辑内置包将自动另存为可分享的本地副本" else "修改后可直接导出完整图种卡或 ZIP",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 实时迷你预览卡：即时预览强调色、气泡圆角、问候语与字重/字体预设
                val previewAccent = Color(
                    (if (isDarkPreview) (darkAccentArgb ?: accentArgb) else (accentArgb ?: darkAccentArgb))
                        ?: 0xFF346BF1L,
                )
                val previewOnAccent = remember(previewAccent) { pickReadableInk(previewAccent) }
                val previewFontFamily = remember(fontPreset, currentPack.uiFontFile, context) {
                    val presetEnum = when {
                        fontPreset == "custom" && currentPack.uiFontFile != null -> UiFontPreset.CUSTOM
                        fontPreset.isNotBlank() -> UiFontPreset.fromKey(fontPreset)
                        else -> UiFontPreset.SYSTEM
                    }
                    KeyCodeFontManager.resolveUiFontFamily(
                        KeyCodeFontConfig(
                            uiPreset = presetEnum,
                            customUiFontPath = currentPack.uiFontFile?.absolutePath.orEmpty(),
                        ),
                        context,
                    )
                }
                val previewCorner = bubbleCorner.roundToInt().coerceIn(6, 28)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.chrome)
                        .border(0.85.dp, previewAccent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = name.ifBlank { "未命名主题" },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = previewFontFamily,
                                fontWeight = shiftFontWeight(FontWeight.SemiBold, weightOffset ?: 0),
                            ),
                            color = previewAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = layout.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Text(
                        text = homeGreeting.ifBlank { "展卷落墨，今日构建何物？" },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = previewFontFamily,
                            fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset ?: 0),
                            letterSpacing = (letterSpacingEm ?: 0f).em,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(
                                    RoundedCornerShape(
                                        topStart = previewCorner.dp,
                                        topEnd = previewCorner.dp,
                                        bottomStart = previewCorner.dp,
                                        bottomEnd = (previewCorner / 3).coerceIn(4, 8).dp,
                                    ),
                                )
                                .background(previewAccent)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = composerHint.ifBlank { "气泡与强调色实时预览" },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = previewFontFamily,
                                    fontWeight = shiftFontWeight(FontWeight.Normal, weightOffset ?: 0),
                                ),
                                color = previewOnAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("主题包名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = homeGreeting,
                    onValueChange = { homeGreeting = it },
                    label = { Text("主界面问候语") },
                    placeholder = { Text("例如：展卷落墨，今日构建何物？") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = homeSubtitle,
                    onValueChange = { homeSubtitle = it },
                    label = { Text("主界面副标题（留空沿用工作区提示）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = drawerBrand,
                    onValueChange = { drawerBrand = it },
                    label = { Text("侧滑栏标题") },
                    placeholder = { Text("例如：穗织工作区 / 清雅书斋") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = composerHint,
                    onValueChange = { composerHint = it },
                    label = { Text("底栏输入框占位语") },
                    placeholder = { Text("例如：主人，今天要一起写点什么呢…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(color = palette.separator)

                // 布局骨架
                Text("默认布局骨架", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ThemePackLayoutArchetype.entries.forEach { arch ->
                        FilterChip(
                            selected = layout == arch,
                            onClick = { layout = arch },
                            label = { Text(arch.label) },
                        )
                    }
                }

                // 强调色色板（日间 + 夜间双模独立配色）
                Text("日间主强调色", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CURATED_ACCENT_SWATCHES.forEach { (_, argb) ->
                        val picked = accentArgb == argb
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
                                .clickable { accentArgb = argb },
                        )
                    }
                }

                Text("夜间主强调色", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CURATED_ACCENT_SWATCHES.forEach { (_, argb) ->
                        val picked = darkAccentArgb == argb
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
                                .clickable { darkAccentArgb = argb },
                        )
                    }
                }

                // 气泡圆角
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("默认气泡圆角", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                    Text("${bubbleCorner.roundToInt()} dp", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                }
                Slider(
                    value = bubbleCorner,
                    onValueChange = { bubbleCorner = it },
                    valueRange = 6f..28f,
                )

                HorizontalDivider(color = palette.separator)

                // 包内正文字体预设 + 自定义正文字体文件
                Text("包内正文字体", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PACK_FONT_PRESETS.forEach { (key, label) ->
                        FilterChip(
                            selected = fontPreset == key,
                            onClick = { fontPreset = key },
                            label = { Text(label) },
                        )
                    }
                    if (currentPack.uiFontFile != null) {
                        FilterChip(
                            selected = fontPreset == "custom",
                            onClick = { fontPreset = "custom" },
                            label = { Text("包内自定义") },
                        )
                    }
                }
                OutlinedButton(
                    onClick = { uiFontPicker.launch(arrayOf("font/*", "application/octet-stream", "*/*")) },
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.FontDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (currentPack.uiFontFile != null) "已封入正文字体（点此更换 .ttf/.otf）"
                        else "封入正文字体文件 (.ttf / .otf / .ttc)",
                    )
                }

                // 包内代码字体预设 + 自定义代码字体文件
                Text("包内代码与终端字体", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PACK_CODE_FONT_PRESETS.forEach { (key, label) ->
                        FilterChip(
                            selected = codeFontPreset == key,
                            onClick = { codeFontPreset = key },
                            label = { Text(label) },
                        )
                    }
                    if (currentPack.codeFontFile != null) {
                        FilterChip(
                            selected = codeFontPreset == "custom",
                            onClick = { codeFontPreset = "custom" },
                            label = { Text("包内自定义") },
                        )
                    }
                }
                OutlinedButton(
                    onClick = { codeFontPicker.launch(arrayOf("font/*", "application/octet-stream", "*/*")) },
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (currentPack.codeFontFile != null) "已封入代码字体（点此更换 .ttf/.otf）"
                        else "封入代码字体文件 (.ttf / .otf / .ttc)",
                    )
                }

                // 包内推荐字重
                Text("包内推荐字重", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = weightOffset == null,
                        onClick = { weightOffset = null },
                        label = { Text("跟随全局") },
                    )
                    FontWeightStep.entries.forEach { step ->
                        FilterChip(
                            selected = weightOffset == step.offset,
                            onClick = { weightOffset = step.offset },
                            label = { Text(step.label) },
                        )
                    }
                }

                // 包内推荐字号缩放
                Text("包内推荐字号", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = fontSizeScale == null,
                        onClick = { fontSizeScale = null },
                        label = { Text("跟随全局") },
                    )
                    FontSizeStep.entries.forEach { step ->
                        FilterChip(
                            selected = fontSizeScale != null && abs(fontSizeScale!! - step.scale) < 0.015f,
                            onClick = { fontSizeScale = step.scale },
                            label = { Text("${step.label} ${step.percentText}") },
                        )
                    }
                }

                // 包内行高疏密
                Text("包内行高倍率", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PACK_LINE_HEIGHT_OPTIONS.forEach { (value, label) ->
                        val picked = if (value == null) {
                            lineHeightMultiplier == null
                        } else {
                            lineHeightMultiplier != null && abs(lineHeightMultiplier!! - value) < 0.015f
                        }
                        FilterChip(
                            selected = picked,
                            onClick = { lineHeightMultiplier = value },
                            label = { Text(label) },
                        )
                    }
                }

                // 包内字间距
                Text("包内字间距", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PACK_LETTER_SPACING_OPTIONS.forEach { (value, label) ->
                        val picked = if (value == null) {
                            letterSpacingEm == null
                        } else {
                            letterSpacingEm != null && abs(letterSpacingEm!! - value) < 0.005f
                        }
                        FilterChip(
                            selected = picked,
                            onClick = { letterSpacingEm = value },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider(color = palette.separator)

                // 导出按钮行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { persist { updated -> onExportPng(updated) } },
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("保存并导出图种")
                    }
                    OutlinedButton(
                        onClick = { persist { updated -> onExportZip(updated) } },
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(0.85f),
                    ) {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导出 ZIP")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { persist() },
                enabled = !busy,
            ) {
                Text(if (busy) "保存中…" else "保存配置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("关闭")
            }
        },
    )
}
