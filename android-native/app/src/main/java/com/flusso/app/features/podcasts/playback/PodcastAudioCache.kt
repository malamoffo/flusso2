package com.flusso.app.features.podcasts.playback

import android.content.Context
import android.net.Uri
import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Persistent disk cache for full podcast episode audio files so that
 * playback started online is automatically downloaded in the background
 * and available offline across app restarts.
 */
object PodcastAudioCache {
    private const val CACHE_DIR_NAME = "podcast_audio_cache"
    private const val MAX_CACHE_BYTES = 1_500L * 1024L * 1024L // 1.5 GB
    private const val MIN_VALID_BYTES = 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    private fun cacheDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, CACHE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun keyForUrl(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun fileForUrl(context: Context, url: String): File {
        return File(cacheDir(context), "${keyForUrl(url)}.audio")
    }

    fun getCachedFile(context: Context, audioUrl: String?): File? {
        val clean = audioUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
        val file = fileForUrl(context, clean)
        if (file.exists() && file.length() > MIN_VALID_BYTES) {
            runCatching { file.setLastModified(System.currentTimeMillis()) }
            return file
        }
        return null
    }

    fun getPlayableUri(context: Context, audioUrl: String): Uri {
        val local = getCachedFile(context, audioUrl)
        return if (local != null) Uri.fromFile(local) else Uri.parse(audioUrl)
    }

    fun prefetch(context: Context, audioUrl: String?) {
        val clean = audioUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return
        val appCtx = context.applicationContext
        if (getCachedFile(appCtx, clean) != null) return
        if (!inFlight.add(clean)) return

        scope.launch {
            val target = fileForUrl(appCtx, clean)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            try {
                val client = FlussoHttpClient.okHttp.newBuilder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(90, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .build()
                val req = okhttp3.Request.Builder()
                    .url(clean)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) FlussoPodcastAudio/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@launch
                    val body = resp.body ?: return@launch
                    val contentType = body.contentType()?.type?.lowercase().orEmpty()
                    if (contentType == "text") return@launch
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                            }
                            output.flush()
                        }
                    }
                    if (tmp.exists() && tmp.length() > MIN_VALID_BYTES) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        runCatching { target.setLastModified(System.currentTimeMillis()) }
                        trimCacheIfNeeded(appCtx)
                    } else {
                        tmp.delete()
                    }
                }
            } catch (_: Throwable) {
                runCatching { tmp.delete() }
            } finally {
                inFlight.remove(clean)
            }
        }
    }

    fun delete(context: Context, audioUrl: String?) {
        val clean = audioUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return
        runCatching {
            val file = fileForUrl(context.applicationContext, clean)
            if (file.exists()) file.delete()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun trimCacheIfNeeded(context: Context) {
        runCatching {
            val dir = cacheDir(context)
            val all = dir.listFiles()?.toList().orEmpty()
            // Remove orphan .tmp files older than 30 min
            val staleCutoff = System.currentTimeMillis() - 30L * 60L * 1000L
            all.filter { it.name.endsWith(".tmp") && it.lastModified() < staleCutoff }.forEach { it.delete() }

            val audioFiles = all.filter { it.isFile && it.name.endsWith(".audio") }
            var total = audioFiles.sumOf { it.length() }
            if (total <= MAX_CACHE_BYTES) return

            for (f in audioFiles.sortedBy { it.lastModified() }) {
                if (total <= MAX_CACHE_BYTES) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }
}
