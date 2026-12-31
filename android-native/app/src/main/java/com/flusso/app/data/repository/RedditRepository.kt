package com.flusso.app.data.repository

import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.network.FlussoHttpClient
import com.flusso.app.ui.model.RedditSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

data class RedditComment(
    val id: String,
    val author: String,
    val bodyHtml: String,
    val bodyText: String,
    val score: Int,
    val createdUtc: Long,
    val depth: Int,
    val replies: List<RedditComment> = emptyList(),
    val mediaUrls: List<String> = emptyList(),
    val parentId: String? = null
)

data class RedditCommentsResult(
    val comments: List<RedditComment>,
    val postScore: Int? = null,
    val postNumComments: Int? = null
)

class RedditRepository(private val db: FlussoDatabase) {
    private val subredditDao = db.subredditDao()
    private val postDao = db.redditPostDao()

    private val commentsCache: MutableMap<String, RedditCommentsResult> =
        Collections.synchronizedMap(object : LinkedHashMap<String, RedditCommentsResult>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RedditCommentsResult>?): Boolean {
                return size > 50
            }
        })
    private val cursorsBySubreddit = ConcurrentHashMap<String, String>()

    companion object {
        private data class ImageSignature(
            val exact: String,
            val pathKey: String,
            val fileStem: String
        )

        private fun normalizeImageSignature(rawUrl: String): ImageSignature {
            val clean = Parser.unescapeEntities(rawUrl.trim(), false)
            return runCatching {
                val uri = URI(clean)
                val host = (uri.host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
                val path = (uri.path ?: "").lowercase(Locale.ROOT)
                val query = uri.rawQuery?.let { "?$it" } ?: ""
                val isRedditMedia = host == "preview.redd.it" ||
                    host == "i.redd.it" ||
                    host == "external-preview.redd.it" ||
                    host == "i.imgur.com"
                val fileName = path.substringAfterLast('/')
                val stem = fileName.substringBeforeLast('.')
                ImageSignature(
                    exact = "$host$path$query",
                    pathKey = if (isRedditMedia) "reddit-media:$path" else "$host$path",
                    fileStem = if (stem.length >= 8) stem else ""
                )
            }.getOrElse {
                val lower = clean.lowercase(Locale.ROOT)
                ImageSignature(exact = lower, pathKey = lower, fileStem = "")
            }
        }

        internal fun cleanRedditSelftextHtml(
            rawHtml: String?,
            heroImageUrl: String? = null,
            postUrl: String? = null
        ): String? {
            if (rawHtml.isNullOrBlank()) return null
            val working = rawHtml.replace(Regex("<!--\\s*SC_(?:OFF|ON)\\s*-->", RegexOption.IGNORE_CASE), "")
            val doc = Jsoup.parseBodyFragment(working)

            // Strip Reddit Atom feed wrapper tables ("submitted by /u/... [link] [comments]")
            for (table in doc.body().select("table").toList()) {
                val txt = table.text().replace(Regex("\\s+"), " ").trim()
                val hasRedditMeta = Regex("\\bsubmitted by\\b", RegexOption.IGNORE_CASE).containsMatchIn(txt) ||
                    Regex("\\[\\s*comments\\s*\\]", RegexOption.IGNORE_CASE).containsMatchIn(txt) ||
                    table.selectFirst("a[href*=/user/]") != null
                if (hasRedditMeta) {
                    val mdBlocks = table.select(".md")
                    for (md in mdBlocks) {
                        table.before(md.outerHtml())
                    }
                    table.remove()
                }
            }

            // Strip RSS boilerplate links ("Comments", "[comments]", "[link]")
            for (a in doc.body().select("a").toList()) {
                val href = a.attr("href")
                val txt = a.text().replace(Regex("\\s+"), " ").trim()
                val isRssMetaLink = Regex("^(?:\\[?\\s*comments?\\s*\\]?|\\[?\\s*link\\s*\\]?)$", RegexOption.IGNORE_CASE).matches(txt) &&
                    (Regex("reddit\\.com/r/[^/]+/comments/", RegexOption.IGNORE_CASE).containsMatchIn(href) ||
                        postUrl.isNullOrBlank() ||
                        href == postUrl)
                if (isRssMetaLink) {
                    a.remove()
                }
            }

            val coverSigs = listOfNotNull(heroImageUrl, postUrl)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { normalizeImageSignature(it) }

            fun isHeroMatch(candidate: String?): Boolean {
                if (candidate.isNullOrBlank() || coverSigs.isEmpty()) return false
                val sig = normalizeImageSignature(candidate)
                return coverSigs.any { cov ->
                    cov.exact == sig.exact ||
                        (cov.pathKey.isNotEmpty() && cov.pathKey == sig.pathKey) ||
                        (cov.fileStem.isNotEmpty() && cov.fileStem == sig.fileStem)
                }
            }

            if (coverSigs.isNotEmpty()) {
                for (img in doc.body().select("img").toList()) {
                    val src = img.attr("src").ifBlank { img.attr("data-src") }
                    if (src.isBlank() || isHeroMatch(src)) {
                        val parentAnchor = img.parent()?.takeIf { it.tagName().equals("a", ignoreCase = true) }
                        img.remove()
                        if (parentAnchor != null &&
                            parentAnchor.selectFirst("img") == null &&
                            parentAnchor.text().isBlank()
                        ) {
                            parentAnchor.remove()
                        }
                    }
                }

                for (a in doc.body().select("a").toList()) {
                    val href = a.attr("href")
                    if (!isHeroMatch(href)) continue
                    val txt = a.text().replace(Regex("\\s+"), " ").trim()
                    val isUrlOrImageLabel = txt.isEmpty() ||
                        txt.startsWith("http://", ignoreCase = true) ||
                        txt.startsWith("https://", ignoreCase = true) ||
                        isHeroMatch(txt) ||
                        Regex("\\.(?:jpg|jpeg|png|gif|webp)$", RegexOption.IGNORE_CASE).containsMatchIn(txt)
                    if (isUrlOrImageLabel && a.selectFirst("img") == null) {
                        a.remove()
                    }
                }
            }

            val cleaned = doc.body().html()
                .replace(Regex("^(?:\\s*<br\\s*/?>)+|(?:\\s*<br\\s*/?>)+$", RegexOption.IGNORE_CASE), "")
                .trim()
            return cleaned.takeIf { it.isNotBlank() && doc.body().text().isNotBlank() }
        }
    }

    val subredditsFlow: Flow<List<SubredditEntity>> = subredditDao.observeAll()
    val postsFlow: Flow<List<RedditPostEntity>> = postDao.observeAll()
    val unreadCountFlow: Flow<Int> = postDao.observeUnreadCount()

    suspend fun addSubreddit(rawInput: String): SubredditEntity = withContext(Dispatchers.IO) {
        var clean = rawInput.trim()
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.contains("reddit.com/r/")) {
            clean = clean.split(Regex("reddit\\.com/r/", RegexOption.IGNORE_CASE))[1].substringBefore("/")
        } else if (lower.startsWith("r/")) {
            clean = clean.substring(2)
        }
        clean = clean.replace(Regex("[^a-zA-Z0-9_]"), "")
        if (clean.isEmpty()) throw IllegalArgumentException("Nome subreddit non valido")

        val existing = subredditDao.getAll().find { it.name.equals(clean, ignoreCase = true) }
        if (existing != null) throw IllegalStateException("Subreddit r/$clean già presente")

        var displayName = clean
        var iconUrl: String? = null
        var id = "sub_${clean.lowercase(Locale.ROOT)}"

        runCatching {
            val res = FlussoHttpClient.fetchText("https://old.reddit.com/r/$clean/about.json", isRss = false)
            val data = JSONObject(res.body).optJSONObject("data")
            if (data != null) {
                displayName = data.optString("display_name").ifBlank { clean }
                id = data.optString("name").ifBlank { id }
                val candidateIcon = data.optString("community_icon")
                    .ifBlank { data.optString("icon_img") }
                    .let { Parser.unescapeEntities(it, false) }
                if (candidateIcon.startsWith("http")) iconUrl = candidateIcon
            }
        }

        val entity = SubredditEntity(
            id = id,
            name = displayName,
            iconUrl = iconUrl,
            addedAt = System.currentTimeMillis()
        )
        subredditDao.upsert(entity)
        runCatching { fetchSubredditPosts(entity, RedditSort.NEW, after = null) }
        entity
    }

    suspend fun removeSubreddit(subredditId: String) = withContext(Dispatchers.IO) {
        db.removeSubredditCascade(subredditId)
    }

    suspend fun markAsRead(postId: String) = withContext(Dispatchers.IO) {
        postDao.setRead(postId, true, System.currentTimeMillis())
    }

    suspend fun markIdsAsRead(ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) {
            val now = System.currentTimeMillis()
            ids.chunked(500).forEach { chunk ->
                postDao.markIdsAsRead(chunk, now)
            }
        }
    }

    suspend fun markAllAsRead() = withContext(Dispatchers.IO) {
        postDao.markAllAsRead(System.currentTimeMillis())
    }

    suspend fun refreshAllSubreddits(sort: RedditSort, retentionDays: Int = 3) = withContext(Dispatchers.IO) {
        cursorsBySubreddit.clear()
        val subs = subredditDao.getAll()
        if (subs.isNotEmpty()) {
            val semaphore = Semaphore(3)
            coroutineScope {
                subs.map { sub ->
                    async {
                        semaphore.withPermit {
                            runCatching { fetchSubredditPosts(sub, sort, after = null) }
                        }
                    }
                }.awaitAll()
            }
        }
        val threshold = System.currentTimeMillis() - retentionDays.toLong() * 86_400_000L
        postDao.deleteOldNonFavorites(threshold)
    }

    suspend fun loadMore(sort: RedditSort) = withContext(Dispatchers.IO) {
        val subs = subredditDao.getAll()
        if (subs.isEmpty()) return@withContext
        val semaphore = Semaphore(3)
        coroutineScope {
            subs.map { sub ->
                async {
                    val after = cursorsBySubreddit[sub.name.lowercase(Locale.ROOT)] ?: return@async
                    semaphore.withPermit {
                        runCatching { fetchSubredditPosts(sub, sort, after = after) }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchSubredditPosts(
        subreddit: SubredditEntity,
        sort: RedditSort,
        after: String?
    ): List<RedditPostEntity> {
        val sortParam = if (sort == RedditSort.HOT) "hot" else "new"
        val cursor = after?.let { if (it.startsWith("t3_")) it else "t3_$it" }

        // Strategy 1: JSON endpoints (old.reddit -> api.reddit -> www.reddit)
        val jsonUrls = listOf(
            "https://old.reddit.com/r/${subreddit.name}/$sortParam.json?limit=25&raw_json=1${cursor?.let { "&after=$it" } ?: ""}",
            "https://api.reddit.com/r/${subreddit.name}/$sortParam.json?limit=25&raw_json=1${cursor?.let { "&after=$it" } ?: ""}",
            "https://www.reddit.com/r/${subreddit.name}/$sortParam.json?limit=25&raw_json=1${cursor?.let { "&after=$it" } ?: ""}"
        )

        for (url in jsonUrls) {
            val parsed = runCatching {
                val res = FlussoHttpClient.fetchText(url, isRss = false)
                parseRedditListingJson(res.body, subreddit, emptyMap())
            }.getOrNull()
            if (parsed != null && parsed.first.isNotEmpty()) {
                parsed.second?.let { cursorsBySubreddit[subreddit.name.lowercase(Locale.ROOT)] = it }
                postDao.upsertPreservingUserStatus(parsed.first)
                subredditDao.upsert(subreddit.copy(lastFetched = System.currentTimeMillis()))
                return parsed.first
            }
        }

        // Strategy 2: old.reddit.com HTML listing
        val htmlListing = runCatching {
            val htmlUrl = "https://old.reddit.com/r/${subreddit.name}/$sortParam/${cursor?.let { "?after=$it" } ?: ""}"
            val res = FlussoHttpClient.fetchText(htmlUrl, isRss = false)
            parseOldRedditHtmlListing(res.body, subreddit, emptyMap())
        }.getOrNull()
        if (htmlListing != null && htmlListing.first.isNotEmpty()) {
            htmlListing.second?.let { cursorsBySubreddit[subreddit.name.lowercase(Locale.ROOT)] = it }
            postDao.upsertPreservingUserStatus(htmlListing.first)
            subredditDao.upsert(subreddit.copy(lastFetched = System.currentTimeMillis()))
            return htmlListing.first
        }

        // Strategy 3: Reddit Atom feed + /api/info.json enrichment
        val atomUrl = "https://www.reddit.com/r/${subreddit.name}/$sortParam.rss?limit=25${cursor?.let { "&after=$it" } ?: ""}"
        val atomPosts = runCatching {
            val useConditional = cursor == null && sort == RedditSort.NEW
            val res = FlussoHttpClient.fetchText(
                url = atomUrl,
                etag = if (useConditional) subreddit.etag else null,
                lastModified = if (useConditional) subreddit.lastModified else null,
                isRss = true
            )
            if (res.notModified) return emptyList()
            val list = parseRedditAtom(res.body, subreddit, emptyMap())
            if (list.isNotEmpty()) {
                val enriched = batchEnrichStats(list)
                postDao.upsertPreservingUserStatus(enriched)
                subredditDao.upsert(
                    subreddit.copy(
                        lastFetched = System.currentTimeMillis(),
                        etag = if (useConditional) res.etag ?: subreddit.etag else subreddit.etag,
                        lastModified = if (useConditional) res.lastModified ?: subreddit.lastModified else subreddit.lastModified
                    )
                )
            }
            list
        }.getOrNull() ?: emptyList()

        if (atomPosts.isNotEmpty()) return atomPosts

        // Strategy 4: Arctic Shift JSON mirror fallback
        val arcticRes = runCatching {
            val beforeEpoch = cursor?.takeIf { it.startsWith("epoch:") }?.removePrefix("epoch:")
            val limit = if (sort == RedditSort.HOT && beforeEpoch == null) 40 else 25
            val arcticUrl = buildString {
                append("https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=")
                append(subreddit.name)
                append("&limit=").append(limit)
                append("&sort=desc")
                if (beforeEpoch != null) append("&before=").append(beforeEpoch)
            }
            val res = FlussoHttpClient.fetchText(arcticUrl, isRss = false)
            val arr = JSONObject(res.body.substring(res.body.indexOf('{').coerceAtLeast(0)))
                .optJSONArray("data") ?: return@runCatching emptyList<RedditPostEntity>()
            val wrapped = JSONObject().put(
                "data",
                JSONObject().put("children", org.json.JSONArray().apply {
                    for (i in 0 until arr.length()) {
                        val row = arr.optJSONObject(i) ?: continue
                        put(JSONObject().put("data", row))
                    }
                })
            )
            val parsed = parseRedditListingJson(wrapped.toString(), subreddit, emptyMap()).first
            if (parsed.isNotEmpty()) {
                val minEpoch = (parsed.minOfOrNull { it.createdUtc } ?: System.currentTimeMillis()) / 1000L
                cursorsBySubreddit[subreddit.name.lowercase(Locale.ROOT)] = "epoch:$minEpoch"
                val ordered = if (sort == RedditSort.HOT) {
                    parsed.sortedByDescending { it.score + it.numComments * 2 }
                } else parsed
                postDao.upsertPreservingUserStatus(ordered)
                subredditDao.upsert(subreddit.copy(lastFetched = System.currentTimeMillis()))
                ordered
            } else emptyList()
        }.getOrNull() ?: emptyList()

        return arcticRes
    }

    internal fun parseRedditListingJson(
        body: String,
        subreddit: SubredditEntity,
        existingMap: Map<String, RedditPostEntity>
    ): Pair<List<RedditPostEntity>, String?> {
        val json = JSONObject(body.substring(body.indexOf('{').coerceAtLeast(0)))
        val data = json.optJSONObject("data") ?: return emptyList<RedditPostEntity>() to null
        val children = data.optJSONArray("children") ?: return emptyList<RedditPostEntity>() to null
        val after = data.optString("after").takeIf { it.isNotBlank() }

        val out = mutableListOf<RedditPostEntity>()
        for (i in 0 until children.length()) {
            val child = children.optJSONObject(i)?.optJSONObject("data") ?: continue
            val postId = child.optString("id").trim()
            if (postId.isBlank()) continue
            val subName = child.optString("subreddit").ifBlank { subreddit.name }
            val fullId = "$subName/$postId"
            val prev = existingMap[fullId]

            var imageUrl: String? = null
            val previewImages = child.optJSONObject("preview")?.optJSONArray("images")
            if (previewImages != null && previewImages.length() > 0) {
                imageUrl = previewImages.optJSONObject(0)
                    ?.optJSONObject("source")
                    ?.optString("url")
            }
            val urlStr = child.optString("url")
            if (imageUrl.isNullOrBlank() && Regex("\\.(jpg|jpeg|png|gif|webp)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(urlStr)) {
                imageUrl = urlStr
            }
            if (imageUrl.isNullOrBlank()) {
                val thumb = child.optString("thumbnail")
                if (thumb.startsWith("http")) imageUrl = thumb
            }

            val rawSelftextHtml = child.optString("selftext_html").takeIf { it.isNotBlank() && it != "null" }
            val plainSelftext = child.optString("selftext").takeIf { it.isNotBlank() && it != "null" && it != "[removed]" && it != "[deleted]" }
            val resolvedPostUrl = urlStr.ifBlank { "https://www.reddit.com${child.optString("permalink")}" }
            val resolvedImageUrl = imageUrl?.let { Parser.unescapeEntities(it, false) }
            val rawCombinedHtml = rawSelftextHtml?.let { Parser.unescapeEntities(it, false) }
                ?: plainSelftext?.let { "<p>${Parser.unescapeEntities(it, false).replace("\n\n", "</p><p>").replace("\n", "<br/>")}</p>" }
            out += RedditPostEntity(
                id = fullId,
                originalId = postId,
                subredditId = child.optString("subreddit_id").ifBlank { subreddit.id },
                subredditName = subName,
                title = Parser.unescapeEntities(child.optString("title"), false),
                author = child.optString("author").ifBlank { "reddit_user" },
                url = resolvedPostUrl,
                permalink = child.optString("permalink"),
                score = child.optInt("score", child.optInt("ups", 1)),
                numComments = child.optInt("num_comments", 0),
                createdUtc = (child.optDouble("created_utc", System.currentTimeMillis() / 1000.0) * 1000.0).toLong(),
                selftextHtml = cleanRedditSelftextHtml(rawCombinedHtml, resolvedImageUrl, resolvedPostUrl),
                imageUrl = resolvedImageUrl,
                isRead = prev?.isRead ?: false,
                readAt = prev?.readAt,
                isFavorite = prev?.isFavorite ?: false
            )
        }
        return out to after
    }

    private fun parseOldRedditHtmlListing(
        html: String,
        subreddit: SubredditEntity,
        existingMap: Map<String, RedditPostEntity>
    ): Pair<List<RedditPostEntity>, String?> {
        val doc = Jsoup.parse(html, "https://old.reddit.com")
        val items = doc.select("#siteTable .thing.link[data-fullname^=t3_]")
        val out = mutableListOf<RedditPostEntity>()
        var lastFullname: String? = null

        for (el in items) {
            val fullname = el.attr("data-fullname")
            lastFullname = fullname
            val originalId = fullname.removePrefix("t3_")
            val subName = el.attr("data-subreddit").ifBlank { subreddit.name }
            val fullId = "$subName/$originalId"
            val prev = existingMap[fullId]

            val titleEl = el.selectFirst("a.title")
            val title = titleEl?.text()?.trim().orEmpty()
            if (title.isBlank()) continue
            val permalink = el.attr("data-permalink").ifBlank { "/r/$subName/comments/$originalId/" }
            val rawUrl = el.attr("data-url").ifBlank { "https://old.reddit.com$permalink" }
            val author = el.attr("data-author").ifBlank { "reddit_user" }
            val score = el.attr("data-score").toIntOrNull()?.coerceAtLeast(1) ?: 1
            val commentsCount = el.attr("data-comments-count").toIntOrNull()?.coerceAtLeast(0) ?: 0
            val createdMs = el.attr("data-timestamp").toLongOrNull() ?: System.currentTimeMillis()

            val thumbSrc = el.selectFirst("a.thumbnail img")?.attr("src").orEmpty()
            val imageUrl = when {
                thumbSrc.isNotBlank() && !Regex("^(self|default|nsfw|spoiler|image)$", RegexOption.IGNORE_CASE).matches(thumbSrc) ->
                    if (thumbSrc.startsWith("//")) "https:$thumbSrc" else thumbSrc
                Regex("\\.(jpg|jpeg|png|gif|webp)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(rawUrl) -> rawUrl
                else -> null
            }

            out += RedditPostEntity(
                id = fullId,
                originalId = originalId,
                subredditId = subreddit.id,
                subredditName = subName,
                title = title,
                author = author,
                url = rawUrl,
                permalink = permalink,
                score = score,
                numComments = commentsCount,
                createdUtc = createdMs,
                imageUrl = imageUrl,
                isRead = prev?.isRead ?: false,
                readAt = prev?.readAt,
                isFavorite = prev?.isFavorite ?: false
            )
        }

        val nextHref = doc.selectFirst("span.next-button a")?.attr("href")
        val nextAfter = nextHref?.let {
            runCatching {
                val query = URI(it).rawQuery ?: ""
                query.split("&").firstOrNull { p -> p.startsWith("after=") }?.substringAfter("after=")
            }.getOrNull()
        } ?: lastFullname

        return out to nextAfter
    }

    internal fun parseRedditAtom(
        xml: String,
        subreddit: SubredditEntity,
        existingMap: Map<String, RedditPostEntity>
    ): List<RedditPostEntity> {
        val doc: Document = Jsoup.parse(xml, "", Parser.xmlParser())
        val entries = doc.select("entry")
        val out = mutableListOf<RedditPostEntity>()

        for (entry in entries) {
            val rawId = entry.selectFirst("id")?.text().orEmpty()
            val postId = Regex("t3_([a-zA-Z0-9_]+)").find(rawId)?.groupValues?.get(1)
                ?: UUID.nameUUIDFromBytes(rawId.toByteArray()).toString().take(10)
            val fullId = "${subreddit.name}/$postId"
            val prev = existingMap[fullId]

            val title = entry.selectFirst("title")?.text()?.trim().orEmpty().ifBlank { "Reddit Post" }
            val link = entry.selectFirst("link")?.attr("href").orEmpty()
            val permalink = runCatching { URI(link).path }.getOrNull() ?: "/r/${subreddit.name}/comments/$postId/"
            val author = entry.selectFirst("author > name")?.text()?.removePrefix("/u/")?.removePrefix("u/") ?: "reddit_user"
            val updated = entry.selectFirst("updated")?.text() ?: entry.selectFirst("published")?.text()
            val createdMs = parseIsoDate(updated)
            val contentHtml = entry.selectFirst("content")?.text().orEmpty()
            var imageUrl = entry.selectFirst("media|thumbnail, thumbnail")?.attr("url")
                ?.takeIf { it.startsWith("http") }
                ?.let { Parser.unescapeEntities(it, false) }
            var outboundUrl = link.ifBlank { "https://www.reddit.com$permalink" }

            if (contentHtml.isNotBlank()) {
                val htmlDoc = Jsoup.parseBodyFragment(contentHtml)
                val bodyImg = htmlDoc.selectFirst("img")?.attr("src")
                    ?.takeIf { it.startsWith("http") }
                    ?.let { Parser.unescapeEntities(it, false) }
                if (!bodyImg.isNullOrBlank() &&
                    (imageUrl.isNullOrBlank() || Regex("width=(?:108|140)\\b", RegexOption.IGNORE_CASE).containsMatchIn(imageUrl))
                ) {
                    imageUrl = bodyImg
                }
                val linkAnchor = htmlDoc.select("a").firstOrNull { a ->
                    Regex("^\\[\\s*link\\s*\\]$", RegexOption.IGNORE_CASE).matches(a.text().trim())
                }
                val safeOutbound = linkAnchor?.attr("href")?.takeIf { it.startsWith("http") }
                if (!safeOutbound.isNullOrBlank()) {
                    outboundUrl = safeOutbound
                }
            }

            out += RedditPostEntity(
                id = fullId,
                originalId = postId,
                subredditId = subreddit.id,
                subredditName = subreddit.name,
                title = Parser.unescapeEntities(title, false),
                author = author,
                url = outboundUrl,
                permalink = permalink,
                score = max(1, prev?.score ?: 1),
                numComments = prev?.numComments ?: 0,
                createdUtc = createdMs,
                selftextHtml = cleanRedditSelftextHtml(contentHtml, imageUrl, outboundUrl),
                imageUrl = imageUrl,
                isRead = prev?.isRead ?: false,
                readAt = prev?.readAt,
                isFavorite = prev?.isFavorite ?: false
            )
        }
        return out
    }

    private suspend fun batchEnrichStats(posts: List<RedditPostEntity>): List<RedditPostEntity> {
        val ids = posts.mapNotNull { it.originalId?.let { id -> "t3_$id" } }.take(100)
        if (ids.isEmpty()) return posts

        val joined = ids.joinToString(",")
        val endpoints = listOf(
            "https://old.reddit.com/api/info.json?id=$joined&raw_json=1",
            "https://api.reddit.com/api/info.json?id=$joined&raw_json=1"
        )
        for (url in endpoints) {
            val statsMap = runCatching {
                val res = FlussoHttpClient.fetchText(url, isRss = false)
                val children = JSONObject(res.body).optJSONObject("data")?.optJSONArray("children") ?: return@runCatching null
                val map = mutableMapOf<String, Pair<Int, Int>>()
                for (i in 0 until children.length()) {
                    val d = children.optJSONObject(i)?.optJSONObject("data") ?: continue
                    val id = d.optString("id")
                    if (id.isNotBlank()) {
                        map[id] = d.optInt("score", 1) to d.optInt("num_comments", 0)
                    }
                }
                map
            }.getOrNull()

            if (!statsMap.isNullOrEmpty()) {
                return posts.map { post ->
                    val stats = post.originalId?.let { statsMap[it] }
                    if (stats != null) {
                        post.copy(
                            score = max(post.score, stats.first),
                            numComments = max(post.numComments, stats.second)
                        )
                    } else post
                }
            }
        }
        return posts
    }

    suspend fun fetchComments(post: RedditPostEntity, forceRefresh: Boolean = false): RedditCommentsResult =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                commentsCache[post.permalink]?.let { return@withContext it }
            }

            var cleanPath = post.permalink.trim()
                .replace(Regex("^https?://(?:[a-zA-Z0-9_-]+\\.)?reddit\\.com", RegexOption.IGNORE_CASE), "")
                .substringBefore("?")
                .substringBefore("#")
                .trimEnd('/')
            if (!cleanPath.startsWith("/")) cleanPath = "/$cleanPath"

            val postId = Regex("/comments/([a-zA-Z0-9_]+)").find(cleanPath)?.groupValues?.get(1) ?: post.originalId.orEmpty()

            val jsonUrls = buildList {
                if (postId.isNotBlank()) {
                    add("https://old.reddit.com/comments/$postId.json?raw_json=1")
                    add("https://api.reddit.com/comments/$postId.json?raw_json=1")
                    add("https://www.reddit.com/comments/$postId.json?raw_json=1")
                }
                add("https://old.reddit.com$cleanPath.json?raw_json=1")
            }

            for (url in jsonUrls) {
                val res = runCatching {
                    val textRes = FlussoHttpClient.fetchText(url, isRss = false)
                    val trimmed = textRes.body.trimStart()
                    if (!trimmed.startsWith("[")) return@runCatching null
                    val rootArr = JSONArray(trimmed)
                    if (rootArr.length() < 2) return@runCatching null

                    val postData = rootArr.optJSONObject(0)
                        ?.optJSONObject("data")
                        ?.optJSONArray("children")
                        ?.optJSONObject(0)
                        ?.optJSONObject("data")
                    val postScore = postData?.optInt("score", postData.optInt("ups", post.score))
                    val postNumComments = postData?.optInt("num_comments", post.numComments)

                    val commentChildren = rootArr.optJSONObject(1)
                        ?.optJSONObject("data")
                        ?.optJSONArray("children") ?: JSONArray()
                    val parsedComments = parseCommentChildrenJson(commentChildren, depth = 0)
                    RedditCommentsResult(parsedComments, postScore, postNumComments)
                }.getOrNull()

                if (res != null) {
                    val total = countAllComments(res.comments)
                    val nextScore = max(post.score, res.postScore ?: 1)
                    val nextCount = max(post.numComments, max(res.postNumComments ?: 0, total))
                    if (nextScore != post.score || nextCount != post.numComments) {
                        postDao.updateStats(post.id, nextScore, nextCount)
                    }
                    commentsCache[post.permalink] = res
                    return@withContext res
                }
            }

            val subPath = if (postId.isNotBlank() && post.subredditName.isNotBlank()) {
                "/r/${post.subredditName}/comments/$postId"
            } else cleanPath
            val rssPaths = listOf(subPath, cleanPath)
                .filter { it.contains("/r/") && it.contains("/comments/") }
                .distinct()

            // Fallback 1: Arctic Shift comment tree (preserves full nested reply hierarchy)
            if (postId.isNotBlank()) {
                val arcticCandidates = listOf(
                    "https://arctic-shift.photon-reddit.com/api/comments/tree?link_id=t3_$postId&limit=100",
                    "https://arctic-shift.photon-reddit.com/api/comments/tree?link_id=$postId&limit=100"
                )
                for (treeUrl in arcticCandidates) {
                    val arcticTree = runCatching {
                        val textRes = FlussoHttpClient.fetchText(treeUrl, isRss = false)
                        val startIdx = textRes.body.indexOf('{')
                        if (startIdx < 0) return@runCatching null
                        val arr = JSONObject(textRes.body.substring(startIdx))
                            .optJSONArray("data") ?: return@runCatching null
                        val parsedComments = parseCommentChildrenJson(arr, depth = 0)
                        if (parsedComments.isNotEmpty()) RedditCommentsResult(parsedComments, null, countAllComments(parsedComments)) else null
                    }.getOrNull()
                    if (arcticTree != null) {
                        val total = countAllComments(arcticTree.comments)
                        if (total > post.numComments) {
                            postDao.updateStats(post.id, post.score, total)
                        }
                        commentsCache[post.permalink] = arcticTree
                        return@withContext arcticTree
                    }
                }
            }

            // Fallback 2: HTML scraping (Shreddit fragment, old.reddit.com & modern shreddit-comment preserve nesting)
            val htmlUrls = buildList {
                if (postId.isNotBlank() && post.subredditName.isNotBlank()) {
                    add("https://www.reddit.com/svc/shreddit/comments/r/${post.subredditName}/t3_$postId")
                }
                if (postId.isNotBlank()) {
                    add("https://old.reddit.com/comments/$postId")
                    add("https://www.reddit.com/comments/$postId")
                }
                add("https://old.reddit.com$cleanPath")
            }

            for (url in htmlUrls) {
                val scraped = runCatching {
                    val textRes = FlussoHttpClient.fetchText(url, isRss = false)
                    if (textRes.body.isBlank()) return@runCatching null
                    val doc = Jsoup.parse(textRes.body, "https://old.reddit.com")
                    val oldComments = parseOldRedditHtmlComments(doc)
                    if (oldComments.isNotEmpty()) {
                        return@runCatching RedditCommentsResult(oldComments, null, countAllComments(oldComments))
                    }
                    val shredditComments = parseShredditHtmlComments(doc)
                    if (shredditComments.isNotEmpty()) {
                        return@runCatching RedditCommentsResult(shredditComments, null, countAllComments(shredditComments))
                    }
                    null
                }.getOrNull()

                if (scraped != null) {
                    val total = countAllComments(scraped.comments)
                    if (total > post.numComments) {
                        postDao.updateStats(post.id, post.score, total)
                    }
                    commentsCache[post.permalink] = scraped
                    return@withContext scraped
                }
            }

            // Fallback 3: Reddit Atom comment feed (flat fallback when threaded sources are blocked)
            for (pathItem in rssPaths) {
                val atomRes = runCatching {
                    val rssUrl = "https://www.reddit.com$pathItem/.rss"
                    val textRes = FlussoHttpClient.fetchText(rssUrl, isRss = true)
                    if (!textRes.body.contains("<entry")) return@runCatching null
                    val parsedComments = parseRedditAtomComments(textRes.body, postId)
                    if (parsedComments.isNotEmpty() || post.numComments == 0) {
                        RedditCommentsResult(parsedComments, null, max(post.numComments, countAllComments(parsedComments)))
                    } else null
                }.getOrNull()
                if (atomRes != null) {
                    val total = countAllComments(atomRes.comments)
                    if (total > post.numComments) {
                        postDao.updateStats(post.id, post.score, total)
                    }
                    commentsCache[post.permalink] = atomRes
                    return@withContext atomRes
                }
            }

            // Fallback 4: RSS2JSON comment feed bridge
            for (pathItem in rssPaths) {
                val r2jRes = runCatching {
                    val targetRss = "https://www.reddit.com$pathItem/.rss"
                    val encoded = java.net.URLEncoder.encode(targetRss, "UTF-8")
                    val r2jUrl = "https://api.rss2json.com/v1/api.json?rss_url=$encoded"
                    val textRes = FlussoHttpClient.fetchText(r2jUrl, isRss = false)
                    val parsedComments = parseRss2JsonComments(textRes.body)
                    if (parsedComments.isNotEmpty()) {
                        RedditCommentsResult(parsedComments, null, countAllComments(parsedComments))
                    } else null
                }.getOrNull()
                if (r2jRes != null) {
                    val total = countAllComments(r2jRes.comments)
                    if (total > post.numComments) {
                        postDao.updateStats(post.id, post.score, total)
                    }
                    commentsCache[post.permalink] = r2jRes
                    return@withContext r2jRes
                }
            }

            RedditCommentsResult(emptyList())
        }

    internal fun parseCommentChildrenJson(children: JSONArray, depth: Int): List<RedditComment> {
        val out = mutableListOf<RedditComment>()
        for (i in 0 until children.length()) {
            val child = children.optJSONObject(i) ?: continue
            val kind = child.optString("kind")
            if (kind.isNotBlank() && kind != "t1") continue
            val data = when {
                kind == "t1" -> child.optJSONObject("data")
                child.has("data") && !child.has("body") -> child.optJSONObject("data")
                else -> child
            } ?: continue
            if (!data.has("body") && !data.has("body_html")) continue

            val id = data.optString("id").ifBlank { UUID.randomUUID().toString() }
            val parentId = data.optString("parent_id").takeIf { it.isNotBlank() }
            val author = data.optString("author").removePrefix("/u/").removePrefix("u/").ifBlank { "unknown" }
            val bodyText = data.optString("body").trim()
            val rawHtml = data.optString("body_html")
                .takeIf { it.isNotBlank() && it != "null" }
                ?.let { Parser.unescapeEntities(it, false) }
                ?: "<p>${Parser.unescapeEntities(bodyText, false)}</p>"
            val score = data.optInt("score", data.optInt("ups", 1))
            val createdMs = (data.optDouble("created_utc", System.currentTimeMillis() / 1000.0) * 1000.0).toLong()

            val repliesList = mutableListOf<RedditComment>()
            val repliesChildren = data.optJSONObject("replies")
                ?.optJSONObject("data")
                ?.optJSONArray("children")
                ?: data.optJSONArray("replies")
            if (repliesChildren != null) {
                repliesList += parseCommentChildrenJson(repliesChildren, depth + 1)
            }

            val isRemovedShell = (author == "[deleted]" || bodyText == "[removed]" || bodyText == "[deleted]") &&
                repliesList.isEmpty() &&
                (bodyText == "[removed]" || bodyText == "[deleted]")
            if (isRemovedShell) continue

            out += RedditComment(
                id = id,
                author = author,
                bodyHtml = rawHtml,
                bodyText = bodyText,
                score = score,
                createdUtc = createdMs,
                depth = depth,
                replies = repliesList,
                mediaUrls = extractCommentMediaUrls(data, bodyText),
                parentId = parentId
            )
        }
        return if (depth == 0) buildCommentTree(out) else out
    }

    private fun buildCommentTree(comments: List<RedditComment>): List<RedditComment> {
        if (comments.isEmpty()) return emptyList()
        fun normalizeDepth(c: RedditComment, d: Int): RedditComment =
            c.copy(depth = d, replies = c.replies.map { normalizeDepth(it, d + 1) })

        // Already nested recursively (e.g. Reddit .json or nested Arctic Shift tree)
        if (comments.any { it.replies.isNotEmpty() }) {
            return comments.map { normalizeDepth(it, 0) }
        }

        class MutableNode(
            val comment: RedditComment,
            val children: MutableList<MutableNode> = mutableListOf()
        )
        val byId = mutableMapOf<String, MutableNode>()
        for (c in comments) {
            val clean = c.id.removePrefix("t1_").removePrefix("T1_")
            byId[clean] = MutableNode(c.copy(replies = emptyList()))
        }
        val roots = mutableListOf<MutableNode>()
        for (c in comments) {
            val clean = c.id.removePrefix("t1_").removePrefix("T1_")
            val node = byId[clean] ?: continue
            val parentClean = c.parentId?.removePrefix("t1_")?.removePrefix("T1_")
                ?.takeIf { it.isNotBlank() && !it.startsWith("t3_", ignoreCase = true) }
            val parentNode = parentClean?.let { byId[it] }
            if (parentNode != null && parentNode !== node) {
                parentNode.children.add(node)
            } else {
                roots.add(node)
            }
        }
        fun toImmutable(node: MutableNode, d: Int): RedditComment {
            val children = node.children.map { toImmutable(it, d + 1) }
            return node.comment.copy(depth = d, replies = children)
        }
        return roots.map { toImmutable(it, 0) }
    }

    private fun parseRedditAtomComments(xml: String, postId: String): List<RedditComment> {
        val doc: Document = Jsoup.parse(xml, "", Parser.xmlParser())
        val entries = doc.select("entry")
        val out = mutableListOf<RedditComment>()

        entries.forEachIndexed { idx, entry ->
            val rawId = entry.selectFirst("id")?.text()?.trim().orEmpty()
            if (rawId.startsWith("t3_", ignoreCase = true)) return@forEachIndexed
            if (postId.isNotBlank() && rawId == postId) return@forEachIndexed

            val titleText = Parser.unescapeEntities(entry.selectFirst("title")?.text().orEmpty(), false)
            val authorEl = entry.selectFirst("author > name")?.text().orEmpty()
            val titleAuthorMatch = Regex("^/?u/([^\\s]+)\\s+on\\s+", RegexOption.IGNORE_CASE).find(titleText)
            if (!rawId.startsWith("t1_", ignoreCase = true) && titleAuthorMatch == null) return@forEachIndexed

            val author = (authorEl.ifBlank { titleAuthorMatch?.groupValues?.getOrNull(1).orEmpty() })
                .removePrefix("/u/")
                .removePrefix("u/")
                .trim()
                .ifBlank { "unknown" }

            val rawContent = entry.selectFirst("content")?.text().orEmpty()
            val bodyHtml = cleanRedditSelftextHtml(rawContent) ?: return@forEachIndexed
            val plain = Jsoup.parseBodyFragment(bodyHtml).text().trim()
            if (plain.isBlank() || ((plain == "[deleted]" || plain == "[removed]") && author == "[deleted]")) {
                return@forEachIndexed
            }

            val updated = entry.selectFirst("updated")?.text() ?: entry.selectFirst("published")?.text()
            val createdMs = parseIsoDate(updated)
            val commentId = rawId.removePrefix("t1_").removePrefix("T1_").ifBlank { "atom_$idx" }

            out += RedditComment(
                id = commentId,
                author = author,
                bodyHtml = bodyHtml,
                bodyText = plain,
                score = 1,
                createdUtc = createdMs,
                depth = 0,
                replies = emptyList(),
                mediaUrls = extractCommentMediaUrls(JSONObject(), rawContent)
            )
        }
        return out
    }

    private fun parseRss2JsonComments(rawBody: String): List<RedditComment> {
        val idxStart = rawBody.indexOf('{').coerceAtLeast(0)
        val items = runCatching { JSONObject(rawBody.substring(idxStart)).optJSONArray("items") }.getOrNull()
            ?: return emptyList()

        val out = mutableListOf<RedditComment>()
        for (idx in 0 until items.length()) {
            val item = items.optJSONObject(idx) ?: continue
            val guid = item.optString("guid").trim()
            if (guid.startsWith("t3_", ignoreCase = true)) continue
            val title = item.optString("title")
            val titleAuthorMatch = Regex("^/?u/([^\\s]+)\\s+on\\s+", RegexOption.IGNORE_CASE).find(title)
            if (!guid.startsWith("t1_", ignoreCase = true) && titleAuthorMatch == null) continue

            val author = item.optString("author")
                .ifBlank { titleAuthorMatch?.groupValues?.getOrNull(1).orEmpty() }
                .removePrefix("/u/")
                .removePrefix("u/")
                .trim()
                .ifBlank { "unknown" }

            val rawContent = item.optString("content").ifBlank { item.optString("description") }
            val bodyHtml = cleanRedditSelftextHtml(rawContent) ?: continue
            val plain = Jsoup.parseBodyFragment(bodyHtml).text().trim()
            if (plain.isBlank() || plain == "[deleted]" || plain == "[removed]") continue

            val pubDateStr = item.optString("pubDate").trim().takeIf { it.isNotBlank() }
                ?.let { "${it.replace(" ", "T")}Z" }
            val createdMs = parseIsoDate(pubDateStr)

            out += RedditComment(
                id = guid.removePrefix("t1_").removePrefix("T1_").ifBlank { "r2j_${idx}_$author" },
                author = author,
                bodyHtml = bodyHtml,
                bodyText = plain,
                score = 1,
                createdUtc = createdMs,
                depth = 0,
                replies = emptyList(),
                mediaUrls = extractCommentMediaUrls(JSONObject(), rawContent)
            )
        }
        return out
    }

    private fun parseOldRedditHtmlComments(doc: Document): List<RedditComment> {
        fun extractNode(el: org.jsoup.nodes.Element, depth: Int, idxPath: String): RedditComment? {
            val id = el.attr("data-fullname").removePrefix("t1_").ifBlank { "scraped_$idxPath" }
            val entry = el.children().firstOrNull { it.hasClass("entry") }
            val mdEl = entry?.selectFirst(".usertext-body .md") ?: entry?.selectFirst(".md")
            val bodyHtml = mdEl?.html().orEmpty()
            val bodyText = mdEl?.text()?.trim().orEmpty()
            val author = el.attr("data-author")
                .ifBlank { entry?.selectFirst(".tagline .author")?.text().orEmpty() }
                .removePrefix("u/")
                .ifBlank { "unknown" }
            val scoreText = entry?.selectFirst(".tagline .score.unvoted")?.attr("title")
                ?: entry?.selectFirst(".tagline .score")?.text()
                ?: "1"
            val score = scoreText.replace(Regex("[^0-9-]"), "").toIntOrNull() ?: 1

            val childThings = el.children().firstOrNull { it.hasClass("child") }
                ?.children()?.firstOrNull { it.hasClass("sitetable") }
                ?.children()?.filter { it.hasClass("comment") || it.attr("data-type") == "comment" }
                .orEmpty()
            val replies = childThings.mapIndexedNotNull { idx, child ->
                extractNode(child, depth + 1, "${idxPath}_$idx")
            }

            if (bodyText.isBlank() && replies.isEmpty()) return null
            return RedditComment(
                id = id,
                author = author,
                bodyHtml = bodyHtml.ifBlank { "<p>$bodyText</p>" },
                bodyText = bodyText.ifBlank { "[deleted]" },
                score = score,
                createdUtc = System.currentTimeMillis(),
                depth = depth,
                replies = replies
            )
        }

        val nestedTable = doc.selectFirst(".commentarea > .sitetable.nestedlisting")
            ?: doc.selectFirst(".sitetable.nestedlisting") ?: return emptyList()
        return nestedTable.children()
            .filter { it.hasClass("comment") || it.attr("data-type") == "comment" }
            .mapIndexedNotNull { idx, el -> extractNode(el, 0, "$idx") }
    }

    private fun parseShredditHtmlComments(doc: Document): List<RedditComment> {
        val els = doc.select("shreddit-comment")
        if (els.isEmpty()) return emptyList()

        data class MutableComment(
            val id: String,
            val parentId: String?,
            val depth: Int,
            val author: String,
            val bodyHtml: String,
            val bodyText: String,
            val score: Int,
            val children: MutableList<MutableComment> = mutableListOf()
        )

        val nodes = mutableListOf<MutableComment>()
        val byId = mutableMapOf<String, MutableComment>()

        els.forEachIndexed { idx, el ->
            val id = el.attr("thingid").removePrefix("t1_").ifBlank { "shreddit_$idx" }
            val rawParent = el.attr("parentid").trim()
            val attrParentId = if (rawParent.isBlank() || rawParent.startsWith("t3_", ignoreCase = true)) {
                null
            } else {
                rawParent.removePrefix("t1_").removePrefix("T1_").takeIf { it.isNotBlank() }
            }
            val domParentEl = el.parent()?.closest("shreddit-comment")
            val domParentId = domParentEl?.attr("thingid")
                ?.removePrefix("t1_")
                ?.removePrefix("T1_")
                ?.takeIf { it.isNotBlank() }
            val parentId = attrParentId ?: domParentId

            val depth = el.attr("depth").toIntOrNull() ?: 0
            val author = el.attr("author").removePrefix("/u/").removePrefix("u/").ifBlank { "unknown" }
            val score = el.attr("score").toIntOrNull() ?: 1

            val directSlot = el.children().firstOrNull { it.attr("slot") == "comment" }
            val bodyEl = directSlot
                ?: el.select("[slot=comment]").firstOrNull { it.closest("shreddit-comment") === el }
                ?: el.select(".md").firstOrNull { it.closest("shreddit-comment") === el }
            val bodyText = bodyEl?.text()?.trim().orEmpty()
            val bodyHtml = bodyEl?.html().orEmpty().ifBlank { "<p>$bodyText</p>" }

            if (bodyText.isNotBlank() && !byId.containsKey(id)) {
                val node = MutableComment(id, parentId, depth, author, bodyHtml, bodyText, score)
                nodes += node
                byId[id] = node
            }
        }

        val hasExplicitNesting = nodes.any { it.parentId != null && byId.containsKey(it.parentId) && it.parentId != it.id }
        val roots = mutableListOf<MutableComment>()

        if (hasExplicitNesting) {
            for (node in nodes) {
                val parent = node.parentId?.let { byId[it] }
                if (parent != null && parent !== node) {
                    parent.children += node
                } else {
                    roots += node
                }
            }
        } else {
            // Reconstruct tree from depth attribute order when parentid and DOM nesting are absent
            val stack = mutableListOf<MutableComment>()
            for (node in nodes) {
                val targetDepth = node.depth.coerceAtLeast(0)
                while (stack.size > targetDepth) {
                    stack.removeAt(stack.lastIndex)
                }
                val parent = stack.lastOrNull()
                if (parent != null && parent !== node) {
                    parent.children += node
                } else {
                    roots += node
                }
                stack.add(node)
            }
        }

        fun toImmutable(node: MutableComment, d: Int): RedditComment = RedditComment(
            id = node.id,
            author = node.author,
            bodyHtml = node.bodyHtml,
            bodyText = node.bodyText,
            score = node.score,
            createdUtc = System.currentTimeMillis(),
            depth = d,
            replies = node.children.map { toImmutable(it, d + 1) }
        )

        return roots.map { toImmutable(it, 0) }
    }

    private fun extractCommentMediaUrls(data: JSONObject, bodyText: String): List<String> {
        val urls = linkedSetOf<String>()
        val meta = data.optJSONObject("media_metadata")
        if (meta != null) {
            meta.keys().forEach { key ->
                val item = meta.optJSONObject(key) ?: return@forEach
                if (item.optString("status") == "valid") {
                    val s = item.optJSONObject("s")
                    val candidate = s?.optString("u")?.ifBlank { s.optString("gif") }.orEmpty()
                    if (candidate.startsWith("http")) {
                        urls += Parser.unescapeEntities(candidate, false)
                    }
                }
            }
        }

        Regex("https?://\\S+?\\.(?:png|jpg|jpeg|gif|webp)(?:\\?\\S+)?", RegexOption.IGNORE_CASE)
            .findAll(bodyText)
            .forEach { urls += it.value }

        Regex("https?://giphy\\.com/gifs/\\S+?-(\\w+)(?:/\\S+)?", RegexOption.IGNORE_CASE)
            .findAll(bodyText)
            .forEach { urls += "https://media.giphy.com/media/${it.groupValues[1]}/giphy.gif" }

        return urls.toList()
    }

    private fun countAllComments(comments: List<RedditComment>): Int {
        var total = 0
        for (c in comments) {
            total += 1 + countAllComments(c.replies)
        }
        return total
    }

    private fun parseIsoDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return System.currentTimeMillis()
        val trimmed = raw.trim()
        return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
            ?: System.currentTimeMillis()
    }
}
