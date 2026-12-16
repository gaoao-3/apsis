package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ApiException
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.PiPackageActionResponse
import dev.keycode.app.data.PiPackageInfo
import dev.keycode.app.data.PiPackagesOverview
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

internal fun formatPiPackageVersionBadge(pkg: PiPackageInfo): String =
    when {
        pkg.kind == "npm" && pkg.updateAvailable && !pkg.installedVersion.isNullOrBlank() && !pkg.latestVersion.isNullOrBlank() ->
            "v${pkg.installedVersion} → v${pkg.latestVersion}"
        pkg.kind == "npm" && !pkg.installedVersion.isNullOrBlank() ->
            "v${pkg.installedVersion}"
        pkg.kind == "git" -> "Git 源"
        pkg.kind == "local" -> if (pkg.installed) "本地路径" else "路径缺失"
        else -> if (pkg.installed) "已安装" else "未安装"
    }

internal fun summarizePiPackagesHeader(overview: PiPackagesOverview?): String {
    if (overview == null) return "管理 settings.json 插件、本地扩展与更新"
    return buildString {
        append("${overview.packages.size} 个插件")
        if (overview.updatableCount > 0) {
            append(" · ${overview.updatableCount} 个可更新")
        } else if (overview.packages.isNotEmpty()) {
            append(" · 均为最新")
        }
        val extras = buildList {
            if (overview.localExtensions.isNotEmpty()) add("${overview.localExtensions.size} 扩展")
            if (overview.mcpServers.isNotEmpty()) add("${overview.mcpServers.size} MCP")
            if (overview.skillsCount > 0) add("${overview.skillsCount} 技能")
        }
        if (extras.isNotEmpty()) {
            append(" · ${extras.joinToString(" / ")}")
        }
    }
}

private sealed interface PiPendingForceAction {
    data class UpdateAll(val runningCount: Int) : PiPendingForceAction
    data class UpdateOne(val pkg: PiPackageInfo, val runningCount: Int) : PiPendingForceAction
    data class RemoveOne(val pkg: PiPackageInfo, val runningCount: Int) : PiPendingForceAction
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PiPackagesSection(
    store: KeyCodeStore,
    overview: PiPackagesOverview?,
    loading: Boolean,
    error: String?,
    onRefresh: (Boolean) -> Unit,
    onOverviewChanged: (PiPackagesOverview) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Pi 插件与扩展",
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var mutatingAll by remember { mutableStateOf(false) }
    var mutatingSources by remember { mutableStateOf(setOf<String>()) }
    var lastAction by remember { mutableStateOf<PiPackageActionResponse?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var installSourceInput by remember { mutableStateOf("") }
    var installingSource by remember { mutableStateOf(false) }
    var confirmRemovePkg by remember { mutableStateOf<PiPackageInfo?>(null) }
    var pendingForce by remember { mutableStateOf<PiPendingForceAction?>(null) }
    var showExtras by remember { mutableStateOf(false) }
    var showOutputLog by remember { mutableStateOf(false) }

    val busy = loading || mutatingAll || installingSource || mutatingSources.isNotEmpty()

    fun runUpdateAll(force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (mutatingAll) return
        mutatingAll = true
        scope.launch {
            runCatching { store.api.updateAllPiPackages(creds, force = force) }
                .onSuccess { resp ->
                    lastAction = resp
                    onOverviewChanged(resp.overview)
                    Toast.makeText(context, resp.message, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    if (err is ApiException && err.code == 409 && !force && err.message.contains("活跃会话")) {
                        pendingForce = PiPendingForceAction.UpdateAll(1)
                    } else {
                        Toast.makeText(context, err.message ?: "更新 Pi 插件失败", Toast.LENGTH_LONG).show()
                    }
                }
            mutatingAll = false
        }
    }

    fun runUpdateOne(pkg: PiPackageInfo, force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (pkg.source in mutatingSources) return
        mutatingSources = mutatingSources + pkg.source
        scope.launch {
            runCatching { store.api.updatePiPackage(creds, pkg.source, force = force) }
                .onSuccess { resp ->
                    lastAction = resp
                    onOverviewChanged(resp.overview)
                    Toast.makeText(context, resp.message, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    if (err is ApiException && err.code == 409 && !force && err.message.contains("活跃会话")) {
                        pendingForce = PiPendingForceAction.UpdateOne(pkg, 1)
                    } else {
                        Toast.makeText(context, err.message ?: "更新插件失败", Toast.LENGTH_LONG).show()
                    }
                }
            mutatingSources = mutatingSources - pkg.source
        }
    }

    fun runRemoveOne(pkg: PiPackageInfo, force: Boolean) {
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        if (pkg.source in mutatingSources) return
        mutatingSources = mutatingSources + pkg.source
        scope.launch {
            runCatching { store.api.removePiPackage(creds, pkg.source, force = force) }
                .onSuccess { resp ->
                    lastAction = resp
                    onOverviewChanged(resp.overview)
                    Toast.makeText(context, resp.message, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    if (err is ApiException && err.code == 409 && !force && err.message.contains("活跃会话")) {
                        pendingForce = PiPendingForceAction.RemoveOne(pkg, 1)
                    } else {
                        Toast.makeText(context, err.message ?: "移除插件失败", Toast.LENGTH_LONG).show()
                    }
                }
            mutatingSources = mutatingSources - pkg.source
        }
    }

    fun runInstall() {
        val trimmed = installSourceInput.trim()
        if (trimmed.isBlank()) {
            Toast.makeText(context, "请输入 npm 包名或 git:/https:// 插件源", Toast.LENGTH_SHORT).show()
            return
        }
        val creds = store.currentCreds() ?: run {
            Toast.makeText(context, "尚未连接宿主机", Toast.LENGTH_SHORT).show()
            return
        }
        installingSource = true
        scope.launch {
            runCatching { store.api.installPiPackage(creds, trimmed) }
                .onSuccess { resp ->
                    lastAction = resp
                    onOverviewChanged(resp.overview)
                    Toast.makeText(context, resp.message, Toast.LENGTH_LONG).show()
                    if (resp.ok) {
                        installSourceInput = ""
                        showInstallDialog = false
                    }
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "安装插件失败", Toast.LENGTH_LONG).show()
                }
            installingSource = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.card)
            .border(0.75.dp, palette.separator, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Text(
                    text = summarizePiPackagesHeader(overview),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRefresh(true)
                },
                enabled = !busy,
                modifier = Modifier.size(32.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新插件列表",
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 操作栏：安装插件 + 一键更新全部插件
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showInstallDialog = true
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("安装插件", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }

            if ((overview?.packages?.isNotEmpty() == true)) {
                val updatable = overview?.updatableCount ?: 0
                if (updatable > 0) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            runUpdateAll(force = false)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        modifier = Modifier.weight(1.2f),
                    ) {
                        if (mutatingAll) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (mutatingAll) "更新中…" else "更新全部 ($updatable)",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                } else {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            runUpdateAll(force = false)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        modifier = Modifier.weight(1.2f),
                    ) {
                        Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("pi update 全部", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }

        if (!error.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.danger.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(16.dp))
                Text(text = error, style = MaterialTheme.typography.bodySmall, color = palette.danger)
            }
        }

        // 最近一次操作结果与日志折叠
        lastAction?.let { act ->
            val okColor = if (act.ok) palette.success else palette.danger
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(okColor.copy(alpha = 0.1f))
                    .clickable { showOutputLog = !showOutputLog }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = if (act.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = okColor,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "${act.message} (${formatAgentDurationLabel(act.durationMs)})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = okColor,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (showOutputLog) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
                AnimatedVisibility(visible = showOutputLog && act.output.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "$ ${act.command}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                            color = palette.secondaryText,
                        )
                        Text(
                            text = act.output,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                            color = palette.mutedText,
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        val packages = overview?.packages.orEmpty()
        if (packages.isEmpty() && !loading && error == null) {
            Text(
                text = "当前 ~/.pi/agent/settings.json 尚未配置 npm/git 插件，可点击「安装插件」添加。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                packages.forEach { pkg ->
                    val rowMutating = mutatingAll || pkg.source in mutatingSources
                    val badgeColor = when {
                        pkg.updateAvailable -> palette.accent
                        !pkg.installed -> palette.danger
                        else -> palette.success
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(palette.cardAlt.copy(alpha = if (dark) 0.65f else 0.85f))
                            .border(
                                width = if (pkg.updateAvailable) 1.dp else 0.75.dp,
                                color = if (pkg.updateAvailable) palette.accent.copy(alpha = 0.45f) else palette.separator,
                                shape = RoundedCornerShape(11.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = pkg.name,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = codeFont,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(badgeColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                ) {
                                    Text(
                                        text = formatPiPackageVersionBadge(pkg),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = codeFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                        ),
                                        color = badgeColor,
                                        maxLines = 1,
                                    )
                                }
                            }
                            val sub = pkg.description?.takeIf { it.isNotBlank() } ?: pkg.source
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (rowMutating) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            if (pkg.updateAvailable || pkg.kind == "git") {
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        runUpdateOne(pkg, force = false)
                                    },
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                    modifier = Modifier.height(28.dp),
                                ) {
                                    Text(
                                        text = if (pkg.updateAvailable) "更新" else "拉取",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                            IconButton(
                                enabled = !busy,
                                onClick = { confirmRemovePkg = pkg },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "移除插件",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 本地扩展 / MCP / Skills 摘要折叠区
        val hasExtras =
            (overview?.localExtensions?.isNotEmpty() == true) ||
                (overview?.mcpServers?.isNotEmpty() == true) ||
                ((overview?.skillsCount ?: 0) > 0)
        if (overview != null && hasExtras) {
            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showExtras = !showExtras }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "本地扩展 (${overview.localExtensions.size}) · MCP (${overview.mcpServers.size}) · Skills (${overview.skillsCount})",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                )
                Icon(
                    imageVector = if (showExtras) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
            }
            AnimatedVisibility(visible = showExtras) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (overview.localExtensions.isNotEmpty()) {
                        Text("本地扩展文件", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            overview.localExtensions.forEach { ext ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(palette.chrome)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "${ext.name} (${formatBytesCompact(ext.sizeBytes)})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                        color = palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                    if (overview.mcpServers.isNotEmpty()) {
                        Text("Pi MCP 服务 (mcp.json)", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            overview.mcpServers.forEach { mcp ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(palette.chrome)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "${mcp.name} · ${mcp.command}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.5.sp),
                                        color = palette.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                    if (overview.agentDir.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Pi 配置目录", overview.agentDir))
                                    Toast.makeText(context, "已复制 Pi 配置目录", Toast.LENGTH_SHORT).show()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "目录：${overview.agentDir}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 10.sp),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
    }

    if (showInstallDialog) {
        AlertDialog(
            onDismissRequest = { if (!installingSource) showInstallDialog = false },
            title = { Text("安装 Pi 插件") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "支持 npm 包名（例如 pi-web-access 或 @scope/pkg）及 git:/https:// 扩展仓库，后台将执行 pi install。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    OutlinedTextField(
                        value = installSourceInput,
                        onValueChange = { installSourceInput = it },
                        label = { Text("插件源") },
                        placeholder = { Text("npm:@cortexkit/pi-magic-context") },
                        singleLine = true,
                        enabled = !installingSource,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !installingSource && installSourceInput.isNotBlank(),
                    onClick = { runInstall() },
                ) {
                    Text(if (installingSource) "安装中…" else "立即安装")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !installingSource,
                    onClick = { showInstallDialog = false },
                ) {
                    Text("取消")
                }
            },
        )
    }

    confirmRemovePkg?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmRemovePkg = null },
            title = { Text("移除 Pi 插件「${target.name}」？") },
            text = {
                Text("将执行 `pi remove ${target.source}` 并清理其在 settings.json 中的注册。运行中会话不受影响，新会话生效。")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmRemovePkg = null
                        runRemoveOne(target, force = false)
                    },
                ) {
                    Text("确认移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemovePkg = null }) {
                    Text("取消")
                }
            },
        )
    }

    pendingForce?.let { action ->
        val actionLabel = when (action) {
            is PiPendingForceAction.UpdateAll -> "批量更新全部 Pi 插件"
            is PiPendingForceAction.UpdateOne -> "更新 ${action.pkg.name}"
            is PiPendingForceAction.RemoveOne -> "移除 ${action.pkg.name}"
        }
        AlertDialog(
            onDismissRequest = { pendingForce = null },
            title = { Text("检测到活跃 Pi 会话") },
            text = {
                Text("当前仍有 Pi 会话正在运行或等待交互。强行继续「$actionLabel」会在完成后自动回收空闲常驻进程，并在下次新建会话生效。确认继续吗？")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingForce = null
                        when (action) {
                            is PiPendingForceAction.UpdateAll -> runUpdateAll(force = true)
                            is PiPendingForceAction.UpdateOne -> runUpdateOne(action.pkg, force = true)
                            is PiPendingForceAction.RemoveOne -> runRemoveOne(action.pkg, force = true)
                        }
                    },
                ) {
                    Text("确认强制继续")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingForce = null }) {
                    Text("先等等")
                }
            },
        )
    }
}
