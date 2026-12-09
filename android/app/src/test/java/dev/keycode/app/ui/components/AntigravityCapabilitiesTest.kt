package dev.keycode.app.ui.components

import dev.keycode.app.data.AgyCapabilitiesOverview
import dev.keycode.app.data.AgyCustomizationContentResponse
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
        assertEquals("项目", customizationScopeLabel("workspace"))
        assertEquals("插件", customizationScopeLabel("plugin"))
        assertEquals("内置", customizationScopeLabel("builtin"))

        val items = listOf(
            AgyCustomizationItem(kind = "rule", name = "GEMINI.md", description = "Project rules", scope = "workspace", path = "/repo/GEMINI.md", editable = true),
            AgyCustomizationItem(kind = "skill", name = "deploy", description = "Ship builds", scope = "global", path = "/home/.gemini/skills/deploy/SKILL.md", editable = true),
            AgyCustomizationItem(kind = "hook", name = "pre-commit", description = "Lint check", scope = "plugin", path = "/home/.gemini/plugins/p/hooks.json", editable = false),
        )
        assertEquals(3, filterAgyCustomizations(items, null).size)
        assertEquals(1, filterAgyCustomizations(items, "skill").size)
        assertEquals("deploy", filterAgyCustomizations(items, "skill").first().name)
        assertEquals(1, filterAgyCustomizations(items, null, query = "lint").size)
        assertEquals(1, filterAgyCustomizations(items, null, query = "GEMINI.md").size)
        assertEquals(3, filterAgyCustomizations(items, null, query = "gemini").size)
    }

    @Test
    fun trimChangelogAtLineBoundaryRespectsNewlines() {
        val shortText = "v1.5.23\n- Fix A\n- Fix B"
        assertEquals(shortText, trimChangelogAtLineBoundary(shortText, maxChars = 100))

        val longText = "line1\nline2\nline3\nline4\nline5"
        val trimmed = trimChangelogAtLineBoundary(longText, maxChars = 16)
        assertTrue(trimmed.startsWith("line1\nline2\n"))
        assertTrue(trimmed.contains("已截断"))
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

        val contentJson = """
            {"path":"/repo/GEMINI.md","name":"GEMINI.md","kind":"rule","scope":"workspace","editable":true,"content":"# Rules","sizeBytes":7,"truncated":false}
        """.trimIndent()
        val content = KeyCodeJson.instance.decodeFromString(AgyCustomizationContentResponse.serializer(), contentJson)
        assertTrue(content.editable)
        assertEquals("# Rules", content.content)
    }
}
