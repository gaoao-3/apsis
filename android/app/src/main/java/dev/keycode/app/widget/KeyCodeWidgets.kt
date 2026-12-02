package dev.keycode.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import dev.keycode.app.MainActivity
import dev.keycode.app.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class WidgetSessionItem(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val waiting: Boolean = false,
    val running: Boolean = false,
)

@Serializable
data class WidgetSessionsSnapshot(
    val hostname: String = "KeyCode",
    val waitingCount: Int = 0,
    val runningCount: Int = 0,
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
    val hostname: String = "KeyCode",
    val updatedAt: String = "",
    val entries: List<WidgetQuotaEntry> = emptyList(),
)

object WidgetSnapshotStore {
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
            ids.forEach { id -> mgr.updateAppWidget(id, buildSessionsRemoteViews(context, snap)) }
        }
    }

    fun refreshQuotaWidgets(context: Context) {
        runCatching {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, QuotaWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snap = readQuota(context)
            ids.forEach { id -> mgr.updateAppWidget(id, buildQuotaRemoteViews(context, snap)) }
        }
    }

    internal fun buildSessionsRemoteViews(context: Context, snap: WidgetSessionsSnapshot): RemoteViews {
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
        rv.setTextViewText(R.id.widget_sessions_title, "KeyCode · ${snap.hostname.ifBlank { "宿主机" }}")
        val statusSummary = buildString {
            if (snap.waitingCount > 0) append("${snap.waitingCount} 待审批 · ")
            append("${snap.runningCount} 运行中")
        }
        rv.setTextViewText(R.id.widget_sessions_counts, statusSummary)

        val rowIds = listOf(
            Triple(R.id.widget_session_row_1, R.id.widget_session_title_1, R.id.widget_session_sub_1),
            Triple(R.id.widget_session_row_2, R.id.widget_session_title_2, R.id.widget_session_sub_2),
            Triple(R.id.widget_session_row_3, R.id.widget_session_title_3, R.id.widget_session_sub_3),
        )
        if (snap.topSessions.isEmpty()) {
            rv.setViewVisibility(R.id.widget_sessions_empty, View.VISIBLE)
            rowIds.forEach { (rowId, _, _) -> rv.setViewVisibility(rowId, View.GONE) }
        } else {
            rv.setViewVisibility(R.id.widget_sessions_empty, View.GONE)
            rowIds.forEachIndexed { idx, (rowId, titleId, subId) ->
                val item = snap.topSessions.getOrNull(idx)
                if (item == null) {
                    rv.setViewVisibility(rowId, View.GONE)
                } else {
                    rv.setViewVisibility(rowId, View.VISIBLE)
                    val prefix = when {
                        item.waiting -> "⚠ "
                        item.running -> "● "
                        else -> "○ "
                    }
                    rv.setTextViewText(titleId, "$prefix${item.title}")
                    rv.setTextViewText(subId, item.subtitle)
                    if (item.id.isNotBlank()) {
                        val threadPi = PendingIntent.getActivity(
                            context,
                            1100 + idx,
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("keycode://threads/${Uri.encode(item.id)}"),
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

    internal fun buildQuotaRemoteViews(context: Context, snap: WidgetQuotaSnapshot): RemoteViews {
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
        rv.setTextViewText(R.id.widget_quota_title, "KeyCode · 用量与配额")
        rv.setTextViewText(R.id.widget_quota_host, snap.hostname.ifBlank { "宿主机" })

        val rows = listOf(
            Triple(R.id.widget_quota_row_1, R.id.widget_quota_name_1, R.id.widget_quota_pct_1),
            Triple(R.id.widget_quota_row_2, R.id.widget_quota_name_2, R.id.widget_quota_pct_2),
            Triple(R.id.widget_quota_row_3, R.id.widget_quota_name_3, R.id.widget_quota_pct_3),
        )
        val detailIds = listOf(R.id.widget_quota_detail_1, R.id.widget_quota_detail_2, R.id.widget_quota_detail_3)

        if (snap.entries.isEmpty()) {
            rv.setViewVisibility(R.id.widget_quota_empty, View.VISIBLE)
            rows.forEach { (rowId, _, _) -> rv.setViewVisibility(rowId, View.GONE) }
        } else {
            rv.setViewVisibility(R.id.widget_quota_empty, View.GONE)
            rows.forEachIndexed { idx, (rowId, nameId, pctId) ->
                val item = snap.entries.getOrNull(idx)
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
            appWidgetManager.updateAppWidget(id, WidgetSnapshotStore.buildSessionsRemoteViews(context, snap))
        }
    }
}

class QuotaWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = WidgetSnapshotStore.readQuota(context)
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, WidgetSnapshotStore.buildQuotaRemoteViews(context, snap))
        }
    }
}
