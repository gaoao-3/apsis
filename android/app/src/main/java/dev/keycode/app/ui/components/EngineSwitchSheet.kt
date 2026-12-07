package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgentChannel
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 切换会话 Agent 渠道的底部弹层。
 *
 * 不同驱动的上下文互不相通，跨驱动切换时默认把最近对话压成交接摘要交给新渠道；
 * 同驱动切渠道（例如更换 Pi API 配置或更换 Antigravity 账号）则平滑接管。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EngineSwitchSheet(
    channels: List<AgentChannel>,
    currentChannelId: String?,
    currentEngine: String,
    currentAccount: String?,
    accounts: List<AgyAccountInfo>,
    isBusy: Boolean,
    onLoadQuotas: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSwitch: (channelId: String?, engine: String, agyAccount: String?, carryHistory: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val effectiveCurrentId = currentChannelId ?: currentEngine
    val displayedChannels = remember(channels, effectiveCurrentId) {
        channels.filter { it.enabled || it.id == effectiveCurrentId }
    }
    val initialChannelId = remember(displayedChannels, effectiveCurrentId, currentEngine) {
        displayedChannels.find { it.id == effectiveCurrentId }?.id
            ?: displayedChannels.find { it.driver == currentEngine && it.isDefault }?.id
            ?: displayedChannels.find { it.driver == currentEngine }?.id
            ?: displayedChannels.firstOrNull()?.id
    }

    var selectedChannelId by remember(initialChannelId) { mutableStateOf(initialChannelId) }
    var fallbackEngine by remember(currentEngine) { mutableStateOf(currentEngine) }

    val selectedChannel = displayedChannels.find { it.id == selectedChannelId }
    val selectedDriver = selectedChannel?.driver ?: fallbackEngine

    val usableAccounts =
        remember(accounts) {
            accounts
                .filter { it.healthStatus != "disabled" }
                .sortedWith(
                    compareByDescending<AgyAccountInfo> { it.isDefault }
                        .thenBy { it.displayName().lowercase() },
                )
        }
    var account by remember(currentAccount, usableAccounts) {
        mutableStateOf(
            currentAccount?.takeIf { cur -> usableAccounts.any { it.id == cur } }
                ?: selectedChannel?.config?.defaultAccountId?.takeIf { def -> usableAccounts.any { it.id == def } }
                ?: usableAccounts.firstOrNull()?.id,
        )
    }
    var carryHistory by remember { mutableStateOf(true) }

    LaunchedEffect(selectedDriver, accounts.size) {
        if (selectedDriver == "agy" && accounts.isNotEmpty() && accounts.all { it.quota == null }) {
            onLoadQuotas?.invoke()
        }
    }
    val sheetReveal = rememberSheetReveal(sheetState)
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    ApsisModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        glassContainerColor = palette.chrome,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .sheetReveal(sheetReveal)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "切换 Agent 渠道",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = "跨驱动切换时旧进程会结束；同驱动换渠道会按新配置重启会话。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (displayedChannels.isNotEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (channel in displayedChannels) {
                        val isSelected = selectedChannelId == channel.id
                        val isCurrent = channel.id == effectiveCurrentId
                        val probe = channel.lastProbe
                        val subtitleText = buildString {
                            if (channel.description.isNotBlank()) {
                                append(channel.description)
                            } else {
                                append(
                                    when (channel.driver) {
                                        "agy" -> "Antigravity ACP"
                                        "claude" -> "Claude Code CLI"
                                        "codex" -> "OpenAI Codex CLI"
                                        else -> "Pi RPC"
                                    },
                                )
                            }
                            channel.config.defaultModelId?.takeIf { it.isNotBlank() }?.let { model ->
                                val prov = channel.config.defaultProvider?.takeIf { it.isNotBlank() }
                                append(" · ")
                                append(if (prov != null) "$prov/$model" else model)
                            }
                        }
                        ChannelSwitchOption(
                            selected = isSelected,
                            enabled = channel.enabled,
                            icon = {
                                val drvIcon = when (channel.driver) {
                                    "agy" -> Icons.Rounded.Bolt
                                    "claude" -> Icons.Rounded.AutoAwesome
                                    "codex" -> Icons.Rounded.Code
                                    else -> Icons.Rounded.Terminal
                                }
                                Icon(
                                    imageVector = drvIcon,
                                    contentDescription = null,
                                    tint = if (isSelected) palette.accent else palette.secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            title = channel.name,
                            subtitle = subtitleText,
                            badges = {
                                if (isCurrent) {
                                    SmallChannelBadge("当前", palette.accentSoft, palette.accent)
                                }
                                if (channel.isDefault) {
                                    SmallChannelBadge("默认", palette.chrome, palette.secondaryText)
                                }
                                if (!channel.enabled) {
                                    SmallChannelBadge("已停用", palette.dangerSoft, palette.danger)
                                }
                                if (probe != null) {
                                    StatusDot(if (probe.available) palette.success else palette.danger)
                                }
                            },
                            onClick = {
                                if (channel.enabled) {
                                    selectedChannelId = channel.id
                                    if (channel.driver == "agy") {
                                        val preferred = channel.config.defaultAccountId
                                        if (account == null || usableAccounts.none { it.id == account }) {
                                            account =
                                                preferred?.takeIf { p -> usableAccounts.any { it.id == p } }
                                                    ?: usableAccounts.firstOrNull()?.id
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            } else {
                ChannelSwitchOption(
                    selected = fallbackEngine == "pi",
                    enabled = true,
                    icon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    title = "Pi（本地 RPC）",
                    subtitle = "steering、压缩上下文、完整工具链",
                    onClick = { fallbackEngine = "pi" },
                )
                ChannelSwitchOption(
                    selected = fallbackEngine == "agy",
                    enabled = true,
                    icon = { Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    title = "Antigravity（ACP）",
                    subtitle = "本机 agy acp：Gemini 3.8 / Claude 4.6 / GPT-OSS",
                    onClick = { fallbackEngine = "agy" },
                )
            }

            if (selectedDriver == "agy") {
                if (usableAccounts.isEmpty()) {
                    Text(
                        text = "宿主机没有可用的 Antigravity 账号。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                } else {
                    Text(
                        text = "使用的 Antigravity 账号",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 210.dp)
                                .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (item in usableAccounts) {
                            val quotaSummary = summarizeAgyAccountQuota(item.quota)
                            val minFraction = minAgyQuotaFraction(item.quota)
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .selectable(selected = account == item.id) { account = item.id }
                                        .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = account == item.id,
                                    onClick = { account = item.id },
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text =
                                            buildString {
                                                if (item.healthStatus == "ok") append("✓ ")
                                                append(item.displayName())
                                                if (item.isDefault) append(" · 默认")
                                            },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!item.label.isNullOrBlank() && item.label.trim() != item.email) {
                                        Text(
                                            text = item.email,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (quotaSummary != null) {
                                        Text(
                                            text = quotaSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color =
                                                if (minFraction != null) {
                                                    quotaLevelColor(minFraction, palette)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedDriver != currentEngine) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = carryHistory) { carryHistory = !carryHistory }
                            .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = carryHistory,
                        onClick = { carryHistory = !carryHistory },
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("把最近对话带过去", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "作为系统提示摘要注入新渠道（约最近 40 条）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (isBusy) {
                Text(
                    text = "会话正在运行，请先中断再切换。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    onSwitch(
                        selectedChannel?.id,
                        selectedDriver,
                        if (selectedDriver == "agy") account else null,
                        carryHistory,
                    )
                },
                enabled =
                    !isBusy &&
                        (selectedChannel?.enabled ?: true) &&
                        !(selectedDriver == "agy" && usableAccounts.isEmpty()),
                shape = RoundedCornerShape(if (isRetro) 6.dp else 12.dp),
                modifier = Modifier.fillMaxWidth().springPress(targetScale = 0.96f),
            ) {
                val isSameChannel = selectedChannel != null && selectedChannel.id == effectiveCurrentId
                Text(if (isSameChannel) "应用" else "切换渠道")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelSwitchOption(
    selected: Boolean,
    enabled: Boolean,
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    badges: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val palette: KeyCodePalette = LocalKeyCodePalette.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .apsisSheetCard(
                    glassCornerRadius = 12.dp,
                    accentBorder = if (selected) palette.accent.copy(alpha = 0.85f) else null,
                )
                .springPress(targetScale = 0.98f)
                .selectable(selected = selected, enabled = enabled, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, enabled = enabled, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                icon()
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) palette.foreground else palette.mutedText,
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                badges()
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SmallChannelBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val shape = RoundedCornerShape(if (isRetro) 4.dp else 6.dp)
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(containerColor)
                .then(if (isRetro) Modifier.border(1.dp, contentColor.copy(alpha = 0.45f), shape) else Modifier)
                .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
        )
    }
}
