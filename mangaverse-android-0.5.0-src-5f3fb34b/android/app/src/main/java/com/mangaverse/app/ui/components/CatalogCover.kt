package com.mangaverse.app.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.MangaTitle
import com.mangaverse.app.data.TitleKind
import com.mangaverse.app.data.TitleStatus
import com.mangaverse.app.data.repo.CatalogItem
import com.mangaverse.app.ui.theme.MvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Covers for real catalogue titles.
 *
 * The image is loaded from the URL the backend passed through - the provider's own server - and it is
 * never copied, re-hosted or stored beyond a small in-memory cache for this session. When there is no
 * URL (MangaUpdates supplies none), or the fetch fails, the app draws its own generated art for the
 * title instead, so a card is never blank.
 */
private val coverCache = LruCache<String, ImageBitmap>(48)

private val coverClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

private fun CatalogItem.asMangaTitle(): MangaTitle = MangaTitle(
    id = id,
    title = title,
    author = authorLine,
    kind = when (kind) {
        "Manhwa" -> TitleKind.Manhwa
        "Webtoon" -> TitleKind.Webtoon
        else -> TitleKind.Manga
    },
    status = when (status) {
        "Completed" -> TitleStatus.Completed
        "Hiatus" -> TitleStatus.Hiatus
        else -> TitleStatus.Ongoing
    },
    genres = genres,
    synopsis = synopsis,
    chapterCount = chapterCount,
    rating = rating,
    source = providers.joinToString(", ").ifBlank { "Unknown source" },
    updatedLabel = year?.toString() ?: "",
    coverSeed = (id.hashCode() and 0x7fffffff) % 97
)

@Composable
fun CatalogCover(item: CatalogItem, modifier: Modifier = Modifier, corner: Dp = 18.dp) {
    val url = item.coverUrl
    var bitmap by remember(url) { mutableStateOf(url?.let { coverCache.get(it) }) }
    LaunchedEffect(url) {
        if (url == null || bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MangaVerse/0.5.0 (Android; metadata client)")
                    .build()
                coverClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
        if (loaded != null) {
            coverCache.put(url, loaded)
            bitmap = loaded
        }
    }
    Box(modifier.clip(RoundedCornerShape(corner)).background(MvColors.CharcoalHigh)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // No artwork available (or it failed to load): the app's own generated art stands in.
            CoverArt(title = item.asMangaTitle(), modifier = Modifier.fillMaxSize(), corner = corner)
        }
    }
}

/** The attribution line shown under every card and on the detail screen. */
@Composable
fun AttributionLine(text: String, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
fun CatalogCard(item: CatalogItem, modifier: Modifier = Modifier, width: Dp? = 132.dp, onClick: () -> Unit) {
    Column(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .clickable(onClick = onClick)
    ) {
        CatalogCover(item, modifier = Modifier.fillMaxWidth().aspectRatio(0.68f), corner = 20.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            listOfNotNull(item.kind.takeIf { it != "Unknown" }, item.year?.toString()).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        AttributionLine(item.attribution)
    }
}

@Composable
fun CatalogRow(item: CatalogItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CatalogCover(item, modifier = Modifier.size(width = 64.dp, height = 92.dp), corner = 14.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(
                    item.kind.takeIf { it != "Unknown" },
                    item.authorLine.takeIf { it.isNotBlank() },
                    item.genres.take(2).joinToString(", ").takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            AttributionLine(item.attribution)
        }
        if (item.rating > 0f) {
            Spacer(Modifier.width(8.dp))
            Text(
                String.format("%.1f", item.rating),
                style = MaterialTheme.typography.labelMedium,
                color = MvColors.Gold
            )
        }
    }
}
