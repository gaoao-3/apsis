package dev.keycode.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.data.SettledAlertEvent

object NotificationHelper {
    // 系统设置中的两级渠道组
    const val CHANNEL_GROUP_ALERTS = "apsis_group_alerts"
    const val CHANNEL_GROUP_REALTIME = "apsis_group_realtime"

    // 细分通知渠道（可分别在系统设置里调铃声/横幅/静音）
    const val CHANNEL_CONNECTION = "keycode-connection"
    const val CHANNEL_ALERT_APPROVAL = "apsis_alert_approval"
    const val CHANNEL_ALERT_FAILED = "apsis_alert_failed"
    const val CHANNEL_ALERT_COMPLETED = "apsis_alert_completed"
    const val CHANNEL_ALERT_SYSTEM = "apsis_alert_system"
    private const val LEGACY_CHANNEL_ALERTS = "keycode-alerts"

    // 通知栏折叠分组 Key（让任务提醒与流体云/保活彻底隔离，绝不混堆）
    const val GROUP_ALERTS = "apsis.group.alerts"
    const val GROUP_LIVE_STATUS = "apsis.group.live_status"
    const val GROUP_SERVICE = "apsis.group.service"

    // 提醒卡片快捷交互与划掉同步广播
    const val ACTION_ALERT_DISMISSED = "dev.keycode.app.action.ALERT_DISMISSED"
    const val ACTION_ALERT_MARK_READ = "dev.keycode.app.action.ALERT_MARK_READ"
    const val ACTION_ALERT_QUICK_REPLY = "dev.keycode.app.action.ALERT_QUICK_REPLY"
    const val ACTION_ALERT_RESPOND_INPUT = "dev.keycode.app.action.ALERT_RESPOND_INPUT"
    const val EXTRA_THREAD_ID = "extra_thread_id"
    const val EXTRA_REQUEST_ID = "extra_request_id"
    const val KEY_ALERT_REPLY_TEXT = "key_alert_reply_text"
    private const val EXTRA_ALERT_KIND = "apsis.alert_kind"

    /** P4-3 通知栏交互动作路由方案（单测可独立验证）。 */
    internal enum class AlertActionLayout {
        /** 无需快捷按钮（测试推送或无效 threadId）。 */
        NONE,
        /** 待审批（confirm 或未指明 method）：批准 + 拒绝 + 快捷追问。 */
        APPROVE_DENY_AND_REPLY,
        /** 待输入/选择（input / editor / select）：内联提交决策 + 取消。 */
        INPUT_AND_CANCEL,
        /** 完成/异常/普通提醒：快捷追问（含预设回复胶囊） + 已读。 */
        REPLY_AND_MARK_READ,
    }

    internal fun resolveAlertActionLayout(
        kind: String,
        threadId: String,
        requestId: String?,
        requestMethod: String?,
    ): AlertActionLayout {
        if (kind == "test" || threadId.isBlank()) return AlertActionLayout.NONE
        val reqId = requestId?.trim()?.takeIf { it.isNotEmpty() }
        if (kind == "needs-input" && reqId != null) {
            val method = requestMethod?.trim()?.lowercase().orEmpty()
            return when (method) {
                "input", "editor", "select" -> AlertActionLayout.INPUT_AND_CANCEL
                else -> AlertActionLayout.APPROVE_DENY_AND_REPLY
            }
        }
        return AlertActionLayout.REPLY_AND_MARK_READ
    }

    internal fun quickReplyChoicesForKind(kind: String): Array<CharSequence> = when (kind) {
        "completed" -> arrayOf("继续下一步", "运行测试验证", "总结本次改动")
        "failed" -> arrayOf("分析报错并修复", "重试上一步", "查看日志定位")
        "needs-input" -> arrayOf("按推荐方案继续", "先暂停并说明风险")
        else -> arrayOf("继续执行", "查看当前进度")
    }

    private const val NOTIFICATION_ID_ALERT_SUMMARY = 0x4150_5300

    private const val COLOR_APPROVAL = 0xFFF59E0B.toInt()
    private const val COLOR_FAILED = 0xFFEF4444.toInt()
    private const val COLOR_COMPLETED = 0xFF10B981.toInt()
    private const val COLOR_SYSTEM = 0xFF2563EB.toInt()

    @Volatile
    var isAppForeground: Boolean = false

    @Volatile
    var visibleThreadId: String? = null

    private const val DEDUP_WINDOW_MS = 8_000L
    private const val CONTENT_DEDUP_WINDOW_MS = 120_000L
    private val dedupLock = Any()
    private val recentAlerts = LinkedHashMap<String, Long>(32, 0.75f, true)
    private val recentAlertFingerprints = LinkedHashMap<String, Long>(64, 0.75f, true)

    /**
     * 防止 WebSocket 在线提醒、FCM 离线推送与断网补拉（/api/push/missed）在同一事件上重复弹窗：
     * - 同 (threadId, kind) 在 8 秒短窗内直接拦截；
     * - 若携带非空正文/requestId，同一内容指纹在 120 秒长窗内去重，彻底规避手机/宿主机时钟偏差或 FCM 延迟导致的二次弹窗。
     */
    internal fun shouldSuppressDuplicate(
        threadId: String,
        kind: String,
        nowMs: Long = System.currentTimeMillis(),
        fingerprint: String? = null,
    ): Boolean {
        if (kind == "test") return false
        val key = "$threadId|$kind"
        val fpKey = fingerprint?.trim()?.takeIf { it.isNotEmpty() }?.let { "$key|${it.hashCode()}" }
        synchronized(dedupLock) {
            val prev = recentAlerts[key]
            if (prev != null && nowMs - prev in 0..DEDUP_WINDOW_MS) {
                return true
            }
            if (fpKey != null) {
                val prevFp = recentAlertFingerprints[fpKey]
                if (prevFp != null && nowMs - prevFp in 0..CONTENT_DEDUP_WINDOW_MS) {
                    return true
                }
                recentAlertFingerprints[fpKey] = nowMs
                if (recentAlertFingerprints.size > 128) {
                    val it = recentAlertFingerprints.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }
            recentAlerts[key] = nowMs
            if (recentAlerts.size > 64) {
                val it = recentAlerts.entries.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            return false
        }
    }

    internal fun clearDedupForTest() {
        synchronized(dedupLock) {
            recentAlerts.clear()
            recentAlertFingerprints.clear()
        }
    }

    internal fun channelIdForKind(kind: String): String = when (kind) {
        "needs-input" -> CHANNEL_ALERT_APPROVAL
        "failed" -> CHANNEL_ALERT_FAILED
        "test" -> CHANNEL_ALERT_SYSTEM
        else -> CHANNEL_ALERT_COMPLETED
    }

    internal fun subTextForKind(kind: String): String = when (kind) {
        "needs-input" -> "等待确认"
        "failed" -> "执行异常"
        "test" -> "FCM 测试"
        else -> "任务完成"
    }

    /** 按最高紧急度动态选择分组摘要所属渠道，避免某低优渠道被关闭后连带隐藏整个摘要。 */
    internal fun pickSummaryChannelId(kinds: Collection<String>): String = when {
        kinds.any { it == "needs-input" } -> CHANNEL_ALERT_APPROVAL
        kinds.any { it == "failed" } -> CHANNEL_ALERT_FAILED
        kinds.any { it == "completed" } -> CHANNEL_ALERT_COMPLETED
        else -> CHANNEL_ALERT_SYSTEM
    }

    /** 生成符合 Android 规范的简洁摘要标题与副文本（不重复系统头已展示的应用名）。 */
    internal fun buildGroupSummaryHeadline(kinds: Collection<String>): Pair<String, String> {
        val total = kinds.size
        val approval = kinds.count { it == "needs-input" }
        val failed = kinds.count { it == "failed" }
        val completed = kinds.count { it == "completed" }
        return when {
            approval > 0 && failed > 0 ->
                "${approval} 项待审批 · ${failed} 项异常" to "共 $total 条会话提醒"
            approval > 0 && completed > 0 ->
                "${approval} 项待审批 · ${completed} 条已完成" to "共 $total 条会话提醒"
            approval > 0 ->
                "${approval} 项待审批" to "$total 个会话待处理"
            failed > 0 && completed > 0 ->
                "${failed} 项执行异常 · ${completed} 条已完成" to "共 $total 条会话提醒"
            failed > 0 ->
                "${failed} 项执行异常" to "$total 个会话待查看"
            else ->
                "$total 条会话提醒" to "$total 个会话待查看"
        }
    }

    /** 将系统渠道的当前实际重要性映射为可读状态标签与是否被系统屏蔽。 */
    internal fun formatChannelStatus(importance: Int, hasSound: Boolean): Pair<String, Boolean> = when (importance) {
        NotificationManager.IMPORTANCE_NONE -> "已关闭" to true
        NotificationManager.IMPORTANCE_MIN -> "折叠" to false
        NotificationManager.IMPORTANCE_LOW -> "静音" to false
        NotificationManager.IMPORTANCE_DEFAULT -> (if (hasSound) "提醒" else "静默") to false
        NotificationManager.IMPORTANCE_HIGH -> (if (hasSound) "横幅" else "静默横幅") to false
        else -> "默认" to false
    }

    /** 排序键：审批 > 异常 > 完成 > 测试，同优先级按时间倒序（最新在前）。 */
    internal fun buildAlertSortKey(kind: String, nowMs: Long = System.currentTimeMillis()): String {
        val rank = when (kind) {
            "needs-input" -> 0
            "failed" -> 1
            "completed" -> 2
            else -> 3
        }
        val invertedTs = (9_999_999_999_999L - nowMs.coerceIn(0L, 9_999_999_999_999L))
            .toString()
            .padStart(13, '0')
        return "${rank}_$invertedTs"
    }

    internal fun alertNotificationId(threadId: String): Int {
        val raw = threadId.hashCode()
        return if (raw == NOTIFICATION_ID_ALERT_SUMMARY || raw == 0) raw xor 0x5A5A else raw
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannelGroups(manager: NotificationManager) {
        manager.createNotificationChannelGroups(
            listOf(
                NotificationChannelGroup(CHANNEL_GROUP_ALERTS, "智能体提醒"),
                NotificationChannelGroup(CHANNEL_GROUP_REALTIME, "实时状态与后台保活"),
            ),
        )
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannelGroups(manager)

        // 清理早期合并单渠道，避免系统设置里出现重复项
        if (manager.getNotificationChannel(LEGACY_CHANNEL_ALERTS) != null) {
            runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ALERTS) }
        }

        // 组 1：智能体提醒（细分 4 渠道，支持各自独立定制横幅/铃声/免打扰）
        createOrAssignChannel(
            manager = manager,
            id = CHANNEL_ALERT_APPROVAL,
            name = "等待审批与确认",
            importance = NotificationManager.IMPORTANCE_HIGH,
            groupId = CHANNEL_GROUP_ALERTS,
            description = "当智能体需要你批准命令或输入决策时优先横幅提醒",
            showBadge = true,
            vibration = true,
            silent = false,
        )
        createOrAssignChannel(
            manager = manager,
            id = CHANNEL_ALERT_FAILED,
            name = "执行异常与报错",
            importance = NotificationManager.IMPORTANCE_HIGH,
            groupId = CHANNEL_GROUP_ALERTS,
            description = "当会话遇到异常中断或工具失败时及时提醒",
            showBadge = true,
            vibration = true,
            silent = false,
        )
        createOrAssignChannel(
            manager = manager,
            id = CHANNEL_ALERT_COMPLETED,
            name = "任务完成提醒",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            groupId = CHANNEL_GROUP_ALERTS,
            description = "当智能体完成当前轮次回复时提醒查看结果",
            showBadge = true,
            vibration = false,
            silent = false,
        )
        createOrAssignChannel(
            manager = manager,
            id = CHANNEL_ALERT_SYSTEM,
            name = "测试与系统通知",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            groupId = CHANNEL_GROUP_ALERTS,
            description = "FCM 推送连通性测试及其他系统消息",
            showBadge = false,
            vibration = false,
            silent = false,
        )

        // 组 2：实时状态与后台保活
        createOrAssignChannel(
            manager = manager,
            id = CHANNEL_CONNECTION,
            name = "后台长连接保活",
            importance = NotificationManager.IMPORTANCE_MIN,
            groupId = CHANNEL_GROUP_REALTIME,
            description = "维持与电脑端守护进程的长连接，默认静默折叠",
            showBadge = false,
            vibration = false,
            silent = true,
        )
    }

    /** 查询某个渠道在系统里的当前生效状态，供设置页实时展示提醒级别与屏蔽告警。 */
    fun readChannelStatus(context: Context, channelId: String): Pair<String, Boolean> {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return "默认" to false
        val ch = manager.getNotificationChannel(channelId) ?: return "未创建" to false
        val groupBlocked = ch.group?.let { gid ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.getNotificationChannelGroup(gid)?.isBlocked == true
            } else {
                false
            }
        } ?: false
        if (groupBlocked) return "组已关" to true
        return formatChannelStatus(ch.importance, ch.sound != null)
    }

    private fun createOrAssignChannel(
        manager: NotificationManager,
        id: String,
        name: String,
        importance: Int,
        groupId: String,
        description: String,
        showBadge: Boolean,
        vibration: Boolean,
        silent: Boolean,
    ) {
        val existing = manager.getNotificationChannel(id)
        if (existing != null) {
            // 仅同步渠道名称、说明与所属分组，绝不覆写用户在系统里自定义的静音/铃声偏好
            val updated = NotificationChannel(id, name, existing.importance).apply {
                this.description = description
                this.group = groupId
            }
            manager.createNotificationChannel(updated)
            return
        }
        val channel = NotificationChannel(id, name, importance).apply {
            this.description = description
            this.group = groupId
            setShowBadge(showBadge)
            enableVibration(vibration)
            if (silent) setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun postAgentAlert(
        context: Context,
        alert: SettledAlertEvent,
        notifyOnComplete: Boolean = true,
        notifyOnError: Boolean = true,
        notifyOnApproval: Boolean = true,
        notifySound: Boolean = true,
        notifyVibration: Boolean = true,
        showDetails: Boolean = true,
    ) {
        if (!hasNotificationPermission(context)) return
        val isTest = alert.kind == "test"
        if (!isTest && isAppForeground && visibleThreadId == alert.threadId) return
        if (alert.kind == "completed" && !notifyOnComplete) return
        if (alert.kind == "failed" && !notifyOnError) return
        if (alert.kind == "needs-input" && !notifyOnApproval) return
        val dedupFingerprint = alert.requestId?.takeIf { it.isNotBlank() }
            ?: "${alert.title}|${alert.body.take(120)}"
        if (shouldSuppressDuplicate(alert.threadId, alert.kind, fingerprint = dedupFingerprint)) return

        ensureChannels(context)
        val channelId = channelIdForKind(alert.kind)
        val subText = subTextForKind(alert.kind)
        val accentColor = when (alert.kind) {
            "needs-input" -> COLOR_APPROVAL
            "failed" -> COLOR_FAILED
            "test" -> COLOR_SYSTEM
            else -> COLOR_COMPLETED
        }
        val category = when (alert.kind) {
            "needs-input" -> NotificationCompat.CATEGORY_REMINDER
            "failed" -> NotificationCompat.CATEGORY_ERROR
            else -> NotificationCompat.CATEGORY_MESSAGE
        }
        val priority = when (alert.kind) {
            "needs-input", "failed" -> NotificationCompat.PRIORITY_HIGH
            else -> NotificationCompat.PRIORITY_DEFAULT
        }

        val deepLinkIntent = if (isTest) {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        } else {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("keycode://threads/${Uri.encode(alert.threadId)}"),
                context,
                MainActivity::class.java,
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        val notifId = alertNotificationId(alert.threadId)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val deleteIntent = PendingIntent.getBroadcast(
            context,
            notifId xor 0x1A2B,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_ALERT_DISMISSED
                putExtra(EXTRA_THREAD_ID, alert.threadId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accentColor)
            .setContentTitle(subText)
            .setContentText("有 1 条新动态，解锁查看详情")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val nowMs = System.currentTimeMillis()
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accentColor)
            .setSubText(subText)
            .setContentTitle(alert.title.ifBlank { "会话提醒" })
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setCategory(category)
            .setPriority(priority)
            .setWhen(nowMs)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setSilent(!notifySound)
            .setVisibility(if (showDetails) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setGroup(GROUP_ALERTS)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSortKey(buildAlertSortKey(alert.kind, nowMs))
            .addExtras(Bundle().apply { putString(EXTRA_ALERT_KIND, alert.kind) })
            .setContentIntent(pendingIntent)
            .setDeleteIntent(deleteIntent)

        if (!notifyVibration) {
            builder.setVibrate(longArrayOf(0))
        }

        // 非测试会话提醒挂载直达操作（P4-3 通知栏直批与快捷追问）：
        // - confirm 类待审批：直接提供「批准 / 拒绝 / 追问」三联直达（离线 FCM 唤醒也可一键处理）
        // - input/editor/select 类待决策：提供「回复决策（直接回填 pendingRequest）/ 取消」
        // - 完成/异常提醒：提供「追问（含系统快捷回复胶囊）+ 已读」
        val actionLayout = resolveAlertActionLayout(
            kind = alert.kind,
            threadId = alert.threadId,
            requestId = alert.requestId,
            requestMethod = alert.requestMethod,
        )
        val reqId = alert.requestId?.trim()?.takeIf { it.isNotEmpty() }
        when (actionLayout) {
            AlertActionLayout.APPROVE_DENY_AND_REPLY -> {
                if (reqId != null) {
                    builder.addAction(buildApprovalAction(context, alert.threadId, reqId, notifId, approve = true))
                    builder.addAction(buildApprovalAction(context, alert.threadId, reqId, notifId, approve = false))
                }
                builder.addAction(buildAlertQuickReplyAction(context, alert.threadId, notifId, alert.kind))
            }
            AlertActionLayout.INPUT_AND_CANCEL -> {
                if (reqId != null) {
                    builder.addAction(buildRespondInputAction(context, alert.threadId, reqId, notifId))
                    builder.addAction(
                        buildApprovalAction(
                            context = context,
                            threadId = alert.threadId,
                            requestId = reqId,
                            notifId = notifId,
                            approve = false,
                            customLabel = "取消",
                        ),
                    )
                }
            }
            AlertActionLayout.REPLY_AND_MARK_READ -> {
                builder.addAction(buildAlertQuickReplyAction(context, alert.threadId, notifId, alert.kind))
                builder.addAction(buildMarkReadAction(context, alert.threadId, notifId))
            }
            AlertActionLayout.NONE -> Unit
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching {
            val compat = NotificationManagerCompat.from(context)
            compat.notify(notifId, builder.build())
            syncAlertGroupSummary(context)
        }
    }

    private fun buildAlertQuickReplyAction(
        context: Context,
        threadId: String,
        notifId: Int,
        kind: String = "completed",
    ): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_ALERT_REPLY_TEXT)
            .setLabel(if (kind == "needs-input") "发送追问或补充说明…" else "追问或回复此会话…")
            .setChoices(quickReplyChoicesForKind(kind))
            .build()
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_ALERT_QUICK_REPLY
            putExtra(EXTRA_THREAD_ID, threadId)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context, notifId xor 0x3C4D, intent, flags)
        return NotificationCompat.Action.Builder(0, "追问", pi)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAuthenticationRequired(true)
            .build()
    }

    private fun buildRespondInputAction(
        context: Context,
        threadId: String,
        requestId: String,
        notifId: Int,
    ): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(KEY_ALERT_REPLY_TEXT)
            .setLabel("输入你的决策或回答…")
            .build()
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_ALERT_RESPOND_INPUT
            putExtra(EXTRA_THREAD_ID, threadId)
            putExtra(EXTRA_REQUEST_ID, requestId)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(context, notifId xor 0x6B8C, intent, flags)
        return NotificationCompat.Action.Builder(0, "回复决策", pi)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAuthenticationRequired(true)
            .build()
    }

    private fun buildApprovalAction(
        context: Context,
        threadId: String,
        requestId: String,
        notifId: Int,
        approve: Boolean,
        customLabel: String? = null,
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = if (approve) FluidCloudLiveUpdates.ACTION_APPROVE_REQUEST else FluidCloudLiveUpdates.ACTION_DENY_REQUEST
            putExtra(FluidCloudLiveUpdates.EXTRA_THREAD_ID, threadId)
            putExtra(FluidCloudLiveUpdates.EXTRA_REQUEST_ID, requestId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            notifId xor (if (approve) 0x7A11 else 0x7A22),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, customLabel ?: if (approve) "批准" else "拒绝", pi)
            .setAuthenticationRequired(true)
            .setShowsUserInterface(false)
            .build()
    }

    /**
     * P4-3 通知栏直批 / 追问执行后的静默回执或失败提示：
     * - 成功：原地静默更新为回执卡片并在 4 秒后自动收起，立即结束内联回复转圈；
     * - 失败：保留卡片并提示原因，点击直达对应会话处理，杜绝静默吞错。
     */
    fun postActionFeedback(
        context: Context,
        threadId: String,
        title: String,
        body: String,
        success: Boolean,
    ) {
        if (threadId.isBlank() || !hasNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = alertNotificationId(threadId)
        val channelId = if (success) CHANNEL_ALERT_COMPLETED else CHANNEL_ALERT_FAILED
        val accent = if (success) COLOR_COMPLETED else COLOR_FAILED
        val deepLinkIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("keycode://threads/${Uri.encode(threadId)}"),
            context,
            MainActivity::class.java,
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notifId xor 0x2F10,
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accent)
            .setSubText(if (success) "操作已送达" else "操作失败")
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSilent(success)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setGroup(GROUP_ALERTS)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(pi)
        if (success) {
            builder.setTimeoutAfter(4_000L)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
            syncAlertGroupSummary(context)
        }
    }

    private fun buildMarkReadAction(
        context: Context,
        threadId: String,
        notifId: Int,
    ): NotificationCompat.Action {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_ALERT_MARK_READ
            putExtra(EXTRA_THREAD_ID, threadId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            notifId xor 0x5E6F,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, "已读", pi)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    /** 进入某会话或点击「已读」后自动消掉对应提醒卡片，并同步更新或撤掉聚合摘要。 */
    fun cancelThreadAlert(context: Context, threadId: String) {
        if (threadId.isBlank()) return
        runCatching {
            NotificationManagerCompat.from(context).cancel(alertNotificationId(threadId))
            syncAlertGroupSummary(context)
        }
    }

    /** 用户在通知栏手势划掉单条提醒时同步刷新/撤销聚合摘要，避免残留过期条数。 */
    fun onAlertDismissed(context: Context) {
        runCatching { syncAlertGroupSummary(context) }
    }

    /** 通知栏存在 ≥ 2 条提醒时展示静默 InboxStyle 折叠摘要，≤ 1 条时自动撤销。 */
    private fun syncAlertGroupSummary(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val activeAlerts = manager.activeNotifications.filter { sbn ->
            sbn.id != NOTIFICATION_ID_ALERT_SUMMARY &&
                sbn.notification.group == GROUP_ALERTS &&
                (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
        }
        if (activeAlerts.size < 2) {
            manager.cancel(NOTIFICATION_ID_ALERT_SUMMARY)
            return
        }

        val sorted = activeAlerts.sortedBy { it.notification.sortKey ?: "" }
        val kinds = sorted.map { sbn ->
            sbn.notification.extras.getString(EXTRA_ALERT_KIND) ?: inferKindFromChannel(sbn.notification.channelId)
        }
        val (headline, summarySubText) = buildGroupSummaryHeadline(kinds)

        val preferredChannel = pickSummaryChannelId(kinds)
        val summaryChannel = if (manager.getNotificationChannel(preferredChannel)?.importance != NotificationManager.IMPORTANCE_NONE) {
            preferredChannel
        } else {
            sorted.firstOrNull { sbn ->
                val cid = sbn.notification.channelId
                cid != null && manager.getNotificationChannel(cid)?.importance != NotificationManager.IMPORTANCE_NONE
            }?.notification?.channelId ?: preferredChannel
        }

        val summaryAccent = when {
            kinds.any { it == "needs-input" } -> COLOR_APPROVAL
            kinds.any { it == "failed" } -> COLOR_FAILED
            else -> COLOR_SYSTEM
        }

        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle(headline)
            .setSummaryText(summarySubText)
        sorted.take(6).forEach { sbn ->
            val extras = sbn.notification.extras
            val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() } ?: "会话"
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val header = if (sub != null) "[$sub] $title" else title
            val line = SpannableStringBuilder().apply {
                append(header)
                setSpan(StyleSpan(Typeface.BOLD), 0, header.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (text.isNotBlank()) {
                    append("  ")
                    append(text.take(64))
                }
            }
            inbox.addLine(line)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_ALERT_SUMMARY,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val publicSummary = NotificationCompat.Builder(context, summaryChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(summaryAccent)
            .setContentTitle(headline)
            .setContentText(summarySubText)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val summary = NotificationCompat.Builder(context, summaryChannel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(summaryAccent)
            .setContentTitle(headline)
            .setContentText(summarySubText)
            .setSubText(summarySubText)
            .setNumber(activeAlerts.size)
            .setStyle(inbox)
            .setGroup(GROUP_ALERTS)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicSummary)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_ALERT_SUMMARY, summary)
    }

    private fun inferKindFromChannel(channelId: String?): String = when (channelId) {
        CHANNEL_ALERT_APPROVAL -> "needs-input"
        CHANNEL_ALERT_FAILED -> "failed"
        CHANNEL_ALERT_SYSTEM -> "test"
        else -> "completed"
    }
}
