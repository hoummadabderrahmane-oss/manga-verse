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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.chapterText
import com.mangaverse.app.data.LibraryEntry
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.data.Shelf
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

private enum class SortMode(val label: String) {
    Recent("Recent"), Title("Title"), Progress("Progress")
}

@Composable
fun LibraryScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    var shelf by rememberSaveable { mutableStateOf(Shelf.Reading) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(SortMode.Recent) }

    val entries: List<LibraryEntry> = remember(shelf, query, sort, state.library.size) {
        state.library
            .filter { it.shelf == shelf }
            .filter { entry ->
                val title = state.title(entry.titleId) ?: return@filter false
                query.isBlank() || title.title.contains(query, ignoreCase = true) ||
                    title.author.contains(query, ignoreCase = true)
            }
            .sortedWith(
                when (sort) {
                    SortMode.Recent -> compareByDescending { it.lastReadLabel }
                    SortMode.Title -> compareBy { state.title(it.titleId)?.title ?: "" }
                    SortMode.Progress -> compareByDescending {
                        if (it.totalChapters == 0) 0f else it.lastChapter.toFloat() / it.totalChapters
                    }
                }
            )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("library-list"),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Library", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "${state.library.size} titles on the shelves",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SampleBadge()
            }
        }

        item {
            LibrarySearch(value = query, onValueChange = { query = it })
            Spacer(Modifier.height(12.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(Shelf.entries.toList()) { item ->
                    val count = state.library.count { it.shelf == item }
                    ChipPill(
                        label = "${item.label} · $count",
                        selected = shelf == item,
                        onClick = { shelf = item }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Sort",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                SortMode.entries.forEach { mode ->
                    ChipPill(
                        label = mode.label,
                        selected = sort == mode,
                        small = true,
                        modifier = Modifier.padding(end = 6.dp),
                        onClick = { sort = mode }
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (entries.isEmpty()) {
            item {
                EmptyState(
                    title = "Nothing on this shelf",
                    body = "Sample shelf \"${shelf.label}\" is empty for this search."
                )
            }
        }

        items(entries, key = { it.titleId }) { entry ->
            val title = state.title(entry.titleId) ?: return@items
            val progress = if (entry.totalChapters == 0) 0f
            else entry.lastChapter.toFloat() / entry.totalChapters
            MangaRow(
                title = title,
                supporting = buildString {
                    append("Ch. " + chapterText(entry.lastChapter) + "/" + entry.totalChapters)
                    append(" · ")
                    append(entry.lastReadLabel)
                    if (entry.downloadedChapters > 0) {
                        append(" · ")
                        append("${entry.downloadedChapters} downloaded")
                    }
                },
                progress = progress,
                modifier = Modifier.padding(horizontal = 14.dp),
                trailing = {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "${(progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MvColors.Gold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Open",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                onClick = { state.openTitle(title.id) }
            )
        }

        item {
            Spacer(Modifier.height(18.dp))
            PhaseNotice(
                text = "Library rows start as sample entries, now stored on this device: your shelf changes are kept. " +
                    "Titles are added to the library automatically once the reader exists (phase 3).",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun LibrarySearch(value: String, onValueChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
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
                    "Filter this shelf",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MvColors.Rose),
                modifier = Modifier.fillMaxWidth().testTag("library-search")
            )
        }
    }
}
