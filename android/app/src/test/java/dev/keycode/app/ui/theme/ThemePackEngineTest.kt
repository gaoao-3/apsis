package dev.keycode.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.ui.components.applyTintToIconSvg
import dev.keycode.app.ui.components.isMonochromeIconSvg
import dev.keycode.app.ui.components.isSvgIconModel
import dev.keycode.app.ui.components.sanitizeIconSvgForRender
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class ThemePackEngineTest {

    @Test
    fun parseOfficialManifest_readsAllFieldsAndStage() {
        val raw = """
            {
              "schemaVersion": 1,
              "id": "apsis-001-washi-folio",
              "name": "清雅和纸 · 浮光折纸",
              "englishName": "ORIGAMI FOLIO · WASHI",
              "author": "Apsis Original",
              "suggestedMode": "LIGHT",
              "layoutArchetype": "FOLIO_STAGE",
              "materialStyle": "ORIGAMI_FOLIO",
              "palette": {
                "canvas": "#F5F1E8",
                "card": "#FCF9F2",
                "fg": "#2B2925",
                "accent": "#D14A38"
              },
              "stage": {
                "topSafeDp": 124,
                "cardAlpha": 0.89,
                "scrimAlpha": 0.08,
                "wallpaperAlign": "TOP"
              },
              "composer": {
                "hintText": "落笔提问…"
              },
              "assets": {
                "homeBg": "assets/home_bg.webp",
                "chatBg": "assets/chat_bg.webp",
                "drawerBg": "assets/drawer_bg.webp",
                "aiAvatar": "assets/ai_avatar.webp"
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fallback")
        assertEquals("apsis-001-washi-folio", manifest.id)
        assertEquals("清雅和纸 · 浮光折纸", manifest.name)
        assertEquals(ThemeMode.LIGHT, manifest.suggestedMode)
        assertEquals(0xFFF5F1E8L, manifest.palette.canvasArgb)
        assertEquals(0xFFD14A38L, manifest.palette.accentArgb)
        assertEquals(124, manifest.stage.topSafeDp)
        assertEquals(0.89f, manifest.stage.cardAlpha, 0.001f)
        assertEquals("落笔提问…", manifest.composerHint)
        assertEquals("assets/home_bg.webp", manifest.assets.homeBg)
        assertEquals("assets/ai_avatar.webp", manifest.assets.aiAvatar)
    }

    @Test
    fun parsePersonalManifest_supportsSimplifiedSchemaAndAltAvatar() {
        val raw = """
            {
              "schemaVersion": 1,
              "id": "personal-murasame-moonblade",
              "name": "丛雨·朔月寒刃",
              "mode": "dark",
              "palette": {
                "background": "#0E151B",
                "accent": "#76DEC2",
                "secondary": "#E55C6E"
              },
              "safeWindow": {
                "topFraction": 0.40,
                "chatScrimAlpha": 0.14
              },
              "assets": {
                "homeBackground": "home_bg.webp",
                "chatBackground": "chat_bg.webp",
                "drawerBackground": "drawer_bg.webp",
                "aiAvatar": "ai_avatar.webp",
                "aiAvatarAlt": "ai_avatar_alt.webp"
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fallback")
        assertEquals("personal-murasame-moonblade", manifest.id)
        assertEquals(ThemeMode.DARK, manifest.suggestedMode)
        assertEquals(0xFF0E151BL, manifest.palette.canvasArgb)
        assertEquals(0xFF76DEC2L, manifest.palette.accentArgb)
        assertEquals(0xFFE55C6EL, manifest.palette.accent2Argb)
        assertEquals(124, manifest.stage.topSafeDp)
        assertEquals(0.14f, manifest.stage.scrimAlpha, 0.001f)
        assertEquals("home_bg.webp", manifest.assets.homeBg)
        assertEquals("ai_avatar_alt.webp", manifest.assets.aiAvatarAlt)

        // Round-trip serialization check
        val reEncoded = serializeThemePackManifestJson(manifest)
        val reparsed = parseThemePackManifestJson(reEncoded, fallbackId = "fallback2")
        assertEquals(manifest.id, reparsed.id)
        assertEquals(manifest.palette.canvasArgb, reparsed.palette.canvasArgb)
        assertEquals(manifest.assets.aiAvatarAlt, reparsed.assets.aiAvatarAlt)
    }

    @Test
    fun findZipPayloadOffset_detectsRawZipPolyglotAndRejectsPlainPng() {
        val rawZip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        assertEquals(0, findZipPayloadOffset(rawZip))

        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val body = ByteArray(48) { 0x11 }
        val zipPayload = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(40) { 0x22 }
        val polyglot = pngHeader + body + zipPayload
        assertEquals(pngHeader.size + body.size, findZipPayloadOffset(polyglot))

        val plainPng = pngHeader + body
        assertEquals(-1, findZipPayloadOffset(plainPng))
    }

    @Test
    fun sanitizeZipEntryRelativePath_blocksZipSlip() {
        assertEquals("manifest.json", sanitizeZipEntryRelativePath("manifest.json"))
        assertEquals("assets/home_bg.webp", sanitizeZipEntryRelativePath("/assets/home_bg.webp"))
        assertEquals("assets/chat_bg.webp", sanitizeZipEntryRelativePath("assets\\chat_bg.webp"))
        assertNull(sanitizeZipEntryRelativePath("../evil.txt"))
        assertNull(sanitizeZipEntryRelativePath("assets/../../evil.txt"))
        assertNull(sanitizeZipEntryRelativePath("C:/Windows/win.ini"))
        assertNull(sanitizeZipEntryRelativePath("assets/"))
    }

    @Test
    fun applyThemePackPalette_respectsDarkLightSafety() {
        val lightPack = ThemePackManifest(
            id = "light-pack",
            name = "Light",
            suggestedMode = ThemeMode.LIGHT,
            palette = ThemePackPaletteSpec(
                canvasArgb = 0xFFF5F1E8L,
                accentArgb = 0xFFD14A38L,
            ),
        )

        val darkBase = defaultPalette(dark = true)
        val blendedOnDark = applyThemePackPalette(darkBase, lightPack, isDark = true)
        // Must NOT overwrite dark canvas with light canvas, only accent is borrowed
        assertTrue(blendedOnDark.canvas.luminance() < 0.20f)
        assertEquals(Color(0xFFD14A38L), blendedOnDark.accent)

        val lightBase = defaultPalette(dark = false)
        val blendedOnLight = applyThemePackPalette(lightBase, lightPack, isDark = false)
        assertEquals(Color(0xFFF5F1E8L), blendedOnLight.canvas)
        assertEquals(Color(0xFFD14A38L), blendedOnLight.accent)
        assertNotNull(blendedOnLight.userBubble)
    }

    @Test
    fun parseComposerConfigAndAssets_roundTripsCleanly() {
        val raw = """
            {
              "id": "personal-murasame-moonblade",
              "name": "丛雨·朔月寒刃",
              "composer": {
                "hintText": "朔月寒刃 · 主人，今夜要构建什么呢…",
                "cornerDp": 26,
                "borderTint": "#76DEC2",
                "bgAlpha": 0.44,
                "peekHeightDp": 60
              },
              "assets": {
                "composerBg": "composer_bg.webp",
                "composerPeek": "composer_peek.png"
              }
            }
        """.trimIndent()
        val parsed = parseThemePackManifestJson(raw, fallbackId = "fallback")
        assertEquals("朔月寒刃 · 主人，今夜要构建什么呢…", parsed.composerHint)
        assertEquals(26, parsed.composer.cornerDp)
        assertEquals(0xFF76DEC2L, parsed.composer.borderArgb)
        assertEquals(0.44f, parsed.composer.bgAlpha, 0.001f)
        assertEquals(60, parsed.composer.peekHeightDp)
        assertEquals("composer_bg.webp", parsed.assets.composerBg)
        assertEquals("composer_peek.png", parsed.assets.composerPeek)

        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(parsed), fallbackId = "fb")
        assertEquals(parsed.composerHint, reparsed.composerHint)
        assertEquals(parsed.assets.composerPeek, reparsed.assets.composerPeek)
        assertEquals(parsed.composer.borderArgb, reparsed.composer.borderArgb)
    }

    @Test
    fun parseV2CopyBubbleTypographyAndAssets_roundTripsCleanly() {
        val raw = """
            {
              "schemaVersion": 2,
              "id": "apsis-001-washi-folio",
              "name": "清雅和纸",
              "layoutArchetype": "ZEN_SCROLL",
              "bubble": {
                "cornerDp": 14,
                "asymmetricTail": false,
                "bgAlpha": 0.48,
                "borderTint": "#D14A38"
              },
              "copy": {
                "homeGreeting": "展卷落墨，今日构建何物？",
                "homeSubtitle": "和纸书斋已备好",
                "drawerBrand": "清雅书斋"
              },
              "typography": {
                "uiFontPreset": "serif",
                "fontWeightOffset": 100
              },
              "assets": {
                "topbarBg": "topbar_bg.webp",
                "userBubbleBg": "user_bubble_bg.webp",
                "uiFont": "assets/ui_font.ttf"
              }
            }
        """.trimIndent()
        val parsed = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertEquals(ThemePackLayoutArchetype.ZEN_SCROLL, parsed.resolvedLayout)
        assertEquals(14, parsed.bubble.cornerDp)
        assertEquals(false, parsed.bubble.asymmetricTail)
        assertEquals(0xFFD14A38L, parsed.bubble.borderArgb)
        assertEquals("展卷落墨，今日构建何物？", parsed.copy.homeGreeting)
        assertEquals("清雅书斋", parsed.copy.drawerBrand)
        assertEquals("serif", parsed.typography.uiFontPreset)
        assertEquals(100, parsed.typography.fontWeightOffset)
        assertEquals("topbar_bg.webp", parsed.assets.topbarBg)
        assertEquals("user_bubble_bg.webp", parsed.assets.userBubbleBg)
        assertEquals("assets/ui_font.ttf", parsed.assets.uiFont)

        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(parsed), fallbackId = "fb2")
        assertEquals(parsed.copy.homeGreeting, reparsed.copy.homeGreeting)
        assertEquals(parsed.typography.uiFontPreset, reparsed.typography.uiFontPreset)
        assertEquals(parsed.assets.userBubbleBg, reparsed.assets.userBubbleBg)
        assertEquals(parsed.bubble.asymmetricTail, reparsed.bubble.asymmetricTail)
    }

    @Test
    fun pickNextRotatedThemePack_avoidsCurrentWhenMultipleFavoritesExist() {
        val p1 = ResolvedThemePack(manifest = ThemePackManifest(id = "p1", name = "One"), isBuiltIn = true)
        val p2 = ResolvedThemePack(manifest = ThemePackManifest(id = "p2", name = "Two"), isBuiltIn = true)
        val p3 = ResolvedThemePack(manifest = ThemePackManifest(id = "p3", name = "Three"), isBuiltIn = false)
        val all = listOf(p1, p2, p3)

        assertNull(pickNextRotatedThemePack(all, emptySet(), "p1"))
        assertEquals("p2", pickNextRotatedThemePack(all, setOf("p2"), "p2")?.id)
        for (seed in 1L..20L) {
            val next = pickNextRotatedThemePack(all, setOf("p1", "p3"), currentPackId = "p1", randomSeed = seed)
            assertEquals("p3", next?.id)
        }
    }

    @Test
    fun readBoundedBytes_enforcesMaxLimitAndReturnsExactBytes() {
        val exact = ByteArray(1024) { (it % 251).toByte() }
        val read = readBoundedBytes(ByteArrayInputStream(exact), maxBytes = 1024L, errorLabel = "too big")
        assertArrayEquals(exact, read)

        val oversized = ByteArray(1025) { 0x42 }
        try {
            readBoundedBytes(ByteArrayInputStream(oversized), maxBytes = 1024L, errorLabel = "exceeded-limit")
            fail("Expected IllegalStateException for oversized input")
        } catch (err: IllegalStateException) {
            assertEquals("exceeded-limit", err.message)
        }
    }

    @Test
    fun themePackModelCacheKey_bustsCacheWhenLocalFileIsOverwritten() {
        assertNull(themePackModelCacheKey(null))
        assertEquals("file:///android_asset/theme-packs/a/home_bg.webp", themePackModelCacheKey("file:///android_asset/theme-packs/a/home_bg.webp"))

        val tmp = File.createTempFile("apsis-tp-cache-", ".webp")
        try {
            tmp.writeBytes(byteArrayOf(1, 2, 3, 4))
            val key1 = themePackModelCacheKey(tmp)
            tmp.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            val key2 = themePackModelCacheKey(tmp)
            assertNotNull(key1)
            assertNotNull(key2)
            assertNotEquals("Overwriting local file at same path must change cache key", key1, key2)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun optionalSlotCandidateRelativePaths_coversAllVariantsAndProtectsRequiredSlots() {
        val peekPaths = optionalSlotCandidateRelativePaths(ThemePackSlot.COMPOSER_PEEK)
        assertTrue("composer_peek.png" in peekPaths)
        assertTrue("assets/composer_peek.png" in peekPaths)
        assertTrue("composer_peek.webp" in peekPaths)
        assertTrue("assets/composer_peek.webp" in peekPaths)

        val topbarPaths = optionalSlotCandidateRelativePaths(ThemePackSlot.TOPBAR_BG)
        assertTrue("topbar_bg.png" in topbarPaths)
        assertTrue("assets/topbar_bg.webp" in topbarPaths)

        assertTrue(optionalSlotCandidateRelativePaths(ThemePackSlot.HOME_BG).isEmpty())
        assertTrue(optionalSlotCandidateRelativePaths(ThemePackSlot.CHAT_BG).isEmpty())
        assertTrue(optionalSlotCandidateRelativePaths(ThemePackSlot.AI_AVATAR).isEmpty())
    }

    @Test
    fun parseAndResolveDualModeV3Pack_switchesLightAndDarkAssetsPalettesAndCopy() {
        val raw = """
            {
              "schemaVersion": 3,
              "id": "apsis-001-washi-folio",
              "name": "和纸苔庭 · 昼夜书斋",
              "mode": "DUAL",
              "palette": {
                "canvas": "#F5F1E8",
                "accent": "#D14A38"
              },
              "darkPalette": {
                "canvas": "#0D1518",
                "accent": "#F5A623"
              },
              "composer": {
                "hintText": "落笔提问…",
                "darkHintText": "听雨写代码…"
              },
              "copy": {
                "homeGreeting": "展卷落墨",
                "drawerBrand": "清雅书斋"
              },
              "darkCopy": {
                "homeGreeting": "听雨煮茶",
                "drawerBrand": "苔庭夜雨"
              },
              "assets": {
                "homeBg": "home_bg.webp",
                "composerPeek": "composer_peek.png"
              },
              "darkAssets": {
                "homeBg": "dark/home_bg.webp"
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertTrue(manifest.isDualMode)
        assertEquals(ThemeMode.SYSTEM, manifest.suggestedMode)
        assertEquals(0xFFF5F1E8L, manifest.paletteFor(isDark = false).canvasArgb)
        assertEquals(0xFF0D1518L, manifest.paletteFor(isDark = true).canvasArgb)
        assertEquals("展卷落墨", manifest.copyFor(isDark = false).homeGreeting)
        assertEquals("听雨煮茶", manifest.copyFor(isDark = true).homeGreeting)
        assertEquals("清雅书斋", manifest.copyFor(isDark = false).drawerBrand)
        assertEquals("苔庭夜雨", manifest.copyFor(isDark = true).drawerBrand)
        assertEquals("落笔提问…", manifest.composerHintFor(isDark = false))
        assertEquals("听雨写代码…", manifest.composerHintFor(isDark = true))

        // Round-trip serialization preserves dual-mode dark fields
        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(manifest), fallbackId = "fb2")
        assertTrue(reparsed.isDualMode)
        assertEquals(0xFF0D1518L, reparsed.darkPalette.canvasArgb)
        assertEquals("dark/home_bg.webp", reparsed.darkAssets.homeBg)
        assertEquals("听雨煮茶", reparsed.darkCopy.homeGreeting)
        assertEquals("听雨写代码…", reparsed.darkComposerHint)

        // Palette blending applies full Light palette in Light mode and full Dark palette in Dark mode
        val lightApplied = applyThemePackPalette(defaultPalette(dark = false), manifest, isDark = false)
        assertEquals(Color(0xFFF5F1E8L), lightApplied.canvas)
        assertEquals(Color(0xFFD14A38L), lightApplied.accent)

        val darkApplied = applyThemePackPalette(defaultPalette(dark = true), manifest, isDark = true)
        assertEquals(Color(0xFF0D1518L), darkApplied.canvas)
        assertEquals(Color(0xFFF5A623L), darkApplied.accent)

        // ActiveThemePackState swaps slots live with fallback for shared slots
        val resolved = ResolvedThemePack(
            manifest = manifest,
            isBuiltIn = true,
            homeBgModel = "light_home",
            composerPeekModel = "shared_peek",
            darkHomeBgModel = "dark_home",
        )
        assertTrue(resolved.isDualMode)
        val dayState = ActiveThemePackState(resolved, ThemePackOverrides(), isDark = false)
        val nightState = ActiveThemePackState(resolved, ThemePackOverrides(), isDark = true)
        assertEquals("light_home", resolved.modelFor(ThemePackSlot.HOME_BG, isDark = false))
        assertEquals("dark_home", resolved.modelFor(ThemePackSlot.HOME_BG, isDark = true))
        assertEquals("shared_peek", resolved.modelFor(ThemePackSlot.COMPOSER_PEEK, isDark = false))
        assertEquals("shared_peek", resolved.modelFor(ThemePackSlot.COMPOSER_PEEK, isDark = true))
        assertEquals("展卷落墨", dayState.effectiveHomeGreeting)
        assertEquals("听雨煮茶", nightState.effectiveHomeGreeting)
        assertEquals("落笔提问…", dayState.effectiveComposerHint)
        assertEquals("听雨写代码…", nightState.effectiveComposerHint)
    }

    @Test
    fun migrateLegacyThemePackId_mapsRemovedBuiltInsAndPreservesOthers() {
        assertEquals("apsis-002-orbit-starlight", migrateLegacyThemePackId("apsis-003-celestial-muse"))
        assertEquals("apsis-001-washi-folio", migrateLegacyThemePackId("apsis-004-rainy-lantern"))
        assertEquals("apsis-001-washi-folio", migrateLegacyThemePackId("apsis-001-washi-folio"))
        assertEquals("local-custom-pack", migrateLegacyThemePackId("local-custom-pack"))
        assertEquals("", migrateLegacyThemePackId(""))
    }

    @Test
    fun parseSerializeAndResolveIcons_supportsDualModeAndTintModes() {
        val raw = """
            {
              "schemaVersion": 3,
              "id": "dual-icons-pack",
              "name": "双模图标测试包",
              "suggestedMode": "SYSTEM",
              "icons": {
                "tintMode": "AUTO",
                "appIcon": "icons/app_icon.png",
                "menu": "icons/menu.svg",
                "send": "icons/send.svg",
                "new_chat": "icons/new_chat.png"
              },
              "darkIcons": {
                "tintMode": "ORIGINAL",
                "appIcon": "dark/icons/app_icon.png",
                "send": "dark/icons/send.png"
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertTrue(manifest.isDualMode)
        assertEquals(ThemePackIconTintMode.AUTO, manifest.iconTintModeFor(isDark = false))
        assertEquals(ThemePackIconTintMode.ORIGINAL, manifest.iconTintModeFor(isDark = true))
        assertEquals("icons/menu.svg", manifest.icons.pathFor(ThemePackIconSlot.MENU))
        assertEquals("icons/new_chat.png", manifest.icons.pathFor(ThemePackIconSlot.NEW_CHAT))
        assertEquals("icons/app_icon.png", manifest.icons.appIcon)
        assertEquals("dark/icons/send.png", manifest.darkIcons.pathFor(ThemePackIconSlot.SEND))

        // Round-trip serialization preserves icons & darkIcons
        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(manifest), fallbackId = "fb2")
        assertEquals("icons/menu.svg", reparsed.icons.pathFor(ThemePackIconSlot.MENU))
        assertEquals("icons/new_chat.png", reparsed.icons.pathFor(ThemePackIconSlot.NEW_CHAT))
        assertEquals("icons/app_icon.png", reparsed.icons.appIcon)
        assertEquals("dark/icons/send.png", reparsed.darkIcons.pathFor(ThemePackIconSlot.SEND))
        assertEquals(ThemePackIconTintMode.ORIGINAL, reparsed.iconTintModeFor(isDark = true))

        // ResolvedThemePack resolves dark icon overrides with light fallback
        val resolved = ResolvedThemePack(
            manifest = manifest,
            isBuiltIn = false,
            aiAvatarModel = "day_avatar",
            iconModels = mapOf(
                ThemePackIconSlot.MENU to "day_menu.svg",
                ThemePackIconSlot.SEND to "day_send.svg",
            ),
            darkIconModels = mapOf(
                ThemePackIconSlot.SEND to "night_send.png",
            ),
            appIconModel = "day_app.png",
            darkAppIconModel = "night_app.png",
        )
        assertEquals(2, resolved.customIconCountFor(isDark = false))
        assertEquals(2, resolved.customIconCountFor(isDark = true))
        assertEquals("day_menu.svg", resolved.iconModelFor(ThemePackIconSlot.MENU, isDark = false))
        assertEquals("day_menu.svg", resolved.iconModelFor(ThemePackIconSlot.MENU, isDark = true))
        assertEquals("day_send.svg", resolved.iconModelFor(ThemePackIconSlot.SEND, isDark = false))
        assertEquals("night_send.png", resolved.iconModelFor(ThemePackIconSlot.SEND, isDark = true))
        assertEquals("day_app.png", resolved.appIconModelFor(isDark = false))
        assertEquals("night_app.png", resolved.appIconModelFor(isDark = true))

        val dayState = ActiveThemePackState(resolved, ThemePackOverrides(), isDark = false)
        val nightState = ActiveThemePackState(resolved, ThemePackOverrides(), isDark = true)
        assertEquals("day_send.svg", dayState.effectiveIconModel(ThemePackIconSlot.SEND))
        assertEquals("night_send.png", nightState.effectiveIconModel(ThemePackIconSlot.SEND))
        assertEquals(ThemePackIconTintMode.AUTO, dayState.effectiveIconTintMode)
        assertEquals(ThemePackIconTintMode.ORIGINAL, nightState.effectiveIconTintMode)
    }

    @Test
    fun svgMonochromeDetectionAndTint_tintsMonochromeAndPreservesMultiColor() {
        val currentColorSvg = """<svg viewBox="0 0 24 24" stroke="currentColor" fill="none"><path d="M4 12h16"/></svg>"""
        assertTrue(isMonochromeIconSvg(currentColorSvg))
        val tintedCurrent = applyTintToIconSvg(currentColorSvg, "#D14A38", forceAllFills = false)
        assertTrue(tintedCurrent.contains("#D14A38"))
        assertFalse(tintedCurrent.contains("currentColor"))

        val blackMonoSvg = """<svg viewBox="0 0 24 24"><path fill="#000000" d="M4 4h16v16H4z"/></svg>"""
        assertTrue(isMonochromeIconSvg(blackMonoSvg))
        val tintedBlack = applyTintToIconSvg(blackMonoSvg, "#E8B954", forceAllFills = false)
        assertTrue(tintedBlack.contains("#E8B954"))

        val multiColorSvg = """<svg viewBox="0 0 24 24"><circle fill="#FF5566" r="8"/><rect fill="#38D9C0" width="8" height="8"/></svg>"""
        assertFalse(isMonochromeIconSvg(multiColorSvg))
        val keptMulti = applyTintToIconSvg(multiColorSvg, "#FFFFFF", forceAllFills = false)
        assertTrue(keptMulti.contains("#FF5566"))
        assertTrue(keptMulti.contains("#38D9C0"))

        val forcedTint = applyTintToIconSvg(multiColorSvg, "#FFFFFF", forceAllFills = true)
        assertFalse(forcedTint.contains("#FF5566"))
        assertTrue(forcedTint.contains("#FFFFFF"))
    }

    @Test
    fun svgCssInkAndUriDetectionWorkForThemePackIcons() {
        val cssMonoSvg = """<svg viewBox="0 0 24 24"><path style="fill:#000;stroke:none" d="M2 2h20v20H2z"/></svg>"""
        assertTrue(isMonochromeIconSvg(cssMonoSvg))
        val cssTinted = applyTintToIconSvg(cssMonoSvg, "#FFFFFF", forceAllFills = false)
        assertTrue(cssTinted.contains("fill:#FFFFFF"))
        assertTrue(cssTinted.contains("stroke:none"))

        val styleBlockMono = """<svg viewBox="0 0 24 24"><style>.a{fill:#111;stroke:#333}</style><rect class="a" width="20" height="20"/></svg>"""
        assertTrue(isMonochromeIconSvg(styleBlockMono))
        val styleTinted = applyTintToIconSvg(styleBlockMono, "#E8B954", forceAllFills = false)
        assertTrue(styleTinted.contains("fill:#E8B954"))
        assertTrue(styleTinted.contains("stroke:#E8B954"))

        val rgbMono = """<svg viewBox="0 0 24 24"><path fill="rgb(0, 0, 0)" d="M4 4h16v16H4z"/></svg>"""
        assertTrue(isMonochromeIconSvg(rgbMono))

        val implicitFillWithStrokeNone = """<svg viewBox="0 0 24 24"><rect stroke="none" fill="none" width="24" height="24"/><path d="M5 12h14"/></svg>"""
        assertTrue(isMonochromeIconSvg(implicitFillWithStrokeNone))
        val implicitTinted = applyTintToIconSvg(implicitFillWithStrokeNone, "#FFFFFF", forceAllFills = false)
        assertTrue(implicitTinted.contains("<svg fill=\"#FFFFFF\""))

        val bomMissingXmlns = "\uFEFF<svg xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 24 24\"><path d=\"M0 0\"/></svg>"
        val sanitized = sanitizeIconSvgForRender(bomMissingXmlns)
        assertFalse(sanitized.startsWith("\uFEFF"))
        assertTrue(sanitized.contains("""xmlns="http://www.w3.org/2000/svg""""))

        assertTrue(isSvgIconModel("file:///data/user/0/icons/send.svg?v=2#main"))
        assertTrue(isSvgIconModel("data:image/svg+xml;utf8,<svg></svg>"))
        assertFalse(isSvgIconModel("file:///data/user/0/icons/avatar.webp"))
    }

    @Test
    fun parseSerializeAndMatchInteractiveEnvironment_supportsDualAtmosphereAndEasterEggs() {
        val raw = """
            {
              "schemaVersion": 3,
              "id": "interactive-dual-pack",
              "name": "互动双模测试包",
              "suggestedMode": "SYSTEM",
              "environment": {
                "atmosphere": "SAKURA",
                "darkAtmosphere": "SPIRIT_ORBS",
                "tint": "#EA869B",
                "darkTint": "#76DEC2",
                "parallaxDp": 12,
                "companionQuotes": ["昼景台词1", "昼景台词2"],
                "darkCompanionQuotes": ["夜景台词1"],
                "comboQuote": "昼景五连彩蛋",
                "darkComboQuote": "夜景五连彩蛋",
                "easterEggs": [
                  { "keywords": ["红豆", "团子"], "effect": "CELEBRATE", "quote": "主人的红豆团子到啦！" }
                ]
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertEquals(ThemePackAtmosphereKind.SAKURA, manifest.environment.atmosphereFor(isDark = false))
        assertEquals(ThemePackAtmosphereKind.SPIRIT_ORBS, manifest.environment.atmosphereFor(isDark = true))
        assertEquals(12, manifest.environment.parallaxDp)
        assertEquals(listOf("昼景台词1", "昼景台词2"), manifest.environment.quotesFor(isDark = false))
        assertEquals(listOf("夜景台词1"), manifest.environment.quotesFor(isDark = true))
        assertEquals("夜景五连彩蛋", manifest.environment.comboQuoteFor(isDark = true))

        // Round-trip serialization preserves environment
        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(manifest), fallbackId = "fb2")
        assertEquals(ThemePackAtmosphereKind.SAKURA, reparsed.environment.atmosphereFor(isDark = false))
        assertEquals(ThemePackAtmosphereKind.SPIRIT_ORBS, reparsed.environment.atmosphereFor(isDark = true))
        assertEquals(1, reparsed.environment.easterEggs.size)

        // Custom pack easter egg takes priority over built-in rules
        val packHit = matchThemePackEasterEgg("今天想吃红豆甜点", reparsed)
        assertNotNull(packHit)
        assertEquals("CELEBRATE", packHit!!.effect)
        assertEquals("主人的红豆团子到啦！", packHit.quote)

        // Built-in dev/daily easter egg matches cleanly
        val releaseHit = matchThemePackEasterEgg("准备发版 v0.9.55", reparsed)
        assertNotNull(releaseHit)
        assertEquals("CELEBRATE", releaseHit!!.effect)
        assertNull(matchThemePackEasterEgg("普通消息不包含触发词", reparsed))
    }

    @Test
    fun `manifest path traversal is stripped and explicit NONE atmosphere is respected`() {
        val raw = """
            {
              "schemaVersion": 3,
              "id": "sec-test-pack",
              "name": "安全与静默测试包",
              "assets": {
                "homeBg": "../../datastore/keycode_prefs.preferences_pb",
                "chatBg": "assets/chat_bg.webp"
              },
              "icons": {
                "menu": "../secret.xml",
                "send": "icons/send.svg",
                "appIcon": "../../evil.png"
              },
              "environment": {
                "atmosphere": "NONE",
                "darkAtmosphere": "NONE"
              }
            }
        """.trimIndent()

        val manifest = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertNull(manifest.assets.homeBg)
        assertEquals("assets/chat_bg.webp", manifest.assets.chatBg)
        assertNull(manifest.icons.pathFor(ThemePackIconSlot.MENU))
        assertEquals("icons/send.svg", manifest.icons.pathFor(ThemePackIconSlot.SEND))
        assertNull(manifest.icons.appIcon)
        assertEquals(ThemePackAtmosphereKind.NONE, manifest.environment.atmosphereFor(isDark = false))
        assertEquals(ThemePackAtmosphereKind.NONE, manifest.environment.atmosphereFor(isDark = true))
    }

    @Test
    fun `layout archetypes expose distinct visual tokens and top safe scaling`() {
        val folio = ThemePackLayoutArchetype.FOLIO_STAGE.layoutTokens()
        val orbit = ThemePackLayoutArchetype.ORBIT_FLOAT.layoutTokens()
        val atelier = ThemePackLayoutArchetype.ATELIER_RAIL.layoutTokens()
        val zen = ThemePackLayoutArchetype.ZEN_SCROLL.layoutTokens()

        // 4 种 AI 承载面必须互不相同
        val chromes = setOf(folio.aiCardChrome, orbit.aiCardChrome, atelier.aiCardChrome, zen.aiCardChrome)
        assertEquals(4, chromes.size)

        // 几何与空间密度分化校验
        assertTrue(orbit.topSafeMultiplier > folio.topSafeMultiplier)
        assertTrue(folio.topSafeMultiplier > atelier.topSafeMultiplier)
        assertTrue(orbit.composerCornerDp > folio.composerCornerDp)
        assertTrue(folio.composerCornerDp > atelier.composerCornerDp)
        assertTrue(orbit.composerHorizontalMarginDp > atelier.composerHorizontalMarginDp)
        assertTrue(zen.chatHorizontalPaddingDp > atelier.chatHorizontalPaddingDp)
        assertTrue(zen.chatItemSpacingDp > atelier.chatItemSpacingDp)

        // 骨架专属结构特征校验
        assertTrue(folio.composerTopAccentHairline)
        assertTrue(atelier.composerLeftAccentRail)
        assertTrue(atelier.homeShowLeftAccentRail)
        assertTrue(atelier.userBubbleAccentBorder)
        assertEquals(ThemePackHomeHeroAlignment.CENTER, orbit.homeHeroAlignment)
        assertEquals(ThemePackHomeHeroAlignment.CENTER, zen.homeHeroAlignment)
        assertEquals(ThemePackHomeHeroAlignment.START, folio.homeHeroAlignment)
        assertTrue(zen.homeCompactGlanceStrip)
        assertFalse(folio.homeCompactGlanceStrip)
        assertEquals(0f, zen.aiCardAlphaMultiplier, 0.001f)

        // Kmeer 真结构差异开关互斥校验
        assertTrue(folio.useFolioStageSheet)
        assertFalse(folio.useSplitOrbitDrawer)
        assertTrue(orbit.useSplitOrbitDrawer)
        assertFalse(orbit.useFolioStageSheet)
        assertTrue(atelier.useRightThumbRail)
        assertFalse(atelier.useZenManuscript)
        assertTrue(zen.useZenManuscript)
        assertFalse(zen.useRightThumbRail)

        // ActiveThemePackState 覆盖切换与安全窗比例缩放（数值参数一律由主题包 manifest 提供）
        val resolved = ResolvedThemePack(
            manifest = ThemePackManifest(
                id = "layout-test",
                name = "Layout",
                layoutArchetype = "FOLIO_STAGE",
                stage = ThemePackStageSpec(topSafeDp = 120, scrimAlpha = 0.14f, cardAlpha = 0.88f),
                bubble = ThemePackBubbleSpec(cornerDp = 22),
                composer = ThemePackComposerSpec(bgAlpha = 0.45f),
            ),
            isBuiltIn = false,
        )
        val defaultState = ActiveThemePackState(
            pack = resolved,
            overrides = ThemePackOverrides(),
        )
        assertEquals(120, defaultState.effectiveTopSafeDp)
        assertEquals(0.14f, defaultState.effectiveScrimAlpha, 0.001f)
        assertEquals(0.88f, defaultState.effectiveCardAlpha, 0.001f)
        assertEquals(22, defaultState.effectiveBubbleCornerDp)
        assertEquals(0.45f, defaultState.effectiveComposerBgAlpha, 0.001f)
        val orbitPack = ResolvedThemePack(
            manifest = resolved.manifest.copy(layoutArchetype = "ORBIT_FLOAT"),
            isBuiltIn = false,
        )
        val atelierPack = ResolvedThemePack(
            manifest = resolved.manifest.copy(layoutArchetype = "ATELIER_RAIL"),
            isBuiltIn = false,
        )
        val orbitState = ActiveThemePackState(pack = orbitPack, overrides = ThemePackOverrides())
        val atelierState = ActiveThemePackState(pack = atelierPack, overrides = ThemePackOverrides())
        assertEquals(ThemePackLayoutArchetype.FOLIO_STAGE, defaultState.effectiveLayout)
        assertEquals(120, defaultState.effectiveScaledTopSafeDp)
        assertEquals(ThemePackLayoutArchetype.ORBIT_FLOAT, orbitState.effectiveLayout)
        assertTrue(orbitState.effectiveScaledTopSafeDp > 140)
        assertEquals(ThemePackLayoutArchetype.ATELIER_RAIL, atelierState.effectiveLayout)
        assertTrue(atelierState.effectiveScaledTopSafeDp < 95)
    }

    @Test
    fun themePackTypography_roundTripsAllFontPropertiesAndPreservesUserCodeFont() {
        val raw = """
            {
              "schemaVersion": 3,
              "id": "typo-rich",
              "name": "排版工坊",
              "typography": {
                "uiFontPreset": "serif",
                "codeFontPreset": "apsis_dot",
                "fontWeightOffset": 100,
                "fontSizeScale": 1.08,
                "lineHeightMultiplier": 1.12,
                "letterSpacingEm": 0.02
              },
              "assets": {
                "uiFont": "assets/ui_font.otf",
                "codeFont": "assets/code_font.ttf"
              }
            }
        """.trimIndent()
        val parsed = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertTrue(parsed.typography.hasAnyOverride)
        assertEquals("serif", parsed.typography.uiFontPreset)
        assertEquals("apsis_dot", parsed.typography.codeFontPreset)
        assertEquals(100, parsed.typography.fontWeightOffset)
        assertEquals(1.08f, parsed.typography.fontSizeScale!!, 0.001f)
        assertEquals(1.12f, parsed.typography.lineHeightMultiplier!!, 0.001f)
        assertEquals(0.02f, parsed.typography.letterSpacingEm!!, 0.001f)
        assertEquals("assets/ui_font.otf", parsed.assets.uiFont)
        assertEquals("assets/code_font.ttf", parsed.assets.codeFont)

        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(parsed), fallbackId = "fb2")
        assertEquals(parsed.typography, reparsed.typography)
        assertEquals(parsed.assets.uiFont, reparsed.assets.uiFont)
        assertEquals(parsed.assets.codeFont, reparsed.assets.codeFont)

        // 场景 A：主题包只指定 uiFontPreset="serif"，未指定 codeFontPreset -> 保留用户原有的 Apsis Mono 代码字体
        val serifOnlyPack = ResolvedThemePack(
            manifest = ThemePackManifest(
                id = "serif-only",
                name = "和纸",
                typography = ThemePackTypographySpec(
                    uiFontPreset = "serif",
                    lineHeightMultiplier = 1.08f,
                    letterSpacingEm = 0.01f,
                ),
            ),
            isBuiltIn = true,
        )
        val userBase = KeyCodeFontConfig(
            uiPreset = UiFontPreset.APSIS_MONO_HYBRID,
            fontWeightOffset = 0,
            fontSizeScale = 1.0f,
        )
        val mergedA = resolveEffectiveFontConfig(
            base = userBase,
            activeThemePack = ActiveThemePackState(
                pack = serifOnlyPack,
                overrides = ThemePackOverrides(activePackId = "serif-only", applyTypography = true),
            ),
        )
        assertEquals(UiFontPreset.SERIF, mergedA.uiPreset)
        assertEquals(CodeFontPreset.APSIS_MONO, mergedA.codePreset)
        assertEquals(1.08f, mergedA.lineHeightMultiplier, 0.001f)
        assertEquals(0.01f, mergedA.letterSpacingEm, 0.001f)
        assertTrue(serifOnlyPack.hasTypographyOverrides)
        assertTrue(serifOnlyPack.typographySummary().contains("衬线"))

        // 场景 B：关闭 applyTypography 时完全恢复用户全局配置
        val mergedDisabled = resolveEffectiveFontConfig(
            base = userBase,
            activeThemePack = ActiveThemePackState(
                pack = serifOnlyPack,
                overrides = ThemePackOverrides(activePackId = "serif-only", applyTypography = false),
            ),
        )
        assertEquals(userBase, mergedDisabled)

        // 场景 C：完整主题包附带全部字体属性时正确覆盖
        val richPack = ResolvedThemePack(manifest = parsed, isBuiltIn = false)
        val mergedRich = resolveEffectiveFontConfig(
            base = userBase,
            activeThemePack = ActiveThemePackState(
                pack = richPack,
                overrides = ThemePackOverrides(activePackId = "typo-rich", applyTypography = true),
            ),
        )
        assertEquals(UiFontPreset.SERIF, mergedRich.uiPreset)
        assertEquals(CodeFontPreset.APSIS_DOT, mergedRich.codePreset)
        assertEquals(100, mergedRich.fontWeightOffset)
        assertEquals(1.08f, mergedRich.fontSizeScale, 0.001f)
        assertEquals(1.12f, mergedRich.lineHeightMultiplier, 0.001f)
        assertEquals(0.02f, mergedRich.letterSpacingEm, 0.001f)

        // 魔数校验：TTF / OTF / TTC 识别 & 损坏文件拦截
        assertEquals("otf", KeyCodeFontManager.detectFontExtension(byteArrayOf('O'.code.toByte(), 'T'.code.toByte(), 'T'.code.toByte(), 'O'.code.toByte())))
        assertEquals("ttc", KeyCodeFontManager.detectFontExtension(byteArrayOf('t'.code.toByte(), 't'.code.toByte(), 'c'.code.toByte(), 'f'.code.toByte())))
        assertEquals("ttf", KeyCodeFontManager.detectFontExtension(byteArrayOf(0x00, 0x01, 0x00, 0x00)))
        assertNull(KeyCodeFontManager.detectFontExtension(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
    }

    @Test
    fun applyThemePackPalette_enforcesWcagReadabilityOnLowContrastPacks() {
        val lightBase = defaultPalette(dark = false)
        val darkBase = defaultPalette(dark = true)

        // 浅色主题配极浅灰强调色与极浅文字 -> 自动拉升至可读 WCAG 对比度
        val lowContrastLight = ThemePackManifest(
            id = "low-light",
            name = "Low Light",
            palette = ThemePackPaletteSpec(
                canvasArgb = 0xFFFFFFFFL,
                cardArgb = 0xFFFAFAFAL,
                fgArgb = 0xFFCCCCCCL,
                mutedArgb = 0xFFDDDDDDL,
                accentArgb = 0xFFE5E7EBL,
                userBgArgb = 0xFFEEEEEE,
                userFgArgb = 0xFFFFFFFFL,
            ),
        )
        val mergedLight = applyThemePackPalette(lightBase, lowContrastLight, isDark = false)
        assertTrue(wcagContrastRatio(mergedLight.foreground, mergedLight.card) >= 6.4f)
        assertTrue(wcagContrastRatio(mergedLight.accent, mergedLight.card) >= 3.3f)
        assertTrue(wcagContrastRatio(mergedLight.onAccent, mergedLight.accent) >= 4.5f)
        assertTrue(wcagContrastRatio(mergedLight.userBubbleText, mergedLight.userBubble) >= 4.4f)
        assertTrue(wcagContrastRatio(mergedLight.onAccentSoft, mergedLight.accentSoft) >= 4.4f)

        // 深色主题配极暗强调色与暗文字 -> 自动提亮至可读对比度
        val lowContrastDark = ThemePackManifest(
            id = "low-dark",
            name = "Low Dark",
            darkPalette = ThemePackPaletteSpec(
                canvasArgb = 0xFF0A0A0CL,
                cardArgb = 0xFF141418L,
                fgArgb = 0xFF282830L,
                accentArgb = 0xFF1E2235L,
                userBgArgb = 0xFF1B1B22L,
                userFgArgb = 0xFF222228L,
            ),
        )
        val mergedDark = applyThemePackPalette(darkBase, lowContrastDark, isDark = true)
        assertTrue(wcagContrastRatio(mergedDark.foreground, mergedDark.card) >= 6.4f)
        assertTrue(wcagContrastRatio(mergedDark.accent, mergedDark.card) >= 3.3f)
        assertTrue(wcagContrastRatio(mergedDark.onAccent, mergedDark.accent) >= 4.5f)
        assertTrue(wcagContrastRatio(mergedDark.userBubbleText, mergedDark.userBubble) >= 4.4f)
    }

    @Test
    fun bubbleStyleCrestAndNineSliceSpec_roundTripAndRemainCharacterAgnostic() {
        val raw = """
            {
              "id": "custom-external-pack",
              "name": "External Pack",
              "layoutArchetype": "FOLIO_STAGE",
              "bubble": {
                "style": "ORBIT_PRISM",
                "cornerDp": 16,
                "sliceInsetsDp": 22
              },
              "assets": {
                "bubbleCrest": "assets/bubble_crest.svg"
              },
              "darkAssets": {
                "bubbleCrest": "assets/dark/bubble_crest.svg"
              }
            }
        """.trimIndent()
        val parsed = parseThemePackManifestJson(raw, fallbackId = "fb")
        assertEquals("ORBIT_PRISM", parsed.bubble.style)
        assertEquals(22, parsed.bubble.sliceInsetsDp)
        assertEquals("assets/bubble_crest.svg", parsed.assets.bubbleCrest)
        assertEquals("assets/dark/bubble_crest.svg", parsed.darkAssets.bubbleCrest)

        val reparsed = parseThemePackManifestJson(serializeThemePackManifestJson(parsed), fallbackId = "fb2")
        assertEquals("ORBIT_PRISM", reparsed.bubble.style)
        assertEquals(22, reparsed.bubble.sliceInsetsDp)
        assertEquals("assets/bubble_crest.svg", reparsed.assets.bubbleCrest)
        assertEquals("assets/dark/bubble_crest.svg", reparsed.darkAssets.bubbleCrest)

        val crestCandidates = optionalSlotCandidateRelativePaths(ThemePackSlot.BUBBLE_CREST)
        assertTrue("bubble_crest.svg" in crestCandidates)
        assertTrue("assets/bubble_crest.png" in crestCandidates)

        fun stateOf(
            manifest: ThemePackManifest,
            isDark: Boolean = false,
            crestModel: Any? = null,
            darkCrestModel: Any? = null,
        ) = ActiveThemePackState(
            pack = ResolvedThemePack(
                manifest = manifest,
                isBuiltIn = false,
                bubbleCrestModel = crestModel,
                darkBubbleCrestModel = darkCrestModel,
            ),
            overrides = ThemePackOverrides(),
            isDark = isDark,
        )

        // 1. 显式 manifest.bubble.style 优先，且昼夜 bubbleCrest 独立切换
        val lightWithCrest = stateOf(parsed, isDark = false, crestModel = "light_crest.svg", darkCrestModel = "dark_crest.svg")
        val darkWithCrest = stateOf(parsed, isDark = true, crestModel = "light_crest.svg", darkCrestModel = "dark_crest.svg")
        assertEquals(ThemePackBubbleStyle.ORBIT_PRISM, lightWithCrest.effectiveBubbleStyle)
        assertEquals("light_crest.svg", lightWithCrest.effectiveBubbleCrestModel)
        assertEquals("dark_crest.svg", darkWithCrest.effectiveBubbleCrestModel)

        // 2. 内置主题包与 4 大通用骨架自动匹配
        assertEquals(
            ThemePackBubbleStyle.WASHI_FOLIO,
            stateOf(ThemePackManifest(id = "apsis-001-washi-folio", name = "Washi")).effectiveBubbleStyle,
        )
        assertEquals(
            ThemePackBubbleStyle.ORBIT_PRISM,
            stateOf(ThemePackManifest(id = "apsis-002-orbit-starlight", name = "Orbit")).effectiveBubbleStyle,
        )
        assertEquals(
            ThemePackBubbleStyle.ATELIER_BLUEPRINT,
            stateOf(ThemePackManifest(id = "studio", name = "Atelier", layoutArchetype = "ATELIER_RAIL")).effectiveBubbleStyle,
        )
        assertEquals(
            ThemePackBubbleStyle.ZEN_MANUSCRIPT,
            stateOf(ThemePackManifest(id = "zen", name = "Zen", layoutArchetype = "ZEN_SCROLL")).effectiveBubbleStyle,
        )

        // 3. 外部包即便带 SPIRIT_ORBS / SAKURA / FIREFLIES 氛围，也严格走通用骨架形制，绝不硬编码猜测角色
        assertEquals(
            ThemePackBubbleStyle.WASHI_FOLIO,
            stateOf(
                ThemePackManifest(
                    id = "external-anime-pack",
                    name = "External Anime",
                    layoutArchetype = "FOLIO_STAGE",
                    environment = ThemePackEnvironmentSpec(atmosphere = "SAKURA", darkAtmosphere = "SPIRIT_ORBS"),
                ),
            ).effectiveBubbleStyle,
        )
    }

    @Test
    fun workshopRepository_parsesHostShelfCatalogUrlsAndInspectsZipOrPolyglot() {
        // 1. 剪贴板与深链识别
        assertEquals(
            "https://example.com/a.apsis-theme.zip",
            ThemeWorkshopRepository.looksLikeThemeUrl("https://example.com/a.apsis-theme.zip"),
        )
        assertEquals(
            "http://192.168.1.2:3888/api/themes/demo.zip/download",
            ThemeWorkshopRepository.looksLikeThemeUrl("http://192.168.1.2:3888/api/themes/demo.zip/download"),
        )
        assertNull(ThemeWorkshopRepository.looksLikeThemeUrl("https://example.com/index.html"))
        assertEquals(
            "https://example.com/a.apsis-theme.zip",
            ThemeWorkshopRepository.extractDeepLinkThemeUrl("apsis://theme?url=https%3A%2F%2Fexample.com%2Fa.apsis-theme.zip"),
        )
        assertEquals(
            "https://example.com/b.zip",
            ThemeWorkshopRepository.extractDeepLinkThemeUrl("keycode://theme?url=https%3A%2F%2Fexample.com%2Fb.zip"),
        )
        assertNull(ThemeWorkshopRepository.extractDeepLinkThemeUrl("apsis://theme?url=file:///etc/passwd"))

        // 2. 宿主机 /api/themes 解析
        val hostJson = """
            {
              "dir": "/home/hina/.keycode/themes",
              "themes": [
                {
                  "id": "demo-dual",
                  "fileName": "demo-dual.apsis-theme.zip",
                  "name": "演示昼夜主题",
                  "author": "Hina",
                  "layoutArchetype": "ORBIT_FLOAT",
                  "isDualMode": true,
                  "hasBubbleCrest": true,
                  "iconCount": 12,
                  "paletteSwatches": ["#F7F5FC", "#7C6DF2", "#6B7AF2"],
                  "fileSize": 1048576,
                  "coverUrl": "/api/themes/demo-dual.apsis-theme.zip/cover",
                  "darkCoverUrl": "/api/themes/demo-dual.apsis-theme.zip/cover?dark=1",
                  "downloadUrl": "/api/themes/demo-dual.apsis-theme.zip/download"
                }
              ]
            }
        """.trimIndent()
        val shelf = ThemeWorkshopRepository.parseHostThemeShelfJson(hostJson, baseUrl = "http://127.0.0.1:3888")
        assertEquals("/home/hina/.keycode/themes", shelf.dir)
        assertEquals(1, shelf.themes.size)
        val item = shelf.themes.first()
        assertEquals("demo-dual", item.id)
        assertTrue(item.isDualMode)
        assertTrue(item.hasBubbleCrest)
        assertEquals("http://127.0.0.1:3888/api/themes/demo-dual.apsis-theme.zip/download", item.downloadUrl)
        assertEquals(3, item.paletteSwatches.size)

        // 3. 在线 catalog.json 解析
        val onlineJson = """
            {
              "name": "Community Hub",
              "themes": [
                {
                  "id": "ocean-v2",
                  "name": "深海潮汐",
                  "layout": "ZEN_SCROLL",
                  "url": "packs/ocean-v2.apsis-theme.zip",
                  "cover": "covers/ocean.webp"
                }
              ]
            }
        """.trimIndent()
        val (feedName, onlineItems) = ThemeWorkshopRepository.parseOnlineCatalogJson(
            onlineJson,
            feedUrl = "https://cdn.example.com/hub/catalog.json",
        )
        assertEquals("Community Hub", feedName)
        assertEquals(1, onlineItems.size)
        assertEquals("https://cdn.example.com/hub/packs/ocean-v2.apsis-theme.zip", onlineItems.first().downloadUrl)
        assertEquals("https://cdn.example.com/hub/covers/ocean.webp", onlineItems.first().coverUrl)

        // 4. inspectCandidateBytes 识别 ZIP 与图种 PNG
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
            zos.write("""{"id":"zip-test","name":"压缩包测试","layoutArchetype":"ATELIER_RAIL"}""".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val zipBytes = baos.toByteArray()
        val zipPreview = ThemePackRepository.inspectCandidateBytes(zipBytes)
        assertNotNull(zipPreview)
        assertEquals("压缩包测试", zipPreview!!.manifest.name)
        assertEquals(false, zipPreview.isPolyglotPng)

        val pngPrefix = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val polyglot = pngPrefix + zipBytes
        val polyPreview = ThemePackRepository.inspectCandidateBytes(polyglot)
        assertNotNull(polyPreview)
        assertEquals("压缩包测试", polyPreview!!.manifest.name)
        assertEquals(true, polyPreview.isPolyglotPng)
    }

    @Test
    fun themePackOwnsMaterialAndComposerStylesWithLiquidGlassDefault() {
        val y2kJson = """
            {
              "schemaVersion": 3,
              "id": "y2k-candy-test",
              "name": "Y2K 糖果测试",
              "layoutArchetype": "ORBIT_FLOAT",
              "materialStyle": "Y2K_ACRYLIC",
              "composer": {
                "style": "Y2K_WINDOW",
                "hintText": "Y2K 输入"
              }
            }
        """.trimIndent()
        val y2kManifest = parseThemePackManifestJson(y2kJson, fallbackId = "fallback")
        assertEquals("Y2K_ACRYLIC", y2kManifest.materialStyle)
        assertEquals("Y2K_WINDOW", y2kManifest.composer.style)

        val y2kState = ActiveThemePackState(pack = ResolvedThemePack(manifest = y2kManifest, isBuiltIn = false), overrides = ThemePackOverrides())
        assertEquals(dev.keycode.app.data.GlassMaterialMode.Y2K_WINDOW, y2kState.effectiveMaterialStyle)
        assertEquals(ThemePackComposerStyle.Y2K_WINDOW, y2kState.effectiveComposerStyle)
        assertEquals(ThemePackBubbleStyle.Y2K_ACRYLIC, y2kState.effectiveBubbleStyle)

        // Round-trip serialization preserves both fields
        val roundTripped = parseThemePackManifestJson(serializeThemePackManifestJson(y2kManifest), fallbackId = "rt")
        assertEquals("Y2K_ACRYLIC", roundTripped.materialStyle)
        assertEquals("Y2K_WINDOW", roundTripped.composer.style)

        // Unspecified theme falls back cleanly to ColorOS 17 LUMINOUS_GLASS + DEFAULT capsule composer
        val defaultManifest = parseThemePackManifestJson("""{"id":"plain","name":"Plain"}""", fallbackId = "plain")
        val defaultState = ActiveThemePackState(pack = ResolvedThemePack(manifest = defaultManifest, isBuiltIn = false), overrides = ThemePackOverrides())
        assertEquals(dev.keycode.app.data.GlassMaterialMode.LUMINOUS_GLASS, defaultState.effectiveMaterialStyle)
        assertEquals(ThemePackComposerStyle.DEFAULT, defaultState.effectiveComposerStyle)

        // Legacy LIQUID_GLASS manifests map seamlessly to LUMINOUS_GLASS without breaking deserialization
        val legacyLiquidManifest = parseThemePackManifestJson(
            """{"id":"legacy-liquid","name":"Legacy Liquid","materialStyle":"LIQUID_GLASS"}""",
            fallbackId = "legacy-liquid",
        )
        val legacyLiquidState = ActiveThemePackState(
            pack = ResolvedThemePack(manifest = legacyLiquidManifest, isBuiltIn = false),
            overrides = ThemePackOverrides(),
        )
        assertEquals(dev.keycode.app.data.GlassMaterialMode.LUMINOUS_GLASS, legacyLiquidState.effectiveMaterialStyle)
        assertEquals(
            dev.keycode.app.data.GlassMaterialMode.LUMINOUS_GLASS,
            dev.keycode.app.data.GlassMaterialMode.fromKeyOrNull("GLASS_LIGHT"),
        )
    }

    @Test
    fun bentoStudioArchetypeEnforcesUnified14dpHorizontalRailAndDefaults() {
        val json = """
            {
              "schemaVersion": 3,
              "id": "bento-rail-test",
              "name": "Bento 模块舱测试",
              "layoutArchetype": "BENTO_STUDIO",
              "materialStyle": "Y2K_ACRYLIC",
              "composer": { "style": "Y2K_WINDOW", "cornerDp": 16 }
            }
        """.trimIndent()
        val manifest = parseThemePackManifestJson(json, fallbackId = "fb")
        assertEquals("BENTO_STUDIO", manifest.layoutArchetype)
        assertEquals(ThemePackLayoutArchetype.BENTO_STUDIO, ThemePackLayoutArchetype.fromKey("BENTO_STUDIO"))

        val state = ActiveThemePackState(
            pack = ResolvedThemePack(manifest = manifest, isBuiltIn = false),
            overrides = ThemePackOverrides(),
        )
        val tokens = state.layoutTokens
        assertEquals(true, tokens.useBentoStudio)
        assertEquals(14, tokens.topBarHorizontalPaddingDp)
        assertEquals(10, tokens.topBarCapsuleCornerDp)
        assertEquals(10, tokens.topBarOrbCornerDp)
        assertEquals(12, tokens.aiCardCornerDp)
        assertEquals(12, tokens.userBubbleCornerOverrideDp)
        assertEquals(11, tokens.drawerCardCornerDp)
        assertEquals(14, tokens.chatHorizontalPaddingDp)
        assertEquals(14, tokens.composerHorizontalMarginDp)
        assertEquals(14, tokens.homeHorizontalPaddingDp)
        assertEquals(0f, tokens.topSafeMultiplier, 0.001f)
        assertEquals(ThemePackAiCardChrome.BENTO_MODULE, tokens.aiCardChrome)
        assertEquals(ThemePackBubbleStyle.Y2K_ACRYLIC, state.effectiveBubbleStyle)

        val defaultBubbleState = ActiveThemePackState(
            pack = ResolvedThemePack(
                manifest = ThemePackManifest(id = "plain-bento", name = "Plain Bento", layoutArchetype = "BENTO_STUDIO"),
                isBuiltIn = false,
            ),
            overrides = ThemePackOverrides(),
        )
        assertEquals(ThemePackBubbleStyle.Y2K_ACRYLIC, defaultBubbleState.effectiveBubbleStyle)

        val roundTripped = parseThemePackManifestJson(serializeThemePackManifestJson(manifest), fallbackId = "rt")
        assertEquals("BENTO_STUDIO", roundTripped.layoutArchetype)
        assertEquals(ThemePackLayoutArchetype.BENTO_STUDIO, roundTripped.resolvedLayout)
    }

    @Test
    fun workshopShelfParsesV4FieldsAndDetectsRemoteUpdates() {
        val raw = """
            {
              "dir": "/home/hina/.keycode/themes",
              "themes": [
                {
                  "id": "demo-v4-pack",
                  "fileName": "demo-v4-pack.apsis-theme.zip",
                  "name": "千夏 · v4 骨架",
                  "author": "Hina",
                  "layoutArchetype": "BENTO_STUDIO",
                  "isDualMode": true,
                  "hasLayoutDsl": true,
                  "hasWatermark": true,
                  "schemaVersion": 4,
                  "iconCount": 12,
                  "updatedAt": "2026-12-21T10:00:10.000Z",
                  "coverUrl": "/api/themes/demo-v4-pack.apsis-theme.zip/cover",
                  "darkCoverUrl": "/api/themes/demo-v4-pack.apsis-theme.zip/cover?mode=dark",
                  "downloadUrl": "/api/themes/demo-v4-pack.apsis-theme.zip/download"
                }
              ]
            }
        """.trimIndent()

        val shelf = ThemeWorkshopRepository.parseHostThemeShelfJson(raw, baseUrl = "http://127.0.0.1:3888")
        assertEquals(1, shelf.themes.size)
        val item = shelf.themes.first()
        assertEquals("demo-v4-pack", item.id)
        assertTrue(item.isDualMode)
        assertTrue(item.hasLayoutDsl)
        assertTrue(item.hasWatermark)
        assertEquals(4, item.schemaVersion)
        assertEquals(12, item.iconCount)
        assertEquals("http://127.0.0.1:3888/api/themes/demo-v4-pack.apsis-theme.zip/cover?mode=dark", item.darkCoverUrl)

        val remoteMs = java.time.Instant.parse("2026-12-21T10:00:10.000Z").toEpochMilli()
        assertTrue(ThemeWorkshopRepository.isRemoteThemeNewer(item.updatedAt, remoteMs - 10_000L))
        assertFalse(ThemeWorkshopRepository.isRemoteThemeNewer(item.updatedAt, remoteMs - 1_000L))
        assertFalse(ThemeWorkshopRepository.isRemoteThemeNewer(item.updatedAt, remoteMs + 5_000L))
        assertFalse(ThemeWorkshopRepository.isRemoteThemeNewer("", remoteMs - 10_000L))
        assertFalse(ThemeWorkshopRepository.isRemoteThemeNewer(item.updatedAt, 0L))
    }

    @Test
    fun bundledBuiltInThemePacksUseLuminousGlassWithoutLegacyEnvironment() {
        assertEquals(DslSurfaceKind.LIQUID_GLASS, DslSurfaceKind.fromKey("LUMINOUS_GLASS", DslSurfaceKind.SOFT_TINT))
        assertEquals(DslSurfaceKind.LIQUID_GLASS, DslSurfaceKind.fromKey("COLOROS_GLASS", DslSurfaceKind.SOFT_TINT))
        assertEquals("光场玻璃", DslSurfaceKind.LIQUID_GLASS.label)

        for (packId in ThemePackRepository.BUILT_IN_IDS) {
            val packDir = listOf(
                java.io.File("src/main/assets/theme-packs/$packId"),
                java.io.File("app/src/main/assets/theme-packs/$packId"),
                java.io.File("android/app/src/main/assets/theme-packs/$packId"),
            ).firstOrNull { it.isDirectory }
                ?: error("Bundled theme pack directory not found for $packId")

            val manifestRaw = java.io.File(packDir, "manifest.json").readText(Charsets.UTF_8)
            val layoutRaw = java.io.File(packDir, "layout.json").readText(Charsets.UTF_8)
            val manifest = parseThemePackManifestJson(manifestRaw, fallbackId = packId)
            val dsl = parseThemePackLayoutDslJson(layoutRaw)

            assertEquals(packId, manifest.id)
            assertEquals("LUMINOUS_GLASS", manifest.materialStyle)
            assertEquals(
                dev.keycode.app.data.GlassMaterialMode.LUMINOUS_GLASS,
                ActiveThemePackState(
                    pack = ResolvedThemePack(manifest = manifest, isBuiltIn = true, layoutDsl = dsl),
                    overrides = ThemePackOverrides(),
                ).effectiveMaterialStyle,
            )
            assertFalse("Bundled pack $packId should not ship legacy environment block", manifestRaw.contains("\"environment\""))
            assertFalse("Bundled pack $packId should not ship legacy showPeekSticker", layoutRaw.contains("\"showPeekSticker\""))

            assertNotNull("Bundled pack $packId must have valid layout.json", dsl)
            assertEquals(DslSurfaceKind.LIQUID_GLASS, dsl!!.topBar.surface)
            assertEquals(DslSurfaceKind.LIQUID_GLASS, dsl.chat.composer.surface)
            val quickDock = dsl.home.filterIsInstance<DslHomeNode.QuickDock>().firstOrNull()
            assertNotNull("Bundled pack $packId should include quick_dock", quickDock)
            assertEquals(DslSurfaceKind.LIQUID_GLASS, quickDock!!.surface)
        }
    }
}
