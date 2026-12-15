package com.flusso.app.data.repository

import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.network.FlussoHttpClient
import com.flusso.app.data.parser.FeedDiscovery
import com.flusso.app.data.parser.RssAtomParser
import com.flusso.app.ui.model.RefreshProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class RssRepository(private val db: FlussoDatabase) {
    val feedsFlow: Flow<List<FeedEntity>> = db.feedDao().observeAll()
    val articlesFlow: Flow<List<ArticleEntity>> = db.articleDao().observeAll()
    val unreadCountFlow: Flow<Int> = db.articleDao().observeUnreadCount()
    val savedCountFlow: Flow<Int> = db.articleDao().observeSavedCount()

    private val _progress = MutableStateFlow<RefreshProgress?>(null)
    val progress: StateFlow<RefreshProgress?> = _progress.asStateFlow()

    suspend fun addFeed(rawUrl: String): FeedEntity = withContext(Dispatchers.IO) {
        val discoveredUrl = FeedDiscovery.discoverFeedUrl(rawUrl)
        val fetchResult = FlussoHttpClient.fetchText(discoveredUrl, isRss = true)
        val parsed = RssAtomParser.parse(fetchResult.body, discoveredUrl)

        val feedToSave = parsed.feed.copy(
            etag = fetchResult.etag,
            lastModified = fetchResult.lastModified
        )

        val existingByLink = db.articleDao().getAll().associateBy { it.link }
        val mergedArticles = parsed.articles.map { art ->
            val existing = existingByLink[art.link]
            if (existing != null) {
                art.copy(
                    id = existing.id,
                    isRead = existing.isRead,
                    readAt = existing.readAt,
                    isFavorite = existing.isFavorite
                )
            } else {
                art
            }
        }

        db.feedDao().upsert(feedToSave)
        if (mergedArticles.isNotEmpty()) {
            db.articleDao().upsertAll(mergedArticles)
        }
        feedToSave
    }

    suspend fun refreshAllFeeds(retentionDays: Int = 3) = withContext(Dispatchers.IO) {
        val feeds = db.feedDao().getAll()
        if (feeds.isEmpty()) return@withContext

        val total = feeds.size
        val completed = AtomicInteger(0)
        val bytesDownloaded = AtomicLong(0L)
        _progress.value = RefreshProgress(current = 0, total = total, status = "Updating feeds...", bytesDownloaded = 0L)

        val existingArticlesMap = db.articleDao().getAll().associateBy { it.link }
        val semaphore = Semaphore(6)
        val threeDaysMs = 3L * 24 * 60 * 60 * 1000

        try {
            coroutineScope {
                feeds.map { feed ->
                    async {
                        semaphore.withPermit {
                            try {
                                val sinceDate = maxOf(
                                    feed.lastArticleDate ?: 0L,
                                    System.currentTimeMillis() - threeDaysMs
                                )
                                val result = FlussoHttpClient.fetchText(
                                    url = feed.feedUrl,
                                    isRss = true,
                                    sinceDate = sinceDate,
                                    etag = feed.etag,
                                    lastModified = feed.lastModified
                                )

                                bytesDownloaded.addAndGet(result.bytesRead)

                                if (!result.notModified && result.body.isNotBlank()) {
                                    val parsed = RssAtomParser.parse(
                                        xmlInput = result.body,
                                        feedUrl = feed.feedUrl,
                                        existingFeedId = feed.id,
                                        sinceDate = sinceDate
                                    )

                                    val toSave = parsed.articles.map { newArt ->
                                        val existing = existingArticlesMap[newArt.link]
                                        if (existing != null) {
                                            newArt.copy(
                                                id = existing.id,
                                                isRead = existing.isRead,
                                                readAt = existing.readAt,
                                                isFavorite = existing.isFavorite
                                            )
                                        } else {
                                            newArt
                                        }
                                    }
                                    if (toSave.isNotEmpty()) {
                                        db.articleDao().upsertAll(toSave)
                                    }
                                    val latestArticleDate = toSave.maxOfOrNull { it.pubDate } ?: feed.lastArticleDate
                                    db.feedDao().upsert(
                                        feed.copy(
                                            lastFetched = System.currentTimeMillis(),
                                            lastArticleDate = latestArticleDate,
                                            lastRefreshStatus = "success",
                                            error = null,
                                            etag = result.etag,
                                            lastModified = result.lastModified
                                        )
                                    )
                                } else {
                                    db.feedDao().upsert(
                                        feed.copy(
                                            lastFetched = System.currentTimeMillis(),
                                            lastRefreshStatus = "success",
                                            error = null
                                        )
                                    )
                                }
                            } catch (e: Exception) {
                                db.feedDao().upsert(
                                    feed.copy(
                                        lastRefreshStatus = "error",
                                        error = e.message ?: "Refresh failed"
                                    )
                                )
                                db.refreshLogDao().insertAll(
                                    listOf(
                                        RefreshLogEntity(
                                            id = UUID.randomUUID().toString(),
                                            timestamp = System.currentTimeMillis(),
                                            status = "error",
                                            message = e.message,
                                            feedId = feed.id
                                        )
                                    )
                                )
                            } finally {
                                val done = completed.incrementAndGet()
                                _progress.value = RefreshProgress(
                                    current = done,
                                    total = total,
                                    status = "Updating feeds...",
                                    bytesDownloaded = bytesDownloaded.get()
                                )
                            }
                        }
                    }
                }.awaitAll()
            }

            // Retention cleanup (min 3 days, never delete favorites)
            val effectiveDays = retentionDays.coerceAtLeast(3)
            val cutoff = System.currentTimeMillis() - effectiveDays * 24L * 60 * 60 * 1000
            db.articleDao().deleteOldNonFavorites(cutoff)
        } finally {
            _progress.value = null
        }
    }

    suspend fun markAsRead(id: String) = withContext(Dispatchers.IO) {
        db.articleDao().setRead(id, true, System.currentTimeMillis())
    }

    suspend fun markIdsAsRead(ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) {
            db.articleDao().markIdsAsRead(ids, System.currentTimeMillis())
        }
    }

    suspend fun toggleRead(article: ArticleEntity) = withContext(Dispatchers.IO) {
        val next = !article.isRead
        db.articleDao().setRead(article.id, next, if (next) System.currentTimeMillis() else null)
    }

    suspend fun toggleFavorite(article: ArticleEntity) = withContext(Dispatchers.IO) {
        db.articleDao().setFavorite(article.id, !article.isFavorite)
    }

    suspend fun removeFromSaved(articleId: String) = withContext(Dispatchers.IO) {
        db.articleDao().setFavorite(articleId, false)
    }

    suspend fun markAllAsRead() = withContext(Dispatchers.IO) {
        db.articleDao().markAllAsRead(System.currentTimeMillis())
    }

    suspend fun updateFeed(feedId: String, title: String, feedUrl: String) = withContext(Dispatchers.IO) {
        val current = db.feedDao().getAll().find { it.id == feedId } ?: return@withContext
        db.feedDao().upsert(
            current.copy(
                title = title.trim().ifBlank { current.title },
                feedUrl = feedUrl.trim().ifBlank { current.feedUrl }
            )
        )
    }

    suspend fun fetchRawXml(feedUrl: String): String = withContext(Dispatchers.IO) {
        FlussoHttpClient.fetchText(feedUrl, isRss = true).body
    }

    suspend fun enforceRetention(articleDays: Int, redditDays: Int) = withContext(Dispatchers.IO) {
        val artCutoff = System.currentTimeMillis() - articleDays.coerceAtLeast(3) * 24L * 60 * 60 * 1000
        val redCutoff = System.currentTimeMillis() - redditDays.coerceAtLeast(3) * 24L * 60 * 60 * 1000
        db.articleDao().deleteOldNonFavorites(artCutoff)
        db.redditPostDao().deleteOldNonFavorites(redCutoff)
    }

    suspend fun removeFeed(feedId: String) = withContext(Dispatchers.IO) {
        db.removeFeedCascade(feedId)
    }
}
