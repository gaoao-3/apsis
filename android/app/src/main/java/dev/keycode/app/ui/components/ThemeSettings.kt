package dev.keycode.app.ui.components

import android.content.res.Configuration
import android.os.Build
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.data.ThemePreset
import dev.keycode.app.ui.theme.LocalKeyCodePalette

private data class ThemeCardMeta(
    val preset: ThemePreset,
    val title: String,
    val lightColor: Color,
    val darkColor: Color,
)

private val THEME_CARDS = listOf(
    ThemeCardMeta(ThemePreset.T3_CODE, "Apsis 默认", Color(0xFFF8FAFF), Color(0xFF131314)),
    ThemeCardMeta(ThemePreset.GRAPHITE_PRO, "钛灰精工", Color(0xFFE3E7EC), Color(0xFF1D5FD6)),
    ThemeCardMeta(ThemePreset.MATERIAL_YOU, "Material You", Color(0xFFE5B59D), Color(0xFF6B422B)),
    ThemeCardMeta(ThemePreset.T3_CHAT, "Sakura 樱粉", Color(0xFFFF7DA7), Color(0xFF64103B)),
    ThemeCardMeta(ThemePreset.GROVE, "Grove", Color(0xFF4BA885), Color(0xFF143B2A)),
    ThemeCardMeta(ThemePreset.OCEAN, "Ocean", Color(0xFF63A7E2), Color(0xFF193C5F)),
    ThemeCardMeta(ThemePreset.EMBER, "Ember", Color(0xFFDF916D), Color(0xFF562A17)),
    ThemeCardMeta(ThemePreset.IRIS, "Iris", Color(0xFFAF93F6), Color(0xFF3F2770)),
    ThemeCardMeta(ThemePreset.CUSTOM, "自定义调色", Color(0xFF346BF1), Color(0xFF0A0A0D)),
)

@Composable
fun ThemePresetSettings(
    preferences: AppPreferences,
    onModeChange: (ThemeMode) -> Unit,
    onPresetChange: (ThemePreset) -> Unit,
    onDynamicChange: (Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section: Color scheme
        Text(
            text = "深浅模式",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.mutedText,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ColorSchemeCard(
                title = "跟随系统",
                mode = ThemeMode.SYSTEM,
                selected = preferences.themeMode == ThemeMode.SYSTEM,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.SYSTEM)
                },
            )
            ColorSchemeCard(
                title = "浅色模式",
                mode = ThemeMode.LIGHT,
                selected = preferences.themeMode == ThemeMode.LIGHT,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.LIGHT)
                },
            )
            ColorSchemeCard(
                title = "深色模式",
                mode = ThemeMode.DARK,
                selected = preferences.themeMode == ThemeMode.DARK,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.DARK)
                },
            )
        }

        if (preferences.themeMode == ThemeMode.SYSTEM) {
            val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            Text(
                text = "系统当前为${if (systemDark) "深色" else "浅色"}，切换系统外观时自动跟随",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }

        // Section: Base Color Presets
        val packOwnsPalette = preferences.activeThemePackId.isNotBlank() && preferences.themePackApplyPalette
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "基础配色预设",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.mutedText,
            )
            if (packOwnsPalette) {
                Text(
                    text = "当前由主题包接管色板；点击下方任意配色可立即混搭，同时保留当前壁纸与挂件。",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        }

        THEME_CARDS.chunked(2).forEach { rowCards ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowCards.forEach { card ->
                    ThemeVisualCard(
                        meta = card,
                        selected = !packOwnsPalette && preferences.themePreset == card.preset,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPresetChange(card.preset)
                        },
                    )
                }
                if (rowCards.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        if (preferences.themePreset == ThemePreset.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("动态壁纸取色", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                    Text(
                        "关闭后使用 Apsis 默认 Gemini 色板",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
                Switch(
                    checked = preferences.dynamicColors,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDynamicChange(it)
                    },
                )
            }
        }
    }
}

/** 选中确认：轻轻缩一下再弹回，给「这次真的生效了」一个物理反馈。 */
@Composable
private fun rememberSelectionBump(selected: Boolean): Float {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            scale.snapTo(0.94f)
            scale.animateTo(1f, animationSpec = spring(dampingRatio = 0.4f, stiffness = 520f))
        }
    }
    return scale.value
}

@Composable
private fun ColorSchemeCard(
    title: String,
    mode: ThemeMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    val bump = rememberSelectionBump(selected)
    val borderColor = if (selected) palette.accent else palette.separator.copy(alpha = 0.5f)

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = bump
                scaleY = bump
            }
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.groupedCard)
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Mock phone illustration
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, palette.separator, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when (mode) {
                ThemeMode.SYSTEM -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(Color(0xFFF7F7F8)),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(Color(0xFF131518)),
                        )
                    }
                }
                ThemeMode.LIGHT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFFF7F7F8))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(16.dp).height(3.dp).background(Color(0xFFDF8C38), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(26.dp).height(3.dp).background(Color(0xFFCBD2DA), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(20.dp).height(3.dp).background(Color(0xFFCBD2DA), RoundedCornerShape(2.dp)))
                    }
                }
                ThemeMode.DARK -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF14171A))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(16.dp).height(3.dp).background(Color(0xFFE29F4C), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(26.dp).height(3.dp).background(Color(0xFF323A44), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(20.dp).height(3.dp).background(Color(0xFF323A44), RoundedCornerShape(2.dp)))
                    }
                }
            }
        }

        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) palette.accent else palette.foreground,
        )
    }
}

@Composable
private fun ThemeVisualCard(
    meta: ThemeCardMeta,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    val bump = rememberSelectionBump(selected)
    val borderColor = if (selected) palette.accent else palette.separator.copy(alpha = 0.5f)

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = bump
                scaleY = bump
            }
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.groupedCard)
            .border(if (selected) 2.dp else 1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Dual color swatches
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(meta.lightColor)
                    .border(1.dp, Color.Black.copy(alpha = 0.12f), CircleShape),
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(meta.darkColor)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
            )
        }

        Text(
            text = meta.title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) palette.accent else palette.foreground,
        )
    }
}
