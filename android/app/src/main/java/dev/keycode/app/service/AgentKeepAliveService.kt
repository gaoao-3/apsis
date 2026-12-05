package dev.keycode.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.keycode.app.KeyCodeApp
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.data.KeepAliveMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 纯决策规则：判断轻量前台推送保活服务是否应当处于运行态（便于 JVM 单测直接覆盖）。
 */
object KeepAlivePolicy {
    fun shouldRun(
        mode: KeepAliveMode,
        hasCredentials: Boolean,
        backgroundNotificationsEnabled: Boolean,
        hasNotificationPermission: Boolean,
        hasRegisteredFcm: Boolean,
        activeRuns: Int,
        withinIdleGrace: Boolean,
    ): Boolean {
        if (!hasCredentials || !backgroundNotificationsEnabled || !hasNotificationPermission) {
            return false
        }
        return when (mode) {
            KeepAliveMode.FCM_ONLY -> false
            KeepAliveMode.ALWAYS -> true
            KeepAliveMode.SMART -> {
                // 没有可用 FCM 令牌（如无代理/国内直连）时自动退化为常驻轻量保活；
                // FCM 已就绪时仅在有活跃任务或刚结束 60s 缓冲期内保活，闲时 0 耗电。
                !hasRegisteredFcm || activeRuns > 0 || withinIdleGrace
            }
        }
    }
}

/**
 * 轻量前台推送保活服务：
 * - 注册 [ConnectivityManager.NetworkCallback]，Wi-Fi / 5G / VPN 切换后防抖触发秒级重连与漏事件补拉；
 * - 后台运行期间以 45s 极低频维持长连接活性（不加载 UI / WebView）；
 * - 存在进行中的流体云实况通知时直接将其提升为前台通知（二合一，不双挂通知）。
 */
class AgentKeepAliveService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var networkDebounceJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        registerNetworkMonitor()
        startHeartbeatLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        val activeRuns = intent?.getIntExtra(EXTRA_ACTIVE_RUNS, lastActiveRuns.coerceAtLeast(0))
            ?: lastActiveRuns.coerceAtLeast(0)
        lastActiveRuns = activeRuns
        NotificationHelper.ensureChannels(this)
        promoteBestForegroundNotification(activeRuns)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        lastActiveRuns = -1
        attachedNotificationId = FOREGROUND_ID
        if (activeInstance === this) activeInstance = null
        unregisterNetworkMonitor()
        heartbeatJob?.cancel()
        networkDebounceJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteBestForegroundNotification(activeRuns: Int) {
        val app = applicationContext as? KeyCodeApp
        val fluidPair = app?.store?.fluidCloud?.currentForegroundNotificationPair()
        val (notifId, notif) = if (fluidPair != null) {
            fluidPair
        } else {
            FOREGROUND_ID to buildNotification(this, activeRuns)
        }
        val prevId = attachedNotificationId
        attachedNotificationId = notifId
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(notifId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(notifId, notif)
        }
        if (prevId != notifId && prevId == FOREGROUND_ID) {
            getSystemService(NotificationManager::class.java)?.cancel(FOREGROUND_ID)
        }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        var initialized = false
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!initialized) {
                    initialized = true
                    return
                }
                scheduleNetworkReconnect()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (!initialized) {
                    initialized = true
                    return
                }
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    scheduleNetworkReconnect()
                }
            }

            override fun onLost(network: Network) {
                initialized = true
                scheduleNetworkReconnect()
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        }
    }

    private fun scheduleNetworkReconnect() {
        networkDebounceJob?.cancel()
        networkDebounceJob = serviceScope.launch {
            delay(NETWORK_DEBOUNCE_MS)
            (applicationContext as? KeyCodeApp)?.store?.onBackgroundNetworkChanged()
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                delay(BG_HEARTBEAT_INTERVAL_MS)
                if (!NotificationHelper.isAppForeground) {
                    (applicationContext as? KeyCodeApp)?.store?.keepAliveHeartbeatTick()
                }
            }
        }
    }

    companion object {
        private const val FOREGROUND_ID = 0x4B43
        private const val EXTRA_ACTIVE_RUNS = "activeRuns"
        private const val NETWORK_DEBOUNCE_MS = 900L
        private const val BG_HEARTBEAT_INTERVAL_MS = 45_000L

        @Volatile
        private var isRunning = false

        @Volatile
        private var lastActiveRuns = -1

        @Volatile
        private var attachedNotificationId: Int = FOREGROUND_ID

        @Volatile
        private var activeInstance: AgentKeepAliveService? = null

        fun isServiceRunning(): Boolean = isRunning

        /**
         * 判断下一次 [sync] 调用是否会通过 `startForeground(LIVE_ISLAND_NOTIFICATION_ID, ...)` 直接发布流体云通知，
         * 用于让 [FluidCloudLiveUpdates.sync] 跳过前置的 `nm.notify(19268)`，消除 15ms 内双入队导致的胶囊闪烁。
         */
        fun willPromoteLiveIslandOnNextSync(): Boolean =
            isRunning && activeInstance != null && attachedNotificationId != FluidCloudLiveUpdates.LIVE_ISLAND_NOTIFICATION_ID

        fun detachIfUsing(notificationId: Int) {
            if (attachedNotificationId != notificationId) return
            attachedNotificationId = FOREGROUND_ID
            val inst = activeInstance
            if (isRunning && inst != null) {
                runCatching {
                    val notif = buildNotification(inst, lastActiveRuns.coerceAtLeast(0))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        inst.startForeground(FOREGROUND_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                    } else {
                        inst.startForeground(FOREGROUND_ID, notif)
                    }
                }
            }
        }

        private fun buildNotification(context: Context, activeRuns: Int): Notification {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val (title, text) = if (activeRuns > 0) {
                "$activeRuns 个会话运行中" to "完成后或需要你处理时将第一时间通知你"
            } else {
                "轻量推送保活运行中" to "切网自动重连 · 离线直连随时接收任务提醒"
            }
            return NotificationCompat.Builder(context, NotificationHelper.CHANNEL_CONNECTION)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setGroup(NotificationHelper.GROUP_SERVICE)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setContentIntent(pi)
                .build()
        }

        fun sync(context: Context, shouldRun: Boolean, activeRuns: Int) {
            if (!shouldRun || !NotificationHelper.hasNotificationPermission(context)) {
                if (isRunning) {
                    isRunning = false
                    lastActiveRuns = -1
                    attachedNotificationId = FOREGROUND_ID
                    context.stopService(Intent(context, AgentKeepAliveService::class.java))
                }
                return
            }
            val clamped = activeRuns.coerceAtLeast(0)
            if (!isRunning) {
                lastActiveRuns = clamped
                val intent = Intent(context, AgentKeepAliveService::class.java)
                    .putExtra(EXTRA_ACTIVE_RUNS, clamped)
                runCatching { ContextCompat.startForegroundService(context, intent) }
                return
            }
            val inst = activeInstance
            if (inst != null) {
                val app = context.applicationContext as? KeyCodeApp
                val fluidActive = app?.store?.fluidCloud?.currentForegroundNotificationPair() != null
                val needsSwap = (fluidActive && attachedNotificationId != FluidCloudLiveUpdates.LIVE_ISLAND_NOTIFICATION_ID) ||
                    (!fluidActive && attachedNotificationId != FOREGROUND_ID)
                if (needsSwap || clamped != lastActiveRuns) {
                    lastActiveRuns = clamped
                    NotificationHelper.ensureChannels(context)
                    runCatching { inst.promoteBestForegroundNotification(clamped) }
                }
                return
            }
            if (clamped == lastActiveRuns) return
            lastActiveRuns = clamped
            NotificationHelper.ensureChannels(context)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.notify(FOREGROUND_ID, buildNotification(context, clamped))
        }
    }
}
