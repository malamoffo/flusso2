package com.flusso.app.data.repository

import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleContentEntity
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Safelist

data class AllowedEmbedInfo(
    val src: String,
    val kind: String,
    val provider: String
)

object EmbeddedMediaAllowlist {
    private val ytIdRegex = Regex(
        """(?:youtube(?:-nocookie)?\.com/(?:embed/|v/|watch\?v=|shorts/)|youtu\.be/)([a-zA-Z0-9_-]{11})""",
        RegexOption.IGNORE_CASE
    )
    private val vimeoEmbedRegex = Regex("""^/video/\d+""")
    private val vimeoWatchRegex = Regex("""^/(\d+)""")
    private val spotifyEmbedRegex = Regex("""^/embed/(track|album|playlist|episode|show)/[a-zA-Z0-9]+""")

    fun normalize(rawUrl: String): AllowedEmbedInfo? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        val uri = runCatching { java.net.URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (!uri.userInfo.isNullOrEmpty()) return null

        val host = uri.host?.lowercase() ?: return null
        val path = uri.rawPath.orEmpty()
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()

        val ytMatch = ytIdRegex.find(candidate)
        if (ytMatch != null && host in setOf(
                "youtube.com",
                "www.youtube.com",
                "m.youtube.com",
                "youtube-nocookie.com",
                "www.youtube-nocookie.com",
                "youtu.be"
            )
        ) {
            return AllowedEmbedInfo(
                src = "https://www.youtube-nocookie.com/embed/${ytMatch.groupValues[1]}",
                kind = "video",
                provider = "YouTube"
            )
        }

        if (host == "player.vimeo.com" && vimeoEmbedRegex.containsMatchIn(path)) {
            return AllowedEmbedInfo("https://player.vimeo.com$path", "video", "Vimeo")
        }
        if (host == "vimeo.com" || host == "www.vimeo.com") {
            val id = vimeoWatchRegex.find(path)?.groupValues?.get(1)
            if (!id.isNullOrEmpty()) {
                return AllowedEmbedInfo("https://player.vimeo.com/video/$id", "video", "Vimeo")
            }
        }

        if (host == "open.spotify.com") {
            val embedPath = if (path.startsWith("/embed/")) path else "/embed$path"
            if (spotifyEmbedRegex.containsMatchIn(embedPath)) {
                return AllowedEmbedInfo("https://open.spotify.com$embedPath", "audio", "Spotify")
            }
        }

        if (host == "w.soundcloud.com" && path.startsWith("/player/")) {
            val scUrl = Regex("""(?:^|&)url=([^&]+)""").find(uri.rawQuery.orEmpty())?.groupValues?.get(1)
            if (!scUrl.isNullOrEmpty()) {
                return AllowedEmbedInfo(
                    src = "https://w.soundcloud.com/player/?url=$scUrl&color=%23ff5500&auto_play=false&hide_related=true&show_comments=false",
                    kind = "audio",
                    provider = "SoundCloud"
                )
            }
        }

        if (host == "embed.podcasts.apple.com") {
            return AllowedEmbedInfo("https://embed.podcasts.apple.com$path$query", "audio", "Apple Podcasts")
        }

        if (host == "bandcamp.com" && path.startsWith("/EmbeddedPlayer/")) {
            return AllowedEmbedInfo("https://bandcamp.com$path", "audio", "Bandcamp")
        }

        if ((host == "www.dailymotion.com" || host == "dailymotion.com" || host == "geo.dailymotion.com") &&
            (path.startsWith("/embed/") || path.startsWith("/player/"))
        ) {
            return AllowedEmbedInfo("https://$host$path$query", "video", "Dailymotion")
        }

        if (host == "rumble.com" && path.startsWith("/embed/")) {
            return AllowedEmbedInfo("https://rumble.com$path", "video", "Rumble")
        }

        if (host == "odysee.com" && path.startsWith("/$/embed/")) {
            return AllowedEmbedInfo("https://odysee.com$path", "video", "Odysee")
        }

        if (host == "player.twitch.tv") {
            return AllowedEmbedInfo("https://player.twitch.tv$path$query", "video", "Twitch")
        }

        if ((host == "substack.com" || host.endsWith(".substack.com")) && path.contains("/embed")) {
            return AllowedEmbedInfo("https://$host$path", "audio", "Substack")
        }

        return null
    }
}

class ArticleContentRepository(private val db: FlussoDatabase) {
    private val dirtyCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u00AD\uFFFC\uFFFD\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]""")
    private val unicodeSpacesRegex = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")

    private val noiseAttrTokenRegex = Regex(
        """(?:^|[\s_-])(ads|ad-slot|ad-unit|ad-wrapper|ad-container|advert|advertiser|advertisement|sponsored|sponsored-content|native-ad|nativead|concert|outbrain|taboola|mgid|""" +
            """comments?|comment-section|comment-list|comment-form|respond|disqus|coral-talk|fb-comments|join-conversation|""" +
            """related|related-posts|related-articles|related-stories|related-links|related-content|jp-relatedposts|""" +
            """more-stories|more-articles|more-from|read-next|read-more|also-read|you-might-like|recommended|trending|popular-posts|most-read|most-popular|popular-widget|top-stories|recirculation|bottom-recirc|further-reading|""" +
            """leggi-anche|potrebbe-interessarti|articoli-correlati|notizie-correlate|correlati|""" +
            """newsletter-signup|newsletter-form|newsletter-box|newsletter-cta|newsletter-banner|newsletter-popup|newsletter-widget|newsletter-card|newsletter-subscribe|newsletter-embed|newsletter-colophon|cta--newsletter|subscribe|subscribe-box|subscribe-form|subscribe-widget|subscribe-cta|signup|sign-up|signup-box|signup-form|signup-widget|paywall|membership-wall|piano-offer|promo|promo-box|promotion|""" +
            """sharedaddy|share-buttons|share-bar|share-links|social-share|social-links|follow-us|follow-topics?|follow-authors?|follow-widget|author-follow|addthis|sharethis|""" +
            """sidebar|breadcrumb|breadcrumbs|tag-list|post-tags|article-tags|author-bio|author-box|author-card|article-footer|entry-footer|post-footer|story-footer|""" +
            """cookie-banner|cookie-consent|gdpr|masthead|site-header|site-footer|nav-links|pagination|post-navigation|prev-next|""" +
            """widget|popup|modal|drawer|sr-only|visually-hidden|screen-reader-text|ampimg|canary-link)(?:$|[\s_-])""",
        RegexOption.IGNORE_CASE
    )

    private val contentContainerProtectRegex = Regex(
        """(?:^|[\s_-])(newsletter-container|newsletter-body|newsletter-content|newsletter-wrapper|newsletter-article|newsletter-post|newsletter-main|newsletter-email|article-body|article-content|entry-content|post-content)(?:$|[\s_-])""",
        RegexOption.IGNORE_CASE
    )

    private val hiddenStyleRegex = Regex("""display\s*:\s*none|visibility\s*:\s*hidden""", RegexOption.IGNORE_CASE)

    private val boilerplateTextRegex = Regex(
        """^(leggi anche|potrebbe interessarti|continua a leggere|articoli correlati|notizie correlate|ti potrebbe interessare|""" +
            """read more|read next|also read|related articles|related stories|more from|recommended for you|""" +
            """subscribe to|sign up for|iscriviti alla newsletter|seguici su|follow us on|follow topics and authors|""" +
            """advertiser content(?:\s+from)?|this is the title for the native ad|sponsored content|contenuto sponsorizzato|""" +
            """most popular|popular stories|top stories|più letti|i più letti|più popolari|""" +
            """share this article|condividi questo articolo|the post .* appeared first on|copyright ©|all rights reserved|tutti i diritti riservati|cookie policy|privacy policy)\b""",
        RegexOption.IGNORE_CASE
    )

    private val relatedHeadingRegex = Regex(
        """^(leggi anche|potrebbe interessarti|articoli correlati|notizie correlate|related|related articles|related posts|related stories|more stories|more from|recommended|trending|most popular|popular stories|top stories|più letti|i più letti|più popolari|advertiser content(?:\s+from)?|comments|commenti)\b:?$""",
        RegexOption.IGNORE_CASE
    )

    private val terminalSectionRegex = Regex(
        """^(most popular|popular stories|top stories|trending now|più letti|i più letti|più popolari|related articles|related stories|related posts|articoli correlati|notizie correlate|more from\b|altro da\b|follow topics and authors|advertiser content(?:\s+from)?|this is the title for the native ad|join the conversation|comments|commenti)\b""",
        RegexOption.IGNORE_CASE
    )

    private val staleNoiseMarkerRegex = Regex(
        """follow topics and authors|advertiser content from|this is the title for the native ad|\bmost popular\b|where to buy:|sign up to get the best deals|posts from this author will be added|kill the newsletter!\s*feed settings""",
        RegexOption.IGNORE_CASE
    )

    private val nonParagraphHtmlRegex = Regex("""<(h[1-6]|ul|ol|form)\b""", RegexOption.IGNORE_CASE)

    suspend fun getOrFetchArticleContent(article: ArticleEntity): ArticleContentEntity =
        withContext(Dispatchers.IO) {
            val cached = db.articleContentDao().getById(article.id)
            val articleHost = runCatching { java.net.URI(article.link).host }.getOrNull().orEmpty()
            val isTheVergeArticle = articleHost.equals("theverge.com", ignoreCase = true) ||
                articleHost.endsWith(".theverge.com", ignoreCase = true)
            val isKillTheNewsletterArticle = articleHost.equals("kill-the-newsletter.com", ignoreCase = true) ||
                articleHost.endsWith(".kill-the-newsletter.com", ignoreCase = true)
            val isStaleVergeCache = isTheVergeArticle &&
                cached != null && nonParagraphHtmlRegex.containsMatchIn(cached.contentHtml)
            val isStaleNewsletterCache = isKillTheNewsletterArticle &&
                cached != null && cached.textContent.length < 300
            val isStaleYouTubeThumbCache = cached != null &&
                cached.contentHtml.contains("img.youtube.com/vi/", ignoreCase = true) &&
                !cached.contentHtml.contains("<iframe", ignoreCase = true)
            if (cached != null && cached.isScraped && cached.contentHtml.length > 120 &&
                !staleNoiseMarkerRegex.containsMatchIn(cached.textContent) &&
                !isStaleVergeCache &&
                !isStaleNewsletterCache &&
                !isStaleYouTubeThumbCache
            ) {
                return@withContext cached
            }

            // Scrape full article HTML if possible
            val scraped = runCatching {
                val res = FlussoHttpClient.fetchText(article.link, isRss = false)
                if (res.body.isNotBlank()) extractReadableContent(res.body, article) else null
            }.getOrNull()

            if (scraped != null && scraped.contentHtml.length > 100) {
                db.articleContentDao().upsert(scraped)
                return@withContext scraped
            }

            // Fallback to RSS feed content / snippet
            val rawFallback = article.content?.takeIf { it.isNotBlank() }
                ?: "<p>${article.contentSnippet ?: article.title}</p>"
            val sanitizedFallback = sanitizeHtml(rawFallback, article.link, article.title)
            val plainFallback = cleanPlainText(Jsoup.parse(sanitizedFallback).text())

            val fallbackEntity = ArticleContentEntity(
                id = article.id,
                title = cleanPlainText(article.title),
                contentHtml = sanitizedFallback,
                textContent = plainFallback,
                length = plainFallback.length,
                excerpt = cleanPlainText(article.contentSnippet ?: plainFallback.take(180)),
                byline = "",
                siteName = "",
                isScraped = false
            )
            db.articleContentDao().upsert(fallbackEntity)
            fallbackEntity
        }

    private fun isNoiseElement(el: Element): Boolean {
        val tag = el.tagName().lowercase()
        if (tag == "body" || tag == "html") return false
        val style = el.attr("style")
        if (style.isNotBlank() && hiddenStyleRegex.containsMatchIn(style)) {
            return true
        }
        val descriptor = buildString {
            append(el.id())
            append(' ')
            append(el.className())
            append(' ')
            append(el.attr("data-testid"))
            append(' ')
            append(el.attr("data-component"))
            append(' ')
            append(el.attr("aria-label"))
        }
        if (descriptor.isNotBlank() && contentContainerProtectRegex.containsMatchIn(descriptor)) {
            return false
        }
        val role = el.attr("role").lowercase()
        if (role in setOf("complementary", "banner", "navigation", "contentinfo", "dialog", "search", "menubar", "toolbar")) {
            return true
        }
        return descriptor.isNotBlank() && noiseAttrTokenRegex.containsMatchIn(descriptor)
    }

    private fun stripKillTheNewsletterFooter(root: Element) {
        val ktnLinks = root.select("""a[href*="kill-the-newsletter.com/feeds/"]""").filter { a ->
            val txt = cleanPlainText(a.text())
            txt.contains("kill the newsletter", ignoreCase = true) &&
                txt.contains("feed settings", ignoreCase = true)
        }
        if (ktnLinks.isEmpty()) return
        if (cleanPlainText(root.text()).length < 120) return

        for (a in ktnLinks) {
            val container = a.closest("p") ?: a.closest("small") ?: a
            val prev = container.previousElementSibling()
            if (prev != null && prev.tagName().equals("hr", ignoreCase = true)) {
                prev.remove()
            }
            if (container.parent() != null) {
                container.remove()
            }
        }
    }

    private fun stripExternalSections(root: Element) {
        root.select(
            "script, style, nav, footer, aside, header, noscript, form, button, input, select, textarea, template, svg, canvas, object, embed, " +
                "[hidden], [aria-hidden=true], [role=complementary], [role=banner], [role=navigation], [role=contentinfo], [role=dialog], [role=search], " +
                ".wp-block-latest-posts, .wp-block-tag-cloud, .ampimg, .canary-link"
        ).remove()

        root.select("iframe").toList().forEach { iframe ->
            val src = iframe.absUrl("src").ifBlank { iframe.attr("src").ifBlank { iframe.attr("data-src") } }
            if (EmbeddedMediaAllowlist.normalize(src) == null) {
                iframe.remove()
            }
        }

        val toRemove = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root || el.tagName().equals("body", true) || el.tagName().equals("html", true)) continue
            if (el.tagName().equals("iframe", true) || el.tagName().equals("video", true) || el.tagName().equals("audio", true)) continue
            if (el.selectFirst("iframe, video, audio") != null) continue
            if (isNoiseElement(el)) {
                toRemove.add(el)
            }
        }
        for (el in toRemove) {
            if (el.parent() != null) {
                el.remove()
            }
        }

        stripKillTheNewsletterFooter(root)
    }

    private fun extractReadableContent(rawHtml: String, article: ArticleEntity): ArticleContentEntity? {
        val prepared = rawHtml
            .replace(Regex("""<media:thumbnail[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE), """<img src="$1" />""")
            .replace(Regex("""<media:content[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE)) { match ->
                val full = match.value
                val url = match.groupValues[1]
                when {
                    Regex("""\bmedium=["']audio["']|\btype=["']audio/""", RegexOption.IGNORE_CASE).containsMatchIn(full) ||
                        Regex("""\.(mp3|m4a|aac|ogg|wav|flac)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ->
                        """<audio controls preload="metadata" src="$url"></audio>"""
                    Regex("""\bmedium=["']video["']|\btype=["']video/""", RegexOption.IGNORE_CASE).containsMatchIn(full) ||
                        Regex("""\.(mp4|m4v|webm|mov)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ->
                        """<video controls playsinline preload="metadata" src="$url"></video>"""
                    else -> """<img src="$url" />"""
                }
            }

        val doc: Document = Jsoup.parse(prepared, article.link)
        stripExternalSections(doc.body())

        val title = cleanPlainText(
            doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?.ifBlank { doc.selectFirst("h1")?.text() }
                ?.ifBlank { doc.title() }
                ?: article.title
        )

        val byline = cleanPlainText(doc.selectFirst("meta[name=author]")?.attr("content") ?: "")
        val siteName = cleanPlainText(doc.selectFirst("meta[property=og:site_name]")?.attr("content") ?: "")

        // The Verge / Duet CMS: extract strictly the article body <p> paragraphs, excluding widgets/cards/CTAs
        val vergeParagraphs = doc.select(
            ".duet--article--article-body-component:not(.duet--article--block-placement) p, p.duet--article--standard-paragraph"
        ).filter { p ->
            if (p.closest("form, .duet--cta--newsletter, .duet--article--product-card, .tly2fw0") != null) {
                return@filter false
            }
            val txt = cleanPlainText(p.text())
            txt.isNotEmpty() && !boilerplateTextRegex.containsMatchIn(txt)
        }

        if (vergeParagraphs.isNotEmpty()) {
            val vergeHtml = vergeParagraphs.joinToString("\n") { it.outerHtml() }
            val vergeSanitized = sanitizeHtml(vergeHtml, article.link, article.title)
            val vergePlain = cleanPlainText(Jsoup.parse(vergeSanitized).text())
            if (vergePlain.length >= 80) {
                return ArticleContentEntity(
                    id = article.id,
                    title = title,
                    contentHtml = vergeSanitized,
                    textContent = vergePlain,
                    length = vergePlain.length,
                    excerpt = vergePlain.take(180),
                    byline = byline,
                    siteName = siteName,
                    isScraped = true
                )
            }
        }

        val semanticSelector = "[itemprop=articleBody], .article-body, .article-content, .entry-content, .post-content, .story-body, .post-body, .article__body, .story__body, .newsletter-body, .newsletter-content"
        val candidates = doc.select("article, main, [role=main], $semanticSelector, div, section")

        var bestElement: Element? = null
        var bestScore = -1.0

        for (el in candidates) {
            // Skip index/listing wrappers containing multiple separate <article> elements
            if (!el.tagName().equals("article", true) && el.select("article").size >= 2) {
                continue
            }

            val text = cleanPlainText(el.text())
            val textLen = text.length
            if (textLen < 180) continue

            val linkDensity = cleanPlainText(el.select("a").text()).length.toDouble() / textLen.coerceAtLeast(1)
            if (linkDensity > 0.38) continue

            val proseParagraphs = el.select("p").filter { p ->
                val pText = cleanPlainText(p.text())
                pText.length >= 25 && !boilerplateTextRegex.containsMatchIn(pText)
            }
            val pTextLen = proseParagraphs.sumOf { cleanPlainText(it.text()).length }
            if (pTextLen < 100 && proseParagraphs.isEmpty()) continue

            val directParagraphs = el.select("> p, > div > p").size
            val commaCount = text.count { it == ',' || it == '.' }
            val nonProseLen = (textLen - pTextLen).coerceAtLeast(0)

            var score = (pTextLen * 1.65 + nonProseLen * 0.25) * (1.0 - linkDensity) +
                directParagraphs * 45.0 +
                commaCount * 3.5

            if (el.`is`(semanticSelector)) {
                score *= 1.95
            } else if (el.tagName().equals("article", true)) {
                score *= 1.55
            } else if (el.tagName().equals("main", true) || el.attr("role").equals("main", true)) {
                score *= 1.05
            }

            // Penalize bloated outer layout wrappers packed with non-paragraph cards/UI
            if (pTextLen > 120 && textLen > pTextLen * 2.2) {
                score *= 0.42
            }

            if (score > bestScore) {
                bestScore = score
                bestElement = el
            }
        }

        val chosen = bestElement ?: return null
        val workingCopy = chosen.clone()
        stripExternalSections(workingCopy)

        val bodyHtml = workingCopy.html()
        val sanitized = sanitizeHtml(bodyHtml, article.link, article.title)
        val plain = cleanPlainText(Jsoup.parse(sanitized).text())
        if (plain.length < 120) return null

        return ArticleContentEntity(
            id = article.id,
            title = title,
            contentHtml = sanitized,
            textContent = plain,
            length = plain.length,
            excerpt = plain.take(180),
            byline = byline,
            siteName = siteName,
            isScraped = true
        )
    }

    private fun sanitizeHtml(html: String, baseUrl: String, articleTitle: String): String {
        val preDoc = Jsoup.parseBodyFragment(html)
        stripExternalSections(preDoc.body())

        val safelist = Safelist.relaxed()
            .addTags("figure", "figcaption", "video", "audio", "source", "iframe")
            .addAttributes("img", "src", "alt")
            .addAttributes("a", "href")
            .addAttributes("video", "src", "poster", "type", "controls", "playsinline", "preload")
            .addAttributes("audio", "src", "type", "controls", "preload")
            .addAttributes("source", "src", "type")
            .addAttributes("iframe", "src", "title", "data-embed-kind", "data-embed-provider")
            .addProtocols("video", "src", "http", "https")
            .addProtocols("video", "poster", "http", "https")
            .addProtocols("audio", "src", "http", "https")
            .addProtocols("source", "src", "http", "https")
            .addProtocols("iframe", "src", "http", "https")
        val cleanedRaw = Jsoup.clean(preDoc.body().html(), baseUrl, safelist)
        val doc = Jsoup.parseBodyFragment(cleanedRaw, baseUrl)
        val normalizedTitle = cleanPlainText(articleTitle)

        // Enforce strict embed allowlist & safe controls on media tags
        doc.select("iframe").toList().forEach { iframe ->
            val rawSrc = iframe.absUrl("src").ifBlank { iframe.attr("src") }
            val embed = EmbeddedMediaAllowlist.normalize(rawSrc)
            if (embed == null) {
                iframe.remove()
            } else {
                iframe.attr("src", embed.src)
                iframe.attr("data-embed-kind", embed.kind)
                iframe.attr("data-embed-provider", embed.provider)
                if (iframe.attr("title").isBlank()) {
                    iframe.attr("title", "${embed.provider} player")
                }
            }
        }
        doc.select("video, audio").toList().forEach { media ->
            val rawSrc = media.absUrl("src").ifBlank { media.attr("src") }
            val sourceEl = media.selectFirst("source[src]")
            val resolvedSrc = when {
                rawSrc.startsWith("https://", true) || rawSrc.startsWith("http://", true) -> rawSrc
                sourceEl != null -> sourceEl.absUrl("src").ifBlank { sourceEl.attr("src") }
                else -> ""
            }
            if (!resolvedSrc.startsWith("https://", true) && !resolvedSrc.startsWith("http://", true)) {
                media.remove()
            } else {
                media.attr("src", resolvedSrc)
                media.attr("controls", "")
                media.attr("preload", "metadata")
                media.removeAttr("autoplay")
                if (media.tagName().equals("video", true)) {
                    media.attr("playsinline", "")
                }
            }
        }

        // Truncate trailing post-article widgets (Most Popular, Follow topics/authors, Advertiser Content)
        val container = doc.body()
        var cumulativeTextLen = 0
        for (el in container.select("h1, h2, h3, h4, h5, h6, p, div, section, span")) {
            if (el.parent() == null) continue
            val txt = cleanPlainText(el.text())
            if (txt.isEmpty()) continue

            if (cumulativeTextLen >= 220 && txt.length <= 320 && terminalSectionRegex.containsMatchIn(txt)) {
                var current: Element? = el
                while (current != null && current !== container) {
                    var sib = current.nextElementSibling()
                    while (sib != null) {
                        val nextSib = sib.nextElementSibling()
                        sib.remove()
                        sib = nextSib
                    }
                    val parent = current.parent()
                    current.remove()
                    if (parent == null || parent === container ||
                        cleanPlainText(parent.text()).isNotEmpty() ||
                        parent.selectFirst("img") != null
                    ) {
                        break
                    }
                    current = parent
                }
                break
            }

            if (el.tagName() == "p" && !boilerplateTextRegex.containsMatchIn(txt)) {
                cumulativeTextLen += txt.length
            }
        }

        // Remove related-post / follow-topic heading + following link/tag list blocks and boilerplate paragraphs
        val followPromptRegex = Regex("""^follow topics and authors\b""", RegexOption.IGNORE_CASE)
        for (heading in doc.select("h2, h3, h4, h5, h6, strong, p")) {
            if (heading.parent() == null) continue
            val txt = cleanPlainText(heading.text())
            val isFollowPrompt = followPromptRegex.containsMatchIn(txt)
            if (relatedHeadingRegex.containsMatchIn(txt) || isFollowPrompt) {
                val next = heading.nextElementSibling()
                if (next != null && (next.tagName() == "ul" || next.tagName() == "ol")) {
                    val items = next.select("li")
                    val nextLen = cleanPlainText(next.text()).length.coerceAtLeast(1)
                    val nextLinkRatio = cleanPlainText(next.select("a").text()).length.toDouble() / nextLen
                    val shortTagList = isFollowPrompt && items.size <= 12 &&
                        items.all { cleanPlainText(it.text()).length <= 60 }
                    if (nextLinkRatio > 0.55 || shortTagList) {
                        next.remove()
                    }
                }
                heading.remove()
            }
        }

        // Strip invisible/dirty chars, duplicate titles, promo/boilerplate lines, and link-only lists
        for (el in doc.select("p, li, h1, h2, h3, h4, h5, h6, blockquote, div, span, a")) {
            if (el.parent() == null) continue
            if (el.selectFirst("img, video, audio, iframe") != null) continue
            val text = cleanPlainText(el.text())
            if (text.isEmpty() || (el.tagName() == "li" && text.length <= 2 && text.all { !it.isLetterOrDigit() })) {
                el.remove()
            } else if ((el.tagName() == "h1" || el.tagName() == "h2") &&
                normalizedTitle.isNotEmpty() &&
                text.equals(normalizedTitle, ignoreCase = true)
            ) {
                el.remove()
            } else if (el.tagName() in setOf("p", "div", "span") &&
                text.length <= 260 &&
                boilerplateTextRegex.containsMatchIn(text)
            ) {
                el.remove()
            }
        }

        for (list in doc.select("ul, ol")) {
            val items = list.select("li")
            if (items.isEmpty()) {
                list.remove()
                continue
            }
            val listTextLen = cleanPlainText(list.text()).length
            val listLinkLen = cleanPlainText(list.select("a").text()).length
            if (listTextLen > 0 && items.size >= 3 && listLinkLen.toDouble() / listTextLen > 0.85) {
                list.remove()
            }
        }

        return cleanHtmlString(doc.body().html())
    }

    private fun cleanHtmlString(input: String): String = input
        .replace("&nbsp;", " ")
        .replace("&#160;", " ")
        .replace("&#xA0;", " ", ignoreCase = true)
        .replace("&#8203;", "")
        .replace("&#x200B;", "", ignoreCase = true)
        .replace("&#65279;", "")
        .replace(dirtyCharsRegex, "")
        .replace(unicodeSpacesRegex, " ")
        .trim()

    private fun cleanPlainText(input: String): String = input
        .replace(dirtyCharsRegex, "")
        .replace(unicodeSpacesRegex, " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
