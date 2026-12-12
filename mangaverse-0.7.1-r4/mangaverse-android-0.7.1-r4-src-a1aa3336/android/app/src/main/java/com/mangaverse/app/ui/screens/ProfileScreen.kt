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
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors
import com.mangaverse.app.ui.theme.ThemeMode

@Composable
fun ProfileScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("profile-list"),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Profile", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "Account, reading, downloads and privacy",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SampleBadge()
            }
        }

        item { AccountCard(state); Spacer(Modifier.height(16.dp)) }
        item { CloudCard(state); Spacer(Modifier.height(16.dp)) }
        item { StatsCard(state); Spacer(Modifier.height(16.dp)) }
        item { AppearanceCard(state); Spacer(Modifier.height(16.dp)) }
        item { ReaderCard(state); Spacer(Modifier.height(16.dp)) }
        item { DownloadsCard(state); Spacer(Modifier.height(16.dp)) }
        item { StorageCard(state); Spacer(Modifier.height(16.dp)) }
        item { PrivacyCard(); Spacer(Modifier.height(16.dp)) }
        item { AboutCard(); Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
    )
}

@Composable
private fun AccountCard(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(MvColors.Rose, MvColors.RoseBright))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "MV",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Local profile",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        if (state.signedInEmail != null) state.signedInEmail!! else "Not signed in. Sign in below to sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Hairline()
            SettingSwitchRow(
                title = "Sync automatically",
                subtitle = "Pushes library, progress and download records after you change something, when signed in.",
                checked = state.syncEnabled,
                onCheckedChange = { state.syncEnabled = it }
            )
        }
    }
}

@Composable
private fun StatsCard(state: MangaVerseAppState) {
    val stats = state.stats
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Reading statistics",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                SampleBadge()
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stats.titlesRead.toString(), "Titles read", Modifier.weight(1f))
                StatTile(stats.chaptersCompleted.toString(), "Chapters", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stats.minutesThisWeek.toString() + "m", "This week", Modifier.weight(1f))
                StatTile(stats.dayStreak.toString() + " days", "Streak", Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Last seven days",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            WeeklyChart(stats.weeklyMinutes)
            Spacer(Modifier.height(8.dp))
            Text(
                "Figures are sample values. Real tracking lands with the reader in phase 3 and the statistics pass in phase 7.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WeeklyChart(minutes: List<Int>) {
    val max = (minutes.maxOrNull() ?: 1).coerceAtLeast(1)
    Row(
        Modifier
            .fillMaxWidth()
            .height(90.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        minutes.forEachIndexed { index, value ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((64f * value / max).dp.coerceAtLeast(6.dp))
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (index == minutes.lastIndex)
                                Brush.verticalGradient(listOf(MvColors.RoseBright, MvColors.Rose))
                            else
                                Brush.verticalGradient(
                                    listOf(
                                        MvColors.Rose.copy(alpha = 0.85f),
                                        MvColors.Rose.copy(alpha = 0.35f)
                                    )
                                )
                        )
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    listOf("M", "T", "W", "T", "F", "S", "S")[index],
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AppearanceCard(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Appearance",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Dark is the primary theme; the choice applies immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    ChipPill(
                        label = mode.label,
                        selected = state.themeMode == mode,
                        onClick = { state.themeMode = mode }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderCard(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Reader",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Preferences are stored now and applied when the reader lands in phase 3.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            ValueRow(
                label = "Reading mode",
                value = state.readerMode,
                onClick = {
                    val modes = listOf("Webtoon", "Paged", "Horizontal", "Double page")
                    state.readerMode = modes[(modes.indexOf(state.readerMode) + 1) % modes.size]
                }
            )
            ValueRow(
                label = "Direction",
                value = state.readingDirection,
                onClick = {
                    state.readingDirection =
                        if (state.readingDirection == "Left to right") "Right to left" else "Left to right"
                }
            )
            ValueRow(
                label = "Page fit",
                value = state.fitMode,
                onClick = {
                    val fits = listOf("Fit width", "Fit height", "Original size")
                    state.fitMode = fits[(fits.indexOf(state.fitMode) + 1) % fits.size]
                }
            )
            SettingSwitchRow(
                title = "Keep the screen on while reading",
                checked = state.keepScreenOn,
                onCheckedChange = { state.keepScreenOn = it }
            )
        }
    }
}

@Composable
private fun DownloadsCard(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Downloads",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            SettingSwitchRow(
                title = "Wi-Fi only",
                checked = state.wifiOnly,
                onCheckedChange = { state.wifiOnly = it }
            )
            SettingSwitchRow(
                title = "Automatic cleanup",
                checked = state.autoCleanup,
                onCheckedChange = { state.autoCleanup = it }
            )
            ValueRow(
                label = "Simultaneous downloads",
                value = state.concurrentDownloads.toInt().toString()
            )
            ValueRow(
                label = "Storage limit",
                value = state.storageLimitGb.toInt().toString() + " GB"
            )
        }
    }
}

@Composable
private fun StorageCard(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Storage",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            ValueRow(
                label = "Chapters on device",
                value = state.downloads.count { it.state == com.mangaverse.app.data.DownloadState.Completed }.toString()
            )
            ValueRow(
                label = "Sample space used",
                value = String.format("%.2f GB", state.usedStorageMb / 1024f)
            )
            Spacer(Modifier.height(8.dp))
            MvActionChip(
                label = "Clear finished downloads",
                tone = MvColors.Danger
            ) {
                state.downloads.filter { it.state == com.mangaverse.app.data.DownloadState.Completed }.forEach { state.removeDownload(it.id) }
            }
        }
    }
}

@Composable
private fun PrivacyCard() {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Privacy and data",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            ValueRow(label = "Network permission", value = "Not requested")
            ValueRow(label = "Analytics", value = "None")
            ValueRow(label = "Account deletion", value = "Needs backend (phase 6)")
            ValueRow(label = "Data export", value = "Needs backend (phase 6)")
            Spacer(Modifier.height(8.dp))
            PhaseNotice(
                text = "This build has no INTERNET permission and no third-party SDKs, so it cannot send anything " +
                    "anywhere. That changes in phase 4 when an authorised provider is added, and the permission " +
                    "will be declared at that point."
            )
        }
    }
}

@Composable
private fun AboutCard() {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "About MangaVerse",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            ValueRow(label = "Version", value = "0.1.0-phase1")
            ValueRow(label = "Phase", value = "1 of 8: branding and UI")
            ValueRow(label = "Build", value = "debug")
            Spacer(Modifier.height(10.dp))
            Text(
                SampleData.DISCLAIMER,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "MangaVerse does not host or distribute comics. It will integrate only sources whose terms " +
                    "permit client use, and offline downloads only where the source allows them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
