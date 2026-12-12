package com.mangaverse.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * MangaVerse palette 0.2.0: burgundy and wine surfaces, warm gold for highlights, ratings and
 * selected states, rose for primary actions and active navigation, warm white type.
 */
object MvColors {
    // Base
    val Midnight = Color(0xFF160711)        // dark background
    val MidnightRaised = Color(0xFF1D0A15)
    val Plum = Color(0xFF250916)            // deep burgundy
    val Charcoal = Color(0xFF1E0A14)
    val CharcoalSoft = Color(0xFF34101F)
    val CharcoalHigh = Color(0xFF52172F)    // wine red
    val Hairline = Color(0xFF6B2C45)

    // Accents
    val Rose = Color(0xFFCE496D)            // primary actions, active nav
    val Gold = Color(0xFFD9A83F)            // highlights, ratings, selected
    val RoseDeep = Color(0xFF9E2F52)
    val WineGlow = Color(0xFF8A2A4F)
    val RoseBright = Color(0xFFE2607F)
    val RoseSoft = Color(0xFFF3A9BC)

    // Type
    val TextPrimary = Color(0xFFFFF1E8)     // warm white
    val TextSecondary = Color(0xFFE6CFC9)
    val TextMuted = Color(0xFFBC9DA2)

    // Glass tokens (warm)
    val GlassTop = Color(0x1FFFE6D2)
    val GlassBottom = Color(0x0AFFE6D2)
    val GlassEdge = Color(0x40FFE6D2)
    val GlassEdgeSoft = Color(0x18FFD9B0)

    // Status
    val Success = Color(0xFF6FD08C)
    val Warning = Gold
    val Danger = Color(0xFFF0788F)

    // Light theme (secondary; dark is primary)
    val LightBackground = Color(0xFFFBF3EC)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFF2E3DA)
    val LightTextPrimary = Color(0xFF2A0B17)
    val LightTextSecondary = Color(0xFF6E4A56)
}
