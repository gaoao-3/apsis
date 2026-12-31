package dev.keycode.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import java.util.Locale

@Immutable
data class KeyCodeThemeOptions(
    val accentOverrideArgb: Long? = null,
    val contrastBoost: Float = 0f,
    val oledPureBlack: Boolean = false,
    val darkPresetId: String = DEFAULT_DARK_PRESET_ID,
    val lightPresetId: String = DEFAULT_LIGHT_PRESET_ID,
    val darkSeeds: ThemeColorSeeds = ThemeColorSeeds.Empty,
    val lightSeeds: ThemeColorSeeds = ThemeColorSeeds.Empty,
) {
    val hasAdvancedOverrides: Boolean
        get() = accentOverrideArgb != null || contrastBoost > 0.01f || oledPureBlack

    fun hasCustomPresetOrSeeds(isDark: Boolean): Boolean =
        if (isDark) {
            darkPresetId != DEFAULT_DARK_PRESET_ID || darkSeeds.hasAny
        } else {
            lightPresetId != DEFAULT_LIGHT_PRESET_ID || lightSeeds.hasAny
        }

    companion object {
        val Default = KeyCodeThemeOptions()
    }
}

/**
 * 解析最终叠加到色板上的高级覆写选项：
 * - 当子主题包接管色板且自身提供深色配色（`darkPalette`）时，深色态保留主题包原定底色与壁纸层级，
 *   不再用硬编码 `#101014` OLED 纯黑反向压暗卡片导致卡片比壁纸更黑；
 * - 未启用主题包色板，或主题包无深色色板（深色态回退基础色板）时，仍正常应用 `oledPureBlack`。
 */
fun resolveEffectiveThemeOptions(
    themeOptions: KeyCodeThemeOptions,
    packApplyPalette: Boolean,
    packHasDarkPalette: Boolean,
    isDark: Boolean,
): KeyCodeThemeOptions = if (packApplyPalette) {
    KeyCodeThemeOptions(
        contrastBoost = themeOptions.contrastBoost,
        oledPureBlack = themeOptions.oledPureBlack && !(isDark && packHasDarkPalette),
    )
} else {
    val activeSeeds = if (isDark) themeOptions.darkSeeds else themeOptions.lightSeeds
    KeyCodeThemeOptions(
        accentOverrideArgb = if (activeSeeds.primaryArgb != null) null else themeOptions.accentOverrideArgb,
        contrastBoost = themeOptions.contrastBoost,
        oledPureBlack = themeOptions.oledPureBlack,
    )
}

val CURATED_ACCENT_SWATCHES: List<Pair<String, Long>> = listOf(
    "赤陶" to 0xFFE07D4BL,
    "朱砂" to 0xFFB84E1DL,
    "钴蓝" to 0xFF346BF1L,
    "翠绿" to 0xFF10B981L,
    "樱粉" to 0xFFEC4899L,
    "鸢尾紫" to 0xFF8B5CF6L,
    "琥珀金" to 0xFFF59E0BL,
    "海青" to 0xFF06B6D4L,
    "绯红" to 0xFFEF4444L,
)

fun parseHexColor(raw: String): Long? {
    val cleaned = raw.trim().removePrefix("#").uppercase(Locale.US)
    val hex = when (cleaned.length) {
        6 -> "FF$cleaned"
        8 -> cleaned
        else -> return null
    }
    return hex.toLongOrNull(16)
}

fun formatHexColor(argb: Long): String {
    val rgb = argb and 0x00FFFFFFL
    return String.format(Locale.US, "#%06X", rgb)
}

fun applyThemeCustomization(
    base: KeyCodePalette,
    options: KeyCodeThemeOptions,
    isDark: Boolean,
): KeyCodePalette {
    var result = base

    // 1. 强调色覆盖
    options.accentOverrideArgb?.let { overrideArgb ->
        val accent = Color(overrideArgb)
        val onAccent = if (accent.luminance() > 0.52f) Color(0xFF121214) else Color.White
        val accentSoft = lerp(result.card, accent, if (isDark) 0.24f else 0.15f)
        val userBubble = lerp(result.cardAlt, accent, if (isDark) 0.25f else 0.16f)
        result = result.copy(
            accent = accent,
            onAccent = onAccent,
            accentSoft = accentSoft,
            userBubble = userBubble,
        )
    }

    // 2. OLED 纯黑模式（仅深色态生效，同时顺滑压暗 7 阶表面）
    if (isDark && options.oledPureBlack) {
        result = result.copy(
            canvas = Color.Black,
            chrome = Color.Black,
            frame = Color(0xFF08080A),
            shell = Color(0xFF0B0B0E),
            well = Color(0xFF0E0E12),
            card = Color(0xFF101014),
            cardAlt = Color(0xFF15151A),
            groupedCard = Color(0xFF101014),
            composer = Color(0xFF121217),
            raised = Color(0xFF14141A),
            selected = Color(0xFF1B1B22),
            keySurface = Color(0xFF212228),
            codeBackground = Color(0xFF0A0A0D),
        )
    }

    // 4. 对比度增强
    val boost = options.contrastBoost.coerceIn(0f, 1f)
    if (boost > 0.01f) {
        val targetInk = if (isDark) Color.White else Color.Black
        val borderTarget = if (isDark) Color(0xFF6B7280) else Color(0xFF71717A)
        val nextBorder = lerp(result.border, borderTarget, boost * 0.65f)
        result = result.copy(
            foreground = lerp(result.foreground, targetInk, boost * 0.55f),
            secondaryText = lerp(result.secondaryText, targetInk, boost * 0.45f),
            mutedText = lerp(result.mutedText, targetInk, boost * 0.40f),
            placeholderText = lerp(result.placeholderText, targetInk, boost * 0.32f),
            border = nextBorder,
            hairline = nextBorder,
            separator = lerp(result.separator, borderTarget, boost * 0.55f),
        )
    }

    return result
}
