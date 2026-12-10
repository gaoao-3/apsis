package dev.keycode.app.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 极简基础外观模式选择器：仅保留「跟随系统 / 浅色 / 深色」三项，
 * 搭配昼夜双模子主题包自动联动切换。
 */
@Composable
fun ThemeModeSelector(
    themeMode: ThemeMode,
    hasActivePack: Boolean = false,
    onModeChange: (ThemeMode) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ColorSchemeCard(
                title = "跟随系统",
                mode = ThemeMode.SYSTEM,
                selected = themeMode == ThemeMode.SYSTEM,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.SYSTEM)
                },
            )
            ColorSchemeCard(
                title = "浅色",
                mode = ThemeMode.LIGHT,
                selected = themeMode == ThemeMode.LIGHT,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.LIGHT)
                },
            )
            ColorSchemeCard(
                title = "深色",
                mode = ThemeMode.DARK,
                selected = themeMode == ThemeMode.DARK,
                modifier = Modifier.weight(1f),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onModeChange(ThemeMode.DARK)
                },
            )
        }

        val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val hint = when {
            themeMode == ThemeMode.SYSTEM && hasActivePack ->
                "当前跟随系统（${if (systemDark) "深色" else "浅色"}），昼夜双模子主题包自动联动切换"
            themeMode == ThemeMode.SYSTEM ->
                "当前跟随系统（${if (systemDark) "基础深色" else "基础浅色"}），随系统昼夜自动切换"
            themeMode == ThemeMode.LIGHT ->
                "固定为浅色外观，昼夜双模主题包将展示浅色昼景"
            else ->
                "固定为深色外观，昼夜双模主题包将展示深色夜景"
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
        )
    }
}

/** 选中确认：轻轻缩一下再弹回，提供清晰的物理反馈。 */
@Composable
private fun rememberSelectionBump(selected: Boolean): Float {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            scale.snapTo(0.94f)
            scale.animateTo(1f, animationSpec = spring(dampingRatio = 0.42f, stiffness = 520f))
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
    val shape = RoundedCornerShape(14.dp)
    val bump = rememberSelectionBump(selected)
    val borderColor = if (selected) palette.accent else palette.border.copy(alpha = 0.65f)

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = bump
                scaleY = bump
            }
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.cardAlt.copy(alpha = 0.65f))
            .border(if (selected) 1.5.dp else 0.75.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // 极简昼夜微缩屏预览
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(9.dp))
                .border(0.75.dp, palette.separator, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when (mode) {
                ThemeMode.SYSTEM -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(Color(0xFFF6F7F9)),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(Color(0xFF14171B)),
                        )
                    }
                }
                ThemeMode.LIGHT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFFF6F7F9))
                            .padding(5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(14.dp).height(3.dp).background(palette.accent, RoundedCornerShape(2.dp)))
                        Box(Modifier.width(24.dp).height(3.dp).background(Color(0xFFCFD6DF), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(18.dp).height(3.dp).background(Color(0xFFCFD6DF), RoundedCornerShape(2.dp)))
                    }
                }
                ThemeMode.DARK -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF14171B))
                            .padding(5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.width(14.dp).height(3.dp).background(palette.accent, RoundedCornerShape(2.dp)))
                        Box(Modifier.width(24.dp).height(3.dp).background(Color(0xFF333B46), RoundedCornerShape(2.dp)))
                        Box(Modifier.width(18.dp).height(3.dp).background(Color(0xFF333B46), RoundedCornerShape(2.dp)))
                    }
                }
            }
        }

        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) palette.accent else palette.foreground,
        )
    }
}
