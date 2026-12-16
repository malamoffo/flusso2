package com.flusso.app.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flusso.app.MainActivity
import com.flusso.app.R
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.data.repository.RssRepository
import com.flusso.app.ui.model.RedditSort
import com.flusso.app.util.FlussoLogger
import java.util.UUID
import java.util.concurrent.TimeUnit

class BackgroundSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = FlussoDatabase.getInstance(applicationContext)
        val settings = db.settingsDao().getSettings()
        val articleRetention = settings?.articleRetentionDays ?: 3
        val redditRetention = settings?.redditRetentionDays ?: 3

        return try {
            val preUnreadArticles = db.articleDao().getAll().count { !it.isRead }

            val rssRepo = RssRepository(db)
            rssRepo.refreshAllFeeds(retentionDays = articleRetention)

            val redditRepo = RedditRepository(db)
            redditRepo.refreshAllSubreddits(sort = RedditSort.NEW, retentionDays = redditRetention)

            val postUnreadArticles = db.articleDao().getAll().count { !it.isRead }
            val newArticlesCount = (postUnreadArticles - preUnreadArticles).coerceAtLeast(0)

            db.refreshLogDao().insertAll(
                listOf(
                    RefreshLogEntity(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        status = "success",
                        message = "Background sync completed ($newArticlesCount new articles)"
                    )
                )
            )
            FlussoLogger.info("WorkManager", "Background sync OK: $newArticlesCount new articles")

            if (newArticlesCount > 0) {
                sendNotification(applicationContext, newArticlesCount)
            }
            Result.success()
        } catch (e: Exception) {
            FlussoLogger.error("WorkManager", "Background sync failed: ${e.message}")
            db.refreshLogDao().insertAll(
                listOf(
                    RefreshLogEntity(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        status = "error",
                        message = e.message ?: "Background sync error"
                    )
                )
            )
            Result.retry()
        }
    }

    private fun sendNotification(context: Context, count: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Aggiornamenti Feed",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifiche per nuovi articoli e post su flusso2"
            }
            manager.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val message = if (count == 1) {
            "C'è 1 nuovo contenuto disponibile!"
        } else {
            "Ci sono $count nuovi contenuti disponibili!"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_flusso)
            .setContentTitle("Nuovi aggiornamenti su flusso2")
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(1001, notification)
    }

    companion object {
        private const val CHANNEL_ID = "flusso2_feed_updates"
    }
}

object BackgroundSyncScheduler {
    private const val WORK_NAME = "flusso2_periodic_sync"

    fun schedule(context: Context, intervalMinutes: Int) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (intervalMinutes <= 0) {
            wm.cancelUniqueWork(WORK_NAME)
            FlussoLogger.info("WorkManager", "Background sync disabled")
            return
        }

        val effectiveMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<BackgroundSyncWorker>(
            effectiveMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        wm.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        FlussoLogger.info("WorkManager", "Background sync scheduled every $effectiveMinutes minutes")
    }
}
