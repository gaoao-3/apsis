package dev.keycode.app.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 语音通话前台保活服务：
 * - 使用 `FOREGROUND_SERVICE_TYPE_MICROPHONE` 确保息屏、锁屏、切到其他 App 时麦克风与 WebSocket 不断流；
 * - 持有带 4 小时安全超时的 `PARTIAL_WAKE_LOCK`，避免 Doze 冻结实时 PCM 读写线程；
 * - 在通知栏挂载「静音 / 取消静音」与「挂断」快捷按钮。
 */
class VoiceCallForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val voiceName = intent?.getStringExtra(EXTRA_VOICE_NAME).orEmpty().ifBlank { "Hub 语音" }
        val threadTitle = intent?.getStringExtra(EXTRA_THREAD_TITLE).orEmpty().ifBlank { "实时语音通话" }
        val muted = intent?.getBooleanExtra(EXTRA_MUTED, false) ?: false

        NotificationHelper.ensureChannels(this)
        val notification = buildNotification(this, voiceName, threadTitle, muted)
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMicPerm) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            stopSelf()
            return START_NOT_STICKY
        }
        isRunning = true
        if (!wantRunning.get()) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "apsis:hub_voice_call",
            ).apply {
                setReferenceCounted(false)
                acquire(MAX_WAKE_LOCK_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun buildNotification(
        context: Context,
        voiceName: String,
        threadTitle: String,
        muted: Boolean,
    ): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            REQ_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val muteIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_VOICE_TOGGLE_MUTE
        }
        val mutePending = PendingIntent.getBroadcast(
            context,
            REQ_MUTE,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hangupIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_VOICE_HANGUP
        }
        val hangupPending = PendingIntent.getBroadcast(
            context,
            REQ_HANGUP,
            hangupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val statusText = if (muted) "$voiceName · 已静音" else "$voiceName · 实时通话中"
        return NotificationCompat.Builder(context, NotificationHelper.CHANNEL_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(threadTitle)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setGroup(NotificationHelper.GROUP_SERVICE)
            .setContentIntent(contentPending)
            .addAction(0, if (muted) "取消静音" else "静音", mutePending)
            .addAction(0, "挂断", hangupPending)
            .build()
    }

    companion object {
        const val ACTION_VOICE_TOGGLE_MUTE = "dev.keycode.app.action.VOICE_TOGGLE_MUTE"
        const val ACTION_VOICE_HANGUP = "dev.keycode.app.action.VOICE_HANGUP"
        private const val EXTRA_VOICE_NAME = "extra_voice_name"
        private const val EXTRA_THREAD_TITLE = "extra_thread_title"
        private const val EXTRA_MUTED = "extra_muted"
        private const val NOTIFICATION_ID = 0x4150_5601
        private const val REQ_OPEN = 0x5601
        private const val REQ_MUTE = 0x5602
        private const val REQ_HANGUP = 0x5603
        private const val MAX_WAKE_LOCK_MS = 4 * 60 * 60 * 1000L

        @Volatile
        var isRunning: Boolean = false
            private set

        private val wantRunning = AtomicBoolean(false)

        fun startOrUpdate(
            context: Context,
            voiceName: String,
            threadTitle: String,
            muted: Boolean,
        ) {
            wantRunning.set(true)
            val intent = Intent(context, VoiceCallForegroundService::class.java).apply {
                putExtra(EXTRA_VOICE_NAME, voiceName)
                putExtra(EXTRA_THREAD_TITLE, threadTitle)
                putExtra(EXTRA_MUTED, muted)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            val wasWanted = wantRunning.getAndSet(false)
            if (!isRunning && !wasWanted) return
            runCatching {
                context.stopService(Intent(context, VoiceCallForegroundService::class.java))
            }
        }
    }
}
