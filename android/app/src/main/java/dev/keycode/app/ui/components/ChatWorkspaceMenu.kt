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
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.ui.theme.ThemePackIconSlot

/**
 * 聊天页右上角 38dp 工作区拓展按钮（单行极简顶栏的对称右球）。
 * 当存在产物时显示微光提示点。
 */
@Composable
fun ChatTopRightExtensionOrb(
    expanded: Boolean,
    dark: Boolean,
    hasArtifacts: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    useBentoHardBezel: Boolean = false,
    dslTopBar: dev.keycode.app.ui.theme.DslTopBarSpec? = null,
    dslBezelColor: androidx.compose.ui.graphics.Color? = null,
    forceBare: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val showBadgeDot = !expanded && hasArtifacts
    val badgeColor = palette.accent
    val effectiveSize = when {
        dslTopBar != null -> dslTopBar.heightDp.dp
        useBentoHardBezel -> 38.dp
        forceBare -> 40.dp
        else -> 44.dp
    }
    val effectiveShape = if (dslTopBar != null) {
        if (dslTopBar.cornerDp >= 50) CircleShape else RoundedCornerShape(dslTopBar.cornerDp.dp)
    } else {
        shape
    }

    val bareBtn = dslTopBar?.bareButtons == true || forceBare
    val bareIconSize = when {
        dslTopBar?.bareButtons == true -> 28.dp
        forceBare -> 19.dp
        else -> 18.dp
    }
    Box(
        modifier = modifier
            .size(effectiveSize)
            .springPress(0.90f)
            .then(
                when {
                    bareBtn -> Modifier.clip(CircleShape)
                    dslTopBar != null -> Modifier.dslSurface(
                        kind = dslTopBar.surface,
                        cornerDp = dslTopBar.cornerDp.dp,
                        bgColor = palette.card,
                        borderColor = dslBezelColor ?: bentoPrimaryBezelColor(dark, palette.border),
                        innerBezelColor = palette.accent.copy(alpha = 0.36f),
                        dark = dark,
                    )
                    useBentoHardBezel -> Modifier.bentoHardSurface(
                        shape = effectiveShape,
                        bgColor = palette.card,
                        borderColor = bentoPrimaryBezelColor(dark, palette.border),
                        borderWidthDp = 1.5.dp,
                    )
                    else -> Modifier.liquidGlassPill(shape = effectiveShape, dark = dark, baseColor = palette.card)
                },
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (expanded) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "收起工作区拓展",
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
        } else {
            val useAccentTint = (dslTopBar?.accentRightIcon ?: useBentoHardBezel)
            val iconTint = if (useAccentTint) palette.accent else palette.foreground
            ThemePackIconOrFallback(
                slot = ThemePackIconSlot.WORKSPACE,
                size = bareIconSize,
                tint = iconTint,
                contentDescription = "打开工作区拓展",
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = "打开工作区拓展",
                    tint = iconTint,
                    modifier = Modifier.size(if (forceBare) 19.dp else 18.dp),
                )
            }
        }
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (forceBare) 7.dp else 9.dp)
                    .size(7.dp)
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
 * 承接原第二行工作区工具条（产物 / 文件 / Git / 终端 / 浏览器 / 快照 / 分叉 / 能力）与「返回主页」。
 */
@Composable
fun ChatWorkspaceExtensionOverlay(
    visible: Boolean,
    topOffsetDp: Dp,
    dark: Boolean,
    artifactCount: Int,
    shortBranch: String?,
    isAgyThread: Boolean,
    isWorktreeThread: Boolean = false,
    onWorktreeAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onOpenArtifacts: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenGit: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenCheckpoints: () -> Unit,
    onForkThread: () -> Unit,
    onExportMarkdown: (() -> Unit)? = null,
    onOpenBattleMode: (() -> Unit)? = null,
    onOpenVoiceCall: (() -> Unit)? = null,
    voiceCallActive: Boolean = false,
    onOpenSwarmBoard: (() -> Unit)? = null,
    onOpenSideQuestions: (() -> Unit)? = null,
    onOpenHubTerminal: (() -> Unit)? = null,
    onOpenChapters: (() -> Unit)? = null,
    onOpenArtifactSnapshots: (() -> Unit)? = null,
    onOpenAgyCapabilities: () -> Unit,
    onReturnHome: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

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
                animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
                initialScale = 0.88f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
            exit = fadeOut(MotionTokens.ExitFadeTween) + scaleOut(
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 540f),
                targetScale = 0.90f,
                transformOrigin = TransformOrigin(0.92f, 0f),
            ),
        ) {
            val panelModifier = Modifier.liquidGlass(
                shape = RoundedCornerShape(20.dp),
                dark = dark,
                baseColor = palette.card,
                surfaceAlpha = if (dark) 0.74f else 0.86f,
            )

            val hasArtifacts = artifactCount > 0
            val tiles = buildList {
                add(
                    WorkspaceMenuTileSpec(
                        title = "产物",
                        badge = if (hasArtifacts) "$artifactCount" else null,
                        highlighted = hasArtifacts,
                        highlightColor = palette.accent,
                        iconVector = Icons.Rounded.Layers,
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
                        iconRes = R.drawable.ic_kc_terminal,
                        onClick = {
                            onDismiss()
                            onOpenTerminal()
                        },
                    ),
                )
                add(
                    WorkspaceMenuTileSpec(
                        title = "浏览器",
                        highlighted = false,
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
                        iconVector = Icons.AutoMirrored.Rounded.CallSplit,
                        onClick = {
                            onDismiss()
                            onForkThread()
                        },
                    ),
                )
                if (onExportMarkdown != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "导出",
                            iconVector = Icons.Rounded.IosShare,
                            onClick = {
                                onDismiss()
                                onExportMarkdown()
                            },
                        ),
                    )
                }
                if (onOpenBattleMode != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "对比",
                            iconVector = Icons.AutoMirrored.Rounded.CompareArrows,
                            onClick = {
                                onDismiss()
                                onOpenBattleMode()
                            },
                        ),
                    )
                }
                if (onOpenVoiceCall != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = if (voiceCallActive) "通话中" else "语音通话",
                            highlighted = voiceCallActive,
                            highlightColor = palette.success,
                            iconVector = Icons.Rounded.GraphicEq,
                            onClick = {
                                onDismiss()
                                onOpenVoiceCall()
                            },
                        ),
                    )
                }
                if (onOpenSwarmBoard != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "蜂群看板",
                            iconVector = Icons.Rounded.Groups,
                            onClick = {
                                onDismiss()
                                onOpenSwarmBoard()
                            },
                        ),
                    )
                }
                if (onOpenSideQuestions != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "侧边追问",
                            iconVector = Icons.Rounded.Forum,
                            onClick = {
                                onDismiss()
                                onOpenSideQuestions()
                            },
                        ),
                    )
                }
                if (onOpenHubTerminal != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "Hub PTY",
                            iconVector = Icons.Rounded.Terminal,
                            onClick = {
                                onDismiss()
                                onOpenHubTerminal()
                            },
                        ),
                    )
                }
                if (onOpenChapters != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "章节目录",
                            iconVector = Icons.Rounded.MenuBook,
                            onClick = {
                                onDismiss()
                                onOpenChapters()
                            },
                        ),
                    )
                }
                if (onOpenArtifactSnapshots != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = "产物快照",
                            iconVector = Icons.Rounded.History,
                            onClick = {
                                onDismiss()
                                onOpenArtifactSnapshots()
                            },
                        ),
                    )
                }
                if (onWorktreeAction != null) {
                    add(
                        WorkspaceMenuTileSpec(
                            title = if (isWorktreeThread) "Worktree" else "转 Worktree",
                            badge = null,
                            highlighted = isWorktreeThread,
                            highlightColor = palette.accent,
                            iconVector = Icons.Rounded.AccountTree,
                            onClick = {
                                onDismiss()
                                onWorktreeAction()
                            },
                        ),
                    )
                }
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
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                HorizontalDivider(
                    color = palette.separator.copy(alpha = 0.65f),
                    thickness = 0.5.dp,
                )

                // 底部快捷动作：返回主页
                val homeShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .springPress(0.96f)
                        .clip(homeShape)
                        .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.85f))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDismiss()
                            onReturnHome()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "返回主页",
                        tint = palette.foreground,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "返回主页",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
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
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val accent = spec.highlightColor ?: palette.accent
    val tileShape = RoundedCornerShape(12.dp)

    val containerModifier = Modifier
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

    val iconTint = if (spec.highlighted) accent else palette.secondaryText
    val textColor = if (spec.highlighted) accent else palette.foreground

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
                fontWeight = if (spec.highlighted) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.sp,
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!spec.badge.isNullOrBlank()) {
            val badgeShape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .clip(badgeShape)
                    .background(
                        if (spec.highlighted) {
                            accent.copy(alpha = if (dark) 0.24f else 0.16f)
                        } else {
                            palette.chrome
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
                    color = if (spec.highlighted) accent else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
