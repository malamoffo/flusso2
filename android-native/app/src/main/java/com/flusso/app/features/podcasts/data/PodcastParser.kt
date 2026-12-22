package com.flusso.app.features.podcasts.data

import android.util.Xml
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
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

    fun parseRss(
        xml: String,
        feedUrl: String,
        existing: PodcastEntity? = null
    ): ParsedPodcastFeed {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')))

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

        var epTitle = ""
        var epGuid = ""
        var epDesc = ""
        var epContentHtml: String? = null
        var epPubDateStr = ""
        var epAudioUrl: String? = null
        var epDurationStr: String? = null
        var epArt: String? = null
        var epLink: String? = null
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
                            epTitle = ""
                            epGuid = ""
                            epDesc = ""
                            epContentHtml = null
                            epPubDateStr = ""
                            epAudioUrl = null
                            epDurationStr = null
                            epArt = null
                            epLink = null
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
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        if (inItem && inImage) {
                            if (curTag == "url" && text.startsWith("http", true) && epArt == null) {
                                epArt = text
                            }
                        } else if (inItem) {
                            when (curTag) {
                                "title" -> if (epTitle.isEmpty()) epTitle = text
                                "guid" -> if (epGuid.isEmpty()) epGuid = text
                                "description" -> if (epDesc.isEmpty()) epDesc = text
                                "itunes:summary" -> if (epDesc.isEmpty()) epDesc = text
                                "content:encoded" -> epContentHtml = (epContentHtml ?: "") + text
                                "pubdate" -> if (epPubDateStr.isEmpty()) epPubDateStr = text
                                "itunes:duration", "duration" -> if (epDurationStr.isNullOrEmpty()) epDurationStr = text
                                "link" -> if (epLink.isNullOrEmpty()) epLink = text
                                "itunes:episode" -> epNum = text.toIntOrNull()
                                "itunes:season" -> epSeason = text.toIntOrNull()
                            }
                        } else if (inImage) {
                            if (curTag == "url" && text.startsWith("http", true) && freshChannelArt.isNullOrBlank()) {
                                freshChannelArt = text
                            }
                        } else {
                            when (curTag) {
                                "title" -> if (existing == null || channelTitle == existing.title) channelTitle = text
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
                        if (epTitle.isNotBlank() && episodes.size < MAX_EPISODES_PER_PODCAST) {
                            val key = epGuid.ifBlank { epAudioUrl ?: "$epTitle-$epPubDateStr" }
                            val id = stableEpisodeId(podcastId, key)
                            if (seenIds.add(id)) {
                                val rawHtml = epContentHtml?.takeIf { it.isNotBlank() } ?: epDesc.takeIf { it.isNotBlank() }
                                val plainDesc = stripHtml(rawHtml ?: "")
                                val durationSec = parseDurationSeconds(epDurationStr)
                                val resolvedChapters = if (epChapters.isNotEmpty()) {
                                    epChapters.sortedBy { it.startTimeSec }
                                } else {
                                    PodcastChaptersService.parseChaptersFromShowNotes(rawHtml ?: plainDesc, durationSec)
                                }
                                val resolvedEpArt = epArt
                                    ?: extractFirstImageFromHtml(rawHtml)
                                    ?: freshChannelArt
                                    ?: cachedChannelArt
                                episodes.add(
                                    PodcastEpisodeEntity(
                                        id = id,
                                        podcastId = podcastId,
                                        podcastTitle = channelTitle,
                                        title = stripHtml(epTitle),
                                        description = plainDesc,
                                        showNotesHtml = rawHtml,
                                        pubDate = parseRssDate(epPubDateStr),
                                        audioUrl = epAudioUrl,
                                        durationSec = durationSec,
                                        artworkUrl = resolvedEpArt,
                                        episodeUrl = epLink ?: channelLink,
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
