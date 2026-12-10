package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.repo.CatalogGatewayRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Android side of the catalogue: it talks to the Manga Verse backend gateway and nothing else.
 * These tests run against a mock HTTP server, so they prove the client contract (paths, query
 * parameters, parsing, caching, offline fallback) without any provider being contacted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogGatewayTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var server: MockWebServer
    private lateinit var repo: CatalogGatewayRepository

    private val searchBody = """
        {
          "items": [
            {
              "id": "mangadex:abc",
              "title": "Ashfall Lantern",
              "authors": ["Ito Renji"],
              "genres": ["Romance", "Drama"],
              "kind": "Manhwa",
              "status": "Ongoing",
              "year": 2021,
              "rating": 8.1,
              "chapter_count": 84,
              "cover_url": "https://uploads.mangadex.org/covers/abc/1.jpg",
              "source_url": "https://mangadex.org/title/abc",
              "sources": [
                {"provider": "mangadex", "provider_id": "abc", "source_url": "https://mangadex.org/title/abc", "attribution": "Metadata from MangaDex"}
              ],
              "attribution": "Metadata from MangaDex; Metadata from MangaUpdates"
            }
          ],
          "total": 1, "limit": 30, "offset": 0, "sort": "relevance", "query": "ashfall",
          "sources": [
            {"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok", "count": 1,
             "attribution": "Metadata from MangaDex", "terms_url": "https://api.mangadex.org/docs/", "reviewed_on": "2026-12-10"},
            {"provider": "kitsu", "name": "Kitsu", "enabled": false, "status": "disabled",
             "message": "Kitsu's terms forbid it", "attribution": "Metadata from Kitsu", "terms_url": "https://kitsu.app/terms", "reviewed_on": "2026-12-10"}
          ],
          "cached": false, "degraded": false
        }
    """.trimIndent()

    private val providersBody = """
        {"reviewed_on": "2026-12-10", "providers": [
          {"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok", "attribution": "Metadata from MangaDex"},
          {"provider": "mangaupdates", "name": "MangaUpdates", "enabled": true, "status": "ok", "attribution": "Metadata from MangaUpdates"},
          {"provider": "kitsu", "name": "Kitsu", "enabled": false, "status": "disabled", "message": "terms"}
        ]}
    """.trimIndent()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer()
        server.start()
        val store = MemorySecureStore(StoredTokens("access-1", "refresh-1"))
        repo = CatalogGatewayRepository(db.catalog(), { server.url("/").toString() }, store)
    }

    @After
    fun tearDown() {
        db.close()
        runCatching { server.shutdown() }
    }

    @Test
    fun searchMapsTheBackendResponseAndKeepsAttribution(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        val outcome = repo.search("ashfall", "All")
        assertEquals(1, outcome.items.size)
        val item = outcome.items.single()
        assertEquals("Ashfall Lantern", item.title)
        assertEquals("Manhwa", item.kind)
        assertEquals(84, item.chapterCount)
        assertEquals("https://uploads.mangadex.org/covers/abc/1.jpg", item.coverUrl)
        assertTrue("attribution must survive the trip", item.attribution.contains("MangaDex"))
        assertEquals(listOf("mangadex"), item.providers)
        assertFalse(outcome.offline)
    }

    @Test
    fun onlyEnabledProvidersAreReportedAsSources(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        val outcome = repo.search("ashfall", "All")
        assertEquals(listOf("MangaDex"), outcome.sources.map { it.name })
        assertTrue("a disabled provider must never reach the UI as a source", outcome.sources.none { it.provider == "kitsu" })
    }

    @Test
    fun searchSendsTheQueryAndKindToTheGateway(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        repo.search("ashfall", "Manhwa")
        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/v1/catalog/search"))
        assertTrue(request.path!!, request.path!!.contains("q=ashfall"))
        assertTrue(request.path!!, request.path!!.contains("kind=Manhwa"))
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
    }

    @Test
    fun resultsAreCachedAndServedOfflineWhenTheServerIsGone(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        val online = repo.search("ashfall", "All")
        assertEquals(1, online.items.size)

        server.shutdown() // now the backend is unreachable
        val offline = repo.search("ashfall", "All")
        assertTrue("an unreachable server must fall back to the cache", offline.offline)
        assertEquals("Ashfall Lantern", offline.items.single().title)
    }

    @Test(expected = java.io.IOException::class)
    fun noCacheAndNoServerSurfacesTheFailure(): Unit = runBlocking {
        server.shutdown()
        repo.search("never-cached", "All")
        Unit
    }

    @Test
    fun sourcesReturnsOnlyLiveProviders(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(providersBody).setResponseCode(200))
        val sources = repo.sources()
        assertEquals(listOf("MangaDex", "MangaUpdates"), sources.map { it.name })
        assertEquals("2026-12-10", sources.first().reviewedOn)
    }

    @Test
    fun cachedTitlesAreReadableFromTheDatabase(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        repo.search("ashfall", "All")
        assertEquals(1, db.catalog().count())
        val row = db.catalog().titles(listOf("mangadex:abc")).single()
        assertEquals("Ashfall Lantern", row.title)
        assertEquals("mangadex", row.providers)
    }
}
