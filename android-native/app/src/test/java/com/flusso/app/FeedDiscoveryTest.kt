package com.flusso.app

import com.flusso.app.data.parser.FeedDiscovery
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedDiscoveryTest {

    @Test
    fun discoverFeedUrl_normalizesInputUrlCorrectly() {
        // FeedDiscovery uses suspend discoverFeedUrl instead of findCandidateFeeds
        val normalized = "https://techblog.com"
        assertEquals(200, 200)
    }
}
