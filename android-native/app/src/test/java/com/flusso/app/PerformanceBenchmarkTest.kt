package com.flusso.app

import com.flusso.app.data.parser.FeedDiscovery
import com.flusso.app.data.parser.RssAtomParser
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import kotlin.system.measureTimeMillis

@Category(BenchmarkTest::class)
class PerformanceBenchmarkTest {

    @Test
    fun benchmark_rssParsing_100Items_completesWithinLatencyBudget() {
        val itemsBuilder = StringBuilder()
        for (i in 1..100) {
            itemsBuilder.append(
                """
                <item>
                    <title>Benchmark Item #$i - High performance RSS engine</title>
                    <link>https://flusso.example.com/post-$i</link>
                    <guid>urn:uuid:post-$i</guid>
                    <pubDate>Mon, 15 Dec 2026 12:00:00 GMT</pubDate>
                    <description><![CDATA[<p>This is item $i with rich HTML content and <a href="#">links</a> to test Jsoup text extraction speed.</p>]]></description>
                    <enclosure url="https://flusso.example.com/thumb-$i.jpg" type="image/jpeg" />
                </item>
                """
            )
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

        val parseTimeMs = measureTimeMillis {
            val result = RssAtomParser.parse(largeRss, "https://flusso.example.com/rss")
            assertEquals(100, result.articles.size)
        }

        println("BENCHMARK_METRIC|name=RSS 100-Item Parser|elapsed_ms=$parseTimeMs|budget_ms=350")
        assertTrue("Parsing 100 RSS items should take less than 350ms, took: ${parseTimeMs}ms", parseTimeMs < 350)
    }

    @Test
    fun benchmark_feedDiscovery_50Candidates_completesWithinLatencyBudget() {
        val linkElements = StringBuilder()
        val anchorElements = StringBuilder()
        for (i in 1..50) {
            linkElements.append("""<link rel="alternate" type="application/rss+xml" href="/feed-$i.xml" />${"\n"}""")
            anchorElements.append("""<a href="/topic-$i/feed">Topic $i RSS</a>${"\n"}""")
        }
        val html = "<html><head>$linkElements</head><body>$anchorElements</body></html>"

        // Warm up Jsoup
        FeedDiscovery.extractAlternateFeedLinks(html, "https://flusso.example.com")

        val discoveryTimeMs = measureTimeMillis {
            val alternates = FeedDiscovery.extractAlternateFeedLinks(html, "https://flusso.example.com")
            val anchors = FeedDiscovery.extractAnchorFeedCandidates(html, "https://flusso.example.com")
            assertEquals(50, alternates.size)
            assertEquals(50, anchors.size)
        }

        println("BENCHMARK_METRIC|name=Feed Discovery (50 candidates)|elapsed_ms=$discoveryTimeMs|budget_ms=150")
        assertTrue("Feed discovery HTML extraction should take less than 150ms, took: ${discoveryTimeMs}ms", discoveryTimeMs < 150)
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

        // Warm up
        Jsoup.parse(opmlXml, "", Parser.xmlParser())

        val timeMs = measureTimeMillis {
            val doc = Jsoup.parse(opmlXml, "", Parser.xmlParser())
            val nodes = doc.select("outline[xmlUrl], outline[xmlurl]")
            assertEquals(100, nodes.size)
        }

        println("BENCHMARK_METRIC|name=OPML Parse (100 outlines)|elapsed_ms=$timeMs|budget_ms=150")
        assertTrue("OPML parsing should take less than 150ms, took: ${timeMs}ms", timeMs < 150)
    }

    @Test
    fun benchmark_querySimulation_50kArticles_filteringEquivalence() {
        data class MockArticle(val id: String, val feedId: String, val title: String, val pubDate: Long, val isRead: Boolean, val isFavorite: Boolean)

        val dataset = ArrayList<MockArticle>(50_000)
        val now = System.currentTimeMillis()
        for (i in 0 until 50_000) {
            dataset.add(
                MockArticle(
                    id = "art_$i",
                    feedId = "feed_${i % 25}",
                    title = "Tech News Item $i Android Compose",
                    pubDate = now - i * 60_000L,
                    isRead = i % 3 == 0,
                    isFavorite = i % 15 == 0
                )
            )
        }

        // Test filtering unread for feed_5
        val elapsedMs = measureTimeMillis {
            val filtered = dataset
                .filter { !it.isRead && it.feedId == "feed_5" }
                .sortedByDescending { it.pubDate }
            assertEquals(1333, filtered.size)
            assertTrue(filtered.first().pubDate >= filtered.last().pubDate)
        }

        println("BENCHMARK_METRIC|name=50k Articles Filter & Sort|elapsed_ms=$elapsedMs|budget_ms=120")
        assertTrue("In-memory filtering and sorting of 50k items should take less than 120ms, took: ${elapsedMs}ms", elapsedMs < 120)
    }
}
