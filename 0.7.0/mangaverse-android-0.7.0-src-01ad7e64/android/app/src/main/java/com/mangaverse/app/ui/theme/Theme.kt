package com.mangaverse.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) { System("System"), Dark("Dark"), Light("Light") }

val MvShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(32.dp)
)

private val DarkScheme = darkColorScheme(
    primary = MvColors.Rose,
    onPrimary = Color.White,
    primaryContainer = MvColors.RoseDeep,
    onPrimaryContainer = MvColors.TextPrimary,
    secondary = MvColors.Gold,
    onSecondary = Color(0xFF2A1A00),
    secondaryContainer = Color(0xFF3F1226),
    onSecondaryContainer = MvColors.Gold,
    tertiary = MvColors.RoseSoft,
    background = MvColors.Midnight,
    onBackground = MvColors.TextPrimary,
    surface = MvColors.Charcoal,
    onSurface = MvColors.TextPrimary,
    surfaceVariant = MvColors.CharcoalSoft,
    onSurfaceVariant = MvColors.TextSecondary,
    surfaceContainer = MvColors.MidnightRaised,
    surfaceContainerHigh = MvColors.Plum,
    surfaceContainerHighest = MvColors.CharcoalHigh,
    outline = MvColors.Hairline,
    outlineVariant = MvColors.CharcoalHigh,
    error = MvColors.Danger,
    onError = Color.White
)

private val LightScheme = lightColorScheme(
    primary = MvColors.RoseDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF8DDE4),
    onPrimaryContainer = Color(0xFF4A0E24),
    secondary = Color(0xFF8A6410),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E4B8),
    onSecondaryContainer = Color(0xFF3A2600),
    background = MvColors.LightBackground,
    onBackground = MvColors.LightTextPrimary,
    surface = MvColors.LightSurface,
    onSurface = MvColors.LightTextPrimary,
    surfaceVariant = MvColors.LightSurfaceVariant,
    onSurfaceVariant = MvColors.LightTextSecondary,
    surfaceContainer = Color(0xFFF7EAE1),
    surfaceContainerHigh = MvColors.LightSurface,
    surfaceContainerHighest = MvColors.LightSurfaceVariant,
    outline = Color(0xFFDEC6BC),
    outlineVariant = Color(0xFFEBD9CF),
    error = Color(0xFFB3261E),
    onError = Color.White
)

@Composable
fun MangaVerseTheme(
    mode: ThemeMode = ThemeMode.Dark,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    val scheme = if (dark) DarkScheme else LightScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = MvTypography,
        shapes = MvShapes,
        content = content
    )
}
