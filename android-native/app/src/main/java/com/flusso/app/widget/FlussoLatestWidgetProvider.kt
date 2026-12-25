package com.flusso.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.flusso.app.MainActivity
import com.flusso.app.R
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.data.repository.RssRepository
import com.flusso.app.ui.model.RedditSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FlussoLatestWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val unreadCount = loadUnreadCount(appContext)
                val rows = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    loadLatestWidgetRows(appContext)
                } else {
                    emptyList()
                }
                for (widgetId in appWidgetIds) {
                    updateWidget(appContext, appWidgetManager, widgetId, unreadCount, rows)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    runCatching {
                        val db = FlussoDatabase.getInstance(appContext)
                        RssRepository(db).refreshAllFeeds(retentionDays = 3)
                        RedditRepository(db).refreshAllSubreddits(sort = RedditSort.NEW, retentionDays = 3)
                    }
                    updateAll(appContext)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.flusso.app.widget.ACTION_REFRESH"

        private suspend fun loadUnreadCount(context: Context): Int =
            runCatching {
                FlussoDatabase.getInstance(context.applicationContext)
                    .articleDao()
                    .getLatest(200)
                    .count { !it.isRead }
            }.getOrDefault(0)

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            unreadCount: Int,
            rows: List<WidgetArticleRow>
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_flusso_latest).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val collectionItems = RemoteViews.RemoteCollectionItems.Builder()
                        .setHasStableIds(true)
                        .setViewTypeCount(1)
                        .apply {
                            rows.forEach { row ->
                                addItem(row.stableId, buildWidgetItemRemoteViews(context, row))
                            }
                        }
                        .build()
                    setRemoteAdapter(R.id.widget_articles_list, collectionItems)
                } else {
                    val serviceIntent = Intent(context, FlussoWidgetService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        // Unique URI so Android binds distinct RemoteViewsService data per widget instance
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    @Suppress("DEPRECATION")
                    setRemoteAdapter(R.id.widget_articles_list, serviceIntent)
                }
                setEmptyView(R.id.widget_articles_list, R.id.widget_empty_view)

                if (unreadCount > 0) {
                    setTextViewText(R.id.widget_unread_badge, "$unreadCount nuovi")
                    setViewVisibility(R.id.widget_unread_badge, View.VISIBLE)
                } else {
                    setViewVisibility(R.id.widget_unread_badge, View.GONE)
                }

                // Tapping the widget header opens the app on Inbox
                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_OPEN_SECTION, "inbox")
                }
                val openAppPending = PendingIntent.getActivity(
                    context,
                    appWidgetId * 10 + 1,
                    openAppIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                setOnClickPendingIntent(R.id.widget_header, openAppPending)
                setOnClickPendingIntent(R.id.widget_empty_view, openAppPending)

                // Tapping the refresh button triggers immediate background sync
                val refreshIntent = Intent(context, FlussoLatestWidgetProvider::class.java).apply {
                    action = ACTION_REFRESH
                }
                val refreshPending = PendingIntent.getBroadcast(
                    context,
                    appWidgetId * 10 + 2,
                    refreshIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)

                // Item click template (MUST be FLAG_MUTABLE on API 31+ for fill-in extras to work)
                val itemTemplateIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val itemTemplatePending = PendingIntent.getActivity(
                    context,
                    appWidgetId * 10 + 3,
                    itemTemplateIntent,
                    templateFlags
                )
                setPendingIntentTemplate(R.id.widget_articles_list, itemTemplatePending)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        suspend fun updateAll(context: Context) = withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, FlussoLatestWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return@withContext

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_articles_list)
            }

            val unreadCount = loadUnreadCount(appContext)
            val rows = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                loadLatestWidgetRows(appContext)
            } else {
                emptyList()
            }
            for (id in ids) {
                updateWidget(appContext, manager, id, unreadCount, rows)
            }
        }
    }
}
