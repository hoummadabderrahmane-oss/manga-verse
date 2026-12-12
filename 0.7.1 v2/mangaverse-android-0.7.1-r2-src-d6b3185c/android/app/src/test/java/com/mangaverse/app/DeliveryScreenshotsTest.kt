package com.mangaverse.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import com.mangaverse.app.data.AppContainer
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.screens.DetailsScreen
import com.mangaverse.app.ui.screens.ReaderScreen
import com.mangaverse.app.ui.theme.MangaVerseTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Screenshots for the delivery.
 *
 * Two of these are the real thing: they run against a live backend on this machine, which in turn
 * calls live MangaDex, so the chapter list is real provider data and the reader refusal is the real
 * gate refusing.
 *
 * The reader layout render is a harness render: the page images are placeholders served locally,
 * because a reading session cannot be started while native reading is gated. It is labelled as such
 * in the file name and in the delivery notes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class DeliveryScreenshotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val outputDir: File = File("build/screenshots").apply { mkdirs() }
    private val backend: String = (System.getProperty("mv.backend") ?: "http://127.0.0.1:8099/").let {
        if (it.endsWith("/")) it else "$it/"
    }

    private lateinit var db: MangaVerseDatabase
    private lateinit var state: MangaVerseAppState
    private var mock: MockWebServer? = null

    @After
    fun tearDown() {
        runCatching { state.close() }
        runCatching { state.closeReader() }
        runCatching { db.close() }
        runCatching { mock?.shutdown() }
    }

    /** These three shots are live; skip them when no backend is running rather than fail the suite. */
    private fun assumeBackend() {
        val reachable = runCatching {
            OkHttpClient().newCall(Request.Builder().url(backend + "health").build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
        org.junit.Assume.assumeTrue("needs the local backend at $backend", reachable)
    }

    private fun shoot(name: String) {
        rule.mainClock.advanceTimeBy(420)
        rule.waitForIdle()
        val view: View = rule.activity.window.decorView
        val width = if (view.width > 0) view.width else 1233
        val height = if (view.height > 0) view.height else 2673
        if (view.width == 0 || view.height == 0) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, width, height)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        FileOutputStream(File(outputDir, "$name.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        println("screenshot: ${File(outputDir, "$name.png").absolutePath}")
    }

    private fun tokensFor(base: String): StoredTokens {
        val body = """{"email":"shot-${System.nanoTime()}@example.com","password":"correct-horse-battery"}"""
        val request = Request.Builder()
            .url(base + "v1/auth/register")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        OkHttpClient().newCall(request).execute().use { response ->
            val json = JsonParser.parseString(response.body!!.string()).asJsonObject
            val tokens = json.getAsJsonObject("tokens")
            return StoredTokens(tokens.get("access_token").asString, tokens.get("refresh_token").asString)
        }
    }

    private fun stateAgainst(base: String, tokens: StoredTokens? = null) = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        val stored = tokens ?: tokensFor(base)
        val container = AppContainer(db, Clock { 1_800_000_000_000L }, MemorySecureStore(stored))
        container.cloud.setInsecureServerAllowed(true) // local mock/backend over plain http
        container.cloud.setBaseUrl(base)
        MangaVerseAppState(container, CoroutineScope(Dispatchers.Unconfined))
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError("timed out waiting for $what")
    }

    /** A live MangaDex title, with its real chapter list loaded. */
    private fun liveTitleWithChapters(): CatalogItem {
        state = stateAgainst(backend)
        state.searchCatalogue("moon")
        awaitUntil("live search") { state.catalogItems.isNotEmpty() || state.catalogError != null }
        assertTrue("live search failed: " + state.catalogError, state.catalogItems.isNotEmpty())
        var chosen: CatalogItem? = null
        for (item in state.catalogItems.take(6)) {
            state.loadChapters(item)
            awaitUntil("chapters for " + item.title) { !state.chaptersLoading }
            if (state.chapters.isNotEmpty()) {
                chosen = item
                break
            }
        }
        assertTrue("no live title returned chapters", chosen != null)
        return chosen!!
    }

    @Test
    fun chaptersListFromLiveMangadex() {
        assumeBackend()
        val item = liveTitleWithChapters()
        assertTrue("expected real chapters", state.chapters.size >= 2)
        assertTrue("expected a scanlation group", state.chapters.any { it.scanlationGroup != null })
        state.openTitle(item.id)
        rule.setContent {
            MangaVerseTheme {
                DetailsScreen(state = state, titleId = item.id)
            }
        }
        awaitUntil("details rendered") { state.chapters.isNotEmpty() }
        // Scroll to the chapter list, which is what this screenshot is for.
        rule.onNodeWithTag("details-list").performScrollToIndex(3)
        rule.waitForIdle()
        shoot("01-chapters-live-mangadex")
    }

    @Test
    fun readerRefusedWhileGated() {
        assumeBackend()
        val item = liveTitleWithChapters()
        val chapter = state.chapters.first { it.readable }
        state.openReader(item, chapter)
        awaitUntil("gate refusal") { !state.readerLoading }
        assertTrue(
            "expected the capability refusal, got: " + state.readerError,
            state.readerError!!.contains("Reading is closed in this build")
        )
        rule.setContent { MangaVerseTheme { ReaderScreen(state = state) } }
        shoot("02-reader-gated-refusal")
    }

    @Test
    fun readerRefusesARemovedChapter() {
        assumeBackend()
        val item = liveTitleWithChapters()
        val chapter = state.chapters.first { it.readable }
        // A real removal request, filed through the real admin path on this machine.
        val admin = OkHttpClient()
        val removalBody = """{"provider":"mangadex","chapter_id":"${chapter.chapterId}",
            "reason":"screenshot check: group asked for removal","requested_by":"Princess Alliance",
            "source_reference":"delivery screenshot run"}"""
        val create = Request.Builder().url(backend + "v1/compliance/removals")
            .header("X-Admin-Key", "screenshot-admin-key")
            .post(removalBody.toRequestBody("application/json".toMediaType())).build()
        var removalId = ""
        admin.newCall(create).execute().use { response ->
            assertTrue("removal was not recorded: " + response.code, response.isSuccessful)
            removalId = JsonParser.parseString(response.body!!.string()).asJsonObject.get("id").asString
        }
        try {
            state.openReader(item, chapter)
            awaitUntil("removal refusal") { !state.readerLoading }
            assertTrue(
                "expected the removal refusal, got: " + state.readerError,
                state.readerError!!.contains("removed at the scanlation group's request")
            )
            rule.setContent { MangaVerseTheme { ReaderScreen(state = state) } }
            shoot("03-reader-removal-refusal")
        } finally {
            val revoke = Request.Builder().url(backend + "v1/compliance/removals/$removalId/revoke")
                .header("X-Admin-Key", "screenshot-admin-key")
                .post("""{"reason":"screenshot run finished"}""".toRequestBody("application/json".toMediaType()))
                .build()
            admin.newCall(revoke).execute().close()
        }
    }

    @Test
    fun readerLayoutHarnessRender() {
        // A harness: the gateway is a local mock with captured-shape data, and the page images are
        // generated placeholders. This shows the reader's layout, attribution footer and page column;
        // it is not a live reading session, and it is labelled that way in the delivery.
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("/status") -> MockResponse().setBody(
                        """{"provider":"mangadex","chapter_id":"ch-1","removed":false,
                            "reason":null,"requested_by":null,"scanlation_group":"Princess Alliance",
                            "readable":true}""").setResponseCode(200)
                    path.contains("/pages") -> MockResponse().setBody(
                        """{"provider":"mangadex","chapter_id":"ch-1","quality":"data-saver",
                            "base_url":"${server.url("/")}pages",
                            "pages":["${server.url("/")}page/1.png","${server.url("/")}page/2.png",
                                      "${server.url("/")}page/3.png"],
                            "issued_at":"2026-12-11T00:00:00Z","expires_in_seconds":900,
                            "attribution":"Metadata from MangaDex",
                            "conditions":["the page cache must be bounded"]}""").setResponseCode(200)
                    path.startsWith("/page/") -> MockResponse().setBody(pagePng()).setResponseCode(200)
                        .setHeader("Content-Type", "image/png")
                    path.contains("/chapters") -> MockResponse().setBody(
                        """{"provider":"mangadex","provider_name":"MangaDex",
                            "attribution":"Metadata from MangaDex",
                            "conditions":["credit MangaDex","credit the scanlation group for every chapter"],
                            "items":[{"provider":"mangadex","chapter_id":"ch-1","number":1.0,
                              "number_label":"1","language":"en","pages":3,
                              "scanlation_group":"Princess Alliance","readable":true}],
                            "total":1,"limit":100,"offset":0,"has_more":false,"removed":0}""").setResponseCode(200)
                    path.startsWith("/v1/catalog/search") -> MockResponse().setBody(
                        """{"items":[{"id":"mangadex:abc","title":"Ashfall Lantern","authors":["Ito Renji"],
                          "genres":["Romance"],"kind":"Manhwa","status":"Ongoing","year":2021,"rating":8.1,
                          "chapter_count":1,"source_url":"https://mangadex.org/title/abc",
                          "sources":[{"provider":"mangadex","provider_id":"abc",
                            "source_url":"https://mangadex.org/title/abc","attribution":"Metadata from MangaDex"}],
                          "attribution":"Metadata from MangaDex"}],
                          "total":1,"limit":30,"offset":0,"sort":"relevance","query":"ashfall",
                          "sources":[{"provider":"mangadex","name":"MangaDex","enabled":true,"status":"ok",
                            "attribution":"Metadata from MangaDex","reviewed_on":"2026-12-11"}],
                          "cached":false,"degraded":false}""").setResponseCode(200)
                    else -> MockResponse().setBody("{}").setResponseCode(200)
                }
            }
        }
        server.start()
        mock = server
        state = stateAgainst(server.url("/").toString(), StoredTokens("access-1", "refresh-1"))
        state.searchCatalogue("ashfall")
        awaitUntil("mock search") { state.catalogItems.isNotEmpty() }
        val item = state.catalogueItem("mangadex:abc")!!
        state.loadChapters(item)
        awaitUntil("mock chapters") { state.chapters.isNotEmpty() && !state.chaptersLoading }
        state.openReader(item, state.chapters.first())
        awaitUntil("mock pages") { state.readerPageUrls.isNotEmpty() && !state.readerLoading }
        rule.setContent { MangaVerseTheme { ReaderScreen(state = state) } }
        Thread.sleep(1500) // let the placeholder images decode
        shoot("04-reader-layout-harness-render")
    }

    private fun pagePng(): okio.Buffer {
        val bitmap = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.parseColor("#1D0A15"))
        val paint = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#D9A83F") }
        canvas.drawRect(40f, 40f, 560f, 860f, paint)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        return okio.Buffer().write(out.toByteArray())
    }
}
