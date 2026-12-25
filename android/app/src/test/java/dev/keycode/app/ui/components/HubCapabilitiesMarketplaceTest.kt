package dev.keycode.app.ui.components

import dev.keycode.app.data.HubMarketplaceItem
import org.junit.Assert.assertEquals
import org.junit.Test

class HubCapabilitiesMarketplaceTest {

    private val sampleItems = listOf(
        HubMarketplaceItem(
            id = "antigravity-plugins-partners/plugin/context7",
            marketplace = "antigravity-plugins-partners",
            displayName = "Context7",
            description = "Up-to-date documentation lookup",
            featured = true,
            categoryIds = listOf("developer-tools"),
            installed = false,
        ),
        HubMarketplaceItem(
            id = "antigravity-plugins-official/plugin/gmail",
            marketplace = "antigravity-plugins-official",
            displayName = "Gmail",
            description = "Search, read and draft emails",
            featured = false,
            categoryIds = listOf("google-workspace"),
            installed = false,
            requiresOAuthHint = true,
        ),
        HubMarketplaceItem(
            id = "antigravity-plugins-partners/plugin/cloudflare",
            marketplace = "antigravity-plugins-partners",
            displayName = "Cloudflare",
            description = "Workers and Pages",
            featured = false,
            categoryIds = listOf("cloud-hosting-deployment", "developer-tools"),
            installed = true,
            installedPluginName = "cloudflare",
        ),
    )

    @Test
    fun filtersByFeaturedInstalledCategoryAndSearchQuery() {
        assertEquals(3, filterMarketplaceItems(sampleItems, null, "").size)
        assertEquals(listOf("Context7"), filterMarketplaceItems(sampleItems, "__featured__", "").map { it.displayName })
        assertEquals(listOf("Cloudflare"), filterMarketplaceItems(sampleItems, "__installed__", "").map { it.displayName })
        assertEquals(listOf("Gmail"), filterMarketplaceItems(sampleItems, "google-workspace", "").map { it.displayName })
        assertEquals(listOf("Context7"), filterMarketplaceItems(sampleItems, "developer-tools", "doc").map { it.displayName })
    }

    @Test
    fun localizesOfficialCategoryLabelsWithFallback() {
        assertEquals("Google 办公", formatMarketplaceCategoryLabel("google-workspace", "Google Workspace"))
        assertEquals("开发工具", formatMarketplaceCategoryLabel("developer-tools", "Developer Tools"))
        assertEquals("Custom Cat", formatMarketplaceCategoryLabel("custom-unknown", "Custom Cat"))
    }

    @Test
    fun cleansQuotaGroupDescriptionPrefixAndSeparators() {
        assertEquals(
            "Gemini Neon · Gemini Carbon · Gemini Helium",
            dev.keycode.app.ui.screens.cleanQuotaGroupDescription(
                "Models within this group: Gemini Neon, Gemini Carbon, Gemini Helium",
            ),
        )
        assertEquals(null, dev.keycode.app.ui.screens.cleanQuotaGroupDescription("   "))
    }

    @Test
    fun formatsReclaimModeAndIntervalLabels() {
        assertEquals("仅压缩", formatReclaimModeLabel("compact"))
        assertEquals("深度清理", formatReclaimModeLabel("clean"))
        assertEquals("压缩+清理", formatReclaimModeLabel("compact_and_clean"))
        assertEquals("每 12 时", formatReclaimIntervalLabel(12))
        assertEquals("每天", formatReclaimIntervalLabel(24))
        assertEquals("每 3 天", formatReclaimIntervalLabel(72))
    }
}
