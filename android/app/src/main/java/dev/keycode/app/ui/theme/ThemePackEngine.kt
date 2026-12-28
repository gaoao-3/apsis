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
import com.caverock.androidsvg.SVG
import dev.keycode.app.data.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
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
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 子主题包渲染槽位：覆盖主界面、聊天页、聊天水印、侧滑栏、顶栏、用户气泡、气泡角标、底栏、扒栏挂件与 AI 头像共 10 大槽位。
 */
enum class ThemePackSlot(val key: String, val label: String, val fileName: String, val optional: Boolean = false) {
    HOME_BG("homeBg", "主界面壁纸", "home_bg.webp"),
    CHAT_BG("chatBg", "聊天页壁纸", "chat_bg.webp"),
    CHAT_FG("chatFg", "聊天水印", "chat_fg.png", optional = true),
    DRAWER_BG("drawerBg", "侧滑栏壁纸", "drawer_bg.webp"),
    TOPBAR_BG("topbarBg", "顶栏胶囊", "topbar_bg.webp", optional = true),
    USER_BUBBLE_BG("userBubbleBg", "用户气泡", "user_bubble_bg.webp", optional = true),
    BUBBLE_CREST("bubbleCrest", "气泡角标", "bubble_crest.png", optional = true),
    COMPOSER_BG("composerBg", "底栏背景", "composer_bg.webp", optional = true),
    COMPOSER_PEEK("composerPeek", "扒栏挂件", "composer_peek.png", optional = true),
    AI_AVATAR("aiAvatar", "AI 头像", "ai_avatar.webp"),
}

/**
 * 子主题包自定义 UI 图标槽位：覆盖顶栏、底栏输入区与侧滑栏的 12 个高频核心图标。
 * 支持 SVG 矢量（自动适配深浅色/强调色）及 PNG / WebP 彩色或单色图标，并支持昼夜双模独立配置。
 */
enum class ThemePackIconSlot(
    val key: String,
    val label: String,
    val shortLabel: String,
    val fileBase: String,
) {
    MENU("menu", "菜单图标", "菜单", "menu"),
    WORKSPACE("workspace", "工作区拓展", "工作区", "workspace"),
    HOST("host", "开发主机", "主机", "host"),
    PLUS("plus", "添加附件", "附件", "plus"),
    SEND("send", "发送消息", "发送", "send"),
    STOP("stop", "停止生成", "停止", "stop"),
    MIC("mic", "语音输入", "语音", "mic"),
    NEW_CHAT("newChat", "新建对话", "新对话", "new_chat"),
    FOLDER("folder", "项目文件夹", "文件夹", "folder"),
    SEARCH("search", "搜索会话", "搜索", "search"),
    TERMINAL("terminal", "终端工具", "终端", "terminal"),
    SETTINGS("settings", "设置入口", "设置", "settings"),
    ;

    companion object {
        fun fromKey(raw: String?): ThemePackIconSlot? {
            val clean = raw?.trim() ?: return null
            return entries.firstOrNull {
                it.key.equals(clean, ignoreCase = true) || it.fileBase.equals(clean, ignoreCase = true)
            }
        }
    }
}

/**
 * 子主题包图标着色策略：
 * - AUTO：SVG 单色/currentColor 自动跟随界面字色/强调色；多色 SVG 与 PNG/WebP 保留原彩
 * - TINT：强制统一按当前界面字色/强调色着色（适合单色线条 PNG / SVG）
 * - ORIGINAL：始终保留图标原始色彩（适合彩色贴纸 / Q 版图标）
 */
enum class ThemePackIconTintMode(val key: String, val label: String) {
    AUTO("AUTO", "自动适配"),
    TINT("TINT", "跟随配色"),
    ORIGINAL("ORIGINAL", "保留原彩"),
    ;

    companion object {
        fun fromKey(raw: String?): ThemePackIconTintMode =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

@Immutable
data class ThemePackIconsSpec(
    val tintMode: String = "AUTO",
    val entries: Map<String, String> = emptyMap(),
    val appIcon: String? = null,
) {
    val hasAnyIcon: Boolean
        get() = entries.isNotEmpty() || !appIcon.isNullOrBlank()

    fun pathFor(slot: ThemePackIconSlot): String? =
        entries[slot.key] ?: entries[slot.fileBase]

    fun allPaths(): List<String> = buildList {
        entries.values.forEach { if (it.isNotBlank()) add(it) }
        appIcon?.takeIf { it.isNotBlank() }?.let(::add)
    }
}

/**
 * 子主题包昼夜互动氛围类型（120Hz 原生 Compose Canvas 轻量粒子层，零模糊）。
 */
enum class ThemePackAtmosphereKind(val key: String, val label: String) {
    NONE("NONE", "关闭"),
    LUMINOUS_RIPPLE("LUMINOUS_RIPPLE", "净光涟漪"),
    SAKURA("SAKURA", "樱瓣微风"),
    GOLD_DUST("GOLD_DUST", "和纸浮金"),
    RAIN("RAIN", "苔庭细雨"),
    FIREFLIES("FIREFLIES", "林间萤火"),
    STARFIELD("STARFIELD", "星轨流星"),
    SPIRIT_ORBS("SPIRIT_ORBS", "灵刀青萤"),
    ;

    companion object {
        fun fromKey(raw: String?): ThemePackAtmosphereKind =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

/**
 * 用户全局互动氛围强度档位。
 */
enum class ThemePackEnvironmentLevel(val key: String, val label: String, val densityScale: Float) {
    OFF("OFF", "关闭", 0f),
    GENTLE("GENTLE", "轻柔", 0.72f),
    VIVID("VIVID", "生动", 1.15f),
    ;

    companion object {
        fun fromKey(raw: String?): ThemePackEnvironmentLevel =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: GENTLE
    }
}

@Immutable
data class ThemePackEasterEggRule(
    val keywords: List<String> = emptyList(),
    val effect: String = "BURST",
    val quote: String = "",
)

@Immutable
data class ThemePackEasterEggMatch(
    val keyword: String,
    val effect: String,
    val quote: String,
)

/**
 * 子主题包互动环境配置（类 QQ 互动主题玩法）：
 * - 昼夜独立氛围粒子（atmosphere / darkAtmosphere）
 * - 2.5D 陀螺仪视差幅度（parallaxDp）
 * - 扒栏挂件轻戳随机台词与 5 连戳隐藏彩蛋台词
 * - 关键词彩蛋规则（发消息命中即绽放特效与台词）
 */
@Immutable
data class ThemePackEnvironmentSpec(
    val atmosphere: String = "",
    val darkAtmosphere: String = "",
    val tintArgb: Long? = null,
    val darkTintArgb: Long? = null,
    val parallaxDp: Int = 10,
    val companionQuotes: List<String> = emptyList(),
    val darkCompanionQuotes: List<String> = emptyList(),
    val comboQuote: String = "",
    val darkComboQuote: String = "",
    val easterEggs: List<ThemePackEasterEggRule> = emptyList(),
) {
    val hasAnyConfig: Boolean
        get() = atmosphere.isNotBlank() ||
            darkAtmosphere.isNotBlank() ||
            companionQuotes.isNotEmpty() ||
            darkCompanionQuotes.isNotEmpty() ||
            comboQuote.isNotBlank() ||
            darkComboQuote.isNotBlank() ||
            easterEggs.isNotEmpty()

    fun atmosphereFor(isDark: Boolean): ThemePackAtmosphereKind {
        val raw = if (isDark && darkAtmosphere.isNotBlank()) darkAtmosphere else atmosphere
        return ThemePackAtmosphereKind.fromKey(raw)
    }

    fun tintArgbFor(isDark: Boolean): Long? =
        if (isDark) darkTintArgb ?: tintArgb else tintArgb ?: darkTintArgb

    fun quotesFor(isDark: Boolean): List<String> =
        if (isDark && darkCompanionQuotes.isNotEmpty()) darkCompanionQuotes else companionQuotes

    fun comboQuoteFor(isDark: Boolean): String =
        if (isDark && darkComboQuote.isNotBlank()) darkComboQuote else comboQuote
}

/**
 * AI 回复承载面视觉骨架风格。
 */
enum class ThemePackAiCardChrome {
    /** 画卷折纸卡：柔雾承托 + 顶部书签强调细线 */
    FOLIO_CARD,
    /** 沉浸浮岛：大圆角通透胶囊 + 立体高光边缘 */
    FLOATING_ISLAND,
    /** 画室工作台：利落建筑方角 + 左侧 3dp 强调边轨 */
    ATELIER_RAIL,
    /** 禅意文档流：无框阅读 + 左侧极细呼吸边线 */
    ZEN_FRAMELESS,
    /** 潮玩模块舱：14dp 齐边 Bento 模块 + 1.25dp 硬质描边 + 左侧 3dp 强调轨 */
    BENTO_MODULE,
    /** 茶系柔色卡：无硬描边纯色差承托，通透护眼（Cmoera 风格） */
    SOFT_TINT,
}

enum class ThemePackHomeHeroAlignment {
    START,
    CENTER,
}

/**
 * 统一的布局骨架视觉 Token，由 [ThemePackLayoutArchetype] 派生，
 * 贯穿聊天页（顶栏 / 消息列表 / AI 卡片 / 用户气泡 / 底栏输入框）、主界面与侧边栏。
 */
@Immutable
data class ThemePackLayoutTokens(
    val archetype: ThemePackLayoutArchetype,
    val shortTrait: String,
    // 聊天列表空间节奏
    val chatHorizontalPaddingDp: Int,
    val chatItemSpacingDp: Int,
    val topSafeMultiplier: Float,
    // 顶栏几何与边距
    val topBarHorizontalPaddingDp: Int,
    val topBarCapsuleCornerDp: Int,
    val topBarOrbCornerDp: Int,
    val topBarAccentHairline: Boolean,
    // AI 回复承载面
    val aiCardChrome: ThemePackAiCardChrome,
    val aiCardCornerDp: Int,
    val aiCardTopStartCornerDp: Int,
    val aiCardAlphaMultiplier: Float,
    val aiCardHorizontalPaddingDp: Int,
    val aiCardVerticalPaddingDp: Int,
    // 用户气泡
    val userBubbleCornerOffsetDp: Int,
    val userBubbleCornerOverrideDp: Int?,
    val userBubbleSymmetrical: Boolean,
    val userBubbleBorderWidthDp: Float,
    val userBubbleAccentBorder: Boolean,
    val userBubbleAlphaMultiplier: Float,
    // 底栏输入框
    val composerCornerDp: Int,
    val composerHorizontalMarginDp: Int,
    val composerBottomMarginDp: Int,
    val composerTopAccentHairline: Boolean,
    val composerLeftAccentRail: Boolean,
    // 主界面骨架排版
    val homeHeroAlignment: ThemePackHomeHeroAlignment,
    val homeHorizontalPaddingDp: Int,
    val homeSectionSpacingDp: Int,
    val homeCardCornerDp: Int,
    val homeCardAlphaMultiplier: Float,
    val homeShowLeftAccentRail: Boolean,
    val homeCompactGlanceStrip: Boolean,
    // 侧边抽屉卡片圆角
    val drawerCardCornerDp: Int,
    // Kmeer 风格核心结构形态开关
    val useFolioStageSheet: Boolean = false,
    val useSplitOrbitDrawer: Boolean = false,
    val useRightThumbRail: Boolean = false,
    val useZenManuscript: Boolean = false,
    val useBentoStudio: Boolean = false,
)

/**
 * Apsis 原创布局骨架：控制聊天与主界面的空间结构、顶栏/底栏几何、气泡形态与卡片呼吸感。
 */
enum class ThemePackLayoutArchetype(val key: String, val label: String, val subtitle: String) {
    FOLIO_STAGE("FOLIO_STAGE", "画卷承托", "顶部画卷露头 + 整块承托大卡"),
    ORBIT_FLOAT("ORBIT_FLOAT", "沉浸浮岛", "去底板浮岛 + 三拼侧滑抽屉"),
    ATELIER_RAIL("ATELIER_RAIL", "右侧竖栏", "极简顶栏 + 右缘可折叠拇指竖条"),
    ZEN_SCROLL("ZEN_SCROLL", "禅意文档流", "无框手稿流 + 目录索引首页"),
    BENTO_STUDIO("BENTO_STUDIO", "潮玩模块舱", "14dp 齐边 Bento 画幅隔离 + 微点纯底阅读"),
    ;

    fun layoutTokens(): ThemePackLayoutTokens = when (this) {
        FOLIO_STAGE -> ThemePackLayoutTokens(
            archetype = FOLIO_STAGE,
            shortTrait = "露头画卷 · 承托大卡",
            chatHorizontalPaddingDp = 14,
            chatItemSpacingDp = 12,
            topSafeMultiplier = 1.00f,
            topBarHorizontalPaddingDp = 12,
            topBarCapsuleCornerDp = 16,
            topBarOrbCornerDp = 14,
            topBarAccentHairline = true,
            aiCardChrome = ThemePackAiCardChrome.FOLIO_CARD,
            aiCardCornerDp = 16,
            aiCardTopStartCornerDp = 5,
            aiCardAlphaMultiplier = 0.88f,
            aiCardHorizontalPaddingDp = 14,
            aiCardVerticalPaddingDp = 11,
            userBubbleCornerOffsetDp = 0,
            userBubbleCornerOverrideDp = null,
            userBubbleSymmetrical = false,
            userBubbleBorderWidthDp = 0.8f,
            userBubbleAccentBorder = false,
            userBubbleAlphaMultiplier = 1.0f,
            composerCornerDp = 22,
            composerHorizontalMarginDp = 10,
            composerBottomMarginDp = 10,
            composerTopAccentHairline = true,
            composerLeftAccentRail = false,
            homeHeroAlignment = ThemePackHomeHeroAlignment.START,
            homeHorizontalPaddingDp = 20,
            homeSectionSpacingDp = 18,
            homeCardCornerDp = 18,
            homeCardAlphaMultiplier = 1.0f,
            homeShowLeftAccentRail = false,
            homeCompactGlanceStrip = false,
            drawerCardCornerDp = 16,
            useFolioStageSheet = true,
        )

        ORBIT_FLOAT -> ThemePackLayoutTokens(
            archetype = ORBIT_FLOAT,
            shortTrait = "独立浮岛 · 三拼抽屉",
            chatHorizontalPaddingDp = 16,
            chatItemSpacingDp = 16,
            topSafeMultiplier = 1.24f,
            topBarHorizontalPaddingDp = 16,
            topBarCapsuleCornerDp = 999,
            topBarOrbCornerDp = 999,
            topBarAccentHairline = false,
            aiCardChrome = ThemePackAiCardChrome.FLOATING_ISLAND,
            aiCardCornerDp = 22,
            aiCardTopStartCornerDp = 10,
            aiCardAlphaMultiplier = 0.95f,
            aiCardHorizontalPaddingDp = 15,
            aiCardVerticalPaddingDp = 12,
            userBubbleCornerOffsetDp = 4,
            userBubbleCornerOverrideDp = null,
            userBubbleSymmetrical = false,
            userBubbleBorderWidthDp = 0.9f,
            userBubbleAccentBorder = false,
            userBubbleAlphaMultiplier = 1.0f,
            composerCornerDp = 28,
            composerHorizontalMarginDp = 16,
            composerBottomMarginDp = 12,
            composerTopAccentHairline = false,
            composerLeftAccentRail = false,
            homeHeroAlignment = ThemePackHomeHeroAlignment.CENTER,
            homeHorizontalPaddingDp = 22,
            homeSectionSpacingDp = 20,
            homeCardCornerDp = 22,
            homeCardAlphaMultiplier = 0.93f,
            homeShowLeftAccentRail = false,
            homeCompactGlanceStrip = false,
            drawerCardCornerDp = 22,
            useSplitOrbitDrawer = true,
        )

        ATELIER_RAIL -> ThemePackLayoutTokens(
            archetype = ATELIER_RAIL,
            shortTrait = "右缘竖栏 · 拇指直达",
            chatHorizontalPaddingDp = 10,
            chatItemSpacingDp = 8,
            topSafeMultiplier = 0.72f,
            topBarHorizontalPaddingDp = 10,
            topBarCapsuleCornerDp = 10,
            topBarOrbCornerDp = 10,
            topBarAccentHairline = true,
            aiCardChrome = ThemePackAiCardChrome.ATELIER_RAIL,
            aiCardCornerDp = 10,
            aiCardTopStartCornerDp = 4,
            aiCardAlphaMultiplier = 0.94f,
            aiCardHorizontalPaddingDp = 12,
            aiCardVerticalPaddingDp = 9,
            userBubbleCornerOffsetDp = 0,
            userBubbleCornerOverrideDp = 10,
            userBubbleSymmetrical = false,
            userBubbleBorderWidthDp = 1.25f,
            userBubbleAccentBorder = true,
            userBubbleAlphaMultiplier = 1.0f,
            composerCornerDp = 14,
            composerHorizontalMarginDp = 8,
            composerBottomMarginDp = 8,
            composerTopAccentHairline = false,
            composerLeftAccentRail = true,
            homeHeroAlignment = ThemePackHomeHeroAlignment.START,
            homeHorizontalPaddingDp = 14,
            homeSectionSpacingDp = 12,
            homeCardCornerDp = 12,
            homeCardAlphaMultiplier = 1.0f,
            homeShowLeftAccentRail = true,
            homeCompactGlanceStrip = false,
            drawerCardCornerDp = 10,
            useRightThumbRail = true,
        )

        ZEN_SCROLL -> ThemePackLayoutTokens(
            archetype = ZEN_SCROLL,
            shortTrait = "无框手稿 · 目录索引",
            chatHorizontalPaddingDp = 18,
            chatItemSpacingDp = 18,
            topSafeMultiplier = 0.92f,
            topBarHorizontalPaddingDp = 14,
            topBarCapsuleCornerDp = 18,
            topBarOrbCornerDp = 18,
            topBarAccentHairline = false,
            aiCardChrome = ThemePackAiCardChrome.ZEN_FRAMELESS,
            aiCardCornerDp = 12,
            aiCardTopStartCornerDp = 12,
            aiCardAlphaMultiplier = 0f,
            aiCardHorizontalPaddingDp = 10,
            aiCardVerticalPaddingDp = 4,
            userBubbleCornerOffsetDp = 0,
            userBubbleCornerOverrideDp = 12,
            userBubbleSymmetrical = true,
            userBubbleBorderWidthDp = 0.75f,
            userBubbleAccentBorder = false,
            userBubbleAlphaMultiplier = 0.88f,
            composerCornerDp = 18,
            composerHorizontalMarginDp = 14,
            composerBottomMarginDp = 10,
            composerTopAccentHairline = false,
            composerLeftAccentRail = false,
            homeHeroAlignment = ThemePackHomeHeroAlignment.CENTER,
            homeHorizontalPaddingDp = 24,
            homeSectionSpacingDp = 20,
            homeCardCornerDp = 16,
            homeCardAlphaMultiplier = 0.78f,
            homeShowLeftAccentRail = false,
            homeCompactGlanceStrip = true,
            drawerCardCornerDp = 14,
            useZenManuscript = true,
        )

        BENTO_STUDIO -> ThemePackLayoutTokens(
            archetype = BENTO_STUDIO,
            shortTrait = "14dp 齐边 · Bento 模块",
            chatHorizontalPaddingDp = 14,
            chatItemSpacingDp = 12,
            topSafeMultiplier = 0.0f,
            topBarHorizontalPaddingDp = 14,
            topBarCapsuleCornerDp = 10,
            topBarOrbCornerDp = 10,
            topBarAccentHairline = false,
            aiCardChrome = ThemePackAiCardChrome.BENTO_MODULE,
            aiCardCornerDp = 12,
            aiCardTopStartCornerDp = 12,
            aiCardAlphaMultiplier = 1.0f,
            aiCardHorizontalPaddingDp = 14,
            aiCardVerticalPaddingDp = 11,
            userBubbleCornerOffsetDp = 0,
            userBubbleCornerOverrideDp = 12,
            userBubbleSymmetrical = false,
            userBubbleBorderWidthDp = 1.5f,
            userBubbleAccentBorder = true,
            userBubbleAlphaMultiplier = 1.0f,
            composerCornerDp = 16,
            composerHorizontalMarginDp = 14,
            composerBottomMarginDp = 10,
            composerTopAccentHairline = false,
            composerLeftAccentRail = false,
            homeHeroAlignment = ThemePackHomeHeroAlignment.START,
            homeHorizontalPaddingDp = 14,
            homeSectionSpacingDp = 10,
            homeCardCornerDp = 14,
            homeCardAlphaMultiplier = 1.0f,
            homeShowLeftAccentRail = false,
            homeCompactGlanceStrip = false,
            drawerCardCornerDp = 11,
            useBentoStudio = true,
        )
    }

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
    val style: String = "",
    val hintText: String = "",
    val cornerDp: Int = 28,
    val borderArgb: Long? = null,
    val bgAlpha: Float = 0.34f,
    val peekHeightDp: Int = 58,
)

/**
 * 输入框通用视觉形制（由主题包 manifest `composer.style` 定义，零角色硬编码）：
 * - DEFAULT：液态胶囊（原生圆润胶囊 + 柔和遥测顶条 + 标准下拉面板）
 * - Y2K_WINDOW：Y2K 糖果视窗（粉青/主题双色渐变千禧标题顶栏 + `— □ ✦` 窗控微标 + 方圆键帽 + `QUICK_ADD` 2×4 图标格）
 */
enum class ThemePackComposerStyle(val key: String, val label: String) {
    DEFAULT("DEFAULT", "液态胶囊"),
    Y2K_WINDOW("Y2K_WINDOW", "Y2K 糖果视窗"),
    ;

    companion object {
        fun fromKeyOrNull(raw: String?): ThemePackComposerStyle? {
            val clean = raw?.trim()?.uppercase(Locale.US) ?: return null
            if (clean.isEmpty()) return null
            return when (clean) {
                "Y2K_WINDOW", "Y2K_CANDY", "Y2K", "CANDY_WINDOW" -> Y2K_WINDOW
                "DEFAULT", "LIQUID", "CAPSULE", "STANDARD" -> DEFAULT
                else -> entries.firstOrNull { it.key == clean }
            }
        }
    }
}

/**
 * 聊天气泡通用内置视觉形制（零角色硬编码，5 套通用骨架/原生语言，均由 120Hz 原生 GPU Canvas 矢量绘出）：
 * - DEFAULT：液态轻棱 · 20dp 鹅卵石轮廓 + S 曲率连续现代气尾
 * - WASHI_FOLIO：画卷折笺 · 昼微折纸角与书斋细框 / 夜柔光与细雨微丝
 * - ORBIT_PRISM：星仪棱镜 · 昼45°切角四芒星 / 夜双切角天文舱窗与星轨弧
 * - ATELIER_BLUEPRINT：工程蓝图 · 建筑小方角 + 右侧 3dp 标尺 + 制图微准星
 * - ZEN_MANUSCRIPT：禅意批注 · 无气泡通栏手稿批注块 + 左侧渐变墨韵引线
 *
 * 角色专属装饰（如红伞、刀穗、蝴蝶结等）一律通过主题包自有 `bubbleCrest`（SVG/PNG 角标）或
 * `userBubbleBg` + `sliceInsetsDp`（真 9-Slice 九宫格皮肤）外置提供，不在 App 内核硬编码。
 */
enum class ThemePackBubbleStyle(val key: String, val label: String) {
    DEFAULT("DEFAULT", "液态轻棱"),
    Y2K_ACRYLIC("Y2K_ACRYLIC", "Y2K 双框亚克力"),
    WASHI_FOLIO("WASHI_FOLIO", "画卷折笺"),
    ORBIT_PRISM("ORBIT_PRISM", "星仪棱镜"),
    ATELIER_BLUEPRINT("ATELIER_BLUEPRINT", "工程蓝图"),
    ZEN_MANUSCRIPT("ZEN_MANUSCRIPT", "禅意批注"),
    ;

    companion object {
        fun fromKeyOrNull(raw: String?): ThemePackBubbleStyle? {
            val clean = raw?.trim()?.uppercase() ?: return null
            if (clean.isEmpty()) return null
            return when (clean) {
                "Y2K_ACRYLIC", "Y2K_WINDOW", "Y2K", "ACRYLIC" -> Y2K_ACRYLIC
                else -> entries.firstOrNull { it.key == clean }
            }
        }
    }
}

@Immutable
data class ThemePackBubbleSpec(
    val cornerDp: Int = 18,
    val asymmetricTail: Boolean = true,
    val bgAlpha: Float = 0.42f,
    val borderArgb: Long? = null,
    val style: String = "",
    val sliceInsetsDp: Int = 0,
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
    val codeFontPreset: String = "",
    val fontWeightOffset: Int? = null,
    val fontSizeScale: Float? = null,
    val lineHeightMultiplier: Float? = null,
    val letterSpacingEm: Float? = null,
) {
    val hasAnyOverride: Boolean
        get() = uiFontPreset.isNotBlank() ||
            codeFontPreset.isNotBlank() ||
            fontWeightOffset != null ||
            fontSizeScale != null ||
            lineHeightMultiplier != null ||
            letterSpacingEm != null
}

@Immutable
data class ThemePackAssetsSpec(
    val homeBg: String? = null,
    val chatBg: String? = null,
    val chatFg: String? = null,
    val drawerBg: String? = null,
    val topbarBg: String? = null,
    val userBubbleBg: String? = null,
    val bubbleCrest: String? = null,
    val composerBg: String? = null,
    val composerPeek: String? = null,
    val aiAvatar: String? = null,
    val aiAvatarAlt: String? = null,
    val uiFont: String? = null,
    val codeFont: String? = null,
) {
    val hasAnyAsset: Boolean
        get() = homeBg != null || chatBg != null || chatFg != null || drawerBg != null ||
            topbarBg != null || userBubbleBg != null || bubbleCrest != null ||
            composerBg != null || composerPeek != null || aiAvatar != null || aiAvatarAlt != null

    fun allPaths(): List<String> = listOfNotNull(
        homeBg, chatBg, chatFg, drawerBg, topbarBg, userBubbleBg, bubbleCrest,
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
    val icons: ThemePackIconsSpec = ThemePackIconsSpec(),
    val darkIcons: ThemePackIconsSpec = ThemePackIconsSpec(),
    val environment: ThemePackEnvironmentSpec = ThemePackEnvironmentSpec(),
) {
    val composerHint: String get() = composer.hintText
    val resolvedLayout: ThemePackLayoutArchetype get() = ThemePackLayoutArchetype.fromKey(layoutArchetype)
    val isDualMode: Boolean
        get() = suggestedMode == ThemeMode.SYSTEM ||
            darkPalette.hasAnyColor ||
            darkAssets.hasAnyAsset ||
            darkIcons.hasAnyIcon

    fun iconTintModeFor(isDark: Boolean): ThemePackIconTintMode {
        val raw = if (isDark && darkIcons.hasAnyIcon && darkIcons.tintMode.isNotBlank()) {
            darkIcons.tintMode
        } else {
            icons.tintMode
        }
        return ThemePackIconTintMode.fromKey(raw)
    }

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
    val chatFgModel: Any? = null,
    val drawerBgModel: Any? = null,
    val topbarBgModel: Any? = null,
    val userBubbleBgModel: Any? = null,
    val bubbleCrestModel: Any? = null,
    val composerBgModel: Any? = null,
    val composerPeekModel: Any? = null,
    val aiAvatarModel: Any? = null,
    val aiAvatarAltModel: Any? = null,
    val darkHomeBgModel: Any? = null,
    val darkChatBgModel: Any? = null,
    val darkChatFgModel: Any? = null,
    val darkDrawerBgModel: Any? = null,
    val darkTopbarBgModel: Any? = null,
    val darkUserBubbleBgModel: Any? = null,
    val darkBubbleCrestModel: Any? = null,
    val darkComposerBgModel: Any? = null,
    val darkComposerPeekModel: Any? = null,
    val darkAiAvatarModel: Any? = null,
    val darkAiAvatarAltModel: Any? = null,
    val uiFontFile: File? = null,
    val codeFontFile: File? = null,
    val iconModels: Map<ThemePackIconSlot, Any> = emptyMap(),
    val darkIconModels: Map<ThemePackIconSlot, Any> = emptyMap(),
    val appIconModel: Any? = null,
    val darkAppIconModel: Any? = null,
    val installedDir: File? = null,
    val installedAtMillis: Long = 0L,
    val layoutDsl: ThemePackLayoutDsl? = null,
) {
    val id: String get() = manifest.id
    val hasAltAvatar: Boolean get() = aiAvatarAltModel != null || darkAiAvatarAltModel != null
    val hasTypographyOverrides: Boolean
        get() = uiFontFile != null || codeFontFile != null || manifest.typography.hasAnyOverride

    fun typographySummary(): String {
        val parts = mutableListOf<String>()
        val typo = manifest.typography
        when {
            uiFontFile != null -> parts += "包内正文字体"
            typo.uiFontPreset.isNotBlank() -> {
                val preset = UiFontPreset.entries.firstOrNull { it.key.equals(typo.uiFontPreset, ignoreCase = true) }
                parts += "正文 ${preset?.label ?: typo.uiFontPreset}"
            }
        }
        when {
            codeFontFile != null -> parts += "包内代码字体"
            typo.codeFontPreset.isNotBlank() -> {
                val preset = CodeFontPreset.fromKeyOrNull(typo.codeFontPreset)
                parts += "代码 ${preset?.label ?: typo.codeFontPreset}"
            }
        }
        typo.fontWeightOffset?.let { off ->
            val step = FontWeightStep.fromOffset(off)
            parts += "字重 ${step.label}"
        }
        typo.fontSizeScale?.let { scale ->
            parts += "字号 ${kotlin.math.round(scale * 100f).toInt()}%"
        }
        typo.lineHeightMultiplier?.let { lh ->
            parts += "行高 ${"%.2f".format(lh)}x"
        }
        typo.letterSpacingEm?.let { ls ->
            val sign = if (ls > 0f) "+" else ""
            parts += "字距 ${sign}${"%.2f".format(ls)}em"
        }
        return if (parts.isEmpty()) "未指定字体，沿用全局设置" else parts.joinToString(" · ")
    }
    val isDualMode: Boolean
        get() = manifest.isDualMode ||
            darkHomeBgModel != null ||
            darkChatBgModel != null ||
            darkChatFgModel != null ||
            darkDrawerBgModel != null ||
            darkIconModels.isNotEmpty()

    fun iconModelFor(slot: ThemePackIconSlot, isDark: Boolean = false): Any? =
        if (isDark) darkIconModels[slot] ?: iconModels[slot] else iconModels[slot] ?: darkIconModels[slot]

    fun appIconModelFor(isDark: Boolean = false): Any? =
        if (isDark) {
            darkAppIconModel ?: appIconModel ?: modelFor(ThemePackSlot.AI_AVATAR, isDark = true)
        } else {
            appIconModel ?: darkAppIconModel ?: modelFor(ThemePackSlot.AI_AVATAR, isDark = false)
        }

    fun hasExplicitAppIcon(isDark: Boolean = false): Boolean =
        if (isDark) darkAppIconModel != null || appIconModel != null else appIconModel != null || darkAppIconModel != null

    fun customIconCountFor(isDark: Boolean = false): Int =
        ThemePackIconSlot.entries.count { iconModelFor(it, isDark = isDark) != null }

    fun modelFor(slot: ThemePackSlot, useAltAvatar: Boolean = false, isDark: Boolean = false): Any? {
        if (isDark) {
            val darkPick = when (slot) {
                ThemePackSlot.HOME_BG -> darkHomeBgModel ?: darkChatBgModel
                ThemePackSlot.CHAT_BG -> darkChatBgModel ?: darkHomeBgModel
                ThemePackSlot.CHAT_FG -> darkChatFgModel
                ThemePackSlot.DRAWER_BG -> darkDrawerBgModel ?: darkChatBgModel ?: darkHomeBgModel
                ThemePackSlot.TOPBAR_BG -> darkTopbarBgModel
                ThemePackSlot.USER_BUBBLE_BG -> darkUserBubbleBgModel
                ThemePackSlot.BUBBLE_CREST -> darkBubbleCrestModel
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
            ThemePackSlot.CHAT_FG -> chatFgModel ?: darkChatFgModel
            ThemePackSlot.DRAWER_BG -> drawerBgModel ?: chatBgModel ?: homeBgModel ?: darkDrawerBgModel
            ThemePackSlot.TOPBAR_BG -> topbarBgModel ?: darkTopbarBgModel
            ThemePackSlot.USER_BUBBLE_BG -> userBubbleBgModel ?: darkUserBubbleBgModel
            ThemePackSlot.BUBBLE_CREST -> bubbleCrestModel ?: darkBubbleCrestModel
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
    val showComposerPeek: Boolean = true,
    val useAltAvatar: Boolean = false,
    val applyPalette: Boolean = true,
    val applyTypography: Boolean = true,
    val environmentLevel: String = ThemePackEnvironmentLevel.GENTLE.key,
    val parallaxEnabled: Boolean = true,
)

@Immutable
data class ThemePackImportPreview(
    val manifest: ThemePackManifest,
    val isPolyglotPng: Boolean,
    val fileSizeBytes: Long,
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

    /** 外部主题包可选自带的气泡边角徽标（SVG / PNG，支持昼夜双模独立配置）。 */
    val effectiveBubbleCrestModel: Any?
        get() = pack.modelFor(ThemePackSlot.BUBBLE_CREST, isDark = isDark)

    val effectiveComposerBgModel: Any?
        get() = pack.modelFor(ThemePackSlot.COMPOSER_BG, isDark = isDark)

    val effectiveComposerPeekModel: Any?
        get() = if (overrides.showComposerPeek) pack.modelFor(ThemePackSlot.COMPOSER_PEEK, isDark = isDark) else null

    /** 聊天页透明前景水印贴图（居中 Q 版/徽纹，支持昼夜双模独立配置）。 */
    val effectiveChatFgModel: Any?
        get() = pack.modelFor(ThemePackSlot.CHAT_FG, isDark = isDark)

    fun effectiveIconModel(slot: ThemePackIconSlot): Any? =
        pack.iconModelFor(slot, isDark = isDark)

    val effectiveIconTintMode: ThemePackIconTintMode
        get() = pack.manifest.iconTintModeFor(isDark)

    val effectiveAppIconModel: Any?
        get() = pack.appIconModelFor(isDark = isDark)

    val effectiveEnvironmentLevel: ThemePackEnvironmentLevel
        get() = ThemePackEnvironmentLevel.fromKey(overrides.environmentLevel)

    val effectiveAtmosphere: ThemePackAtmosphereKind
        get() {
            if (effectiveEnvironmentLevel == ThemePackEnvironmentLevel.OFF) return ThemePackAtmosphereKind.NONE
            val env = pack.manifest.environment
            val rawExplicit = if (isDark && env.darkAtmosphere.isNotBlank()) env.darkAtmosphere else env.atmosphere
            if (rawExplicit.isNotBlank()) return ThemePackAtmosphereKind.fromKey(rawExplicit)
            // 未显式声明互动氛围的旧包默认赋予极克制的昼夜微光氛围，避免空荡
            return if (isDark) ThemePackAtmosphereKind.FIREFLIES else ThemePackAtmosphereKind.GOLD_DUST
        }

    val effectiveParallaxDp: Int
        get() = if (overrides.parallaxEnabled) pack.manifest.environment.parallaxDp.coerceIn(0, 18) else 0

    val effectiveCompanionQuotes: List<String>
        get() = pack.manifest.environment.quotesFor(isDark).ifEmpty {
            if (isDark) {
                listOf("夜深了，注意护眼哦～", "灵感正在运转中 ✨", "轻轻划动背景试试看！")
            } else {
                listOf("今天想一起构建些什么？", "点我一下，陪你写代码～", "试着倾斜手机看看景深变化！")
            }
        }

    val effectiveComboQuote: String
        get() = pack.manifest.environment.comboQuoteFor(isDark).ifBlank {
            if (isDark) "隐藏彩蛋触发！夜幕星光全开 ✨" else "隐藏彩蛋触发！今日好运拉满 ✨"
        }

    val effectiveComposerHint: String?
        get() = pack.manifest.composerHintFor(isDark).takeIf { it.isNotBlank() }

    val effectiveHomeGreeting: String?
        get() = pack.manifest.copyFor(isDark).homeGreeting.takeIf { it.isNotBlank() }

    val effectiveHomeSubtitle: String?
        get() = pack.manifest.copyFor(isDark).homeSubtitle.takeIf { it.isNotBlank() }

    val effectiveDrawerBrand: String?
        get() = pack.manifest.copyFor(isDark).drawerBrand.takeIf { it.isNotBlank() }

    /** 布局骨架严格与主题包绑定；若自带 Schema v4 `layout.json` 则优先由热插 DSL 驱动。 */
    val layoutDsl: ThemePackLayoutDsl?
        get() = pack.layoutDsl

    val hasDynamicLayout: Boolean
        get() = layoutDsl != null

    val effectiveLayout: ThemePackLayoutArchetype
        get() = pack.manifest.resolvedLayout

    val layoutTokens: ThemePackLayoutTokens
        get() = layoutDsl?.toLayoutTokens(effectiveLayout) ?: effectiveLayout.layoutTokens()

    fun effectiveBackdropFor(section: String): DslBackdropSpec? =
        layoutDsl?.effectiveBackdrop(section, isDark)

    /** 仅按 manifest 显式材质风格与输入框风格解析面板渲染材质（未声明时默认原生液态玻璃）。 */
    val effectiveMaterialStyle: dev.keycode.app.data.GlassMaterialMode
        get() {
            dev.keycode.app.data.GlassMaterialMode.fromKeyOrNull(pack.manifest.materialStyle)?.let { return it }
            if (ThemePackComposerStyle.fromKeyOrNull(pack.manifest.composer.style) == ThemePackComposerStyle.Y2K_WINDOW) {
                return dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW
            }
            return dev.keycode.app.data.GlassMaterialMode.LIQUID_GLASS
        }

    /** 仅按 manifest `composer.style` 解析输入框形制（若仅声明了 Y2K 视窗材质则自动联动，默认标准液态胶囊）。 */
    val effectiveComposerStyle: ThemePackComposerStyle
        get() {
            ThemePackComposerStyle.fromKeyOrNull(pack.manifest.composer.style)?.let { return it }
            if (dev.keycode.app.data.GlassMaterialMode.fromKeyOrNull(pack.manifest.materialStyle) == dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW) {
                return ThemePackComposerStyle.Y2K_WINDOW
            }
            return ThemePackComposerStyle.DEFAULT
        }

    /** 仅按 manifest 显式气泡形制、材质风格、官方内置主题包 ID 与绑定骨架解析通用气泡风格（绝不按氛围猜测外部角色）。 */
    val effectiveBubbleStyle: ThemePackBubbleStyle
        get() {
            ThemePackBubbleStyle.fromKeyOrNull(pack.manifest.bubble.style)?.let { return it }
            if (effectiveMaterialStyle == dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW) {
                return ThemePackBubbleStyle.Y2K_ACRYLIC
            }
            return when {
                pack.id == "apsis-001-washi-folio" -> ThemePackBubbleStyle.WASHI_FOLIO
                pack.id == "apsis-002-orbit-starlight" -> ThemePackBubbleStyle.ORBIT_PRISM
                effectiveLayout == ThemePackLayoutArchetype.ATELIER_RAIL -> ThemePackBubbleStyle.ATELIER_BLUEPRINT
                effectiveLayout == ThemePackLayoutArchetype.ZEN_SCROLL -> ThemePackBubbleStyle.ZEN_MANUSCRIPT
                effectiveLayout == ThemePackLayoutArchetype.ORBIT_FLOAT -> ThemePackBubbleStyle.ORBIT_PRISM
                effectiveLayout == ThemePackLayoutArchetype.FOLIO_STAGE -> ThemePackBubbleStyle.WASHI_FOLIO
                effectiveLayout == ThemePackLayoutArchetype.BENTO_STUDIO -> ThemePackBubbleStyle.Y2K_ACRYLIC
                else -> ThemePackBubbleStyle.DEFAULT
            }
        }

    val effectiveAccent2Color: Color?
        get() = pack.manifest.paletteFor(isDark).accent2Argb?.let(::Color)

    val effectiveAccent3Color: Color?
        get() = pack.manifest.paletteFor(isDark).accent3Argb?.let(::Color)

    val effectiveBubbleCornerDp: Int
        get() = pack.manifest.bubble.cornerDp.coerceIn(6, 28)

    val effectiveComposerBgAlpha: Float
        get() = pack.manifest.composer.bgAlpha.coerceIn(0.08f, 0.85f)

    val effectiveScrimAlpha: Float
        get() = pack.manifest.stage.scrimAlpha.coerceIn(0f, 0.50f)

    val effectiveTopSafeDp: Int
        get() = pack.manifest.stage.topSafeDp.coerceIn(0, 220)

    /** 经过当前布局骨架缩放比例校正后的顶部安全窗高度。 */
    val effectiveScaledTopSafeDp: Int
        get() = (effectiveTopSafeDp * layoutTokens.topSafeMultiplier).toInt().coerceIn(0, 260)

    val effectiveCardAlpha: Float
        get() = pack.manifest.stage.cardAlpha.coerceIn(0.62f, 1.0f)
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
        style = compObj?.str("style", "composerStyle").orEmpty(),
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
        style = bubbleObj?.str("style").orEmpty(),
        sliceInsetsDp = ((bubbleObj?.get("sliceInsetsDp") as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 48),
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
        codeFontPreset = typoObj?.str("codeFontPreset", "codePreset").orEmpty(),
        fontWeightOffset = (typoObj?.get("fontWeightOffset") as? JsonPrimitive)?.intOrNull?.coerceIn(-100, 300),
        fontSizeScale = ((typoObj?.get("fontSizeScale") ?: typoObj?.get("sizeScale")) as? JsonPrimitive)
            ?.floatOrNull
            ?.coerceIn(0.85f, 1.20f),
        lineHeightMultiplier = ((typoObj?.get("lineHeightMultiplier") ?: typoObj?.get("lineHeightScale")) as? JsonPrimitive)
            ?.floatOrNull
            ?.coerceIn(0.90f, 1.25f),
        letterSpacingEm = ((typoObj?.get("letterSpacingEm") ?: typoObj?.get("letterSpacing")) as? JsonPrimitive)
            ?.floatOrNull
            ?.coerceIn(-0.02f, 0.08f),
    )

    fun safeAssetPath(raw: String?): String? = raw?.let(::sanitizeZipEntryRelativePath)

    fun parseAssets(assetsObj: JsonObject?): ThemePackAssetsSpec = if (assetsObj != null) {
        ThemePackAssetsSpec(
            homeBg = safeAssetPath(assetsObj.str("homeBg", "homeBackground")),
            chatBg = safeAssetPath(assetsObj.str("chatBg", "chatBackground")),
            chatFg = safeAssetPath(assetsObj.str("chatFg", "chatForeground", "chatWatermark")),
            drawerBg = safeAssetPath(assetsObj.str("drawerBg", "drawerBackground")),
            topbarBg = safeAssetPath(assetsObj.str("topbarBg", "topbarBackground")),
            userBubbleBg = safeAssetPath(assetsObj.str("userBubbleBg", "bubbleBg")),
            bubbleCrest = safeAssetPath(assetsObj.str("bubbleCrest", "userBubbleCrest")),
            composerBg = safeAssetPath(assetsObj.str("composerBg", "composerBackground", "inputBg")),
            composerPeek = safeAssetPath(assetsObj.str("composerPeek", "composerSticker", "inputPeek")),
            aiAvatar = safeAssetPath(assetsObj.str("aiAvatar", "avatar")),
            aiAvatarAlt = safeAssetPath(assetsObj.str("aiAvatarAlt", "avatarAlt")),
            uiFont = safeAssetPath(assetsObj.str("uiFont", "font")),
            codeFont = safeAssetPath(assetsObj.str("codeFont")),
        )
    } else {
        ThemePackAssetsSpec()
    }
    val assets = parseAssets(root.obj("assets", "lightAssets"))
    val darkAssets = parseAssets(root.obj("darkAssets", "assetsDark"))

    fun parseIcons(iconsObj: JsonObject?): ThemePackIconsSpec {
        if (iconsObj == null) return ThemePackIconsSpec()
        val tintMode = ThemePackIconTintMode.fromKey(iconsObj.str("tintMode", "colorMode")).key
        val appIcon = safeAssetPath(iconsObj.str("appIcon", "launcherIcon"))
        val map = linkedMapOf<String, String>()
        for (slot in ThemePackIconSlot.entries) {
            val rel = safeAssetPath(iconsObj.str(slot.key, slot.fileBase))
            if (!rel.isNullOrBlank()) {
                map[slot.key] = rel
            }
        }
        return ThemePackIconsSpec(
            tintMode = tintMode,
            entries = map,
            appIcon = appIcon,
        )
    }
    val icons = parseIcons(root.obj("icons", "lightIcons"))
    val darkIcons = parseIcons(root.obj("darkIcons", "iconsDark"))

    val envObj = root.obj("environment", "interactive")
    fun JsonObject.strList(vararg keys: String): List<String> {
        for (k in keys) {
            val arr = this[k] as? JsonArray ?: continue
            val list = arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }
    val easterEggs = (envObj?.get("easterEggs") as? JsonArray)?.take(24)?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val kws = obj.strList("keywords", "words").take(12)
        if (kws.isEmpty()) return@mapNotNull null
        ThemePackEasterEggRule(
            keywords = kws,
            effect = obj.str("effect") ?: "BURST",
            quote = obj.str("quote").orEmpty().take(120),
        )
    }.orEmpty()
    val environment = if (envObj != null) {
        ThemePackEnvironmentSpec(
            atmosphere = envObj.str("atmosphere", "dayAtmosphere").orEmpty(),
            darkAtmosphere = envObj.str("darkAtmosphere", "nightAtmosphere").orEmpty(),
            tintArgb = envObj.str("tint", "particleTint")?.let(::parseHexColor),
            darkTintArgb = envObj.str("darkTint", "darkParticleTint")?.let(::parseHexColor),
            parallaxDp = ((envObj["parallaxDp"] as? JsonPrimitive)?.intOrNull ?: 10).coerceIn(0, 18),
            companionQuotes = envObj.strList("companionQuotes", "quotes").take(16),
            darkCompanionQuotes = envObj.strList("darkCompanionQuotes", "darkQuotes").take(16),
            comboQuote = envObj.str("comboQuote").orEmpty().take(120),
            darkComboQuote = envObj.str("darkComboQuote").orEmpty().take(120),
            easterEggs = easterEggs,
        )
    } else {
        ThemePackEnvironmentSpec()
    }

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
        icons = icons,
        darkIcons = darkIcons,
        environment = environment,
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
        a.chatFg?.let { put("chatFg", it) }
        a.drawerBg?.let { put("drawerBg", it) }
        a.topbarBg?.let { put("topbarBg", it) }
        a.userBubbleBg?.let { put("userBubbleBg", it) }
        a.bubbleCrest?.let { put("bubbleCrest", it) }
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
                if (manifest.composer.style.isNotBlank()) put("style", manifest.composer.style)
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
                if (manifest.bubble.style.isNotBlank()) put("style", manifest.bubble.style)
                if (manifest.bubble.sliceInsetsDp > 0) put("sliceInsetsDp", manifest.bubble.sliceInsetsDp)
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
        if (manifest.typography.hasAnyOverride) {
            put(
                "typography",
                buildJsonObject {
                    if (manifest.typography.uiFontPreset.isNotBlank()) put("uiFontPreset", manifest.typography.uiFontPreset)
                    if (manifest.typography.codeFontPreset.isNotBlank()) put("codeFontPreset", manifest.typography.codeFontPreset)
                    manifest.typography.fontWeightOffset?.let { put("fontWeightOffset", it) }
                    manifest.typography.fontSizeScale?.let { put("fontSizeScale", it) }
                    manifest.typography.lineHeightMultiplier?.let { put("lineHeightMultiplier", it) }
                    manifest.typography.letterSpacingEm?.let { put("letterSpacingEm", it) }
                },
            )
        }
        put("assets", buildAssetsJson(manifest.assets))
        if (manifest.darkAssets.hasAnyAsset) {
            put("darkAssets", buildAssetsJson(manifest.darkAssets))
        }
        fun buildIconsJson(ic: ThemePackIconsSpec): JsonObject = buildJsonObject {
            if (ic.tintMode.isNotBlank() && ic.tintMode != "AUTO") {
                put("tintMode", ic.tintMode)
            }
            ic.appIcon?.takeIf { it.isNotBlank() }?.let { put("appIcon", it) }
            ThemePackIconSlot.entries.forEach { slot ->
                ic.pathFor(slot)?.takeIf { it.isNotBlank() }?.let { put(slot.key, it) }
            }
        }
        if (manifest.icons.hasAnyIcon || manifest.icons.tintMode != "AUTO") {
            put("icons", buildIconsJson(manifest.icons))
        }
        if (manifest.darkIcons.hasAnyIcon || (manifest.darkIcons.tintMode != "AUTO" && manifest.darkIcons.tintMode != manifest.icons.tintMode)) {
            put("darkIcons", buildIconsJson(manifest.darkIcons))
        }
        val env = manifest.environment
        if (env.hasAnyConfig) {
            put(
                "environment",
                buildJsonObject {
                    if (env.atmosphere.isNotBlank()) put("atmosphere", env.atmosphere)
                    if (env.darkAtmosphere.isNotBlank()) put("darkAtmosphere", env.darkAtmosphere)
                    env.tintArgb?.let { put("tint", formatHexColor(it)) }
                    env.darkTintArgb?.let { put("darkTint", formatHexColor(it)) }
                    put("parallaxDp", env.parallaxDp)
                    if (env.companionQuotes.isNotEmpty()) {
                        put("companionQuotes", buildJsonArray { env.companionQuotes.forEach { add(JsonPrimitive(it)) } })
                    }
                    if (env.darkCompanionQuotes.isNotEmpty()) {
                        put("darkCompanionQuotes", buildJsonArray { env.darkCompanionQuotes.forEach { add(JsonPrimitive(it)) } })
                    }
                    if (env.comboQuote.isNotBlank()) put("comboQuote", env.comboQuote)
                    if (env.darkComboQuote.isNotBlank()) put("darkComboQuote", env.darkComboQuote)
                    if (env.easterEggs.isNotEmpty()) {
                        put(
                            "easterEggs",
                            buildJsonArray {
                                env.easterEggs.forEach { rule ->
                                    add(
                                        buildJsonObject {
                                            put("keywords", buildJsonArray { rule.keywords.forEach { add(JsonPrimitive(it)) } })
                                            put("effect", rule.effect)
                                            if (rule.quote.isNotBlank()) put("quote", rule.quote)
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
    }
    return themePackJson.encodeToString(JsonObject.serializer(), obj)
}

private val BUILT_IN_EASTER_EGG_RULES: List<ThemePackEasterEggRule> = listOf(
    ThemePackEasterEggRule(
        keywords = listOf("发版", "发布", "release", "lgtm", "全绿", "上线"),
        effect = "CELEBRATE",
        quote = "发版顺利，全绿起飞 ✨",
    ),
    ThemePackEasterEggRule(
        keywords = listOf("晚安", "睡觉", "早点睡", "good night"),
        effect = "METEOR",
        quote = "晚安，祝你好梦 🌙",
    ),
    ThemePackEasterEggRule(
        keywords = listOf("早安", "早上好", "good morning"),
        effect = "BURST",
        quote = "早安！元气满满开始新的一天 ☀️",
    ),
)

/**
 * 匹配聊天发送内容中的关键词彩蛋（优先主题包自定义规则，其次内置通用彩蛋）。
 */
fun matchThemePackEasterEgg(
    text: String,
    manifest: ThemePackManifest?,
): ThemePackEasterEggMatch? {
    val clean = text.trim()
    if (clean.isEmpty()) return null
    val lower = clean.lowercase(Locale.US)
    val packRules = manifest?.environment?.easterEggs.orEmpty()
    for (rule in packRules + BUILT_IN_EASTER_EGG_RULES) {
        val hit = rule.keywords.firstOrNull { kw ->
            val k = kw.trim()
            k.isNotEmpty() && lower.contains(k.lowercase(Locale.US))
        }
        if (hit != null) {
            return ThemePackEasterEggMatch(
                keyword = hit,
                effect = rule.effect,
                quote = rule.quote,
            )
        }
    }
    return null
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

fun isThemePackArchiveName(filename: String): Boolean {
    val lower = filename.trim().lowercase(Locale.ROOT)
    return lower.endsWith(".apsis-theme.zip") ||
        lower.endsWith(".apsis-theme.png") ||
        lower.endsWith(".cmo.png")
}

fun isThemePackArchive(filename: String, bytes: ByteArray): Boolean =
    isThemePackArchiveName(filename) && findZipPayloadOffset(bytes) >= 0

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

private val themePackManagedFileKeyCache = ConcurrentHashMap<String, String>()

internal fun precomputeThemePackDirFileKeys(dir: File) {
    val prefix = dir.absolutePath + File.separator
    themePackManagedFileKeyCache.keys.removeIf { it.startsWith(prefix) }
    runCatching {
        dir.walkTopDown().maxDepth(4).forEach { f ->
            if (f.isFile) {
                themePackManagedFileKeyCache[f.absolutePath] = "${f.absolutePath}#${f.lastModified()}#${f.length()}"
            }
        }
    }
}

internal fun invalidateThemePackDirFileKeys(dir: File) {
    val prefix = dir.absolutePath + File.separator
    themePackManagedFileKeyCache.keys.removeIf { it.startsWith(prefix) }
}

/**
 * 为本地文件生成包含 lastModified 与文件大小的稳定缓存签名，避免原地换图/同 ID 重导后 Coil 与 Compose 命中旧缓存。
 * 主题包托管目录内的文件在 IO 线程预热缓存，UI 重组热路径零 `File.stat()` 系统调用。
 */
fun themePackModelCacheKey(model: Any?): String? = when (model) {
    null -> null
    is File -> themePackManagedFileKeyCache[model.absolutePath]
        ?: "${model.absolutePath}#${model.lastModified()}#${model.length()}"
    else -> model.toString()
}

/**
 * 列出可选槽位在本地包目录中可能存在的全部扩展名变体路径，供彻底清除槽位图片使用。
 */
fun optionalSlotCandidateRelativePaths(slot: ThemePackSlot): List<String> {
    val base = when (slot) {
        ThemePackSlot.CHAT_FG -> "chat_fg"
        ThemePackSlot.TOPBAR_BG -> "topbar_bg"
        ThemePackSlot.USER_BUBBLE_BG -> "user_bubble_bg"
        ThemePackSlot.BUBBLE_CREST -> "bubble_crest"
        ThemePackSlot.COMPOSER_BG -> "composer_bg"
        ThemePackSlot.COMPOSER_PEEK -> "composer_peek"
        else -> return emptyList()
    }
    val exts = if (slot == ThemePackSlot.BUBBLE_CREST) {
        listOf("svg", "png", "webp", "jpg", "jpeg")
    } else {
        listOf("webp", "png", "jpg", "jpeg")
    }
    return buildList {
        add(slot.fileName)
        add("assets/${slot.fileName}")
        exts.forEach { ext ->
            add("$base.$ext")
            add("assets/$base.$ext")
        }
    }.distinct()
}

/** 计算 WCAG 2.1 相对亮度对比度（范围 1.0..21.0）。 */
fun wcagContrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = maxOf(la, lb)
    val darker = minOf(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/** 根据 WCAG 对比度选择背景上更清晰的深/浅文字墨色。 */
fun pickReadableInk(
    background: Color,
    darkInk: Color = Color(0xFF141816),
    lightInk: Color = Color(0xFFF8FAF9),
): Color = if (wcagContrastRatio(darkInk, background) >= wcagContrastRatio(lightInk, background)) darkInk else lightInk

/**
 * 若前景色对背景色不满足最小 WCAG 对比度，则向高对比度方向做最小幅度色相保真拉升，
 * 避免第三方导入或相册取色主题包出现“浅底浅字 / 深底暗字”看不清的问题。
 */
fun ensureMinContrast(
    foreground: Color,
    background: Color,
    minRatio: Float,
): Color {
    if (wcagContrastRatio(foreground, background) >= minRatio) return foreground
    val target = if (background.luminance() > 0.42f) Color(0xFF101315) else Color(0xFFF8FAFC)
    if (wcagContrastRatio(target, background) < minRatio) return target
    var lo = 0f
    var hi = 1f
    repeat(8) {
        val mid = (lo + hi) * 0.5f
        val candidate = lerp(foreground, target, mid)
        if (wcagContrastRatio(candidate, background) >= minRatio) {
            hi = mid
        } else {
            lo = mid
        }
    }
    return lerp(foreground, target, hi)
}

/**
 * 将激活子主题包的色板柔和融合进当前 KeyCodePalette，并自动执行 WCAG 最小对比度兜底。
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

    val rawAccent = spec.accentArgb?.let(::Color) ?: base.accent

    if (!modeMatches) {
        // 深浅不一致时只借用主题包的强调色，不强行污染画布明度，并校正对比度避免亮字配亮底
        val accent = ensureMinContrast(rawAccent, base.card, 3.4f)
        val onAccent = pickReadableInk(accent)
        val accentSoft = lerp(base.card, accent, if (isDark) 0.24f else 0.14f)
        val onAccentSoft = ensureMinContrast(base.foreground, accentSoft, 4.5f)
        val userBubble = lerp(base.cardAlt, accent, if (isDark) 0.26f else 0.16f)
        val userBubbleText = ensureMinContrast(base.foreground, userBubble, 4.5f)
        return base.copy(
            accent = accent,
            onAccent = onAccent,
            accentSoft = accentSoft,
            onAccentSoft = onAccentSoft,
            userBubble = userBubble,
            userBubbleText = userBubbleText,
        )
    }

    val canvas = packCanvas ?: base.canvas
    val card = spec.cardArgb?.let(::Color)
        ?: lerp(canvas, if (isDark) Color(0xFF22282B) else Color.White, if (isDark) 0.42f else 0.72f)
    val cardAlt = spec.cardAltArgb?.let(::Color)
        ?: lerp(card, rawAccent, if (isDark) 0.10f else 0.06f)
    val accent = ensureMinContrast(rawAccent, card, 3.4f)
    val onAccent = pickReadableInk(accent)
    val rawFg = spec.fgArgb?.let(::Color) ?: base.foreground
    val fg = ensureMinContrast(rawFg, card, 6.5f)
    val rawMuted = spec.mutedArgb?.let(::Color) ?: lerp(fg, canvas, 0.46f)
    val muted = ensureMinContrast(rawMuted, card, 3.6f)
    val border = spec.borderArgb?.let(::Color) ?: lerp(fg, canvas, if (isDark) 0.78f else 0.84f)
    val userBg = spec.userBgArgb?.let(::Color)
        ?: lerp(cardAlt, accent, if (isDark) 0.34f else 0.86f)
    val rawUserFg = spec.userFgArgb?.let(::Color) ?: pickReadableInk(userBg)
    val userFg = ensureMinContrast(rawUserFg, userBg, 4.5f)
    val accentSoft = lerp(card, accent, if (isDark) 0.24f else 0.14f)
    val onAccentSoft = ensureMinContrast(fg, accentSoft, 4.5f)
    val packFrame = lerp(canvas, card, 0.45f)
    val packShell = lerp(canvas, card, 0.72f)
    val packWell = lerp(card, canvas, if (isDark) 0.35f else 0.20f)
    val packRaised = lerp(card, cardAlt, 0.55f)
    val packSelected = lerp(cardAlt, accent, if (isDark) 0.16f else 0.10f)
    val packKeySurface = if (isDark) lerp(cardAlt, Color.White, 0.08f) else lerp(card, Color.White, 0.65f)
    val packPlaceholder = lerp(muted, canvas, 0.24f)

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
        secondaryText = ensureMinContrast(lerp(fg, muted, 0.45f), card, 4.5f),
        mutedText = muted,
        accent = accent,
        onAccent = onAccent,
        accentSoft = accentSoft,
        onAccentSoft = onAccentSoft,
        prominentAction = accent,
        onProminentAction = onAccent,
        userBubble = userBg,
        userBubbleText = userFg,
        codeBackground = if (isDark) lerp(canvas, Color.Black, 0.35f) else lerp(canvas, fg, 0.05f),
        codeText = fg,
        frame = packFrame,
        shell = packShell,
        well = packWell,
        raised = packRaised,
        selected = packSelected,
        keySurface = packKeySurface,
        placeholderText = packPlaceholder,
        hairline = border.copy(alpha = 0.72f),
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
    private const val MAX_ZIP_ENTRIES = 160
    private const val MAX_UNCOMPRESSED_BYTES = 48L * 1024L * 1024L
    private const val MAX_IMPORT_FILE_BYTES = 52L * 1024L * 1024L
    private const val MAX_SLOT_IMAGE_BYTES = 24L * 1024L * 1024L
    private const val MAX_ICON_FILE_BYTES = 8L * 1024L * 1024L
    private const val MAX_FONT_FILE_BYTES = 24L * 1024L * 1024L

    private fun invalidatePackFontCaches(dir: File, extraRelPaths: List<String?> = emptyList()) {
        val candidates = buildList {
            extraRelPaths.filterNotNull().filter { it.isNotBlank() }.forEach { add(it.trimStart('/')) }
            add("assets/ui_font.ttf")
            add("assets/ui_font.otf")
            add("assets/ui_font.ttc")
            add("ui_font.ttf")
            add("ui_font.otf")
            add("ui_font.ttc")
            add("assets/code_font.ttf")
            add("assets/code_font.otf")
            add("assets/code_font.ttc")
            add("code_font.ttf")
            add("code_font.otf")
            add("code_font.ttc")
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

    private val _hasLoadedOnce = MutableStateFlow(false)
    val hasLoadedOnce: StateFlow<Boolean> = _hasLoadedOnce.asStateFlow()

    @Volatile
    private var warmupStarted = false

    fun warmUpAsync(context: Context) {
        if (warmupStarted || _hasLoadedOnce.value) return
        warmupStarted = true
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatching { refreshSync(appCtx) }
            } finally {
                _hasLoadedOnce.value = true
            }
        }
    }

    fun refreshSync(context: Context): List<ResolvedThemePack> = try {
        val builtIns = loadBuiltInPacks(context)
        val locals = loadLocalPacks(context)
        val merged = builtIns + locals
        _packs.value = merged
        merged
    } finally {
        _hasLoadedOnce.value = true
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
                val iconEntries = am.list("$basePath/icons")?.toSet().orEmpty()
                val subIconEntries = am.list("$basePath/assets/icons")?.toSet().orEmpty()
                val darkIconEntries = am.list("$basePath/dark/icons")?.toSet().orEmpty()
                val subDarkIconEntries = am.list("$basePath/assets/dark/icons")?.toSet().orEmpty()
                fun assetExists(relPath: String): Boolean = when {
                    relPath.startsWith("assets/dark/icons/") -> relPath.removePrefix("assets/dark/icons/") in subDarkIconEntries
                    relPath.startsWith("dark/icons/") -> relPath.removePrefix("dark/icons/") in darkIconEntries
                    relPath.startsWith("assets/icons/") -> relPath.removePrefix("assets/icons/") in subIconEntries
                    relPath.startsWith("icons/") -> relPath.removePrefix("icons/") in iconEntries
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
                fun iconAssetUri(rel: String?, fileBase: String, darkVariant: Boolean): String? {
                    val candidates = buildList {
                        if (!rel.isNullOrBlank()) {
                            val clean = rel.trimStart('/')
                            add(clean)
                            if (clean.startsWith("assets/")) add(clean.removePrefix("assets/"))
                        }
                        val prefixes = if (darkVariant) {
                            listOf("dark/icons", "assets/dark/icons")
                        } else {
                            listOf("icons", "assets/icons")
                        }
                        val exts = listOf("svg", "png", "webp")
                        for (p in prefixes) {
                            for (ext in exts) {
                                add("$p/$fileBase.$ext")
                            }
                        }
                    }.distinct()
                    val matched = candidates.firstOrNull(::assetExists) ?: return null
                    return "file:///android_asset/$basePath/$matched"
                }
                val lightIconsMap = buildMap<ThemePackIconSlot, Any> {
                    ThemePackIconSlot.entries.forEach { slot ->
                        iconAssetUri(manifest.icons.pathFor(slot), slot.fileBase, darkVariant = false)?.let { put(slot, it) }
                    }
                }
                val darkIconsMap = buildMap<ThemePackIconSlot, Any> {
                    ThemePackIconSlot.entries.forEach { slot ->
                        iconAssetUri(manifest.darkIcons.pathFor(slot), slot.fileBase, darkVariant = true)?.let { put(slot, it) }
                    }
                }
                val builtInAppIcon = iconAssetUri(manifest.icons.appIcon, "app_icon", darkVariant = false)
                    ?: manifest.icons.appIcon?.let { assetUri(it, "app_icon.png") }
                val builtInDarkAppIcon = iconAssetUri(manifest.darkIcons.appIcon, "app_icon", darkVariant = true)
                    ?: manifest.darkIcons.appIcon?.let { darkAssetUri(it, "app_icon.png") }
                fun extractBuiltInFont(declared: String?, vararg fallbacks: String): File? {
                    val candidates = buildList {
                        declared?.trim()?.trimStart('/')?.takeIf { it.isNotBlank() }?.let { add(it) }
                        fallbacks.forEach { add(it) }
                    }.distinct()
                    val matched = candidates.firstOrNull(::assetExists) ?: return null
                    val outDir = File(context.cacheDir, "builtin-theme-fonts/${manifest.id}").apply { mkdirs() }
                    val outFile = File(outDir, matched.substringAfterLast('/'))
                    if (!outFile.isFile || outFile.length() <= 0L) {
                        runCatching {
                            am.open("$basePath/$matched").use { input ->
                                FileOutputStream(outFile).use { output -> input.copyTo(output) }
                            }
                        }.onFailure {
                            outFile.delete()
                            return null
                        }
                    }
                    return outFile.takeIf { it.isFile && it.length() > 0L }
                }
                val builtInUiFont = extractBuiltInFont(
                    manifest.assets.uiFont,
                    "assets/ui_font.ttf",
                    "assets/ui_font.otf",
                    "assets/ui_font.ttc",
                    "ui_font.ttf",
                    "ui_font.otf",
                    "ui_font.ttc",
                )
                val builtInCodeFont = extractBuiltInFont(
                    manifest.assets.codeFont,
                    "assets/code_font.ttf",
                    "assets/code_font.otf",
                    "assets/code_font.ttc",
                    "code_font.ttf",
                    "code_font.otf",
                    "code_font.ttc",
                )
                val builtInLayoutDsl = if ("layout.json" in topEntries) {
                    runCatching {
                        val layoutBytes = readBoundedBytes(am.open("$basePath/layout.json"), MAX_LAYOUT_DSL_BYTES.toLong(), "layout.json 体积超限")
                        parseThemePackLayoutDslJson(layoutBytes.toString(Charsets.UTF_8))
                    }.getOrNull()
                } else {
                    null
                }
                ResolvedThemePack(
                    manifest = manifest,
                    isBuiltIn = true,
                    layoutDsl = builtInLayoutDsl,
                    homeBgModel = assetUri(manifest.assets.homeBg, "home_bg.webp"),
                    chatBgModel = assetUri(manifest.assets.chatBg, "chat_bg.webp"),
                    chatFgModel = manifest.assets.chatFg?.let { assetUri(it, "chat_fg.png") }
                        ?: assetUri(null, "chat_fg.png")
                        ?: assetUri(null, "chat_fg.webp"),
                    drawerBgModel = assetUri(manifest.assets.drawerBg, "drawer_bg.webp"),
                    topbarBgModel = manifest.assets.topbarBg?.let { assetUri(it, "topbar_bg.webp") }
                        ?: assetUri(null, "topbar_bg.webp"),
                    userBubbleBgModel = manifest.assets.userBubbleBg?.let { assetUri(it, "user_bubble_bg.webp") }
                        ?: assetUri(null, "user_bubble_bg.webp"),
                    bubbleCrestModel = manifest.assets.bubbleCrest?.let { assetUri(it, "bubble_crest.svg") }
                        ?: assetUri(null, "bubble_crest.svg")
                        ?: assetUri(null, "bubble_crest.png"),
                    composerBgModel = manifest.assets.composerBg?.let { assetUri(it, "composer_bg.webp") }
                        ?: assetUri(null, "composer_bg.webp"),
                    composerPeekModel = manifest.assets.composerPeek?.let { assetUri(it, "composer_peek.png") }
                        ?: assetUri(null, "composer_peek.png")
                        ?: assetUri(null, "composer_peek.webp"),
                    aiAvatarModel = assetUri(manifest.assets.aiAvatar, "ai_avatar.webp"),
                    aiAvatarAltModel = manifest.assets.aiAvatarAlt?.let { assetUri(it, "ai_avatar_alt.webp") },
                    darkHomeBgModel = darkAssetUri(manifest.darkAssets.homeBg, "home_bg.webp"),
                    darkChatBgModel = darkAssetUri(manifest.darkAssets.chatBg, "chat_bg.webp"),
                    darkChatFgModel = darkAssetUri(manifest.darkAssets.chatFg, "chat_fg.png")
                        ?: darkAssetUri(null, "chat_fg.webp"),
                    darkDrawerBgModel = darkAssetUri(manifest.darkAssets.drawerBg, "drawer_bg.webp"),
                    darkTopbarBgModel = darkAssetUri(manifest.darkAssets.topbarBg, "topbar_bg.webp"),
                    darkUserBubbleBgModel = darkAssetUri(manifest.darkAssets.userBubbleBg, "user_bubble_bg.webp"),
                    darkBubbleCrestModel = darkAssetUri(manifest.darkAssets.bubbleCrest, "bubble_crest.svg")
                        ?: darkAssetUri(null, "bubble_crest.png"),
                    darkComposerBgModel = darkAssetUri(manifest.darkAssets.composerBg, "composer_bg.webp"),
                    darkComposerPeekModel = darkAssetUri(manifest.darkAssets.composerPeek, "composer_peek.png")
                        ?: darkAssetUri(null, "composer_peek.webp"),
                    darkAiAvatarModel = darkAssetUri(manifest.darkAssets.aiAvatar, "ai_avatar.webp"),
                    darkAiAvatarAltModel = manifest.darkAssets.aiAvatarAlt?.let { darkAssetUri(it, "ai_avatar_alt.webp") }
                        ?: darkAssetUri(null, "ai_avatar_alt.webp"),
                    uiFontFile = builtInUiFont,
                    codeFontFile = builtInCodeFont,
                    iconModels = lightIconsMap,
                    darkIconModels = darkIconsMap,
                    appIconModel = builtInAppIcon,
                    darkAppIconModel = builtInDarkAppIcon,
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
        precomputeThemePackDirFileKeys(dir)
        return runCatching {
            val raw = manifestFile.readText(Charsets.UTF_8)
            val manifest = parseThemePackManifestJson(raw, fallbackId = dir.name)
            fun resolveFile(rel: String?, vararg fallbacks: String): File? {
                val candidates = buildList {
                    if (!rel.isNullOrBlank()) add(rel)
                    fallbacks.forEach { add(it) }
                }
                for (c in candidates) {
                    val f = safeResolvePackFile(dir, c) ?: continue
                    if (f.isFile && f.length() > 0L) return f
                }
                return null
            }
            fun resolveIconFile(rel: String?, fileBase: String, darkVariant: Boolean): File? {
                val prefixes = if (darkVariant) {
                    listOf("dark/icons", "assets/dark/icons")
                } else {
                    listOf("icons", "assets/icons")
                }
                val fallbacks = buildList {
                    for (p in prefixes) {
                        add("$p/$fileBase.svg")
                        add("$p/$fileBase.png")
                        add("$p/$fileBase.webp")
                        add("$p/$fileBase.jpg")
                    }
                }
                return resolveFile(rel, *fallbacks.toTypedArray())
            }
            val localIcons = buildMap<ThemePackIconSlot, Any> {
                ThemePackIconSlot.entries.forEach { slot ->
                    resolveIconFile(manifest.icons.pathFor(slot), slot.fileBase, darkVariant = false)?.let { put(slot, it) }
                }
            }
            val localDarkIcons = buildMap<ThemePackIconSlot, Any> {
                ThemePackIconSlot.entries.forEach { slot ->
                    resolveIconFile(manifest.darkIcons.pathFor(slot), slot.fileBase, darkVariant = true)?.let { put(slot, it) }
                }
            }
            val localAppIcon = resolveIconFile(manifest.icons.appIcon, "app_icon", darkVariant = false)
                ?: resolveFile(manifest.icons.appIcon, "app_icon.png", "assets/app_icon.png", "app_icon.webp")
            val localDarkAppIcon = resolveIconFile(manifest.darkIcons.appIcon, "app_icon", darkVariant = true)
                ?: resolveFile(manifest.darkIcons.appIcon, "dark/app_icon.png", "assets/dark/app_icon.png", "dark/app_icon.webp")
            val localLayoutFile = File(dir, "layout.json").takeIf { it.isFile && it.length() in 1..MAX_LAYOUT_DSL_BYTES.toLong() }
            val localLayoutDsl = localLayoutFile?.let { lf ->
                runCatching {
                    val bytes = readBoundedBytes(lf.inputStream(), MAX_LAYOUT_DSL_BYTES.toLong(), "layout.json 体积超限")
                    parseThemePackLayoutDslJson(bytes.toString(Charsets.UTF_8))
                }.getOrNull()
            }
            val installedTimestamp = maxOf(
                dir.lastModified(),
                File(dir, "manifest.json").lastModified(),
                localLayoutFile?.lastModified() ?: 0L,
            )
            ResolvedThemePack(
                manifest = manifest,
                isBuiltIn = false,
                installedAtMillis = installedTimestamp,
                layoutDsl = localLayoutDsl,
                homeBgModel = resolveFile(manifest.assets.homeBg, "home_bg.webp", "assets/home_bg.webp", "home_bg.png", "home_bg.jpg"),
                chatBgModel = resolveFile(manifest.assets.chatBg, "chat_bg.webp", "assets/chat_bg.webp", "chat_bg.png", "chat_bg.jpg"),
                chatFgModel = resolveFile(manifest.assets.chatFg, "chat_fg.png", "assets/chat_fg.png", "chat_fg.webp", "assets/chat_fg.webp"),
                drawerBgModel = resolveFile(manifest.assets.drawerBg, "drawer_bg.webp", "assets/drawer_bg.webp", "drawer_bg.png", "drawer_bg.jpg"),
                topbarBgModel = resolveFile(manifest.assets.topbarBg, "topbar_bg.webp", "assets/topbar_bg.webp", "topbar_bg.png", "topbar_bg.jpg"),
                userBubbleBgModel = resolveFile(manifest.assets.userBubbleBg, "user_bubble_bg.webp", "assets/user_bubble_bg.webp", "user_bubble_bg.png", "user_bubble_bg.jpg"),
                bubbleCrestModel = resolveFile(manifest.assets.bubbleCrest, "bubble_crest.svg", "assets/bubble_crest.svg", "bubble_crest.png", "assets/bubble_crest.png", "bubble_crest.webp", "assets/bubble_crest.webp"),
                composerBgModel = resolveFile(manifest.assets.composerBg, "composer_bg.webp", "assets/composer_bg.webp", "composer_bg.png", "composer_bg.jpg"),
                composerPeekModel = resolveFile(manifest.assets.composerPeek, "composer_peek.png", "assets/composer_peek.png", "composer_peek.webp", "assets/composer_peek.webp"),
                aiAvatarModel = resolveFile(manifest.assets.aiAvatar, "ai_avatar.webp", "assets/ai_avatar.webp", "ai_avatar.png", "ai_avatar.jpg"),
                aiAvatarAltModel = resolveFile(manifest.assets.aiAvatarAlt, "ai_avatar_alt.webp", "ai_avatar_chibi.webp", "assets/ai_avatar_alt.webp"),
                darkHomeBgModel = resolveFile(manifest.darkAssets.homeBg, "dark/home_bg.webp", "assets/dark/home_bg.webp", "dark/home_bg.png", "dark/home_bg.jpg"),
                darkChatBgModel = resolveFile(manifest.darkAssets.chatBg, "dark/chat_bg.webp", "assets/dark/chat_bg.webp", "dark/chat_bg.png", "dark/chat_bg.jpg"),
                darkChatFgModel = resolveFile(manifest.darkAssets.chatFg, "dark/chat_fg.png", "assets/dark/chat_fg.png", "dark/chat_fg.webp", "assets/dark/chat_fg.webp"),
                darkDrawerBgModel = resolveFile(manifest.darkAssets.drawerBg, "dark/drawer_bg.webp", "assets/dark/drawer_bg.webp", "dark/drawer_bg.png", "dark/drawer_bg.jpg"),
                darkTopbarBgModel = resolveFile(manifest.darkAssets.topbarBg, "dark/topbar_bg.webp", "assets/dark/topbar_bg.webp", "dark/topbar_bg.png", "dark/topbar_bg.jpg"),
                darkUserBubbleBgModel = resolveFile(manifest.darkAssets.userBubbleBg, "dark/user_bubble_bg.webp", "assets/dark/user_bubble_bg.webp", "dark/user_bubble_bg.png", "dark/user_bubble_bg.jpg"),
                darkBubbleCrestModel = resolveFile(manifest.darkAssets.bubbleCrest, "dark/bubble_crest.svg", "assets/dark/bubble_crest.svg", "dark/bubble_crest.png", "assets/dark/bubble_crest.png", "dark/bubble_crest.webp", "assets/dark/bubble_crest.webp"),
                darkComposerBgModel = resolveFile(manifest.darkAssets.composerBg, "dark/composer_bg.webp", "assets/dark/composer_bg.webp", "dark/composer_bg.png", "dark/composer_bg.jpg"),
                darkComposerPeekModel = resolveFile(manifest.darkAssets.composerPeek, "dark/composer_peek.png", "assets/dark/composer_peek.png", "dark/composer_peek.webp", "assets/dark/composer_peek.webp"),
                darkAiAvatarModel = resolveFile(manifest.darkAssets.aiAvatar, "dark/ai_avatar.webp", "assets/dark/ai_avatar.webp", "dark/ai_avatar.png", "dark/ai_avatar.jpg"),
                darkAiAvatarAltModel = resolveFile(manifest.darkAssets.aiAvatarAlt, "dark/ai_avatar_alt.webp", "assets/dark/ai_avatar_alt.webp"),
                uiFontFile = resolveFile(
                    manifest.assets.uiFont,
                    "assets/ui_font.ttf",
                    "assets/ui_font.otf",
                    "assets/ui_font.ttc",
                    "ui_font.ttf",
                    "ui_font.otf",
                    "ui_font.ttc",
                ),
                codeFontFile = resolveFile(
                    manifest.assets.codeFont,
                    "assets/code_font.ttf",
                    "assets/code_font.otf",
                    "assets/code_font.ttc",
                    "code_font.ttf",
                    "code_font.otf",
                    "code_font.ttc",
                ),
                iconModels = localIcons,
                darkIconModels = localDarkIcons,
                appIconModel = localAppIcon,
                darkAppIconModel = localDarkAppIcon,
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
                readBoundedBytes(it, MAX_IMPORT_FILE_BYTES, "所选文件超过 52 MB 导入上限")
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

    suspend fun importFromBytes(context: Context, rawBytes: ByteArray): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            if (rawBytes.isEmpty()) error("主题包内容为空")
            if (rawBytes.size.toLong() > MAX_IMPORT_FILE_BYTES) {
                error("主题包超过 52 MB 导入上限")
            }
            val zipOffset = findZipPayloadOffset(rawBytes)
            if (zipOffset < 0) {
                error("不是有效的 Apsis 主题包文件（未检测到主题压缩包数据）")
            }
            val pack = importZipBytes(appCtx, rawBytes, zipOffset)
            refreshSync(appCtx)
            pack
        }
    }

    /**
     * 轻量预检字节流是否为合法 Apsis 主题包（标准 ZIP 或图种卡 PNG），不写入磁盘；
     * 供系统分享页（ShareActivity）与深链一键导入弹窗展示主题元信息。
     */
    fun inspectCandidateBytes(rawBytes: ByteArray): ThemePackImportPreview? {
        if (rawBytes.size < 22 || rawBytes.size.toLong() > MAX_IMPORT_FILE_BYTES) return null
        val zipOffset = findZipPayloadOffset(rawBytes)
        if (zipOffset < 0) return null
        return runCatching {
            ZipInputStream(ByteArrayInputStream(rawBytes, zipOffset, rawBytes.size - zipOffset)).use { zis ->
                var scanned = 0
                while (scanned < MAX_ZIP_ENTRIES) {
                    val entry = zis.nextEntry ?: break
                    scanned++
                    if (entry.isDirectory) continue
                    val safeRel = sanitizeZipEntryRelativePath(entry.name) ?: continue
                    val isRootManifest = safeRel == "manifest.json" ||
                        (safeRel.count { it == '/' } == 1 && safeRel.endsWith("/manifest.json"))
                    if (isRootManifest) {
                        val jsonBytes = readBoundedBytes(zis, 1024L * 1024L, "manifest.json 体积超限")
                        val manifest = parseThemePackManifestJson(
                            jsonBytes.toString(Charsets.UTF_8),
                            fallbackId = "imported-${System.currentTimeMillis()}",
                        )
                        return@runCatching ThemePackImportPreview(
                            manifest = manifest,
                            isPolyglotPng = zipOffset > 0,
                            fileSizeBytes = rawBytes.size.toLong(),
                        )
                    }
                    zis.closeEntry()
                }
                null
            }
        }.getOrNull()
    }

    suspend fun inspectCandidateUri(context: Context, uri: Uri): ThemePackImportPreview? = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.applicationContext.contentResolver.openInputStream(uri)?.use {
                readBoundedBytes(it, MAX_IMPORT_FILE_BYTES, "文件体积超过上限")
            } ?: return@runCatching null
            inspectCandidateBytes(rawBytes)
        }.getOrNull()
    }

    /**
     * 一键从直链 URL（宿主机 `/api/themes/:file/download`、GitHub Release 或图种直链）下载并导入主题包。
     */
    suspend fun importFromUrl(
        context: Context,
        url: String,
        httpClient: OkHttpClient,
        authToken: String? = null,
        onProgress: ((Float) -> Unit)? = null,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = url.trim()
            if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
                !cleanUrl.startsWith("https://", ignoreCase = true)
            ) {
                error("仅支持 http:// 或 https:// 主题包链接")
            }
            val req = Request.Builder()
                .url(cleanUrl)
                .apply {
                    if (!authToken.isNullOrBlank()) {
                        header("Authorization", "Bearer $authToken")
                    }
                }
                .get()
                .build()
            val bytes = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("下载主题包失败（HTTP ${resp.code}）")
                }
                val body = resp.body ?: error("响应体为空")
                val total = body.contentLength()
                if (total > MAX_IMPORT_FILE_BYTES) {
                    error("主题包超过 52 MB 导入上限")
                }
                val out = ByteArrayOutputStream(if (total > 0 && total <= 8 * 1024 * 1024) total.toInt() else 65536)
                body.byteStream().use { ins ->
                    val buf = ByteArray(16384)
                    var downloaded = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        downloaded += n
                        if (downloaded > MAX_IMPORT_FILE_BYTES) {
                            error("主题包超过 52 MB 导入上限")
                        }
                        out.write(buf, 0, n)
                        if (total > 0L) {
                            onProgress?.invoke((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                out.toByteArray()
            }
            onProgress?.invoke(1f)
            importFromBytes(context, bytes).getOrThrow()
        }
    }

    /**
     * 打包任意已安装主题包为 `.apsis-theme.zip` 字节数组，用于一键上传同步至宿主机主题工坊。
     */
    suspend fun buildPackZipForUpload(
        context: Context,
        pack: ResolvedThemePack,
    ): Result<Pair<String, ByteArray>> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = buildPackZipBytes(context.applicationContext, pack)
            "${pack.id}.apsis-theme.zip" to bytes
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
                                error("主题包解压体积超过 48 MB 上限")
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                    if (outFile.name.endsWith(".svg", ignoreCase = true)) {
                        if (outFile.length() > 512L * 1024L) {
                            outFile.delete()
                            error("SVG 图标文件体积超过 512 KB 上限: ${entry.name}")
                        }
                        val sanitized = sanitizeIconSvgXml(outFile.readText(Charsets.UTF_8))
                        if (sanitized == null) {
                            outFile.delete()
                        } else {
                            outFile.writeText(sanitized, Charsets.UTF_8)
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
                invalidateThemePackDirFileKeys(destDir)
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
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode
            val assetsDir = File(dir, if (editDarkVariant) "assets/dark" else "assets").apply { mkdirs() }
            val mime = appCtx.contentResolver.getType(imageUri).orEmpty().lowercase(Locale.US)
            val relPath: String = if (slot == ThemePackSlot.BUBBLE_CREST && (mime.contains("svg") || looksLikeSvgBytes(rawBytes))) {
                val svgText = sanitizeIconSvgXml(rawBytes.toString(Charsets.UTF_8))
                    ?: error("无法解析该 SVG 气泡角标")
                runCatching { SVG.getFromString(svgText) }.onFailure {
                    error("SVG 气泡角标格式无效或不受支持")
                }
                optionalSlotCandidateRelativePaths(slot).forEach { rel ->
                    val prefix = if (editDarkVariant) "assets/dark/" else "assets/"
                    safeResolvePackFile(dir, "$prefix${rel.removePrefix("assets/")}")?.delete()
                }
                File(assetsDir, "bubble_crest.svg").writeText(svgText, Charsets.UTF_8)
                if (editDarkVariant) "assets/dark/bubble_crest.svg" else "assets/bubble_crest.svg"
            } else {
                val maxSide = when (slot) {
                    ThemePackSlot.BUBBLE_CREST -> 256
                    ThemePackSlot.AI_AVATAR -> 512
                    ThemePackSlot.COMPOSER_PEEK -> 768
                    ThemePackSlot.CHAT_FG -> 1440
                    ThemePackSlot.TOPBAR_BG, ThemePackSlot.USER_BUBBLE_BG, ThemePackSlot.COMPOSER_BG -> 1280
                    else -> 2160
                }
                val bmp = decodeSampledBitmap(rawBytes, maxSide = maxSide) ?: error("不支持的图片格式")
                try {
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
                        ThemePackSlot.COMPOSER_PEEK, ThemePackSlot.BUBBLE_CREST, ThemePackSlot.CHAT_FG -> {
                            // 扒栏挂件、气泡角标与聊天前景水印保留完整透明 Alpha 通道（PNG 无损保存）
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                            }
                        }
                        else -> {
                            saveBitmapAsWebp(bmp, outFile, quality = 88)
                        }
                    }
                    if (editDarkVariant) "assets/dark/${slot.fileName}" else "assets/${slot.fileName}"
                } finally {
                    bmp.recycle()
                }
            }
            val targetAssets = if (editDarkVariant) editablePack.manifest.darkAssets else editablePack.manifest.assets
            val newAssets = when (slot) {
                ThemePackSlot.HOME_BG -> targetAssets.copy(homeBg = relPath)
                ThemePackSlot.CHAT_BG -> targetAssets.copy(chatBg = relPath)
                ThemePackSlot.CHAT_FG -> targetAssets.copy(chatFg = relPath)
                ThemePackSlot.DRAWER_BG -> targetAssets.copy(drawerBg = relPath)
                ThemePackSlot.TOPBAR_BG -> targetAssets.copy(topbarBg = relPath)
                ThemePackSlot.USER_BUBBLE_BG -> targetAssets.copy(userBubbleBg = relPath)
                ThemePackSlot.BUBBLE_CREST -> targetAssets.copy(bubbleCrest = relPath)
                ThemePackSlot.COMPOSER_BG -> targetAssets.copy(composerBg = relPath)
                ThemePackSlot.COMPOSER_PEEK -> targetAssets.copy(composerPeek = relPath)
                ThemePackSlot.AI_AVATAR -> targetAssets.copy(aiAvatar = relPath)
            }
            val updated = if (editDarkVariant) {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    darkAssets = newAssets,
                )
            } else {
                editablePack.manifest.copy(assets = newAssets)
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("刷新主题包失败")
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
            fun pathForSlot(spec: ThemePackAssetsSpec): String? = when (slot) {
                ThemePackSlot.CHAT_FG -> spec.chatFg
                ThemePackSlot.TOPBAR_BG -> spec.topbarBg
                ThemePackSlot.USER_BUBBLE_BG -> spec.userBubbleBg
                ThemePackSlot.BUBBLE_CREST -> spec.bubbleCrest
                ThemePackSlot.COMPOSER_BG -> spec.composerBg
                ThemePackSlot.COMPOSER_PEEK -> spec.composerPeek
                else -> null
            }
            fun clearPathInSpec(spec: ThemePackAssetsSpec): ThemePackAssetsSpec = when (slot) {
                ThemePackSlot.CHAT_FG -> spec.copy(chatFg = null)
                ThemePackSlot.TOPBAR_BG -> spec.copy(topbarBg = null)
                ThemePackSlot.USER_BUBBLE_BG -> spec.copy(userBubbleBg = null)
                ThemePackSlot.BUBBLE_CREST -> spec.copy(bubbleCrest = null)
                ThemePackSlot.COMPOSER_BG -> spec.copy(composerBg = null)
                ThemePackSlot.COMPOSER_PEEK -> spec.copy(composerPeek = null)
                else -> spec
            }
            val darkHadValue = editDarkVariant && !pathForSlot(editablePack.manifest.darkAssets).isNullOrBlank()
            // 深色模式下若 darkAssets 本身未单独覆写而是回退到共享 light assets，则一并清除共享槽位，避免“清除后纹丝不动”
            val clearLightToo = !editDarkVariant || !darkHadValue
            if (editDarkVariant) {
                pathForSlot(editablePack.manifest.darkAssets)?.let { safeResolvePackFile(dir, it)?.delete() }
                optionalSlotCandidateRelativePaths(slot).forEach { rel ->
                    safeResolvePackFile(dir, "dark/${rel.removePrefix("assets/")}")?.delete()
                    safeResolvePackFile(dir, "assets/dark/${rel.removePrefix("assets/")}")?.delete()
                }
            }
            if (clearLightToo) {
                pathForSlot(editablePack.manifest.assets)?.let { safeResolvePackFile(dir, it)?.delete() }
                optionalSlotCandidateRelativePaths(slot).forEach { rel ->
                    safeResolvePackFile(dir, rel)?.delete()
                }
            }

            val updated = editablePack.manifest.copy(
                assets = if (clearLightToo) clearPathInSpec(editablePack.manifest.assets) else editablePack.manifest.assets,
                darkAssets = if (editDarkVariant) clearPathInSpec(editablePack.manifest.darkAssets) else editablePack.manifest.darkAssets,
            )
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("更新主题包失败")
        }
    }

    /**
     * 替换子主题包内某个 UI 图标槽位（支持 SVG 矢量及 PNG / WebP / JPG 透明图标）。
     * - SVG 文件会进行安全清洗与 AndroidSVG 合法性校验，以原矢量形式保存；
     * - 位图文件自动缩放至 256px 以内并保留完整 Alpha 透明通道保存为 PNG。
     */
    suspend fun replaceIconImage(
        context: Context,
        pack: ResolvedThemePack,
        slot: ThemePackIconSlot,
        iconUri: Uri,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val rawBytes = appCtx.contentResolver.openInputStream(iconUri)?.use {
                readBoundedBytes(it, MAX_ICON_FILE_BYTES, "所选图标文件超过 8 MB 上限")
            } ?: error("无法读取所选图标")
            if (rawBytes.isEmpty()) error("所选图标文件为空")

            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode
            val iconsRelDir = if (editDarkVariant) "assets/dark/icons" else "assets/icons"
            val iconsDir = File(dir, iconsRelDir).apply { mkdirs() }

            // 清理该槽位旧扩展名文件，避免残影命中 fallback
            deleteIconVariantFiles(dir, slot.fileBase, editDarkVariant)
            val oldTargetIcons = if (editDarkVariant) editablePack.manifest.darkIcons else editablePack.manifest.icons
            oldTargetIcons.pathFor(slot)?.let { safeResolvePackFile(dir, it)?.delete() }

            val mime = appCtx.contentResolver.getType(iconUri).orEmpty().lowercase(Locale.US)
            val looksSvg = mime.contains("svg") || looksLikeSvgBytes(rawBytes)
            val outRelPath = if (looksSvg) {
                val svgText = sanitizeIconSvgXml(rawBytes.toString(Charsets.UTF_8))
                    ?: error("无法解析该 SVG 图标文件")
                runCatching { SVG.getFromString(svgText) }.onFailure {
                    error("SVG 图标格式无效或不受支持")
                }
                val fileName = "${slot.fileBase}.svg"
                File(iconsDir, fileName).writeText(svgText, Charsets.UTF_8)
                "$iconsRelDir/$fileName"
            } else {
                val bmp = decodeSampledBitmap(rawBytes, maxSide = 256)
                    ?: error("不支持的图标格式（支持 SVG / PNG / WebP / JPG）")
                try {
                    val fileName = "${slot.fileBase}.png"
                    FileOutputStream(File(iconsDir, fileName)).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    }
                    "$iconsRelDir/$fileName"
                } finally {
                    bmp.recycle()
                }
            }

            val updatedEntries = oldTargetIcons.entries.toMutableMap().apply {
                put(slot.key, outRelPath)
            }
            val newIconsSpec = oldTargetIcons.copy(entries = updatedEntries)
            val updated = if (editDarkVariant) {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    darkIcons = newIconsSpec,
                )
            } else {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    icons = newIconsSpec,
                )
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("更新主题包图标失败")
        }
    }

    /**
     * 恢复某个 UI 图标槽位为系统默认图标。
     */
    suspend fun clearIconImage(
        context: Context,
        pack: ResolvedThemePack,
        slot: ThemePackIconSlot,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode
            val darkHadIcon = editDarkVariant && !editablePack.manifest.darkIcons.pathFor(slot).isNullOrBlank()
            // 深色模式下若 darkIcons 未单独覆写而是回退到共享 icons，则同步清除共享槽位以真正恢复默认图标
            val clearLightToo = !editDarkVariant || !darkHadIcon
            if (editDarkVariant) {
                editablePack.manifest.darkIcons.pathFor(slot)?.let { safeResolvePackFile(dir, it)?.delete() }
                deleteIconVariantFiles(dir, slot.fileBase, darkVariant = true)
            }
            if (clearLightToo) {
                editablePack.manifest.icons.pathFor(slot)?.let { safeResolvePackFile(dir, it)?.delete() }
                deleteIconVariantFiles(dir, slot.fileBase, darkVariant = false)
            }
            fun stripSlot(spec: ThemePackIconsSpec): ThemePackIconsSpec = spec.copy(
                entries = spec.entries.toMutableMap().apply {
                    remove(slot.key)
                    remove(slot.fileBase)
                },
            )
            val updated = editablePack.manifest.copy(
                icons = if (clearLightToo) stripSlot(editablePack.manifest.icons) else editablePack.manifest.icons,
                darkIcons = if (editDarkVariant) stripSlot(editablePack.manifest.darkIcons) else editablePack.manifest.darkIcons,
            )
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("清除主题包图标失败")
        }
    }

    /**
     * 替换主题包专属桌面快捷图标（512×512 PNG，居中裁切）。
     */
    suspend fun replaceAppIcon(
        context: Context,
        pack: ResolvedThemePack,
        imageUri: Uri,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val rawBytes = appCtx.contentResolver.openInputStream(imageUri)?.use {
                readBoundedBytes(it, MAX_ICON_FILE_BYTES, "所选桌面图标超过 8 MB 上限")
            } ?: error("无法读取所选图片")
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode
            val iconsRelDir = if (editDarkVariant) "assets/dark/icons" else "assets/icons"
            val iconsDir = File(dir, iconsRelDir).apply { mkdirs() }
            deleteIconVariantFiles(dir, "app_icon", editDarkVariant)
            val oldAppIconRel = if (editDarkVariant) editablePack.manifest.darkIcons.appIcon else editablePack.manifest.icons.appIcon
            oldAppIconRel?.let { safeResolvePackFile(dir, it)?.delete() }

            val mime = appCtx.contentResolver.getType(imageUri).orEmpty().lowercase(Locale.US)
            val looksSvg = mime.contains("svg") || looksLikeSvgBytes(rawBytes)
            val relPath = if (looksSvg) {
                val svgText = sanitizeIconSvgXml(rawBytes.toString(Charsets.UTF_8))
                    ?: error("无法解析该 SVG 桌面图标")
                runCatching { SVG.getFromString(svgText) }.onFailure {
                    error("SVG 图标格式无效或不受支持")
                }
                File(iconsDir, "app_icon.svg").writeText(svgText, Charsets.UTF_8)
                "$iconsRelDir/app_icon.svg"
            } else {
                val bmp = decodeSampledBitmap(rawBytes, maxSide = 768) ?: error("不支持的图片格式")
                try {
                    val side = minOf(bmp.width, bmp.height).coerceAtLeast(1)
                    val crop = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
                    val scaled = Bitmap.createScaledBitmap(crop, 512, 512, true)
                    try {
                        FileOutputStream(File(iconsDir, "app_icon.png")).use { fos ->
                            scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
                        }
                    } finally {
                        if (scaled !== crop) scaled.recycle()
                        crop.recycle()
                    }
                } finally {
                    bmp.recycle()
                }
                "$iconsRelDir/app_icon.png"
            }
            val updated = if (editDarkVariant) {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    darkIcons = editablePack.manifest.darkIcons.copy(appIcon = relPath),
                )
            } else {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    icons = editablePack.manifest.icons.copy(appIcon = relPath),
                )
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("更新桌面图标失败")
        }
    }

    /**
     * 切换当前主题包的图标着色策略（AUTO / TINT / ORIGINAL）。
     */
    suspend fun updateIconTintMode(
        context: Context,
        pack: ResolvedThemePack,
        tintMode: ThemePackIconTintMode,
        forDark: Boolean = false,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val editDarkVariant = forDark && editablePack.isDualMode && editablePack.manifest.darkIcons.hasAnyIcon
            val updated = if (editDarkVariant) {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    darkIcons = editablePack.manifest.darkIcons.copy(tintMode = tintMode.key),
                )
            } else {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    icons = editablePack.manifest.icons.copy(tintMode = tintMode.key),
                )
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("保存图标着色策略失败")
        }
    }

    private fun deleteIconVariantFiles(dir: File, fileBase: String, darkVariant: Boolean) {
        val prefixes = if (darkVariant) {
            listOf("dark/icons", "assets/dark/icons")
        } else {
            listOf("icons", "assets/icons")
        }
        val exts = listOf("svg", "png", "webp", "jpg", "jpeg")
        for (p in prefixes) {
            for (ext in exts) {
                File(dir, "$p/$fileBase.$ext").delete()
            }
        }
    }

    private fun looksLikeSvgBytes(bytes: ByteArray): Boolean {
        val probeLen = minOf(bytes.size, 512)
        val head = String(bytes, 0, probeLen, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return head.contains("<svg", ignoreCase = true)
    }

    private fun sanitizeIconSvgXml(rawSvg: String): String? {
        val cleaned = rawSvg.replace(Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
        val start = cleaned.indexOf("<svg", ignoreCase = true)
        val end = cleaned.lastIndexOf("</svg>", ignoreCase = true)
        if (start < 0 || end < start) return null
        val slice = cleaned.substring(start, end + 6).trim()
        return if (slice.contains("xmlns=", ignoreCase = true)) {
            slice
        } else {
            slice.replaceFirst(
                Regex("<svg\\b", RegexOption.IGNORE_CASE),
                "<svg xmlns=\"http://www.w3.org/2000/svg\"",
            )
        }
    }

    /**
     * 导入自定义 .ttf / .otf 字体文件直接封入当前主题包（导出 .zip / .png 图种时一并带走）。
     */
    suspend fun importPackUiFont(
        context: Context,
        pack: ResolvedThemePack,
        fontUri: Uri,
    ): Result<ResolvedThemePack> = importPackFontInternal(context, pack, fontUri, isCodeSlot = false)

    /**
     * 导入自定义代码等宽 .ttf / .otf / .ttc 字体文件直接封入当前主题包（导出 .zip / .png 图种时一并带走）。
     */
    suspend fun importPackCodeFont(
        context: Context,
        pack: ResolvedThemePack,
        fontUri: Uri,
    ): Result<ResolvedThemePack> = importPackFontInternal(context, pack, fontUri, isCodeSlot = true)

    private suspend fun importPackFontInternal(
        context: Context,
        pack: ResolvedThemePack,
        fontUri: Uri,
        isCodeSlot: Boolean,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val bytes = appCtx.contentResolver.openInputStream(fontUri)?.use {
                readBoundedBytes(it, MAX_FONT_FILE_BYTES, "字体文件超过 24 MB 上限")
            } ?: error("无法读取字体文件")
            if (bytes.size < 64) {
                error("字体文件大小异常")
            }
            val ext = KeyCodeFontManager.detectFontExtension(bytes)
                ?: error("无法识别字体文件格式，请选择有效的 .ttf / .otf / .ttc 字体")
            val slotPrefix = if (isCodeSlot) "code_font" else "ui_font"
            val fileName = "$slotPrefix.$ext"
            // 先写入临时文件并验证 Typeface 合法性，防止损坏或非字体文件覆盖现有包内字体
            val tempFont = File(appCtx.cacheDir, "theme_font_check_${System.currentTimeMillis()}.$fileName")
            try {
                tempFont.writeBytes(bytes)
                runCatching { android.graphics.Typeface.createFromFile(tempFont) }.onFailure {
                    error("无法解析该字体文件，请确认选择的是有效的 .ttf / .otf / .ttc 字体")
                }
            } finally {
                tempFont.delete()
            }

            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            val assetsDir = File(dir, "assets").apply { mkdirs() }
            val existingRel = if (isCodeSlot) editablePack.manifest.assets.codeFont else editablePack.manifest.assets.uiFont
            invalidatePackFontCaches(dir, listOf(existingRel))
            existingRel?.let { safeResolvePackFile(dir, it)?.delete() }
            listOf("ttf", "otf", "ttc").forEach { e ->
                File(assetsDir, "$slotPrefix.$e").delete()
                File(dir, "$slotPrefix.$e").delete()
            }
            File(assetsDir, fileName).writeBytes(bytes)
            val updated = if (isCodeSlot) {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    assets = editablePack.manifest.assets.copy(codeFont = "assets/$fileName"),
                    typography = editablePack.manifest.typography.copy(codeFontPreset = "custom"),
                )
            } else {
                editablePack.manifest.copy(
                    schemaVersion = maxOf(editablePack.manifest.schemaVersion, 3),
                    assets = editablePack.manifest.assets.copy(uiFont = "assets/$fileName"),
                    typography = editablePack.manifest.typography.copy(uiFontPreset = "custom"),
                )
            }
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("导入包内字体失败")
        }
    }

    /**
     * 主题包可视化打包器保存接口：修改名称、问候语、侧栏标题、输入占位语、布局骨架、
     * 完整字体与排版属性（正文/代码字体、字重、字号、行高、字间距）、主强调色与气泡圆角。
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
        codeFontPreset: String? = null,
        fontWeightOffset: Int? = pack.manifest.typography.fontWeightOffset,
        fontSizeScale: Float? = pack.manifest.typography.fontSizeScale,
        lineHeightMultiplier: Float? = pack.manifest.typography.lineHeightMultiplier,
        letterSpacingEm: Float? = pack.manifest.typography.letterSpacingEm,
        clearBundledCodeFont: Boolean = false,
        darkAccentArgb: Long? = pack.manifest.darkPalette.accentArgb,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val editablePack = if (pack.isBuiltIn) cloneBuiltInToLocal(appCtx, pack) else pack
            val dir = editablePack.installedDir ?: error("主题包目录无效")
            if (clearBundledFont) {
                invalidatePackFontCaches(dir, listOf(editablePack.manifest.assets.uiFont))
                editablePack.manifest.assets.uiFont?.let { safeResolvePackFile(dir, it)?.delete() }
                listOf("ttf", "otf", "ttc").forEach { e ->
                    File(dir, "assets/ui_font.$e").delete()
                    File(dir, "ui_font.$e").delete()
                }
            }
            if (clearBundledCodeFont) {
                invalidatePackFontCaches(dir, listOf(editablePack.manifest.assets.codeFont))
                editablePack.manifest.assets.codeFont?.let { safeResolvePackFile(dir, it)?.delete() }
                listOf("ttf", "otf", "ttc").forEach { e ->
                    File(dir, "assets/code_font.$e").delete()
                    File(dir, "code_font.$e").delete()
                }
            }
            val old = editablePack.manifest
            val resolvedCodePreset = (codeFontPreset ?: old.typography.codeFontPreset).trim()
            val updated = old.copy(
                schemaVersion = maxOf(old.schemaVersion, 3),
                name = name.trim().ifEmpty { old.name },
                layoutArchetype = layoutArchetype.key,
                palette = if (accentArgb != null) old.palette.copy(accentArgb = accentArgb) else old.palette,
                darkPalette = if (darkAccentArgb != null) old.darkPalette.copy(accentArgb = darkAccentArgb) else old.darkPalette,
                composer = old.composer.copy(hintText = composerHint.trim()),
                bubble = old.bubble.copy(cornerDp = bubbleCornerDp.coerceIn(6, 28)),
                copy = ThemePackCopySpec(
                    homeGreeting = homeGreeting.trim(),
                    homeSubtitle = homeSubtitle.trim(),
                    drawerBrand = drawerBrand.trim(),
                ),
                typography = ThemePackTypographySpec(
                    uiFontPreset = uiFontPreset.trim(),
                    codeFontPreset = resolvedCodePreset,
                    fontWeightOffset = fontWeightOffset?.coerceIn(-100, 300),
                    fontSizeScale = fontSizeScale?.coerceIn(0.85f, 1.20f),
                    lineHeightMultiplier = lineHeightMultiplier?.coerceIn(0.90f, 1.25f),
                    letterSpacingEm = letterSpacingEm?.coerceIn(-0.02f, 0.08f),
                ),
                assets = old.assets.copy(
                    uiFont = if (clearBundledFont) null else old.assets.uiFont,
                    codeFont = if (clearBundledCodeFont) null else old.assets.codeFont,
                ),
            )
            File(dir, "manifest.json").writeText(serializeThemePackManifestJson(updated), Charsets.UTF_8)
            refreshSync(appCtx)
            resolveLocalDir(dir) ?: error("保存主题包配置失败")
        }
    }

    /**
     * 一键复制当前主题包（内置或本地）为独立本地副本，便于派生多套风格。
     */
    suspend fun duplicatePack(
        context: Context,
        pack: ResolvedThemePack,
    ): Result<ResolvedThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val copied = if (pack.isBuiltIn) {
                cloneBuiltInToLocal(appCtx, pack)
            } else {
                val srcDir = pack.installedDir ?: error("主题包目录无效")
                val newId = sanitizeThemePackId("${pack.id}-copy-${System.currentTimeMillis() % 10000}")
                val destDir = File(localRoot(appCtx), newId).apply { mkdirs() }
                srcDir.copyRecursively(destDir, overwrite = true)
                val baseName = pack.manifest.name.removeSuffix(" · 副本").trim()
                val newManifest = pack.manifest.copy(
                    id = newId,
                    name = "$baseName · 副本",
                )
                File(destDir, "manifest.json").writeText(serializeThemePackManifestJson(newManifest), Charsets.UTF_8)
                resolveLocalDir(destDir) ?: error("复制主题包失败")
            }
            refreshSync(appCtx)
            copied
        }
    }

    private fun cloneBuiltInToLocal(context: Context, pack: ResolvedThemePack): ResolvedThemePack {
        val newId = "custom-${pack.id}-${System.currentTimeMillis() % 10000}"
        val destDir = File(localRoot(context), newId).apply { mkdirs() }
        val assetsDir = File(destDir, "assets").apply { mkdirs() }
        val am = context.assets
        val baseAssetPath = "$BUILT_IN_ASSET_ROOT/${pack.id}"
        (
            pack.manifest.assets.allPaths() +
                pack.manifest.darkAssets.allPaths() +
                pack.manifest.icons.allPaths() +
                pack.manifest.darkIcons.allPaths()
            ).distinct().forEach { rel ->
            val bytes = readAssetBytes(context, pack, rel) ?: return@forEach
            val out = safeResolvePackFile(destDir, rel) ?: return@forEach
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
            invalidateThemePackDirFileKeys(dir)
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
            readAssetBytes(context, pack, "layout.json")?.let { putEntry("layout.json", it) }

            val assetPaths = (
                pack.manifest.assets.allPaths() +
                    pack.manifest.darkAssets.allPaths() +
                    pack.manifest.icons.allPaths() +
                    pack.manifest.darkIcons.allPaths()
                )
                .map { it.trimStart('/') }
                .distinct()

            for (rel in assetPaths) {
                val bytes = readAssetBytes(context, pack, rel) ?: continue
                putEntry(rel, bytes)
            }
        }
        return baos.toByteArray()
    }

    private fun safeResolvePackFile(dir: File, relativePath: String?): File? {
        val safeRel = sanitizeZipEntryRelativePath(relativePath ?: return null) ?: return null
        return runCatching {
            val canonicalRoot = dir.canonicalPath + File.separator
            val candidate = File(dir, safeRel)
            if (candidate.canonicalPath.startsWith(canonicalRoot)) candidate else null
        }.getOrNull()
    }

    private fun readAssetBytes(context: Context, pack: ResolvedThemePack, rel: String): ByteArray? {
        val clean = sanitizeZipEntryRelativePath(rel) ?: return null
        val candidates = listOf(clean, clean.removePrefix("assets/"), "assets/${clean.removePrefix("assets/")}").distinct()
        for (cand in candidates) {
            val bytes = runCatching {
                if (pack.isBuiltIn) {
                    context.assets.open("$BUILT_IN_ASSET_ROOT/${pack.id}/$cand").use { it.readBytes() }
                } else {
                    val dir = pack.installedDir ?: return null
                    val f = safeResolvePackFile(dir, cand) ?: return@runCatching null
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
