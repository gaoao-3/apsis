package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubBuildWithGoogleCatalog
import dev.keycode.app.data.HubBuildWithGooglePlugin
import dev.keycode.app.data.HubControlPlaneSettingsState
import dev.keycode.app.data.HubDiagnosticsSnapshot
import dev.keycode.app.data.HubFeedPost
import dev.keycode.app.data.HubPermissionGrantsConfig
import dev.keycode.app.data.HubPermissionsState
import dev.keycode.app.data.HubTokenBaseAudit
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

// ── Milestone 4 Pure Helpers ──

internal data class TokenBaseBarSegment(
    val key: String,
    val label: String,
    val tokens: Int,
    val fraction: Float,
)

internal data class TokenBaseSummary(
    val usedBudget: Int,
    val customizationBudget: Int,
    val remainingBudget: Int,
    val usagePercent: Float,
    val segments: List<TokenBaseBarSegment>,
    val totalDuplicateWastedTokens: Int,
)

internal fun formatCompactTokenCount(tokens: Int): String {
    val safe = tokens.coerceAtLeast(0)
    return when {
        safe >= 1_000 -> String.format(Locale.US, "%.1fK", safe / 1000.0)
        else -> safe.toString()
    }
}

internal fun computeTokenBaseSummary(audit: HubTokenBaseAudit): TokenBaseSummary {
    val budget = audit.customizationBudget.coerceAtLeast(1)
    val used = audit.usedBudget.coerceAtLeast(0)
    val remaining = audit.remainingBudget.coerceAtLeast(0)
    val usagePercent = ((used.toFloat() / budget.toFloat()) * 100f).coerceIn(0f, 100f)

    val segments = audit.groups
        .filter { it.numTokens > 0 }
        .map { group ->
            val label = when {
                group.type.contains("RULE", ignoreCase = true) || group.name.equals("rules", ignoreCase = true) -> "规则"
                group.type.contains("SKILL", ignoreCase = true) || group.name.equals("skills", ignoreCase = true) -> "技能"
                group.type.contains("MCP", ignoreCase = true) || group.name.contains("mcp", ignoreCase = true) -> "MCP"
                group.type.contains("WORKFLOW", ignoreCase = true) -> "工作流"
                else -> group.name
            }
            TokenBaseBarSegment(
                key = "${group.type}:${group.name}",
                label = label,
                tokens = group.numTokens,
                fraction = (group.numTokens.toFloat() / budget.toFloat()).coerceIn(0f, 1f),
            )
        }
        .sortedByDescending { it.tokens }

    val wasted = audit.duplicateSkills.sumOf { it.wastedTokens.coerceAtLeast(0) }
    return TokenBaseSummary(
        usedBudget = used,
        customizationBudget = budget,
        remainingBudget = remaining,
        usagePercent = usagePercent,
        segments = segments,
        totalDuplicateWastedTokens = wasted,
    )
}

internal fun mergeHubFeedNextStepSuggestions(
    post: HubFeedPost?,
    fallback: List<NextStepSuggestion>,
    maxCount: Int = 3,
): List<NextStepSuggestion> {
    val out = mutableListOf<NextStepSuggestion>()
    val seen = LinkedHashSet<String>()

    fun tryAdd(item: NextStepSuggestion) {
        if (out.size >= maxCount) return
        val key = item.label.trim().lowercase(Locale.US)
        if (key.isEmpty() || !seen.add(key)) return
        out.add(item)
    }

    // 优先采用模型显式输出的 `<!--apsis-next: ...-->`（语言与上下文最贴合），
    // 其次用 Hub GetFeedPost 动作补齐，最后再回退到本地启发式建议。
    fallback.filter { it.isFromModel }.forEach { tryAdd(it) }

    post?.actions
        ?.filter { it.kind.equals("send", ignoreCase = true) && it.label.isNotBlank() }
        ?.forEach { action ->
            val lower = "${action.label} ${action.prompt}".lowercase(Locale.US)
            val iconKind = when {
                lower.contains("test") || lower.contains("测试") || lower.contains("build") -> NextStepIconKind.TEST
                lower.contains("git") || lower.contains("commit") || lower.contains("提交") || lower.contains("diff") -> NextStepIconKind.GIT
                lower.contains("继续") || lower.contains("确认") || lower.contains("proceed") -> NextStepIconKind.CONFIRM
                else -> NextStepIconKind.MODEL_HINT
            }
            tryAdd(
                NextStepSuggestion(
                    label = action.label.trim().take(28),
                    prompt = action.prompt.trim().ifBlank { action.label.trim() },
                    iconKind = iconKind,
                    isFromModel = true,
                ),
            )
        }

    fallback.filterNot { it.isFromModel }.forEach { tryAdd(it) }
    return out
}

internal fun addPermissionGrantRule(
    grants: HubPermissionGrantsConfig,
    bucket: String,
    rawRule: String,
): HubPermissionGrantsConfig {
    val rule = rawRule.trim()
    if (rule.isEmpty()) return grants
    val cleanAllow = grants.allow.filterNot { it == rule }
    val cleanDeny = grants.deny.filterNot { it == rule }
    val cleanAsk = grants.ask.filterNot { it == rule }
    return when (bucket.lowercase(Locale.US)) {
        "allow" -> HubPermissionGrantsConfig(allow = cleanAllow + rule, deny = cleanDeny, ask = cleanAsk)
        "deny" -> HubPermissionGrantsConfig(allow = cleanAllow, deny = cleanDeny + rule, ask = cleanAsk)
        "ask" -> HubPermissionGrantsConfig(allow = cleanAllow, deny = cleanDeny, ask = cleanAsk + rule)
        else -> grants
    }
}

internal fun removePermissionGrantRule(
    grants: HubPermissionGrantsConfig,
    bucket: String,
    rule: String,
): HubPermissionGrantsConfig =
    when (bucket.lowercase(Locale.US)) {
        "allow" -> grants.copy(allow = grants.allow.filterNot { it == rule })
        "deny" -> grants.copy(deny = grants.deny.filterNot { it == rule })
        "ask" -> grants.copy(ask = grants.ask.filterNot { it == rule })
        else -> grants
    }

// ── M4.1: Hub Control-Plane Preferences Card ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HubControlPlaneCard(
    state: HubControlPlaneSettingsState?,
    loading: Boolean,
    updating: Boolean,
    onToggleAiCredits: (Boolean) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectQueueStrategy: (String) -> Unit,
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
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Hub 控制面偏好",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val connected = state?.hubConnected == true
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (connected) palette.success else palette.mutedText),
                )
                Text(
                    text = state?.userTierName ?: state?.planName ?: if (connected) "已连接" else "离线",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (loading || updating) {
                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新控制面偏好",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(onClick = onRefresh),
                    )
                }
            }
        }

        val settings = state?.settings
        if (settings == null) {
            Text(
                text = if (loading) "正在读取 Hub 控制面配置…" else "未连接到本机 Hub，暂不可调整偏好。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
            return
        }

        // 1. AI Credits 溢流额度开关
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .background(palette.well)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "AI Credits 溢流额度",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    if (state.availableCreditsCount > 0 || state.availablePromptCredits != null) {
                        val badgeText = when {
                            state.availablePromptCredits != null -> "${state.availablePromptCredits} 积分"
                            else -> "${state.availableCreditsCount} 包可用"
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.accentSoft)
                                .padding(horizontal = 6.dp, vertical = 1.5.dp),
                        )
                    }
                }
                Text(
                    text = "常规配额触顶时允许消耗 AI Credits 继续响应",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.mutedText,
                )
            }
            Switch(
                checked = settings.useAiCredits,
                enabled = !updating,
                onCheckedChange = { checked ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleAiCredits(checked)
                },
            )
        }

        // 2. 全局回复语言偏好
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "回复语言偏好",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.mutedText,
            )
            val languages = state.supportedLanguages.ifEmpty {
                listOf(
                    dev.keycode.app.data.HubControlPlaneLanguageOption("", "自动"),
                    dev.keycode.app.data.HubControlPlaneLanguageOption("zh-CN", "简体中文"),
                    dev.keycode.app.data.HubControlPlaneLanguageOption("en", "English"),
                )
            }
            // Single-row balanced language chips (compact "自动" avoids awkward 5th-pill orphan wrap)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                languages.forEach { lang ->
                    val selected = settings.responseLanguage == lang.code
                    val shortLabel = if (lang.code.isEmpty()) "自动" else lang.label
                    val pillShape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (selected) palette.selected else palette.well)
                            .border(
                                0.75.dp,
                                if (selected) palette.foreground.copy(alpha = 0.28f) else palette.hairline,
                                pillShape,
                            )
                            .clickable(enabled = !updating && !selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectLanguage(lang.code)
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) palette.foreground else palette.secondaryText,
                        )
                    }
                }
            }
        }

        // 3. 排队消息投递策略
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "忙碌时消息投递策略",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.mutedText,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "queue" to ("顺序排队" to "等本轮完成再发送"),
                    "steer" to ("即时插队" to "运行中立即转向注入"),
                ).forEach { (id, pair) ->
                    val (title, sub) = pair
                    val active = settings.queuedMessageDeliveryStrategy == id
                    val boxShape = RoundedCornerShape(10.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(boxShape)
                            .background(if (active) palette.selected else palette.well)
                            .border(
                                0.75.dp,
                                if (active) palette.foreground.copy(alpha = 0.28f) else palette.hairline,
                                boxShape,
                            )
                            .clickable(enabled = !updating && !active) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectQueueStrategy(id)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (active) palette.foreground else palette.secondaryText,
                        )
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ── M4.1b: Artifact Review Mode + Granular Rule Grants (allow / deny / ask) ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HubGranularPermissionsExtension(
    permissions: HubPermissionsState,
    updating: Boolean,
    onSelectArtifactReviewMode: (String) -> Unit,
    onUpdateGrants: (HubPermissionGrantsConfig) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    var activeBucket by remember { mutableStateOf("allow") }
    var draftRule by remember { mutableStateOf("") }

    // Artifact 审阅策略
    if (permissions.availableArtifactReviewModes.isNotEmpty()) {
        HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "产物审阅策略（Artifact Review）",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.mutedText,
            )
            val effectiveReviewMode = permissions.artifactReviewMode ?: "ARTIFACT_REVIEW_MODE_AUTO"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                permissions.availableArtifactReviewModes.forEach { mode ->
                    val selected = effectiveReviewMode == mode.id
                    val shape = RoundedCornerShape(10.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(if (selected) palette.selected else palette.well)
                            .border(
                                0.75.dp,
                                if (selected) palette.foreground.copy(alpha = 0.28f) else palette.hairline,
                                shape,
                            )
                            .clickable(enabled = !updating && (!selected || permissions.artifactReviewMode == null)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectArtifactReviewMode(mode.id)
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) palette.foreground else palette.secondaryText,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    // 细粒度工具/命令规则（allow / deny / ask）
    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val totalRules = permissions.grants.allow.size + permissions.grants.deny.size + permissions.grants.ask.size
        Text(
            text = "细粒度工具规则（$totalRules）",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = palette.mutedText,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                Triple("allow", "允许 (${permissions.grants.allow.size})", palette.success),
                Triple("deny", "拒绝 (${permissions.grants.deny.size})", palette.danger),
                Triple("ask", "询问 (${permissions.grants.ask.size})", palette.warning),
            ).forEach { (bucket, label, tint) ->
                val active = activeBucket == bucket
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (active) tint.copy(alpha = 0.14f) else palette.well)
                        .border(
                            0.75.dp,
                            if (active) tint.copy(alpha = 0.45f) else palette.hairline,
                            shape,
                        )
                        .clickable { activeBucket = bucket }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (active) tint else palette.secondaryText,
                    )
                }
            }
        }

        val currentRules = when (activeBucket) {
            "deny" -> permissions.grants.deny
            "ask" -> permissions.grants.ask
            else -> permissions.grants.allow
        }

        if (currentRules.isEmpty()) {
            Text(
                text = "当前分组暂无规则，可下方添加如 Bash(git status) 或 Edit(src/**)",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                currentRules.forEach { rule ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(8.dp))
                            .padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = rule,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = LocalCodeFontFamily.current,
                                fontSize = 11.sp,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "移除规则",
                            tint = palette.mutedText,
                            modifier = Modifier
                                .size(13.dp)
                                .clickable(enabled = !updating) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateGrants(removePermissionGrantRule(permissions.grants, activeBucket, rule))
                                },
                        )
                    }
                }
            }
        }

        // 快速添加规则输入条
        val inputShape = RoundedCornerShape(10.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(inputShape)
                .background(palette.well)
                .border(0.75.dp, palette.hairline, inputShape)
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (draftRule.isEmpty()) {
                    Text(
                        text = "添加规则，例如 Bash(git *)",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                        color = palette.mutedText,
                    )
                }
                BasicTextField(
                    value = draftRule,
                    onValueChange = { draftRule = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(
                        color = palette.foreground,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (draftRule.isNotBlank() && !updating) palette.selected else palette.card)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(8.dp))
                    .clickable(enabled = draftRule.isNotBlank() && !updating) {
                        val rule = draftRule.trim()
                        if (rule.isNotEmpty()) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdateGrants(addPermissionGrantRule(permissions.grants, activeBucket, rule))
                            draftRule = ""
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = if (draftRule.isNotBlank()) palette.foreground else palette.mutedText,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "添加",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (draftRule.isNotBlank()) palette.foreground else palette.mutedText,
                    )
                }
            }
        }
    }
}

// ── M4.1c: Hub Live Diagnostics Panel ──

@Composable
internal fun HubLiveDiagnosticsCard(
    diagnostics: HubDiagnosticsSnapshot?,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    expanded = !expanded
                    if (expanded && diagnostics == null && !loading) onRefresh()
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Hub 实时诊断与环境",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                diagnostics?.sandboxAvailable?.let { sb ->
                    Text(
                        text = if (sb) "沙箱可用" else "无沙箱",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (sb) palette.success else palette.warning,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background((if (sb) palette.success else palette.warning).copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
                if (loading) {
                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新诊断",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(onClick = onRefresh),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (diagnostics == null || !diagnostics.hubConnected) {
                    Text(
                        text = if (loading) "正在拉取 Hub 诊断日志…" else "Hub 离线，暂无诊断数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                } else {
                    diagnostics.appDataDir?.let { dir ->
                        Text(
                            text = "AppData：$dir",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "最近日志 ${diagnostics.logs.size} 条",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = palette.mutedText,
                        )
                        if (diagnostics.logs.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.well)
                                    .clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Hub Diagnostics", diagnostics.logs.joinToString("\n")))
                                        Toast.makeText(context, "已复制诊断日志", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = palette.secondaryText, modifier = Modifier.size(12.dp))
                                Text("复制日志", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                            }
                        }
                    }
                    if (diagnostics.logs.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = diagnostics.logs.takeLast(40).joinToString("\n"),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = LocalCodeFontFamily.current,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp,
                                ),
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── M4.2a: 20K Token Budget Auditor (`GetTokenBase`) ──

@Composable
internal fun HubTokenBaseAuditCard(
    audit: HubTokenBaseAudit?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onInspectDuplicateSkill: ((String) -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    var expanded by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(16.dp)

    if (audit == null && !loading) return
    if (audit != null && !audit.hubConnected) return

    val summary = remember(audit) { audit?.let { computeTokenBaseSummary(it) } }
    val segmentColors = listOf(
        palette.accent,
        palette.success,
        palette.warning,
        palette.secondaryText,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DataUsage,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "常驻提示词 Token 预算审计",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (summary != null) {
                    Text(
                        text = "${formatCompactTokenCount(summary.usedBudget)} / ${formatCompactTokenCount(summary.customizationBudget)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (summary.usagePercent >= 85f) palette.warning else palette.foreground,
                    )
                }
                if (loading) {
                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新 Token 审计",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(onClick = onRefresh),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (summary != null) {
            // Stacked 20K budget bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.well),
            ) {
                summary.segments.forEachIndexed { idx, seg ->
                    if (seg.fraction > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(seg.fraction.coerceAtLeast(0.01f))
                                .background(segmentColors[idx % segmentColors.size]),
                        )
                    }
                }
                val remFrac = (summary.remainingBudget.toFloat() / summary.customizationBudget.toFloat()).coerceIn(0f, 1f)
                if (remFrac > 0.005f) {
                    Spacer(modifier = Modifier.weight(remFrac))
                }
            }

            // Legend + Remaining
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    summary.segments.take(4).forEachIndexed { idx, seg ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(segmentColors[idx % segmentColors.size]),
                            )
                            Text(
                                text = "${seg.label} ${formatCompactTokenCount(seg.tokens)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.secondaryText,
                            )
                        }
                    }
                }
                Text(
                    text = "余 ${formatCompactTokenCount(summary.remainingBudget)}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.mutedText,
                )
            }

            // Duplicate skill alert (tappable to immediately filter the duplicate skill in the list below!)
            if (audit != null && audit.duplicateSkills.isNotEmpty()) {
                val topDup = audit.duplicateSkills.first()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.warning.copy(alpha = 0.10f))
                        .border(0.75.dp, palette.warning.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
                        .clickable(enabled = onInspectDuplicateSkill != null) {
                            onInspectDuplicateSkill?.invoke(topDup.name)
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = palette.warning,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = buildString {
                            append("检测到 ${audit.duplicateSkills.size} 项重复技能（如 ${topDup.name} ×${topDup.count}），")
                            append("浪费 ${formatCompactTokenCount(summary.totalDuplicateWastedTokens)} tokens")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.warning,
                        modifier = Modifier.weight(1f),
                    )
                    if (onInspectDuplicateSkill != null) {
                        Text(
                            text = "定位",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp),
                            color = palette.warning,
                        )
                    }
                }
            }

            // Truncated alert
            if (audit != null && audit.truncatedGroups.isNotEmpty()) {
                Text(
                    text = "⚠ 有 ${audit.truncatedGroups.size} 组配置超出预算被 Hub 截断",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.danger,
                )
            }

            // Expandable detail list
            AnimatedVisibility(visible = expanded && audit != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    audit?.groups?.forEach { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${group.name} (${group.items.size})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = "${group.numTokens} tok",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = LocalCodeFontFamily.current,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = palette.mutedText,
                                )
                            }
                            group.items.take(8).forEach { child ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = child.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${child.numTokens}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = LocalCodeFontFamily.current,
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
        }
    }
}

// ── M4.2b: Build with Google Official Trusted Bundles Strip ──

@Composable
internal fun HubBuildWithGoogleStrip(
    catalog: HubBuildWithGoogleCatalog?,
    loading: Boolean,
    mutatingIds: Set<String>,
    onInstall: (HubBuildWithGooglePlugin) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    if (catalog == null || !catalog.hubConnected || catalog.plugins.isEmpty()) {
        if (!loading) return
    }

    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "Build with Google 官方信任插件 (${catalog?.plugins?.size ?: 0})",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.foreground,
                )
            }
            if (loading) {
                CircularProgressIndicator(strokeWidth = 1.6.dp, modifier = Modifier.size(12.dp))
            }
        }

        if (catalog != null && catalog.plugins.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                catalog.plugins.forEach { plugin ->
                    val busy = mutatingIds.contains("bwg:${plugin.uid}")
                    val itemShape = RoundedCornerShape(12.dp)
                    Column(
                        modifier = Modifier
                            .width(186.dp)
                            .clip(itemShape)
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, itemShape)
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = plugin.name,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = plugin.description.ifBlank { "Google 官方构建套件" },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                            color = palette.mutedText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.heightIn(min = 28.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "官方认证",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = palette.accent.copy(alpha = 0.85f),
                            )
                            if (plugin.installed) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.success, modifier = Modifier.size(12.dp))
                                    Text("已装", style = MaterialTheme.typography.labelSmall, color = palette.success)
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(palette.selected)
                                        .border(0.75.dp, palette.border, RoundedCornerShape(7.dp))
                                        .clickable(enabled = !busy) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onInstall(plugin)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = if (busy) "安装中…" else "安装",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Helper Badge for AI Feed Headline on HomeScreen ──

@Composable
internal fun HubFeedHeadlinePill(
    headline: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.well)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = headline,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
