package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.GitDiffFile
import dev.keycode.app.data.GitStatusResponse
import dev.keycode.app.data.KeyCodeStore
import kotlinx.coroutines.async
import dev.keycode.app.ui.components.KeyCodeHeader
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitScreen(
    store: KeyCodeStore,
    threadId: String,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var statusResp by remember { mutableStateOf<GitStatusResponse?>(null) }
    var diffFiles by remember { mutableStateOf<List<GitDiffFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var commitMessage by remember { mutableStateOf("") }
    var committing by remember { mutableStateOf(false) }
    var showWorktreeDialog by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true
            val creds = store.currentCreds() ?: return@launch
            runCatching {
                val s = async { store.api.getGitStatus(creds, threadId) }
                val d = async { store.api.getGitDiff(creds, threadId) }
                s.await() to d.await()
            }.onSuccess { (s, d) ->
                statusResp = s
                diffFiles = d.files
            }.onFailure {
                Toast.makeText(context, it.message ?: "读取 Git 状态失败", Toast.LENGTH_SHORT).show()
            }
            loading = false
        }
    }

    LaunchedEffect(threadId) {
        refresh()
    }

    val status = statusResp?.status

    Scaffold(
        topBar = {
            KeyCodeHeader(
                title = "Git 变更与提交",
                subtitle = status?.branch?.let { (if (status.isWorktree) "Worktree · " else "") + it },
                onBack = onBack,
                actions = {
                    val tint = LocalKeyCodePalette.current.foreground
                    if (status?.isRepo == true && !status.isWorktree) {
                        IconButton(onClick = { showWorktreeDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "创建 Worktree", tint = tint)
                        }
                    }
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = tint)
                    }
                },
            )
        },
        bottomBar = {
            if (status?.isRepo == true && diffFiles.isNotEmpty()) {
                Surface(
                    color = LocalKeyCodePalette.current.chrome,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .navigationBarsPadding(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = commitMessage,
                            onValueChange = { commitMessage = it },
                            label = { Text("提交说明（留空将自动生成）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    committing = true
                                    val creds = store.currentCreds() ?: return@launch
                                    runCatching { store.api.commitGitChanges(creds, threadId, commitMessage) }
                                        .onSuccess { res ->
                                            commitMessage = ""
                                            Toast.makeText(context, "已提交 ${res.hash}", Toast.LENGTH_SHORT).show()
                                            refresh()
                                        }
                                        .onFailure {
                                            Toast.makeText(context, it.message ?: "提交失败", Toast.LENGTH_SHORT).show()
                                        }
                                    committing = false
                                }
                            },
                            enabled = !committing,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Commit, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (committing) "正在提交…" else "全部暂存并提交 (${diffFiles.size} 个文件)")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                status?.isRepo != true -> {
                    Text(
                        text = "当前会话目录不是 Git 仓库",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                diffFiles.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Source,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text("工作区很干净，当前没有未提交的改动")
                        if (!status.isWorktree) {
                            OutlinedButton(onClick = { showWorktreeDialog = true }) {
                                Text("为当前会话创建隔离 Worktree")
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(diffFiles, key = { it.path }) { file ->
                            DiffFileCard(file = file)
                        }
                    }
                }
            }
        }
    }

    if (showWorktreeDialog) {
        var branchName by remember { mutableStateOf("") }
        var creating by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showWorktreeDialog = false },
            title = { Text("创建隔离 Worktree") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "将在独立目录检出新分支并切换当前会话的工作目录，避免污染主分支。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = branchName,
                        onValueChange = { branchName = it },
                        label = { Text("新分支名称") },
                        placeholder = { Text("例如 feat/fix-login") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val b = branchName.trim()
                        if (b.isEmpty()) return@Button
                        scope.launch {
                            creating = true
                            val creds = store.currentCreds() ?: return@launch
                            runCatching { store.api.createWorktree(creds, threadId, b) }
                                .onSuccess {
                                    showWorktreeDialog = false
                                    Toast.makeText(context, "已切换到 Worktree: $b", Toast.LENGTH_SHORT).show()
                                    refresh()
                                }
                                .onFailure {
                                    Toast.makeText(context, it.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                                }
                            creating = false
                        }
                    },
                    enabled = !creating && branchName.isNotBlank(),
                ) {
                    Text(if (creating) "创建中…" else "创建并切换")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWorktreeDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DiffFileCard(file: GitDiffFile) {
    var expanded by remember(file.path) { mutableStateOf(true) }
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(20.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.path,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    ),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when (file.status) {
                            "added" -> "新增"
                            "deleted" -> "删除"
                            "renamed" -> "重命名"
                            "untracked" -> "未跟踪"
                            else -> "修改"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (file.insertions > 0) {
                        Text(
                            text = "+${file.insertions}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF22C55E),
                        )
                    }
                    if (file.deletions > 0) {
                        Text(
                            text = "-${file.deletions}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFEF4444),
                        )
                    }
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
            )
        }

        AnimatedVisibility(visible = expanded) {
            val patchLines = remember(file.patch) {
                file.patch.split('\n').filterNot { ln ->
                    ln.startsWith("diff --git ") ||
                        ln.startsWith("index ") ||
                        ln.startsWith("--- ") ||
                        ln.startsWith("+++ ")
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.codeBackground)
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                for (line in patchLines) {
                    val isAdd = line.startsWith("+") && !line.startsWith("+++")
                    val isDel = line.startsWith("-") && !line.startsWith("---")
                    val isHunk = line.startsWith("@@")
                    val bg = when {
                        isAdd -> Color(0xFF16A34A).copy(alpha = 0.16f)
                        isDel -> Color(0xFFDC2626).copy(alpha = 0.16f)
                        isHunk -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else -> Color.Transparent
                    }
                    val fg = when {
                        isAdd -> Color(0xFF4ADE80)
                        isDel -> Color(0xFFF87171)
                        isHunk -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = line.ifEmpty { " " },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 18.sp,
                        ),
                        color = fg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bg)
                            .padding(horizontal = 10.dp),
                    )
                }
            }
        }
    }
}
