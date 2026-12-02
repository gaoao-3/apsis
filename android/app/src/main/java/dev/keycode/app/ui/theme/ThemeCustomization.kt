package dev.keycode.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import java.util.Locale

@Immutable
data class KeyCodeThemeOptions(
    val customAccentArgb: Long = DEFAULT_CUSTOM_ACCENT_ARGB,
    val accentOverrideArgb: Long? = null,
    val surfaceTintArgb: Long? = null,
    val surfaceTintStrength: Float = DEFAULT_SURFACE_TINT_STRENGTH,
    val contrastBoost: Float = 0f,
    val oledPureBlack: Boolean = false,
) {
    val hasAdvancedOverrides: Boolean
        get() = accentOverrideArgb != null || surfaceTintArgb != null || contrastBoost > 0.01f || oledPureBlack

    companion object {
        const val DEFAULT_CUSTOM_ACCENT_ARGB: Long = 0xFF346BF1L
        const val DEFAULT_SURFACE_TINT_STRENGTH: Float = 0.22f
        val Default = KeyCodeThemeOptions()
    }
}

val CURATED_ACCENT_SWATCHES: List<Pair<String, Long>> = listOf(
    "钴蓝" to 0xFF346BF1L,
    "狐狸橙" to 0xFFE86A2CL,
    "翠绿" to 0xFF10B981L,
    "樱粉" to 0xFFEC4899L,
    "鸢尾紫" to 0xFF8B5CF6L,
    "琥珀金" to 0xFFF59E0BL,
    "海青" to 0xFF06B6D4L,
    "绯红" to 0xFFEF4444L,
)

val CURATED_SURFACE_TINTS: List<Pair<String, Long?>> = listOf(
    "无染色" to null,
    "暖纸" to 0xFFD9C3A3L,
    "冷石" to 0xFF7B93B8L,
    "苔绿" to 0xFF6B9E87L,
    "暮紫" to 0xFF8E7CB8L,
    "玫瑰" to 0xFFC27A94L,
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

fun generateCustomPalette(seedArgb: Long, isDark: Boolean): KeyCodePalette {
    val seed = Color(seedArgb)
    val onAccent = if (seed.luminance() > 0.52f) Color(0xFF121214) else Color.White
    return if (isDark) {
        val canvas = lerp(Color(0xFF0A0A0D), seed, 0.05f)
        val surface = lerp(Color(0xFF121216), seed, 0.07f)
        val raised = lerp(Color(0xFF181920), seed, 0.09f)
        val grouped = lerp(Color(0xFF1D1F27), seed, 0.10f)
        val border = lerp(Color(0xFF2B2D38), seed, 0.16f)
        val accent = lerp(seed, Color.White, 0.12f)
        val accentSoft = lerp(surface, seed, 0.24f)
        val userBubble = lerp(raised, seed, 0.28f)
        KeyCodePalette(
            canvas = canvas,
            chrome = canvas,
            card = surface,
            cardAlt = raised,
            groupedCard = grouped,
            composer = raised,
            border = border,
            separator = border.copy(alpha = 0.62f),
            foreground = Color(0xFFF6F7FA),
            secondaryText = Color(0xFFA7ABB8),
            mutedText = Color(0xFF8E93A2),
            accent = accent,
            onAccent = if (accent.luminance() > 0.52f) Color(0xFF121214) else Color.White,
            accentSoft = accentSoft,
            onAccentSoft = Color(0xFFF6F7FA),
            prominentAction = Color(0xFFF6F7FA),
            onProminentAction = canvas,
            userBubble = userBubble,
            userBubbleText = Color(0xFFF8F9FC),
            codeBackground = lerp(canvas, Color(0xFF14151C), 0.7f),
            codeText = Color(0xFFF6F7FA),
            success = Color(0xFF4ADE80),
            warning = Color(0xFFFFB900),
            danger = Color(0xFFFF6467),
            dangerSoft = Color(0xFF331418),
            onDangerSoft = Color(0xFFFF6467),
        )
    } else {
        val canvas = lerp(Color(0xFFFCFCFD), seed, 0.03f)
        val surface = Color.White
        val raised = lerp(Color(0xFFF5F6F8), seed, 0.05f)
        val grouped = lerp(Color(0xFFF1F2F6), seed, 0.06f)
        val border = lerp(Color(0xFFE2E4EA), seed, 0.12f)
        val accentSoft = lerp(Color.White, seed, 0.14f)
        val userBubble = lerp(Color.White, seed, 0.18f)
        KeyCodePalette(
            canvas = canvas,
            chrome = canvas,
            card = surface,
            cardAlt = raised,
            groupedCard = grouped,
            composer = raised,
            border = border,
            separator = border.copy(alpha = 0.65f),
            foreground = Color(0xFF1E2026),
            secondaryText = Color(0xFF5D6170),
            mutedText = Color(0xFF6B7080),
            accent = seed,
            onAccent = onAccent,
            accentSoft = accentSoft,
            onAccentSoft = Color(0xFF181A20),
            prominentAction = Color(0xFF1E2026),
            onProminentAction = canvas,
            userBubble = userBubble,
            userBubbleText = Color(0xFF1E2026),
            codeBackground = lerp(Color(0xFFF7F8FA), seed, 0.03f),
            codeText = Color(0xFF1E2026),
            success = Color(0xFF15803D),
            warning = Color(0xFFBB4D00),
            danger = Color(0xFFC10007),
            dangerSoft = Color(0xFFFCEBEC),
            onDangerSoft = Color(0xFFC10007),
        )
    }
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

    // 2. 表面染色
    options.surfaceTintArgb?.let { tintArgb ->
        val strength = options.surfaceTintStrength.coerceIn(0f, 1f)
        if (strength > 0.01f) {
            val tint = Color(tintArgb)
            val canvasFactor = strength * if (isDark) 0.16f else 0.11f
            val cardFactor = strength * if (isDark) 0.20f else 0.14f
            result = result.copy(
                canvas = lerp(result.canvas, tint, canvasFactor),
                chrome = lerp(result.chrome, tint, canvasFactor),
                card = lerp(result.card, tint, cardFactor),
                cardAlt = lerp(result.cardAlt, tint, cardFactor),
                groupedCard = lerp(result.groupedCard, tint, cardFactor),
                composer = lerp(result.composer, tint, cardFactor),
            )
        }
    }

    // 3. OLED 纯黑模式（仅深色态生效）
    if (isDark && options.oledPureBlack) {
        result = result.copy(
            canvas = Color.Black,
            chrome = Color.Black,
            card = Color(0xFF0A0A0C),
            cardAlt = Color(0xFF121215),
            groupedCard = Color(0xFF101013),
            composer = Color(0xFF111114),
            codeBackground = Color(0xFF08080A),
        )
    }

    // 4. 对比度增强
    val boost = options.contrastBoost.coerceIn(0f, 1f)
    if (boost > 0.01f) {
        val targetInk = if (isDark) Color.White else Color.Black
        val borderTarget = if (isDark) Color(0xFF6B7280) else Color(0xFF71717A)
        result = result.copy(
            foreground = lerp(result.foreground, targetInk, boost * 0.55f),
            secondaryText = lerp(result.secondaryText, targetInk, boost * 0.45f),
            mutedText = lerp(result.mutedText, targetInk, boost * 0.40f),
            border = lerp(result.border, borderTarget, boost * 0.65f),
            separator = lerp(result.separator, borderTarget, boost * 0.55f),
        )
    }

    return result
}
