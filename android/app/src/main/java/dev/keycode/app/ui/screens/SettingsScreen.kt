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
import androidx.compose.material.icons.rounded.Tune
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
    CHANNELS("渠道", Icons.Rounded.Tune),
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
                                    maxLines = 1,
                                    softWrap = false,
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
                SettingsTab.CHANNELS -> {
                    ChannelsTab(state, store)
                }
                SettingsTab.NOTIFICATIONS -> {
                    NotificationsTab(
                        prefs = prefs,
                        hasPerm = hasPerm,
                        canPostPromoted = store.fluidCloud.canPostPromoted(),
                        onToggleMaster = { next ->
                            if (!next) {
                                scope.launch { store.prefs.setBackgroundNotifications(false) }
                            } else if (!hasPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                scope.launch { store.prefs.setBackgroundNotifications(true) }
                            }
                        },
                        onToggleLiveUpdates = { scope.launch { store.prefs.setLiveUpdatesEnabled(it) } },
                        onToggleLiveUpdatesDetails = { scope.launch { store.prefs.setLiveUpdatesShowDetails(it) } },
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
            agyAccounts = state.agyAccounts,
            agyQuotaRefreshingAll = state.agyQuotaRefreshingAll,
            agyQuotaRefreshingIds = state.agyQuotaRefreshingIds,
            onLoadAgyQuotas = { scope.launch { store.loadAgyQuotas(force = false) } },
            onRefreshAgyQuotasAll = { scope.launch { store.loadAgyQuotas(force = true) } },
            onRefreshAgyQuotaAccount = { accountId ->
                scope.launch { store.loadAgyQuotas(accountId = accountId, force = true) }
            },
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
