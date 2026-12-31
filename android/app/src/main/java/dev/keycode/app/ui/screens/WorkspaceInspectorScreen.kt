package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens

enum class WorkspaceInspectorTab(val routeKey: String, val label: String) {
    FILES("files", "文件"),
    GIT("git", "变更"),
    TERMINAL("terminal", "终端"),
    ;

    companion object {
        fun fromKey(raw: String?): WorkspaceInspectorTab = when (raw?.trim()?.lowercase()) {
            "git", "changes", "diff", "github", "worktrees" -> GIT
            "terminal", "bash", "pty" -> TERMINAL
            else -> FILES
        }
    }
}

/**
 * P2-2：统一工作区检查器（文件 / 变更 Diff / 终端 单容器切换）。
 * 直接复用 WorkspaceFilesScreen / GitScreen / QuickBashTerminalBody，避免切页往返聊天与重复代码。
 */
@Composable
fun WorkspaceInspectorScreen(
    store: KeyCodeStore,
    threadId: String,
    initialTab: String = "files",
    initialGitTab: String = "changes",
    onBack: () -> Unit,
    onOpenThread: ((String) -> Unit)? = null,
    onOpenPullRequestsInbox: (() -> Unit)? = null,
    onOpenIssuesInbox: (() -> Unit)? = null,
) {
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val codeFont = LocalCodeFontFamily.current
    val thread = remember(state.threads, state.archivedThreads, threadId) {
        (state.threads + state.archivedThreads).firstOrNull { it.id == threadId }
    }

    var activeTabKey by rememberSaveable(threadId, initialTab) {
        mutableStateOf(WorkspaceInspectorTab.fromKey(initialTab).routeKey)
    }
    val activeTab = WorkspaceInspectorTab.fromKey(activeTabKey)
    var gitTabKey by rememberSaveable(threadId, initialGitTab) { mutableStateOf(initialGitTab) }

    var diffFileCount by remember(threadId) { mutableIntStateOf(0) }
    var modifiedPaths by remember(threadId) { mutableStateOf<Set<String>>(emptySet()) }
    var requestedFilePath by remember(threadId) { mutableStateOf<String?>(null) }
    var requestedFileSeq by remember(threadId) { mutableIntStateOf(0) }

    // 启动检查器时预取一次轻量 Git 状态，让「文件」Tab 也能即刻获知变更文件数量与集合
    LaunchedEffect(threadId) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        runCatching { store.api.getGitStatus(creds, threadId) }
            .onSuccess { resp ->
                val files = resp.status?.files.orEmpty()
                if (diffFileCount == 0 && files.isNotEmpty()) {
                    diffFileCount = files.size
                    modifiedPaths = files.map { it.path }.toSet()
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding(),
    ) {
        // Unified Inspector Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(palette.card)
                    .border(0.75.dp, palette.hairline, CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = palette.foreground,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "工作区检查器",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    thread?.projectName?.takeIf { it.isNotBlank() }?.let { append(it) }
                    thread?.branch?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append(" · ")
                        append(it)
                    }
                    if (isEmpty()) append(thread?.cwd?.substringAfterLast('/') ?: "工作区")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontSize = 11.sp),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 3-Segment Sliding Switcher: 文件 | 变更 (N) | 终端
        val activeIndex = when (activeTab) {
            WorkspaceInspectorTab.FILES -> 0
            WorkspaceInspectorTab.GIT -> 1
            WorkspaceInspectorTab.TERMINAL -> 2
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(palette.well)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(13.dp))
                .padding(3.dp),
        ) {
            val segmentWidth = maxWidth / 3
            val segmentWidthPx = with(LocalDensity.current) { segmentWidth.toPx() }
            val thumbIndexState = animateFloatAsState(
                targetValue = activeIndex.toFloat(),
                animationSpec = MotionTokens.ColorOsPopoverRevealSpring,
                label = "inspector-tab-offset",
            )
            Box(
                modifier = Modifier
                    .width(segmentWidth)
                    .height(34.dp)
                    .graphicsLayer {
                        translationX = thumbIndexState.value * segmentWidthPx
                    }
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.selected)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WorkspaceInspectorTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val label = if (tab == WorkspaceInspectorTab.GIT && diffFileCount > 0) {
                        "${tab.label} ($diffFileCount)"
                    } else {
                        tab.label
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTabKey = tab.routeKey
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.5.sp,
                            ),
                            color = if (selected) palette.foreground else palette.mutedText,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = {
                fadeIn(MotionTokens.ContentEnterFadeTween) togetherWith fadeOut(MotionTokens.ContentExitFadeTween)
            },
            label = "inspector-content",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { tab ->
            when (tab) {
                WorkspaceInspectorTab.FILES -> {
                    WorkspaceFilesScreen(
                        store = store,
                        threadId = threadId,
                        onBack = onBack,
                        embeddedInInspector = true,
                        requestedFilePath = requestedFilePath,
                        requestedFileSeq = requestedFileSeq,
                        modifiedPaths = modifiedPaths,
                        onJumpToDiff = {
                            gitTabKey = "changes"
                            activeTabKey = WorkspaceInspectorTab.GIT.routeKey
                        },
                    )
                }
                WorkspaceInspectorTab.GIT -> {
                    GitScreen(
                        store = store,
                        threadId = threadId,
                        onBack = onBack,
                        initialTab = gitTabKey,
                        onOpenThread = onOpenThread,
                        embeddedInInspector = true,
                        onDiffCountChanged = { count, paths ->
                            diffFileCount = count
                            modifiedPaths = paths
                        },
                        onOpenSourceFile = { path ->
                            requestedFilePath = path
                            requestedFileSeq += 1
                            activeTabKey = WorkspaceInspectorTab.FILES.routeKey
                        },
                        onOpenPullRequestsInbox = onOpenPullRequestsInbox,
                        onOpenIssuesInbox = onOpenIssuesInbox,
                    )
                }
                WorkspaceInspectorTab.TERMINAL -> {
                    QuickBashTerminalBody(
                        workspaceLabel = thread?.worktreePath ?: thread?.cwd.orEmpty(),
                        onRun = { cmd ->
                            val creds = store.currentCreds() ?: error("未连接")
                            store.api.runBash(creds, threadId, cmd)
                        },
                        onLoadProjectActions = {
                            val creds = store.currentCreds() ?: return@QuickBashTerminalBody emptyList()
                            store.api.listProjectActions(creds, threadId)
                        },
                        pty = PtyTerminalCallbacks(
                            onOpen = { restart ->
                                val creds = store.currentCreds() ?: error("未连接")
                                store.api.openTerminal(creds, threadId, restart = restart)
                            },
                            onPoll = { sinceSeq ->
                                val creds = store.currentCreds() ?: error("未连接")
                                store.api.pollTerminal(creds, threadId, sinceSeq = sinceSeq)
                            },
                            onWrite = { data ->
                                val creds = store.currentCreds() ?: error("未连接")
                                store.api.writeTerminalInput(creds, threadId, data)
                            },
                            onSignal = { sig ->
                                val creds = store.currentCreds() ?: error("未连接")
                                store.api.sendTerminalSignal(creds, threadId, sig)
                            },
                            onClear = {
                                val creds = store.currentCreds() ?: error("未连接")
                                store.api.clearTerminal(creds, threadId)
                            },
                        ),
                        onSendToAgent = { snippet ->
                            val existing = store.getThreadDraft(threadId)
                            val combined = if (existing.isBlank()) snippet else "$existing\n\n$snippet"
                            store.injectThreadDraft(threadId, combined)
                            Toast.makeText(context, "已将终端摘录写入会话输入框", Toast.LENGTH_SHORT).show()
                            onBack()
                        },
                        embeddedInInspector = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}
