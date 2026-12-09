package dev.keycode.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.service.AppUpdateController
import dev.keycode.app.service.AppUpdateState
import dev.keycode.app.ui.theme.LocalKeyCodePalette

@Composable
fun AppUpdateDialog(
    controller: AppUpdateController,
) {
    val visible by controller.dialogVisible.collectAsState()
    val state by controller.state.collectAsState()
    if (!visible) return

    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val isHakimi = LocalUiMaterialStyle.current == UiMaterialStyle.ANIME_HAKIMI
    fun hakimiIcon(stateKey: String): (@Composable () -> Unit)? =
        if (isHakimi) {
            {
                HakimiGeminiAvatar(
                    size = 58.dp,
                    dark = dark,
                    mood = resolveHakimiUpdateMood(stateKey),
                )
            }
        } else {
            null
        }

    when (val s = state) {
        is AppUpdateState.Checking -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("checking"),
                title = { Text(if (isHakimi) "哈基米正在侦查新版本…" else "正在检查更新…") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("正在从 GitHub Releases 查询最新版本", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { controller.dismissDialog() }) { Text("后台等待") }
                },
            )
        }

        is AppUpdateState.UpToDate -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("up_to_date"),
                title = { Text(if (isHakimi) "已是最新版啦 ✦" else "已是最新版本") },
                text = { Text("当前安装版本 v${BuildConfig.VERSION_NAME} 已是最新。") },
                confirmButton = {
                    Button(onClick = { controller.dismissDialog() }) { Text("知道了") }
                },
            )
        }

        is AppUpdateState.Available -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("available"),
                title = { Text(if (isHakimi) "发现新版本 v${s.release.version} ✦" else "发现新版本 v${s.release.version}") },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val sizeMb = if (s.release.sizeBytes > 0L) {
                            String.format("%.1f MB", s.release.sizeBytes / (1024f * 1024f))
                        } else {
                            ""
                        }
                        Text(
                            text = "当前 v${BuildConfig.VERSION_NAME} → 新版 v${s.release.version}" +
                                if (sizeMb.isNotEmpty()) " ($sizeMb)" else "",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                        if (s.release.notes.isNotBlank()) {
                            Text(
                                text = s.release.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryText,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { controller.downloadAndInstall(s.release) }) {
                        Text("立即下载并安装")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { controller.skipVersion(s.release.version) }) {
                            Text("跳过此版")
                        }
                        TextButton(onClick = { controller.dismissDialog() }) {
                            Text("稍后")
                        }
                    }
                },
            )
        }

        is AppUpdateState.Downloading -> {
            val pct = (s.progress * 100f).toInt()
            val doneMb = s.downloadedBytes / (1024f * 1024f)
            val totalMb = s.totalBytes / (1024f * 1024f)
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("downloading"),
                title = { Text("正在下载 v${s.release.version}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(
                            progress = { s.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = if (s.totalBytes > 0L) {
                                String.format("%.1f / %.1f MB (%d%%)", doneMb, totalMb, pct)
                            } else {
                                String.format("已下载 %.1f MB…", doneMb)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { controller.dismissDialog() }) { Text("后台下载") }
                },
                dismissButton = {
                    TextButton(onClick = { controller.cancelDownload() }) { Text("取消") }
                },
            )
        }

        is AppUpdateState.Verifying -> {
            AlertDialog(
                onDismissRequest = {},
                icon = hakimiIcon("verifying"),
                title = { Text("正在校验安装包…") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("正在校验 SHA-256 完整性摘要", style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {},
            )
        }

        is AppUpdateState.NeedsInstallPermission -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("permission"),
                title = { Text(if (isHakimi) "需要安装权限 !" else "需要安装应用权限") },
                text = { Text("安装包已下载完成，请在系统设置中允许 Apsis 安装未知来源应用，返回后将自动继续安装。") },
                confirmButton = {
                    Button(onClick = { controller.openInstallPermissionSettings() }) {
                        Text("前往开启")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { controller.dismissDialog() }) { Text("取消") }
                },
            )
        }

        is AppUpdateState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("ready"),
                title = { Text(if (isHakimi) "安装包已就绪 ✦" else "安装包已就绪") },
                text = { Text("v${s.release.version} 已准备好，如果系统安装界面未弹出，可点击下方重试。") },
                confirmButton = {
                    Button(onClick = { controller.retryInstall() }) { Text("拉起安装器") }
                },
                dismissButton = {
                    TextButton(onClick = { controller.dismissDialog() }) { Text("关闭") }
                },
            )
        }

        is AppUpdateState.Failed -> {
            AlertDialog(
                onDismissRequest = { controller.dismissDialog() },
                icon = hakimiIcon("failed"),
                title = { Text(if (isHakimi) "更新失败啦 >_<" else "更新失败") },
                text = { Text(s.message, style = MaterialTheme.typography.bodySmall) },
                confirmButton = {
                    Button(onClick = { controller.retryInstall() }) { Text("重试") }
                },
                dismissButton = {
                    TextButton(onClick = { controller.dismissDialog() }) { Text("关闭") }
                },
            )
        }

        AppUpdateState.Idle -> Unit
    }
}
