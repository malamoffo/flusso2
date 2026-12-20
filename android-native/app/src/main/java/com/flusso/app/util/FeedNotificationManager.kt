package com.flusso.app.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.flusso.app.MainActivity
import com.flusso.app.R
import com.flusso.app.data.model.ArticleEntity

object FeedNotificationManager {
    const val CHANNEL_ID = "flusso2_feed_updates"
    const val NOTIFICATION_ID = 1001
    const val EXTRA_OPEN_ARTICLE_ID = "extra_open_article_id"
    const val EXTRA_OPEN_SECTION = "extra_open_section"

    private const val PREFS_NAME = "flusso2_background_prefs"
    private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
    private const val KEY_ASKED_PERMISSION_ONCE = "asked_notification_permission_once"
    private const val KEY_LAST_SYNC_TIME = "last_background_sync_time"
    private const val KEY_LAST_SYNC_STATUS = "last_background_sync_status"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Aggiornamenti Feed",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifiche quando arrivano nuovi articoli o post su Flusso2"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun hasAskedPermissionOnce(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ASKED_PERMISSION_ONCE, false)

    fun markAskedPermissionOnce(context: Context) {
        prefs(context).edit().putBoolean(KEY_ASKED_PERMISSION_ONCE, true).apply()
    }

    fun recordSyncResult(context: Context, statusMessage: String) {
        prefs(context).edit()
            .putLong(KEY_LAST_SYNC_TIME, System.currentTimeMillis())
            .putString(KEY_LAST_SYNC_STATUS, statusMessage)
            .apply()
    }

    fun getLastSyncTime(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC_TIME, 0L)

    fun getLastSyncStatus(context: Context): String? =
        prefs(context).getString(KEY_LAST_SYNC_STATUS, null)

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showNewContentNotification(
        context: Context,
        newArticles: List<ArticleEntity>,
        newRedditCount: Int
    ): Boolean {
        val total = newArticles.size + newRedditCount
        if (total <= 0) return false
        if (!isEnabled(context) || !hasNotificationPermission(context)) return false

        ensureChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (newArticles.size == 1 && newRedditCount == 0) {
                putExtra(EXTRA_OPEN_ARTICLE_ID, newArticles.first().id)
            } else if (newArticles.isEmpty() && newRedditCount > 0) {
                putExtra(EXTRA_OPEN_SECTION, "reddit")
            } else {
                putExtra(EXTRA_OPEN_SECTION, "inbox")
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = when {
            newArticles.size == 1 && newRedditCount == 0 -> "Nuovo articolo su Flusso2"
            newArticles.isEmpty() && newRedditCount == 1 -> "Nuovo post Reddit su Flusso2"
            newArticles.isEmpty() && newRedditCount > 1 -> "$newRedditCount nuovi post Reddit"
            else -> "$total nuovi contenuti su Flusso2"
        }

        val shortText = when {
            newArticles.isNotEmpty() -> newArticles.first().title
            newRedditCount == 1 -> "C'è 1 nuovo post nei tuoi subreddit."
            else -> "Ci sono $newRedditCount nuovi post nei tuoi subreddit."
        }

        val details = buildList {
            newArticles.take(3).forEach { add("• ${it.title}") }
            if (newArticles.size > 3) {
                add("… e altri ${newArticles.size - 3} articoli")
            }
            if (newRedditCount > 0) {
                add(if (newRedditCount == 1) "• 1 nuovo post Reddit" else "• $newRedditCount nuovi post Reddit")
            }
        }.joinToString("\n")

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_flusso)
            .setColor(0xFF3B82F6.toInt())
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details.ifBlank { shortText }))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setNumber(total)
            .build()

        return runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    fun showTestNotification(context: Context): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_SECTION, "inbox")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID + 1,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_flusso)
            .setColor(0xFF3B82F6.toInt())
            .setContentTitle("Notifiche attive su Flusso2")
            .setContentText("Riceverai un avviso quando arrivano nuovi articoli o post.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        return runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID + 1, notification)
            true
        }.getOrDefault(false)
    }
}
