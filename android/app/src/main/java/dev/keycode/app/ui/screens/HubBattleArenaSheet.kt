package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubBattleArmState
import dev.keycode.app.data.HubBattleState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ModelDescriptor
import dev.keycode.app.ui.components.HubDiffLineCountPill
import dev.keycode.app.ui.components.HubDiffRequest
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Antigravity Hub 原生 Battle Mode (Best of N) 双模型隔离 Worktree 竞技场。
 * 遵循 Apsis「静墨 · 纸影」Onyx 单色规范：
 *  - 未启动时：多模型勾选 + Overlay/Clone 隔离策略 + 提示词发起；
 *  - 进行/已结束时：静墨分段栏无感切换各路模型输出、工具轨迹与隔离 Worktree Diff（直接复用 HubDiffWebSheet）；
 *  - 底部提供「淘汰此路」「终止对比」「采纳并合入」（二次确认选择 Safe Merge / Overwrite / Discard）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HubBattleArenaSheet(
    store: KeyCodeStore,
    threadId: String,
    availableModels: List<ModelDescriptor>,
    initialPrompt: String = "",
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var battleState by remember(threadId) { mutableStateOf<HubBattleState?>(null) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var refreshing by remember(threadId) { mutableStateOf(false) }
    var starting by remember(threadId) { mutableStateOf(false) }
    var mutating by remember(threadId) { mutableStateOf(false) }
    var errorMsg by remember(threadId) { mutableStateOf<String?>(null) }
    var forceSetupView by remember(threadId) { mutableStateOf(false) }

    // Setup state
    val candidateModels = remember(availableModels) {
        availableModels
            .distinctBy { it.id }
            .ifEmpty {
                listOf(
                    ModelDescriptor("agy", "gemini-4-neon-high", "Gemini Neon (High)"),
                    ModelDescriptor("agy", "claude-opus-5-5-high", "Claude Opus 5.5 (High)"),
                    ModelDescriptor("agy", "claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)"),
                )
            }
    }
    var promptDraft by remember(threadId) { mutableStateOf(initialPrompt) }
    var selectedModelIds by remember(threadId, candidateModels) {
        mutableStateOf(pickDefaultBattleModels(candidateModels))
    }
    var cloneStrategy by remember(threadId) { mutableStateOf("overlay") } // "overlay" | "clone"

    // Arena state
    var selectedArmIndex by remember(threadId) { mutableIntStateOf(0) }
    var toolsExpanded by remember(threadId) { mutableStateOf(false) }
    var openDiffArm by remember(threadId) { mutableStateOf<HubBattleArmState?>(null) }
    var confirmWinnerArm by remember(threadId) { mutableStateOf<HubBattleArmState?>(null) }
    var selectedMergeStrategy by remember(threadId) { mutableStateOf("safe_merge") }
    var confirmKillBattle by remember(threadId) { mutableStateOf(false) }

    suspend fun reloadBattle(silent: Boolean = false) {
        val creds = store.currentCreds() ?: return
        if (!silent) refreshing = true
        runCatching { store.api.fetchHubBattleState(creds, threadId) }
            .onSuccess { st ->
                battleState = st
                errorMsg = null
                if (st.arms.isNotEmpty() && selectedArmIndex >= st.arms.size) {
                    selectedArmIndex = 0
                }
            }
            .onFailure { err ->
                if (!silent) errorMsg = err.message ?: "读取模型对比状态失败"
            }
        loading = false
        refreshing = false
    }

    LaunchedEffect(threadId) {
        loading = true
        reloadBattle(silent = false)
    }

    // Auto-poll every 2.2s while any battle arm is still running.
    val hasRunningArm = battleState?.active == true &&
        battleState?.arms?.any { it.status == "running" } == true
    LaunchedEffect(threadId, hasRunningArm, battleState?.active) {
        if (battleState?.active != true) return@LaunchedEffect
        while (true) {
            delay(if (hasRunningArm) 2_200L else 5_000L)
            reloadBattle(silent = true)
            if (battleState?.active != true) break
        }
    }

    val currentBattle = battleState
    val showSetup = forceSetupView || currentBattle == null || currentBattle.arms.isEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.canvas,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                    contentDescription = null,
                    tint = palette.foreground,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "模型对比 · Best of N",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (currentBattle?.active == true) {
                            "Hub 隔离 Worktree 并行运行中 · ${currentBattle.arms.size} 路"
                        } else {
                            "在独立隔离工作区并行对比多模型方案与代码 Diff"
                        },
                        fontSize = 11.5.sp,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!showSetup && currentBattle?.active != true) {
                    TextButton(onClick = { forceSetupView = true }) {
                        Text("新对比", fontSize = 12.sp, color = palette.foreground)
                    }
                }
                IconButton(
                    onClick = { scope.launch { reloadBattle(silent = false) } },
                    enabled = !refreshing,
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = palette.foreground,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                thickness = 0.75.dp,
                color = palette.hairline,
            )

            errorMsg?.let { err ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = palette.danger.copy(alpha = 0.10f),
                    border = BorderStroke(0.75.dp, palette.danger.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = palette.danger,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = palette.foreground,
                    )
                }
            } else if (showSetup) {
                // ---- Setup Mode ----
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "对比任务提示词",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.secondaryText,
                        )
                        OutlinedTextField(
                            value = promptDraft,
                            onValueChange = { promptDraft = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 96.dp),
                            placeholder = {
                                Text(
                                    "输入希望多个模型分别在独立 Worktree 中实现的任务…",
                                    fontSize = 13.sp,
                                    color = palette.mutedText,
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.foreground,
                                unfocusedBorderColor = palette.hairline,
                                focusedTextColor = palette.foreground,
                                unfocusedTextColor = palette.foreground,
                                cursorColor = palette.foreground,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            maxLines = 6,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "选择参赛模型（2~3 路）",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.secondaryText,
                            )
                            Text(
                                text = "已选 ${selectedModelIds.size}/3",
                                fontSize = 11.5.sp,
                                fontFamily = codeFont,
                                color = palette.mutedText,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            candidateModels.take(18).forEach { model ->
                                val selected = model.id in selectedModelIds
                                Surface(
                                    modifier = Modifier.clickable {
                                        selectedModelIds = when {
                                            selected -> selectedModelIds - model.id
                                            selectedModelIds.size < 3 -> selectedModelIds + model.id
                                            else -> {
                                                Toast.makeText(context, "最多同时对比 3 路模型", Toast.LENGTH_SHORT).show()
                                                selectedModelIds
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) palette.selected else palette.well,
                                    border = BorderStroke(
                                        width = if (selected) 1.dp else 0.75.dp,
                                        color = if (selected) palette.foreground else palette.hairline,
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = palette.foreground,
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                        Text(
                                            text = model.name.ifBlank { model.id },
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                            color = if (selected) palette.foreground else palette.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Worktree isolation strategy
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "工作区隔离策略",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.secondaryText,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "overlay" to Pair("轻量隔离 (Overlay)", "秒级创建，推荐日常对比"),
                                "clone" to Pair("完整克隆 (Clone)", "保留独立 Git 提交历史"),
                            ).forEach { (id, desc) ->
                                val active = cloneStrategy == id
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { cloneStrategy = id },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) palette.selected else palette.well,
                                    border = BorderStroke(
                                        width = if (active) 1.dp else 0.75.dp,
                                        color = if (active) palette.foreground else palette.hairline,
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = desc.first,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (active) palette.foreground else palette.secondaryText,
                                        )
                                        Text(
                                            text = desc.second,
                                            fontSize = 10.5.sp,
                                            color = palette.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (currentBattle != null && currentBattle.arms.isNotEmpty()) {
                        TextButton(
                            onClick = { forceSetupView = false },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("返回上次对比结果", fontSize = 12.sp, color = palette.secondaryText)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        val cleanPrompt = promptDraft.trim()
                        if (cleanPrompt.isEmpty()) {
                            errorMsg = "请先输入对比任务提示词"
                            return@Button
                        }
                        if (selectedModelIds.size < 2) {
                            errorMsg = "请至少选择 2 个模型"
                            return@Button
                        }
                        scope.launch {
                            starting = true
                            errorMsg = null
                            runCatching {
                                store.api.startHubBattle(
                                    creds = creds,
                                    threadId = threadId,
                                    prompt = cleanPrompt,
                                    models = selectedModelIds,
                                    cloneStrategy = cloneStrategy,
                                )
                            }.onSuccess { st ->
                                battleState = st
                                forceSetupView = false
                                selectedArmIndex = 0
                                Toast.makeText(context, "已发起 ${st.arms.size} 路模型并行对比", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                errorMsg = err.message ?: "启动模型对比失败"
                            }
                            starting = false
                        }
                    },
                    enabled = !starting && promptDraft.isNotBlank() && selectedModelIds.size >= 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.foreground,
                        contentColor = palette.canvas,
                    ),
                ) {
                    if (starting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = palette.canvas,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在创建隔离工作区…", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "发起 ${selectedModelIds.size} 路并行对比",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else {
                // ---- Active / Resolved Arena Mode ----
                val battle = currentBattle!!
                val arms = battle.arms
                val safeIdx = selectedArmIndex.coerceIn(0, (arms.size - 1).coerceAtLeast(0))
                val arm = arms[safeIdx]
                val remainingActiveArms = arms.count { !it.eliminated }

                // Prompt summary bar
                if (!battle.prompt.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = palette.well,
                        border = BorderStroke(0.75.dp, palette.hairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = battle.prompt,
                                fontSize = 12.sp,
                                color = palette.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val statusTag = when {
                                battle.active -> "进行中"
                                battle.endType == "WINNER" -> "已合入"
                                battle.endType == "KILL" -> "已终止"
                                else -> battle.endType
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (battle.active) palette.accent.copy(alpha = 0.14f) else palette.selected,
                            ) {
                                Text(
                                    text = statusTag,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (battle.active) palette.accent else palette.secondaryText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Segmented arm switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    arms.forEachIndexed { idx, item ->
                        val isSelected = idx == safeIdx
                        val isWinner = !battle.winningConversationId.isNullOrBlank() &&
                            battle.winningConversationId == item.conversationId
                        Surface(
                            modifier = Modifier.clickable {
                                selectedArmIndex = idx
                                toolsExpanded = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) palette.selected else palette.well,
                            border = BorderStroke(
                                width = if (isSelected) 1.dp else 0.75.dp,
                                color = if (isSelected) palette.foreground else palette.hairline,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                when {
                                    isWinner -> Icon(
                                        imageVector = Icons.Rounded.EmojiEvents,
                                        contentDescription = "胜者",
                                        tint = palette.accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    item.status == "running" -> CircularProgressIndicator(
                                        modifier = Modifier.size(11.dp),
                                        strokeWidth = 1.6.dp,
                                        color = palette.foreground,
                                    )
                                    else -> Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when (item.status) {
                                                    "completed" -> palette.success
                                                    "error" -> palette.danger
                                                    "eliminated" -> palette.mutedText.copy(alpha = 0.45f)
                                                    else -> palette.mutedText
                                                },
                                            ),
                                    )
                                }
                                Text(
                                    text = "${('A' + idx)} · ${shortBattleModelName(item.modelLabel)}",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (item.eliminated) palette.mutedText else palette.foreground,
                                    textDecoration = if (item.eliminated) TextDecoration.LineThrough else null,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.filesChanged > 0) {
                                    Text(
                                        text = "${item.filesChanged}F",
                                        fontSize = 10.5.sp,
                                        fontFamily = codeFont,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                    }
                }

                // Selected Arm Detail
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Arm telemetry header
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = palette.well,
                        border = BorderStroke(0.75.dp, palette.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = arm.modelLabel.ifBlank { arm.model },
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.foreground,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = battleStatusLabel(arm.status),
                                    fontSize = 11.5.sp,
                                    color = when (arm.status) {
                                        "running" -> palette.accent
                                        "completed" -> palette.success
                                        "error" -> palette.danger
                                        else -> palette.mutedText
                                    },
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "耗时 ${formatBattleDuration(arm.durationMs)}",
                                    fontSize = 11.sp,
                                    fontFamily = codeFont,
                                    color = palette.mutedText,
                                )
                                Text(
                                    text = "工具 ${arm.toolCount}",
                                    fontSize = 11.sp,
                                    fontFamily = codeFont,
                                    color = palette.mutedText,
                                )
                                Text(
                                    text = "步骤 ${arm.stepCount}",
                                    fontSize = 11.sp,
                                    fontFamily = codeFont,
                                    color = palette.mutedText,
                                )
                            }
                            arm.error?.takeIf { it.isNotBlank() }?.let { armErr ->
                                Text(
                                    text = armErr,
                                    fontSize = 11.5.sp,
                                    color = palette.danger,
                                )
                            }
                        }
                    }

                    // Worktree Diff Preview Card (reuses HubDiffWebSheet!)
                    if (!arm.armWorkspaceUri.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openDiffArm = arm },
                            shape = RoundedCornerShape(12.dp),
                            color = palette.card,
                            border = BorderStroke(0.75.dp, palette.hairline),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    tint = palette.foreground,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (arm.filesChanged > 0) {
                                            "隔离工作区变更 · ${arm.filesChanged} 个文件"
                                        } else {
                                            "隔离工作区 Diff"
                                        },
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.foreground,
                                    )
                                    Text(
                                        text = "相对主工作区的完整代码差异",
                                        fontSize = 11.sp,
                                        color = palette.mutedText,
                                    )
                                }
                                if (arm.additions > 0 || arm.deletions > 0) {
                                    HubDiffLineCountPill(
                                        additions = arm.additions,
                                        deletions = arm.deletions,
                                        fontSize = 11.5.sp,
                                    )
                                }
                                Text(
                                    text = "审查",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.foreground,
                                )
                            }
                        }
                    }

                    // Collapsible recent tools & thinking
                    if (arm.recentTools.isNotEmpty() || !arm.thinkingText.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.well,
                            border = BorderStroke(0.75.dp, palette.hairline),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { toolsExpanded = !toolsExpanded },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "执行过程（${arm.toolCount} 次工具调用）",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.secondaryText,
                                    )
                                    Icon(
                                        imageVector = if (toolsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = palette.mutedText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                if (toolsExpanded) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    arm.recentTools.forEach { t ->
                                        Row(
                                            modifier = Modifier.padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        when (t.status) {
                                                            "error" -> palette.danger
                                                            "running" -> palette.accent
                                                            else -> palette.success
                                                        },
                                                    ),
                                            )
                                            Text(
                                                text = t.summary.ifBlank { t.toolName },
                                                fontSize = 11.5.sp,
                                                fontFamily = codeFont,
                                                color = palette.secondaryText,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    arm.thinkingText?.takeIf { it.isNotBlank() }?.let { th ->
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = th.take(600),
                                            fontSize = 11.5.sp,
                                            color = palette.mutedText,
                                            lineHeight = 16.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Assistant response body
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = palette.card,
                        border = BorderStroke(0.75.dp, palette.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "模型回复",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.mutedText,
                            )
                            Text(
                                text = arm.assistantText.ifBlank {
                                    if (arm.status == "running") "模型正在隔离工作区思考并执行中…" else "暂无正文输出"
                                },
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = if (arm.assistantText.isBlank()) palette.mutedText else palette.foreground,
                            )
                        }
                    }
                }

                // Bottom Decision Bar (only when battle is active)
                if (battle.active) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        thickness = 0.75.dp,
                        color = palette.hairline,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { confirmKillBattle = true },
                            enabled = !mutating,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.75.dp, palette.hairline),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = null,
                                tint = palette.danger,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("终止", fontSize = 12.sp, color = palette.danger)
                        }
                        OutlinedButton(
                            onClick = {
                                val creds = store.currentCreds() ?: return@OutlinedButton
                                scope.launch {
                                    mutating = true
                                    runCatching {
                                        store.api.eliminateHubBattleArm(creds, threadId, arm.conversationId)
                                    }.onSuccess { updated ->
                                        battleState = updated
                                        Toast.makeText(context, "已淘汰 ${shortBattleModelName(arm.modelLabel)}", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        errorMsg = err.message ?: "淘汰失败"
                                    }
                                    mutating = false
                                }
                            },
                            enabled = !mutating && !arm.eliminated && remainingActiveArms > 1,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.75.dp, palette.hairline),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = palette.secondaryText,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("淘汰", fontSize = 12.sp, color = palette.secondaryText)
                        }
                        Button(
                            onClick = {
                                selectedMergeStrategy = "safe_merge"
                                confirmWinnerArm = arm
                            },
                            enabled = !mutating && !arm.eliminated,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.foreground,
                                contentColor = palette.canvas,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EmojiEvents,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("采纳并合入", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    // Reuse HubDiffWebSheet directly for worktree diff inspection!
    openDiffArm?.let { diffArm ->
        HubDiffWebSheet(
            store = store,
            threadId = threadId,
            request = HubDiffRequest.BattleArmDiff(
                armId = diffArm.conversationId,
                modelLabel = diffArm.modelLabel.ifBlank { diffArm.model },
            ),
            onDismiss = { openDiffArm = null },
        )
    }

    // Confirm merge winner dialog
    confirmWinnerArm?.let { winner ->
        AlertDialog(
            onDismissRequest = { if (!mutating) confirmWinnerArm = null },
            containerColor = palette.card,
            title = {
                Text(
                    text = "采纳 ${shortBattleModelName(winner.modelLabel)}？",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.foreground,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "将把该路模型的对话与工作区改动合回主会话；其余仍在运行的分支将被自动停止并清理。",
                        fontSize = 12.5.sp,
                        color = palette.secondaryText,
                        lineHeight = 18.sp,
                    )
                    listOf(
                        Triple("safe_merge", "安全合并 (Safe Merge)", "默认推荐，有冲突时报错保护主工作区"),
                        Triple("overwrite", "直接覆盖 (Overwrite)", "以该路工作区文件直接覆盖主工作区"),
                        Triple("discard", "仅采纳对话 (Discard)", "保留对话轨迹，不合入文件改动"),
                    ).forEach { (id, title, subtitle) ->
                        val active = selectedMergeStrategy == id
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedMergeStrategy = id },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) palette.selected else palette.well,
                            border = BorderStroke(
                                width = if (active) 1.dp else 0.75.dp,
                                color = if (active) palette.foreground else palette.hairline,
                            ),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Text(
                                    text = title,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.foreground,
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 11.sp,
                                    color = palette.mutedText,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !mutating,
                    onClick = {
                        val creds = store.currentCreds() ?: return@TextButton
                        scope.launch {
                            mutating = true
                            runCatching {
                                store.api.endHubBattle(
                                    creds = creds,
                                    threadId = threadId,
                                    winnerConversationId = winner.conversationId,
                                    endType = "winner",
                                    mergeStrategy = selectedMergeStrategy,
                                    forceStopRunning = true,
                                )
                            }.onSuccess { res ->
                                confirmWinnerArm = null
                                battleState = res.state
                                Toast.makeText(
                                    context,
                                    "已采纳 ${res.winningModelLabel ?: winner.modelLabel} 并完成合入",
                                    Toast.LENGTH_LONG,
                                ).show()
                                store.openThread(threadId)
                            }.onFailure { err ->
                                errorMsg = err.message ?: "合入胜者失败"
                                confirmWinnerArm = null
                            }
                            mutating = false
                        }
                    },
                ) {
                    Text(
                        text = if (mutating) "正在合入…" else "确认采纳",
                        color = palette.foreground,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !mutating,
                    onClick = { confirmWinnerArm = null },
                ) {
                    Text("取消", color = palette.mutedText)
                }
            },
        )
    }

    // Confirm kill battle dialog
    if (confirmKillBattle) {
        AlertDialog(
            onDismissRequest = { if (!mutating) confirmKillBattle = false },
            containerColor = palette.card,
            title = { Text("终止模型对比？", color = palette.foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "将停止全部并行模型并丢弃隔离工作区中的临时改动，主工作区保持不变。",
                    color = palette.secondaryText,
                    fontSize = 12.5.sp,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !mutating,
                    onClick = {
                        val creds = store.currentCreds() ?: return@TextButton
                        scope.launch {
                            mutating = true
                            runCatching {
                                store.api.endHubBattle(
                                    creds = creds,
                                    threadId = threadId,
                                    endType = "kill",
                                    mergeStrategy = "discard",
                                    forceStopRunning = true,
                                )
                            }.onSuccess { res ->
                                confirmKillBattle = false
                                battleState = res.state
                                Toast.makeText(context, "已终止模型对比", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                errorMsg = err.message ?: "终止对比失败"
                                confirmKillBattle = false
                            }
                            mutating = false
                        }
                    },
                ) {
                    Text("确认终止", color = palette.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(enabled = !mutating, onClick = { confirmKillBattle = false }) {
                    Text("取消", color = palette.mutedText)
                }
            },
        )
    }
}

internal fun pickDefaultBattleModels(models: List<ModelDescriptor>): List<String> {
    if (models.size <= 2) return models.map { it.id }
    val first = models.first()
    val firstFamily = first.id.substringBeforeLast('-')
    val distinctSecond = models.firstOrNull {
        it.id != first.id && !it.id.startsWith(firstFamily)
    } ?: models[1]
    return listOf(first.id, distinctSecond.id)
}

internal fun shortBattleModelName(label: String): String =
    label
        .replace(Regex("\\s*\\([^)]*\\)"), "")
        .trim()
        .ifBlank { label }

internal fun battleStatusLabel(status: String): String =
    when (status.lowercase()) {
        "running" -> "运行中"
        "completed" -> "已完成"
        "eliminated" -> "已淘汰"
        "error" -> "出错"
        else -> "等待中"
    }

internal fun formatBattleDuration(ms: Long): String {
    if (ms <= 0L) return "0s"
    val totalSec = ms / 1000L
    return if (totalSec < 60L) "${totalSec}s" else "${totalSec / 60L}m ${totalSec % 60L}s"
}
