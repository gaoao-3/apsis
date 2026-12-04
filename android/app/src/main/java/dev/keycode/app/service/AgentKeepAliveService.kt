package dev.keycode.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.keycode.app.MainActivity
import dev.keycode.app.R

class AgentKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        val activeRuns = intent?.getIntExtra(EXTRA_ACTIVE_RUNS, lastActiveRuns.coerceAtLeast(0))
            ?: lastActiveRuns.coerceAtLeast(0)
        lastActiveRuns = activeRuns
        NotificationHelper.ensureChannels(this)
        val notification = buildNotification(this, activeRuns)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(FOREGROUND_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FOREGROUND_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        lastActiveRuns = -1
        super.onDestroy()
    }

    companion object {
        private const val FOREGROUND_ID = 0x4B43
        private const val EXTRA_ACTIVE_RUNS = "activeRuns"

        @Volatile
        private var isRunning = false

        @Volatile
        private var lastActiveRuns = -1

        @Volatile
        private var attachedNotificationId: Int = FOREGROUND_ID

        fun detachIfUsing(notificationId: Int) {
            if (attachedNotificationId == notificationId) {
                attachedNotificationId = FOREGROUND_ID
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
                "已连接至主机" to "保持长连接中，随时接收任务提醒"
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
                    context.stopService(Intent(context, AgentKeepAliveService::class.java))
                }
                return
            }
            val clamped = activeRuns.coerceAtLeast(0)
            if (!isRunning) {
                lastActiveRuns = clamped
                val intent = Intent(context, AgentKeepAliveService::class.java)
                    .putExtra(EXTRA_ACTIVE_RUNS, clamped)
                ContextCompat.startForegroundService(context, intent)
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
