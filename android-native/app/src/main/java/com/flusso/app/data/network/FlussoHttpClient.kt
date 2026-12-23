package com.flusso.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

data class FetchResult(
    val body: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val bytesRead: Long = 0L,
    val notModified: Boolean = false
)

object FlussoHttpClient {
    val okHttp: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

    private val redditRssUserAgents = listOf(
        "Googlebot/2.1 (+http://www.google.com/bot.html)",
        "Feedly/1.0 (+http://www.feedly.com/fetcher.html; like FeedFetcher-Google)",
        "FeedFetcher-Google; (+http://www.google.com/feedfetcher.html)"
    )

    private val redditJsonUserAgents = listOf(
        "Feedly/1.0 (+http://www.feedly.com/fetcher.html; like FeedFetcher-Google)",
        "FeedFetcher-Google; (+http://www.google.com/feedfetcher.html)",
        "Googlebot/2.1 (+http://www.google.com/bot.html)"
    )

    private val redditHtmlUserAgents = listOf(
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        DEFAULT_USER_AGENT
    )

    suspend fun fetchText(
        url: String,
        isRss: Boolean = true,
        sinceDate: Long? = null,
        etag: String? = null,
        lastModified: String? = null,
        bypassCache: Boolean = false
    ): FetchResult = withContext(Dispatchers.IO) {
        val safeUrl = upgradeHttpIfNeeded(url)
        val isReddit = isRedditHost(safeUrl)
        val isJson = safeUrl.contains(".json")
        val isRssUrl = isRss || safeUrl.contains(".rss")

        val userAgents = when {
            isReddit && isRssUrl -> redditRssUserAgents
            isReddit && isJson -> redditJsonUserAgents
            isReddit -> redditHtmlUserAgents
            else -> listOf(DEFAULT_USER_AGENT)
        }

        val acceptHeader = when {
            isJson -> "application/json, text/plain, */*"
            isRssUrl -> "application/atom+xml, application/rss+xml, application/xml, text/xml, */*"
            else -> "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8"
        }

        var lastException: Exception? = null

        for ((attempt, ua) in userAgents.withIndex()) {
            val builder = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", ua)
                .header("Accept", acceptHeader)

            if (bypassCache) {
                builder.header("Cache-Control", "no-cache")
                builder.header("Pragma", "no-cache")
            }

            if (!etag.isNullOrBlank()) {
                builder.header("If-None-Match", etag)
            }
            if (!lastModified.isNullOrBlank()) {
                builder.header("If-Modified-Since", lastModified)
            } else if (sinceDate != null && sinceDate > 0L) {
                builder.header("If-Modified-Since", formatHttpDate(sinceDate))
            }

            try {
                okHttp.newCall(builder.build()).execute().use { response ->
                    val respEtag = response.header("ETag") ?: etag
                    val respLastMod = response.header("Last-Modified") ?: lastModified

                    if (response.code == 304) {
                        return@withContext FetchResult(
                            body = "",
                            etag = respEtag,
                            lastModified = respLastMod,
                            notModified = true
                        )
                    }

                    if (response.isSuccessful) {
                        val bodyStr = response.body?.string() ?: ""
                        return@withContext FetchResult(
                            body = bodyStr,
                            etag = respEtag,
                            lastModified = respLastMod,
                            bytesRead = bodyStr.length.toLong()
                        )
                    }

                    if ((response.code == 429 || response.code == 503) && attempt < userAgents.lastIndex) {
                        val retryHeader = response.header("Retry-After")
                        val retrySeconds = retryHeader?.toLongOrNull()?.coerceIn(1L, 10L) ?: 1L
                        delay(retrySeconds * 1000L)
                        lastException = IOException("HTTP ${response.code} (Retry-After: ${retryHeader ?: "${retrySeconds}s"})")
                    } else if (isReddit && response.code == 403 && attempt < userAgents.lastIndex) {
                        delay(400)
                        lastException = IOException("Reddit HTTP ${response.code}")
                    } else {
                        throw IOException("HTTP ${response.code} for $safeUrl")
                    }
                }
            } catch (e: IOException) {
                lastException = e
                if (attempt == userAgents.lastIndex) {
                    throw e
                }
            }
        }

        throw lastException ?: IOException("Failed to fetch $safeUrl")
    }

    private fun upgradeHttpIfNeeded(url: String): String {
        val trimmed = url.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring(7)
        } else {
            trimmed
        }
    }

    private fun isRedditHost(url: String): Boolean {
        return try {
            val host = URI(url).host?.lowercase(Locale.ROOT) ?: ""
            host == "reddit.com" || host.endsWith(".reddit.com")
        } catch (_: Exception) {
            false
        }
    }

    private fun formatHttpDate(epochMs: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC)
        )
}
