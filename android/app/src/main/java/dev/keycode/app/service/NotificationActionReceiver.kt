package dev.keycode.app.service

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput as CompatRemoteInput
import dev.keycode.app.KeyCodeApp
import dev.keycode.app.widget.WidgetSnapshotStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 处理流体云实况通知与任务提醒卡片上的直接操作（快捷回复、停止会话、审批确认、已读、划掉同步）。 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? KeyCodeApp ?: return
        val store = app.store

        when (action) {
            VoiceCallForegroundService.ACTION_VOICE_TOGGLE_MUTE -> {
                store.voiceCallController.toggleMute()
                return
            }

            VoiceCallForegroundService.ACTION_VOICE_HANGUP -> {
                store.voiceCallController.stopCall(keepTranscript = true)
                return
            }

            FluidCloudLiveUpdates.ACTION_DISMISS_ISLAND -> {
                store.fluidCloud.dismissTransient()
                return
            }

            NotificationHelper.ACTION_ALERT_DISMISSED -> {
                NotificationHelper.onAlertDismissed(context.applicationContext)
                return
            }

            NotificationHelper.ACTION_ALERT_MARK_READ -> {
                val threadId = intent.getStringExtra(NotificationHelper.EXTRA_THREAD_ID) ?: return
                NotificationHelper.cancelThreadAlert(context.applicationContext, threadId)
                return
            }

            NotificationHelper.ACTION_ALERT_QUICK_REPLY -> {
                val threadId = intent.getStringExtra(NotificationHelper.EXTRA_THREAD_ID) ?: return
                val replyText = CompatRemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(NotificationHelper.KEY_ALERT_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (replyText.isEmpty()) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val res = store.quickReplyFromNotification(threadId, replyText, isRunning = false)
                        if (res.isSuccess) {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = "✓ 已发送追问",
                                body = replyText.take(120),
                                success = true,
                            )
                        } else {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = "追问未送达 · 点此打开会话",
                                body = res.exceptionOrNull()?.message?.take(120) ?: "网络连接不可用，请打开会话重试",
                                success = false,
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            NotificationHelper.ACTION_ALERT_RESPOND_INPUT -> {
                val threadId = intent.getStringExtra(NotificationHelper.EXTRA_THREAD_ID) ?: return
                val requestId = intent.getStringExtra(NotificationHelper.EXTRA_REQUEST_ID) ?: return
                val replyText = CompatRemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(NotificationHelper.KEY_ALERT_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (replyText.isEmpty()) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val res = store.respondInputFromNotification(threadId, requestId, replyText)
                        if (res.isSuccess) {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = "✓ 已提交决策回复",
                                body = replyText.take(120),
                                success = true,
                            )
                        } else {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = "回复决策失败 · 点此打开会话",
                                body = res.exceptionOrNull()?.message?.take(120) ?: "请求可能已过期或网络断开",
                                success = false,
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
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
                        val res = store.respondApprovalFromNotification(threadId, requestId, confirmed)
                        if (res.isSuccess) {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = if (confirmed) "✓ 已批准请求" else "已拒绝请求",
                                body = if (confirmed) "智能体正在继续执行任务…" else "已取消本次待审批操作",
                                success = true,
                            )
                        } else {
                            NotificationHelper.postActionFeedback(
                                context = context.applicationContext,
                                threadId = threadId,
                                title = "审批未送达 · 点此打开会话",
                                body = res.exceptionOrNull()?.message?.take(120) ?: "网络连接不可用或审批已过期",
                                success = false,
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            WidgetSnapshotStore.ACTION_WIDGET_REFRESH -> {
                val appCtx = context.applicationContext
                WidgetSnapshotStore.setTransientBanner(appCtx, "↻ 正在同步宿主机状态…")
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val res = store.refreshWidgetsFromBackground()
                        if (res.isFailure) {
                            WidgetSnapshotStore.setTransientBanner(
                                appCtx,
                                "离线 · ${res.exceptionOrNull()?.message?.take(28) ?: "同步失败"}",
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            WidgetSnapshotStore.ACTION_WIDGET_APPROVE,
            WidgetSnapshotStore.ACTION_WIDGET_DENY -> {
                val appCtx = context.applicationContext
                val threadId = intent.getStringExtra(WidgetSnapshotStore.EXTRA_WIDGET_THREAD_ID) ?: return
                val requestId = intent.getStringExtra(WidgetSnapshotStore.EXTRA_WIDGET_REQUEST_ID) ?: return
                val confirmed = action == WidgetSnapshotStore.ACTION_WIDGET_APPROVE
                WidgetSnapshotStore.setTransientBanner(
                    appCtx,
                    if (confirmed) "⏳ 正在批准请求…" else "⏳ 正在拒绝请求…",
                )
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val res = store.respondApprovalFromNotification(threadId, requestId, confirmed)
                        if (res.isSuccess) {
                            NotificationHelper.cancelThreadAlert(appCtx, threadId)
                            WidgetSnapshotStore.setTransientBanner(
                                appCtx,
                                if (confirmed) "✓ 已批准 · 智能体继续执行中" else "已拒绝本次审批",
                            )
                        } else {
                            WidgetSnapshotStore.setTransientBanner(
                                appCtx,
                                "✗ 审批失败 · 点击打开会话",
                            )
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
