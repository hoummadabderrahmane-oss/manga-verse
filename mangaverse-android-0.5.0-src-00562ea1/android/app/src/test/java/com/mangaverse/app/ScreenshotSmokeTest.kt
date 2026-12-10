package com.mangaverse.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.ui.components.BrandBackground
import com.mangaverse.app.ui.components.MangaCard
import com.mangaverse.app.ui.theme.MangaVerseTheme
import com.mangaverse.app.ui.theme.ThemeMode
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.performClick
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.MangaVerseRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real app on the JVM and writes PNGs to build/screenshots.
 * The clock is driven by hand so the splash and the petal animation cannot block the test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotSmokeTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val outputDir: File = File("build/screenshots").apply { mkdirs() }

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
        FileOutputStream(File(outputDir, name + ".png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun captureLogoScales() {
        rule.mainClock.autoAdvance = false
        rule.activity.setContent {
            MangaVerseTheme(mode = ThemeMode.Dark) {
                BrandBackground(withPetals = false) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Image(
                            painterResource(R.drawable.ic_logo_mark),
                            contentDescription = null,
                            modifier = Modifier.size(40.dp)
                        )
                        Image(
                            painterResource(R.drawable.ic_logo_mark),
                            contentDescription = null,
                            modifier = Modifier.size(96.dp)
                        )
                        Image(
                            painterResource(R.drawable.ic_logo_mark),
                            contentDescription = null,
                            modifier = Modifier.size(400.dp)
                        )
                    }
                }
            }
        }
        shoot("08-logo-scales")
    }

    @Test
    fun captureCoverSizes() {
        rule.mainClock.autoAdvance = false
        rule.activity.setContent {
            MangaVerseTheme(mode = ThemeMode.Dark) {
                BrandBackground(withPetals = false) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Text(
                            "Shelf cards - caption width",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MangaCard(title = SampleData.titles[0], width = 104.dp, onClick = {})
                            MangaCard(title = SampleData.titles[6], width = 118.dp, onClick = {})
                            MangaCard(title = SampleData.titles[15], width = 126.dp, onClick = {})
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MangaCard(title = SampleData.titles[3], width = 150.dp, onClick = {})
                            MangaCard(title = SampleData.titles[9], width = 196.dp, onClick = {})
                        }
                    }
                }
            }
        }
        shoot("09-covers")


    }


    @Test
    fun captureGrid() {
        rule.mainClock.autoAdvance = false
        rule.activity.setContent {
            MangaVerseTheme(mode = ThemeMode.Dark) {
                BrandBackground(withPetals = false) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Text(
                            "New releases grid",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        SampleData.titles.take(6).chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { t ->
                                    Box(Modifier.weight(1f)) {
                                        MangaCard(
                                            title = t,
                                            modifier = Modifier.fillMaxWidth(),
                                            width = null,
                                            onClick = {}
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        shoot("10-grid")
    }

    @Test
    fun captureEveryScreen() {
        rule.mainClock.autoAdvance = false
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
            com.mangaverse.app.data.db.MangaVerseDatabase::class.java
        ).build()
        val container = com.mangaverse.app.data.AppContainer(db)
        // The app itself seeds nothing. This test seeds the labelled sample rows into its own
        // in-memory database so the library, history and details screens have something to render.
        kotlinx.coroutines.runBlocking { container.seeder.seedIfNeeded() }
        val state = MangaVerseAppState(container, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        val deadline = System.currentTimeMillis() + 15000
        while (System.currentTimeMillis() < deadline && !(state.loaded && state.library.isNotEmpty() && state.history.isNotEmpty() && state.downloads.isNotEmpty())) Thread.sleep(50)
        check(state.library.isNotEmpty()) { "database did not load" }
        rule.activity.setContent { MangaVerseRoot(state) }

        shoot("00-splash")
        rule.mainClock.advanceTimeBy(2000)
        // Discover is the catalogue now: with no backend reachable in this test, this is the real
        // "catalogue unavailable" state a user sees before they start the server.
        shoot("01-discover")

        // The backend is not running in this test, so the catalogue call fails; wait for that and
        // capture the error state the user sees when the PC server is off.
        val errorDeadline = System.currentTimeMillis() + 25000
        while (System.currentTimeMillis() < errorDeadline && (state.catalogError == null || state.catalogLoading)) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(50)
        }
        rule.mainClock.advanceTimeBy(800)
        shoot("01b-discover-error")

        rule.onNodeWithContentDescription("Library").performClick()
        shoot("02-library")

        rule.onNodeWithContentDescription("Downloads").performClick()
        shoot("03-downloads")

        rule.onNodeWithContentDescription("History").performClick()
        shoot("04-history")

        rule.onNodeWithContentDescription("Profile").performClick()
        shoot("05-profile")

        rule.onNodeWithContentDescription("Discover").performClick()
        rule.runOnIdle { state.openTitle("t01") }
        shoot("06-details")

        rule.runOnIdle {
            state.closeTitle()
            state.themeMode = com.mangaverse.app.ui.theme.ThemeMode.Light
        }
        shoot("07-discover-light")
    }
}
