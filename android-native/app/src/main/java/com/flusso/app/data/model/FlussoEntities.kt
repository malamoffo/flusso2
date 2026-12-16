package com.flusso.app.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class EvidenzaLevel {
    ALTA,
    MEDIA,
    BASSA;

    companion object {
        fun compute(title: String, pubDate: Long, hasImage: Boolean): EvidenzaLevel {
            val ageHours = ((System.currentTimeMillis() - pubDate).coerceAtLeast(0L)) / 3_600_000f
            return when {
                ageHours <= 6f && hasImage -> ALTA
                ageHours <= 24f || hasImage -> MEDIA
                else -> BASSA
            }
        }
    }
}

enum class SwipeAction {
    TOGGLE_FAVORITE,
    REMOVE,
    NONE
}

@Entity(
    tableName = "feeds",
    indices = [Index(value = ["feedUrl"], unique = true)]
)
data class FeedEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String? = null,
    val link: String,
    val feedUrl: String,
    val imageUrl: String? = null,
    val lastFetched: Long? = null,
    val lastArticleDate: Long? = null,
    val error: String? = null,
    val lastRefreshStatus: String? = null, // "success" | "error"
    val etag: String? = null,
    val lastModified: String? = null
)

@Entity(
    tableName = "articles",
    indices = [
        Index(value = ["feedId"]),
        Index(value = ["pubDate"]),
        Index(value = ["isRead"]),
        Index(value = ["isFavorite"]),
        Index(value = ["link"]),
        Index(value = ["isFavorite", "pubDate"]),
        Index(value = ["isRead", "pubDate"]),
        Index(value = ["feedId", "isRead", "pubDate"])
    ]
)
data class ArticleEntity(
    @PrimaryKey val id: String,
    val feedId: String,
    val title: String,
    val link: String,
    val pubDate: Long,
    val contentSnippet: String? = null,
    val content: String? = null,
    val imageUrl: String? = null,
    val profileImageUrl: String? = null,
    val postImageUrlsJson: String? = null,
    val isRead: Boolean = false,
    val readAt: Long? = null,
    val isFavorite: Boolean = false,
    val evidenza: EvidenzaLevel = EvidenzaLevel.MEDIA
)

@Entity(
    tableName = "subreddits",
    indices = [Index(value = ["name"], unique = true)]
)
data class SubredditEntity(
    @PrimaryKey val id: String,
    val name: String,
    val iconUrl: String? = null,
    val addedAt: Long,
    val lastFetched: Long? = null,
    val etag: String? = null,
    val lastModified: String? = null
)

@Entity(
    tableName = "reddit_posts",
    indices = [
        Index(value = ["subredditId"]),
        Index(value = ["subredditName"]),
        Index(value = ["createdUtc"]),
        Index(value = ["isRead"]),
        Index(value = ["isFavorite"]),
        Index(value = ["isFavorite", "createdUtc"]),
        Index(value = ["isRead", "createdUtc"]),
        Index(value = ["subredditId", "isRead", "createdUtc"])
    ]
)
data class RedditPostEntity(
    @PrimaryKey val id: String,
    val originalId: String? = null,
    val subredditId: String,
    val subredditName: String,
    val title: String,
    val author: String,
    val url: String,
    val permalink: String,
    val score: Int,
    val numComments: Int,
    val createdUtc: Long,
    val selftextHtml: String? = null,
    val imageUrl: String? = null,
    val isRead: Boolean = false,
    val readAt: Long? = null,
    val isFavorite: Boolean = false
)

@Entity(tableName = "article_contents")
data class ArticleContentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val contentHtml: String,
    val textContent: String,
    val length: Int,
    val excerpt: String,
    val byline: String,
    val siteName: String,
    val isScraped: Boolean = false
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: String = "user_settings",
    val swipeLeftAction: SwipeAction = SwipeAction.NONE,
    val swipeRightAction: SwipeAction = SwipeAction.NONE,
    val fontSize: String = "large", // "medium" | "large"
    val refreshIntervalMinutes: Int = 240,
    val themeColorHex: String = "#4F46E5",
    val autoCheckUpdates: Boolean = false,
    val themeMode: String = "dark",
    val pureBlack: Boolean = true,
    val redditRetentionDays: Int = 3,
    val articleRetentionDays: Int = 3
)

@Entity(
    tableName = "refresh_logs",
    indices = [Index(value = ["timestamp"])]
)
data class RefreshLogEntity(
    @PrimaryKey val id: String,
    val timestamp: Long,
    val status: String, // "success" | "error"
    val message: String? = null,
    val feedId: String? = null
)

@Entity(tableName = "kv")
data class KvEntity(
    @PrimaryKey val id: String,
    val value: String
)
