package dev.keycode.app.ui.screens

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.components.ProjectAvatarBadge
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.ThreadRowDisplayConfig
import dev.keycode.app.ui.components.ThreadRowMetaLine
import dev.keycode.app.ui.components.ThreadRowMetaSlot
import dev.keycode.app.ui.components.ThreadRowPreset
import dev.keycode.app.ui.components.ThreadRowStatusKind
import dev.keycode.app.ui.components.ThreadRowStatusSlot
import dev.keycode.app.ui.components.ThreadRowStatusSpec
import dev.keycode.app.ui.components.detectMatchingThreadRowPreset
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.components.summarizeThreadRowConfig
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.time.Instant

private data class PreviewRowSample(
    val projectName: String,
    val projectPath: String,
    val title: String,
    val engine: String,
    val provider: String,
    val modelId: String,
    val modelLabel: String,
    val branch: String,
    val worktreePath: String?,
    val todoDone: Int,
    val todoTotal: Int,
    val contextPct: Double,
    val statusSpec: ThreadRowStatusSpec?,
    val fallbackTime: String,
    val startedAtIso: String? = null,
    val prBadge: dev.keycode.app.data.ThreadPrBadge? = null,
)

/**
 * 线程行外观实时预览编辑器（P1-2）：
 * - 顶部 4 态实时预览（运行中、待审批、未读完成、报错）
 * - 3 套一键预设 + 第二行开关 + 标题 1/2 行 + 秒表开关 + 5 枚元信息槽自由组合
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThreadRowCustomizationSheet(
    config: ThreadRowDisplayConfig,
    onSelectPreset: (ThreadRowPreset) -> Unit,
    onToggleDetailed: (Boolean) -> Unit,
    onSelectTitleMaxLines: (Int) -> Unit,
    onToggleMetaSlot: (String) -> Unit,
    onToggleElapsedTimer: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val matchedPreset = remember(config) { detectMatchingThreadRowPreset(config) }
    val summaryLabel = remember(config) { summarizeThreadRowConfig(config) }
    val runningStartIso = remember { Instant.now().minusSeconds(138).toString() }

    val samples = remember(runningStartIso) {
        listOf(
            PreviewRowSample(
                projectName = "keycode",
                projectPath = "/projects/keycode",
                title = "实施侧栏多并行收件箱筛选与元信息槽自定义编辑器",
                engine = "agy",
                provider = "google",
                modelId = "gemini-4-neon",
                modelLabel = "Gemini 4 Neon",
                branch = "kc/wt-689e",
                worktreePath = "/wt/keycode-689e",
                todoDone = 4,
                todoTotal = 6,
                contextPct = 38.0,
                statusSpec = ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.RUNNING,
                    label = "运行中",
                    pulse = true,
                    emphasizeTitle = true,
                ),
                fallbackTime = "刚刚",
                startedAtIso = runningStartIso,
                prBadge = dev.keycode.app.data.ThreadPrBadge(
                    number = 42,
                    state = "OPEN",
                    isDraft = false,
                    checksState = "success",
                ),
            ),
            PreviewRowSample(
                projectName = "keycode",
                projectPath = "/projects/keycode",
                title = "确认数据库索引迁移脚本并回主仓库",
                engine = "claude",
                provider = "anthropic",
                modelId = "claude-4.6-sonnet",
                modelLabel = "Claude 4.6",
                branch = "main",
                worktreePath = null,
                todoDone = 1,
                todoTotal = 3,
                contextPct = 62.0,
                statusSpec = ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.APPROVAL,
                    label = "待审批",
                    pulse = false,
                    emphasizeTitle = true,
                ),
                fallbackTime = "3分钟前",
            ),
            PreviewRowSample(
                projectName = "t3code",
                projectPath = "/projects/t3code",
                title = "比对移动端项目徽标与行密度编辑器",
                engine = "codex",
                provider = "openai",
                modelId = "gpt-5.4-codex",
                modelLabel = "Codex 5.4",
                branch = "feat/mobile-v2",
                worktreePath = "/wt/t3-mobile",
                todoDone = 0,
                todoTotal = 0,
                contextPct = 21.0,
                statusSpec = ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.DONE,
                    label = "已完成",
                    pulse = false,
                    emphasizeTitle = true,
                ),
                fallbackTime = "12分钟前",
            ),
            PreviewRowSample(
                projectName = "persona",
                projectPath = "/projects/persona",
                title = "排查流式响应 429 限流恢复逻辑",
                engine = "pi",
                provider = "deepseek",
                modelId = "deepseek-v4.1",
                modelLabel = "DeepSeek V4.1",
                branch = "fix/retry",
                worktreePath = null,
                todoDone = 0,
                todoTotal = 0,
                contextPct = 71.0,
                statusSpec = ThreadRowStatusSpec(
                    kind = ThreadRowStatusKind.FAILED,
                    label = "出错",
                    pulse = false,
                    emphasizeTitle = false,
                ),
                fallbackTime = "1小时前",
            ),
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.card,
        contentColor = palette.foreground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "会话列表行样式",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "实时调整侧边栏会话行的标题行数、秒表与元信息槽",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.accentSoft)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = summaryLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                }
            }

            // 实时预览卡片
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.shell)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    ProjectAvatarBadge(name = "keycode", rootPath = "/projects/keycode", size = 16.dp, emphasize = true)
                    Text(
                        text = "实时预览",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.mutedText,
                    )
                }
                samples.forEachIndexed { idx, sample ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (idx == 0) palette.selected else palette.card)
                            .border(0.6.dp, if (idx == 0) palette.border else palette.hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(15.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                ProviderBrandIcon(
                                    provider = sample.provider,
                                    modelId = sample.modelId,
                                    engine = sample.engine,
                                    size = 14.dp,
                                )
                            }
                            Text(
                                text = sample.title,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = if (sample.statusSpec?.emphasizeTitle == true) FontWeight.Medium else FontWeight.Normal,
                                ),
                                color = palette.foreground,
                                maxLines = config.safeTitleMaxLines,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!config.detailed && sample.worktreePath != null && ThreadRowMetaSlot.WORKTREE.key in config.visibleSlots) {
                                Text(
                                    text = "WT",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.secondaryText,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.well)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                            if (!config.detailed && sample.prBadge != null && ThreadRowMetaSlot.PR.key in config.visibleSlots) {
                                dev.keycode.app.ui.components.ThreadPrLightBadge(prBadge = sample.prBadge)
                            }
                            ThreadRowStatusSlot(
                                statusSpec = sample.statusSpec,
                                fallbackTime = sample.fallbackTime,
                                isSelected = idx == 0,
                                startedAtIso = sample.startedAtIso,
                                showElapsedTimer = config.showElapsedTimer,
                            )
                        }
                        if (config.detailed) {
                            ThreadRowMetaLine(
                                branch = sample.branch,
                                worktreePath = sample.worktreePath,
                                todoCompleted = sample.todoDone,
                                todoTotal = sample.todoTotal,
                                contextPercent = sample.contextPct,
                                modelLabel = sample.modelLabel,
                                prBadge = sample.prBadge,
                                visibleSlots = config.visibleSlots,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 22.dp),
                            )
                        }
                    }
                }
            }

            // 3 套一键预设
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    text = "快速预设",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.secondaryText,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThreadRowPreset.entries.forEach { preset ->
                        val selected = matchedPreset == preset
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .springPress(0.96f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accentSoft else palette.well)
                                .border(
                                    width = if (selected) 1.dp else 0.7.dp,
                                    color = if (selected) palette.accent else palette.hairline,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectPreset(preset)
                                }
                                .padding(horizontal = 9.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) palette.accent else palette.foreground,
                                maxLines = 1,
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = palette.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 布局开关与标题行数
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.well)
                    .border(0.7.dp, palette.hairline, RoundedCornerShape(14.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDetailed(!config.detailed)
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "显示第二行元信息",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "无元信息时自动折叠，不占额外高度",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Switch(
                        checked = config.detailed,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDetailed(it)
                        },
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "标题显示行数",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1 to "单行", 2 to "最多两行").forEach { (lines, label) ->
                            val selected = config.safeTitleMaxLines == lines
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) palette.accentSoft else palette.card)
                                    .border(0.75.dp, if (selected) palette.accent else palette.hairline, CircleShape)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTitleMaxLines(lines)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) palette.accent else palette.secondaryText,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.45f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleElapsedTimer(!config.showElapsedTimer)
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "运行中显示实时秒表",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "在右侧状态槽展示等宽运行耗时（如 2:18）",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                    Switch(
                        checked = config.showElapsedTimer,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleElapsedTimer(it)
                        },
                    )
                }
            }

            // 5 枚元信息槽自定义开关
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "第二行元信息槽（点选即生效）",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.secondaryText,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThreadRowMetaSlot.entries.forEach { slot ->
                        val enabled = slot.key in config.visibleSlots
                        Row(
                            modifier = Modifier
                                .springPress(0.95f)
                                .clip(CircleShape)
                                .background(if (enabled) palette.accentSoft else palette.well)
                                .border(
                                    width = if (enabled) 1.dp else 0.7.dp,
                                    color = if (enabled) palette.accent else palette.hairline,
                                    shape = CircleShape,
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleMetaSlot(slot.key)
                                }
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (enabled) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = slot.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (enabled) palette.accent else palette.secondaryText,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}
