package com.flusso.app.features.podcasts.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class ParsedPodcastFeed(
    val podcast: PodcastEntity,
    val episodes: List<PodcastEpisodeEntity>
)

object PodcastParser {
    private const val MAX_EPISODES_PER_PODCAST = 60
    private val ITEM_OPEN_REGEX = Regex("<item(?:\\s|>)", RegexOption.IGNORE_CASE)

    fun parseRss(
        xml: String,
        feedUrl: String,
        existing: PodcastEntity? = null
    ): ParsedPodcastFeed {
        val cleaned = xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val expectedItems = ITEM_OPEN_REGEX.findAll(cleaned).count().coerceAtMost(MAX_EPISODES_PER_PODCAST)

        val primary = runCatching {
            parseRssPull(cleaned, feedUrl, existing)
        }.getOrNull()

        if (primary != null && (primary.episodes.size >= expectedItems || expectedItems <= 1)) {
            return primary
        }

        val fallback = runCatching {
            parseRssWithJsoup(cleaned, feedUrl, existing)
        }.getOrNull()

        return when {
            primary == null && fallback != null -> fallback
            primary != null && fallback != null && fallback.episodes.size > primary.episodes.size -> fallback
            primary != null -> primary
            fallback != null -> fallback
            else -> throw IllegalStateException("Feed XML del podcast non valido.")
        }
    }

    private fun parseRssPull(
        cleaned: String,
        feedUrl: String,
        existing: PodcastEntity?
    ): ParsedPodcastFeed {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(cleaned))

        val podcastId = existing?.id ?: UUID.randomUUID().toString()
        var channelTitle = existing?.title ?: "Podcast"
        var channelAuthor = existing?.author ?: ""
        var channelDesc = existing?.description ?: ""
        var channelLink = existing?.websiteUrl
        val cachedChannelArt = existing?.artworkUrl?.takeIf { it.isNotBlank() }
        var freshChannelArt: String? = null

        var inItem = false
        var inImage = false
        var curTag = ""

        val epTitle = StringBuilder()
        val epItunesTitle = StringBuilder()
        val epGuid = StringBuilder()
        val epDesc = StringBuilder()
        val epSummary = StringBuilder()
        val epContentHtml = StringBuilder()
        val epPubDateStr = StringBuilder()
        val epAltDateStr = StringBuilder()
        val epDurationStr = StringBuilder()
        val epLink = StringBuilder()
        var epAudioUrl: String? = null
        var epArt: String? = null
        var epNum: Int? = null
        var epSeason: Int? = null
        var epChaptersUrl: String? = null
        val epChapters = ArrayList<PodcastChapter>()

        val episodes = ArrayList<PodcastEpisodeEntity>()
        val seenIds = HashSet<String>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                    curTag = name
                    when (name) {
                        "item" -> {
                            inItem = true
                            inImage = false
                            epTitle.setLength(0)
                            epItunesTitle.setLength(0)
                            epGuid.setLength(0)
                            epDesc.setLength(0)
                            epSummary.setLength(0)
                            epContentHtml.setLength(0)
                            epPubDateStr.setLength(0)
                            epAltDateStr.setLength(0)
                            epDurationStr.setLength(0)
                            epLink.setLength(0)
                            epAudioUrl = null
                            epArt = null
                            epNum = null
                            epSeason = null
                            epChaptersUrl = null
                            epChapters.clear()
                        }
                        "image" -> {
                            val href = (parser.getAttributeValue(null, "href")
                                ?: parser.getAttributeValue(null, "url"))?.trim()
                            if (!href.isNullOrBlank() && href.startsWith("http", true)) {
                                if (inItem) {
                                    if (epArt == null) epArt = href
                                } else if (freshChannelArt == null) {
                                    freshChannelArt = href
                                }
                            } else {
                                inImage = true
                            }
                        }
                        "itunes:image" -> {
                            val href = (parser.getAttributeValue(null, "href")
                                ?: parser.getAttributeValue(null, "url"))?.trim()
                            if (!href.isNullOrBlank() && href.startsWith("http", true)) {
                                if (inItem) epArt = href else if (freshChannelArt == null) freshChannelArt = href
                            }
                        }
                        "media:thumbnail" -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            if (!url.isNullOrBlank() && url.startsWith("http", true)) {
                                if (inItem) {
                                    if (epArt == null) epArt = url
                                } else if (freshChannelArt == null) {
                                    freshChannelArt = url
                                }
                            }
                        }
                        "media:content" -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            val medium = parser.getAttributeValue(null, "medium")?.trim()?.lowercase(Locale.ROOT)
                            val type = parser.getAttributeValue(null, "type")?.trim()?.lowercase(Locale.ROOT)
                            val looksImage = medium == "image" ||
                                (type != null && type.startsWith("image/")) ||
                                (medium == null && type == null && url != null &&
                                    Regex("\\.(jpg|jpeg|png|webp|gif)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(url))
                            if (looksImage && !url.isNullOrBlank() && url.startsWith("http", true)) {
                                if (inItem) {
                                    if (epArt == null) epArt = url
                                } else if (freshChannelArt == null) {
                                    freshChannelArt = url
                                }
                            }
                        }
                        "enclosure" -> if (inItem) {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            val type = parser.getAttributeValue(null, "type")?.trim()?.lowercase(Locale.ROOT)
                            if (!url.isNullOrBlank() && url.startsWith("http", true)) {
                                if (type != null && type.startsWith("image/")) {
                                    if (epArt == null) epArt = url
                                } else if (epAudioUrl == null) {
                                    epAudioUrl = url
                                }
                            }
                        }
                        "podcast:chapters" -> if (inItem) {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            if (!url.isNullOrBlank() && url.startsWith("http", true)) {
                                epChaptersUrl = url
                            }
                        }
                        "psc:chapter" -> if (inItem) {
                            val start = PodcastChaptersService.parseTimecodeToSeconds(
                                parser.getAttributeValue(null, "start")
                            )
                            val title = parser.getAttributeValue(null, "title")?.trim().orEmpty()
                            if (start != null && title.isNotEmpty()) {
                                val href = parser.getAttributeValue(null, "href")?.trim()
                                    ?.takeIf { it.startsWith("http", true) }
                                val img = parser.getAttributeValue(null, "image")?.trim()
                                    ?.takeIf { it.startsWith("http", true) }
                                epChapters.add(
                                    PodcastChapter(
                                        startTimeSec = start,
                                        title = title,
                                        url = href,
                                        imageUrl = img
                                    )
                                )
                            }
                        }
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    val rawText = parser.text.orEmpty()
                    val text = rawText.trim()
                    if (text.isNotEmpty()) {
                        if (inItem && inImage) {
                            if (curTag == "url" && text.startsWith("http", true) && epArt == null) {
                                epArt = text
                            }
                        } else if (inItem) {
                            when (curTag) {
                                "title" -> epTitle.append(rawText)
                                "itunes:title" -> epItunesTitle.append(rawText)
                                "guid" -> epGuid.append(text)
                                "description" -> epDesc.append(rawText)
                                "itunes:summary" -> epSummary.append(rawText)
                                "content:encoded" -> epContentHtml.append(rawText)
                                "pubdate" -> epPubDateStr.append(text)
                                "dc:date", "published", "updated" -> epAltDateStr.append(text)
                                "itunes:duration", "duration" -> if (epDurationStr.isEmpty()) epDurationStr.append(text)
                                "link" -> if (epLink.isEmpty()) epLink.append(text)
                                "itunes:episode" -> if (epNum == null) epNum = text.toIntOrNull()
                                "itunes:season" -> if (epSeason == null) epSeason = text.toIntOrNull()
                            }
                        } else if (inImage) {
                            if (curTag == "url" && text.startsWith("http", true) && freshChannelArt.isNullOrBlank()) {
                                freshChannelArt = text
                            }
                        } else {
                            when (curTag) {
                                "title" -> if (existing == null || (existing.source.equals("rss", true) && channelTitle == existing.title) || existing.title.isBlank()) {
                                    channelTitle = text
                                }
                                "itunes:author", "author" -> if (channelAuthor.isEmpty()) channelAuthor = text
                                "itunes:summary", "description" -> if (channelDesc.isEmpty()) channelDesc = stripHtml(text)
                                "link" -> if (channelLink.isNullOrEmpty() && text.startsWith("http", true)) channelLink = text
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                    if (name == "image") inImage = false
                    if (name == "item" && inItem) {
                        inItem = false
                        inImage = false
                        val resolvedTitle = epTitle.toString().trim().ifBlank { epItunesTitle.toString().trim() }
                        if (resolvedTitle.isNotBlank() && episodes.size < MAX_EPISODES_PER_PODCAST) {
                            val guidStr = epGuid.toString().trim()
                            val pubStr = epPubDateStr.toString().trim().ifBlank { epAltDateStr.toString().trim() }
                            val key = guidStr.ifBlank { epAudioUrl ?: "$resolvedTitle-$pubStr" }
                            val id = stableEpisodeId(podcastId, key)
                            if (seenIds.add(id)) {
                                val rawHtml = epContentHtml.toString().trim().takeIf { it.isNotBlank() }
                                    ?: epDesc.toString().trim().takeIf { it.isNotBlank() }
                                    ?: epSummary.toString().trim().takeIf { it.isNotBlank() }
                                val plainDesc = stripHtml(rawHtml ?: "")
                                val durationSec = parseDurationSeconds(epDurationStr.toString())
                                val resolvedChapters = if (epChapters.isNotEmpty()) {
                                    epChapters.sortedBy { it.startTimeSec }
                                } else {
                                    PodcastChaptersService.parseChaptersFromShowNotes(rawHtml ?: plainDesc, durationSec)
                                }
                                val resolvedEpArt = epArt
                                    ?: extractFirstImageFromHtml(rawHtml)
                                    ?: freshChannelArt
                                    ?: cachedChannelArt
                                val linkStr = epLink.toString().trim().takeIf { it.isNotBlank() }
                                episodes.add(
                                    PodcastEpisodeEntity(
                                        id = id,
                                        podcastId = podcastId,
                                        podcastTitle = channelTitle,
                                        title = stripHtml(resolvedTitle),
                                        description = plainDesc,
                                        showNotesHtml = rawHtml,
                                        pubDate = parseRssDate(pubStr),
                                        audioUrl = epAudioUrl,
                                        durationSec = durationSec,
                                        artworkUrl = resolvedEpArt,
                                        episodeUrl = linkStr ?: channelLink,
                                        episodeNumber = epNum,
                                        seasonNumber = epSeason,
                                        chaptersUrl = epChaptersUrl,
                                        chaptersJson = resolvedChapters.takeIf { it.isNotEmpty() }
                                            ?.let { PodcastChaptersService.serialize(it) }
                                    )
                                )
                            }
                        }
                    }
                    curTag = ""
                }
            }
            event = parser.next()
        }

        return buildParsedResult(
            podcastId = podcastId,
            channelTitle = channelTitle,
            channelAuthor = channelAuthor,
            channelDesc = channelDesc,
            channelLink = channelLink,
            cachedChannelArt = cachedChannelArt,
            freshChannelArt = freshChannelArt,
            feedUrl = feedUrl,
            existing = existing,
            episodes = episodes
        )
    }

    private fun parseRssWithJsoup(
        cleaned: String,
        feedUrl: String,
        existing: PodcastEntity?
    ): ParsedPodcastFeed {
        val doc = Jsoup.parse(cleaned, "", Parser.xmlParser())
        val channel = doc.selectFirst("channel") ?: doc

        val podcastId = existing?.id ?: UUID.randomUUID().toString()
        val keepDirectoryMeta = existing != null && !existing.source.equals("rss", ignoreCase = true)
        val channelTitle = if (keepDirectoryMeta && existing!!.title.isNotBlank()) {
            existing.title
        } else {
            directChildText(channel, "title").ifBlank { existing?.title ?: "Podcast" }
        }
        val channelAuthor = existing?.author?.takeIf { it.isNotBlank() }
            ?: directChildText(channel, "itunes:author", "author")
        val channelDesc = stripHtml(
            existing?.description?.takeIf { it.isNotBlank() }
                ?: directChildText(channel, "itunes:summary", "description")
        )
        val channelLink = directChildText(channel, "link")
            .takeIf { it.startsWith("http", true) }
            ?: existing?.websiteUrl
        val cachedChannelArt = existing?.artworkUrl?.takeIf { it.isNotBlank() }
        val freshChannelArt = extractArtworkFromElement(channel)

        val episodes = ArrayList<PodcastEpisodeEntity>()
        val seenIds = HashSet<String>()

        val items = channel.getElementsByTag("item")
        for (item in items) {
            if (episodes.size >= MAX_EPISODES_PER_PODCAST) break
            val epTitle = directChildText(item, "title", "itunes:title")
            if (epTitle.isBlank()) continue

            val enclosure = item.getElementsByTag("enclosure").firstOrNull { el ->
                val url = el.attr("url").trim()
                val type = el.attr("type").trim().lowercase(Locale.ROOT)
                url.startsWith("http", true) && !type.startsWith("image/")
            }
            val epAudioUrl = enclosure?.attr("url")?.trim()?.takeIf { it.startsWith("http", true) }
            val epGuid = directChildText(item, "guid")
            val epPubStr = directChildText(item, "pubDate", "dc:date", "published", "updated")
            val key = epGuid.ifBlank { epAudioUrl ?: "$epTitle-$epPubStr" }
            val id = stableEpisodeId(podcastId, key)
            if (!seenIds.add(id)) continue

            val rawHtml = directChildText(item, "content:encoded", "description", "itunes:summary")
                .takeIf { it.isNotBlank() }
            val plainDesc = stripHtml(rawHtml ?: "")
            val durationSec = parseDurationSeconds(directChildText(item, "itunes:duration", "duration"))
            val epChaptersUrl = item.getElementsByTag("podcast:chapters").firstOrNull()
                ?.attr("url")?.trim()?.takeIf { it.startsWith("http", true) }
            val podloveChapters = item.getElementsByTag("psc:chapter").mapNotNull { ch ->
                val start = PodcastChaptersService.parseTimecodeToSeconds(ch.attr("start")) ?: return@mapNotNull null
                val title = ch.attr("title").trim()
                if (title.isEmpty()) return@mapNotNull null
                PodcastChapter(
                    startTimeSec = start,
                    title = title,
                    url = ch.attr("href").trim().takeIf { it.startsWith("http", true) },
                    imageUrl = ch.attr("image").trim().takeIf { it.startsWith("http", true) }
                )
            }
            val resolvedChapters = if (podloveChapters.isNotEmpty()) {
                podloveChapters.sortedBy { it.startTimeSec }
            } else {
                PodcastChaptersService.parseChaptersFromShowNotes(rawHtml ?: plainDesc, durationSec)
            }
            val resolvedEpArt = extractArtworkFromElement(item)
                ?: extractFirstImageFromHtml(rawHtml)
                ?: freshChannelArt
                ?: cachedChannelArt
            val epLink = directChildText(item, "link").takeIf { it.startsWith("http", true) }

            episodes.add(
                PodcastEpisodeEntity(
                    id = id,
                    podcastId = podcastId,
                    podcastTitle = channelTitle,
                    title = stripHtml(epTitle),
                    description = plainDesc,
                    showNotesHtml = rawHtml,
                    pubDate = parseRssDate(epPubStr),
                    audioUrl = epAudioUrl,
                    durationSec = durationSec,
                    artworkUrl = resolvedEpArt,
                    episodeUrl = epLink ?: channelLink,
                    episodeNumber = directChildText(item, "itunes:episode").toIntOrNull(),
                    seasonNumber = directChildText(item, "itunes:season").toIntOrNull(),
                    chaptersUrl = epChaptersUrl,
                    chaptersJson = resolvedChapters.takeIf { it.isNotEmpty() }
                        ?.let { PodcastChaptersService.serialize(it) }
                )
            )
        }

        return buildParsedResult(
            podcastId = podcastId,
            channelTitle = channelTitle,
            channelAuthor = channelAuthor,
            channelDesc = channelDesc,
            channelLink = channelLink,
            cachedChannelArt = cachedChannelArt,
            freshChannelArt = freshChannelArt,
            feedUrl = feedUrl,
            existing = existing,
            episodes = episodes
        )
    }

    private fun buildParsedResult(
        podcastId: String,
        channelTitle: String,
        channelAuthor: String,
        channelDesc: String,
        channelLink: String?,
        cachedChannelArt: String?,
        freshChannelArt: String?,
        feedUrl: String,
        existing: PodcastEntity?,
        episodes: List<PodcastEpisodeEntity>
    ): ParsedPodcastFeed {
        // Cache podcast show cover once present, while episode thumbnails stay fresh
        val resolvedChannelArt = cachedChannelArt ?: freshChannelArt
        val fixedEpisodes = if (!resolvedChannelArt.isNullOrBlank()) {
            episodes.map { ep ->
                if (ep.artworkUrl.isNullOrBlank()) ep.copy(artworkUrl = resolvedChannelArt) else ep
            }
        } else {
            episodes
        }

        val podcast = PodcastEntity(
            id = podcastId,
            title = channelTitle.ifBlank { "Podcast" },
            author = channelAuthor,
            feedUrl = feedUrl,
            websiteUrl = channelLink,
            artworkUrl = resolvedChannelArt,
            description = channelDesc.ifBlank { null },
            source = existing?.source ?: "rss",
            lastFetched = System.currentTimeMillis(),
            lastRefreshStatus = "success",
            error = null
        )

        return ParsedPodcastFeed(
            podcast = podcast,
            episodes = fixedEpisodes.sortedByDescending { it.pubDate }
        )
    }

    private fun directChildText(parent: Element, vararg tagNames: String): String {
        for (tag in tagNames) {
            val child = parent.children().firstOrNull { it.tagName().equals(tag, ignoreCase = true) }
            val text = child?.text()?.trim().orEmpty()
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun extractArtworkFromElement(parent: Element): String? {
        for (child in parent.children()) {
            val tag = child.tagName().lowercase(Locale.ROOT)
            when (tag) {
                "itunes:image" -> {
                    val href = child.attr("href").ifBlank { child.attr("url") }.trim()
                    if (href.startsWith("http", true)) return href
                }
                "image" -> {
                    val direct = child.attr("href").ifBlank { child.attr("url") }.trim()
                    if (direct.startsWith("http", true)) return direct
                    val nestedUrl = child.children().firstOrNull { it.tagName().equals("url", true) }
                        ?.text()?.trim().orEmpty()
                    if (nestedUrl.startsWith("http", true)) return nestedUrl
                }
                "media:thumbnail" -> {
                    val url = child.attr("url").trim()
                    if (url.startsWith("http", true)) return url
                }
            }
        }
        return null
    }

    fun formatDuration(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return ""
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "$m min"
            else -> "${seconds}s"
        }
    }

    private fun extractFirstImageFromHtml(html: String?): String? {
        if (html.isNullOrBlank()) return null
        return runCatching {
            val img = Jsoup.parseBodyFragment(html).selectFirst("img[src]")
            val src = img?.attr("src")?.trim()
            src?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }.getOrNull()
    }

    private fun parseDurationSeconds(raw: String?): Int? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        trimmed.toIntOrNull()?.let { return if (it > 0) it else null }
        val parts = trimmed.split(":").map { it.trim().toIntOrNull() ?: return null }
        return when (parts.size) {
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).takeIf { it > 0 }
            2 -> (parts[0] * 60 + parts[1]).takeIf { it > 0 }
            else -> null
        }
    }

    private fun parseRssDate(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return System.currentTimeMillis()
        runCatching {
            return ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
        }
        runCatching {
            return Instant.parse(trimmed).toEpochMilli()
        }
        runCatching {
            return ZonedDateTime.parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                .toInstant().toEpochMilli()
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
                java.text.SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                    isLenient = true
                }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return System.currentTimeMillis()
    }

    private fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        return runCatching {
            Jsoup.parse(html).text().replace(Regex("\\s+"), " ").trim()
        }.getOrElse {
            html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        }
    }

    private fun stableEpisodeId(podcastId: String, key: String): String {
        var hash = 5381
        val input = "$podcastId::$key"
        for (ch in input) {
            hash = (hash shl 5) + hash + ch.code
        }
        return "pod_ep_${abs(hash).toString(36)}_${input.length}"
    }
}
