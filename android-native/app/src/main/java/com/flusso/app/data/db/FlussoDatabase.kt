package com.flusso.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.flusso.app.data.model.ArticleContentEntity
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.KvEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.model.SwipeAction
import kotlinx.coroutines.flow.Flow

class FlussoConverters {
    @TypeConverter
    fun fromEvidenza(value: EvidenzaLevel): String = value.name

    @TypeConverter
    fun toEvidenza(value: String): EvidenzaLevel =
        runCatching { EvidenzaLevel.valueOf(value) }.getOrDefault(EvidenzaLevel.MEDIA)

    @TypeConverter
    fun fromSwipeAction(value: SwipeAction): String = value.name

    @TypeConverter
    fun toSwipeAction(value: String): SwipeAction =
        runCatching { SwipeAction.valueOf(value) }.getOrDefault(SwipeAction.NONE)
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feeds ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM feeds")
    suspend fun getAll(): List<FeedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(feeds: List<FeedEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(feed: FeedEntity)

    @Query("DELETE FROM feeds WHERE id = :feedId")
    suspend fun deleteById(feedId: String)
}

@Dao
interface ArticleDao {
    @Query("SELECT * FROM articles ORDER BY pubDate DESC, id DESC")
    fun observeAll(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE (:unreadOnly = 0 OR isRead = 0) AND (:feedId = 'all' OR feedId = :feedId) AND (:evidenza = 'ALL' OR evidenza = :evidenza) ORDER BY pubDate DESC, id DESC")
    fun observeInbox(unreadOnly: Boolean, feedId: String, evidenza: String): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE isFavorite = 1 ORDER BY pubDate DESC, id DESC")
    fun observeSaved(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE title LIKE '%' || :query || '%' OR contentSnippet LIKE '%' || :query || '%' ORDER BY pubDate DESC")
    fun searchArticles(query: String): Flow<List<ArticleEntity>>

    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE isFavorite = 1")
    fun observeSavedCount(): Flow<Int>

    @Query("SELECT * FROM articles")
    suspend fun getAll(): List<ArticleEntity>

    @Query("SELECT * FROM articles ORDER BY pubDate DESC, id DESC LIMIT :limit")
    suspend fun getLatest(limit: Int): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE isRead = 0 ORDER BY pubDate DESC, id DESC LIMIT :limit")
    suspend fun getUnreadLatest(limit: Int): List<ArticleEntity>

    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    suspend fun getUnreadCount(): Int

    @Query("SELECT * FROM articles WHERE isRead = 0 AND (title LIKE '%' || :query || '%' OR contentSnippet LIKE '%' || :query || '%') ORDER BY pubDate DESC, id DESC LIMIT :limit")
    suspend fun searchUnreadArticles(query: String, limit: Int): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ArticleEntity?

    @Query("SELECT * FROM articles WHERE link = :link LIMIT 1")
    suspend fun getByLink(link: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(article: ArticleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(articles: List<ArticleEntity>)

    /**
     * Atomically merges incoming sync articles without overwriting user-toggled favorite or read status.
     */
    @Transaction
    suspend fun upsertPreservingUserStatus(articles: List<ArticleEntity>) {
        for (art in articles) {
            val existing = getByLink(art.link)
            if (existing != null) {
                upsert(
                    art.copy(
                        id = existing.id,
                        isRead = existing.isRead,
                        readAt = existing.readAt,
                        isFavorite = existing.isFavorite
                    )
                )
            } else {
                upsert(art)
            }
        }
    }

    @Query("UPDATE articles SET isRead = :isRead, readAt = :readAt WHERE id = :id")
    suspend fun setRead(id: String, isRead: Boolean, readAt: Long?)

    @Query("UPDATE articles SET isRead = 1, readAt = :readAt WHERE id IN (:ids) AND isRead = 0")
    suspend fun markIdsAsRead(ids: List<String>, readAt: Long)

    @Query("UPDATE articles SET isRead = 1, readAt = :readAt WHERE isRead = 0")
    suspend fun markAllAsRead(readAt: Long)

    @Query("UPDATE articles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean)

    @Query("DELETE FROM articles WHERE feedId = :feedId AND isFavorite = 0")
    suspend fun deleteNonFavoritesByFeedId(feedId: String)

    @Query("DELETE FROM articles WHERE feedId = :feedId")
    suspend fun deleteByFeedId(feedId: String)

    @Query("DELETE FROM articles WHERE isFavorite = 0 AND pubDate < :threshold")
    suspend fun deleteOldNonFavorites(threshold: Long)
}

@Dao
interface SubredditDao {
    @Query("SELECT * FROM subreddits ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SubredditEntity>>

    @Query("SELECT * FROM subreddits")
    suspend fun getAll(): List<SubredditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(subreddit: SubredditEntity)

    @Query("DELETE FROM subreddits WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface RedditPostDao {
    @Query("SELECT * FROM reddit_posts ORDER BY createdUtc DESC")
    fun observeAll(): Flow<List<RedditPostEntity>>

    @Query("SELECT * FROM reddit_posts WHERE (:subredditName = 'all' OR subredditName = :subredditName COLLATE NOCASE) ORDER BY createdUtc DESC")
    fun observeBySubreddit(subredditName: String): Flow<List<RedditPostEntity>>

    @Query("SELECT COUNT(*) FROM reddit_posts WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM reddit_posts")
    suspend fun getAll(): List<RedditPostEntity>

    @Query("SELECT * FROM reddit_posts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RedditPostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(post: RedditPostEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(posts: List<RedditPostEntity>)

    /**
     * Atomically merges incoming reddit posts without overwriting user-toggled favorite or read status.
     */
    @Transaction
    suspend fun upsertPreservingUserStatus(posts: List<RedditPostEntity>) {
        for (post in posts) {
            val existing = getById(post.id)
            if (existing != null) {
                upsert(
                    post.copy(
                        score = maxOf(post.score, existing.score),
                        numComments = maxOf(post.numComments, existing.numComments),
                        isRead = existing.isRead,
                        readAt = existing.readAt,
                        isFavorite = existing.isFavorite
                    )
                )
            } else {
                upsert(post)
            }
        }
    }

    @Query("UPDATE reddit_posts SET isRead = :isRead, readAt = :readAt WHERE id = :id")
    suspend fun setRead(id: String, isRead: Boolean, readAt: Long?)

    @Query("UPDATE reddit_posts SET isRead = 1, readAt = :readAt WHERE id IN (:ids) AND isRead = 0")
    suspend fun markIdsAsRead(ids: List<String>, readAt: Long)

    @Query("UPDATE reddit_posts SET isRead = 1, readAt = :readAt WHERE isRead = 0")
    suspend fun markAllAsRead(readAt: Long)

    @Query("UPDATE reddit_posts SET score = :score, numComments = :numComments WHERE id = :id")
    suspend fun updateStats(id: String, score: Int, numComments: Int)

    @Query("DELETE FROM reddit_posts WHERE subredditId = :subredditId AND isFavorite = 0")
    suspend fun deleteNonFavoritesBySubredditId(subredditId: String)

    @Query("DELETE FROM reddit_posts WHERE subredditId = :subredditId")
    suspend fun deleteBySubredditId(subredditId: String)

    @Query("DELETE FROM reddit_posts WHERE isFavorite = 0 AND createdUtc < :threshold")
    suspend fun deleteOldNonFavorites(threshold: Long)
}

@Dao
interface ArticleContentDao {
    @Query("SELECT * FROM article_contents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ArticleContentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(content: ArticleContentEntity)

    @Query("DELETE FROM article_contents WHERE id IN (SELECT id FROM articles WHERE feedId = :feedId AND isFavorite = 0)")
    suspend fun deleteNonFavoritesByFeedId(feedId: String)

    @Query("DELETE FROM article_contents WHERE id IN (SELECT id FROM articles WHERE feedId = :feedId)")
    suspend fun deleteByFeedId(feedId: String)

    @Query("DELETE FROM article_contents")
    suspend fun clearAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 'user_settings' LIMIT 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 'user_settings' LIMIT 1")
    suspend fun getSettings(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(settings: SettingsEntity)
}

@Dao
interface RefreshLogDao {
    @Query("SELECT * FROM refresh_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeLogs(): Flow<List<RefreshLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<RefreshLogEntity>)

    @Query("DELETE FROM refresh_logs")
    suspend fun clear()
}

@Dao
interface KvDao {
    @Query("SELECT value FROM kv WHERE id = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: KvEntity)
}

@Database(
    entities = [
        FeedEntity::class,
        ArticleEntity::class,
        SubredditEntity::class,
        RedditPostEntity::class,
        ArticleContentEntity::class,
        SettingsEntity::class,
        RefreshLogEntity::class,
        KvEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(FlussoConverters::class)
abstract class FlussoDatabase : RoomDatabase() {
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun subredditDao(): SubredditDao
    abstract fun redditPostDao(): RedditPostDao
    abstract fun articleContentDao(): ArticleContentDao
    abstract fun settingsDao(): SettingsDao
    abstract fun refreshLogDao(): RefreshLogDao
    abstract fun kvDao(): KvDao

    @Transaction
    open suspend fun removeFeedCascade(feedId: String) {
        articleContentDao().deleteNonFavoritesByFeedId(feedId)
        articleDao().deleteNonFavoritesByFeedId(feedId)
        feedDao().deleteById(feedId)
    }

    @Transaction
    open suspend fun removeSubredditCascade(subredditId: String) {
        redditPostDao().deleteNonFavoritesBySubredditId(subredditId)
        subredditDao().deleteById(subredditId)
    }

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isFavorite_pubDate` ON `articles` (`isFavorite`, `pubDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead_pubDate` ON `articles` (`isRead`, `pubDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_feedId_isRead_pubDate` ON `articles` (`feedId`, `isRead`, `pubDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reddit_posts_isFavorite_createdUtc` ON `reddit_posts` (`isFavorite`, `createdUtc`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reddit_posts_isRead_createdUtc` ON `reddit_posts` (`isRead`, `createdUtc`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reddit_posts_subredditId_isRead_createdUtc` ON `reddit_posts` (`subredditId`, `isRead`, `createdUtc`)")
            }
        }

        @Volatile
        private var INSTANCE: FlussoDatabase? = null

        fun getInstance(context: Context): FlussoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FlussoDatabase::class.java,
                    "flusso2.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
