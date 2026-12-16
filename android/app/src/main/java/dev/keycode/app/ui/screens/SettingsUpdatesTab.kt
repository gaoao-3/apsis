package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.DaemonUpdateCheckResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.KeyCodeUiState
import dev.keycode.app.service.AppUpdateState
import dev.keycode.app.ui.components.AgentUpdateManagerCard
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@Composable
internal fun UpdatesCenterTab(
    state: KeyCodeUiState,
    store: KeyCodeStore,
) {
    val palette = LocalKeyCodePalette.current
    val listItemColors = editorialListItemColors()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val isConnected = state.connectionState == ConnectionState.CONNECTED

    val appUpdateState by store.appUpdater.state.collectAsState()
    val availableRelease by store.appUpdater.availableRelease.collectAsState()
    var daemonUpdateInfo by remember { mutableStateOf<DaemonUpdateCheckResponse?>(null) }
    var daemonChecking by remember { mutableStateOf(false) }
    var daemonApplying by remember { mutableStateOf(false) }
    var daemonMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isConnected) {
        if (isConnected && daemonUpdateInfo == null && !daemonChecking) {
            val c = store.currentCreds() ?: return@LaunchedEffect
            daemonChecking = true
            runCatching { store.api.checkDaemonUpdate(c) }
                .onSuccess { daemonUpdateInfo = it }
            daemonChecking = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("客户端与守护进程") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("Android 客户端") },
                supportingContent = {
                    val statusText = when (val st = appUpdateState) {
                        is AppUpdateState.Checking -> "正在检查 GitHub Releases…"
                        is AppUpdateState.Available -> "发现新版本 v${st.release.version}，点击下载安装"
                        is AppUpdateState.Downloading -> "正在下载 v${st.release.version} (${(st.progress * 100).toInt()}%)"
                        is AppUpdateState.UpToDate -> "当前 v${BuildConfig.VERSION_NAME} 已是最新"
                        is AppUpdateState.Failed -> st.message
                        else -> "当前版本 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · GitHub Releases 直装"
                    }
                    Text(statusText, style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                },
                trailingContent = {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (availableRelease != null) {
                                store.appUpdater.openDialog()
                            } else {
                                store.appUpdater.checkForUpdates(manual = true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.cardAlt),
                    ) {
                        Text(
                            text = if (availableRelease != null) "安装新版" else "检查更新",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent,
                        )
                    }
                },
            )

            EditorialHairline(startIndent = 16.dp)

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("宿主机 Daemon") },
                supportingContent = {
                    val info = daemonUpdateInfo
                    val text = when {
                        daemonApplying -> "正在宿主机拉取更新并重启服务…"
                        daemonChecking -> "正在向宿主机查询版本与 GitHub Releases…"
                        daemonMessage != null -> daemonMessage!!
                        info != null -> buildString {
                            append("当前 v${info.currentVersion}")
                            info.gitCommit?.let { append(" ($it)") }
                            if (info.updateAvailable && info.latestVersion != null) {
                                append(" · 可升级至 v${info.latestVersion}")
                            } else if (info.latestVersion != null) {
                                append(" · 已是最新")
                            }
                            info.reason?.let { append("\n$it") }
                        }
                        !isConnected -> "未连接宿主机，连接后可检查并远程一键更新"
                        else -> "支持远程检查 GitHub Releases 并一键 ff-only 更新重启"
                    }
                    Text(text, style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                },
                trailingContent = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            enabled = !daemonChecking && !daemonApplying && isConnected,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                daemonChecking = true
                                daemonMessage = null
                                scope.launch {
                                    val c = store.currentCreds()
                                    if (c != null) {
                                        runCatching { store.api.checkDaemonUpdate(c) }
                                            .onSuccess { daemonUpdateInfo = it }
                                            .onFailure { daemonMessage = it.message ?: "检查失败" }
                                    }
                                    daemonChecking = false
                                }
                            },
                        ) {
                            Text("检查", style = MaterialTheme.typography.labelMedium)
                        }
                        if (daemonUpdateInfo?.canSelfUpdate == true && daemonUpdateInfo?.updateAvailable == true) {
                            Button(
                                enabled = !daemonApplying,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    daemonApplying = true
                                    scope.launch {
                                        val c = store.currentCreds()
                                        if (c != null) {
                                            runCatching { store.api.applyDaemonUpdate(c) }
                                                .onSuccess {
                                                    daemonMessage = it.message
                                                    Toast.makeText(context, it.message, Toast.LENGTH_LONG).show()
                                                }
                                                .onFailure {
                                                    daemonMessage = it.message ?: "更新失败"
                                                }
                                        }
                                        daemonApplying = false
                                    }
                                },
                            ) {
                                Text("一键更新", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                },
            )
        }

        // 宿主机 Agent CLI 更新管理（agy / pi / claude / codex）
        AgentUpdateManagerCard(
            store = store,
            isConnected = isConnected,
            autoLoad = true,
        )
    }
}
