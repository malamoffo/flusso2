package com.flusso.app.data.parser

import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.FeedEntity
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class ParsedFeedResult(
    val feed: FeedEntity,
    val articles: List<ArticleEntity>
)

object RssAtomParser {
    private val ignoredImageRegex = Regex(
        "1x1|pixel|tracker|stats|gravatar|avatar|wp-includes/images/smilies|share|button|badge|advert|spinner|loading|(?:facebook|twitter|instagram|linkedin|social)[-_]?logo",
        RegexOption.IGNORE_CASE
    )
    private val faviconRegex = Regex("favicon|\\.ico(\\?|$)|apple-touch-icon", RegexOption.IGNORE_CASE)
    private val youtubeRegex = Regex(
        "(?:youtube(?:-nocookie)?\\.com/(?:embed/|watch\\?v=|v/|shorts/)|youtu\\.be/)([a-zA-Z0-9_-]{11})",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        xmlInput: String,
        feedUrl: String,
        existingFeedId: String? = null,
        sinceDate: Long? = null
    ): ParsedFeedResult {
        val cleanedXml = xmlInput.trimStart('\uFEFF').trim()
        val feedId = existingFeedId ?: UUID.randomUUID().toString()
        
        return try {
            val isAtom = cleanedXml.contains("<feed", ignoreCase = true) && !cleanedXml.contains("<rss", ignoreCase = true)
            if (isAtom) {
                parseAtom(cleanedXml, feedUrl, feedId, sinceDate)
            } else {
                parseRss(cleanedXml, feedUrl, feedId, sinceDate)
            }
        } catch (e: Exception) {
            val emptyFeed = FeedEntity(
                id = feedId,
                title = hostFallback(feedUrl),
                description = "Failed to parse feed",
                link = feedUrl,
                feedUrl = feedUrl,
                lastFetched = System.currentTimeMillis(),
                lastRefreshStatus = "error",
                error = e.message ?: "Parsing exception"
            )
            ParsedFeedResult(emptyFeed, emptyList())
        }
    }

    private fun parseRss(
        xml: String,
        feedUrl: String,
        feedId: String,
        sinceDate: Long?
    ): ParsedFeedResult {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var feedTitle = ""
        var feedLink = feedUrl
        var feedDesc = ""
        var feedImage: String? = null

        var inChannel = false
        var inChannelImage = false
        var inItem = false

        var itemTitle = ""
        var itemLink = ""
        var itemDesc = ""
        var itemContent = ""
        var itemPubDateStr = ""
        var itemImage: String? = null
        var itemGuid = ""
        val itemMediaHtml = mutableListOf<String>()

        val articles = mutableListOf<ArticleEntity>()
        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.lowercase(Locale.ROOT) ?: ""

            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when {
                        tag == "channel" -> inChannel = true
                        tag == "item" -> {
                            inItem = true
                            itemTitle = ""
                            itemLink = ""
                            itemDesc = ""
                            itemContent = ""
                            itemPubDateStr = ""
                            itemImage = null
                            itemGuid = ""
                            itemMediaHtml.clear()
                        }
                        inItem -> {
                            when (tag) {
                                "title", "dc:title" -> if (itemTitle.isEmpty()) itemTitle = safeNextText(parser)
                                "link" -> if (itemLink.isEmpty()) itemLink = safeNextText(parser)
                                "guid" -> if (itemGuid.isEmpty()) itemGuid = safeNextText(parser)
                                "description", "summary", "itunes:summary" -> {
                                    val txt = safeNextText(parser)
                                    if (itemDesc.isEmpty()) itemDesc = txt
                                }
                                "content:encoded", "content" -> {
                                    val txt = safeNextText(parser)
                                    if (txt.isNotEmpty()) itemContent = txt
                                }
                                "pubdate", "published", "updated", "dc:date" -> {
                                    if (itemPubDateStr.isEmpty()) itemPubDateStr = safeNextText(parser)
                                }
                                "enclosure", "media:content", "media:thumbnail", "itunes:image" -> {
                                    val mediaUrl = parser.getAttributeValue(null, "url")
                                        ?: parser.getAttributeValue(null, "href")
                                    val mediaType = parser.getAttributeValue(null, "type") ?: ""
                                    val medium = parser.getAttributeValue(null, "medium") ?: ""
                                    if (!mediaUrl.isNullOrBlank()) {
                                        val resolved = resolveUrl(mediaUrl, feedUrl)
                                        val isImg = mediaType.startsWith("image/") ||
                                            medium == "image" ||
                                            tag.contains("image") ||
                                            tag.contains("thumbnail") ||
                                            mediaUrl.contains(Regex("\\.(jpg|jpeg|png|gif|webp)(\\?|$)", RegexOption.IGNORE_CASE))
                                        val isAudio = mediaType.startsWith("audio/", ignoreCase = true) ||
                                            medium.equals("audio", ignoreCase = true) ||
                                            audioExtRegex.containsMatchIn(resolved)
                                        val isVideo = mediaType.startsWith("video/", ignoreCase = true) ||
                                            medium.equals("video", ignoreCase = true) ||
                                            videoExtRegex.containsMatchIn(resolved)

                                        if (isImg && itemImage == null && !faviconRegex.containsMatchIn(resolved)) {
                                            itemImage = resolved
                                        } else if (isAudio && isHttpUrl(resolved)) {
                                            val tagHtml = """<figure><audio controls preload="metadata" src="${escapeHtmlAttr(resolved)}"></audio></figure>"""
                                            if (itemMediaHtml.none { it.contains(resolved) }) itemMediaHtml += tagHtml
                                        } else if (isVideo && isHttpUrl(resolved)) {
                                            val tagHtml = """<figure><video controls playsinline preload="metadata" src="${escapeHtmlAttr(resolved)}"></video></figure>"""
                                            if (itemMediaHtml.none { it.contains(resolved) }) itemMediaHtml += tagHtml
                                        }
                                    }
                                }
                            }
                        }
                        inChannel -> {
                            when (tag) {
                                "image" -> inChannelImage = true
                                "title" -> if (!inChannelImage && feedTitle.isEmpty()) feedTitle = safeNextText(parser)
                                "link" -> if (!inChannelImage && feedLink == feedUrl) {
                                    val l = safeNextText(parser)
                                    if (l.isNotBlank()) feedLink = resolveUrl(l, feedUrl)
                                }
                                "description", "subtitle" -> if (feedDesc.isEmpty()) feedDesc = safeNextText(parser)
                                "url" -> if (inChannelImage && feedImage == null) {
                                    val u = resolveUrl(safeNextText(parser), feedUrl)
                                    if (!faviconRegex.containsMatchIn(u)) feedImage = u
                                }
                                "itunes:image" -> if (feedImage == null) {
                                    val href = parser.getAttributeValue(null, "href")
                                    if (!href.isNullOrBlank()) {
                                        val u = resolveUrl(href, feedUrl)
                                        if (!faviconRegex.containsMatchIn(u)) feedImage = u
                                    }
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "image" -> inChannelImage = false
                        "item" -> {
                            inItem = false
                            val rawContent = itemContent.ifBlank { itemDesc }
                            val pubDate = parseDate(itemPubDateStr).coerceAtMost(System.currentTimeMillis())
                            if (sinceDate == null || pubDate > sinceDate) {
                                val resolvedLink = resolveUrl(itemLink.ifBlank { itemGuid }, feedUrl)
                                val decodedTitle = decodeHtml(itemTitle).ifBlank {
                                    snippetFromHtml(rawContent).take(55).ifBlank { "Untitled" }
                                }
                                val finalImage = itemImage ?: extractBestImage(rawContent, resolvedLink)
                                val evidenza = EvidenzaLevel.compute(decodedTitle, pubDate, finalImage != null)
                                val combinedContent = buildCombinedMediaContent(itemMediaHtml, rawContent)

                                articles += ArticleEntity(
                                    id = UUID.randomUUID().toString(),
                                    feedId = feedId,
                                    title = decodedTitle,
                                    link = resolvedLink,
                                    pubDate = pubDate,
                                    contentSnippet = snippetFromHtml(rawContent),
                                    content = combinedContent.ifBlank { null },
                                    imageUrl = finalImage,
                                    isRead = false,
                                    isFavorite = false,
                                    evidenza = evidenza
                                )
                            }
                        }
                        "channel" -> inChannel = false
                    }
                }
            }
            eventType = parser.next()
        }

        val finalFeed = FeedEntity(
            id = feedId,
            title = decodeHtml(feedTitle).ifBlank { hostFallback(feedUrl) },
            description = snippetFromHtml(feedDesc),
            link = feedLink,
            feedUrl = feedUrl,
            imageUrl = feedImage,
            lastFetched = System.currentTimeMillis(),
            lastArticleDate = articles.maxOfOrNull { it.pubDate },
            lastRefreshStatus = "success"
        )
        return ParsedFeedResult(finalFeed, articles)
    }

    private fun parseAtom(
        xml: String,
        feedUrl: String,
        feedId: String,
        sinceDate: Long?
    ): ParsedFeedResult {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var feedTitle = ""
        var feedLink = feedUrl
        var feedDesc = ""
        var feedImage: String? = null

        var inEntry = false
        var entryTitle = ""
        var entryLink = ""
        var entryContent = ""
        var entrySummary = ""
        var entryDateStr = ""
        var entryImage: String? = null
        var entryId = ""
        val entryMediaHtml = mutableListOf<String>()

        val articles = mutableListOf<ArticleEntity>()
        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.lowercase(Locale.ROOT) ?: ""

            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when {
                        tag == "entry" -> {
                            inEntry = true
                            entryTitle = ""
                            entryLink = ""
                            entryContent = ""
                            entrySummary = ""
                            entryDateStr = ""
                            entryImage = null
                            entryId = ""
                            entryMediaHtml.clear()
                        }
                        inEntry -> {
                            when (tag) {
                                "title" -> if (entryTitle.isEmpty()) entryTitle = safeNextText(parser)
                                "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel") ?: "alternate"
                                    val href = parser.getAttributeValue(null, "href") ?: ""
                                    val mime = parser.getAttributeValue(null, "type") ?: ""
                                    if (rel.equals("enclosure", ignoreCase = true) && href.isNotBlank()) {
                                        val resolved = resolveUrl(href, feedUrl)
                                        if (isHttpUrl(resolved)) {
                                            if (mime.startsWith("audio/", ignoreCase = true) || audioExtRegex.containsMatchIn(resolved)) {
                                                val tagHtml = """<figure><audio controls preload="metadata" src="${escapeHtmlAttr(resolved)}"></audio></figure>"""
                                                if (entryMediaHtml.none { it.contains(resolved) }) entryMediaHtml += tagHtml
                                            } else if (mime.startsWith("video/", ignoreCase = true) || videoExtRegex.containsMatchIn(resolved)) {
                                                val tagHtml = """<figure><video controls playsinline preload="metadata" src="${escapeHtmlAttr(resolved)}"></video></figure>"""
                                                if (entryMediaHtml.none { it.contains(resolved) }) entryMediaHtml += tagHtml
                                            }
                                        }
                                    }
                                    if ((rel == "alternate" || (rel == "enclosure" && entryLink.isEmpty()) || entryLink.isEmpty()) && href.isNotBlank()) {
                                        entryLink = href
                                    }
                                }
                                "id" -> if (entryId.isEmpty()) entryId = safeNextText(parser)
                                "summary" -> if (entrySummary.isEmpty()) entrySummary = safeNextText(parser)
                                "content" -> {
                                    val txt = safeNextText(parser)
                                    if (txt.isNotEmpty()) entryContent = txt
                                }
                                "updated", "published" -> if (entryDateStr.isEmpty()) entryDateStr = safeNextText(parser)
                                "media:content", "media:thumbnail", "itunes:image" -> {
                                    val mediaUrl = parser.getAttributeValue(null, "url")
                                        ?: parser.getAttributeValue(null, "href")
                                    val mediaType = parser.getAttributeValue(null, "type") ?: ""
                                    val medium = parser.getAttributeValue(null, "medium") ?: ""
                                    if (!mediaUrl.isNullOrBlank()) {
                                        val resolved = resolveUrl(mediaUrl, feedUrl)
                                        if (mediaType.startsWith("audio/", ignoreCase = true) || medium.equals("audio", ignoreCase = true) || audioExtRegex.containsMatchIn(resolved)) {
                                            if (isHttpUrl(resolved)) {
                                                val tagHtml = """<figure><audio controls preload="metadata" src="${escapeHtmlAttr(resolved)}"></audio></figure>"""
                                                if (entryMediaHtml.none { it.contains(resolved) }) entryMediaHtml += tagHtml
                                            }
                                        } else if (mediaType.startsWith("video/", ignoreCase = true) || medium.equals("video", ignoreCase = true) || videoExtRegex.containsMatchIn(resolved)) {
                                            if (isHttpUrl(resolved)) {
                                                val tagHtml = """<figure><video controls playsinline preload="metadata" src="${escapeHtmlAttr(resolved)}"></video></figure>"""
                                                if (entryMediaHtml.none { it.contains(resolved) }) entryMediaHtml += tagHtml
                                            }
                                        } else if (entryImage == null && !faviconRegex.containsMatchIn(resolved)) {
                                            entryImage = resolved
                                        }
                                    }
                                }
                            }
                        }
                        !inEntry -> {
                            when (tag) {
                                "title" -> if (feedTitle.isEmpty()) feedTitle = safeNextText(parser)
                                "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel") ?: "alternate"
                                    val href = parser.getAttributeValue(null, "href") ?: ""
                                    if (rel == "alternate" && href.isNotBlank()) feedLink = resolveUrl(href, feedUrl)
                                }
                                "subtitle", "description" -> if (feedDesc.isEmpty()) feedDesc = safeNextText(parser)
                                "icon", "logo" -> if (feedImage == null) {
                                    val u = resolveUrl(safeNextText(parser), feedUrl)
                                    if (!faviconRegex.containsMatchIn(u)) feedImage = u
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (tag) {
                        "entry" -> {
                            inEntry = false
                            val rawContent = entryContent.ifBlank { entrySummary }
                            val pubDate = parseDate(entryDateStr).coerceAtMost(System.currentTimeMillis())
                            if (sinceDate == null || pubDate > sinceDate) {
                                val resolvedLink = resolveUrl(entryLink.ifBlank { entryId }, feedUrl)
                                val decodedTitle = decodeHtml(entryTitle).ifBlank {
                                    snippetFromHtml(rawContent).take(55).ifBlank { "Untitled" }
                                }
                                val finalImage = entryImage ?: extractBestImage(rawContent, resolvedLink)
                                val evidenza = EvidenzaLevel.compute(decodedTitle, pubDate, finalImage != null)
                                val combinedContent = buildCombinedMediaContent(entryMediaHtml, rawContent)

                                articles += ArticleEntity(
                                    id = UUID.randomUUID().toString(),
                                    feedId = feedId,
                                    title = decodedTitle,
                                    link = resolvedLink,
                                    pubDate = pubDate,
                                    contentSnippet = snippetFromHtml(entrySummary.ifBlank { rawContent }),
                                    content = combinedContent.ifBlank { null },
                                    imageUrl = finalImage,
                                    isRead = false,
                                    isFavorite = false,
                                    evidenza = evidenza
                                )
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        val finalFeed = FeedEntity(
            id = feedId,
            title = decodeHtml(feedTitle).ifBlank { hostFallback(feedUrl) },
            description = snippetFromHtml(feedDesc),
            link = feedLink,
            feedUrl = feedUrl,
            imageUrl = feedImage,
            lastFetched = System.currentTimeMillis(),
            lastArticleDate = articles.maxOfOrNull { it.pubDate },
            lastRefreshStatus = "success"
        )
        return ParsedFeedResult(finalFeed, articles)
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText()?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractBestImage(html: String, baseUrl: String): String? {
        if (html.isBlank()) return null
        val ytMatch = youtubeRegex.find(html)
        if (ytMatch != null) {
            return "https://img.youtube.com/vi/${ytMatch.groupValues[1]}/hqdefault.jpg"
        }
        return try {
            val doc = Jsoup.parseBodyFragment(html, baseUrl)
            val imgs = doc.select("img")
            for (img in imgs) {
                val src = img.absUrl("src").ifBlank { img.attr("src") }
                if (src.isBlank() || src.startsWith("data:", ignoreCase = true)) continue
                if (ignoredImageRegex.containsMatchIn(src) || faviconRegex.containsMatchIn(src)) continue
                val w = img.attr("width").toIntOrNull()
                val h = img.attr("height").toIntOrNull()
                if ((w != null && w < 40) || (h != null && h < 40)) continue
                return resolveUrl(src, baseUrl)
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private val dirtyCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u00AD\uFFFC\uFFFD\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]""")
    private val unicodeSpacesRegex = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")

    private fun snippetFromHtml(html: String): String {
        if (html.isBlank()) return ""
        val plain = Jsoup.parse(html).text()
            .replace(dirtyCharsRegex, "")
            .replace(unicodeSpacesRegex, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (plain.length > 220) plain.take(217) + "..." else plain
    }

    private fun decodeHtml(text: String): String {
        return Parser.unescapeEntities(text, false)
            .replace(dirtyCharsRegex, "")
            .replace(unicodeSpacesRegex, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val audioExtRegex = Regex("""\.(mp3|m4a|aac|ogg|oga|wav|flac|opus)(\?.*)?$""", RegexOption.IGNORE_CASE)
    private val videoExtRegex = Regex("""\.(mp4|m4v|webm|mov|ogv)(\?.*)?$""", RegexOption.IGNORE_CASE)

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    private fun escapeHtmlAttr(value: String): String =
        value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private fun buildCombinedMediaContent(mediaTags: List<String>, rawContent: String): String {
        if (mediaTags.isEmpty()) return rawContent
        val missing = mediaTags.filter { tag ->
            val srcMatch = Regex("""src="([^"]+)"""").find(tag)?.groupValues?.get(1).orEmpty()
            srcMatch.isNotEmpty() && !rawContent.contains(srcMatch)
        }
        return if (missing.isEmpty()) rawContent else "${missing.joinToString("\n")}\n$rawContent"
    }

    private fun resolveUrl(candidate: String, base: String): String {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return base
        return try {
            URI(base).resolve(trimmed).toString()
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun hostFallback(url: String): String {
        return try {
            URI(url).host?.removePrefix("www.") ?: "Feed"
        } catch (_: Exception) {
            "Feed"
        }
    }

    fun parseDate(dateStr: String): Long {
        if (dateStr.isBlank()) return System.currentTimeMillis()
        val clean = dateStr.trim().replace(Regex("\\s+"), " ")
        val patterns = listOf(
            "EEE, d MMM yyyy HH:mm:ss z",
            "EEE, d MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss XXX",
            "EEE, d MMM yyyy HH:mm:ss",
            "EEE, d MMM yyyy HH:mm z",
            "EEE, d MMM yyyy HH:mm Z",
            "EEE, d MMM yyyy HH:mm XXX",
            "EEE, d MMM yyyy HH:mm",
            "d MMM yyyy HH:mm:ss z",
            "d MMM yyyy HH:mm:ss Z",
            "d MMM yyyy HH:mm:ss XXX",
            "d MMM yyyy HH:mm:ss",
            "d MMM yyyy HH:mm z",
            "d MMM yyyy HH:mm Z",
            "d MMM yyyy HH:mm XXX",
            "d MMM yyyy HH:mm",
            "d MMM yyyy",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm'Z'",
            "yyyy-MM-dd'T'HH:mmXXX",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    if (pattern.endsWith("'Z'") || (!pattern.contains('z', ignoreCase = true) && !pattern.contains("XXX"))) {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                }
                val parsed = sdf.parse(clean)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }
}
