package com.mangaverse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.repo.ReaderPageCache
import com.mangaverse.app.data.repo.ReaderPageLoader
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.MvPrimaryButton
import com.mangaverse.app.ui.theme.MvColors
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The native MangaDex reader.
 *
 * Reading is continuous vertical scrolling, which is how manhwa is read: one column of pages, the
 * next one already loaded as you reach it. Page images come from MangaDex's own host with the URL it
 * issued, are held in a bounded in-memory cache, and are dropped when the reader closes (see
 * ReaderPageCache for the six conditions that keeps). Nothing is written to the device, so there is
 * no offline reading: with no connection this screen says so instead of showing a saved copy.
 */
@Composable
fun ReaderScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    val request = state.reader ?: return
    val pages = state.readerPageUrls
    val listState = rememberLazyListState()

    // Closing the reader drops every cached page, whichever way the screen is left.
    DisposableEffect(request.chapterId) {
        onDispose { state.closeReader() }
    }

    // Reading progress: the page in view is saved as the reader scrolls, so reopening lands here.
    LaunchedEffect(request.chapterId, pages.size) {
        if (pages.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index -> state.saveReaderProgress(index) }
    }

    Box(modifier.fillMaxSize().background(MvColors.Midnight)) {
        when {
            state.readerLoading -> ReaderMessage("Loading pages from MangaDex...", showSpinner = true)
            state.readerError != null -> ReaderError(state.readerError!!, onRetry = { state.reloadReaderPages() })
            pages.isEmpty() -> ReaderMessage("MangaDex did not return any pages for this chapter.")
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                item { Spacer(Modifier.height(64.dp)) }
                itemsIndexed(pages) { index, url ->
                    ReaderPage(url = url, index = index, total = pages.size)
                }
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "End of chapter " + request.chapterLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Pages from MangaDex · " + request.attribution.ifBlank { "credit MangaDex" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MvColors.TextMuted
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Scanlation: " + (request.scanlationGroup ?: "not stated"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MvColors.Gold
                        )
                        Spacer(Modifier.height(16.dp))
                        MvPrimaryButton(label = "Close reader", onClick = { state.closeReader() })
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }

        // Top bar: back, chapter, and the group that released it.
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable { state.closeReader() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Close reader", tint = Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    request.titleName + " · Chapter " + request.chapterLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    // Never invent a group name: unknown is stated as unknown.
                    "Scanlation: " + (request.scanlationGroup ?: "not stated") +
                        " · " + ReaderPageCache.heldPages + "/" + ReaderPageCache.limit + " pages cached",
                    style = MaterialTheme.typography.labelSmall,
                    color = MvColors.Gold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (pages.isNotEmpty()) {
                val position by remember {
                    derivedStateOf { listState.firstVisibleItemIndex + 1 }
                }
                Text(
                    position.toString() + " / " + pages.size,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun ReaderPage(url: String, index: Int, total: Int) {
    var image by remember(url) { mutableStateOf(ReaderPageCache.get(url)) }
    var failed by remember(url) { mutableStateOf(false) }
    // The session this page belongs to. If it ends (removal, failed check, close) the bytes are refused
    // both by the loader and here, so nothing from the old session is ever drawn.
    val session = remember(url) { ReaderPageCache.session() }
    LaunchedEffect(url, session) {
        if (image != null) return@LaunchedEffect
        runCatching { ReaderPageLoader.load(url, session) }
            .onSuccess { if (ReaderPageCache.isCurrent(session)) image = it else failed = true }
            .onFailure { failed = true }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        val loaded = image
        when {
            loaded != null -> Image(
                bitmap = loaded,
                contentDescription = "Chapter page " + (index + 1) + " of " + total,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().aspectRatio(
                    loaded.width.toFloat() / loaded.height.toFloat().coerceAtLeast(1f))
            )
            failed -> Text(
                "Page " + (index + 1) + " did not load. The link MangaDex issued may have expired; " +
                    "close and reopen the chapter to fetch fresh ones.",
                style = MaterialTheme.typography.bodySmall,
                color = MvColors.TextMuted,
                modifier = Modifier.padding(28.dp)
            )
            else -> Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MvColors.Gold, strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun ReaderMessage(text: String, showSpinner: Boolean = false) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showSpinner) {
            CircularProgressIndicator(color = MvColors.Gold, strokeWidth = 2.dp)
            Spacer(Modifier.height(14.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MvColors.TextSecondary)
    }
}

@Composable
private fun ReaderError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "MangaDex chapters could not be opened",
            style = MaterialTheme.typography.titleSmall,
            color = Color.White
        )
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MvColors.TextMuted)
        Spacer(Modifier.height(16.dp))
        MvPrimaryButton(label = "Try again", onClick = onRetry)
        Spacer(Modifier.height(8.dp))
        Text(
            "Nothing was downloaded, so there is no offline copy to fall back on.",
            style = MaterialTheme.typography.labelSmall,
            color = MvColors.TextMuted
        )
    }
}
