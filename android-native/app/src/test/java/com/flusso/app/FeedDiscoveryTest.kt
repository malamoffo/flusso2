package com.flusso.app

import com.flusso.app.data.parser.FeedDiscovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedDiscoveryTest {

    @Test
    fun normalizeInputUrl_prependsHttpsWhenSchemeMissing() {
        assertEquals("https://techblog.example.com", FeedDiscovery.normalizeInputUrl("  techblog.example.com  "))
        assertEquals("http://legacy.example.com/feed", FeedDiscovery.normalizeInputUrl("http://legacy.example.com/feed"))
        assertEquals("https://already.example.com/rss", FeedDiscovery.normalizeInputUrl("https://already.example.com/rss"))
    }

    @Test
    fun looksLikeFeedXml_detectsRssAtomAndXml() {
        assertTrue(FeedDiscovery.looksLikeFeedXml("  <?xml version=\"1.0\"?><rss></rss>"))
        assertTrue(FeedDiscovery.looksLikeFeedXml("<RSS version=\"2.0\">"))
        assertTrue(FeedDiscovery.looksLikeFeedXml("<feed xmlns=\"http://www.w3.org/2005/Atom\">"))
        assertFalse(FeedDiscovery.looksLikeFeedXml("<!DOCTYPE html><html><body>Hi</body></html>"))
    }

    @Test
    fun extractAlternateFeedLinks_resolvesRelativeRssAndAtomLinks() {
        val html = """
            <html>
              <head>
                <link rel="stylesheet" href="/style.css" />
                <link rel="alternate" type="text/html" href="https://example.com/it" />
                <link rel="alternate" type="application/rss+xml" href="/feeds/main.xml" />
                <link rel="alternate" type="application/atom+xml" href="https://cdn.example.com/atom.xml" />
              </head>
            </html>
        """.trimIndent()

        val candidates = FeedDiscovery.extractAlternateFeedLinks(html, "https://example.com/blog/")
        assertEquals(
            listOf("https://example.com/feeds/main.xml", "https://cdn.example.com/atom.xml"),
            candidates
        )
    }

    @Test
    fun extractAnchorFeedCandidates_filtersFeedAnchorsAndDeduplicates() {
        val html = """
            <html><body>
              <a href="/about">About us</a>
              <a href="/rss.xml" title="Subscribe RSS">Subscribe</a>
              <a href="/feed">Blog Feed</a>
              <a href="/rss.xml">Duplicate</a>
            </body></html>
        """.trimIndent()

        val candidates = FeedDiscovery.extractAnchorFeedCandidates(html, "https://example.com/")
        assertEquals(
            listOf("https://example.com/rss.xml", "https://example.com/feed"),
            candidates
        )
    }

    @Test
    fun buildCommonProbeUrls_appendsStandardFeedEndpoints() {
        val probes = FeedDiscovery.buildCommonProbeUrls("https://example.com/news")
        assertTrue(probes.contains("https://example.com/news/feed"))
        assertTrue(probes.contains("https://example.com/news/rss.xml"))
        assertTrue(probes.contains("https://example.com/news/atom.xml"))
    }
}
