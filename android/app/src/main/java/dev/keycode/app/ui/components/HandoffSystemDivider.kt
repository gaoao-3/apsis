package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

enum class HandoffNoticeKind {
    CONTEXT_HANDOFF,
    CHANNEL_SWITCH,
    MODEL_SWITCH,
}

@Immutable
data class HandoffNotice(
    val kind: HandoffNoticeKind,
    val title: String,
    val fromLabel: String,
    val toLabel: String,
    val detailTag: String? = null,
    val carriesSummary: Boolean = false,
)

private val HANDOFF_SUFFIX_REGEX = Regex("""[（(]([^）)]+)[）)]$""")

/**
 * 解析 Daemon 写入的「上下文交接 / 渠道切换 / 模型切换」系统提示，
 * 在聊天时间线渲染为 T3 Code 风格的低噪音灰字交接分隔行。
 */
fun parseHandoffSystemNotice(rawText: String?): HandoffNotice? {
    val text = rawText?.trim().orEmpty()
    if (text.isEmpty()) return null

    val (kind, title, rawBody) = when {
        text.startsWith("上下文交接：") -> Triple(HandoffNoticeKind.CONTEXT_HANDOFF, "上下文交接", text.removePrefix("上下文交接："))
        text.startsWith("上下文交接:") -> Triple(HandoffNoticeKind.CONTEXT_HANDOFF, "上下文交接", text.removePrefix("上下文交接:"))
        text.startsWith("已切换渠道：") -> Triple(HandoffNoticeKind.CHANNEL_SWITCH, "已切换渠道", text.removePrefix("已切换渠道："))
        text.startsWith("已切换渠道:") -> Triple(HandoffNoticeKind.CHANNEL_SWITCH, "已切换渠道", text.removePrefix("已切换渠道:"))
        text.startsWith("已切换模型：") -> Triple(HandoffNoticeKind.MODEL_SWITCH, "已切换模型", text.removePrefix("已切换模型："))
        text.startsWith("已切换模型:") -> Triple(HandoffNoticeKind.MODEL_SWITCH, "已切换模型", text.removePrefix("已切换模型:"))
        text.startsWith("Context handoff:", ignoreCase = true) -> Triple(
            HandoffNoticeKind.CONTEXT_HANDOFF,
            "上下文交接",
            text.substringAfter(":"),
        )
        else -> return null
    }

    var body = rawBody.trim()
    var detailTag: String? = null
    var carriesSummary = false
    val suffixMatch = HANDOFF_SUFFIX_REGEX.find(body)
    if (suffixMatch != null) {
        val tag = suffixMatch.groupValues[1].trim()
        if (tag.isNotEmpty()) {
            detailTag = tag
            carriesSummary = tag.contains("摘要") || tag.contains("历史")
        }
        body = body.substring(0, suffixMatch.range.first).trim()
    }

    val arrowIdx = body.indexOf('→')
    if (arrowIdx < 0) return null
    val fromLabel = body.substring(0, arrowIdx).trim()
    val toLabel = body.substring(arrowIdx + 1).trim()
    if (fromLabel.isEmpty() || toLabel.isEmpty()) return null

    return HandoffNotice(
        kind = kind,
        title = title,
        fromLabel = fromLabel,
        toLabel = toLabel,
        detailTag = detailTag,
        carriesSummary = carriesSummary,
    )
}

/** 从交接终点文案推导对应品牌标（优先识别具体模型家族，再回退渠道/引擎品牌）。 */
fun inferHandoffBrand(label: String): ModelProviderBrand {
    val clean = label.trim()
    val lower = clean.lowercase()
    val engineHint = when {
        lower.contains("claude") -> "claude"
        lower.contains("codex") || lower.contains("openai") -> "codex"
        lower.contains("antigravity") || lower.contains("agy") -> "agy"
        else -> null
    }
    return resolveModelProviderBrand(
        provider = clean,
        modelId = clean,
        engine = engineHint,
    )
}

/**
 * 参考 T3 Code HandoffRow + TimelineSystemDivider 的灰字交接分隔行：
 * - 上行：左右细灰分割线 + ⇄ 图标 + 轻量灰字状态标题（末条且待携带摘要时显示「上下文待交接」）
 * - 下行：居中灰字「[旧标] 旧渠道/模型 → [新标] 新渠道/模型」，窄屏自动柔顺换行不裁爆。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HandoffSystemDivider(
    notice: HandoffNotice,
    isPending: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    val lineColor = palette.separator.copy(alpha = if (isDark) 0.46f else 0.62f)
    val headerTextColor = palette.mutedText
    val endpointTextColor = palette.secondaryText.copy(alpha = if (isDark) 0.82f else 0.86f)

    val displayTitle = when {
        isPending && notice.kind == HandoffNoticeKind.CONTEXT_HANDOFF && notice.carriesSummary -> "上下文待交接"
        else -> notice.title
    }
    val displayTag = when {
        isPending && notice.kind == HandoffNoticeKind.CONTEXT_HANDOFF && notice.carriesSummary -> "下轮携带摘要"
        else -> notice.detailTag
    }
    val fromBrand = remember(notice.fromLabel) { inferHandoffBrand(notice.fromLabel) }
    val toBrand = remember(notice.toLabel) { inferHandoffBrand(notice.toLabel) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(0.6.dp)
                    .background(lineColor),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    tint = headerTextColor.copy(alpha = 0.82f),
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = headerTextColor,
                    maxLines = 1,
                )
                if (!displayTag.isNullOrBlank()) {
                    Text(
                        text = "· $displayTag",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = headerTextColor.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(0.6.dp)
                    .background(lineColor),
            )
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            HandoffEndpointChip(
                brand = fromBrand,
                label = notice.fromLabel,
                textColor = headerTextColor.copy(alpha = 0.90f),
                iconAlpha = 0.68f,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "切换至",
                tint = headerTextColor.copy(alpha = 0.65f),
                modifier = Modifier
                    .size(11.dp)
                    .align(Alignment.CenterVertically),
            )
            HandoffEndpointChip(
                brand = toBrand,
                label = notice.toLabel,
                textColor = endpointTextColor,
                iconAlpha = 0.88f,
            )
        }
    }
}

@Composable
private fun HandoffEndpointChip(
    brand: ModelProviderBrand,
    label: String,
    textColor: androidx.compose.ui.graphics.Color,
    iconAlpha: Float,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(13.dp)
                .graphicsLayer { alpha = iconAlpha },
            contentAlignment = Alignment.Center,
        ) {
            ProviderBrandIcon(
                brand = brand,
                size = 12.dp,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
