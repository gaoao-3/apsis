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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgyStorageReclaimPolicy
import dev.keycode.app.data.AgyStorageReclaimRunResult
import dev.keycode.app.data.HubPermissionGrantsConfig
import dev.keycode.app.data.HubPermissionsState
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

@Composable
internal fun HubPermissionsSectionCard(
    permissions: HubPermissionsState?,
    loading: Boolean,
    updating: Boolean,
    onSelectPreset: (String) -> Unit,
    onSelectArtifactReviewMode: ((String) -> Unit)? = null,
    onUpdateGrants: ((HubPermissionGrantsConfig) -> Unit)? = null,
    onRevokeGrant: (grantId: String, pluginName: String) -> Unit,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Hub 全局权限策略",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val connected = permissions?.hubConnected == true
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (connected) palette.success else palette.mutedText),
                )
                Text(
                    text = if (connected) "Hub 直连" else "Hub 离线",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                if (loading || updating) {
                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新权限",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(onClick = onRefresh),
                    )
                }
            }
        }

        if (permissions == null || !permissions.hubConnected) {
            Text(
                text = "宿主机 agy --hub 未运行时无法读取或修改全局权限预设。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
            return
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            permissions.availablePresets.forEach { preset ->
                val selected = permissions.globalPreset == preset.id
                val rowShape = RoundedCornerShape(11.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (selected) palette.selected else palette.well)
                        .border(0.75.dp, if (selected) palette.border else palette.hairline, rowShape)
                        .clickable(enabled = !updating && !selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectPreset(preset.id)
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = palette.foreground,
                        )
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = palette.mutedText,
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "当前生效",
                            tint = palette.foreground,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (onSelectArtifactReviewMode != null && onUpdateGrants != null) {
            HubGranularPermissionsExtension(
                permissions = permissions,
                updating = updating,
                onSelectArtifactReviewMode = onSelectArtifactReviewMode,
                onUpdateGrants = onUpdateGrants,
            )
        }

        HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)

        Text(
            text = "插件权限授权审计（${permissions.pluginGrants.size}）",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = palette.mutedText,
        )
        if (permissions.pluginGrants.isEmpty()) {
            Text(
                text = "当前暂无已授予的插件持久权限。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            permissions.pluginGrants.forEach { grant ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = grant.pluginName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = grant.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "撤销",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.dangerSoft)
                            .clickable(enabled = !updating) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRevokeGrant(grant.id, grant.pluginName)
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

internal fun formatReclaimIntervalLabel(hours: Int): String =
    when {
        hours < 24 -> "每 ${hours} 时"
        hours % 24 == 0 -> if (hours == 24) "每天" else "每 ${hours / 24} 天"
        else -> "每 ${hours} 时"
    }

internal fun formatReclaimModeLabel(mode: String): String =
    when (mode) {
        "compact" -> "仅压缩"
        "clean" -> "深度清理"
        else -> "压缩+清理"
    }

private fun formatReclaimBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
        else -> "$safe B"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgyStorageReclaimCard(
    policy: AgyStorageReclaimPolicy,
    saving: Boolean,
    running: Boolean,
    result: AgyStorageReclaimRunResult?,
    onUpdatePolicy: (AgyStorageReclaimPolicy) -> Unit,
    onDryRun: () -> Unit,
    onRequestRunNow: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "旧会话自动回收",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    if (saving) {
                        CircularProgressIndicator(
                            strokeWidth = 1.6.dp,
                            color = palette.foreground,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (policy.enabled) palette.success else palette.mutedText),
                    )
                    Text(
                        text = if (policy.enabled) {
                            "已开启 · ${formatReclaimIntervalLabel(policy.intervalHours)}巡检 · ${formatReclaimModeLabel(policy.mode)}"
                        } else {
                            "未开启自动巡检 · 可先预演或手动立即回收"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = policy.enabled,
                onCheckedChange = { checked ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdatePolicy(policy.copy(enabled = checked))
                },
                enabled = !saving && !running,
                colors = onyxSwitchColors(palette),
            )
        }

        policy.lastRunSummary?.takeIf { it.isNotBlank() }?.let { lastSummary ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (policy.lastRunStatus == "error") palette.danger else palette.success),
                )
                Text(
                    text = buildString {
                        append("上次：")
                        append(lastSummary)
                        policy.lastRunAt?.take(10)?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        ReclaimOptionRow(
            label = "回收策略",
            options = listOf(
                "compact" to "仅压缩",
                "clean" to "深度清理",
                "compact_and_clean" to "压缩+清理",
            ),
            selectedValue = policy.mode,
            enabled = !saving && !running,
            onSelect = { mode ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(mode = mode))
            },
        )

        ReclaimOptionRow(
            label = "过期天数",
            options = listOf(7 to "7天", 14 to "14天", 30 to "30天", 60 to "60天"),
            selectedValue = policy.maxAgeDays,
            enabled = !saving && !running,
            onSelect = { days ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(maxAgeDays = days))
            },
        )

        ReclaimOptionRow(
            label = "保留最近",
            options = listOf(10 to "10个", 20 to "20个", 50 to "50个"),
            selectedValue = policy.keepRecentCount,
            enabled = !saving && !running,
            onSelect = { keep ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(keepRecentCount = keep))
            },
        )

        if (policy.enabled) {
            ReclaimOptionRow(
                label = "巡检周期",
                options = listOf(12 to "12时", 24 to "每天", 72 to "3天", 168 to "7天"),
                selectedValue = policy.intervalHours,
                enabled = !saving && !running,
                onSelect = { hours ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdatePolicy(policy.copy(intervalHours = hours))
                },
            )
        }

        Text(
            text = "自动保护运行中与已置顶会话，仅回收本地运行态 .db / brain 缓存，Apsis 聊天记录完整保留。",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
            color = palette.mutedText,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp))
                    .clickable(enabled = !running) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDryRun()
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (running) "执行中…" else "预演回收",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.secondaryText,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.selected)
                    .border(0.75.dp, palette.foreground.copy(alpha = 0.22f), RoundedCornerShape(11.dp))
                    .clickable(enabled = !running) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRequestRunNow()
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (running) "回收中…" else "立即回收",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
        }

        if (result != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = (if (result.dryRun) "预演结果：" else "已完成：") + result.summary,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                        lineHeight = 16.sp,
                    ),
                    color = palette.foreground,
                )
                if (result.sampleItems.isNotEmpty()) {
                    result.sampleItems.take(5).forEach { cand ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = cand.title.ifBlank { cand.id.take(10) },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatReclaimBytes(cand.sizeBytes),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.mutedText,
                            )
                        }
                    }
                    val totalCount = result.matchedMainCount + result.orphanBrainCount
                    if (totalCount > 5) {
                        Text(
                            text = "…等共 $totalCount 项",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.mutedText,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ReclaimOptionRow(
    label: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = palette.mutedText,
            modifier = Modifier.width(52.dp),
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, text) ->
                val selected = value == selectedValue
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) palette.selected else palette.well)
                        .border(
                            0.75.dp,
                            if (selected) palette.foreground.copy(alpha = 0.24f) else palette.hairline,
                            shape,
                        )
                        .clickable(enabled = enabled) { onSelect(value) }
                        .padding(horizontal = 9.dp, vertical = 4.5.dp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (selected) palette.foreground else palette.secondaryText,
                    )
                }
            }
        }
    }
}
