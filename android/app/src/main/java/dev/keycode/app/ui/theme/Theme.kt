package dev.keycode.app.ui.theme

import android.app.Activity
import android.os.Build
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.data.ThemePreset
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.LocalHakimiTokens
import dev.keycode.app.ui.components.LocalRetroLcdTokens
import dev.keycode.app.ui.components.LocalSkeuoTokens
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.applyHakimiPalette
import dev.keycode.app.ui.components.applyRetroLcdPalette
import dev.keycode.app.ui.components.applySkeuoPalette
import dev.keycode.app.ui.components.deriveHakimiTokens
import dev.keycode.app.ui.components.deriveRetroLcdTokens
import dev.keycode.app.ui.components.deriveSkeuoTokens

private fun buildKeyCodeTypography(fontFamily: FontFamily, weightOffset: Int = 0) = Typography(
    titleLarge = TextStyle(fontFamily = fontFamily, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = shiftFontWeight(FontWeight.SemiBold, weightOffset)),
    titleMedium = TextStyle(fontFamily = fontFamily, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = shiftFontWeight(FontWeight.SemiBold, weightOffset)),
    titleSmall = TextStyle(fontFamily = fontFamily, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset)),
    bodyLarge = TextStyle(fontFamily = fontFamily, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = shiftFontWeight(FontWeight.Normal, weightOffset)),
    bodyMedium = TextStyle(fontFamily = fontFamily, fontSize = 14.sp, lineHeight = 21.sp, fontWeight = shiftFontWeight(FontWeight.Normal, weightOffset)),
    bodySmall = TextStyle(fontFamily = fontFamily, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = shiftFontWeight(FontWeight.Normal, weightOffset)),
    labelLarge = TextStyle(fontFamily = fontFamily, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset)),
    labelMedium = TextStyle(fontFamily = fontFamily, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset)),
    labelSmall = TextStyle(fontFamily = fontFamily, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset)),
    headlineSmall = TextStyle(fontFamily = fontFamily, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = shiftFontWeight(FontWeight.SemiBold, weightOffset)),
)

private val KeyCodeShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
)

@Composable
fun KeyCodeTheme(
    themeMode: ThemeMode,
    themePreset: ThemePreset = ThemePreset.T3_CODE,
    uiMaterialStyle: UiMaterialStyle = UiMaterialStyle.RETRO_LCD,
    dynamicColors: Boolean,
    themeOptions: KeyCodeThemeOptions = KeyCodeThemeOptions.Default,
    fontConfig: KeyCodeFontConfig = KeyCodeFontConfig(),
    activeThemePack: ActiveThemePackState? = null,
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
    val useDynamic = themePreset == ThemePreset.MATERIAL_YOU && dynamicColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicScheme = if (useDynamic) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val basePalette = if (dynamicScheme != null) {
        dynamicPalette(dynamicScheme, isDark)
    } else {
        staticPalette(themePreset, isDark, customAccentArgb = themeOptions.customAccentArgb)
    }
    val packBlendedPalette = if (activeThemePack != null && activeThemePack.overrides.applyPalette) {
        applyThemePackPalette(basePalette, activeThemePack.pack.manifest, isDark)
    } else {
        basePalette
    }
    val customizedPalette = applyThemeCustomization(packBlendedPalette, themeOptions, isDark)
    val hasActivePackPalette = activeThemePack != null && activeThemePack.overrides.applyPalette
    val useClassicRetro = uiMaterialStyle == UiMaterialStyle.RETRO_LCD &&
        themePreset == ThemePreset.T3_CODE &&
        !themeOptions.hasAdvancedOverrides &&
        !hasActivePackPalette
    val useClassicBraun = uiMaterialStyle == UiMaterialStyle.SKEUOMORPHIC &&
        (themePreset == ThemePreset.BRAUN_STUDIO || themePreset == ThemePreset.T3_CODE) &&
        !themeOptions.hasAdvancedOverrides &&
        !hasActivePackPalette
    val useClassicHakimi = uiMaterialStyle == UiMaterialStyle.ANIME_HAKIMI &&
        (themePreset == ThemePreset.HAKIMI_GEMINI || themePreset == ThemePreset.T3_CODE) &&
        !themeOptions.hasAdvancedOverrides &&
        !hasActivePackPalette
    val palette = when (uiMaterialStyle) {
        UiMaterialStyle.RETRO_LCD ->
            applyRetroLcdPalette(customizedPalette, isDark, useClassicRetroPalette = useClassicRetro)
        UiMaterialStyle.SKEUOMORPHIC ->
            applySkeuoPalette(customizedPalette, isDark, useClassicBraun = useClassicBraun)
        UiMaterialStyle.ANIME_HAKIMI ->
            applyHakimiPalette(customizedPalette, isDark, useClassicHakimi = useClassicHakimi)
        UiMaterialStyle.LIQUID_GLASS -> customizedPalette
    }
    val retroTokens = deriveRetroLcdTokens(
        palette = palette,
        dark = isDark,
        useClassicRetroPalette = useClassicRetro,
    )
    val skeuoTokens = deriveSkeuoTokens(
        palette = palette,
        dark = isDark,
        useClassicBraun = useClassicBraun,
    )
    val hakimiTokens = deriveHakimiTokens(
        palette = palette,
        dark = isDark,
        useClassicHakimi = useClassicHakimi,
    )
    val scheme = if (dynamicScheme != null && !themeOptions.hasAdvancedOverrides && !useClassicRetro && !useClassicBraun && !useClassicHakimi) {
        dynamicScheme
    } else if (isDark) {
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
    val typography = androidx.compose.runtime.remember(uiFontFamily, fontConfig.fontWeightOffset) {
        buildKeyCodeTypography(uiFontFamily, fontConfig.fontWeightOffset)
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

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalKeyCodePalette provides palette,
        LocalRetroLcdTokens provides retroTokens,
        LocalSkeuoTokens provides skeuoTokens,
        LocalHakimiTokens provides hakimiTokens,
        LocalCodeFontFamily provides codeFontFamily,
        LocalFontWeightOffset provides fontConfig.fontWeightOffset,
        LocalUiMaterialStyle provides uiMaterialStyle,
        LocalActiveThemePack provides activeThemePack,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = KeyCodeShapes,
            content = content,
        )
    }
}
