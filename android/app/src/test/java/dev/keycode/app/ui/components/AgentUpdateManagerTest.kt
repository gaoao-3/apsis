package dev.keycode.app.ui.components

import dev.keycode.app.data.AgentUpdateInfo
import dev.keycode.app.data.AgentUpdatesOverview
import dev.keycode.app.data.KeyCodeJson
import dev.keycode.app.data.PiLocalExtensionInfo
import dev.keycode.app.data.PiMcpServerSummary
import dev.keycode.app.data.PiPackageInfo
import dev.keycode.app.data.PiPackagesOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUpdateManagerTest {
    @Test
    fun formatsInstallSourcesAndVersionSummaries() {
        assertEquals("原生 CLI", formatAgentInstallSourceLabel("native"))
        assertEquals("托管安装", formatAgentInstallSourceLabel("managed"))
        assertEquals("npm 全局", formatAgentInstallSourceLabel("npm"))
        assertEquals("pnpm 全局", formatAgentInstallSourceLabel("pnpm"))
        assertEquals("自定义路径", formatAgentInstallSourceLabel("custom"))
        assertEquals("未安装", formatAgentInstallSourceLabel("missing"))

        val outdatedPi = AgentUpdateInfo(
            driver = "pi",
            name = "Pi Coding Agent",
            installed = true,
            installSource = "pnpm",
            currentVersion = "0.18.0",
            latestVersion = "0.19.2",
            updateCheckMode = "npm_registry",
            updateAvailable = true,
            canUpdate = true,
        )
        assertEquals("v0.18.0 → v0.19.2", formatAgentVersionSummary(outdatedPi))
        assertEquals("立即更新", resolveAgentActionLabel(outdatedPi))

        val selfUpdaterAgy = AgentUpdateInfo(
            driver = "agy",
            name = "Antigravity CLI",
            installed = true,
            installSource = "native",
            currentVersion = "1.5.23",
            updateCheckMode = "self_updater",
            updateAvailable = false,
            canUpdate = true,
        )
        assertEquals("v1.5.23 · 支持 CLI 自更新", formatAgentVersionSummary(selfUpdaterAgy))
        assertEquals("检查并升级", resolveAgentActionLabel(selfUpdaterAgy))

        val managedUpToDateAgy = AgentUpdateInfo(
            driver = "agy",
            name = "Antigravity CLI",
            installed = true,
            installSource = "managed",
            currentVersion = "1.5.32",
            latestVersion = "1.5.32",
            updateCheckMode = "self_updater",
            updateAvailable = false,
            canUpdate = true,
        )
        assertEquals("v1.5.32 · 已是最新", formatAgentVersionSummary(managedUpToDateAgy))
        assertEquals("重新安装最新", resolveAgentActionLabel(managedUpToDateAgy))
        assertFalse(isEligibleForBatchAgentUpdate(managedUpToDateAgy))
        assertTrue(isEligibleForBatchAgentUpdate(selfUpdaterAgy))
        assertTrue(isEligibleForBatchAgentUpdate(outdatedPi))

        val missingCodex = AgentUpdateInfo(
            driver = "codex",
            name = "OpenAI Codex",
            installed = false,
            installSource = "missing",
            latestVersion = "0.45.0",
            canInstall = true,
        )
        assertEquals("未安装 · 最新 v0.45.0", formatAgentVersionSummary(missingCodex))
        assertEquals("一键安装", resolveAgentActionLabel(missingCodex))
    }

    @Test
    fun summarizesHeaderAndDurationAndParsesJsonPayload() {
        val overview = AgentUpdatesOverview(
            checkedAt = "2026-12-09T11:20:00Z",
            installedCount = 3,
            updatableCount = 1,
            agents = listOf(
                AgentUpdateInfo(driver = "agy", name = "Antigravity CLI", installed = true),
                AgentUpdateInfo(driver = "pi", name = "Pi Coding Agent", installed = true, updateAvailable = true),
                AgentUpdateInfo(driver = "claude", name = "Claude Code", installed = true),
                AgentUpdateInfo(driver = "codex", name = "OpenAI Codex", installed = false),
            ),
        )
        assertEquals("已安装 3/4 · 1 个可更新", summarizeAgentUpdatesHeader(overview))
        assertEquals("450ms", formatAgentDurationLabel(450L))
        assertEquals("2.4s", formatAgentDurationLabel(2400L))
        assertEquals("1m 15s", formatAgentDurationLabel(75_000L))

        val rawJson = """
            {
              "checkedAt": "2026-12-09T11:20:00.000Z",
              "updatingDrivers": [],
              "installedCount": 1,
              "updatableCount": 0,
              "agents": [
                {
                  "driver": "agy",
                  "name": "Antigravity CLI",
                  "installed": true,
                  "binPath": "/home/hina/.local/bin/agy",
                  "installSource": "native",
                  "currentVersion": "1.5.23",
                  "updateCheckMode": "self_updater",
                  "updateAvailable": false,
                  "canUpdate": true,
                  "canInstall": false,
                  "updateCommand": "agy update",
                  "activeRunningThreads": 1,
                  "updating": false
                }
              ]
            }
        """.trimIndent()
        val parsed = KeyCodeJson.instance.decodeFromString(AgentUpdatesOverview.serializer(), rawJson)
        assertEquals(1, parsed.installedCount)
        assertEquals("agy", parsed.agents.first().driver)
        assertTrue(parsed.agents.first().canUpdate)
        assertFalse(parsed.agents.first().updateAvailable)
        assertEquals(1, parsed.agents.first().activeRunningThreads)
    }

    @Test
    fun formatsPiPackagesSummaryBadgesAndJson() {
        val outdated = PiPackageInfo(
            source = "npm:@cortexkit/pi-magic-context",
            name = "@cortexkit/pi-magic-context",
            kind = "npm",
            installed = true,
            installedVersion = "0.49.135",
            latestVersion = "0.49.144",
            updateAvailable = true,
        )
        val upToDate = PiPackageInfo(
            source = "npm:pi-lens",
            name = "pi-lens",
            kind = "npm",
            installed = true,
            installedVersion = "4.6.2",
            latestVersion = "4.6.2",
            updateAvailable = false,
        )
        val gitPkg = PiPackageInfo(
            source = "git:github.com/example/ext",
            name = "ext",
            kind = "git",
            installed = true,
        )
        assertEquals("v0.49.135 → v0.49.144", formatPiPackageVersionBadge(outdated))
        assertEquals("v4.6.2", formatPiPackageVersionBadge(upToDate))
        assertEquals("Git 源", formatPiPackageVersionBadge(gitPkg))

        val overview = PiPackagesOverview(
            agentDir = "/home/u/.pi/agent",
            piBin = "/home/u/.pi/agent/bin/pi",
            installedCount = 3,
            updatableCount = 1,
            packages = listOf(outdated, upToDate, gitPkg),
            localExtensions = listOf(PiLocalExtensionInfo("trim.ts", "/home/u/.pi/agent/extensions/trim.ts", 2048L)),
            mcpServers = listOf(PiMcpServerSummary("deepadb", "uvx")),
            skillsCount = 12,
        )
        assertEquals("3 个插件 · 1 个可更新 · 1 扩展 / 1 MCP / 12 技能", summarizePiPackagesHeader(overview))
        assertEquals("2.0 KB", formatBytesCompact(2048L))
    }
}
