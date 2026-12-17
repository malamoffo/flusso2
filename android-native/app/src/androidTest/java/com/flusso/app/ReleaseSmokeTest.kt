package com.flusso.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleContentEntity
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.model.SwipeAction
import com.flusso.app.data.parser.FeedDiscovery
import com.flusso.app.data.parser.RssAtomParser
import com.flusso.app.data.repository.BackupRepository
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.worker.BackgroundSyncScheduler
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * End-to-end instrumentation smoke tests executed against the R8-minified, resource-shrunk release APK
 * (signed exclusively with an ephemeral CI test key).
 */
@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var appContext: Context
    private lateinit var db: FlussoDatabase
    private lateinit var localImageFile: File

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        db = FlussoDatabase.getInstance(appContext)
        localImageFile = createLocalTestPng(File(appContext.cacheDir, "smoke_test_hero.png"))
        resetDatabase()
    }

    @After
    fun tearDown() {
        runBlocking {
            BackgroundSyncScheduler.schedule(appContext, 0)
            resetDatabase()
        }
        if (::localImageFile.isInitialized) {
            localImageFile.delete()
        }
    }

    @Test
    fun minifiedReleaseSmoke_endToEndCoreFlows() {
        // 1. Startup: verify Application, bottom bar navigation, and initial shell render
        assertEquals("com.flusso.app", appContext.packageName)
        composeRule.onNodeWithContentDescription("Saved articles").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Inbox").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Reddit").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()

        // 2. RSS & Atom parsing under R8
        val rssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>Flusso Smoke Feed</title>
                <link>https://smoke.flusso.example.com</link>
                <item>
                  <title>Articolo RSS Smoke Test</title>
                  <link>https://smoke.flusso.example.com/articles/1</link>
                  <guid>smoke-rss-1</guid>
                  <pubDate>Tue, 16 Dec 2026 09:00:00 GMT</pubDate>
                  <content:encoded><![CDATA[<p>Contenuto articolo di verifica R8 minificato.</p>]]></content:encoded>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val parsedRss = RssAtomParser.parse(rssXml, "https://smoke.flusso.example.com/rss")
        assertEquals("Flusso Smoke Feed", parsedRss.feed.title)
        assertEquals(1, parsedRss.articles.size)

        val atomXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Flusso Atom Smoke</title>
              <entry>
                <id>tag:smoke,2026:atom-1</id>
                <title>Voce Atom Smoke Test</title>
                <link href="https://smoke.flusso.example.com/atom-1"/>
                <updated>2026-12-16T09:30:00Z</updated>
                <summary>Sommario Atom verificato</summary>
              </entry>
            </feed>
        """.trimIndent()
        val parsedAtom = RssAtomParser.parse(atomXml, "https://smoke.flusso.example.com/atom.xml")
        assertEquals(1, parsedAtom.articles.size)
        assertEquals("Voce Atom Smoke Test", parsedAtom.articles.first().title)

        // Pure FeedDiscovery HTML candidate extraction
        val htmlAlt = """<html><head><link rel="alternate" type="application/rss+xml" href="/rss.xml"/></head></html>"""
        assertEquals(
            listOf("https://smoke.flusso.example.com/rss.xml"),
            FeedDiscovery.extractAlternateFeedLinks(htmlAlt, "https://smoke.flusso.example.com/")
        )

        // 3. Database (Room) + Enum TypeConverters + Seed Article & Content
        val localImageUrl = Uri.fromFile(localImageFile).toString()
        val smokeArticleId = "smoke_art_1"
        val smokeArticleTitle = "Articolo Smoke Release R8"
        val smokeBodyMarker = "Testo completo dell articolo verificato sotto R8 full mode senza rete."

        runBlocking {
            db.settingsDao().save(
                SettingsEntity(
                    swipeLeftAction = SwipeAction.TOGGLE_FAVORITE,
                    swipeRightAction = SwipeAction.NONE,
                    fontSize = "large",
                    refreshIntervalMinutes = 60,
                    pureBlack = true,
                    redditRetentionDays = 5,
                    articleRetentionDays = 7
                )
            )
            db.feedDao().upsert(
                FeedEntity(
                    id = "smoke_feed_1",
                    title = "Smoke Feed",
                    link = "https://smoke.flusso.example.com",
                    feedUrl = "https://smoke.flusso.example.com/rss"
                )
            )
            db.articleDao().upsertAll(
                listOf(
                    ArticleEntity(
                        id = smokeArticleId,
                        feedId = "smoke_feed_1",
                        title = smokeArticleTitle,
                        link = "https://smoke.flusso.example.com/articles/smoke-1",
                        pubDate = System.currentTimeMillis(),
                        contentSnippet = "Anteprima articolo smoke test",
                        content = "<p>$smokeBodyMarker</p>",
                        imageUrl = localImageUrl,
                        isRead = false,
                        isFavorite = false,
                        evidenza = EvidenzaLevel.ALTA
                    )
                )
            )
            db.articleContentDao().upsert(
                ArticleContentEntity(
                    id = smokeArticleId,
                    title = smokeArticleTitle,
                    contentHtml = "<p>$smokeBodyMarker " +
                        "Padding deterministico per garantire la cache locale scraped senza chiamate HTTP esterne durante i test di fumo Android.</p>",
                    textContent = smokeBodyMarker,
                    length = 180,
                    excerpt = "Anteprima articolo smoke test",
                    byline = "Smoke Author",
                    siteName = "Smoke Feed",
                    isScraped = true
                )
            )

            val loadedSettings = db.settingsDao().getSettings()
            assertNotNull(loadedSettings)
            assertEquals(SwipeAction.TOGGLE_FAVORITE, loadedSettings?.swipeLeftAction)
            val loadedArticle = db.articleDao().getById(smokeArticleId)
            assertEquals(EvidenzaLevel.ALTA, loadedArticle?.evidenza)
        }

        // 4. Coil 3 ImageLoader & Image pipeline verification under R8
        runBlocking {
            val imageLoader = SingletonImageLoader.get(appContext)
            val request = ImageRequest.Builder(appContext)
                .data(localImageUrl)
                .build()
            val result = imageLoader.execute(request)
            assertTrue(
                "Coil 3 failed to decode local PNG under R8: $result",
                result is SuccessResult
            )
        }

        // 5. Article Opening UI flow (Inbox card -> ArticleReaderScreen -> Close back)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(smokeArticleTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(smokeArticleTitle).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithContentDescription("Close article").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText(smokeBodyMarker, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Close article").assertIsDisplayed()
        composeRule.onNodeWithText(smokeBodyMarker, substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close article").performClick()

        // 6. Reddit offline parsing (JSON listing, Atom, Comment tree) + Reddit Tab UI
        val redditRepo = RedditRepository(db)
        val testSub = SubredditEntity(id = "sub_smoke", name = "androiddev", addedAt = System.currentTimeMillis())
        val redditJson = """
            {
              "data": {
                "after": "t3_smoke_next",
                "children": [
                  {
                    "kind": "t3",
                    "data": {
                      "id": "smoke99",
                      "subreddit": "androiddev",
                      "subreddit_id": "sub_smoke",
                      "title": "Reddit Smoke Post R8",
                      "author": "flusso_tester",
                      "url": "https://www.reddit.com/r/androiddev/comments/smoke99/",
                      "permalink": "/r/androiddev/comments/smoke99/",
                      "score": 128,
                      "num_comments": 12,
                      "created_utc": 1765880000,
                      "selftext": "Dettaglio post Reddit verificato sotto R8."
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val (parsedPosts, nextCursor) = redditRepo.parseRedditListingJson(redditJson, testSub, emptyMap())
        assertEquals(1, parsedPosts.size)
        assertEquals("t3_smoke_next", nextCursor)
        assertEquals("Reddit Smoke Post R8", parsedPosts.first().title)

        val redditAtom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>t3_atom77</id>
                <title>Atom Reddit Entry</title>
                <link href="https://www.reddit.com/r/androiddev/comments/atom77/"/>
                <author><name>/u/tester</name></author>
                <updated>2026-12-16T10:00:00Z</updated>
              </entry>
            </feed>
        """.trimIndent()
        assertEquals(1, redditRepo.parseRedditAtom(redditAtom, testSub, emptyMap()).size)

        runBlocking {
            db.subredditDao().upsert(testSub)
            db.redditPostDao().upsertAll(parsedPosts)
        }

        composeRule.onNodeWithContentDescription("Reddit").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Reddit Smoke Post R8").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Reddit Smoke Post R8").assertIsDisplayed()

        // 7. Settings UI + OPML/JSON Backup Serialization + WorkManager Verification
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("General").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("General").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("General").fetchSemanticsNodes().isNotEmpty()
        }

        val backupRepo = BackupRepository(db)
        runBlocking {
            val opml = backupRepo.exportOpml()
            assertTrue(opml.contains("Smoke Feed"))
            val fullJson = backupRepo.exportFullBackupJson()
            assertTrue(fullJson.contains("SwipeAction") || fullJson.contains("TOGGLE_FAVORITE"))

            val importSummary = backupRepo.importFullBackupJson(fullJson, replaceExisting = true)
            assertEquals(1, importSummary.feedsImported)
            assertEquals(1, importSummary.articlesImported)
            assertEquals(1, importSummary.subredditsImported)
            val restoredSettings = db.settingsDao().getSettings()
            assertEquals(SwipeAction.TOGGLE_FAVORITE, restoredSettings?.swipeLeftAction)
        }

        // Verify WorkManager worker instantiation & scheduling survives R8
        BackgroundSyncScheduler.schedule(appContext, 30)
        val infos = WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWork("flusso2_periodic_sync")
            .get()
        assertFalse("Expected scheduled WorkManager job under R8", infos.isEmpty())
        assertTrue(infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })

        // 8. Verify Non-Destructive Cascade & Favorite Article Preservation under R8
        runBlocking {
            db.removeFeedCascade("smoke_feed_1")
            assertTrue("Feed should be removed", db.feedDao().getAll().none { it.id == "smoke_feed_1" })
            val preservedSavedArticle = db.articleDao().getById(smokeArticleId)
            assertNotNull("Saved article must be preserved when feed is removed", preservedSavedArticle)
            assertTrue(preservedSavedArticle!!.isFavorite)

            val indexCursor = db.openHelper.readableDatabase.query("PRAGMA index_list('articles')")
            val indexNames = mutableListOf<String>()
            while (indexCursor.moveToNext()) {
                indexNames.add(indexCursor.getString(1))
            }
            indexCursor.close()
            assertTrue("Expected composite index on isFavorite and pubDate", indexNames.any { it.contains("isFavorite") && it.contains("pubDate") })
        }
    }

    private fun resetDatabase() {
        runBlocking {
            db.feedDao().getAll().forEach { db.removeFeedCascade(it.id) }
            db.subredditDao().getAll().forEach { db.removeSubredditCascade(it.id) }
            db.refreshLogDao().clear()
        }
    }

    private fun createLocalTestPng(target: File): File {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(79, 70, 229))
        FileOutputStream(target).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return target
    }
}
