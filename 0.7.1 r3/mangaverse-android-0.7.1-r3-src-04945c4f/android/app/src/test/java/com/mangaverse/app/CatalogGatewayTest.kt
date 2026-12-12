package com.mangaverse.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.CleartextGate
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.remote.httpFailureMessage
import com.mangaverse.app.data.repo.CatalogGatewayRepository
import com.mangaverse.app.data.repo.CatalogRefusedException
import com.mangaverse.app.data.repo.ReaderPageCache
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
        // MockWebServer is a plain-http local address, which the cleartext policy allows only while the
        // local-server switch is on. The switch-off behaviour is covered in CleartextEnforcementTest.
        CleartextGate.allowInsecure = true
        val store = MemorySecureStore(StoredTokens("access-1", "refresh-1"))
        repo = CatalogGatewayRepository(db.catalog(), { server.url("/").toString() }, store)
    }

    @After
    fun tearDown() {
        CleartextGate.allowInsecure = false
        db.close()
        runCatching { server.shutdown() }
    }

    private val chaptersBody = """
        {
          "provider": "mangadex",
          "provider_name": "MangaDex",
          "attribution": "Metadata from MangaDex",
          "terms_url": "https://api.mangadex.org/docs/",
          "conditions": ["credit MangaDex", "credit the scanlation group for every chapter"],
          "items": [
            {"provider": "mangadex", "chapter_id": "ch-1", "number": 1.0, "number_label": "1",
             "language": "en", "pages": 17, "published_at": "2023-10-31T16:26:57+00:00",
             "scanlation_group": "Princess Alliance",
             "source_url": "https://mangadex.org/chapter/ch-1", "readable": true},
            {"provider": "mangadex", "chapter_id": "ch-2", "number": 2.5, "number_label": "2.5",
             "language": "en", "pages": 15,
             "source_url": "https://mangadex.org/chapter/ch-2", "readable": true},
            {"provider": "mangadex", "chapter_id": "ch-3", "number": 3.0, "number_label": "3",
             "language": "en", "pages": 0, "external_url": "https://publisher.invalid/3",
             "scanlation_group": "Princess Alliance", "readable": false}
          ],
          "total": 14, "limit": 100, "offset": 0, "has_more": true,
          "unavailable_reason": null
        }
    """.trimIndent()

    private val pagesBody = """
        {
          "provider": "mangadex", "chapter_id": "ch-1", "quality": "data-saver",
          "base_url": "https://cmdxd98sb0x3yprd.mangadex.network",
          "pages": ["https://cmdxd98sb0x3yprd.mangadex.network/data-saver/hash/1.png",
                    "https://cmdxd98sb0x3yprd.mangadex.network/data-saver/hash/2.png"],
          "issued_at": "2026-12-11T00:20:00Z", "expires_in_seconds": 900,
          "attribution": "Metadata from MangaDex",
          "conditions": ["the page cache must be bounded"]
        }
    """.trimIndent()

    private val refusalBody = """
        {"error": {"code": "http_403", "message": {"error": "capability_not_approved",
          "provider": "mangadex", "capability": "native_reading",
          "reason": "approved by the owner for native reading, not activated yet"}}}
    """.trimIndent()

    private fun item() = runBlocking {
        server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
        repo.search("ashfall", "All").items.single()
    }

    @Test
    fun chaptersMapNumbersGroupsLanguagesAndPageCounts(): Unit = runBlocking {
        val item = item()
        server.enqueue(MockResponse().setBody(chaptersBody).setResponseCode(200))
        val list = repo.chapters(item)
        assertEquals("mangadex", list.provider)
        assertEquals("MangaDex", list.providerName)
        assertEquals(14, list.total)
        assertTrue(list.hasMore)
        assertTrue(list.conditions.isNotEmpty())
        assertEquals(3, list.items.size)

        val first = list.items[0]
        assertEquals("1", first.numberLabel)
        assertEquals(17, first.pages)
        assertEquals("en", first.language)
        assertEquals("Princess Alliance", first.scanlationGroup)
        assertTrue(first.readable)

        // A decimal number is shown as the source printed it, not rounded.
        assertEquals("2.5", list.items[1].numberLabel)
        // A chapter with no group says so; a blank name is never shown.
        assertEquals(null, list.items[1].scanlationGroup)
        // A chapter hosted elsewhere is not readable here.
        assertFalse(list.items[2].readable)
        assertEquals("https://publisher.invalid/3", list.items[2].externalUrl)
    }

    @Test
    fun chaptersRequestCarriesLanguageAndPaging(): Unit = runBlocking {
        val item = item()
        server.enqueue(MockResponse().setBody(chaptersBody).setResponseCode(200))
        repo.chapters(item, language = "en", limit = 50, offset = 100)
        server.takeRequest() // the search
        val request = server.takeRequest()
        assertEquals("/v1/catalog/titles/mangadex/abc/chapters?language=en&limit=50&offset=100", request.path)
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
    }

    @Test
    fun pagesMapUrlsAndTheLifetimeMangadexGaveThem(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(pagesBody).setResponseCode(200))
        val pages = repo.pages("mangadex", "ch-1")
        assertEquals(2, pages.pageUrls.size)
        assertEquals(900, pages.expiresInSeconds)
        assertEquals("data-saver", pages.quality)
        assertTrue(pages.pageUrls.all { it.startsWith("https://cmdxd98sb0x3yprd.mangadex.network/") })
    }

    @Test
    fun aRefusedCapabilityBecomesAReadableMessage(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody(refusalBody).setResponseCode(403))
        val error = runCatching { repo.pages("mangadex", "ch-1") }.exceptionOrNull()
        assertTrue("expected a refusal, got " + error, error is CatalogRefusedException)
        val refused = error as CatalogRefusedException
        assertEquals("native_reading", refused.capability)
        assertTrue(refused.message!!, refused.message!!.contains("Reading is closed in this build"))
        assertTrue(refused.message!!, refused.message!!.contains("approved by the owner for native reading"))
        assertFalse("the refusal must not claim removal enforcement is missing",
            refused.message!!.contains("enforced in the code"))
    }

    @Test
    fun readerCacheIsBoundedAndEmptiedOnClose() {
        val cache = ReaderPageCache
        cache.clear()
        assertEquals(0, cache.heldPages)
        // The limit is a hard cap, whatever the reader would like to keep.
        assertEquals(6, cache.limit)
        assertTrue("the cache must stay small", cache.limit <= 8)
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

    @Test
    fun aGroupNamedUnknownIsReportedAsNotStated(): Unit = runBlocking {
        // The source sometimes names a group "Unknown". That is not attribution, so it is treated as
        // no group at all and the UI says "not stated".
        val item = item()
        val body = chaptersBody.replaceFirst(
            "\"scanlation_group\": \"Princess Alliance\"",
            "\"scanlation_group\": \"Unknown\""
        )
        server.enqueue(MockResponse().setBody(body).setResponseCode(200))
        val list = repo.chapters(item)
        assertEquals(null, list.items.first().scanlationGroup)
    }

    @Test
    fun theServerAddressWithOrWithoutATrailingSlashIsTheSameRequest(): Unit = runBlocking {
        // Profile stores the address with a trailing slash. Retrofit needs that slash, and the app adds
        // it when it is missing, so both forms must produce one request path with no double slash.
        val store = MemorySecureStore(StoredTokens("access-1", "refresh-1"))
        val withSlash = server.url("/").toString()
        val withoutSlash = withSlash.trimEnd('/')

        for (base in listOf(withSlash, withoutSlash)) {
            val gateway = CatalogGatewayRepository(db.catalog(), { base }, store)
            server.enqueue(MockResponse().setBody(searchBody).setResponseCode(200))
            gateway.search("ashfall", "All")
            val request = server.takeRequest()
            assertEquals("/v1/catalog/search", request.path!!.substringBefore('?'))
            assertTrue("double slash in " + request.path, !request.path!!.contains("//"))
        }
    }

    @Test
    fun aNotFoundFromTheServerNamesTheAddressItReached(): Unit = runBlocking {
        // A bare "HTTP 404 Not Found" cannot be diagnosed from a phone. The message must carry the URL.
        server.enqueue(MockResponse().setResponseCode(404).setBody("404 page not found"))
        val error = runCatching { repo.search("ashfall", "All") }.exceptionOrNull()
        val http = error as retrofit2.HttpException
        val message = httpFailureMessage(http)
        assertTrue(message, message.contains("HTTP 404"))
        assertTrue(message, message.contains("v1/catalog/search"))
        assertTrue(message, message.contains("Check the server address and port in Profile"))
    }
}
