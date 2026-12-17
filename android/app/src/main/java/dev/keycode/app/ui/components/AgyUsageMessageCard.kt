package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

internal data class AgyUsageSessionStats(
    val contextUsedTokens: Long = 0L,
    val contextWindowTokens: Long = 0L,
    val contextPercent: Int = 0,
    val totalTokens: Long? = null,
    val nominalWindowTokens: Long? = null,
)

internal data class AgyUsageQuotaItem(
    val label: String,
    val remainingPercent: Int,
    val resetsAt: String? = null,
    val isFiveHour: Boolean = false,
    val isWeekly: Boolean = false,
)

internal data class AgyUsageQuotaGroup(
    val name: String,
    val items: List<AgyUsageQuotaItem>,
)

internal data class AgyUsageReport(
    val session: AgyUsageSessionStats?,
    val quotaGroups: List<AgyUsageQuotaGroup>,
)

private val CONTEXT_LINE_RE =
    Regex("""^[-*]\s*Context:\s*([0-9,]+)\s*/\s*([0-9,]+)\s+tokens\s*(?:\((\d+(?:\.\d+)?)\s*%\))?""", RegexOption.IGNORE_CASE)
private val MODEL_WINDOW_RE =
    Regex("""^[-*]\s*Model\s+window:\s*([0-9,]+)\s+tokens""", RegexOption.IGNORE_CASE)
private val TOTAL_TOKENS_RE =
    Regex("""^[-*]\s*Total\s+tokens:\s*([0-9,]+)""", RegexOption.IGNORE_CASE)
private val GROUP_LINE_RE =
    Regex("""^[-*]\s*\*\*(.+?)\*\*\s*$""")
private val BUCKET_LINE_RE =
    Regex("""^[-*]\s*([^:]+):\s*(\d+(?:\.\d+)?)\s*%(?:\s*\(\s*resets\s+([^)]+)\))?""", RegexOption.IGNORE_CASE)

internal fun parseAgyUsageReport(markdown: String): AgyUsageReport? {
    val trimmed = markdown.trim()
    if (!trimmed.contains("### Quota", ignoreCase = true) && !trimmed.contains("### Session", ignoreCase = true)) {
        return null
    }
    if (!trimmed.contains("Remaining:", ignoreCase = true) && !trimmed.contains("Context:", ignoreCase = true)) {
        return null
    }

    var section = ""
    var sessionStats: AgyUsageSessionStats? = null
    var contextUsed = 0L
    var contextWindow = 0L
    var contextPercent = 0
    var totalTokens: Long? = null
    var nominalWindowTokens: Long? = null
    var sawSessionDetail = false

    val groups = mutableListOf<AgyUsageQuotaGroup>()
    var currentGroupName: String? = null
    var currentItems = mutableListOf<AgyUsageQuotaItem>()

    fun flushGroup() {
        val gName = currentGroupName
        if (!gName.isNullOrBlank() && currentItems.isNotEmpty()) {
            groups += AgyUsageQuotaGroup(
                name = gName,
                items = currentItems.sortedWith(compareBy<AgyUsageQuotaItem> { !it.isFiveHour }.thenBy { !it.isWeekly }),
            )
        }
        currentGroupName = null
        currentItems = mutableListOf()
    }

    for (rawLine in trimmed.lines()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        when {
            line.matches(Regex("""^#{2,3}\s+Session\b.*""", RegexOption.IGNORE_CASE)) -> {
                flushGroup()
                section = "session"
                continue
            }
            line.matches(Regex("""^#{2,3}\s+Quota\b.*""", RegexOption.IGNORE_CASE)) -> {
                section = "quota"
                continue
            }
            line.startsWith("##") -> {
                flushGroup()
                section = ""
                continue
            }
        }

        if (section == "session") {
            CONTEXT_LINE_RE.find(line)?.let { m ->
                contextUsed = m.groupValues[1].replace(",", "").toLongOrNull() ?: 0L
                contextWindow = m.groupValues[2].replace(",", "").toLongOrNull() ?: 0L
                val parsedPct = m.groupValues[3].toDoubleOrNull()
                contextPercent = when {
                    parsedPct != null -> parsedPct.toInt().coerceIn(0, 100)
                    contextWindow > 0L -> ((contextUsed.toDouble() / contextWindow) * 100.0).toInt().coerceIn(0, 100)
                    else -> 0
                }
                sawSessionDetail = true
            }
            MODEL_WINDOW_RE.find(line)?.let { m ->
                nominalWindowTokens = m.groupValues[1].replace(",", "").toLongOrNull()
                sawSessionDetail = true
            }
            TOTAL_TOKENS_RE.find(line)?.let { m ->
                totalTokens = m.groupValues[1].replace(",", "").toLongOrNull()
                sawSessionDetail = true
            }
        } else if (section == "quota") {
            GROUP_LINE_RE.find(line)?.let { m ->
                flushGroup()
                currentGroupName = m.groupValues[1].trim()
                continue
            }
            if (currentGroupName != null) {
                BUCKET_LINE_RE.find(line)?.let { m ->
                    val rawLabel = m.groupValues[1].trim()
                    val pct = (m.groupValues[2].toDoubleOrNull() ?: 0.0).toInt().coerceIn(0, 100)
                    val resets = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
                    val lower = rawLabel.lowercase(Locale.US)
                    currentItems += AgyUsageQuotaItem(
                        label = rawLabel,
                        remainingPercent = pct,
                        resetsAt = resets,
                        isFiveHour = "five hour" in lower || "5 hour" in lower || "5h" in lower,
                        isWeekly = "weekly" in lower || "week" in lower,
                    )
                }
            }
        }
    }
    flushGroup()

    if (sawSessionDetail) {
        sessionStats = AgyUsageSessionStats(
            contextUsedTokens = contextUsed,
            contextWindowTokens = contextWindow,
            contextPercent = contextPercent,
            totalTokens = totalTokens,
            nominalWindowTokens = nominalWindowTokens?.takeIf { it > contextWindow && contextWindow > 0L },
        )
    }

    if (sessionStats == null && groups.isEmpty()) return null
    if (groups.isEmpty()) return null
    return AgyUsageReport(session = sessionStats, quotaGroups = groups)
}

internal fun formatCompactTokens(tokens: Long): String =
    when {
        tokens < 1_000L -> tokens.toString()
        tokens < 1_000_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0).removeSuffix(".0K").let {
            if (it.endsWith("K")) it else "${it}K"
        }
        else -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
    }

internal fun formatQuotaBucketDisplayLabel(item: AgyUsageQuotaItem): String =
    when {
        item.isFiveHour -> "5 小时限额"
        item.isWeekly -> "每周限额"
        else -> item.label
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgyUsageMessageCard(
    report: AgyUsageReport,
    rawMarkdown: String,
    wrapCode: Boolean,
    fontSize: TextUnit,
    onRunCode: ((String, String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val codeFont = LocalCodeFontFamily.current
    var showRaw by remember(rawMarkdown) { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部标题条
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Antigravity 用量与实时额度",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Text(
                    text = "原生 ACP /usage · 零模型消耗",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        }

        // 会话上下文卡片
        report.session?.let { session ->
            val ratio = if (session.contextWindowTokens > 0L) {
                (session.contextUsedTokens.toFloat() / session.contextWindowTokens.toFloat()).coerceIn(0f, 1f)
            } else {
                (session.contextPercent / 100f).coerceIn(0f, 1f)
            }
            val barColor = when {
                session.contextPercent >= 85 -> palette.danger
                session.contextPercent >= 65 -> palette.warning
                else -> palette.accent
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f))
                    .border(0.75.dp, palette.separator, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "会话上下文",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${formatCompactTokens(session.contextUsedTokens)} / ${formatCompactTokens(session.contextWindowTokens)} (${session.contextPercent}%)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontWeight = FontWeight.SemiBold),
                            color = barColor,
                        )
                        session.totalTokens?.let { total ->
                            Text(
                                text = "累计 ${formatCompactTokens(total)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                color = palette.mutedText,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(palette.separator.copy(alpha = 0.45f)),
                ) {
                    if (ratio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(barColor),
                        )
                    }
                }
                session.nominalWindowTokens?.let { nominal ->
                    Text(
                        text = "有效压缩上限 ${formatCompactTokens(session.contextWindowTokens)} · 模型理论 ${formatCompactTokens(nominal)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.mutedText,
                    )
                }
            }
        }

        // 模型家族配额卡片
        report.quotaGroups.forEach { group ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f))
                    .border(0.75.dp, palette.separator, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                group.items.forEach { item ->
                    val barColor = when {
                        item.remainingPercent <= 20 -> palette.danger
                        item.remainingPercent <= 50 -> palette.warning
                        else -> palette.success
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = formatQuotaBucketDisplayLabel(item),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = palette.secondaryText,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.resetsAt?.let { resets ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(palette.card)
                                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = palette.mutedText,
                                        modifier = Modifier.size(10.dp),
                                    )
                                    Text(
                                        text = resets,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                        color = palette.mutedText,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Text(
                                text = "${item.remainingPercent}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = codeFont,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = barColor,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(palette.separator.copy(alpha = 0.45f)),
                        ) {
                            if (item.remainingPercent > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((item.remainingPercent / 100f).coerceIn(0.02f, 1f))
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(barColor),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 原始文本折叠查看
        HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showRaw = !showRaw }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (showRaw) "收起原文输出" else "查看原文输出",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
            Icon(
                imageVector = if (showRaw) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = palette.mutedText,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = showRaw) {
            MarkdownView(
                text = rawMarkdown,
                wrapCode = wrapCode,
                fontSize = fontSize,
                onRunCode = onRunCode,
            )
        }
    }
}
