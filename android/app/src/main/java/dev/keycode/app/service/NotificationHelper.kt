package dev.keycode.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.data.SettledAlertEvent

object NotificationHelper {
    const val CHANNEL_CONNECTION = "keycode-connection"
    const val CHANNEL_ALERTS = "keycode-alerts"

    @Volatile
    var isAppForeground: Boolean = false

    @Volatile
    var visibleThreadId: String? = null

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_CONNECTION) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_CONNECTION,
                    "后台连接保持",
                    NotificationManager.IMPORTANCE_MIN,
                ).apply {
                    description = "维持与电脑端 KeyCode 守护进程的长连接，以接收本地提醒"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        if (manager.getNotificationChannel(CHANNEL_ALERTS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ALERTS,
                    "智能体状态提醒",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "当会话运行完成、出错或需要你确认批准时第一时间提醒"
                    enableVibration(true)
                    setShowBadge(true)
                },
            )
        }
    }

    fun postAgentAlert(
        context: Context,
        alert: SettledAlertEvent,
        notifyOnComplete: Boolean = true,
        notifyOnError: Boolean = true,
        notifyOnApproval: Boolean = true,
        notifySound: Boolean = true,
        notifyVibration: Boolean = true,
    ) {
        if (!hasNotificationPermission(context)) return
        if (isAppForeground && visibleThreadId == alert.threadId) return
        if (alert.kind == "completed" && !notifyOnComplete) return
        if (alert.kind == "failed" && !notifyOnError) return
        if (alert.kind == "needs-input" && !notifyOnApproval) return

        ensureChannels(context)
        val deepLinkIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("keycode://threads/${Uri.encode(alert.threadId)}"),
            context,
            MainActivity::class.java,
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            alert.threadId.hashCode(),
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val prefix = when (alert.kind) {
            "needs-input" -> "[需确认] "
            "failed" -> "[异常] "
            else -> ""
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$prefix${alert.title}")
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(!notifySound)
            .apply {
                if (!notifyVibration) setVibrate(longArrayOf(0))
            }
            .setContentIntent(pendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(alert.threadId.hashCode(), notification)
        }
    }
}
