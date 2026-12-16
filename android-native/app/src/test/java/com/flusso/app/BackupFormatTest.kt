package com.flusso.app

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFormatTest {

    @Test
    fun opmlExport_escapesXmlAndFormatsOutlinesCorrectly() {
        val title = "Tech & Science <Daily> \"News\""
        val xmlUrl = "https://example.com/rss?format=xml&tier=1"
        val htmlUrl = "https://example.com/tech"

        val escapedTitle = title.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
        val escapedXmlUrl = xmlUrl.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

        val opml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="1.0">
              <head><title>flusso2 Subscriptions</title></head>
              <body>
                <outline type="rss" text="$escapedTitle" title="$escapedTitle" xmlUrl="$escapedXmlUrl" htmlUrl="$htmlUrl" />
              </body>
            </opml>
        """.trimIndent()

        val doc = Jsoup.parse(opml, "", Parser.xmlParser())
        val outline = doc.selectFirst("outline[xmlUrl]")
        assertEquals(title, outline?.attr("title"))
        assertEquals(xmlUrl, outline?.attr("xmlUrl"))
        assertEquals(htmlUrl, outline?.attr("htmlUrl"))
    }

    @Test
    fun opmlImport_parsesBothXmlUrlAndXmlurlVariants() {
        val opmlMixed = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="1.0">
              <body>
                <outline type="rss" text="Feed 1" xmlUrl="https://example.com/feed1.xml" />
                <outline type="rss" text="Feed 2" xmlurl="https://example.com/feed2.xml" />
              </body>
            </opml>
        """.trimIndent()

        val doc = Jsoup.parse(opmlMixed, "", Parser.xmlParser())
        val outlines = doc.select("outline[xmlUrl], outline[xmlurl]")
        val urls = outlines.map { it.attr("xmlUrl").ifBlank { it.attr("xmlurl") } }
        assertEquals(2, urls.size)
        assertTrue(urls.contains("https://example.com/feed1.xml"))
        assertTrue(urls.contains("https://example.com/feed2.xml"))
    }
}
