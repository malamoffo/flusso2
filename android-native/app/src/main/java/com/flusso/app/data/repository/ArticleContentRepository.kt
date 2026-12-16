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

class ArticleContentRepository(private val db: FlussoDatabase) {
    private val youtubeIframeRegex = Regex(
        """<iframe[^>]+src=["'](?:https?:)?//(?:www\.)?(?:youtube(?:-nocookie)?\.com/(?:embed/|v/|watch\?v=)|youtu\.be/)([a-zA-Z0-9_-]{11})[^"']*["'][^>]*></iframe>""",
        RegexOption.IGNORE_CASE
    )
    private val dirtyCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u00AD\uFFFC\uFFFD\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]""")
    private val unicodeSpacesRegex = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")

    suspend fun getOrFetchArticleContent(article: ArticleEntity): ArticleContentEntity =
        withContext(Dispatchers.IO) {
            val cached = db.articleContentDao().getById(article.id)
            if (cached != null && cached.isScraped && cached.contentHtml.length > 200) {
                return@withContext cached
            }

            // Scrape full article HTML if possible
            val scraped = runCatching {
                val res = FlussoHttpClient.fetchText(article.link, isRss = false)
                if (res.body.isNotBlank()) extractReadableContent(res.body, article) else null
            }.getOrNull()

            if (scraped != null && scraped.contentHtml.length > 200) {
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

    private fun extractReadableContent(rawHtml: String, article: ArticleEntity): ArticleContentEntity? {
        val prepared = rawHtml
            .replace(Regex("""<media:thumbnail[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE), """<img src="$1" />""")
            .replace(Regex("""<media:content[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE), """<img src="$1" />""")
            .replace(youtubeIframeRegex) { match ->
                """<figure><img src="https://img.youtube.com/vi/${match.groupValues[1]}/hqdefault.jpg" alt="Video" /></figure>"""
            }

        val doc: Document = Jsoup.parse(prepared, article.link)
        doc.select(
            "script, style, nav, footer, aside, header, noscript, form, button, input, select, textarea, template, svg, canvas, iframe, object, embed, " +
                "[hidden], [aria-hidden=true], .sr-only, .visually-hidden, .screen-reader-text, " +
                ".ads, .advertisement, .social-share, .share-buttons, .sharedaddy, .jp-relatedposts, .related-posts, .newsletter-signup, .comments-area"
        ).remove()

        val title = cleanPlainText(
            doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?.ifBlank { doc.selectFirst("h1")?.text() }
                ?.ifBlank { doc.title() }
                ?: article.title
        )

        val byline = cleanPlainText(doc.selectFirst("meta[name=author]")?.attr("content") ?: "")
        val siteName = cleanPlainText(doc.selectFirst("meta[property=og:site_name]")?.attr("content") ?: "")

        // Score candidate content containers (Readability-style)
        val candidates = doc.select("article, main, [role=main], [itemprop=articleBody], .post-content, .article-content, .entry-content, .article-body, div, section")
        var bestElement: Element? = null
        var bestScore = -1.0

        for (el in candidates) {
            val paragraphs = el.select("> p, > div > p")
            val textLen = cleanPlainText(el.text()).length
            if (textLen < 180) continue

            val commaCount = el.text().count { it == ',' || it == '.' }
            val linkDensity = el.select("a").text().length.toDouble() / textLen.coerceAtLeast(1)
            if (linkDensity > 0.45) continue

            var score = textLen * (1.0 - linkDensity) + paragraphs.size * 45.0 + commaCount * 4.0
            if (el.tagName() == "article" || el.tagName() == "main") score *= 1.35

            if (score > bestScore) {
                bestScore = score
                bestElement = el
            }
        }

        val bodyHtml = bestElement?.html() ?: return null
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
        val safelist = Safelist.relaxed()
            .addTags("figure", "figcaption")
            .addAttributes("img", "src", "alt")
            .addAttributes("a", "href")
        val cleanedRaw = Jsoup.clean(html, baseUrl, safelist)
        val doc = Jsoup.parseBodyFragment(cleanedRaw)
        val normalizedTitle = cleanPlainText(articleTitle)

        // Strip invisible/dirty chars in text nodes (outside <pre>/<code>) and prune empty containers
        for (el in doc.select("p, li, h1, h2, h3, h4, h5, h6, blockquote, div, span, a")) {
            if (el.selectFirst("img") != null) continue
            val text = cleanPlainText(el.text())
            if (text.isEmpty() || (el.tagName() == "li" && text.length <= 2 && text.all { !it.isLetterOrDigit() })) {
                el.remove()
            } else if ((el.tagName() == "h1" || el.tagName() == "h2") &&
                normalizedTitle.isNotEmpty() &&
                text.equals(normalizedTitle, ignoreCase = true)
            ) {
                el.remove()
            }
        }
        for (list in doc.select("ul, ol")) {
            if (list.select("li").isEmpty()) {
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
