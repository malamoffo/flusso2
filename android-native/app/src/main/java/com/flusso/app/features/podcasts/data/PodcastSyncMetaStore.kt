package com.flusso.app.features.podcasts.data

import android.content.Context
import org.json.JSONObject

/**
 * Lightweight SharedPreferences store for per-podcast sync throttling & resilience metadata.
 * Kept outside Room to avoid unnecessary schema migrations while surviving app restarts.
 *
 * Policies (parity with Web `podcastEngine.ts`):
 * - **Cooldown** ([COOLDOWN_MS] = 15 min): skips automatic startup refresh and detail-open fetch
 *   when a podcast was already checked successfully recently. Manual refresh always bypasses it.
 * - **Negative directory cache** ([DIRECTORY_MISS_TTL_MS] = 7 days): avoids repeatedly querying
 *   Apple Podcasts / Spreaker at startup for raw RSS feeds with no match.
 * - **Exponential backoff** ([BACKOFF_STEPS_MS]): slows automatic retries on broken feeds
 *   (`15m -> 1h -> 4h -> 12h -> 24h`) and resets immediately on success.
 */
object PodcastSyncMetaStore {
    private const val PREFS_NAME = "flusso_podcasts_sync_meta"
    private const val KEY_MAP = "meta_map_v1"

    const val COOLDOWN_MS = 15L * 60L * 1000L
    const val DIRECTORY_MISS_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private val BACKOFF_STEPS_MS = longArrayOf(
        15L * 60L * 1000L,
        60L * 60L * 1000L,
        4L * 60L * 60L * 1000L,
        12L * 60L * 60L * 1000L,
        24L * 60L * 60L * 1000L
    )

    data class Entry(
        val lastSuccessAt: Long = 0L,
        val lastDirMissAt: Long = 0L,
        val consecutiveFailures: Int = 0,
        val nextRetryAt: Long = 0L
    )

    private val lock = Any()

    private fun readAll(context: Context): JSONObject {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MAP, null) ?: return JSONObject()
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    private fun writeAll(context: Context, root: JSONObject) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MAP, root.toString())
            .apply()
    }

    fun getEntry(context: Context?, podcastId: String): Entry {
        if (context == null || podcastId.isBlank()) return Entry()
        synchronized(lock) {
            val obj = readAll(context).optJSONObject(podcastId) ?: return Entry()
            return Entry(
                lastSuccessAt = obj.optLong("lastSuccessAt", 0L),
                lastDirMissAt = obj.optLong("lastDirMissAt", 0L),
                consecutiveFailures = obj.optInt("consecutiveFailures", 0),
                nextRetryAt = obj.optLong("nextRetryAt", 0L)
            )
        }
    }

    fun shouldSkipAutoRefresh(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = getEntry(context, podcastId)
        if (entry.nextRetryAt > nowMs) return true
        if (entry.lastSuccessAt > 0L && (nowMs - entry.lastSuccessAt) in 0L until COOLDOWN_MS) return true
        return false
    }

    fun isWithinDetailCooldown(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = getEntry(context, podcastId)
        return entry.lastSuccessAt > 0L && (nowMs - entry.lastSuccessAt) in 0L until COOLDOWN_MS
    }

    fun shouldSkipDirectoryLookup(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = getEntry(context, podcastId)
        return entry.lastDirMissAt > 0L && (nowMs - entry.lastDirMissAt) in 0L until DIRECTORY_MISS_TTL_MS
    }

    fun recordSuccess(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()) {
        if (context == null || podcastId.isBlank()) return
        synchronized(lock) {
            val root = readAll(context)
            val prev = root.optJSONObject(podcastId)
            val next = JSONObject().apply {
                put("lastSuccessAt", nowMs)
                put("lastDirMissAt", prev?.optLong("lastDirMissAt", 0L) ?: 0L)
                put("consecutiveFailures", 0)
                put("nextRetryAt", 0L)
            }
            root.put(podcastId, next)
            writeAll(context, root)
        }
    }

    fun recordFailure(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()) {
        if (context == null || podcastId.isBlank()) return
        synchronized(lock) {
            val root = readAll(context)
            val prev = root.optJSONObject(podcastId)
            val failures = (prev?.optInt("consecutiveFailures", 0) ?: 0) + 1
            val backoffIdx = (failures - 1).coerceIn(0, BACKOFF_STEPS_MS.lastIndex)
            val next = JSONObject().apply {
                put("lastSuccessAt", prev?.optLong("lastSuccessAt", 0L) ?: 0L)
                put("lastDirMissAt", prev?.optLong("lastDirMissAt", 0L) ?: 0L)
                put("consecutiveFailures", failures)
                put("nextRetryAt", nowMs + BACKOFF_STEPS_MS[backoffIdx])
            }
            root.put(podcastId, next)
            writeAll(context, root)
        }
    }

    fun recordDirectoryMiss(context: Context?, podcastId: String, nowMs: Long = System.currentTimeMillis()) {
        if (context == null || podcastId.isBlank()) return
        synchronized(lock) {
            val root = readAll(context)
            val prev = root.optJSONObject(podcastId)
            val next = JSONObject().apply {
                put("lastSuccessAt", prev?.optLong("lastSuccessAt", 0L) ?: 0L)
                put("lastDirMissAt", nowMs)
                put("consecutiveFailures", prev?.optInt("consecutiveFailures", 0) ?: 0)
                put("nextRetryAt", prev?.optLong("nextRetryAt", 0L) ?: 0L)
            }
            root.put(podcastId, next)
            writeAll(context, root)
        }
    }

    fun clearDirectoryMiss(context: Context?, podcastId: String) {
        if (context == null || podcastId.isBlank()) return
        synchronized(lock) {
            val root = readAll(context)
            val prev = root.optJSONObject(podcastId) ?: return
            prev.put("lastDirMissAt", 0L)
            root.put(podcastId, prev)
            writeAll(context, root)
        }
    }

    fun remove(context: Context?, podcastId: String) {
        if (context == null || podcastId.isBlank()) return
        synchronized(lock) {
            val root = readAll(context)
            if (root.remove(podcastId) != null) {
                writeAll(context, root)
            }
        }
    }
}
