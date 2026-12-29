package dev.keycode.app

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import dev.keycode.app.ui.components.AndroidSvgCoilDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FramePerformanceHintController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.AppUpdateDialog
import dev.keycode.app.ui.components.ApsisLaunchRevealContainer
import dev.keycode.app.ui.components.LiquidGlassBackdrop
import dev.keycode.app.ui.components.shouldKeepSplashOnScreen
import dev.keycode.app.ui.screens.BrowserScreen
import dev.keycode.app.ui.screens.ChatScreen
import dev.keycode.app.ui.screens.GitScreen
import dev.keycode.app.ui.screens.HomeScreen
import dev.keycode.app.ui.screens.HostRootScreen
import dev.keycode.app.ui.screens.MainShellScreen
import dev.keycode.app.ui.screens.PairingScreen
import dev.keycode.app.ui.screens.SettingsScreen
import dev.keycode.app.ui.screens.SettingsSubPageScreen
import dev.keycode.app.ui.screens.ThemeWorkshopScreen
import dev.keycode.app.ui.screens.PullRequestsScreen
import dev.keycode.app.ui.screens.UsageScreen
import dev.keycode.app.ui.screens.WorkspaceFilesScreen
import dev.keycode.app.ui.screens.WorkspaceInspectorScreen
import dev.keycode.app.ui.screens.WorktreesScreen
import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.KeyCodeTheme
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionTokens
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private data class MainActivityRootSlice(
    val preferencesLoaded: Boolean,
    val preferences: dev.keycode.app.data.AppPreferences,
)

class MainActivity : ComponentActivity() {
    companion object {
        @Volatile
        private var didColdLaunchThemeRotate: Boolean = false

        @Volatile
        private var didRunColdLaunchReveal: Boolean = false
    }

    private data class PendingDeepLinkEvent(
        val uri: String,
        val seq: Long,
    )

    private val deepLinkSeq = AtomicLong(0L)
    private val pendingDeepLink = mutableStateOf<PendingDeepLinkEvent?>(null)
    private val splashExitTriggered = mutableStateOf(
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || didRunColdLaunchReveal,
    )
    private lateinit var frameRateController: DisplayFrameRateController
    private val frameHintController = FramePerformanceHintController()
    @Volatile
    private var currentTargetFrameBudgetNs: Long = 16_666_666L
    private var frameMetricsThread: HandlerThread? = null
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null

    private fun setPendingDeepLink(raw: String?) {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return
        pendingDeepLink.value = PendingDeepLinkEvent(clean, deepLinkSeq.incrementAndGet())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        frameRateController = DisplayFrameRateController(this) { targetHz ->
            val safeHz = targetHz.coerceAtLeast(60f)
            currentTargetFrameBudgetNs = (1_000_000_000.0 / safeHz.toDouble()).toLong()
            frameHintController.updateRefreshRate(safeHz)
        }
        KeyCodeMotionScheduler.Global.bindBoostCallback { frameRateController.notifyMotionActive() }
        attachFrameMetricsMonitor()
        setPendingDeepLink(intent?.dataString)

        // Chromium start-up is expensive and main-thread bound; run inside a guaranteed quiet VSync slice.
        lifecycleScope.launch {
            KeyCodeMotionScheduler.Global.runInIdleSlice(initialDelayMs = 900L) {
                dev.keycode.app.ui.components.EmbeddedWebWarmer
                    .prepare(this@MainActivity)
            }
        }

        val store = (application as KeyCodeApp).store
        configureSplashTransition(store)

        // 调试/自动化入口：adb 传入预授权 key 即可拉起内置 Tailscale 隧道，
        // 便于在真机上验证（正常使用走配对页的开关与输入框）。
        intent?.getStringExtra("tsnet_authkey")?.takeIf { it.isNotBlank() }?.let { key ->
            val probeUrl =
                intent?.dataString
                    ?.let { runCatching { android.net.Uri.parse(it).getQueryParameter("url") }.getOrNull() }
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            lifecycleScope.launch {
                store.prefs.setTsnetAuthKey(key)
                store.prefs.setTsnetEnabled(true)
            }
            store.startTsnetTunnel(preferredProbe = probeUrl)
        }

        setContent {
            // Markdown 图片：Coil 复用 KeyCodeApi.httpClient，确保内置 Tailscale 代理也生效。
            setSingletonImageLoaderFactory { ctx ->
                ImageLoader
                    .Builder(ctx)
                    .components {
                        add(AndroidSvgCoilDecoder.Factory())
                        add(OkHttpNetworkFetcherFactory(callFactory = { store.api.httpClient }))
                    }
                    .crossfade(true)
                    .build()
            }
            val rootSliceFlow = remember(store) {
                store.state
                    .map { s -> MainActivityRootSlice(preferencesLoaded = s.preferencesLoaded, preferences = s.preferences) }
                    .distinctUntilChanged()
            }
            val initialRootSlice = remember(store) {
                val s = store.state.value
                MainActivityRootSlice(preferencesLoaded = s.preferencesLoaded, preferences = s.preferences)
            }
            val state by rootSliceFlow.collectAsState(initial = initialRootSlice)
            val navController = rememberNavController()
            var askedNotifOnce by remember { mutableStateOf(false) }

            val notifLauncher =
                rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) {
                    store.onPermissionStatusChanged()
                }

            LaunchedEffect(state.preferences.credentials, state.preferences.backgroundNotificationsEnabled) {
                if (
                    state.preferences.credentials != null &&
                    state.preferences.backgroundNotificationsEnabled &&
                    !NotificationHelper.hasNotificationPermission(this@MainActivity) &&
                    !askedNotifOnce &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ) {
                    askedNotifOnce = true
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            val deepLinkEvent = pendingDeepLink.value
            val deepLink = deepLinkEvent?.uri
            // 记录深链抵达时是否已配对：未配对态由 PairingScreen 直接消费，配对完成后不再重复弹出「重新配对」
            val wasPairedWhenDeepLinkArrived = remember(deepLinkEvent) {
                state.preferences.credentials != null
            }
            var deepLinkArtifactId by remember { mutableStateOf<String?>(null) }
            var pendingRepairPair by remember { mutableStateOf<Pair<String, String>?>(null) }
            var repairingFromDeepLink by remember { mutableStateOf(false) }

            val navigateSingle: (String) -> Unit = { route ->
                navController.navigate(route) {
                    launchSingleTop = true
                }
            }
            val openThreadInHomeShell: (String) -> Unit = { tid ->
                store.requestOpenThreadInShell(tid)
                if (!navController.popBackStack("home", inclusive = false)) {
                    navController.navigate("home") {
                        popUpTo(navController.graph.startDestinationId) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }

            LaunchedEffect(deepLinkEvent, state.preferences.credentials) {
                val uriStr = deepLinkEvent?.uri ?: return@LaunchedEffect
                if (state.preferences.credentials == null) return@LaunchedEffect
                val threadId = ApsisDeepLinkParser.parseThreadId(uriStr)
                val artifactId = ApsisDeepLinkParser.parseArtifactId(uriStr)
                val destRoute = ApsisDeepLinkParser.parseDestinationRoute(uriStr)
                val pairInput = ApsisDeepLinkParser.parsePairingInput(uriStr)
                when {
                    threadId != null -> {
                        pendingDeepLink.value = null
                        openThreadInHomeShell(threadId)
                    }
                    ApsisDeepLinkParser.isNewSession(uriStr) -> {
                        pendingDeepLink.value = null
                        store.requestOpenNewSessionInShell()
                        if (!navController.popBackStack("home", inclusive = false)) {
                            navController.navigate("home") {
                                popUpTo(navController.graph.startDestinationId) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    }
                    artifactId != null -> {
                        pendingDeepLink.value = null
                        deepLinkArtifactId = artifactId
                    }
                    destRoute != null -> {
                        pendingDeepLink.value = null
                        navigateSingle(destRoute)
                    }
                    pairInput != null -> {
                        pendingDeepLink.value = null
                        if (wasPairedWhenDeepLinkArrived) {
                            pendingRepairPair = pairInput
                        }
                    }
                }
            }

            LaunchedEffect(state.preferences.frameRateMode) {
                frameRateController.setMode(FrameRateMode.fromKey(state.preferences.frameRateMode))
            }

            LaunchedEffect(state.preferences.credentials) {
                if (state.preferences.credentials != null) {
                    store.appUpdater.checkForUpdates(manual = false)
                }
            }

            val installedThemePacks by dev.keycode.app.ui.theme.ThemePackRepository.packs.collectAsState()
            val themePacksLoaded by dev.keycode.app.ui.theme.ThemePackRepository.hasLoadedOnce.collectAsState()
            LaunchedEffect(Unit) {
                val loaded = if (dev.keycode.app.ui.theme.ThemePackRepository.hasLoadedOnce.value) {
                    dev.keycode.app.ui.theme.ThemePackRepository.packs.value
                } else {
                    dev.keycode.app.ui.theme.ThemePackRepository.refresh(this@MainActivity)
                }
                if (!didColdLaunchThemeRotate) {
                    val p = store.prefs.flow.first()
                    didColdLaunchThemeRotate = true
                    if (p.themePackAutoRotateOnLaunch && p.favoriteThemePackIds.isNotEmpty()) {
                        val next = dev.keycode.app.ui.theme.pickNextRotatedThemePack(
                            allPacks = loaded,
                            favoriteIds = p.favoriteThemePackIds,
                            currentPackId = p.activeThemePackId,
                        )
                        if (next != null && next.id != p.activeThemePackId) {
                            store.prefs.activateThemePack(
                                packId = next.id,
                                suggestedMode = if (next.isDualMode) null else next.manifest.suggestedMode,
                            )
                        }
                    }
                }
            }
            val activeThemePack = remember(
                installedThemePacks,
                state.preferences.activeThemePackId,
                state.preferences.themePackShowComposerPeek,
                state.preferences.themePackUseAltAvatar,
                state.preferences.themePackApplyPalette,
                state.preferences.themePackApplyTypography,
                state.preferences.themePackEnvironmentLevel,
                state.preferences.themePackParallaxEnabled,
            ) {
                val id = state.preferences.activeThemePackId
                val pack = if (id.isNotBlank()) installedThemePacks.firstOrNull { it.id == id } else null
                pack?.let {
                    dev.keycode.app.ui.theme.ActiveThemePackState(
                        pack = it,
                        overrides = dev.keycode.app.ui.theme.ThemePackOverrides(
                            activePackId = id,
                            showComposerPeek = state.preferences.themePackShowComposerPeek,
                            useAltAvatar = state.preferences.themePackUseAltAvatar,
                            applyPalette = state.preferences.themePackApplyPalette,
                            applyTypography = state.preferences.themePackApplyTypography,
                            environmentLevel = state.preferences.themePackEnvironmentLevel,
                            parallaxEnabled = state.preferences.themePackParallaxEnabled,
                        ),
                    )
                }
            }
            val effectiveFontConfig = remember(
                state.preferences.uiFontPreset,
                state.preferences.customUiFontPath,
                state.preferences.customCodeFontPath,
                state.preferences.fontWeightOffset,
                state.preferences.fontSizeScale,
                activeThemePack,
            ) {
                dev.keycode.app.ui.theme.resolveEffectiveFontConfig(
                    base = dev.keycode.app.ui.theme.KeyCodeFontConfig(
                        uiPreset = dev.keycode.app.ui.theme.UiFontPreset.fromKey(state.preferences.uiFontPreset),
                        customUiFontPath = state.preferences.customUiFontPath,
                        customCodeFontPath = state.preferences.customCodeFontPath,
                        fontWeightOffset = state.preferences.fontWeightOffset,
                        fontSizeScale = state.preferences.fontSizeScale,
                    ),
                    activeThemePack = activeThemePack,
                )
            }

            val themeEnvController = remember { dev.keycode.app.ui.components.ThemePackEnvironmentController() }
            dev.keycode.app.ui.components.ThemePackGyroSensorHost(
                controller = themeEnvController,
                enabled = activeThemePack != null && state.preferences.themePackParallaxEnabled,
            )
            // 根节点单点同步调度器保真度到 Draw 阶段快照，避免每个 liquidGlass 组件各自 collectAsState 引发批量重组
            androidx.compose.runtime.LaunchedEffect(Unit) {
                KeyCodeMotionScheduler.Global.fidelity.collect { fidelity ->
                    dev.keycode.app.ui.components.GlassMotion.schedulerFidelity.value = fidelity
                }
            }

            val effectiveGlassMaterial = activeThemePack?.effectiveMaterialStyle
                ?: dev.keycode.app.data.GlassMaterialMode.LIQUID_GLASS
            val effectiveComposerStyle = activeThemePack?.effectiveComposerStyle
                ?: dev.keycode.app.ui.theme.ThemePackComposerStyle.DEFAULT

            CompositionLocalProvider(
                LocalMotionScheduler provides KeyCodeMotionScheduler.Global,
                dev.keycode.app.ui.components.LocalGlassMaterialMode provides effectiveGlassMaterial,
                dev.keycode.app.ui.components.LocalComposerStyle provides effectiveComposerStyle,
                dev.keycode.app.ui.components.LocalThemePackEnvironment provides themeEnvController,
            ) {
            KeyCodeTheme(
                themeMode = state.preferences.themeMode,
                dynamicColors = state.preferences.dynamicColors,
                themeOptions = dev.keycode.app.ui.theme.KeyCodeThemeOptions(
                    accentOverrideArgb = state.preferences.accentOverrideArgb,
                    contrastBoost = state.preferences.contrastBoost,
                    oledPureBlack = state.preferences.oledPureBlack,
                    darkPresetId = state.preferences.darkThemePresetId,
                    lightPresetId = state.preferences.lightThemePresetId,
                    darkSeeds = dev.keycode.app.ui.theme.ThemeColorSeeds(
                        backgroundArgb = state.preferences.darkSeedBgArgb,
                        foregroundArgb = state.preferences.darkSeedFgArgb,
                        primaryArgb = state.preferences.darkSeedPrimaryArgb,
                    ),
                    lightSeeds = dev.keycode.app.ui.theme.ThemeColorSeeds(
                        backgroundArgb = state.preferences.lightSeedBgArgb,
                        foregroundArgb = state.preferences.lightSeedFgArgb,
                        primaryArgb = state.preferences.lightSeedPrimaryArgb,
                    ),
                ),
                fontConfig = effectiveFontConfig,
                activeThemePack = activeThemePack,
                hapticFeedbackEnabled = state.preferences.hapticFeedbackEnabled,
            ) {
                LiquidGlassBackdrop {
                    val appShellReady = state.preferencesLoaded &&
                        (state.preferences.activeThemePackId.isBlank() || themePacksLoaded)
                    if (!appShellReady) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorResource(R.color.apsis_splash_bg)),
                        )
                    } else {
                        ApsisLaunchRevealContainer(
                            ready = appShellReady && splashExitTriggered.value,
                            animateColdLaunch = !didRunColdLaunchReveal,
                            onColdLaunchConsumed = { didRunColdLaunchReveal = true },
                        ) {
                    val creds = state.preferences.credentials
                    AnimatedContent(
                        targetState = creds != null,
                        transitionSpec = {
                            (
                                fadeIn(MotionTokens.ContentEnterFadeTween) +
                                    scaleIn(initialScale = 0.98f, animationSpec = MotionTokens.PageDepthSpring)
                            ) togetherWith (
                                fadeOut(MotionTokens.ContentExitFadeTween) +
                                    scaleOut(targetScale = 0.98f, animationSpec = MotionTokens.PageDepthSpring)
                            )
                        },
                        label = "auth-shell-transition",
                    ) { isPaired ->
                    if (!isPaired) {
                        val parsed = deepLink?.let { store.parsePairingInput(it) }
                        PairingScreen(
                            store = store,
                            initialUrl = parsed?.first.orEmpty(),
                            initialCode = parsed?.second.orEmpty(),
                        )
                    } else {
                        dev.keycode.app.ui.components.PredictiveBackNavHost(navController = navController, startDestination = "home") {
                            composable("home") {
                                MainShellScreen(
                                    store = store,
                                    onOpenThread = { tid -> navigateSingle("chat/${Uri.encode(tid)}") },
                                    onOpenBrowser = { navigateSingle("browser") },
                                    onOpenWorkspace = { tid -> navigateSingle("files/${Uri.encode(tid)}") },
                                    onOpenGit = { tid -> navigateSingle("git/${Uri.encode(tid)}") },
                                    onOpenGitWorktrees = { tid -> navigateSingle("git/${Uri.encode(tid)}?tab=worktrees") },
                                    onOpenHost = { navigateSingle("host") },
                                    onOpenUsage = { navigateSingle("usage") },
                                    onOpenPullRequests = { navigateSingle("pulls") },
                                    onOpenProjectVcs = { tab, pid ->
                                        navigateSingle("pulls?tab=${Uri.encode(tab)}&projectId=${Uri.encode(pid)}")
                                    },
                                    onOpenSettings = { navigateSingle("settings") },
                                    onOpenSettingsSubPage = { section -> navigateSingle("settings/${Uri.encode(section)}") },
                                    onNavigateToWorktrees = { navigateSingle("worktrees") },
                                )
                            }
                            composable("usage") {
                                UsageScreen(
                                    store = store,
                                    onOpenThread = { tid -> openThreadInHomeShell(tid) },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable(
                                route = "pulls?tab={tab}&projectId={projectId}",
                                arguments = listOf(
                                    navArgument("tab") {
                                        type = NavType.StringType
                                        defaultValue = "pulls"
                                    },
                                    navArgument("projectId") {
                                        type = NavType.StringType
                                        defaultValue = ""
                                    },
                                ),
                            ) { entry ->
                                val initialSection = entry.arguments?.getString("tab") ?: "pulls"
                                val initialProjectId = entry.arguments?.getString("projectId")?.takeIf { it.isNotBlank() }
                                PullRequestsScreen(
                                    store = store,
                                    onOpenThread = { tid -> openThreadInHomeShell(tid) },
                                    onBack = { navController.popBackStack() },
                                    initialSection = initialSection,
                                    initialProjectId = initialProjectId,
                                )
                            }
                            composable("host") {
                                HostRootScreen(
                                    store = store,
                                    onOpenThread = { tid -> openThreadInHomeShell(tid) },
                                    onOpenUsage = { navigateSingle("usage") },
                                    onOpenUpdates = { navigateSingle("settings/updates") },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable(
                                route = "chat/{threadId}",
                                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                ChatScreen(
                                    store = store,
                                    threadId = tid,
                                    onBack = { navController.popBackStack() },
                                    onOpenFiles = { navigateSingle("files/${Uri.encode(it)}") },
                                    onOpenGit = { navigateSingle("git/${Uri.encode(it)}") },
                                    onOpenGitWorktrees = { navigateSingle("git/${Uri.encode(it)}?tab=worktrees") },
                                    onOpenThread = { openThreadInHomeShell(it) },
                                )
                            }
                            composable(
                                route = "files/{threadId}",
                                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                WorkspaceInspectorScreen(
                                    store = store,
                                    threadId = tid,
                                    initialTab = "files",
                                    onOpenThread = { targetTid -> openThreadInHomeShell(targetTid) },
                                    onOpenPullRequestsInbox = { navigateSingle("pulls") },
                                    onOpenIssuesInbox = { navigateSingle("pulls?tab=issues") },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable(
                                route = "git/{threadId}?tab={tab}",
                                arguments = listOf(
                                    navArgument("threadId") { type = NavType.StringType },
                                    navArgument("tab") {
                                        type = NavType.StringType
                                        defaultValue = "changes"
                                    },
                                ),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                val initialTab = entry.arguments?.getString("tab") ?: "changes"
                                WorkspaceInspectorScreen(
                                    store = store,
                                    threadId = tid,
                                    initialTab = "git",
                                    initialGitTab = initialTab,
                                    onOpenThread = { targetTid -> openThreadInHomeShell(targetTid) },
                                    onOpenPullRequestsInbox = { navigateSingle("pulls") },
                                    onOpenIssuesInbox = { navigateSingle("pulls?tab=issues") },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable(
                                route = "inspector/{threadId}?tab={tab}&gitTab={gitTab}",
                                arguments = listOf(
                                    navArgument("threadId") { type = NavType.StringType },
                                    navArgument("tab") {
                                        type = NavType.StringType
                                        defaultValue = "files"
                                    },
                                    navArgument("gitTab") {
                                        type = NavType.StringType
                                        defaultValue = "changes"
                                    },
                                ),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                val tab = entry.arguments?.getString("tab") ?: "files"
                                val gitTab = entry.arguments?.getString("gitTab") ?: "changes"
                                WorkspaceInspectorScreen(
                                    store = store,
                                    threadId = tid,
                                    initialTab = tab,
                                    initialGitTab = gitTab,
                                    onOpenThread = { targetTid -> openThreadInHomeShell(targetTid) },
                                    onOpenPullRequestsInbox = { navigateSingle("pulls") },
                                    onOpenIssuesInbox = { navigateSingle("pulls?tab=issues") },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable("browser") {
                                BrowserScreen(
                                    onBack = { navController.popBackStack() },
                                    onParseWebPage = { url, html ->
                                        val creds = store.currentCreds()
                                            ?: return@BrowserScreen Result.failure(IllegalStateException("尚未连接主机"))
                                        runCatching { store.api.parseWebPage(creds, url, html) }
                                    },
                                )
                            }
                            composable("settings") {
                                SettingsScreen(
                                    store = store,
                                    onBack = { navController.popBackStack() },
                                    onNavigateToWorktrees = { navigateSingle("worktrees") },
                                    onOpenThemeWorkshop = { navigateSingle("theme_workshop") },
                                    onOpenThread = { tid -> openThreadInHomeShell(tid) },
                                    onOpenUsage = { navigateSingle("usage") },
                                    onOpenPullRequests = { navigateSingle("pulls") },
                                )
                            }
                            composable(
                                route = "settings/{section}",
                                arguments = listOf(navArgument("section") { type = NavType.StringType }),
                            ) { entry ->
                                val section = entry.arguments?.getString("section") ?: "appearance"
                                SettingsSubPageScreen(
                                    store = store,
                                    section = section,
                                    onBack = { navController.popBackStack() },
                                    onNavigateToWorktrees = { navigateSingle("worktrees") },
                                    onNavigateToSection = { next -> navigateSingle("settings/${Uri.encode(next)}") },
                                    onOpenThemeWorkshop = { navigateSingle("theme_workshop") },
                                    onOpenThread = { tid -> openThreadInHomeShell(tid) },
                                    onOpenUsage = { navigateSingle("usage") },
                                    onOpenPullRequests = { navigateSingle("pulls") },
                                )
                            }
                            composable("theme_workshop") {
                                ThemeWorkshopScreen(
                                    store = store,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable("worktrees") {
                                WorktreesScreen(
                                    store = store,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }
                    }
                    }
                    }
                    }
                    AppUpdateDialog(controller = store.appUpdater)

                    deepLinkArtifactId?.let { artId ->
                        dev.keycode.app.ui.components.ArtifactViewerDialog(
                            artifactId = artId,
                            fetchArtifact = { id, version -> store.fetchArtifact(id, version) },
                            onRestoreVersion = { id, version -> store.restoreArtifactVersion(id, version) },
                            onOpenArtifact = { targetId -> deepLinkArtifactId = targetId },
                            onActivateThemePack = { pack ->
                                lifecycleScope.launch {
                                    store.prefs.activateThemePack(
                                        packId = pack.id,
                                        suggestedMode = if (pack.isDualMode) null else pack.manifest.suggestedMode,
                                    )
                                }
                            },
                            onDismiss = { deepLinkArtifactId = null },
                        )
                    }

                    pendingRepairPair?.let { (pairUrl, pairCode) ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                if (!repairingFromDeepLink) pendingRepairPair = null
                            },
                            title = { androidx.compose.material3.Text("检测到新的主机配对链接") },
                            text = {
                                androidx.compose.material3.Text(
                                    text = "是否切换到以下主机并重新配对？\n\n$pairUrl",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    enabled = !repairingFromDeepLink,
                                    onClick = {
                                        repairingFromDeepLink = true
                                        lifecycleScope.launch {
                                            val res = store.pairWithHost(pairUrl, pairCode)
                                            repairingFromDeepLink = false
                                            pendingRepairPair = null
                                            res.onSuccess {
                                                android.widget.Toast.makeText(
                                                    applicationContext,
                                                    "已重新配对主机",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            }.onFailure { err ->
                                                android.widget.Toast.makeText(
                                                    applicationContext,
                                                    err.message ?: "重新配对失败",
                                                    android.widget.Toast.LENGTH_LONG,
                                                ).show()
                                            }
                                        }
                                    },
                                ) {
                                    androidx.compose.material3.Text(if (repairingFromDeepLink) "配对中…" else "确认重新配对")
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    enabled = !repairingFromDeepLink,
                                    onClick = { pendingRepairPair = null },
                                ) {
                                    androidx.compose.material3.Text("取消")
                                }
                            },
                        )
                    }

                    // 深链一键导入主题：apsis://theme?url=... 或 keycode://theme?url=...
                    val pendingThemeUrl = remember(deepLink) {
                        dev.keycode.app.ui.theme.ThemeWorkshopRepository.extractDeepLinkThemeUrl(deepLink)
                    }
                    var importingDeepLinkTheme by remember { mutableStateOf(false) }
                    if (pendingThemeUrl != null) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                if (!importingDeepLinkTheme) pendingDeepLink.value = null
                            },
                            title = { androidx.compose.material3.Text("一键导入 Apsis 主题包") },
                            text = {
                                androidx.compose.material3.Text(
                                    text = "是否立即从以下链接下载并启用主题包？\n\n$pendingThemeUrl",
                                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                )
                            },
                            confirmButton = {
                                androidx.compose.material3.Button(
                                    enabled = !importingDeepLinkTheme,
                                    onClick = {
                                        importingDeepLinkTheme = true
                                        lifecycleScope.launch {
                                            val activeCreds = state.preferences.credentials
                                            val isHostUrl = activeCreds != null &&
                                                pendingThemeUrl.startsWith(activeCreds.baseUrl.trimEnd('/'), ignoreCase = true)
                                            val res = dev.keycode.app.ui.theme.ThemePackRepository.importFromUrl(
                                                context = applicationContext,
                                                url = pendingThemeUrl,
                                                httpClient = store.api.httpClient,
                                                authToken = if (isHostUrl) activeCreds?.accessToken else null,
                                            )
                                            importingDeepLinkTheme = false
                                            pendingDeepLink.value = null
                                            res.onSuccess { pack ->
                                                store.prefs.activateThemePack(
                                                    packId = pack.id,
                                                    suggestedMode = pack.manifest.suggestedMode,
                                                )
                                                android.widget.Toast.makeText(
                                                    applicationContext,
                                                    "已导入并启用：${pack.manifest.name}",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            }.onFailure { err ->
                                                android.widget.Toast.makeText(
                                                    applicationContext,
                                                    err.message ?: "导入主题包失败",
                                                    android.widget.Toast.LENGTH_LONG,
                                                ).show()
                                            }
                                        }
                                    },
                                ) {
                                    androidx.compose.material3.Text(if (importingDeepLinkTheme) "下载中…" else "一键导入")
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    enabled = !importingDeepLinkTheme,
                                    onClick = { pendingDeepLink.value = null },
                                ) {
                                    androidx.compose.material3.Text("取消")
                                }
                            },
                        )
                    }
                }
            }
            }
        }
    }

    private fun configureSplashTransition(store: dev.keycode.app.data.KeyCodeStore) {
        val launchStartMs = SystemClock.elapsedRealtime()
        val contentView = findViewById<View>(android.R.id.content)
        contentView.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val currentState = store.state.value
                    val themePackReady = currentState.preferences.activeThemePackId.isBlank() ||
                        dev.keycode.app.ui.theme.ThemePackRepository.hasLoadedOnce.value
                    val elapsed = (SystemClock.elapsedRealtime() - launchStartMs).coerceAtLeast(0L)
                    if (!shouldKeepSplashOnScreen(currentState.preferencesLoaded, themePackReady, elapsed)) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        if (!splashExitTriggered.value) {
                            contentView.postDelayed({ splashExitTriggered.value = true }, 450L)
                        }
                        return true
                    }
                    return false
                }
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView ->
                splashExitTriggered.value = true
                frameRateController.notifyMotionActive()
                val removed = AtomicBoolean(false)
                val removeOnce = {
                    if (removed.compareAndSet(false, true)) {
                        runCatching { splashView.remove() }
                    }
                }
                val iconMotion = PathInterpolator(0.22f, 0.68f, 0.28f, 1.00f)
                val softFade = PathInterpolator(0.37f, 0.00f, 0.28f, 1.00f)
                val liftPx = -18f * resources.displayMetrics.density
                val animators = buildList<Animator> {
                    splashView.iconView?.let { icon ->
                        add(ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.15f).apply {
                            duration = 320L
                            interpolator = iconMotion
                        })
                        add(ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.15f).apply {
                            duration = 320L
                            interpolator = iconMotion
                        })
                        add(ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, liftPx).apply {
                            duration = 320L
                            interpolator = iconMotion
                        })
                        add(ObjectAnimator.ofFloat(icon, View.ALPHA, 1f, 0f).apply {
                            duration = 290L
                            interpolator = softFade
                        })
                    }
                    add(ObjectAnimator.ofFloat(splashView, View.ALPHA, 1f, 0f).apply {
                        startDelay = 30L
                        duration = 340L
                        interpolator = softFade
                    })
                }
                AnimatorSet().apply {
                    playTogether(animators)
                    addListener(
                        object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) = removeOnce()
                            override fun onAnimationCancel(animation: Animator) = removeOnce()
                        },
                    )
                    start()
                }
                // 安全兜底：确保系统不会触发 2s splash screen transfer timeout
                splashView.postDelayed(removeOnce, 520L)
            }
        }
    }

    private fun attachFrameMetricsMonitor() {
        val thread = HandlerThread("apsis-frame-metrics", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        frameMetricsThread = thread
        val peakHz = DisplayFrameRateController.detectMaxRefreshRateHz(this).coerceAtLeast(60f)
        currentTargetFrameBudgetNs = (1_000_000_000.0 / peakHz.toDouble()).toLong()
        frameHintController.attachMainThread(this, peakHz)
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (totalNs > 0L) {
                KeyCodeMotionScheduler.Global.recordFrameDurationNs(totalNs, currentTargetFrameBudgetNs)
                frameHintController.reportActualWorkDurationNs(totalNs)
            }
        }
        frameMetricsListener = listener
        runCatching { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev != null && (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE)) {
            frameRateController.notifyMotionActive()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onStart() {
        super.onStart()
        frameRateController.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setPendingDeepLink(intent.dataString)
    }

    override fun onResume() {
        super.onResume()
        NotificationHelper.isAppForeground = true
        val store = (application as KeyCodeApp).store
        store.onPermissionStatusChanged()
        store.onAppForeground()
        store.appUpdater.onActivityResumed()
    }

    override fun onStop() {
        super.onStop()
        frameRateController.stop()
        NotificationHelper.isAppForeground = false
        (application as KeyCodeApp).store.onAppBackground()
        if (!isChangingConfigurations) {
            // Android 14/15 在存在前台保活服务时可能跳过 Application.onTrimMemory(UI_HIDDEN)，
            // 因此在非配置变更的退后台时主动回收空闲与隐藏态 WebView。
            dev.keycode.app.data.AppMemoryTrimmer.dispatchTrim(
                android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            )
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        dev.keycode.app.data.AppMemoryTrimmer.dispatchTrim(level)
    }

    override fun onDestroy() {
        frameHintController.close()
        frameMetricsListener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
        frameMetricsListener = null
        frameMetricsThread?.quitSafely()
        frameMetricsThread = null
        super.onDestroy()
    }
}

/** 统一解析深链并双兼容 `apsis://` 与旧版 `keycode://`。 */
internal object ApsisDeepLinkParser {
    private val THREAD_PREFIXES = listOf("apsis://threads/", "keycode://threads/")
    private val ARTIFACT_PREFIXES = listOf("apsis://artifact/", "keycode://artifact/")
    private val NEW_SESSION_PREFIXES = listOf("apsis://new-session", "keycode://new-session")
    private val SCHEME_PREFIXES = listOf("apsis://", "keycode://")
    private val ARTIFACT_ID_RE = Regex("^(art_[A-Za-z0-9_-]+)$")

    fun parseThreadId(uriStr: String?): String? {
        val clean = uriStr?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val prefix = THREAD_PREFIXES.firstOrNull { clean.startsWith(it, ignoreCase = true) } ?: return null
        val rawId = clean.substring(prefix.length).substringBefore('?').substringBefore('#').trim()
        if (rawId.isEmpty()) return null
        val decoded = runCatching { URLDecoder.decode(rawId.replace("+", "%2B"), "UTF-8") }.getOrDefault(rawId)
        return decoded.trim().takeIf { it.isNotEmpty() }
    }

    fun parseArtifactId(uriStr: String?): String? {
        val clean = uriStr?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val prefix = ARTIFACT_PREFIXES.firstOrNull { clean.startsWith(it, ignoreCase = true) } ?: return null
        val rawId = clean.substring(prefix.length).substringBefore('?').substringBefore('#').trim().trimEnd('/')
        return ARTIFACT_ID_RE.matchEntire(rawId)?.groupValues?.getOrNull(1)
    }

    fun parseDestinationRoute(uriStr: String?): String? {
        val clean = uriStr?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val prefix = SCHEME_PREFIXES.firstOrNull { clean.startsWith(it, ignoreCase = true) } ?: return null
        val rest = clean.substring(prefix.length).substringBefore('?').substringBefore('#').trim().trimEnd('/')
        if (rest.isEmpty()) return null
        val host = rest.substringBefore('/').lowercase()
        val tail = if (rest.contains('/')) rest.substringAfter('/').trim('/') else ""
        return when (host) {
            "settings" -> {
                if (tail.isEmpty()) {
                    "settings"
                } else {
                    val section = tail.substringBefore('/').trim()
                    if (section.isEmpty() || section == "." || section == ".." || tail.contains('/')) {
                        null
                    } else {
                        val decoded = runCatching {
                            URLDecoder.decode(section.replace("+", "%2B"), "UTF-8")
                        }.getOrDefault(section).trim()
                        if (decoded.isEmpty() || decoded == "." || decoded == ".." || decoded.contains('/')) {
                            null
                        } else {
                            "settings/" + URLEncoder.encode(decoded, "UTF-8").replace("+", "%20")
                        }
                    }
                }
            }
            "usage" -> if (tail.isEmpty()) "usage" else null
            "host" -> if (tail.isEmpty()) "host" else null
            "browser" -> if (tail.isEmpty()) "browser" else null
            "worktrees" -> if (tail.isEmpty()) "worktrees" else null
            "theme-workshop", "theme_workshop" -> if (tail.isEmpty()) "theme_workshop" else null
            else -> null
        }
    }

    fun isNewSession(uriStr: String?): Boolean {
        val clean = uriStr?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val prefix = NEW_SESSION_PREFIXES.firstOrNull { clean.startsWith(it, ignoreCase = true) } ?: return false
        val rest = clean.substring(prefix.length)
        return rest.isEmpty() || rest.startsWith("?") || rest.startsWith("#") || rest.startsWith("/")
    }

    fun parsePairingInput(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        if (SCHEME_PREFIXES.none { trimmed.startsWith(it, ignoreCase = true) }) return null
        val query = trimmed.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        var url = ""
        var code = ""
        for (part in query.split('&')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val key = part.substring(0, idx)
            val rawVal = part.substring(idx + 1)
            val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
            when (key) {
                "url" -> if (url.isEmpty()) url = value
                "code" -> if (code.isEmpty()) code = value
            }
        }
        return if (url.isNotEmpty() && code.isNotEmpty()) url to code else null
    }
}
