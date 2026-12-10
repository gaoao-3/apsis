package dev.keycode.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

/**
 * 聊天页右上角 38dp 工作区拓展按钮（单行极简顶栏的对称右球）。
 * 当存在产物或内置浏览器小窗保活时显示微光提示点。
 */
@Composable
fun ChatTopRightExtensionOrb(
    expanded: Boolean,
    dark: Boolean,
    hasArtifacts: Boolean,
    isMiniPipActive: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val showBadgeDot = !expanded && (hasArtifacts || isMiniPipActive)
    val badgeColor = if (isMiniPipActive) palette.success else palette.accent

    Box(
        modifier = modifier
            .size(38.dp)
            .springPress(0.90f)
            .liquidGlassPill(shape = CircleShape, dark = dark, baseColor = palette.card)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (expanded) Icons.Rounded.Close else Icons.Rounded.GridView,
            contentDescription = if (expanded) "收起工作区拓展" else "打开工作区拓展",
            tint = if (expanded) palette.accent else palette.foreground,
            modifier = Modifier.size(17.dp),
        )
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(6.5.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
        }
    }
}

private data class WorkspaceMenuTileSpec(
    val title: String,
    val badge: String? = null,
    val highlighted: Boolean = false,
    val highlightColor: Color? = null,
    val iconRes: Int? = null,
    val iconVector: ImageVector? = null,
    val onClick: () -> Unit,
)

/**
 * 锚定在聊天页右上角的悬浮拓展面板：
 * 承接原第二行工作区工具条（产物 / 文件 / Git / 终端 / 浏览器 / 快照 / 分叉 / 能力）与「返回主页」，
 * 并完整适配液态玻璃、复古像素、拟物机械与哈基米二次元 4 套界面材质。
 */
@Composable
fun ChatWorkspaceExtensionOverlay(
    visible: Boolean,
    topOffsetDp: Dp,
    dark: Boolean,
    artifactCount: Int,
    shortBranch: String?,
    isMiniPipActive: Boolean,
    isAgyThread: Boolean,
    onDismiss: () -> Unit,
    onOpenArtifacts: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenGit: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenCheckpoints: () -> Unit,
    onForkThread: () -> Unit,
    onOpenAgyCapabilities: () -> Unit,
    onReturnHome: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val style = LocalUiMaterialStyle.current
    val haptic = LocalHapticFeedback.current
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isSkeuo = style == UiMaterialStyle.SKEUOMORPHIC
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)

    BackHandler(enabled = visible) {
        onDismiss()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 透明点击关闭遮罩（轻触面板外部即收起）
        if (visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topOffsetDp, end = 12.dp),
            enter = fadeIn(MotionTokens.FadeTween) + scaleIn(
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f),
                initialScale = 0.90f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
            exit = fadeOut(MotionTokens.ExitFadeTween) + scaleOut(
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 560f),
                targetScale = 0.92f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
        ) {
            val panelModifier = when {
                isRetro -> Modifier.retroHardBox(
                    cornerRadius = 8.dp,
                    backgroundColor = retro.card,
                    borderColor = retro.border,
                    shadowColor = retro.hardShadow,
                    borderWidth = 1.75.dp,
                    shadowOffsetX = 3.dp,
                    shadowOffsetY = 3.dp,
                    topBevelColor = retro.topBevel,
                )
                isSkeuo -> Modifier.skeuoRaisedPlate(
                    cornerRadius = 18.dp,
                    dark = dark,
                    shadowDepth = 3.dp,
                )
                isHakimi -> Modifier.hakimiAnimeCard(
                    cornerRadius = 20.dp,
                    dark = dark,
                    shadowOffsetY = 3.dp,
                    showSparkle = true,
                )
                else -> Modifier.liquidGlass(
                    shape = RoundedCornerShape(20.dp),
                    dark = dark,
                    baseColor = palette.card,
                )
            }

            val hasArtifacts = artifactCount > 0
            val tiles = buildList {
                add(
                    WorkspaceMenuTileSpec(
                        title = "产物",
                        badge = if (hasArtifacts) "$artifactCount" else null,
                        highlighted = hasArtifacts,
                        highlightColor = palette.accent,
                        iconRes = if (isRetro) R.drawable.ic_px_artifact else null,
                        iconVector = if (isRetro) null else Icons.Rounded.Layers,
                        onClick = {
                            onDismiss()
                            onOpenArtifacts()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "文件",
                        iconRes = R.drawable.ic_kc_folder,
                        onClick = {
                            onDismiss()
                            onOpenFiles()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "Git",
                        badge = shortBranch,
                        iconRes = R.drawable.ic_kc_git_branch,
                        onClick = {
                            onDismiss()
                            onOpenGit()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "终端",
                        iconRes = R.drawable.ic_px_terminal,
                        onClick = {
                            onDismiss()
                            onOpenTerminal()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = if (isMiniPipActive) "小窗中" else "浏览器",
                        highlighted = isMiniPipActive,
                        highlightColor = palette.success,
                        iconRes = R.drawable.ic_kc_globe,
                        onClick = {
                            onDismiss()
                            onOpenBrowser()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "快照",
                        iconVector = Icons.Rounded.History,
                        onClick = {
                            onDismiss()
                            onOpenCheckpoints()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "分叉",
                        iconVector = Icons.Rounded.CallSplit,
                        onClick = {
                            onDismiss()
                            onForkThread()
                        },
                    ),
                )
                if (isAgyThread) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "能力",
                            highlighted = true,
                            highlightColor = palette.accent,
                            iconVector = Icons.Rounded.AutoAwesome,
                            onClick = {
                                onDismiss()
                                onOpenAgyCapabilities()
                            },
                        ),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .width(256.dp)
                    .then(panelModifier)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "工作区拓展",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = if (isRetro) LocalCodeFontFamily.current else FontFamily.Default,
                        ),
                        color = palette.mutedText,
                    )
                    if (shortBranch != null) {
                        Text(
                            text = shortBranch,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = LocalCodeFontFamily.current,
                            ),
                            color = palette.mutedText.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 2 列紧凑功能网格
                tiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { spec ->
                            WorkspaceMenuTile(
                                spec = spec,
                                dark = dark,
                                isRetro = isRetro,
                                isSkeuo = isSkeuo,
                                isHakimi = isHakimi,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                HorizontalDivider(
                    color = if (isRetro) retro.border.copy(alpha = 0.65f) else palette.separator.copy(alpha = 0.65f),
                    thickness = if (isRetro) 1.dp else 0.5.dp,
                )

                // 底部快捷动作：返回主页
                val homeShape = RoundedCornerShape(if (isRetro) 6.dp else 12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .springPress(0.96f)
                        .clip(homeShape)
                        .background(
                            when {
                                isRetro -> retro.topBevel.copy(alpha = 0.25f)
                                isHakimi -> hakimi.cardBg
                                else -> palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.85f)
                            },
                        )
                        .then(
                            if (isRetro) {
                                Modifier.border(1.25.dp, retro.border, homeShape)
                            } else if (isHakimi) {
                                Modifier.border(1.25.dp, hakimi.inkOutline.copy(alpha = 0.65f), homeShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDismiss()
                            onReturnHome()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    when (style) {
                        UiMaterialStyle.RETRO_LCD -> KcIcon(
                            resId = R.drawable.ic_px_home,
                            contentDescription = "返回主页",
                            tint = palette.foreground,
                            size = 15.dp,
                        )
                        UiMaterialStyle.ANIME_HAKIMI -> KcIcon(
                            resId = R.drawable.ic_hk_home,
                            contentDescription = "返回主页",
                            tint = palette.foreground,
                            size = 16.dp,
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = "返回主页",
                            tint = palette.foreground,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "返回主页",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isRetro) FontWeight.Bold else FontWeight.SemiBold,
                            fontFamily = if (isRetro) LocalCodeFontFamily.current else FontFamily.Default,
                        ),
                        color = palette.foreground,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceMenuTile(
    spec: WorkspaceMenuTileSpec,
    dark: Boolean,
    isRetro: Boolean,
    isSkeuo: Boolean,
    isHakimi: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)
    val accent = spec.highlightColor ?: palette.accent
    val tileShape = RoundedCornerShape(if (isRetro) 6.dp else 12.dp)

    val containerModifier = when {
        isRetro && spec.highlighted -> Modifier.retroLcdScreen(
            dark = dark,
            cornerRadius = 6.dp,
            borderWidth = 1.25.dp,
        )
        isRetro -> Modifier
            .clip(tileShape)
            .background(retro.card)
            .border(1.25.dp, retro.border, tileShape)
        isSkeuo -> Modifier.skeuoRecessedWell(
            cornerRadius = 11.dp,
            dark = dark,
            focused = spec.highlighted,
            accentColor = if (spec.highlighted) accent else null,
        )
        isHakimi -> Modifier
            .clip(tileShape)
            .background(if (spec.highlighted) accent.copy(alpha = if (dark) 0.18f else 0.14f) else hakimi.cardBg)
            .border(1.25.dp, if (spec.highlighted) accent.copy(alpha = 0.72f) else hakimi.inkOutline.copy(alpha = 0.55f), tileShape)
        else -> Modifier
            .clip(tileShape)
            .background(
                if (spec.highlighted) {
                    accent.copy(alpha = if (dark) 0.16f else 0.12f)
                } else {
                    palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.78f)
                },
            )
            .border(
                width = 0.6.dp,
                color = if (spec.highlighted) accent.copy(alpha = 0.32f) else palette.border.copy(alpha = 0.45f),
                shape = tileShape,
            )
    }

    val iconTint = when {
        spec.highlighted && isRetro -> retro.lcdInk
        spec.highlighted -> accent
        else -> palette.secondaryText
    }
    val textColor = when {
        spec.highlighted && isRetro -> retro.lcdInk
        spec.highlighted -> accent
        else -> palette.foreground
    }

    Row(
        modifier = modifier
            .height(38.dp)
            .springPress(0.95f)
            .then(containerModifier)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                spec.onClick()
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (spec.iconRes != null) {
            KcIcon(
                resId = spec.iconRes,
                contentDescription = spec.title,
                tint = iconTint,
                size = 15.dp,
            )
        } else if (spec.iconVector != null) {
            Icon(
                imageVector = spec.iconVector,
                contentDescription = spec.title,
                tint = iconTint,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = spec.title,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (spec.highlighted || isRetro) FontWeight.Bold else FontWeight.Medium,
                fontFamily = if (isRetro) LocalCodeFontFamily.current else FontFamily.Default,
                fontSize = 12.sp,
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!spec.badge.isNullOrBlank()) {
            val badgeShape = RoundedCornerShape(if (isRetro) 3.dp else 6.dp)
            Box(
                modifier = Modifier
                    .clip(badgeShape)
                    .background(
                        when {
                            isRetro && spec.highlighted -> retro.sendYellow
                            spec.highlighted -> accent.copy(alpha = if (dark) 0.24f else 0.16f)
                            else -> palette.chrome
                        },
                    )
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = spec.badge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = when {
                        isRetro && spec.highlighted -> retro.sendYellowInk
                        spec.highlighted -> accent
                        else -> palette.mutedText
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
