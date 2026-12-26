package com.flusso.app.features.podcasts.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Standard ContentProvider serving podcast artwork to Android Auto and system media sessions
 * via `content://com.flusso.app.podcast.artwork/art?url=<encoded>` URIs.
 *
 * Key invariants for future maintainers / AI agents:
 * - **Dual storage**:
 *   - `filesDir/podcast_artwork_pinned`: protected covers for subscribed shows, favorited episodes,
 *     and the cached latest-10 recent episodes per subscription. Immune to OS cache purge and LRU
 *     eviction so Android Auto always shows covers offline. Orphans are cleaned in `syncPinnedArtworks`.
 *   - `cacheDir/podcast_artwork_cache`: ephemeral covers with LRU eviction (`MAX_CACHE_FILES`).
 * - **URI decoding gotcha**: `Uri.getQueryParameter("url")` already URL-decodes once; do NOT call
 *   `URLDecoder.decode` again or URLs containing `%20`/`%2B`/`%25` will break.
 * - **Concurrency**: Uses a fixed 32-stripe lock array (`urlLocks`) indexed by hash to serialize
 *   downloads per URL without `ConcurrentHashMap.remove` race conditions. Writes go to unique
 *   temp files with atomic `renameTo` (copy fallback).
 * - **MIME & metadata**: `getType()` sniffs magic bytes (PNG/WebP/GIF/JPEG), and `query()` serves
 *   `OpenableColumns` (`DISPLAY_NAME`, `SIZE`) required by strict MediaBrowser/Auto clients.
 */
class PodcastArtworkProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.flusso.app.podcast.artwork"
        private const val PINNED_SUBDIR = "podcast_artwork_pinned"
        private const val CACHE_SUBDIR = "podcast_artwork_cache"
        private const val MAX_CACHE_FILES = 250
        private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024 // 8 MB safety cap

        private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val urlLocks = Array(32) { Any() }

        private val artworkClient by lazy {
            FlussoHttpClient.okHttp.newBuilder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun getArtworkContentUri(context: Context, httpUrl: String?): Uri? {
            val trimmed = httpUrl?.trim().orEmpty()
            if (!isHttpUrl(trimmed)) return null
            return runCatching {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                Uri.parse("content://$AUTHORITY/art?url=$encoded")
            }.getOrNull()
        }

        fun isArtworkCached(context: Context, httpUrl: String?): Boolean {
            val clean = httpUrl?.trim().orEmpty()
            if (!isHttpUrl(clean)) return false
            return findExistingFile(context.applicationContext, clean) != null
        }

        /**
         * Fire-and-forget background prefetch for artwork URLs.
         */
        fun prefetchArtworks(context: Context, urls: List<String>, pinned: Boolean = false) {
            val validUrls = sanitizeUrls(urls)
            if (validUrls.isEmpty()) return
            val appCtx = context.applicationContext
            prefetchScope.launch {
                prefetchArtworksNow(appCtx, validUrls, pinned = pinned)
            }
        }

        /**
         * Suspends until the given artwork URLs are downloaded to local disk (or promoted to pinned).
         */
        suspend fun prefetchArtworksNow(
            context: Context,
            urls: List<String>,
            pinned: Boolean = false
        ) = withContext(Dispatchers.IO) {
            val validUrls = sanitizeUrls(urls)
            if (validUrls.isEmpty()) return@withContext
            val appCtx = context.applicationContext
            val sem = Semaphore(4)
            coroutineScope {
                validUrls.map { url ->
                    async {
                        sem.withPermit {
                            ensureLocalFile(appCtx, url, pinned = pinned)
                        }
                    }
                }.awaitAll()
            }
            if (!pinned) {
                trimCacheIfNeeded(cacheDir(appCtx))
            }
        }

        /**
         * Ensures every URL in [activeUrls] is downloaded and stored in the protected pinned
         * directory, and removes orphaned pinned files no longer referenced by any subscribed show,
         * favorite episode, or cached recent episode.
         */
        suspend fun syncPinnedArtworks(
            context: Context,
            activeUrls: Collection<String>
        ) = withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val validUrls = sanitizeUrls(activeUrls)
            val activeHashes = validUrls.mapTo(HashSet(validUrls.size * 2)) { hashKey(it) }

            val sem = Semaphore(4)
            coroutineScope {
                validUrls.map { url ->
                    async {
                        sem.withPermit {
                            ensureLocalFile(appCtx, url, pinned = true)
                        }
                    }
                }.awaitAll()
            }

            // Clean up orphaned pinned files so disk usage stays bounded
            runCatching {
                val pDir = pinnedDir(appCtx)
                val staleCutoff = System.currentTimeMillis() - 30L * 60L * 1000L
                pDir.listFiles()?.forEach { file ->
                    if (!file.isFile) return@forEach
                    val name = file.name
                    if (name.endsWith(".tmp")) {
                        if (file.lastModified() < staleCutoff) file.delete()
                        return@forEach
                    }
                    val hash = name.substringBefore('.')
                    if (hash.isNotEmpty() && hash !in activeHashes) {
                        file.delete()
                    }
                }
            }
        }

        private fun isHttpUrl(url: String): Boolean {
            return url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true)
        }

        private fun sanitizeUrls(urls: Collection<String>): List<String> {
            return urls.asSequence()
                .map { it.trim() }
                .filter { isHttpUrl(it) }
                .distinct()
                .toList()
        }

        private fun pinnedDir(context: Context): File =
            File(context.applicationContext.filesDir, PINNED_SUBDIR).apply { if (!exists()) mkdirs() }

        private fun cacheDir(context: Context): File =
            File(context.applicationContext.cacheDir, CACHE_SUBDIR).apply { if (!exists()) mkdirs() }

        private fun hashKey(url: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(url.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun fileNameForHash(hash: String): String = "$hash.img"

        private fun findExistingFile(context: Context, url: String): File? {
            val hash = hashKey(url)
            val newName = fileNameForHash(hash)
            val legacyName = "$hash.jpg"

            val pDir = pinnedDir(context)
            File(pDir, newName).takeIf { it.exists() && it.length() > 0L }?.let { return it }
            File(pDir, legacyName).takeIf { it.exists() && it.length() > 0L }?.let { return it }

            val cDir = cacheDir(context)
            File(cDir, newName).takeIf { it.exists() && it.length() > 0L }?.let { return it }
            File(cDir, legacyName).takeIf { it.exists() && it.length() > 0L }?.let { return it }
            return null
        }

        private fun ensureLocalFile(context: Context, rawUrl: String, pinned: Boolean): File? {
            val hash = hashKey(rawUrl)
            val targetDir = if (pinned) pinnedDir(context) else cacheDir(context)
            val targetFile = File(targetDir, fileNameForHash(hash))

            if (targetFile.exists() && targetFile.length() > 0L) {
                return targetFile
            }

            val lock = urlLocks[(hash.hashCode() and 0x7FFFFFFF) % urlLocks.size]
            return synchronized(lock) {
                try {
                    if (targetFile.exists() && targetFile.length() > 0L) {
                        return@synchronized targetFile
                    }

                    // Promote existing cached file to pinned directory without re-downloading
                    val existing = findExistingFile(context, rawUrl)
                    if (existing != null) {
                        if (!pinned || existing.parentFile == targetDir) {
                            runCatching { existing.setLastModified(System.currentTimeMillis()) }
                            return@synchronized existing
                        }
                        val moved = runCatching {
                            existing.copyTo(targetFile, overwrite = true)
                            targetFile.takeIf { it.exists() && it.length() > 0L }
                        }.getOrNull()
                        if (moved != null) {
                            return@synchronized moved
                        }
                    }

                    val req = Request.Builder()
                        .url(rawUrl)
                        .header("User-Agent", "Flusso2/1.1 (Android Auto Artwork Loader)")
                        .build()

                    artworkClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@synchronized null
                        val body = resp.body ?: return@synchronized null
                        val contentType = body.contentType()?.type?.lowercase().orEmpty()
                        if (contentType == "text" || contentType == "application") {
                            return@synchronized null
                        }
                        val declaredLength = body.contentLength()
                        if (declaredLength > MAX_IMAGE_BYTES) return@synchronized null

                        val tempFile = File.createTempFile("art_", ".tmp", targetDir)
                        try {
                            var totalRead = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(tempFile).use { output ->
                                    val buffer = ByteArray(16 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read <= 0) break
                                        totalRead += read
                                        if (totalRead > MAX_IMAGE_BYTES) {
                                            tempFile.delete()
                                            return@synchronized null
                                        }
                                        output.write(buffer, 0, read)
                                    }
                                    output.flush()
                                }
                            }
                            if (totalRead <= 0L) {
                                tempFile.delete()
                                return@synchronized null
                            }
                            if (targetFile.exists()) targetFile.delete()
                            if (!tempFile.renameTo(targetFile)) {
                                tempFile.copyTo(targetFile, overwrite = true)
                                tempFile.delete()
                            }
                            runCatching { targetFile.setLastModified(System.currentTimeMillis()) }
                            if (!pinned) trimCacheIfNeeded(targetDir)
                            targetFile.takeIf { it.exists() && it.length() > 0L }
                        } catch (_: Throwable) {
                            runCatching { tempFile.delete() }
                            null
                        }
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }

        private fun detectMimeType(file: File?): String {
            if (file == null || !file.exists() || file.length() < 12L) return "image/jpeg"
            return runCatching {
                val header = ByteArray(12)
                FileInputStream(file).use { it.read(header) }
                when {
                    header[0] == 0x89.toByte() &&
                        header[1] == 0x50.toByte() &&
                        header[2] == 0x4E.toByte() &&
                        header[3] == 0x47.toByte() -> "image/png"
                    header[0] == 0x52.toByte() &&
                        header[1] == 0x49.toByte() &&
                        header[2] == 0x46.toByte() &&
                        header[3] == 0x46.toByte() &&
                        header[8] == 0x57.toByte() &&
                        header[9] == 0x45.toByte() &&
                        header[10] == 0x42.toByte() &&
                        header[11] == 0x50.toByte() -> "image/webp"
                    header[0] == 0x47.toByte() &&
                        header[1] == 0x49.toByte() &&
                        header[2] == 0x46.toByte() -> "image/gif"
                    else -> "image/jpeg"
                }
            }.getOrDefault("image/jpeg")
        }

        private fun trimCacheIfNeeded(dir: File) {
            runCatching {
                val all = dir.listFiles()?.toList().orEmpty()
                val staleCutoff = System.currentTimeMillis() - 30L * 60L * 1000L
                all.filter { it.name.endsWith(".tmp") && it.lastModified() < staleCutoff }
                    .forEach { it.delete() }

                val files = all.filter { it.isFile && !it.name.endsWith(".tmp") }
                if (files.size > MAX_CACHE_FILES) {
                    files.sortedBy { it.lastModified() }
                        .take(files.size - MAX_CACHE_FILES)
                        .forEach { it.delete() }
                }
            }
        }
    }

    override fun onCreate(): Boolean = true

    private fun extractUrlFromUri(uri: Uri): String? {
        // uri.getQueryParameter already URL-decodes exactly once; do NOT call URLDecoder.decode again.
        val raw = uri.getQueryParameter("url")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: uri.lastPathSegment?.trim()
        return raw?.takeIf { isHttpUrl(it) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (!mode.contains("r")) {
            throw SecurityException("PodcastArtworkProvider is read-only")
        }
        val ctx = context ?: throw FileNotFoundException("Context is null")
        val rawUrl = extractUrlFromUri(uri)
            ?: throw FileNotFoundException("Invalid or missing url parameter in $uri")

        // 1. Fast path: already cached on disk (pinned or ephemeral)
        val existing = findExistingFile(ctx, rawUrl)
        if (existing != null) {
            runCatching { existing.setLastModified(System.currentTimeMillis()) }
            return ParcelFileDescriptor.open(existing, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        // 2. Fallback: fetch from network safely with per-URL lock and atomic replace
        val downloaded = ensureLocalFile(ctx, rawUrl, pinned = false)
            ?: throw FileNotFoundException("Artwork not available for $rawUrl")

        return ParcelFileDescriptor.open(downloaded, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val rawUrl = extractUrlFromUri(uri) ?: return null
        val file = findExistingFile(ctx, rawUrl) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun getType(uri: Uri): String {
        val ctx = context ?: return "image/jpeg"
        val rawUrl = extractUrlFromUri(uri) ?: return "image/jpeg"
        val file = findExistingFile(ctx, rawUrl)
        return detectMimeType(file)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
