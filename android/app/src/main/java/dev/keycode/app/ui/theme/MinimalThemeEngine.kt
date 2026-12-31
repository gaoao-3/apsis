package dev.keycode.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

/**
 * 三色种子覆盖（对齐 agy web Onyx 主题系统：背景 / 前景 / 强调色）。
 * 任一字段为 null 时沿用当前预设对应色值。
 */
@Immutable
data class ThemeColorSeeds(
    val backgroundArgb: Long? = null,
    val foregroundArgb: Long? = null,
    val primaryArgb: Long? = null,
) {
    val hasAny: Boolean
        get() = backgroundArgb != null || foregroundArgb != null || primaryArgb != null

    companion object {
        val Empty = ThemeColorSeeds()
    }
}

@Immutable
data class MinimalThemePreset(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val backgroundArgb: Long,
    val foregroundArgb: Long,
    val primaryArgb: Long,
)

const val DEFAULT_DARK_PRESET_ID = "default-dark"
const val DEFAULT_LIGHT_PRESET_ID = "default-light"

/**
 * 深色精选预设（命名与色基对齐 agy web Onyx 预设集）。
 */
val MINIMAL_DARK_PRESETS: List<MinimalThemePreset> = listOf(
    MinimalThemePreset(
        id = DEFAULT_DARK_PRESET_ID,
        name = "精工墨纸 · 暗",
        isDark = true,
        backgroundArgb = 0xFF0E0F12L,
        foregroundArgb = 0xFFEEECE8L,
        primaryArgb = 0xFFE07D4BL,
    ),
    MinimalThemePreset(
        id = "vesper",
        name = "Vesper",
        isDark = true,
        backgroundArgb = 0xFF101010L,
        foregroundArgb = 0xFFFFFFFFL,
        primaryArgb = 0xFFFFC799L,
    ),
    MinimalThemePreset(
        id = "tokyo-night",
        name = "Tokyo Night",
        isDark = true,
        backgroundArgb = 0xFF16161EL,
        foregroundArgb = 0xFFC0CAF5L,
        primaryArgb = 0xFF7AA2F7L,
    ),
    MinimalThemePreset(
        id = "catppuccin-mocha",
        name = "Catppuccin",
        isDark = true,
        backgroundArgb = 0xFF1E1E2EL,
        foregroundArgb = 0xFFCDD6F4L,
        primaryArgb = 0xFF89B4FAL,
    ),
    MinimalThemePreset(
        id = "nord",
        name = "Nord",
        isDark = true,
        backgroundArgb = 0xFF242933L,
        foregroundArgb = 0xFFECEFF4L,
        primaryArgb = 0xFF88C0D0L,
    ),
    MinimalThemePreset(
        id = "everforest-dark",
        name = "Everforest",
        isDark = true,
        backgroundArgb = 0xFF272E33L,
        foregroundArgb = 0xFFD3C6AAL,
        primaryArgb = 0xFFA7C080L,
    ),
    MinimalThemePreset(
        id = "gruvbox-dark",
        name = "Gruvbox Material",
        isDark = true,
        backgroundArgb = 0xFF1D2021L,
        foregroundArgb = 0xFFEBDBB2L,
        primaryArgb = 0xFFD79921L,
    ),
    MinimalThemePreset(
        id = "one-dark-pro",
        name = "One Dark Pro",
        isDark = true,
        backgroundArgb = 0xFF1E2127L,
        foregroundArgb = 0xFFABB2BFL,
        primaryArgb = 0xFF61AFEFL,
    ),
    MinimalThemePreset(
        id = "dracula",
        name = "Dracula",
        isDark = true,
        backgroundArgb = 0xFF1E1F29L,
        foregroundArgb = 0xFFF8F8F2L,
        primaryArgb = 0xFFBD93F9L,
    ),
    MinimalThemePreset(
        id = "solarized-dark",
        name = "Solarized Dark",
        isDark = true,
        backgroundArgb = 0xFF002B36L,
        foregroundArgb = 0xFFEEE8D5L,
        primaryArgb = 0xFF268BD2L,
    ),
)

/**
 * 浅色精选预设（命名与色基对齐 agy web 浅色预设集 + 素纸 Paper）。
 */
val MINIMAL_LIGHT_PRESETS: List<MinimalThemePreset> = listOf(
    MinimalThemePreset(
        id = DEFAULT_LIGHT_PRESET_ID,
        name = "精工墨纸 · 宣",
        isDark = false,
        backgroundArgb = 0xFFF6F4EFL,
        foregroundArgb = 0xFF171614L,
        primaryArgb = 0xFFB84E1DL,
    ),
    MinimalThemePreset(
        id = "paper",
        name = "素纸 Paper",
        isDark = false,
        backgroundArgb = 0xFFFAF8F5L,
        foregroundArgb = 0xFF1C1917L,
        primaryArgb = 0xFFB45309L,
    ),
    MinimalThemePreset(
        id = "catppuccin-latte",
        name = "Catppuccin",
        isDark = false,
        backgroundArgb = 0xFFEFF1F5L,
        foregroundArgb = 0xFF4C4F69L,
        primaryArgb = 0xFF1E66F5L,
    ),
    MinimalThemePreset(
        id = "one-light",
        name = "One Light",
        isDark = false,
        backgroundArgb = 0xFFFAFAFAL,
        foregroundArgb = 0xFF383A42L,
        primaryArgb = 0xFF4078F2L,
    ),
    MinimalThemePreset(
        id = "everforest-light",
        name = "Everforest",
        isDark = false,
        backgroundArgb = 0xFFFDF6E3L,
        foregroundArgb = 0xFF5C6A72L,
        primaryArgb = 0xFF8DA101L,
    ),
    MinimalThemePreset(
        id = "solarized-light",
        name = "Solarized Light",
        isDark = false,
        backgroundArgb = 0xFFFDF6E3L,
        foregroundArgb = 0xFF586E75L,
        primaryArgb = 0xFF268BD2L,
    ),
)

fun findMinimalThemePreset(presetId: String?, isDark: Boolean): MinimalThemePreset {
    val list = if (isDark) MINIMAL_DARK_PRESETS else MINIMAL_LIGHT_PRESETS
    if (presetId.isNullOrBlank()) return list.first()
    return list.firstOrNull { it.id.equals(presetId, ignoreCase = true) } ?: list.first()
}

fun minimalPresetsFor(isDark: Boolean): List<MinimalThemePreset> =
    if (isDark) MINIMAL_DARK_PRESETS else MINIMAL_LIGHT_PRESETS

/**
 * 常用背景/前景/强调色快捷色卡（供外观页三色种子拾色弹窗单手点选）。
 */
val CURATED_DARK_BG_SWATCHES: List<Pair<String, Long>> = listOf(
    "暖炭" to 0xFF0E0F12L,
    "曜石" to 0xFF070708L,
    "纯黑" to 0xFF000000L,
    "碳墨" to 0xFF101010L,
    "夜蓝" to 0xFF16161EL,
    "摩卡" to 0xFF1E1E2EL,
    "北境" to 0xFF242933L,
    "森暮" to 0xFF272E33L,
    "深海" to 0xFF002B36L,
)

val CURATED_LIGHT_BG_SWATCHES: List<Pair<String, Long>> = listOf(
    "宣石" to 0xFFF6F4EFL,
    "纯白" to 0xFFFFFFFFL,
    "素纸" to 0xFFFAF8F5L,
    "云灰" to 0xFFFAFAFAL,
    "拿铁" to 0xFFEFF1F5L,
    "羊皮" to 0xFFFDF6E3L,
    "薄荷" to 0xFFF2F7F4L,
)

val CURATED_FG_SWATCHES_DARK: List<Pair<String, Long>> = listOf(
    "象牙" to 0xFFEEECE8L,
    "纯白" to 0xFFFFFFFFL,
    "柔银" to 0xFFE3E3E6L,
    "星蓝" to 0xFFC0CAF5L,
    "暖沙" to 0xFFEBDBB2L,
    "浅苔" to 0xFFD3C6AAL,
    "雪白" to 0xFFECEFF4L,
)

val CURATED_FG_SWATCHES_LIGHT: List<Pair<String, Long>> = listOf(
    "松烟" to 0xFF171614L,
    "墨黑" to 0xFF0A0A0CL,
    "深炭" to 0xFF1C1917L,
    "石墨" to 0xFF383A42L,
    "靛灰" to 0xFF4C4F69L,
    "青石" to 0xFF5C6A72L,
    "海墨" to 0xFF073642L,
)

/**
 * 严格对齐 agy web Onyx 引擎（CCc）的三色种子派生函数：
 * 给定 (background, foreground, primary, isDark, enhancedContrast)，
 * 确定性推导出 7 阶语义表面梯队、4 阶文字、发丝线边框与 WCAG 安全前景。
 */
fun deriveMinimalPalette(
    background: Color,
    foreground: Color,
    primary: Color,
    isDark: Boolean,
    enhancedContrast: Boolean = false,
): KeyCodePalette {
    val white = Color.White
    val darkInk = Color(0xFF0A0A0C)

    val canvas = background
    val frame = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.030f else 0.024f)
    } else {
        lerp(canvas, darkInk, if (enhancedContrast) 0.048f else 0.024f)
    }
    val shell = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.046f else 0.040f)
    } else {
        lerp(canvas, darkInk, if (enhancedContrast) 0.048f else 0.020f)
    }
    val well = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.046f else 0.040f)
    } else {
        lerp(canvas, darkInk, if (enhancedContrast) 0.075f else 0.055f)
    }
    val card = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.066f else 0.048f)
    } else {
        lerp(white, canvas, 0.30f)
    }
    val raised = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.070f else 0.056f)
    } else {
        lerp(white, canvas, 0.25f)
    }
    val selected = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.110f else 0.096f)
    } else {
        lerp(shell, foreground, if (enhancedContrast) 0.100f else 0.065f)
    }
    val keySurface = if (isDark) {
        lerp(canvas, white, if (enhancedContrast) 0.130f else 0.114f)
    } else {
        lerp(white, canvas, 0.15f)
    }

    val safeFg = ensureMinimalContrast(foreground, card, minRatio = 7.0f, fallbackDark = white, fallbackLight = darkInk, isDark = isDark)
    val secondaryText = lerp(canvas, safeFg, if (isDark) (if (enhancedContrast) 0.91f else 0.73f) else (if (enhancedContrast) 0.88f else 0.78f))
    val mutedText = lerp(canvas, safeFg, if (isDark) (if (enhancedContrast) 0.65f else 0.51f) else (if (enhancedContrast) 0.70f else 0.57f))
    val placeholderText = lerp(canvas, safeFg, if (isDark) (if (enhancedContrast) 0.52f else 0.37f) else (if (enhancedContrast) 0.57f else 0.45f))

    val borderAlpha = if (enhancedContrast) 0.11f else 0.06f
    val border = (if (isDark) white else darkInk).copy(alpha = borderAlpha)
    val separator = (if (isDark) white else darkInk).copy(alpha = if (enhancedContrast) 0.12f else 0.07f)

    val accent = ensureMinimalContrast(primary, card, minRatio = 3.2f, fallbackDark = white, fallbackLight = darkInk, isDark = isDark)
    val onAccent = if (minimalContrastRatio(white, accent) >= minimalContrastRatio(darkInk, accent)) white else darkInk
    val accentSoft = lerp(card, accent, if (isDark) 0.20f else 0.12f)
    val onAccentSoft = ensureMinimalContrast(safeFg, accentSoft, minRatio = 4.5f, fallbackDark = white, fallbackLight = darkInk, isDark = isDark)

    // 用户气泡在选中阶柔和混入少量强调色，保持整屏克制同时提升与 AI 正文的扫读区分度
    val userBubble = lerp(selected, accent, if (isDark) 0.11f else 0.08f)
    val userBubbleText = ensureMinimalContrast(safeFg, userBubble, minRatio = 7.0f, fallbackDark = white, fallbackLight = darkInk, isDark = isDark)
    val codeBackground = if (isDark) lerp(canvas, white, 0.035f) else lerp(canvas, darkInk, 0.035f)

    val success = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val warning = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val danger = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val dangerSoft = danger.copy(alpha = if (isDark) 0.16f else 0.10f)

    return KeyCodePalette(
        canvas = canvas,
        chrome = shell,
        card = card,
        cardAlt = raised,
        groupedCard = card,
        composer = raised,
        border = border,
        separator = separator,
        foreground = safeFg,
        secondaryText = secondaryText,
        mutedText = mutedText,
        accent = accent,
        onAccent = onAccent,
        accentSoft = accentSoft,
        onAccentSoft = onAccentSoft,
        prominentAction = safeFg,
        onProminentAction = canvas,
        userBubble = userBubble,
        userBubbleText = userBubbleText,
        codeBackground = codeBackground,
        codeText = safeFg,
        success = success,
        warning = warning,
        danger = danger,
        dangerSoft = dangerSoft,
        onDangerSoft = danger,
        frame = frame,
        shell = shell,
        well = well,
        raised = raised,
        selected = selected,
        keySurface = keySurface,
        placeholderText = placeholderText,
        hairline = border,
    )
}

fun resolveMinimalBasePalette(
    options: KeyCodeThemeOptions,
    isDark: Boolean,
): KeyCodePalette {
    val presetId = if (isDark) options.darkPresetId else options.lightPresetId
    val preset = findMinimalThemePreset(presetId, isDark)
    val seeds = if (isDark) options.darkSeeds else options.lightSeeds

    val bg = Color(seeds.backgroundArgb ?: preset.backgroundArgb)
    val fg = Color(seeds.foregroundArgb ?: preset.foregroundArgb)
    val primary = Color(seeds.primaryArgb ?: options.accentOverrideArgb ?: preset.primaryArgb)
    val enhanced = options.contrastBoost >= 0.45f

    return deriveMinimalPalette(
        background = bg,
        foreground = fg,
        primary = primary,
        isDark = isDark,
        enhancedContrast = enhanced,
    )
}

internal fun minimalContrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun ensureMinimalContrast(
    candidate: Color,
    surface: Color,
    minRatio: Float,
    fallbackDark: Color,
    fallbackLight: Color,
    isDark: Boolean,
): Color {
    if (minimalContrastRatio(candidate, surface) >= minRatio) return candidate
    val target = if (isDark) fallbackDark else fallbackLight
    for (step in 1..10) {
        val mixed = lerp(candidate, target, step * 0.1f)
        if (minimalContrastRatio(mixed, surface) >= minRatio) return mixed
    }
    return target
}
