package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

/** 宿主机项目 Favicon 鉴权加载上下文（由主壳层统一注入，避免层层透传凭证）。 */
@Immutable
data class ProjectFaviconAuth(
    val baseUrl: String,
    val accessToken: String,
)

val LocalProjectFaviconAuth = compositionLocalOf<ProjectFaviconAuth?> { null }

/** 项目彩色双字母徽标规格（按项目路径稳定哈希，供抽屉树与选项目菜单统一复用）。 */
@Immutable
data class ProjectBadgeSpec(
    val monogram: String,
    val toneIndex: Int,
)

private val PROJECT_WORD_SPLIT_RE = Regex("""[\s\-_./\\]+""")

private fun isCjkCodePoint(cp: Int): Boolean =
    (cp in 0x4E00..0x9FFF) ||
        (cp in 0x3400..0x4DBF) ||
        (cp in 0x3040..0x30FF) ||
        (cp in 0xAC00..0xD7AF)

private fun fnv1a32(input: String): Int {
    var hash = 0x811c9dc5.toInt()
    for (ch in input) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return hash
}

/**
 * 纯函数推导项目双字母缩写与稳定色板索引：
 * - 中文/日文/韩文项目取首个表意字符（清晰不挤字）；
 * - 多词英文/数字（如 `my-app`、`t3_code`）取前两词首字符大写（`MA`、`TC`）；
 * - 单词英文/数字（如 `keycode`、`t3code`、`hina`）取前 2 个字母数字大写（`KE`、`T3`、`HI`）。
 */
fun resolveProjectBadgeSpec(
    name: String,
    rootPath: String = "",
    paletteCount: Int = PROJECT_BADGE_TONES.size,
): ProjectBadgeSpec {
    val cleanName = name.trim().ifBlank {
        rootPath.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
    }
    val monogram = if (cleanName.isEmpty()) {
        "PR"
    } else {
        val firstCp = cleanName.codePointAt(0)
        if (isCjkCodePoint(firstCp)) {
            String(Character.toChars(firstCp))
        } else {
            val words = cleanName.split(PROJECT_WORD_SPLIT_RE).filter { it.isNotEmpty() }
            val fromWords = if (words.size >= 2) {
                val c1 = words[0].firstOrNull { it.isLetterOrDigit() }
                val c2 = words[1].firstOrNull { it.isLetterOrDigit() }
                if (c1 != null && c2 != null) "${c1.uppercaseChar()}${c2.uppercaseChar()}" else null
            } else {
                null
            }
            if (fromWords != null) {
                fromWords
            } else {
                val alnum = cleanName.filter { it.isLetterOrDigit() }
                val base = if (alnum.length >= 2) alnum.take(2) else cleanName.take(2)
                base.uppercase(Locale.US)
            }
        }
    }
    val seed = rootPath.trim().ifBlank { cleanName }.lowercase(Locale.US)
    val safeCount = paletteCount.coerceAtLeast(1)
    val toneIndex = (fnv1a32(seed).toLong() and 0xFFFFFFFFL).mod(safeCount.toLong()).toInt()
    return ProjectBadgeSpec(monogram = monogram, toneIndex = toneIndex)
}

private data class ProjectBadgeTone(
    val darkBg: Color,
    val darkFg: Color,
    val lightBg: Color,
    val lightFg: Color,
)

private val PROJECT_BADGE_TONES = listOf(
    // Cobalt Blue
    ProjectBadgeTone(Color(0xFF1D4ED8), Color(0xFFDBEAFE), Color(0xFFDBEAFE), Color(0xFF1E40AF)),
    // Warm Amber
    ProjectBadgeTone(Color(0xFFB45309), Color(0xFFFEF3C7), Color(0xFFFEF3C7), Color(0xFF92400E)),
    // Emerald
    ProjectBadgeTone(Color(0xFF047857), Color(0xFFD1FAE5), Color(0xFFD1FAE5), Color(0xFF065F46)),
    // Violet
    ProjectBadgeTone(Color(0xFF6D28D9), Color(0xFFEDE9FE), Color(0xFFEDE9FE), Color(0xFF5B21B6)),
    // Rose
    ProjectBadgeTone(Color(0xFFBE123C), Color(0xFFFFE4E6), Color(0xFFFFE4E6), Color(0xFF9F1239)),
    // Teal
    ProjectBadgeTone(Color(0xFF0F766E), Color(0xFFCCFBF1), Color(0xFFCCFBF1), Color(0xFF115E59)),
    // Indigo
    ProjectBadgeTone(Color(0xFF4338CA), Color(0xFFE0E7FF), Color(0xFFE0E7FF), Color(0xFF3730A3)),
    // Terracotta / Coral
    ProjectBadgeTone(Color(0xFFC2410C), Color(0xFFFFEDD5), Color(0xFFFFEDD5), Color(0xFF9A3412)),
)

/**
 * 项目视觉徽标（Wave P1-A/P1-B）：
 * - 当宿主机声明 `hasFavicon = true` 且已连接时，通过 Coil 3 带 Bearer 鉴权加载真实项目 Favicon（支持 PNG/WebP/SVG）；
 * - 无 Favicon、加载中或解码失败时无缝展示稳定哈希彩色双字母徽标，零空白闪烁。
 */
@Composable
fun ProjectAvatarBadge(
    name: String,
    rootPath: String = "",
    size: Dp = 18.dp,
    emphasize: Boolean = false,
    projectId: String? = null,
    hasFavicon: Boolean = false,
    faviconUrl: String? = null,
    authToken: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val localAuth = LocalProjectFaviconAuth.current
    val isDark = palette.canvas.luminance() < 0.18f
    val spec = remember(name, rootPath) { resolveProjectBadgeSpec(name = name, rootPath = rootPath) }
    val tone = PROJECT_BADGE_TONES[spec.toneIndex % PROJECT_BADGE_TONES.size]
    val bgColor = if (isDark) tone.darkBg.copy(alpha = 0.42f) else tone.lightBg
    val fgColor = if (isDark) tone.darkFg else tone.lightFg
    val borderColor = if (emphasize) {
        palette.accent.copy(alpha = 0.80f)
    } else if (isDark) {
        tone.darkFg.copy(alpha = 0.24f)
    } else {
        tone.lightFg.copy(alpha = 0.18f)
    }
    val corner = (size * 0.30f).coerceAtLeast(4.dp)
    val shape = RoundedCornerShape(corner)
    val fontSizeSp = when {
        spec.monogram.length == 1 -> (size.value * 0.56f).coerceIn(8.5f, 15f)
        else -> (size.value * 0.46f).coerceIn(7.5f, 13f)
    }

    val effectiveUrl = remember(faviconUrl, projectId, hasFavicon, localAuth?.baseUrl) {
        when {
            !faviconUrl.isNullOrBlank() -> faviconUrl
            hasFavicon && !projectId.isNullOrBlank() && !localAuth?.baseUrl.isNullOrBlank() ->
                "${localAuth!!.baseUrl.trimEnd('/')}/api/projects/$projectId/favicon"
            else -> null
        }
    }
    val effectiveToken = authToken ?: localAuth?.accessToken
    var faviconLoaded by remember(effectiveUrl) { mutableStateOf(false) }
    var faviconFailed by remember(effectiveUrl) { mutableStateOf(false) }
    val imageRequest = remember(effectiveUrl, effectiveToken) {
        effectiveUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .apply {
                    if (!effectiveToken.isNullOrBlank()) {
                        httpHeaders(
                            NetworkHeaders.Builder()
                                .set("Authorization", "Bearer $effectiveToken")
                                .build(),
                        )
                    }
                }
                .crossfade(140)
                .build()
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (faviconLoaded && !faviconFailed) Color.Transparent else bgColor)
            .border(if (emphasize) 1.dp else 0.65.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!faviconLoaded || faviconFailed) {
            Text(
                text = spec.monogram,
                color = fgColor,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 1f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (imageRequest != null && !faviconFailed) {
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { faviconLoaded = true },
                onError = { faviconFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
