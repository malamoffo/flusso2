package com.flusso.app

import com.flusso.app.data.parser.FeedDiscovery
import com.flusso.app.data.parser.RssAtomParser
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class PerformanceBenchmarkTest {

    @Test
    fun benchmark_rssParsing_100Items_completesWithinLatencyBudget() {
        val itemsBuilder = StringBuilder()
        for (i in 1..100) {
            itemsBuilder.append("""
                <item>
                    <title>Benchmark Item #$i - High performance RSS engine</title>
                    <link>https://flusso.example.com/post-$i</link>
                    <guid>urn:uuid:post-$i</guid>
                    <pubDate>Mon, 15 Dec 2026 12:00:00 GMT</pubDate>
                    <description><![CDATA[<p>This is item $i with rich HTML content and <a href="#">links</a> to test Jsoup text extraction speed.</p>]]></description>
                    <enclosure url="https://flusso.example.com/thumb-$i.jpg" type="image/jpeg" />
                </item>
            """)
        }

        val largeRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
                <channel>
                    <title>Benchmark Channel</title>
                    <link>https://flusso.example.com</link>
                    $itemsBuilder
                </channel>
            </rss>
        """.trimIndent()

        // Warm up JVM
        RssAtomParser.parse(largeRss, "https://flusso.example.com/rss")

        // Timed run
        val parseTimeMs = measureTimeMillis {
            val result = RssAtomParser.parse(largeRss, "https://flusso.example.com/rss")
            assertEquals(100, result.items.size)
        }

        println("⚡ Benchmark [RSS Parser 100 items]: ${parseTimeMs}ms")
        assertTrue("Parsing 100 RSS items should take less than 350ms, took: ${parseTimeMs}ms", parseTimeMs < 350)
    }

    @Test
    fun benchmark_feedDiscovery_largeHtml_completesWithinLatencyBudget() {
        val linkTags = StringBuilder()
        for (i in 1..50) {
            linkTags.append("""<link rel="alternate" type="application/rss+xml" title="Feed $i" href="/feed-$i.xml" />${"\n"}""")
        }

        val htmlDoc = """
            <!DOCTYPE html>
            <html>
            <head>
                <title>Multi-feed portal</title>
                $linkTags
            </head>
            <body><main>Content</main></body>
            </html>
        """.trimIndent()

        val timeMs = measureTimeMillis {
            val candidates = FeedDiscovery.findCandidateFeeds(htmlDoc, "https://example.com")
            assertEquals(50, candidates.size)
        }

        println("⚡ Benchmark [Feed Discovery 50 candidates]: ${timeMs}ms")
        assertTrue("Feed discovery should take less than 150ms, took: ${timeMs}ms", timeMs < 150)
    }

    @Test
    fun benchmark_opmlParsing_100Outlines_completesWithinLatencyBudget() {
        val outlines = StringBuilder()
        for (i in 1..100) {
            outlines.append("""<outline type="rss" text="Feed #$i" xmlUrl="https://example.com/rss/$i" htmlUrl="https://example.com/$i" />${"\n"}""")
        }

        val opmlXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="1.0">
                <head><title>Large OPML Export</title></head>
                <body>
                    $outlines
                </body>
            </opml>
        """.trimIndent()

        val timeMs = measureTimeMillis {
            val doc = Jsoup.parse(opmlXml, "", Parser.xmlParser())
            val nodes = doc.select("outline[xmlUrl], outline[xmlurl]")
            assertEquals(100, nodes.size)
        }

        println("⚡ Benchmark [OPML Parse 100 feeds]: ${timeMs}ms")
        assertTrue("OPML parsing should take less than 150ms, took: ${timeMs}ms", timeMs < 150)
    }
}
