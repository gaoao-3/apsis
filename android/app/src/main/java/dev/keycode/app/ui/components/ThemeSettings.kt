package dev.keycode.app.ui.components

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 对齐 agy web 外观页的极简一行主题模式选择器：`主题模式  [ 🖥 | ☀️ | 🌙 ]`。
 * 保留既有函数签名，零破坏所有外部调用点。
 */
@Composable
fun ThemeModeSelector(
    themeMode: ThemeMode,
    hasActivePack: Boolean = false,
    onModeChange: (ThemeMode) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    val subtitle = when {
        themeMode == ThemeMode.SYSTEM && hasActivePack ->
            "跟随系统（${if (systemDark) "深色" else "浅色"}）· 双模主题包联动"
        themeMode == ThemeMode.SYSTEM ->
            "跟随系统（当前${if (systemDark) "深色" else "浅色"}）"
        themeMode == ThemeMode.LIGHT ->
            "固定浅色外观"
        else ->
            "固定深色外观"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "主题模式",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.foreground,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        }

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.well)
                .border(0.75.dp, palette.hairline, CircleShape)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThemeModeIconSegment(
                icon = Icons.Rounded.Devices,
                label = "跟随系统",
                selected = themeMode == ThemeMode.SYSTEM,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.SYSTEM)
                },
            )
            ThemeModeIconSegment(
                icon = Icons.Rounded.LightMode,
                label = "浅色",
                selected = themeMode == ThemeMode.LIGHT,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.LIGHT)
                },
            )
            ThemeModeIconSegment(
                icon = Icons.Rounded.DarkMode,
                label = "深色",
                selected = themeMode == ThemeMode.DARK,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.DARK)
                },
            )
        }
    }
}

@Composable
private fun ThemeModeIconSegment(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val bg by animateColorAsState(
        targetValue = if (selected) palette.keySurface else Color.Transparent,
        animationSpec = MotionTokens.ColorFadeTween,
        label = "theme-mode-seg-bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) palette.foreground else palette.mutedText,
        animationSpec = MotionTokens.ColorFadeTween,
        label = "theme-mode-seg-fg",
    )
    Box(
        modifier = Modifier
            .semantics { contentDescription = label }
            .width(34.dp)
            .height(28.dp)
            .clip(CircleShape)
            .background(bg)
            .then(
                if (selected) {
                    Modifier.border(0.75.dp, palette.hairline, CircleShape)
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
    }
}
