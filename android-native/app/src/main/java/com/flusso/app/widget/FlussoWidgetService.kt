package com.flusso.app.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.flusso.app.R
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.util.FeedNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class FlussoWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return FlussoWidgetRemoteViewsFactory(applicationContext)
    }
}

internal data class WidgetArticleRow(
    val id: String,
    val stableId: Long,
    val title: String,
    val source: String,
    val timeLabel: String,
    val isUnread: Boolean
)

internal fun stableWidgetItemId(id: String): Long {
    var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
    for (ch in id) {
        hash = hash xor ch.code.toLong()
        hash *= 1099511628211L
    }
    return hash
}

internal suspend fun loadLatestWidgetRows(context: Context): List<WidgetArticleRow> =
    runCatching {
        val db = FlussoDatabase.getInstance(context.applicationContext)
        val feedNames = db.feedDao().getAll().associate { it.id to it.title }
        val latestArticles = db.articleDao().getLatest(20)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
        val dateFormatter = DateTimeFormatter.ofPattern("dd MMM", Locale.ITALIAN)

        latestArticles.map { article ->
            val zdt = Instant.ofEpochMilli(article.pubDate).atZone(zone)
            val label = if (zdt.toLocalDate() == today) {
                timeFormatter.format(zdt)
            } else {
                dateFormatter.format(zdt)
            }
            WidgetArticleRow(
                id = article.id,
                stableId = stableWidgetItemId(article.id),
                title = article.title,
                source = (feedNames[article.feedId] ?: "Feed").uppercase(Locale.ROOT),
                timeLabel = label,
                isUnread = !article.isRead
            )
        }
    }.getOrDefault(emptyList())

internal fun buildWidgetItemRemoteViews(
    context: Context,
    row: WidgetArticleRow
): RemoteViews {
    val fillInIntent = Intent().apply {
        putExtra(FeedNotificationManager.EXTRA_OPEN_ARTICLE_ID, row.id)
    }

    return RemoteViews(context.packageName, R.layout.widget_flusso_item).apply {
        setTextViewText(R.id.widget_item_source, row.source)
        setTextViewText(R.id.widget_item_time, row.timeLabel)
        setTextViewText(R.id.widget_item_title, row.title)
        setViewVisibility(
            R.id.widget_item_unread_dot,
            if (row.isUnread) View.VISIBLE else View.GONE
        )
        setTextColor(
            R.id.widget_item_title,
            if (row.isUnread) 0xFFF9FAFB.toInt() else 0xFF9CA3AF.toInt()
        )
        setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)
    }
}

private class FlussoWidgetRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private val items = mutableListOf<WidgetArticleRow>()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val loaded = runBlocking(Dispatchers.IO) {
            loadLatestWidgetRows(context)
        }
        items.clear()
        items.addAll(loaded)
    }

    override fun onDestroy() {
        items.clear()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews? {
        val row = items.getOrNull(position) ?: return null
        return buildWidgetItemRemoteViews(context, row)
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        items.getOrNull(position)?.stableId ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
