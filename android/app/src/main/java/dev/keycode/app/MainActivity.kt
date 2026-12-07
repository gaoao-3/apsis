package dev.keycode.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.keycode.app.service.DisplayFrameRateController
import dev.keycode.app.service.FrameRateMode
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.AppUpdateDialog
import dev.keycode.app.ui.components.LiquidGlassBackdrop
import dev.keycode.app.ui.screens.BrowserScreen
import dev.keycode.app.ui.screens.ChatScreen
import dev.keycode.app.ui.screens.GitScreen
import dev.keycode.app.ui.screens.HomeScreen
import dev.keycode.app.ui.screens.HostRootScreen
import dev.keycode.app.ui.screens.MainShellScreen
import dev.keycode.app.ui.screens.PairingScreen
import dev.keycode.app.ui.screens.SettingsScreen
import dev.keycode.app.ui.screens.SettingsSubPageScreen
import dev.keycode.app.ui.screens.UsageScreen
import dev.keycode.app.ui.screens.WorkspaceFilesScreen
import dev.keycode.app.ui.screens.WorktreesScreen
import dev.keycode.app.ui.theme.KeyCodeMotionScheduler
import dev.keycode.app.ui.theme.KeyCodeTheme
import dev.keycode.app.ui.theme.LocalMotionScheduler
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<String?>(null)
    private lateinit var frameRateController: DisplayFrameRateController
    private var frameMetricsThread: HandlerThread? = null
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        frameRateController = DisplayFrameRateController(this)
        KeyCodeMotionScheduler.Global.bindBoostCallback { frameRateController.notifyMotionActive() }
        attachFrameMetricsMonitor()
        pendingDeepLink.value = intent?.dataString

        // Chromium start-up is expensive and main-thread bound; run inside a guaranteed quiet VSync slice.
        lifecycleScope.launch {
            KeyCodeMotionScheduler.Global.runInIdleSlice(initialDelayMs = 900L) {
                dev.keycode.app.ui.components.EmbeddedWebWarmer
                    .prepare(this@MainActivity)
            }
        }

        val store = (application as KeyCodeApp).store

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
                    .components { add(OkHttpNetworkFetcherFactory(callFactory = { store.api.httpClient })) }
                    .crossfade(true)
                    .build()
            }
            val state by store.state.collectAsState()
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

            val deepLink = pendingDeepLink.value
            LaunchedEffect(deepLink, state.preferences.credentials) {
                val uriStr = deepLink ?: return@LaunchedEffect
                if (state.preferences.credentials == null) return@LaunchedEffect
                when {
                    uriStr.startsWith("keycode://threads/", ignoreCase = true) -> {
                        val threadId = uriStr.removePrefix("keycode://threads/").substringBefore('?')
                        if (threadId.isNotBlank()) {
                            pendingDeepLink.value = null
                            store.requestOpenThreadInShell(threadId)
                            navController.popBackStack("home", inclusive = false)
                        }
                    }
                    uriStr.startsWith("keycode://new-session", ignoreCase = true) -> {
                        pendingDeepLink.value = null
                        store.requestOpenNewSessionInShell()
                        navController.popBackStack("home", inclusive = false)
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

            CompositionLocalProvider(LocalMotionScheduler provides KeyCodeMotionScheduler.Global) {
            KeyCodeTheme(
                themeMode = state.preferences.themeMode,
                themePreset = state.preferences.themePreset,
                uiMaterialStyle = state.preferences.uiMaterialStyle,
                dynamicColors = state.preferences.dynamicColors,
                themeOptions = dev.keycode.app.ui.theme.KeyCodeThemeOptions(
                    customAccentArgb = state.preferences.customAccentArgb,
                    accentOverrideArgb = state.preferences.accentOverrideArgb,
                    surfaceTintArgb = state.preferences.surfaceTintArgb,
                    surfaceTintStrength = state.preferences.surfaceTintStrength,
                    contrastBoost = state.preferences.contrastBoost,
                    oledPureBlack = state.preferences.oledPureBlack,
                ),
                fontConfig = dev.keycode.app.ui.theme.KeyCodeFontConfig(
                    uiPreset = dev.keycode.app.ui.theme.UiFontPreset.fromKey(state.preferences.uiFontPreset),
                    customUiFontPath = state.preferences.customUiFontPath,
                    customCodeFontPath = state.preferences.customCodeFontPath,
                    fontWeightOffset = state.preferences.fontWeightOffset,
                    fontSizeScale = state.preferences.fontSizeScale,
                ),
            ) {
                LiquidGlassBackdrop {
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
                                    onOpenThread = { tid -> navController.navigate("chat/$tid") },
                                    onOpenBrowser = { navController.navigate("browser") },
                                    onOpenWorkspace = { tid -> navController.navigate("files/$tid") },
                                    onOpenGit = { tid -> navController.navigate("git/$tid") },
                                    onOpenHost = { navController.navigate("host") },
                                    onOpenUsage = { navController.navigate("usage") },
                                    onOpenSettings = { navController.navigate("settings") },
                                    onOpenSettingsSubPage = { section -> navController.navigate("settings/$section") },
                                    onNavigateToWorktrees = { navController.navigate("worktrees") },
                                )
                            }
                            composable("usage") {
                                UsageScreen(
                                    store = store,
                                    onOpenThread = { tid ->
                                        store.requestOpenThreadInShell(tid)
                                        navController.popBackStack("home", inclusive = false)
                                    },
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable("host") {
                                HostRootScreen(
                                    store = store,
                                    onOpenThread = { tid ->
                                        store.requestOpenThreadInShell(tid)
                                        navController.popBackStack("home", inclusive = false)
                                    },
                                    onOpenUsage = { navController.navigate("usage") },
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
                                    onOpenFiles = { navController.navigate("files/$it") },
                                    onOpenGit = { navController.navigate("git/$it") },
                                    onOpenThread = { navController.navigate("chat/$it") },
                                )
                            }
                            composable(
                                route = "files/{threadId}",
                                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                WorkspaceFilesScreen(
                                    store = store,
                                    threadId = tid,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable(
                                route = "git/{threadId}",
                                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                            ) { entry ->
                                val tid = entry.arguments?.getString("threadId") ?: return@composable
                                GitScreen(
                                    store = store,
                                    threadId = tid,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable("browser") {
                                BrowserScreen(onBack = { navController.popBackStack() })
                            }
                            composable("settings") {
                                SettingsScreen(
                                    store = store,
                                    onBack = { navController.popBackStack() },
                                    onNavigateToWorktrees = { navController.navigate("worktrees") },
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
                                    onNavigateToWorktrees = { navController.navigate("worktrees") },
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
                    AppUpdateDialog(controller = store.appUpdater)
                }
            }
            }
        }
    }

    private fun attachFrameMetricsMonitor() {
        val thread = HandlerThread("keycode-frame-metrics").apply { start() }
        frameMetricsThread = thread
        val peakHz = DisplayFrameRateController.detectMaxRefreshRateHz(this).coerceAtLeast(60f)
        val targetBudgetNs = (1_000_000_000.0 / peakHz.toDouble()).toLong()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (totalNs > 0L) {
                KeyCodeMotionScheduler.Global.recordFrameDurationNs(totalNs, targetBudgetNs)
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
        pendingDeepLink.value = intent.dataString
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
        frameMetricsListener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
        frameMetricsListener = null
        frameMetricsThread?.quitSafely()
        frameMetricsThread = null
        super.onDestroy()
    }
}
