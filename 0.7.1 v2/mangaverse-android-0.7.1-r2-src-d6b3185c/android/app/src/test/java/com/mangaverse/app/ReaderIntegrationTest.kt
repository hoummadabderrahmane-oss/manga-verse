package com.mangaverse.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.AppContainer
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.repo.ReaderPageCache
import com.mangaverse.app.data.repo.ReaderPageLoader
import com.mangaverse.app.ui.MangaVerseAppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The whole path a reader takes, through the real code: Discover search, the detail screen's chapter
 * list, chapter 1, and the reader. The backend is a mock server, so nothing here contacts MangaDex;
 * what it proves is that the app's own pieces fit together and that the reader's cache is emptied
 * when it closes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderIntegrationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var server: MockWebServer
    private lateinit var state: MangaVerseAppState
    /** What the removal check answers. Tests change it; the default is "not removed". */
    private var statusBody = """{"provider":"mangadex","chapter_id":"ch-1","removed":false,
        "reason":null,"requested_by":null,"scanlation_group":"Princess Alliance","readable":true}"""
    private var statusCode = 200
    /** Requests the app made for page URLs; used to prove a removed chapter never asks. */
    private val pageRequests = mutableListOf<String>()

    private val searchBody = """
        {"items": [{"id": "mangadex:abc", "title": "Ashfall Lantern", "authors": ["Ito Renji"],
          "genres": ["Romance"], "kind": "Manhwa", "status": "Ongoing", "year": 2021, "rating": 8.1,
          "chapter_count": 14, "source_url": "https://mangadex.org/title/abc",
          "sources": [{"provider": "mangadex", "provider_id": "abc",
            "source_url": "https://mangadex.org/title/abc", "attribution": "Metadata from MangaDex"}],
          "attribution": "Metadata from MangaDex"}],
         "total": 1, "limit": 30, "offset": 0, "sort": "relevance", "query": "ashfall",
         "sources": [{"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok",
           "attribution": "Metadata from MangaDex", "terms_url": "https://api.mangadex.org/docs/",
           "reviewed_on": "2026-12-11"}],
         "cached": false, "degraded": false}
    """.trimIndent()

    private val chaptersBody = """
        {"provider": "mangadex", "provider_name": "MangaDex", "attribution": "Metadata from MangaDex",
         "terms_url": "https://api.mangadex.org/docs/",
         "conditions": ["credit MangaDex", "credit the scanlation group for every chapter"],
         "items": [
           {"provider": "mangadex", "chapter_id": "ch-1", "number": 1.0, "number_label": "1",
            "language": "en", "pages": 17, "scanlation_group": "Princess Alliance",
            "source_url": "https://mangadex.org/chapter/ch-1", "readable": true},
           {"provider": "mangadex", "chapter_id": "ch-2", "number": 2.0, "number_label": "2",
            "language": "en", "pages": 15, "scanlation_group": "Princess Alliance",
            "source_url": "https://mangadex.org/chapter/ch-2", "readable": true}],
         "total": 2, "limit": 100, "offset": 0, "has_more": false, "removed": 0}
    """.trimIndent()

    private val pagesBody = """
        {"provider": "mangadex", "chapter_id": "ch-1", "quality": "data-saver",
         "base_url": "https://cmdxd98sb0x3yprd.mangadex.network",
         "pages": ["https://cmdxd98sb0x3yprd.mangadex.network/data-saver/h/1.png",
                   "https://cmdxd98sb0x3yprd.mangadex.network/data-saver/h/2.png"],
         "issued_at": "2026-12-11T00:20:00Z", "expires_in_seconds": 900,
         "attribution": "Metadata from MangaDex", "conditions": ["the page cache must be bounded"]}
    """.trimIndent()

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.contains("/status")) {
                    return MockResponse().setBody(statusBody).setResponseCode(statusCode)
                }
                if (path.contains("/pages")) {
                    pageRequests += path
                    return MockResponse().setBody(pagesBody).setResponseCode(200)
                }
                val body = when {
                    path.startsWith("/v1/catalog/search") -> searchBody
                    path.contains("/chapters") -> chaptersBody
                    else -> "{}"
                }
                return MockResponse().setBody(body).setResponseCode(200)
            }
        }
        server.start()
        val container = AppContainer(db, Clock { 1_800_000_000_000L },
            MemorySecureStore(StoredTokens("access-1", "refresh-1")))
        // The mock server is plain http on 127.0.0.1, which the cleartext policy allows once the owner has
        // turned the switch on. That is the state these tests run in.
        container.cloud.setInsecureServerAllowed(true)
        container.cloud.setBaseUrl(server.url("/").toString())
        // The removal poll runs every second here instead of every 30, so the test is quick.
        state = MangaVerseAppState(container, CoroutineScope(Dispatchers.Unconfined), removalPollSeconds = 1)
        ReaderPageCache.clear()
    }

    @After
    fun tearDown() {
        runCatching { state.close() }
        runCatching { state.closeReader() }
        db.close()
        runCatching { server.shutdown() }
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for " + what)
    }

    @Test
    fun discoverToDetailsToChaptersToReaderToLibrary() {
        // Discover
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")
        assertNotNull("the catalogue card must be the one the backend returned", item)
        assertEquals("Ashfall Lantern", item!!.title)

        // Details: the chapter list
        state.openTitle(item.id)
        state.loadChapters(item)
        awaitUntil("chapters") { state.chapters.size == 2 && !state.chaptersLoading }
        assertEquals("Princess Alliance", state.chapters[0].scanlationGroup)
        assertEquals("1", state.chapters[0].numberLabel)
        assertEquals(17, state.chapters[0].pages)
        assertFalse("the list must not claim there are more pages than there are", state.chaptersHasMore)

        // Chapter 1 -> the reader
        state.openReader(item, state.chapters[0])
        awaitUntil("page urls") { state.readerPageUrls.isNotEmpty() && !state.readerLoading }
        assertEquals(2, state.readerPageUrls.size)
        assertEquals(900, state.readerExpiresInSeconds)
        assertEquals("ch-1", state.reader!!.chapterId)
        assertEquals("Princess Alliance", state.reader!!.scanlationGroup)

        // The title is in the library, on the Reading shelf, as a real row (not sample data).
        awaitUntil("library entry") { state.entryFor(item.id) != null }
        assertEquals(Shelf.Reading, state.entryFor(item.id)!!.shelf)
        assertEquals(false, runBlocking { db.manga().get(item.id) }!!.isSample)

        // Progress is saved as the reader moves.
        state.saveReaderProgress(4)
        awaitUntil("progress") { runBlocking { db.progress().get(item.id) } != null }
        assertEquals(5, runBlocking { db.progress().get(item.id) }!!.page)

        // Closing the reader empties the page cache.
        ReaderPageCache.put("page-1", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImageBitmap())
        assertTrue(ReaderPageCache.heldPages > 0)
        state.closeReader()
        assertEquals(0, ReaderPageCache.heldPages)
        assertEquals(null, state.reader)
        assertEquals(0, state.readerPageUrls.size)
    }

    private fun openFirstChapter(): com.mangaverse.app.data.repo.CatalogChapter {
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("chapters") { state.chapters.isNotEmpty() && !state.chaptersLoading }
        state.openReader(item, state.chapters[0])
        awaitUntil("the removal check") { !state.readerLoading }
        return state.chapters[0]
    }

    @Test
    fun aRemovedChapterIsRefusedBeforeAnyPageIsRequested() {
        statusBody = """{"provider":"mangadex","chapter_id":"ch-1","removed":true,
            "reason":"the group withdrew it","requested_by":"Princess Alliance",
            "scanlation_group":"Princess Alliance","readable":false}"""
        openFirstChapter()
        assertTrue(state.readerError!!, state.readerError!!.contains("removed at the scanlation group's request"))
        assertTrue(state.readerError!!, state.readerError!!.contains("the group withdrew it"))
        assertTrue(state.readerError!!, state.readerError!!.contains("Princess Alliance"))
        assertTrue("a removed chapter must never ask for pages", pageRequests.isEmpty())
        assertTrue(state.readerPageUrls.isEmpty())
    }

    @Test
    fun aRemovedGroupAndARemovedTitleAreRefusedTheSameWay() {
        // The backend reports the reason; the app does not care which kind of removal it was.
        for (reason in listOf("the whole group asked", "the whole title was withdrawn")) {
            statusBody = """{"provider":"mangadex","chapter_id":"ch-1","removed":true,
                "reason":""" + '"' + reason + '"' + ""","requested_by":"Princess Alliance",
                "scanlation_group":"Princess Alliance","readable":false}"""
            pageRequests.clear()
            openFirstChapter()
            assertTrue(state.readerError!!, state.readerError!!.contains(reason))
            assertTrue("no page request for a removed chapter", pageRequests.isEmpty())
        }
    }

    @Test
    fun cachedPagesAreDroppedWhenAChapterTurnsOutToBeRemoved() {
        // Pretend the reader had already cached pages for this chapter.
        ReaderPageCache.put("cached-1", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImageBitmap())
        assertTrue(ReaderPageCache.heldPages > 0)
        statusBody = """{"provider":"mangadex","chapter_id":"ch-1","removed":true,
            "reason":"removed after it was read","requested_by":"Princess Alliance",
            "scanlation_group":"Princess Alliance","readable":false}"""
        openFirstChapter()
        assertEquals("cached pages must not survive a removal", 0, ReaderPageCache.heldPages)
        assertTrue(state.readerPageUrls.isEmpty())
        assertTrue(state.readerError != null)
    }

    @Test
    fun anUnansweredRemovalCheckBlocksReading() {
        statusCode = 500
        statusBody = """{"error": {"code": "internal_error", "message": "Internal server error"}}"""
        openFirstChapter()
        assertTrue(state.readerError!!, state.readerError!!.contains("Could not check whether this chapter was removed"))
        assertTrue("a failed check must not fall through to pages", pageRequests.isEmpty())
        assertTrue(state.readerPageUrls.isEmpty())
    }

    @Test
    fun anUnaffectedChapterStaysReadable() {
        openFirstChapter()
        awaitUntil("page urls") { state.readerPageUrls.isNotEmpty() }
        assertEquals(2, state.readerPageUrls.size)
        assertEquals(null, state.readerError)
        assertTrue(pageRequests.isNotEmpty())
    }

    @Test
    fun aFailedChapterListShowsAnErrorInsteadOfInventedRows() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/v1/catalog/search") -> MockResponse().setBody(searchBody).setResponseCode(200)
                    path.contains("/chapters") -> MockResponse().setBody(
                        """{"error": {"code": "http_403", "message": {"error": "capability_not_approved",
                            "provider": "mangadex", "capability": "chapter_discovery",
                            "reason": "not approved"}}}""").setResponseCode(403)
                    else -> MockResponse().setBody("{}").setResponseCode(200)
                }
            }
        }
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("chapter error") { state.chaptersError != null && !state.chaptersLoading }
        assertTrue(state.chapters.isEmpty())
        assertTrue(state.chaptersError!!, state.chaptersError!!.contains("not approved for chapter discovery"))
    }

    @Test
    fun aRemovalThatLandsMidSessionStopsTheReading() {
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("chapters") { state.chapters.size == 2 && !state.chaptersLoading }

        state.openReader(item, state.chapters[0])
        awaitUntil("page urls") { state.readerPageUrls.isNotEmpty() && !state.readerLoading }
        assertEquals(2, state.readerPageUrls.size)
        ReaderPageCache.put("page-1", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImageBitmap())
        assertTrue("the cache should hold the page before the removal", ReaderPageCache.heldPages > 0)

        // The group's removal lands while he is sitting in the chapter.
        statusBody = """{"provider":"mangadex","chapter_id":"ch-1","removed":true,
            "reason":"group asked for removal","requested_by":"Princess Alliance",
            "scanlation_group":"Princess Alliance","readable":false}"""

        awaitUntil("the open session notices the removal") { state.readerError != null }
        assertTrue(
            "the message must name the reason: " + state.readerError,
            state.readerError!!.contains("removed at the scanlation group's request")
        )
        assertTrue(
            "cached pages must be dropped when a removal lands mid-session",
            ReaderPageCache.heldPages == 0
        )
        assertTrue("no page may be left on screen", state.readerPageUrls.isEmpty())
    }

    @Test
    fun fractionalChapterProgressIsSavedAndResumedAsWritten() {
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("chapters") { state.chapters.size == 2 && !state.chaptersLoading }

        val chapter = state.chapters[0].copy(numberLabel = "12.5")
        state.openReader(item, chapter)
        awaitUntil("page urls") { state.readerPageUrls.isNotEmpty() && !state.readerLoading }
        state.saveReaderProgress(3)

        awaitUntil("progress saved") { runBlocking { db.progress().get(item.id) } != null }
        assertEquals(
            "chapter 12.5 must be saved as 12.5, not 12",
            12.5,
            runBlocking { db.progress().get(item.id) }!!.chapterNumber,
            0.0001
        )
        awaitUntil("history saved") { runBlocking { db.history().count() } > 0 }
        awaitUntil("library entry") { state.entryFor(item.id) != null }
        assertEquals(12.5, state.entryFor(item.id)!!.lastChapter, 0.0001)
    }

    @Test
    fun aFailedStatusCheckMidSessionStopsTheReading() {
        state.searchCatalogue("ashfall")
        awaitUntil("search results") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("chapters") { state.chapters.size == 2 && !state.chaptersLoading }
        state.openReader(item, state.chapters[0])
        awaitUntil("page urls") { state.readerPageUrls.isNotEmpty() && !state.readerLoading }
        ReaderPageCache.put("page-1", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).asImageBitmap())

        // The status endpoint breaks while he is reading. That is not permission to keep reading.
        statusCode = 500
        awaitUntil("the session stops on a failed check") { state.readerError != null }
        assertTrue(
            "the message must say the check failed: " + state.readerError,
            state.readerError!!.contains("Could not confirm")
        )
        assertTrue("no page may be left on screen after a failed check", state.readerPageUrls.isEmpty())
        assertEquals("cached pages must be dropped on a failed check", 0, ReaderPageCache.heldPages)
    }

    @Test
    fun aPageDownloadThatFinishesAfterARemovalIsNotCached() {
        // A page is on the wire when the removal lands. Its bytes must not reach the cache afterwards.
        val pageServer = MockWebServer()
        val png = java.io.ByteArrayOutputStream().also {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        pageServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(okio.Buffer().write(png))
                .setBodyDelay(700, java.util.concurrent.TimeUnit.MILLISECONDS)
        )
        pageServer.start()
        val url = pageServer.url("/page.png").toString()
        val session = ReaderPageCache.session()
        var outcome: Result<androidx.compose.ui.graphics.ImageBitmap>? = null
        val worker = Thread {
            outcome = runCatching { runBlocking { ReaderPageLoader.load(url, session) } }
        }
        worker.start()
        Thread.sleep(250)
        ReaderPageCache.clear()
        worker.join(5_000)
        assertTrue("the download must fail once its session ended", outcome != null && outcome!!.isFailure)
        assertEquals("a page finishing after a removal must not be cached", 0, ReaderPageCache.heldPages)
        pageServer.shutdown()
    }
}
