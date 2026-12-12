package com.mangaverse.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mangaverse.app.data.MangaTitle
import com.mangaverse.app.data.TitleKind
import com.mangaverse.app.ui.theme.MvColors

/**
 * Generated cover art in the MangaVerse palette.
 *
 * Phase 1 has no image pipeline and no provider, so nothing here is downloaded or licensed art.
 * Every cover is a gradient plus geometry derived from a per-title seed: clearly ours, and the
 * screens say so.
 */
private val coverPalettes: List<List<Color>> = listOf(
    listOf(Color(0xFF52172F), Color(0xFFCE496D)),
    listOf(Color(0xFF3A0F22), Color(0xFFD9A83F)),
    listOf(Color(0xFF6B1E3F), Color(0xFFE2607F)),
    listOf(Color(0xFF2B0D1C), Color(0xFFB8744A)),
    listOf(Color(0xFF4A1630), Color(0xFFF0B8A0)),
    listOf(Color(0xFF3D1226), Color(0xFFA8325A)),
    listOf(Color(0xFF47200F), Color(0xFFD9A83F)),
    listOf(Color(0xFF250916), Color(0xFFF3A9BC))
)

/** Rose/gold palettes reserved for hero art so the big card always reads on-brand. */
private val heroPalettes: List<List<Color>> = listOf(
    listOf(Color(0xFF52172F), Color(0xFFCE496D)),
    listOf(Color(0xFF3F1228), Color(0xFFD9A83F)),
    listOf(Color(0xFF6B1E3F), Color(0xFFE2607F))
)

/** Public picker so hero surfaces (Discover hero, details header) share the same brand palettes. */
fun heroPaletteFor(seed: Int): List<Color> = heroPalettes[Math.floorMod(seed, heroPalettes.size)]

/**
 * Layered abstract art used for covers and the hero card.
 *
 * Three motif families (arcs, light bars, orb-and-ring) are picked from the seed so covers differ
 * in structure and not only in hue. Every layer is a gradient or a stroke: cheap to draw, no bitmaps.
 */
@Composable
fun ArtCanvas(
    seed: Int,
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    paletteOverride: List<Color>? = null
) {
    val palette = paletteOverride ?: coverPalettes[Math.floorMod(seed, coverPalettes.size)]
    val variant = Math.floorMod(seed, 3)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(palette[0], palette[1]),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            ),
            size = Size(w, h)
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.26f * intensity), Color.Transparent),
                center = Offset(w * 0.76f, h * 0.14f),
                radius = w * 1.05f
            ),
            size = Size(w, h)
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(MvColors.RoseBright.copy(alpha = 0.32f * intensity), Color.Transparent),
                center = Offset(w * 0.02f, h * 1.0f),
                radius = w * 1.0f
            ),
            size = Size(w, h)
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(palette[1].copy(alpha = 0.40f * intensity), Color.Transparent),
                center = Offset(w * 0.95f, h * 0.92f),
                radius = w * 0.85f
            ),
            size = Size(w, h)
        )
        when (variant) {
            0 -> rotate(degrees = (seed % 12) * 11f, pivot = Offset(w * 0.22f, h * 0.9f)) {
                for (i in 0..4) {
                    drawCircle(
                        color = Color.White.copy(alpha = (0.06f + i * 0.014f) * intensity),
                        radius = w * (0.30f + i * 0.21f),
                        center = Offset(w * 0.22f, h * 0.9f),
                        style = Stroke(width = w * 0.014f)
                    )
                }
            }
            1 -> rotate(degrees = 24f + (seed % 5) * 4f, pivot = Offset(w * 0.5f, h * 0.5f)) {
                for (i in 0..4) {
                    val x = w * 0.5f - w * 0.95f + i * w * 0.42f
                    drawLine(
                        color = Color.White.copy(alpha = (0.035f + i * 0.010f) * intensity),
                        start = Offset(x, -h * 0.2f),
                        end = Offset(x, h * 1.2f),
                        strokeWidth = w * 0.11f
                    )
                }
            }
            else -> {
                val cx = w * 0.5f
                val cy = h * 0.30f
                drawCircle(
                    color = Color.White.copy(alpha = 0.07f * intensity),
                    radius = w * 0.56f,
                    center = Offset(cx, cy),
                    style = Stroke(width = w * 0.012f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.10f * intensity),
                    radius = w * 0.38f,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = palette[1].copy(alpha = 0.30f * intensity),
                    radius = w * 0.22f,
                    center = Offset(cx, cy)
                )
            }
        }
        drawLine(
            color = Color.White.copy(alpha = 0.10f * intensity),
            start = Offset(-w * 0.1f, h * 0.44f),
            end = Offset(w * 1.1f, h * 0.05f),
            strokeWidth = h * 0.10f
        )
        drawLine(
            color = Color.White.copy(alpha = 0.05f * intensity),
            start = Offset(-w * 0.1f, h * 0.64f),
            end = Offset(w * 1.1f, h * 0.25f),
            strokeWidth = h * 0.045f
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f)),
                center = Offset(w * 0.5f, h * 0.44f),
                radius = maxOf(w, h) * 0.80f
            ),
            size = Size(w, h)
        )
    }
}

@Composable
fun CoverArt(
    title: MangaTitle,
    modifier: Modifier = Modifier,
    corner: Dp = 18.dp,
    showMonogram: Boolean = true,
    compact: Boolean = false,
    paletteOverride: List<Color>? = null
) {
    BoxWithConstraints(modifier.clip(RoundedCornerShape(corner))) {
        // Type scales with the cover so a 110dp card and a 240dp poster read as the same design.
        val narrow = maxWidth < 118.dp
        val titleSize = when {
            narrow -> 11.5.sp
            maxWidth < 170.dp -> 13.5.sp
            else -> 18.sp
        }
        val titleLine = when {
            narrow -> 14.sp
            maxWidth < 170.dp -> 17.sp
            else -> 22.sp
        }
        val authorSize = when {
            narrow -> 7.5.sp
            maxWidth < 170.dp -> 8.5.sp
            else -> 10.5.sp
        }
        val tagSize = when {
            narrow -> 8.sp
            maxWidth < 170.dp -> 8.sp
            else -> 9.sp
        }
        val art = title.artRes
        val spine = if (compact || art != null) 0.dp else 6.dp
        if (art != null) {
            Image(
                painter = painterResource(art),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else ArtCanvas(
            seed = title.coverSeed,
            modifier = Modifier.fillMaxSize(),
            intensity = if (compact) 1.2f else 0.65f,
            paletteOverride = paletteOverride
        )
        // Bound spine: a dark band with one light edge, so every cover reads as a book.
        Box(
            Modifier
                .fillMaxHeight()
                .width(spine)
                .background(Color.Black.copy(alpha = 0.30f))
        )
        Box(
            Modifier
                .offset(x = spine)
                .width(1.dp)
                .fillMaxHeight()
                .background(Color.White.copy(alpha = 0.20f))
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.16f))
        )
        // Scrim so the set type always sits on something dark.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)),
                        startY = 260f
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .padding(7.dp)
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(corner - 6.dp))
        )
        Box(Modifier.fillMaxSize().border(1.dp, MvEdgeBrush, RoundedCornerShape(corner)))
        if (!compact && showMonogram) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = spine + 9.dp, end = 9.dp, bottom = 11.dp)
            ) {
                Text(
                    title.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = titleSize,
                        lineHeight = titleLine,
                        letterSpacing = (-0.1).sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                if (art != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        title.genres.take(2).forEach { g ->
                            Text(
                                g,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                color = MvColors.TextPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0xFF250916).copy(alpha = 0.75f))
                                    .border(1.dp, MvColors.Rose.copy(alpha = 0.6f), CircleShape)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                } else {
                Box(
                    Modifier
                        .width(if (narrow) 16.dp else 22.dp)
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.38f))
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    title.author.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = authorSize,
                        letterSpacing = 0.6.sp
                    ),
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1
                )
                }
            }
        }
        if (!compact) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = spine + 7.dp, top = 7.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.40f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    title.kind.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = tagSize, letterSpacing = 0.4.sp),
                    color = Color.White.copy(alpha = 0.94f)
                )
            }
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 7.dp, top = 7.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.40f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = MvColors.Gold, modifier = Modifier.size(8.dp))
                Spacer(Modifier.width(2.dp))
                Text(
                    String.format("%.1f", title.rating),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = tagSize),
                    color = MvColors.Gold
                )
            }
        }
    }
}

/** Portrait card used in shelves and grids: cover, then a readable title, rating, genre and status. */
@Composable
fun MangaCard(
    title: MangaTitle,
    modifier: Modifier = Modifier,
    width: Dp? = 132.dp,
    onClick: () -> Unit
) {
    Column(
        modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .clickable(onClick = onClick)
    ) {
        CoverArt(
            title = title,
            corner = 20.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (title.artRes != null) 0.86f else 0.68f)
        )
        if (title.artRes != null) return@Column
        Spacer(Modifier.height(8.dp))
        // Caption lives inside the card's own width, so a rounded corner can never clip it.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth
            Column {
                Text(
                    title.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = if (available < 130.dp) 12.sp else 13.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = if (available < 130.dp) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = MvColors.Warning,
                        modifier = Modifier.size(10.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        String.format("%.1f", title.rating),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val extra = when {
                        available < 100.dp -> ""
                        available < 126.dp -> " · " + title.genres.firstOrNull().orEmpty()
                        else -> " · " + title.genres.firstOrNull().orEmpty() +
                            " · " + title.status.label
                    }
                    if (extra.isNotBlank()) {
                        Text(
                            extra,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }
    }
}

/** Wide row used for lists. */
@Composable
fun MangaRow(
    title: MangaTitle,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    progress: Float? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(
            title = title,
            showMonogram = false,
            compact = true,
            corner = 16.dp,
            modifier = Modifier
                .width(58.dp)
                .height(80.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                supporting ?: (title.kind.label + " · " + title.status.label + " · " + title.updatedLabel),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (progress != null) {
                Spacer(Modifier.height(8.dp))
                ProgressLine(progress = progress)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

/** Small landscape card used inside the featured shelf. */
@Composable
fun FeaturedCard(
    title: MangaTitle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .width(230.dp)
            .height(140.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
    ) {
        ArtCanvas(title.coverSeed, Modifier.fillMaxSize(), intensity = 1.1f)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                        startY = 90f
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp)
        ) {
            Text(
                title.title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                title.genres.take(2).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f),
                maxLines = 1
            )
        }
    }
}

/**
 * The large hero card: layered art in our palette, glow behind it, a two-stop scrim and a type
 * block with kicker, title, meta and one action. `parallax` is the pager offset in pages, so the
 * art drifts against the swipe. No licensed artwork is used or imitated.
 */
@Composable
fun HeroCard(
    title: MangaTitle,
    modifier: Modifier = Modifier,
    parallax: Float = 0f,
    paletteIndex: Int = -1,
    onClick: () -> Unit
) {
    Box(modifier.fillMaxWidth()) {
        GlowHalo(
            Modifier
                .matchParentSize()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            alpha = 0.32f
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(312.dp)
                .clip(RoundedCornerShape(30.dp))
                .clickable(onClick = onClick)
        ) {
            if (title.artRes != null) {
                Image(
                    painter = painterResource(title.artRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.08f
                            scaleY = 1.08f
                            translationX = parallax * size.width * 0.06f
                        }
                )
            } else ArtCanvas(
                seed = title.coverSeed,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.20f
                        scaleY = 1.20f
                        translationX = parallax * size.width * 0.09f
                    },
                intensity = 1.30f,
                paletteOverride = heroPaletteFor(if (paletteIndex >= 0) paletteIndex else title.coverSeed)
            )
            // Vector scenery for titles that have no bundled artwork.
            if (title.artRes == null) Canvas(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = parallax * size.width * 0.05f }
            ) {
                val w = size.width
                val h = size.height
                drawMoon(Offset(w * 0.74f, h * 0.36f), h * 0.30f)
                drawPagoda(w * 0.46f, h * 0.80f, w * 0.20f, 3, Color(0xFF1B0812).copy(alpha = 0.92f))
                drawRidge(0.80f, 0.03f, 0.01f, Color(0xFF1B0812).copy(alpha = 0.85f))
                drawHoodedFigure(w * 0.80f, h * 1.02f, h * 0.86f, Color(0xFF12050C))
                drawSakuraBranch(w * 0.40f, 0.9f)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to Color(0xFF160711).copy(alpha = 0.42f),
                            0.72f to Color(0xFF160711).copy(alpha = 0.80f),
                            1f to Color(0xFF160711).copy(alpha = 0.96f)
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, MvColors.WineGlow.copy(alpha = 0.22f)),
                            startY = 380f
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .border(1.dp, MvEdgeBrush, RoundedCornerShape(30.dp))
            )
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
            ) {
                TagPill(title.featuredTag ?: "Featured", color = MvColors.Gold)
                Spacer(Modifier.width(6.dp))
                TagPill(title.kind.label, color = MvColors.RoseSoft)
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, bottom = 18.dp)
            ) {
                Text(
                    title.title,
                    style = MaterialTheme.typography.displayMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = MvColors.Warning,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        String.format("%.1f", title.rating),
                        style = MaterialTheme.typography.labelMedium,
                        color = MvColors.Warning
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title.genres.take(3).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MvPrimaryButton(label = "Read now", onClick = onClick)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "Ch. " + title.chapterCount + " · " + title.status.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

@Composable
fun KindBadge(kind: TitleKind, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            kind.label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun RatingStars(rating: Float, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(5) { index ->
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (index < rating.toInt()) MvColors.Warning
                        else Color.White.copy(alpha = 0.18f)
                    )
            )
        }
    }
}
