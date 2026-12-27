package dev.keycode.app.ui.screens

import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.VcsProviderStatus
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@Composable
internal fun VcsSettingsTab(
    store: KeyCodeStore,
    onOpenPullRequests: (() -> Unit)? = null,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var providers by remember { mutableStateOf<List<VcsProviderStatus>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var busyProviderId by remember { mutableStateOf<String?>(null) }
    var editingProvider by remember { mutableStateOf<VcsProviderStatus?>(null) }

    fun loadProviders(force: Boolean = false) {
        scope.launch {
            val creds = store.currentCreds() ?: run {
                loading = false
                refreshing = false
                errorText = "尚未连接宿主机"
                return@launch
            }
            if (force) refreshing = true else loading = true
            errorText = null
            runCatching { store.api.fetchVcsProviders(creds, force = force) }
                .onSuccess { res -> providers = res.providers }
                .onFailure { err -> errorText = err.message ?: "读取版本控制提供方失败" }
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        loadProviders(force = false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val enabledCount = providers.count { it.enabled }
            Text(
                text = if (providers.isEmpty()) {
                    "检测宿主机版本控制 CLI 与令牌"
                } else {
                    "已启用 $enabledCount / ${providers.size} · 点击任意行可配置 Token 或 Host"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                enabled = !refreshing && !loading,
                onClick = { loadProviders(force = true) },
                modifier = Modifier.size(36.dp),
            ) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "重新检测",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        when {
            loading && providers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            }
            errorText != null && providers.isEmpty() -> {
                SectionCard("版本控制提供方") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = errorText ?: "无法加载",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.danger,
                        )
                        Text(
                            text = "若刚升级客户端，请重启宿主机 keycode.service 以启用 /api/vcs/providers 接口。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
            }
            else -> {
                SectionCard("版本控制提供方") {
                    providers.forEachIndexed { idx, item ->
                        if (idx > 0) {
                            EditorialHairline(startIndent = 56.dp)
                        }
                        VcsProviderRow(
                            provider = item,
                            busy = busyProviderId == item.id,
                            onClick = { editingProvider = item },
                            onToggle = { nextEnabled ->
                                val creds = store.currentCreds() ?: return@VcsProviderRow
                                val prev = providers
                                busyProviderId = item.id
                                providers = providers.map {
                                    if (it.id == item.id) it.copy(enabled = nextEnabled) else it
                                }
                                scope.launch {
                                    runCatching {
                                        store.api.updateVcsProvider(
                                            creds = creds,
                                            providerId = item.id,
                                            enabled = nextEnabled,
                                        )
                                    }.onSuccess { res ->
                                        providers = res.providers
                                    }.onFailure { err ->
                                        providers = prev
                                        Toast.makeText(
                                            context,
                                            err.message ?: "切换失败",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    busyProviderId = null
                                }
                            },
                        )
                    }
                }

                if (onOpenPullRequests != null) {
                    SectionCard("统一收件箱") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenPullRequests)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.accentSoft)
                                    .border(0.75.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Merge,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "打开跨平台 PR · Issue 收件箱",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = "按 Git remote 自动聚合 GitHub / GitLab / Forgejo 仓库",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = palette.mutedText,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }

                SectionCard("说明") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "GitHub 保存的令牌会自动作为 GH_TOKEN 注入宿主机 gh CLI 调用，优先级高于环境变量与 keyring 登录态；原始令牌不会从服务端回传明文。",
                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                            color = palette.mutedText,
                        )
                        Text(
                            text = "GitLab 与 Forgejo / Gitea 支持配置自建服务器地址与访问令牌；保存配置后会自动失效缓存并在 PR · Issue 收件箱立即生效。",
                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                            color = palette.mutedText,
                        )
                    }
                }
            }
        }
    }

    editingProvider?.let { target ->
        VcsProviderConfigDialog(
            provider = target,
            onDismiss = { editingProvider = null },
            onSave = { hostInput, tokenInput, clearToken ->
                val creds = store.currentCreds() ?: return@VcsProviderConfigDialog
                busyProviderId = target.id
                editingProvider = null
                scope.launch {
                    runCatching {
                        store.api.updateVcsProvider(
                            creds = creds,
                            providerId = target.id,
                            host = hostInput,
                            includeHost = target.supportsHost,
                            token = tokenInput.takeIf { it.isNotBlank() },
                            clearToken = clearToken,
                        )
                    }.onSuccess { res ->
                        providers = res.providers
                        Toast.makeText(context, "已保存 ${target.name} 配置", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                    }
                    busyProviderId = null
                }
            },
        )
    }
}

@Composable
private fun VcsProviderRow(
    provider: VcsProviderStatus,
    busy: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val (icon, tint) = remember(provider.id) { vcsProviderVisual(provider.id) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint.copy(alpha = if (provider.enabled || provider.authenticated) 0.16f else 0.08f))
                .border(0.75.dp, palette.hairline, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = provider.name,
                tint = if (provider.installed || provider.authenticated) tint else palette.mutedText,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = provider.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                )
                if (provider.authenticated) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(palette.success),
                    )
                }
                if (!provider.version.isNullOrBlank()) {
                    Text(
                        text = provider.version,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            Text(
                text = provider.statusMessage,
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                color = when {
                    provider.authenticated -> palette.secondaryText
                    provider.installed -> palette.mutedText
                    else -> palette.mutedText.copy(alpha = 0.85f)
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (provider.hasToken && !provider.tokenPreview.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = "令牌 ${provider.tokenPreview}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = palette.accent,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .width(0.75.dp)
                .height(26.dp)
                .background(palette.separator),
        )

        Switch(
            checked = provider.enabled,
            enabled = !busy,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun VcsProviderConfigDialog(
    provider: VcsProviderStatus,
    onDismiss: () -> Unit,
    onSave: (host: String?, token: String, clearToken: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var host by remember(provider.id) { mutableStateOf(provider.host.orEmpty()) }
    var token by remember(provider.id) { mutableStateOf("") }
    var clearToken by remember(provider.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "配置 ${provider.name}",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = provider.statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                )
                if (provider.supportsHost) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("服务器地址（可选）") },
                        placeholder = { Text(provider.defaultHost) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        if (it.isNotBlank()) clearToken = false
                    },
                    label = {
                        Text(
                            if (provider.hasToken && !clearToken) {
                                "替换访问令牌（当前 ${provider.tokenPreview ?: "已配置"}）"
                            } else {
                                "访问令牌（Token）"
                            },
                        )
                    },
                    placeholder = { Text("留空则保持不变") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (provider.hasToken) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (clearToken) "保存后将清除已存令牌" else "已保存令牌覆盖 CLI 登录态",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (clearToken) palette.danger else palette.mutedText,
                        )
                        TextButton(onClick = { clearToken = !clearToken }) {
                            Text(if (clearToken) "取消清除" else "清除令牌", color = palette.danger)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "CLI：${provider.cliName} · ${if (provider.installed) provider.version ?: "已安装" else "未安装"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        host.trim().ifEmpty { null },
                        token.trim(),
                        clearToken && token.isBlank(),
                    )
                },
            ) {
                Text("保存")
            }
        },
    )
}

private fun vcsProviderVisual(id: String): Pair<ImageVector, Color> = when (id) {
    "github" -> Icons.Rounded.Hub to Color(0xFF4ADE80)
    "gitlab" -> Icons.Rounded.Source to Color(0xFFFB923C)
    "forgejo" -> Icons.Rounded.Code to Color(0xFFF87171)
    else -> Icons.Rounded.Source to Color(0xFF94A3B8)
}
