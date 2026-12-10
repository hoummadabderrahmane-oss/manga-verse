package com.mangaverse.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mangaverse.app.ui.theme.MvColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Original vector scenery: moon, pagoda, sakura branch, ridges, wave lines, hooded silhouette.
 * Everything is drawn from paths and gradients. No bitmaps, no borrowed artwork.
 */
private val Ink = Color(0xFF12050C)

fun DrawScope.drawMoon(center: Offset, r: Float, strength: Float = 1f) {
    drawCircle(
        brush = Brush.radialGradient(
            listOf(MvColors.Rose.copy(alpha = 0.40f * strength), MvColors.WineGlow.copy(alpha = 0.16f * strength), Color.Transparent),
            center = center, radius = r * 2.1f
        ),
        radius = r * 2.1f, center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            listOf(Color(0xFFE2607F).copy(alpha = 0.62f * strength), Color(0xFF8A2A4F).copy(alpha = 0.60f * strength)),
            center = Offset(center.x - r * 0.25f, center.y - r * 0.3f), radius = r * 1.3f
        ),
        radius = r, center = center
    )
    // maria: soft darker patches so the disc reads as a moon, not a flat circle
    val patches = listOf(Triple(-0.30f, -0.25f, 0.30f), Triple(0.28f, 0.10f, 0.22f), Triple(-0.10f, 0.38f, 0.26f), Triple(0.35f, -0.35f, 0.14f))
    patches.forEach { (dx, dy, k) ->
        drawCircle(Color(0xFF7A2347).copy(alpha = 0.28f * strength), r * k, Offset(center.x + dx * r, center.y + dy * r))
    }
}

fun DrawScope.drawRidge(top: Float, amp: Float, shift: Float, color: Color) {
    val w = size.width
    val h = size.height
    val path = Path()
    path.moveTo(0f, h)
    path.lineTo(0f, h * top)
    path.cubicTo(w * 0.25f, h * (top - amp + shift), w * 0.45f, h * (top + amp), w * 0.65f, h * (top - amp * 0.4f + shift))
    path.cubicTo(w * 0.80f, h * (top - amp * 0.9f), w * 0.92f, h * (top + amp * 0.3f), w, h * (top - amp * 0.2f))
    path.lineTo(w, h)
    path.close()
    drawPath(path, color)
}

/** Multi-tier pagoda standing on baseY, centred on cx. */
fun DrawScope.drawPagoda(cx: Float, baseY: Float, width: Float, tiers: Int, color: Color = Ink, lit: Boolean = true) {
    val th = width * 0.34f
    // base platform
    drawRect(color, Offset(cx - width * 0.62f, baseY - th * 0.22f), Size(width * 1.24f, th * 0.22f))
    for (i in 0 until tiers) {
        val k = 1f - i * 0.15f
        val w = width * k
        val yb = baseY - th * 0.22f - i * th
        // body
        drawRect(color, Offset(cx - w * 0.30f, yb - th * 0.62f), Size(w * 0.60f, th * 0.62f))
        // roof with upturned eaves
        val roof = Path()
        roof.moveTo(cx - w * 0.74f, yb - th * 0.58f - th * 0.10f)
        roof.quadraticBezierTo(cx - w * 0.52f, yb - th * 0.52f, cx - w * 0.38f, yb - th * 0.80f)
        roof.lineTo(cx + w * 0.38f, yb - th * 0.80f)
        roof.quadraticBezierTo(cx + w * 0.52f, yb - th * 0.52f, cx + w * 0.74f, yb - th * 0.58f - th * 0.10f)
        roof.quadraticBezierTo(cx + w * 0.40f, yb - th * 0.50f, cx + w * 0.30f, yb - th * 0.58f)
        roof.lineTo(cx - w * 0.30f, yb - th * 0.58f)
        roof.quadraticBezierTo(cx - w * 0.40f, yb - th * 0.50f, cx - w * 0.74f, yb - th * 0.58f - th * 0.10f)
        roof.close()
        drawPath(roof, color)
        if (lit) {
            for (j in -1..1) {
                drawRect(
                    MvColors.Gold.copy(alpha = 0.55f),
                    Offset(cx + j * w * 0.16f - w * 0.025f, yb - th * 0.42f),
                    Size(w * 0.05f, th * 0.20f)
                )
            }
        }
    }
    val topY = baseY - th * 0.22f - tiers * th
    drawRect(color, Offset(cx - width * 0.012f, topY - th * 0.80f), Size(width * 0.024f, th * 0.9f))
    drawCircle(color, width * 0.04f, Offset(cx, topY - th * 0.55f))
}

fun DrawScope.drawBlossom(c: Offset, r: Float, color: Color, rot: Float) {
    rotate(rot, c) {
        for (i in 0 until 5) {
            rotate(i * 72f, c) {
                drawOval(color, Offset(c.x - r * 0.34f, c.y - r), Size(r * 0.68f, r * 0.98f))
            }
        }
    }
    drawCircle(MvColors.Gold.copy(alpha = 0.85f), r * 0.16f, c)
}

/** Sakura branch growing from the top-left corner, with blossoms and a few loose petals. */
fun DrawScope.drawSakuraBranch(extent: Float, alpha: Float = 1f) {
    val bark = Color(0xFF1A0710).copy(alpha = alpha)
    val twigs = listOf(
        // start x,y  c1  c2  end   (fractions of extent)
        floatArrayOf(-0.02f, 0.10f, 0.22f, 0.02f, 0.45f, 0.18f, 0.80f, 0.16f, 7f),
        floatArrayOf(0.20f, 0.07f, 0.28f, 0.20f, 0.30f, 0.34f, 0.40f, 0.52f, 5f),
        floatArrayOf(0.45f, 0.13f, 0.58f, 0.04f, 0.70f, 0.05f, 0.92f, 0.02f, 4f),
        floatArrayOf(0.10f, 0.08f, 0.10f, 0.22f, 0.04f, 0.38f, 0.06f, 0.60f, 5f)
    )
    val tips = ArrayList<Offset>()
    twigs.forEach { t ->
        val p = Path()
        p.moveTo(t[0] * extent, t[1] * extent)
        p.cubicTo(t[2] * extent, t[3] * extent, t[4] * extent, t[5] * extent, t[6] * extent, t[7] * extent)
        drawPath(p, bark, style = Stroke(width = t[8] * extent / 400f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        for (k in 1..8) {
            val u = k / 8f
            val v = 1f - u
            val x = v * v * v * t[0] + 3 * v * v * u * t[2] + 3 * v * u * u * t[4] + u * u * u * t[6]
            val y = v * v * v * t[1] + 3 * v * v * u * t[3] + 3 * v * u * u * t[5] + u * u * u * t[7]
            tips.add(Offset(x * extent + sin(k * 2.3f) * extent * 0.03f, y * extent + cos(k * 1.7f) * extent * 0.035f))
        }
    }
    tips.forEachIndexed { i, o ->
        val r = extent * (0.028f + (i % 4) * 0.007f)
        val col = when (i % 3) {
            0 -> MvColors.Rose
            1 -> MvColors.RoseDeep
            else -> MvColors.RoseBright.copy(alpha = 0.85f)
        }
        drawBlossom(o, r, col.copy(alpha = alpha * 0.92f), i * 23f)
    }
}

/** Gold seigaiha-style wave lines rising from a corner. */
fun DrawScope.drawGoldWaves(center: Offset, rings: Int, step: Float, alpha: Float = 1f) {
    for (i in 1..rings) {
        drawCircle(
            color = MvColors.Gold.copy(alpha = (0.65f - i * 0.07f).coerceAtLeast(0.12f) * alpha),
            radius = step * i,
            center = center,
            style = Stroke(width = 1.6f)
        )
    }
}

/** A plain hooded figure in profile, seen from behind-left. Original shape: head, hood, cloak. */
fun DrawScope.drawHoodedFigure(cx: Float, baseY: Float, height: Float, color: Color = Ink) {
    val s = height
    val head = Offset(cx - s * 0.03f, baseY - s * 0.80f)
    // cloak
    val cloak = Path()
    cloak.moveTo(cx - s * 0.38f, baseY)
    cloak.cubicTo(cx - s * 0.36f, baseY - s * 0.38f, cx - s * 0.22f, baseY - s * 0.58f, cx - s * 0.08f, baseY - s * 0.64f)
    cloak.lineTo(cx + s * 0.14f, baseY - s * 0.64f)
    cloak.cubicTo(cx + s * 0.34f, baseY - s * 0.56f, cx + s * 0.50f, baseY - s * 0.30f, cx + s * 0.56f, baseY)
    cloak.close()
    drawPath(cloak, color)
    // head with a tilted, windswept hairline
    drawCircle(color, s * 0.13f, head)
    val hair = Path()
    hair.moveTo(head.x - s * 0.14f, head.y)
    hair.lineTo(head.x - s * 0.20f, head.y - s * 0.07f)
    hair.lineTo(head.x - s * 0.08f, head.y - s * 0.06f)
    hair.lineTo(head.x - s * 0.06f, head.y - s * 0.13f)
    hair.lineTo(head.x + s * 0.02f, head.y - s * 0.08f)
    hair.lineTo(head.x + s * 0.10f, head.y - s * 0.12f)
    hair.lineTo(head.x + s * 0.12f, head.y - s * 0.06f)
    hair.lineTo(head.x + s * 0.18f, head.y - s * 0.02f)
    hair.close()
    drawPath(hair, color)
    // collar
    val collar = Path()
    collar.moveTo(head.x - s * 0.10f, head.y + s * 0.10f)
    collar.lineTo(head.x + s * 0.12f, head.y + s * 0.10f)
    collar.lineTo(head.x + s * 0.20f, baseY - s * 0.60f)
    collar.lineTo(head.x - s * 0.18f, baseY - s * 0.60f)
    collar.close()
    drawPath(collar, color)
}

@Composable
fun SakuraIcon(size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        drawBlossom(Offset(this.size.width / 2f, this.size.height / 2f), this.size.width * 0.46f, MvColors.Rose, 0f)
    }
}
