package com.flusso.app.features.podcasts.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Standard ContentProvider serving podcast artwork to Android Auto and system media sessions
 * via content:// URIs.
 *
 * Android Auto runs in a separate process that cannot resolve remote https:// URIs through
 * ContentResolver. This provider caches artwork locally on disk and securely streams it via
 * ParcelFileDescriptor, ensuring thumbnails appear in browse lists (Coda, Recenti) and
 * remain accessible even during offline moments.
 */
class PodcastArtworkProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.flusso.app.podcast.artwork"
        private const val CACHE_SUBDIR = "podcast_artwork_cache"
        private const val MAX_CACHE_FILES = 250

        private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun getArtworkContentUri(context: Context, httpUrl: String?): Uri? {
            val trimmed = httpUrl?.trim().orEmpty()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            return runCatching {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                Uri.parse("content://$AUTHORITY/art?url=$encoded")
            }.getOrNull()
        }

        fun prefetchArtworks(context: Context, urls: List<String>) {
            val validUrls = urls.map { it.trim() }
                .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
                .distinct()
            if (validUrls.isEmpty()) return

            prefetchScope.launch {
                val cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { if (!exists()) mkdirs() }
                for (url in validUrls) {
                    val targetFile = File(cacheDir, "${hashKey(url)}.jpg")
                    if (targetFile.exists() && targetFile.length() > 0) continue

                    runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "Flusso2/1.1 (Android Auto Artwork Prefetch)")
                            .build()
                        FlussoHttpClient.okHttp.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val bytes = resp.body?.bytes()
                                if (bytes != null && bytes.isNotEmpty()) {
                                    val tempFile = File(cacheDir, "${targetFile.name}.tmp")
                                    FileOutputStream(tempFile).use { it.write(bytes) }
                                    tempFile.renameTo(targetFile)
                                }
                            }
                        }
                    }
                }
                trimCacheIfNeeded(cacheDir)
            }
        }

        private fun hashKey(url: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest(url.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun trimCacheIfNeeded(cacheDir: File) {
            runCatching {
                val files = cacheDir.listFiles() ?: return@runCatching
                if (files.size > MAX_CACHE_FILES) {
                    files.sortedBy { it.lastModified() }
                        .take(files.size - MAX_CACHE_FILES)
                        .forEach { it.delete() }
                }
            }
        }
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: throw FileNotFoundException("Context is null")
        val rawParam = uri.getQueryParameter("url")
        val rawUrl = if (!rawParam.isNullOrBlank()) {
            runCatching { URLDecoder.decode(rawParam, "UTF-8") }.getOrDefault(rawParam)
        } else {
            uri.lastPathSegment
        }?.trim()

        if (rawUrl.isNullOrBlank() ||
            (!rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true))
        ) {
            throw FileNotFoundException("Invalid or missing url parameter in $uri")
        }

        val cacheDir = File(ctx.cacheDir, CACHE_SUBDIR).apply { if (!exists()) mkdirs() }
        val filename = "${hashKey(rawUrl)}.jpg"
        val targetFile = File(cacheDir, filename)

        // 1. Serve immediately from disk cache (fast & offline-ready)
        if (targetFile.exists() && targetFile.length() > 0) {
            return ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        // 2. Fetch from network and persist to disk
        runCatching {
            val req = Request.Builder()
                .url(rawUrl)
                .header("User-Agent", "Flusso2/1.1 (Android Auto Artwork Loader)")
                .build()
            FlussoHttpClient.okHttp.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bytes = resp.body?.bytes()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val tempFile = File(cacheDir, "$filename.tmp")
                        FileOutputStream(tempFile).use { it.write(bytes) }
                        tempFile.renameTo(targetFile)
                        trimCacheIfNeeded(cacheDir)
                    }
                }
            }
        }

        if (targetFile.exists() && targetFile.length() > 0) {
            return ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        throw FileNotFoundException("Artwork not available for $rawUrl")
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
