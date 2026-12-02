package dev.keycode.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ToolDisplayMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.UsageQuerySheet
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ChatTab(
    prefs: dev.keycode.app.data.AppPreferences,
    scope: CoroutineScope,
    store: KeyCodeStore,
    onNavigateToWorktrees: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val listItemColors = editorialListItemColors()
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SectionCard("对话与文本排版") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("对话字体大小", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("small" to "小 (13.5sp)", "medium" to "标准 (15sp)", "large" to "大 (17sp)").forEach { (sizeKey, label) ->
                        FilterChip(
                            selected = prefs.chatFontSize == sizeKey,
                            onClick = { scope.launch { store.prefs.setChatFontSize(sizeKey) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("显示模型思考过程") },
                supportingContent = { Text("展示可折叠的 Reasoning 深度思考块") },
                trailingContent = {
                    Switch(
                        checked = prefs.showThinking,
                        onCheckedChange = { scope.launch { store.prefs.setShowThinking(it) } },
                    )
                },
            )

            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("工具调用显示模式", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ToolDisplayMode.ALL to "全部展示",
                        ToolDisplayMode.HIDE_SUCCESS to "仅报错",
                        ToolDisplayMode.MINIMAL to "极简折叠",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.toolDisplayMode == mode,
                            onClick = { scope.launch { store.prefs.setToolDisplayMode(mode) } },
                            label = { Text(label) },
                        )
                    }
                }
            }

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("代码块自动换行") },
                supportingContent = { Text("关闭则保持横向滚动查看完整代码") },
                trailingContent = {
                    Switch(
                        checked = prefs.codeBlockWrap,
                        onCheckedChange = { scope.launch { store.prefs.setCodeBlockWrap(it) } },
                    )
                },
            )

            ListItem(
                colors = listItemColors,
                headlineContent = { Text("生成时保持屏幕常亮") },
                supportingContent = { Text("模型流式输出过程中防止手机自动熄屏") },
                trailingContent = {
                    Switch(
                        checked = prefs.keepScreenOnWhileStreaming,
                        onCheckedChange = { scope.launch { store.prefs.setKeepScreenOnWhileStreaming(it) } },
                    )
                },
            )
        }
        SectionCard("默认工作区模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 当前工作目录
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("当前工作目录", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("直接在现有工作区目录中启动新会话。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "root",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("root") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 新建 Worktree
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("新建 Worktree", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("为每个新会话分配独立的 Git Worktree 检出目录。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultWorkspaceMode == "worktree",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultWorkspaceMode("worktree") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNavigateToWorktrees()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Worktrees 高级设置",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                        )
                        Text(
                            text = "远端基线跟踪、子模块策略、分支命名前缀规范",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.accent,
                    )
                }
            }
        }

        SectionCard("默认权限模式") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 完全访问
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("完全访问", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("允许直接执行命令与文件编辑，不再逐项询问。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "full-access",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("full-access") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 需要确认
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("需要确认", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("执行命令和文件改动前会先请求确认。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.defaultRuntimeMode == "approval-required",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setDefaultRuntimeMode("approval-required") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }

        SectionCard("回复流式输出") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                // Option 1: 流式显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("按完成段落流式显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("每完成一个段落或代码块即立刻渲染出来。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "stream",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("stream") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 回合完成后显示
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("回合完成后显示", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                        Text("等待智能体完整生成后再展示回复。", style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                    }
                    RadioButton(
                        selected = prefs.responseStreamingMode == "complete",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setResponseStreamingMode("complete") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        SectionCard("键盘") {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = "回车键行为",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                )

                // Option 1: 发送消息
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "发送消息",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 直接发送消息，Shift+Return 换行。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "send",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("send") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }

                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)

                // Option 2: 换行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "换行",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "按 Return 换行，Ctrl+Return 发送消息。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }
                    RadioButton(
                        selected = prefs.composerEnterBehavior == "newline",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setComposerEnterBehavior("newline") }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                    )
                }
            }
        }
        Text(
            text = "Applies to the composer when a hardware keyboard is connected.\n连接外接物理键盘时生效，软键盘始终保持换行。",
            style = MaterialTheme.typography.labelSmall,
            color = palette.mutedText,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
        )
        SectionCard("自动归结") {
            ListItem(
                colors = listItemColors,
                headlineContent = { Text("长期不活跃自动归结") },
                supportingContent = { Text("会话闲置达到设定天数后自动移至已归档列表") },
                trailingContent = {
                    Switch(
                        checked = prefs.autoArchiveInactive,
                        onCheckedChange = { scope.launch { store.prefs.setAutoArchiveInactive(it) } },
                    )
                },
            )

            if (prefs.autoArchiveInactive) {
                HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "不活跃天数 (Inactive days)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.foreground,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays - 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("-", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }

                        Text(
                            text = "${prefs.inactiveDays}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            modifier = Modifier.width(28.dp),
                            textAlign = TextAlign.Center,
                        )

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.chrome)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setInactiveDays(prefs.inactiveDays + 1) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("+", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.foreground)
                        }
                    }
                }
            }
        }
    }
}
