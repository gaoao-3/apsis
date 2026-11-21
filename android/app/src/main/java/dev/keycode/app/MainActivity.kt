package dev.keycode.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import dev.keycode.app.service.NotificationHelper
import dev.keycode.app.ui.components.LiquidGlassBackdrop
import dev.keycode.app.ui.screens.BrowserScreen
import dev.keycode.app.ui.screens.ChatScreen
import dev.keycode.app.ui.screens.GitScreen
import dev.keycode.app.ui.screens.HomeScreen
import dev.keycode.app.ui.screens.PairingScreen
import dev.keycode.app.ui.screens.SettingsScreen
import dev.keycode.app.ui.screens.WorkspaceFilesScreen
import dev.keycode.app.ui.screens.WorktreesScreen
import dev.keycode.app.ui.theme.KeyCodeTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeepLink.value = intent?.dataString

        // Chromium start-up is expensive and main-thread bound; do it once the UI is up.
        window.decorView.postDelayed(
            {
                dev.keycode.app.ui.components.EmbeddedWebWarmer
                    .prepare(this)
            },
            1200L,
        )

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
            // Markdown 图片：Coil 需要显式注册 OkHttp 网络取数器，否则远程图片一律失败。
            setSingletonImageLoaderFactory { ctx ->
                ImageLoader
                    .Builder(ctx)
                    .components { add(OkHttpNetworkFetcherFactory()) }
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
                if (uriStr.startsWith("keycode://threads/", ignoreCase = true) &&
                    state.preferences.credentials != null
                ) {
                    val threadId = uriStr.removePrefix("keycode://threads/").substringBefore('?')
                    if (threadId.isNotBlank()) {
                        pendingDeepLink.value = null
                        navController.navigate("chat/$threadId") {
                            launchSingleTop = true
                        }
                    }
                }
            }

            KeyCodeTheme(
                themeMode = state.preferences.themeMode,
                themePreset = state.preferences.themePreset,
                dynamicColors = state.preferences.dynamicColors,
            ) {
                LiquidGlassBackdrop {
                    val creds = state.preferences.credentials
                    if (creds == null) {
                        val parsed = deepLink?.let { store.parsePairingInput(it) }
                        PairingScreen(
                            store = store,
                            initialUrl = parsed?.first.orEmpty(),
                            initialCode = parsed?.second.orEmpty(),
                        )
                    } else {
                        dev.keycode.app.ui.components.PredictiveBackNavHost(navController = navController, startDestination = "home") {
                            composable("home") {
                                HomeScreen(
                                    store = store,
                                    onOpenThread = { tid -> navController.navigate("chat/$tid") },
                                    onOpenBrowser = { navController.navigate("browser") },
                                    onOpenSettings = { navController.navigate("settings") },
                                    onOpenWorkspace = { tid -> navController.navigate("files/$tid") },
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.value = intent.dataString
    }

    override fun onResume() {
        super.onResume()
        NotificationHelper.isAppForeground = true
        (application as KeyCodeApp).store.onPermissionStatusChanged()
    }

    override fun onStop() {
        super.onStop()
        NotificationHelper.isAppForeground = false
    }
}
