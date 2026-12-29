package dev.keycode.app.ui.theme

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.keycode.app.data.ThemeMode

private fun buildKeyCodeTypography(
    fontFamily: FontFamily,
    weightOffset: Int = 0,
    lineHeightMultiplier: Float = 1.0f,
    letterSpacingEm: Float = 0f,
): Typography {
    val lh = lineHeightMultiplier.coerceIn(0.90f, 1.25f)
    val ls: TextUnit = if (kotlin.math.abs(letterSpacingEm) < 0.001f) {
        TextUnit.Unspecified
    } else {
        letterSpacingEm.coerceIn(-0.02f, 0.08f).em
    }
    fun style(sizeSp: Float, lineSp: Float, baseWeight: FontWeight) = TextStyle(
        fontFamily = fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = (lineSp * lh).sp,
        fontWeight = shiftFontWeight(baseWeight, weightOffset),
        letterSpacing = ls,
    )
    return Typography(
        displayLarge = style(57f, 64f, FontWeight.Normal),
        displayMedium = style(45f, 52f, FontWeight.Normal),
        displaySmall = style(36f, 44f, FontWeight.SemiBold),
        headlineLarge = style(30f, 38f, FontWeight.SemiBold),
        headlineMedium = style(26f, 34f, FontWeight.SemiBold),
        headlineSmall = style(23f, 30f, FontWeight.SemiBold),
        titleLarge = style(20f, 27f, FontWeight.SemiBold),
        titleMedium = style(16f, 22f, FontWeight.SemiBold),
        titleSmall = style(14f, 20f, FontWeight.Medium),
        bodyLarge = style(15f, 23f, FontWeight.Normal),
        bodyMedium = style(14f, 21f, FontWeight.Normal),
        bodySmall = style(12f, 18f, FontWeight.Normal),
        labelLarge = style(13f, 18f, FontWeight.Medium),
        labelMedium = style(12f, 16f, FontWeight.Medium),
        labelSmall = style(11f, 15f, FontWeight.Medium),
    )
}

private val KeyCodeShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
)

val LocalHapticFeedbackEnabled = staticCompositionLocalOf { true }

private object NoOpHapticFeedback : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/**
 * 推导柔和耐看的全局文本选区与复制光标配色：
 * - 手柄色在主题 accent 中混入少量前景色并微调不透明度，避免纯高亮圆球刺眼突兀；
 * - 选区底色克制通透（深色 0.22 / 浅色 0.18），替代 Material3 默认糊字的 0.40 实块。
 */
internal fun buildKeyCodeTextSelectionColors(
    palette: KeyCodePalette,
    isDark: Boolean,
): TextSelectionColors {
    val handle = lerp(
        palette.accent,
        palette.foreground,
        if (isDark) 0.16f else 0.10f,
    ).copy(alpha = 0.94f)
    val bgAlpha = if (isDark) 0.22f else 0.18f
    return TextSelectionColors(
        handleColor = handle,
        backgroundColor = palette.accent.copy(alpha = bgAlpha),
    )
}

@Composable
fun KeyCodeTheme(
    themeMode: ThemeMode,
    dynamicColors: Boolean,
    themeOptions: KeyCodeThemeOptions = KeyCodeThemeOptions.Default,
    fontConfig: KeyCodeFontConfig = KeyCodeFontConfig(),
    activeThemePack: ActiveThemePackState? = null,
    hapticFeedbackEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val context = LocalContext.current
    val packApplyPalette = activeThemePack != null && activeThemePack.overrides.applyPalette
    val useDynamicScheme =
        !packApplyPalette &&
            dynamicColors &&
            !themeOptions.hasCustomPresetOrSeeds(isDark) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicScheme = if (useDynamicScheme) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val palette = androidx.compose.runtime.remember(
        isDark,
        dynamicScheme,
        themeOptions,
        activeThemePack?.pack?.manifest,
        packApplyPalette,
    ) {
        val basePalette = when {
            dynamicScheme != null -> dynamicPalette(dynamicScheme, isDark)
            else -> resolveMinimalBasePalette(themeOptions, isDark)
        }
        val withPack = if (packApplyPalette && activeThemePack != null) {
            applyThemePackPalette(basePalette, activeThemePack.pack.manifest, isDark)
        } else {
            basePalette
        }
        // 子主题包接管色板且自带深色色板时，保留主题包原定明暗层级与壁纸色温（避免 OLED 纯黑把卡片压得比壁纸更暗）；
        // 其余情况照常叠加 OLED 纯黑、对比度增强与旧强调色覆盖。
        val packHasDarkPalette = activeThemePack?.pack?.manifest?.darkPalette?.hasAnyColor == true
        val effectiveOptions = resolveEffectiveThemeOptions(
            themeOptions = themeOptions,
            packApplyPalette = packApplyPalette,
            packHasDarkPalette = packHasDarkPalette,
            isDark = isDark,
        )
        if (effectiveOptions.hasAdvancedOverrides) {
            applyThemeCustomization(withPack, effectiveOptions, isDark)
        } else {
            withPack
        }
    }
    val scheme = androidx.compose.runtime.remember(palette, isDark) {
        if (isDark) {
            darkColorScheme(
                primary = palette.accent,
                onPrimary = palette.onAccent,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.onAccentSoft,
                secondary = palette.accent,
                onSecondary = palette.onAccent,
                secondaryContainer = palette.accentSoft,
                onSecondaryContainer = palette.onAccentSoft,
                background = palette.canvas,
                onBackground = palette.foreground,
                surface = palette.chrome,
                onSurface = palette.foreground,
                surfaceVariant = palette.cardAlt,
                onSurfaceVariant = palette.mutedText,
                surfaceContainer = palette.card,
                surfaceContainerLow = palette.chrome,
                surfaceContainerHigh = palette.cardAlt,
                surfaceContainerHighest = palette.groupedCard,
                outline = palette.border,
                outlineVariant = palette.separator,
                error = palette.danger,
                errorContainer = palette.dangerSoft,
                onErrorContainer = palette.onDangerSoft,
            )
        } else {
            lightColorScheme(
                primary = palette.accent,
                onPrimary = palette.onAccent,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.onAccentSoft,
                secondary = palette.accent,
                onSecondary = palette.onAccent,
                secondaryContainer = palette.accentSoft,
                onSecondaryContainer = palette.onAccentSoft,
                background = palette.canvas,
                onBackground = palette.foreground,
                surface = palette.chrome,
                onSurface = palette.foreground,
                surfaceVariant = palette.cardAlt,
                onSurfaceVariant = palette.mutedText,
                surfaceContainer = palette.card,
                surfaceContainerLow = palette.chrome,
                surfaceContainerHigh = palette.cardAlt,
                surfaceContainerHighest = palette.groupedCard,
                outline = palette.border,
                outlineVariant = palette.separator,
                error = palette.danger,
                errorContainer = palette.dangerSoft,
                onErrorContainer = palette.onDangerSoft,
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    val uiFontFamily = androidx.compose.runtime.remember(fontConfig, context) {
        KeyCodeFontManager.resolveUiFontFamily(fontConfig, context)
    }
    val codeFontFamily = androidx.compose.runtime.remember(fontConfig, context) {
        KeyCodeFontManager.resolveCodeFontFamily(fontConfig, context)
    }
    val typography = androidx.compose.runtime.remember(
        uiFontFamily,
        fontConfig.fontWeightOffset,
        fontConfig.lineHeightMultiplier,
        fontConfig.letterSpacingEm,
    ) {
        buildKeyCodeTypography(
            fontFamily = uiFontFamily,
            weightOffset = fontConfig.fontWeightOffset,
            lineHeightMultiplier = fontConfig.lineHeightMultiplier,
            letterSpacingEm = fontConfig.letterSpacingEm,
        )
    }

    val baseDensity = LocalDensity.current
    val effectiveScale = fontConfig.fontSizeScale.coerceIn(0.85f, 1.20f)
    val scaledDensity = androidx.compose.runtime.remember(baseDensity, effectiveScale) {
        if (kotlin.math.abs(effectiveScale - 1.0f) < 0.001f) {
            baseDensity
        } else {
            Density(
                density = baseDensity.density,
                fontScale = baseDensity.fontScale * effectiveScale,
            )
        }
    }

    val resolvedActiveThemePack = activeThemePack?.copy(isDark = isDark)
    val platformHaptic = LocalHapticFeedback.current
    val effectiveHaptic = if (hapticFeedbackEnabled) platformHaptic else NoOpHapticFeedback

    val selectionColors = androidx.compose.runtime.remember(palette, isDark) {
        buildKeyCodeTextSelectionColors(palette, isDark)
    }

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalKeyCodePalette provides palette,
        LocalCodeFontFamily provides codeFontFamily,
        LocalFontWeightOffset provides fontConfig.fontWeightOffset,
        LocalActiveThemePack provides resolvedActiveThemePack,
        LocalHapticFeedback provides effectiveHaptic,
        LocalHapticFeedbackEnabled provides hapticFeedbackEnabled,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = KeyCodeShapes,
        ) {
            // 必须包在 MaterialTheme 内部，防止其自带的 rememberTextSelectionColors(0.40 alpha) 覆盖我们的选区配色。
            CompositionLocalProvider(
                LocalTextSelectionColors provides selectionColors,
                content = content,
            )
        }
    }
}
