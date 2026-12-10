package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.components.EditorialSegmentedControl
import dev.keycode.app.ui.theme.LocalKeyCodePalette

@Composable
internal fun editorialListItemColors(): ListItemColors {
    val palette = LocalKeyCodePalette.current
    return ListItemDefaults.colors(
        containerColor = Color.Transparent,
        headlineColor = palette.foreground,
        supportingColor = palette.mutedText,
        leadingIconColor = palette.secondaryText,
        trailingIconColor = palette.mutedText,
        overlineColor = palette.mutedText,
    )
}

@Composable
internal fun SectionCard(
    title: String,
    trailingLabel: String? = null,
    content: @Composable () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (title.isNotBlank() || !trailingLabel.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!trailingLabel.isNullOrBlank()) {
                    Text(
                        text = trailingLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.accent,
                        maxLines = 1,
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.card)
                .border(0.6.dp, palette.border.copy(alpha = 0.55f), shape),
        ) {
            content()
        }
    }
}

@Composable
internal fun SettingsSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    EditorialSegmentedControl(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun HostSpecRow(label: String, value: String) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
    }
}
