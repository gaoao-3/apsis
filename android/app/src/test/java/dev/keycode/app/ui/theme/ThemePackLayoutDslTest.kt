package dev.keycode.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePackLayoutDslTest {

    @Test
    fun parsesCanopyDeckLayoutWithCollapsibleCanopyAndHardChips() {
        val raw = """
            {
              "schemaVersion": 4,
              "name": "顶篷甲板",
              "railDp": 14,
              "gapDp": 10,
              "backdrop": { "kind": "SOLID_CANVAS" },
              "topBar": { "heightDp": 38, "cornerDp": 12, "surface": "SOLID_CARD", "bezelTone": "BORDER" },
              "home": [
                { "type": "hero_card", "style": "CANOPY", "heightDp": 184, "cornerDp": 20, "surface": "HARD_BEZEL" },
                {
                  "type": "row",
                  "heightDp": 108,
                  "gapDp": 10,
                  "children": [
                    { "type": "kpi_card", "valueTone": "ACCENT2", "weight": 1 },
                    { "type": "host_card", "weight": 1 }
                  ]
                },
                { "type": "quick_dock", "heightDp": 42, "actions": ["new_chat", "scheduled", "bogus_evil", "appearance"] },
                { "type": "recent_threads", "limit": 2, "style": "SPLIT_RAIL_CARDS" }
              ],
              "chat": {
                "headerStage": { "kind": "COLLAPSIBLE_CANOPY", "expandedHeightDp": 148, "collapsedHeightDp": 48 },
                "aiBlock": { "surface": "SOLID_CARD", "cornerDp": 16, "showLeftRail": false, "footerStyle": "HARDWARE_CHIPS" },
                "userBubble": { "surface": "SOLID_CARD", "cornerDp": 14, "asymmetricTail": true },
                "composer": { "surface": "HARD_BEZEL", "headerStyle": "COMPACT_TELEMETRY", "cornerDp": 18, "keyCornerDp": 10, "sendStyle": "SOLID_RECT" }
              }
            }
        """.trimIndent()

        val dsl = parseThemePackLayoutDslJson(raw)
        assertNotNull(dsl)
        dsl!!
        assertEquals(4, dsl.schemaVersion)
        assertEquals(14, dsl.railDp)
        assertEquals(DslBackdropKind.SOLID_CANVAS, dsl.backdrop.kind)
        assertEquals(DslSurfaceKind.SOLID_CARD, dsl.topBar.surface)
        assertEquals(4, dsl.home.size)
        val hero = dsl.home[0] as DslHomeNode.HeroCard
        assertEquals(DslHeroStyle.CANOPY, hero.style)
        assertEquals(184, hero.heightDp)
        val dock = dsl.home[2] as DslHomeNode.QuickDock
        assertEquals(listOf("new_chat", "scheduled", "appearance"), dock.actions)
        assertEquals(DslChatHeaderStageKind.COLLAPSIBLE_CANOPY, dsl.chat.headerStage.kind)
        assertEquals(148, dsl.chat.headerStage.expandedHeightDp)
        assertEquals(48, dsl.chat.headerStage.collapsedHeightDp)
        assertEquals(DslComposerHeaderStyle.COMPACT_TELEMETRY, dsl.chat.composer.headerStyle)
        assertEquals(DslAiFooterStyle.HARDWARE_CHIPS, dsl.chat.aiBlock.footerStyle)
    }

    @Test
    fun parsesCinemaSplitLayoutWithFramelessAiAndPromptChips() {
        val raw = """
            {
              "schemaVersion": 4,
              "name": "电影宽幅流",
              "railDp": 14,
              "backdrop": { "kind": "BLUEPRINT_GRID", "pitchDp": 18, "dotAlpha": 0.12 },
              "topBar": { "heightDp": 36, "cornerDp": 50, "surface": "SOLID_CARD" },
              "home": [
                { "type": "hero_card", "style": "CINEMA", "heightDp": 152, "cornerDp": 14 },
                { "type": "telemetry_strip", "cornerDp": 10 },
                { "type": "prompt_chips", "title": "快捷开场", "prompts": ["检查分支", "总结改动", "跑单测"] },
                { "type": "recent_threads", "limit": 3, "style": "INDEX_LIST" }
              ],
              "chat": {
                "headerStage": { "kind": "NONE" },
                "aiBlock": { "surface": "FRAMELESS_RAIL", "railWidthDp": 2.5, "footerStyle": "HARDWARE_CHIPS" },
                "composer": { "surface": "SOLID_CARD", "headerStyle": "NONE", "cornerDp": 22, "keyCornerDp": 22, "sendStyle": "CIRCLE_ORB" }
              }
            }
        """.trimIndent()

        val dsl = parseThemePackLayoutDslJson(raw)!!
        assertEquals(DslBackdropKind.BLUEPRINT_GRID, dsl.backdrop.kind)
        assertEquals(50, dsl.topBar.cornerDp)
        assertEquals(DslHeroStyle.CINEMA, (dsl.home[0] as DslHomeNode.HeroCard).style)
        assertTrue(dsl.home[1] is DslHomeNode.TelemetryStrip)
        assertEquals(listOf("检查分支", "总结改动", "跑单测"), (dsl.home[2] as DslHomeNode.PromptChips).prompts)
        assertEquals(DslRecentStyle.INDEX_LIST, (dsl.home[3] as DslHomeNode.RecentThreads).style)
        assertEquals(DslSurfaceKind.FRAMELESS_RAIL, dsl.chat.aiBlock.surface)
        assertEquals(2.5f, dsl.chat.aiBlock.railWidthDp, 0.001f)
        assertEquals(DslSendButtonStyle.CIRCLE_ORB, dsl.chat.composer.sendStyle)

        val tokens = dsl.toLayoutTokens(ThemePackLayoutArchetype.FOLIO_STAGE)
        assertEquals(ThemePackAiCardChrome.ZEN_FRAMELESS, tokens.aiCardChrome)
        assertEquals(50, tokens.topBarCapsuleCornerDp)
        assertEquals(22, tokens.composerCornerDp)
    }

    @Test
    fun clampsOutOfRangeValuesAndEnforcesDepthAndNodeCaps() {
        val manySpacers = (1..30).joinToString(",") { """{"type":"spacer","heightDp":99}""" }
        val deepTree = """
            {"type":"column","children":[
              {"type":"row","children":[
                {"type":"column","children":[
                  {"type":"row","children":[
                    {"type":"kpi_card"}
                  ]}
                ]}
              ]}
            ]}
        """.trimIndent()
        val raw = """
            {
              "railDp": 99,
              "topBar": { "heightDp": 10, "cornerDp": 2 },
              "chat": {
                "headerStage": { "expandedHeightDp": 500, "collapsedHeightDp": 200 },
                "composer": { "cornerDp": 99, "keyHeightDp": 12 }
              },
              "home": [$deepTree, $manySpacers]
            }
        """.trimIndent()

        val dsl = parseThemePackLayoutDslJson(raw)!!
        assertEquals(24, dsl.railDp)
        assertEquals(34, dsl.topBar.heightDp)
        assertEquals(6, dsl.topBar.cornerDp)
        assertEquals(220, dsl.chat.headerStage.expandedHeightDp)
        assertEquals(64, dsl.chat.headerStage.collapsedHeightDp)
        assertEquals(30, dsl.chat.composer.cornerDp)
        assertEquals(26, dsl.chat.composer.keyHeightDp)

        fun countNodes(list: List<DslHomeNode>): Int = list.sumOf { n ->
            when (n) {
                is DslHomeNode.Row -> 1 + countNodes(n.children)
                is DslHomeNode.Column -> 1 + countNodes(n.children)
                else -> 1
            }
        }
        assertTrue(countNodes(dsl.home) <= MAX_LAYOUT_DSL_NODES)
    }

    @Test
    fun rejectsMalformedJsonAndFallsBackToArchetypeTokens() {
        assertNull(parseThemePackLayoutDslJson("not-json"))
        assertNull(parseThemePackLayoutDslJson("[1,2,3]"))
        assertNull(parseThemePackLayoutDslJson(""))

        val manifest = ThemePackManifest(id = "v3-pack", name = "v3", layoutArchetype = "BENTO_STUDIO")
        val fallbackState = ActiveThemePackState(
            pack = ResolvedThemePack(manifest = manifest, isBuiltIn = false, layoutDsl = null),
            overrides = ThemePackOverrides(),
        )
        assertEquals(false, fallbackState.hasDynamicLayout)
        assertEquals(true, fallbackState.layoutTokens.useBentoStudio)

        val dsl = parseThemePackLayoutDslJson("""{"schemaVersion":4,"railDp":16,"chat":{"aiBlock":{"surface":"FRAMELESS_RAIL"}}}""")!!
        val hotPlugState = ActiveThemePackState(
            pack = ResolvedThemePack(manifest = manifest, isBuiltIn = false, layoutDsl = dsl),
            overrides = ThemePackOverrides(),
        )
        assertEquals(true, hotPlugState.hasDynamicLayout)
        assertEquals(16, hotPlugState.layoutTokens.chatHorizontalPaddingDp)
        assertEquals(ThemePackAiCardChrome.ZEN_FRAMELESS, hotPlugState.layoutTokens.aiCardChrome)
    }

    @Test
    fun parsesCmoeraInsetChatStageWatermarkSoftTintAndChatFgManifest() {
        val raw = """
            {
              "schemaVersion": 4,
              "name": "清茶柔舱",
              "railDp": 14,
              "backdrop": { "kind": "CLEAN_WALLPAPER" },
              "topBar": { "heightDp": 38, "cornerDp": 20, "surface": "SOFT_TINT", "bareTitle": true, "bareButtons": true },
              "home": [
                { "type": "recent_threads", "limit": 3, "style": "SOFT_PILL_CARDS", "cornerDp": 18 }
              ],
              "chat": {
                "backdrop": { "kind": "SOLID_CANVAS" },
                "stage": {
                  "kind": "INSET_CARD",
                  "insetHorizontalDp": 12,
                  "cornerDp": 24,
                  "wrapComposer": true,
                  "fillHex": "#F3F0FF",
                  "darkFillHex": "#1B192B",
                  "fillAlpha": 1.0,
                  "borderAlpha": 0.0
                },
                "watermark": {
                  "enabled": true,
                  "alpha": 0.90,
                  "darkAlpha": 0.36,
                  "widthFraction": 0.62,
                  "verticalBias": -0.05
                },
                "userBubble": { "surface": "SOFT_TINT", "cornerDp": 18, "asymmetricTail": false },
                "aiBlock": { "surface": "SOFT_TINT", "cornerDp": 18, "showLeftRail": false },
                "composer": { "surface": "SOFT_TINT", "cornerDp": 22, "headerStyle": "COMPACT_TELEMETRY", "sendStyle": "CIRCLE_ORB" }
              }
            }
        """.trimIndent()

        val dsl = parseThemePackLayoutDslJson(raw)!!
        assertEquals(DslBackdropKind.CLEAN_WALLPAPER, dsl.backdrop.kind)
        assertEquals(DslSurfaceKind.SOFT_TINT, dsl.topBar.surface)
        assertEquals(true, dsl.topBar.bareTitle)
        assertEquals(true, dsl.topBar.bareButtons)
        assertEquals(DslRecentStyle.SOFT_PILL_CARDS, (dsl.home[0] as DslHomeNode.RecentThreads).style)
        assertEquals(DslChatStageKind.INSET_CARD, dsl.chat.stage.kind)
        assertEquals(12, dsl.chat.stage.insetHorizontalDp)
        assertEquals(24, dsl.chat.stage.cornerDp)
        assertEquals(true, dsl.chat.stage.wrapComposer)
        assertEquals(0xFFF3F0FFL, dsl.chat.stage.fillArgb)
        assertEquals(0xFF1B192BL, dsl.chat.stage.darkFillArgb)
        assertEquals(true, dsl.chat.watermark.enabled)
        assertEquals(0.90f, dsl.chat.watermark.alpha, 0.001f)
        assertEquals(0.36f, dsl.chat.watermark.darkAlpha, 0.001f)
        assertEquals(0.62f, dsl.chat.watermark.widthFraction, 0.001f)
        assertEquals(-0.05f, dsl.chat.watermark.verticalBias, 0.001f)

        val tokens = dsl.toLayoutTokens(ThemePackLayoutArchetype.FOLIO_STAGE)
        assertEquals(ThemePackAiCardChrome.SOFT_TINT, tokens.aiCardChrome)
        assertEquals(22, tokens.chatHorizontalPaddingDp)

        val manifestJson = """
            {
              "schemaVersion": 4,
              "id": "demo-tea-stage",
              "name": "清茶内舱",
              "assets": { "homeBg": "home_bg.webp", "chatFg": "chat_fg.png" },
              "darkAssets": { "chatFg": "dark/chat_fg.png" }
            }
        """.trimIndent()
        val manifest = parseThemePackManifestJson(manifestJson, "fallback")
        assertEquals("chat_fg.png", manifest.assets.chatFg)
        assertEquals("dark/chat_fg.png", manifest.darkAssets.chatFg)
        val roundTrip = parseThemePackManifestJson(serializeThemePackManifestJson(manifest), "fallback")
        assertEquals("chat_fg.png", roundTrip.assets.chatFg)
        assertEquals("dark/chat_fg.png", roundTrip.darkAssets.chatFg)
    }

    @Test
    fun parsesMinimalTonalFlatBareQuietFlatAndLargeSingleSpacer() {
        val raw = """
            {
              "schemaVersion": 4,
              "name": "静墨极简",
              "railDp": 14,
              "topBar": { "heightDp": 40, "cornerDp": 12, "surface": "BARE", "bareTitle": true, "bareButtons": true },
              "home": [
                { "type": "spacer", "heightDp": 264 },
                { "type": "spacer", "heightDp": 999 },
                { "type": "recent_threads", "limit": 4, "style": "QUIET_FLAT", "title": "近期" }
              ],
              "chat": {
                "userBubble": { "surface": "TONAL_FLAT", "cornerDp": 16, "asymmetricTail": false },
                "aiBlock": { "surface": "BARE", "showLeftRail": false },
                "composer": { "surface": "TONAL_FLAT", "cornerDp": 22, "headerStyle": "NONE", "sendStyle": "CIRCLE_ORB" }
              }
            }
        """.trimIndent()

        val dsl = parseThemePackLayoutDslJson(raw)!!
        assertEquals(DslSurfaceKind.BARE, dsl.topBar.surface)
        assertEquals(264, (dsl.home[0] as DslHomeNode.Spacer).heightDp)
        assertEquals(360, (dsl.home[1] as DslHomeNode.Spacer).heightDp)
        assertEquals(DslRecentStyle.QUIET_FLAT, (dsl.home[2] as DslHomeNode.RecentThreads).style)
        assertEquals(DslSurfaceKind.TONAL_FLAT, dsl.chat.userBubble.surface)
        assertEquals(DslSurfaceKind.BARE, dsl.chat.aiBlock.surface)
        assertEquals(DslSurfaceKind.TONAL_FLAT, dsl.chat.composer.surface)

        val tokens = dsl.toLayoutTokens(ThemePackLayoutArchetype.FOLIO_STAGE)
        assertEquals(ThemePackAiCardChrome.ZEN_FRAMELESS, tokens.aiCardChrome)
        assertEquals(true, tokens.useZenManuscript)
        assertEquals(0.75f, tokens.userBubbleBorderWidthDp, 0.001f)
        assertEquals(false, tokens.userBubbleAccentBorder)
    }
}
