package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlin.math.roundToInt

/** 悬浮菜单里的一格：图标在上、文字在下，和微信长按气泡的图标网格同构。 */
data class QuickAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

/** 单格宽度（dp）：5 格刚好填满一块菜单。 */
private val CELL_WIDTH = 58.dp
private val MENU_H_PADDING = 6.dp
private val MENU_V_PADDING = 10.dp
private const val MAX_ACTIONS_PER_ROW = 5

/**
 * 计算悬浮菜单在屏幕窗口内的绝对位置：
 * - 以手指按压点为水平中心并严格夹紧左右边距；
 * - 优先弹在手指上方；上方会压住状态栏/顶栏时自动翻转到手指下方；
 * - 若翻转后贴底溢出，夹紧在 `[topSafePx, bottomLimitPx]` 安全区域内。
 */
internal fun computeQuickMenuPopupPosition(
    anchorBounds: IntRect,
    localAnchor: Offset,
    windowSize: IntSize,
    popupSize: IntSize,
    topSafePx: Int,
    bottomSafePx: Int,
    edgeGapPx: Int,
    verticalGapPx: Int,
    useWindowCoordinates: Boolean = false,
): IntOffset {
    val touchX = if (useWindowCoordinates) localAnchor.x else anchorBounds.left + localAnchor.x
    val touchY = if (useWindowCoordinates) localAnchor.y else anchorBounds.top + localAnchor.y
    val maxX = (windowSize.width - popupSize.width - edgeGapPx).coerceAtLeast(edgeGapPx)
    val x = (touchX - popupSize.width / 2f).roundToInt().coerceIn(edgeGapPx, maxX)

    val minY = topSafePx.coerceAtLeast(edgeGapPx)
    val maxY = (windowSize.height - bottomSafePx - popupSize.height).coerceAtLeast(minY)
    val aboveY = (touchY - popupSize.height - verticalGapPx).roundToInt()
    val belowY = (touchY + verticalGapPx).roundToInt()
    val y = when {
        aboveY >= minY -> aboveY.coerceAtMost(maxY)
        belowY <= maxY -> belowY.coerceAtLeast(minY)
        else -> aboveY.coerceIn(minY, maxY)
    }
    return IntOffset(x = x, y = y)
}

/**
 * 消息长按悬浮菜单。
 *
 * 使用 [PopupPositionProvider] 基于手指在窗口中的真实坐标自动翻转与夹紧，
 * 避免压住顶部标题栏或超出屏幕边界；展开「更多」时按每行最多 5 格自动换行。
 */
@Composable
fun MessageQuickMenu(
    anchor: Offset,
    actions: List<QuickAction>,
    modifier: Modifier = Modifier,
    moreActions: List<QuickAction> = emptyList(),
    useWindowCoordinates: Boolean = false,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    val statusTopPx = WindowInsets.statusBars.getTop(density)
    val topSafePx = statusTopPx + with(density) { 64.dp.roundToPx() }
    val bottomSafePx = with(density) { 96.dp.roundToPx() }
    val edgeGapPx = with(density) { 10.dp.roundToPx() }
    val verticalGapPx = with(density) { 14.dp.roundToPx() }

    val positionProvider = remember(anchor, topSafePx, bottomSafePx, edgeGapPx, verticalGapPx, useWindowCoordinates) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset =
                computeQuickMenuPopupPosition(
                    anchorBounds = anchorBounds,
                    localAnchor = anchor,
                    windowSize = windowSize,
                    popupSize = popupContentSize,
                    topSafePx = topSafePx,
                    bottomSafePx = bottomSafePx,
                    edgeGapPx = edgeGapPx,
                    verticalGapPx = verticalGapPx,
                    useWindowCoordinates = useWindowCoordinates,
                )
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box {
            Column(
                modifier =
                    modifier
                        .width(IntrinsicSize.Max)
                        .shadow(elevation = 14.dp, shape = shape, clip = false)
                        .clip(shape)
                        .background(palette.groupedCard.copy(alpha = 0.98f))
                        .border(0.75.dp, palette.border.copy(alpha = 0.65f), shape)
                        .padding(horizontal = MENU_H_PADDING, vertical = MENU_V_PADDING),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        QuickCell(action) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDismiss()
                            action.onClick()
                        }
                    }
                    if (moreActions.isNotEmpty()) {
                        QuickCell(
                            action = QuickAction(Icons.Rounded.ExpandMore, if (expanded) "收起" else "更多", {}),
                            rotate = expanded,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                expanded = !expanded
                            },
                        )
                    }
                }
                AnimatedVisibility(visible = expanded && moreActions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            color = palette.mutedText.copy(alpha = 0.18f),
                        )
                        val perRow = if (moreActions.size <= 5) moreActions.size else if (moreActions.size <= 6) 3 else 4
                        moreActions.chunked(perRow.coerceAtMost(MAX_ACTIONS_PER_ROW)).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                rowItems.forEach { action ->
                                    QuickCell(action) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onDismiss()
                                        action.onClick()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCell(
    action: QuickAction,
    rotate: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val handler = onClick ?: action.onClick
    Column(
        modifier =
            Modifier
                .width(CELL_WIDTH)
                .clip(RoundedCornerShape(10.dp))
                .clickable { handler() }
                .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = action.label,
            tint = palette.foreground,
            modifier =
                Modifier
                    .size(21.dp)
                    .then(if (rotate) Modifier.rotate(180f) else Modifier),
        )
        Text(
            text = action.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = palette.foreground,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 走系统分享面板把纯文本发出去（微信 / QQ / 邮件 / 备忘录…）。
 *
 * 与「复制」互补：复制是给本机粘贴用，分享是直接送到别的 App，省一次切来切去。
 */
fun sharePlainText(
    context: android.content.Context,
    subject: String,
    text: String,
) {
    val body = text.trim()
    if (body.isEmpty()) return
    val intent =
        android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
            putExtra(android.content.Intent.EXTRA_TEXT, body)
        }
    context.startActivity(android.content.Intent.createChooser(intent, "分享到"))
}

/**
 * 交给系统的「文字处理」应用（翻译 / 词典 / 改写…）。
 *
 * Android 的 ACTION_PROCESS_TEXT 会把文本投递给任何声明了该 intent 的 App，
 * 系统自带翻译、Google 翻译、各输入法插件都会出现在选择器里 —— 比自己接一家
 * 翻译服务更稳，也不用额外网络权限。
 */
fun processTextWithSystem(
    context: android.content.Context,
    text: String,
) {
    val body = text.trim()
    if (body.isEmpty()) return
    val intent =
        android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, body)
            putExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
    context.startActivity(android.content.Intent.createChooser(intent, "翻译 / 处理文字"))
}
