package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private enum class SettingsTab(val title: String, val icon: ImageVector) {
    APPEARANCE("外观", Icons.Rounded.Palette),
    CHAT("对话", Icons.Rounded.Chat),
    NOTIFICATIONS("通知", Icons.Rounded.Notifications),
    HOST("主机", Icons.Rounded.Dns),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    store: KeyCodeStore,
    onBack: () -> Unit,
    onNavigateToWorktrees: () -> Unit = {},
) {
    val state by store.state.collectAsState()
    val prefs = state.preferences
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current

    var showUsageSheet by remember { mutableStateOf(false) }
    var hasPerm by remember(state) {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var showGoSettingsDialog by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState { SettingsTab.entries.size }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
        store.onPermissionStatusChanged()
        if (granted) {
            scope.launch { store.prefs.setBackgroundNotifications(true) }
        } else {
            showGoSettingsDialog = true
        }
    }

    val openSystemNotificationSettings: () -> Unit = {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            context.startActivity(fallback)
        }
    }

    Scaffold(
        topBar = {
            Column {
                KeyCodeHeader(title = "设置", onBack = onBack)

                // Segmented Tab Capsule Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardAlt.copy(alpha = 0.55f))
                        .border(1.dp, palette.separator.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsTab.entries.forEachIndexed { index, tab ->
                        val selected = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) palette.chrome else Color.Transparent)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    tint = if (selected) palette.accent else palette.mutedText,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) palette.foreground else palette.mutedText,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) { page ->
            when (SettingsTab.entries[page]) {
                SettingsTab.APPEARANCE -> {
                    AppearanceTab(prefs, scope, store)
                }
                SettingsTab.CHAT -> {
                    ChatTab(prefs, scope, store, onNavigateToWorktrees)
                }
                SettingsTab.NOTIFICATIONS -> {
                    NotificationsTab(
                        prefs = prefs,
                        hasPerm = hasPerm,
                        onToggleMaster = { next ->
                            if (!next) {
                                scope.launch { store.prefs.setBackgroundNotifications(false) }
                            } else if (!hasPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                scope.launch { store.prefs.setBackgroundNotifications(true) }
                            }
                        },
                        onToggleNotifyComplete = { scope.launch { store.prefs.setNotifyOnComplete(it) } },
                        onToggleNotifyError = { scope.launch { store.prefs.setNotifyOnError(it) } },
                        onToggleNotifyApproval = { scope.launch { store.prefs.setNotifyOnApproval(it) } },
                        onToggleNotifySound = { scope.launch { store.prefs.setNotifySound(it) } },
                        onToggleNotifyVibration = { scope.launch { store.prefs.setNotifyVibration(it) } },
                        onToggleHaptic = { scope.launch { store.prefs.setHapticFeedback(it) } },
                        onOpenSystemSettings = openSystemNotificationSettings,
                    )
                }
                SettingsTab.HOST -> {
                    HostTab(
                        state = state,
                        store = store,
                        onOpenUsage = { showUsageSheet = true },
                        onDisconnectClick = { showDisconnectDialog = true },
                    )
                }
            }
        }
    }

    if (showUsageSheet) {
        UsageQuerySheet(
            threads = state.threads,
            archivedThreads = state.archivedThreads,
            activeContextStats = state.activeThreadDetail?.contextStats,
            hostname = state.hostname.ifBlank { "hina-SER" },
            latencyMs = state.latencyMs,
            onOpenThread = { showUsageSheet = false },
            onRefresh = { scope.launch { store.refreshBootstrap() } },
            onSelectDays = { days -> store.fetchUsageStats(days) },
            usageStats = state.usageStats,
            onDismiss = { showUsageSheet = false },
        )
    }

    if (showGoSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showGoSettingsDialog = false },
            title = { Text("需要系统通知权限") },
            text = { Text("Android 13+ 需要在系统设置中允许 KeyCode 发送通知，才能在后台接收任务完成提醒。") },
            confirmButton = {
                Button(
                    onClick = {
                        showGoSettingsDialog = false
                        openSystemNotificationSettings()
                    },
                ) {
                    Text("前往设置")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoSettingsDialog = false }) {
                    Text("稍后")
                }
            },
        )
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text("断开并清除配对？") },
            text = { Text("清除后将退出当前工作区并返回配对页，下次连接需重新扫码或输入配对码。") },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        scope.launch { store.disconnect() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("确认断开")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun AppearanceTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: 主题与配色 (Color scheme & Themes matching 120168.jpg)
        SectionCard("主题与配色") {
            dev.keycode.app.ui.components.ThemePresetSettings(
                preferences = prefs,
                onModeChange = { mode -> scope.launch { store.prefs.setThemeMode(mode) } },
                onPresetChange = { preset -> scope.launch { store.prefs.setThemePreset(preset) } },
                onDynamicChange = { enabled -> scope.launch { store.prefs.setDynamicColors(enabled) } },
            )
        }

        // Section 2: Text (matching 120168.jpg)
        SectionCard("文本排版 (Text)") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Preview Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .padding(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "The quick brown fox jumps over the lazy dog.",
                            style = when (prefs.chatFontSize) {
                                "small" -> MaterialTheme.typography.bodySmall
                                "large" -> MaterialTheme.typography.bodyLarge
                                else -> MaterialTheme.typography.bodyMedium
                            }.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                        )
                        Text(
                            text = "Messages, labels, and headings scale with this size.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }

                // Text size dots
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("文本字号大小", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("small" to "小", "medium" to "标准", "large" to "大").forEach { (key, label) ->
                            FilterChip(
                                selected = prefs.chatFontSize == key,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setChatFontSize(key) }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Render math switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("渲染数学公式 (Render math)", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text("使用 KaTeX 离线排版数学公式与矩阵", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    Switch(
                        checked = prefs.renderMath,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setRenderMath(it) }
                        },
                    )
                }
            }
        }

        // Section 3: Code & Diffs (matching 120168.jpg)
        SectionCard("代码与差异 (Code & Diffs)") {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Code preview
                // Code preview with active wrapCode reflection
                val codeScrollState = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chrome)
                        .then(if (prefs.codeBlockWrap) Modifier else Modifier.horizontalScroll(codeScrollState))
                        .padding(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "1  const clientProfile = await api.users.fetchFullUserProfileWithPreferences(userId, tenantId);",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 18.sp,
                            ),
                            color = palette.accent,
                            softWrap = prefs.codeBlockWrap,
                        )
                        Text(
                            text = if (prefs.codeBlockWrap) "↳ [当前状态：已自动折行显示]" else "↳ [当前状态：不换行，横向滑动查看 ➔]",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("代码自动换行 (Word break)", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                        Text("代码与差异过长时自动换行，关闭则横向平滑滚动", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    Switch(
                        checked = prefs.codeBlockWrap,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setCodeBlockWrap(it) }
                        },
                    )
                }
            }
        }

        // Section 4: Tool calls in chat (matching 120168.jpg)
        SectionCard("工具调用显示 (Tool calls)") {
            val toolModes = listOf(
                Pair(ToolDisplayMode.ALL, "全部展示"),
                Pair(ToolDisplayMode.HIDE_SUCCESS, "隐藏成功调用"),
                Pair(ToolDisplayMode.MINIMAL, "极简折叠"),
                Pair(ToolDisplayMode.ZEN, "禅模式 (Zen)"),
            )
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                toolModes.forEachIndexed { index, (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (prefs.toolDisplayMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = palette.foreground,
                        )
                        RadioButton(
                            selected = prefs.toolDisplayMode == mode,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.setToolDisplayMode(mode) }
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                        )
                    }
                    if (index < toolModes.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }
            }
        }
        Text(
            text = "隐藏智能体执行的命令、编辑和搜索过程。「隐藏成功」仅保留报错，「禅模式」仅展示最终回答。审批请求与错误信息始终正常显示。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun ChatTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
    onNavigateToWorktrees: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("对话与文本排版") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("对话字体大小", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("small" to "小 (13.5sp)", "medium" to "标准 (15sp)", "large" to "大 (17sp)").forEach { (sizeKey, label) ->
                        FilterChip(
                            selected = prefs.chatFontSize == sizeKey,
                            onClick = { scope.launch { store.prefs.setChatFontSize(sizeKey) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            ListItem(
                headlineContent = { Text("显示模型思考过程") },
                supportingContent = { Text("展示可折叠的 Reasoning 深度思考块") },
                trailingContent = {
                    Switch(
                        checked = prefs.showThinking,
                        onCheckedChange = { scope.launch { store.prefs.setShowThinking(it) } },
                    )
                },
            )

            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("工具调用显示模式", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ToolDisplayMode.ALL to "全部展示",
                        ToolDisplayMode.HIDE_SUCCESS to "仅报错",
                        ToolDisplayMode.MINIMAL to "极简折叠",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.toolDisplayMode == mode,
                            onClick = { scope.launch { store.prefs.setToolDisplayMode(mode) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            ListItem(
                headlineContent = { Text("代码块自动换行") },
                supportingContent = { Text("关闭则保持横向滚动查看完整代码") },
                trailingContent = {
                    Switch(
                        checked = prefs.codeBlockWrap,
                        onCheckedChange = { scope.launch { store.prefs.setCodeBlockWrap(it) } },
                    )
                },
            )

            ListItem(
                headlineContent = { Text("生成时保持屏幕常亮") },
                supportingContent = { Text("模型流式输出过程中防止手机自动熄屏") },
                trailingContent = {
                    Switch(
                        checked = prefs.keepScreenOnWhileStreaming,
                        onCheckedChange = { scope.launch { store.prefs.setKeepScreenOnWhileStreaming(it) } },
                    )
                },
            )
        }
        SectionCard("默认工作区模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 当前工作目录
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("当前工作目录", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("直接在现有工作区目录中启动新会话。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "root",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 新建 Worktree
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("新建 Worktree", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("为每个新会话分配独立的 Git Worktree 检出目录。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "worktree",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNavigateToWorktrees()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Worktrees 高级设置",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                        Text(
                            text = "远端基线跟踪、子模块策略、分支命名前缀规范",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.accent,
                    )
                }
            }
        }

        SectionCard("默认权限模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 完全访问
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("完全访问", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("允许直接执行命令与文件编辑，不再逐项询问。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "full-access",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 需要确认
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("需要确认", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("执行命令和文件改动前会先请求确认。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "approval-required",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }

        SectionCard("回复流式输出") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 流式显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("按完成段落流式显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("每完成一个段落或代码块即立刻渲染出来。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "stream",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 回合完成后显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("回合完成后显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("等待智能体完整生成后再展示回复。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "complete",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        SectionCard("键盘") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = "回车键行为",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                )

                // Option 1: 发送消息
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "发送消息",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 直接发送消息，Shift+Return 换行。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "send",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 换行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "换行",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 换行，Ctrl+Return 发送消息。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "newline",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        Text(
            text = "Applies to the composer when a hardware keyboard is connected.\n连接外接物理键盘时生效，软键盘始终保持换行。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
        )
        SectionCard("自动归结") {
            ListItem(
                headlineContent = { Text("长期不活跃自动归结") },
                supportingContent = { Text("会话闲置达到设定天数后自动移至已归档列表") },
                trailingContent = {
                    Switch(
                        checked = prefs.autoArchiveInactive,
                        onCheckedChange = { scope.launch { store.prefs.setAutoArchiveInactive(it) } },
                    )
                },
            )

            if (prefs.autoArchiveInactive) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "不活跃天数 (Inactive days)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.foreground,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays - 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("-", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }

                        Text(
                            text = "${prefs.inactiveDays}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            modifier = Modifier.width(28.dp),
                            textAlign = TextAlign.Center,
                        )

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays + 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationsTab(
    prefs: dev.keycode.app.data.AppPreferences,
    hasPerm: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    onToggleNotifyComplete: (Boolean) -> Unit,
    onToggleNotifyError: (Boolean) -> Unit,
    onToggleNotifyApproval: (Boolean) -> Unit,
    onToggleNotifySound: (Boolean) -> Unit,
    onToggleNotifyVibration: (Boolean) -> Unit,
    onToggleHaptic: (Boolean) -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val effectiveChecked = prefs.backgroundNotificationsEnabled && hasPerm

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("后台提醒与保活") {
            ListItem(
                headlineContent = { Text("后台本地通知") },
                supportingContent = {
                    Text(
                        if (!hasPerm) {
                            "尚未授予系统通知权限，开启开关以申请授权。"
                        } else if (effectiveChecked) {
                            "已通过前台保活服务维持长连接，任务完成或等待确认时提醒。"
                        } else {
                            "已暂停后台连接保活与本机提醒。"
                        },
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Notifications, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = effectiveChecked,
                        onCheckedChange = onToggleMaster,
                    )
                },
            )

            if (effectiveChecked) {
                ListItem(
                    headlineContent = { Text("任务完成提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnComplete, onCheckedChange = onToggleNotifyComplete) },
                )
                ListItem(
                    headlineContent = { Text("执行异常提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnError, onCheckedChange = onToggleNotifyError) },
                )
                ListItem(
                    headlineContent = { Text("等待审批提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnApproval, onCheckedChange = onToggleNotifyApproval) },
                )
                ListItem(
                    headlineContent = { Text("提示音效") },
                    trailingContent = { Switch(checked = prefs.notifySound, onCheckedChange = onToggleNotifySound) },
                )
                ListItem(
                    headlineContent = { Text("系统振动") },
                    trailingContent = { Switch(checked = prefs.notifyVibration, onCheckedChange = onToggleNotifyVibration) },
                )
            }

            ListItem(
                headlineContent = { Text("系统通知渠道设置") },
                supportingContent = { Text(if (hasPerm) "已授权 · 点击前往系统调整提示音与横幅" else "未授权 · 点击前往系统手动开启") },
                modifier = Modifier.clickable(onClick = onOpenSystemSettings),
            )
        }

        SectionCard("触感反馈") {
            ListItem(
                headlineContent = { Text("线性微触觉反馈") },
                supportingContent = { Text("发送消息、按键点击、指令补全时的触感段落感") },
                trailingContent = {
                    Switch(
                        checked = prefs.hapticFeedbackEnabled,
                        onCheckedChange = onToggleHaptic,
                    )
                },
            )
        }
    }
}

@Composable
private fun HostTab(
    state: dev.keycode.app.data.KeyCodeUiState,
    store: KeyCodeStore,
    onOpenUsage: () -> Unit,
    onDisconnectClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val creds = state.preferences.credentials
    val latency = state.latencyMs
    val isConnected = state.connectionState == ConnectionState.CONNECTED
    val status = state.hostStatus
    val dotColor = when {
        !isConnected -> palette.danger
        latency == null -> palette.mutedText
        latency < 80L -> palette.success
        latency < 250L -> palette.warning
        else -> palette.danger
    }

    var showAddHostDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: 当前活跃主机状态与操作
        SectionCard("当前活跃主机") {
            ListItem(
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusDot(dotColor)
                        Text(
                            text = creds?.hostname?.let { it.ifBlank { "开发主机" } } ?: "未配对",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                        )
                        if (isConnected && latency != null) {
                            Text(
                                text = "${latency}ms",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = dotColor,
                            )
                        }
                    }
                },
                supportingContent = {
                    Text(
                        text = creds?.baseUrl ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                },
                trailingContent = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                store.triggerManualPing()
                                Toast.makeText(context, "正在测试 RTT 延迟…", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.chrome),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("测速", style = MaterialTheme.typography.labelMedium, color = palette.foreground)
                        }
                    }
                },
            )

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            ListItem(
                headlineContent = { Text("用量查询仪表盘") },
                supportingContent = { Text("查看全局 Token 消耗、缓存节省率与会话排行") },
                leadingContent = { Icon(Icons.Rounded.Analytics, contentDescription = null, tint = palette.accent) },
                trailingContent = { Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.mutedText) },
                modifier = Modifier.clickable(onClick = onOpenUsage),
            )
        }

        // Section 2: 主机系统硬件规格与监控
        if (status != null) {
            SectionCard("主机硬件与系统监控") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HostSpecRow("系统内核", "${status.platform} · ${status.release} (${status.arch})")
                    HostSpecRow("CPU 处理器", "${status.cpuCount} 核心 · ${status.cpuModel}")
                    val usedMb = status.memory.usedBytes / (1024 * 1024)
                    val totalMb = status.memory.totalBytes / (1024 * 1024)
                    val memPercent = if (totalMb > 0) (usedMb * 100 / totalMb).toInt() else 0
                    HostSpecRow("系统物理内存", "${usedMb / 1024}GB / ${totalMb / 1024}GB ($memPercent%)")
                    val rssMb = status.memory.processRssBytes / (1024 * 1024)
                    HostSpecRow("守护进程占用", "Node ${status.nodeVersion} · ${rssMb}MB RSS")
                    val sysHours = status.systemUptimeSeconds / 3600
                    val daemonHours = status.daemonUptimeSeconds / 3600
                    HostSpecRow("运行时长", "系统已运行 ${sysHours}小时 · 守护进程已运行 ${daemonHours}小时")
                    HostSpecRow("会话与项目数", "${status.threadsCount} 个活跃会话 · ${status.projectsCount} 个项目")

                    if (status.advertiseUrls.isNotEmpty()) {
                        Text("可用网络访问入口:", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            status.advertiseUrls.take(3).forEach { url ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("URL", url))
                                        Toast.makeText(context, "已复制地址", Toast.LENGTH_SHORT).show()
                                    },
                                    label = { Text(url.removePrefix("http://"), style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 3: 已保存主机列表与多主机切换 (Multi-Host Switcher)
        SectionCard("已配对主机列表 (${state.preferences.savedHosts.size})") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                state.preferences.savedHosts.forEachIndexed { index, host ->
                    val isCurrent = host.environmentId == creds?.environmentId || host.baseUrl == creds?.baseUrl
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!isCurrent) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        store.prefs.switchHost(host)
                                        Toast.makeText(context, "已切换到主机 ${host.hostname}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = host.hostname.ifBlank { "开发主机" },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.success.copy(alpha = 0.15f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text("当前使用", style = MaterialTheme.typography.labelSmall, color = palette.success)
                                    }
                                }
                            }
                            Text(
                                text = host.baseUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }

                        if (!isCurrent) {
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        store.prefs.removeHost(host.environmentId)
                                        Toast.makeText(context, "已移除主机", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            ) {
                                Text("移除", style = MaterialTheme.typography.labelMedium, color = palette.danger)
                            }
                        }
                    }
                    if (index < state.preferences.savedHosts.lastIndex) {
                        HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAddHostDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("添加 / 配对新主机…", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.accent)
                }
            }
        }

        // Section 4: 断开配对操作
        SectionCard("危险操作") {
            OutlinedButton(
                onClick = onDisconnectClick,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Rounded.LinkOff, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("断开并清除当前配对")
            }
        }

        SectionCard("关于 KeyCode") {
            ListItem(
                headlineContent = { Text("版本") },
                trailingContent = { Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium) },
            )
            ListItem(
                headlineContent = { Text("构建环境") },
                trailingContent = { Text(if (BuildConfig.DEBUG) "Debug 开发版" else "Release 旗舰高刷版", style = MaterialTheme.typography.bodyMedium) },
            )
            ListItem(
                headlineContent = { Text("设备引擎") },
                supportingContent = { Text("${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT})") },
            )
        }
    }

    if (showAddHostDialog) {
        AddHostDialog(
            store = store,
            onDismiss = { showAddHostDialog = false },
        )
    }
    }

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt.copy(alpha = 0.50f))
            .border(1.dp, palette.separator.copy(alpha = 0.55f), shape),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.mutedText,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun HostSpecRow(label: String, value: String) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
    }
}

@Composable
private fun AddHostDialog(
    store: KeyCodeStore,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var url by remember { mutableStateOf("http://192.168.1.141:3888") }
    var code by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配对新主机") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("输入新主机的访问地址与 30 分钟配对码：", style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("主机地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase() },
                    label = { Text("12 位配对码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanUrl = url.trim().trimEnd('/')
                    val cleanCode = code.trim().uppercase()
                    if (cleanUrl.isBlank() || cleanCode.isBlank()) return@Button
                    loading = true
                    scope.launch {
                        runCatching {
                            val res = store.api.exchangePair(cleanUrl, cleanCode, "Pixel 9 Pro")
                            val creds = dev.keycode.app.data.ConnectionCredentials(
                                baseUrl = cleanUrl,
                                accessToken = res.accessToken,
                                environmentId = res.environmentId,
                                hostname = res.hostname,
                            )
                            store.prefs.saveCredentials(creds)
                            Toast.makeText(context, "配对新主机成功并已切换", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.onFailure { err ->
                            loading = false
                            Toast.makeText(context, err.message ?: "配对失败", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                enabled = !loading,
            ) {
                Text(if (loading) "配对中…" else "确认配对")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
