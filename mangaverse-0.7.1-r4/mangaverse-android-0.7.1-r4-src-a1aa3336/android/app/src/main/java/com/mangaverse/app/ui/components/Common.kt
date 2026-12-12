package com.mangaverse.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.app.ui.theme.MvColors
import kotlin.math.sin

/**
 * Full-screen backdrop: deep plum gradient, violet and magenta bloom, optional drifting petals.
 * This is the layer every screen sits on, so the whole app shares one atmosphere.
 */
@Composable
fun BrandBackground(
    withPetals: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF34101F),
                        Color(0xFF220A16),
                        MvColors.Midnight
                    )
                )
            )
    ) {
        val t = rememberInfiniteTransition(label = "atmos")
        val phase by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "twinkle"
        )
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Top bloom (existing) and corner magenta spill.
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        MvColors.Rose.copy(alpha = 0.38f),
                        MvColors.WineGlow.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, -h * 0.04f),
                    radius = h * 0.62f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(MvColors.RoseBright.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 1.05f, h * 0.99f),
                    radius = w * 1.05f
                )
            )
            // Two ridge silhouettes, far then near, so the base has depth.
            fun ridge(top: Float, amp: Float, shift: Float, color: Color) {
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(0f, h)
                path.lineTo(0f, h * top)
                path.cubicTo(w * 0.25f, h * (top - amp + shift), w * 0.45f, h * (top + amp), w * 0.65f, h * (top - amp * 0.4f + shift))
                path.cubicTo(w * 0.80f, h * (top - amp * 0.9f), w * 0.92f, h * (top + amp * 0.3f), w, h * (top - amp * 0.2f))
                path.lineTo(w, h)
                path.close()
                drawPath(path, color)
            }
            ridge(0.90f, 0.018f, 0.006f, Color(0xFF2E0D1C).copy(alpha = 0.35f))
            ridge(0.945f, 0.014f, -0.004f, Color(0xFF160711).copy(alpha = 0.55f))
            // Stardust: fixed positions, each twinkles on its own offset. One loop, no allocation per star.
            repeat(30) { i ->
                val sx = ((i * 53 + 17) % 100) / 100f * w
                val sy = ((i * 37 + 11) % 82) / 100f * h
                val tw = 0.5f + 0.5f * sin((phase + i * 0.137f) * 6.2832f)
                val r = if (i % 5 == 0) 2.2f else 1.3f
                drawCircle(
                    color = (if (i % 4 == 0) MvColors.RoseSoft else Color.White).copy(alpha = 0.10f + 0.30f * tw),
                    radius = r,
                    center = Offset(sx, sy)
                )
            }
        }
        if (withPetals) {
            SakuraPetals(Modifier.fillMaxSize())
        }
        content()
    }
}

/**
 * Drifting sakura petals. Deliberately cheap: one canvas, fourteen petals, one animated float.
 */
@Composable
fun SakuraPetals(modifier: Modifier = Modifier, count: Int = 14) {
    val transition = rememberInfiniteTransition(label = "petals")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fall"
    )
    Canvas(modifier) {
        val width = size.width
        val height = size.height
        repeat(count) { index ->
            val seed = ((index * 73) % 100) / 100f
            val speed = 0.55f + seed * 0.55f
            val travel = (seed + progress * speed) % 1f
            val y = travel * (height + 140f) - 70f
            val baseX = ((index * 41) % 100) / 100f * width
            val sway = sin((progress * 6.283f + index).toDouble()).toFloat() * 28f
            val alpha = 0.10f + seed * 0.16f
            val x = baseX + sway
            rotate(degrees = progress * 420f * speed + index * 37f, pivot = Offset(x, y)) {
                drawOval(
                    color = if (index % 3 == 0) {
                        MvColors.RoseBright.copy(alpha = alpha)
                    } else {
                        Color.White.copy(alpha = alpha * 0.85f)
                    },
                    topLeft = Offset(x - 5f, y - 3f),
                    size = Size(11f, 6f)
                )
            }
        }
    }
}

/** The one edge treatment: a cool violet highlight fading to a soft magenta catch-light (our take on a gold rim). */
val MvEdgeBrush: Brush = Brush.linearGradient(
    listOf(
        MvColors.Gold.copy(alpha = 0.80f),
        MvColors.Gold.copy(alpha = 0.22f),
        MvColors.Rose.copy(alpha = 0.55f)
    )
)

/** Line, diamond, line: a small divider ornament used under screen titles. */
@Composable
fun OrnamentRule(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(28.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, MvColors.Gold.copy(alpha = 0.7f)))))
        Box(
            Modifier.padding(horizontal = 6.dp).size(5.dp)
                .graphicsLayer { rotationZ = 45f }
                .background(MvColors.Gold)
        )
        Box(Modifier.width(28.dp).height(1.dp).background(Brush.horizontalGradient(listOf(MvColors.Gold.copy(alpha = 0.7f), Color.Transparent))))
    }
}

/** A soft radial halo used behind hero art, the logo and the selected nav item. */
@Composable
fun GlowHalo(
    modifier: Modifier = Modifier,
    color: Color = MvColors.Rose,
    alpha: Float = 0.35f
) {
    Box(
        modifier.background(
            Brush.radialGradient(
                colors = listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.35f), Color.Transparent)
            )
        )
    )
}

/** Frosted panel: translucent fill, light 1px edge, deep corners. */
@Composable
fun MvPanel(
    modifier: Modifier = Modifier,
    corner: Int = 26,
    glow: Boolean = false,
    content: @Composable () -> Unit
) {
    Box(modifier) {
        if (glow) {
            GlowHalo(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 6.dp),
                alpha = 0.18f
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(corner.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(MvColors.GlassTop, MvColors.GlassBottom)
                    )
                )
                .border(1.dp, MvEdgeBrush, RoundedCornerShape(corner.dp))
                .padding(16.dp)
        ) {
            content()
        }
    }
}

/** Marks content that is invented placeholder data rather than a real provider response. */
@Composable
fun SampleBadge(label: String = "SAMPLE DATA", modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(MvColors.RoseBright.copy(alpha = 0.16f))
            .border(1.dp, MvColors.RoseBright.copy(alpha = 0.38f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(MvColors.RoseBright))
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MvColors.RoseSoft
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    compact: Boolean = false,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SakuraIcon(size = if (compact) 20.dp else 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    title,
                    style = if (compact) {
                        MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp)
                    } else {
                        MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp)
                    },
                    color = MaterialTheme.colorScheme.onBackground
                )

            }

            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (actionLabel != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MvColors.Gold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = onAction != null) { onAction?.invoke() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
fun ChipPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onClick: () -> Unit
) {
    // The selected chip reports itself as selected, so a screen reader says which one is on and a test
    // can tell the two apart without reading colours.
    Box(modifier) {
        if (selected) {
            GlowHalo(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 4.dp),
                alpha = 0.35f
            )
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(
                    if (selected) {
                        Brush.horizontalGradient(listOf(MvColors.Rose, MvColors.RoseDeep))
                    } else {
                        Brush.horizontalGradient(listOf(MvColors.GlassTop, MvColors.GlassBottom))
                    }
                )
                .border(
                    1.dp,
                    if (selected) Brush.linearGradient(listOf(MvColors.Gold.copy(alpha = 0.8f), MvColors.RoseSoft.copy(alpha = 0.6f))) else MvEdgeBrush,
                    CircleShape
                )
                .clickable(onClick = onClick)
                // The chip reports itself as selected, so a screen reader says which one is on and a test
                // can tell the chips apart without reading colours.
                .semantics { this.selected = selected }
                .padding(
                    horizontal = if (small) 11.dp else 15.dp,
                    vertical = if (small) 6.dp else 8.dp
                )
        ) {
            Text(
                label,
                style = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 5dp progress rail used everywhere a percentage is shown. */
@Composable
fun ProgressLine(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Int = 5,
    brush: Brush = Brush.horizontalGradient(
        listOf(MvColors.Gold, MvColors.Rose)
    )
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(height.dp)
                .clip(CircleShape)
                .background(brush)
        )
    }
}

@Composable
fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(listOf(MvColors.GlassTop, MvColors.GlassBottom))
            )
            .border(1.dp, MvColors.GlassEdgeSoft, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Text(
            value,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MvColors.Rose,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = Color.White.copy(alpha = 0.10f)
            )
        )
    }
}

@Composable
fun ValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun Hairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MvColors.GlassEdgeSoft)
    )
}

/** Honest, visible note about what a screen does and does not do yet. */
@Composable
fun PhaseNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: Color = MvColors.Rose
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(tone.copy(alpha = 0.10f))
            .border(1.dp, tone.copy(alpha = 0.26f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(tone)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun TagPill(text: String, modifier: Modifier = Modifier, color: Color = MvColors.Gold) {
    Box(
        modifier
            .clip(CircleShape)
            .background(Color(0xFF250916).copy(alpha = 0.55f))
            .border(1.dp, color.copy(alpha = 0.75f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Medium)
    }
}

/** The brand tagline, spaced like the reference art. */
@Composable
fun TaglineStrip(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, MvEdgeBrush, CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "READ",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
            color = MvColors.Gold
        )
        Dot()
        Text(
            "DOWNLOAD",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
            color = MvColors.Gold
        )
        Dot()
        Text(
            "ENJOY",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
            color = MvColors.RoseSoft
        )
    }
}

@Composable
private fun Dot() {
    Box(
        Modifier
            .padding(horizontal = 8.dp)
            .size(3.dp)
            .clip(CircleShape)
            .background(MvColors.Gold.copy(alpha = 0.7f))
    )
}

/**
 * The one primary action in the app. Every screen uses this, not a local copy.
 */
@Composable
fun MvPrimaryButton(
    label: String,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    onClick: () -> Unit
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        GlowHalo(
            Modifier
                .matchParentSize()
                .padding(horizontal = 2.dp),
            alpha = 0.45f
        )
        Box(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(
                        listOf(MvColors.Rose, MvColors.RoseDeep)
                    )
                )
                .border(1.dp, MvColors.Gold.copy(alpha = 0.55f), CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}

/** The one secondary action: glass fill, light edge, same shape and height as the primary. */
@Composable
fun MvGhostButton(
    label: String,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, MvEdgeBrush, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Compact inline action used on queue rows and small list actions. */
@Composable
fun MvActionChip(
    label: String,
    modifier: Modifier = Modifier,
    tone: Color = MvColors.Gold,
    onClick: () -> Unit
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = 0.14f))
            .border(1.dp, tone.copy(alpha = 0.34f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = tone,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
