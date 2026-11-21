package dev.keycode.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.TsnetTunnel
import kotlinx.coroutines.launch

@Composable
fun PairingScreen(
    store: KeyCodeStore,
    initialUrl: String = "",
    initialCode: String = "",
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val state by store.state.collectAsState()

    var hostUrl by remember(initialUrl) { mutableStateOf(initialUrl.ifBlank { "http://127.0.0.1:3888" }) }
    var code by remember(initialCode) { mutableStateOf(initialCode) }
    var probeStatus by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }

    fun submitPair(targetUrl: String, targetCode: String) {
        if (targetUrl.isBlank() || targetCode.isBlank()) {
            errorMsg = "请填写服务器地址和配对码"
            return
        }
        scope.launch {
            connecting = true
            errorMsg = null
            val res = store.pairWithHost(targetUrl, targetCode)
            connecting = false
            res.onFailure {
                errorMsg = it.message ?: "配对失败，请核对地址与配对码"
            }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val content = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = store.parsePairingInput(content)
        if (parsed != null) {
            hostUrl = parsed.first
            code = parsed.second
            submitPair(parsed.first, parsed.second)
        } else {
            errorMsg = "二维码格式不是有效的 KeyCode 配对链接"
        }
    }

    val launchScanner = {
        val opts = ScanOptions().apply {
            setPrompt("对准电脑终端里的 KeyCode 配对二维码")
            setBeepEnabled(false)
            setOrientationLocked(true)
        }
        scanLauncher.launch(opts)
    }

    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchScanner()
        else Toast.makeText(context, "需要相机权限才能扫描二维码", Toast.LENGTH_SHORT).show()
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = "KeyCode",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "随身编程助手 · 直连你的本地主机",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "配对开发主机",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                launchScanner()
                            } else {
                                camPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("扫码配对")
                    }

                    OutlinedButton(
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty().trim()
                            val parsed = store.parsePairingInput(clip)
                            if (parsed != null) {
                                hostUrl = parsed.first
                                code = parsed.second
                                Toast.makeText(context, "已从剪贴板识别配对链接", Toast.LENGTH_SHORT).show()
                            } else if (clip.isNotEmpty()) {
                                code = clip
                            } else {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("粘贴链接")
                    }
                }

                OutlinedTextField(
                    value = hostUrl,
                    onValueChange = {
                        hostUrl = it
                        probeStatus = null
                    },
                    label = { Text("服务器地址") },
                    placeholder = { Text("http://100.x.x.x:3888 或 http://127.0.0.1:3888") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase() },
                    label = { Text("一次性配对码") },
                    placeholder = { Text("在电脑端运行 pair 命令获取") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (probeStatus != null) {
                    Text(
                        text = probeStatus!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                errorMsg = null
                                probeStatus = "正在探测…"
                                runCatching {
                                    val normalized = hostUrl.trim().trimEnd('/').let {
                                        if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
                                    }
                                    store.api.probeHealth(normalized)
                                }.onSuccess {
                                    probeStatus = "主机在线：${it.hostname} (v${it.version})"
                                }.onFailure {
                                    probeStatus = null
                                    errorMsg = "无法连接主机：${it.message}"
                                }
                            }
                        },
                    ) {
                        Text("测试连通")
                    }

                    Button(
                        onClick = { submitPair(hostUrl, code) },
                        enabled = !connecting,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (connecting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("连接并配对")
                    }
                }
            }

            // 内置 Tailscale：不装官方 App 也能进 tailnet（tsnet userspace，不占 VPN 槽）
            val tsnet = state.tsnetStatus
            var authKey by remember { mutableStateOf(state.preferences.tsnetAuthKey) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.fillMaxWidth(0.78f)) {
                        Text(
                            text = "内置 Tailscale",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            text = when (tsnet.phase) {
                                TsnetTunnel.Phase.READY -> "已就绪 · ${tsnet.address ?: ""}"
                                TsnetTunnel.Phase.STARTING -> "连接中…（首次约 30-60 秒）"
                                TsnetTunnel.Phase.NEEDS_LOGIN -> "需要浏览器授权"
                                TsnetTunnel.Phase.FAILED -> "启动失败：${tsnet.message ?: "未知错误"}"
                                TsnetTunnel.Phase.STOPPED -> "开启后无需安装 Tailscale App"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.preferences.tsnetEnabled,
                        onCheckedChange = { on ->
                            scope.launch {
                                store.prefs.setTsnetEnabled(on)
                                if (on) store.startTsnetTunnel() else store.stopTsnetTunnel()
                            }
                        },
                    )
                }
                if (state.preferences.tsnetEnabled) {
                    OutlinedTextField(
                        value = authKey,
                        onValueChange = { authKey = it },
                        label = { Text("预授权 key（tskey-auth-…）") },
                        placeholder = { Text("留空则走浏览器交互授权") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch { store.prefs.setTsnetAuthKey(authKey) }
                                store.startTsnetTunnel()
                            },
                        ) { Text("启动隧道") }
                        OutlinedButton(onClick = { store.stopTsnetTunnel() }) { Text("停止") }
                    }
                    tsnet.authUrl?.takeIf { it.isNotBlank() }?.let { url ->
                        Text(
                            text = "在浏览器打开以授权：$url",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    tsnet.message?.takeIf { it.isNotBlank() && tsnet.phase != TsnetTunnel.Phase.FAILED }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "如何在电脑端生成配对码？",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "node src/index.ts pair",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "支持局域网 IP、Tailscale IP 或 USB adb reverse (127.0.0.1:3888)。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
