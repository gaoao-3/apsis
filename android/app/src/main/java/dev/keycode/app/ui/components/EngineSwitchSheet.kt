package dev.keycode.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.AgyAccountInfo
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 切换会话引擎（pi ⇄ Antigravity）的底部弹层。
 *
 * 两套引擎的上下文互不相通，所以切换时默认把最近对话压成摘要交给新引擎，
 * 新引擎会以系统提示的形式看到它；用户也可以关掉这个交接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineSwitchSheet(
    currentEngine: String,
    currentAccount: String?,
    accounts: List<AgyAccountInfo>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSwitch: (engine: String, agyAccount: String?, carryHistory: Boolean) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var engine by remember(currentEngine) { mutableStateOf(currentEngine) }
    var account by remember(currentAccount) {
        mutableStateOf(
            currentAccount
                ?: accounts.firstOrNull { it.healthStatus != "disabled" }?.id,
        )
    }
    var carryHistory by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.chrome,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "会话引擎",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = "两套引擎的上下文互不相通；切换后旧引擎的会话会被结束。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            EngineOption(
                selected = engine == "pi",
                icon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                title = "Pi",
                subtitle = "本地 RPC 引擎：steering、压缩上下文、完整工具链",
                onClick = { engine = "pi" },
            )
            EngineOption(
                selected = engine == "agy",
                icon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
                title = "Antigravity",
                subtitle = "本机 agy acp：Gemini 3.8 / Claude 4.6 / GPT-OSS",
                onClick = { engine = "agy" },
            )

            if (engine == "agy" && accounts.isNotEmpty()) {
                Text(
                    text = "账号",
                    style = MaterialTheme.typography.labelLarge,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height((accounts.size.coerceAtMost(4) * 56 + 8).dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(accounts.filter { it.healthStatus != "disabled" }) { item ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(selected = account == item.id) { account = item.id }
                                    .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = account == item.id,
                                onClick = { account = item.id },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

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
                        text = "作为系统提示摘要注入新引擎（约最近 40 条）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isBusy) {
                Text(
                    text = "会话正在运行，请先中断再切换。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            androidx.compose.material3.Button(
                onClick = {
                    onSwitch(
                        engine,
                        if (engine == "agy") account else null,
                        carryHistory,
                    )
                },
                enabled = !isBusy && !(engine == "agy" && accounts.none { it.healthStatus != "disabled" }),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (engine == currentEngine) "应用" else "切换引擎")
            }
        }
    }
}

@Composable
private fun EngineOption(
    selected: Boolean,
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val palette: KeyCodePalette = LocalKeyCodePalette.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, onClick = onClick)
                .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                )
                if (selected) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.height(16.dp),
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
