package com.mangaverse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.app.R
import com.mangaverse.app.ui.DiscoverMode
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

/**
 * Discover, phase 4: real provider metadata through the backend gateway.
 *
 * Everything on this screen comes from the backend (MangaDex and MangaUpdates today). The screen
 * never calls a provider itself, never shows a disabled provider as a source, and shows the
 * attribution text the backend supplied. With no connection it shows the last saved results and says
 * so, instead of pretending to be live.
 */
private val KINDS = listOf("All", "Manga", "Manhwa", "Manhua", "Webtoon")

@Composable
fun DiscoverScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (state.catalogItems.isEmpty() && !state.catalogLoading) state.refreshCatalogue()
    }

    val items = state.catalogItems

    Column(modifier.fillMaxSize()) {
        // Discover has two halves: the catalogue, and a plain web browser. The switch lives here rather than
        // in the bottom bar, which stays at the five tabs the owner froze.
        DiscoverModeSwitch(
            browser = state.discoverMode == DiscoverMode.Browser,
            onCatalogue = { state.showCatalogue() },
            onBrowser = { state.openInBrowser(state.browserUrl.ifBlank { "https://mangadex.org/" }) }
        )
        if (state.discoverMode == DiscoverMode.Browser) {
            BrowserScreen(state, Modifier.weight(1f))
            return@Column
        }
        CatalogueHalf(state, items, query) { query = it }
    }
}

@Composable
private fun CatalogueHalf(
    state: MangaVerseAppState,
    items: List<com.mangaverse.app.data.repo.CatalogItem>,
    query: String,
    onQueryChange: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("discover-list"),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item { GreetingHeader(state) }

        item {
            SearchField(
                value = query,
                onValueChange = {
                    onQueryChange(it)
                    state.searchCatalogue(it, state.catalogKind)
                },
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(12.dp))
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(KINDS) { label ->
                    ChipPill(
                        label = label,
                        selected = state.catalogKind == label,
                        onClick = {
                            state.setCatalogueKind(label)
                            if (state.catalogItems.isEmpty()) state.retryCatalogue()
                        }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (state.catalogOffline) {
            item {
                NoticeCard(
                    title = "Showing saved results",
                    body = "The backend could not be reached, so these titles come from the last saved search."
                )
            }
        }

        when {
            state.catalogLoading && items.isEmpty() -> item { LoadingCard() }

            state.catalogError != null && items.isEmpty() -> item {
                NoticeCard(
                    title = "Could not load the catalogue",
                    body = state.catalogError.orEmpty(),
                    actionLabel = "Retry",
                    onAction = { state.retryCatalogue() }
                )
            }

            items.isEmpty() -> item {
                NoticeCard(
                    title = "Nothing here yet",
                    body = "No titles matched. Try a different search or filter.",
                    actionLabel = "Retry",
                    onAction = { state.retryCatalogue() }
                )
            }

            else -> {
                item {
                    SectionHeader(
                        title = "Discover",
                        subtitle = state.catalogueAttribution.ifBlank { null },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("catalog-cards")
                    ) {
                        items(items.take(12), key = { "card-" + it.id }) { item ->
                            CatalogCard(item = item, onClick = { state.openTitle(item.id) })
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                }

                item {
                    SectionHeader(
                        title = "All results",
                        subtitle = items.size.toString() + " titles",
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                }

                items(items, key = { "row-" + it.id }) { item ->
                    CatalogRow(
                        item = item,
                        modifier = Modifier.padding(horizontal = 14.dp),
                        onClick = { state.openTitle(item.id) }
                    )
                }

                item {
                    Spacer(Modifier.height(16.dp))
                    CatalogueFooter(state)
                }
            }
        }
    }
}

@Composable
private fun GreetingHeader(state: MangaVerseAppState) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(R.drawable.ic_logo_mark),
                contentDescription = "Manga Verse",
                modifier = Modifier.size(60.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        pushStyle(androidx.compose.ui.text.SpanStyle(brush = Brush.horizontalGradient(listOf(Color(0xFFFFF1E8), Color(0xFFF6D3C8)))))
                        append("Manga")
                        pop()
                        pushStyle(androidx.compose.ui.text.SpanStyle(brush = Brush.horizontalGradient(listOf(MvColors.RoseSoft, MvColors.Rose))))
                        append(" Verse")
                        pop()
                    },
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp, lineHeight = 30.sp)
                )
                Text(
                    "Explore new worlds tonight",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.catalogSources.isNotEmpty()) {
                TagPill(text = state.catalogSources.size.toString() + " sources")
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MvColors.GlassTop)
            .border(1.dp, MvEdgeBrush, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    "Search manga, manhwa, manhua...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MvColors.Rose),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().testTag("catalog-search")
            )
        }
        if (value.isEmpty()) SakuraIcon(size = 20.dp)
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable { onValueChange("") }
                    .padding(4.dp)
            ) {
                Text("Clear", style = MaterialTheme.typography.labelSmall, color = MvColors.Gold)
            }
        }
    }
}

@Composable
private fun LoadingCard() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp,
            color = MvColors.Gold
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "Fetching titles from the sources...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NoticeCard(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    MvPanel(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                MvGhostButton(label = actionLabel, onClick = onAction, modifier = Modifier.testTag("catalog-retry"))
            }
        }
    }
}

@Composable
private fun CatalogueFooter(state: MangaVerseAppState) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            state.catalogueAttribution.ifBlank { "Metadata from the sources the backend enables." },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Cover images load from each source's own servers and are not copied or re-hosted by Manga Verse.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.catalogDegraded) {
            Text(
                "One source did not answer, so results may be incomplete.",
                style = MaterialTheme.typography.bodySmall,
                color = MvColors.Gold
            )
        }
    }
}

/** Catalogue / Browser switch. Two halves of Discover, not two destinations. */
@Composable
private fun DiscoverModeSwitch(browser: Boolean, onCatalogue: () -> Unit, onBrowser: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, MvColors.GlassEdgeSoft, RoundedCornerShape(16.dp))
            .padding(4.dp)
    ) {
        ModeChip("Catalogue", !browser, "discover-mode-catalogue", onCatalogue, Modifier.weight(1f))
        ModeChip("Browser", browser, "discover-mode-browser", onBrowser, Modifier.weight(1f))
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MvColors.Gold.copy(alpha = 0.18f) else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 10.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MvColors.Gold else MvColors.TextMuted
        )
    }
}
