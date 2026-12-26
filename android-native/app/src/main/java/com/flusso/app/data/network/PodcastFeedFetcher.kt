package com.flusso.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/**
 * Lightweight streaming scanner for podcast RSS feeds and news RSS/Atom feeds.
 *
 * Goals:
 * 1. Sends `If-None-Match` (`ETag`) and `If-Modified-Since` (falling back to the last known item
 *    timestamp when the server omits `Last-Modified`), returning 0 bytes on HTTP `304`.
 * 2. Reports real **compressed wire bytes** via [WireBytesCounter] attached to the OkHttp network
 *    interceptor (falling back to decompressed stream bytes if unavailable).
 * 3. When the server returns `200` and the caller already has a cached `sincePubDate`, scans only
 *    the first 3 complete `<item>` (RSS) or `<entry>` (Atom) blocks. If all 3 have valid dates
 *    `<= sincePubDate` and are ordered newest-first, aborts the stream immediately and returns
 *    `notModified = true` (saving megabytes even on hosts that ignore conditional HTTP headers).
 * 4. When downloading a changed/new feed, stops streaming right after [maxItems] complete blocks
 *    (for newest-first feeds) instead of downloading hundreds of archived entries that parsers
 *    discard anyway.
 *
 * Safety invariants:
 * - Decodes via `BufferedReader` + `InputStreamReader(UTF_8)` so multi-byte characters split across
 *   network buffers are never corrupted, and tracks a monotonic `scanCursor` so tags are matched once.
 * - Ignores `<item>`/`</item>`/`<entry>`/`</entry>` tokens inside `<![CDATA[...]]>` blocks.
 * - Disables early-stop and truncation on oldest-first feeds, pinned older items, or missing dates.
 */
object PodcastFeedFetcher {
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    private const val ACCEPT_HEADER = "application/atom+xml, application/rss+xml, application/xml, text/xml, */*"
    private const val EARLY_STOP_PROBE_ITEMS = 3
    private const val EARLY_STOP_MAX_SCAN_BYTES = 512L * 1024L
    private const val MAX_FULL_DOWNLOAD_BYTES = 12L * 1024L * 1024L

    private val PUB_DATE_REGEX = Regex(
        "<(?:pubDate|dc:date|published|updated)\\b[^>]*>\\s*(?:<!\\[CDATA\\[)?([^<\\]]+?)(?:\\]\\]>)?\\s*</(?:pubDate|dc:date|published|updated)\\s*>",
        RegexOption.IGNORE_CASE
    )
    private val ATOM_FEED_REGEX = Regex("<feed(?:\\s|>)", RegexOption.IGNORE_CASE)
    private val ITEM_OPEN_REGEX = Regex("<item(?:\\s|>)", RegexOption.IGNORE_CASE)
    private val ITEM_CLOSE_REGEX = Regex("</item\\s*>", RegexOption.IGNORE_CASE)
    private val ENTRY_OPEN_REGEX = Regex("<entry(?:\\s|>)", RegexOption.IGNORE_CASE)
    private val ENTRY_CLOSE_REGEX = Regex("</entry\\s*>", RegexOption.IGNORE_CASE)

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead += 1L
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n.toLong()
            return n
        }
    }

    suspend fun fetchPodcastFeedSmart(
        url: String,
        etag: String? = null,
        lastModified: String? = null,
        lastEpisodePubDate: Long? = null,
        allowEarlyStop: Boolean = false,
        maxItems: Int = 60
    ): FetchResult = fetchFeedSmartInternal(
        url = url,
        etag = etag,
        lastModified = lastModified,
        sinceDate = lastEpisodePubDate,
        allowEarlyStop = allowEarlyStop,
        maxItems = maxItems,
        supportAtom = false
    )

    suspend fun fetchRssFeedSmart(
        url: String,
        etag: String? = null,
        lastModified: String? = null,
        sinceDate: Long? = null,
        allowEarlyStop: Boolean = false,
        maxItems: Int = 60
    ): FetchResult = fetchFeedSmartInternal(
        url = url,
        etag = etag,
        lastModified = lastModified,
        sinceDate = sinceDate,
        allowEarlyStop = allowEarlyStop,
        maxItems = maxItems,
        supportAtom = true
    )

    private suspend fun fetchFeedSmartInternal(
        url: String,
        etag: String? = null,
        lastModified: String? = null,
        sinceDate: Long? = null,
        allowEarlyStop: Boolean = false,
        maxItems: Int = 60,
        supportAtom: Boolean = false
    ): FetchResult = withContext(Dispatchers.IO) {
        val safeUrl = upgradeHttpIfNeeded(url)
        val nowMs = System.currentTimeMillis()
        val safeSinceMs = sinceDate?.takeIf { it > 0L && it <= nowMs }
        val wireCounter = WireBytesCounter()

        val builder = Request.Builder()
            .url(safeUrl)
            .tag(WireBytesCounter::class.java, wireCounter)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", ACCEPT_HEADER)

        if (!etag.isNullOrBlank()) {
            builder.header("If-None-Match", etag)
        }
        if (!lastModified.isNullOrBlank()) {
            builder.header("If-Modified-Since", lastModified)
        } else if (allowEarlyStop && safeSinceMs != null) {
            builder.header("If-Modified-Since", formatHttpDate(safeSinceMs))
        }

        // Do NOT manually set Accept-Encoding so OkHttp keeps transparent gzip decompression enabled.
        FlussoHttpClient.okHttp.newCall(builder.build()).execute().use { response ->
            val respEtag = response.header("ETag") ?: etag
            val respLastMod = response.header("Last-Modified") ?: lastModified

            if (response.code == 304) {
                return@withContext FetchResult(
                    body = "",
                    etag = respEtag,
                    lastModified = respLastMod,
                    bytesRead = wireCounter.bytes.get(),
                    notModified = true
                )
            }

            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $safeUrl")
            }

            val body = response.body ?: return@withContext FetchResult(
                body = "",
                etag = respEtag,
                lastModified = respLastMod,
                bytesRead = wireCounter.bytes.get()
            )

            val countingStream = CountingInputStream(body.byteStream())
            val sb = StringBuilder(32 * 1024)
            val charBuf = CharArray(4096)

            var isAtom = false
            var formatChecked = false
            var openRegex = ITEM_OPEN_REGEX
            var closeRegex = ITEM_CLOSE_REGEX
            var scanCursor = 0
            var inCdata = false
            var currentItemStart = -1
            var closedItems = 0
            val probeDates = ArrayList<Long>(EARLY_STOP_PROBE_ITEMS)
            var earlyStopDisabled = !allowEarlyStop || safeSinceMs == null
            var truncateDisabled = maxItems <= 0
            var stoppedEarlyNotModified = false
            var truncatedAfterMaxItems = false
            var truncateEndChar = 0

            BufferedReader(InputStreamReader(countingStream, Charsets.UTF_8), 8192).use { reader ->
                while (true) {
                    val read = reader.read(charBuf)
                    if (read == -1) break
                    if (countingStream.bytesRead > MAX_FULL_DOWNLOAD_BYTES) {
                        throw IOException("Feed exceeded maximum size limit ($safeUrl)")
                    }
                    sb.append(charBuf, 0, read)

                    if (!formatChecked && sb.length >= 128) {
                        val headLen = minOf(sb.length, 2048)
                        val head = sb.substring(0, headLen)
                        if (ATOM_FEED_REGEX.containsMatchIn(head) && !ITEM_OPEN_REGEX.containsMatchIn(head)) {
                            isAtom = true
                            if (supportAtom) {
                                openRegex = ENTRY_OPEN_REGEX
                                closeRegex = ENTRY_CLOSE_REGEX
                            } else {
                                earlyStopDisabled = true
                                truncateDisabled = true
                            }
                        }
                        formatChecked = true
                    }

                    if ((isAtom && !supportAtom) || (earlyStopDisabled && truncateDisabled)) {
                        continue
                    }

                    if (countingStream.bytesRead > EARLY_STOP_MAX_SCAN_BYTES && closedItems < EARLY_STOP_PROBE_ITEMS) {
                        earlyStopDisabled = true
                    }

                    // Keep a small unconsumed tail only when a partial tag might span across the buffer edge.
                    val safeLimit = (sb.length - 16).coerceAtLeast(scanCursor)
                    while (scanCursor < safeLimit) {
                        if (inCdata) {
                            val endIdx = sb.indexOf("]]>", scanCursor)
                            if (endIdx == -1) {
                                scanCursor = (sb.length - 2).coerceAtLeast(scanCursor)
                                break
                            }
                            inCdata = false
                            scanCursor = endIdx + 3
                            continue
                        }

                        val cdataIdx = sb.indexOf("<![CDATA[", scanCursor)
                        val openMatch = openRegex.find(sb, scanCursor)
                        val closeMatch = closeRegex.find(sb, scanCursor)

                        val nextCdata = if (cdataIdx >= 0) cdataIdx else Int.MAX_VALUE
                        val nextOpen = openMatch?.range?.first ?: Int.MAX_VALUE
                        val nextClose = closeMatch?.range?.first ?: Int.MAX_VALUE
                        val nextMin = minOf(nextCdata, nextOpen, nextClose)

                        if (nextMin == Int.MAX_VALUE) {
                            val lastLt = sb.lastIndexOf("<", sb.length - 1)
                            scanCursor = if (lastLt >= scanCursor && sb.length - lastLt <= 16) {
                                lastLt
                            } else {
                                safeLimit
                            }
                            break
                        }

                        if (nextMin == nextCdata) {
                            inCdata = true
                            scanCursor = cdataIdx + 9
                        } else if (nextMin == nextOpen) {
                            if (currentItemStart == -1) {
                                currentItemStart = nextOpen
                            }
                            scanCursor = openMatch!!.range.last + 1
                        } else {
                            val endPos = closeMatch!!.range.last + 1
                            if (currentItemStart >= 0) {
                                closedItems += 1

                                if (closedItems <= EARLY_STOP_PROBE_ITEMS) {
                                    val itemXml = sb.substring(currentItemStart, endPos)
                                    val parsedDate = extractItemDate(itemXml)
                                    if (parsedDate > 0L) {
                                        probeDates.add(parsedDate)
                                    } else {
                                        earlyStopDisabled = true
                                    }

                                    // Disable optimizations if items are NOT ordered newest-first.
                                    if (probeDates.size >= 2 && probeDates[0] < probeDates[1]) {
                                        earlyStopDisabled = true
                                        truncateDisabled = true
                                    }

                                    if (
                                        !earlyStopDisabled &&
                                        safeSinceMs != null &&
                                        closedItems == EARLY_STOP_PROBE_ITEMS &&
                                        probeDates.size == EARLY_STOP_PROBE_ITEMS &&
                                        probeDates.all { it <= safeSinceMs } &&
                                        probeDates[0] >= probeDates[1] &&
                                        probeDates[1] >= probeDates[2]
                                    ) {
                                        stoppedEarlyNotModified = true
                                        currentItemStart = -1
                                        break
                                    }
                                }

                                if (
                                    !truncateDisabled &&
                                    closedItems >= maxItems &&
                                    probeDates.size >= 2 &&
                                    probeDates[0] >= probeDates[1]
                                ) {
                                    truncatedAfterMaxItems = true
                                    truncateEndChar = endPos
                                    currentItemStart = -1
                                    break
                                }
                                currentItemStart = -1
                            }
                            scanCursor = endPos
                        }
                    }

                    if (stoppedEarlyNotModified || truncatedAfterMaxItems) {
                        break
                    }
                }
            }

            // Handle tiny feeds with 1-2 total entries once EOF is reached cleanly.
            if (
                !stoppedEarlyNotModified &&
                !truncatedAfterMaxItems &&
                !earlyStopDisabled &&
                safeSinceMs != null &&
                closedItems in 1 until EARLY_STOP_PROBE_ITEMS &&
                probeDates.size == closedItems &&
                probeDates.all { it <= safeSinceMs } &&
                (probeDates.size < 2 || probeDates[0] >= probeDates[1])
            ) {
                stoppedEarlyNotModified = true
            }

            val measuredBytes = wireCounter.bytes.get().takeIf { it > 0L } ?: countingStream.bytesRead

            if (stoppedEarlyNotModified) {
                return@withContext FetchResult(
                    body = "",
                    etag = respEtag,
                    lastModified = respLastMod,
                    bytesRead = measuredBytes,
                    notModified = true
                )
            }

            val finalBody = if (truncatedAfterMaxItems) {
                val cut = sb.substring(0, truncateEndChar.coerceIn(0, sb.length))
                val lower = cut.lowercase(Locale.ROOT)
                buildString(cut.length + 32) {
                    append(cut)
                    if (isAtom) {
                        if (!lower.contains("</feed>")) append("\n</feed>")
                    } else {
                        if (!lower.contains("</channel>")) append("\n</channel>")
                        if (!lower.contains("</rss>")) append("\n</rss>")
                    }
                }
            } else {
                sb.toString()
            }

            FetchResult(
                body = finalBody,
                etag = respEtag,
                lastModified = respLastMod,
                bytesRead = measuredBytes,
                notModified = false
            )
        }
    }

    private fun extractItemDate(itemXml: String): Long {
        val match = PUB_DATE_REGEX.find(itemXml) ?: return 0L
        val raw = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (raw.isEmpty()) return 0L
        runCatching {
            return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }
        runCatching {
            return Instant.parse(raw).toEpochMilli()
        }
        runCatching {
            return ZonedDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
        }
        val patterns = arrayOf(
            "EEE, d MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss z",
            "EEE, dd MMM yyyy HH:mm:ss z",
            "d MMM yyyy HH:mm:ss Z"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = true
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    private fun upgradeHttpIfNeeded(url: String): String {
        val trimmed = url.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring(7)
        } else {
            trimmed
        }
    }

    private fun formatHttpDate(epochMs: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC)
        )
}
