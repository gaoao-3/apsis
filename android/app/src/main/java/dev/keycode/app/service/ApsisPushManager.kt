package dev.keycode.app.service

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dev.keycode.app.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 安全的 FCM 令牌管理器：
 * - 若构建时未内置 `google-services.json`（公开仓库默认），优雅降级返回 false/null 而不崩溃；
 * - 若已内置 `google-services.json`，自动确保 FirebaseApp 初始化并拉取最新设备推送令牌。
 */
object ApsisPushManager {
    fun isFirebaseConfigured(context: Context): Boolean {
        if (!BuildConfig.HAS_GOOGLE_SERVICES) return false
        return runCatching {
            val appCtx = context.applicationContext
            if (FirebaseApp.getApps(appCtx).isEmpty()) {
                FirebaseApp.initializeApp(appCtx) != null
            } else {
                true
            }
        }.getOrDefault(false)
    }

    suspend fun fetchToken(context: Context): String? {
        if (!isFirebaseConfigured(context)) return null
        return runCatching {
            suspendCancellableCoroutine<String?> { cont ->
                FirebaseMessaging.getInstance().token
                    .addOnCompleteListener { task ->
                        if (!cont.isActive) return@addOnCompleteListener
                        if (task.isSuccessful) {
                            cont.resume(task.result?.trim()?.takeIf { it.isNotEmpty() })
                        } else {
                            cont.resume(null)
                        }
                    }
            }
        }.getOrNull()
    }
}
