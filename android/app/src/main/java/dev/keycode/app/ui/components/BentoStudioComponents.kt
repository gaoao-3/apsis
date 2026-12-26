package dev.keycode.app.ui.components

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.keycode.app.R
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.ThemePackSlot

/**
 * 通用零分配微点矩阵底纹：用于 `BENTO_STUDIO` 模块舱骨架的纯色护眼底布，
 * 既保持街头机能层次感，又彻底消除文字底部的壁纸眩光。
 */
fun Modifier.bentoMicroDotCanvas(
    canvasColor: Color,
    dotColor: Color,
    pitchDp: Dp = 14.dp,
    radiusDp: Dp = 0.85.dp,
): Modifier = drawBehind {
    drawRect(color = canvasColor)
    val pitchPx = pitchDp.toPx()
    val radiusPx = radiusDp.toPx()
    if (pitchPx <= 2f || radiusPx <= 0.2f) return@drawBehind
    val startOffset = pitchPx * 0.5f
    var y = startOffset
    while (y < size.height) {
        var x = startOffset
        while (x < size.width) {
            drawCircle(color = dotColor, radius = radiusPx, center = Offset(x, y))
            x += pitchPx
        }
        y += pitchPx
    }
}

/**
 * 夜间返回高对比亮白亚克力硬框，昼间复用主题硬边色，复刻 ZZZ 绳网模块化跳色质感。
 */
fun bentoPrimaryBezelColor(
    isDark: Boolean,
    fallbackBorder: Color,
): Color = if (isDark) Color.White.copy(alpha = 0.68f) else fallbackBorder

/**
 * C1/C2/C3 实底硬质模块表面：零液态玻璃雾化外晕，纯色底 + 1.5dp 利落硬边。
 */
fun Modifier.bentoHardSurface(
    shape: Shape,
    bgColor: Color,
    borderColor: Color,
    borderWidthDp: Dp = 1.5.dp,
): Modifier = this
    .clip(shape)
    .background(bgColor)
    .border(borderWidthDp, borderColor, shape)

/**
 * C6 双层硬质亚克力模块舱：100% 实底 + 外圈硬边 + 内缩 2.2dp 撞色细线，零雾面投影。
 */
fun Modifier.bentoDoubleBezelSurface(
    cornerDp: Dp,
    bgColor: Color,
    outerBorderColor: Color,
    innerBezelColor: Color,
    borderWidthDp: Dp = 1.5.dp,
): Modifier {
    val shape = RoundedCornerShape(cornerDp)
    return this
        .clip(shape)
        .background(bgColor)
        .drawWithContent {
            drawContent()
            val outerW = borderWidthDp.toPx()
            val halfOuter = outerW * 0.5f
            val outerR = (cornerDp.toPx() - halfOuter).coerceAtLeast(2f)
            drawRoundRect(
                color = outerBorderColor,
                topLeft = Offset(halfOuter, halfOuter),
                size = Size((size.width - outerW).coerceAtLeast(1f), (size.height - outerW).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(outerR, outerR),
                style = Stroke(width = outerW),
            )
            val inset = 2.2.dp.toPx()
            val innerR = (cornerDp.toPx() - inset).coerceAtLeast(3f)
            drawRoundRect(
                color = innerBezelColor,
                topLeft = Offset(inset, inset),
                size = Size((size.width - inset * 2f).coerceAtLeast(1f), (size.height - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(innerR, innerR),
                style = Stroke(width = 1.0.dp.toPx()),
            )
        }
}

/**
 * C2 竖幅 Bento 角色画幅隔离卡：将主题包 `HOME_BG` 严格装在 `16dp` 圆角硬边画框内，
 * 避免壁纸穿透正文与统计模块。完全零角色硬编码，任何主题包均可复用。
 */
@Composable
fun BentoPortraitHeroCard(
    activePack: ActiveThemePackState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val env = LocalThemePackEnvironment.current
    val model = activePack.pack.modelFor(ThemePackSlot.HOME_BG, isDark = activePack.isDark)
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200)
    val shape = RoundedCornerShape(16.dp)
    val brandTag = (activePack.effectiveDrawerBrand ?: activePack.pack.manifest.name).ifBlank { "APSIS" }
    val greeting = activePack.effectiveHomeGreeting ?: "准备就绪"

    Box(
        modifier = modifier
            .bentoHardSurface(
                shape = shape,
                bgColor = palette.card,
                borderColor = bentoPrimaryBezelColor(activePack.isDark, palette.border),
                borderWidthDp = 1.5.dp,
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                env?.pokeCompanion(
                    quotes = activePack.effectiveCompanionQuotes,
                    comboQuote = activePack.effectiveComboQuote,
                )
            },
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = brandTag,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.cardAlt),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(
                    resId = R.drawable.ic_apsis_mark,
                    size = 44.dp,
                    tint = Color.Unspecified,
                )
            }
        }

        // 仅在底部 44% 轻柔收敛到画布底色，保障短标与问候语锐利且顶部立绘零雾化
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.58f to Color.Transparent,
                            1.0f to palette.canvas.copy(alpha = 0.92f),
                        ),
                    ),
                )
                .padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = brandTag,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        letterSpacing = 0.4.sp,
                    ),
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 16.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * C3 四格等宽快捷坞：与 `14dp` 齐边栅格严格对齐，提供新对话、巡检、能力、外观一键入口。
 */
@Composable
fun BentoQuickActionDock(
    onNewChat: () -> Unit,
    onOpenScheduled: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenAppearance: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BentoQuickActionTile(
            label = "新对话",
            iconRes = R.drawable.ic_kc_new_chat,
            vector = null,
            accentTint = true,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onNewChat()
            },
            modifier = Modifier.weight(1f),
        )
        BentoQuickActionTile(
            label = "巡检",
            iconRes = null,
            vector = Icons.Rounded.Schedule,
            accentTint = false,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenScheduled()
            },
            modifier = Modifier.weight(1f),
        )
        BentoQuickActionTile(
            label = "能力",
            iconRes = null,
            vector = Icons.Rounded.AutoAwesome,
            accentTint = false,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenCapabilities()
            },
            modifier = Modifier.weight(1f),
        )
        BentoQuickActionTile(
            label = "外观",
            iconRes = null,
            vector = Icons.Rounded.Palette,
            accentTint = false,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenAppearance()
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BentoQuickActionTile(
    label: String,
    iconRes: Int?,
    vector: ImageVector?,
    accentTint: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier = modifier
            .height(44.dp)
            .springPress(0.95f)
            .bentoHardSurface(
                shape = shape,
                bgColor = palette.card,
                borderColor = if (accentTint) palette.accent.copy(alpha = 0.55f) else palette.border,
                borderWidthDp = 1.5.dp,
            )
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        if (iconRes != null) {
            KcIcon(resId = iconRes, size = 15.dp, tint = palette.accent)
        } else if (vector != null) {
            Icon(
                imageVector = vector,
                contentDescription = label,
                tint = palette.accent,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 10.5.sp,
            ),
            color = palette.foreground,
            maxLines = 1,
        )
    }
}

/**
 * C3 分体续聊条：独立 `12dp` 硬边卡 + 左侧 `3dp` 强调色竖轨，取代旧版大框套分割线。
 */
@Composable
fun BentoRecentThreadCard(
    title: String,
    subtitle: String,
    hasWorktree: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .springPress(0.97f)
            .bentoHardSurface(
                shape = shape,
                bgColor = if (dark) palette.cardAlt else palette.card,
                borderColor = palette.border,
                borderWidthDp = 1.5.dp,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(palette.accent),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasWorktree) {
                    Text(
                        text = "WT",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.accentSoft)
                            .padding(horizontal = 4.5.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * C7 侧边抽屉 3×2 实体边框功能按键。
 */
@Composable
fun BentoDrawerDockKey(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    softTint: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.18f
    val shape = RoundedCornerShape(if (softTint) 12.dp else 8.dp)
    Row(
        modifier = modifier
            .height(34.dp)
            .springPress(0.94f)
            .then(
                if (softTint) {
                    Modifier
                        .clip(shape)
                        .background(palette.cardAlt.copy(alpha = if (isDark) 0.72f else 0.88f))
                        .border(0.6.dp, palette.hairline.copy(alpha = 0.55f), shape)
                } else {
                    Modifier.bentoHardSurface(
                        shape = shape,
                        bgColor = palette.cardAlt,
                        borderColor = palette.border,
                        borderWidthDp = 1.dp,
                    )
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = palette.foreground,
            maxLines = 1,
        )
    }
}

/**
 * C7 侧边抽屉紧凑头图模块：将 `DRAWER_BG`（回退 `HOME_BG`）隔离在 `96dp` 高的圆角顶卡中，
 * 下方搜索框与会话树保持纯色高对比，彻底杜绝大白板遮图与长品牌名截断。
 */
@Composable
fun BentoDrawerBannerCard(
    activePack: ActiveThemePackState?,
    onAddProject: () -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val isDark = activePack?.isDark ?: (palette.canvas.luminance() < 0.18f)
    val model = activePack?.pack?.modelFor(ThemePackSlot.DRAWER_BG, isDark = activePack.isDark)
        ?: activePack?.pack?.modelFor(ThemePackSlot.HOME_BG, isDark = activePack.isDark)
    val request = rememberThemePackImageRequest(model = model, crossfadeMs = 200)
    val brandText = (activePack?.effectiveDrawerBrand ?: activePack?.pack?.manifest?.name ?: "APSIS").ifBlank { "APSIS" }
    val drawerDsl = activePack?.layoutDsl?.drawer
    val bannerHeight = (drawerDsl?.bannerHeightDp ?: 96).dp
    val shape = RoundedCornerShape((drawerDsl?.bannerCornerDp ?: 14).dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .bentoHardSurface(
                shape = shape,
                bgColor = palette.card,
                borderColor = bentoPrimaryBezelColor(isDark, palette.border),
                borderWidthDp = 1.5.dp,
            ),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = brandText,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.36f to palette.canvas.copy(alpha = 0.20f),
                            1.0f to palette.canvas.copy(alpha = 0.90f),
                        ),
                    ),
                )
                .padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = brandText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.1.sp,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activePack?.layoutDsl?.name?.takeIf { it.isNotBlank() } ?: "BENTO STUDIO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .springPress(0.90f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.card.copy(alpha = 0.92f))
                        .border(1.dp, palette.border, RoundedCornerShape(9.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddProject()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = "添加项目",
                        tint = palette.foreground,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .height(30.dp)
                        .springPress(0.94f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(palette.accent)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNewChat()
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KcIcon(
                        resId = R.drawable.ic_kc_new_chat,
                        size = 13.dp,
                        tint = palette.onAccent,
                    )
                    Text(
                        text = "新对话",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.onAccent,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
