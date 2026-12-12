package com.mangaverse.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mangaverse.app.data.AppContainer
import com.mangaverse.app.data.db.MangaVerseDatabase
import com.mangaverse.app.data.remote.MemorySecureStore
import com.mangaverse.app.data.remote.StoredTokens
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.data.repo.Clock
import com.mangaverse.app.ui.Destination
import com.mangaverse.app.ui.DiscoverMode
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.screens.BrowserNavigation
import com.mangaverse.app.ui.screens.CatalogueDetailsScreen
import com.mangaverse.app.ui.screens.classifyNavigation
import com.mangaverse.app.ui.screens.normaliseAddress
import com.mangaverse.app.ui.theme.MangaVerseTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The Browse switch inside Discover.
 *
 * The owner asked for a browser he can use from inside the app, and rejected a sixth tab. These tests hold
 * two things: that the browser is reachable and hands over the right address, and that it stays a general
 * web browser rather than quietly becoming a provider capability or a second reading surface.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BrowserModeTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: MangaVerseDatabase
    private lateinit var state: MangaVerseAppState

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, MangaVerseDatabase::class.java).allowMainThreadQueries().build()
        val container = AppContainer(db, Clock { 1_800_000_000_000L },
            MemorySecureStore(StoredTokens("access-1", "refresh-1")))
        state = MangaVerseAppState(container, CoroutineScope(Dispatchers.Unconfined))
    }

    @After
    fun tearDown() {
        runCatching { state.close() }
        db.close()
    }

    private fun item() = CatalogItem(
        id = "mangadex:abc",
        title = "Ashfall Lantern",
        authorLine = "Ito Renji",
        kind = "Manhwa",
        status = "Ongoing",
        genres = listOf("Romance"),
        synopsis = "A lantern keeper.",
        chapterCount = 84,
        rating = 8.1f,
        year = 2021,
        coverUrl = null,
        sourceUrl = "https://mangadex.org/title/abc",
        attribution = "Metadata from MangaDex",
        providers = listOf("MangaDex")
    )

    @Test
    fun theBottomBarStillHasExactlyFiveTabsAndNoBrowserTab() {
        assertEquals(
            listOf("Discover", "Library", "Downloads", "History", "Profile"),
            Destination.entries.map { it.label }
        )
        assertFalse("the browser must not be a destination", Destination.entries.any { it.name == "Browser" })
    }

    @Test
    fun openInBrowserSwitchesDiscoverToTheBrowserWithTheRightAddress() {
        state.tab = Destination.Profile
        state.openInBrowser("https://mangadex.org/title/abc")

        assertEquals(DiscoverMode.Browser, state.discoverMode)
        assertEquals("the browser lives in Discover", Destination.Discover, state.tab)
        assertEquals("https://mangadex.org/title/abc", state.browserUrl)
        assertTrue("a fresh page starts loading", state.browserLoading)

        state.showCatalogue()
        assertEquals(DiscoverMode.Catalogue, state.discoverMode)
        assertEquals("the address is kept for the next visit", "https://mangadex.org/title/abc", state.browserUrl)
    }

    @Test
    fun anAddressWithoutASchemeIsTreatedAsHttps() {
        assertEquals("https://mangadex.org", normaliseAddress("mangadex.org"))
        assertEquals("https://mangadex.org/x", normaliseAddress("  https://mangadex.org/x "))
        assertEquals(null, normaliseAddress("   "))
        assertTrue(normaliseAddress("manga verse")!!.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun theDetailsScreenOffersOpenOnSourceSite() {
        rule.setContent { MangaVerseTheme { CatalogueDetailsScreen(state, item()) } }
        rule.onNodeWithTag("details-open-on-source").assertIsDisplayed()
    }

    @Test
    fun theBrowserIsNotWiredToTheComplianceGateOrAProvider() {
        // Source-level pin. If someone later turns this into a provider capability, or starts scraping or
        // injecting script into the pages, this test fails and the change has to be argued in the open.
        val browser = File("src/main/java/com/mangaverse/app/ui/screens/BrowserScreen.kt").readText()
        val appState = File("src/main/java/com/mangaverse/app/ui/AppState.kt").readText()

        for (forbidden in listOf("evaluateJavascript", "addJavascriptInterface", "loadDataWithBaseURL",
            "CookieManager", "catalogGateway", "chapterStatus", "removalGate", "ProviderCapabilityDenied")) {
            assertFalse("BrowserScreen must not use $forbidden", browser.contains(forbidden))
        }
        assertTrue(
            "the file must keep saying it is not a provider capability",
            browser.contains("NOT A PROVIDER CAPABILITY")
        )
        val openInBrowser = appState.substringAfter("fun openInBrowser(", "").substringBefore("\n    }")
        assertFalse("openInBrowser must not consult the gateway", openInBrowser.contains("catalogGateway"))
        assertFalse("openInBrowser must not consult the capability record", openInBrowser.contains("capabilit"))
        assertTrue("the browser is platform webkit only", browser.contains("android.webkit.WebView"))
    }

    @Test
    fun reloadAsksTheBrowserToReloadAndClearsAnError() {
        state.openInBrowser("https://mangadex.org/")
        val before = state.browserReloadToken
        state.onBrowserError("net::ERR_NAME_NOT_RESOLVED (-105)")
        assertEquals("an error is shown", "net::ERR_NAME_NOT_RESOLVED (-105)", state.browserError)
        assertFalse("a failed page is not loading", state.browserLoading)

        state.reloadBrowser()
        assertEquals("reload bumps the token the screen watches", before + 1, state.browserReloadToken)
        assertEquals("reload clears the error", null, state.browserError)
        assertTrue("reload shows progress again", state.browserLoading)
    }

    @Test
    fun aNewAddressClearsThePreviousError() {
        state.onBrowserError("boom")
        state.openInBrowser("https://example.org/")
        assertEquals(null, state.browserError)
        assertEquals("https://example.org/", state.browserUrl)
    }

    @Test
    fun linksAreClassifiedSoNothingFallsThrough() {
        assertEquals(BrowserNavigation.Load, classifyNavigation("https://mangadex.org/title/abc"))
        assertEquals(BrowserNavigation.Load, classifyNavigation("http://example.org/"))
        for (url in listOf("mailto:someone@example.com", "tel:+212600000000", "sms:+212600000000",
            "intent://scan/#Intent;scheme=zxing;end", "market://details?id=com.example")) {
            assertEquals("$url must go to another app", BrowserNavigation.ExternalApp, classifyNavigation(url))
        }
        for (url in listOf("javascript:alert(1)", "file:///etc/passwd", "content://media/1", "data:text/html,x")) {
            assertEquals("$url must be refused", BrowserNavigation.Unsupported, classifyNavigation(url))
        }
    }

    @Test
    fun aTitleWithNoSourceUrlShowsUnavailableInsteadOfAnInventedPage() {
        val noSource = item().copy(sourceUrl = "")
        rule.setContent { MangaVerseTheme { CatalogueDetailsScreen(state, noSource) } }
        rule.onNodeWithTag("details-source-unavailable").assertIsDisplayed()
    }

    @Test
    fun webViewHardeningIsPinned() {
        // The settings that keep a general browser from reaching the device, or from silently downgrading to
        // http. If one is removed, this fails and the removal has to be argued.
        val browser = File("src/main/java/com/mangaverse/app/ui/screens/BrowserScreen.kt").readText()
        for (required in listOf(
            "allowFileAccess = false",
            "allowContentAccess = false",
            "allowFileAccessFromFileURLs = false",
            "allowUniversalAccessFromFileURLs = false",
            "MIXED_CONTENT_NEVER_ALLOW",
            "setSafeBrowsingEnabled(true)"
        )) {
            assertTrue("BrowserScreen must keep $required", browser.contains(required))
        }
        // JavaScript and DOM storage stay on: that is what a browser is, and removing them would break most
        // of the web rather than harden anything.
        assertTrue(browser.contains("settings.javaScriptEnabled = true"))
        assertTrue(browser.contains("settings.domStorageEnabled = true"))
        // Our own network security config must not be switched to https-only: the LAN backend is plain http.
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("cleartext must stay allowed for the LAN backend",
            manifest.contains("cleartextTrafficPermitted=\"false\""))
    }
}
