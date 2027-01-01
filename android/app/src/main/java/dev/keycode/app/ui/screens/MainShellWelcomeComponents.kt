package dev.keycode.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.AgentChannel
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.ConnectionState
import dev.keycode.app.data.ProjectRecord
import dev.keycode.app.data.ProjectWorktreeOptionsResponse
import dev.keycode.app.data.RemoteHostSnapshot
import dev.keycode.app.data.ThreadSummary
import dev.keycode.app.data.computeFleetTotals
import dev.keycode.app.data.formatWorktreeBranchNamingLabel
import dev.keycode.app.data.formatWorktreeFolderName
import dev.keycode.app.data.formatWorktreeOriginPolicyLabel
import dev.keycode.app.data.prioritizePeerThreads
import dev.keycode.app.ui.components.resolveHostBadgeColor
import dev.keycode.app.ui.components.BentoPortraitHeroCard
import dev.keycode.app.ui.components.BentoQuickActionDock
import dev.keycode.app.ui.components.BentoRecentThreadCard
import dev.keycode.app.ui.components.DslHomeRenderActions
import dev.keycode.app.ui.components.DslHomeRenderData
import dev.keycode.app.ui.components.DslHomeTreeRenderer
import dev.keycode.app.ui.components.DslRecentThreadItem
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.KcIcon
import dev.keycode.app.ui.components.LocalComposerStyle
import dev.keycode.app.ui.components.ProviderBrandIcon
import dev.keycode.app.ui.components.ThreadRowStatusSlot
import dev.keycode.app.ui.components.resolveThreadRowBrandAlpha
import dev.keycode.app.ui.components.resolveThreadRowStatus
import dev.keycode.app.ui.components.resolveThreadTimerStartIso
import androidx.compose.ui.graphics.graphicsLayer
import dev.keycode.app.ui.components.ReconnectionBanner
import dev.keycode.app.ui.components.RunningPulse
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.ThemePackAvatarOrFallback
import dev.keycode.app.ui.components.ThemePackComposerBackgroundLayer
import dev.keycode.app.ui.components.ThemePackTopbarBackgroundLayer
import dev.keycode.app.ui.components.VoiceFloatingPreviewIsland
import dev.keycode.app.ui.components.VoiceInlineBarCenter
import dev.keycode.app.ui.components.VoiceInputHandle
import dev.keycode.app.ui.components.VoiceLockedActionCluster
import dev.keycode.app.ui.components.VoiceMicOrb
import dev.keycode.app.voice.VoiceSessionState
import dev.keycode.app.ui.components.VoiceTranscribingOrb
import dev.keycode.app.ui.components.Y2kWindowControlsStrip
import dev.keycode.app.ui.components.bentoDoubleBezelSurface
import dev.keycode.app.ui.components.bentoHardSurface
import dev.keycode.app.ui.components.bentoPrimaryBezelColor
import dev.keycode.app.ui.components.dslSurface
import dev.keycode.app.ui.components.formatCleanModelName
import dev.keycode.app.ui.components.formatCompactComposerModelLabel
import dev.keycode.app.ui.components.liquidGlassComposer
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.liquidGlassPopover
import dev.keycode.app.ui.components.resolveDslToneColor
import dev.keycode.app.ui.components.resolveThemePackTopBarCapsuleShape
import dev.keycode.app.ui.components.resolveThemePackTopBarOrbShape
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.ActiveThemePackState
import dev.keycode.app.ui.theme.DslComposerHeaderStyle
import dev.keycode.app.ui.theme.DslComposerSpec
import dev.keycode.app.ui.theme.DslSendButtonStyle
import dev.keycode.app.ui.theme.DslSurfaceKind
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import dev.keycode.app.ui.theme.ThemePackComposerStyle
import dev.keycode.app.ui.theme.ThemePackLayoutDsl
import dev.keycode.app.ui.theme.ThemePackLayoutTokens
import dev.keycode.app.voice.VoiceConfig
import dev.keycode.app.voice.VoicePhase

@Composable
internal fun WelcomeDynamicHomeBranch(
    homeDsl: ThemePackLayoutDsl,
    activeHomePack: ActiveThemePackState,
    projects: List<ProjectRecord>,
    threads: List<ThreadSummary>,
    selectedProjectId: String?,
    usageHeadline: String,
    homeUsageKindLabel: String,
    usageCost30d: Double,
    minQuotaPct: Int?,
    hostLabel: String,
    hostOnline: Boolean,
    hostBadgeColor: Color,
    savedHostsCount: Int,
    latencyMs: Long?,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenExternalSessions: () -> Unit,
    onOpenHost: () -> Unit,
    onSwitchHost: () -> Unit,
    onOpenExistingThread: (String) -> Unit,
    onLaunchPrompt: (String) -> Unit,
) {
    val usageSubText = buildString {
        if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
        if (usageCost30d > 0.0) {
            if (isNotEmpty()) append(" · ")
            append(homeUsageKindLabel)
        }
        if (isEmpty()) append("查看真实配额")
    }
    val hostSubText = buildString {
        latencyMs?.let { append("${it}ms · ") }
        append("${projects.size} 项目 · ${threads.size} 会话")
    }
    val dslCandidateThreads = remember(threads) {
        threads
            .sortedWith(
                compareByDescending<ThreadSummary> { it.status == "waiting" }
                    .thenByDescending { it.status == "running" }
                    .thenByDescending { it.updatedAt },
            )
            .take(6)
    }
    val dslRecentItems = dslCandidateThreads.map { thread ->
        val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
        val sub = listOfNotNull(
            thread.projectName?.takeIf { it.isNotBlank() },
            thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
            relTime.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { "最近更新" }
        val statusSpec = remember(
            thread.status,
            thread.isCompacting,
            thread.pendingRequest?.id,
            thread.pendingRequest?.method,
            thread.autoResume?.armed,
        ) {
            resolveThreadRowStatus(
                thread = thread,
                hasUnseenCompletion = false,
                isSelected = false,
                isArchived = false,
            )
        }
        DslRecentThreadItem(
            id = thread.id,
            title = thread.title.ifBlank { "未命名会话" },
            subtitle = sub,
            relTime = relTime,
            hasWorktree = !thread.worktreePath.isNullOrBlank(),
            statusSpec = statusSpec,
            timerStartIso = resolveThreadTimerStartIso(thread.runningStartedAt, thread.updatedAt),
        )
    }
    DslHomeTreeRenderer(
        nodes = homeDsl.home,
        activePack = activeHomePack,
        data = DslHomeRenderData(
            usageHeadline = usageHeadline,
            usageSubtitle = usageSubText,
            minQuotaPct = minQuotaPct,
            hostLabel = hostLabel,
            hostSubtitle = hostSubText,
            hostOnline = hostOnline,
            hostBadgeColor = hostBadgeColor,
            hostCount = savedHostsCount,
            projectCount = projects.size,
            threadCount = threads.size,
            latencyMs = latencyMs,
            recentThreads = dslRecentItems,
        ),
        actions = DslHomeRenderActions(
            onNewChat = { onOpenNewThreadSheet(selectedProjectId) },
            onOpenScheduled = onOpenScheduledTasks,
            onOpenCapabilities = onOpenCapabilities,
            onOpenAppearance = onOpenAppearance,
            onOpenUsage = onOpenUsage,
            onOpenBrowser = onOpenBrowser,
            onOpenExternalSessions = onOpenExternalSessions,
            onOpenHost = onOpenHost,
            onSwitchHost = onSwitchHost,
            onOpenThread = onOpenExistingThread,
            onLaunchPrompt = onLaunchPrompt,
        ),
        railDp = homeDsl.railDp.dp,
        gapDp = homeDsl.gapDp.dp,
    )
}

@Composable
internal fun WelcomeClassicScrollBody(
    dark: Boolean,
    activeHomePack: ActiveThemePackState?,
    hasHomePackWallpaper: Boolean,
    homeTokens: ThemePackLayoutTokens?,
    homeHorizontalPad: Dp,
    homeSectionGap: Dp,
    homeCardShape: RoundedCornerShape,
    homeScaledTopSafe: Int,
    isCenteredHomeHero: Boolean,
    showHomeLeftRail: Boolean,
    isFolioHome: Boolean,
    isZenHome: Boolean,
    isBentoHome: Boolean,
    effectiveHomeStartPad: Dp,
    effectiveHomeEndPad: Dp,
    projects: List<ProjectRecord>,
    threads: List<ThreadSummary>,
    selectedProject: ProjectRecord?,
    lastVisitedThread: ThreadSummary?,
    recentThreads: List<ThreadSummary>,
    minQuotaPct: Int?,
    usageCost30d: Double,
    homeUsageKindLabel: String,
    usageHeadline: String,
    hostLabel: String,
    hostBadgeColor: Color,
    hostOnline: Boolean,
    savedHostsCount: Int,
    latencyMs: Long?,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenHost: () -> Unit,
    onSwitchHost: () -> Unit,
    onOpenExistingThread: (String) -> Unit,
    onLaunchPrompt: (String) -> Unit,
    unseenCompletedThreadIds: Set<String> = emptySet(),
    unsentDraftThreadIds: Set<String> = emptySet(),
    activeThemeLabel: String = "默认主题",
    peerHostSnapshots: Map<String, RemoteHostSnapshot> = emptyMap(),
    onOpenPeerThread: (ConnectionCredentials, String) -> Unit = { _, _ -> },
) {
    val palette = LocalKeyCodePalette.current

    if (activeHomePack == null && !hasHomePackWallpaper && !isBentoHome && !isFolioHome && !isZenHome) {
        WelcomeOnyxMinimalScrollBody(
            selectedProject = selectedProject,
            projectsCount = projects.size,
            threads = threads,
            lastVisitedThread = lastVisitedThread,
            recentThreads = recentThreads,
            usageHeadline = usageHeadline,
            hostLabel = hostLabel,
            hostBadgeColor = hostBadgeColor,
            hostOnline = hostOnline,
            savedHostsCount = savedHostsCount,
            latencyMs = latencyMs,
            peerHostSnapshots = peerHostSnapshots,
            onOpenScheduledTasks = onOpenScheduledTasks,
            onOpenCapabilities = onOpenCapabilities,
            onOpenAppearance = onOpenAppearance,
            onOpenUsage = onOpenUsage,
            onOpenHost = onOpenHost,
            onSwitchHost = onSwitchHost,
            onOpenExistingThread = onOpenExistingThread,
            onOpenPeerThread = onOpenPeerThread,
            onLaunchPrompt = onLaunchPrompt,
            unseenCompletedThreadIds = unseenCompletedThreadIds,
            unsentDraftThreadIds = unsentDraftThreadIds,
            activeThemeLabel = activeThemeLabel,
        )
        return
    }

    if (!isBentoHome) {
        Spacer(Modifier.height(10.dp))
    }

    if (isBentoHome && activeHomePack != null) {
        WelcomeBentoHeroGrid(
            activeHomePack = activeHomePack,
            selectedProjectId = selectedProject?.id,
            projectsCount = projects.size,
            threadsCount = threads.size,
            minQuotaPct = minQuotaPct,
            usageCost30d = usageCost30d,
            homeUsageKindLabel = homeUsageKindLabel,
            usageHeadline = usageHeadline,
            hostLabel = hostLabel,
            hostBadgeColor = hostBadgeColor,
            hostOnline = hostOnline,
            savedHostsCount = savedHostsCount,
            latencyMs = latencyMs,
            onOpenNewThreadSheet = onOpenNewThreadSheet,
            onOpenScheduledTasks = onOpenScheduledTasks,
            onOpenCapabilities = onOpenCapabilities,
            onOpenAppearance = onOpenAppearance,
            onOpenUsage = onOpenUsage,
            onOpenHost = onOpenHost,
            onSwitchHost = onSwitchHost,
        )
    } else {
        WelcomeStandardHeroHeader(
            dark = dark,
            activeHomePack = activeHomePack,
            hasHomePackWallpaper = hasHomePackWallpaper,
            homeHorizontalPad = homeHorizontalPad,
            homeScaledTopSafe = homeScaledTopSafe,
            isCenteredHomeHero = isCenteredHomeHero,
            showHomeLeftRail = showHomeLeftRail,
            selectedProject = selectedProject,
            onLaunchPrompt = onLaunchPrompt,
        )
    }

    val homeCardAlpha = if (hasHomePackWallpaper && activeHomePack != null) {
        (activeHomePack.effectiveCardAlpha * (homeTokens?.homeCardAlphaMultiplier ?: 1f)).coerceIn(0.56f, 0.98f)
    } else {
        1f
    }

    val folioStageHomeShape = RoundedCornerShape(26.dp)
    Column(
        modifier = if (isFolioHome) {
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(folioStageHomeShape)
                .background(palette.card.copy(alpha = (homeCardAlpha * 1.04f).coerceIn(0.80f, 0.96f)))
                .border(0.9.dp, palette.border.copy(alpha = 0.74f), folioStageHomeShape)
                .padding(top = 10.dp, bottom = 14.dp)
        } else {
            Modifier.fillMaxWidth()
        },
        verticalArrangement = Arrangement.spacedBy(homeSectionGap),
    ) {
        if (isFolioHome) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.45f)),
            )
        }

        WelcomeRecentThreadsSection(
            dark = dark,
            hasHomePackWallpaper = hasHomePackWallpaper,
            homeCardShape = homeCardShape,
            homeCardAlpha = homeCardAlpha,
            showHomeLeftRail = showHomeLeftRail,
            isFolioHome = isFolioHome,
            isZenHome = isZenHome,
            isBentoHome = isBentoHome,
            effectiveHomeStartPad = effectiveHomeStartPad,
            effectiveHomeEndPad = effectiveHomeEndPad,
            lastVisitedThread = lastVisitedThread,
            recentThreads = recentThreads,
            onOpenExistingThread = onOpenExistingThread,
        )

        if (!isBentoHome) {
            WelcomeStatusGlanceRow(
                dark = dark,
                compactGlanceStrip = homeTokens?.homeCompactGlanceStrip == true,
                homeCardShape = homeCardShape,
                homeCardAlpha = homeCardAlpha,
                showHomeLeftRail = showHomeLeftRail,
                isFolioHome = isFolioHome,
                effectiveHomeStartPad = effectiveHomeStartPad,
                effectiveHomeEndPad = effectiveHomeEndPad,
                projectsCount = projects.size,
                threadsCount = threads.size,
                minQuotaPct = minQuotaPct,
                usageCost30d = usageCost30d,
                homeUsageKindLabel = homeUsageKindLabel,
                usageHeadline = usageHeadline,
                hostLabel = hostLabel,
                hostBadgeColor = hostBadgeColor,
                hostOnline = hostOnline,
                savedHostsCount = savedHostsCount,
                latencyMs = latencyMs,
                onOpenUsage = onOpenUsage,
                onOpenHost = onOpenHost,
                onSwitchHost = onSwitchHost,
            )
        }

        if (peerHostSnapshots.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad),
            ) {
                WelcomePeerHostsSection(
                    peerHostSnapshots = peerHostSnapshots,
                    cardShape = homeCardShape,
                    cardAlpha = homeCardAlpha,
                    onManageHosts = onSwitchHost,
                    onOpenPeerThread = onOpenPeerThread,
                )
            }
        }
    }
}

@Composable
private fun WelcomeOnyxMinimalScrollBody(
    selectedProject: ProjectRecord?,
    projectsCount: Int,
    threads: List<ThreadSummary>,
    lastVisitedThread: ThreadSummary?,
    recentThreads: List<ThreadSummary>,
    usageHeadline: String,
    hostLabel: String,
    hostBadgeColor: Color,
    hostOnline: Boolean,
    savedHostsCount: Int,
    latencyMs: Long?,
    peerHostSnapshots: Map<String, RemoteHostSnapshot>,
    onOpenScheduledTasks: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenHost: () -> Unit,
    onSwitchHost: () -> Unit,
    onOpenExistingThread: (String) -> Unit,
    onOpenPeerThread: (ConnectionCredentials, String) -> Unit,
    onLaunchPrompt: (String) -> Unit,
    unseenCompletedThreadIds: Set<String> = emptySet(),
    unsentDraftThreadIds: Set<String> = emptySet(),
    activeThemeLabel: String = "默认主题",
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val activeThreads = remember(threads) {
        threads.filter { it.archivedAt.isNullOrBlank() && (it.status == "running" || it.status == "waiting") }.take(4)
    }
    val activeIds = remember(activeThreads) { activeThreads.map { it.id }.toSet() }
    val quietRecent = remember(lastVisitedThread, recentThreads, threads, activeIds) {
        buildList {
            if (lastVisitedThread != null && lastVisitedThread.id !in activeIds) {
                add(lastVisitedThread)
            }
            recentThreads.forEach { t ->
                if (t.id !in activeIds && none { it.id == t.id }) add(t)
            }
            threads
                .filter { it.archivedAt.isNullOrBlank() && it.id !in activeIds }
                .sortedByDescending { it.updatedAt }
                .forEach { t ->
                    if (size < 7 && none { it.id == t.id }) add(t)
                }
        }.take(7)
    }
    val groupedCardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // 顶部紧凑三列光场工具胶囊：释放首屏纵深，让进行中/近期会话直接成为主角
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MinimalHomeQuickTile(
                icon = Icons.Rounded.AutoAwesome,
                label = "能力插件",
                meta = selectedProject?.name ?: "工作区",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenCapabilities()
                },
                modifier = Modifier.weight(1f),
            )
            MinimalHomeQuickTile(
                icon = Icons.Rounded.Schedule,
                label = "定时巡检",
                meta = "自动化",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenScheduledTasks()
                },
                modifier = Modifier.weight(1f),
            )
            MinimalHomeQuickTile(
                icon = Icons.Rounded.Palette,
                label = "外观主题",
                meta = activeThemeLabel,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenAppearance()
                },
                modifier = Modifier.weight(1f),
            )
        }

        // 轻量化单行主机状态与多机/用量胶囊
        val fleetTotals = remember(savedHostsCount, hostOnline, peerHostSnapshots) {
            computeFleetTotals(savedHostsCount, hostOnline, peerHostSnapshots)
        }
        val hasPeerActiveWork = remember(peerHostSnapshots) {
            peerHostSnapshots.values.any { it.runningCount > 0 || it.attentionCount > 0 }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp, start = 2.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (savedHostsCount > 1) onSwitchHost() else onOpenHost()
                    }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (hostOnline) hostBadgeColor else palette.warning),
                )
                val statusSummary = buildString {
                    append(hostLabel.ifBlank { "宿主机" })
                    if (savedHostsCount > 1) {
                        append(" · ${fleetTotals.onlineHosts}/${fleetTotals.totalHosts} 在线")
                    }
                    latencyMs?.let { append(" · ${it}ms") }
                    append(" · $projectsCount 项目")
                    if (fleetTotals.peerAttentionCount > 0) {
                        append(" · ${fleetTotals.peerAttentionCount} 跨机待审批")
                    }
                }
                Text(
                    text = statusSummary,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = 11.5.sp,
                    ),
                    color = if (fleetTotals.peerAttentionCount > 0) palette.warning else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSwitchHost()
                        }
                        .padding(horizontal = 7.dp, vertical = 3.5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = "多宿主机集群",
                            tint = if (savedHostsCount > 1) palette.accent else palette.secondaryText,
                            modifier = Modifier.size(12.dp),
                        )
                        if (savedHostsCount > 1) {
                            Text(
                                text = "${fleetTotals.onlineHosts}/${fleetTotals.totalHosts}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.5.sp,
                                ),
                                color = palette.accent,
                            )
                        }
                    }
                }
                Text(
                    text = usageHeadline.ifBlank { "用量" },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.5.sp,
                    ),
                    color = palette.secondaryText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenUsage()
                        }
                        .padding(horizontal = 9.dp, vertical = 3.5.dp),
                )
            }
        }

        if (activeThreads.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "进行中",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    ),
                    color = palette.secondaryText,
                )
                Text(
                    text = activeThreads.size.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                    ),
                    color = palette.accent,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(groupedCardShape)
                    .background(palette.card)
                    .border(0.75.dp, palette.hairline, groupedCardShape),
            ) {
                activeThreads.forEachIndexed { index, thread ->
                    MinimalHomeThreadRow(
                        thread = thread,
                        highlightRecent = false,
                        hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                        hasUnsentDraft = thread.id in unsentDraftThreadIds,
                        onClick = { onOpenExistingThread(thread.id) },
                    )
                    if (index < activeThreads.lastIndex) {
                        EditorialHairline(startIndent = 38.dp, endIndent = 12.dp)
                    }
                }
            }
        }

        if (peerHostSnapshots.isNotEmpty() && hasPeerActiveWork) {
            Spacer(Modifier.height(10.dp))
            WelcomePeerHostsSection(
                peerHostSnapshots = peerHostSnapshots,
                cardShape = groupedCardShape,
                cardAlpha = 1f,
                onManageHosts = onSwitchHost,
                onOpenPeerThread = onOpenPeerThread,
            )
        }

        if (quietRecent.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "近期",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    ),
                    color = palette.mutedText,
                )
                Text(
                    text = quietRecent.size.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = 11.sp,
                    ),
                    color = palette.mutedText.copy(alpha = 0.72f),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(groupedCardShape)
                    .background(palette.card)
                    .border(0.75.dp, palette.hairline, groupedCardShape),
            ) {
                quietRecent.forEachIndexed { index, thread ->
                    MinimalHomeThreadRow(
                        thread = thread,
                        highlightRecent = lastVisitedThread != null && thread.id == lastVisitedThread.id,
                        hasUnseenCompletion = thread.id in unseenCompletedThreadIds,
                        hasUnsentDraft = thread.id in unsentDraftThreadIds,
                        onClick = { onOpenExistingThread(thread.id) },
                    )
                    if (index < quietRecent.lastIndex) {
                        EditorialHairline(startIndent = 38.dp, endIndent = 12.dp)
                    }
                }
            }
        } else if (activeThreads.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp, start = 2.dp, end = 2.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KcIcon(
                    resId = R.drawable.ic_apsis_mark,
                    size = 34.dp,
                    tint = Color.Unspecified,
                )
                Text(
                    text = "今天想构建什么？",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                    ),
                    color = palette.foreground,
                )
                Text(
                    text = if (selectedProject != null) {
                        "当前工作区：${selectedProject.name} · 直接在下方键入即可发起会话"
                    } else {
                        "左上角打开侧边栏选择或添加宿主机项目"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
                Spacer(Modifier.height(4.dp))
                val quickPrompts = listOf(
                    "检查当前 Git 变更并总结要点",
                    "运行测试并排查所有报错",
                    "梳理当前项目核心架构",
                )
                quickPrompts.forEach { prompt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springPress(0.98f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                            .clickable { onLaunchPrompt(prompt) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        if (peerHostSnapshots.isNotEmpty() && !hasPeerActiveWork) {
            Spacer(Modifier.height(12.dp))
            WelcomePeerHostsSection(
                peerHostSnapshots = peerHostSnapshots,
                cardShape = groupedCardShape,
                cardAlpha = 1f,
                onManageHosts = onSwitchHost,
                onOpenPeerThread = onOpenPeerThread,
            )
        }
    }
}

@Composable
private fun WelcomePeerHostsSection(
    peerHostSnapshots: Map<String, RemoteHostSnapshot>,
    cardShape: RoundedCornerShape,
    cardAlpha: Float,
    onManageHosts: () -> Unit,
    onOpenPeerThread: (ConnectionCredentials, String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val peers = remember(peerHostSnapshots) {
        peerHostSnapshots.values.sortedWith(
            compareByDescending<RemoteHostSnapshot> { it.attentionCount }
                .thenByDescending { it.runningCount }
                .thenByDescending { it.online }
                .thenBy { it.displayName },
        )
    }
    if (peers.isEmpty()) return

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "其他在线宿主机",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                ),
                color = palette.secondaryText,
            )
            Text(
                text = "管理全部",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                ),
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onManageHosts()
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        peers.forEach { snap ->
            val badgeCol = resolveHostBadgeColor(snap.host.badgeColorHex, palette.accent)
            val topThreads = remember(snap.threads) { prioritizePeerThreads(snap.threads, limit = 3) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(palette.card.copy(alpha = cardAlpha))
                    .border(0.75.dp, palette.hairline, cardShape),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onManageHosts()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (snap.online) badgeCol else palette.mutedText.copy(alpha = 0.4f)),
                    )
                    Text(
                        text = snap.displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (snap.attentionCount > 0) {
                        Text(
                            text = "${snap.attentionCount} 审批",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            ),
                            color = palette.warning,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.warning.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    if (snap.runningCount > 0) {
                        Text(
                            text = "${snap.runningCount} 运行",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp,
                            ),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(palette.accentSoft)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    Text(
                        text = when {
                            snap.online && snap.latencyMs != null -> "${snap.latencyMs}ms"
                            snap.online -> "在线"
                            snap.connecting -> "连接中"
                            else -> "离线"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 10.5.sp,
                        ),
                        color = if (snap.online) palette.success else palette.mutedText,
                    )
                }

                if (topThreads.isNotEmpty()) {
                    EditorialHairline(startIndent = 12.dp, endIndent = 12.dp)
                    topThreads.forEachIndexed { idx, thread ->
                        MinimalHomeThreadRow(
                            thread = thread,
                            highlightRecent = false,
                            onClick = { onOpenPeerThread(snap.host, thread.id) },
                        )
                        if (idx < topThreads.lastIndex) {
                            EditorialHairline(startIndent = 38.dp, endIndent = 12.dp)
                        }
                    }
                } else {
                    EditorialHairline(startIndent = 12.dp, endIndent = 12.dp)
                    Text(
                        text = if (snap.online) {
                            "${snap.projects.size} 个工作区 · 暂无近期会话"
                        } else {
                            snap.lastError ?: "等待宿主机连通…"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MinimalHomeQuickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .springPress(0.96f)
            .clip(shape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.mutedText.copy(alpha = 0.55f),
                modifier = Modifier.size(13.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MinimalHomeThreadRow(
    thread: ThreadSummary,
    highlightRecent: Boolean,
    hasUnseenCompletion: Boolean = false,
    hasUnsentDraft: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
    val statusSpec = remember(
        thread.status,
        thread.isCompacting,
        thread.pendingRequest?.id,
        thread.pendingRequest?.method,
        hasUnseenCompletion,
    ) {
        resolveThreadRowStatus(
            thread = thread,
            hasUnseenCompletion = hasUnseenCompletion,
            isSelected = false,
            isArchived = false,
        )
    }
    val brandAlpha = remember(statusSpec, highlightRecent) {
        resolveThreadRowBrandAlpha(
            statusSpec = statusSpec,
            isSelected = highlightRecent,
            isArchived = false,
        )
    }
    val emphasizeTitle = highlightRecent || statusSpec?.emphasizeTitle == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer { alpha = brandAlpha },
            contentAlignment = Alignment.Center,
        ) {
            ProviderBrandIcon(
                provider = thread.provider,
                modelId = thread.modelId,
                engine = thread.engine,
                size = 15.dp,
            )
        }
        if (hasUnsentDraft) {
            KcIcon(
                resId = R.drawable.ic_t3_draft_pen,
                contentDescription = "有未发送草稿",
                tint = palette.mutedText.copy(alpha = 0.85f),
                size = 11.5.dp,
            )
        }
        Text(
            text = thread.title.ifBlank { "未命名会话" },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (emphasizeTitle) FontWeight.Medium else FontWeight.Normal,
                fontSize = 14.5.sp,
            ),
            color = if (emphasizeTitle) palette.foreground else palette.foreground.copy(alpha = 0.86f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!thread.worktreePath.isNullOrBlank()) {
            Text(
                text = "WT",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.well)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        ThreadRowStatusSlot(
            statusSpec = statusSpec,
            fallbackTime = relTime,
            isSelected = highlightRecent,
            startedAtIso = resolveThreadTimerStartIso(thread.runningStartedAt, thread.updatedAt),
        )
    }
}

@Composable
private fun WelcomeBentoHeroGrid(
    activeHomePack: ActiveThemePackState,
    selectedProjectId: String?,
    projectsCount: Int,
    threadsCount: Int,
    minQuotaPct: Int?,
    usageCost30d: Double,
    homeUsageKindLabel: String,
    usageHeadline: String,
    hostLabel: String,
    hostBadgeColor: Color,
    hostOnline: Boolean,
    savedHostsCount: Int,
    latencyMs: Long?,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenScheduledTasks: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenHost: () -> Unit,
    onSwitchHost: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val bentoKpiColor = activeHomePack.effectiveAccent2Color ?: palette.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(228.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BentoPortraitHeroCard(
            activePack = activeHomePack,
            modifier = Modifier
                .weight(0.46f)
                .fillMaxHeight(),
        )
        Column(
            modifier = Modifier
                .weight(0.54f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .springPress(0.97f)
                    .bentoHardSurface(
                        shape = RoundedCornerShape(14.dp),
                        bgColor = palette.card,
                        borderColor = palette.border,
                        borderWidthDp = 1.5.dp,
                    )
                    .clickable(onClick = onOpenUsage)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "用量与额度",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.mutedText,
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (minQuotaPct != null && minQuotaPct < 25) palette.warning else bentoKpiColor),
                    )
                }
                Text(
                    text = usageHeadline,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = bentoKpiColor,
                    maxLines = 1,
                )
                Text(
                    text = buildString {
                        if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
                        if (usageCost30d > 0.0) {
                            if (isNotEmpty()) append(" · ")
                            append(homeUsageKindLabel)
                        }
                        if (isEmpty()) append("查看真实配额")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (minQuotaPct != null && minQuotaPct < 25) palette.warning else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .springPress(0.97f)
                    .bentoHardSurface(
                        shape = RoundedCornerShape(14.dp),
                        bgColor = palette.card,
                        borderColor = palette.border,
                        borderWidthDp = 1.5.dp,
                    )
                    .clickable(onClick = onOpenHost)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hostOnline) hostBadgeColor else palette.warning),
                        )
                        Text(
                            text = "开发主机",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                    }
                    Text(
                        text = if (savedHostsCount > 1) "切换($savedHostsCount)" else "切换",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accentSoft)
                            .clickable(onClick = onSwitchHost)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
                Text(
                    text = hostLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        latencyMs?.let { append("${it}ms · ") }
                        append("$projectsCount 项目 · $threadsCount 会话")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    BentoQuickActionDock(
        onNewChat = { onOpenNewThreadSheet(selectedProjectId) },
        onOpenScheduled = onOpenScheduledTasks,
        onOpenCapabilities = onOpenCapabilities,
        onOpenAppearance = onOpenAppearance,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
private fun WelcomeStandardHeroHeader(
    dark: Boolean,
    activeHomePack: ActiveThemePackState?,
    hasHomePackWallpaper: Boolean,
    homeHorizontalPad: Dp,
    homeScaledTopSafe: Int,
    isCenteredHomeHero: Boolean,
    showHomeLeftRail: Boolean,
    selectedProject: ProjectRecord?,
    onLaunchPrompt: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    if (hasHomePackWallpaper && activeHomePack != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = homeHorizontalPad),
            horizontalAlignment = if (isCenteredHomeHero) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.height((homeScaledTopSafe * 0.45f).dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(
                    10.dp,
                    if (isCenteredHomeHero) Alignment.CenterHorizontally else Alignment.Start,
                ),
            ) {
                ThemePackAvatarOrFallback(size = 40.dp) {
                    KcIcon(
                        resId = R.drawable.ic_apsis_mark,
                        size = 34.dp,
                        tint = Color.Unspecified,
                    )
                }
                Surface(
                    shape = if (showHomeLeftRail) RoundedCornerShape(8.dp) else RoundedCornerShape(999.dp),
                    color = palette.card.copy(alpha = 0.78f),
                    border = androidx.compose.foundation.BorderStroke(
                        0.75.dp,
                        if (showHomeLeftRail) palette.accent.copy(alpha = 0.45f) else palette.border,
                    ),
                ) {
                    Text(
                        text = activeHomePack.pack.manifest.name,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            val haloShadow = androidx.compose.ui.graphics.Shadow(
                color = palette.canvas.copy(alpha = if (dark) 0.82f else 0.90f),
                offset = Offset(0f, 1.5f),
                blurRadius = 12f,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showHomeLeftRail && !isCenteredHomeHero) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(palette.accent),
                    )
                }
                Text(
                    text = activeHomePack.effectiveHomeGreeting ?: "今天想构建什么？",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.5).sp,
                        shadow = haloShadow,
                    ),
                    color = palette.foreground,
                    textAlign = if (isCenteredHomeHero) TextAlign.Center else TextAlign.Start,
                )
            }
            Text(
                text = activeHomePack.effectiveHomeSubtitle ?: if (selectedProject != null) {
                    "当前工作区：${selectedProject.name} · 直接键入即可发起会话"
                } else {
                    "左上角打开侧边栏选择或添加宿主机项目"
                },
                style = MaterialTheme.typography.bodyMedium.copy(shadow = haloShadow),
                color = palette.secondaryText,
                textAlign = if (isCenteredHomeHero) TextAlign.Center else TextAlign.Start,
            )
        }
    } else {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KcIcon(
                resId = R.drawable.ic_apsis_mark,
                size = 42.dp,
                tint = Color.Unspecified,
            )
            Text(
                text = activeHomePack?.effectiveHomeGreeting ?: "今天想构建什么？",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp,
                ),
                color = palette.foreground,
            )
            Text(
                text = activeHomePack?.effectiveHomeSubtitle ?: if (selectedProject != null) {
                    "当前工作区：${selectedProject.name} · 直接键入即可发起会话"
                } else {
                    "左上角打开侧边栏选择或添加宿主机项目"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedText,
            )
        }

        val starters = listOf(
            Triple("检查当前 Git 变更并总结要点", R.drawable.ic_tree_git, if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)),
            Triple("运行测试并排查所有报错", R.drawable.ic_tree_terminal, if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)),
            Triple("梳理当前项目核心架构", R.drawable.ic_tree_graph, if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            starters.forEach { (prompt, iconRes, badgeTint) ->
                Row(
                    modifier = Modifier
                        .springPress(0.95f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.border, RoundedCornerShape(18.dp))
                        .clickable { onLaunchPrompt(prompt) }
                        .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(badgeTint.copy(alpha = if (dark) 0.18f else 0.13f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        KcIcon(resId = iconRes, size = 14.dp, tint = badgeTint)
                    }
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = palette.foreground,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeRecentThreadsSection(
    dark: Boolean,
    hasHomePackWallpaper: Boolean,
    homeCardShape: RoundedCornerShape,
    homeCardAlpha: Float,
    showHomeLeftRail: Boolean,
    isFolioHome: Boolean,
    isZenHome: Boolean,
    isBentoHome: Boolean,
    effectiveHomeStartPad: Dp,
    effectiveHomeEndPad: Dp,
    lastVisitedThread: ThreadSummary?,
    recentThreads: List<ThreadSummary>,
    onOpenExistingThread: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current

    if (lastVisitedThread != null) {
        val resumeRel = remember(lastVisitedThread.updatedAt) { formatDrawerRelativeTime(lastVisitedThread.updatedAt) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                .springPress(0.97f)
                .clip(homeCardShape)
                .background(
                    when {
                        isFolioHome -> palette.cardAlt.copy(alpha = if (dark) 0.58f else 0.86f)
                        hasHomePackWallpaper -> palette.card.copy(alpha = homeCardAlpha)
                        else -> palette.accent.copy(alpha = if (dark) 0.13f else 0.08f)
                    },
                )
                .border(0.85.dp, palette.accent.copy(alpha = if (dark) 0.38f else 0.28f), homeCardShape)
                .clickable { onOpenExistingThread(lastVisitedThread.id) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.card.copy(alpha = if (dark) 0.88f else 0.96f)),
                contentAlignment = Alignment.Center,
            ) {
                ProviderBrandIcon(
                    provider = lastVisitedThread.provider,
                    modelId = lastVisitedThread.modelId,
                    engine = lastVisitedThread.engine,
                    size = 18.dp,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "继续刚才的对话",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.accent,
                )
                Text(
                    text = lastVisitedThread.title.ifBlank { "未命名会话" },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val resumeSub = listOfNotNull(
                    lastVisitedThread.projectName?.takeIf { it.isNotBlank() },
                    lastVisitedThread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                    resumeRel.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (resumeSub.isNotBlank()) {
                    Text(
                        text = resumeSub,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "回到对话 ›",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.accent,
            )
        }
    }

    if (recentThreads.isNotEmpty()) {
        Column(
            modifier = Modifier.padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (isZenHome) "INDEX // 最近手稿" else "继续最近会话",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (isZenHome) LocalCodeFontFamily.current else MaterialTheme.typography.labelMedium.fontFamily,
                ),
                color = palette.mutedText,
                modifier = Modifier.padding(start = 4.dp),
            )
            if (isZenHome) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    recentThreads.forEachIndexed { idx, thread ->
                        if (idx > 0) EditorialHairline()
                        val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenExistingThread(thread.id) }
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = String.format(java.util.Locale.US, "%02d", idx + 1),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = LocalCodeFontFamily.current,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = palette.accent,
                            )
                            Text(
                                text = thread.title.ifBlank { "未命名会话" },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!thread.worktreePath.isNullOrBlank()) {
                                Text(
                                    text = "WT",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontFamily = LocalCodeFontFamily.current,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.accentSoft)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            Text(
                                text = relTime.ifBlank { "最近" },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        }
                    }
                }
            } else if (isBentoHome) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    recentThreads.forEach { thread ->
                        val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                        val sub = listOfNotNull(
                            thread.projectName?.takeIf { it.isNotBlank() },
                            thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                            relTime.takeIf { it.isNotBlank() },
                        ).joinToString(" · ").ifBlank { "最近更新" }
                        BentoRecentThreadCard(
                            title = thread.title.ifBlank { "未命名会话" },
                            subtitle = sub,
                            hasWorktree = !thread.worktreePath.isNullOrBlank(),
                            onClick = { onOpenExistingThread(thread.id) },
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(homeCardShape)
                        .background(
                            if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                            else palette.card.copy(alpha = homeCardAlpha),
                        )
                        .then(
                            if (showHomeLeftRail) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    drawRect(
                                        color = palette.accent.copy(alpha = 0.80f),
                                        topLeft = Offset.Zero,
                                        size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .border(0.75.dp, palette.border, homeCardShape),
                ) {
                    recentThreads.forEachIndexed { idx, thread ->
                        if (idx > 0) EditorialHairline(startIndent = 54.dp)
                        val relTime = remember(thread.updatedAt) { formatDrawerRelativeTime(thread.updatedAt) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenExistingThread(thread.id) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.90f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                ProviderBrandIcon(
                                    provider = thread.provider,
                                    modelId = thread.modelId,
                                    engine = thread.engine,
                                    size = 17.dp,
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = thread.title.ifBlank { "未命名会话" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val wtTag = thread.worktreePath
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { "WT:${thread.branch?.takeIf { b -> b.isNotBlank() } ?: "隔离"}" }
                                val sub = listOfNotNull(
                                    thread.projectName?.takeIf { it.isNotBlank() },
                                    thread.modelId?.takeIf { it.isNotBlank() }?.let { formatCleanModelName(it, it) },
                                    relTime.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                if (wtTag != null || sub.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (wtTag != null) {
                                            Text(
                                                text = wtTag,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontFamily = LocalCodeFontFamily.current,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = palette.accent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(palette.accentSoft)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            if (thread.status == "running") {
                                RunningPulse(color = palette.accent, size = 8.dp)
                            } else if (thread.status == "waiting") {
                                StatusDot(palette.warning)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = palette.mutedText.copy(alpha = 0.65f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeStatusGlanceRow(
    dark: Boolean,
    compactGlanceStrip: Boolean,
    homeCardShape: RoundedCornerShape,
    homeCardAlpha: Float,
    showHomeLeftRail: Boolean,
    isFolioHome: Boolean,
    effectiveHomeStartPad: Dp,
    effectiveHomeEndPad: Dp,
    projectsCount: Int,
    threadsCount: Int,
    minQuotaPct: Int?,
    usageCost30d: Double,
    homeUsageKindLabel: String,
    usageHeadline: String,
    hostLabel: String,
    hostBadgeColor: Color,
    hostOnline: Boolean,
    savedHostsCount: Int,
    latencyMs: Long?,
    onOpenUsage: () -> Unit,
    onOpenHost: () -> Unit,
    onSwitchHost: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    if (compactGlanceStrip) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                .clip(homeCardShape)
                .background(palette.card.copy(alpha = homeCardAlpha))
                .border(0.75.dp, palette.border.copy(alpha = 0.72f), homeCardShape)
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenUsage),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "额度",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Text(
                    text = usageHeadline,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                )
                if (minQuotaPct != null && usageCost30d > 0.0) {
                    Text(
                        text = "$minQuotaPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (minQuotaPct < 25) palette.warning else palette.mutedText,
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(0.8.dp)
                    .height(16.dp)
                    .background(palette.separator),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenHost),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (hostOnline) hostBadgeColor else palette.warning),
                )
                Text(
                    text = hostLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = latencyMs?.let { "${it}ms" } ?: "${projectsCount}项",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = palette.mutedText,
                    maxLines = 1,
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = effectiveHomeStartPad, end = effectiveHomeEndPad)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .springPress(0.97f)
                    .clip(homeCardShape)
                    .background(
                        if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                        else palette.card.copy(alpha = homeCardAlpha),
                    )
                    .then(
                        if (showHomeLeftRail) {
                            Modifier.drawWithContent {
                                drawContent()
                                drawRect(
                                    color = palette.accent.copy(alpha = 0.78f),
                                    topLeft = Offset.Zero,
                                    size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .border(0.75.dp, palette.border, homeCardShape)
                    .clickable(onClick = onOpenUsage)
                    .padding(start = if (showHomeLeftRail) 15.dp else 13.dp, end = 13.dp, top = 11.dp, bottom = 11.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "用量与额度",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.mutedText,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = palette.mutedText.copy(alpha = 0.6f),
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = usageHeadline,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCodeFontFamily.current,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                )
                Text(
                    text = buildString {
                        if (minQuotaPct != null) append("余量 ${minQuotaPct}%")
                        if (usageCost30d > 0.0) {
                            if (isNotEmpty()) append(" · ")
                            append(homeUsageKindLabel)
                        }
                        if (isEmpty()) append("真实费用与配额")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (minQuotaPct != null && minQuotaPct < 25) palette.warning else palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .springPress(0.97f)
                    .clip(homeCardShape)
                    .background(
                        if (isFolioHome) palette.cardAlt.copy(alpha = if (dark) 0.56f else 0.82f)
                        else palette.card.copy(alpha = homeCardAlpha),
                    )
                    .then(
                        if (showHomeLeftRail) {
                            Modifier.drawWithContent {
                                drawContent()
                                drawRect(
                                    color = hostBadgeColor.copy(alpha = 0.78f),
                                    topLeft = Offset.Zero,
                                    size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height),
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .border(0.75.dp, palette.border, homeCardShape)
                    .clickable(onClick = onOpenHost)
                    .padding(start = if (showHomeLeftRail) 15.dp else 13.dp, end = 13.dp, top = 11.dp, bottom = 11.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (hostOnline) hostBadgeColor else palette.warning),
                        )
                        Text(
                            text = "开发主机",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.mutedText,
                        )
                    }
                    Text(
                        text = if (savedHostsCount > 1) "切换($savedHostsCount)" else "切换",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.accentSoft)
                            .clickable(onClick = onSwitchHost)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = hostLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        latencyMs?.let { append("${it}ms · ") }
                        append("$projectsCount 项目 · $threadsCount 会话")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun WelcomeTopChromeBar(
    dark: Boolean,
    activeHomePack: ActiveThemePackState?,
    homeTokens: ThemePackLayoutTokens?,
    homeDsl: ThemePackLayoutDsl?,
    isBentoHome: Boolean,
    isRailHome: Boolean,
    selectedProjectId: String?,
    defaultChannel: AgentChannel?,
    defaultModelLabel: String,
    heroWorkspaceMode: String,
    projectWtOptions: ProjectWorktreeOptionsResponse?,
    heroAttachLabel: String?,
    heroBaseRef: String?,
    hostLabel: String,
    connectionState: ConnectionState,
    connectionError: String?,
    latencyMs: Long?,
    attentionCount: Int,
    onOpenDrawer: () -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenHost: () -> Unit,
    onRetryConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val homeTopBarOrbShape = resolveThemePackTopBarOrbShape(activeHomePack, CircleShape)
    val homeTopBarCapsuleShape = resolveThemePackTopBarCapsuleShape(activeHomePack, CircleShape)
    val homeTopBarHorizontalPad = (homeTokens?.topBarHorizontalPaddingDp ?: 12).dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = homeTopBarHorizontalPad, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val homeDslTop = homeDsl?.topBar
            val isBareMinimal = activeHomePack == null && homeDslTop == null && !isBentoHome
            val homeTopSize = when {
                homeDslTop != null -> homeDslTop.heightDp.dp
                isBentoHome -> 38.dp
                isBareMinimal -> 40.dp
                else -> 44.dp
            }
            val homeTopBezel = homeDslTop?.let { resolveDslToneColor(it.bezelTone, palette, activeHomePack, dark) }
                ?: bentoPrimaryBezelColor(dark, palette.border)
            val homeBareBtn = homeDslTop?.bareButtons == true || isBareMinimal
            val homeBareTitle = homeDslTop?.bareTitle == true || isBareMinimal
            val homeLeftIconSize = when {
                homeDslTop?.bareButtons == true -> 28.dp
                isBareMinimal -> 20.dp
                else -> 19.dp
            }
            val homeRightIconSize = when {
                homeDslTop?.bareButtons == true -> 28.dp
                isBareMinimal -> 19.dp
                else -> 18.dp
            }
            Box(
                modifier = Modifier
                    .size(homeTopSize)
                    .springPress(0.90f)
                    .then(
                        when {
                            homeBareBtn -> Modifier.clip(CircleShape)
                            homeDslTop != null -> Modifier.dslSurface(
                                kind = homeDslTop.surface,
                                cornerDp = homeDslTop.cornerDp.dp,
                                bgColor = palette.card,
                                borderColor = homeTopBezel,
                                innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                dark = dark,
                            )
                            isBentoHome -> Modifier.bentoHardSurface(
                                shape = homeTopBarOrbShape,
                                bgColor = palette.card,
                                borderColor = homeTopBezel,
                                borderWidthDp = 1.5.dp,
                            )
                            else -> Modifier.liquidGlassPill(shape = homeTopBarOrbShape, dark = dark, baseColor = palette.card)
                        },
                    )
                    .clickable(onClick = onOpenDrawer),
                contentAlignment = Alignment.Center,
            ) {
                KcIcon(resId = R.drawable.ic_kc_menu, size = homeLeftIconSize, tint = palette.foreground)
                if (attentionCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(if (isBareMinimal) 7.dp else 9.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(palette.warning),
                    )
                }
            }

            val welcomeChannel = defaultChannel?.name?.takeIf { it.isNotBlank() && it != defaultModelLabel }
            val isHeroWt = heroWorkspaceMode != "root" && (projectWtOptions?.isRepo != false)
            val heroWtLabel = if (isHeroWt) {
                heroAttachLabel?.takeIf { it.isNotBlank() }
                    ?: heroBaseRef?.takeIf { it.isNotBlank() }
                    ?: "WT"
            } else {
                null
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(homeTopSize)
                    .springPress(0.97f)
                    .then(
                        when {
                            homeBareTitle -> Modifier.clip(RoundedCornerShape(12.dp))
                            homeDslTop != null -> Modifier.dslSurface(
                                kind = homeDslTop.surface,
                                cornerDp = homeDslTop.cornerDp.dp,
                                bgColor = palette.card,
                                borderColor = homeTopBezel,
                                innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                dark = dark,
                            )
                            isBentoHome -> Modifier.bentoHardSurface(
                                shape = homeTopBarCapsuleShape,
                                bgColor = palette.card,
                                borderColor = homeTopBezel,
                                borderWidthDp = 1.5.dp,
                            )
                            else -> Modifier.liquidGlassPill(shape = homeTopBarCapsuleShape, dark = dark, baseColor = palette.card)
                        },
                    )
                    .then(
                        if (homeTokens?.topBarAccentHairline == true) {
                            Modifier.drawWithContent {
                                drawContent()
                                val h = 1.6.dp.toPx()
                                val inset = (size.width * 0.16f).coerceAtMost(36.dp.toPx())
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            0.5f to palette.accent.copy(alpha = 0.65f),
                                            1f to Color.Transparent,
                                        ),
                                        startX = inset,
                                        endX = size.width - inset,
                                    ),
                                    start = Offset(inset, size.height - h * 0.6f),
                                    end = Offset(size.width - inset, size.height - h * 0.6f),
                                    strokeWidth = h,
                                )
                            }
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onOpenNewThreadSheet(selectedProjectId) },
                contentAlignment = Alignment.Center,
            ) {
                if (!homeBareTitle && homeDslTop == null && !isBentoHome && activeHomePack != null) {
                    ThemePackTopbarBackgroundLayer(
                        shape = homeTopBarCapsuleShape,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                val topHostTitle = hostLabel.ifBlank { activeHomePack?.effectiveDrawerBrand ?: "Apsis" }
                val topSubParts = buildList {
                    if (welcomeChannel != null) add(welcomeChannel)
                    if (heroWtLabel != null) add("WT:$heroWtLabel")
                    if (latencyMs != null) add("${latencyMs}ms")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = topHostTitle,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                lineHeight = 17.sp,
                            ),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "配置新会话模型与渠道",
                            tint = palette.mutedText,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (topSubParts.isNotEmpty()) {
                        Text(
                            text = topSubParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                            ),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!isRailHome) {
                val hostDotColor = when (connectionState) {
                    ConnectionState.CONNECTED -> palette.success
                    ConnectionState.CONNECTING -> palette.warning
                    else -> palette.danger
                }
                Box(
                    modifier = Modifier
                        .size(homeTopSize)
                        .springPress(0.90f)
                        .then(
                            when {
                                homeBareBtn -> Modifier.clip(CircleShape)
                                homeDslTop != null -> Modifier.dslSurface(
                                    kind = homeDslTop.surface,
                                    cornerDp = homeDslTop.cornerDp.dp,
                                    bgColor = palette.card,
                                    borderColor = homeTopBezel,
                                    innerBezelColor = palette.accent.copy(alpha = 0.36f),
                                    dark = dark,
                                )
                                isBentoHome -> Modifier.bentoHardSurface(
                                    shape = homeTopBarOrbShape,
                                    bgColor = palette.card,
                                    borderColor = homeTopBezel,
                                    borderWidthDp = 1.5.dp,
                                )
                                else -> Modifier.liquidGlassPill(shape = homeTopBarOrbShape, dark = dark, baseColor = palette.card)
                            },
                        )
                        .clickable(onClick = onOpenHost),
                    contentAlignment = Alignment.Center,
                ) {
                    KcIcon(
                        resId = R.drawable.ic_kc_host,
                        size = homeRightIconSize,
                        tint = if (homeDslTop?.accentRightIcon ?: isBentoHome) palette.accent else palette.foreground,
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(if (isBareMinimal) 7.dp else 9.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(hostDotColor),
                    )
                }
            }
        }

        ReconnectionBanner(
            connectionState = connectionState,
            connectionError = connectionError,
            onRetry = onRetryConnect,
        )
    }
}

@Composable
internal fun WelcomeRightAtelierRail(
    dark: Boolean,
    collapsed: Boolean,
    selectedProjectId: String?,
    onToggleCollapsed: (Boolean) -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
    onOpenUsage: () -> Unit,
    onOpenHost: () -> Unit,
    imeInsets: WindowInsets = WindowInsets.ime,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars))
            .padding(
                end = if (collapsed) 0.dp else 10.dp,
                bottom = 132.dp,
            )
            .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
    ) {
            if (collapsed) {
                val pillShape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
                Box(
                    modifier = Modifier
                        .liquidGlassPill(shape = pillShape, dark = dark, baseColor = palette.card)
                        .border(0.75.dp, palette.border, pillShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleCollapsed(false)
                        }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = "展开右侧竖栏",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                val railShape = RoundedCornerShape(18.dp)
                Column(
                    modifier = Modifier
                        .liquidGlassPopover(shape = railShape, dark = dark, baseColor = palette.card)
                        .border(0.8.dp, palette.border, railShape)
                        .padding(5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .springPress(0.90f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(palette.accentSoft)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenNewThreadSheet(selectedProjectId)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        KcIcon(resId = R.drawable.ic_kc_new_chat, size = 16.dp, tint = palette.accent)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .springPress(0.90f)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenUsage()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        KcIcon(resId = R.drawable.ic_kc_usage, size = 16.dp, tint = palette.foreground)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .springPress(0.90f)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenHost()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        KcIcon(resId = R.drawable.ic_kc_host, size = 16.dp, tint = palette.foreground)
                    }
                    HorizontalDivider(
                        color = palette.separator.copy(alpha = 0.55f),
                        thickness = 0.6.dp,
                        modifier = Modifier.width(22.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleCollapsed(true)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "收起右侧竖栏",
                            tint = palette.mutedText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }

@Composable
internal fun WelcomeHeroComposerDock(
    dark: Boolean,
    activeHomePack: ActiveThemePackState?,
    homeTokens: ThemePackLayoutTokens?,
    homeDsl: ThemePackLayoutDsl?,
    isBentoHome: Boolean,
    heroVoiceConfig: VoiceConfig,
    heroVoiceHandle: VoiceInputHandle,
    heroVoiceState: VoiceSessionState,
    heroText: String,
    heroFocused: Boolean,
    creating: Boolean,
    composerEnterBehavior: String,
    worktreeStartFromOriginPolicy: String,
    worktreeBranchNamingStrategy: String,
    defaultProvider: String?,
    defaultModelId: String?,
    defaultChannelDriver: String?,
    defaultModelLabel: String,
    projects: List<ProjectRecord>,
    selectedProject: ProjectRecord?,
    projectMenuOpen: Boolean,
    heroWorkspaceMode: String,
    heroBaseRef: String?,
    heroAttachWorktreePath: String?,
    heroAttachLabel: String?,
    heroWorktreeMenuOpen: Boolean,
    projectWtOptions: ProjectWorktreeOptionsResponse?,
    onHeroTextChange: (String) -> Unit,
    onHeroFocusedChange: (Boolean) -> Unit,
    onLaunchPrompt: (String) -> Unit,
    onProjectMenuOpenChange: (Boolean) -> Unit,
    onSelectProject: (String) -> Unit,
    onHeroWorktreeMenuOpenChange: (Boolean) -> Unit,
    onSelectRootWorkspace: () -> Unit,
    onSelectNewWorktree: (baseRef: String?) -> Unit,
    onSelectAttachWorktree: (path: String, label: String) -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
    imeInsets: WindowInsets = WindowInsets.ime,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val heroComposerHorizontalPad = (homeTokens?.composerHorizontalMarginDp ?: 12).dp
    val heroComposerBottomPad = (homeTokens?.composerBottomMarginDp ?: 12).dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(imeInsets.union(WindowInsets.navigationBars))
            .padding(
                start = heroComposerHorizontalPad,
                end = heroComposerHorizontalPad,
                top = 8.dp,
                bottom = heroComposerBottomPad,
            ),
    ) {
        VoiceFloatingPreviewIsland(
            voiceState = heroVoiceState,
            engineMode = heroVoiceConfig.engine,
            onRetry = { heroVoiceHandle.retryTranscription() },
            onDismiss = { heroVoiceHandle.cancel() },
        )

        val isY2kHome = LocalComposerStyle.current == ThemePackComposerStyle.Y2K_WINDOW
        val homeDslComp = homeDsl?.chat?.composer
        val isOnyxMinimalHomeComp = activeHomePack == null && homeDslComp == null && !isBentoHome && !isY2kHome
        val useStructuredHomeComp = isBentoHome || homeDslComp != null
        val heroComposerCornerDp = when {
            homeDslComp != null -> homeDslComp.cornerDp.dp
            isBentoHome -> (homeTokens?.composerCornerDp ?: 16).dp
            isY2kHome -> 20.dp
            isOnyxMinimalHomeComp -> 22.dp
            else -> (homeTokens?.composerCornerDp ?: 28).dp
        }
        val heroComposerShape = RoundedCornerShape(heroComposerCornerDp)
        val heroKeyCorner = if (homeDslComp != null) homeDslComp.keyCornerDp.dp else 9.dp
        val heroKeyHeight = if (homeDslComp != null) homeDslComp.keyHeightDp.dp else 30.dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        homeDslComp != null -> Modifier.dslSurface(
                            kind = homeDslComp.surface,
                            cornerDp = heroComposerCornerDp,
                            bgColor = when (homeDslComp.surface) {
                                DslSurfaceKind.SOFT_TINT -> if (dark) palette.card.copy(alpha = 0.88f) else palette.card.copy(alpha = 0.92f)
                                DslSurfaceKind.LIQUID_GLASS -> palette.composer
                                else -> palette.card
                            },
                            borderColor = resolveDslToneColor(homeDslComp.bezelTone, palette, activeHomePack, dark),
                            innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                            dark = dark,
                            focused = heroFocused || heroVoiceState.isActive,
                            isComposer = true,
                        )
                        isBentoHome -> Modifier.bentoDoubleBezelSurface(
                            cornerDp = heroComposerCornerDp,
                            bgColor = palette.card,
                            outerBorderColor = bentoPrimaryBezelColor(dark, palette.border),
                            innerBezelColor = palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
                            borderWidthDp = 1.5.dp,
                        )
                        else -> Modifier.liquidGlassComposer(
                            shape = heroComposerShape,
                            focused = heroFocused || heroVoiceState.isActive,
                            dark = dark,
                            baseColor = palette.composer,
                        )
                    },
                )
                .then(
                    if (homeTokens?.composerLeftAccentRail == true || homeTokens?.composerTopAccentHairline == true) {
                        Modifier.drawWithContent {
                            drawContent()
                            if (homeTokens.composerLeftAccentRail) {
                                val railW = 3.dp.toPx()
                                val insetY = 8.dp.toPx().coerceAtMost(size.height * 0.25f)
                                drawLine(
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            palette.accent.copy(alpha = 0.90f),
                                            palette.accent.copy(alpha = 0.40f),
                                        ),
                                    ),
                                    start = Offset(railW * 0.5f, insetY),
                                    end = Offset(railW * 0.5f, size.height - insetY),
                                    strokeWidth = railW,
                                    cap = StrokeCap.Round,
                                )
                            } else if (homeTokens.composerTopAccentHairline) {
                                val stripeH = 1.8.dp.toPx()
                                val insetX = (size.width * 0.14f).coerceAtMost(42.dp.toPx())
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            0.5f to palette.accent.copy(alpha = 0.55f),
                                            1f to Color.Transparent,
                                        ),
                                        startX = insetX,
                                        endX = size.width - insetX,
                                    ),
                                    start = Offset(insetX, stripeH * 0.6f),
                                    end = Offset(size.width - insetX, stripeH * 0.6f),
                                    strokeWidth = stripeH,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .animateContentSize(animationSpec = MotionTokens.ExpandSpring),
        ) {
            if (!useStructuredHomeComp) {
                ThemePackComposerBackgroundLayer(
                    shape = heroComposerShape,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(heroComposerShape),
            ) {
                val isSoftHomeComposer = homeDslComp?.surface == DslSurfaceKind.SOFT_TINT ||
                    (homeDslComp?.surface == DslSurfaceKind.LIQUID_GLASS &&
                        homeDslComp.headerStyle != DslComposerHeaderStyle.Y2K_WINDOW_BAR)
                val showHeroWindowBar = when {
                    isSoftHomeComposer -> false
                    homeDslComp != null -> homeDslComp.headerStyle == DslComposerHeaderStyle.Y2K_WINDOW_BAR ||
                        homeDslComp.headerStyle == DslComposerHeaderStyle.COMPACT_TELEMETRY
                    else -> isY2kHome || isBentoHome
                }
                if (showHeroWindowBar && !heroVoiceState.isActive) {
                    WelcomeHeroComposerWindowBar(
                        dark = dark,
                        useStructuredHomeComp = useStructuredHomeComp,
                        isCompactHeroBar = homeDslComp?.headerStyle == DslComposerHeaderStyle.COMPACT_TELEMETRY,
                        heroAccent2 = activeHomePack?.effectiveAccent2Color ?: palette.success,
                        selectedProjectName = selectedProject?.name,
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 15.dp,
                            end = 12.dp,
                            top = if (isY2kHome) 10.dp else 12.dp,
                            bottom = 9.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!heroVoiceState.isActive) {
                        WelcomeHeroComposerInputField(
                            heroText = heroText,
                            heroPackHint = activeHomePack?.effectiveComposerHint,
                            creating = creating,
                            composerEnterBehavior = composerEnterBehavior,
                            onHeroTextChange = onHeroTextChange,
                            onHeroFocusedChange = onHeroFocusedChange,
                            onLaunchPrompt = onLaunchPrompt,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (heroVoiceState.isActive) {
                            VoiceInlineBarCenter(
                                voiceState = heroVoiceState,
                                onCancel = { heroVoiceHandle.cancel() },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            WelcomeHeroComposerChipRow(
                                dark = dark,
                                isY2kHome = isY2kHome,
                                useStructuredHomeComp = useStructuredHomeComp,
                                isSoftHomeComposer = isSoftHomeComposer,
                                heroKeyCorner = heroKeyCorner,
                                heroKeyHeight = heroKeyHeight,
                                defaultProvider = defaultProvider,
                                defaultModelId = defaultModelId,
                                defaultChannelDriver = defaultChannelDriver,
                                defaultModelLabel = defaultModelLabel,
                                projects = projects,
                                selectedProject = selectedProject,
                                projectMenuOpen = projectMenuOpen,
                                heroWorkspaceMode = heroWorkspaceMode,
                                heroBaseRef = heroBaseRef,
                                heroAttachWorktreePath = heroAttachWorktreePath,
                                heroAttachLabel = heroAttachLabel,
                                heroWorktreeMenuOpen = heroWorktreeMenuOpen,
                                projectWtOptions = projectWtOptions,
                                worktreeStartFromOriginPolicy = worktreeStartFromOriginPolicy,
                                worktreeBranchNamingStrategy = worktreeBranchNamingStrategy,
                                onProjectMenuOpenChange = onProjectMenuOpenChange,
                                onSelectProject = onSelectProject,
                                onHeroWorktreeMenuOpenChange = onHeroWorktreeMenuOpenChange,
                                onSelectRootWorkspace = onSelectRootWorkspace,
                                onSelectNewWorktree = onSelectNewWorktree,
                                onSelectAttachWorktree = onSelectAttachWorktree,
                                onOpenNewThreadSheet = onOpenNewThreadSheet,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        WelcomeHeroComposerActionCluster(
                            dark = dark,
                            activeHomePack = activeHomePack,
                            homeDslComp = homeDslComp,
                            isBentoHome = isBentoHome,
                            isY2kHome = isY2kHome,
                            useStructuredHomeComp = useStructuredHomeComp,
                            heroKeyCorner = heroKeyCorner,
                            heroKeyHeight = heroKeyHeight,
                            heroVoiceHandle = heroVoiceHandle,
                            heroVoiceState = heroVoiceState,
                            heroText = heroText,
                            creating = creating,
                            onLaunchPrompt = onLaunchPrompt,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeHeroComposerWindowBar(
    dark: Boolean,
    useStructuredHomeComp: Boolean,
    isCompactHeroBar: Boolean,
    heroAccent2: Color,
    selectedProjectName: String?,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    if (useStructuredHomeComp) {
                        listOf(
                            palette.accent.copy(alpha = if (dark) 0.24f else 0.15f),
                            heroAccent2.copy(alpha = if (dark) 0.16f else 0.10f),
                        )
                    } else {
                        listOf(
                            palette.accent.copy(alpha = if (dark) 0.24f else 0.20f),
                            palette.success.copy(alpha = if (dark) 0.16f else 0.14f),
                        )
                    },
                ),
            )
            .padding(horizontal = if (useStructuredHomeComp) 12.dp else 14.dp, vertical = if (useStructuredHomeComp) 5.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (useStructuredHomeComp) heroAccent2 else palette.success),
            )
            Text(
                text = "APSIS // ${(selectedProjectName ?: "NEW_CHAT").uppercase()}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCodeFontFamily.current,
                ),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isCompactHeroBar) {
            Y2kWindowControlsStrip(dark = dark)
        }
    }
    HorizontalDivider(
        thickness = if (useStructuredHomeComp) 1.dp else 1.1.dp,
        color = if (useStructuredHomeComp) palette.border else palette.accent.copy(alpha = if (dark) 0.44f else 0.36f),
    )
}

@Composable
private fun WelcomeHeroComposerInputField(
    heroText: String,
    heroPackHint: String?,
    creating: Boolean,
    composerEnterBehavior: String,
    onHeroTextChange: (String) -> Unit,
    onHeroFocusedChange: (Boolean) -> Unit,
    onLaunchPrompt: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val heroHaptic = LocalHapticFeedback.current
    val isSendOnEnter = composerEnterBehavior != "newline"
    val canLaunchHero = heroText.isNotBlank() && !creating

    Box(modifier = Modifier.fillMaxWidth()) {
        if (heroText.isEmpty()) {
            Text(
                text = heroPackHint ?: "向 Apsis 提问，直接发起新会话…",
                style = MaterialTheme.typography.bodyLarge,
                color = palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = heroText,
            onValueChange = onHeroTextChange,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.foreground),
            cursorBrush = SolidColor(palette.accent),
            maxLines = 5,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onHeroFocusedChange(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                        if (isSendOnEnter) {
                            if (event.isShiftPressed) {
                                false
                            } else {
                                if (canLaunchHero) {
                                    heroHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLaunchPrompt(heroText)
                                }
                                true
                            }
                        } else {
                            if (event.isCtrlPressed || event.isMetaPressed) {
                                if (canLaunchHero) {
                                    heroHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLaunchPrompt(heroText)
                                }
                                true
                            } else {
                                false
                            }
                        }
                    } else {
                        false
                    }
                },
        )
    }
}

@Composable
private fun WelcomeHeroComposerChipRow(
    dark: Boolean,
    isY2kHome: Boolean,
    useStructuredHomeComp: Boolean,
    isSoftHomeComposer: Boolean,
    heroKeyCorner: Dp,
    heroKeyHeight: Dp,
    defaultProvider: String?,
    defaultModelId: String?,
    defaultChannelDriver: String?,
    defaultModelLabel: String,
    projects: List<ProjectRecord>,
    selectedProject: ProjectRecord?,
    projectMenuOpen: Boolean,
    heroWorkspaceMode: String,
    heroBaseRef: String?,
    heroAttachWorktreePath: String?,
    heroAttachLabel: String?,
    heroWorktreeMenuOpen: Boolean,
    projectWtOptions: ProjectWorktreeOptionsResponse?,
    worktreeStartFromOriginPolicy: String,
    worktreeBranchNamingStrategy: String,
    onProjectMenuOpenChange: (Boolean) -> Unit,
    onSelectProject: (String) -> Unit,
    onHeroWorktreeMenuOpenChange: (Boolean) -> Unit,
    onSelectRootWorkspace: () -> Unit,
    onSelectNewWorktree: (baseRef: String?) -> Unit,
    onSelectAttachWorktree: (path: String, label: String) -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isT3HomeComposer = !isY2kHome && (!useStructuredHomeComp || isSoftHomeComposer)
    val homeChipShape = when {
        isT3HomeComposer -> RoundedCornerShape(8.dp)
        useStructuredHomeComp -> RoundedCornerShape(heroKeyCorner)
        isY2kHome -> RoundedCornerShape(10.dp)
        else -> CircleShape
    }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (isT3HomeComposer) 28.dp else if (useStructuredHomeComp) heroKeyHeight else if (isY2kHome) 34.dp else 32.dp)
                .springPress(0.90f)
                .clip(homeChipShape)
                .background(
                    when {
                        isT3HomeComposer -> Color.Transparent
                        useStructuredHomeComp -> palette.cardAlt
                        else -> palette.cardAlt.copy(alpha = if (isY2kHome) 0.80f else 0.72f)
                    },
                )
                .then(
                    when {
                        isT3HomeComposer -> Modifier
                        useStructuredHomeComp && !isSoftHomeComposer -> Modifier.border(1.dp, palette.border, homeChipShape)
                        isY2kHome && !isSoftHomeComposer -> Modifier.border(1.1.dp, palette.accent.copy(alpha = if (dark) 0.44f else 0.36f), homeChipShape)
                        else -> Modifier
                    },
                )
                .clickable { onOpenNewThreadSheet(selectedProject?.id) },
            contentAlignment = Alignment.Center,
        ) {
            KcIcon(resId = R.drawable.ic_kc_plus, size = 15.dp, tint = if (isT3HomeComposer) palette.mutedText else palette.secondaryText)
        }

        Row(
            modifier = Modifier
                .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                .springPress(0.95f)
                .clip(homeChipShape)
                .background(
                    if (isT3HomeComposer) Color.Transparent else palette.cardAlt.copy(alpha = 0.72f),
                )
                .clickable { onOpenNewThreadSheet(selectedProject?.id) }
                .padding(
                    horizontal = if (isT3HomeComposer) 4.dp else 8.dp,
                    vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ProviderBrandIcon(
                provider = defaultProvider,
                modelId = defaultModelId,
                engine = defaultChannelDriver,
                size = 13.5.dp,
            )
            Text(
                text = formatCompactComposerModelLabel(defaultModelLabel),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "切换模型",
                modifier = Modifier.size(12.dp),
                tint = palette.mutedText.copy(alpha = 0.72f),
            )
        }

        Box(modifier = Modifier.widthIn(max = 104.dp)) {
            Row(
                modifier = Modifier
                    .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                    .springPress(0.95f)
                    .clip(homeChipShape)
                    .background(
                        when {
                            isT3HomeComposer -> Color.Transparent
                            useStructuredHomeComp -> palette.cardAlt
                            else -> palette.accent.copy(alpha = if (dark) 0.18f else 0.13f)
                        },
                    )
                    .then(
                        if (isT3HomeComposer || isSoftHomeComposer) {
                            Modifier
                        } else {
                            Modifier.border(
                                if (useStructuredHomeComp) 1.dp else if (isY2kHome) 1.15.dp else 0.75.dp,
                                if (useStructuredHomeComp) palette.accent.copy(alpha = 0.50f) else palette.accent.copy(alpha = if (isY2kHome) 0.56f else if (dark) 0.34f else 0.28f),
                                homeChipShape,
                            )
                        },
                    )
                    .clickable { onProjectMenuOpenChange(true) }
                    .padding(
                        horizontal = if (isT3HomeComposer) 5.dp else 8.dp,
                        vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selectedProject != null) {
                    dev.keycode.app.ui.components.ProjectAvatarBadge(
                        name = selectedProject.name,
                        rootPath = selectedProject.rootPath,
                        size = 15.dp,
                        projectId = selectedProject.id,
                        hasFavicon = selectedProject.hasFavicon,
                    )
                } else {
                    KcIcon(
                        resId = R.drawable.ic_kc_folder,
                        size = 13.5.dp,
                        tint = if (isT3HomeComposer) palette.mutedText else palette.accent,
                    )
                }
                Text(
                    text = selectedProject?.name ?: "选择项目",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isT3HomeComposer) FontWeight.Medium else FontWeight.SemiBold,
                    ),
                    color = if (isT3HomeComposer) palette.secondaryText else palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isT3HomeComposer) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(12.5.dp),
                        tint = palette.mutedText.copy(alpha = 0.75f),
                    )
                }
            }
            DropdownMenu(
                expanded = projectMenuOpen,
                onDismissRequest = { onProjectMenuOpenChange(false) },
            ) {
                projects.forEach { proj ->
                    DropdownMenuItem(
                        leadingIcon = {
                            dev.keycode.app.ui.components.ProjectAvatarBadge(
                                name = proj.name,
                                rootPath = proj.rootPath,
                                size = 18.dp,
                                projectId = proj.id,
                                hasFavicon = proj.hasFavicon,
                            )
                        },
                        text = { Text(proj.name) },
                        onClick = {
                            onSelectProject(proj.id)
                            onProjectMenuOpenChange(false)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("高级新建（Worktree / 渠道）", color = palette.accent) },
                    onClick = {
                        onProjectMenuOpenChange(false)
                        onOpenNewThreadSheet(selectedProject?.id)
                    },
                )
            }
        }

        val isRepo = projectWtOptions?.isRepo != false
        val isWtMode = heroWorkspaceMode != "root" && isRepo
        val wtPillLabel = when {
            !isRepo -> "本地"
            heroWorkspaceMode == "attach_worktree" && !heroAttachLabel.isNullOrBlank() ->
                "WT·${heroAttachLabel.take(10)}"
            heroWorkspaceMode == "new_worktree" && !heroBaseRef.isNullOrBlank() ->
                "WT·${heroBaseRef.take(10)}"
            heroWorkspaceMode == "new_worktree" -> "WT"
            else -> "本地"
        }
        Box {
            Row(
                modifier = Modifier
                    .then(if (useStructuredHomeComp && !isT3HomeComposer) Modifier.height(heroKeyHeight) else Modifier)
                    .springPress(0.95f)
                    .clip(homeChipShape)
                    .background(
                        when {
                            isT3HomeComposer -> Color.Transparent
                            isWtMode -> palette.accent.copy(alpha = if (dark) 0.18f else 0.13f)
                            useStructuredHomeComp -> palette.cardAlt
                            else -> palette.cardAlt.copy(alpha = if (isY2kHome) 0.80f else 0.72f)
                        },
                    )
                    .then(
                        if (isT3HomeComposer) {
                            Modifier
                        } else {
                            Modifier.border(
                                width = if (useStructuredHomeComp) 1.dp else if (isY2kHome || isWtMode) 1.0.dp else 0.75.dp,
                                color = if (isWtMode) {
                                    palette.accent.copy(alpha = if (dark) 0.50f else 0.40f)
                                } else {
                                    palette.border
                                },
                                shape = homeChipShape,
                            )
                        },
                    )
                    .clickable { onHeroWorktreeMenuOpenChange(true) }
                    .padding(
                        horizontal = if (isT3HomeComposer) 6.dp else 9.dp,
                        vertical = if (isT3HomeComposer) 5.dp else if (useStructuredHomeComp) 0.dp else 6.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isWtMode) Icons.Rounded.AccountTree else Icons.AutoMirrored.Rounded.AltRoute,
                    contentDescription = "工作区模式",
                    tint = if (isWtMode) palette.accent else palette.mutedText,
                    modifier = Modifier.size(13.5.dp),
                )
                Text(
                    text = wtPillLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isWtMode) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isWtMode) palette.accent else palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isT3HomeComposer) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(12.5.dp),
                        tint = palette.mutedText.copy(alpha = 0.75f),
                    )
                }
            }
            WelcomeWorktreeDropdownMenu(
                expanded = heroWorktreeMenuOpen,
                isRepo = isRepo,
                heroWorkspaceMode = heroWorkspaceMode,
                heroBaseRef = heroBaseRef,
                heroAttachWorktreePath = heroAttachWorktreePath,
                projectWtOptions = projectWtOptions,
                selectedProjectId = selectedProject?.id,
                worktreeStartFromOriginPolicy = worktreeStartFromOriginPolicy,
                worktreeBranchNamingStrategy = worktreeBranchNamingStrategy,
                onDismiss = { onHeroWorktreeMenuOpenChange(false) },
                onSelectRootWorkspace = {
                    onSelectRootWorkspace()
                    onHeroWorktreeMenuOpenChange(false)
                },
                onSelectNewWorktree = { base ->
                    onSelectNewWorktree(base)
                    onHeroWorktreeMenuOpenChange(false)
                },
                onSelectAttachWorktree = { path, label ->
                    onSelectAttachWorktree(path, label)
                    onHeroWorktreeMenuOpenChange(false)
                },
                onOpenNewThreadSheet = {
                    onHeroWorktreeMenuOpenChange(false)
                    onOpenNewThreadSheet(selectedProject?.id)
                },
            )
        }
    }
}

@Composable
private fun WelcomeWorktreeDropdownMenu(
    expanded: Boolean,
    isRepo: Boolean,
    heroWorkspaceMode: String,
    heroBaseRef: String?,
    heroAttachWorktreePath: String?,
    projectWtOptions: ProjectWorktreeOptionsResponse?,
    selectedProjectId: String?,
    worktreeStartFromOriginPolicy: String,
    worktreeBranchNamingStrategy: String,
    onDismiss: () -> Unit,
    onSelectRootWorkspace: () -> Unit,
    onSelectNewWorktree: (String?) -> Unit,
    onSelectAttachWorktree: (String, String) -> Unit,
    onOpenNewThreadSheet: (String?) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text("主目录（本地）") },
            trailingIcon = if (heroWorkspaceMode == "root" || !isRepo) {
                { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
            } else {
                null
            },
            onClick = onSelectRootWorkspace,
        )
        val originDesc = formatWorktreeOriginPolicyLabel(worktreeStartFromOriginPolicy)
        val namingDesc = formatWorktreeBranchNamingLabel(worktreeBranchNamingStrategy)
        DropdownMenuItem(
            text = {
                Column {
                    Text("新建隔离 Worktree")
                    Text(
                        text = if (!isRepo) {
                            "当前项目非 Git 仓库"
                        } else {
                            "$originDesc · 命名 $namingDesc"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
            },
            enabled = isRepo,
            trailingIcon = if (heroWorkspaceMode == "new_worktree" && isRepo && heroBaseRef == null) {
                { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
            } else {
                null
            },
            onClick = { onSelectNewWorktree(null) },
        )
        val topBranches = projectWtOptions?.branches.orEmpty().distinct().take(4)
        if (isRepo && topBranches.isNotEmpty()) {
            topBranches.forEach { b ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "  基于 $b 新建",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = if (heroWorkspaceMode == "new_worktree" && heroBaseRef == b) {
                        { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                    onClick = { onSelectNewWorktree(b) },
                )
            }
        }
        val existingNonMain = projectWtOptions?.worktrees.orEmpty().filter { !it.isMain }
        if (isRepo && existingNonMain.isNotEmpty()) {
            HorizontalDivider()
            existingNonMain.forEach { wt ->
                val label = wt.branch ?: formatWorktreeFolderName(wt.path)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "已有 WT: $label",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = if (heroWorkspaceMode == "attach_worktree" && heroAttachWorktreePath == wt.path) {
                        { Icon(Icons.Rounded.Check, null, tint = palette.accent, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                    onClick = { onSelectAttachWorktree(wt.path, label) },
                )
            }
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("高级新建（自定义分支名 / 脚本）", color = palette.accent) },
            onClick = { onOpenNewThreadSheet(selectedProjectId) },
        )
    }
}

@Composable
private fun WelcomeHeroComposerActionCluster(
    dark: Boolean,
    activeHomePack: ActiveThemePackState?,
    homeDslComp: DslComposerSpec?,
    isBentoHome: Boolean,
    isY2kHome: Boolean,
    useStructuredHomeComp: Boolean,
    heroKeyCorner: Dp,
    heroKeyHeight: Dp,
    heroVoiceHandle: VoiceInputHandle,
    heroVoiceState: VoiceSessionState,
    heroText: String,
    creating: Boolean,
    onLaunchPrompt: (String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val showHeroMicSlot =
            heroVoiceState.phase != VoicePhase.TRANSCRIBING &&
                !(heroVoiceState.phase == VoicePhase.LISTENING && heroVoiceState.isLocked) &&
                !creating
        if (showHeroMicSlot) {
            VoiceMicOrb(
                voiceHandle = heroVoiceHandle,
                compactGhost = true,
            )
        }

        val heroPrimaryState = when {
            heroVoiceState.phase == VoicePhase.TRANSCRIBING -> "voice_transcribing"
            heroVoiceState.phase == VoicePhase.LISTENING && heroVoiceState.isLocked -> "voice_locked"
            heroVoiceState.phase == VoicePhase.LISTENING -> "voice_holding"
            creating -> "creating"
            heroText.isNotBlank() -> "send"
            else -> "send_disabled"
        }
        if (heroPrimaryState != "voice_holding") {
            AnimatedContent(
                targetState = heroPrimaryState,
                transitionSpec = {
                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.86f)) togetherWith
                        (fadeOut(tween(110)) + scaleOut(targetScale = 0.86f))
                },
                label = "hero-action-primary",
            ) { mode ->
                when (mode) {
                    "voice_transcribing" -> VoiceTranscribingOrb()
                    "voice_locked" -> {
                        VoiceLockedActionCluster(
                            voiceState = heroVoiceState,
                            onConfirmInsert = { heroVoiceHandle.finishAndCommit(false) },
                            onConfirmSend = { heroVoiceHandle.finishAndCommit(true) },
                        )
                    }
                    "creating" -> {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.onAccent,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    "send", "send_disabled" -> {
                        val canLaunch = mode == "send"
                        val homeSendShape = when {
                            homeDslComp?.sendStyle == DslSendButtonStyle.CIRCLE_ORB -> CircleShape
                            useStructuredHomeComp -> RoundedCornerShape(heroKeyCorner)
                            isY2kHome -> RoundedCornerShape(13.dp)
                            else -> CircleShape
                        }
                        val useHeroGrad = homeDslComp?.sendStyle == DslSendButtonStyle.GRADIENT_RECT ||
                            (homeDslComp == null && !isBentoHome && isY2kHome)
                        val useT3HeroSend = !isY2kHome && !useStructuredHomeComp && activeHomePack == null
                        Box(
                            modifier = Modifier
                                .then(
                                    if (useT3HeroSend) {
                                        Modifier.size(32.dp)
                                    } else if (useStructuredHomeComp) {
                                        Modifier.size(
                                            width = if (homeDslComp?.sendStyle == DslSendButtonStyle.CIRCLE_ORB) heroKeyHeight else 34.dp,
                                            height = heroKeyHeight,
                                        )
                                    } else {
                                        Modifier.size(if (isY2kHome) 36.dp else 32.dp)
                                    },
                                )
                                .then(if (canLaunch) Modifier.springPress(0.90f) else Modifier)
                                .clip(homeSendShape)
                                .background(
                                    when {
                                        !canLaunch -> SolidColor(palette.foreground.copy(alpha = if (dark) 0.11f else 0.09f))
                                        useHeroGrad -> Brush.linearGradient(listOf(palette.accent, activeHomePack?.effectiveAccent2Color ?: palette.success))
                                        useT3HeroSend -> SolidColor(palette.foreground)
                                        else -> SolidColor(palette.accent)
                                    },
                                )
                                .then(
                                    if (!canLaunch || useStructuredHomeComp || useT3HeroSend) {
                                        Modifier
                                    } else if (isY2kHome) {
                                        Modifier.border(1.5.dp, Color.White.copy(alpha = 0.92f), homeSendShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable(enabled = canLaunch) { onLaunchPrompt(heroText) },
                            contentAlignment = Alignment.Center,
                        ) {
                            KcIcon(
                                resId = R.drawable.ic_kc_send_up,
                                size = if (useStructuredHomeComp || useT3HeroSend) 15.5.dp else 16.5.dp,
                                tint = when {
                                    !canLaunch -> palette.mutedText.copy(alpha = 0.50f)
                                    useT3HeroSend -> palette.canvas
                                    else -> palette.onAccent
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
