package dev.keycode.app.ui.screens

import dev.keycode.app.data.ModelDescriptor
import org.junit.Assert.assertEquals
import org.junit.Test

class HubBattleArenaHelperTest {

    @Test
    fun pickDefaultBattleModels_prefersDistinctFamilies() {
        val models = listOf(
            ModelDescriptor("agy", "gemini-4-neon-high", "Gemini Neon (High)"),
            ModelDescriptor("agy", "gemini-4-neon-low", "Gemini Neon (Low)"),
            ModelDescriptor("agy", "claude-opus-5-5-high", "Claude Opus 5.5 (High)"),
        )
        assertEquals(
            listOf("gemini-4-neon-high", "claude-opus-5-5-high"),
            pickDefaultBattleModels(models),
        )
    }

    @Test
    fun shortBattleModelName_stripsParentheticalEffort() {
        assertEquals("Gemini Neon", shortBattleModelName("Gemini Neon (High)"))
        assertEquals("Claude Opus 5.5", shortBattleModelName("Claude Opus 5.5 (Medium)"))
        assertEquals("gemini-4-neon", shortBattleModelName("gemini-4-neon"))
    }

    @Test
    fun battleStatusLabel_mapsKnownStatesToChinese() {
        assertEquals("运行中", battleStatusLabel("running"))
        assertEquals("已完成", battleStatusLabel("completed"))
        assertEquals("已淘汰", battleStatusLabel("eliminated"))
        assertEquals("出错", battleStatusLabel("error"))
        assertEquals("等待中", battleStatusLabel("idle"))
    }

    @Test
    fun formatBattleDuration_formatsSecondsAndMinutes() {
        assertEquals("0s", formatBattleDuration(0L))
        assertEquals("14s", formatBattleDuration(14_200L))
        assertEquals("2m 5s", formatBattleDuration(125_000L))
    }
}
