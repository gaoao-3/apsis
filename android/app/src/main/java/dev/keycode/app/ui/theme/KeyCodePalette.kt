package dev.keycode.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class KeyCodePalette(
    val canvas: Color,
    val chrome: Color,
    val card: Color,
    val cardAlt: Color,
    val groupedCard: Color,
    val composer: Color,
    val border: Color,
    val separator: Color,
    val foreground: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val prominentAction: Color,
    val onProminentAction: Color,
    val userBubble: Color,
    val userBubbleText: Color,
    val codeBackground: Color,
    val codeText: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val dangerSoft: Color,
    val onDangerSoft: Color,
    /** 7 阶语义表面梯队（Onyx 简约系统 v2，全部提供兼容默认值，零破坏旧调用点）。 */
    val frame: Color = canvas,
    val shell: Color = chrome,
    val well: Color = cardAlt,
    val raised: Color = composer,
    val selected: Color = cardAlt,
    val keySurface: Color = card,
    val placeholderText: Color = mutedText.copy(alpha = 0.72f),
    val hairline: Color = border,
)

val LocalKeyCodePalette = staticCompositionLocalOf<KeyCodePalette> {
    error("ApsisTheme has not been applied")
}

private val DefaultLightPreset = MINIMAL_LIGHT_PRESETS.first()
private val DefaultDarkPreset = MINIMAL_DARK_PRESETS.first()

private val T3CodeLight = deriveMinimalPalette(
    background = Color(DefaultLightPreset.backgroundArgb),
    foreground = Color(DefaultLightPreset.foregroundArgb),
    primary = Color(DefaultLightPreset.primaryArgb),
    isDark = false,
    enhancedContrast = false,
)

private val T3CodeDark = deriveMinimalPalette(
    background = Color(DefaultDarkPreset.backgroundArgb),
    foreground = Color(DefaultDarkPreset.foregroundArgb),
    primary = Color(DefaultDarkPreset.primaryArgb),
    isDark = true,
    enhancedContrast = false,
)

fun defaultPalette(dark: Boolean): KeyCodePalette = if (dark) T3CodeDark else T3CodeLight

fun dynamicPalette(scheme: ColorScheme, dark: Boolean): KeyCodePalette {
    val bg = scheme.background
    val fg = scheme.onSurface
    val base = deriveMinimalPalette(
        background = bg,
        foreground = fg,
        primary = scheme.primary,
        isDark = dark,
        enhancedContrast = false,
    )
    return base.copy(
        chrome = scheme.surface,
        shell = scheme.surface,
        card = scheme.surfaceContainer,
        cardAlt = scheme.surfaceContainerHigh,
        groupedCard = scheme.surfaceContainer,
        composer = scheme.surfaceContainerHigh,
        raised = scheme.surfaceContainerHigh,
        accent = scheme.primary,
        onAccent = scheme.onPrimary,
        accentSoft = scheme.primaryContainer,
        onAccentSoft = scheme.onPrimaryContainer,
        userBubble = scheme.secondaryContainer,
        userBubbleText = scheme.onSecondaryContainer,
        codeBackground = scheme.surfaceContainerLow,
        danger = scheme.error,
        dangerSoft = scheme.errorContainer,
        onDangerSoft = scheme.onErrorContainer,
    )
}
