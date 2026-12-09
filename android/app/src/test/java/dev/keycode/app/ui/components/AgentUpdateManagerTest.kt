package dev.keycode.app.ui.components

import dev.keycode.app.data.AgentUpdateInfo
import dev.keycode.app.data.AgentUpdatesOverview
import dev.keycode.app.data.KeyCodeJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUpdateManagerTest {
    @Test
    fun formatsInstallSourcesAndVersionSummaries() {
        assertEquals("原生 CLI", formatAgentInstallSourceLabel("native"))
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
}
