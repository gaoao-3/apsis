package dev.keycode.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import dev.keycode.app.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.runtime.getValue
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.ui.theme.MotionTokens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette

@Composable
fun KeyCodeHeader(
    title: String,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    showLogo: Boolean = false,
    scrolled: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val retro = retroLcdTokens(dark)
    val separatorAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (scrolled || isRetro) 1f else 0f,
        animationSpec = MotionTokens.FadeTween,
        label = "header-sep-alpha",
    )
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(if (isRetro) retro.consoleShell else palette.chrome),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = if (isRetro) 12.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    onBack != null ->
                        if (isRetro) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .springPress(0.92f)
                                    .retroHardBox(
                                        cornerRadius = 6.dp,
                                        backgroundColor = retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.75.dp,
                                        shadowOffsetX = 2.dp,
                                        shadowOffsetY = 2.dp,
                                        topBevelColor = retro.topBevel,
                                    )
                                    .clickable(onClick = onBack),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回",
                                    tint = palette.foreground,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        } else {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回",
                                    tint = palette.foreground,
                                )
                            }
                        }

                    showLogo -> {
                        Spacer(Modifier.width(8.dp))
                        GradientVectorIcon(
                            iconRes = R.drawable.ic_launcher_foreground,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    else -> Spacer(Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = (if (showLogo || onBack == null) {
                            MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        } else {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        }).copy(
                            fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                        ),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleContent != null) {
                        subtitleContent()
                    } else if (!subtitle.isNullOrBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = actions,
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .graphicsLayer { alpha = separatorAlpha }
                        .background(palette.separator),
            )
        }
    }
}

@Composable
fun KeyCodePanel(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.card)
            .then(
                if (selected) Modifier.border(1.dp, palette.accent.copy(alpha = 0.35f), shape) else Modifier,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun KeyCodeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(shape)
            .background(palette.card)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = null,
            tint = palette.mutedText,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.foreground),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedText,
                    )
                }
                inner()
            },
        )
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "清除搜索",
                    tint = palette.mutedText,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}

@Composable
fun MetaLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalKeyCodePalette.current.mutedText,
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon?.invoke()
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = palette.secondaryText,
        )
        trailing?.invoke()
    }
}


@Composable
fun ReconnectionBanner(
    connectionState: ConnectionState,
    connectionError: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = connectionState != ConnectionState.CONNECTED,
        enter = expandVertically(animationSpec = tween(MotionTokens.PageDurationMs, easing = FastOutSlowInEasing)) + fadeIn(tween(MotionTokens.FadeDurationMs)),
        exit = shrinkVertically(animationSpec = tween(MotionTokens.ExitDurationMs, easing = FastOutSlowInEasing)) + fadeOut(tween(MotionTokens.ExitDurationMs)),
        modifier = modifier,
    ) {
        val palette = LocalKeyCodePalette.current
        val dark = palette.canvas.luminance() < 0.18f
        val isHakimi = LocalUiMaterialStyle.current == dev.keycode.app.data.UiMaterialStyle.ANIME_HAKIMI
        val hakimi = hakimiTokens(dark)
        val isConnecting = connectionState == ConnectionState.CONNECTING
        val infiniteTransition = rememberInfiniteTransition(label = "reconnect-spinner")
        val rotation by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "reconnect-rotation",
        )
        val bannerBg = when {
            isHakimi && isConnecting -> hakimi.cardBg
            isHakimi -> if (dark) Color(0xFF2B1730) else Color(0xFFFFF1F6)
            isConnecting -> palette.accentSoft
            else -> palette.dangerSoft
        }
        val contentColor = when {
            isHakimi && isConnecting -> hakimi.auroraMid
            isHakimi -> hakimi.eyeLeftRuby
            isConnecting -> palette.accent
            else -> palette.danger
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isHakimi) {
                        Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .hakimiAnimeCard(
                                cornerRadius = 14.dp,
                                dark = dark,
                                backgroundColor = bannerBg,
                                accentBorder = if (isConnecting) hakimi.auroraMid else hakimi.eyeLeftRuby,
                                shadowOffsetY = 2.dp,
                                showSparkle = false,
                            )
                    } else {
                        Modifier.background(bannerBg)
                    },
                )
                .clickable(enabled = !isConnecting, onClick = onRetry)
                .padding(horizontal = if (isHakimi) 12.dp else 14.dp, vertical = if (isHakimi) 7.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isHakimi) 9.dp else 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (isHakimi) {
                    HakimiGeminiAvatar(
                        size = 30.dp,
                        dark = dark,
                        mood = resolveHakimiConnectionMood(isConnected = false, isConnecting = isConnecting),
                    )
                } else if (isConnecting) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "正在连接",
                        tint = contentColor,
                        modifier = Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = rotation },
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = "连接已断开",
                        tint = contentColor,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = when {
                        isHakimi && isConnecting -> "哈基米正在重连宿主机，稍等喵…"
                        isHakimi -> connectionError?.let { "宿主机掉线 >_< $it" } ?: "宿主机掉线啦 >_< 点击重新连接！"
                        isConnecting -> "正在连接主机，请稍候…"
                        else -> connectionError ?: "与主机连接已断开，点击重新连接"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isHakimi) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isConnecting) {
                if (isHakimi) {
                    Box(
                        modifier = Modifier
                            .hakimiCelPill(
                                cornerRadius = 10.dp,
                                dark = dark,
                                backgroundColor = contentColor.copy(alpha = if (dark) 0.22f else 0.14f),
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = contentColor,
                        )
                    }
                } else {
                    Text(
                        text = "重试",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = contentColor,
                    )
                }
            }
        }
    }
}
