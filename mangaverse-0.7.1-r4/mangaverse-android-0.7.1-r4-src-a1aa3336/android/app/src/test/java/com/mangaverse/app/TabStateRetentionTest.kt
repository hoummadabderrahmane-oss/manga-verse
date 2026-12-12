package com.mangaverse.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.AppContainer
import com.mangaverse.app.data.db.LibraryEntity
import com.mangaverse.app.data.db.MangaEntity
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.db.SyncState
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.data.repo.PreferencesRepository
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.MangaVerseRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The five tabs keep their own state. Switching away and back must not throw away a scroll position, a
 * search query, a shelf or a sort, and must not ask the backend for the catalogue again.
 *
 * These are JVM/Robolectric renders of the real screens against a real MockWebServer. There is no phone
 * here, so nothing in this file is a device measurement.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class TabStateRetentionTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var server: MockWebServer
    private lateinit var state: MangaVerseAppState

    /** Catalogue searches that actually reached the server, counted there rather than guessed. */
    private var catalogSearches = 0

    private val searchBody: String
        get() {
            val items = (1..12).joinToString(",") { n ->
                """
                {"id": "mangadex:m$n", "title": "Lantern $n", "authors": ["Ito Renji"],
                 "genres": ["Romance"], "kind": "Manhwa", "status": "Ongoing", "year": 2021,
                 "rating": 8.1, "chapter_count": 14,
                 "source_url": "https://mangadex.org/title/m$n",
                 "sources": [{"provider": "mangadex", "provider_id": "m$n",
                   "source_url": "https://mangadex.org/title/m$n",
                   "attribution": "Metadata from MangaDex"}],
                 "attribution": "Metadata from MangaDex"}
                """.trimIndent()
            }
            return """
            {"items": [$items], "total": 12, "limit": 30, "offset": 0, "sort": "relevance",
             "query": "",
             "sources": [{"provider": "mangadex", "name": "MangaDex", "enabled": true, "status": "ok",
               "attribution": "Metadata from MangaDex", "terms_url": "https://api.mangadex.org/docs/",
               "reviewed_on": "2026-12-11"}],
             "cached": false, "degraded": false}
            """.trimIndent()
        }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().startsWith("/v1/catalog/search")) catalogSearches++
                return MockResponse().setBody(searchBody).setResponseCode(200)
            }
        }
        server.start()
        val container = AppContainer(
            db, Clock { 1_800_000_000_000L }, MemorySecureStore(StoredTokens("access-1", "refresh-1"))
        )
        runBlocking {
            container.cloud.setInsecureServerAllowed(true)
            container.cloud.setBaseUrl(server.url("/").toString())
        }
        state = MangaVerseAppState(container, CoroutineScope(Dispatchers.Unconfined))
        // The clock is driven by hand: the splash delay and the petal animation would never settle otherwise.
        rule.mainClock.autoAdvance = false
        rule.activity.setContent { MangaVerseRoot(state) }
        rule.mainClock.advanceTimeBy(2_200)
        rule.waitForIdle()
        awaitUntil("the catalogue to load") { state.catalogItems.size >= 12 }
        settle()
    }

    @After
    fun tearDown() {
        runCatching { state.close() }
        runCatching { state.closeReader() }
        db.close()
        runCatching { server.shutdown() }
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            rule.mainClock.advanceTimeBy(50)
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for " + what)
    }

    /** The first node whose text contains [label]; the shelf chips carry a count, the sort chips do not. */
    private fun chip(label: String) = rule.onAllNodesWithText(label, substring = true)[0]

    private fun openTab(name: String) {
        rule.onNodeWithTag("tab-$name").performClick()
        settle()
    }

    /** How far the given list is scrolled, read from the list's own scroll semantics. */
    private fun scrollOffset(tag: String): Float =
        rule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun discoverKeepsItsSearchTextAndScrollThroughAllFiveTabs() {
        rule.onNodeWithTag("catalog-search").performTextInput("lantern")
        settle()
        rule.onNodeWithTag("discover-list").performScrollToIndex(6)
        settle()
        val scrolled = scrollOffset("discover-list")
        assertTrue("the list must actually be scrolled before the check means anything", scrolled > 0f)

        listOf("Library", "Downloads", "History", "Profile").forEach { openTab(it) }
        openTab("Discover")

        assertEquals(
            "the scroll position came back with the tab",
            scrolled, scrollOffset("discover-list"), 0.5f
        )
        // The field is off screen while the list is scrolled down, so scroll back to it before reading it.
        rule.onNodeWithTag("discover-list").performScrollToIndex(0)
        settle()
        rule.onNodeWithTag("catalog-search").assertTextContains("lantern")
    }

    @Test
    fun libraryKeepsItsSearchShelfAndSort() {
        openTab("Library")
        rule.onNodeWithTag("library-search").performTextInput("lantern")
        settle()
        chip("Completed ·").performClick()
        settle()
        chip("Title").performClick()
        settle()

        openTab("Discover")
        openTab("Library")

        rule.onNodeWithTag("library-search").assertTextContains("lantern")
        chip("Completed ·").assertIsSelected()
        chip("Title").assertIsSelected()
    }

    @Test
    fun switchingTabsSendsNoCatalogueRequest() {
        val before = catalogSearches
        assertTrue("the first load must have gone out, or the count proves nothing", before >= 1)

        // Round the five tabs twice, the way a person flicking between them would.
        repeat(2) {
            listOf("Library", "Downloads", "History", "Profile", "Discover").forEach { openTab(it) }
        }

        assertEquals("no tab switch asked the backend for the catalogue again", before, catalogSearches)
    }

    @Test
    fun aDatabaseChangeShowsUpInLibraryWithoutReopeningIt() {
        openTab("Library")
        settle()
        val titleId = "t-tab-retention"
        runBlocking {
            db.manga().upsertAll(listOf(manga(titleId, "Quiet Harbour")))
            db.library().upsert(LibraryEntity(titleId, Shelf.Reading.name, 1L, 1L, SyncState.SYNCED))
        }
        // Stay on Library: the row must arrive through the state's own flow collection.
        awaitUntil("the new library row") { state.library.any { it.titleId == titleId } }
        settle()
        rule.onNodeWithText("Quiet Harbour", substring = true).assertExists()
    }

    private fun manga(id: String, title: String) = MangaEntity(
        id = id, title = title, author = "A", kind = "Manga", status = "Ongoing", synopsis = "",
        chapterCount = 10, rating = 4f, source = "sample", sourceUpdatedAt = 1_800_000_000_000L,
        coverSeed = 1, featuredTag = null, isSample = true, remoteId = null,
        updatedAt = 1_800_000_000_000L, syncState = SyncState.SYNCED
    )
}
