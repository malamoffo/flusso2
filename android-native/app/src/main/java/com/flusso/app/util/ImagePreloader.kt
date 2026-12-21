package com.flusso.app.util

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest

object ImagePreloader {
    private const val MAX_TRACKED = 400
    private val enqueued = LinkedHashSet<String>()

    fun prefetchUrls(context: Context, urls: List<String?>, limit: Int = 20) {
        if (urls.isEmpty() || limit <= 0) return
        val appContext = context.applicationContext
        val imageLoader = runCatching { SingletonImageLoader.get(appContext) }.getOrNull() ?: return

        var queuedCount = 0
        for (raw in urls) {
            if (queuedCount >= limit) break
            val url = raw?.trim().orEmpty()
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                continue
            }
            val shouldEnqueue = synchronized(enqueued) {
                if (url in enqueued) {
                    false
                } else {
                    if (enqueued.size >= MAX_TRACKED) {
                        val first = enqueued.iterator()
                        if (first.hasNext()) {
                            first.next()
                            first.remove()
                        }
                    }
                    enqueued.add(url)
                    true
                }
            }
            if (!shouldEnqueue) continue

            val request = ImageRequest.Builder(appContext)
                .data(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(CachePolicy.ENABLED)
                .build()
            imageLoader.enqueue(request)
            queuedCount++
        }
    }
}
