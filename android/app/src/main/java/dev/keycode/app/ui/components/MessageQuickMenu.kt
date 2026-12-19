package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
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

/**
 * 消息长按悬浮菜单（微信样式）。
 *
 * 和底部动作面板的区别：贴着手指出现，一屏内点完，不遮住整段对话。
 * 第一行放高频项（复制 / 转发 / 部分选中 / 引用 / 翻译），右侧箭头展开第二行
 * 放低频项（复制纯文本 / 复制代码块 / 从此分叉）；没有低频项就不显示箭头。
 *
 * [anchor] 是触发点相对消息左上角的像素坐标（长按手势给的 offset），菜单会
 * 自动翻转/夹紧到可视区域内，避免贴边被裁掉。
 */
@Composable
fun MessageQuickMenu(
    anchor: Offset,
    actions: List<QuickAction>,
    modifier: Modifier = Modifier,
    moreActions: List<QuickAction> = emptyList(),
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)

    val cells = actions.size + if (moreActions.isNotEmpty()) 1 else 0
    val menuWidthPx = with(density) { (CELL_WIDTH * cells + MENU_H_PADDING * 2).roundToPx() }
    val menuHeightPx = with(density) { (if (expanded) 168.dp else 84.dp).toPx() }
    val gapPx = with(density) { 8.dp.toPx() }
    val maxX = (screenWidthPx - menuWidthPx - gapPx).coerceAtLeast(gapPx)
    // 水平以手指为中心并同时夹紧左右边界；垂直压在手指上方。
    val offset =
        IntOffset(
            x = (anchor.x - menuWidthPx / 2f).coerceIn(gapPx, maxX).roundToInt(),
            y = (anchor.y - menuHeightPx - gapPx).coerceAtLeast(gapPx).roundToInt(),
        )

    Popup(
        alignment = Alignment.TopStart,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box {
            Column(
                modifier =
                    modifier
                        .clip(shape)
                        .background(palette.groupedCard.copy(alpha = 0.97f))
                        .padding(horizontal = MENU_H_PADDING, vertical = MENU_V_PADDING),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                    Column {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            color = palette.mutedText.copy(alpha = 0.18f),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            moreActions.forEach { action ->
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
