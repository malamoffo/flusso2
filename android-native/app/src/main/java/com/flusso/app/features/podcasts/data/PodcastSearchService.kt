package com.flusso.app.features.podcasts.data

import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class PodcastSearchResponse(
    val results: List<PodcastSearchResult>,
    val matchedCategory: String? = null,
    val partialError: String? = null
)

/**
 * Unified Podcast Search across Apple Podcasts (iTunes Search API) and Spreaker.
 * Podcast Index is intentionally excluded per user request.
 */
object PodcastSearchService {
    data class PodcastCategory(val id: String, val label: String)

    private data class CategoryMatcher(val id: String, val label: String, val terms: List<String>)

    val PODCAST_CATEGORIES: List<PodcastCategory> = listOf(
        PodcastCategory("1318", "Tecnologia"),
        PodcastCategory("1489", "Notizie"),
        PodcastCategory("1533", "Scienza"),
        PodcastCategory("1324", "Società"),
        PodcastCategory("1321", "Business"),
        PodcastCategory("1303", "Comedy"),
        PodcastCategory("1487", "Storia"),
        PodcastCategory("1488", "True Crime"),
        PodcastCategory("1545", "Sport"),
        PodcastCategory("1512", "Salute"),
        PodcastCategory("1310", "Musica"),
        PodcastCategory("1309", "Cinema e TV"),
        PodcastCategory("1304", "Educazione"),
        PodcastCategory("1301", "Arte")
    )

    private val CATEGORY_MATCHERS: List<CategoryMatcher> = listOf(
        CategoryMatcher("1301", "Arte", listOf("arte", "art", "arts", "design", "architettura", "fotografia", "libri", "letteratura", "moda", "cultura")),
        CategoryMatcher("1318", "Tecnologia", listOf("tecnologia", "tech", "technology", "informatica", "software", "programmazione", "coding", "ai", "gadget", "digital")),
        CategoryMatcher("1489", "Notizie", listOf("notizie", "news", "attualita", "politica", "giornalismo", "cronaca")),
        CategoryMatcher("1533", "Scienza", listOf("scienza", "science", "spazio", "astronomia", "fisica", "biologia", "natura", "medicina")),
        CategoryMatcher("1324", "Società", listOf("societa", "society", "culture", "filosofia", "psicologia", "relazioni", "viaggi")),
        CategoryMatcher("1321", "Business", listOf("business", "economia", "finanza", "marketing", "startup", "lavoro", "imprenditoria", "investimenti", "investing")),
        CategoryMatcher("1303", "Comedy", listOf("comedy", "commedia", "comicita", "umorismo", "satira", "standup")),
        CategoryMatcher("1487", "Storia", listOf("storia", "history", "storico", "archeologia")),
        CategoryMatcher("1488", "True Crime", listOf("true crime", "crime", "crimine", "giallo", "mistero", "cronaca nera")),
        CategoryMatcher("1545", "Sport", listOf("sport", "sports", "calcio", "football", "basket", "formula 1", "f1", "motorsport", "ciclismo", "tennis", "running")),
        CategoryMatcher("1512", "Salute", listOf("salute", "health", "benessere", "fitness", "wellness", "nutrizione", "mindfulness", "mental health")),
        CategoryMatcher("1310", "Musica", listOf("musica", "music", "album", "cantanti", "rock", "pop", "jazz", "hip hop", "rap")),
        CategoryMatcher("1309", "Cinema e TV", listOf("cinema", "film", "tv", "serie tv", "movies", "televisione", "animazione")),
        CategoryMatcher("1304", "Educazione", listOf("educazione", "education", "formazione", "corsi", "imparare", "lingue", "scuola", "universita"))
    )

    private val ISO_FORMATS = listOf(
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd"
    )

    private fun stripAccents(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").lowercase(Locale.ROOT)
    }

    private fun findMatchingCategory(query: String): CategoryMatcher? {
        val q = stripAccents(query).trim()
        if (q.length < 2) return null
        CATEGORY_MATCHERS.firstOrNull { cat ->
            cat.terms.any { term -> term == q || stripAccents(cat.label) == q }
        }?.let { return it }

        if (q.length >= 3) {
            CATEGORY_MATCHERS.firstOrNull { cat ->
                cat.terms.any { term ->
                    (term.length >= 3 && (term.contains(q) || q.contains(term)))
                }
            }?.let { return it }
        }
        return null
    }

    private fun parseTimestamp(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val asLong = s.toLongOrNull()
        if (asLong != null && asLong > 100_000_000L) {
            return if (asLong < 10_000_000_000L) asLong * 1000L else asLong
        }
        for (pattern in ISO_FORMATS) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val parsed = sdf.parse(s)?.time
                if (parsed != null && parsed > 0L) return parsed
            }
        }
        return null
    }

    private fun hasWordMatch(haystackNorm: String, needleNorm: String): Boolean {
        if (haystackNorm.isEmpty() || needleNorm.isEmpty()) return false
        val escaped = Regex.escape(needleNorm)
        return Regex("(^|[^a-z0-9])$escaped($|[^a-z0-9])").containsMatchIn(haystackNorm)
    }

    private fun rankSearchResults(
        items: List<PodcastSearchResult>,
        query: String,
        matchedCat: CategoryMatcher?,
        categoryFeedKeys: Set<String>
    ): List<PodcastSearchResult> {
        val qNorm = stripAccents(query).trim()
        val tokens = qNorm.split(Regex("\\s+")).filter { it.length >= 2 }
        val catTerms = matchedCat?.terms?.map { stripAccents(it) } ?: emptyList()

        data class Scored(val item: PodcastSearchResult, val tier: Int, val subScore: Int, val ts: Long, val sourcesCount: Int)

        val scored = items.map { item ->
            val titleNorm = stripAccents(item.title)
            val authorNorm = stripAccents(item.author)
            val descNorm = stripAccents(item.description.orEmpty())
            val genresNorm = item.genres.map { stripAccents(it) }
            val feedKey = normalizeUrlKey(item.feedUrl)

            val titleContains = titleNorm.contains(qNorm)
            val titleWord = hasWordMatch(titleNorm, qNorm)
            val titleAllTokens = tokens.size > 1 && tokens.all { titleNorm.contains(it) }

            val inCategory = categoryFeedKeys.contains(feedKey) ||
                genresNorm.any { g ->
                    g.contains(qNorm) || catTerms.any { t -> t.length >= 3 && g.contains(t) }
                }

            val descContains = descNorm.contains(qNorm) || authorNorm.contains(qNorm) ||
                (tokens.size > 1 && tokens.all { descNorm.contains(it) || authorNorm.contains(it) })
            val descWord = hasWordMatch(descNorm, qNorm) || hasWordMatch(authorNorm, qNorm)

            val tier: Int
            val subScore: Int
            when {
                titleContains || titleAllTokens -> {
                    tier = 0
                    subScore = (if (titleNorm == qNorm) 100 else 0) +
                        (if (titleNorm.startsWith(qNorm)) 40 else 0) +
                        (if (titleWord) 25 else 0) +
                        (if (inCategory) 10 else 0)
                }
                inCategory -> {
                    tier = 1
                    subScore = (if (categoryFeedKeys.contains(feedKey)) 30 else 0) +
                        (if (descWord) 15 else if (descContains) 8 else 0)
                }
                descContains -> {
                    tier = 2
                    subScore = if (descWord) 20 else 5
                }
                else -> {
                    tier = 3
                    subScore = 0
                }
            }

            Scored(
                item = item,
                tier = tier,
                subScore = subScore,
                ts = item.lastReleaseDate ?: 0L,
                sourcesCount = item.sources.size
            )
        }

        return scored.sortedWith(
            compareBy<Scored> { it.tier }
                .thenByDescending { it.subScore }
                .thenByDescending { it.ts }
                .thenByDescending { it.sourcesCount }
        ).map { it.item }
    }

    suspend fun search(query: String): PodcastSearchResponse = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@coroutineScope PodcastSearchResponse(emptyList())

        val matchedCategory = findMatchingCategory(trimmed)

        val appleDeferred = async(Dispatchers.IO) { runCatching { searchApple(trimmed) } }
        val spreakerDeferred = async(Dispatchers.IO) { runCatching { searchSpreaker(trimmed) } }
        val categoryDeferred = matchedCategory?.let { cat ->
            async(Dispatchers.IO) { runCatching { fetchByCategory(cat.id, limit = 18) } }
        }

        val appleRes = appleDeferred.await()
        val spreakerRes = spreakerDeferred.await()
        val catItems = categoryDeferred?.await()?.getOrDefault(emptyList()) ?: emptyList()

        val failed = mutableListOf<String>()
        if (appleRes.isFailure) failed.add("Apple Podcasts")
        if (spreakerRes.isFailure) failed.add("Spreaker")

        val categoryFeedKeys = catItems.map { normalizeUrlKey(it.feedUrl) }.toSet()

        val merged = mergeAndDedupe(
            listOf(
                appleRes.getOrDefault(emptyList()),
                spreakerRes.getOrDefault(emptyList()),
                catItems
            )
        )

        val ranked = rankSearchResults(merged, trimmed, matchedCategory, categoryFeedKeys)

        PodcastSearchResponse(
            results = ranked,
            matchedCategory = matchedCategory?.label,
            partialError = if (failed.size == 1) {
                "Risultati parziali (${failed.first()} non raggiungibile)"
            } else if (failed.size == 2) {
                "Impossibile contattare Apple Podcasts e Spreaker"
            } else null
        )
    }

    private suspend fun fetchJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "Flusso2/1.1 (Android Podcast Search)")
            .build()
        FlussoHttpClient.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            JSONObject(resp.body?.string().orEmpty())
        }
    }

    private fun mapAppleItem(item: JSONObject): PodcastSearchResult? {
        val feedUrl = item.optString("feedUrl").trim()
        val title = item.optString("collectionName").trim()
        if (feedUrl.isEmpty() || title.isEmpty() || !feedUrl.startsWith("http", true)) return null
        val artwork = item.optString("artworkUrl600").ifBlank { item.optString("artworkUrl100") }.trim()
        val genres = mutableListOf<String>()
        item.optJSONArray("genres")?.let { arr ->
            for (j in 0 until arr.length()) {
                val g = arr.optString(j).trim()
                if (g.isNotEmpty()) genres.add(g)
            }
        }
        val primaryGenre = item.optString("primaryGenreName").trim()
        if (primaryGenre.isNotEmpty() && !genres.contains(primaryGenre)) genres.add(primaryGenre)
        return PodcastSearchResult(
            id = "apple:${item.optLong("collectionId", feedUrl.hashCode().toLong())}",
            title = title,
            author = item.optString("artistName").trim(),
            feedUrl = feedUrl,
            artworkUrl = artwork.takeIf { it.startsWith("http", true) },
            episodeCount = item.optInt("trackCount").takeIf { it > 0 },
            sources = listOf(PodcastSource.APPLE),
            genres = genres,
            lastReleaseDate = parseTimestamp(item.optString("releaseDate"))
        )
    }

    private suspend fun searchApple(query: String): List<PodcastSearchResult> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val itDeferred = async(Dispatchers.IO) {
            runCatching {
                fetchAppleUrl("https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&limit=25&term=$encoded")
            }
        }
        val globalDeferred = async(Dispatchers.IO) {
            runCatching {
                fetchAppleUrl("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=25&term=$encoded")
            }
        }
        val itRes = itDeferred.await()
        val globalRes = globalDeferred.await()
        if (itRes.isFailure && globalRes.isFailure) {
            throw itRes.exceptionOrNull() ?: globalRes.exceptionOrNull()!!
        }
        mergeAndDedupe(
            listOf(
                itRes.getOrDefault(emptyList()),
                globalRes.getOrDefault(emptyList())
            )
        )
    }

    private suspend fun fetchAppleUrl(url: String): List<PodcastSearchResult> {
        val json = fetchJson(url)
        val arr = json.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<PodcastSearchResult>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            mapAppleItem(item)?.let { out.add(it) }
        }
        return out
    }

    private suspend fun searchSpreaker(query: String): List<PodcastSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = fetchJson("https://api.spreaker.com/v2/search?type=shows&q=$encoded&limit=25")
        val items = json.optJSONObject("response")?.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<PodcastSearchResult>(items.length())
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val showId = item.optString("show_id").trim()
            val title = item.optString("title").trim()
            if (showId.isEmpty() || title.isEmpty()) continue
            val explicitRss = item.optString("rss_url").trim()
            val feedUrl = if (explicitRss.startsWith("http", true)) {
                explicitRss
            } else {
                "https://www.spreaker.com/show/$showId/episodes/feed"
            }
            val artwork = item.optString("image_url").ifBlank { item.optString("image_original_url") }.trim()
            val author = item.optJSONObject("author")?.optString("fullname").orEmpty()
                .ifBlank { item.optString("author_name") }.trim()
            val categoryName = item.optString("category_name").trim()
            val lastTs = parseTimestamp(
                item.optString("last_episode_at").ifBlank { item.optString("updated_at") }
            )
            out.add(
                PodcastSearchResult(
                    id = "spreaker:$showId",
                    title = title,
                    author = author,
                    feedUrl = feedUrl,
                    artworkUrl = artwork.takeIf { it.startsWith("http", true) },
                    description = item.optString("description").trim().ifEmpty { null },
                    episodeCount = item.optInt("episodes_count").takeIf { it > 0 },
                    sources = listOf(PodcastSource.SPREAKER),
                    genres = if (categoryName.isNotEmpty()) listOf(categoryName) else emptyList(),
                    lastReleaseDate = lastTs
                )
            )
        }
        return out
    }

    private suspend fun fetchSpreakerShowById(showId: String): PodcastSearchResult? {
        val json = runCatching { fetchJson("https://api.spreaker.com/v2/shows/$showId") }.getOrNull()
            ?: return null
        val item = json.optJSONObject("response")?.optJSONObject("show") ?: return null
        val title = item.optString("title").trim()
        if (title.isEmpty()) return null
        val explicitRss = item.optString("rss_url").trim()
        val feedUrl = if (explicitRss.startsWith("http", true)) {
            explicitRss
        } else {
            "https://www.spreaker.com/show/$showId/episodes/feed"
        }
        val artwork = item.optString("image_url").ifBlank { item.optString("image_original_url") }.trim()
        val author = item.optJSONObject("author")?.optString("fullname").orEmpty()
            .ifBlank { item.optString("author_name") }.trim()
        val categoryName = item.optString("category_name").trim()
        val lastTs = parseTimestamp(
            item.optString("last_episode_at").ifBlank { item.optString("updated_at") }
        )
        return PodcastSearchResult(
            id = "spreaker:$showId",
            title = title,
            author = author,
            feedUrl = feedUrl,
            artworkUrl = artwork.takeIf { it.startsWith("http", true) },
            description = item.optString("description").trim().ifEmpty { null },
            episodeCount = item.optInt("episodes_count").takeIf { it > 0 },
            sources = listOf(PodcastSource.SPREAKER),
            genres = if (categoryName.isNotEmpty()) listOf(categoryName) else emptyList(),
            lastReleaseDate = lastTs
        )
    }

    private fun normalizeCompareText(raw: String): String =
        stripAccents(raw).replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun extractHost(url: String): String =
        runCatching {
            java.net.URI(url.trim()).host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: ""
        }.getOrDefault("")

    private fun pickBestDirectoryMatch(
        podcast: PodcastEntity,
        candidates: List<PodcastSearchResult>
    ): PodcastSearchResult? {
        if (candidates.isEmpty()) return null
        val podFeedKey = normalizeUrlKey(podcast.feedUrl)
        val podHost = extractHost(podcast.feedUrl)
        val podTitleNorm = normalizeCompareText(podcast.title)
        val podAuthorNorm = normalizeCompareText(podcast.author)

        val titleFreq = HashMap<String, Int>()
        for (c in candidates) {
            val t = normalizeCompareText(c.title)
            if (t.isNotEmpty()) titleFreq[t] = (titleFreq[t] ?: 0) + 1
        }

        var bestItem: PodcastSearchResult? = null
        var bestScore = 0
        for (cand in candidates) {
            val candFeedKey = normalizeUrlKey(cand.feedUrl)
            val candHost = extractHost(cand.feedUrl)
            val candTitleNorm = normalizeCompareText(cand.title)
            val candAuthorNorm = normalizeCompareText(cand.author)

            val exactFeedMatch = podFeedKey.isNotEmpty() && candFeedKey == podFeedKey
            val exactTitleMatch = podTitleNorm.isNotEmpty() && candTitleNorm == podTitleNorm
            val compatibleAuthor = podAuthorNorm.isNotEmpty() && candAuthorNorm.isNotEmpty() &&
                (candAuthorNorm == podAuthorNorm ||
                    candAuthorNorm.contains(podAuthorNorm) ||
                    podAuthorNorm.contains(candAuthorNorm))
            val sameHostMatch = podHost.isNotEmpty() && candHost == podHost

            var score = when {
                exactFeedMatch -> 1000
                exactTitleMatch && compatibleAuthor -> 600
                exactTitleMatch && sameHostMatch -> 450
                exactTitleMatch && podAuthorNorm.isEmpty() && podTitleNorm.length >= 6 &&
                    (titleFreq[candTitleNorm] ?: 0) == 1 -> 350
                else -> 0
            }
            if (score <= 0) continue
            if (PodcastSource.APPLE in cand.sources) score += 40
            if (exactTitleMatch) score += 20
            if (!cand.artworkUrl.isNullOrBlank()) score += 5

            if (score > bestScore) {
                bestScore = score
                bestItem = cand
            }
        }
        return bestItem
    }

    suspend fun findDirectoryMatch(podcast: PodcastEntity): PodcastSearchResult? = coroutineScope {
        val spreakerIdMatch = Regex("spreaker\\.com/show/(\\d+)", RegexOption.IGNORE_CASE)
            .find(podcast.feedUrl)?.groupValues?.getOrNull(1)

        val candidates = mutableListOf<PodcastSearchResult>()
        val spreakerDirectDeferred = spreakerIdMatch?.let { sid ->
            async(Dispatchers.IO) { fetchSpreakerShowById(sid) }
        }

        val titleQuery = podcast.title.trim()
        if (titleQuery.length >= 2 && !titleQuery.startsWith("http", true)) {
            val appleDeferred = async(Dispatchers.IO) { runCatching { searchApple(titleQuery) }.getOrDefault(emptyList()) }
            val spreakerDeferred = async(Dispatchers.IO) { runCatching { searchSpreaker(titleQuery) }.getOrDefault(emptyList()) }
            candidates.addAll(appleDeferred.await())
            candidates.addAll(spreakerDeferred.await())
        }
        spreakerDirectDeferred?.await()?.let { candidates.add(it) }

        var merged = mergeAndDedupe(listOf(candidates))
        val podFeedKey = normalizeUrlKey(podcast.feedUrl)
        val hasExactFeed = merged.any { normalizeUrlKey(it.feedUrl) == podFeedKey }
        if (!hasExactFeed) {
            val authorQuery = podcast.author.trim()
            val fallbackQuery = when {
                authorQuery.length >= 2 && !authorQuery.equals(titleQuery, true) && !authorQuery.startsWith("http", true) ->
                    authorQuery
                else -> null
            }
            if (fallbackQuery != null) {
                val apple2 = async(Dispatchers.IO) { runCatching { searchApple(fallbackQuery) }.getOrDefault(emptyList()) }
                val spreaker2 = async(Dispatchers.IO) { runCatching { searchSpreaker(fallbackQuery) }.getOrDefault(emptyList()) }
                merged = mergeAndDedupe(listOf(merged, apple2.await(), spreaker2.await()))
            }
        }

        pickBestDirectoryMatch(podcast, merged)
    }

    private fun mergeAndDedupe(lists: List<List<PodcastSearchResult>>): List<PodcastSearchResult> {
        val byUrl = LinkedHashMap<String, PodcastSearchResult>()
        val byTitleAuthor = HashMap<String, String>()
        for (list in lists) {
            for (item in list) {
                val urlKey = normalizeUrlKey(item.feedUrl)
                val taKey = normalizeTitleAuthorKey(item.title, item.author)
                val existingKey = when {
                    byUrl.containsKey(urlKey) -> urlKey
                    item.author.isNotBlank() && byTitleAuthor.containsKey(taKey) -> byTitleAuthor[taKey]
                    else -> null
                }
                if (existingKey != null) {
                    val prev = byUrl[existingKey]!!
                    val combinedSources = (prev.sources + item.sources).distinct()
                    val combinedGenres = (prev.genres + item.genres).distinct()
                    val latestTs = maxOf(prev.lastReleaseDate ?: 0L, item.lastReleaseDate ?: 0L).takeIf { it > 0L }
                    byUrl[existingKey] = prev.copy(
                        sources = combinedSources,
                        artworkUrl = prev.artworkUrl ?: item.artworkUrl,
                        description = prev.description ?: item.description,
                        episodeCount = prev.episodeCount ?: item.episodeCount,
                        genres = combinedGenres,
                        lastReleaseDate = latestTs
                    )
                } else {
                    byUrl[urlKey] = item
                    if (item.author.isNotBlank()) byTitleAuthor[taKey] = urlKey
                }
            }
        }
        return byUrl.values.toList()
    }

    fun normalizeUrlKey(url: String): String =
        url.trim()
            .lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')

    private fun normalizeTitleAuthorKey(title: String, author: String): String {
        val clean = { s: String -> s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim() }
        return "${clean(title)}|${clean(author)}"
    }

    suspend fun fetchByCategory(genreId: String, limit: Int = 18): List<PodcastSearchResult> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(6, 30)
        val collectionIds = mutableListOf<String>()
        runCatching {
            val chartJson = fetchJson("https://itunes.apple.com/it/rss/toppodcasts/limit=$safeLimit/genre=$genreId/json")
            val entries = chartJson.optJSONObject("feed")?.optJSONArray("entry")
            if (entries != null) {
                for (i in 0 until entries.length()) {
                    val id = entries.optJSONObject(i)
                        ?.optJSONObject("id")
                        ?.optJSONObject("attributes")
                        ?.optString("im:id")
                        ?.trim()
                        .orEmpty()
                    if (id.isNotEmpty() && id.all { it.isDigit() }) collectionIds.add(id)
                }
            }
        }

        val itemsArray = if (collectionIds.isNotEmpty()) {
            runCatching {
                val idsParam = collectionIds.take(safeLimit).joinToString(",")
                fetchJson("https://itunes.apple.com/lookup?id=$idsParam&entity=podcast&country=IT")
                    .optJSONArray("results")
            }.getOrNull()
        } else null

        val finalArray = if (itemsArray != null && itemsArray.length() > 0) {
            itemsArray
        } else {
            fetchJson("https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&genreId=$genreId&limit=$safeLimit&term=podcast")
                .optJSONArray("results")
        } ?: return@withContext emptyList()

        val byId = LinkedHashMap<String, PodcastSearchResult>()
        for (i in 0 until finalArray.length()) {
            val item = finalArray.optJSONObject(i) ?: continue
            val mapped = mapAppleItem(item) ?: continue
            val idStr = item.optLong("collectionId", mapped.feedUrl.hashCode().toLong()).toString()
            byId[idStr] = mapped
        }

        if (collectionIds.isNotEmpty()) {
            val ordered = mutableListOf<PodcastSearchResult>()
            for (cid in collectionIds) {
                byId.remove(cid)?.let { ordered.add(it) }
            }
            ordered.addAll(byId.values)
            ordered
        } else {
            byId.values.toList()
        }
    }

    suspend fun fetchRelatedPodcasts(
        title: String,
        author: String = "",
        feedUrl: String = "",
        description: String = ""
    ): List<PodcastSearchResult> = coroutineScope {
        val currentKey = if (feedUrl.isNotBlank()) normalizeUrlKey(feedUrl) else ""
        val currentTitleNorm = stripAccents(title).trim()
        val combinedText = "$title $author $description"
        val matchedCat = findMatchingCategory(title) ?: findMatchingCategory(combinedText)

        var genreId: String? = matchedCat?.id
        // Try looking up the show on Apple first to get exact primaryGenreId when possible
        if (title.isNotBlank()) {
            runCatching {
                val enc = URLEncoder.encode(title.trim(), "UTF-8")
                val json = fetchJson("https://itunes.apple.com/search?media=podcast&entity=podcast&country=IT&limit=5&term=$enc")
                val arr = json.optJSONArray("results")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val itemKey = normalizeUrlKey(item.optString("feedUrl"))
                        val itemTitle = stripAccents(item.optString("collectionName")).trim()
                        if ((currentKey.isNotEmpty() && itemKey == currentKey) ||
                            (currentTitleNorm.isNotEmpty() && itemTitle == currentTitleNorm)
                        ) {
                            val gId = item.optString("primaryGenreId").trim()
                            if (gId.isNotEmpty() && gId.all { it.isDigit() }) {
                                genreId = gId
                                break
                            }
                            val gName = item.optString("primaryGenreName").trim()
                            if (gName.isNotEmpty()) {
                                findMatchingCategory(gName)?.id?.let { genreId = it; return@runCatching }
                            }
                        }
                    }
                }
            }
        }

        val candidates = mutableListOf<PodcastSearchResult>()
        val catDeferred: Deferred<List<PodcastSearchResult>>? = genreId?.let { gid ->
            async(Dispatchers.IO) { runCatching { fetchByCategory(gid, limit = 16) }.getOrDefault(emptyList()) }
        }
        val querySeed = (matchedCat?.label ?: title.split(Regex("\\s+")).take(2).joinToString(" ")).trim()
        val searchDeferred: Deferred<List<PodcastSearchResult>>? = if (querySeed.length >= 2) {
            async(Dispatchers.IO) { runCatching { searchApple(querySeed) }.getOrDefault(emptyList()) }
        } else {
            null
        }

        catDeferred?.await()?.let { candidates.addAll(it) }
        searchDeferred?.await()?.let { candidates.addAll(it) }

        mergeAndDedupe(listOf(candidates))
            .filter { cand ->
                val candKey = normalizeUrlKey(cand.feedUrl)
                val candTitleNorm = stripAccents(cand.title).trim()
                if (currentKey.isNotEmpty() && candKey == currentKey) return@filter false
                if (currentTitleNorm.isNotEmpty() && candTitleNorm == currentTitleNorm) return@filter false
                true
            }
            .take(9)
    }

    data class OpmlPodcastEntry(val title: String, val feedUrl: String)

    fun parseOpml(xml: String): List<OpmlPodcastEntry> {
        val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(java.io.StringReader(xml))
        val results = mutableListOf<OpmlPodcastEntry>()
        val seen = HashSet<String>()
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name.equals("outline", true)) {
                val rawUrl = (parser.getAttributeValue(null, "xmlUrl")
                    ?: parser.getAttributeValue(null, "xmlurl")
                    ?: "").trim()
                if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
                    val key = normalizeUrlKey(rawUrl)
                    if (seen.add(key)) {
                        val title = (parser.getAttributeValue(null, "title")
                            ?: parser.getAttributeValue(null, "text")
                            ?: rawUrl).trim()
                        results.add(OpmlPodcastEntry(title = title, feedUrl = rawUrl))
                    }
                }
            }
            event = parser.next()
        }
        return results
    }

    fun buildOpml(podcasts: List<PodcastEntity>): String {
        val sorted = podcasts.sortedBy { it.title.lowercase(Locale.ROOT) }
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<opml version="1.0">""")
        sb.appendLine("  <head>")
        sb.appendLine("    <title>Flusso2 Podcasts</title>")
        sb.appendLine("  </head>")
        sb.appendLine("  <body>")
        for (pod in sorted) {
            val titleEsc = escapeXml(pod.title)
            val xmlEsc = escapeXml(pod.feedUrl)
            val htmlAttr = pod.websiteUrl?.takeIf { it.isNotBlank() }?.let { """ htmlUrl="${escapeXml(it)}"""" } ?: ""
            sb.appendLine(
                """    <outline type="rss" text="$titleEsc" title="$titleEsc" xmlUrl="$xmlEsc"$htmlAttr />"""
            )
        }
        sb.appendLine("  </body>")
        sb.appendLine("</opml>")
        return sb.toString()
    }

    private fun escapeXml(input: String): String =
        input
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
