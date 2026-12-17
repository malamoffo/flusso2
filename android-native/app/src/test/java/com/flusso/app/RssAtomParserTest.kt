package com.flusso.app

import com.flusso.app.data.parser.ParsedFeedResult
import com.flusso.app.data.parser.RssAtomParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RssAtomParserTest {

    @Test
    fun parseRss20_extractsChannelAndItemsCorrectly() {
        val sampleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
                <channel>
                    <title>Flusso Tech News</title>
                    <link>https://flusso.example.com</link>
                    <description>Cutting edge software news</description>
                    <item>
                        <title>Kotlin 2.1 Released</title>
                        <link>https://flusso.example.com/kotlin-2-1</link>
                        <pubDate>Mon, 15 Dec 2026 10:00:00 GMT</pubDate>
                        <description><![CDATA[<p>Full Compose multiplatform improvements & K2 speedups.</p>]]></description>
                        <enclosure url="https://flusso.example.com/images/kotlin.jpg" type="image/jpeg" />
                    </item>
                    <item>
                        <title>Pure Black OLED Themes</title>
                        <link>https://flusso.example.com/oled-pure-black</link>
                        <pubDate>Sun, 14 Dec 2026 08:30:00 GMT</pubDate>
                        <description>Why true #000000 saves battery on OLED displays.</description>
                    </item>
                </channel>
            </rss>
        """.trimIndent()

        val result: ParsedFeedResult = RssAtomParser.parse(sampleRss, "https://flusso.example.com/rss")

        assertEquals(
            "Parsing error: ${result.feed.error}",
            "success",
            result.feed.lastRefreshStatus
            )
        assertEquals("Flusso Tech News", result.feed.title)
        assertEquals(2, result.articles.size)

        val firstItem = result.articles[0]
        assertEquals("Kotlin 2.1 Released", firstItem.title)
        assertEquals("https://flusso.example.com/kotlin-2-1", firstItem.link)
        assertEquals("https://flusso.example.com/images/kotlin.jpg", firstItem.imageUrl)
        assertTrue("Snippet should be extracted", (firstItem.contentSnippet ?: "").contains("Compose"))
        assertTrue("PubDate should be valid epoch timestamp", firstItem.pubDate > 0)
    }

    @Test
    fun parseAtom10_extractsEntriesCorrectly() {
        val sampleAtom = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
                <title>Android Developers Blog</title>
                <link href="https://android-developers.googleblog.com/"/>
                <updated>2026-12-15T09:00:00Z</updated>
                <entry>
                    <title>Jetpack Compose 1.8 Performance Boost</title>
                    <link href="https://android-developers.googleblog.com/compose-1-8"/>
                    <id>tag:google.com,2026:compose-1-8</id>
                    <updated>2026-12-15T09:00:00Z</updated>
                    <summary>Major rendering pipeline optimizations for scrolling lists.</summary>
                    <content type="html"><![CDATA[<p>In Compose 1.8 we revamped the SubcomposeLayout cache.</p>]]></content>
                </entry>
            </feed>
        """.trimIndent()

        val result = RssAtomParser.parse(sampleAtom, "https://android-developers.googleblog.com/atom")

        assertEquals(
            "Parsing error: ${result.feed.error}",
            "success",
            result.feed.lastRefreshStatus
            )
        assertEquals("Android Developers Blog", result.feed.title)
        assertEquals(1, result.articles.size)

        val entry = result.articles[0]
        assertEquals("Jetpack Compose 1.8 Performance Boost", entry.title)
        assertEquals("https://android-developers.googleblog.com/compose-1-8", entry.link)
        assertTrue((entry.contentSnippet ?: "").contains("Major rendering pipeline optimizations"))
        assertTrue(entry.pubDate > 0)
    }

    @Test
    fun parseInvalidXml_handlesGracefullyWithoutCrashing() {
        val malformed = "This is not XML <broken <tag>"
        val result = RssAtomParser.parse(malformed, "https://example.com/invalid")
        assertNotNull(result)
        assertEquals(0, result.articles.size)
    }

    @Test
    fun parseBlueskyRss_parsesPubDateWithoutWeekdayOrSeconds() {
        val blueskyRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><description>Hello&#xA;Bluesky</description><link>https://bsky.app/profile/michaelstipe.bsky.social</link><title>@michaelstipe.bsky.social - Michael Stipe</title><item><link>https://bsky.app/profile/michaelstipe.bsky.social/post/3mxuopdo3ak2i</link><description>Amazing</description><pubDate>14 Oct 2026 23:19 +0000</pubDate><guid isPermaLink="false">at://did:plc:uzsafhforjrco656ujptanqq/app.bsky.feed.post/3mxuopdo3ak2i</guid></item><item><link>https://bsky.app/profile/michaelstipe.bsky.social/post/3mic7bdltn22q</link><description>Go4 return with this banger</description><pubDate>30 Mar 2026 17:37 +0000</pubDate><guid isPermaLink="false">at://did:plc:uzsafhforjrco656ujptanqq/app.bsky.feed.post/3mic7bdltn22q</guid></item></channel></rss>
        """.trimIndent()

        val result = RssAtomParser.parse(blueskyRss, "https://bsky.app/profile/michaelstipe.bsky.social/rss")
        assertEquals("success", result.feed.lastRefreshStatus)
        assertEquals(2, result.articles.size)

        // 2026-10-14T23:19:00Z = 1792019940000L, 2026-03-30T17:37:00Z = 1774892220000L
        assertEquals(1792019940000L, result.articles[0].pubDate)
        assertEquals(1774892220000L, result.articles[1].pubDate)
    }
}
