package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AntigravityAuthStatus
import dev.keycode.app.data.AntigravityOrchestratorConfig
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.KeyCodeUiState
import dev.keycode.app.ui.components.composeOrchestratorModelSpec
import dev.keycode.app.ui.components.formatOrchestratorEffortLabel
import dev.keycode.app.ui.components.formatOrchestratorSummary
import dev.keycode.app.ui.components.splitOrchestratorModelSpec
import dev.keycode.app.ui.components.supportedOrchestratorEfforts
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class AuthMethodOption(
    val id: String,
    val label: String,
    val hint: String,
)

private val AUTH_METHOD_OPTIONS =
    listOf(
        AuthMethodOption("oauth-personal", "Google 个人号", "通过浏览器 OAuth 登录个人 Google 账号"),
        AuthMethodOption("oauth-business", "Gemini Enterprise", "浏览器登录 + GCP Project / Location"),
        AuthMethodOption("gemini-api-key", "Gemini API Key", "无需浏览器，直接用 API Key 连接"),
        AuthMethodOption("agent-platform", "Vertex AI", "API Key 或宿主机 ADC + GCP Project / Location"),
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AntigravityManagedPanel(
    store: KeyCodeStore,
    state: KeyCodeUiState,
    onOpenCapabilities: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val runtime = state.antigravityRuntime
    val auth = state.antigravityAuth

    var refreshing by remember { mutableStateOf(false) }
    var showCustomBinary by remember { mutableStateOf(false) }
    var showUninstallConfirm by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var authActionBusy by remember { mutableStateOf(false) }

    // 表单草稿：随服务端配置刷新同步
    var binaryPathDraft by remember(runtime?.config?.binaryPath) {
        mutableStateOf(runtime?.config?.binaryPath.orEmpty())
    }
    var authMethodDraft by remember(runtime?.config?.authMethod) {
        mutableStateOf(runtime?.config?.authMethod ?: "oauth-personal")
    }
    var apiKeyDraft by remember { mutableStateOf("") }
    var gcpProjectDraft by remember(runtime?.config?.gcpProject) {
        mutableStateOf(runtime?.config?.gcpProject.orEmpty())
    }
    var gcpLocationDraft by remember(runtime?.config?.gcpLocation) {
        mutableStateOf(runtime?.config?.gcpLocation.orEmpty())
    }
    val savedOrchestrator = runtime?.config?.orchestrator ?: AntigravityOrchestratorConfig()
    var plannerDraft by remember(savedOrchestrator.planner) {
        mutableStateOf(savedOrchestrator.planner)
    }
    var executorDraft by remember(savedOrchestrator.executor) {
        mutableStateOf(savedOrchestrator.executor)
    }
    var showCustomOrchestratorInputs by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        store.refreshAntigravityRuntime()
    }

    val installPhase = runtime?.install?.phase ?: "idle"
    val isInstalling = installPhase in setOf("downloading", "verifying", "extracting")
    LaunchedEffect(isInstalling) {
        while (isInstalling) {
            delay(800)
            store.refreshAntigravityRuntime()
        }
    }

    // 卡片 1：托管运行时状态与安装管理
    SectionCard("Antigravity 托管运行时") {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val statusColor =
                when {
                    isInstalling -> palette.accent
                    runtime?.installed == true -> palette.success
                    else -> palette.warning
                }
            val sourceLabel =
                when (runtime?.source) {
                    "managed" -> "托管版 Antigravity v${runtime.activeVersion ?: runtime.managedVersion}"
                    "path" -> "宿主机 PATH agy${runtime.activeVersion?.let { " v$it" }.orEmpty()}"
                    "custom" -> "自定义二进制"
                    else -> "尚未安装托管运行时"
                }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                    )
                    Column {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub =
                            when {
                                runtime == null -> "正在查询宿主机运行态…"
                                runtime.installed && runtime.updateAvailable && !runtime.latestVersion.isNullOrBlank() ->
                                    "发现官方新版 v${runtime.latestVersion} · ${runtime.executablePath.orEmpty()}"
                                runtime.installed -> runtime.executablePath.orEmpty()
                                runtime.downloadBytes != null -> {
                                    val mb = runtime.downloadBytes / (1024 * 1024)
                                    "官方动态清单 v${runtime.managedVersion}（下载约 ${mb} MB，SHA-512 校验）"
                                }
                                else -> "官方动态清单自动拉取最新单二进制（SHA-512 校验）"
                            }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = if (runtime?.installed == true) codeFont else null),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (runtime?.source == "path") {
                            Text(
                                text = "已复用宿主机 CLI（无需安装即可用）；也可切独立托管版本",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                TextButton(
                    onClick = {
                        if (refreshing) return@TextButton
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        refreshing = true
                        scope.launch {
                            store.refreshAntigravityRuntime()
                            refreshing = false
                        }
                    },
                    enabled = !refreshing,
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (isInstalling && runtime != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LinearProgressIndicator(
                        progress = { (runtime.install.percent.coerceIn(0, 100)) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = runtime.install.message ?: "正在安装 (${runtime.install.percent}%)…",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
            } else if (!runtime?.install?.message.isNullOrBlank() && installPhase == "error") {
                Text(
                    text = runtime?.install?.message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isInstalling) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                store.cancelAntigravityRuntimeInstall()
                                Toast.makeText(context, "已请求取消下载", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("取消下载")
                    }
                } else {
                    val onStartInstall: (Boolean) -> Unit = { force ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch {
                            store
                                .installAntigravityRuntime(forceUpdate = force)
                                .onSuccess {
                                    val msg =
                                        if (force) {
                                            "正在升级托管运行时至 v${runtime?.latestVersion ?: runtime?.managedVersion}"
                                        } else {
                                            "已开始后台下载 Antigravity 托管运行时"
                                        }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "启动安装失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    }

                    if (runtime?.updateAvailable == true && runtime.platformSupported) {
                        Button(
                            onClick = { onStartInstall(true) },
                            enabled = !state.antigravityRuntimeBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("升级至 v${runtime.latestVersion ?: runtime.managedVersion}", maxLines = 1)
                        }
                    } else if (runtime?.managedInstalled != true && runtime?.platformSupported != false) {
                        if (runtime?.installed == true) {
                            // 已复用宿主机 PATH / 自定义二进制时，切独立托管降级为次级按钮，避免视觉喧宾夺主
                            OutlinedButton(
                                onClick = { onStartInstall(false) },
                                enabled = !state.antigravityRuntimeBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("切换独立托管", maxLines = 1)
                            }
                        } else {
                            Button(
                                onClick = { onStartInstall(false) },
                                enabled = !state.antigravityRuntimeBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("安装托管运行时", maxLines = 1)
                            }
                        }
                    }
                    if (runtime?.platformSupported == true && runtime.installed && !runtime.updateAvailable) {
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    store
                                        .checkAntigravityRuntimeUpdate()
                                        .onSuccess { res ->
                                            val msg =
                                                if (res.runtime.updateAvailable && !res.runtime.latestVersion.isNullOrBlank()) {
                                                    "发现官方新版 v${res.runtime.latestVersion}"
                                                } else {
                                                    "已是官方最新版本 (v${res.runtime.latestVersion ?: res.runtime.activeVersion ?: res.runtime.managedVersion})"
                                                }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "检查更新失败", Toast.LENGTH_SHORT).show()
                                        }
                                }
                            },
                            enabled = !state.antigravityRuntimeBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.foreground),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("检查更新", maxLines = 1)
                        }
                    }
                    if (runtime?.managedInstalled == true) {
                        OutlinedButton(
                            onClick = { showUninstallConfirm = true },
                            enabled = !state.antigravityRuntimeBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("移除托管", maxLines = 1)
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showCustomBinary = !showCustomBinary }
                        .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "自定义二进制路径（可选）",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondaryText,
                    )
                    Text(
                        text =
                            if (binaryPathDraft.isBlank()) {
                                "留空默认走托管单二进制 / PATH agy CLI"
                            } else {
                                binaryPathDraft
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (showCustomBinary) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = palette.secondaryText,
                )
            }

            if (showCustomBinary) {
                OutlinedTextField(
                    value = binaryPathDraft,
                    onValueChange = { binaryPathDraft = it },
                    label = { Text("可执行文件路径（留空恢复托管）") },
                    placeholder = { Text("/usr/local/bin/agy 或自定义 antigravity 路径") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            binaryPathDraft = ""
                            scope.launch {
                                store
                                    .updateAntigravityRuntimeConfig(binaryPath = "")
                                    .onSuccess {
                                        Toast.makeText(context, "已切回默认托管运行时", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = !state.antigravityRuntimeBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("恢复默认托管")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                store
                                    .updateAntigravityRuntimeConfig(binaryPath = binaryPathDraft.trim())
                                    .onSuccess {
                                        Toast.makeText(context, "已保存自定义二进制路径", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = !state.antigravityRuntimeBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("保存路径")
                    }
                }
            }
        }
    }

    // 卡片 2：单实例 ACP 认证与凭据配置
    SectionCard("Antigravity 登录与认证") {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val signedIn = auth?.signedIn ?: (runtime?.signedIn == true)
            val activeAuthMethod = auth?.authMethod ?: runtime?.config?.authMethod
            val activeOption = AUTH_METHOD_OPTIONS.find { it.id == activeAuthMethod } ?: AUTH_METHOD_OPTIONS.first()
            val selectedOption = AUTH_METHOD_OPTIONS.find { it.id == authMethodDraft } ?: AUTH_METHOD_OPTIONS.first()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (signedIn) palette.success else palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = if (signedIn) "已登录 · ${activeOption.label}" else "未登录 · 请选择认证方式",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (signedIn) MaterialTheme.colorScheme.onSurface else palette.secondaryText,
                        )
                        val email = runtime?.signedInEmail?.takeIf { signedIn && it.isNotBlank() }
                        if (email != null) {
                            Text(
                                text = email,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AUTH_METHOD_OPTIONS.chunked(2).forEach { rowOptions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowOptions.forEach { option ->
                            FilterChip(
                                selected = authMethodDraft == option.id,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    authMethodDraft = option.id
                                },
                                label = {
                                    Text(
                                        text = option.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Text(
                text = selectedOption.hint,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )

            val needsApiKey = authMethodDraft == "gemini-api-key" || authMethodDraft == "agent-platform"
            val needsGcp = authMethodDraft == "oauth-business" || authMethodDraft == "agent-platform"

            if (needsApiKey) {
                val hasKey = runtime?.config?.hasApiKey == true
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = { Text(if (hasKey) "API Key（已保存，留空保持不变）" else "API Key") },
                    placeholder = { Text("输入新的 Gemini / Vertex API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (needsGcp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = gcpProjectDraft,
                        onValueChange = { gcpProjectDraft = it },
                        label = { Text("GCP Project") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = gcpLocationDraft,
                        onValueChange = { gcpLocationDraft = it },
                        label = { Text("Location") },
                        placeholder = { Text("us-central1") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (!runtime?.configIssue.isNullOrBlank()) {
                Text(
                    text = runtime?.configIssue.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.warning,
                )
            }
            if (auth?.phase == "error" && !auth.message.isNullOrBlank()) {
                Text(
                    text = auth.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger,
                )
            }

            val configDirty =
                authMethodDraft != (runtime?.config?.authMethod ?: "oauth-personal") ||
                    gcpProjectDraft.trim() != (runtime?.config?.gcpProject.orEmpty()) ||
                    gcpLocationDraft.trim() != (runtime?.config?.gcpLocation.orEmpty()) ||
                    apiKeyDraft.isNotBlank()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (configDirty) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                store
                                    .updateAntigravityRuntimeConfig(
                                        authMethod = authMethodDraft,
                                        apiKey = apiKeyDraft.trim().takeIf { it.isNotEmpty() },
                                        gcpProject = gcpProjectDraft.trim(),
                                        gcpLocation = gcpLocationDraft.trim(),
                                    ).onSuccess {
                                        apiKeyDraft = ""
                                        Toast.makeText(context, "认证配置已保存", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = !state.antigravityRuntimeBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("保存配置", maxLines = 1)
                    }
                }

                val onAuthTrigger: () -> Unit = {
                    if (!authActionBusy) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        authActionBusy = true
                        scope.launch {
                            // 若有未保存的表单项，先自动落盘再发起认证
                            if (configDirty) {
                                val saved =
                                    store.updateAntigravityRuntimeConfig(
                                        authMethod = authMethodDraft,
                                        apiKey = apiKeyDraft.trim().takeIf { it.isNotEmpty() },
                                        gcpProject = gcpProjectDraft.trim(),
                                        gcpLocation = gcpLocationDraft.trim(),
                                    )
                                if (saved.isFailure) {
                                    Toast.makeText(
                                        context,
                                        saved.exceptionOrNull()?.message ?: "保存配置失败",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    authActionBusy = false
                                    return@launch
                                }
                                apiKeyDraft = ""
                            }

                            val isBrowserMethod = authMethodDraft == "oauth-personal" || authMethodDraft == "oauth-business"
                            store
                                .startAntigravityAuth(forceRelogin = signedIn && isBrowserMethod)
                                .onSuccess { res ->
                                    if (res.auth.usesBrowser && res.auth.phase in setOf("starting", "waiting", "verifying")) {
                                        showAuthDialog = true
                                    } else if (res.auth.phase == "authenticated") {
                                        Toast.makeText(context, "Antigravity 认证成功", Toast.LENGTH_SHORT).show()
                                        store.refreshAntigravityRuntime()
                                    } else if (!res.auth.message.isNullOrBlank()) {
                                        Toast.makeText(context, res.auth.message, Toast.LENGTH_SHORT).show()
                                    }
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "启动认证失败", Toast.LENGTH_SHORT).show()
                                }
                            authActionBusy = false
                        }
                    }
                }
                val authButtonEnabled = !authActionBusy && !state.antigravityRuntimeBusy && runtime?.installed == true
                val authButtonLabel =
                    if (authMethodDraft == "oauth-personal" || authMethodDraft == "oauth-business") {
                        if (signedIn) "重新登录" else "浏览器登录"
                    } else {
                        if (signedIn && !configDirty) "重新验证" else "验证并连接"
                    }

                // 仅在未登录或修改了认证配置时使用实心主按钮；已就绪态下「重新登录」降级为次级描边按钮
                if (!signedIn || configDirty) {
                    Button(
                        onClick = onAuthTrigger,
                        enabled = authButtonEnabled,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (authActionBusy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(text = authButtonLabel, maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onAuthTrigger,
                        enabled = authButtonEnabled,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.foreground),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (authActionBusy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(text = authButtonLabel, maxLines = 1)
                    }
                }

                if (signedIn) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch {
                                store
                                    .logoutAntigravityAuth()
                                    .onSuccess {
                                        Toast.makeText(context, "已退出 Antigravity 登录", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "退出失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = !state.antigravityRuntimeBusy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.secondaryText),
                        border = BorderStroke(1.dp, palette.border),
                    ) {
                        Text("登出", maxLines = 1)
                    }
                }
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            OutlinedButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenCapabilities()
                },
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.accent.copy(alpha = 0.12f),
                    contentColor = palette.accent,
                ),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Antigravity 能力中心（MCP / 插件 / 规则 / 存储）", maxLines = 1)
            }
        }
    }

    // 卡片 3：Orchestrator 双模型编排（Planner / Executor，支持 Gemini Helium 与档位）
    val plannerSpec = splitOrchestratorModelSpec(plannerDraft)
    val executorSpec = splitOrchestratorModelSpec(executorDraft)
    val agyChannelIds =
        remember(state.channels) {
            state.channels.filter { it.driver == "agy" }.map { it.id }.toSet()
        }
    val discoveredAgyModels =
        remember(state.titleCandidateModels, agyChannelIds) {
            state.titleCandidateModels
                .filter {
                    val modelId = it.modelId.trim()
                    modelId.isNotEmpty() &&
                        !modelId.contains("orchestrator", ignoreCase = true) &&
                        (it.provider.equals("agy", ignoreCase = true) ||
                            it.provider.equals("antigravity", ignoreCase = true) ||
                            (it.channelId != null && it.channelId in agyChannelIds))
                }
                .map { model ->
                    val base = splitOrchestratorModelSpec(model.modelId).baseModel
                    base to model.name.ifBlank { base }
                }
                .distinctBy { it.first.lowercase() }
        }
    val plannerPresets =
        remember(discoveredAgyModels) {
            val basePresets =
                listOf(
                    "" to "默认 · Neon",
                    "gemini-4-neon" to "Gemini Neon",
                    "gemini-4-carbon" to "Gemini Carbon",
                    "claude-opus-5-5" to "Claude Opus 5.5",
                )
            val seen = basePresets.map { it.first.lowercase() }.toMutableSet()
            val extras =
                discoveredAgyModels
                    .filter { seen.add(it.first.lowercase()) }
                    .take(4)
            basePresets + extras
        }
    val executorPresets =
        remember {
            listOf(
                "" to "默认 · Hydrogen",
                "gemini-helium" to "Gemini Helium",
                "gemini-4-hydrogen" to "Gemini Hydrogen",
                "gemini-4-neon" to "Gemini Neon",
                "claude-sonnet-5-5" to "Claude Sonnet 5.5",
            )
        }
    val hasSavedOrchestrator = savedOrchestrator.planner.isNotBlank() || savedOrchestrator.executor.isNotBlank()
    val hasDraftOrchestrator = plannerDraft.isNotBlank() || executorDraft.isNotBlank()
    val orchestratorDirty =
        plannerDraft.trim() != savedOrchestrator.planner ||
            executorDraft.trim() != savedOrchestrator.executor

    SectionCard("Orchestrator 双模型编排") {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = formatOrchestratorSummary(
                    AntigravityOrchestratorConfig(
                        planner = plannerDraft.trim(),
                        executor = executorDraft.trim(),
                    ),
                ),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "规划模型负责拆解与评审，执行模型负责改码与验证；仅 Google AI Pro / Ultra 生效，保存后写入 antigravity-acp/settings.json 并重启活跃 agy 会话。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryText,
            )

            // 规划模型（Planner）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "规划模型（Planner）",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    plannerPresets.forEach { (modelId, label) ->
                        val selected =
                            if (modelId.isEmpty()) {
                                plannerSpec.baseModel.isEmpty()
                            } else {
                                plannerSpec.baseModel.equals(modelId, ignoreCase = true)
                            }
                        FilterChip(
                            selected = selected,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                plannerDraft =
                                    if (modelId.isEmpty()) {
                                        ""
                                    } else {
                                        val efforts = supportedOrchestratorEfforts(modelId)
                                        val keepEffort =
                                            if (plannerSpec.effort in efforts) plannerSpec.effort else ""
                                        composeOrchestratorModelSpec(modelId, keepEffort)
                                    }
                            },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
                if (plannerSpec.baseModel.isNotEmpty()) {
                    val plannerEfforts = supportedOrchestratorEfforts(plannerSpec.baseModel)
                    if (plannerEfforts.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            (listOf("") + plannerEfforts).forEach { effort ->
                                FilterChip(
                                    selected = plannerSpec.effort.equals(effort, ignoreCase = true),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        plannerDraft = composeOrchestratorModelSpec(plannerSpec.baseModel, effort)
                                    },
                                    label = { Text(formatOrchestratorEffortLabel(effort), maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            // 执行模型（Executor）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "执行模型（Executor）",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    executorPresets.forEach { (modelId, label) ->
                        val selected =
                            if (modelId.isEmpty()) {
                                executorSpec.baseModel.isEmpty()
                            } else {
                                executorSpec.baseModel.equals(modelId, ignoreCase = true)
                            }
                        FilterChip(
                            selected = selected,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                executorDraft =
                                    if (modelId.isEmpty()) {
                                        ""
                                    } else {
                                        val efforts = supportedOrchestratorEfforts(modelId)
                                        val keepEffort =
                                            if (executorSpec.effort in efforts) executorSpec.effort else ""
                                        composeOrchestratorModelSpec(modelId, keepEffort)
                                    }
                            },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
                if (executorSpec.baseModel.isNotEmpty()) {
                    val executorEfforts = supportedOrchestratorEfforts(executorSpec.baseModel)
                    if (executorEfforts.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            (listOf("") + executorEfforts).forEach { effort ->
                                FilterChip(
                                    selected = executorSpec.effort.equals(effort, ignoreCase = true),
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        executorDraft = composeOrchestratorModelSpec(executorSpec.baseModel, effort)
                                    },
                                    label = { Text(formatOrchestratorEffortLabel(effort), maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showCustomOrchestratorInputs = !showCustomOrchestratorInputs }
                        .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "手动指定模型 ID / 标签（高级）",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.secondaryText,
                )
                Icon(
                    imageVector =
                        if (showCustomOrchestratorInputs) {
                            Icons.Rounded.KeyboardArrowUp
                        } else {
                            Icons.Rounded.KeyboardArrowDown
                        },
                    contentDescription = null,
                    tint = palette.secondaryText,
                )
            }

            if (showCustomOrchestratorInputs) {
                OutlinedTextField(
                    value = plannerDraft,
                    onValueChange = { plannerDraft = it },
                    label = { Text("Planner 模型 ID / 标签") },
                    placeholder = { Text("如 gemini-4-neon 或 gemini-4-carbon-high") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = executorDraft,
                    onValueChange = { executorDraft = it },
                    label = { Text("Executor 模型 ID / 标签") },
                    placeholder = { Text("如 gemini-helium 或 gemini-helium-high") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasSavedOrchestrator || hasDraftOrchestrator) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            plannerDraft = ""
                            executorDraft = ""
                            scope.launch {
                                store
                                    .updateAntigravityRuntimeConfig(
                                        orchestrator = AntigravityOrchestratorConfig("", ""),
                                    ).onSuccess {
                                        Toast.makeText(context, "已恢复 Orchestrator 默认编排", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "恢复默认失败", Toast.LENGTH_SHORT).show()
                                    }
                            }
                        },
                        enabled = !state.antigravityRuntimeBusy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.foreground),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("恢复默认", maxLines = 1)
                    }
                }
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch {
                            store
                                .updateAntigravityRuntimeConfig(
                                    orchestrator =
                                        AntigravityOrchestratorConfig(
                                            planner = plannerDraft.trim(),
                                            executor = executorDraft.trim(),
                                        ),
                                ).onSuccess {
                                    Toast.makeText(context, "Orchestrator 编排配置已保存", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    enabled = orchestratorDirty && !state.antigravityRuntimeBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存编排配置", maxLines = 1)
                }
            }
        }
    }

    if (showUninstallConfirm) {
        AlertDialog(
            onDismissRequest = { showUninstallConfirm = false },
            title = { Text("移除 Antigravity 托管运行时？") },
            text = { Text("会先停止当前运行的 Antigravity 会话并删除托管二进制，已保存的登录凭据会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUninstallConfirm = false
                        scope.launch {
                            store
                                .uninstallAntigravityRuntime()
                                .onSuccess {
                                    Toast.makeText(context, "已移除托管运行时", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "移除失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                ) {
                    Text("确认移除", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUninstallConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showAuthDialog && auth != null) {
        AntigravityManagedAuthDialog(
            store = store,
            auth = auth,
            onDismiss = {
                showAuthDialog = false
                if (auth.phase in setOf("starting", "waiting", "verifying")) {
                    scope.launch { store.cancelAntigravityAuth() }
                }
            },
            onCompleted = {
                showAuthDialog = false
                scope.launch { store.refreshAntigravityRuntime() }
                Toast.makeText(context, "Antigravity 登录成功", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun AntigravityManagedAuthDialog(
    store: KeyCodeStore,
    auth: AntigravityAuthStatus,
    onDismiss: () -> Unit,
    onCompleted: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var callbackDraft by remember(auth.flowId) { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var completedNotified by remember(auth.flowId) { mutableStateOf(false) }

    fun notifyCompletedOnce() {
        if (completedNotified) return
        completedNotified = true
        onCompleted()
    }

    // 轮询登录状态（拿到链接或完成认证自动推进）
    LaunchedEffect(auth.flowId, auth.phase) {
        if (auth.phase == "authenticated") {
            notifyCompletedOnce()
            return@LaunchedEffect
        }
        while (auth.phase in setOf("starting", "waiting", "verifying")) {
            delay(1500)
            val res = store.refreshAntigravityAuthStatus().getOrNull()?.auth ?: continue
            if (res.phase == "authenticated") {
                notifyCompletedOnce()
                return@LaunchedEffect
            }
            if (res.phase == "error") {
                errorText = res.message ?: "认证失败"
                return@LaunchedEffect
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Google 账号远端登录") },
        text = {
            val isCodeLogin = auth.authMode == "code"
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text =
                        if (isCodeLogin) {
                            "1. 打开下方 Google 登录页并授权；\n2. 授权成功后复制页面显示的授权码（或完整回调地址）贴回下方即可。"
                        } else {
                            "1. 打开下方 Google 登录页并授权；\n2. 跳转后浏览器会停在无法访问的 127.0.0.1 地址，复制完整地址栏链接贴回下方即可。"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )

                val url = auth.authorizationUrl
                if (url.isNullOrBlank()) {
                    if (auth.phase != "error") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text(
                                text = auth.message ?: "正在向托管运行时请求登录链接…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val parsed = runCatching { Uri.parse(url) }.getOrNull()
                                val isTrustedGoogleOAuth =
                                    parsed != null &&
                                        parsed.scheme.equals("https", ignoreCase = true) &&
                                        parsed.host.equals("accounts.google.com", ignoreCase = true) &&
                                        parsed.userInfo.isNullOrEmpty() &&
                                        parsed.port == -1 &&
                                        parsed.fragment.isNullOrEmpty() &&
                                        (parsed.path == "/o/oauth2/v2/auth" || parsed.path == "/o/oauth2/auth")
                                if (!isTrustedGoogleOAuth) {
                                    Toast.makeText(context, "登录链接未通过安全域名校验，已拒绝打开", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, parsed))
                                }.onFailure {
                                    Toast.makeText(context, "无法拉起浏览器，请复制链接打开", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("打开登录页", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Antigravity Login URL", url))
                                Toast.makeText(context, "已复制登录链接", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "复制", modifier = Modifier.size(16.dp))
                        }
                    }

                    OutlinedTextField(
                        value = callbackDraft,
                        onValueChange = {
                            callbackDraft = it
                            errorText = null
                        },
                        label = { Text(if (isCodeLogin) "粘贴授权码或回调链接" else "粘贴 127.0.0.1 回跳链接") },
                        placeholder = {
                            Text(
                                if (isCodeLogin) {
                                    "4/0A... 或 https://antigravity.google/oauth-callback?..."
                                } else {
                                    "http://127.0.0.1:xxxxx/?state=...&code=..."
                                },
                            )
                        },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (auth.phase == "verifying") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Text("正在确认账号与模型权限…", style = MaterialTheme.typography.bodySmall)
                    }
                }

                val displayError = errorText ?: auth.message?.takeIf { auth.phase == "error" }
                if (!displayError.isNullOrBlank()) {
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                }
            }
        },
        confirmButton = {
            val isCodeLogin = auth.authMode == "code"
            Button(
                onClick = {
                    val trimmed = callbackDraft.trim()
                    if (trimmed.isEmpty()) {
                        errorText =
                            if (isCodeLogin) {
                                "请先粘贴授权码或完整回调链接"
                            } else {
                                "请先粘贴完整的 127.0.0.1 回跳链接"
                            }
                        return@Button
                    }
                    submitting = true
                    errorText = null
                    scope.launch {
                        store
                            .submitAntigravityAuthCallback(auth.flowId, trimmed)
                            .onFailure { err ->
                                errorText = err.message ?: "提交回调失败"
                            }
                        submitting = false
                    }
                },
                enabled = !submitting && !auth.authorizationUrl.isNullOrBlank() && auth.phase != "verifying",
            ) {
                Text(
                    when {
                        submitting -> "提交中…"
                        isCodeLogin -> "提交授权码"
                        else -> "提交回调"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
