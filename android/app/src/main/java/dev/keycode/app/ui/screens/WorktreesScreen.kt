package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.suggestWorktreeBranchName
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorktreesScreen(
    store: KeyCodeStore,
    onBack: () -> Unit,
) {
    val state by store.state.collectAsState()
    val prefs = state.preferences
    val scope = rememberCoroutineScope()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            KeyCodeHeader(title = "Worktrees 高级设置", onBack = onBack)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Section 1: 新建 Worktree - 基于远端分支创建
            WorktreeSectionCard("新建 Worktree") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(24.dp),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "基于远端分支创建",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "使用基线分支所跟踪远端分支的最新提交，即使分支名称不同。未找到远端分支时使用同名 origin 分支，若远端也不存在则使用本地分支。",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryText,
                        )
                    }

                    Switch(
                        checked = prefs.worktreeStartFromOrigin,
                        onCheckedChange = { checked ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setWorktreeStartFromOrigin(checked) }
                        },
                    )
                }
            }

            // Section 2: Worktree 子模块策略
            WorktreeSectionCard("Worktree 子模块") {
                val submoduleOptions = listOf(
                    Triple("inherit", "继承", "优先按仓库 apsis.json 配置，否则递归初始化子模块。"),
                    Triple("recursive", "递归初始化", "同时初始化嵌套子模块。"),
                    Triple("top-level", "仅顶层", "跳过嵌套在其他子模块内部的深层子模块。"),
                    Triple("skip", "跳过", "保留子模块为空，交由初始化脚本处理。"),
                )

                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    submoduleOptions.forEachIndexed { index, (key, title, subtitle) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setWorktreeSubmodulePolicy(key) }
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
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                            RadioButton(
                                selected = prefs.worktreeSubmodulePolicy == key,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setWorktreeSubmodulePolicy(key) }
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                            )
                        }

                        if (index < submoduleOptions.lastIndex) {
                            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }
                }
            }

            // Section 3: Worktree branch naming
            WorktreeSectionCard("Worktree 分支命名规范") {
                val namingOptions = listOf(
                    Triple("static", "静态前缀", "在自动生成的分支名称前附加您的专属前缀。"),
                    Triple("semantic", "语义化前缀", "由模型自动选择 feat/、fix/、refactor/ 等符合业务语义的前缀。"),
                    Triple("custom", "自定义指令", "完全由智能体生成完整分支名，不附加任何前缀或后缀。"),
                )

                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    namingOptions.forEachIndexed { index, (key, title, subtitle) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setWorktreeBranchNamingStrategy(key) }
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
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                            }
                            RadioButton(
                                selected = prefs.worktreeBranchNamingStrategy == key,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { store.prefs.setWorktreeBranchNamingStrategy(key) }
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                            )
                        }

                        if (index < namingOptions.lastIndex) {
                            HorizontalDivider(color = palette.separator.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }
                }
            }

            val mono = LocalCodeFontFamily.current
            val previewBranch = remember(
                prefs.worktreeBranchNamingStrategy,
                prefs.worktreeBranchPrefix,
            ) {
                suggestWorktreeBranchName(
                    hint = "add-search",
                    strategy = prefs.worktreeBranchNamingStrategy,
                    prefix = prefs.worktreeBranchPrefix,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.card)
                    .border(0.6.dp, palette.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "实时预览（示例任务：add-search）",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                    Text(
                        text = previewBranch,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = mono,
                        ),
                        color = palette.accent,
                    )
                }
            }

            // Prefix text field when static prefix is active
            AnimatedVisibility(
                visible = prefs.worktreeBranchNamingStrategy == "static",
                enter = expandVertically(animationSpec = MotionTokens.ExpandSpring) + fadeIn(),
                exit = shrinkVertically(animationSpec = MotionTokens.SheetCollapseSpring) + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "填写 kc 或 kc/ 即可生成如 kc/add-search 的分支名。留空则不附加前缀。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )

                    OutlinedTextField(
                        value = prefs.worktreeBranchPrefix,
                        onValueChange = { next ->
                            scope.launch { store.prefs.setWorktreeBranchPrefix(next) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.separator,
                            focusedTextColor = palette.foreground,
                            unfocusedTextColor = palette.foreground,
                        ),
                        singleLine = true,
                    )
                }
            }

            WorktreeSectionCard("仓库初始化脚本（apsis.json）") {
                val sampleJson = remember {
                    """{
  "worktree": {
    "submodules": "recursive",
    "baseRef": "main",
    "startFromOrigin": true,
    "setupScript": [
      "pnpm install",
      "cp .env.example .env"
    ]
  }
}"""
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "在仓库根目录放置 apsis.json（或 .apsis.json），每次创建 Worktree 会自动读取默认基线、子模块策略并执行初始化命令：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("apsis.json", sampleJson))
                                Toast.makeText(context, "已复制 apsis.json 示例", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "复制示例",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent,
                            )
                        }
                    }
                    Text(
                        text = sampleJson,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = mono),
                        color = palette.foreground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.cardAlt)
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WorktreeSectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.mutedText,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
        )
        content()
    }
}
