package com.flusso.app.data.parser

import com.flusso.app.data.network.FlussoHttpClient
import org.jsoup.Jsoup
import java.net.URI

object FeedDiscovery {
    private val commonPaths = listOf(
        "feed",
        "rss",
        "rss.xml",
        "index.xml",
        "atom.xml",
        "feed.xml"
    )

    suspend fun discoverFeedUrl(rawInput: String): String {
        val normalizedUrl = normalizeInputUrl(rawInput)
        val initial = runCatching {
            FlussoHttpClient.fetchText(normalizedUrl, isRss = false)
        }.getOrNull() ?: return normalizedUrl

        val trimmed = initial.body.trimStart()
        if (looksLikeFeedXml(trimmed)) {
            return normalizedUrl
        }

        // 1. Check <link rel="alternate" type="application/rss+xml|atom+xml">
        val doc = Jsoup.parse(initial.body, normalizedUrl)
        val alternateLinks = doc.select("link[rel=alternate]")
        for (link in alternateLinks) {
            val type = link.attr("type").lowercase()
            val href = link.absUrl("href").ifBlank { link.attr("href") }
            if (href.isNotBlank() && (type.contains("rss") || type.contains("atom") || type.contains("xml"))) {
                return resolveCandidate(href, normalizedUrl)
            }
        }

        // 2. Check <a> links pointing to RSS/Atom feeds
        val anchors = doc.select("a[href]")
        for (a in anchors) {
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            val title = a.attr("title").lowercase()
            val text = a.text().lowercase()
            val looksLikeLink = title.contains("rss") || title.contains("feed") || title.contains("atom") ||
                text.contains("rss") || text.contains("feed") || text.contains("atom") ||
                href.matches(Regex(".*\\.(xml|rss|atom)(\\?.*)?$", RegexOption.IGNORE_CASE)) ||
                href.contains("/rss", ignoreCase = true) || href.contains("/feed", ignoreCase = true)

            if (href.isNotBlank() && looksLikeLink) {
                val candidate = resolveCandidate(href, normalizedUrl)
                val probe = runCatching { FlussoHttpClient.fetchText(candidate, isRss = true) }.getOrNull()
                if (probe != null && looksLikeFeedXml(probe.body.trimStart())) {
                    return candidate
                }
            }
        }

        // 3. Probe standard feed paths
        val base = if (normalizedUrl.endsWith("/")) normalizedUrl else "$normalizedUrl/"
        for (path in commonPaths) {
            val candidate = resolveCandidate(path, base)
            val probe = runCatching { FlussoHttpClient.fetchText(candidate, isRss = true) }.getOrNull()
            if (probe != null && looksLikeFeedXml(probe.body.trimStart())) {
                return candidate
            }
        }

        return normalizedUrl
    }

    private fun normalizeInputUrl(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun looksLikeFeedXml(content: String): Boolean {
        return content.startsWith("<?xml") ||
            content.startsWith("<rss", ignoreCase = true) ||
            content.startsWith("<feed", ignoreCase = true)
    }

    private fun resolveCandidate(href: String, base: String): String {
        return try {
            URI(base).resolve(href).toString()
        } catch (_: Exception) {
            href
        }
    }
}
