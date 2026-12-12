package com.mangaverse.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.chapterText
import com.mangaverse.app.data.HistoryEntry
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

@Composable
fun HistoryScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    val entries = state.history
    val latest = entries.firstOrNull()

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("history-list"),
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
                    Text("History", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        entries.size.toString() + " titles read recently",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SampleBadge()
            }
        }

        if (latest != null) {
            item {
                SectionHeader(
                    title = "Pick up where you left off",
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Spacer(Modifier.height(10.dp))
                ContinueCard(entry = latest, state = state)
                Spacer(Modifier.height(22.dp))
            }
        }

        item {
            SectionHeader(
                title = "Recently read",
                actionLabel = if (entries.isEmpty()) null else "Clear",
                onAction = { state.clearHistory() },
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(8.dp))
        }

        if (entries.isEmpty()) {
            item { EmptyState("No history yet", "History was cleared. New reading shows up here once the reader exists (phase 3).") }
        }

        items(entries.size) { index ->
            val entry = entries[index]
            val title = state.title(entry.titleId) ?: return@items
            val progress = entry.page.toFloat() / entry.totalPages.toFloat()
            MangaRow(
                title = title,
                supporting = "Ch. " + chapterText(entry.chapter) + " · page " + entry.page + "/" + entry.totalPages +
                    " · " + entry.readAtLabel,
                progress = progress,
                modifier = Modifier.padding(horizontal = 14.dp),
                trailing = {
                    MvActionChip(label = "Continue") { state.openTitle(title.id) }
                },
                onClick = { state.openTitle(title.id) }
            )
        }

        item {
            Spacer(Modifier.height(18.dp))
            PhaseNotice(
                text = "History rows are sample entries. Real progress tracking starts in phase 2 and the reader " +
                    "in phase 3 writes the page you stopped on.",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun ContinueCard(entry: HistoryEntry, state: MangaVerseAppState) {
    val title = state.title(entry.titleId) ?: return
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(MvColors.RoseDeep.copy(alpha = 0.55f), MvColors.RoseBright.copy(alpha = 0.28f))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .clickable { state.openTitle(title.id) }
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                title = title,
                showMonogram = false,
                corner = 16.dp,
                modifier = Modifier
                    .width(72.dp)
                    .height(100.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Chapter " + chapterText(entry.chapter) + " · page " + entry.page + " of " + entry.totalPages,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f)
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "Continue reading",
                        style = MaterialTheme.typography.labelMedium,
                        color = MvColors.Midnight
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Reader opens in phase 3",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
    }
}
