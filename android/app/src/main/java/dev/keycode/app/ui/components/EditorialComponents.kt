package dev.keycode.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

enum class RootTab(
    val label: String,
    val icon: ImageVector,
) {
    SESSIONS("会话", Icons.Rounded.ChatBubbleOutline),
    HOST("主机", Icons.Rounded.Dns),
    SETTINGS("设置", Icons.Rounded.Tune),
}

@Composable
fun EditorialCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = LocalKeyCodePalette.current.card,
    shape: Shape = RoundedCornerShape(18.dp),
    outlined: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(backgroundColor)
            .then(
                if (outlined) Modifier.border(0.75.dp, palette.border, shape) else Modifier,
            ),
        content = content,
    )
}

@Composable
fun EditorialSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.invoke()
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun EditorialHairline(
    modifier: Modifier = Modifier,
    startIndent: Dp = 16.dp,
    endIndent: Dp = 0.dp,
) {
    val palette = LocalKeyCodePalette.current
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent, end = endIndent),
        thickness = 0.5.dp,
        color = palette.separator,
    )
}

@Composable
fun EditorialNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailingValue: String? = null,
    iconTint: Color = LocalKeyCodePalette.current.accent,
    iconContainer: Color = LocalKeyCodePalette.current.accentSoft,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val style = LocalUiMaterialStyle.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isSkeuo = style == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)
    val interactionSource = remember { MutableInteractionSource() }
    val badgeShape = RoundedCornerShape(if (isRetro) 6.dp else if (isHakimi) 12.dp else 10.dp)
    val badgeModifier = when {
        isRetro -> Modifier
            .size(34.dp)
            .clip(badgeShape)
            .background(iconContainer)
            .border(1.25.dp, retro.border, badgeShape)
        isSkeuo -> Modifier
            .size(34.dp)
            .skeuoRaisedPlate(cornerRadius = 10.dp, dark = dark, shadowDepth = 1.5.dp)
        isHakimi -> Modifier
            .size(34.dp)
            .clip(badgeShape)
            .background(iconContainer)
            .border(1.25.dp, hakimi.inkOutline.copy(alpha = 0.72f), badgeShape)
        else -> Modifier
            .size(34.dp)
            .clip(badgeShape)
            .background(iconContainer)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = badgeModifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.mutedText.copy(alpha = 0.72f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun EditorialSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val count = items.size.coerceAtLeast(1)
    val thumbProgressState = animateFloatAsState(
        targetValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
        animationSpec = MotionTokens.ContainerSpring,
        label = "seg-thumb-slide",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.cardAlt)
            .padding(3.dp)
            .drawBehind {
                val gapPx = 2.dp.toPx()
                val slotWidth = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(0f)
                val x = thumbProgressState.value * (slotWidth + gapPx)
                val radiusPx = 9.dp.toPx()
                drawRoundRect(
                    color = palette.card,
                    topLeft = Offset(x, 0f),
                    size = Size(slotWidth, size.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                )
            },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val fg by animateColorAsState(
                targetValue = if (selected) palette.foreground else palette.mutedText,
                animationSpec = tween(MotionTokens.FadeDurationMs),
                label = "seg-fg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .clickable {
                        if (!selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(index)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun EditorialBottomBar(
    selectedTab: RootTab,
    onSelectTab: (RootTab) -> Unit,
    attentionCount: Int,
    connectionState: ConnectionState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.chrome)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = palette.separator)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RootTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val pillBgState = animateColorAsState(
                    targetValue = if (selected) palette.card else Color.Transparent,
                    animationSpec = tween(MotionTokens.FadeDurationMs),
                    label = "tab-pill-bg",
                )
                val tint by animateColorAsState(
                    targetValue = if (selected) palette.foreground else palette.mutedText,
                    animationSpec = tween(MotionTokens.FadeDurationMs),
                    label = "tab-tint",
                )
                val interactionSource = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .springPress(targetScale = 0.94f, interactionSource = interactionSource)
                        .clip(RoundedCornerShape(14.dp))
                        .drawBehind { drawRect(pillBgState.value) }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                            onClick = {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectTab(tab)
                                }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) palette.accent else tint,
                            modifier = Modifier.size(19.dp),
                        )
                        if (tab == RootTab.SESSIONS && attentionCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.warning),
                            )
                        } else if (tab == RootTab.HOST) {
                            val hostColor = when (connectionState) {
                                ConnectionState.CONNECTED -> palette.success
                                ConnectionState.CONNECTING -> palette.warning
                                else -> palette.danger
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(hostColor),
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
