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
        val alternateCandidates = extractAlternateFeedLinks(initial.body, normalizedUrl)
        if (alternateCandidates.isNotEmpty()) {
            return alternateCandidates.first()
        }

        // 2. Check <a> links pointing to RSS/Atom feeds
        val anchorCandidates = extractAnchorFeedCandidates(initial.body, normalizedUrl)
        for (candidate in anchorCandidates) {
            val probe = runCatching { FlussoHttpClient.fetchText(candidate, isRss = true) }.getOrNull()
            if (probe != null && looksLikeFeedXml(probe.body.trimStart())) {
                return candidate
            }
        }

        // 3. Probe standard feed paths
        for (candidate in buildCommonProbeUrls(normalizedUrl)) {
            val probe = runCatching { FlussoHttpClient.fetchText(candidate, isRss = true) }.getOrNull()
            if (probe != null && looksLikeFeedXml(probe.body.trimStart())) {
                return candidate
            }
        }

        return normalizedUrl
    }

    internal fun extractAlternateFeedLinks(html: String, baseUrl: String): List<String> {
        val doc = Jsoup.parse(html, baseUrl)
        return doc.select("link[rel=alternate]").mapNotNull { link ->
            val type = link.attr("type").lowercase()
            val href = link.absUrl("href").ifBlank { link.attr("href") }
            if (href.isNotBlank() && (type.contains("rss") || type.contains("atom") || type.contains("xml"))) {
                resolveCandidate(href, baseUrl)
            } else {
                null
            }
        }
    }

    internal fun extractAnchorFeedCandidates(html: String, baseUrl: String): List<String> {
        val doc = Jsoup.parse(html, baseUrl)
        val anchorFeedRegex = Regex(".*\\.(xml|rss|atom)(\\?.*)?$", RegexOption.IGNORE_CASE)
        return doc.select("a[href]").mapNotNull { a ->
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            val title = a.attr("title").lowercase()
            val text = a.text().lowercase()
            val looksLikeLink = title.contains("rss") || title.contains("feed") || title.contains("atom") ||
                text.contains("rss") || text.contains("feed") || text.contains("atom") ||
                anchorFeedRegex.matches(href) ||
                href.contains("/rss", ignoreCase = true) || href.contains("/feed", ignoreCase = true)

            if (href.isNotBlank() && looksLikeLink) {
                resolveCandidate(href, baseUrl)
            } else {
                null
            }
        }.distinct()
    }

    internal fun buildCommonProbeUrls(normalizedUrl: String): List<String> {
        val base = if (normalizedUrl.endsWith("/")) normalizedUrl else "$normalizedUrl/"
        return commonPaths.map { path -> resolveCandidate(path, base) }
    }

    internal fun normalizeInputUrl(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    internal fun looksLikeFeedXml(content: String): Boolean {
        val trimmed = content.trimStart()
        return trimmed.startsWith("<?xml") ||
            trimmed.startsWith("<rss", ignoreCase = true) ||
            trimmed.startsWith("<feed", ignoreCase = true)
    }

    internal fun resolveCandidate(href: String, base: String): String {
        return try {
            URI(base).resolve(href).toString()
        } catch (_: Exception) {
            href
        }
    }
}
