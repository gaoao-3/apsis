package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.AgyBankedQuotaReset
import dev.keycode.app.data.HubAuthProviderInfo
import dev.keycode.app.data.HubBackgroundTaskInfo
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

sealed interface HubOAuthTarget {
    data class McpServer(
        val displayName: String,
        val hubServerName: String,
        val hasAuthToken: Boolean,
        val initialAuthUrl: String? = null,
    ) : HubOAuthTarget

    data class PluginProvider(
        val provider: HubAuthProviderInfo,
    ) : HubOAuthTarget
}

/**
 * 静墨 · 纸影风格的远程 OAuth 授权码登录弹窗。
 * 适配手机远程访问宿主机 Hub：先获取授权链接在手机浏览器登录，再粘贴一次性授权码回填 Hub 完成绑定。
 */
@Composable
fun HubOAuthSignInDialog(
    store: KeyCodeStore,
    target: HubOAuthTarget,
    onCompleted: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var authUrl by remember(target) {
        mutableStateOf((target as? HubOAuthTarget.McpServer)?.initialAuthUrl.orEmpty())
    }
    var pendingAccountId by remember(target) { mutableStateOf<String?>(null) }
    var codeInput by remember(target) { mutableStateOf("") }
    var busy by remember(target) { mutableStateOf(false) }
    var errorText by remember(target) { mutableStateOf<String?>(null) }

    val titleText = when (target) {
        is HubOAuthTarget.McpServer -> "授权 ${target.displayName}"
        is HubOAuthTarget.PluginProvider -> "授权 ${target.provider.displayName}"
    }
    val isConnected = when (target) {
        is HubOAuthTarget.McpServer -> target.hasAuthToken
        is HubOAuthTarget.PluginProvider -> target.provider.accounts.isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.card,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (isConnected) "已授权" else "待登录",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (isConnected) palette.success else palette.secondaryText,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "手机远程授权采用一次性授权码流程：先在浏览器完成登录，再把回调页提供的授权码粘贴到下方提交。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )

                // 插件多账号列表（切换默认号 / 退出账号）
                if (target is HubOAuthTarget.PluginProvider && target.provider.accounts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "已绑定账号",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.mutedText,
                        )
                        target.provider.accounts.forEach { acc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(9.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = acc.label?.takeIf { it.isNotBlank() }
                                            ?: acc.email?.takeIf { it.isNotBlank() }
                                            ?: acc.accountId,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (acc.isDefault) {
                                        Text(
                                            text = "当前默认账号",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.success,
                                        )
                                    }
                                }
                                if (!acc.isDefault) {
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            scope.launch {
                                                val creds = store.currentCreds() ?: return@launch
                                                busy = true
                                                errorText = null
                                                runCatching {
                                                    store.api.setDefaultHubPluginAuthAccount(
                                                        creds,
                                                        target.provider.plugin,
                                                        target.provider.provider,
                                                        acc.accountId,
                                                    )
                                                }.onSuccess {
                                                    Toast.makeText(context, "已设为默认账号", Toast.LENGTH_SHORT).show()
                                                    onCompleted()
                                                }.onFailure { e -> errorText = e.message ?: "切换失败" }
                                                busy = false
                                            }
                                        },
                                    ) {
                                        Text("设默认", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            val creds = store.currentCreds() ?: return@launch
                                            busy = true
                                            errorText = null
                                            runCatching {
                                                store.api.signOutHubPluginAuth(
                                                    creds,
                                                    target.provider.plugin,
                                                    target.provider.provider,
                                                    acc.accountId,
                                                )
                                            }.onSuccess {
                                                Toast.makeText(context, "已退出该账号", Toast.LENGTH_SHORT).show()
                                                onCompleted()
                                            }.onFailure { e -> errorText = e.message ?: "退出失败" }
                                            busy = false
                                        }
                                    },
                                ) {
                                    Text("退出", style = MaterialTheme.typography.labelSmall, color = palette.danger)
                                }
                            }
                        }
                    }
                }

                // Step 1: 获取并打开授权链接
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                busy = true
                                errorText = null
                                runCatching {
                                    when (target) {
                                        is HubOAuthTarget.McpServer ->
                                            store.api.startHubMcpOAuth(creds, target.hubServerName)
                                        is HubOAuthTarget.PluginProvider ->
                                            store.api.startHubPluginAuth(
                                                creds = creds,
                                                plugin = target.provider.plugin,
                                                provider = target.provider.provider,
                                                addAccount = target.provider.accounts.isNotEmpty(),
                                            )
                                    }
                                }.onSuccess { res ->
                                    authUrl = res.authUrl
                                    pendingAccountId = res.accountId
                                    if (res.authUrl.isNotBlank()) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(res.authUrl)),
                                            )
                                        }
                                    }
                                }.onFailure { e ->
                                    errorText = e.message ?: "获取授权链接失败"
                                }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (authUrl.isBlank()) "获取并打开授权页" else "重新打开授权页",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (authUrl.isNotBlank()) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("oauth-url", authUrl))
                                Toast.makeText(context, "已复制授权链接", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制链接",
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }

                if (authUrl.isNotBlank()) {
                    Text(
                        text = authUrl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono, fontSize = 10.sp),
                        color = palette.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Step 2: 粘贴授权码并提交
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    enabled = !busy,
                    label = { Text("粘贴一次性授权码或凭据") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.danger,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (target is HubOAuthTarget.McpServer && target.hasAuthToken) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    val creds = store.currentCreds() ?: return@launch
                                    busy = true
                                    errorText = null
                                    runCatching {
                                        store.api.disconnectHubMcpOAuth(creds, target.hubServerName)
                                    }.onSuccess {
                                        Toast.makeText(context, "已断开 ${target.displayName} 授权", Toast.LENGTH_SHORT).show()
                                        onCompleted()
                                        onDismiss()
                                    }.onFailure { e ->
                                        errorText = e.message ?: "断开授权失败"
                                    }
                                    busy = false
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("断开授权", style = MaterialTheme.typography.labelMedium, color = palette.danger)
                        }
                    }
                    Button(
                        enabled = !busy && codeInput.trim().isNotEmpty(),
                        onClick = {
                            scope.launch {
                                val creds = store.currentCreds() ?: return@launch
                                busy = true
                                errorText = null
                                runCatching {
                                    when (target) {
                                        is HubOAuthTarget.McpServer ->
                                            store.api.completeHubMcpOAuth(creds, target.hubServerName, codeInput.trim())
                                        is HubOAuthTarget.PluginProvider ->
                                            store.api.completeHubPluginAuth(
                                                creds = creds,
                                                plugin = target.provider.plugin,
                                                provider = target.provider.provider,
                                                secret = codeInput.trim(),
                                                accountId = pendingAccountId,
                                                addAccount = target.provider.accounts.isNotEmpty(),
                                            )
                                    }
                                }.onSuccess {
                                    Toast.makeText(context, "授权已完成", Toast.LENGTH_SHORT).show()
                                    onCompleted()
                                    onDismiss()
                                }.onFailure { e ->
                                    errorText = e.message ?: "提交授权码失败"
                                }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.foreground,
                            contentColor = palette.canvas,
                        ),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.canvas,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (busy) "提交中…" else "提交授权码", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("关闭", color = palette.secondaryText)
            }
        },
    )
}

/**
 * 静墨风 Hub 后台任务监控卡片（展示 `ListBackgroundTasks` 实时运行中的守护进程/长耗时任务）。
 */
@Composable
fun HubBackgroundTasksCard(
    hubConnected: Boolean,
    tasks: List<HubBackgroundTaskInfo>,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !hubConnected -> palette.mutedText
                                tasks.isNotEmpty() -> palette.success
                                else -> palette.secondaryText.copy(alpha = 0.5f)
                            },
                        ),
                )
                Text(
                    text = "Hub 后台任务",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                if (tasks.isNotEmpty()) {
                    Text(
                        text = "${tasks.size}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = mono,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.secondaryText,
                    )
                }
            }
            IconButton(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.size(28.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.6.dp,
                        color = palette.secondaryText,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新后台任务",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (!hubConnected) {
            Text(
                text = "本机 Antigravity Hub 未在线，暂无法读取后台任务。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else if (tasks.isEmpty()) {
            Text(
                text = "当前无运行中的 Hub 后台任务。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tasks.forEach { task ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(9.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = task.title.ifBlank { task.toolName },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    toolDisplayName(task.toolName),
                                    task.conversationId.takeIf { it.isNotBlank() }?.take(8),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (task.isDaemon) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "常驻",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 静墨风备用额度重置券条（仅在账号存在可用 `bankedResets` 时展示，带二次确认防误触）。
 */
@Composable
fun HubBankedQuotaResetsStrip(
    resets: List<AgyBankedQuotaReset>,
    claimingResetId: String?,
    onConfirmClaim: (AgyBankedQuotaReset) -> Unit,
) {
    if (resets.isEmpty()) return
    val palette = LocalKeyCodePalette.current
    val mono = LocalCodeFontFamily.current
    var pendingConfirm by remember { mutableStateOf<AgyBankedQuotaReset?>(null) }

    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "可用额度重置券 (${resets.sumOf { it.remainingCount }})",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = palette.secondaryText,
        )
        resets.forEach { reset ->
            val isClaiming = claimingResetId == reset.resetId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = reset.displayLabel.ifBlank { "额度重置券" },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append("剩余 ${reset.remainingCount} 次")
                            reset.expireTime?.take(10)?.let { append(" · 有效期至 $it") }
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = mono,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.mutedText,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (reset.claimable && !isClaiming) palette.foreground else palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(8.dp))
                        .clickable(enabled = reset.claimable && claimingResetId == null) {
                            pendingConfirm = reset
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (isClaiming) "重置中…" else "立即重置",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (reset.claimable && !isClaiming) palette.canvas else palette.mutedText,
                    )
                }
            }
        }
    }

    pendingConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            containerColor = palette.card,
            title = {
                Text(
                    text = "确认使用额度重置券？",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            },
            text = {
                Text(
                    text = "将消耗 1 次「${target.displayLabel}」（当前剩余 ${target.remainingCount} 次），立即刷新对应模型窗口配额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = target
                        pendingConfirm = null
                        onConfirmClaim(chosen)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.foreground,
                        contentColor = palette.canvas,
                    ),
                ) {
                    Text("确认重置")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) {
                    Text("取消", color = palette.secondaryText)
                }
            },
        )
    }
}
