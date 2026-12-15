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

    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM articles WHERE isFavorite = 1")
    fun observeSavedCount(): Flow<Int>

    @Query("SELECT * FROM articles")
    suspend fun getAll(): List<ArticleEntity>

    @Query("SELECT * FROM articles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(articles: List<ArticleEntity>)

    @Query("UPDATE articles SET isRead = :isRead, readAt = :readAt WHERE id = :id")
    suspend fun setRead(id: String, isRead: Boolean, readAt: Long?)

    @Query("UPDATE articles SET isRead = 1, readAt = :readAt WHERE id IN (:ids) AND isRead = 0")
    suspend fun markIdsAsRead(ids: List<String>, readAt: Long)

    @Query("UPDATE articles SET isRead = 1, readAt = :readAt WHERE isRead = 0")
    suspend fun markAllAsRead(readAt: Long)

    @Query("UPDATE articles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean)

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

    @Query("SELECT COUNT(*) FROM reddit_posts WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM reddit_posts")
    suspend fun getAll(): List<RedditPostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(posts: List<RedditPostEntity>)

    @Query("UPDATE reddit_posts SET isRead = :isRead, readAt = :readAt WHERE id = :id")
    suspend fun setRead(id: String, isRead: Boolean, readAt: Long?)

    @Query("UPDATE reddit_posts SET isRead = 1, readAt = :readAt WHERE id IN (:ids) AND isRead = 0")
    suspend fun markIdsAsRead(ids: List<String>, readAt: Long)

    @Query("UPDATE reddit_posts SET isRead = 1, readAt = :readAt WHERE isRead = 0")
    suspend fun markAllAsRead(readAt: Long)

    @Query("UPDATE reddit_posts SET score = :score, numComments = :numComments WHERE id = :id")
    suspend fun updateStats(id: String, score: Int, numComments: Int)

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

    @Query("DELETE FROM article_contents WHERE id IN (SELECT id FROM articles WHERE feedId = :feedId)")
    suspend fun deleteByFeedId(feedId: String)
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
    version = 1,
    exportSchema = false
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
        articleContentDao().deleteByFeedId(feedId)
        articleDao().deleteByFeedId(feedId)
        feedDao().deleteById(feedId)
    }

    @Transaction
    open suspend fun removeSubredditCascade(subredditId: String) {
        redditPostDao().deleteBySubredditId(subredditId)
        subredditDao().deleteById(subredditId)
    }

    companion object {
        @Volatile
        private var INSTANCE: FlussoDatabase? = null

        fun getInstance(context: Context): FlussoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FlussoDatabase::class.java,
                    "flusso2.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
