package dev.keycode.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalKeyCodePalette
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

    Scaffold(
        topBar = {
            KeyCodeHeader(title = "Worktrees", onBack = onBack)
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
                        imageVector = Icons.Rounded.AltRoute,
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
                            text = "Uses the latest commit of the base branch's tracked remote branch, even if its name differs. Otherwise uses the same-named branch on origin. Uses your local branch if that remote branch is missing.",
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
                    Triple("inherit", "继承", "优先按仓库的 t3.json 配置，否则递归初始化子模块。"),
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
            WorktreeSectionCard("Worktree branch naming") {
                val namingOptions = listOf(
                    Triple("static", "Static prefix", "Add your prefix to the generated branch name."),
                    Triple("semantic", "Semantic prefix", "Let the model choose feat/, fix/, refactor/, or another prefix."),
                    Triple("custom", "Custom instructions", "Generate the complete name with no added prefix or suffix."),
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

            // Prefix text field when static prefix is active
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Use t3 or t3/ for t3/add-search. Leave empty for no prefix.",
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
    }
}

@Composable
private fun WorktreeSectionCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt.copy(alpha = 0.50f))
            .border(1.dp, palette.separator.copy(alpha = 0.55f), shape),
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
