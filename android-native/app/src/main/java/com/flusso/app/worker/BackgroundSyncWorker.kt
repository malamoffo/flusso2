package com.flusso.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.data.repository.RssRepository
import com.flusso.app.ui.model.RedditSort
import com.flusso.app.util.FeedNotificationManager
import com.flusso.app.util.FlussoLogger
import com.flusso.app.widget.FlussoLatestWidgetProvider
import java.util.UUID
import java.util.concurrent.TimeUnit

class BackgroundSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = FlussoDatabase.getInstance(applicationContext)
        val articleRetention = 3
        val redditRetention = 3

        return try {
            val preArticleIds = db.articleDao().getAll().mapTo(HashSet()) { it.id }
            val preRedditIds = db.redditPostDao().getAll().mapTo(HashSet()) { it.id }

            val rssRepo = RssRepository(db)
            rssRepo.refreshAllFeeds(retentionDays = articleRetention)

            val redditRepo = RedditRepository(db)
            redditRepo.refreshAllSubreddits(sort = RedditSort.NEW, retentionDays = redditRetention)

            val newArticles = db.articleDao().getAll()
                .filter { !it.isRead && it.id !in preArticleIds }
                .sortedByDescending { it.pubDate }

            val newRedditCount = db.redditPostDao().getAll()
                .count { !it.isRead && it.id !in preRedditIds }

            val summary = "OK: ${newArticles.size} nuovi articoli, $newRedditCount nuovi post Reddit"
            FeedNotificationManager.recordSyncResult(applicationContext, summary)

            db.refreshLogDao().insertAll(
                listOf(
                    RefreshLogEntity(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        status = "success",
                        message = "Background sync: ${newArticles.size} RSS, $newRedditCount Reddit"
                    )
                )
            )
            FlussoLogger.info("WorkManager", summary)

            // Refresh home screen widgets with the latest synced articles
            FlussoLatestWidgetProvider.updateAll(applicationContext)

            if (newArticles.isNotEmpty() || newRedditCount > 0) {
                FeedNotificationManager.showNewContentNotification(
                    context = applicationContext,
                    newArticles = newArticles,
                    newRedditCount = newRedditCount
                )
            }
            Result.success()
        } catch (e: Exception) {
            val errMsg = e.message ?: "Errore sincronizzazione background"
            FeedNotificationManager.recordSyncResult(applicationContext, "Errore: $errMsg")
            FlussoLogger.error("WorkManager", "Background sync failed: $errMsg")
            db.refreshLogDao().insertAll(
                listOf(
                    RefreshLogEntity(
                        id = UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        status = "error",
                        message = errMsg
                    )
                )
            )
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

object BackgroundSyncScheduler {
    private const val WORK_NAME = "flusso2_periodic_sync"
    private const val ONE_TIME_WORK_NAME = "flusso2_immediate_sync"

    fun schedule(
        context: Context,
        intervalMinutes: Int,
        replaceExisting: Boolean = false
    ) {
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
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                15,
                TimeUnit.MINUTES
            )
            .build()

        val policy = if (replaceExisting) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }

        wm.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
        FlussoLogger.info(
            "WorkManager",
            "Background sync scheduled every $effectiveMinutes min (policy=${policy.name})"
        )
    }

    fun runNow(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<BackgroundSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                10,
                TimeUnit.SECONDS
            )
            .build()
        wm.enqueueUniqueWork(ONE_TIME_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        FlussoLogger.info("WorkManager", "Immediate background sync enqueued")
    }
}
