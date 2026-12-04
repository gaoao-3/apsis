package dev.keycode.app.service

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.keycode.app.KeyCodeApp
import dev.keycode.app.data.PreferencesStore
import dev.keycode.app.data.SettledAlertEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 接收宿主机通过 FCM HTTP v1 推送的高优先级离线提醒：
 * - 即使 App 已被系统杀掉或处于 Doze 深度休眠，仍能即时弹出系统通知并深链直达对应会话；
 * - 读取本机通知偏好（声音/震动/完成/异常/审批），并与 WebSocket 在线提醒共享去重窗口，避免双弹。
 */
class ApsisFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isEmpty()) return
        (application as? KeyCodeApp)?.store?.onFcmTokenRefreshed(clean)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val threadId = data["threadId"]?.trim().orEmpty().ifEmpty { "fcm-alert" }
        val kind = data["kind"]?.trim().orEmpty().ifEmpty { "completed" }
        val title = data["title"]?.trim().orEmpty()
            .ifEmpty { message.notification?.title?.trim().orEmpty() }
            .ifEmpty { "Apsis 会话提醒" }
        val body = data["body"]?.trim().orEmpty()
            .ifEmpty { message.notification?.body?.trim().orEmpty() }
            .ifEmpty { "点击查看详情" }
        val requestId = data["requestId"]?.trim()?.takeIf { it.isNotEmpty() }
        val requestMethod = data["requestMethod"]?.trim()?.takeIf { it.isNotEmpty() }

        serviceScope.launch {
            val prefs = runCatching { PreferencesStore(applicationContext).flow.first() }.getOrNull()
            if (kind != "test" && prefs != null && !prefs.backgroundNotificationsEnabled) {
                return@launch
            }
            NotificationHelper.postAgentAlert(
                context = applicationContext,
                alert = SettledAlertEvent(
                    threadId = threadId,
                    kind = kind,
                    title = title,
                    body = body,
                    requestId = requestId,
                    requestMethod = requestMethod,
                ),
                notifyOnComplete = prefs?.notifyOnComplete ?: true,
                notifyOnError = prefs?.notifyOnError ?: true,
                notifyOnApproval = prefs?.notifyOnApproval ?: true,
                notifySound = prefs?.notifySound ?: true,
                notifyVibration = prefs?.notifyVibration ?: true,
                showDetails = prefs?.liveUpdatesShowDetails ?: true,
            )
        }
    }
}
