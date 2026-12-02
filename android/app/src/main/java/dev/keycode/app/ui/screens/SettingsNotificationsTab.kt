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

@Composable
internal fun NotificationsTab(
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
    onToggleNotifyVibration: (Boolean) -> Unit,
    onToggleHaptic: (Boolean) -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val effectiveChecked = prefs.backgroundNotificationsEnabled && hasPerm
    val listItemColors = editorialListItemColors()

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
                    headlineContent = { Text("提示音效") },
                    trailingContent = { Switch(checked = prefs.notifySound, onCheckedChange = onToggleNotifySound) },
                )
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("系统振动") },
                    trailingContent = { Switch(checked = prefs.notifyVibration, onCheckedChange = onToggleNotifyVibration) },
                )
            }

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("系统通知渠道设置") },
                supportingContent = { Text(if (hasPerm) "已授权 · 点击前往系统调整提示音与横幅" else "未授权 · 点击前往系统手动开启") },
                modifier = Modifier.clickable(onClick = onOpenSystemSettings),
            )
        }

        SectionCard("流体云 / 实况通知 (Live Updates)") {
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
            if (prefs.liveUpdatesEnabled && effectiveChecked) {
                ListItem(
                    colors = listItemColors,
                    headlineContent = { Text("实况卡展示任务与回答详情") },
                    supportingContent = { Text("关闭后仅显示脱敏的运行/待审批数量，保护锁屏隐私") },
                    trailingContent = {
                        Switch(
                            checked = prefs.liveUpdatesShowDetails,
                            onCheckedChange = onToggleLiveUpdatesDetails,
                        )
                    },
                )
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
}
