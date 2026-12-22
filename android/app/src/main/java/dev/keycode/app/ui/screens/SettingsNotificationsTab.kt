package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import dev.keycode.app.data.KeepAliveMode
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.service.AgentKeepAliveService
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.EditorialSegmentedControl
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun NotificationsTab(
    store: KeyCodeStore,
    prefs: dev.keycode.app.data.AppPreferences,
    hasPerm: Boolean,
    canPostPromoted: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    onToggleLiveUpdates: (Boolean) -> Unit,
    onToggleLiveUpdatesDetails: (Boolean) -> Unit,
    onToggleNotifyComplete: (Boolean) -> Unit,
    onToggleNotifyError: (Boolean) -> Unit,
    onToggleNotifyApproval: (Boolean) -> Unit,
    onToggleNotifySound: (Boolean) -> Unit,
    onToggleHaptic: (Boolean) -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val state by store.state.collectAsState()
    val context = LocalContext.current
    val palette = LocalKeyCodePalette.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val effectiveChecked = prefs.backgroundNotificationsEnabled && hasPerm
    val listItemColors = editorialListItemColors()
    var showServiceAccountDialog by remember { mutableStateOf(false) }
    var serviceAccountDraft by remember { mutableStateOf("") }
    var fcmBusy by remember { mutableStateOf(false) }
    var channelRefreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                channelRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.connectionState) {
        if (state.connectionState == ConnectionState.CONNECTED) {
            store.refreshPushStatus()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        SectionCard("后台提醒与保活") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("后台本地通知") },
                supportingContent = {
                    Text(
                        if (!hasPerm) {
                            "尚未授予系统通知权限，开启开关以申请授权。"
                        } else if (effectiveChecked) {
                            when (prefs.keepAliveMode) {
                                KeepAliveMode.FCM_ONLY -> "已启用后台提醒，当前仅通过 FCM 离线推送唤醒，不挂前台服务。"
                                KeepAliveMode.ALWAYS -> "已通过常驻前台保活服务维持长连接，任务完成或等待确认时提醒。"
                                KeepAliveMode.SMART -> "已启用后台提醒，按当前网络与 FCM 状态智能调度保活与推送。"
                            }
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
                val modes = remember { listOf(KeepAliveMode.SMART, KeepAliveMode.ALWAYS, KeepAliveMode.FCM_ONLY) }
                val modeLabels = remember { listOf("智能双轨", "常驻保活", "仅 FCM") }
                val selectedModeIdx = modes.indexOf(prefs.keepAliveMode).coerceAtLeast(0)
                val fcmReady = state.fcmConfiguredInApp && !state.fcmToken.isNullOrBlank() && state.pushStatus?.configured == true && state.pushStatus?.hasCurrentDeviceToken == true
                val serviceAlive = remember(channelRefreshTick, prefs.keepAliveMode, fcmReady, state.threads) {
                    AgentKeepAliveService.isServiceRunning()
                }
                val modeHint = when (prefs.keepAliveMode) {
                    KeepAliveMode.SMART -> if (fcmReady) {
                        "FCM 已就绪：闲时自动退出前台保活（零耗电），任务运行期复用流体云实况保活"
                    } else {
                        "尚未拿到 FCM 令牌：已自动启用轻量前台保活服务（切网秒重连 + 漏消息补拉）"
                    }
                    KeepAliveMode.ALWAYS ->
                        "不依赖 Google 服务：始终通过轻量前台服务保活长连接（当前${if (serviceAlive) "运行中" else "待启动"}）"
                    KeepAliveMode.FCM_ONLY ->
                        "不挂前台服务，完全由 FCM 离线推送唤醒（需保持手机可连通 Google）"
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "后台推送保活策略",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    EditorialSegmentedControl(
                        items = modeLabels,
                        selectedIndex = selectedModeIdx,
                        onSelect = { idx -> store.setKeepAliveMode(modes[idx]) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = modeHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }

                val ignoringBattery = remember(channelRefreshTick) {
                    runCatching {
                        context.getSystemService(PowerManager::class.java)
                            ?.isIgnoringBatteryOptimizations(context.packageName) == true
                    }.getOrDefault(false)
                }
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("电池优化白名单") },
                    supportingContent = {
                        Text(
                            if (ignoringBattery) {
                                "已设为「不受限制」，锁屏与休眠时轻量保活不易被系统中断"
                            } else {
                                "当前受系统省电限制 · 点击前往系统将 Apsis 设为「不受限制」以防后台断连"
                            },
                        )
                    },
                    trailingContent = {
                        Text(
                            text = if (ignoringBattery) "已放行" else "去设置",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (ignoringBattery) palette.success else palette.accent,
                        )
                    },
                    modifier = Modifier.clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        }.onFailure { onOpenSystemSettings() }
                    },
                )

                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("任务完成提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnComplete, onCheckedChange = onToggleNotifyComplete) },
                )
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("执行异常提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnError, onCheckedChange = onToggleNotifyError) },
                )
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("等待审批提醒") },
                    trailingContent = { Switch(checked = prefs.notifyOnApproval, onCheckedChange = onToggleNotifyApproval) },
                )
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("提醒声音与振动") },
                    supportingContent = { Text("关闭后本机提醒将静默送达（无响铃与振动）；分渠道铃声或单独开关振动请在下方系统渠道调整") },
                    trailingContent = { Switch(checked = prefs.notifySound, onCheckedChange = onToggleNotifySound) },
                )
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("通知与实况卡展示任务详情") },
                    supportingContent = { Text("关闭后锁屏通知与流体云仅显示脱敏的待审批/运行数量，保护对话与代码隐私") },
                    trailingContent = {
                        Switch(
                            checked = prefs.liveUpdatesShowDetails,
                            onCheckedChange = onToggleLiveUpdatesDetails,
                        )
                    },
                )
            }

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("系统通知分组设置") },
                supportingContent = { Text(if (hasPerm) "已按「智能体提醒 / 实时状态与保活」分渠道 · 点击调整各渠道铃声与横幅" else "未授权 · 点击前往系统手动开启") },
                modifier = Modifier.clickable(onClick = onOpenSystemSettings),
            )
            if (hasPerm) {
                val channelDefs = remember {
                    listOf(
                        NotificationHelper.CHANNEL_ALERT_APPROVAL to "等待审批",
                        NotificationHelper.CHANNEL_ALERT_FAILED to "执行异常",
                        NotificationHelper.CHANNEL_ALERT_COMPLETED to "任务完成",
                        NotificationHelper.CHANNEL_ALERT_SYSTEM to "测试系统",
                        dev.keycode.app.service.FluidCloudLiveUpdates.CHANNEL_LIVE_ISLAND to "流体云实况",
                        NotificationHelper.CHANNEL_CONNECTION to "后台保活",
                    )
                }
                val channelStatuses = remember(channelRefreshTick, hasPerm) {
                    NotificationHelper.ensureChannels(context)
                    store.fluidCloud.ensureChannel()
                    channelDefs.map { (cid, label) ->
                        val (statusLabel, isBlocked) = NotificationHelper.readChannelStatus(context, cid)
                        Triple(cid, label, statusLabel to isBlocked)
                    }
                }
                val blockedLabels = channelStatuses
                    .filter { it.third.second }
                    .map { it.second }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    channelStatuses.forEach { (channelId, label, statusPair) ->
                        val (statusLabel, isBlocked) = statusPair
                        FilterChip(
                            selected = isBlocked,
                            onClick = {
                                NotificationHelper.ensureChannels(context)
                                store.fluidCloud.ensureChannel()
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }.onFailure { onOpenSystemSettings() }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = palette.cardAlt,
                                labelColor = palette.foreground,
                                selectedContainerColor = palette.dangerSoft,
                                selectedLabelColor = palette.danger,
                            ),
                            label = { Text("$label · $statusLabel") },
                        )
                    }
                }
                if (blockedLabels.isNotEmpty()) {
                    Text(
                        text = "系统已静音/关闭：${blockedLabels.joinToString("、")}，点击上方标签可直接恢复。",
                        color = palette.danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                    )
                }
            }
        }

        SectionCard("FCM 离线推送（Firebase）") {
            val push = state.pushStatus
            val tokenSuffix = state.fcmToken?.takeLast(8)
            val clientSummary = when {
                !state.fcmConfiguredInApp -> "当前 APK 未内置 google-services.json（打包前放入 android/app/ 或在 GitHub Secrets 配置 GOOGLE_SERVICES_JSON_B64）"
                tokenSuffix != null -> "已获取 FCM 令牌（…$tokenSuffix）${if (push?.hasCurrentDeviceToken == true) " · 已同步到宿主机" else " · 同步中"}"
                else -> "已内置 Firebase 配置，正在向 Google 获取设备令牌…"
            }
            val hostSummary = when {
                push == null -> "未连接宿主机或尚未查询状态"
                push.configured -> "已配置 Firebase 项目 ${push.projectId} · 已登记 ${push.registeredDevices} 台设备" +
                    (push.lastError?.let { "\n最近异常：$it" } ?: "")
                else -> "待配置服务账号 JSON（可点右侧直接粘贴，或在宿主机放入 ~/.keycode/fcm-service-account.json）"
            }

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("手机端 FCM 令牌") },
                supportingContent = { Text(clientSummary) },
                trailingContent = {
                    TextButton(
                        enabled = !fcmBusy,
                        onClick = {
                            scope.launch {
                                fcmBusy = true
                                store.refreshPushStatus().onFailure {
                                    Toast.makeText(context, it.message ?: "刷新失败", Toast.LENGTH_SHORT).show()
                                }
                                fcmBusy = false
                            }
                        },
                    ) {
                        Text("刷新")
                    }
                },
            )
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("宿主机推送服务账号") },
                supportingContent = { Text(hostSummary) },
                trailingContent = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = !fcmBusy,
                            onClick = {
                                serviceAccountDraft = ""
                                showServiceAccountDialog = true
                            },
                        ) {
                            Text(if (push?.configured == true) "更换" else "配置")
                        }
                        if (push?.configured == true) {
                            TextButton(
                                enabled = !fcmBusy,
                                onClick = {
                                    scope.launch {
                                        fcmBusy = true
                                        store.removeFcmServiceAccount()
                                            .onSuccess { Toast.makeText(context, "已移除服务账号", Toast.LENGTH_SHORT).show() }
                                            .onFailure { Toast.makeText(context, it.message ?: "移除失败", Toast.LENGTH_SHORT).show() }
                                        fcmBusy = false
                                    }
                                },
                            ) {
                                Text("移除")
                            }
                        }
                    }
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    enabled = !fcmBusy && push?.configured == true && (push.registeredDevices > 0 || !state.fcmToken.isNullOrBlank()),
                    onClick = {
                        scope.launch {
                            fcmBusy = true
                            store.sendTestPush()
                                .onSuccess { res ->
                                    val msg = if (res.ok) "已发送测试推送（送达 ${res.delivered}/${res.attempted}）" else (res.error ?: "推送失败")
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "测试推送失败", Toast.LENGTH_LONG).show()
                                }
                            fcmBusy = false
                        }
                    },
                    shape = CircleShape,
                ) {
                    Text(if (fcmBusy) "处理中…" else "发送 FCM 测试推送")
                }
            }
        }

        SectionCard("流体云与实况通知") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("状态栏实时胶囊与锁屏实况卡") },
                supportingContent = {
                    val statusHint = when {
                        Build.VERSION.SDK_INT < 36 -> "当前系统低于 Android 16，将自动退化为常驻进度通知卡"
                        canPostPromoted -> "已获得 Android 16 实况通知权限 · 支持胶囊进度、快捷回复与一键审批"
                        else -> "Android 16 需在系统通知设置中允许「实况通知 / 流体云」上岛"
                    }
                    Text(statusHint)
                },
                trailingContent = {
                    Switch(
                        checked = prefs.liveUpdatesEnabled && effectiveChecked,
                        enabled = effectiveChecked,
                        onCheckedChange = onToggleLiveUpdates,
                    )
                },
            )
            if (Build.VERSION.SDK_INT >= 36 && !canPostPromoted) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS").apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }.onFailure { onOpenSystemSettings() }
                        },
                        shape = CircleShape,
                    ) {
                        Text("前往系统开启实况通知权限")
                    }
                }
            }
        }

        SectionCard("触感反馈") {
            ListItem(
                colors = listItemColors,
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

    if (showServiceAccountDialog) {
        AlertDialog(
            onDismissRequest = { if (!fcmBusy) showServiceAccountDialog = false },
            title = { Text("配置 Firebase 服务账号 JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "在 Firebase 控制台「项目设置 → 服务账号」生成新私钥 JSON，粘贴到下方后会安全写入宿主机 ~/.keycode/fcm-service-account.json（权限 600）。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = serviceAccountDraft,
                        onValueChange = { serviceAccountDraft = it },
                        placeholder = { Text("{\"type\":\"service_account\",\"project_id\":...}") },
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !fcmBusy && serviceAccountDraft.trim().isNotEmpty(),
                    onClick = {
                        scope.launch {
                            fcmBusy = true
                            store.saveFcmServiceAccount(serviceAccountDraft.trim())
                                .onSuccess { st ->
                                    showServiceAccountDialog = false
                                    Toast.makeText(context, "已启用 FCM（${st.projectId}）", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_LONG).show()
                                }
                            fcmBusy = false
                        }
                    },
                ) {
                    Text("保存并启用")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !fcmBusy,
                    onClick = { showServiceAccountDialog = false },
                ) {
                    Text("取消")
                }
            },
        )
    }
}
