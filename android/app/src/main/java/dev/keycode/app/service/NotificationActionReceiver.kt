package dev.keycode.app.service

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.keycode.app.KeyCodeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 处理流体云 / 实况通知卡片上的直接操作（快捷回复、停止会话、审批确认、收起）。 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? KeyCodeApp ?: return
        val store = app.store

        when (action) {
            FluidCloudLiveUpdates.ACTION_DISMISS_ISLAND -> {
                store.fluidCloud.dismissTransient()
                return
            }

            FluidCloudLiveUpdates.ACTION_STOP_THREAD -> {
                val threadId = intent.getStringExtra(FluidCloudLiveUpdates.EXTRA_THREAD_ID) ?: return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        store.stopThreadFromNotification(threadId)
                    } finally {
                        pending.finish()
                    }
                }
            }

            FluidCloudLiveUpdates.ACTION_QUICK_REPLY -> {
                val threadId = intent.getStringExtra(FluidCloudLiveUpdates.EXTRA_THREAD_ID) ?: return
                val isRunning = intent.getBooleanExtra(FluidCloudLiveUpdates.EXTRA_IS_RUNNING, false)
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(FluidCloudLiveUpdates.KEY_QUICK_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (replyText.isEmpty()) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        store.quickReplyFromNotification(threadId, replyText, isRunning)
                    } finally {
                        pending.finish()
                    }
                }
            }

            FluidCloudLiveUpdates.ACTION_APPROVE_REQUEST,
            FluidCloudLiveUpdates.ACTION_DENY_REQUEST -> {
                val threadId = intent.getStringExtra(FluidCloudLiveUpdates.EXTRA_THREAD_ID) ?: return
                val requestId = intent.getStringExtra(FluidCloudLiveUpdates.EXTRA_REQUEST_ID) ?: return
                val confirmed = action == FluidCloudLiveUpdates.ACTION_APPROVE_REQUEST
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        store.respondApprovalFromNotification(threadId, requestId, confirmed)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
