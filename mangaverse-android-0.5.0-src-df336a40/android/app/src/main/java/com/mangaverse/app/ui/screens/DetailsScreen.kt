package com.mangaverse.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.MangaTitle
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

@Composable
fun DetailsScreen(state: MangaVerseAppState, titleId: String, modifier: Modifier = Modifier) {
    val catalogueItem = state.catalogueItem(titleId)
    if (catalogueItem != null) {
        CatalogueDetailsScreen(state, catalogueItem, modifier)
        return
    }
    val title = state.title(titleId) ?: return
    val entry = state.entryFor(titleId)
    var notice by remember(titleId) { mutableStateOf<String?>(null) }
    val chapters by remember(titleId) { state.chapters(titleId) }.collectAsState(initial = emptyList())

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item { DetailsHero(title = title, onBack = { state.closeTitle() }) }

        item {
            MvPanel(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .offset(y = (-30).dp),
                glow = true
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                title.author,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                title.chapterCount.toString() + " chapters · updated " + title.updatedLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RatingStars(title.rating)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                String.format("%.1f", title.rating),
                                style = MaterialTheme.typography.labelMedium,
                                color = MvColors.Warning
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MvPrimaryButton(
                            label = if (entry != null && entry.lastChapter > 0) {
                                "Continue ch. " + entry.lastChapter
                            } else {
                                "Read chapter 1"
                            },
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                            onClick = {
                                notice = "The reader is not built yet (phase 3). Nothing was opened."
                            }
                        )
                        MvGhostButton(
                            label = if (entry == null) "Add to library" else "In library",
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                            onClick = {
                                if (entry == null) {
                                    state.addToLibrary(titleId)
                                    notice = "Added to your library on the Plan to read shelf. Saved on this device."
                                } else {
                                    state.removeFromLibrary(titleId)
                                    notice = "Removed from your library. Saved on this device."
                                }
                            }
                        )
                    }
                    if (notice != null) {
                        Spacer(Modifier.height(10.dp))
                        PhaseNotice(text = notice!!)
                    }
                }
            }
            Spacer(Modifier.height(0.dp))
        }

        if (entry != null) {
            item {
                Text(
                    "Shelf",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 22.dp, end = 20.dp, top = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(Shelf.entries.toList()) { shelf ->
                        ChipPill(
                            label = shelf.label,
                            selected = entry.shelf == shelf,
                            onClick = { state.setShelf(titleId, shelf) }
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }

        item {
            MvPanel(Modifier.padding(horizontal = 20.dp)) {
                Column {
                    Text(
                        "Synopsis",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        title.synopsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(title.genres) { genre ->
                            TagPill(genre, color = MvColors.Gold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        item {
            SectionHeader(
                title = "Chapters",
                subtitle = "Latest first · sample list",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(10.dp))
            PhaseNotice(
                text = "Chapter rows are invented. The catalogue connects to providers for metadata only, so " +
                    "no chapter can be opened or downloaded and nothing here is fetched.",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(10.dp))
        }

        items(chapters) { chapter ->
            ChapterRow(
                chapter = chapter,
                onClick = {
                    notice = "Chapter " + chapter + " is a sample row. There is no content behind it yet."
                }
            )
        }
    }
}

@Composable
private fun DetailsHero(title: MangaTitle, onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(370.dp)
    ) {
        ArtCanvas(
            seed = title.coverSeed,
            modifier = Modifier.fillMaxSize(),
            intensity = 1.3f,
            paletteOverride = heroPaletteFor(title.coverSeed)
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.35f),
                            Color.Transparent,
                            MvColors.Midnight.copy(alpha = 0.85f)
                        ),
                        startY = 0f
                    )
                )
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Spacer(Modifier.weight(1f))
            SampleBadge()
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 22.dp, end = 22.dp, bottom = 52.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TagPill(title.kind.label, color = Color.White)
                TagPill(title.status.label, color = MvColors.RoseSoft)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                title.title,
                style = MaterialTheme.typography.displayMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                title.genres.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

@Composable
private fun ChapterRow(chapter: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, MvColors.GlassEdgeSoft, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Chapter " + chapter,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        TagPill("sample", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


/**
 * Detail for a real provider title. Everything shown comes from the backend gateway, including the
 * attribution, and the sources listed are only the ones the backend says are enabled. The link out
 * is shown as text: this screen does not open a provider's reader, because phase 4 is metadata only.
 */
@Composable
private fun CatalogueDetailsScreen(state: MangaVerseAppState, item: CatalogItem, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 20.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .clickable { state.closeTitle() }
                        .padding(8.dp)
                ) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "Back to Discover",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                CatalogCover(item, modifier = Modifier.size(width = 118.dp, height = 170.dp), corner = 20.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        listOfNotNull(
                            item.kind.takeIf { it != "Unknown" },
                            item.status.takeIf { it != "Unknown" },
                            item.year?.toString()
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.authorLine.isNotBlank()) {
                        Text(
                            item.authorLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.rating > 0f) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RatingStars(item.rating)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                String.format("%.1f", item.rating),
                                style = MaterialTheme.typography.labelMedium,
                                color = MvColors.Gold
                            )
                        }
                    }
                }
            }
        }

        if (item.genres.isNotEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(item.genres) { genre -> TagPill(text = genre) }
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        item {
            MvPanel(Modifier.padding(horizontal = 20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("About", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        item.synopsis.ifBlank { "No description supplied by the source." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        item {
            MvPanel(Modifier.padding(horizontal = 20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sources", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        item.attribution.ifBlank { "Metadata from the sources listed below." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    item.providers.forEach { provider ->
                        Text(
                            "· " + provider.replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (item.sourceUrl.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            item.sourceUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MvColors.Gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Manga Verse shows metadata only. Chapters, pages and reading stay on the source's own site.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
