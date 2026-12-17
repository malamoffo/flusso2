package com.flusso.app.data.repository

import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.model.SwipeAction
import com.flusso.app.util.FlussoLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.UUID

data class ImportSummary(
    val feedsImported: Int = 0,
    val articlesImported: Int = 0,
    val subredditsImported: Int = 0,
    val redditPostsImported: Int = 0
)

class BackupRepository(private val db: FlussoDatabase) {

    suspend fun exportOpml(): String = withContext(Dispatchers.IO) {
        val feeds = db.feedDao().getAll()
            .filter { !it.feedUrl.contains("reddit.com", ignoreCase = true) }
            .sortedBy { it.title.lowercase() }

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<opml version="1.0">""")
        sb.appendLine("  <head>")
        sb.appendLine("    <title>Flusso2 Subscriptions</title>")
        sb.appendLine("  </head>")
        sb.appendLine("  <body>")
        for (feed in feeds) {
            val titleEsc = escapeXml(feed.title)
            val xmlEsc = escapeXml(feed.feedUrl)
            val htmlEsc = escapeXml(feed.link)
            sb.appendLine(
                """    <outline type="rss" text="$titleEsc" title="$titleEsc" xmlUrl="$xmlEsc" htmlUrl="$htmlEsc" />"""
            )
        }
        sb.appendLine("  </body>")
        sb.appendLine("</opml>")
        sb.toString()
    }

    suspend fun importOpml(xmlInput: String, replaceExisting: Boolean): ImportSummary =
        withContext(Dispatchers.IO) {
            val doc = Jsoup.parse(xmlInput, "", Parser.xmlParser())
            val outlines = doc.select("outline[xmlUrl], outline[xmlurl]")
            if (outlines.isEmpty()) {
                throw IllegalArgumentException("Nessun feed trovato nel file OPML.")
            }

            if (replaceExisting) {
                val existing = db.feedDao().getAll()
                for (feed in existing) {
                    db.removeFeedCascade(feed.id)
                }
            }

            val existingUrls = db.feedDao().getAll().map { it.feedUrl.lowercase() }.toMutableSet()
            val toInsert = mutableListOf<FeedEntity>()

            for (el in outlines) {
                val xmlUrl = (el.attr("xmlUrl").ifBlank { el.attr("xmlurl") }).trim()
                if (!xmlUrl.startsWith("http://") && !xmlUrl.startsWith("https://")) continue
                if (!existingUrls.add(xmlUrl.lowercase())) continue

                val title = el.attr("title").ifBlank { el.attr("text") }.ifBlank { xmlUrl }
                val htmlUrl = el.attr("htmlUrl").ifBlank { el.attr("htmlurl") }.ifBlank { xmlUrl }
                toInsert += FeedEntity(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    link = htmlUrl,
                    feedUrl = xmlUrl
                )
            }

            if (toInsert.isNotEmpty()) {
                db.feedDao().upsertAll(toInsert)
            }
            FlussoLogger.info("Backup", "OPML import: ${toInsert.size} feeds added (replace=$replaceExisting)")
            ImportSummary(feedsImported = toInsert.size)
        }

    suspend fun exportFullBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("app", "flusso2")
        root.put("version", 2)
        root.put("exportedAt", System.currentTimeMillis())

        val feedsArr = JSONArray()
        for (f in db.feedDao().getAll()) {
            feedsArr.put(
                JSONObject().apply {
                    put("id", f.id)
                    put("title", f.title)
                    put("description", f.description)
                    put("link", f.link)
                    put("feedUrl", f.feedUrl)
                    put("imageUrl", f.imageUrl)
                    put("lastFetched", f.lastFetched)
                    put("lastArticleDate", f.lastArticleDate)
                }
            )
        }
        root.put("feeds", feedsArr)

        val articlesArr = JSONArray()
        for (a in db.articleDao().getAll()) {
            articlesArr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("feedId", a.feedId)
                    put("title", a.title)
                    put("link", a.link)
                    put("pubDate", a.pubDate)
                    put("contentSnippet", a.contentSnippet)
                    put("content", a.content)
                    put("imageUrl", a.imageUrl)
                    put("isRead", a.isRead)
                    put("readAt", a.readAt)
                    put("isFavorite", a.isFavorite)
                    put("evidenza", a.evidenza.name)
                }
            )
        }
        root.put("articles", articlesArr)

        val subsArr = JSONArray()
        for (s in db.subredditDao().getAll()) {
            subsArr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("iconUrl", s.iconUrl)
                    put("addedAt", s.addedAt)
                }
            )
        }
        root.put("subreddits", subsArr)

        val settings = db.settingsDao().getSettings() ?: SettingsEntity()
        root.put(
            "settings",
            JSONObject().apply {
                put("swipeLeftAction", settings.swipeLeftAction.name)
                put("swipeRightAction", settings.swipeRightAction.name)
                put("fontSize", settings.fontSize)
                put("refreshIntervalMinutes", settings.refreshIntervalMinutes)
                put("themeColorHex", settings.themeColorHex)
                put("autoCheckUpdates", settings.autoCheckUpdates)
                put("pureBlack", settings.pureBlack)
                put("redditRetentionDays", settings.redditRetentionDays)
                put("articleRetentionDays", settings.articleRetentionDays)
            }
        )

        root.toString(2)
    }

    suspend fun importFullBackupJson(jsonInput: String, replaceExisting: Boolean): ImportSummary =
        withContext(Dispatchers.IO) {
            val root = JSONObject(jsonInput)
            val feedsArr = root.optJSONArray("feeds") ?: JSONArray()
            val articlesArr = root.optJSONArray("articles") ?: JSONArray()
            val subsArr = root.optJSONArray("subreddits") ?: JSONArray()
            val postsArr = root.optJSONArray("redditPosts") ?: JSONArray()

            if (replaceExisting) {
                for (f in db.feedDao().getAll()) db.removeFeedCascade(f.id)
                for (s in db.subredditDao().getAll()) db.removeSubredditCascade(s.id)
            }

            val feedList = mutableListOf<FeedEntity>()
            for (i in 0 until feedsArr.length()) {
                val o = feedsArr.optJSONObject(i) ?: continue
                val feedUrl = o.optString("feedUrl").trim()
                if (feedUrl.isBlank()) continue
                feedList += FeedEntity(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = o.optString("title").ifBlank { feedUrl },
                    description = o.optString("description").takeIf { it.isNotBlank() && it != "null" },
                    link = o.optString("link").ifBlank { feedUrl },
                    feedUrl = feedUrl,
                    imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() && it != "null" },
                    lastFetched = o.optLong("lastFetched").takeIf { it > 0 },
                    lastArticleDate = o.optLong("lastArticleDate").takeIf { it > 0 }
                )
            }
            if (feedList.isNotEmpty()) db.feedDao().upsertAll(feedList)

            val artList = mutableListOf<ArticleEntity>()
            for (i in 0 until articlesArr.length()) {
                val o = articlesArr.optJSONObject(i) ?: continue
                val link = o.optString("link").trim()
                if (link.isBlank()) continue
                artList += ArticleEntity(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    feedId = o.optString("feedId"),
                    title = o.optString("title").ifBlank { "Article" },
                    link = link,
                    pubDate = o.optLong("pubDate", System.currentTimeMillis()),
                    contentSnippet = o.optString("contentSnippet").takeIf { it.isNotBlank() && it != "null" },
                    content = o.optString("content").takeIf { it.isNotBlank() && it != "null" },
                    imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() && it != "null" },
                    isRead = o.optBoolean("isRead", false),
                    readAt = o.optLong("readAt").takeIf { it > 0 },
                    isFavorite = o.optBoolean("isFavorite", false),
                    evidenza = runCatching {
                        EvidenzaLevel.valueOf(o.optString("evidenza", "MEDIA"))
                    }.getOrDefault(EvidenzaLevel.MEDIA)
                )
            }
            if (artList.isNotEmpty()) db.articleDao().upsertAll(artList)

            val subsList = mutableListOf<SubredditEntity>()
            for (i in 0 until subsArr.length()) {
                val o = subsArr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                val sub = SubredditEntity(
                    id = o.optString("id").ifBlank { "sub_${name.lowercase()}" },
                    name = name,
                    iconUrl = o.optString("iconUrl").takeIf { it.isNotBlank() && it != "null" },
                    addedAt = o.optLong("addedAt", System.currentTimeMillis())
                )
                db.subredditDao().upsert(sub)
                subsList += sub
            }

            val postsList = mutableListOf<RedditPostEntity>()
            for (i in 0 until postsArr.length()) {
                val o = postsArr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                postsList += RedditPostEntity(
                    id = id,
                    originalId = o.optString("originalId").takeIf { it.isNotBlank() },
                    subredditId = o.optString("subredditId"),
                    subredditName = o.optString("subredditName"),
                    title = o.optString("title"),
                    author = o.optString("author", "reddit_user"),
                    url = o.optString("url"),
                    permalink = o.optString("permalink"),
                    score = o.optInt("score", 1),
                    numComments = o.optInt("numComments", 0),
                    createdUtc = o.optLong("createdUtc", System.currentTimeMillis()),
                    selftextHtml = o.optString("selftextHtml").takeIf { it.isNotBlank() && it != "null" },
                    imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() && it != "null" },
                    isRead = o.optBoolean("isRead", false),
                    readAt = o.optLong("readAt").takeIf { it > 0 },
                    isFavorite = o.optBoolean("isFavorite", false)
                )
            }
            if (postsList.isNotEmpty()) db.redditPostDao().upsertAll(postsList)

            root.optJSONObject("settings")?.let { s ->
                val current = db.settingsDao().getSettings() ?: SettingsEntity()
                db.settingsDao().save(
                    current.copy(
                        swipeLeftAction = runCatching {
                            SwipeAction.valueOf(s.optString("swipeLeftAction", current.swipeLeftAction.name))
                        }.getOrDefault(current.swipeLeftAction),
                        swipeRightAction = runCatching {
                            SwipeAction.valueOf(s.optString("swipeRightAction", current.swipeRightAction.name))
                        }.getOrDefault(current.swipeRightAction),
                        fontSize = s.optString("fontSize", current.fontSize),
                        refreshIntervalMinutes = s.optInt("refreshIntervalMinutes", current.refreshIntervalMinutes),
                        themeColorHex = s.optString("themeColorHex", current.themeColorHex),
                        autoCheckUpdates = s.optBoolean("autoCheckUpdates", current.autoCheckUpdates),
                        pureBlack = s.optBoolean("pureBlack", current.pureBlack),
                        redditRetentionDays = s.optInt("redditRetentionDays", current.redditRetentionDays).coerceAtLeast(3),
                        articleRetentionDays = s.optInt("articleRetentionDays", current.articleRetentionDays).coerceAtLeast(3)
                    )
                )
            }

            FlussoLogger.info("Backup", "JSON backup restored: ${feedList.size} feeds, ${subsList.size} subreddits")
            ImportSummary(
                feedsImported = feedList.size,
                articlesImported = artList.size,
                subredditsImported = subsList.size,
                redditPostsImported = postsList.size
            )
        }

    private fun escapeXml(input: String): String =
        input
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
