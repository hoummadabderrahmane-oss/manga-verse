package com.mangaverse.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangaverse.app.R
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

/** Brand moment on launch: scenery drawn in vector, glowing mark, wordmark, tagline. */
@Composable
fun SplashScreen() {
    val t = rememberInfiniteTransition(label = "splash")
    val pulse by t.animateFloat(
        initialValue = 0.72f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val orbit by t.animateFloat(
        initialValue = -2.5f, targetValue = 2.5f,
        animationSpec = infiniteRepeatable(tween(3800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "tilt"
    )
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF160711))) {
        val screenW = maxWidth
        val screenH = maxHeight
        // The backdrop is the owner's mockup artwork (524x1190 px, logo and text painted out).
        // It is scaled to the screen width and centre-cropped vertically; every live element is
        // placed by its position inside that image so it lines up with the scenery.
        val imgAspect = 524f / 1190f
        val imgH = screenW / imgAspect
        val cropTop = (imgH - screenH) / 2f
        fun yAt(f: Float) = imgH * f - cropTop
        Image(
            painter = painterResource(R.drawable.art_splash_bg),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        )
        SakuraPetals(Modifier.fillMaxSize(), count = 10)
        val logoSize = screenW * 0.80f
        val logoCx = screenW * 0.467f
        val logoCy = yAt(0.378f)
        Box(
            Modifier.offset(x = logoCx - logoSize / 2, y = logoCy - logoSize / 2).size(logoSize),
            contentAlignment = Alignment.Center
        ) {
            GlowHalo(Modifier.fillMaxSize(0.85f).graphicsLayer { alpha = pulse }, color = MvColors.Gold, alpha = 0.16f)
            Image(
                painter = painterResource(R.drawable.ic_logo_mark),
                contentDescription = "Manga Verse",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = orbit * 0.6f; scaleX = 0.985f + 0.015f * pulse; scaleY = 0.985f + 0.015f * pulse }
            )
        }
        val cx = screenW * 0.507f
        @Composable
        fun CenteredAt(f: Float, height: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
            Box(
                Modifier
                    .offset(x = cx - screenW / 2, y = yAt(f) - height / 2)
                    .width(screenW)
                    .height(height),
                contentAlignment = Alignment.Center
            ) { content() }
        }
        CenteredAt(0.554f, 70.dp) {
            Text(
                buildAnnotatedString {
                    // One literal, so the shipped build contains the exact text "Manga Verse" with a
                    // real U+0020 space between the words. Only the colour split happens by index.
                    val word = "Manga Verse"
                    pushStyle(SpanStyle(brush = Brush.horizontalGradient(listOf(Color(0xFFFFF1E8), Color(0xFFF7D2C6)))))
                    append(word.substring(0, 5))
                    pop()
                    pushStyle(SpanStyle(brush = Brush.horizontalGradient(listOf(Color(0xFFF2476D), Color(0xFFD9305B)))))
                    append(word.substring(5))
                    pop()
                },
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 45.sp, lineHeight = 54.sp, letterSpacing = (-0.5).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            )
        }
        CenteredAt(0.612f, 28.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(44.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, MvColors.Gold))))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Your World. Your Stories.",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal, fontSize = 17.sp),
                    color = MvColors.TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(44.dp).height(1.dp).background(Brush.horizontalGradient(listOf(MvColors.Gold, Color.Transparent))))
            }
        }
        CenteredAt(0.719f, 44.dp) {
            Box(
                Modifier
                    .width(screenW * 0.81f)
                    .fillMaxHeight()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(Color(0xFF250916).copy(alpha = 0.35f))
                    .border(1.dp, MvColors.Gold.copy(alpha = 0.75f), androidx.compose.foundation.shape.RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "READ  •  DOWNLOAD  •  ENJOY",
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.6.sp, fontSize = 12.5.sp),
                    color = MvColors.Gold
                )
            }
        }
        CenteredAt(0.826f, 44.dp) {
            Text(
                "Sample library. Catalogue metadata from MangaDex and MangaUpdates.",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = MvColors.RoseSoft,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp)
            )
        }
    }
}
