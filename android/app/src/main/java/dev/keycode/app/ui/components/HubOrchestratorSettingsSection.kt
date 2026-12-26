package dev.keycode.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubOrchestratorModelCandidate
import dev.keycode.app.data.HubOrchestratorSettingsState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

/**
 * Antigravity Hub Orchestrator（规划 / 执行双模型）配置卡片。
 * 对齐 Hub Web Settings -> Models (`models-orchestrator-mode` / `models-orchestrator-model` / `models-executor-model`)：
 *  - 支持切换「服务端默认」与「自定义双模型」；
 *  - 分别从 Hub `orchestrator-model-roles` 下发的合法候选列表中选择规划模型（Planner）与执行模型（Executor）。
 */
@Composable
internal fun HubOrchestratorSettingsCard(
    state: HubOrchestratorSettingsState?,
    loading: Boolean,
    updating: Boolean,
    onSelectMode: (String) -> Unit,
    onSelectPlanner: (String) -> Unit,
    onSelectExecutor: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var pickingRole by remember { mutableStateOf<String?>(null) } // "planner" | "executor"

    val isCustom = state?.settings?.mode == "custom"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.card,
        border = BorderStroke(0.75.dp, palette.hairline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = null,
                    tint = palette.foreground,
                    modifier = Modifier.size(17.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Orchestrator 编排模型",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.foreground,
                    )
                    Text(
                        text = when {
                            state == null && loading -> "正在读取 Hub 编排角色配置…"
                            state == null || !state.hubConnected -> "Hub 离线，连接后可配置规划/执行双模型"
                            isCustom -> "自定义双模型 · 规划与执行解耦"
                            else -> "服务端默认 · 自动在 Neon/Carbon 与 Helium 间调度"
                        },
                        fontSize = 11.sp,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading && !updating,
                    modifier = Modifier.size(28.dp),
                ) {
                    if (loading || updating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = palette.foreground,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新编排模型",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (state != null && state.hubConnected) {
                // Mode selector: 服务端默认 vs 自定义双模型
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "default" to "服务端默认",
                        "custom" to "自定义双模型",
                    ).forEach { (id, label) ->
                        val active = state.settings.mode == id
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(if (active) palette.selected else palette.well)
                                .border(
                                    width = if (active) 1.dp else 0.75.dp,
                                    color = if (active) palette.foreground else palette.hairline,
                                    shape = shape,
                                )
                                .clickable(enabled = !updating) { onSelectMode(id) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) palette.foreground else palette.secondaryText,
                            )
                        }
                    }
                }

                if (isCustom) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OrchestratorRolePickerRow(
                            title = "规划 / 编排模型 (Planner)",
                            subtitle = "负责任务拆解、决策与汇总（${state.plannerCandidates.size} 可选）",
                            valueLabel = state.effectivePlannerLabel
                                ?: state.effectivePlannerModelId
                                ?: "默认",
                            enabled = !updating && state.plannerCandidates.isNotEmpty(),
                            onClick = { pickingRole = "planner" },
                        )
                        OrchestratorRolePickerRow(
                            title = "执行模型 (Executor)",
                            subtitle = "负责常规工具调用与子步骤执行（${state.executorCandidates.size} 可选）",
                            valueLabel = state.effectiveExecutorLabel
                                ?: state.effectiveExecutorModelId
                                ?: "默认",
                            enabled = !updating && state.executorCandidates.isNotEmpty(),
                            onClick = { pickingRole = "executor" },
                        )
                    }
                }

                Text(
                    text = "在 Hub 会话中选择 Orchestrator (Neon / Carbon) 模型时生效；若规划与执行选为同一模型则自动按单模型执行。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = palette.mutedText,
                )
            }
        }
    }

    val role = pickingRole
    if (role != null && state != null) {
        val isPlanner = role == "planner"
        HubOrchestratorCandidateDialog(
            title = if (isPlanner) "选择规划模型 (Planner)" else "选择执行模型 (Executor)",
            candidates = if (isPlanner) state.plannerCandidates else state.executorCandidates,
            selectedModelId = if (isPlanner) state.effectivePlannerModelId else state.effectiveExecutorModelId,
            defaultModelId = if (isPlanner) state.defaultPlannerModelId else state.defaultExecutorModelId,
            onPick = { chosen ->
                pickingRole = null
                if (isPlanner) onSelectPlanner(chosen.modelId) else onSelectExecutor(chosen.modelId)
            },
            onDismiss = { pickingRole = null },
        )
    }
}

@Composable
private fun OrchestratorRolePickerRow(
    title: String,
    subtitle: String,
    valueLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = palette.well,
        border = BorderStroke(0.75.dp, palette.hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.foreground,
                )
                Text(
                    text = subtitle,
                    fontSize = 10.5.sp,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = valueLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.mutedText,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun HubOrchestratorCandidateDialog(
    title: String,
    candidates: List<HubOrchestratorModelCandidate>,
    selectedModelId: String?,
    defaultModelId: String?,
    onPick: (HubOrchestratorModelCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.foreground,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                candidates.forEach { item ->
                    val selected = item.modelId == selectedModelId
                    val isDef = item.modelId == defaultModelId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(item) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) palette.selected else palette.well,
                        border = BorderStroke(
                            width = if (selected) 1.dp else 0.75.dp,
                            color = if (selected) palette.foreground else palette.hairline,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = item.name.ifBlank { item.modelId },
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isDef) {
                                        Text(
                                            text = "推荐",
                                            fontSize = 10.sp,
                                            color = palette.mutedText,
                                        )
                                    }
                                }
                                Text(
                                    text = item.modelId,
                                    fontSize = 10.5.sp,
                                    fontFamily = codeFont,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已选中",
                                    tint = palette.foreground,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = palette.mutedText)
            }
        },
    )
}

/**
 * 独立弹出的 Orchestrator 配置弹窗（供 ModelPickerSheet 内一键直达使用）。
 */
@Composable
internal fun HubOrchestratorSettingsDialog(
    store: KeyCodeStore,
    onUpdated: (HubOrchestratorSettingsState) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<HubOrchestratorSettingsState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var updating by remember { mutableStateOf(false) }

    suspend fun load(force: Boolean) {
        val creds = store.currentCreds() ?: return
        loading = true
        runCatching { store.api.fetchHubOrchestratorSettings(creds, force = force) }
            .onSuccess {
                state = it
                onUpdated(it)
            }
            .onFailure { Toast.makeText(context, it.message ?: "读取编排配置失败", Toast.LENGTH_SHORT).show() }
        loading = false
    }

    LaunchedEffect(Unit) { load(force = false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.canvas,
        text = {
            HubOrchestratorSettingsCard(
                state = state,
                loading = loading,
                updating = updating,
                onSelectMode = { mode ->
                    scope.launch {
                        val creds = store.currentCreds() ?: return@launch
                        updating = true
                        runCatching {
                            store.api.updateHubOrchestratorSettings(creds = creds, mode = mode)
                        }.onSuccess {
                            state = it
                            onUpdated(it)
                        }.onFailure { Toast.makeText(context, it.message ?: "更新失败", Toast.LENGTH_SHORT).show() }
                        updating = false
                    }
                },
                onSelectPlanner = { modelId ->
                    scope.launch {
                        val creds = store.currentCreds() ?: return@launch
                        updating = true
                        runCatching {
                            store.api.updateHubOrchestratorSettings(
                                creds = creds,
                                mode = "custom",
                                plannerModelId = modelId,
                                includePlanner = true,
                            )
                        }.onSuccess {
                            state = it
                            onUpdated(it)
                            Toast.makeText(context, "已设置规划模型", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show() }
                        updating = false
                    }
                },
                onSelectExecutor = { modelId ->
                    scope.launch {
                        val creds = store.currentCreds() ?: return@launch
                        updating = true
                        runCatching {
                            store.api.updateHubOrchestratorSettings(
                                creds = creds,
                                mode = "custom",
                                executorModelId = modelId,
                                includeExecutor = true,
                            )
                        }.onSuccess {
                            state = it
                            onUpdated(it)
                            Toast.makeText(context, "已设置执行模型", Toast.LENGTH_SHORT).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show() }
                        updating = false
                    }
                },
                onRefresh = { scope.launch { load(force = true) } },
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", color = palette.foreground, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

internal fun formatOrchestratorSummaryBadge(state: HubOrchestratorSettingsState?): String? {
    if (state == null || !state.enabled) return null
    if (state.settings.mode != "custom") return "服务端默认"
    val p = state.effectivePlannerLabel?.replace(Regex("\\s*\\([^)]*\\)"), "")?.trim() ?: "默认"
    val e = state.effectiveExecutorLabel?.replace(Regex("\\s*\\([^)]*\\)"), "")?.trim() ?: "默认"
    return "$p → $e"
}
