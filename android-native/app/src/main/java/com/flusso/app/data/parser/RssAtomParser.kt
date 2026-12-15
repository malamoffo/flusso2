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

    private fun snippetFromHtml(html: String): String {
        if (html.isBlank()) return ""
        val plain = Jsoup.parse(html).text().trim().replace(Regex("\\s+"), " ")
        return if (plain.length > 220) plain.take(217) + "..." else plain
    }

    private fun decodeHtml(text: String): String {
        return Parser.unescapeEntities(text, false).trim()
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
        val clean = dateStr.trim()
        val patterns = listOf(
            "EEE, d MMM yyyy HH:mm:ss z",
            "EEE, d MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss",
            "d MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(clean)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }
}
