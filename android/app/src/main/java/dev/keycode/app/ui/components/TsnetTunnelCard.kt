package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.TsnetTunnel
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

/**
 * 内置 Tailscale（tsnet）控制面板，在配对页与设置主机页复用。
 */
@Composable
fun TsnetTunnelCard(
    store: KeyCodeStore,
    tsnetStatus: TsnetTunnel.Status,
    enabled: Boolean,
    savedAuthKey: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalKeyCodePalette.current

    var authKey by remember(savedAuthKey) { mutableStateOf(savedAuthKey) }
    var revealKey by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var logsSnapshot by remember { mutableStateOf("") }

    val dotColor =
        when (tsnetStatus.phase) {
            TsnetTunnel.Phase.READY -> palette.success
            TsnetTunnel.Phase.STARTING, TsnetTunnel.Phase.NEEDS_LOGIN -> palette.warning
            TsnetTunnel.Phase.FAILED -> palette.danger
            TsnetTunnel.Phase.STOPPED -> palette.mutedText
        }

    val statusText =
        when (tsnetStatus.phase) {
            TsnetTunnel.Phase.READY -> {
                val addr = tsnetStatus.address ?: "已分配地址"
                val port = tsnetStatus.proxyPort?.let { " · SOCKS :$it" }.orEmpty()
                "已就绪 · $addr$port"
            }
            TsnetTunnel.Phase.STARTING -> "连接中…（首次预热约 30–60 秒）"
            TsnetTunnel.Phase.NEEDS_LOGIN -> "需要浏览器授权"
            TsnetTunnel.Phase.FAILED -> "启动失败：${tsnetStatus.message ?: "未知错误"}"
            TsnetTunnel.Phase.STOPPED -> "开启后无需安装官方 Tailscale App（不占 VPN 槽）"
        }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusDot(dotColor)
                    Text(
                        text = "内置 Tailscale",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    scope.launch {
                        store.prefs.setTsnetEnabled(on)
                        if (on) {
                            store.prefs.setTsnetAuthKey(authKey)
                            store.startTsnetTunnel()
                        } else {
                            store.stopTsnetTunnel()
                        }
                    }
                },
            )
        }

        if (enabled) {
            OutlinedTextField(
                value = authKey,
                onValueChange = { authKey = it },
                label = { Text("预授权 key（tskey-auth-…）") },
                placeholder = { Text("留空则走浏览器交互授权") },
                singleLine = true,
                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { revealKey = !revealKey }) {
                        Icon(
                            imageVector = if (revealKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (revealKey) "隐藏 key" else "显示 key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            store.prefs.setTsnetAuthKey(authKey)
                            store.startTsnetTunnel(forceRestart = tsnetStatus.phase != TsnetTunnel.Phase.STOPPED)
                        }
                    },
                ) {
                    Text(
                        if (tsnetStatus.phase == TsnetTunnel.Phase.READY || tsnetStatus.phase == TsnetTunnel.Phase.STARTING) {
                            "重连隧道"
                        } else {
                            "启动隧道"
                        },
                    )
                }

                OutlinedButton(
                    onClick = { store.stopTsnetTunnel() },
                    enabled = tsnetStatus.phase != TsnetTunnel.Phase.STOPPED,
                ) {
                    Text("停止")
                }

                Spacer(Modifier.weight(1f))

                TextButton(
                    onClick = {
                        logsSnapshot = TsnetTunnel.logs().ifBlank { "暂无 tsnet 日志" }
                        showLogsDialog = true
                    },
                ) {
                    Text("日志")
                }
            }

            tsnetStatus.authUrl?.takeIf { it.isNotBlank() }?.let { url ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.12f))
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                Toast.makeText(context, "无法打开浏览器，请复制链接手动授权", Toast.LENGTH_SHORT).show()
                            }
                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "点击前往浏览器授权",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            copyToClipboard(context, "Tailscale Auth URL", url)
                            Toast.makeText(context, "已复制授权链接", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制授权链接",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            tsnetStatus.message?.takeIf { it.isNotBlank() && tsnetStatus.phase != TsnetTunnel.Phase.FAILED }?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        }
    }

    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = { Text("内置 Tailscale 日志") },
            text = {
                Text(
                    text = logsSnapshot,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        copyToClipboard(context, "tsnet logs", logsSnapshot)
                        Toast.makeText(context, "已复制日志", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text("复制")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogsDialog = false }) {
                    Text("关闭")
                }
            },
        )
    }
}

private fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
