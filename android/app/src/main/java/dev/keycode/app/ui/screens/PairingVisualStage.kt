package dev.keycode.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.ui.components.LocalRunningAnimationsActive
import dev.keycode.app.ui.components.liquidGlass
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

internal enum class PairingOrbitalMood {
    IDLE,
    ACTIVE,
    ONLINE,
    TAILNET,
}

@Composable
internal fun PairingSpatialBackdrop(
    dark: Boolean,
    mood: PairingOrbitalMood,
    modifier: Modifier = Modifier,
) {
    val active = LocalRunningAnimationsActive.current
    val phaseState = if (active) {
        val infinite = rememberInfiniteTransition(label = "pairing-spatial-bg")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (mood == PairingOrbitalMood.ACTIVE) 9000 else 18000,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "bg-phase",
        )
    } else {
        null
    }
    val moodTint = when (mood) {
        PairingOrbitalMood.ONLINE -> Color(0xFF34D399)
        PairingOrbitalMood.TAILNET -> Color(0xFF60A5FA)
        PairingOrbitalMood.ACTIVE -> Color(0xFF38BDF8)
        PairingOrbitalMood.IDLE -> Color(0xFF38BDF8)
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val baseBrush = Brush.verticalGradient(
                    colors = if (dark) {
                        listOf(Color(0xFF060913), Color(0xFF0B1224), Color(0xFF080C17))
                    } else {
                        listOf(Color(0xFFEAF1FF), Color(0xFFF7FAFF), Color(0xFFE8EFFC))
                    },
                )
                val beamA = Path().apply {
                    moveTo(w * 0.34f, 0f)
                    lineTo(w * 0.56f, 0f)
                    lineTo(w * 0.86f, h * 0.44f)
                    lineTo(w * 0.46f, h * 0.44f)
                    close()
                }
                val beamABrush = Brush.verticalGradient(
                    colors = listOf(
                        (if (dark) Color(0xFF38BDF8) else Color(0xFF60A5FA)).copy(alpha = if (dark) 0.12f else 0.14f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = h * 0.44f,
                )
                val beamB = Path().apply {
                    moveTo(w * 0.50f, 0f)
                    lineTo(w * 0.68f, 0f)
                    lineTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.14f, h * 0.38f)
                    close()
                }
                val beamBBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF818CF8).copy(alpha = 0.10f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = h * 0.38f,
                )
                val orb1R = (w * 0.68f).coerceAtLeast(1f)
                val orb1Brush = Brush.radialGradient(
                    colors = listOf(
                        moodTint.copy(alpha = if (dark) 0.34f else 0.30f),
                        Color.Transparent,
                    ),
                    center = Offset.Zero,
                    radius = orb1R,
                )
                val orb2R = (w * 0.64f).coerceAtLeast(1f)
                val orb2Brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF6366F1).copy(alpha = if (dark) 0.30f else 0.24f),
                        Color.Transparent,
                    ),
                    center = Offset.Zero,
                    radius = orb2R,
                )
                val orb3R = (w * 0.72f).coerceAtLeast(1f)
                val orb3Brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFA855F7).copy(alpha = if (dark) 0.20f else 0.16f),
                        Color.Transparent,
                    ),
                    center = Offset.Zero,
                    radius = orb3R,
                )
                val gridColor = (if (dark) Color.White else Color(0xFF334155)).copy(alpha = if (dark) 0.06f else 0.065f)
                val dotStep = 34.dp.toPx()
                val dotRadius = 1.1.dp.toPx()
                val maxY = h * 0.60f
                val arcStroke = Stroke(width = 0.85.dp.toPx())
                val arcCenter = Offset(w * 0.5f, h * 0.18f)
                val arcColor1 = gridColor.copy(alpha = if (dark) 0.08f else 0.09f)
                val arcColor2 = gridColor.copy(alpha = if (dark) 0.055f else 0.065f)

                onDrawBehind {
                    val phase = phaseState?.value ?: 0f

                    // 1. 底层空间梯度画布
                    drawRect(baseBrush)

                    // 2. 顶部棱镜折射光束（缓存 Path & Brush，零每帧分配）
                    drawPath(path = beamA, brush = beamABrush)
                    drawPath(path = beamB, brush = beamBBrush)

                    // 3. 三团流动棱镜焦散极光（平移预缓存径向画刷，零每帧分配）
                    val orb1X = w * (0.20f + 0.10f * cos(phase))
                    val orb1Y = h * (0.16f + 0.05f * sin(phase))
                    withTransform({ translate(left = orb1X, top = orb1Y) }) {
                        drawCircle(brush = orb1Brush, radius = orb1R, center = Offset.Zero)
                    }

                    val orb2X = w * (0.84f + 0.09f * cos(phase + 2.1f))
                    val orb2Y = h * (0.36f + 0.07f * sin(phase + 2.1f))
                    withTransform({ translate(left = orb2X, top = orb2Y) }) {
                        drawCircle(brush = orb2Brush, radius = orb2R, center = Offset.Zero)
                    }

                    val orb3X = w * (0.48f + 0.14f * cos(phase + 4.2f))
                    val orb3Y = h * (0.64f + 0.06f * sin(phase + 4.2f))
                    withTransform({ translate(left = orb3X, top = orb3Y) }) {
                        drawCircle(brush = orb3Brush, radius = orb3R, center = Offset.Zero)
                    }

                    // 4. 精密星图微点阵与大半径地平弧线
                    var y = dotStep * 0.7f
                    var row = 0
                    while (y < maxY) {
                        val fade = (1f - y / maxY).coerceIn(0f, 1f)
                        val rowColor = gridColor.copy(alpha = gridColor.alpha * fade)
                        var x = dotStep * 0.5f + if (row % 2 == 1) dotStep * 0.5f else 0f
                        while (x < w) {
                            drawCircle(
                                color = rowColor,
                                radius = dotRadius,
                                center = Offset(x, y),
                            )
                            x += dotStep
                        }
                        y += dotStep
                        row++
                    }

                    drawCircle(
                        color = arcColor1,
                        radius = w * 0.56f,
                        center = arcCenter,
                        style = arcStroke,
                    )
                    drawCircle(
                        color = arcColor2,
                        radius = w * 0.82f,
                        center = arcCenter,
                        style = arcStroke,
                    )
                }
            },
    )
}

@Composable
internal fun PairingPrismaticHeroStage(
    dark: Boolean,
    mood: PairingOrbitalMood,
    statusTag: String,
    onEmblemTap: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val pulseAnim = remember { Animatable(0f) }
    val active = LocalRunningAnimationsActive.current

    val orbitDegState = if (active) {
        val infinite = rememberInfiniteTransition(label = "pairing-hero-orbit")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (mood == PairingOrbitalMood.ACTIVE) 6500 else 15000,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbit-deg",
        )
    } else {
        null
    }
    val dotAlphaState = if (active && mood == PairingOrbitalMood.ACTIVE) {
        val dotInf = rememberInfiniteTransition(label = "pairing-status-dot")
        dotInf.animateFloat(
            initialValue = 0.48f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = MotionTokens.ColorOsLuminousEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "status-dot-alpha",
        )
    } else {
        null
    }

    val primaryGlow = when (mood) {
        PairingOrbitalMood.ONLINE -> Color(0xFF34D399)
        PairingOrbitalMood.TAILNET -> Color(0xFF60A5FA)
        PairingOrbitalMood.ACTIVE -> Color(0xFF38BDF8)
        PairingOrbitalMood.IDLE -> Color(0xFF38BDF8)
    }
    val secondaryGlow = when (mood) {
        PairingOrbitalMood.ONLINE -> Color(0xFF38BDF8)
        else -> Color(0xFF818CF8)
    }

    val badgeShape = remember { RoundedCornerShape(26.dp) }
    val badgeBg = remember {
        Brush.linearGradient(
            colors = listOf(Color(0xFF0B0F1A), Color(0xFF141B2E), Color(0xFF1C2540)),
            start = Offset.Zero,
            end = Offset(180f, 180f),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 动态双层星轨遥测环 + 居中 84dp 棱镜折跃悬浮主徽章（Draw 阶段读取，0 重组）
        Box(
            modifier = Modifier.size(134.dp),
            contentAlignment = Alignment.Center,
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        val baseRadius = size.minDimension * 0.45f
                        val glowRadius = (baseRadius * 1.18f).coerceAtLeast(1f)
                        val glowBrush = Brush.radialGradient(
                            colors = listOf(
                                primaryGlow.copy(alpha = if (dark) 0.30f else 0.24f),
                                secondaryGlow.copy(alpha = if (dark) 0.12f else 0.09f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = glowRadius,
                        )
                        val dashColor = (if (dark) Color.White else Color(0xFF1E3A8A)).copy(alpha = 0.18f)
                        val dashStroke = Stroke(
                            width = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 10f), 0f),
                        )
                        val rx = baseRadius * 0.96f
                        val ry = baseRadius * 0.56f
                        val ovalTopLeft = Offset(center.x - rx, center.y - ry)
                        val ovalSize = Size(rx * 2f, ry * 2f)
                        val ovalBrush = Brush.sweepGradient(
                            colors = listOf(
                                primaryGlow.copy(alpha = 0.08f),
                                primaryGlow.copy(alpha = 0.56f),
                                secondaryGlow.copy(alpha = 0.52f),
                                primaryGlow.copy(alpha = 0.08f),
                            ),
                            center = center,
                        )
                        val ovalStroke = Stroke(width = 1.15.dp.toPx())
                        val sat1GlowColor = primaryGlow.copy(alpha = 0.32f)
                        val sat2GlowColor = secondaryGlow.copy(alpha = 0.30f)
                        val sat1GlowR = 6.dp.toPx()
                        val sat1CoreR = 2.6.dp.toPx()
                        val sat2GlowR = 5.dp.toPx()
                        val sat2CoreR = 2.1.dp.toPx()
                        val pulseStrokeBasePx = 2.dp.toPx()

                        onDrawBehind {
                            val orbitDeg = orbitDegState?.value ?: 0f

                            // 底部柔和主光晕
                            drawCircle(
                                brush = glowBrush,
                                radius = glowRadius,
                                center = center,
                            )

                            // 点击冲击波涟漪
                            val p = pulseAnim.value
                            if (p > 0.01f && p < 0.99f) {
                                val rippleR = baseRadius * (0.68f + p * 0.48f)
                                drawCircle(
                                    color = primaryGlow.copy(alpha = (1f - p) * 0.65f),
                                    radius = rippleR,
                                    center = center,
                                    style = Stroke(width = pulseStrokeBasePx * (1f - p * 0.6f)),
                                )
                            }

                            // 外层精密虚线刻度环（顺时针缓旋）
                            rotate(degrees = orbitDeg, pivot = center) {
                                drawCircle(
                                    color = dashColor,
                                    radius = baseRadius * 1.02f,
                                    center = center,
                                    style = dashStroke,
                                )
                            }

                            // 中层倾斜椭圆星轨（逆向微旋）+ 2 颗发光遥测卫星点
                            rotate(degrees = -18f - orbitDeg * 0.35f, pivot = center) {
                                drawOval(
                                    brush = ovalBrush,
                                    topLeft = ovalTopLeft,
                                    size = ovalSize,
                                    style = ovalStroke,
                                )

                                val a1 = (orbitDeg * 1.4f) * (PI / 180.0)
                                val sat1 = Offset(
                                    center.x + (rx * cos(a1)).toFloat(),
                                    center.y + (ry * sin(a1)).toFloat(),
                                )
                                drawCircle(sat1GlowColor, radius = sat1GlowR, center = sat1)
                                drawCircle(Color.White, radius = sat1CoreR, center = sat1)

                                val a2 = a1 + PI
                                val sat2 = Offset(
                                    center.x + (rx * cos(a2)).toFloat(),
                                    center.y + (ry * sin(a2)).toFloat(),
                                )
                                drawCircle(sat2GlowColor, radius = sat2GlowR, center = sat2)
                                drawCircle(secondaryGlow, radius = sat2CoreR, center = sat2)
                            }
                        }
                    },
            )

            // 居中悬浮主徽章 + 旋转棱镜流光描边
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .springPress(targetScale = 0.91f, interactionSource = interactionSource)
                    .clip(badgeShape)
                    .background(badgeBg)
                    .drawWithCache {
                        val strokeW = 1.6.dp.toPx()
                        val cornerPx = 26.dp.toPx()
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val r = size.maxDimension * 0.55f
                        val baseRimColor = Color.White.copy(alpha = if (dark) 0.14f else 0.22f)
                        val baseRimStroke = Stroke(width = 0.9.dp.toPx())
                        val rimStroke = Stroke(width = strokeW)
                        val rectTopLeft = Offset(strokeW * 0.5f, strokeW * 0.5f)
                        val rectSize = Size(size.width - strokeW, size.height - strokeW)
                        val cr = CornerRadius(cornerPx, cornerPx)
                        val rimStops = arrayOf(
                            0.0f to Color.White.copy(alpha = 0.92f),
                            0.28f to primaryGlow.copy(alpha = 0.85f),
                            0.58f to secondaryGlow.copy(alpha = 0.42f),
                            0.82f to primaryGlow.copy(alpha = 0.22f),
                            1.0f to Color.White.copy(alpha = 0.82f),
                        )
                        onDrawWithContent {
                            drawContent()
                            val orbitDeg = orbitDegState?.value ?: 0f
                            val rad = orbitDeg * (PI / 180.0)
                            val dx = (r * cos(rad)).toFloat()
                            val dy = (r * sin(rad)).toFloat()
                            val rimBrush = Brush.linearGradient(
                                colorStops = rimStops,
                                start = Offset(cx - dx, cy - dy),
                                end = Offset(cx + dx, cy + dy),
                            )
                            drawRoundRect(
                                color = baseRimColor,
                                topLeft = rectTopLeft,
                                size = rectSize,
                                cornerRadius = cr,
                                style = baseRimStroke,
                            )
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = rectTopLeft,
                                size = rectSize,
                                cornerRadius = cr,
                                style = rimStroke,
                            )
                        }
                    }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            onEmblemTap()
                            scope.launch {
                                pulseAnim.snapTo(0f)
                                pulseAnim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(680, easing = MotionTokens.ColorOsLuminousEasing),
                                )
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = "Apsis 棱镜徽章",
                    modifier = Modifier.size(116.dp),
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        // 遥测状态小胶囊
        val tagBg = if (dark) {
            primaryGlow.copy(alpha = 0.13f)
        } else {
            primaryGlow.copy(alpha = 0.12f)
        }
        val tagBorder = primaryGlow.copy(alpha = if (dark) 0.32f else 0.36f)
        val tagTextColor = if (dark) {
            when (mood) {
                PairingOrbitalMood.ONLINE -> Color(0xFF6EE7B7)
                else -> Color(0xFFBAE6FD)
            }
        } else {
            when (mood) {
                PairingOrbitalMood.ONLINE -> Color(0xFF047857)
                else -> Color(0xFF0369A1)
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(tagBg)
                .border(0.75.dp, tagBorder, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer {
                        alpha = if (mood == PairingOrbitalMood.ACTIVE) {
                            dotAlphaState?.value ?: 1f
                        } else {
                            1f
                        }
                    }
                    .clip(CircleShape)
                    .background(primaryGlow),
            )
            Text(
                text = statusTag,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = LocalCodeFontFamily.current,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.0.sp,
                ),
                color = tagTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = "连接你的开发主机",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 25.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
            ),
            color = palette.foreground,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "实时操控本机代码代理 · 扫码或直连即刻开工",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            color = palette.secondaryText,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AnimatedQrViewfinderBox(
    dark: Boolean,
    connecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val active = LocalRunningAnimationsActive.current
    val scanYState = if (!connecting && active) {
        val infinite = rememberInfiniteTransition(label = "qr-laser-scan")
        infinite.animateFloat(
            initialValue = 0.14f,
            targetValue = 0.86f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = MotionTokens.ColorOsLuminousEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "scan-y",
        )
    } else {
        null
    }

    val boxShape = remember { RoundedCornerShape(16.dp) }
    val boxBg = remember(dark) {
        Brush.linearGradient(
            colors = if (dark) {
                listOf(Color(0xFF0A162E), Color(0xFF0F2145))
            } else {
                listOf(Color(0xFF102247), Color(0xFF173164))
            },
        )
    }

    Box(
        modifier = modifier
            .size(60.dp)
            .clip(boxShape)
            .background(boxBg)
            .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.36f), boxShape),
        contentAlignment = Alignment.Center,
    ) {
        if (connecting) {
            CircularProgressIndicator(
                strokeWidth = 2.4.dp,
                color = Color(0xFF7DD3FC),
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .padding(7.dp)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val cornerLen = w * 0.24f
                    val cornerStroke = 2.2.dp.toPx()
                    val cornerColor = Color(0xFF7DD3FC)
                    val pad = w * 0.20f
                    val cell = w * 0.24f
                    val qrStroke = Stroke(width = 1.6.dp.toPx())
                    val qrCorner = CornerRadius(2.dp.toPx())
                    val fg = Color(0xFFE0F2FE).copy(alpha = 0.88f)
                    val fgDim = fg.copy(alpha = 0.6f)
                    val dotR = 1.7.dp.toPx()
                    val rightX = w - pad - cell * 0.65f
                    val botY = h - pad - cell * 0.65f
                    val insetX = 2.dp.toPx()
                    val tailH = 10.dp.toPx()
                    val laserW = (w - insetX * 2f).coerceAtLeast(1f)
                    val laserTailBrush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xFF38BDF8).copy(alpha = 0.30f)),
                        startY = 0f,
                        endY = tailH,
                    )
                    val laserLineBrush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color(0xFFBAE6FD), Color(0xFFFFFFFF), Color(0xFFBAE6FD), Color.Transparent),
                        startX = insetX,
                        endX = w - insetX,
                    )
                    val laserLineStroke = 1.8.dp.toPx()

                    onDrawBehind {
                        // 四角 L 型取景框
                        drawLine(cornerColor, Offset(0f, 0f), Offset(cornerLen, 0f), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(0f, 0f), Offset(0f, cornerLen), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(w, 0f), Offset(w - cornerLen, 0f), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(w, 0f), Offset(w, cornerLen), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(0f, h), Offset(cornerLen, h), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(0f, h), Offset(0f, h - cornerLen), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(w, h), Offset(w - cornerLen, h), cornerStroke, StrokeCap.Round)
                        drawLine(cornerColor, Offset(w, h), Offset(w, h - cornerLen), cornerStroke, StrokeCap.Round)

                        if (!connecting) {
                            drawRoundRect(fg, Offset(pad, pad), Size(cell, cell), qrCorner, style = qrStroke)
                            drawRoundRect(fg, Offset(w - pad - cell, pad), Size(cell, cell), qrCorner, style = qrStroke)
                            drawRoundRect(fg, Offset(pad, h - pad - cell), Size(cell, cell), qrCorner, style = qrStroke)

                            drawCircle(fg, dotR, Offset(rightX, botY))
                            drawCircle(fgDim, dotR, Offset(rightX + cell * 0.48f, botY))
                            drawCircle(fg, dotR, Offset(rightX + cell * 0.48f, botY + cell * 0.48f))
                            drawCircle(fgDim, dotR, Offset(rightX, botY + cell * 0.48f))

                            val ly = h * (scanYState?.value ?: 0.50f)
                            clipRect {
                                withTransform({ translate(left = insetX, top = ly - tailH) }) {
                                    drawRect(
                                        brush = laserTailBrush,
                                        size = Size(laserW, tailH),
                                    )
                                }
                            }
                            drawLine(
                                brush = laserLineBrush,
                                start = Offset(insetX, ly),
                                end = Offset(w - insetX, ly),
                                strokeWidth = laserLineStroke,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                },
        )
    }
}

@Composable
internal fun Modifier.pairingGlassCard(
    shape: Shape,
    dark: Boolean,
    elevated: Boolean = false,
): Modifier {
    val base = if (dark) Color(0xFF111624) else Color.White
    val cardMod = this.liquidGlass(
        shape = shape,
        baseColor = base,
        dark = dark,
        shadowElevation = if (elevated) {
            if (dark) 12.dp else 7.dp
        } else {
            if (dark) 6.dp else 4.dp
        },
        surfaceAlpha = if (elevated) {
            if (dark) 0.72f else 0.84f
        } else {
            if (dark) 0.66f else 0.80f
        },
        liquidSurfaceAlpha = if (elevated) {
            if (dark) 0.54f else 0.68f
        } else {
            if (dark) 0.48f else 0.62f
        },
        blurRadius = if (dark) 18.dp else 16.dp,
        liquidBlurRadius = if (dark) 14.dp else 12.dp,
        enableLens = false,
        highlightAlpha = if (dark) 0.52f else 0.88f,
    )
    return if (elevated) {
        cardMod.drawWithCache {
            val topEdge = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.22f to Color(0xFF38BDF8).copy(alpha = if (dark) 0.68f else 0.52f),
                    0.50f to Color.White.copy(alpha = if (dark) 0.82f else 0.92f),
                    0.78f to Color(0xFF818CF8).copy(alpha = if (dark) 0.62f else 0.46f),
                    1.0f to Color.Transparent,
                ),
            )
            onDrawWithContent {
                drawContent()
                drawLine(
                    brush = topEdge,
                    start = Offset(size.width * 0.14f, 0.8.dp.toPx()),
                    end = Offset(size.width * 0.86f, 0.8.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    } else {
        cardMod
    }
}
