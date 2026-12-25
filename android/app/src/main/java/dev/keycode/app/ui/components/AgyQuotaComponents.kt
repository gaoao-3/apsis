package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.AgyAccountQuota
import dev.keycode.app.data.AgyQuotaBucket
import dev.keycode.app.data.AgyQuotaCredit
import dev.keycode.app.data.AgyQuotaGroup
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.time.Instant
import kotlin.math.roundToInt

fun formatQuotaPercent(fraction: Double): String {
    val pct = (fraction.coerceIn(0.0, 1.0) * 100.0).roundToInt()
    return "$pct%"
}

fun formatQuotaWindowLabel(window: String): String =
    when (window.lowercase()) {
        "5h" -> "5小时"
        "weekly" -> "周额度"
        else -> "配额"
    }

fun formatQuotaResetCountdown(
    resetTime: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    if (resetTime.isNullOrBlank()) return null
    val targetMs = runCatching { Instant.parse(resetTime).toEpochMilli() }.getOrNull() ?: return null
    val diffMs = targetMs - nowMs
    if (diffMs <= 60_000L) return "即将重置"
    val totalMinutes = diffMs / 60_000L
    if (totalMinutes < 60L) return "${totalMinutes}分后重置"
    val totalHours = totalMinutes / 60L
    val remMinutes = totalMinutes % 60L
    if (totalHours < 24L) {
        return if (remMinutes > 0L) "${totalHours}小时${remMinutes}分后重置" else "${totalHours}小时后重置"
    }
    val days = totalHours / 24L
    val remHours = totalHours % 24L
    return if (remHours > 0L) "${days}天${remHours}小时后重置" else "${days}天后重置"
}

fun formatQuotaCheckedAgo(
    checkedAt: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    if (checkedAt.isNullOrBlank()) return null
    val ts = runCatching { Instant.parse(checkedAt).toEpochMilli() }.getOrNull() ?: return null
    val diffMs = (nowMs - ts).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    return when {
        diffMs < 45_000L -> "刚刚更新"
        mins < 60L -> "${mins}分钟前更新"
        mins < 24L * 60L -> "${mins / 60L}小时前更新"
        else -> "${mins / (24L * 60L)}天前更新"
    }
}

fun quotaLevelColor(
    fraction: Double,
    palette: KeyCodePalette,
): Color =
    when {
        fraction >= 0.50 -> palette.success
        fraction >= 0.20 -> palette.warning
        else -> palette.danger
    }

private fun compactTierLabel(planTier: String?): String? {
    val raw = planTier?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        raw.contains("Ultra", ignoreCase = true) -> "Ultra"
        raw.contains("Pro", ignoreCase = true) -> "Pro"
        raw.contains("Standard", ignoreCase = true) -> "Standard"
        raw.contains("Starter", ignoreCase = true) -> "Starter"
        raw.contains("Free", ignoreCase = true) -> "Free"
        raw.length <= 16 -> raw
        else -> raw.take(15) + "…"
    }
}

private fun compactGroupName(displayName: String): String {
    val raw = displayName.trim()
    return when {
        raw.equals("Gemini Models", ignoreCase = true) -> "Gemini"
        raw.contains("Claude", ignoreCase = true) && raw.contains("GPT", ignoreCase = true) -> "Claude/GPT"
        raw.contains("Claude", ignoreCase = true) -> "Claude"
        raw.contains("Flash", ignoreCase = true) -> "Gemini Flash"
        raw.contains("Pro", ignoreCase = true) && raw.contains("Gemini", ignoreCase = true) -> "Gemini Pro"
        raw.length <= 14 -> raw
        raw.contains("Gemini", ignoreCase = true) -> "Gemini"
        raw.contains("GPT", ignoreCase = true) -> "GPT"
        else -> raw.take(13) + "…"
    }
}

private fun formatCreditLabel(credit: AgyQuotaCredit): String {
    val label =
        when (credit.creditType.uppercase()) {
            "GOOGLE_ONE_AI" -> "AI 积分"
            else -> credit.creditType
        }
    val amount = credit.creditAmount?.trim().takeUnless { it.isNullOrEmpty() } ?: "0"
    return "$label: $amount"
}

/**
 * 供账号选择器使用的紧凑单行摘要，例如：`Ultra · Gemini 66%(周) · Claude/GPT 87%(周)`。
 * 每个模型组展示剩余最低的瓶颈窗口，避免 5h 满额掩盖周额度见底。
 */
fun summarizeAgyAccountQuota(quota: AgyAccountQuota?): String? {
    if (quota == null) return null
    if (quota.groups.isEmpty()) {
        val err = quota.error?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return "额度异常：${err.take(36)}"
    }
    val parts =
        buildList {
            compactTierLabel(quota.planTier)?.let { add(it) }
            quota.groups.take(3).forEach { group ->
                val bottleneck =
                    group.buckets.minByOrNull { it.remainingFraction }
                        ?: return@forEach
                val fiveHour = group.buckets.firstOrNull { it.window == "5h" }
                val windowSuffix =
                    if (bottleneck.window == "weekly" && fiveHour != null && fiveHour.remainingFraction > bottleneck.remainingFraction + 0.01) {
                        "(周)"
                    } else {
                        ""
                    }
                add("${compactGroupName(group.displayName)} ${formatQuotaPercent(bottleneck.remainingFraction)}$windowSuffix")
            }
        }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

fun minAgyQuotaFraction(quota: AgyAccountQuota?): Double? {
    if (quota == null || quota.groups.isEmpty()) return null
    return quota.groups
        .flatMap { it.buckets }
        .minOfOrNull { it.remainingFraction }
}

/** 根据当前会话模型智能匹配其归属的 Antigravity 配额组（如 Gemini 组或 Claude/GPT 组）。 */
fun resolveActiveAgyQuotaGroup(
    quota: AgyAccountQuota?,
    modelId: String?,
): AgyQuotaGroup? {
    val groups = quota?.groups.orEmpty()
    if (groups.isEmpty()) return null
    val key = modelId?.trim()?.lowercase().orEmpty()
    if (key.isNotEmpty()) {
        val wantGemini = key.contains("gemini")
        val wantClaudeOrGpt = key.contains("claude") || key.contains("gpt") || key.contains("o3") || key.contains("o4") || key.contains("oss")
        if (wantGemini) {
            groups.firstOrNull { it.displayName.lowercase().contains("gemini") }?.let { return it }
        }
        if (wantClaudeOrGpt) {
            groups.firstOrNull {
                val n = it.displayName.lowercase()
                n.contains("claude") || n.contains("gpt")
            }?.let { return it }
        }
    }
    return groups.minByOrNull { g -> g.buckets.minOfOrNull { it.remainingFraction } ?: 1.0 } ?: groups.first()
}

fun formatShortQuotaGroupName(displayName: String): String {
    val lower = displayName.lowercase()
    return when {
        lower.contains("gemini") -> "Gemini"
        lower.contains("claude") && lower.contains("gpt") -> "Claude/GPT"
        lower.contains("claude") -> "Claude"
        lower.contains("gpt") -> "GPT"
        else -> displayName.replace(" Models", "", ignoreCase = true).trim().take(12).ifBlank { "额度" }
    }
}

/** 极简倒计时（用于输入框顶沿遥测眉栏）：如 `2天14h` / `4h20m` / `即将重置`。 */
fun formatCompactResetCountdown(
    resetTime: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    if (resetTime.isNullOrBlank()) return null
    val targetMs = runCatching { Instant.parse(resetTime).toEpochMilli() }.getOrNull() ?: return null
    val diffMs = targetMs - nowMs
    if (diffMs <= 60_000L) return "即将重置"
    val totalMinutes = diffMs / 60_000L
    if (totalMinutes < 60L) return "${totalMinutes}m"
    val totalHours = totalMinutes / 60L
    val remMinutes = totalMinutes % 60L
    if (totalHours < 24L) {
        return if (remMinutes > 0L) "${totalHours}h${remMinutes}m" else "${totalHours}h"
    }
    val days = totalHours / 24L
    val remHours = totalHours % 24L
    return if (remHours > 0L) "${days}天${remHours}h" else "${days}天"
}

private fun formatDisabledAgo(
    disabledAt: String?,
    nowMs: Long = System.currentTimeMillis(),
): String? {
    if (disabledAt.isNullOrBlank()) return null
    val ts = runCatching { Instant.parse(disabledAt).toEpochMilli() }.getOrNull() ?: return null
    val diffMs = (nowMs - ts).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    return when {
        diffMs < 45_000L -> "刚刚停用"
        mins < 60L -> "${mins}分钟前停用"
        mins < 24L * 60L -> "${mins / 60L}小时前停用"
        else -> "${mins / (24L * 60L)}天前停用"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgyAccountQuotaCard(
    account: AgyAccountInfo,
    isRefreshing: Boolean,
    onRefresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    highlightCurrent: Boolean = false,
    isBusy: Boolean = false,
    onToggleEnabled: ((Boolean) -> Unit)? = null,
    onSetDefault: (() -> Unit)? = null,
    onEditLabel: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    /** 重新走一遍应用内登录（换号或凭据失效时用）。 */
    onRelogin: (() -> Unit)? = null,
    /** 登出：清除保存的凭据，账号目录保留。 */
    onLogout: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val quota = account.quota
    val isArchived = !account.enabled
    val isHealthDisabled = account.healthStatus == "disabled"
    val hasDistinctLabel =
        !account.label.isNullOrBlank() && account.label.trim() != account.email
    val hasActions =
        onSetDefault != null ||
            onEditLabel != null ||
            onDelete != null ||
            onRelogin != null ||
            onLogout != null
    val accentBorder =
        when {
            highlightCurrent -> palette.accent.copy(alpha = 0.85f)
            account.isDefault && !isArchived -> palette.accent.copy(alpha = 0.6f)
            isHealthDisabled && !isArchived -> palette.danger.copy(alpha = 0.55f)
            else -> null
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .apsisSheetCard(glassCornerRadius = 14.dp, accentBorder = accentBorder)
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header: displayName / email + badges + refresh / switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusDot(
                color =
                    when {
                        isArchived -> palette.mutedText
                        account.healthStatus == "ok" -> palette.success
                        isHealthDisabled -> palette.danger
                        else -> palette.mutedText
                    },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = account.displayName(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isArchived || isHealthDisabled) palette.mutedText else palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasDistinctLabel) {
                    Text(
                        text = account.email,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (highlightCurrent) {
                        QuotaPill("当前会话", palette.accentSoft, palette.accent)
                    }
                    if (account.isDefault && !isArchived) {
                        QuotaPill("默认", palette.accentSoft, palette.accent)
                    }
                    if (isArchived) {
                        QuotaPill("已停用", palette.chrome, palette.mutedText)
                    } else {
                        when (account.healthStatus) {
                            "ok" -> QuotaPill("正常", palette.success.copy(alpha = 0.14f), palette.success)
                            "disabled" -> QuotaPill("Google 停用", palette.dangerSoft, palette.danger)
                            else -> QuotaPill("未验证", palette.chrome, palette.secondaryText)
                        }
                        quota?.planTier?.takeIf { it.isNotBlank() }?.let { tier ->
                            QuotaPill(tier, palette.accentSoft, palette.accent)
                        }
                    }
                }
            }
            if (onRefresh != null && !isArchived) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing && !isBusy,
                    modifier = Modifier.size(34.dp),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新此账号额度",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (onToggleEnabled != null) {
                Switch(
                    checked = account.enabled,
                    enabled = !isBusy,
                    onCheckedChange = onToggleEnabled,
                )
            }
        }

        when {
            isArchived -> {
                val disabledLabel = formatDisabledAgo(account.disabledAt)
                Text(
                    text =
                        buildString {
                            append("已移入停用备份目录，新会话不会选用此账号；打开右上角开关可立即恢复。")
                            if (disabledLabel != null) append("（$disabledLabel）")
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            quota == null -> {
                Text(
                    text = "尚未查询额度，点击右上角刷新即可拉取当前配额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            quota.groups.isEmpty() && !quota.error.isNullOrBlank() -> {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.dangerSoft)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier.size(16.dp).padding(top = 1.dp),
                    )
                    Text(
                        text = quota.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onDangerSoft,
                    )
                }
            }

            quota.groups.isEmpty() -> {
                Text(
                    text = "服务端未返回配额分组信息。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    quota.groups.forEach { group ->
                        AgyQuotaGroupBlock(group = group)
                    }
                }
            }
        }

        val validCredits = quota?.credits.orEmpty().filter { !it.creditAmount.isNullOrBlank() }
        if (!isArchived && validCredits.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                validCredits.forEach { credit ->
                    QuotaPill(
                        text = formatCreditLabel(credit),
                        bg = palette.chrome,
                        fg = palette.secondaryText,
                    )
                }
            }
        }

        if (!isArchived && quota != null) {
            val checkedLabel = buildList {
                if (quota.source == "hub") {
                    val ms = quota.latencyMs?.takeIf { it > 0L }
                    add(if (ms != null) "Hub 实时 · ${ms}ms" else "Hub 实时")
                }
                formatQuotaCheckedAgo(quota.checkedAt)?.let { add(it) }
            }.joinToString(" · ").takeIf { it.isNotBlank() }
            val warningError = quota.error?.takeIf { it.isNotBlank() && quota.groups.isNotEmpty() }
            if (checkedLabel != null || warningError != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (checkedLabel != null) {
                        Text(
                            text = checkedLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    if (warningError != null) {
                        Text(
                            text = "上次刷新提示：$warningError",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.warning,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (hasActions) {
            HorizontalDivider(
                color = palette.separator.copy(alpha = 0.45f),
                thickness = 0.5.dp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "处理中…",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                } else if (!isArchived && !account.isDefault && !isHealthDisabled && onSetDefault != null) {
                    QuotaActionButton(
                        enabled = true,
                        onClick = onSetDefault,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "设为默认",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (onRelogin != null) {
                    IconButton(
                        onClick = onRelogin,
                        enabled = !isBusy,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重新登录",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onLogout != null && !isArchived) {
                    IconButton(
                        onClick = onLogout,
                        enabled = !isBusy,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Logout,
                            contentDescription = "登出账号",
                            tint = palette.danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onEditLabel != null) {
                    IconButton(
                        onClick = onEditLabel,
                        enabled = !isBusy,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "编辑备注",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        enabled = !isBusy,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除账号",
                            tint = palette.danger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgyQuotaGroupBlock(group: AgyQuotaGroup) {
    val palette = LocalKeyCodePalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = group.displayName,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = palette.foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        group.buckets.forEach { bucket ->
            AgyQuotaBucketRow(groupName = group.displayName, bucket = bucket)
        }
    }
}

@Composable
private fun AgyQuotaBucketRow(
    groupName: String,
    bucket: AgyQuotaBucket,
) {
    val palette = LocalKeyCodePalette.current
    val fraction = bucket.remainingFraction.coerceIn(0.0, 1.0)
    val barColor = quotaLevelColor(fraction, palette)
    val windowLabel = formatQuotaWindowLabel(bucket.window)
    val resetLabel =
        formatQuotaResetCountdown(bucket.resetTime)
            ?: if (fraction >= 0.995) "满额待用" else null
    val showBucketName =
        bucket.window == "other" &&
            bucket.displayName.isNotBlank() &&
            !bucket.displayName.equals(groupName, ignoreCase = true) &&
            !bucket.displayName.equals(windowLabel, ignoreCase = true)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuotaPill(
                text = windowLabel,
                bg = palette.chrome,
                fg = palette.secondaryText,
            )
            if (showBucketName) {
                Text(
                    text = bucket.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Spacer(Modifier.weight(1f))
            if (resetLabel != null) {
                Text(
                    text = resetLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    maxLines = 1,
                )
            }
            Text(
                text = formatQuotaPercent(fraction),
                style =
                    MaterialTheme.typography.labelMedium.copy(
                        fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                        fontWeight = FontWeight.Bold,
                    ),
                color = barColor,
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(palette.separator.copy(alpha = 0.45f)),
        ) {
            if (fraction > 0.0) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction.toFloat().coerceIn(0.02f, 1f))
                            .clip(RoundedCornerShape(3.dp))
                            .background(barColor),
                )
            }
        }
    }
}

@Composable
internal fun QuotaPill(
    text: String,
    bg: Color,
    fg: Color,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(bg)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgyQuotaSheet(
    accounts: List<AgyAccountInfo>,
    focusedAccountId: String?,
    isRefreshingAll: Boolean,
    refreshingIds: Set<String>,
    onAutoLoad: () -> Unit,
    onRefreshAll: () -> Unit,
    onRefreshAccount: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetReveal = rememberSheetReveal(sheetState)

    val orderedAccounts =
        remember(accounts, focusedAccountId) {
            accounts.sortedWith(
                compareByDescending<AgyAccountInfo> { it.id == focusedAccountId }
                    .thenByDescending { it.isDefault }
                    .thenBy { it.healthStatus == "disabled" }
                    .thenBy { it.displayName().lowercase() },
            )
        }

    LaunchedEffect(accounts.size) {
        if (accounts.isNotEmpty() && accounts.all { it.quota == null } && !isRefreshingAll) {
            onAutoLoad()
        }
    }

    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = "Antigravity 额度",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "默认仅读本地缓存，点击刷新调用官方 agy /usage",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                QuotaActionButton(
                    enabled = !isRefreshingAll && accounts.isNotEmpty(),
                    onClick = onRefreshAll,
                ) {
                    if (isRefreshingAll) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = palette.foreground,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "刷新",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                        maxLines = 1,
                    )
                }
            }

            if (orderedAccounts.isEmpty()) {
                Text(
                    text = "宿主机暂未配置 Antigravity 账号。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedText,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    orderedAccounts.forEach { account ->
                        AgyAccountQuotaCard(
                            account = account,
                            isRefreshing = isRefreshingAll || account.id in refreshingIds,
                            onRefresh = { onRefreshAccount(account.id) },
                            highlightCurrent = account.id == focusedAccountId,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaActionButton(
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(10.dp)
    val surfaceMod =
        Modifier
            .clip(shape)
            .background(palette.card)
            .border(0.75.dp, palette.border, shape)
    Row(
        modifier =
            Modifier
                .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
                .then(surfaceMod)
                .springPress(targetScale = 0.94f)
                .clickable(enabled = enabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content,
    )
}
