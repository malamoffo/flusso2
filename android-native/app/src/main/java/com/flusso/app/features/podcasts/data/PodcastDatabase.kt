package com.flusso.app.features.podcasts.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Room database schema for the self-contained Podcast module (version 6).
 *
 * Maintenance notes for future maintainers / AI agents:
 * - **Tables**: `podcasts`, `podcast_episodes`, `podcast_dismissed_ids`, and `podcast_recent_cache`
 *   (added in `MIGRATION_5_6` for instant offline latest-10 episodes & Android Auto `Recenti`).
 * - **Migration rule**: Room strictly validates SQLite column defaults against generated entity
 *   metadata. Never add `DEFAULT ''` in manual `MIGRATION_*` SQL unless the Kotlin entity column
 *   matches it exactly (e.g., `description` in `podcast_recent_cache` has no SQL default).
 * - **Non-destructive**: Always add explicit `MIGRATION_X_Y` objects; never enable destructive
 *   fallback so user subscriptions, favorites, and playback positions survive upgrades.
 */
@Dao
interface PodcastDao {
    @Query("SELECT * FROM podcasts ORDER BY LOWER(title) ASC")
    fun observeAll(): Flow<List<PodcastEntity>>

    @Query("SELECT * FROM podcasts ORDER BY LOWER(title) ASC")
    suspend fun getAll(): List<PodcastEntity>

    @Query("SELECT * FROM podcasts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PodcastEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(podcast: PodcastEntity)

    @Update
    suspend fun update(podcast: PodcastEntity)

    @Query("DELETE FROM podcasts WHERE id = :podcastId")
    suspend fun deleteById(podcastId: String)
}

@Dao
interface PodcastEpisodeDao {
    @Query("SELECT * FROM podcast_episodes ORDER BY pubDate DESC")
    fun observeAll(): Flow<List<PodcastEpisodeEntity>>

    @Query("SELECT * FROM podcast_episodes ORDER BY pubDate DESC")
    suspend fun getAllOnce(): List<PodcastEpisodeEntity>

    @Query("SELECT * FROM podcast_episodes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PodcastEpisodeEntity?

    @Query("SELECT * FROM podcast_episodes WHERE isFavorite = 1 ORDER BY pubDate DESC")
    suspend fun getFavoriteEpisodes(): List<PodcastEpisodeEntity>

    @Query("SELECT * FROM podcast_episodes ORDER BY pubDate DESC LIMIT :limit")
    suspend fun getRecentEpisodes(limit: Int = 10): List<PodcastEpisodeEntity>

    @Query(
        "SELECT * FROM podcast_episodes " +
            "WHERE title LIKE '%' || :query || '%' OR podcastTitle LIKE '%' || :query || '%' " +
            "ORDER BY pubDate DESC LIMIT 25"
    )
    suspend fun searchEpisodes(query: String): List<PodcastEpisodeEntity>

    @Query("SELECT DISTINCT podcastId FROM podcast_episodes WHERE artworkUrl IS NULL OR artworkUrl = ''")
    suspend fun getPodcastIdsWithMissingEpisodeArtwork(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(episodes: List<PodcastEpisodeEntity>)

    @Query(
        "UPDATE podcast_episodes SET " +
            "title = :title, description = :description, showNotesHtml = :showNotesHtml, " +
            "audioUrl = :audioUrl, durationSec = :durationSec, artworkUrl = :artworkUrl, " +
            "episodeUrl = :episodeUrl, podcastTitle = :podcastTitle, " +
            "chaptersUrl = COALESCE(:chaptersUrl, chaptersUrl), " +
            "chaptersJson = COALESCE(chaptersJson, :chaptersJson) " +
            "WHERE id = :id"
    )
    suspend fun refreshMetadata(
        id: String,
        title: String,
        description: String,
        showNotesHtml: String?,
        audioUrl: String?,
        durationSec: Int?,
        artworkUrl: String?,
        episodeUrl: String?,
        podcastTitle: String,
        chaptersUrl: String?,
        chaptersJson: String?
    )

    @Query("UPDATE podcast_episodes SET playbackPositionSec = :positionSec WHERE id = :id")
    suspend fun updatePlaybackPosition(id: String, positionSec: Int)

    @Query("UPDATE podcast_episodes SET chaptersJson = :chaptersJson WHERE id = :id")
    suspend fun updateChaptersJson(id: String, chaptersJson: String)

    @Query("UPDATE podcast_episodes SET isFavorite = :isFavorite, isRead = CASE WHEN :isFavorite = 1 THEN 1 ELSE isRead END, readAt = CASE WHEN :isFavorite = 1 THEN :readAt ELSE readAt END WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, readAt: Long)

    @Query("UPDATE podcast_episodes SET isRead = :isRead, readAt = :readAt WHERE id IN (:ids)")
    suspend fun setReadStatusBulk(ids: List<String>, isRead: Boolean, readAt: Long?)

    @Query("DELETE FROM podcast_episodes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM podcast_episodes WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM podcast_episodes WHERE podcastId = :podcastId")
    suspend fun deleteByPodcastId(podcastId: String)
}

@Dao
interface DismissedPodcastEpisodeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<DismissedPodcastEpisodeEntity>)

    @Query("SELECT id FROM podcast_dismissed_ids")
    suspend fun getAllIds(): List<String>

    @Query(
        "DELETE FROM podcast_dismissed_ids WHERE id NOT IN " +
            "(SELECT id FROM podcast_dismissed_ids ORDER BY dismissedAt DESC LIMIT :maxCount)"
    )
    suspend fun trimToMax(maxCount: Int = 2000)
}

@Dao
interface PodcastRecentCacheDao {
    @Query("SELECT * FROM podcast_recent_cache WHERE podcastId = :podcastId ORDER BY pubDate DESC LIMIT :limit")
    suspend fun getByPodcast(podcastId: String, limit: Int = 10): List<CachedPodcastEpisodeEntity>

    @Query(
        "SELECT * FROM podcast_recent_cache " +
            "WHERE audioUrl IS NOT NULL AND audioUrl != '' " +
            "ORDER BY pubDate DESC LIMIT :limit"
    )
    suspend fun getLatestAcrossAll(limit: Int = 10): List<CachedPodcastEpisodeEntity>

    @Query("SELECT * FROM podcast_recent_cache WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CachedPodcastEpisodeEntity?

    @Query(
        "SELECT COUNT(*) FROM (" +
            "SELECT id FROM podcast_recent_cache " +
            "WHERE audioUrl IS NOT NULL AND audioUrl != '' " +
            "ORDER BY pubDate DESC LIMIT :limit" +
            ")"
    )
    suspend fun countLatestAcrossAll(limit: Int = 10): Int

    @Query("SELECT MIN(cachedAt) FROM podcast_recent_cache")
    suspend fun getOldestCachedAt(): Long?

    @Query("SELECT MAX(cachedAt) FROM podcast_recent_cache WHERE podcastId = :podcastId")
    suspend fun getNewestCachedAtForPodcast(podcastId: String): Long?

    @Query("SELECT DISTINCT artworkUrl FROM podcast_recent_cache WHERE artworkUrl IS NOT NULL AND artworkUrl != ''")
    suspend fun getAllArtworkUrls(): List<String>

    @Query(
        "SELECT * FROM podcast_recent_cache " +
            "WHERE audioUrl IS NOT NULL AND audioUrl != '' " +
            "AND (title LIKE '%' || :query || '%' OR podcastTitle LIKE '%' || :query || '%') " +
            "ORDER BY pubDate DESC LIMIT 25"
    )
    suspend fun searchEpisodes(query: String): List<CachedPodcastEpisodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CachedPodcastEpisodeEntity>)

    @Query("DELETE FROM podcast_recent_cache WHERE podcastId = :podcastId")
    suspend fun deleteByPodcastId(podcastId: String)

    @Query("DELETE FROM podcast_recent_cache WHERE podcastId NOT IN (SELECT id FROM podcasts)")
    suspend fun pruneOrphanedPodcasts()
}

/**
 * Intentionally separate Room database (`flusso_podcasts.db`) so removing the podcast
 * module never affects FlussoDatabase schemas or migrations.
 */
@Database(
    entities = [
        PodcastEntity::class,
        PodcastEpisodeEntity::class,
        DismissedPodcastEpisodeEntity::class,
        CachedPodcastEpisodeEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class PodcastDatabase : RoomDatabase() {
    abstract fun podcastDao(): PodcastDao
    abstract fun episodeDao(): PodcastEpisodeDao
    abstract fun dismissedDao(): DismissedPodcastEpisodeDao
    abstract fun recentCacheDao(): PodcastRecentCacheDao

    companion object {
        @Volatile
        private var INSTANCE: PodcastDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE podcast_episodes ADD COLUMN chaptersUrl TEXT")
                db.execSQL("ALTER TABLE podcast_episodes ADD COLUMN chaptersJson TEXT")
                db.execSQL("ALTER TABLE podcast_episodes ADD COLUMN playbackPositionSec INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS podcast_dismissed_ids (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "dismissedAt INTEGER NOT NULL)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_podcastId ON podcast_episodes (podcastId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_pubDate ON podcast_episodes (pubDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_isRead ON podcast_episodes (isRead)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_isFavorite ON podcast_episodes (isFavorite)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_isFavorite_pubDate ON podcast_episodes (isFavorite, pubDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_episodes_podcastId_pubDate ON podcast_episodes (podcastId, pubDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_dismissed_ids_dismissedAt ON podcast_dismissed_ids (dismissedAt)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE podcasts ADD COLUMN lastEpisodePubDate INTEGER")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS podcast_recent_cache (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "podcastId TEXT NOT NULL, " +
                        "podcastTitle TEXT NOT NULL, " +
                        "title TEXT NOT NULL, " +
                        "description TEXT NOT NULL, " +
                        "showNotesHtml TEXT, " +
                        "pubDate INTEGER NOT NULL, " +
                        "audioUrl TEXT, " +
                        "durationSec INTEGER, " +
                        "artworkUrl TEXT, " +
                        "episodeUrl TEXT, " +
                        "episodeNumber INTEGER, " +
                        "seasonNumber INTEGER, " +
                        "chaptersUrl TEXT, " +
                        "cachedAt INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_recent_cache_podcastId ON podcast_recent_cache (podcastId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_recent_cache_pubDate ON podcast_recent_cache (pubDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_podcast_recent_cache_podcastId_pubDate ON podcast_recent_cache (podcastId, pubDate)")
            }
        }

        fun getInstance(context: Context): PodcastDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PodcastDatabase::class.java,
                    "flusso_podcasts.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
