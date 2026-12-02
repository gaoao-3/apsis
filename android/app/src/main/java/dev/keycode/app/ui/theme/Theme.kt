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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.data.ThemePreset

private fun buildKeyCodeTypography(fontFamily: FontFamily) = Typography(
    titleLarge = TextStyle(fontFamily = fontFamily, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = fontFamily, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = fontFamily, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontFamily = fontFamily, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontFamily = fontFamily, fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontFamily = fontFamily, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontFamily = fontFamily, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = fontFamily, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontFamily = fontFamily, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
    headlineSmall = TextStyle(fontFamily = fontFamily, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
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
    dynamicColors: Boolean,
    themeOptions: KeyCodeThemeOptions = KeyCodeThemeOptions.Default,
    fontConfig: KeyCodeFontConfig = KeyCodeFontConfig(),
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
    val palette = applyThemeCustomization(basePalette, themeOptions, isDark)
    val scheme = if (dynamicScheme != null && !themeOptions.hasAdvancedOverrides) {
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

    val uiFontFamily = androidx.compose.runtime.remember(fontConfig) {
        KeyCodeFontManager.resolveUiFontFamily(fontConfig)
    }
    val codeFontFamily = androidx.compose.runtime.remember(fontConfig) {
        KeyCodeFontManager.resolveCodeFontFamily(fontConfig)
    }
    val typography = androidx.compose.runtime.remember(uiFontFamily) {
        buildKeyCodeTypography(uiFontFamily)
    }

    CompositionLocalProvider(
        LocalKeyCodePalette provides palette,
        LocalCodeFontFamily provides codeFontFamily,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = KeyCodeShapes,
            content = content,
        )
    }
}
