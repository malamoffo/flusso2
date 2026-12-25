package com.flusso.app.features.podcasts.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class PodcastSource(val label: String) {
    APPLE("Apple"),
    SPREAKER("Spreaker"),
    RSS("RSS")
}

data class PodcastSearchResult(
    val id: String,
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String? = null,
    val description: String? = null,
    val episodeCount: Int? = null,
    val genres: List<String> = emptyList(),
    val lastReleaseDate: Long? = null,
    val sources: List<PodcastSource> = emptyList()
)

@Entity(tableName = "podcasts")
data class PodcastEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    val feedUrl: String,
    val websiteUrl: String? = null,
    val artworkUrl: String? = null,
    val description: String? = null,
    val source: String = "rss",
    val lastFetched: Long? = null,
    val lastRefreshStatus: String? = null,
    val error: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastEpisodePubDate: Long? = null
)

data class PodcastChapter(
    val startTimeSec: Int,
    val title: String,
    val url: String? = null,
    val imageUrl: String? = null
)

@Entity(
    tableName = "podcast_episodes",
    indices = [
        Index("podcastId"),
        Index("pubDate"),
        Index("isRead"),
        Index("isFavorite"),
        Index(value = ["isFavorite", "pubDate"]),
        Index(value = ["podcastId", "pubDate"])
    ]
)
data class PodcastEpisodeEntity(
    @PrimaryKey val id: String,
    val podcastId: String,
    val podcastTitle: String,
    val title: String,
    val description: String = "",
    val showNotesHtml: String? = null,
    val pubDate: Long,
    val audioUrl: String? = null,
    val durationSec: Int? = null,
    val artworkUrl: String? = null,
    val episodeUrl: String? = null,
    val episodeNumber: Int? = null,
    val seasonNumber: Int? = null,
    val chaptersUrl: String? = null,
    val chaptersJson: String? = null,
    val playbackPositionSec: Int = 0,
    val isRead: Boolean = false,
    val readAt: Long? = null,
    val isFavorite: Boolean = false
)

@Entity(
    tableName = "podcast_dismissed_ids",
    indices = [
        Index("dismissedAt")
    ]
)
data class DismissedPodcastEpisodeEntity(
    @PrimaryKey val id: String,
    val dismissedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "podcast_recent_cache",
    indices = [
        Index("podcastId"),
        Index("pubDate"),
        Index(value = ["podcastId", "pubDate"])
    ]
)
data class CachedPodcastEpisodeEntity(
    @PrimaryKey val id: String,
    val podcastId: String,
    val podcastTitle: String,
    val title: String,
    val description: String = "",
    val showNotesHtml: String? = null,
    val pubDate: Long,
    val audioUrl: String? = null,
    val durationSec: Int? = null,
    val artworkUrl: String? = null,
    val episodeUrl: String? = null,
    val episodeNumber: Int? = null,
    val seasonNumber: Int? = null,
    val chaptersUrl: String? = null,
    val cachedAt: Long = System.currentTimeMillis()
)

fun CachedPodcastEpisodeEntity.toEpisodeEntity(): PodcastEpisodeEntity = PodcastEpisodeEntity(
    id = id,
    podcastId = podcastId,
    podcastTitle = podcastTitle,
    title = title,
    description = description,
    showNotesHtml = showNotesHtml,
    pubDate = pubDate,
    audioUrl = audioUrl,
    durationSec = durationSec,
    artworkUrl = artworkUrl,
    episodeUrl = episodeUrl,
    episodeNumber = episodeNumber,
    seasonNumber = seasonNumber,
    chaptersUrl = chaptersUrl
)

fun PodcastEpisodeEntity.toCachedRecentEntity(nowMs: Long = System.currentTimeMillis()): CachedPodcastEpisodeEntity =
    CachedPodcastEpisodeEntity(
        id = id,
        podcastId = podcastId,
        podcastTitle = podcastTitle,
        title = title,
        description = description,
        showNotesHtml = showNotesHtml,
        pubDate = pubDate,
        audioUrl = audioUrl,
        durationSec = durationSec,
        artworkUrl = artworkUrl,
        episodeUrl = episodeUrl,
        episodeNumber = episodeNumber,
        seasonNumber = seasonNumber,
        chaptersUrl = chaptersUrl,
        cachedAt = nowMs
    )

fun isEpisodeNearlyCompleted(positionSec: Int, durationSec: Int?): Boolean {
    if (durationSec == null || durationSec <= 0 || positionSec <= 0) return false
    val remaining = durationSec - positionSec
    return if (durationSec > 30) remaining < 30 else remaining <= 2
}
