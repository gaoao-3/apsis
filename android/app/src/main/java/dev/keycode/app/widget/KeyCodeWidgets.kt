package dev.keycode.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import dev.keycode.app.service.NotificationActionReceiver
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class WidgetSessionItem(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val waiting: Boolean = false,
    val running: Boolean = false,
    val pendingRequestId: String? = null,
    val pendingRequestMethod: String? = null,
    val pendingRequestTitle: String? = null,
)

@Serializable
data class WidgetSessionsSnapshot(
    val hostname: String = "Apsis",
    val connected: Boolean = true,
    val waitingCount: Int = 0,
    val runningCount: Int = 0,
    val updatedAtLabel: String = "",
    val statusBanner: String? = null,
    val topSessions: List<WidgetSessionItem> = emptyList(),
)

@Serializable
data class WidgetQuotaEntry(
    val name: String = "",
    val detail: String = "",
    val percentText: String = "",
)

@Serializable
data class WidgetQuotaSnapshot(
    val hostname: String = "Apsis",
    val connected: Boolean = true,
    val updatedAt: String = "",
    val entries: List<WidgetQuotaEntry> = emptyList(),
)

/** 纯函数格式化工具，便于 JVM 单元测试覆盖 LCD 桌面小组件逻辑。 */
internal object WidgetFormatter {
    fun pickTopConfirmApproval(sessions: List<WidgetSessionItem>): WidgetSessionItem? {
        return sessions.firstOrNull { item ->
            val reqId = item.pendingRequestId?.trim()
            if (reqId.isNullOrEmpty() || item.id.isBlank()) return@firstOrNull false
            val method = item.pendingRequestMethod?.trim()?.lowercase().orEmpty()
            method.isEmpty() || method == "confirm"
        }
    }

    fun formatStatusCounts(waitingCount: Int, runningCount: Int, connected: Boolean): String {
        if (!connected && waitingCount == 0 && runningCount == 0) {
            return "OFFLINE · 点击重连"
        }
        return when {
            waitingCount > 0 && runningCount > 0 -> "$waitingCount 待批 · $runningCount 运行"
            waitingCount > 0 -> "$waitingCount 项待审批"
            runningCount > 0 -> "$runningCount 个运行中"
            else -> "READY · 空闲"
        }
    }

    fun formatSessionPrefix(item: WidgetSessionItem): String = when {
        item.waiting -> "⚠ "
        item.running -> "▶ "
        else -> "○ "
    }

    fun formatApprovalHeadline(item: WidgetSessionItem): String {
        val label = item.pendingRequestTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: item.title.trim().takeIf { it.isNotEmpty() }
            ?: "待确认操作"
        return "⚠ $label"
    }

    fun formatSyncFooter(updatedAtLabel: String, defaultHint: String): String {
        val clean = updatedAtLabel.trim()
        return if (clean.isNotEmpty()) "SYNC $clean · $defaultHint" else "APSIS LCD · $defaultHint"
    }

    fun formatClockLabel(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("HH:mm", Locale.US).format(Date(nowMs))
    }

    /** 4×2 紧凑高度 (<210dp) 展示 2 行大字主配额，拉高至 4×3 (>=210dp) 自动展开第 3 行。 */
    fun resolveQuotaRowCount(minHeightDp: Int): Int = if (minHeightDp >= 210) 3 else 2

    /** 4×2 下出现待审批条时自动收紧至 2 条会话防裁切；4×3 (>=210dp) 或无审批条时完整展示 3 条。 */
    fun resolveSessionRowCount(minHeightDp: Int, hasApprovalBar: Boolean): Int =
        if (minHeightDp >= 210 || !hasApprovalBar) 3 else 2
}

object WidgetSnapshotStore {
    const val ACTION_WIDGET_REFRESH = "dev.keycode.app.widget.ACTION_REFRESH"
    const val ACTION_WIDGET_APPROVE = "dev.keycode.app.widget.ACTION_APPROVE"
    const val ACTION_WIDGET_DENY = "dev.keycode.app.widget.ACTION_DENY"
    const val EXTRA_WIDGET_THREAD_ID = "extra_widget_thread_id"
    const val EXTRA_WIDGET_REQUEST_ID = "extra_widget_request_id"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun sessionsFile(context: Context) = File(context.filesDir, "widget_sessions_snapshot.json")
    private fun quotaFile(context: Context) = File(context.filesDir, "widget_quota_snapshot.json")

    fun saveSessions(context: Context, snapshot: WidgetSessionsSnapshot) {
        runCatching { sessionsFile(context).writeText(json.encodeToString(snapshot)) }
        refreshSessionsWidgets(context)
    }

    fun readSessions(context: Context): WidgetSessionsSnapshot = runCatching {
        val f = sessionsFile(context)
        if (f.exists()) json.decodeFromString<WidgetSessionsSnapshot>(f.readText()) else WidgetSessionsSnapshot()
    }.getOrDefault(WidgetSessionsSnapshot())

    fun setTransientBanner(context: Context, banner: String?) {
        val current = readSessions(context)
        saveSessions(context, current.copy(statusBanner = banner))
    }

    fun saveQuota(context: Context, snapshot: WidgetQuotaSnapshot) {
        runCatching { quotaFile(context).writeText(json.encodeToString(snapshot)) }
        refreshQuotaWidgets(context)
    }

    fun readQuota(context: Context): WidgetQuotaSnapshot = runCatching {
        val f = quotaFile(context)
        if (f.exists()) json.decodeFromString<WidgetQuotaSnapshot>(f.readText()) else WidgetQuotaSnapshot()
    }.getOrDefault(WidgetQuotaSnapshot())

    fun refreshSessionsWidgets(context: Context) {
        runCatching {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, SessionsWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snap = readSessions(context)
            ids.forEach { id ->
                val minH = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                mgr.updateAppWidget(id, buildSessionsRemoteViews(context, snap, minH))
            }
        }
    }

    fun refreshQuotaWidgets(context: Context) {
        runCatching {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, QuotaWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snap = readQuota(context)
            ids.forEach { id ->
                val minH = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                mgr.updateAppWidget(id, buildQuotaRemoteViews(context, snap, minH))
            }
        }
    }

    internal fun buildSessionsRemoteViews(
        context: Context,
        snap: WidgetSessionsSnapshot,
        minHeightDp: Int = 0,
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_sessions)
        val openHomePi = PendingIntent.getActivity(
            context,
            1001,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        rv.setOnClickPendingIntent(R.id.widget_sessions_root, openHomePi)

        // + 新会话 深链按钮
        val newSessionPi = PendingIntent.getActivity(
            context,
            1002,
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("apsis://new-session"),
                context,
                MainActivity::class.java,
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        rv.setOnClickPendingIntent(R.id.widget_sessions_new, newSessionPi)

        // ↻ 后台静默刷新按钮（安全派发至非导出 NotificationActionReceiver）
        val refreshPi = PendingIntent.getBroadcast(
            context,
            1003,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_WIDGET_REFRESH
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        rv.setOnClickPendingIntent(R.id.widget_sessions_refresh, refreshPi)

        // 顶部状态 LED 与宿主机名
        val ledColorRes = when {
            snap.waitingCount > 0 -> R.color.widget_status_waiting
            snap.runningCount > 0 -> R.color.widget_status_running
            snap.connected -> R.color.widget_status_online
            else -> R.color.widget_status_offline
        }
        rv.setTextColor(R.id.widget_sessions_led, ContextCompat.getColor(context, ledColorRes))
        rv.setTextViewText(R.id.widget_sessions_title, "APSIS · ${snap.hostname.ifBlank { "宿主机" }}")
        rv.setTextViewText(
            R.id.widget_sessions_counts,
            WidgetFormatter.formatStatusCounts(snap.waitingCount, snap.runningCount, snap.connected),
        )
        rv.setTextViewText(
            R.id.widget_sessions_footer,
            WidgetFormatter.formatSyncFooter(snap.updatedAtLabel, "点击会话直达"),
        )

        // P4-3 桌面内联审批条（仅当存在 confirm 类待审批时展示）
        val topApproval = WidgetFormatter.pickTopConfirmApproval(snap.topSessions)
        if (topApproval != null && !topApproval.pendingRequestId.isNullOrBlank()) {
            rv.setViewVisibility(R.id.widget_approval_bar, View.VISIBLE)
            rv.setTextViewText(R.id.widget_approval_text, WidgetFormatter.formatApprovalHeadline(topApproval))

            val approvePi = PendingIntent.getBroadcast(
                context,
                1201,
                Intent(context, NotificationActionReceiver::class.java).apply {
                    action = ACTION_WIDGET_APPROVE
                    putExtra(EXTRA_WIDGET_THREAD_ID, topApproval.id)
                    putExtra(EXTRA_WIDGET_REQUEST_ID, topApproval.pendingRequestId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val denyPi = PendingIntent.getBroadcast(
                context,
                1202,
                Intent(context, NotificationActionReceiver::class.java).apply {
                    action = ACTION_WIDGET_DENY
                    putExtra(EXTRA_WIDGET_THREAD_ID, topApproval.id)
                    putExtra(EXTRA_WIDGET_REQUEST_ID, topApproval.pendingRequestId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            rv.setOnClickPendingIntent(R.id.widget_approval_approve, approvePi)
            rv.setOnClickPendingIntent(R.id.widget_approval_deny, denyPi)
        } else {
            rv.setViewVisibility(R.id.widget_approval_bar, View.GONE)
        }

        // 操作回执 / 同步状态横幅
        val banner = snap.statusBanner?.trim().orEmpty()
        if (banner.isNotEmpty()) {
            rv.setViewVisibility(R.id.widget_sessions_banner, View.VISIBLE)
            rv.setTextViewText(R.id.widget_sessions_banner, banner)
        } else {
            rv.setViewVisibility(R.id.widget_sessions_banner, View.GONE)
        }

        val rowIds = listOf(
            Triple(R.id.widget_session_row_1, R.id.widget_session_title_1, R.id.widget_session_sub_1),
            Triple(R.id.widget_session_row_2, R.id.widget_session_title_2, R.id.widget_session_sub_2),
            Triple(R.id.widget_session_row_3, R.id.widget_session_title_3, R.id.widget_session_sub_3),
        )
        // 根据小组件当前高度（4×2 vs 4×3）与审批条状态动态分配行数，防底部挤压裁切
        val maxVisibleRows = WidgetFormatter.resolveSessionRowCount(minHeightDp, hasApprovalBar = topApproval != null)
        if (snap.topSessions.isEmpty()) {
            rv.setViewVisibility(R.id.widget_sessions_empty, View.VISIBLE)
            rowIds.forEach { (rowId, _, _) -> rv.setViewVisibility(rowId, View.GONE) }
        } else {
            rv.setViewVisibility(R.id.widget_sessions_empty, View.GONE)
            rowIds.forEachIndexed { idx, (rowId, titleId, subId) ->
                val item = if (idx < maxVisibleRows) snap.topSessions.getOrNull(idx) else null
                if (item == null) {
                    rv.setViewVisibility(rowId, View.GONE)
                } else {
                    rv.setViewVisibility(rowId, View.VISIBLE)
                    rv.setTextViewText(titleId, "${WidgetFormatter.formatSessionPrefix(item)}${item.title}")
                    rv.setTextViewText(subId, item.subtitle)
                    if (item.id.isNotBlank()) {
                        val threadPi = PendingIntent.getActivity(
                            context,
                            1100 + idx,
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("apsis://threads/${Uri.encode(item.id)}"),
                                context,
                                MainActivity::class.java,
                            ).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        rv.setOnClickPendingIntent(rowId, threadPi)
                    }
                }
            }
        }
        return rv
    }

    internal fun buildQuotaRemoteViews(
        context: Context,
        snap: WidgetQuotaSnapshot,
        minHeightDp: Int = 0,
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_quota)
        val openHomePi = PendingIntent.getActivity(
            context,
            2001,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        rv.setOnClickPendingIntent(R.id.widget_quota_root, openHomePi)

        val refreshPi = PendingIntent.getBroadcast(
            context,
            2002,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_WIDGET_REFRESH
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        rv.setOnClickPendingIntent(R.id.widget_quota_refresh, refreshPi)

        val ledColorRes = if (snap.connected) R.color.widget_status_online else R.color.widget_status_offline
        rv.setTextColor(R.id.widget_quota_led, ContextCompat.getColor(context, ledColorRes))
        rv.setTextViewText(R.id.widget_quota_title, "APSIS · 配额看板")
        rv.setTextViewText(R.id.widget_quota_host, snap.hostname.ifBlank { "宿主机" })
        rv.setTextViewText(
            R.id.widget_quota_footer,
            WidgetFormatter.formatSyncFooter(snap.updatedAt, "配额与 Token 用量"),
        )

        val rows = listOf(
            Triple(R.id.widget_quota_row_1, R.id.widget_quota_name_1, R.id.widget_quota_pct_1),
            Triple(R.id.widget_quota_row_2, R.id.widget_quota_name_2, R.id.widget_quota_pct_2),
            Triple(R.id.widget_quota_row_3, R.id.widget_quota_name_3, R.id.widget_quota_pct_3),
        )
        val detailIds = listOf(R.id.widget_quota_detail_1, R.id.widget_quota_detail_2, R.id.widget_quota_detail_3)

        val maxQuotaRows = WidgetFormatter.resolveQuotaRowCount(minHeightDp)
        if (snap.entries.isEmpty()) {
            rv.setViewVisibility(R.id.widget_quota_empty, View.VISIBLE)
            rows.forEach { (rowId, _, _) -> rv.setViewVisibility(rowId, View.GONE) }
        } else {
            rv.setViewVisibility(R.id.widget_quota_empty, View.GONE)
            rows.forEachIndexed { idx, (rowId, nameId, pctId) ->
                val item = if (idx < maxQuotaRows) snap.entries.getOrNull(idx) else null
                if (item == null) {
                    rv.setViewVisibility(rowId, View.GONE)
                } else {
                    rv.setViewVisibility(rowId, View.VISIBLE)
                    rv.setTextViewText(nameId, item.name)
                    rv.setTextViewText(detailIds[idx], item.detail)
                    rv.setTextViewText(pctId, item.percentText)
                }
            }
        }
        return rv
    }
}

class SessionsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = WidgetSnapshotStore.readSessions(context)
        appWidgetIds.forEach { id ->
            val minH = appWidgetManager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            appWidgetManager.updateAppWidget(id, WidgetSnapshotStore.buildSessionsRemoteViews(context, snap, minH))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val snap = WidgetSnapshotStore.readSessions(context)
        val minH = newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        appWidgetManager.updateAppWidget(appWidgetId, WidgetSnapshotStore.buildSessionsRemoteViews(context, snap, minH))
    }
}

class QuotaWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = WidgetSnapshotStore.readQuota(context)
        appWidgetIds.forEach { id ->
            val minH = appWidgetManager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            appWidgetManager.updateAppWidget(id, WidgetSnapshotStore.buildQuotaRemoteViews(context, snap, minH))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val snap = WidgetSnapshotStore.readQuota(context)
        val minH = newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        appWidgetManager.updateAppWidget(appWidgetId, WidgetSnapshotStore.buildQuotaRemoteViews(context, snap, minH))
    }
}
