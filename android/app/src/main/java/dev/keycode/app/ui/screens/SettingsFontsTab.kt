package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AppPreferences
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.FontCustomizationPanel
import dev.keycode.app.ui.theme.LocalFontWeightOffset
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.shiftFontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun FontsTab(
    prefs: AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val weightOffset = LocalFontWeightOffset.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("自定义字体与字重") {
            FontCustomizationPanel(
                prefs = prefs,
                scope = scope,
                store = store,
            )
        }

        SectionCard("文本排版") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .padding(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val (previewSize, previewLineHeight) = when (prefs.chatFontSize) {
                            "small" -> 13.5.sp to 20.sp
                            "large" -> 17.sp to 25.sp
                            else -> 15.sp to 22.sp
                        }
                        Text(
                            text = "快速的棕色狐狸跳过懒狗 · The quick brown fox jumps over the lazy dog.",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = previewSize,
                                lineHeight = previewLineHeight,
                                fontWeight = shiftFontWeight(FontWeight.Medium, weightOffset),
                            ),
                            color = palette.foreground,
                        )
                        Text(
                            text = "仅调节对话消息正文与行内代码字号（叠加在全局字体大小之上）。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("对话文本字号", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("small" to "小", "medium" to "标准", "large" to "大").forEach { (key, label) ->
                            FilterChip(
                                selected = prefs.chatFontSize == key,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setChatFontSize(key) }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
    }
}
