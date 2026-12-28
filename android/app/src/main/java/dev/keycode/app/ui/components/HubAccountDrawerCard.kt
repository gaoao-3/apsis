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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.HubAccountItemDto
import dev.keycode.app.data.HubAccountsStateResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

private val AccountAvatarColors = listOf(
    Color(0xFFE66A1F), // Warm Orange (matches screenshot)
    Color(0xFF2563EB), // Royal Blue
    Color(0xFF0D9488), // Teal
    Color(0xFF7C3AED), // Violet
    Color(0xFFD97706), // Amber
    Color(0xFF059669), // Emerald
)

private fun avatarColorFor(seed: String): Color {
    if (seed.isBlank()) return AccountAvatarColors[0]
    val idx = (seed.lowercase().hashCode() and 0x7fffffff) % AccountAvatarColors.size
    return AccountAvatarColors[idx]
}

private fun avatarInitialFor(account: HubAccountItemDto?, fallbackName: String): String {
    val src = account?.label?.trim()?.takeIf { it.isNotEmpty() }
        ?: account?.email?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackName.trim().ifEmpty { "A" }
    return src.first().uppercaseChar().toString()
}

private fun accountDisplayTitle(account: HubAccountItemDto?, fallbackHostname: String): String {
    if (account == null) return fallbackHostname.ifBlank { "未登录 Hub 账号" }
    val label = account.label?.trim().orEmpty()
    if (label.isNotEmpty()) return label
    return account.email.substringBefore("@").ifBlank { account.email }
}

private fun accountSubtitle(
    account: HubAccountItemDto?,
    connectionState: ConnectionState,
    latencyMs: Long?,
): String {
    if (account != null) {
        val typeText = if (account.accountType == "gmail") "Gmail" else "企业/域名"
        val domain = account.hd?.takeIf { it.isNotBlank() } ?: account.email.substringAfter("@", "")
        return if (domain.isNotBlank() && account.accountType != "gmail") {
            "$typeText · $domain"
        } else {
            typeText
        }
    }
    return when {
        connectionState == ConnectionState.CONNECTED && latencyMs != null -> "在线 · ${latencyMs}ms"
        connectionState == ConnectionState.CONNECTED -> "点击切换或添加账号"
        connectionState == ConnectionState.CONNECTING -> "连接中…"
        else -> "离线"
    }
}

/**
 * 侧边抽屉底部的账号切号卡片：
 * 左侧圆形首字母头像 + 主标题/副标题（点击弹出自由切号面板），右侧设置齿轮图标（点击进设置页）。
 */
@Composable
fun HubAccountDrawerCard(
    activeAccount: HubAccountItemDto?,
    accountCount: Int,
    connectionState: ConnectionState,
    hostname: String,
    latencyMs: Long?,
    isSwitching: Boolean,
    onOpenSwitcher: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(16.dp)
    val initial = avatarInitialFor(activeAccount, hostname)
    val avatarBg = avatarColorFor(activeAccount?.email ?: hostname)
    val title = accountDisplayTitle(activeAccount, hostname)
    val subtitle = if (isSwitching) {
        "正在切换账号…"
    } else {
        val base = accountSubtitle(activeAccount, connectionState, latencyMs)
        if (accountCount > 1 && activeAccount != null) "$base · 共${accountCount}号" else base
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.8.dp, palette.hairline, cardShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenSwitcher()
            }
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(avatarBg),
            contentAlignment = Alignment.Center,
        ) {
            if (isSwitching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenSettings()
            },
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "设置",
                tint = palette.secondaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubAccountSwitcherSheet(
    store: KeyCodeStore,
    state: HubAccountsStateResponse?,
    hostname: String,
    connectionState: ConnectionState,
    latencyMs: Long?,
    onStateUpdated: (HubAccountsStateResponse) -> Unit,
    onOpenHost: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var busyMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var newLabelInput by remember { mutableStateOf("") }
    var authCodeInput by remember { mutableStateOf("") }
    var editingAccount by remember { mutableStateOf<HubAccountItemDto?>(null) }
    var deletingAccount by remember { mutableStateOf<HubAccountItemDto?>(null) }
    var editLabelDraft by remember { mutableStateOf("") }

    fun showToast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    fun runAction(loadingText: String, block: suspend () -> HubAccountsStateResponse) {
        if (busyMessage != null) return
        scope.launch {
            busyMessage = loadingText
            errorMessage = null
            val res = runCatching { block() }
            busyMessage = null
            res.onSuccess { updated ->
                onStateUpdated(updated)
                store.refreshBootstrap()
            }.onFailure { err ->
                errorMessage = err.message ?: "操作失败"
            }
        }
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row: title + host chip + refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hub 多账号切换",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.foreground,
                    )
                    val modelCount = state?.availableModels?.size ?: 0
                    Text(
                        text = if (modelCount > 0) "当前账号可用模型 $modelCount 个" else "Gmail 与企业/域名邮箱自由切换",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }

                val connDot = when (connectionState) {
                    ConnectionState.CONNECTED -> palette.success
                    ConnectionState.CONNECTING -> palette.warning
                    else -> palette.danger
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                        .clickable {
                            onDismiss()
                            onOpenHost()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(connDot),
                    )
                    Text(
                        text = buildString {
                            append(hostname.ifBlank { "宿主机" })
                            if (connectionState == ConnectionState.CONNECTED && latencyMs != null) {
                                append(" · ${latencyMs}ms")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    enabled = busyMessage == null,
                    onClick = {
                        runAction("刷新账号列表…") {
                            val creds = store.currentCreds() ?: error("未连接宿主机")
                            store.api.fetchHubAccounts(creds)
                        }
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (busyMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.well)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = busyMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.foreground,
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.danger.copy(alpha = 0.10f))
                        .border(0.75.dp, palette.danger.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                }
            }

            // Accounts list
            val accounts = state?.accounts.orEmpty()
            if (state == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "正在加载账号列表…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                }
            } else if (accounts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = "暂无已保存的 Hub 账号，点击下方添加新账号即可。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    accounts.forEach { acc ->
                        val shape = RoundedCornerShape(14.dp)
                        val borderColor = if (acc.isActive) palette.accent else palette.hairline
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(palette.card)
                                .border(if (acc.isActive) 1.2.dp else 0.75.dp, borderColor, shape)
                                .clickable(enabled = !acc.isActive && busyMessage == null) {
                                    runAction("正在切换到 ${acc.email}（约 3~5 秒）…") {
                                        val creds = store.currentCreds() ?: error("未连接宿主机")
                                        val updated = store.api.switchHubAccount(creds, acc.id)
                                        showToast("已切换到 ${acc.email}")
                                        updated
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(avatarColorFor(acc.email)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = avatarInitialFor(acc, acc.email),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = acc.label?.takeIf { it.isNotBlank() } ?: acc.email,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    val tagText = if (acc.accountType == "gmail") "Gmail" else "企业"
                                    val tagColor = if (acc.accountType == "gmail") Color(0xFF2563EB) else Color(0xFFD97706)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(tagColor.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = tagText,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = tagColor,
                                        )
                                    }
                                }
                                if (!acc.label.isNullOrBlank()) {
                                    Text(
                                        text = acc.email,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (acc.isActive) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(palette.success.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "当前使用中",
                                        tint = palette.success,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            IconButton(
                                enabled = busyMessage == null,
                                onClick = {
                                    editingAccount = acc
                                    editLabelDraft = acc.label.orEmpty()
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "改备注",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }

                            if (!acc.isActive) {
                                IconButton(
                                    enabled = busyMessage == null,
                                    onClick = { deletingAccount = acc },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "删除账号",
                                        tint = palette.danger,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Add new account section
            val pending = state?.pendingLogin?.takeIf { it.active && it.authUrl.isNotBlank() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.card)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "添加新账号（Gmail / 企业邮箱）",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )

                if (pending == null) {
                    OutlinedTextField(
                        value = newLabelInput,
                        onValueChange = { newLabelInput = it },
                        singleLine = true,
                        label = { Text("可选备注（例如：主力 Gmail / 企业号2）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = busyMessage == null,
                        onClick = {
                            runAction("正在向平板 Hub 申请无头登录链接…") {
                                val creds = store.currentCreds() ?: error("未连接宿主机")
                                store.api.startHubAccountLogin(creds, newLabelInput.trim().ifBlank { null })
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("获取 Google 授权链接")
                    }
                } else {
                    Text(
                        text = "请在 5 分钟内打开授权页完成登录，然后粘贴授权码（或完整回调 URL）：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.well)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = pending.authUrl,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            color = palette.secondaryText,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pending.authUrl)))
                                }.onFailure {
                                    showToast("无法打开浏览器，请点击复制链接")
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("打开授权页")
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("hub_auth_url", pending.authUrl))
                                showToast("已复制授权链接")
                            },
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("复制")
                        }
                    }

                    OutlinedTextField(
                        value = authCodeInput,
                        onValueChange = { authCodeInput = it },
                        minLines = 2,
                        maxLines = 3,
                        label = { Text("粘贴授权码（4/0A...）或回调 URL") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = busyMessage == null,
                            onClick = {
                                runAction("正在取消并恢复原账号…") {
                                    val creds = store.currentCreds() ?: error("未连接宿主机")
                                    val updated = store.api.cancelHubAccountLogin(creds)
                                    authCodeInput = ""
                                    updated
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("取消并恢复")
                        }
                        Button(
                            enabled = busyMessage == null && authCodeInput.isNotBlank(),
                            onClick = {
                                val code = authCodeInput.trim()
                                runAction("正在提交授权码并启用新账号…") {
                                    val creds = store.currentCreds() ?: error("未连接宿主机")
                                    val updated = store.api.submitHubAccountLoginCode(creds, code)
                                    authCodeInput = ""
                                    newLabelInput = ""
                                    showToast("已添加并切换到 ${updated.account?.email ?: "新账号"}")
                                    updated
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("提交并启用")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    val targetEdit = editingAccount
    if (targetEdit != null) {
        AlertDialog(
            onDismissRequest = { editingAccount = null },
            title = { Text("修改账号备注") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = targetEdit.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                    OutlinedTextField(
                        value = editLabelDraft,
                        onValueChange = { editLabelDraft = it },
                        singleLine = true,
                        label = { Text("备注名（留空清除）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val accId = targetEdit.id
                        val nextLabel = editLabelDraft.trim()
                        editingAccount = null
                        runAction("正在更新备注…") {
                            val creds = store.currentCreds() ?: error("未连接宿主机")
                            store.api.updateHubAccountLabel(creds, accId, nextLabel.ifBlank { null })
                        }
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingAccount = null }) {
                    Text("取消")
                }
            },
        )
    }

    val targetDelete = deletingAccount
    if (targetDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingAccount = null },
            title = { Text("移除 Hub 账号") },
            text = {
                Text(
                    text = "将从本地账号池移除 ${targetDelete.email}，不会注销该 Google 账号本身。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val acc = targetDelete
                        deletingAccount = null
                        runAction("正在移除 ${acc.email}…") {
                            val creds = store.currentCreds() ?: error("未连接宿主机")
                            val updated = store.api.removeHubAccount(creds, acc.id)
                            showToast("已移除 ${acc.email}")
                            updated
                        }
                    },
                ) {
                    Text("移除", color = palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingAccount = null }) {
                    Text("取消")
                }
            },
        )
    }
}
