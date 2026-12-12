package com.mangaverse.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.mangaverse.app.ui.components.BrandBackground
import com.mangaverse.app.ui.components.GlowHalo
import com.mangaverse.app.ui.screens.DetailsScreen
import com.mangaverse.app.ui.screens.DiscoverScreen
import com.mangaverse.app.ui.screens.DownloadsScreen
import com.mangaverse.app.ui.screens.HistoryScreen
import com.mangaverse.app.ui.screens.LibraryScreen
import com.mangaverse.app.ui.screens.ProfileScreen
import com.mangaverse.app.ui.screens.ReaderScreen
import com.mangaverse.app.ui.screens.SplashScreen
import com.mangaverse.app.ui.theme.MangaVerseTheme
import com.mangaverse.app.ui.theme.MvColors
import kotlinx.coroutines.delay

@Composable
fun MangaVerseRoot(state: MangaVerseAppState) {
    MangaVerseTheme(mode = state.themeMode) {
        var showSplash by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            delay(1500)
            showSplash = false
        }

        Crossfade(targetState = showSplash, animationSpec = tween(400), label = "splash") { splash ->
            if (splash) {
                SplashScreen()
            } else {
                Column(Modifier.fillMaxSize()) {
                if (com.mangaverse.app.BuildConfig.MV_GATE_TEST) {
                    // Only the labelled gate-test build shows this, so it cannot be mistaken for
                    // the real app.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            // Below the status bar: without this the banner renders under the clock and
                            // the battery, which is exactly what the owner saw on his phone.
                            .statusBarsPadding()
                            .background(MvColors.Danger)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            "TEST BUILD · MangaDex reading is temporarily enabled for testing only",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
                val openTitleId = state.openTitleId
                // One saved-state slot per destination. A tab leaves composition when another is picked,
                // but its scroll positions, search text, shelf and sort come back with it, and nothing it
                // already loaded is thrown away or fetched again.
                val tabState = rememberSaveableStateHolder()
                // The reader sits above everything: no bottom bar, and back closes it (which also
                // clears the page cache).
                if (state.reader != null) {
                    BackHandler(enabled = true) { state.closeReader() }
                    Box(Modifier.fillMaxSize()) { ReaderScreen(state = state) }
                    return@Crossfade
                }
                BackHandler(enabled = openTitleId != null) { state.closeTitle() }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (openTitleId == null) {
                            MvBottomBar(current = state.tab, onSelect = { state.tab = it })
                        }
                    }
                ) { innerPadding ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        BrandBackground {
                            Crossfade(
                                targetState = openTitleId ?: state.tab.name,
                                label = "screen"
                            ) { target ->
                                // Read the destination from the crossfade target, not from state.tab, so the
                                // outgoing half of the animation still draws the screen it belongs to.
                                val destination = Destination.entries.firstOrNull { it.name == target }
                                if (destination != null) {
                                    tabState.SaveableStateProvider(destination.name) {
                                        when (destination) {
                                            Destination.Discover -> DiscoverScreen(state)
                                            Destination.Library -> LibraryScreen(state)
                                            Destination.Downloads -> DownloadsScreen(state)
                                            Destination.History -> HistoryScreen(state)
                                            Destination.Profile -> ProfileScreen(state)
                                        }
                                    }
                                } else {
                                    val detail = state.openTitleId
                                    if (detail != null) {
                                        // A title's own screen keeps its state the same way, so going back to
                                        // the list and opening the same title again is not a rebuild either.
                                        tabState.SaveableStateProvider("title:$detail") {
                                            DetailsScreen(state = state, titleId = detail)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun MvBottomBar(current: Destination, onSelect: (Destination) -> Unit) {
    Surface(
        color = MvColors.Midnight.copy(alpha = 0.96f),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        border = BorderStroke(1.dp, com.mangaverse.app.ui.components.MvEdgeBrush)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Destination.entries.forEach { destination ->
                val selected = destination == current
                val tint by animateColorAsState(
                    targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "tint"
                )
                // Subtle state change: the selected icon lifts slightly and its pill widens.
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.0f else 0.90f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 620f),
                    label = "iconScale"
                )
                val pillPad by animateDpAsState(
                    targetValue = if (selected) 16.dp else 11.dp,
                    label = "pillPad"
                )
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onSelect(destination) }
                        .testTag("tab-${destination.name}")
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.height(34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            GlowHalo(
                                Modifier.size(56.dp),
                                color = MvColors.Rose,
                                alpha = 0.55f
                            )
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        Brush.horizontalGradient(
                                            listOf(MvColors.Rose, MvColors.RoseDeep)
                                        )
                                    } else {
                                        Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                    }
                                )
                                .border(1.dp, if (selected) MvColors.Gold.copy(alpha = 0.75f) else Color.Transparent, CircleShape)
                                .padding(horizontal = pillPad, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(destination.icon),
                                contentDescription = destination.label,
                                tint = tint,
                                modifier = Modifier
                                    .size(19.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        destination.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MvColors.Gold
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
