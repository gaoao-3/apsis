package dev.keycode.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 子主题包渲染槽位：覆盖主界面、聊天页、侧滑栏、顶栏、用户气泡、底栏、扒栏挂件与 AI 头像共 8 大槽位。
 */
enum class ThemePackSlot(val key: String, val label: String, val fileName: String, val optional: Boolean = false) {
    HOME_BG("homeBg", "主界面壁纸", "home_bg.webp"),
    CHAT_BG("chatBg", "聊天页壁纸", "chat_bg.webp"),
    DRAWER_BG("drawerBg", "侧滑栏壁纸", "drawer_bg.webp"),
    TOPBAR_BG("topbarBg", "顶栏胶囊", "topbar_bg.webp", optional = true),
    USER_BUBBLE_BG("userBubbleBg", "用户气泡", "user_bubble_bg.webp", optional = true),
    COMPOSER_BG("composerBg", "底栏背景", "composer_bg.webp", optional = true),
    COMPOSER_PEEK("composerPeek", "扒栏挂件", "composer_peek.png", optional = true),
    AI_AVATAR("aiAvatar", "AI 头像", "ai_avatar.webp"),
}

/**
 * Apsis 原创布局骨架：控制聊天与主界面的空间密度、气泡形态与卡片呼吸感。
 */
enum class ThemePackLayoutArchetype(val key: String, val label: String, val subtitle: String) {
    FOLIO_STAGE("FOLIO_STAGE", "画卷承托", "顶部安全窗 + 温润折纸卡片"),
    ORBIT_FLOAT("ORBIT_FLOAT", "沉浸浮岛", "通透悬浮胶囊 + 宽阔顶窗"),
    ATELIER_RAIL("ATELIER_RAIL", "画室工作台", "紧凑高信息密度 + 强调边线"),
    ZEN_SCROLL("ZEN_SCROLL", "禅意文档流", "宽行距留白 + 极简无框阅读"),
    ;

    companion object {
        fun fromKey(raw: String?): ThemePackLayoutArchetype =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: FOLIO_STAGE
    }
}

@Immutable
data class ThemePackPaletteSpec(
    val canvasArgb: Long? = null,
    val cardArgb: Long? = null,
    val cardAltArgb: Long? = null,
    val fgArgb: Long? = null,
    val mutedArgb: Long? = null,
    val accentArgb: Long? = null,
    val accent2Argb: Long? = null,
    val accent3Argb: Long? = null,
    val userBgArgb: Long? = null,
    val userFgArgb: Long? = null,
    val borderArgb: Long? = null,
) {
    val hasAnyColor: Boolean
        get() = canvasArgb != null || accentArgb != null || cardArgb != null || fgArgb != null
}

@Immutable
data class ThemePackStageSpec(
    val topSafeDp: Int = 116,
    val cardAlpha: Float = 0.89f,
    val scrimAlpha: Float = 0.08f,
    val wallpaperAlign: String = "TOP",
)

@Immutable
data class ThemePackComposerSpec(
    val hintText: String = "",
    val cornerDp: Int = 28,
    val borderArgb: Long? = null,
    val bgAlpha: Float = 0.34f,
    val peekHeightDp: Int = 58,
)

@Immutable
data class ThemePackBubbleSpec(
    val cornerDp: Int = 18,
    val asymmetricTail: Boolean = true,
    val bgAlpha: Float = 0.42f,
    val borderArgb: Long? = null,
)

@Immutable
data class ThemePackCopySpec(
    val homeGreeting: String = "",
    val homeSubtitle: String = "",
    val drawerBrand: String = "",
)

@Immutable
data class ThemePackTypographySpec(
    val uiFontPreset: String = "",
    val fontWeightOffset: Int? = null,
)

@Immutable
data class ThemePackAssetsSpec(
    val homeBg: String? = null,
    val chatBg: String? = null,
    val drawerBg: String? = null,
    val topbarBg: String? = null,
    val userBubbleBg: String? = null,
    val composerBg: String? = null,
    val composerPeek: String? = null,
    val aiAvatar: String? = null,
    val aiAvatarAlt: String? = null,
    val uiFont: String? = null,
    val codeFont: String? = null,
) {
    val hasAnyAsset: Boolean
        get() = homeBg != null || chatBg != null || drawerBg != null ||
            topbarBg != null || userBubbleBg != null || composerBg != null ||
            composerPeek != null || aiAvatar != null || aiAvatarAlt != null

    fun allPaths(): List<String> = listOfNotNull(
        homeBg, chatBg, drawerBg, topbarBg, userBubbleBg,
        composerBg, composerPeek, aiAvatar, aiAvatarAlt, uiFont, codeFont,
    )
}

@Immutable
data class ThemePackManifest(
    val schemaVersion: Int = 3,
    val id: String,
    val name: String,
    val englishName: String = "",
    val author: String = "Local",
    val suggestedMode: ThemeMode? = null,
    val layoutArchetype: String = "FOLIO_STAGE",
    val materialStyle: String = "",
    val palette: ThemePackPaletteSpec = ThemePackPaletteSpec(),
    val darkPalette: ThemePackPaletteSpec = ThemePackPaletteSpec(),
    val stage: ThemePackStageSpec = ThemePackStageSpec(),
    val composer: ThemePackComposerSpec = ThemePackComposerSpec(),
    val darkComposerHint: String = "",
    val bubble: ThemePackBubbleSpec = ThemePackBubbleSpec(),
    val copy: ThemePackCopySpec = ThemePackCopySpec(),
    val darkCopy: ThemePackCopySpec = ThemePackCopySpec(),
    val typography: ThemePackTypographySpec = ThemePackTypographySpec(),
    val assets: ThemePackAssetsSpec = ThemePackAssetsSpec(),
    val darkAssets: ThemePackAssetsSpec = ThemePackAssetsSpec(),
) {
    val composerHint: String get() = composer.hintText
    val resolvedLayout: ThemePackLayoutArchetype get() = ThemePackLayoutArchetype.fromKey(layoutArchetype)
    val isDualMode: Boolean
        get() = suggestedMode == ThemeMode.SYSTEM || darkPalette.hasAnyColor || darkAssets.hasAnyAsset

    fun paletteFor(isDark: Boolean): ThemePackPaletteSpec =
        if (isDark && darkPalette.hasAnyColor) darkPalette else palette

    fun copyFor(isDark: Boolean): ThemePackCopySpec = if (isDark) {
        ThemePackCopySpec(
            homeGreeting = darkCopy.homeGreeting.ifBlank { copy.homeGreeting },
            homeSubtitle = darkCopy.homeSubtitle.ifBlank { copy.homeSubtitle },
            drawerBrand = darkCopy.drawerBrand.ifBlank { copy.drawerBrand },
        )
    } else {
        copy
    }

    fun composerHintFor(isDark: Boolean): String =
        if (isDark && darkComposerHint.isNotBlank()) darkComposerHint else composer.hintText
}

@Immutable
data class ResolvedThemePack(
    val manifest: ThemePackManifest,
    val isBuiltIn: Boolean,
    val homeBgModel: Any? = null,
    val chatBgModel: Any? = null,
    val drawerBgModel: Any? = null,
    val topbarBgModel: Any? = null,
    val userBubbleBgModel: Any? = null,
    val composerBgModel: Any? = null,
    val composerPeekModel: Any? = null,
    val aiAvatarModel: Any? = null,
    val aiAvatarAltModel: Any? = null,
    val darkHomeBgModel: Any? = null,
    val darkChatBgModel: Any? = null,
    val darkDrawerBgModel: Any? = null,
    val darkTopbarBgModel: Any? = null,
    val darkUserBubbleBgModel: Any? = null,
    val darkComposerBgModel: Any? = null,
    val darkComposerPeekModel: Any? = null,
    val darkAiAvatarModel: Any? = null,
    val darkAiAvatarAltModel: Any? = null,
    val uiFontFile: File? = null,
    val codeFontFile: File? = null,
    val installedDir: File? = null,
) {
    val id: String get() = manifest.id
    val hasAltAvatar: Boolean get() = aiAvatarAltModel != null || darkAiAvatarAltModel != null
    val isDualMode: Boolean
        get() = manifest.isDualMode ||
            darkHomeBgModel != null ||
            darkChatBgModel != null ||
            darkDrawerBgModel != null

    fun modelFor(slot: ThemePackSlot, useAltAvatar: Boolean = false, isDark: Boolean = false): Any? {
        if (isDark) {
            val darkPick = when (slot) {
                ThemePackSlot.HOME_BG -> darkHomeBgModel ?: darkChatBgModel
                ThemePackSlot.CHAT_BG -> darkChatBgModel ?: darkHomeBgModel
                ThemePackSlot.DRAWER_BG -> darkDrawerBgModel ?: darkChatBgModel ?: darkHomeBgModel
                ThemePackSlot.TOPBAR_BG -> darkTopbarBgModel
                ThemePackSlot.USER_BUBBLE_BG -> darkUserBubbleBgModel
                ThemePackSlot.COMPOSER_BG -> darkComposerBgModel
                ThemePackSlot.COMPOSER_PEEK -> darkComposerPeekModel
                ThemePackSlot.AI_AVATAR ->
                    if (useAltAvatar && darkAiAvatarAltModel != null) darkAiAvatarAltModel else darkAiAvatarModel
            }
            if (darkPick != null) return darkPick
        }
        return when (slot) {
            ThemePackSlot.HOME_BG -> homeBgModel ?: chatBgModel ?: darkHomeBgModel
            ThemePackSlot.CHAT_BG -> chatBgModel ?: homeBgModel ?: darkChatBgModel
            ThemePackSlot.DRAWER_BG -> drawerBgModel ?: chatBgModel ?: homeBgModel ?: darkDrawerBgModel
            ThemePackSlot.TOPBAR_BG -> topbarBgModel ?: darkTopbarBgModel
            ThemePackSlot.USER_BUBBLE_BG -> userBubbleBgModel ?: darkUserBubbleBgModel
            ThemePackSlot.COMPOSER_BG -> composerBgModel ?: darkComposerBgModel
            ThemePackSlot.COMPOSER_PEEK -> composerPeekModel ?: darkComposerPeekModel
            ThemePackSlot.AI_AVATAR ->
                if (useAltAvatar && aiAvatarAltModel != null) aiAvatarAltModel
                else aiAvatarModel ?: darkAiAvatarModel
        }
    }
}

@Immutable
data class ThemePackOverrides(
    val activePackId: String = "",
    val scrimAlpha: Float = 0.10f,
    val topSafeDp: Int = 116,
    val cardAlpha: Float = 0.90f,
    val bubbleCornerDp: Int = 18,
    val layoutOverride: String = "",
    val composerBgAlpha: Float = 0.34f,
    val showComposerPeek: Boolean = true,
    val useAltAvatar: Boolean = false,
    val applyPalette: Boolean = true,
    val applyTypography: Boolean = true,
)

@Immutable
data class ActiveThemePackState(
    val pack: ResolvedThemePack,
    val overrides: ThemePackOverrides,
    val isDark: Boolean = false,
) {
    val effectiveAvatarModel: Any?
        get() = pack.modelFor(ThemePackSlot.AI_AVATAR, useAltAvatar = overrides.useAltAvatar, isDark = isDark)

    val effectiveTopbarBgModel: Any?
        get() = pack.modelFor(ThemePackSlot.TOPBAR_BG, isDark = isDark)

    val effectiveUserBubbleBgModel: Any?
        get() = pack.modelFor(ThemePackSlot.USER_BUBBLE_BG, isDark = isDark)

    val effectiveComposerBgModel: Any?
        get() = pack.modelFor(ThemePackSlot.COMPOSER_BG, isDark = isDark)

    val effectiveComposerPeekModel: Any?
        get() = if (overrides.showComposerPeek) pack.modelFor(ThemePackSlot.COMPOSER_PEEK, isDark = isDark) else null

    val effectiveComposerHint: String?
        get() = pack.manifest.composerHintFor(isDark).takeIf { it.isNotBlank() }

    val effectiveHomeGreeting: String?
        get() = pack.manifest.copyFor(isDark).homeGreeting.takeIf { it.isNotBlank() }

    val effectiveHomeSubtitle: String?
        get() = pack.manifest.copyFor(isDark).homeSubtitle.takeIf { it.isNotBlank() }

    val effectiveDrawerBrand: String?
        get() = pack.manifest.copyFor(isDark).drawerBrand.takeIf { it.isNotBlank() }

    val effectiveLayout: ThemePackLayoutArchetype
        get() = if (overrides.layoutOverride.isNotBlank()) {
            ThemePackLayoutArchetype.fromKey(overrides.layoutOverride)
        } else {
            pack.manifest.resolvedLayout
        }

    val effectiveBubbleCornerDp: Int
        get() = overrides.bubbleCornerDp.coerceIn(6, 28)

    val effectiveComposerBgAlpha: Float
        get() = overrides.composerBgAlpha.coerceIn(0.08f, 0.85f)

    val effectiveScrimAlpha: Float
        get() = overrides.scrimAlpha.coerceIn(0f, 0.50f)

    val effectiveTopSafeDp: Int
        get() = overrides.topSafeDp.coerceIn(0, 220)

    val effectiveCardAlpha: Float
        get() = overrides.cardAlpha.coerceIn(0.62f, 1.0f)
}

val LocalActiveThemePack = compositionLocalOf<ActiveThemePackState?> { null }

private val themePackJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    prettyPrint = true
}

/**
 * 兼容解析 Apsis 官方包 manifest.json 与个人包 manifest.json 两种 schema。
 * 纯 Kotlin 实现，不依赖 Android 框架，可直接用于 JVM 单元测试。
 */
fun parseThemePackManifestJson(rawJson: String, fallbackId: String): ThemePackManifest {
    val root = runCatching { themePackJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
        ?: return ThemePackManifest(id = fallbackId, name = fallbackId)

    fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!v.isNullOrEmpty()) return v
        }
        return null
    }

    fun JsonObject.obj(vararg keys: String): JsonObject? {
        for (k in keys) {
            val v = this[k] as? JsonObject
            if (v != null) return v
        }
        return null
    }

    val id = sanitizeThemePackId(root.str("id") ?: fallbackId)
    val name = root.str("name", "title") ?: id
    val englishName = root.str("englishName", "subtitle").orEmpty()
    val author = root.str("author") ?: "Local"
    val schemaVersion = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: 1
    val rawMode = root.str("suggestedMode", "mode")?.uppercase(Locale.US)
    val suggestedMode = when (rawMode) {
        "DARK" -> ThemeMode.DARK
        "LIGHT" -> ThemeMode.LIGHT
        "SYSTEM", "DUAL" -> ThemeMode.SYSTEM
        else -> null
    }
    val layoutArchetype = root.str("layoutArchetype", "recommendedLayout") ?: "FOLIO_STAGE"
    val materialStyle = root.str("materialStyle", "recommendedMaterial").orEmpty()

    fun parsePalette(palObj: JsonObject?): ThemePackPaletteSpec = if (palObj != null) {
        ThemePackPaletteSpec(
            canvasArgb = palObj.str("canvas", "background")?.let(::parseHexColor),
            cardArgb = palObj.str("card", "surface")?.let(::parseHexColor),
            cardAltArgb = palObj.str("cardAlt", "surfaceAlt")?.let(::parseHexColor),
            fgArgb = palObj.str("fg", "foreground", "text")?.let(::parseHexColor),
            mutedArgb = palObj.str("muted", "mutedText")?.let(::parseHexColor),
            accentArgb = palObj.str("accent", "primary")?.let(::parseHexColor),
            accent2Argb = palObj.str("accent2", "secondary")?.let(::parseHexColor),
            accent3Argb = palObj.str("accent3")?.let(::parseHexColor),
            userBgArgb = palObj.str("userBg", "userBubble")?.let(::parseHexColor),
            userFgArgb = palObj.str("userFg", "userBubbleText")?.let(::parseHexColor),
            borderArgb = palObj.str("border")?.let(::parseHexColor),
        )
    } else {
        ThemePackPaletteSpec()
    }

    val palette = parsePalette(root.obj("palette", "lightPalette"))
    val darkPalette = parsePalette(root.obj("darkPalette", "paletteDark"))

    val stageObj = root.obj("stage")
    val safeObj = root.obj("safeWindow")
    val topSafeDp = (stageObj?.get("topSafeDp") as? JsonPrimitive)?.intOrNull
        ?: (safeObj?.get("topFraction") as? JsonPrimitive)?.floatOrNull?.let { (it * 310f).toInt() }
        ?: 116
    val cardAlpha = (stageObj?.get("cardAlpha") as? JsonPrimitive)?.floatOrNull ?: 0.89f
    val scrimAlpha = (stageObj?.get("scrimAlpha") as? JsonPrimitive)?.floatOrNull
        ?: (safeObj?.get("chatScrimAlpha") as? JsonPrimitive)?.floatOrNull
        ?: 0.08f
    val align = stageObj?.str("wallpaperAlign") ?: "TOP"

    val compObj = root.obj("composer")
    val darkCompObj = root.obj("darkComposer")
    val composer = ThemePackComposerSpec(
        hintText = compObj?.str("hintText", "placeholder").orEmpty(),
        cornerDp = ((compObj?.get("cornerDp") as? JsonPrimitive)?.intOrNull ?: 28).coerceIn(10, 32),
        borderArgb = compObj?.str("borderTint", "border")?.let(::parseHexColor),
        bgAlpha = ((compObj?.get("bgAlpha") as? JsonPrimitive)?.floatOrNull ?: 0.34f).coerceIn(0.08f, 0.85f),
        peekHeightDp = ((compObj?.get("peekHeightDp") as? JsonPrimitive)?.intOrNull ?: 58).coerceIn(32, 92),
    )
    val darkComposerHint = compObj?.str("darkHintText")
        ?: darkCompObj?.str("hintText", "placeholder")
        ?: ""

    val bubbleObj = root.obj("bubble")
    val bubble = ThemePackBubbleSpec(
        cornerDp = ((bubbleObj?.get("cornerDp") as? JsonPrimitive)?.intOrNull ?: 18).coerceIn(6, 28),
        asymmetricTail = (bubbleObj?.get("asymmetricTail") as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: true,
        bgAlpha = ((bubbleObj?.get("bgAlpha") as? JsonPrimitive)?.floatOrNull ?: 0.42f).coerceIn(0.10f, 0.85f),
        borderArgb = bubbleObj?.str("borderTint", "border")?.let(::parseHexColor),
    )

    fun parseCopy(copyObj: JsonObject?): ThemePackCopySpec = ThemePackCopySpec(
        homeGreeting = copyObj?.str("homeGreeting", "greeting").orEmpty(),
        homeSubtitle = copyObj?.str("homeSubtitle", "subtitle").orEmpty(),
        drawerBrand = copyObj?.str("drawerBrand", "brandTitle").orEmpty(),
    )
    val copy = parseCopy(root.obj("copy", "home"))
    val darkCopy = parseCopy(root.obj("darkCopy", "copyDark"))

    val typoObj = root.obj("typography", "font")
    val typography = ThemePackTypographySpec(
        uiFontPreset = typoObj?.str("uiFontPreset", "preset").orEmpty(),
        fontWeightOffset = (typoObj?.get("fontWeightOffset") as? JsonPrimitive)?.intOrNull?.coerceIn(-100, 300),
    )

    fun parseAssets(assetsObj: JsonObject?): ThemePackAssetsSpec = if (assetsObj != null) {
        ThemePackAssetsSpec(
            homeBg = assetsObj.str("homeBg", "homeBackground"),
            chatBg = assetsObj.str("chatBg", "chatBackground"),
            drawerBg = assetsObj.str("drawerBg", "drawerBackground"),
            topbarBg = assetsObj.str("topbarBg", "topbarBackground"),
            userBubbleBg = assetsObj.str("userBubbleBg", "bubbleBg"),
            composerBg = assetsObj.str("composerBg", "composerBackground", "inputBg"),
            composerPeek = assetsObj.str("composerPeek", "composerSticker", "inputPeek"),
            aiAvatar = assetsObj.str("aiAvatar", "avatar"),
            aiAvatarAlt = assetsObj.str("aiAvatarAlt", "avatarAlt"),
            uiFont = assetsObj.str("uiFont", "font"),
            codeFont = assetsObj.str("codeFont"),
        )
    } else {
        ThemePackAssetsSpec()
    }
    val assets = parseAssets(root.obj("assets", "lightAssets"))
    val darkAssets = parseAssets(root.obj("darkAssets", "assetsDark"))

    return ThemePackManifest(
        schemaVersion = schemaVersion,
        id = id,
        name = name,
        englishName = englishName,
        author = author,
        suggestedMode = suggestedMode,
        layoutArchetype = layoutArchetype,
        materialStyle = materialStyle,
        palette = palette,
        darkPalette = darkPalette,
        stage = ThemePackStageSpec(
            topSafeDp = topSafeDp.coerceIn(0, 220),
            cardAlpha = cardAlpha.coerceIn(0.62f, 1.0f),
            scrimAlpha = scrimAlpha.coerceIn(0f, 0.50f),
            wallpaperAlign = align,
        ),
        composer = composer,
        darkComposerHint = darkComposerHint,
        bubble = bubble,
        copy = copy,
        darkCopy = darkCopy,
        typography = typography,
        assets = assets,
        darkAssets = darkAssets,
    )
}

fun serializeThemePackManifestJson(manifest: ThemePackManifest): String {
    fun buildPaletteJson(p: ThemePackPaletteSpec): JsonObject = buildJsonObject {
        p.canvasArgb?.let { put("canvas", formatHexColor(it)) }
        p.cardArgb?.let { put("card", formatHexColor(it)) }
        p.cardAltArgb?.let { put("cardAlt", formatHexColor(it)) }
        p.fgArgb?.let { put("fg", formatHexColor(it)) }
        p.mutedArgb?.let { put("muted", formatHexColor(it)) }
        p.accentArgb?.let { put("accent", formatHexColor(it)) }
        p.accent2Argb?.let { put("accent2", formatHexColor(it)) }
        p.accent3Argb?.let { put("accent3", formatHexColor(it)) }
        p.userBgArgb?.let { put("userBg", formatHexColor(it)) }
        p.userFgArgb?.let { put("userFg", formatHexColor(it)) }
        p.borderArgb?.let { put("border", formatHexColor(it)) }
    }
    fun buildAssetsJson(a: ThemePackAssetsSpec): JsonObject = buildJsonObject {
        a.homeBg?.let { put("homeBg", it) }
        a.chatBg?.let { put("chatBg", it) }
        a.drawerBg?.let { put("drawerBg", it) }
        a.topbarBg?.let { put("topbarBg", it) }
        a.userBubbleBg?.let { put("userBubbleBg", it) }
        a.composerBg?.let { put("composerBg", it) }
        a.composerPeek?.let { put("composerPeek", it) }
        a.aiAvatar?.let { put("aiAvatar", it) }
        a.aiAvatarAlt?.let { put("aiAvatarAlt", it) }
        a.uiFont?.let { put("uiFont", it) }
        a.codeFont?.let { put("codeFont", it) }
    }
    val obj = buildJsonObject {
        put("schemaVersion", manifest.schemaVersion)
        put("id", manifest.id)
        put("name", manifest.name)
        if (manifest.englishName.isNotBlank()) put("englishName", manifest.englishName)
        put("author", manifest.author)
        manifest.suggestedMode?.let { put("suggestedMode", it.name) }
        put("layoutArchetype", manifest.layoutArchetype)
        if (manifest.materialStyle.isNotBlank()) put("materialStyle", manifest.materialStyle)
        put("palette", buildPaletteJson(manifest.palette))
        if (manifest.darkPalette.hasAnyColor) {
            put("darkPalette", buildPaletteJson(manifest.darkPalette))
        }
        put(
            "stage",
            buildJsonObject {
                put("topSafeDp", manifest.stage.topSafeDp)
                put("cardAlpha", manifest.stage.cardAlpha)
                put("scrimAlpha", manifest.stage.scrimAlpha)
                put("wallpaperAlign", manifest.stage.wallpaperAlign)
            },
        )
        put(
            "composer",
            buildJsonObject {
                if (manifest.composer.hintText.isNotBlank()) put("hintText", manifest.composer.hintText)
                if (manifest.darkComposerHint.isNotBlank()) put("darkHintText", manifest.darkComposerHint)
                put("cornerDp", manifest.composer.cornerDp)
                manifest.composer.borderArgb?.let { put("borderTint", formatHexColor(it)) }
                put("bgAlpha", manifest.composer.bgAlpha)
                put("peekHeightDp", manifest.composer.peekHeightDp)
            },
        )
        put(
            "bubble",
            buildJsonObject {
                put("cornerDp", manifest.bubble.cornerDp)
                put("asymmetricTail", manifest.bubble.asymmetricTail)
                put("bgAlpha", manifest.bubble.bgAlpha)
                manifest.bubble.borderArgb?.let { put("borderTint", formatHexColor(it)) }
            },
        )
        if (manifest.copy.homeGreeting.isNotBlank() || manifest.copy.homeSubtitle.isNotBlank() || manifest.copy.drawerBrand.isNotBlank()) {
            put(
                "copy",
                buildJsonObject {
                    if (manifest.copy.homeGreeting.isNotBlank()) put("homeGreeting", manifest.copy.homeGreeting)
                    if (manifest.copy.homeSubtitle.isNotBlank()) put("homeSubtitle", manifest.copy.homeSubtitle)
                    if (manifest.copy.drawerBrand.isNotBlank()) put("drawerBrand", manifest.copy.drawerBrand)
                },
            )
        }
        if (manifest.darkCopy.homeGreeting.isNotBlank() || manifest.darkCopy.homeSubtitle.isNotBlank() || manifest.darkCopy.drawerBrand.isNotBlank()) {
            put(
                "darkCopy",
                buildJsonObject {
                    if (manifest.darkCopy.homeGreeting.isNotBlank()) put("homeGreeting", manifest.darkCopy.homeGreeting)
                    if (manifest.darkCopy.homeSubtitle.isNotBlank()) put("homeSubtitle", manifest.darkCopy.homeSubtitle)
                    if (manifest.darkCopy.drawerBrand.isNotBlank()) put("drawerBrand", manifest.darkCopy.drawerBrand)
                },
            )
        }
        if (manifest.typography.uiFontPreset.isNotBlank() || manifest.typography.fontWeightOffset != null) {
            put(
                "typography",
                buildJsonObject {
                    if (manifest.typography.uiFontPreset.isNotBlank()) put("uiFontPreset", manifest.typography.uiFontPreset)
                    manifest.typography.fontWeightOffset?.let { put("fontWeightOffset", it) }
                },
            )
        }
        put("assets", buildAssetsJson(manifest.assets))
        if (manifest.darkAssets.hasAnyAsset) {
            put("darkAssets", buildAssetsJson(manifest.darkAssets))
        }
    }
    return themePackJson.encodeToString(JsonObject.serializer(), obj)
}

/**
 * 在字节流中查找 ZIP 本地文件头 `PK\x03\x04` 偏移量：
 * - 普通 `.apsis-theme.zip`：返回 0
 * - 图种卡 `.apsis-theme.png` / `.cmo.png`（PNG + ZIP Polyglot）：返回 PNG IEND 之后的 ZIP 起始偏移
 * - 普通图片 / 非法文件：返回 -1
 */
fun findZipPayloadOffset(bytes: ByteArray): Int {
    if (bytes.size < 4) return -1
    // 快速路径：纯 ZIP
    if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
        bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
    ) {
        return 0
    }
    // Polyglot PNG/WebP 图种扫描：寻找 PK\x03\x04（并确保后面至少有 ZIP 头长度）
    val limit = bytes.size - 30
    var i = 4
    while (i <= limit) {
        if (bytes[i] == 0x50.toByte() &&
            bytes[i + 1] == 0x4B.toByte() &&
            bytes[i + 2] == 0x03.toByte() &&
            bytes[i + 3] == 0x04.toByte()
        ) {
            return i
        }
        i++
    }
    return -1
}

fun sanitizeThemePackId(raw: String): String {
    val cleaned = raw.trim().lowercase(Locale.US)
        .replace(Regex("[^a-z0-9_-]"), "-")
        .replace(Regex("-+"), "-")
        .trim('-')
        .take(48)
    return cleaned.ifEmpty { "local-${System.currentTimeMillis()}" }
}

/**
 * 校验 ZIP 条目相对路径，严格阻止 ZipSlip 目录穿越。
 */
fun sanitizeZipEntryRelativePath(entryName: String): String? {
    val normalized = entryName.replace('\\', '/').trimStart('/')
    if (normalized.isEmpty() || normalized.endsWith("/")) return null
    val segments = normalized.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty()) return null
    if (segments.any { it == "." || it == ".." || it.contains(':') }) return null
    return segments.joinToString("/")
}

/**
 * 流式读取并严格限制最大字节数，避免用户误选超大文件时一次性 readBytes() 引发 OOM。
 */
fun readBoundedBytes(
    input: InputStream,
    maxBytes: Long,
    errorLabel: String = "所选文件超过体积上限",
): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) {
            error(errorLabel)
        }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/**
 * 为本地文件生成包含 lastModified 与文件大小的稳定缓存签名，避免原地换图/同 ID 重导后 Coil 与 Compose 命中旧缓存。
 */
fun themePackModelCacheKey(model: Any?): String? = when (model) {
    null -> null
    is File -> "${model.absolutePath}#${model.lastModified()}#${model.length()}"
    else -> model.toString()
}

/**
 * 列出可选槽位在本地包目录中可能存在的全部扩展名变体路径，供彻底清除槽位图片使用。
 */
fun optionalSlotCandidateRelativePaths(slot: ThemePackSlot): List<String> {
    val base = when (slot) {
        ThemePackSlot.TOPBAR_BG -> "topbar_bg"
        ThemePackSlot.USER_BUBBLE_BG -> "user_bubble_bg"
        ThemePackSlot.COMPOSER_BG -> "composer_bg"
        ThemePackSlot.COMPOSER_PEEK -> "composer_peek"
        else -> return emptyList()
    }
    val exts = listOf("webp", "png", "jpg", "jpeg")
    return buildList {
        add(slot.fileName)
        add("assets/${slot.fileName}")
        exts.forEach { ext ->
            add("$base.$ext")
            add("assets/$base.$ext")
        }
    }.distinct()
}

/**
 * 将激活子主题包的色板柔和融合进当前 KeyCodePalette，同时保证文字对比度与深浅一致性。
 */
fun applyThemePackPalette(
    base: KeyCodePalette,
    manifest: ThemePackManifest,
    isDark: Boolean,
): KeyCodePalette {
    val usingDarkSpec = isDark && manifest.darkPalette.hasAnyColor
    val spec = manifest.paletteFor(isDark)
    if (!spec.hasAnyColor) return base

    val packCanvas = spec.canvasArgb?.let(::Color)
    val packIsDark = when {
        usingDarkSpec -> packCanvas?.let { it.luminance() < 0.35f } ?: true
        packCanvas != null -> packCanvas.luminance() < 0.25f
        else -> manifest.suggestedMode == ThemeMode.DARK
    }
    val modeMatches = packIsDark == isDark

    val accent = spec.accentArgb?.let(::Color) ?: base.accent
    val onAccent = if (accent.luminance() > 0.54f) Color(0xFF141816) else Color.White

    if (!modeMatches) {
        // 深浅不一致时只借用主题包的强调色，不强行污染画布明度，避免亮字配亮底
        val accentSoft = lerp(base.card, accent, if (isDark) 0.24f else 0.14f)
        val userBubble = lerp(base.cardAlt, accent, if (isDark) 0.26f else 0.16f)
        return base.copy(
            accent = accent,
            onAccent = onAccent,
            accentSoft = accentSoft,
            userBubble = userBubble,
        )
    }

    val canvas = packCanvas ?: base.canvas
    val card = spec.cardArgb?.let(::Color)
        ?: lerp(canvas, if (isDark) Color(0xFF22282B) else Color.White, if (isDark) 0.42f else 0.72f)
    val cardAlt = spec.cardAltArgb?.let(::Color)
        ?: lerp(card, accent, if (isDark) 0.10f else 0.06f)
    val fg = spec.fgArgb?.let(::Color) ?: base.foreground
    val muted = spec.mutedArgb?.let(::Color) ?: lerp(fg, canvas, 0.46f)
    val border = spec.borderArgb?.let(::Color) ?: lerp(fg, canvas, if (isDark) 0.78f else 0.84f)
    val userBg = spec.userBgArgb?.let(::Color)
        ?: lerp(cardAlt, accent, if (isDark) 0.34f else 0.86f)
    val userFg = spec.userFgArgb?.let(::Color)
        ?: if (userBg.luminance() > 0.52f) Color(0xFF161A18) else Color(0xFFF8FAF9)
    val accentSoft = lerp(card, accent, if (isDark) 0.24f else 0.14f)

    return base.copy(
        canvas = canvas,
        chrome = canvas,
        card = card,
        cardAlt = cardAlt,
        groupedCard = cardAlt,
        composer = card,
        border = border,
        separator = border.copy(alpha = 0.65f),
        foreground = fg,
        secondaryText = lerp(fg, muted, 0.45f),
        mutedText = muted,
        accent = accent,
        onAccent = onAccent,
        accentSoft = accentSoft,
        onAccentSoft = fg,
        prominentAction = accent,
        onProminentAction = onAccent,
        userBubble = userBg,
        userBubbleText = userFg,
        codeBackground = if (isDark) lerp(canvas, Color.Black, 0.35f) else lerp(canvas, fg, 0.05f),
        codeText = fg,
    )
}

/**
 * 收藏夹冷启动轮换算法（纯 Kotlin 可单测）：
 * - 若收藏中至少有 2 套有效包，自动避开当前正在用的包随机挑选下一套；
 * - 若仅收藏 1 套，返回该套；若无有效收藏，返回 null。
 */
fun pickNextRotatedThemePack(
    allPacks: List<ResolvedThemePack>,
    favoriteIds: Set<String>,
    currentPackId: String,
    randomSeed: Long = System.nanoTime(),
): ResolvedThemePack? {
    val starred = allPacks.filter { it.id in favoriteIds }
    if (starred.isEmpty()) return null
    if (starred.size == 1) return starred.first()
    val candidates = starred.filterNot { it.id == currentPackId }.ifEmpty { starred }
    val idx = kotlin.random.Random(randomSeed).nextInt(candidates.size)
    return candidates[idx]
}

/**
 * 将已合并进昼夜双态包的旧内置主题包 ID 平滑迁移至对应新 ID：
 * - apsis-003-celestial-muse → apsis-002-orbit-starlight
 * - apsis-004-rainy-lantern  → apsis-001-washi-folio
 */
fun migrateLegacyThemePackId(id: String): String = when (id.trim()) {
    "apsis-003-celestial-muse" -> "apsis-002-orbit-starlight"
    "apsis-004-rainy-lantern" -> "apsis-001-washi-folio"
    else -> id
}

/**
 * Apsis 子主题包仓库：管理内置原创主题包与本地导入/微调/导出包。
 * 内置资产位于 `assets/theme-packs/<id>/`，本地包存储于 `filesDir/theme_packs/<id>/`。
 */
object ThemePackRepository {
    private const val BUILT_IN_ASSET_ROOT = "theme-packs"
    private const val LOCAL_DIR_NAME = "theme_packs"
    private const val MAX_ZIP_ENTRIES = 80
    private const val MAX_UNCOMPRESSED_BYTES = 48L * 1024L * 1024L
    private const val MAX_IMPORT_FILE_BYTES = 52L * 1024L * 1024L
    private const val MAX_SLOT_IMAGE_BYTES = 24L * 1024L * 1024L
    private const val MAX_FONT_FILE_BYTES = 24L * 1024L * 1024L

    private fun invalidatePackFontCaches(dir: File, extraRelPaths: List<String?> = emptyList()) {
        val candidates = buildList {
            extraRelPaths.filterNotNull().filter { it.isNotBlank() }.forEach { add(it.trimStart('/')) }
            add("assets/ui_font.ttf")
            add("assets/ui_font.otf")
            add("ui_font.ttf")
            add("ui_font.otf")
            add("assets/code_font.ttf")
            add("assets/code_font.otf")
            add("code_font.ttf")
            add("code_font.otf")
        }.distinct()
        candidates.forEach { rel ->
            KeyCodeFontManager.invalidatePath(File(dir, rel).absolutePath)
        }
    }

    val BUILT_IN_IDS: List<String> = listOf(
        "apsis-001-washi-folio",
        "apsis-002-orbit-starlight",
    )

    private val _packs = MutableStateFlow<List<ResolvedThemePack>>(emptyList())
    val packs: StateFlow<List<ResolvedThemePack>> = _packs.asStateFlow()

    fun refreshSync(context: Context): List<ResolvedThemePack> {
        val builtIns = loadBuiltInPacks(context)
        val locals = loadLocalPacks(context)
        val merged = builtIns + locals
        _packs.value = merged
        return merged
    }

    suspend fun refresh(context: Context): List<ResolvedThemePack> = withContext(Dispatchers.IO) {
        refreshSync(context.applicationContext)
    }

    fun findById(id: String): ResolvedThemePack? {
        if (id.isBlank()) return null
        val normalized = migrateLegacyThemePackId(id)
        return _packs.value.firstOrNull { it.id == normalized }
    }

    private fun localRoot(context: Context): File =
        File(context.applicationContext.filesDir, LOCAL_DIR_NAME).apply { mkdirs() }

    private fun loadBuiltInPacks(context: Context): List<ResolvedThemePack> {
        val am = context.applicationContext.assets
        return BUILT_IN_IDS.mapNotNull { id ->
            runCatching {
                val basePath = "$BUILT_IN_ASSET_ROOT/$id"
                val raw = am.open("$basePath/manifest.json").bufferedReader().use { it.readText() }
                val manifest = parseThemePackManifestJson(raw, fallbackId = id)
                val topEntries = am.list(basePath)?.toSet().orEmpty()
                val subAssetsEntries = am.list("$basePath/assets")?.toSet().orEmpty()
                val darkEntries = am.list("$basePath/dark")?.toSet().orEmpty()
                val subDarkEntries = am.list("$basePath/assets/dark")?.toSet().orEmpty()
                fun assetExists(relPath: String): Boolean = when {
                    relPath.startsWith("assets/dark/") -> relPath.removePrefix("assets/dark/") in subDarkEntries
                    relPath.startsWith("dark/") -> relPath.removePrefix("dark/") in darkEntries
                    relPath.startsWith("assets/") -> relPath.removePrefix("assets/") in subAssetsEntries
                    else -> relPath in topEntries
                }
                fun assetUri(rel: String?, fallbackFile: String): String? {
                    val candidates = buildList {
                        if (!rel.isNullOrBlank()) {
                            val clean = rel.trimStart('/')
                            add(clean)
                            if (clean.startsWith("assets/")) add(clean.removePrefix("assets/"))
                        }
                        add(fallbackFile)
                        add("assets/$fallbackFile")
                    }.distinct()
                    val matched = candidates.firstOrNull(::assetExists) ?: return null
                    return "file:///android_asset/$basePath/$matched"
                }
                fun darkAssetUri(rel: String?, fallbackFile: String): String? {
                    val candidates = buildList {
                        if (!rel.isNullOrBlank()) {
                            val clean = rel.trimStart('/')
                            add(clean)
                            if (clean.startsWith("assets/")) add(clean.removePrefix("assets/"))
                        }
                        add("dark/$fallbackFile")
                        add("assets/dark/$fallbackFile")
                    }.distinct()
                    val matched = candidates.firstOrNull(::assetExists) ?: return null
                    return "file:///android_asset/$basePath/$matched"
                }
                ResolvedThemePack(
                    manifest = manifest,
                    isBuiltIn = true,
                    homeBgModel = assetUri(manifest.assets.homeBg, "home_bg.webp"),
                    chatBgModel = assetUri(manifest.assets.chatBg, "chat_bg.webp"),
                    drawerBgModel = assetUri(manifest.assets.drawerBg, "drawer_bg.webp"),
                    topbarBgModel = manifest.assets.topbarBg?.let { assetUri(it, "topbar_bg.webp") }
                        ?: assetUri(null, "topbar_bg.webp"),
                    userBubbleBgModel = manifest.assets.userBubbleBg?.let { assetUri(it, "user_bubble_bg.webp") }
                        ?: assetUri(null, "user_bubble_bg.webp"),
                    composerBgModel = manifest.assets.composerBg?.let { assetUri(it, "composer_bg.webp") }
                        ?: assetUri(null, "composer_bg.webp"),
                    composerPeekModel = manifest.assets.composerPeek?.let { assetUri(it, "composer_peek.png") }
                        ?: assetUri(null, "composer_peek.png")
                        ?: assetUri(null, "composer_peek.webp"),
                    aiAvatarModel = assetUri(manifest.assets.aiAvatar, "ai_avatar.webp"),
                    aiAvatarAltModel = manifest.assets.aiAvatarAlt?.let { assetUri(it, "ai_avatar_alt.webp") },
                    darkHomeBgModel = darkAssetUri(manifest.darkAssets.homeBg, "home_bg.webp"),
                    darkChatBgModel = darkAssetUri(manifest.darkAssets.chatBg, "chat_bg.webp"),
                    darkDrawerBgModel = darkAssetUri(manifest.darkAssets.drawerBg, "drawer_bg.webp"),
                    darkTopbarBgModel = darkAssetUri(manifest.darkAssets.topbarBg, "topbar_bg.webp"),
                    darkUserBubbleBgModel = darkAssetUri(manifest.darkAssets.userBubbleBg, "user_bubble_bg.webp"),
                    darkComposerBgModel = darkAssetUri(manifest.darkAssets.composerBg, "composer_bg.webp"),
                    darkComposerPeekModel = darkAssetUri(manifest.darkAssets.composerPeek, "composer_peek.png")
                        ?: darkAssetUri(null, "composer_peek.webp"),
                    darkAiAvatarModel = darkAssetUri(manifest.darkAssets.aiAvatar, "ai_avatar.webp"),
                    darkAiAvatarAltModel = manifest.darkAssets.aiAvatarAlt?.let { darkAssetUri(it, "ai_avatar_alt.webp") }
                        ?: darkAssetUri(null, "ai_avatar_alt.webp"),
                    installedDir = null,
                )
            }.getOrNull()
        }
    }

    private fun loadLocalPacks(context: Context): List<ResolvedThemePack> {
        val root = localRoot(context)
        val dirs = root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() } ?: return emptyList()
        return dirs.mapNotNull { dir -> resolveLocalDir(dir) }
    }

    private fun resolveLocalDir(dir: File): ResolvedThemePack? {
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) return null
        return runCatching {
            val raw = manifestFile.readText(Charsets.UTF_8)
            val manifest = parseThemePackManifestJson(raw, fallbackId = dir.name)
            fun resolveFile(rel: String?, vararg fallbacks: String): File? {
                val candidates = buildList {
                    if (!rel.isNullOrBlank()) add(rel.trimStart('/'))
                    fallbacks.forEach { add(it) }
                }
                for (c in candidates) {
                    val f = File(dir, c)
                    if (f.isFile && f.length() > 0L) return f
                }
                return null
            }
            ResolvedThemePack(
                manifest = manifest,
                isBuiltIn = false,
                homeBgModel = resolveFile(manifest.assets.homeBg, "home_bg.webp", "assets/home_bg.webp", "home_bg.png", "home_bg.jpg"),
                chatBgModel = resolveFile(manifest.assets.chatBg, "chat_bg.webp", "assets/chat_bg.webp", "chat_bg.png", "chat_bg.jpg"),
                drawerBgModel = resolveFile(manifest.assets.drawerBg, "drawer_bg.webp", "assets/drawer_bg.webp", "drawer_bg.png", "drawer_bg.jpg"),
                topbarBgModel = resolveFile(manifest.assets.topbarBg, "topbar_bg.webp", "assets/topbar_bg.webp", "topbar_bg.png", "topbar_bg.jpg"),
                userBubbleBgModel = resolveFile(manifest.assets.userBubbleBg, "user_bubble_bg.webp", "assets/user_bubble_bg.webp", "user_bubble_bg.png", "user_bubble_bg.jpg"),
                composerBgModel = resolveFile(manifest.assets.composerBg, "composer_bg.webp", "assets/composer_bg.webp", "composer_bg.png", "composer_bg.jpg"),
                composerPeekModel = resolveFile(manifest.assets.composerPeek, "composer_peek.png", "assets/composer_peek.png", "composer_peek.webp", "assets/composer_peek.webp"),
                aiAvatarModel = resolveFile(manifest.assets.aiAvatar, "ai_avatar.webp", "assets/ai_avatar.webp", "ai_avatar.png", "ai_avatar.jpg"),
                aiAvatarAltModel = resolveFile(manifest.assets.aiAvatarAlt, "ai_avatar_alt.webp", "ai_avatar_chibi.webp", "assets/ai_avatar_alt.webp"),
                darkHomeBgModel = resolveFile(manifest.darkAssets.homeBg, "dark/home_bg.webp", "assets/dark/home_bg.webp", "dark/home_bg.png", "dark/home_bg.jpg"),
                darkChatBgModel = resolveFile(manifest.darkAssets.chatBg, "dark/chat_bg.webp", "assets/dark/chat_bg.webp", "dark/chat_bg.png", "dark/chat_bg.jpg"),
                darkDrawerBgModel = resolveFile(manifest.darkAssets.drawerBg, "dark/drawer_bg.webp", "assets/dark/drawer_bg.webp", "dark/drawer_bg.png", "dark/drawer_bg.jpg"),
                darkTopbarBgModel = resolveFile(manifest.darkAssets.topbarBg, "dark/topbar_bg.webp", "assets/dark/topbar_bg.webp", "dark/topbar_bg.png", "dark/topbar_bg.jpg"),
                darkUserBubbleBgModel = resolveFile(manifest.darkAssets.userBubbleBg, "dark/user_bubble_bg.webp", "assets/dark/user_bubble_bg.webp", "dark/user_bubble_bg.png", "dark/user_bubble_bg.jpg"),
                darkComposerBgModel = resolveFile(manifest.darkAssets.composerBg, "dark/composer_bg.webp", "assets/dark/composer_bg.webp", "dark/composer_bg.png", "dark/composer_bg.jpg"),
                darkComposerPeekModel = resolveFile(manifest.darkAssets.composerPeek, "dark/composer_peek.png", "assets/dark/composer_peek.png", "dark/composer_peek.webp", "assets/dark/composer_peek.webp"),
                darkAiAvatarModel = resolveFile(manifest.darkAssets.aiAvatar, "dark/ai_avatar.webp", "assets/dark/ai_avatar.webp", "dark/ai_avatar.png", "dark/ai_avatar.jpg"),
                darkAiAvatarAltModel = resolveFile(manifest.darkAssets.aiAvatarAlt, "dark/ai_avatar_alt.webp", "assets/dark/ai_avatar_alt.webp"),
                uiFontFile = resolveFile(manifest.assets.uiFont, "assets/ui_font.ttf", "assets/ui_font.otf", "ui_font.ttf", "ui_font.otf"),
                codeFontFile = resolveFile(manifest.assets.codeFont, "assets/code_font.ttf", "assets/code_font.otf", "code_font.ttf", "code_font.otf"),
                installedDir = dir,
            )
        }.getOrNull()
    }

    /**
     * 统一本地导入入口：
     * 1. `.apsis-theme.zip` / `.zip` -> 解包校验并安装
     * 2. `.apsis-theme.png` / `.cmo.png` 图种 -> 自动提取内嵌 ZIP 载荷并安装
     * 3. 普通相册图片（JPG/PNG/WebP）-> 自动离线压缩为 1080p WebP、提取主色并生成个人子主题包
     */
    suspend fun importFromUri(context: Context, uri: Uri): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val rawBytes = appCtx.contentResolver.openInputStream(uri)?.use {
                readBoundedBytes(it, MAX_IMPORT_FILE_BYTES, "所选文件超过 36 MB 导入上限")
            } ?: error("无法读取所选文件")
            if (rawBytes.isEmpty()) error("所选文件为空")

            val zipOffset = findZipPayloadOffset(rawBytes)
            val pack = if (zipOffset >= 0) {
                importZipBytes(appCtx, rawBytes, zipOffset)
            } else {
                importSingleGalleryImage(appCtx, rawBytes, uri)
            }
            refreshSync(appCtx)
            pack
        }
    }

    private fun importZipBytes(context: Context, rawBytes: ByteArray, zipOffset: Int): ResolvedThemePack {
        val tempDir = File(context.cacheDir, "theme_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            var entryCount = 0
            var totalBytes = 0L
            val canonicalRoot = tempDir.canonicalPath + File.separator

            ZipInputStream(ByteArrayInputStream(rawBytes, zipOffset, rawBytes.size - zipOffset)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) error("主题包文件数量过多（超过 $MAX_ZIP_ENTRIES 项）")
                    val safeRel = sanitizeZipEntryRelativePath(entry.name) ?: continue
                    val outFile = File(tempDir, safeRel)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        error("非法主题包路径: ${entry.name}")
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                                error("主题包解压体积超过 32 MB 上限")
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                    zis.closeEntry()
                }
            }

            // 兼容顶层包了一层目录的 zip
            val sourceDir = if (File(tempDir, "manifest.json").isFile) {
                tempDir
            } else {
                tempDir.listFiles()?.firstOrNull { it.isDirectory && File(it, "manifest.json").isFile }
                    ?: error("压缩包内未找到 manifest.json")
            }

            val rawManifest = File(sourceDir, "manifest.json").readText(Charsets.UTF_8)
            val parsed = parseThemePackManifestJson(rawManifest, fallbackId = "local-${System.currentTimeMillis()}")
            // 避免覆盖内置 ID：如与内置 ID 冲突，自动加 local- 前缀
            val targetId = if (parsed.id in BUILT_IN_IDS) "local-${parsed.id}" else parsed.id
            val finalManifest = if (targetId != parsed.id) parsed.copy(id = targetId) else parsed

            val destDir = File(localRoot(context), targetId)
            if (destDir.exists()) {
                invalidatePackFontCaches(destDir, listOf(finalManifest.assets.uiFont, finalManifest.assets.codeFont))
                destDir.deleteRecursively()
            }
            destDir.mkdirs()
            sourceDir.copyRecursively(destDir, overwrite = true)
            File(destDir, "manifest.json").writeText(serializeThemePackManifestJson(finalManifest), Charsets.UTF_8)

            return resolveLocalDir(destDir) ?: error("主题包解析失败")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun importSingleGalleryImage(context: Context, rawBytes: ByteArray, uri: Uri): ResolvedThemePack {
        val decoded = decodeSampledBitmap(rawBytes, maxSide = 2160)
            ?: error("所选文件既不是主题包，也不是受支持的图片格式")
        try {
            val (accentArgb, isDark) = extractAccentAndDarkness(decoded)
            val id = "gallery-${System.currentTimeMillis() % 1000000}"
            val rawDisplayName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.take(18)
                ?.takeIf { it.isNotBlank() && !it.all(Char::isDigit) }
            val title = rawDisplayName?.let { "相册 · $it" } ?: "我的相册主题"

            val destDir = File(localRoot(context), id).apply { mkdirs() }
            val assetsDir = File(destDir, "assets").apply { mkdirs() }
            val homeFile = File(assetsDir, "home_bg.webp")
            saveBitmapAsWebp(decoded, homeFile, quality = 88)
            // 同步生成圆裁头像（取图片中上部正方形）
            val avSize = minOf(decoded.width, decoded.height).coerceAtLeast(1)
            val avLeft = (decoded.width - avSize) / 2
            val avTop = ((decoded.height - avSize) * 0.18f).toInt().coerceIn(0, decoded.height - avSize)
            val avCrop = Bitmap.createBitmap(decoded, avLeft, avTop, avSize, avSize)
            val avScaled = Bitmap.createScaledBitmap(avCrop, 384, 384, true)
            try {
                saveBitmapAsWebp(avScaled, File(assetsDir, "ai_avatar.webp"), quality = 90)
            } finally {
                if (avScaled !== avCrop) avScaled.recycle()
                avCrop.recycle()
            }

            val canvasArgb = if (isDark) 0xFF10151AL else 0xFFF6F3ECL
            val manifest = ThemePackManifest(
                schemaVersion = 2,
                id = id,
                name = title,
                englishName = "GALLERY IMPORT",
                author = "本地相册",
                suggestedMode = if (isDark) ThemeMode.DARK else ThemeMode.LIGHT,
                palette = ThemePackPaletteSpec(
                    canvasArgb = canvasArgb,
                    accentArgb = accentArgb,
                ),
                stage = ThemePackStageSpec(
                    topSafeDp = 120,
                    cardAlpha = 0.89f,
                    scrimAlpha = if (isDark) 0.16f else 0.10f,
                ),
                assets = ThemePackAssetsSpec(
                    homeBg = "assets/home_bg.webp",
                    chatBg = "assets/home_bg.webp",
                    drawerBg = "assets/home_bg.webp",
                    aiAvatar = "assets/ai_avatar.webp",
                ),
            )
            File(destDir, "manifest.json").writeText(serializeThemePackManifestJson(manifest), Charsets.UTF_8)
            return resolveLocalDir(destDir) ?: error("创建相册主题包失败")
        } finally {
            decoded.recycle()
        }
    }

    /**
     * 替换某个槽位图片（主界面 / 聊天页 / 侧栏 / AI 头像）。
     * 若目标为内置包，会自动复制一份为可编辑的本地副本再替换，不改动原始内置包。
     */
    suspend fun replaceSlotImage(
        context: Context,
        pack: ResolvedThemePack,
        slot: ThemePackSlot,
        imageUri: Uri,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val rawBytes = appCtx.contentResolver.openInputStream(imageUri)?.use {
                readBoundedBytes(it, MAX_SLOT_IMAGE_BYTES, "所选图片超过 24 MB 上限")
            } ?: error("无法读取所选图片")
            val maxSide = when (slot) {
                ThemePackSlot.AI_AVATAR -> 512
                ThemePackSlot.COMPOSER_PEEK -> 768
                ThemePackSlot.TOPBAR_BG, ThemePackSlot.USER_BUBBLE_BG, ThemePackSlot.COMPOSER_BG -> 1280
                else -> 2160
            }
            val bmp = decodeSampledBitmap(rawBytes, maxSide = maxSide) ?: error("不支持的图片格式")
            try {
                val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
                val dir = editablePack.installedDir ?: error("主题包目录无效")
                val editDarkVariant = forDark && editablePack.isDualMode
                val assetsDir = File(dir, if (editDarkVariant) "assets/dark" else "assets").apply { mkdirs() }
                val outFile = File(assetsDir, slot.fileName)
                when (slot) {
                    ThemePackSlot.AI_AVATAR -> {
                        val side = minOf(bmp.width, bmp.height).coerceAtLeast(1)
                        val crop = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 4, side, side)
                        val scaled = Bitmap.createScaledBitmap(crop, 384, 384, true)
                        try {
                            saveBitmapAsWebp(scaled, outFile, quality = 90)
                        } finally {
                            if (scaled !== crop) scaled.recycle()
                            crop.recycle()
                        }
                    }
                    ThemePackSlot.COMPOSER_PEEK -> {
                        // 扒栏挂件保留完整透明 Alpha 通道（PNG 无损保存）
                        FileOutputStream(outFile).use { fos ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                    }
                    else -> {
                        saveBitmapAsWebp(bmp, outFile, quality = 88)
                    }
                }

                val relPath = if (editDarkVariant) "assets/dark/${slot.fileName}" else "assets/${slot.fileName}"
                val targetAssets = if (editDarkVariant) editablePack.manifest.darkAssets else editablePack.manifest.assets
                val newAssets = when (slot) {
                    ThemePackSlot.HOME_BG -> targetAssets.copy(homeBg = relPath)
                    ThemePackSlot.CHAT_BG -> targetAssets.copy(chatBg = relPath)
                    ThemePackSlot.DRAWER_BG -> targetAssets.copy(drawerBg = relPath)
                    ThemePackSlot.TOPBAR_BG -> targetAssets.copy(topbarBg = relPath)
                    ThemePackSlot.USER_BUBBLE_BG -> targetAssets.copy(userBubbleBg = relPath)
                    ThemePackSlot.COMPOSER_BG -> targetAssets.copy(composerBg = relPath)
                    ThemePackSlot.COMPOSER_PEEK -> targetAssets.copy(composerPeek = relPath)
                    ThemePackSlot.AI_AVATAR -> targetAssets.copy(aiAvatar = relPath)
                }
                val updated = if (editDarkVariant) {
                    editablePack.manifest.copy(schemaVersion = 3, darkAssets = newAssets)
                } else {
                    editablePack.manifest.copy(assets = newAssets)
                }
                File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
                refreshSync(appCtx)
                resolveLocalDir(dir) ?: error("刷新主题包失败")
            } finally {
                bmp.recycle()
            }
        }
    }

    /**
     * 清空某个可选槽位（例如移除底栏图、扒栏挂件、顶栏底图或用户气泡图）。
     */
    suspend fun clearSlotImage(
        context: Context,
        pack: ResolvedThemePack,
        slot: ThemePackSlot,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode
            val targetAssets = if (editDarkVariant) editablePack.manifest.darkAssets else editablePack.manifest.assets
            val targetRel = when (slot) {
                ThemePackSlot.TOPBAR_BG -> targetAssets.topbarBg
                ThemePackSlot.USER_BUBBLE_BG -> targetAssets.userBubbleBg
                ThemePackSlot.COMPOSER_BG -> targetAssets.composerBg
                ThemePackSlot.COMPOSER_PEEK -> targetAssets.composerPeek
                else -> null
            }
            targetRel?.let { File(dir, it.trimStart('/')).delete() }
            optionalSlotCandidateRelativePaths(slot).forEach { rel ->
                if (editDarkVariant) {
                    File(dir, "dark/${rel.removePrefix("assets/")}").delete()
                    File(dir, "assets/dark/${rel.removePrefix("assets/")}").delete()
                } else {
                    File(dir, rel).delete()
                }
            }

            val newAssets = when (slot) {
                ThemePackSlot.TOPBAR_BG -> targetAssets.copy(topbarBg = null)
                ThemePackSlot.USER_BUBBLE_BG -> targetAssets.copy(userBubbleBg = null)
                ThemePackSlot.COMPOSER_BG -> targetAssets.copy(composerBg = null)
                ThemePackSlot.COMPOSER_PEEK -> targetAssets.copy(composerPeek = null)
                else -> targetAssets
            }
            val updated = if (editDarkVariant) {
                editablePack.manifest.copy(darkAssets = newAssets)
            } else {
                editablePack.manifest.copy(assets = newAssets)
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("更新主题包失败")
        }
    }

    /**
     * 导入自定义 .ttf / .otf 字体文件直接封入当前主题包（导出 .zip / .png 图种时一并带走）。
     */
    suspend fun importPackUiFont(
        context: Context,
        pack: ResolvedThemePack,
        fontUri: Uri,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val bytes = appCtx.contentResolver.openInputStream(fontUri)?.use {
                readBoundedBytes(it, MAX_FONT_FILE_BYTES, "字体文件超过 24 MB 上限")
            } ?: error("无法读取字体文件")
            if (bytes.size < 64) {
                error("字体文件大小异常")
            }
            val isOtf = bytes.size >= 4 && bytes[0] == 'O'.code.toByte() && bytes[1] == 'T'.code.toByte()
            val fileName = if (isOtf) "ui_font.otf" else "ui_font.ttf"
            // 先写入临时文件并验证 Typeface 合法性，防止损坏或非字体文件覆盖现有包内字体
            val tempFont = File(appCtx.cacheDir, "theme_font_check_${System.currentTimeMillis()}.$fileName")
            try {
                tempFont.writeBytes(bytes)
                runCatching { android.graphics.Typeface.createFromFile(tempFont) }.onFailure {
                    error("无法解析该字体文件，请确认选择的是有效的 .ttf / .otf 字体")
                }
            } finally {
                tempFont.delete()
            }

            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val assetsDir = File(dir, "assets").apply { mkdirs() }
            invalidatePackFontCaches(dir, listOf(editablePack.manifest.assets.uiFont))
            editablePack.manifest.assets.uiFont?.let { File(dir, it.trimStart('/')).delete() }
            File(assetsDir, "ui_font.ttf").delete()
            File(assetsDir, "ui_font.otf").delete()
            File(assetsDir, fileName).writeBytes(bytes)
            val updated = editablePack.manifest.copy(
                schemaVersion = 2,
                assets = editablePack.manifest.assets.copy(uiFont = "assets/$fileName"),
                typography = editablePack.manifest.typography.copy(uiFontPreset = "custom"),
            )
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("导入包内字体失败")
        }
    }

    /**
     * 主题包可视化打包器保存接口：修改名称、问候语、侧栏标题、输入占位语、布局骨架、字体预设、主强调色与气泡圆角。
     */
    suspend fun updatePackMetadata(
        context: Context,
        pack: ResolvedThemePack,
        name: String,
        homeGreeting: String,
        homeSubtitle: String,
        drawerBrand: String,
        composerHint: String,
        layoutArchetype: ThemePackLayoutArchetype,
        uiFontPreset: String,
        accentArgb: Long?,
        bubbleCornerDp: Int,
        clearBundledFont: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            if (clearBundledFont) {
                invalidatePackFontCaches(dir, listOf(editablePack.manifest.assets.uiFont))
                editablePack.manifest.assets.uiFont?.let { File(dir, it.trimStart('/')).delete() }
                File(dir, "assets/ui_font.ttf").delete()
                File(dir, "assets/ui_font.otf").delete()
                File(dir, "ui_font.ttf").delete()
                File(dir, "ui_font.otf").delete()
            }
            val old = editablePack.manifest
            val updated = old.copy(
                schemaVersion = 2,
                name = name.trim().ifEmpty { old.name },
                layoutArchetype = layoutArchetype.key,
                palette = if (accentArgb != null) old.palette.copy(accentArgb = accentArgb) else old.palette,
                composer = old.composer.copy(hintText = composerHint.trim()),
                bubble = old.bubble.copy(cornerDp = bubbleCornerDp.coerceIn(6, 28)),
                copy = ThemePackCopySpec(
                    homeGreeting = homeGreeting.trim(),
                    homeSubtitle = homeSubtitle.trim(),
                    drawerBrand = drawerBrand.trim(),
                ),
                typography = old.typography.copy(uiFontPreset = uiFontPreset.trim()),
                assets = if (clearBundledFont) old.assets.copy(uiFont = null) else old.assets,
            )
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("保存主题包配置失败")
        }
    }

    private fun cloneBuiltInToLocal(context: Context, pack: ResolvedThemePack): ResolvedThemePack {
        val newId = "custom-${pack.id}-${System.currentTimeMillis() % 10000}"
        val destDir = File(localRoot(context), newId).apply { mkdirs() }
        val assetsDir = File(destDir, "assets").apply { mkdirs() }
        val am = context.assets
        val baseAssetPath = "$BUILT_IN_ASSET_ROOT/${pack.id}"
        (pack.manifest.assets.allPaths() + pack.manifest.darkAssets.allPaths()).distinct().forEach { rel ->
            val bytes = readAssetBytes(context, pack, rel) ?: return@forEach
            val out = File(destDir, rel.trimStart('/'))
            out.parentFile?.mkdirs()
            out.writeBytes(bytes)
        }
        val clonedManifest = pack.manifest.copy(
            id = newId,
            name = "${pack.manifest.name} · 自定",
            author = "本地自定义",
        )
        File(destDir, "manifest.json").writeText(serializeThemePackManifestJson(clonedManifest), Charsets.UTF_8)
        return resolveLocalDir(destDir) ?: error("复制主题包失败")
    }

    suspend fun deleteLocalPack(context: Context, packId: String): Boolean = withContext(Dispatchers.IO) {
        if (packId in BUILT_IN_IDS) return@withContext false
        val dir = File(localRoot(context), packId)
        if (dir.exists()) {
            invalidatePackFontCaches(dir)
        }
        val ok = dir.exists() && dir.deleteRecursively()
        refreshSync(context.applicationContext)
        ok
    }

    /**
     * 打包导出为 `.apsis-theme.zip`（位于 cacheDir/exports，供系统分享）。
     */
    suspend fun exportPackAsZip(context: Context, pack: ResolvedThemePack): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val exportsDir = File(context.applicationContext.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, "${pack.id}.apsis-theme.zip")
            outFile.writeBytes(buildPackZipBytes(context.applicationContext, pack))
            outFile
        }
    }

    /**
     * 打包导出为 `.apsis-theme.png` 图种主题卡（PNG 封面预览图 + 尾部追加完整 ZIP 载荷）。
     * 发给好友或存相册时是一张精美预览卡，重新导入 Apsis 时自动提取内嵌 ZIP 还原全套主题。
     */
    suspend fun exportPackAsPolyglotPng(context: Context, pack: ResolvedThemePack): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val exportsDir = File(appCtx.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, "${pack.id}.apsis-theme.png")
            val coverPng = renderPolyglotCoverPng(appCtx, pack)
            val zipBytes = buildPackZipBytes(appCtx, pack)
            FileOutputStream(outFile).use { fos ->
                fos.write(coverPng)
                fos.write(zipBytes)
            }
            outFile
        }
    }

    private fun buildPackZipBytes(context: Context, pack: ResolvedThemePack): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun putEntry(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            putEntry("manifest.json", serializeThemePackManifestJson(pack.manifest).toByteArray(Charsets.UTF_8))

            val assetPaths = (pack.manifest.assets.allPaths() + pack.manifest.darkAssets.allPaths())
                .map { it.trimStart('/') }
                .distinct()

            for (rel in assetPaths) {
                val bytes = readAssetBytes(context, pack, rel) ?: continue
                putEntry(rel, bytes)
            }
        }
        return baos.toByteArray()
    }

    private fun readAssetBytes(context: Context, pack: ResolvedThemePack, rel: String): ByteArray? {
        val clean = rel.trimStart('/')
        val candidates = listOf(clean, clean.removePrefix("assets/"), "assets/${clean.removePrefix("assets/")}").distinct()
        for (cand in candidates) {
            val bytes = runCatching {
                if (pack.isBuiltIn) {
                    context.assets.open("$BUILT_IN_ASSET_ROOT/${pack.id}/$cand").use { it.readBytes() }
                } else {
                    val f = File(pack.installedDir ?: return null, cand)
                    if (f.isFile) f.readBytes() else null
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        return null
    }

    private fun renderPolyglotCoverPng(context: Context, pack: ResolvedThemePack): ByteArray {
        val cw = 900
        val ch = 560
        val bmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val isDark = pack.manifest.suggestedMode == ThemeMode.DARK
        val bgInt = (pack.manifest.palette.canvasArgb ?: if (isDark) 0xFF121820L else 0xFFF5F1E8L).toInt()
        val accentInt = (pack.manifest.palette.accentArgb ?: 0xFF499670L).toInt()
        val fgInt = (pack.manifest.palette.fgArgb ?: if (isDark) 0xFFEEF4F6L else 0xFF1F2421L).toInt()

        canvas.drawColor(bgInt)

        // 绘制三联预览缩略窗（双模包展示：昼景主界面 / 夜景主界面 / 对话页；单模包展示：主界面 / 聊天页 / 侧滑栏）
        val rels = if (pack.isDualMode && pack.manifest.darkAssets.homeBg != null) {
            listOf(
                pack.manifest.assets.homeBg,
                pack.manifest.darkAssets.homeBg,
                pack.manifest.assets.chatBg ?: pack.manifest.darkAssets.chatBg ?: pack.manifest.assets.homeBg,
            )
        } else {
            listOf(
                pack.manifest.assets.homeBg,
                pack.manifest.assets.chatBg ?: pack.manifest.assets.homeBg,
                pack.manifest.assets.drawerBg ?: pack.manifest.assets.homeBg,
            )
        }
        val cardW = 248f
        val cardH = 380f
        val gap = 28f
        val startX = (cw - (cardW * 3 + gap * 2)) / 2f
        val topY = 42f
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = (accentInt and 0x00FFFFFF) or 0x66000000
        }

        rels.forEachIndexed { idx, rel ->
            val left = startX + idx * (cardW + gap)
            val rect = RectF(left, topY, left + cardW, topY + cardH)
            val bytes = rel?.let { readAssetBytes(context, pack, it.trimStart('/')) }
            val thumb = bytes?.let { decodeSampledBitmap(it, maxSide = 480) }
            if (thumb != null) {
                val save = canvas.save()
                val clipPath = android.graphics.Path().apply { addRoundRect(rect, 24f, 24f, android.graphics.Path.Direction.CW) }
                canvas.clipPath(clipPath)
                val sc = maxOf(cardW / thumb.width, cardH / thumb.height)
                val dw = thumb.width * sc
                val dh = thumb.height * sc
                val dst = RectF(left + (cardW - dw) / 2f, topY, left + (cardW + dw) / 2f, topY + dh)
                canvas.drawBitmap(thumb, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
                thumb.recycle()
            } else {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(left, topY, left, topY + cardH, accentInt, bgInt, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(rect, 24f, 24f, fill)
            }
            canvas.drawRoundRect(rect, 24f, 24f, borderPaint)
        }

        // 底部标题与标识
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgInt
            textSize = 34f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (fgInt and 0x00FFFFFF) or 0xAA000000.toInt()
            textSize = 22f
        }
        canvas.drawText(pack.manifest.name, startX, topY + cardH + 58f, titlePaint)
        canvas.drawText("APSIS THEME SEED (.apsis-theme.png) · ${pack.id}", startX, topY + cardH + 94f, subPaint)

        // 右下角色板圆点
        val dotColors = listOfNotNull(
            pack.manifest.palette.canvasArgb,
            pack.manifest.palette.accentArgb,
            pack.manifest.palette.accent2Argb,
            pack.manifest.palette.fgArgb,
        ).take(4)
        dotColors.forEachIndexed { idx, argb ->
            val cx = cw - startX - 18f - (dotColors.size - 1 - idx) * 36f
            val cy = topY + cardH + 74f
            canvas.drawCircle(cx, cy, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb.toInt() })
            canvas.drawCircle(cx, cy, 13f, borderPaint)
        }

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (maxOf(opts.outWidth / sample, opts.outHeight / sample) > maxSide * 2) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decOpts) ?: return null
        val curMax = maxOf(raw.width, raw.height)
        if (curMax <= maxSide) return raw
        val scale = maxSide.toFloat() / curMax.toFloat()
        val scaled = Bitmap.createScaledBitmap(
            raw,
            (raw.width * scale).toInt().coerceAtLeast(1),
            (raw.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    private fun saveBitmapAsWebp(bitmap: Bitmap, dest: File, quality: Int) {
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(dest).use { fos ->
            bitmap.compress(fmt, quality, fos)
        }
    }

    private fun extractAccentAndDarkness(bitmap: Bitmap): Pair<Long, Boolean> {
        val tiny = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        try {
            var lumSum = 0.0
            var bestSat = -1f
            var bestColor = 0xFF499670.toInt()
            val hsv = FloatArray(3)
            for (y in 0 until tiny.height) {
                for (x in 0 until tiny.width) {
                    val c = tiny.getPixel(x, y)
                    val r = ((c shr 16) and 0xFF) / 255.0
                    val g = ((c shr 8) and 0xFF) / 255.0
                    val b = (c and 0xFF) / 255.0
                    lumSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
                    android.graphics.Color.colorToHSV(c, hsv)
                    if (hsv[1] > bestSat && hsv[2] in 0.28f..0.92f) {
                        bestSat = hsv[1]
                        bestColor = c
                    }
                }
            }
            val avgLum = lumSum / (tiny.width * tiny.height)
            val isDark = avgLum < 0.42
            return ((bestColor.toLong() and 0x00FFFFFFL) or 0xFF000000L) to isDark
        } finally {
            if (tiny !== bitmap) tiny.recycle()
        }
    }
}
