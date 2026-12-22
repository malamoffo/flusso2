package com.flusso.app.data.repository

import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.util.FlussoLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.UUID

data class ImportSummary(
    val feedsImported: Int = 0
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

    private fun escapeXml(input: String): String =
        input
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
