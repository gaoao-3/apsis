package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import dev.keycode.app.ui.theme.MotionTokens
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.BuildConfig
import dev.keycode.app.R
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.service.AppUpdateState
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.EditorialNavigationRow
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.ThemePackAvatarOrFallback
import dev.keycode.app.ui.components.ambientCanvas
import dev.keycode.app.ui.theme.LocalActiveThemePack
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.voice.VoiceEngineMode
import kotlinx.coroutines.launch

@Composable
fun SettingsRootScreen(
    store: KeyCodeStore,
    onOpenAppearance: () -> Unit,
    onOpenThemeWorkshop: (() -> Unit)? = null,
    onOpenFonts: () -> Unit = onOpenAppearance,
    onOpenChat: () -> Unit,
    onOpenVoice: () -> Unit = onOpenChat,
    onOpenChannels: () -> Unit,
    onOpenHost: () -> Unit = {},
    onOpenNotifications: () -> Unit,
    onOpenUpdates: () -> Unit = {},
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
    val baseFontLabel = when (prefs.chatFontSize) {
        "small" -> "小"
        "large" -> "大"
        else -> "标准"
    }
    val fontScalePct = kotlin.math.round(prefs.fontSizeScale * 100f).toInt()
    val fontSizeLabel = if (fontScalePct != 100) "$baseFontLabel · $fontScalePct%" else baseFontLabel
    val workspaceLabel = if (prefs.defaultWorkspaceMode == "worktree") "Worktree" else "主目录"
    val voiceEngineLabel = VoiceEngineMode.fromId(prefs.voiceEngine).shortLabel
    val isConnected = state.connectionState == ConnectionState.CONNECTED
    val hostTrailing = when {
        !isConnected -> "未连接"
        state.latencyMs != null -> "${state.latencyMs}ms"
        else -> "在线"
    }
    val notifEnabled = prefs.backgroundNotificationsEnabled && NotificationHelper.hasNotificationPermission(context)
    val updateTrailing = when (val st = appUpdateState) {
        is AppUpdateState.Checking -> "检查中…"
        is AppUpdateState.Available -> "v${st.release.version} 可用"
        is AppUpdateState.Downloading -> "${(st.progress * 100).toInt()}%"
        is AppUpdateState.UpToDate -> "已是最新"
        else -> if (availableRelease != null) "v${availableRelease?.version} 可用" else "v${BuildConfig.VERSION_NAME}"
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
            val roseTint = if (dark) Color(0xFFF472B6) else Color(0xFFDB2777)
            val skyTint = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
            val tealTint = if (dark) Color(0xFF2DD4BF) else Color(0xFF0D9488)
            val coralTint = if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
            val indigoTint = if (dark) Color(0xFF818CF8) else Color(0xFF4F46E5)
            val cyanTint = if (dark) Color(0xFF38BDF8) else Color(0xFF0284C7)
            val amberTint = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
            val emeraldTint = if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
            val badgeAlpha = if (dark) 0.16f else 0.12f

            val activePack = LocalActiveThemePack.current
            val activePackLabel = activePack?.pack?.manifest?.name
                ?.substringBefore(" (")
                ?.substringBefore("（")
                ?.trim()
                ?.ifBlank { null }
            val activeHostName = state.hostname.ifBlank {
                prefs.credentials?.hostname?.ifBlank { null } ?: "开发主机"
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 顶部状态概览条：一眼看到当前外观主题包 + 主机在线延迟，点击直达对应子页
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.card)
                        .border(0.6.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenAppearance)
                            .padding(vertical = 2.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ThemePackAvatarOrFallback(size = 38.dp) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(palette.accentSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                KcIcon(
                                    resId = R.drawable.ic_apsis_mark,
                                    size = 20.dp,
                                    tint = Color.Unspecified,
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activePackLabel ?: "基础${if (dark) "深色" else "浅色"}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(themeModeLabel)
                                    if (activePack != null) {
                                        val iconCnt = activePack.pack.customIconCountFor(isDark = dark)
                                        if (iconCnt > 0) append(" · $iconCnt 图标")
                                    } else {
                                        append(" · 纯色外观")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(0.6.dp)
                            .height(28.dp)
                            .background(palette.separator),
                    )

                    Row(
                        modifier = Modifier
                            .widthIn(max = 148.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isConnected) palette.success.copy(alpha = 0.14f) else palette.cardAlt)
                            .clickable(onClick = onOpenHost)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isConnected) palette.success else palette.mutedText),
                        )
                        Column {
                            Text(
                                text = activeHostName,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = hostTrailing,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isConnected) palette.success else palette.mutedText,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // 组 1: 外观与体验
                SectionCard("外观与体验") {
                    EditorialNavigationRow(
                        icon = Icons.Rounded.Palette,
                        title = "外观与主题",
                        subtitle = "基础深浅、子主题包、界面图标与刷新率",
                        trailingValue = themeModeLabel,
                        iconTint = violetTint,
                        iconContainer = violetTint.copy(alpha = badgeAlpha),
                        onClick = onOpenAppearance,
                    )
                    if (onOpenThemeWorkshop != null) {
                        EditorialHairline(startIndent = 64.dp)
                        EditorialNavigationRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "主题工坊",
                            subtitle = "宿主机主题库、在线订阅源与链接/图种一键导入",
                            trailingValue = "一键导入",
                            iconTint = palette.accent,
                            iconContainer = palette.accentSoft,
                            onClick = onOpenThemeWorkshop,
                        )
                    }
                    EditorialHairline(startIndent = 64.dp)
                    EditorialNavigationRow(
                        icon = Icons.Rounded.TextFields,
                        title = "字体与排版",
                        subtitle = "界面与代码字体、字重与字号",
                        trailingValue = fontSizeLabel,
                        iconTint = roseTint,
                        iconContainer = roseTint.copy(alpha = badgeAlpha),
                        onClick = onOpenFonts,
                    )
                }

                // 组 2: 对话与输入
                SectionCard("对话与输入") {
                    EditorialNavigationRow(
                        icon = Icons.AutoMirrored.Rounded.Chat,
                        title = "对话与工作区",
                        subtitle = "标题总结、思考过程、代码换行与工作区模式",
                        trailingValue = workspaceLabel,
                        iconTint = skyTint,
                        iconContainer = skyTint.copy(alpha = badgeAlpha),
                        onClick = onOpenChat,
                    )
                    EditorialHairline(startIndent = 64.dp)
                    EditorialNavigationRow(
                        icon = Icons.Rounded.Mic,
                        title = "语音输入与转写",
                        subtitle = "离线语音模型库、Whisper 接口与自动发送",
                        trailingValue = voiceEngineLabel,
                        iconTint = tealTint,
                        iconContainer = tealTint.copy(alpha = badgeAlpha),
                        onClick = onOpenVoice,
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

                // 组 3: 引擎与主机
                SectionCard("引擎与主机") {
                    EditorialNavigationRow(
                        icon = Icons.Rounded.Tune,
                        title = "Agent 管理",
                        subtitle = "实例开关、CLI 升级、Pi 插件与模型 API",
                        trailingValue = "${state.channels.size} 个",
                        iconTint = indigoTint,
                        iconContainer = indigoTint.copy(alpha = badgeAlpha),
                        onClick = onOpenChannels,
                    )
                    EditorialHairline(startIndent = 64.dp)
                    EditorialNavigationRow(
                        icon = Icons.Rounded.Dns,
                        title = "主机与隧道",
                        subtitle = "当前主机、Tailscale 隧道、硬件监控与多主机",
                        trailingValue = hostTrailing,
                        iconTint = cyanTint,
                        iconContainer = cyanTint.copy(alpha = badgeAlpha),
                        onClick = onOpenHost,
                    )
                }

                // 组 4: 系统与更新
                SectionCard("系统与更新") {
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
                        icon = Icons.Rounded.SystemUpdate,
                        title = "更新中心",
                        subtitle = if (availableRelease != null) {
                            "发现新版 v${availableRelease?.version} · 含 Daemon 与 Agent CLI"
                        } else {
                            "统一管理客户端 APK、宿主机 Daemon 与 Agent CLI"
                        },
                        trailingValue = updateTrailing,
                        iconTint = emeraldTint,
                        iconContainer = emeraldTint.copy(alpha = badgeAlpha),
                        onClick = onOpenUpdates,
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

internal fun resolveSettingsSectionTitle(section: String): String = when (section) {
    "appearance" -> "外观与主题"
    "fonts" -> "字体与排版"
    "chat" -> "对话与工作区"
    "voice" -> "语音输入与转写"
    "channels" -> "Agent 管理"
    "host" -> "主机与隧道"
    "notifications" -> "通知与流体云实况"
    "updates" -> "更新中心"
    else -> "设置"
}

@Composable
fun SettingsSubPageScreen(
    store: KeyCodeStore,
    section: String,
    onBack: () -> Unit,
    onNavigateToWorktrees: () -> Unit = {},
    onNavigateToSection: ((String) -> Unit)? = null,
    onOpenThemeWorkshop: (() -> Unit)? = null,
    onOpenThread: ((String) -> Unit)? = null,
    onOpenUsage: (() -> Unit)? = null,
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
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }.onFailure {
                android.widget.Toast.makeText(context, "无法打开系统通知设置", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pageTitle = resolveSettingsSectionTitle(section)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientCanvas(palette)
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            KeyCodeHeader(title = pageTitle, onBack = onBack)
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (section) {
                    "appearance" -> AppearanceTab(prefs, scope, store, onOpenThemeWorkshop = onOpenThemeWorkshop)
                    "fonts" -> FontsTab(prefs, scope, store)
                    "chat" -> ChatTab(prefs, scope, store, onNavigateToWorktrees)
                    "voice" -> VoiceSettingsTab(prefs, scope, store)
                    "channels" -> ChannelsTab(state, store)
                    "host" -> HostTabContainer(
                        state = state,
                        store = store,
                        onOpenThread = onOpenThread,
                        onOpenUsage = onOpenUsage,
                        onOpenUpdates = onNavigateToSection?.let { nav -> { nav("updates") } },
                    )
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
                        onToggleHaptic = { scope.launch { store.prefs.setHapticFeedback(it) } },
                        onOpenSystemSettings = openSystemNotificationSettings,
                    )
                    "updates" -> UpdatesCenterTab(state = state, store = store)
                    else -> AppearanceTab(prefs, scope, store, onOpenThemeWorkshop = onOpenThemeWorkshop)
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
    onOpenThemeWorkshop: (() -> Unit)? = null,
    onOpenThread: ((String) -> Unit)? = null,
    onOpenUsage: (() -> Unit)? = null,
) {
    var activeSection by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = activeSection != null) {
        activeSection = null
    }
    AnimatedContent(
        targetState = activeSection,
        modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val enteringSub = targetState != null
                if (enteringSub) {
                    (
                        slideInHorizontally(
                            initialOffsetX = { (it * 0.22f).toInt() },
                            animationSpec = MotionTokens.ColorOsPageSlideSpring,
                        ) + scaleIn(
                            initialScale = 0.955f,
                            animationSpec = MotionTokens.ColorOsPageDepthSpring,
                        ) + fadeIn(MotionTokens.ContentEnterFadeTween)
                    ) togetherWith (
                        slideOutHorizontally(
                            targetOffsetX = { -(it * 0.08f).toInt() },
                            animationSpec = MotionTokens.ColorOsPageSlideSpring,
                        ) + scaleOut(
                            targetScale = 0.935f,
                            animationSpec = MotionTokens.ColorOsPageDepthSpring,
                        ) + fadeOut(MotionTokens.ContentExitFadeTween)
                    )
                } else {
                    (
                        slideInHorizontally(
                            initialOffsetX = { -(it * 0.08f).toInt() },
                            animationSpec = MotionTokens.ColorOsPageSlideSpring,
                        ) + scaleIn(
                            initialScale = 0.935f,
                            animationSpec = MotionTokens.ColorOsPageDepthSpring,
                        ) + fadeIn(MotionTokens.ContentEnterFadeTween)
                    ) togetherWith (
                        slideOutHorizontally(
                            targetOffsetX = { (it * 0.24f).toInt() },
                            animationSpec = MotionTokens.ColorOsPageSlideSpring,
                        ) + scaleOut(
                            targetScale = 0.95f,
                            animationSpec = MotionTokens.ColorOsPageDepthSpring,
                        ) + fadeOut(MotionTokens.ContentExitFadeTween)
                    )
                }
            },
            label = "settings-coloros-subpage",
        ) { current ->
            if (current != null) {
                SettingsSubPageScreen(
                    store = store,
                    section = current,
                    onBack = { activeSection = null },
                    onNavigateToWorktrees = onNavigateToWorktrees,
                    onNavigateToSection = { next -> activeSection = next },
                    onOpenThemeWorkshop = onOpenThemeWorkshop,
                    onOpenThread = onOpenThread,
                    onOpenUsage = onOpenUsage,
                )
            } else {
                SettingsRootScreen(
                    store = store,
                    onOpenAppearance = { activeSection = "appearance" },
                    onOpenThemeWorkshop = onOpenThemeWorkshop,
                    onOpenFonts = { activeSection = "fonts" },
                    onOpenChat = { activeSection = "chat" },
                    onOpenVoice = { activeSection = "voice" },
                    onOpenChannels = { activeSection = "channels" },
                    onOpenHost = { activeSection = "host" },
                    onOpenNotifications = { activeSection = "notifications" },
                    onOpenUpdates = { activeSection = "updates" },
                    onNavigateToWorktrees = onNavigateToWorktrees,
                    onBack = onBack,
                )
            }
        }
}
