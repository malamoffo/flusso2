package com.flusso.app

import com.flusso.app.data.parser.FeedDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class FeedDiscoveryTest {

    @Test
    fun extractCandidateUrls_extractsRssAndAtomFeedsFromHtml() {
        val sampleHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <title>Awesome Tech Blog</title>
                <link rel="alternate" type="application/rss+xml" title="RSS Feed" href="/feed.xml" />
                <link rel="alternate" type="application/atom+xml" title="Atom Feed" href="https://techblog.com/atom.xml" />
            </head>
            <body>
                <h1>Welcome to the Tech Blog</h1>
            </body>
            </html>
        """.trimIndent()

        val discovered = FeedDiscovery.findCandidateFeeds(sampleHtml, "https://techblog.com")

        assertEquals(2, discovered.size)
        assertEquals("https://techblog.com/feed.xml", discovered[0].url)
        assertEquals("RSS Feed", discovered[0].title)
        assertEquals("https://techblog.com/atom.xml", discovered[1].url)
        assertEquals("Atom Feed", discovered[1].title)
    }

    @Test
    fun resolveUrl_normalizesRelativeUrlsCorrectly() {
        val relative = "/rss/feed.xml"
        val resolved = FeedDiscovery.resolveUrl("https://news.ycombinator.com/path/index.html", relative)
        assertEquals("https://news.ycombinator.com/rss/feed.xml", resolved)
    }
}
