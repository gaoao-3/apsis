package dev.keycode.app.ui.components

import android.os.Build
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.data.ThemePreset
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.themePreviewColors

private data class ThemeOption(
    val preset: ThemePreset,
    val title: String,
    val subtitle: String,
)

private val options = listOf(
    ThemeOption(ThemePreset.T3_CODE, "T3 Code", "石墨中性 · 蓝色焦点"),
    ThemeOption(ThemePreset.T3_CHAT, "T3 Chat", "柔和粉紫 · 对话氛围"),
    ThemeOption(ThemePreset.GROVE, "Grove 森野", "自然绿意 · 清晰护眼"),
    ThemeOption(ThemePreset.OCEAN, "Ocean 海盐", "深海蓝调 · 工程控制台"),
    ThemeOption(ThemePreset.EMBER, "Ember 暖橙", "暖色画布 · 琥珀焦点"),
    ThemeOption(ThemePreset.IRIS, "Iris 鸢尾", "紫色光谱 · 夜间编码"),
    ThemeOption(ThemePreset.MATERIAL_YOU, "Material You", "跟随系统壁纸取色"),
)

@Composable
fun ThemePresetSettings(
    preferences: AppPreferences,
    onModeChange: (ThemeMode) -> Unit,
    onPresetChange: (ThemePreset) -> Unit,
    onDynamicChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("外观模式", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ThemeMode.SYSTEM to "跟随系统",
                ThemeMode.DARK to "深色",
                ThemeMode.LIGHT to "浅色",
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = preferences.themeMode == mode,
                    onClick = { onModeChange(mode) },
                    label = { Text(label) },
                )
            }
        }
        if (preferences.themeMode == ThemeMode.SYSTEM) {
            val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            Text(
                text = "系统当前为${if (systemDark) "深色" else "浅色"}，切换系统外观时自动跟随",
                style = MaterialTheme.typography.labelSmall,
                color = LocalKeyCodePalette.current.mutedText,
            )
        }

        Text("主题预设", style = MaterialTheme.typography.labelLarge)
        options.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { option ->
                    ThemePresetCard(
                        option = option,
                        selected = preferences.themePreset == option.preset,
                        onClick = { onPresetChange(option.preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (preferences.themePreset == ThemePreset.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("动态壁纸取色", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "关闭后使用 T3 Code 中性色板",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.dynamicColors,
                    onCheckedChange = onDynamicChange,
                )
            }
        }
    }
}

@Composable
private fun ThemePresetCard(
    option: ThemeOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(12.dp)
    val borderColor = if (selected) palette.accent else palette.separator
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.groupedCard)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                option.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) palette.accent else palette.foreground,
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(palette.accent),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            themePreviewColors(option.preset).forEach { color ->
                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color)
                        .border(0.5.dp, Color.Black.copy(alpha = 0.12f), RoundedCornerShape(4.dp)),
                )
            }
        }
        Text(
            option.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            maxLines = 1,
        )
    }
}
