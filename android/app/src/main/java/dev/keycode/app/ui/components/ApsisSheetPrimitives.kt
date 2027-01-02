package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
        containerColor = glassContainerColor ?: palette.shell,
        contentColor = palette.foreground,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        // Material 3 会给非空 dragHandle 槽位套可聚焦语义与系统 Tooltip，抽屉首帧打开时易抢焦点自动弹出「拖动手柄」白框；
        // 改为在内容区顶部自绘纯视觉指示条，同时完整保留整页下拉关闭手势。
        dragHandle = null,
        content = {
            if (showDragHandle) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(palette.separator),
                    )
                }
            }
            content()
        },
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
