package dev.keycode.app.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.DeviceJoinCreateResponse
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.PendingHostJoinRequest
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Milestone 3: 跨宿主机悬浮入网审批卡片（显示在 MainShellScreen 顶层，覆盖 Home 与 Chat）。
 * 任意一台在线宿主机收到新设备入网请求后，都会实时推送到本卡片供用户核对 6 位码并一键放行/拒绝。
 */
@Composable
fun DeviceJoinApprovalOverlay(
    requests: List<PendingHostJoinRequest>,
    store: KeyCodeStore,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var busyRequestId by remember { mutableStateOf<String?>(null) }

    val primary = requests.firstOrNull()
    AnimatedVisibility(
        visible = primary != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        if (primary == null) return@AnimatedVisibility
        val req = primary.request
        val busy = busyRequestId == req.id
        val hostDotColor = remember(primary.host.badgeColorHex, primary.host.environmentId, palette.accent) {
            resolveHostBadgeColor(primary.host.badgeColorHex, palette.accent)
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.card.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "新设备请求入网审批",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (requests.size > 1) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "+${requests.size - 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.cardAlt)
                            .border(0.5.dp, palette.separator, RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(hostDotColor),
                        )
                        Text(
                            text = primary.hostDisplayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Device details + 6-digit Verification Code
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.cardAlt.copy(alpha = 0.72f))
                        .border(0.5.dp, palette.separator.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = req.deviceLabel.ifBlank { "新设备" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${req.clientPlatform.ifBlank { "Apsis" }} · ${req.remoteIp.ifBlank { "LAN" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.accentSoft)
                            .border(0.75.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = req.verificationCode,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.6.sp,
                            ),
                            color = palette.accent,
                        )
                    }
                }

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            busyRequestId = req.id
                            scope.launch {
                                store.denyDeviceJoinRequest(primary.host, req.id)
                                    .onSuccess {
                                        Toast.makeText(context, "已拒绝「${req.deviceLabel}」入网", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure {
                                        Toast.makeText(context, it.message ?: "拒绝失败", Toast.LENGTH_SHORT).show()
                                    }
                                busyRequestId = null
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("拒绝", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        enabled = !busy,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            busyRequestId = req.id
                            scope.launch {
                                store.approveDeviceJoinRequest(primary.host, req.id)
                                    .onSuccess {
                                        Toast.makeText(
                                            context,
                                            "已批准「${req.deviceLabel}」免密接入 ${primary.hostDisplayName}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    .onFailure {
                                        Toast.makeText(context, it.message ?: "批准失败", Toast.LENGTH_SHORT).show()
                                    }
                                busyRequestId = null
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("批准入网", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

/**
 * Milestone 3: 可复用的「免密审批入网」表单与轮询面板（用于 PairingScreen、HostFleetSheet 与 AddHostDialog）。
 */
@Composable
fun PasswordlessJoinSection(
    store: KeyCodeStore,
    initialUrl: String = "",
    showHostAliasField: Boolean = true,
    onUrlChange: ((String) -> Unit)? = null,
    onJoined: (ConnectionCredentials) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val defaultDeviceName = remember {
        Build.MODEL?.trim().orEmpty().ifBlank { "Apsis Android" }
    }

    var targetUrl by remember(initialUrl) { mutableStateOf(initialUrl.trim()) }
    var deviceLabel by remember { mutableStateOf(defaultDeviceName) }
    var hostAlias by remember { mutableStateOf("") }
    var requesting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pair<String, DeviceJoinCreateResponse>?>(null) }
    var remainingSec by remember { mutableIntStateOf(0) }

    // Countdown timer
    LaunchedEffect(pending) {
        val active = pending ?: run {
            remainingSec = 0
            return@LaunchedEffect
        }
        val expMs = runCatching { Instant.parse(active.second.request.expiresAt).toEpochMilli() }
            .getOrElse { System.currentTimeMillis() + 5 * 60 * 1000L }
        while (isActive) {
            val left = ((expMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L).toInt()
            remainingSec = left
            if (left <= 0) break
            delay(1000L)
        }
    }

    // Poll loop while waiting for trusted-device approval
    LaunchedEffect(pending) {
        val active = pending ?: return@LaunchedEffect
        val (cleanUrl, created) = active
        delay(1200L)
        while (isActive) {
            val pollResult = runCatching {
                store.api.pollDeviceJoin(cleanUrl, created.request.id, created.pollSecret)
            }
            pollResult.onFailure { err ->
                pending = null
                errorMsg = err.message ?: "轮询审批状态失败"
                return@LaunchedEffect
            }
            val polled = pollResult.getOrNull() ?: return@LaunchedEffect
            when (polled.status) {
                "approved" -> {
                    val credsResult = runCatching {
                        store.completeApprovedHostJoin(
                            baseUrl = cleanUrl,
                            poll = polled,
                            customLabel = hostAlias.trim().takeIf { it.isNotBlank() },
                        )
                    }
                    pending = null
                    credsResult
                        .onSuccess { creds -> onJoined(creds) }
                        .onFailure { err -> errorMsg = err.message ?: "保存审批凭据失败" }
                    return@LaunchedEffect
                }
                "denied" -> {
                    pending = null
                    errorMsg = "入网请求已被受信任设备拒绝"
                    return@LaunchedEffect
                }
                "expired" -> {
                    pending = null
                    errorMsg = "入网审批已超时过期，请重新发起"
                    return@LaunchedEffect
                }
            }
            delay(1500L)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val activePending = pending
        if (activePending != null) {
            val created = activePending.second
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.accentSoft.copy(alpha = 0.45f))
                    .border(1.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "等待受信任设备审批 · ${created.hostname.ifBlank { "宿主机" }}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                }

                Text(
                    text = created.request.verificationCode,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp,
                    ),
                    color = palette.foreground,
                )

                Text(
                    text = "请在已连接该宿主机的手机或网页端核对上方 6 位验证码，点击「批准入网」后本设备将自动登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    val mins = remainingSec / 60
                    val secs = remainingSec % 60
                    Text(
                        text = "等待放行中 · 剩余 %d:%02d".format(mins, secs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = palette.mutedText,
                    )
                }
            }

            TextButton(
                onClick = { pending = null },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("取消等待并返回修改", color = palette.secondaryText)
            }
        } else {
            OutlinedTextField(
                value = targetUrl,
                onValueChange = { next ->
                    targetUrl = next
                    onUrlChange?.invoke(next)
                },
                label = { Text("宿主机 Daemon 地址") },
                placeholder = { Text("例如 http://192.168.1.20:3888") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = deviceLabel,
                onValueChange = { deviceLabel = it },
                label = { Text("本机设备名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (showHostAliasField) {
                OutlinedTextField(
                    value = hostAlias,
                    onValueChange = { hostAlias = it },
                    label = { Text("主机备注名（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                text = "无需复制配对码或登录宿主机终端。系统将生成 6 位核验码，并实时推送到已配对的手机/网页端一键批准。",
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )

            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.danger,
                )
            }

            Button(
                enabled = !requesting && targetUrl.trim().isNotBlank(),
                onClick = {
                    val normalized = targetUrl.trim().trimEnd('/').let { u ->
                        if (u.startsWith("http://") || u.startsWith("https://")) u else "http://$u"
                    }
                    targetUrl = normalized
                    requesting = true
                    errorMsg = null
                    scope.launch {
                        runCatching {
                            store.api.requestDeviceJoin(
                                baseUrl = normalized,
                                deviceLabel = deviceLabel.trim().ifBlank { defaultDeviceName },
                                clientPlatform = "Android ${Build.VERSION.RELEASE}",
                            )
                        }.onSuccess { created ->
                            pending = normalized to created
                        }.onFailure { err ->
                            errorMsg = err.message ?: "发起审批请求失败，请检查地址与宿主机版本"
                        }
                        requesting = false
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (requesting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (requesting) "正在发送审批请求…" else "发起免密审批入网")
            }
        }
    }
}
