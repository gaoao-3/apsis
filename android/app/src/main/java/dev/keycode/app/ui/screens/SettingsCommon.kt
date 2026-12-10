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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.style.TextOverflow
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
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.EditorialSegmentedControl
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiCelPill
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.skeuoRaisedPlate
import dev.keycode.app.ui.components.skeuoRecessedWell
import dev.keycode.app.ui.components.skeuoTokens
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults

@Composable
internal fun editorialListItemColors(): ListItemColors {
    val palette = LocalKeyCodePalette.current
    return ListItemDefaults.colors(
        containerColor = Color.Transparent,
        headlineColor = palette.foreground,
        supportingColor = palette.mutedText,
        leadingIconColor = palette.secondaryText,
        trailingIconColor = palette.mutedText,
        overlineColor = palette.mutedText,
    )
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val style = LocalUiMaterialStyle.current
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isSkeuo = style == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isRetro || isSkeuo || isHakimi) FontWeight.Bold else FontWeight.SemiBold,
                    fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                ),
                color = palette.mutedText,
                modifier = Modifier.padding(horizontal = if (isRetro) 4.dp else 14.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        isRetro -> Modifier.retroHardBox(
                            cornerRadius = 7.dp,
                            backgroundColor = retro.card,
                            borderColor = retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.75.dp,
                            shadowOffsetX = 2.5.dp,
                            shadowOffsetY = 2.5.dp,
                            topBevelColor = retro.topBevel,
                        )
                        isSkeuo -> Modifier.skeuoRaisedPlate(
                            cornerRadius = 16.dp,
                            dark = dark,
                            shadowDepth = 2.5.dp,
                        )
                        isHakimi -> Modifier.hakimiAnimeCard(
                            cornerRadius = 18.dp,
                            dark = dark,
                            shadowOffsetY = 2.5.dp,
                            showSparkle = true,
                        )
                        else -> Modifier
                            .clip(shape)
                            .background(palette.card)
                    },
                ),
        ) {
            content()
        }
    }
}

@Composable
internal fun SettingsSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val style = LocalUiMaterialStyle.current
    val haptic = LocalHapticFeedback.current

    if (style == UiMaterialStyle.LIQUID_GLASS) {
        EditorialSegmentedControl(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }

    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isSkeuo = style == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)

    val containerModifier = when {
        isRetro -> Modifier.retroHardBox(
            cornerRadius = 6.dp,
            backgroundColor = retro.card,
            borderColor = retro.border,
            shadowColor = retro.hardShadow,
            borderWidth = 1.5.dp,
            shadowOffsetX = 2.dp,
            shadowOffsetY = 2.dp,
            topBevelColor = retro.topBevel,
        )
        isSkeuo -> Modifier.skeuoRecessedWell(
            cornerRadius = 14.dp,
            dark = dark,
        )
        isHakimi -> Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(hakimi.cardBg.copy(alpha = 0.85f))
            .border(1.5.dp, hakimi.inkOutline, RoundedCornerShape(16.dp))
        else -> Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardAlt)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(containerModifier)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val itemShape = RoundedCornerShape(if (isRetro) 4.dp else if (isHakimi) 12.dp else 10.dp)
            val activeModifier = when {
                !selected -> Modifier.clip(itemShape)
                isRetro -> Modifier
                    .clip(itemShape)
                    .background(palette.accent)
                    .border(1.dp, retro.border, itemShape)
                isSkeuo -> Modifier.skeuoRaisedPlate(
                    cornerRadius = 10.dp,
                    dark = dark,
                    shadowDepth = 1.5.dp,
                )
                isHakimi -> Modifier.hakimiCelPill(
                    cornerRadius = 12.dp,
                    dark = dark,
                    backgroundColor = palette.accentSoft,
                    highlightGold = true,
                )
                else -> Modifier
                    .clip(itemShape)
                    .background(palette.card)
            }
            val fgColor = when {
                selected && isRetro -> palette.canvas
                selected && isHakimi -> palette.accent
                selected -> palette.foreground
                else -> palette.mutedText
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .then(activeModifier)
                    .clickable {
                        if (!selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(index)
                        }
                    }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = fgColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun HostSpecRow(label: String, value: String) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
    }
}
