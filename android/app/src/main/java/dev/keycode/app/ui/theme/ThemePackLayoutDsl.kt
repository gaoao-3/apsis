package dev.keycode.app.ui.theme

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Apsis Schema v4 声明式骨架热插 DSL（`layout.json`）：
 * 纯 JSON 描述「底布 + 材质原语 + 首页/抽屉积木树 + 聊天页 6 大受控插槽」，
 * 由原生 Jetpack Compose 原子积木 120Hz 实时渲染，零动态代码执行风险，
 * 未提供 `layout.json` 或解析异常时自动无感退化到 v3 `layoutArchetype`。
 */

const val MAX_LAYOUT_DSL_BYTES = 256 * 1024
const val MAX_LAYOUT_DSL_DEPTH = 4
const val MAX_LAYOUT_DSL_NODES = 24

val DSL_ALLOWED_QUICK_ACTIONS: Set<String> = setOf(
    "new_chat",
    "scheduled",
    "capabilities",
    "appearance",
    "usage",
    "browser",
    "external_sessions",
)

enum class DslSurfaceKind(val key: String, val label: String) {
    LIQUID_GLASS("LIQUID_GLASS", "光场玻璃"),
    HARD_BEZEL("HARD_BEZEL", "硬朗描边"),
    DOUBLE_BEZEL("DOUBLE_BEZEL", "双层亚克力"),
    SOLID_CARD("SOLID_CARD", "实底卡片"),
    SOFT_TINT("SOFT_TINT", "柔雾轻底"),
    TONAL_FLAT("TONAL_FLAT", "素面平铺"),
    BARE("BARE", "极简无框"),
    FRAMELESS_RAIL("FRAMELESS_RAIL", "无框书脊"),
    FROSTED("FROSTED", "磨砂半透"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslSurfaceKind): DslSurfaceKind {
            val clean = raw?.trim()?.uppercase(java.util.Locale.US) ?: return default
            if (clean == "LUMINOUS_GLASS" || clean == "COLOROS_GLASS") return LIQUID_GLASS
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: default
        }
    }
}

enum class DslBezelTone(val key: String) {
    BORDER("BORDER"),
    WHITE_DARK("WHITE_DARK"),
    ACCENT("ACCENT"),
    ACCENT2("ACCENT2"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslBezelTone): DslBezelTone =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslBackdropKind(val key: String) {
    FULL_WALLPAPER("FULL_WALLPAPER"),
    CLEAN_WALLPAPER("CLEAN_WALLPAPER"),
    MICRO_DOT("MICRO_DOT"),
    BLUEPRINT_GRID("BLUEPRINT_GRID"),
    SOLID_CANVAS("SOLID_CANVAS"),
    FEATHERED_TOP("FEATHERED_TOP"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslBackdropKind): DslBackdropKind =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslHeroStyle(val key: String) {
    PORTRAIT("PORTRAIT"),
    CANOPY("CANOPY"),
    CINEMA("CINEMA"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslHeroStyle): DslHeroStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslRecentStyle(val key: String) {
    SPLIT_RAIL_CARDS("SPLIT_RAIL_CARDS"),
    SOFT_PILL_CARDS("SOFT_PILL_CARDS"),
    SINGLE_CARD("SINGLE_CARD"),
    INDEX_LIST("INDEX_LIST"),
    QUIET_FLAT("QUIET_FLAT"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslRecentStyle): DslRecentStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslChatStageKind(val key: String) {
    NONE("NONE"),
    INSET_CARD("INSET_CARD"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslChatStageKind): DslChatStageKind =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslChatHeaderStageKind(val key: String) {
    NONE("NONE"),
    SCROLL_AWAY_HERO("SCROLL_AWAY_HERO"),
    COLLAPSIBLE_CANOPY("COLLAPSIBLE_CANOPY"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslChatHeaderStageKind): DslChatHeaderStageKind =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslAiFooterStyle(val key: String) {
    ICON_ROW("ICON_ROW"),
    HARDWARE_CHIPS("HARDWARE_CHIPS"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslAiFooterStyle): DslAiFooterStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslComposerHeaderStyle(val key: String) {
    DEFAULT("DEFAULT"),
    Y2K_WINDOW_BAR("Y2K_WINDOW_BAR"),
    COMPACT_TELEMETRY("COMPACT_TELEMETRY"),
    NONE("NONE"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslComposerHeaderStyle): DslComposerHeaderStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslSendButtonStyle(val key: String) {
    CIRCLE_ORB("CIRCLE_ORB"),
    SOLID_RECT("SOLID_RECT"),
    GRADIENT_RECT("GRADIENT_RECT"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslSendButtonStyle): DslSendButtonStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslDrawerThreadsStyle(val key: String) {
    FLAT_TREE("FLAT_TREE"),
    CARDED("CARDED"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslDrawerThreadsStyle): DslDrawerThreadsStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

enum class DslDrawerDockStyle(val key: String) {
    HAIRLINE_TRAY("HAIRLINE_TRAY"),
    GRID_3X2("GRID_3X2"),
    ;

    companion object {
        fun fromKey(raw: String?, default: DslDrawerDockStyle): DslDrawerDockStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: default
    }
}

@Immutable
data class DslBackdropSpec(
    val kind: DslBackdropKind = DslBackdropKind.SOLID_CANVAS,
    val pitchDp: Int = 14,
    val dotAlpha: Float = 0.14f,
)

@Immutable
data class DslTopBarSpec(
    val heightDp: Int = 38,
    val cornerDp: Int = 10,
    val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
    val bezelTone: DslBezelTone = DslBezelTone.WHITE_DARK,
    val accentRightIcon: Boolean = true,
    val bareTitle: Boolean = false,
    val bareButtons: Boolean = false,
)

@Immutable
data class DslChatHeaderStageSpec(
    val kind: DslChatHeaderStageKind = DslChatHeaderStageKind.NONE,
    val expandedHeightDp: Int = 156,
    val collapsedHeightDp: Int = 48,
    val cornerDp: Int = 16,
    val surface: DslSurfaceKind = DslSurfaceKind.SOLID_CARD,
    val bezelTone: DslBezelTone = DslBezelTone.BORDER,
)

@Immutable
data class DslUserBubbleSpec(
    val surface: DslSurfaceKind = DslSurfaceKind.DOUBLE_BEZEL,
    val cornerDp: Int = 12,
    val asymmetricTail: Boolean = true,
    val fullWidth: Boolean = false,
    val innerBezelTone: DslBezelTone = DslBezelTone.ACCENT2,
)

@Immutable
data class DslAiBlockSpec(
    val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
    val cornerDp: Int = 12,
    val showLeftRail: Boolean = true,
    val railWidthDp: Float = 3f,
    val footerStyle: DslAiFooterStyle = DslAiFooterStyle.HARDWARE_CHIPS,
)

@Immutable
data class DslComposerSpec(
    val surface: DslSurfaceKind = DslSurfaceKind.DOUBLE_BEZEL,
    val bezelTone: DslBezelTone = DslBezelTone.WHITE_DARK,
    val cornerDp: Int = 16,
    val headerStyle: DslComposerHeaderStyle = DslComposerHeaderStyle.Y2K_WINDOW_BAR,
    val keyCornerDp: Int = 9,
    val keyHeightDp: Int = 30,
    val sendStyle: DslSendButtonStyle = DslSendButtonStyle.SOLID_RECT,
    val showPeekSticker: Boolean = false,
)

@Immutable
data class DslChatStageSpec(
    val kind: DslChatStageKind = DslChatStageKind.NONE,
    val insetHorizontalDp: Int = 12,
    val cornerDp: Int = 24,
    val wrapComposer: Boolean = true,
    val fillArgb: Long? = null,
    val darkFillArgb: Long? = null,
    val fillAlpha: Float = 1.0f,
    val borderAlpha: Float = 0.0f,
)

@Immutable
data class DslChatWatermarkSpec(
    val enabled: Boolean = false,
    val alpha: Float = 0.88f,
    val darkAlpha: Float = 0.36f,
    val widthFraction: Float = 0.62f,
    val verticalBias: Float = -0.04f,
)

@Immutable
data class DslChatSpec(
    val backdrop: DslBackdropSpec? = null,
    val darkBackdrop: DslBackdropSpec? = null,
    val itemSpacingDp: Int = 12,
    val stage: DslChatStageSpec = DslChatStageSpec(),
    val watermark: DslChatWatermarkSpec = DslChatWatermarkSpec(),
    val headerStage: DslChatHeaderStageSpec = DslChatHeaderStageSpec(),
    val userBubble: DslUserBubbleSpec = DslUserBubbleSpec(),
    val aiBlock: DslAiBlockSpec = DslAiBlockSpec(),
    val composer: DslComposerSpec = DslComposerSpec(),
)

@Immutable
data class DslDrawerSpec(
    val backdrop: DslBackdropSpec? = null,
    val darkBackdrop: DslBackdropSpec? = null,
    val bannerEnabled: Boolean = true,
    val bannerHeightDp: Int = 96,
    val bannerCornerDp: Int = 14,
    val bannerSurface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
    val bannerBezelTone: DslBezelTone = DslBezelTone.WHITE_DARK,
    val threadsStyle: DslDrawerThreadsStyle = DslDrawerThreadsStyle.CARDED,
    val threadCornerDp: Int = 11,
    val dockStyle: DslDrawerDockStyle = DslDrawerDockStyle.GRID_3X2,
)

@Immutable
sealed interface DslHomeNode {
    data class Row(
        val heightDp: Int? = null,
        val gapDp: Int = 10,
        val weight: Float? = null,
        val children: List<DslHomeNode> = emptyList(),
    ) : DslHomeNode

    data class Column(
        val gapDp: Int = 10,
        val weight: Float? = null,
        val children: List<DslHomeNode> = emptyList(),
    ) : DslHomeNode

    data class HeroCard(
        val style: DslHeroStyle = DslHeroStyle.PORTRAIT,
        val heightDp: Int? = null,
        val cornerDp: Int = 16,
        val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
        val bezelTone: DslBezelTone = DslBezelTone.WHITE_DARK,
        val showChip: Boolean = true,
        val showSubtitle: Boolean = true,
        val weight: Float? = null,
    ) : DslHomeNode

    data class KpiCard(
        val cornerDp: Int = 14,
        val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
        val valueTone: DslBezelTone = DslBezelTone.ACCENT2,
        val weight: Float? = null,
    ) : DslHomeNode

    data class HostCard(
        val cornerDp: Int = 14,
        val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
        val weight: Float? = null,
    ) : DslHomeNode

    data class TelemetryStrip(
        val cornerDp: Int = 10,
        val surface: DslSurfaceKind = DslSurfaceKind.SOLID_CARD,
    ) : DslHomeNode

    data class QuickDock(
        val heightDp: Int = 44,
        val cornerDp: Int = 11,
        val surface: DslSurfaceKind = DslSurfaceKind.HARD_BEZEL,
        val accentIcons: Boolean = true,
        val actions: List<String> = listOf("new_chat", "scheduled", "capabilities", "appearance"),
    ) : DslHomeNode

    data class RecentThreads(
        val limit: Int = 3,
        val style: DslRecentStyle = DslRecentStyle.SPLIT_RAIL_CARDS,
        val title: String? = null,
        val cornerDp: Int = 12,
    ) : DslHomeNode

    data class PromptChips(
        val title: String? = null,
        val prompts: List<String> = emptyList(),
        val cornerDp: Int = 10,
    ) : DslHomeNode

    data class Spacer(
        val heightDp: Int = 8,
    ) : DslHomeNode
}

@Immutable
data class ThemePackLayoutDsl(
    val schemaVersion: Int = 4,
    val name: String = "",
    val railDp: Int = 14,
    val gapDp: Int = 10,
    val backdrop: DslBackdropSpec = DslBackdropSpec(),
    val darkBackdrop: DslBackdropSpec? = null,
    val topBar: DslTopBarSpec = DslTopBarSpec(),
    val home: List<DslHomeNode> = emptyList(),
    val drawer: DslDrawerSpec = DslDrawerSpec(),
    val chat: DslChatSpec = DslChatSpec(),
) {
    fun effectiveBackdrop(section: String, isDark: Boolean): DslBackdropSpec {
        val rootPick = if (isDark) darkBackdrop ?: backdrop else backdrop
        return when (section) {
            "chat" -> if (isDark) chat.darkBackdrop ?: chat.backdrop ?: rootPick else chat.backdrop ?: rootPick
            "drawer" -> if (isDark) drawer.darkBackdrop ?: drawer.backdrop ?: rootPick else drawer.backdrop ?: rootPick
            else -> rootPick
        }
    }

    /**
     * 将声明式 DSL 映射回现有 [ThemePackLayoutTokens]，保障未改造分支与既有组件天然对齐 `railDp` 和圆角阶梯。
     */
    fun toLayoutTokens(fallbackArchetype: ThemePackLayoutArchetype): ThemePackLayoutTokens {
        val aiChrome = when (chat.aiBlock.surface) {
            DslSurfaceKind.FRAMELESS_RAIL, DslSurfaceKind.BARE -> ThemePackAiCardChrome.ZEN_FRAMELESS
            DslSurfaceKind.SOFT_TINT -> ThemePackAiCardChrome.SOFT_TINT
            DslSurfaceKind.TONAL_FLAT -> ThemePackAiCardChrome.FOLIO_CARD
            DslSurfaceKind.HARD_BEZEL, DslSurfaceKind.DOUBLE_BEZEL -> ThemePackAiCardChrome.BENTO_MODULE
            DslSurfaceKind.LIQUID_GLASS, DslSurfaceKind.FROSTED -> ThemePackAiCardChrome.FLOATING_ISLAND
            DslSurfaceKind.SOLID_CARD ->
                if (chat.aiBlock.showLeftRail) ThemePackAiCardChrome.BENTO_MODULE else ThemePackAiCardChrome.FOLIO_CARD
        }
        val insetStageHorizontalPad = if (chat.stage.kind == DslChatStageKind.INSET_CARD) {
            (chat.stage.insetHorizontalDp + 10).coerceIn(14, 32)
        } else {
            railDp
        }
        return ThemePackLayoutTokens(
            archetype = fallbackArchetype,
            shortTrait = name.ifBlank { "v4 热插骨架" },
            chatHorizontalPaddingDp = insetStageHorizontalPad,
            chatItemSpacingDp = chat.itemSpacingDp,
            topSafeMultiplier = 0.0f,
            topBarHorizontalPaddingDp = railDp,
            topBarCapsuleCornerDp = topBar.cornerDp,
            topBarOrbCornerDp = topBar.cornerDp,
            topBarAccentHairline = false,
            aiCardChrome = aiChrome,
            aiCardCornerDp = chat.aiBlock.cornerDp,
            aiCardTopStartCornerDp = chat.aiBlock.cornerDp,
            aiCardAlphaMultiplier = 1.0f,
            aiCardHorizontalPaddingDp = 14,
            aiCardVerticalPaddingDp = 11,
            userBubbleCornerOffsetDp = 0,
            userBubbleCornerOverrideDp = chat.userBubble.cornerDp,
            userBubbleSymmetrical = !chat.userBubble.asymmetricTail,
            userBubbleBorderWidthDp = when (chat.userBubble.surface) {
                DslSurfaceKind.BARE -> 0.0f
                DslSurfaceKind.SOFT_TINT -> 0.5f
                DslSurfaceKind.TONAL_FLAT -> 0.75f
                DslSurfaceKind.SOLID_CARD -> 0.75f
                else -> 1.5f
            },
            userBubbleAccentBorder = chat.userBubble.surface !in setOf(
                DslSurfaceKind.SOFT_TINT,
                DslSurfaceKind.TONAL_FLAT,
                DslSurfaceKind.BARE,
            ),
            userBubbleAlphaMultiplier = 1.0f,
            composerCornerDp = chat.composer.cornerDp,
            composerHorizontalMarginDp = railDp,
            composerBottomMarginDp = 10,
            composerTopAccentHairline = false,
            composerLeftAccentRail = false,
            homeHeroAlignment = ThemePackHomeHeroAlignment.START,
            homeHorizontalPaddingDp = railDp,
            homeSectionSpacingDp = gapDp,
            homeCardCornerDp = 14,
            homeCardAlphaMultiplier = 1.0f,
            homeShowLeftAccentRail = false,
            homeCompactGlanceStrip = false,
            drawerCardCornerDp = drawer.threadCornerDp,
            useFolioStageSheet = false,
            useSplitOrbitDrawer = false,
            useRightThumbRail = false,
            useZenManuscript = chat.aiBlock.surface == DslSurfaceKind.FRAMELESS_RAIL ||
                chat.aiBlock.surface == DslSurfaceKind.BARE,
            useBentoStudio = false,
        )
    }
}

private val dslJson = Json { ignoreUnknownKeys = true }

private fun JsonObject.dslStr(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.dslInt(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.dslFloat(key: String): Float? =
    (this[key] as? JsonPrimitive)?.floatOrNull

private fun JsonObject.dslBool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.dslObj(key: String): JsonObject? =
    this[key] as? JsonObject

private fun parseBackdropSpec(obj: JsonObject?, fallback: DslBackdropSpec = DslBackdropSpec()): DslBackdropSpec {
    if (obj == null) return fallback
    return DslBackdropSpec(
        kind = DslBackdropKind.fromKey(obj.dslStr("kind"), fallback.kind),
        pitchDp = (obj.dslInt("pitchDp") ?: fallback.pitchDp).coerceIn(10, 32),
        dotAlpha = (obj.dslFloat("dotAlpha") ?: fallback.dotAlpha).coerceIn(0.04f, 0.35f),
    )
}

/**
 * 安全解析 Schema v4 `layout.json`。体积超限、非 JSON 对象或解析异常均返回 `null`，
 * 自动退化至 v3 `layoutArchetype`。
 */
fun parseThemePackLayoutDslJson(raw: String): ThemePackLayoutDsl? {
    if (raw.isBlank() || raw.toByteArray(Charsets.UTF_8).size > MAX_LAYOUT_DSL_BYTES) return null
    val root = runCatching { dslJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null

    val railDp = (root.dslInt("railDp") ?: 14).coerceIn(8, 24)
    val gapDp = (root.dslInt("gapDp") ?: 10).coerceIn(4, 20)
    val backdrop = parseBackdropSpec(root.dslObj("backdrop"), DslBackdropSpec(DslBackdropKind.SOLID_CANVAS))
    val darkBackdrop = root.dslObj("darkBackdrop")?.let { parseBackdropSpec(it, backdrop) }

    val topObj = root.dslObj("topBar")
    val topBar = DslTopBarSpec(
        heightDp = (topObj?.dslInt("heightDp") ?: 38).coerceIn(34, 48),
        cornerDp = (topObj?.dslInt("cornerDp") ?: 10).coerceIn(6, 50),
        surface = DslSurfaceKind.fromKey(topObj?.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
        bezelTone = DslBezelTone.fromKey(topObj?.dslStr("bezelTone"), DslBezelTone.WHITE_DARK),
        accentRightIcon = topObj?.dslBool("accentRightIcon") ?: true,
        bareTitle = topObj?.dslBool("bareTitle") ?: false,
        bareButtons = topObj?.dslBool("bareButtons") ?: false,
    )

    val drawerObj = root.dslObj("drawer")
    val drawer = DslDrawerSpec(
        backdrop = drawerObj?.dslObj("backdrop")?.let { parseBackdropSpec(it, backdrop) },
        darkBackdrop = drawerObj?.dslObj("darkBackdrop")?.let { parseBackdropSpec(it, darkBackdrop ?: backdrop) },
        bannerEnabled = drawerObj?.dslBool("bannerEnabled") ?: true,
        bannerHeightDp = (drawerObj?.dslInt("bannerHeightDp") ?: 96).coerceIn(64, 140),
        bannerCornerDp = (drawerObj?.dslInt("bannerCornerDp") ?: 14).coerceIn(6, 28),
        bannerSurface = DslSurfaceKind.fromKey(drawerObj?.dslStr("bannerSurface"), DslSurfaceKind.HARD_BEZEL),
        bannerBezelTone = DslBezelTone.fromKey(drawerObj?.dslStr("bannerBezelTone"), DslBezelTone.WHITE_DARK),
        threadsStyle = DslDrawerThreadsStyle.fromKey(drawerObj?.dslStr("threadsStyle"), DslDrawerThreadsStyle.CARDED),
        threadCornerDp = (drawerObj?.dslInt("threadCornerDp") ?: 11).coerceIn(6, 20),
        dockStyle = DslDrawerDockStyle.fromKey(drawerObj?.dslStr("dockStyle"), DslDrawerDockStyle.GRID_3X2),
    )

    val chatObj = root.dslObj("chat")
    val stageObj = chatObj?.dslObj("stage")
    val chatStage = DslChatStageSpec(
        kind = DslChatStageKind.fromKey(stageObj?.dslStr("kind"), DslChatStageKind.NONE),
        insetHorizontalDp = (stageObj?.dslInt("insetHorizontalDp") ?: 12).coerceIn(6, 24),
        cornerDp = (stageObj?.dslInt("cornerDp") ?: 24).coerceIn(8, 36),
        wrapComposer = stageObj?.dslBool("wrapComposer") ?: true,
        fillArgb = (stageObj?.dslStr("fill") ?: stageObj?.dslStr("fillHex"))?.let(::parseHexColor),
        darkFillArgb = (stageObj?.dslStr("darkFill") ?: stageObj?.dslStr("darkFillHex"))?.let(::parseHexColor),
        fillAlpha = (stageObj?.dslFloat("fillAlpha") ?: 1.0f).coerceIn(0.45f, 1.0f),
        borderAlpha = (stageObj?.dslFloat("borderAlpha") ?: 0.0f).coerceIn(0.0f, 0.85f),
    )

    val wmObj = chatObj?.dslObj("watermark")
    val chatWatermark = DslChatWatermarkSpec(
        enabled = wmObj?.dslBool("enabled") ?: false,
        alpha = (wmObj?.dslFloat("alpha") ?: 0.88f).coerceIn(0.08f, 1.0f),
        darkAlpha = (wmObj?.dslFloat("darkAlpha") ?: 0.36f).coerceIn(0.06f, 0.90f),
        widthFraction = (wmObj?.dslFloat("widthFraction") ?: 0.62f).coerceIn(0.24f, 0.92f),
        verticalBias = (wmObj?.dslFloat("verticalBias") ?: -0.04f).coerceIn(-0.65f, 0.65f),
    )

    val hsObj = chatObj?.dslObj("headerStage")
    val expandedH = (hsObj?.dslInt("expandedHeightDp") ?: 156).coerceIn(104, 220)
    val collapsedH = (hsObj?.dslInt("collapsedHeightDp") ?: 48).coerceIn(42, 64).coerceAtMost(expandedH)
    val headerStage = DslChatHeaderStageSpec(
        kind = DslChatHeaderStageKind.fromKey(hsObj?.dslStr("kind"), DslChatHeaderStageKind.NONE),
        expandedHeightDp = expandedH,
        collapsedHeightDp = collapsedH,
        cornerDp = (hsObj?.dslInt("cornerDp") ?: 16).coerceIn(6, 28),
        surface = DslSurfaceKind.fromKey(hsObj?.dslStr("surface"), DslSurfaceKind.SOLID_CARD),
        bezelTone = DslBezelTone.fromKey(hsObj?.dslStr("bezelTone"), DslBezelTone.BORDER),
    )

    val ubObj = chatObj?.dslObj("userBubble")
    val userBubble = DslUserBubbleSpec(
        surface = DslSurfaceKind.fromKey(ubObj?.dslStr("surface"), DslSurfaceKind.DOUBLE_BEZEL),
        cornerDp = (ubObj?.dslInt("cornerDp") ?: 12).coerceIn(6, 28),
        asymmetricTail = ubObj?.dslBool("asymmetricTail") ?: true,
        fullWidth = ubObj?.dslBool("fullWidth") ?: false,
        innerBezelTone = DslBezelTone.fromKey(ubObj?.dslStr("innerBezelTone"), DslBezelTone.ACCENT2),
    )

    val aiObj = chatObj?.dslObj("aiBlock")
    val aiBlock = DslAiBlockSpec(
        surface = DslSurfaceKind.fromKey(aiObj?.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
        cornerDp = (aiObj?.dslInt("cornerDp") ?: 12).coerceIn(0, 24),
        showLeftRail = aiObj?.dslBool("showLeftRail") ?: true,
        railWidthDp = (aiObj?.dslFloat("railWidthDp") ?: 3f).coerceIn(1.5f, 5f),
        footerStyle = DslAiFooterStyle.fromKey(aiObj?.dslStr("footerStyle"), DslAiFooterStyle.HARDWARE_CHIPS),
    )

    val compObj = chatObj?.dslObj("composer")
    val composer = DslComposerSpec(
        surface = DslSurfaceKind.fromKey(compObj?.dslStr("surface"), DslSurfaceKind.DOUBLE_BEZEL),
        bezelTone = DslBezelTone.fromKey(compObj?.dslStr("bezelTone"), DslBezelTone.WHITE_DARK),
        cornerDp = (compObj?.dslInt("cornerDp") ?: 16).coerceIn(10, 30),
        headerStyle = DslComposerHeaderStyle.fromKey(compObj?.dslStr("headerStyle"), DslComposerHeaderStyle.Y2K_WINDOW_BAR),
        keyCornerDp = (compObj?.dslInt("keyCornerDp") ?: 9).coerceIn(4, 24),
        keyHeightDp = (compObj?.dslInt("keyHeightDp") ?: 30).coerceIn(26, 38),
        sendStyle = DslSendButtonStyle.fromKey(compObj?.dslStr("sendStyle"), DslSendButtonStyle.SOLID_RECT),
        showPeekSticker = compObj?.dslBool("showPeekSticker") ?: false,
    )

    val chat = DslChatSpec(
        backdrop = chatObj?.dslObj("backdrop")?.let { parseBackdropSpec(it, backdrop) },
        darkBackdrop = chatObj?.dslObj("darkBackdrop")?.let { parseBackdropSpec(it, darkBackdrop ?: backdrop) },
        itemSpacingDp = (chatObj?.dslInt("itemSpacingDp") ?: 12).coerceIn(6, 22),
        stage = chatStage,
        watermark = chatWatermark,
        headerStage = headerStage,
        userBubble = userBubble,
        aiBlock = aiBlock,
        composer = composer,
    )

    var remainingNodes = MAX_LAYOUT_DSL_NODES
    fun parseNode(el: JsonObject, depth: Int): DslHomeNode? {
        if (depth > MAX_LAYOUT_DSL_DEPTH || remainingNodes <= 0) return null
        val type = el.dslStr("type")?.lowercase() ?: return null
        remainingNodes -= 1
        return when (type) {
            "row" -> {
                if (depth >= MAX_LAYOUT_DSL_DEPTH) return null
                val rawChildren = el["children"] as? JsonArray ?: return null
                val children = rawChildren.mapNotNull { (it as? JsonObject)?.let { c -> parseNode(c, depth + 1) } }
                if (children.isEmpty()) null
                else DslHomeNode.Row(
                    heightDp = el.dslInt("heightDp")?.coerceIn(64, 340),
                    gapDp = (el.dslInt("gapDp") ?: gapDp).coerceIn(4, 20),
                    weight = el.dslFloat("weight")?.coerceIn(0.15f, 10f),
                    children = children,
                )
            }

            "column" -> {
                if (depth >= MAX_LAYOUT_DSL_DEPTH) return null
                val rawChildren = el["children"] as? JsonArray ?: return null
                val children = rawChildren.mapNotNull { (it as? JsonObject)?.let { c -> parseNode(c, depth + 1) } }
                if (children.isEmpty()) null
                else DslHomeNode.Column(
                    gapDp = (el.dslInt("gapDp") ?: gapDp).coerceIn(4, 20),
                    weight = el.dslFloat("weight")?.coerceIn(0.15f, 10f),
                    children = children,
                )
            }

            "hero_card" -> DslHomeNode.HeroCard(
                style = DslHeroStyle.fromKey(el.dslStr("style"), DslHeroStyle.PORTRAIT),
                heightDp = el.dslInt("heightDp")?.coerceIn(96, 300),
                cornerDp = (el.dslInt("cornerDp") ?: 16).coerceIn(6, 28),
                surface = DslSurfaceKind.fromKey(el.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
                bezelTone = DslBezelTone.fromKey(el.dslStr("bezelTone"), DslBezelTone.WHITE_DARK),
                showChip = el.dslBool("showChip") ?: true,
                showSubtitle = el.dslBool("showSubtitle") ?: true,
                weight = el.dslFloat("weight")?.coerceIn(0.15f, 10f),
            )

            "kpi_card" -> DslHomeNode.KpiCard(
                cornerDp = (el.dslInt("cornerDp") ?: 14).coerceIn(6, 24),
                surface = DslSurfaceKind.fromKey(el.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
                valueTone = DslBezelTone.fromKey(el.dslStr("valueTone"), DslBezelTone.ACCENT2),
                weight = el.dslFloat("weight")?.coerceIn(0.15f, 10f),
            )

            "host_card" -> DslHomeNode.HostCard(
                cornerDp = (el.dslInt("cornerDp") ?: 14).coerceIn(6, 24),
                surface = DslSurfaceKind.fromKey(el.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
                weight = el.dslFloat("weight")?.coerceIn(0.15f, 10f),
            )

            "telemetry_strip" -> DslHomeNode.TelemetryStrip(
                cornerDp = (el.dslInt("cornerDp") ?: 10).coerceIn(6, 24),
                surface = DslSurfaceKind.fromKey(el.dslStr("surface"), DslSurfaceKind.SOLID_CARD),
            )

            "quick_dock" -> {
                val rawActions = (el["actions"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() }
                    ?.filter { it in DSL_ALLOWED_QUICK_ACTIONS }
                    ?.distinct()
                    ?.take(4)
                    .orEmpty()
                DslHomeNode.QuickDock(
                    heightDp = (el.dslInt("heightDp") ?: 44).coerceIn(34, 64),
                    cornerDp = (el.dslInt("cornerDp") ?: 11).coerceIn(6, 24),
                    surface = DslSurfaceKind.fromKey(el.dslStr("surface"), DslSurfaceKind.HARD_BEZEL),
                    accentIcons = el.dslBool("accentIcons") ?: true,
                    actions = rawActions.ifEmpty { listOf("new_chat", "scheduled", "capabilities", "appearance") },
                )
            }

            "recent_threads" -> DslHomeNode.RecentThreads(
                limit = (el.dslInt("limit") ?: 3).coerceIn(1, 6),
                style = DslRecentStyle.fromKey(el.dslStr("style"), DslRecentStyle.SPLIT_RAIL_CARDS),
                title = el.dslStr("title")?.take(24),
                cornerDp = (el.dslInt("cornerDp") ?: 12).coerceIn(6, 24),
            )

            "prompt_chips" -> {
                val prompts = (el["prompts"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.take(48)?.takeIf(String::isNotEmpty) }
                    ?.take(6)
                    .orEmpty()
                if (prompts.isEmpty()) null
                else DslHomeNode.PromptChips(
                    title = el.dslStr("title")?.take(24),
                    prompts = prompts,
                    cornerDp = (el.dslInt("cornerDp") ?: 10).coerceIn(6, 24),
                )
            }

            "spacer" -> DslHomeNode.Spacer(
                heightDp = (el.dslInt("heightDp") ?: 8).coerceIn(2, 360),
            )

            else -> null
        }
    }

    val homeNodes = (root["home"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.let { obj -> parseNode(obj, depth = 1) } }
        .orEmpty()

    return ThemePackLayoutDsl(
        schemaVersion = (root.dslInt("schemaVersion") ?: 4).coerceAtLeast(4),
        name = root.dslStr("name")?.take(32).orEmpty(),
        railDp = railDp,
        gapDp = gapDp,
        backdrop = backdrop,
        darkBackdrop = darkBackdrop,
        topBar = topBar,
        home = homeNodes,
        drawer = drawer,
        chat = chat,
    )
}
