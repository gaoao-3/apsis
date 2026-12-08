package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyCapabilitiesOverview
import dev.keycode.app.data.AgyCustomizationItem
import dev.keycode.app.data.KeyCodeJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityCapabilitiesTest {
    @Test
    fun formatBytesCompactHandlesAllUnits() {
        assertEquals("0 B", formatBytesCompact(-5L))
        assertEquals("512 B", formatBytesCompact(512L))
        assertEquals("1.5 KB", formatBytesCompact(1536L))
        assertEquals("2.0 MB", formatBytesCompact(2L * 1024L * 1024L))
        assertEquals("1.50 GB", formatBytesCompact((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun customizationKindLabelAndFilteringWork() {
        assertEquals("规则", customizationKindLabel("rule"))
        assertEquals("技能", customizationKindLabel("skill"))
        assertEquals("Hook", customizationKindLabel("hook"))
        assertEquals("代理", customizationKindLabel("agent"))
        assertEquals("命令", customizationKindLabel("command"))

        val items = listOf(
            AgyCustomizationItem(kind = "rule", name = "GEMINI.md", scope = "workspace"),
            AgyCustomizationItem(kind = "skill", name = "deploy", scope = "global"),
            AgyCustomizationItem(kind = "hook", name = "pre-commit", scope = "workspace"),
        )
        assertEquals(3, filterAgyCustomizations(items, null).size)
        assertEquals(1, filterAgyCustomizations(items, "skill").size)
        assertEquals("deploy", filterAgyCustomizations(items, "skill").first().name)
    }

    @Test
    fun parseArgsAndEnvLinesHandleWhitespaceAndComments() {
        assertEquals(listOf("-y", "@upstash/context7-mcp"), parseArgsLine("  -y   @upstash/context7-mcp "))
        assertTrue(parseArgsLine("   ").isEmpty())

        val env = parseEnvLines(
            """
            # comment line
            API_KEY = secret=123
            DEBUG=true
            invalid_line
            """.trimIndent(),
        )
        assertEquals(mapOf("API_KEY" to "secret=123", "DEBUG" to "true"), env)
    }

    @Test
    fun capabilitiesOverviewDeserializesDaemonPayload() {
        val json = """
            {
              "cliVersion": "1.5.23",
              "homePath": "/home/hina",
              "workspacePath": "/home/hina/project",
              "mcpServers": [
                {
                  "name": "context7",
                  "transport": "stdio",
                  "commandOrUrl": "npx",
                  "args": ["-y", "@upstash/context7-mcp"],
                  "enabled": true,
                  "envKeys": ["UPSTASH_KEY"],
                  "source": "global",
                  "readOnly": false
                }
              ],
              "plugins": [
                {
                  "name": "magic-context",
                  "enabled": true,
                  "version": "0.1.0",
                  "source": "local",
                  "path": "/home/hina/.gemini/config/plugins/magic-context",
                  "skills": ["magic-context"],
                  "rules": ["magic-context.md"],
                  "mcpServers": ["magic-context"],
                  "hooks": []
                }
              ],
              "customizations": [
                {
                  "kind": "rule",
                  "name": "GEMINI.md",
                  "description": "Project rules",
                  "scope": "workspace",
                  "path": "/home/hina/project/GEMINI.md",
                  "sizeBytes": 2048
                }
              ],
              "storage": {
                "totalBytes": 10485760,
                "conversationCount": 12,
                "subagentCount": 4,
                "topConversations": [
                  {
                    "id": "11111111-1111-1111-1111-111111111111",
                    "title": "Deep audit",
                    "sizeBytes": 5242880,
                    "updatedAt": "2026-12-08T10:00:00Z",
                    "isSubagent": false
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = KeyCodeJson.instance.decodeFromString(AgyCapabilitiesOverview.serializer(), json)
        assertEquals("1.5.23", parsed.cliVersion)
        assertEquals(1, parsed.mcpServers.size)
        assertEquals(listOf("UPSTASH_KEY"), parsed.mcpServers.first().envKeys)
        assertFalse(parsed.mcpServers.first().readOnly)
        assertEquals(1, parsed.plugins.size)
        assertEquals("magic-context", parsed.plugins.first().name)
        assertEquals(12, parsed.storage.conversationCount)
        assertEquals(4, parsed.storage.subagentCount)
    }
}
