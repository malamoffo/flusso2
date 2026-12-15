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
            val sanitizedFallback = sanitizeHtml(rawFallback, article.link)
            val plainFallback = Jsoup.parse(sanitizedFallback).text()

            val fallbackEntity = ArticleContentEntity(
                id = article.id,
                title = article.title,
                contentHtml = sanitizedFallback,
                textContent = plainFallback,
                length = plainFallback.length,
                excerpt = article.contentSnippet ?: plainFallback.take(180),
                byline = "",
                siteName = "",
                isScraped = false
            )
            db.articleContentDao().upsert(fallbackEntity)
            fallbackEntity
        }

    private fun extractReadableContent(rawHtml: String, article: ArticleEntity): ArticleContentEntity? {
        var prepared = rawHtml
            .replace(Regex("""<media:thumbnail[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE), """<img src="$1" />""")
            .replace(Regex("""<media:content[^>]+url=["']([^"']+)["'][^>]*/?>""", RegexOption.IGNORE_CASE), """<img src="$1" />""")
            .replace(youtubeIframeRegex) { match ->
                """<figure><img src="https://img.youtube.com/vi/${match.groupValues[1]}/hqdefault.jpg" alt="Video" /></figure>"""
            }

        val doc: Document = Jsoup.parse(prepared, article.link)
        doc.select("script, style, nav, footer, aside, noscript, form, iframe, .ads, .advertisement, .social-share").remove()

        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.ifBlank { doc.selectFirst("h1")?.text() }
            ?.ifBlank { doc.title() }
            ?: article.title

        val byline = doc.selectFirst("meta[name=author]")?.attr("content") ?: ""
        val siteName = doc.selectFirst("meta[property=og:site_name]")?.attr("content") ?: ""

        // Score candidate content containers (Readability-style)
        val candidates = doc.select("article, main, [role=main], .post-content, .article-content, .entry-content, div, section")
        var bestElement: Element? = null
        var bestScore = -1.0

        for (el in candidates) {
            val paragraphs = el.select("> p, > div > p")
            val textLen = el.text().length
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
        val sanitized = sanitizeHtml(bodyHtml, article.link)
        val plain = Jsoup.parse(sanitized).text().trim()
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

    private fun sanitizeHtml(html: String, baseUrl: String): String {
        val safelist = Safelist.relaxed()
            .addTags("figure", "figcaption")
            .addAttributes("img", "src", "alt")
            .addAttributes("a", "href")
        return Jsoup.clean(html, baseUrl, safelist)
    }
}
