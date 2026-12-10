package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 统一的 Apsis 底部抽屉容器（圆角 24dp + 主题画布色 + 轻盈拖拽指示条）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApsisModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    modifier: Modifier = Modifier,
    showDragHandle: Boolean = true,
    glassContainerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = glassContainerColor ?: palette.canvas,
        contentColor = palette.foreground,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = if (showDragHandle) {
            {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 6.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.separator),
                )
            }
        } else {
            null
        },
        content = content,
    )
}

/**
 * 底部抽屉内部统一卡片容器。
 */
@Composable
fun Modifier.apsisSheetCard(
    glassCornerRadius: Dp = 16.dp,
    accentBorder: Color? = null,
): Modifier {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(glassCornerRadius)
    return this
        .clip(shape)
        .background(palette.card)
        .border(0.75.dp, accentBorder ?: palette.border, shape)
}
