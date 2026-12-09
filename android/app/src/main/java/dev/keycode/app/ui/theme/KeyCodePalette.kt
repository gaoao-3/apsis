package dev.keycode.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.keycode.app.data.ThemePreset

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
)

val LocalKeyCodePalette = staticCompositionLocalOf<KeyCodePalette> {
    error("KeyCodeTheme has not been applied")
}

private fun palette(
    canvas: Color,
    surface: Color,
    raised: Color,
    border: Color,
    text: Color,
    secondaryText: Color,
    mutedText: Color,
    accent: Color,
    onAccent: Color,
    accentSoft: Color,
    onAccentSoft: Color,
    userBubble: Color,
    userBubbleText: Color,
    codeBackground: Color,
    success: Color,
    warning: Color,
    danger: Color,
    dangerSoft: Color,
    groupedCard: Color = surface,
    composer: Color = raised,
    separator: Color = border.copy(alpha = 0.58f),
) = KeyCodePalette(
    canvas = canvas,
    chrome = canvas,
    card = surface,
    cardAlt = raised,
    groupedCard = groupedCard,
    composer = composer,
    border = border,
    separator = separator,
    foreground = text,
    secondaryText = secondaryText,
    mutedText = mutedText,
    accent = accent,
    onAccent = onAccent,
    accentSoft = accentSoft,
    onAccentSoft = onAccentSoft,
    prominentAction = text,
    onProminentAction = canvas,
    userBubble = userBubble,
    userBubbleText = userBubbleText,
    codeBackground = codeBackground,
    codeText = text,
    success = success,
    warning = warning,
    danger = danger,
    dangerSoft = dangerSoft,
    onDangerSoft = danger,
)

private val T3CodeLight = palette(
    canvas = Color(0xFFF8FAFF),
    surface = Color(0xFFEEF3FA),
    raised = Color(0xFFE3EBF6),
    groupedCard = Color(0xFFEEF3FA),
    composer = Color(0xFFFFFFFF),
    border = Color(0x18001D35),
    separator = Color(0x10001D35),
    text = Color(0xFF1F1F1F),
    secondaryText = Color(0xFF444746),
    mutedText = Color(0xFF747775),
    accent = Color(0xFF1A73E8),
    onAccent = Color.White,
    accentSoft = Color(0xFFD3E3FD),
    onAccentSoft = Color(0xFF041E49),
    userBubble = Color(0xFFE9EEF6),
    userBubbleText = Color(0xFF1F1F1F),
    codeBackground = Color(0xFFF0F4F9),
    success = Color(0xFF188038),
    warning = Color(0xFFB06000),
    danger = Color(0xFFD93025),
    dangerSoft = Color(0x1AD93025),
)

private val T3CodeDark = palette(
    canvas = Color(0xFF131314),
    surface = Color(0xFF1E1F20),
    raised = Color(0xFF282A2C),
    groupedCard = Color(0xFF1E1F20),
    composer = Color(0xFF1E1F20),
    border = Color(0x1EFFFFFF),
    separator = Color(0x12FFFFFF),
    text = Color(0xFFE3E3E3),
    secondaryText = Color(0xFFC4C7C5),
    mutedText = Color(0xFF8E918F),
    accent = Color(0xFFA8C7FA),
    onAccent = Color(0xFF062E6F),
    accentSoft = Color(0xFF004A77),
    onAccentSoft = Color(0xFFC2E7FF),
    userBubble = Color(0xFF282A2C),
    userBubbleText = Color(0xFFE3E3E3),
    codeBackground = Color(0xFF18191B),
    success = Color(0xFF81C995),
    warning = Color(0xFFFDD663),
    danger = Color(0xFFF28B82),
    dangerSoft = Color(0x28F28B82),
)

private val T3ChatLight = palette(
    canvas = Color(0xFFFDF7FD), surface = Color(0xFFFAF3FB), raised = Color(0xFFFDFAFD),
    border = Color(0xFFEEE1ED), text = Color(0xFF501854), secondaryText = Color(0xFFAC1668),
    mutedText = Color(0xFF8D1255), accent = Color(0xFFDB2777), onAccent = Color.White,
    accentSoft = Color(0xFFF1C4E6), onAccentSoft = Color(0xFF77347C),
    userBubble = Color(0xFFF7DEF2), userBubbleText = Color(0xFF492C61),
    codeBackground = Color(0xFFF5ECF9), success = Color(0xFF15803D),
    warning = Color(0xFFB05109), danger = Color(0xFF9D174D), dangerSoft = Color(0xFFFDE4F1),
)

private val T3ChatDark = palette(
    canvas = Color(0xFF1F1A24), surface = Color(0xFF29232D), raised = Color(0xFF2C2631),
    border = Color(0xFF27242C), text = Color(0xFFF9F8FB), secondaryText = Color(0xFFE7D0DD),
    mutedText = Color(0xFFB9A8B7), accent = Color(0xFFFF70B5), onAccent = Color(0xFF3B0B28),
    accentSoft = Color(0xFF362D3D), onAccentSoft = Color(0xFFD4C7E1),
    userBubble = Color(0xFF2B2431), userBubbleText = Color(0xFFF2EBFA),
    codeBackground = Color(0xFF1F1A24), success = Color(0xFF4ADE80),
    warning = Color(0xFFFBBF24), danger = Color(0xFFFBD0E8), dangerSoft = Color(0xFF331A2B),
)

private val GroveLight = palette(
    canvas = Color(0xFFF3F7F4), surface = Color(0xFFF3F7F4), raised = Color(0xFFECEFED),
    border = Color(0xFFCBD5D1), text = Color(0xFF241523), secondaryText = Color(0xFF746C73),
    mutedText = Color(0xFF6E696F), accent = Color(0xFF1B7D50), onAccent = Color(0xFFFFFAFF),
    accentSoft = Color(0xFFE2EDE7), onAccentSoft = Color(0xFF241523),
    userBubble = Color(0xFFCCE1D7), userBubbleText = Color(0xFF241523),
    codeBackground = Color(0xFFEEF1EF), success = Color(0xFF15803D),
    warning = Color(0xFFB64A00), danger = Color(0xFFC10007), dangerSoft = Color(0xFFF4E7E5),
)

private val GroveDark = palette(
    canvas = Color(0xFF1B2821), surface = Color(0xFF1B2821), raised = Color(0xFF36413C),
    border = Color(0xFF415F4F), text = Color(0xFFFFFAFF), secondaryText = Color(0xFF919595),
    mutedText = Color(0xFF9DA5A2), accent = Color(0xFF69D69A), onAccent = Color(0xFF241523),
    accentSoft = Color(0xFF2A4B39), onAccentSoft = Color(0xFFFFFAFF),
    userBubble = Color(0xFF37664D), userBubbleText = Color(0xFFFFFAFF),
    codeBackground = Color(0xFF28342E), success = Color(0xFF69D69A),
    warning = Color(0xFFFFB900), danger = Color(0xFFFF6668), dangerSoft = Color(0xFF3F2C28),
)

private val OceanLight = palette(
    canvas = Color(0xFFF5F7F8), surface = Color(0xFFF5F7F8), raised = Color(0xFFEDEFF1),
    border = Color(0xFFCDD4DC), text = Color(0xFF241523), secondaryText = Color(0xFF746C75),
    mutedText = Color(0xFF6F6873), accent = Color(0xFF2672AF), onAccent = Color(0xFFFFFAFF),
    accentSoft = Color(0xFFE4ECF2), onAccentSoft = Color(0xFF241523),
    userBubble = Color(0xFFD0DFEB), userBubbleText = Color(0xFF241523),
    codeBackground = Color(0xFFF0F1F3), success = Color(0xFF0F766E),
    warning = Color(0xFFB74B00), danger = Color(0xFFC10007), dangerSoft = Color(0xFFF5E6E9),
)

private val OceanDark = palette(
    canvas = Color(0xFF17212B), surface = Color(0xFF17212B), raised = Color(0xFF333B45),
    border = Color(0xFF405567), text = Color(0xFFFFFAFF), secondaryText = Color(0xFF8D8F97),
    mutedText = Color(0xFF969CA6), accent = Color(0xFF70B9EE), onAccent = Color(0xFF241523),
    accentSoft = Color(0xFF293F52), onAccentSoft = Color(0xFFFFFAFF),
    userBubble = Color(0xFF375871), userBubbleText = Color(0xFFFFFAFF),
    codeBackground = Color(0xFF252E38), success = Color(0xFF5BD0D6),
    warning = Color(0xFFFFB900), danger = Color(0xFFFF6467), dangerSoft = Color(0xFF3C2630),
)

private val EmberLight = palette(
    canvas = Color(0xFFF9F7F5), surface = Color(0xFFF9F7F5), raised = Color(0xFFF1EFEE),
    border = Color(0xFFDDD2CE), text = Color(0xFF241523), secondaryText = Color(0xFF766C74),
    mutedText = Color(0xFF74686F), accent = Color(0xFFAE552A), onAccent = Color(0xFFFFFAFF),
    accentSoft = Color(0xFFF3EAE5), onAccentSoft = Color(0xFF241523),
    userBubble = Color(0xFFEBDAD1), userBubbleText = Color(0xFF241523),
    codeBackground = Color(0xFFF3F1F0), success = Color(0xFF15803D),
    warning = Color(0xFFB84B00), danger = Color(0xFFC10007), dangerSoft = Color(0xFFF9E7E6),
)

private val EmberDark = palette(
    canvas = Color(0xFF291E1A), surface = Color(0xFF291E1A), raised = Color(0xFF433835),
    border = Color(0xFF664C3F), text = Color(0xFFFFFAFF), secondaryText = Color(0xFF968E8F),
    mutedText = Color(0xFFA59996), accent = Color(0xFFF09A64), onAccent = Color(0xFF241523),
    accentSoft = Color(0xFF513728), onAccentSoft = Color(0xFFFFFAFF),
    userBubble = Color(0xFF704B34), userBubbleText = Color(0xFFFFFAFF),
    codeBackground = Color(0xFF362B27), success = Color(0xFF4ADE80),
    warning = Color(0xFFFFB900), danger = Color(0xFFFF6467), dangerSoft = Color(0xFF4A2321),
)

private val IrisLight = palette(
    canvas = Color(0xFFF8F7F9), surface = Color(0xFFF8F7F9), raised = Color(0xFFF0EFF2),
    border = Color(0xFFD6D1DE), text = Color(0xFF241523), secondaryText = Color(0xFF766C76),
    mutedText = Color(0xFF726874), accent = Color(0xFF7253B9), onAccent = Color(0xFFFFFAFF),
    accentSoft = Color(0xFFEDEAF4), onAccentSoft = Color(0xFF241523),
    userBubble = Color(0xFFE0D9EE), userBubbleText = Color(0xFF241523),
    codeBackground = Color(0xFFF2F1F4), success = Color(0xFF15803D),
    warning = Color(0xFFB84B00), danger = Color(0xFFC10007), dangerSoft = Color(0xFFF8E6EA),
)

private val IrisDark = palette(
    canvas = Color(0xFF1D1929), surface = Color(0xFF1D1929), raised = Color(0xFF383443),
    border = Color(0xFF4D4366), text = Color(0xFFFFFAFF), secondaryText = Color(0xFF8E8A95),
    mutedText = Color(0xFF9690A1), accent = Color(0xFF9D7DF2), onAccent = Color(0xFF241523),
    accentSoft = Color(0xFF362D51), onAccentSoft = Color(0xFFFFFAFF),
    userBubble = Color(0xFF4B3D72), userBubbleText = Color(0xFFFFFAFF),
    codeBackground = Color(0xFF2A2736), success = Color(0xFF4ADE80),
    warning = Color(0xFFFFB900), danger = Color(0xFFFF6467), dangerSoft = Color(0xFF40202E),
)

private val BraunStudioLight = palette(
    canvas = Color(0xFFE6E3DC),
    surface = Color(0xFFF3F1EC),
    raised = Color(0xFFFAF9F5),
    groupedCard = Color(0xFFF0EEE8),
    composer = Color(0xFFEBE8E1),
    border = Color(0xFFBCB7AC),
    separator = Color(0xFFCFCAC0),
    text = Color(0xFF1D1E1C),
    secondaryText = Color(0xFF4F4E49),
    mutedText = Color(0xFF7A7870),
    accent = Color(0xFFE5530A),
    onAccent = Color.White,
    accentSoft = Color(0xFFF8E0D2),
    onAccentSoft = Color(0xFF7B2800),
    userBubble = Color(0xFFEEECE6),
    userBubbleText = Color(0xFF1D1E1C),
    codeBackground = Color(0xFFDDD9D0),
    success = Color(0xFF2B7A4B),
    warning = Color(0xFFC26A08),
    danger = Color(0xFFC9342B),
    dangerSoft = Color(0xFFF7DCD9),
)

private val BraunStudioDark = palette(
    canvas = Color(0xFF18191C),
    surface = Color(0xFF232529),
    raised = Color(0xFF2C2F35),
    groupedCard = Color(0xFF212327),
    composer = Color(0xFF202226),
    border = Color(0xFF3E424A),
    separator = Color(0xFF2F3239),
    text = Color(0xFFECEAE4),
    secondaryText = Color(0xFFB5B2AA),
    mutedText = Color(0xFF83817B),
    accent = Color(0xFFFF6D2B),
    onAccent = Color(0xFF1A0A00),
    accentSoft = Color(0xFF432417),
    onAccentSoft = Color(0xFFFFC5A8),
    userBubble = Color(0xFF2B2E34),
    userBubbleText = Color(0xFFF0EEE8),
    codeBackground = Color(0xFF131417),
    success = Color(0xFF56C987),
    warning = Color(0xFFF4B740),
    danger = Color(0xFFFF6B63),
    dangerSoft = Color(0xFF432120),
)

private val GraphiteProLight = palette(
    canvas = Color(0xFFE3E7EC),
    surface = Color(0xFFF1F4F7),
    raised = Color(0xFFF8FAFC),
    groupedCard = Color(0xFFEEF2F6),
    composer = Color(0xFFE8ECF1),
    border = Color(0xFFB3BCC8),
    separator = Color(0xFFC8D0DA),
    text = Color(0xFF171C24),
    secondaryText = Color(0xFF46505E),
    mutedText = Color(0xFF6F7B8B),
    accent = Color(0xFF1D5FD6),
    onAccent = Color.White,
    accentSoft = Color(0xFFD6E4FA),
    onAccentSoft = Color(0xFF0B2A66),
    userBubble = Color(0xFFEAEEF4),
    userBubbleText = Color(0xFF171C24),
    codeBackground = Color(0xFFD9DFE7),
    success = Color(0xFF1B7A5A),
    warning = Color(0xFFB8670A),
    danger = Color(0xFFC83232),
    dangerSoft = Color(0xFFF6DADA),
)

private val GraphiteProDark = palette(
    canvas = Color(0xFF13161B),
    surface = Color(0xFF1D222A),
    raised = Color(0xFF262C36),
    groupedCard = Color(0xFF1B2027),
    composer = Color(0xFF1A1F26),
    border = Color(0xFF394252),
    separator = Color(0xFF2A313D),
    text = Color(0xFFE7ECF2),
    secondaryText = Color(0xFFA9B4C2),
    mutedText = Color(0xFF798596),
    accent = Color(0xFF5CB2FF),
    onAccent = Color(0xFF041C36),
    accentSoft = Color(0xFF1A3656),
    onAccentSoft = Color(0xFFC6E4FF),
    userBubble = Color(0xFF252C37),
    userBubbleText = Color(0xFFEDF2F8),
    codeBackground = Color(0xFF0E1116),
    success = Color(0xFF4ED19C),
    warning = Color(0xFFF5BC4B),
    danger = Color(0xFFFF6D75),
    dangerSoft = Color(0xFF401E24),
)

private val HakimiGeminiLight = palette(
    canvas = Color(0xFFF4F5FC),
    surface = Color(0xFFFFFFFF),
    raised = Color(0xFFECEEFF),
    groupedCard = Color(0xFFF7F7FE),
    composer = Color(0xFFFFFFFF),
    border = Color(0xFFC9C4EA),
    separator = Color(0xFFE4E2F6),
    text = Color(0xFF1E1F42),
    secondaryText = Color(0xFF4F517D),
    mutedText = Color(0xFF7D7FA8),
    accent = Color(0xFF5D6DF5),
    onAccent = Color.White,
    accentSoft = Color(0xFFE7E9FF),
    onAccentSoft = Color(0xFF282B6B),
    userBubble = Color(0xFFE9EBFF),
    userBubbleText = Color(0xFF1F2046),
    codeBackground = Color(0xFFEEEFFD),
    success = Color(0xFF219E7A),
    warning = Color(0xFFE5A024),
    danger = Color(0xFFE0286C),
    dangerSoft = Color(0xFFFFE4EE),
)

private val HakimiGeminiDark = palette(
    canvas = Color(0xFF121328),
    surface = Color(0xFF1C1D3B),
    raised = Color(0xFF26284F),
    groupedCard = Color(0xFF181934),
    composer = Color(0xFF1A1B38),
    border = Color(0xFF4D4F8C),
    separator = Color(0xFF2F315E),
    text = Color(0xFFF3F4FF),
    secondaryText = Color(0xFFC2C4EA),
    mutedText = Color(0xFF888BB8),
    accent = Color(0xFF8392FF),
    onAccent = Color(0xFF121433),
    accentSoft = Color(0xFF2B2E63),
    onAccentSoft = Color(0xFFE1E4FF),
    userBubble = Color(0xFF2A2B5C),
    userBubbleText = Color(0xFFF5F6FF),
    codeBackground = Color(0xFF0D0E1F),
    success = Color(0xFF5CE2B8),
    warning = Color(0xFFFFCA55),
    danger = Color(0xFFFF5C97),
    dangerSoft = Color(0xFF461D36),
)

fun staticPalette(
    preset: ThemePreset,
    dark: Boolean,
    customAccentArgb: Long = KeyCodeThemeOptions.DEFAULT_CUSTOM_ACCENT_ARGB,
): KeyCodePalette = when (preset) {
    ThemePreset.T3_CODE -> if (dark) T3CodeDark else T3CodeLight
    ThemePreset.BRAUN_STUDIO -> if (dark) BraunStudioDark else BraunStudioLight
    ThemePreset.GRAPHITE_PRO -> if (dark) GraphiteProDark else GraphiteProLight
    ThemePreset.HAKIMI_GEMINI -> if (dark) HakimiGeminiDark else HakimiGeminiLight
    ThemePreset.T3_CHAT -> if (dark) T3ChatDark else T3ChatLight
    ThemePreset.GROVE -> if (dark) GroveDark else GroveLight
    ThemePreset.OCEAN -> if (dark) OceanDark else OceanLight
    ThemePreset.EMBER -> if (dark) EmberDark else EmberLight
    ThemePreset.IRIS -> if (dark) IrisDark else IrisLight
    ThemePreset.MATERIAL_YOU -> if (dark) T3CodeDark else T3CodeLight
    ThemePreset.CUSTOM -> generateCustomPalette(customAccentArgb, dark)
}

fun dynamicPalette(scheme: ColorScheme, dark: Boolean): KeyCodePalette = KeyCodePalette(
    canvas = scheme.background,
    chrome = scheme.surface,
    card = scheme.surfaceContainer,
    cardAlt = scheme.surfaceContainerHigh,
    groupedCard = scheme.surfaceContainerHigh,
    composer = scheme.surfaceContainerHigh,
    border = scheme.outlineVariant,
    separator = scheme.outlineVariant.copy(alpha = 0.58f),
    foreground = scheme.onSurface,
    secondaryText = scheme.onSurfaceVariant,
    mutedText = scheme.onSurfaceVariant,
    accent = scheme.primary,
    onAccent = scheme.onPrimary,
    accentSoft = scheme.primaryContainer,
    onAccentSoft = scheme.onPrimaryContainer,
    prominentAction = scheme.onSurface,
    onProminentAction = scheme.surface,
    userBubble = scheme.secondaryContainer,
    userBubbleText = scheme.onSecondaryContainer,
    codeBackground = scheme.surfaceContainerLow,
    codeText = scheme.onSurface,
    success = if (dark) Color(0xFF4ADE80) else Color(0xFF15803D),
    warning = if (dark) Color(0xFFFFB900) else Color(0xFFB45309),
    danger = scheme.error,
    dangerSoft = scheme.errorContainer,
    onDangerSoft = scheme.onErrorContainer,
)

fun themePreviewColors(preset: ThemePreset): List<Color> {
    val dark = staticPalette(preset, true)
    val light = staticPalette(preset, false)
    return listOf(dark.canvas, light.accent, light.userBubble)
}
