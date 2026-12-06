package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.keycode.app.R
import dev.keycode.app.ui.components.KcIcon
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.service.AppUpdateState
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.EditorialNavigationRow
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@Composable
fun SettingsRootScreen(
    store: KeyCodeStore,
    onOpenAppearance: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenNotifications: () -> Unit,
    onNavigateToWorktrees: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by store.state.collectAsState()
    val prefs = state.preferences
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val appUpdateState by store.appUpdater.state.collectAsState()
    val availableRelease by store.appUpdater.availableRelease.collectAsState()

    val themeModeLabel = when (prefs.themeMode) {
        ThemeMode.DARK -> "深色"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.SYSTEM -> "跟随系统"
    }
    val workspaceLabel = if (prefs.defaultWorkspaceMode == "worktree") "Worktree" else "主目录"
    val notifEnabled = prefs.backgroundNotificationsEnabled && NotificationHelper.hasNotificationPermission(context)
    val updateTrailing = when (val st = appUpdateState) {
        is AppUpdateState.Checking -> "检查中…"
        is AppUpdateState.Available -> "v${st.release.version} 可用"
        is AppUpdateState.Downloading -> "${(st.progress * 100).toInt()}%"
        is AppUpdateState.UpToDate -> "已是最新"
        else -> "v${BuildConfig.VERSION_NAME}"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette)
            .then(if (onBack != null) Modifier.navigationBarsPadding() else Modifier),
    ) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        KeyCodeHeader(
            title = "设置",
            scrolled = scrollState.canScrollBackward,
            onBack = onBack,
        )

        val dark = palette.canvas.luminance() < 0.18f
        val violetTint = if (dark) Color(0xFFB794F4) else Color(0xFF7C3AED)
        val skyTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
        val indigoTint = if (dark) Color(0xFF818CF8) else Color(0xFF4F46E5)
        val amberTint = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
        val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
        val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
        val badgeAlpha = if (dark) 0.16f else 0.12f

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SectionCard("外观与阅读") {
                EditorialNavigationRow(
                    icon = Icons.Rounded.Palette,
                    title = "外观、配色与字体",
                    subtitle = "主题、自定义调色盘、OLED 纯黑与高刷",
                    trailingValue = themeModeLabel,
                    iconTint = violetTint,
                    iconContainer = violetTint.copy(alpha = badgeAlpha),
                    onClick = onOpenAppearance,
                )
                EditorialHairline(startIndent = 64.dp)
                EditorialNavigationRow(
                    icon = Icons.Rounded.Chat,
                    title = "对话与工作区",
                    subtitle = "字号、思考过程、权限模式与键盘行为",
                    trailingValue = workspaceLabel,
                    iconTint = skyTint,
                    iconContainer = skyTint.copy(alpha = badgeAlpha),
                    onClick = onOpenChat,
                )
            }

            SectionCard("引擎与提醒") {
                EditorialNavigationRow(
                    icon = Icons.Rounded.Tune,
                    title = "模型渠道与账号",
                    subtitle = "Agent 渠道、Pi 提供商与 Antigravity 额度",
                    trailingValue = "${state.channels.size} 个",
                    iconTint = indigoTint,
                    iconContainer = indigoTint.copy(alpha = badgeAlpha),
                    onClick = onOpenChannels,
                )
                EditorialHairline(startIndent = 64.dp)
                EditorialNavigationRow(
                    icon = Icons.Rounded.Notifications,
                    title = "通知与流体云实况",
                    subtitle = "后台保活、Android 16 实况胶囊与触感反馈",
                    trailingValue = if (notifEnabled) "已开启" else "已关闭",
                    iconTint = amberTint,
                    iconContainer = amberTint.copy(alpha = badgeAlpha),
                    onClick = onOpenNotifications,
                )
                EditorialHairline(startIndent = 64.dp)
                EditorialNavigationRow(
                    icon = Icons.Rounded.AccountTree,
                    title = "Git Worktrees 策略",
                    subtitle = "远端基线跟踪、子模块与分支命名前缀",
                    iconTint = coralTint,
                    iconContainer = coralTint.copy(alpha = badgeAlpha),
                    onClick = onNavigateToWorktrees,
                )
            }

            SectionCard("版本与更新") {
                EditorialNavigationRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "检查客户端更新",
                    subtitle = if (availableRelease != null) {
                        "发现新版本 v${availableRelease?.version}，点击立即升级"
                    } else {
                        "GitHub Releases 应用内直装更新"
                    },
                    trailingValue = updateTrailing,
                    iconTint = emeraldTint,
                    iconContainer = emeraldTint.copy(alpha = badgeAlpha),
                    onClick = {
                        if (availableRelease != null) {
                            store.appUpdater.openDialog()
                        } else {
                            store.appUpdater.checkForUpdates(manual = true)
                        }
                    },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KcIcon(
                    resId = R.drawable.ic_apsis_mark,
                    size = 16.dp,
                    tint = Color.Unspecified,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Apsis v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MODEL}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        }
    }
    }
}

@Composable
fun SettingsSubPageScreen(
    store: KeyCodeStore,
    section: String,
    onBack: () -> Unit,
    onNavigateToWorktrees: () -> Unit = {},
) {
    val state by store.state.collectAsState()
    val prefs = state.preferences
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPerm by remember(state) {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var showGoSettingsDialog by remember { mutableStateOf(false) }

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

    val pageTitle = when (section) {
        "appearance" -> "外观、配色与字体"
        "chat" -> "对话与工作区"
        "channels" -> "模型渠道与账号"
        "notifications" -> "通知与流体云实况"
        else -> "设置"
    }

    Surface(
        color = palette.canvas,
        contentColor = palette.foreground,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        KeyCodeHeader(title = pageTitle, onBack = onBack)
        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                "appearance" -> AppearanceTab(prefs, scope, store)
                "chat" -> ChatTab(prefs, scope, store, onNavigateToWorktrees)
                "channels" -> ChannelsTab(state, store)
                "notifications" -> NotificationsTab(
                    store = store,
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
                else -> AppearanceTab(prefs, scope, store)
            }
        }
    }
    }

    if (showGoSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showGoSettingsDialog = false },
            title = { Text("需要系统通知权限") },
            text = { Text("Android 13+ 需要在系统设置中允许 Apsis 发送通知，才能在后台接收任务完成提醒。") },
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
}

@Composable
fun SettingsScreen(
    store: KeyCodeStore,
    onBack: () -> Unit,
    onNavigateToWorktrees: () -> Unit = {},
) {
    var activeSection by remember { mutableStateOf<String?>(null) }
    val current = activeSection
    if (current != null) {
        SettingsSubPageScreen(
            store = store,
            section = current,
            onBack = { activeSection = null },
            onNavigateToWorktrees = onNavigateToWorktrees,
        )
    } else {
        SettingsRootScreen(
            store = store,
            onOpenAppearance = { activeSection = "appearance" },
            onOpenChat = { activeSection = "chat" },
            onOpenChannels = { activeSection = "channels" },
            onOpenNotifications = { activeSection = "notifications" },
            onNavigateToWorktrees = onNavigateToWorktrees,
            onBack = onBack,
        )
    }
}
