package com.flusso.app.features.podcasts.data

import android.content.Context
import androidx.room.withTransaction
import com.flusso.app.data.network.PodcastFeedFetcher
import com.flusso.app.features.podcasts.playback.PodcastArtworkProvider
import com.flusso.app.features.podcasts.playback.PodcastAudioCache
import com.flusso.app.features.podcasts.playback.PodcastPlaybackManager
import com.flusso.app.ui.model.RefreshProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Single source of truth for podcast subscriptions, episodes, dismissed IDs, and the persistent
 * latest-10 episode metadata cache (`podcast_recent_cache`).
 *
 * Key invariants for future maintainers / AI agents:
 * - **Read / favorite lifecycle**:
 *   - Unread queue lives in `podcast_episodes` (`isRead = 0`). Read/completed non-favorites are
 *     pruned and recorded in `podcast_dismissed_ids` so feed refreshes never re-add them.
 *   - Favoriting is the ONLY per-episode action (besides bulk Mark All) that marks an episode read.
 *   - `toggleFavorite(episode: PodcastEpisodeEntity)` supports episodes opened from the latest-10
 *     cache that are not yet in `podcast_episodes` by inserting them directly as `isFavorite = true,
 *     isRead = true` and pinning their artwork for offline Android Auto display.
 * - **Latest-10 recent cache**: Stored separately in `podcast_recent_cache` so the Subscriptions
 *   detail dialog and Android Auto `Recenti` folder open instantaneously offline. Errors during
 *   background refresh NEVER wipe existing cached rows.
 * - **Startup directory upgrade**: `syncRssPodcastsWithDirectories()` tries to match raw RSS
 *   subscriptions against Apple Podcasts / Spreaker and enriches metadata/source.
 * - **Artwork pinning**: Call `syncPinnedArtworks()` whenever subscriptions, favorites, or recent
 *   caches change so [PodcastArtworkProvider] keeps required covers outside OS-purgeable cache.
 */
class PodcastRepository(
    private val db: PodcastDatabase,
    private val appContext: Context? = null
) {
    val podcastsFlow: Flow<List<PodcastEntity>> = db.podcastDao().observeAll()
    val episodesFlow: Flow<List<PodcastEpisodeEntity>> = db.episodeDao().observeAll()

    suspend fun pruneCompletedAndReadNonFavorites() = withContext(Dispatchers.IO) {
        val all = db.episodeDao().getAllOnce()
        val toRemoveIds = all.filter { ep ->
            (ep.isRead && !ep.isFavorite) ||
                isEpisodeNearlyCompleted(ep.playbackPositionSec, ep.durationSec)
        }.map { it.id }

        if (toRemoveIds.isNotEmpty()) {
            dismissAndDelete(toRemoveIds)
            PodcastPlaybackManager.notifyLibraryChanged()
        }
    }

    suspend fun addPodcast(
        feedUrl: String,
        titleHint: String? = null,
        authorHint: String? = null,
        artworkHint: String? = null,
        descriptionHint: String? = null,
        source: String = "rss"
    ): Result<PodcastEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = feedUrl.trim()
            val normalizedKey = PodcastSearchService.normalizeUrlKey(cleanUrl)
            val existingList = db.podcastDao().getAll()
            if (existingList.any { PodcastSearchService.normalizeUrlKey(it.feedUrl) == normalizedKey }) {
                error("Podcast già presente.")
            }

            val fetched = PodcastFeedFetcher.fetchPodcastFeedSmart(
                url = cleanUrl,
                allowEarlyStop = false,
                maxItems = 60
            )
            val parsed = PodcastParser.parseRss(fetched.body, cleanUrl)
            val resolvedArt = parsed.podcast.artworkUrl ?: artworkHint
            val maxPubDate = parsed.episodes.maxOfOrNull { it.pubDate }?.takeIf { it > 0L }
            val entity = parsed.podcast.copy(
                title = parsed.podcast.title.ifBlank { titleHint ?: "Podcast" },
                author = parsed.podcast.author.ifBlank { authorHint.orEmpty() },
                artworkUrl = resolvedArt,
                description = parsed.podcast.description ?: descriptionHint,
                source = source,
                etag = fetched.etag,
                lastModified = fetched.lastModified,
                lastEpisodePubDate = maxPubDate
            )
            val dismissedIds = db.dismissedDao().getAllIds().toHashSet()
            val filteredEpisodes = parsed.episodes
                .filterNot { it.id in dismissedIds }
                .map { ep ->
                    if (ep.artworkUrl.isNullOrBlank() && !resolvedArt.isNullOrBlank()) {
                        ep.copy(artworkUrl = resolvedArt)
                    } else ep
                }

            db.withTransaction {
                db.podcastDao().upsert(entity)
                if (filteredEpisodes.isNotEmpty()) {
                    db.episodeDao().insertMissing(filteredEpisodes)
                }
                val topRecent = parsed.episodes
                    .sortedByDescending { it.pubDate }
                    .take(10)
                    .map { ep ->
                        if (ep.artworkUrl.isNullOrBlank() && !resolvedArt.isNullOrBlank()) {
                            ep.copy(artworkUrl = resolvedArt)
                        } else ep
                    }
                if (topRecent.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    db.recentCacheDao().deleteByPodcastId(entity.id)
                    db.recentCacheDao().upsertAll(topRecent.map { it.toCachedRecentEntity(nowMs) })
                }
            }
            appContext?.let { ctx ->
                val urls = buildList {
                    resolvedArt?.takeIf { it.isNotBlank() }?.let { add(it) }
                    parsed.episodes.sortedByDescending { it.pubDate }.take(10).forEach { ep ->
                        ep.artworkUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
                PodcastArtworkProvider.prefetchArtworks(ctx, urls, pinned = true)
            }
            PodcastPlaybackManager.notifyLibraryChanged()
            entity
        }
    }

    suspend fun removePodcast(podcastId: String) = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (ctx != null) {
            val eps = db.episodeDao().getAllOnce().filter { it.podcastId == podcastId }
            eps.forEach { PodcastAudioCache.delete(ctx, it.audioUrl) }
        }
        db.withTransaction {
            db.episodeDao().deleteByPodcastId(podcastId)
            db.recentCacheDao().deleteByPodcastId(podcastId)
            db.podcastDao().deleteById(podcastId)
        }
        PodcastSyncMetaStore.remove(appContext, podcastId)
        syncPinnedArtworks()
        PodcastPlaybackManager.notifyLibraryChanged()
    }

    suspend fun hasPodcasts(): Boolean = withContext(Dispatchers.IO) {
        db.podcastDao().getAll().isNotEmpty()
    }

    /**
     * For podcasts originally added via raw RSS, looks them up on Apple Podcasts / Spreaker
     * and replaces their metadata and source with the matched directory entry.
     */
    suspend fun syncRssPodcastsWithDirectories(): Int = withContext(Dispatchers.IO) {
        val all = db.podcastDao().getAll()
        val rssPodcasts = all.filter { it.source.equals("rss", ignoreCase = true) || it.source.isBlank() }
        if (rssPodcasts.isEmpty()) return@withContext 0

        val ownerByFeedKey = all.associate { PodcastSearchService.normalizeUrlKey(it.feedUrl) to it.id }
        val semaphore = Semaphore(3)
        val updatedList = coroutineScope {
            rssPodcasts.map { pod ->
                async {
                    semaphore.withPermit {
                        if (PodcastSyncMetaStore.shouldSkipDirectoryLookup(appContext, pod.id)) {
                            return@withPermit null
                        }
                        val match = runCatching {
                            PodcastSearchService.findDirectoryMatch(pod)
                        }.getOrNull()
                        if (match == null) {
                            PodcastSyncMetaStore.recordDirectoryMiss(appContext, pod.id)
                            return@withPermit null
                        }
                        PodcastSyncMetaStore.clearDirectoryMiss(appContext, pod.id)

                        val newSource = if (PodcastSource.APPLE in match.sources) "apple" else "spreaker"
                        val currentFeedKey = PodcastSearchService.normalizeUrlKey(pod.feedUrl)
                        val matchFeedKey = PodcastSearchService.normalizeUrlKey(match.feedUrl)
                        val ownerId = ownerByFeedKey[matchFeedKey]
                        val canUseMatchFeed = matchFeedKey.isNotEmpty() && (ownerId == null || ownerId == pod.id)
                        val resolvedFeedUrl = if (canUseMatchFeed) match.feedUrl else pod.feedUrl
                        val feedUrlChanged = matchFeedKey != currentFeedKey && canUseMatchFeed

                        pod.copy(
                            title = match.title.ifBlank { pod.title },
                            author = match.author.ifBlank { pod.author },
                            feedUrl = resolvedFeedUrl,
                            artworkUrl = match.artworkUrl ?: pod.artworkUrl,
                            description = match.description?.takeIf { it.isNotBlank() } ?: pod.description,
                            source = newSource,
                            etag = if (feedUrlChanged) null else pod.etag,
                            lastModified = if (feedUrlChanged) null else pod.lastModified,
                            lastEpisodePubDate = maxOf(
                                pod.lastEpisodePubDate ?: 0L,
                                match.lastReleaseDate ?: 0L
                            ).takeIf { it > 0L }
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }

        if (updatedList.isNotEmpty()) {
            db.withTransaction {
                for (updated in updatedList) {
                    db.podcastDao().update(updated)
                }
            }
            PodcastPlaybackManager.notifyLibraryChanged()
        }
        updatedList.size
    }

    suspend fun refreshAll(
        isManual: Boolean = false,
        onProgress: ((RefreshProgress) -> Unit)? = null
    ): String? = withContext(Dispatchers.IO) {
        val list = db.podcastDao().getAll()
        if (list.isEmpty()) return@withContext null

        val dismissedIds = db.dismissedDao().getAllIds().toHashSet()
        val existingEpisodesById = db.episodeDao().getAllOnce().associateBy { it.id }
        val total = list.size
        val completed = AtomicInteger(0)
        val totalBytes = AtomicLong(0L)
        val anyDbMutated = AtomicInteger(0)
        onProgress?.invoke(
            RefreshProgress(
                current = 0,
                total = total,
                status = "Aggiornamento podcast...",
                bytesDownloaded = 0L
            )
        )

        val semaphore = Semaphore(4)
        val errors: List<String?> = coroutineScope {
            list.map { pod ->
                async {
                    semaphore.withPermit {
                        try {
                            val hasRecentCache = db.recentCacheDao().getByPodcast(pod.id, 1).isNotEmpty()
                            val needsFullFetch = pod.artworkUrl.isNullOrBlank() || !hasRecentCache
                            if (
                                !isManual &&
                                !needsFullFetch &&
                                PodcastSyncMetaStore.shouldSkipAutoRefresh(appContext, pod.id)
                            ) {
                                return@withPermit null
                            }
                            val res = PodcastFeedFetcher.fetchPodcastFeedSmart(
                                url = pod.feedUrl,
                                etag = if (needsFullFetch) null else pod.etag,
                                lastModified = if (needsFullFetch) null else pod.lastModified,
                                lastEpisodePubDate = if (needsFullFetch) null else pod.lastEpisodePubDate,
                                allowEarlyStop = !needsFullFetch && pod.lastEpisodePubDate != null && pod.lastEpisodePubDate > 0L,
                                maxItems = 60
                            )
                            totalBytes.addAndGet(res.bytesRead)
                            PodcastSyncMetaStore.recordSuccess(appContext, pod.id)
                            if (res.notModified) {
                                val nextEtag = res.etag ?: pod.etag
                                val nextLastMod = res.lastModified ?: pod.lastModified
                                if (nextEtag != pod.etag || nextLastMod != pod.lastModified || pod.lastRefreshStatus != "success" || pod.error != null) {
                                    db.podcastDao().update(
                                        pod.copy(
                                            etag = nextEtag,
                                            lastModified = nextLastMod,
                                            lastFetched = System.currentTimeMillis(),
                                            lastRefreshStatus = "success",
                                            error = null
                                        )
                                    )
                                }
                                return@withPermit null
                            }
                            val parsed = PodcastParser.parseRss(res.body, pod.feedUrl, pod)
                            val maxPubDate = parsed.episodes.maxOfOrNull { it.pubDate } ?: 0L
                            val resolvedLastPub = maxOf(pod.lastEpisodePubDate ?: 0L, maxPubDate).takeIf { it > 0L }
                            val activeEpisodes = parsed.episodes.filterNot { it.id in dismissedIds }
                            val topRecent = parsed.episodes
                                .sortedByDescending { it.pubDate }
                                .take(10)
                                .map { ep ->
                                    if (ep.artworkUrl.isNullOrBlank() && !parsed.podcast.artworkUrl.isNullOrBlank()) {
                                        ep.copy(artworkUrl = parsed.podcast.artworkUrl)
                                    } else ep
                                }
                            val existingRecent = db.recentCacheDao().getByPodcast(pod.id, 10)
                            val recentChanged = topRecent.isNotEmpty() && hasRecentCacheChanged(existingRecent, topRecent)

                            db.withTransaction {
                                db.podcastDao().update(
                                    parsed.podcast.copy(
                                        etag = res.etag,
                                        lastModified = res.lastModified,
                                        lastEpisodePubDate = resolvedLastPub
                                    )
                                )
                                if (activeEpisodes.isNotEmpty()) {
                                    val newEpisodes = activeEpisodes.filter { it.id !in existingEpisodesById }
                                    if (newEpisodes.isNotEmpty()) {
                                        db.episodeDao().insertMissing(newEpisodes)
                                        anyDbMutated.incrementAndGet()
                                    }
                                    for (ep in activeEpisodes) {
                                        val existing = existingEpisodesById[ep.id] ?: continue
                                        if (hasEpisodeMetadataChanged(existing, ep, parsed.podcast.title)) {
                                            db.episodeDao().refreshMetadata(
                                                id = ep.id,
                                                title = ep.title,
                                                description = ep.description,
                                                showNotesHtml = ep.showNotesHtml,
                                                audioUrl = ep.audioUrl,
                                                durationSec = ep.durationSec,
                                                artworkUrl = ep.artworkUrl,
                                                episodeUrl = ep.episodeUrl,
                                                podcastTitle = parsed.podcast.title,
                                                chaptersUrl = ep.chaptersUrl,
                                                chaptersJson = ep.chaptersJson
                                            )
                                            anyDbMutated.incrementAndGet()
                                        }
                                    }
                                }
                                if (recentChanged) {
                                    val nowMs = System.currentTimeMillis()
                                    db.recentCacheDao().deleteByPodcastId(pod.id)
                                    db.recentCacheDao().upsertAll(topRecent.map { it.toCachedRecentEntity(nowMs) })
                                    anyDbMutated.incrementAndGet()
                                }
                            }
                            null
                        } catch (e: Exception) {
                            val err = e.message ?: "Errore su ${pod.title}"
                            PodcastSyncMetaStore.recordFailure(appContext, pod.id)
                            db.podcastDao().update(
                                pod.copy(
                                    lastRefreshStatus = "error",
                                    error = err
                                )
                            )
                            err
                        } finally {
                            onProgress?.invoke(
                                RefreshProgress(
                                    current = completed.incrementAndGet(),
                                    total = total,
                                    status = "Aggiornamento podcast...",
                                    bytesDownloaded = totalBytes.get()
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        val cachedRecents = getCachedRecentEpisodesAcrossSubscriptions(db, limit = 10)
        if (cachedRecents.isNotEmpty()) {
            PodcastPlaybackManager.cacheRemoteRecentEpisodes(cachedRecents)
        }
        if (anyDbMutated.get() > 0) {
            syncPinnedArtworks()
            PodcastPlaybackManager.notifyLibraryChanged()
        }
        errors.lastOrNull { !it.isNullOrBlank() }
    }

    suspend fun toggleFavorite(episodeId: String) = withContext(Dispatchers.IO) {
        val current = db.episodeDao().getById(episodeId) ?: return@withContext
        toggleFavoriteInternal(current)
    }

    suspend fun toggleFavorite(episode: PodcastEpisodeEntity) = withContext(Dispatchers.IO) {
        val current = db.episodeDao().getById(episode.id)
        if (current != null) {
            toggleFavoriteInternal(current)
        } else {
            val now = System.currentTimeMillis()
            val toInsert = episode.copy(
                isFavorite = true,
                isRead = true,
                readAt = now
            )
            db.episodeDao().insertMissing(listOf(toInsert))
            appContext?.let { ctx ->
                val fallbackArt = db.podcastDao().getById(toInsert.podcastId)?.artworkUrl
                val urls = listOfNotNull(
                    toInsert.artworkUrl?.takeIf { it.isNotBlank() },
                    fallbackArt?.takeIf { it.isNotBlank() }
                ).distinct()
                PodcastArtworkProvider.prefetchArtworks(ctx, urls, pinned = true)
            }
            PodcastPlaybackManager.notifyLibraryChanged()
        }
    }

    private suspend fun toggleFavoriteInternal(current: PodcastEpisodeEntity) {
        val nextFav = !current.isFavorite
        if (!nextFav && current.isRead) {
            dismissAndDelete(listOf(current.id))
        } else {
            db.episodeDao().setFavorite(
                id = current.id,
                isFavorite = nextFav,
                readAt = System.currentTimeMillis()
            )
            if (nextFav) {
                appContext?.let { ctx ->
                    val fallbackArt = db.podcastDao().getById(current.podcastId)?.artworkUrl
                    val urls = listOfNotNull(
                        current.artworkUrl?.takeIf { it.isNotBlank() },
                        fallbackArt?.takeIf { it.isNotBlank() }
                    ).distinct()
                    PodcastArtworkProvider.prefetchArtworks(ctx, urls, pinned = true)
                }
            }
        }
        PodcastPlaybackManager.notifyLibraryChanged()
    }

    suspend fun markReadBulk(ids: List<String>, isRead: Boolean) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        if (isRead) {
            val allById = db.episodeDao().getAllOnce().associateBy { it.id }
            val favIds = mutableListOf<String>()
            val nonFavIds = mutableListOf<String>()
            for (id in ids) {
                val ep = allById[id] ?: continue
                if (ep.isFavorite) favIds.add(id) else nonFavIds.add(id)
            }
            val now = System.currentTimeMillis()
            db.withTransaction {
                favIds.chunked(400).forEach { chunk ->
                    db.episodeDao().setReadStatusBulk(chunk, isRead = true, readAt = now)
                }
                if (nonFavIds.isNotEmpty()) {
                    dismissAndDeleteInTx(nonFavIds, now)
                }
            }
        } else {
            ids.chunked(400).forEach { chunk ->
                db.episodeDao().setReadStatusBulk(chunk, isRead = false, readAt = null)
            }
        }
        PodcastPlaybackManager.notifyLibraryChanged()
    }

    suspend fun completeAndRemoveEpisode(episodeId: String) = withContext(Dispatchers.IO) {
        dismissAndDelete(listOf(episodeId))
        PodcastPlaybackManager.notifyLibraryChanged()
    }

    suspend fun savePlaybackPosition(episodeId: String, positionSec: Int) = withContext(Dispatchers.IO) {
        val clamped = positionSec.coerceAtLeast(0)
        db.episodeDao().updatePlaybackPosition(episodeId, clamped)
    }

    suspend fun fetchAndSaveChapters(episode: PodcastEpisodeEntity): List<PodcastChapter> = withContext(Dispatchers.IO) {
        val url = episode.chaptersUrl ?: return@withContext emptyList()
        val chapters = PodcastChaptersService.fetchChaptersJson(url)
        if (chapters.isNotEmpty()) {
            db.episodeDao().updateChaptersJson(episode.id, PodcastChaptersService.serialize(chapters))
        }
        chapters
    }

    suspend fun previewPodcast(
        feedUrl: String,
        titleHint: String? = null,
        authorHint: String? = null,
        artworkHint: String? = null,
        descriptionHint: String? = null,
        source: String = "apple"
    ): Result<Pair<PodcastEntity, List<PodcastEpisodeEntity>>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = feedUrl.trim()
            val fetched = PodcastFeedFetcher.fetchPodcastFeedSmart(
                url = cleanUrl,
                allowEarlyStop = false,
                maxItems = 10
            )
            val parsed = PodcastParser.parseRss(fetched.body, cleanUrl)
            val entity = parsed.podcast.copy(
                title = parsed.podcast.title.ifBlank { titleHint ?: "Podcast" },
                author = parsed.podcast.author.ifBlank { authorHint.orEmpty() },
                artworkUrl = parsed.podcast.artworkUrl ?: artworkHint,
                description = parsed.podcast.description ?: descriptionHint,
                source = source
            )
            entity to parsed.episodes.sortedByDescending { it.pubDate }.take(10)
        }
    }

    data class OpmlImportSummary(val added: Int, val skipped: Int, val failed: Int)

    suspend fun importOpmlEntries(entries: List<PodcastSearchService.OpmlPodcastEntry>): OpmlImportSummary = withContext(Dispatchers.IO) {
        val existingKeys = db.podcastDao().getAll()
            .map { PodcastSearchService.normalizeUrlKey(it.feedUrl) }
            .toHashSet()
        var skipped = 0
        val pending = mutableListOf<PodcastSearchService.OpmlPodcastEntry>()
        for (entry in entries) {
            val key = PodcastSearchService.normalizeUrlKey(entry.feedUrl)
            if (key.isEmpty() || !existingKeys.add(key)) {
                skipped += 1
            } else {
                pending.add(entry)
            }
        }
        val semaphore = Semaphore(4)
        val outcomes = coroutineScope {
            pending.map { entry ->
                async {
                    semaphore.withPermit {
                        addPodcast(
                            feedUrl = entry.feedUrl,
                            titleHint = entry.title,
                            source = "rss"
                        ).isSuccess
                    }
                }
            }.awaitAll()
        }
        val added = outcomes.count { it }
        val failed = outcomes.size - added
        OpmlImportSummary(added = added, skipped = skipped, failed = failed)
    }

    private suspend fun dismissAndDelete(ids: List<String>) {
        if (ids.isEmpty()) return
        val ctx = appContext
        if (ctx != null) {
            val idSet = ids.toHashSet()
            db.episodeDao().getAllOnce()
                .filter { it.id in idSet }
                .forEach { PodcastAudioCache.delete(ctx, it.audioUrl) }
        }
        val now = System.currentTimeMillis()
        db.withTransaction {
            dismissAndDeleteInTx(ids, now)
        }
    }

    private suspend fun dismissAndDeleteInTx(ids: List<String>, timestamp: Long) {
        val records = ids.map { DismissedPodcastEpisodeEntity(id = it, dismissedAt = timestamp) }
        records.chunked(400).forEach { chunk ->
            db.dismissedDao().insertAll(chunk)
        }
        ids.chunked(400).forEach { chunk ->
            db.episodeDao().deleteByIds(chunk)
        }
        db.dismissedDao().trimToMax(2000)
    }

    suspend fun refreshAllRecentCachesInBackground(
        limit: Int = 10,
        onlyMissing: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val podcasts = db.podcastDao().getAll()
        db.recentCacheDao().pruneOrphanedPodcasts()
        if (podcasts.isEmpty()) return@withContext

        val targets = if (onlyMissing) {
            podcasts.filter { db.recentCacheDao().getByPodcast(it.id, 1).isEmpty() }
        } else {
            podcasts
        }
        if (targets.isEmpty()) {
            val latestCached = getCachedRecentEpisodesAcrossSubscriptions(db, limit = limit)
            if (latestCached.isNotEmpty()) {
                PodcastPlaybackManager.cacheRemoteRecentEpisodes(latestCached)
            }
            return@withContext
        }

        val semaphore = Semaphore(4)
        coroutineScope {
            targets.map { pod ->
                async {
                    semaphore.withPermit {
                        runCatching {
                            val hasCache = db.recentCacheDao().getByPodcast(pod.id, 1).isNotEmpty()
                            val fresh = fetchLatestEpisodesFromFeedConditional(
                                db = db,
                                podcast = pod,
                                limit = limit,
                                useConditional = hasCache
                            )
                            if (fresh.isNotEmpty()) {
                                savePodcastRecentCache(db, pod.id, fresh, limit = limit)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        val latestCached = getCachedRecentEpisodesAcrossSubscriptions(db, limit = limit)
        if (latestCached.isNotEmpty()) {
            PodcastPlaybackManager.cacheRemoteRecentEpisodes(latestCached)
        }
        syncPinnedArtworks()
        PodcastPlaybackManager.notifyLibraryChanged()
    }

    suspend fun syncPinnedArtworks() = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext
        syncPinnedArtworksForDb(db, ctx)
    }

    companion object {
        suspend fun fetchLatestEpisodesFromFeed(
            podcast: PodcastEntity,
            limit: Int = 10
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val res = PodcastFeedFetcher.fetchPodcastFeedSmart(
                url = podcast.feedUrl,
                allowEarlyStop = false,
                maxItems = limit
            )
            val parsed = PodcastParser.parseRss(res.body, podcast.feedUrl, podcast)
            parsed.episodes
                .sortedByDescending { it.pubDate }
                .take(limit)
                .map { ep ->
                    if (ep.artworkUrl.isNullOrBlank() && !podcast.artworkUrl.isNullOrBlank()) {
                        ep.copy(artworkUrl = podcast.artworkUrl)
                    } else ep
                }
        }

        private fun hasEpisodeMetadataChanged(
            existing: PodcastEpisodeEntity,
            fresh: PodcastEpisodeEntity,
            podcastTitle: String
        ): Boolean {
            return existing.title != fresh.title ||
                existing.description != fresh.description ||
                existing.showNotesHtml != fresh.showNotesHtml ||
                existing.audioUrl != fresh.audioUrl ||
                existing.durationSec != fresh.durationSec ||
                existing.artworkUrl != fresh.artworkUrl ||
                existing.episodeUrl != fresh.episodeUrl ||
                existing.podcastTitle != podcastTitle ||
                (fresh.chaptersUrl != null && existing.chaptersUrl != fresh.chaptersUrl) ||
                (existing.chaptersJson == null && fresh.chaptersJson != null)
        }

        private fun hasRecentCacheChanged(
            existing: List<CachedPodcastEpisodeEntity>,
            fresh: List<PodcastEpisodeEntity>
        ): Boolean {
            if (existing.size != fresh.size) return true
            for (i in existing.indices) {
                val old = existing[i]
                val cur = fresh[i]
                if (
                    old.id != cur.id ||
                    old.title != cur.title ||
                    old.podcastTitle != cur.podcastTitle ||
                    old.pubDate != cur.pubDate ||
                    old.durationSec != cur.durationSec ||
                    old.artworkUrl != cur.artworkUrl ||
                    old.audioUrl != cur.audioUrl ||
                    old.description != cur.description ||
                    old.showNotesHtml != cur.showNotesHtml ||
                    old.chaptersUrl != cur.chaptersUrl
                ) {
                    return true
                }
            }
            return false
        }

        private suspend fun fetchLatestEpisodesFromFeedConditional(
            db: PodcastDatabase,
            podcast: PodcastEntity,
            limit: Int = 10,
            useConditional: Boolean = true,
            appContext: Context? = null
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val res = PodcastFeedFetcher.fetchPodcastFeedSmart(
                url = podcast.feedUrl,
                etag = if (useConditional) podcast.etag else null,
                lastModified = if (useConditional) podcast.lastModified else null,
                lastEpisodePubDate = if (useConditional) podcast.lastEpisodePubDate else null,
                allowEarlyStop = useConditional && podcast.lastEpisodePubDate != null && podcast.lastEpisodePubDate > 0L,
                maxItems = limit
            )
            PodcastSyncMetaStore.recordSuccess(appContext, podcast.id)
            if (res.notModified) {
                runCatching {
                    val nextEtag = res.etag ?: podcast.etag
                    val nextLastMod = res.lastModified ?: podcast.lastModified
                    if (nextEtag != podcast.etag || nextLastMod != podcast.lastModified || podcast.lastRefreshStatus != "success" || podcast.error != null) {
                        db.podcastDao().update(
                            podcast.copy(
                                etag = nextEtag,
                                lastModified = nextLastMod,
                                lastFetched = System.currentTimeMillis(),
                                lastRefreshStatus = "success",
                                error = null
                            )
                        )
                    }
                }
                return@withContext emptyList()
            }
            val parsed = PodcastParser.parseRss(res.body, podcast.feedUrl, podcast)
            val maxPub = parsed.episodes.maxOfOrNull { it.pubDate } ?: 0L
            val resolvedLastPub = maxOf(podcast.lastEpisodePubDate ?: 0L, maxPub).takeIf { it > 0L }
            runCatching {
                db.podcastDao().update(
                    podcast.copy(
                        etag = res.etag ?: podcast.etag,
                        lastModified = res.lastModified ?: podcast.lastModified,
                        lastEpisodePubDate = resolvedLastPub,
                        lastFetched = System.currentTimeMillis(),
                        lastRefreshStatus = "success",
                        error = null
                    )
                )
            }
            parsed.episodes
                .sortedByDescending { it.pubDate }
                .take(limit)
                .map { ep ->
                    if (ep.artworkUrl.isNullOrBlank() && !podcast.artworkUrl.isNullOrBlank()) {
                        ep.copy(artworkUrl = podcast.artworkUrl)
                    } else ep
                }
        }

        private suspend fun mergeWithLocalEpisodeState(
            db: PodcastDatabase,
            episodes: List<PodcastEpisodeEntity>
        ): List<PodcastEpisodeEntity> {
            if (episodes.isEmpty()) return emptyList()
            val localById = runCatching {
                db.episodeDao().getAllOnce().associateBy { it.id }
            }.getOrDefault(emptyMap())
            return episodes.map { ep ->
                val local = localById[ep.id]
                if (local != null) {
                    ep.copy(
                        playbackPositionSec = local.playbackPositionSec,
                        isFavorite = local.isFavorite,
                        isRead = local.isRead,
                        readAt = local.readAt,
                        chaptersJson = local.chaptersJson ?: ep.chaptersJson,
                        artworkUrl = ep.artworkUrl?.takeIf { it.isNotBlank() } ?: local.artworkUrl
                    )
                } else {
                    ep
                }
            }
        }

        suspend fun savePodcastRecentCache(
            db: PodcastDatabase,
            podcastId: String,
            episodes: List<PodcastEpisodeEntity>,
            limit: Int = 10
        ): Boolean = withContext(Dispatchers.IO) {
            val top = episodes
                .sortedByDescending { it.pubDate }
                .distinctBy { it.id }
                .take(limit)
            if (top.isEmpty()) return@withContext false
            val existing = db.recentCacheDao().getByPodcast(podcastId, limit)
            if (!hasRecentCacheChanged(existing, top)) return@withContext false
            val nowMs = System.currentTimeMillis()
            db.withTransaction {
                db.recentCacheDao().deleteByPodcastId(podcastId)
                db.recentCacheDao().upsertAll(top.map { it.toCachedRecentEntity(nowMs) })
            }
            true
        }

        suspend fun getCachedEpisodesForPodcast(
            db: PodcastDatabase,
            podcastId: String,
            limit: Int = 10
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val cached = db.recentCacheDao().getByPodcast(podcastId, limit).map { it.toEpisodeEntity() }
            mergeWithLocalEpisodeState(db, cached)
        }

        suspend fun getCachedRecentEpisodesAcrossSubscriptions(
            db: PodcastDatabase,
            limit: Int = 10
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val cached = db.recentCacheDao().getLatestAcrossAll(limit).map { it.toEpisodeEntity() }
            mergeWithLocalEpisodeState(db, cached)
        }

        suspend fun getCachedRecentEpisodeById(
            db: PodcastDatabase,
            episodeId: String
        ): PodcastEpisodeEntity? = withContext(Dispatchers.IO) {
            val cached = db.recentCacheDao().getById(episodeId)?.toEpisodeEntity() ?: return@withContext null
            mergeWithLocalEpisodeState(db, listOf(cached)).firstOrNull()
        }

        /**
         * Refreshes the latest [limit] episodes metadata cache for a single podcast.
         * Never clears existing cached rows on failure or empty response.
         */
        suspend fun refreshPodcastRecentCache(
            db: PodcastDatabase,
            podcast: PodcastEntity,
            limit: Int = 10,
            appContext: Context? = null,
            force: Boolean = false
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val currentPod = db.podcastDao().getById(podcast.id) ?: podcast
            val existingCached = getCachedEpisodesForPodcast(db, currentPod.id, limit)
            val hasCache = existingCached.isNotEmpty()
            if (!force && hasCache && PodcastSyncMetaStore.isWithinDetailCooldown(appContext, currentPod.id)) {
                return@withContext existingCached
            }
            val fresh = try {
                fetchLatestEpisodesFromFeedConditional(
                    db = db,
                    podcast = currentPod,
                    limit = limit,
                    useConditional = hasCache,
                    appContext = appContext
                )
            } catch (e: Exception) {
                PodcastSyncMetaStore.recordFailure(appContext, currentPod.id)
                throw e
            }
            if (fresh.isNotEmpty()) {
                val changed = savePodcastRecentCache(db, currentPod.id, fresh, limit = limit)
                val latestAcrossAll = getCachedRecentEpisodesAcrossSubscriptions(db, limit = limit)
                if (latestAcrossAll.isNotEmpty()) {
                    PodcastPlaybackManager.cacheRemoteRecentEpisodes(latestAcrossAll)
                }
                if (changed) {
                    appContext?.let { ctx ->
                        val artUrls = buildList {
                            currentPod.artworkUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                            fresh.forEach { ep ->
                                ep.artworkUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                        PodcastArtworkProvider.prefetchArtworks(ctx, artUrls, pinned = true)
                    }
                    PodcastPlaybackManager.notifyLibraryChanged()
                }
                return@withContext mergeWithLocalEpisodeState(db, fresh)
            }
            existingCached
        }

        suspend fun syncPinnedArtworksForDb(
            db: PodcastDatabase,
            context: Context
        ) = withContext(Dispatchers.IO) {
            val podcasts = db.podcastDao().getAll()
            val podcastArtMap = podcasts.associate { it.id to it.artworkUrl }
            val favorites = db.episodeDao().getFavoriteEpisodes()
            val recentCacheArt = db.recentCacheDao().getAllArtworkUrls()
            val activeUrls = LinkedHashSet<String>()
            podcasts.forEach { pod ->
                pod.artworkUrl?.takeIf { it.isNotBlank() }?.let { activeUrls.add(it) }
            }
            favorites.forEach { ep ->
                val url = ep.artworkUrl?.takeIf { it.isNotBlank() }
                    ?: podcastArtMap[ep.podcastId]?.takeIf { it.isNotBlank() }
                if (!url.isNullOrBlank()) activeUrls.add(url)
            }
            recentCacheArt.forEach { url ->
                if (url.isNotBlank()) activeUrls.add(url)
            }
            PodcastArtworkProvider.syncPinnedArtworks(context.applicationContext, activeUrls)
        }

        suspend fun fetchLatestEpisodesAcrossSubscriptions(
            db: PodcastDatabase,
            limit: Int = 10
        ): List<PodcastEpisodeEntity> = withContext(Dispatchers.IO) {
            val podcasts = db.podcastDao().getAll()
            if (podcasts.isEmpty()) return@withContext emptyList()

            val semaphore = Semaphore(4)
            val updatedAny = AtomicInteger(0)
            coroutineScope {
                podcasts.map { pod ->
                    async {
                        semaphore.withPermit {
                            runCatching {
                                val hasCache = db.recentCacheDao().getByPodcast(pod.id, 1).isNotEmpty()
                                val fresh = fetchLatestEpisodesFromFeedConditional(
                                    db = db,
                                    podcast = pod,
                                    limit = limit,
                                    useConditional = hasCache
                                )
                                if (fresh.isNotEmpty()) {
                                    savePodcastRecentCache(db, pod.id, fresh, limit = limit)
                                    updatedAny.incrementAndGet()
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            if (updatedAny.get() == 0) return@withContext getCachedRecentEpisodesAcrossSubscriptions(db, limit = limit)
            getCachedRecentEpisodesAcrossSubscriptions(db, limit = limit)
        }
    }
}
